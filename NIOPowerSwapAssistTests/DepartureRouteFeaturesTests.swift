import Foundation
import Testing
@testable import NIOPowerSwapAssist

struct DepartureRouteFeaturesTests {
    private func input(weather: Bool = false, terrain: Bool = false) throws -> DepartureRouteFeaturesRequest {
        let time = try #require(ISO8601DateFormatter().date(from: "2026-12-14T10:00:00Z"))
        return try DepartureRouteFeaturesRequest(
            planToken: "opaque", routeID: "plan-a", departureAt: time.addingTimeInterval(0.8),
            fetchWeather: weather, fetchTerrain: terrain, requestID: "req-a"
        )
    }

    private func client(_ fixture: String) throws -> BackendClient {
        let config = try BackendConfiguration(
            baseURLString: "https://\(fixture).example.invalid/test/", apiKey: String(repeating: "x", count: 32)
        )
        let session = URLSessionConfiguration.ephemeral
        session.protocolClasses = [DepartureFeaturesStub.self]
        return BackendClient(configuration: config, session: URLSession(configuration: session))
    }

    @Test func optionalTokenCannotBreakPlanning() throws {
        for value in ["", #","forecast_plan_token":null"#, #","forecast_plan_token":123"#,
                      #","forecast_plan_token":"  ""#, #","forecast_plan_token":"opaque""#] {
            let body = "{\"plans\":[{\"route_id\":\"plan-a\"}]\(value)}"
            let result = try JSONDecoder().decode(PlanRouteOutcome.self, from: Data(body.utf8))
            #expect(result.plans.first?.routeID == "plan-a")
            #expect(result.forecastPlanToken == (value.contains("opaque") ? "opaque" : nil))
        }
    }

    @Test func allowlistContainsOnlyPlanReferenceTimeNonceAndProviderChoices() throws {
        let backend = try client("ok")
        defer { backend.session.invalidateAndCancel() }
        let request = try backend.makeDepartureRouteFeaturesRequest(input(weather: true))
        #expect(request.httpMethod == "POST")
        #expect(request.url?.path == "/test/api/v1/vehicle/route/forecast-inputs")
        #expect(request.url?.query == nil)
        #expect(request.value(forHTTPHeaderField: "Authorization") == "Bearer \(backend.configuration.apiKey)")
        #expect(request.value(forHTTPHeaderField: "Cache-Control") == "no-store")
        let data = try #require(request.httpBody)
        let body = try #require(try JSONSerialization.jsonObject(with: data) as? [String: Any])
        #expect(Set(body.keys) == Set(["plan_token", "departure_at", "route_id", "request_id",
                                      "fetch_weather", "fetch_terrain"]))
        #expect(body["plan_token"] as? String == "opaque")
        #expect(body["departure_at"] as? String == "2026-12-14T10:00:00Z")
        #expect(body["fetch_weather"] as? Bool == true)
        #expect(body["fetch_terrain"] as? Bool == false)
        #expect(throws: PowerForecastError.invalidInput) {
            _ = try DepartureRouteFeaturesRequest(planToken: "  ", routeID: "plan-a",
                departureAt: Date(), fetchWeather: false, requestID: "req-a")
        }
    }

    @Test func authenticatesAndMatchesInstantsRatherThanLocalDateText() async throws {
        let backend = try client("ok")
        defer { backend.session.invalidateAndCancel() }
        let result = try await backend.fetchDepartureRouteFeatures(input(weather: true, terrain: true))
        let row = try #require(result.segments.first)
        #expect(row.weather?.temperatureC == 0)
        #expect(row.elevationDeltaM == -10)
        #expect(row.signalCount == nil)
        #expect(row.timing == .allocated)
        #expect(row.isHighway == true)
    }

    @Test func rejectUnrelatedInvalidAndUnconsentedData() throws {
        let raw = DepartureFeaturesStub.valid
        func check(_ body: String, _ request: DepartureRouteFeaturesRequest) throws {
            let value = try JSONDecoder().decode(DepartureRouteFeatures.self, from: Data(body.utf8))
            try value.validate(for: request)
        }
        let request = try input(weather: true, terrain: true)
        for (old, new) in [("req-a","req-b"), ("plan-a","plan-b"), ("18:00:00", "18:01:00")] {
            #expect(throws: PowerForecastError.mismatchedResponse) {
                try check(raw.replacingOccurrences(of: old, with: new), request)
            }
        }
        try check(raw.replacingOccurrences(of: "10:10:00", with: "09:10:00"), request)
        for (old, new) in [("10:10:00", "09:09:59"), ("-10", "-9000"),
                           ("\"temperature_c\":0", "\"temperature_c\":71"), ("18000.0", "18100.0")] {
            #expect(throws: PowerForecastError.invalidResponse) {
                try check(raw.replacingOccurrences(of: old, with: new), request)
            }
        }
        #expect(throws: PowerForecastError.invalidResponse) { try check(raw, input(terrain: true)) }
        #expect(throws: PowerForecastError.invalidResponse) { try check(raw, input(weather: true)) }
    }

    @Test func summaryAndLegacyServerDoNotInitiateRemoteEstimation() async throws {
        let backend = try client("summary")
        let old = try client("legacy")
        defer { backend.session.invalidateAndCancel(); old.session.invalidateAndCancel() }
        let result = try await backend.fetchDepartureRouteFeatures(input())
        #expect(result.segments.isEmpty)
        await #expect(throws: PowerForecastError.unsupported) {
            _ = try await old.fetchDepartureRouteFeatures(input())
        }
    }

    @Test func cancelledRequestDoesNotUseAResponse() async throws {
        let backend = try client("summary")
        let request = try input()
        defer { backend.session.invalidateAndCancel() }
        let task = Task {
            withUnsafeCurrentTask { $0?.cancel() }
            return try await backend.fetchDepartureRouteFeatures(request)
        }
        await #expect(throws: CancellationError.self) { _ = try await task.value }
    }
}

