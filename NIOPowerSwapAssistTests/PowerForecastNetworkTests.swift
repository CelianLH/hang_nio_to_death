import Foundation
import Testing
@testable import NIOPowerSwapAssist

struct PowerForecastNetworkTests {
    private func plan(_ metadata: String) throws -> PlannedRouteOption {
        let json = """
        {"route_id":"plan-1","drive_distance_desc":"999 km","drive_duration_desc":"3小时",
         "plan_duration_desc":"5小时30分钟","energy_input":\(metadata),
         "poi_list":[{"name":"Not in request","latitude":10.04321,"longitude":20.06789}]}
        """
        return try JSONDecoder().decode(PlannedRouteOption.self, from: Data(json.utf8))
    }

    private func input(
        plan selected: PlannedRouteOption? = nil,
        mode: String = "auto",
        temperature: Double? = nil,
        fetchWeather: Bool = false,
        points: [PowerForecastWeatherPoint] = []
    ) throws -> PowerForecastRequest {
        let vehicle = PowerForecastVehicle(
            massKg: 2200, payloadKg: 0, rollingCoefficient: 0.010, cdAreaM2: 0.65,
            accessoryCdAreaM2: 0, driveEfficiency: 0.9, regenEfficiency: 0.65,
            maxAcceptedRegenKW: 35, baseAuxKW: 0.5, climateMode: mode,
            heatBelowC: 10, coolAboveC: 20, parkedMinutes: nil, preconditioned: false
        )
        let departure = try #require(ISO8601DateFormatter().date(from: "2026-12-14T10:12:00Z"))
        let route = try selected ?? plan(#"{"distance_m":123456.7,"duration_s":7200}"#)
        return try PowerForecastRequest(
            requestID: "estimate-1", departureAt: departure, plan: route, vehicle: vehicle,
            temperatureC: temperature, fetchWeather: fetchWeather, points: points
        )
    }

    private func client(_ fixture: String) throws -> BackendClient {
        let config = try BackendConfiguration(
            baseURLString: "https://\(fixture).example.invalid/t/demo/", apiKey: String(repeating: "f", count: 32)
        )
        let session = URLSessionConfiguration.ephemeral
        session.protocolClasses = [PowerForecastStub.self]
        return BackendClient(configuration: config, session: URLSession(configuration: session))
    }

    @Test func plansWithoutExactDrivingDataRemainUsableForSendingOnly() throws {
        let old = try JSONDecoder().decode(PlannedRouteOption.self, from: Data(#"{"route_id":"old"}"#.utf8))
        #expect(old.energyInput == nil)
        for metadata in ["null", "{}", #"{"distance_m":"123 km","duration_s":7200}"#,
                         #"{"distance_m":123,"duration_s":0}"#, #"{"distance_m":10000,"duration_s":1}"#] {
            let route = try plan(metadata)
            #expect(route.routeID == "plan-1")
            #expect(route.poiList.count == 1)
            #expect(route.energyInput == nil)
            #expect(throws: PowerForecastError.missingRouteInput) { _ = try input(plan: route) }
        }
    }

    @Test func authenticatedPreviewUsesNumericDrivingTotalsAndOmitsPrivateRouteData() throws {
        let backend = try client("success")
        defer { backend.session.invalidateAndCancel() }
        let request = try backend.makePowerForecastRequest(input(temperature: 12))
        #expect(request.httpMethod == "POST")
        #expect(request.url?.path == "/t/demo/api/v1/vehicle/route/energy-preview")
        #expect(request.url?.query == nil)
        #expect(request.value(forHTTPHeaderField: "Authorization") == "Bearer \(backend.configuration.apiKey)")
        #expect(request.value(forHTTPHeaderField: "Content-Type") == "application/json")
        #expect(request.value(forHTTPHeaderField: "Cache-Control") == "no-store")
        let body = try #require(request.httpBody)
        let object = try #require(try JSONSerialization.jsonObject(with: body) as? [String: Any])
        #expect(Set(object.keys) == Set(["request_id", "departure_at", "route", "vehicle", "weather"]))
        #expect(object["departure_at"] as? String == "2026-12-14T10:12:00Z")
        let route = try #require(object["route"] as? [String: Any])
        #expect(Set(route.keys) == Set(["route_id", "source", "distance_m", "duration_s", "segments"]))
        #expect(route["distance_m"] as? Double == 123456.7)
        #expect(route["duration_s"] as? Int == 7200)
        #expect(route["source"] as? String == "nio_summary")
        #expect((route["segments"] as? [Any])?.isEmpty == true)
        let vehicle = try #require(object["vehicle"] as? [String: Any])
        #expect(vehicle["max_accepted_regen_kw"] as? Int == 35)
        #expect(vehicle["accessory_cd_area_m2"] as? Int == 0)
        let weather = try #require(object["weather"] as? [String: Any])
        #expect(weather["temperature_c"] as? Int == 12)
        #expect(weather["fetch_weather"] as? Bool == false)
        #expect((weather["points"] as? [Any])?.isEmpty == true)
        #expect(!String(decoding: body, as: UTF8.self).contains("Not in request"))
    }

    @Test func transportDropsPointsOnManualOverrideNoConsentOrClimateOff() throws {
        let point = PowerForecastWeatherPoint(latitude: 10.04321, longitude: 20.06789, offsetS: 600)
        let online = try input(fetchWeather: true, points: [point])
        #expect(online.weather.fetchWeather)
        #expect(online.weather.points == [PowerForecastWeatherPoint(latitude: 10, longitude: 20.1, offsetS: 600)])
        let others = [
            try input(temperature: 0, fetchWeather: true, points: [point]),
            try input(mode: "off", fetchWeather: true, points: [point]),
            try input(points: [point])
        ]
        for request in others {
            #expect(!request.weather.fetchWeather)
            #expect(request.weather.points.isEmpty)
            let json = String(decoding: try JSONEncoder().encode(request), as: UTF8.self)
            #expect(!json.contains("latitude"))
            #expect(!json.contains("longitude"))
        }
        #expect(others[0].weather.temperatureC == 0)
        #expect(throws: PowerForecastError.invalidInput) { _ = try input(fetchWeather: true) }
        #expect(throws: PowerForecastError.invalidInput) { _ = try input(temperature: .nan) }
        #expect(throws: PowerForecastError.invalidInput) {
            _ = try input(fetchWeather: true, points: [point, .init(latitude: 10, longitude: 20, offsetS: 50)])
        }
    }

    @Test func idlessRouteAcceptsAnOptedInForecastAndParsesFractionalTimes() async throws {
        let route = try JSONDecoder().decode(PlannedRouteOption.self, from: Data(
            #"{"energy_input":{"distance_m":123456.7,"duration_s":7200}}"#.utf8
        ))
        let backend = try client("online")
        defer { backend.session.invalidateAndCancel() }
        let request = try input(plan: route, fetchWeather: true, points: [
            .init(latitude: 10, longitude: 20, offsetS: 0)
        ])
        #expect(request.route.routeID == nil)
        let response = try await backend.fetchPowerForecast(request)
        #expect(response.routeID == nil)
        #expect(response.weatherSource == "open_meteo")
        #expect(response.weatherFetchedAt != nil)
    }

    private func fetch(_ fixture: String) async throws -> PowerForecastResponse {
        let backend = try client(fixture)
        defer { backend.session.invalidateAndCancel() }
        return try await backend.fetchPowerForecast(input(temperature: fixture == "success" ? 12 : nil))
    }

    @Test func rangeOnlyAndInsufficientDataAreNotTreatedAsZero() async throws {
        let success = try await fetch("success")
        #expect(success.status == .scenarioEstimate)
        #expect(success.estimateKWh == 22)
        #expect(success.breakdown?.cabinKWh == 0)
        #expect(success.breakdown?.gradeKWh == nil)
        #expect(success.weatherFetchedAt == nil)
        let range = try await fetch("range")
        #expect(range.status == .scenarioEstimate)
        #expect(range.estimateKWh == nil)
        #expect(range.lowKWh == 18)
        #expect(range.highKWh == 30)
        #expect(range.temperatureC == nil)
        #expect(range.missingInputs.contains("temperature"))
        let insufficient = try await fetch("insufficient")
        #expect(insufficient.status == .insufficientData)
        #expect(insufficient.lowKWh == nil)
        #expect(insufficient.breakdown == nil)
    }

    @Test func unavailableMalformedAndUnrelatedRepliesAreDistinct() async throws {
        let cases: [(String, PowerForecastError)] = [
            ("disabled", .disabled), ("legacy", .unsupported), ("nostatus", .invalidResponse),
            ("unknown", .invalidResponse), ("noid", .invalidResponse), ("reversed", .invalidResponse),
            ("stale", .mismatchedResponse), ("wrongroute", .mismatchedResponse),
            ("wrongtime", .mismatchedResponse)
        ]
        for (fixture, expected) in cases {
            await #expect(throws: expected) { _ = try await fetch(fixture) }
        }
        await #expect(throws: BackendClientError.unauthorized) { _ = try await fetch("unauthorized") }
    }
}

/// Per-host fixtures keep parallel tests isolated; no outbound network or real credentials.
private final class PowerForecastStub: URLProtocol, @unchecked Sendable {
    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
    override func stopLoading() {}

    override func startLoading() {
        guard let url = request.url, let fixture = url.host?.components(separatedBy: ".").first,
              request.httpMethod == "POST", url.path == "/t/demo/api/v1/vehicle/route/energy-preview" else {
            client?.urlProtocol(self, didFailWithError: URLError(.badURL))
            return
        }
        let (code, body) = Self.reply(fixture)
        guard let response = HTTPURLResponse(url: url, statusCode: code, httpVersion: nil, headerFields: nil) else {
            client?.urlProtocol(self, didFailWithError: URLError(.badServerResponse))
            return
        }
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: Data(body.utf8))
        client?.urlProtocolDidFinishLoading(self)
    }

    private static func reply(_ fixture: String) -> (Int, String) {
        let base = """
        {"request_id":"estimate-1","route_id":"plan-1","departure_at":"2026-12-14T18:12:00.000+08:00",
         "route_source":"nio_summary","calibrated":false,
        """
        let estimate = """
        "status":"scenario_estimate","low_kwh":18,"high_kwh":30,"estimate_kwh":22,
        "breakdown":{"aero_kwh":12,"rolling_kwh":9,"grade_kwh":null,"signals_kwh":null,"cabin_kwh":0,"other_kwh":1},
        "weather_source":"manual","temperature_c":12,"weather_fetched_at":null,"missing_inputs":["elevation"]}
        """
        let success = base + estimate
        switch fixture {
        case "success": return (200, success)
        case "online":
            return (200, success
                .replacingOccurrences(of: #""plan-1""#, with: "null")
                .replacingOccurrences(of: "manual", with: "open_meteo")
                .replacingOccurrences(of: #""weather_fetched_at":null"#,
                                      with: #""weather_fetched_at":"2026-12-14T10:00:00.123Z""#))
        case "range":
            return (200, base + """
            "status":"scenario_estimate","low_kwh":18,"high_kwh":30,"estimate_kwh":null,
            "breakdown":{"rolling_kwh":9,"aero_kwh":12,"cabin_kwh":null,"other_kwh":1},
            "weather_source":"unavailable","temperature_c":null,"missing_inputs":["temperature"]}
            """)
        case "insufficient":
            return (200, base + """
            "status":"insufficient_data","breakdown":null,"weather_source":"unavailable",
            "missing_inputs":["consistent_eta"]}
            """)
        case "disabled": return (404, #"{"error":"departure_forecast_disabled","message":"disabled"}"#)
        case "legacy": return (404, "not found")
        case "unauthorized": return (401, "")
        case "nostatus": return (200, success.replacingOccurrences(of: "status", with: "other"))
        case "unknown": return (200, success.replacingOccurrences(of: "scenario_estimate", with: "unknown"))
        case "noid": return (200, success.replacingOccurrences(of: "request_id", with: "other"))
        case "reversed": return (200, success.replacingOccurrences(of: "30,", with: "8,"))
        case "stale": return (200, success.replacingOccurrences(of: "estimate-1", with: "estimate-2"))
        case "wrongroute": return (200, success.replacingOccurrences(of: "plan-1", with: "plan-2"))
        case "wrongtime": return (200, success.replacingOccurrences(of: "18:12:00", with: "18:13:00"))
        default: return (500, "unexpected fixture")
        }
    }
}
