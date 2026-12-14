import Foundation
import Testing
@testable import NIOPowerSwapAssist

struct PowerForecastInteractionTests {
    @Test func staleResponsesStayInvalidEvenWhenReturningToFirstRoute() {
        var gate = PowerForecastRequestGate()
        let first = gate.begin()
        gate.invalidate()
        let second = gate.begin()
        gate.invalidate()
        let third = gate.begin()
        #expect(!gate.accepts(first))
        #expect(!gate.accepts(second))
        #expect(gate.accepts(third))
        gate.invalidate()
        #expect(!gate.accepts(third))
    }

    private func fixture() throws -> PlannedRouteOption {
        try JSONDecoder().decode(PlannedRouteOption.self, from: Data("""
        {
          "route_id":"test-route",
          "energy_input":{"distance_m":280000,"duration_s":14400},
          "poi_list":[], "charge_stations":[], "steps":[]
        }
        """.utf8))
    }

    @MainActor @Test func legacyPlanStaysOfflineAndUsesManualTemperature() async throws {
        let plan = try fixture()
        let result = try await DeparturePreview.calculate(
            plan: plan, token: nil, departure: Date(), nonce: UUID(), settings: .init(),
            manualTemperatureC: 12, weather: true, terrain: true
        ) { _ in
            Issue.record("Legacy plans must not request additional data")
            throw URLError(.badServerResponse)
        }
        #expect(result.estimate.temperatureSource == .manual)
        #expect(result.estimate.temperatureC == 12)
        #expect(result.estimate.estimateKWh != nil)
        #expect(result.estimate.coverage.elevation == 0)
        #expect(result.estimate.coverage.speedLimits == 0)
        #expect(!result.estimate.styleApplicable)
        #expect(result.geometrySource == "nio_summary")
    }

    @MainActor @Test func failedEnrichmentKeepsOnlyTrustedTotals() async throws {
        let plan = try fixture()
        let nonce = UUID()
        let token = UUID().uuidString
        var attempted = false
        let result = try await DeparturePreview.calculate(
            plan: plan, token: token, departure: Date(), nonce: nonce, settings: .init(),
            manualTemperatureC: nil, weather: false, terrain: true
        ) { request in
            attempted = true
            #expect(request.requestID == nonce.uuidString)
            #expect(request.routeID == plan.routeID)
            #expect(request.planToken == token)
            #expect(!request.fetchWeather && request.fetchTerrain)
            throw PowerForecastError.unsupported
        }
        #expect(attempted)
        #expect(result.notice != nil)
        #expect(result.estimate.temperatureC == nil)
        #expect(result.estimate.estimateKWh == nil)
        #expect(result.estimate.lowKWh != nil && result.estimate.highKWh != nil)
        #expect(result.estimate.coverage.elevation == 0)
    }

    @MainActor @Test func cancelledRequestNeverFallsBackAndManualOverridesWeather() async throws {
        do {
            _ = try await DeparturePreview.calculate(
                plan: try fixture(), token: UUID().uuidString, departure: Date(), nonce: UUID(), settings: .init(),
                manualTemperatureC: 18, weather: true, terrain: false
            ) { request in
                #expect(!request.fetchWeather && !request.fetchTerrain)
                throw URLError(.cancelled)
            }
            Issue.record("Cancellation must not publish a summary")
        } catch is CancellationError {
            // Expected.
        }
    }
}
