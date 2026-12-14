import Foundation

/// The opaque plan reference and two explicit provider choices are the only
/// client inputs to enrichment. Vehicle assumptions and user temperature stay local.
struct DepartureRouteFeaturesRequest: Encodable, Equatable, Sendable {
    let planToken: String
    let routeID: String
    let departureAt: Date
    let fetchWeather: Bool
    let fetchTerrain: Bool
    let requestID: String

    enum CodingKeys: String, CodingKey {
        case planToken = "plan_token", routeID = "route_id", departureAt = "departure_at"
        case fetchWeather = "fetch_weather", fetchTerrain = "fetch_terrain", requestID = "request_id"
    }

    init(planToken: String, routeID: String, departureAt: Date,
         fetchWeather: Bool, fetchTerrain: Bool = false, requestID: String) throws {
        guard Self.validID(planToken), Self.validID(routeID), Self.validID(requestID, limit: 96),
              (946_684_800..<4_133_980_800).contains(departureAt.timeIntervalSince1970) else {
            throw PowerForecastError.invalidInput
        }
        self.planToken = planToken
        self.routeID = routeID
        // Compare the returned timestamp to the actual whole second sent.
        self.departureAt = Date(timeIntervalSince1970: departureAt.timeIntervalSince1970.rounded(.down))
        self.fetchWeather = fetchWeather
        self.fetchTerrain = fetchTerrain
        self.requestID = requestID
    }

    fileprivate static func validID(_ value: String, limit: Int = 512) -> Bool {
        !value.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            && value.unicodeScalars.count <= limit && value.rangeOfCharacter(from: .controlCharacters) == nil
    }

    func encode(to encoder: Encoder) throws {
        var values = encoder.container(keyedBy: CodingKeys.self)
        try values.encode(planToken, forKey: .planToken)
        try values.encode(routeID, forKey: .routeID)
        try values.encode(ISO8601DateFormatter().string(from: departureAt), forKey: .departureAt)
        try values.encode(fetchWeather, forKey: .fetchWeather)
        try values.encode(fetchTerrain, forKey: .fetchTerrain)
        try values.encode(requestID, forKey: .requestID)
    }
}

/// Accept RFC 3339 offsets as well as fractional seconds, never locale-specific dates.
@propertyWrapper
struct DepartureInstant: Decodable, Equatable, Sendable {
    let wrappedValue: Date

    init(wrappedValue: Date) { self.wrappedValue = wrappedValue }

    init(from decoder: Decoder) throws {
        let text = try decoder.singleValueContainer().decode(String.self)
        let formatter = ISO8601DateFormatter()
        if text.contains(".") { formatter.formatOptions = [.withInternetDateTime, .withFractionalSeconds] }
        guard text.utf8.count <= 40, let date = formatter.date(from: text) else {
            throw PowerForecastError.invalidResponse
        }
        wrappedValue = date
    }
}

/// A plan snapshot, not a server-produced estimate. An empty segment list is a
/// valid summary-only response; it does not imply level roads or absent lights.
struct DepartureRouteFeatures: Decodable, Equatable, Sendable {
    struct Weather: Decodable, Equatable, Sendable {
        @DepartureInstant var validAt: Date
        let temperatureC: Double?
        let headwindKph: Double?

        enum CodingKeys: String, CodingKey {
            case validAt = "valid_at", temperatureC = "temperature_c", headwindKph = "headwind_kph"
        }
    }

    struct Segment: Decodable, Equatable, Sendable {
        enum Timing: String, Decodable, Sendable { case planned, allocated }

        let distanceM: Double
        let durationS: Double
        let timing: Timing
        let elevationDeltaM: Double?
        let speedLimitKph: Double?
        let signalCount: Int?
        let isHighway: Bool?
        let weather: Weather?

        enum CodingKeys: String, CodingKey {
            case distanceM = "distance_m", durationS = "duration_s", timing
            case elevationDeltaM = "elevation_delta_m", speedLimitKph = "speed_limit_kph"
            case signalCount = "signal_count", isHighway = "is_highway", weather
        }
    }

    let requestID: String
    let routeID: String
    @DepartureInstant var departureAt: Date
    let distanceM: Double
    let durationS: Double
    let segments: [Segment]
    let missingInputs: [String]
    let geometrySource: String
    let terrainSource: String
    let weatherSource: String

    enum CodingKeys: String, CodingKey {
        case requestID = "request_id", routeID = "route_id", departureAt = "departure_at"
        case distanceM = "distance_m", durationS = "duration_s", segments
        case missingInputs = "missing_inputs", geometrySource = "geometry_source"
        case terrainSource = "terrain_source", weatherSource = "weather_source"
    }