private final class DepartureFeaturesStub: URLProtocol, @unchecked Sendable {
    static let valid = """
    {"request_id":"req-a","route_id":"plan-a","departure_at":"2026-12-14T18:00:00.000+08:00",
     "distance_m":18000,"duration_s":1200,"missing_inputs":["traffic_lights"],
     "geometry_source":"nio_steps_wgs84","weather_source":"open_meteo","terrain_source":"copernicus_dem",
     "segments":[{"distance_m":18000.0,"duration_s":1200,"timing":"allocated","is_highway":true,
     "elevation_delta_m":-10,"speed_limit_kph":80,"signal_count":null,
     "weather":{"valid_at":"2026-12-14T10:10:00Z","temperature_c":0}}]}
    """
    static let summary = """
    {"request_id":"req-a","route_id":"plan-a","departure_at":"2026-12-14T10:00:00Z",
     "distance_m":18000,"duration_s":1200,"missing_inputs":["road_geometry"],"segments":[],
     "geometry_source":"nio_summary","weather_source":"unavailable","terrain_source":"unavailable"}
    """

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
    override func stopLoading() {}
    override func startLoading() {
        guard let url = request.url, request.httpMethod == "POST",
              url.path == "/test/api/v1/vehicle/route/forecast-inputs",
              request.value(forHTTPHeaderField: "Authorization") == "Bearer " + String(repeating: "x", count: 32)
        else {
            client?.urlProtocol(self, didFailWithError: URLError(.badURL))
            return
        }
        let status = url.host == "legacy.example.invalid" ? 404 : 200
        guard let http = HTTPURLResponse(url: url, statusCode: status, httpVersion: nil, headerFields: nil) else {
            client?.urlProtocol(self, didFailWithError: URLError(.badServerResponse))
            return
        }
        let body = url.host == "ok.example.invalid" ? Self.valid : Self.summary
        client?.urlProtocol(self, didReceive: http, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: Data(body.utf8))
        client?.urlProtocolDidFinishLoading(self)
    }
}