    func validate(for input: DepartureRouteFeaturesRequest) throws {
        guard requestID == input.requestID, routeID == input.routeID, departureAt == input.departureAt else {
            throw PowerForecastError.mismatchedResponse
        }
        guard PlannedRouteEnergyInput(distanceM: distanceM, durationS: durationS).isUsable,
              segments.count <= 256, missingInputs.count <= 64,
              missingInputs.allSatisfy({ DepartureRouteFeaturesRequest.validID($0, limit: 96) }),
              ["nio_steps_wgs84", "nio_steps", "nio_summary"].contains(geometrySource),
              (geometrySource == "nio_summary") == segments.isEmpty,
              terrainSource == "unavailable" || (input.fetchTerrain && terrainSource == "copernicus_dem"),
              weatherSource == "unavailable" || (input.fetchWeather && weatherSource == "open_meteo") else {
            throw PowerForecastError.invalidResponse
        }
        var meters = 0.0
        var seconds = 0.0
        for segment in segments {
            guard segment.distanceM > 0, segment.durationS > 0,
                  segment.distanceM / segment.durationS * 3.6 <= 250,
                  segment.speedLimitKph.map({ (1...250).contains($0) }) ?? true,
                  segment.signalCount.map({ (0...1000).contains($0) }) ?? true else {
                throw PowerForecastError.invalidResponse
            }
            if let rise = segment.elevationDeltaM {
                guard terrainSource != "unavailable", abs(rise) <= 0.25 * segment.distanceM else {
                    throw PowerForecastError.invalidResponse
                }
            }
            if let weather = segment.weather {
                // Hourly forecasts may lie outside a short segment. Match the
                // on-device physics window and preserve the provider's actual instant.
                let midpoint = departureAt.addingTimeInterval(seconds + segment.durationS / 2)
                guard weatherSource != "unavailable",
                      abs(weather.validAt.timeIntervalSince(midpoint)) <= 3600,
                      weather.temperatureC != nil || weather.headwindKph != nil,
                      weather.temperatureC.map({ (-65...70).contains($0) }) ?? true,
                      weather.headwindKph.map({ (-220...220).contains($0) }) ?? true else {
                    throw PowerForecastError.invalidResponse
                }
            }
            meters += segment.distanceM
            seconds += segment.durationS
        }
        if !segments.isEmpty, abs(meters - distanceM) > 0.01 || abs(seconds - durationS) > 0.01 {
            throw PowerForecastError.invalidResponse
        }
    }
}

extension BackendClient {
    func makeDepartureRouteFeaturesRequest(_ input: DepartureRouteFeaturesRequest) throws -> URLRequest {
        var request = makeRequest(path: "api/v1/vehicle/route/forecast-inputs")
        request.httpMethod = "POST"
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue("no-store", forHTTPHeaderField: "Cache-Control")
        request.httpBody = try JSONEncoder().encode(input)
        return request
    }

    func fetchDepartureRouteFeatures(
        planToken: String, routeID: String, departureAt: Date,
        fetchWeather: Bool, fetchTerrain: Bool = false, requestID: String
    ) async throws -> DepartureRouteFeatures {
        try await fetchDepartureRouteFeatures(DepartureRouteFeaturesRequest(
            planToken: planToken, routeID: routeID, departureAt: departureAt,
            fetchWeather: fetchWeather, fetchTerrain: fetchTerrain, requestID: requestID
        ))
    }

    /// This is the only network request. Missing capabilities and expired plan
    /// references stay local to the caller; never retry by calling energy-preview.
    func fetchDepartureRouteFeatures(_ input: DepartureRouteFeaturesRequest) async throws -> DepartureRouteFeatures {
        try Task.checkCancellation()
        let request = try makeDepartureRouteFeaturesRequest(input)
        let (data, response) = try await session.data(for: request)
        try Task.checkCancellation()
        guard let http = response as? HTTPURLResponse else { throw BackendClientError.invalidResponse }
        switch http.statusCode {
        case 200..<300: break
        case 401: throw BackendClientError.unauthorized
        case 404, 405, 410: throw PowerForecastError.unsupported
        case 400, 422: throw PowerForecastError.invalidInput
        default: throw BackendClientError.httpStatus(http.statusCode)
        }
        guard data.count <= 256 * 1024,
              let result = try? JSONDecoder().decode(DepartureRouteFeatures.self, from: data) else {
            throw PowerForecastError.invalidResponse
        }
        try result.validate(for: input)
        try Task.checkCancellation()
        return result
    }
}
