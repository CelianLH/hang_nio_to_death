import Foundation
import XCTest
@testable import NIOPowerSwapAssist

final class DeparturePhysicsTests: XCTestCase {
    private typealias P = DeparturePhysics
    private let departure = Date(timeIntervalSince1970: 1_800_000_000)
    private let car = PowerForecastVehicle(
        massKg: 2200, payloadKg: 0, rollingCoefficient: 0.010, cdAreaM2: 0.65,
        accessoryCdAreaM2: 0, driveEfficiency: 0.90, regenEfficiency: 0.65,
        maxAcceptedRegenKW: 35, baseAuxKW: 0.5, climateMode: "auto",
        heatBelowC: 10, coolAboveC: 20, parkedMinutes: nil, preconditioned: false
    )

    func testReferenceSummaryParityAndUnavailableWeather() throws {
        var p = P.Plan(departureAt: departure, distanceM: 123456, durationS: 7200)
        let unavailable = try P.predict(plan: p, vehicle: car)
        XCTAssertNil(unavailable.estimateKWh)
        let typical = try XCTUnwrap(unavailable.typicalScenarioKWh)
        XCTAssertGreaterThan(typical, try XCTUnwrap(unavailable.lowKWh))
        XCTAssertLessThan(typical, try XCTUnwrap(unavailable.highKWh))
        XCTAssertNil(unavailable.breakdown?.cabinKWh)
        XCTAssertEqual(try XCTUnwrap(unavailable.lowKWh), 12.024241290404024, accuracy: 1e-9)
        XCTAssertEqual(try XCTUnwrap(unavailable.highKWh), 28.091983378157156, accuracy: 1e-9)
        XCTAssertTrue(unavailable.missingInputs.contains("road_geometry"))
        XCTAssertFalse(unavailable.styleApplicable)
        XCTAssertEqual(unavailable.coverage.plannedTiming, 0)

        // Synthetic Rust v1 baseline, not selected from real trip records.
        let references: [(Double, Double, Double, Double)] = [
            (12, 13.680848036451032, 12.024241290404024, 18.091983378157156),
            (-10, 19.00083078447772, 15.976241290404024, 24.755481799135254),
            (35, 16.480835324470696, 14.040241290404024, 21.787952869404357)
        ]
        for (ambient, point, low, high) in references {
            p.manualTemperatureC = ambient
            let a = try P.predict(plan: p, vehicle: car)
            XCTAssertFalse(a.calibrated)
            XCTAssertEqual(try XCTUnwrap(a.estimateKWh), point, accuracy: 1e-9)
            XCTAssertEqual(try XCTUnwrap(a.typicalScenarioKWh), point, accuracy: 1e-9)
            XCTAssertEqual(try XCTUnwrap(a.lowKWh), low, accuracy: 1e-9)
            XCTAssertEqual(try XCTUnwrap(a.highKWh), high, accuracy: 1e-9)
            for style in P.DrivingStyle.allCases {
                XCTAssertEqual(try P.predict(plan: p, vehicle: car, style: style), a)
            }
        }
    }

    private func roadPlan() -> P.Plan {
        let weather = P.Weather(validAt: departure.addingTimeInterval(300), temperatureC: 15, headwindKph: 0)
        let row = P.Segment(distanceM: 10000, durationS: 600, timing: .planned,
                            elevationDeltaM: 0, speedLimitKph: 90, signalCount: 8, weather: weather)
        return P.Plan(departureAt: departure, distanceM: 10000, durationS: 600,
                      segments: [row], useForecastWeather: true)
    }

    func testStyleOnlyChangesStopLossAndNeverAddsWaitingTime() throws {
        let p = roadPlan()
        let daily = try P.predict(plan: p, vehicle: car)
        XCTAssertEqual(daily, try P.predict(plan: p, vehicle: car, style: .daily))
        XCTAssertTrue(daily.styleApplicable)
        let point = try XCTUnwrap(daily.estimateKWh)
        let signal = try XCTUnwrap(daily.breakdown?.signalsKWh)
        XCTAssertEqual(point, 1.3721251302062516, accuracy: 1e-9)
        XCTAssertEqual(signal, 0.2015155402894029, accuracy: 1e-9)
        XCTAssertEqual(try XCTUnwrap(daily.breakdown?.otherKWh), 0.5 * 600 / 3600, accuracy: 1e-9)
        for style in [P.DrivingStyle.smooth, .aggressive] {
            let result = try P.predict(plan: p, vehicle: car, style: style)
            let delta = try XCTUnwrap(result.estimateKWh) - point
            XCTAssertTrue(style == .smooth ? delta < 0 : delta > 0)
            XCTAssertEqual(delta, try XCTUnwrap(result.breakdown?.signalsKWh) - signal, accuracy: 1e-9)
            var a = result.breakdown, b = daily.breakdown
            a?.signalsKWh = nil
            b?.signalsKWh = nil
            XCTAssertEqual(a, b)
        }
        XCTAssertEqual(P.brakeRecoveryJ(60 * 3600, 10, 21600) / 3600, 45, accuracy: 1e-9)
    }

    func testNoInventedStopsOrEstimatedSpeedChanges() throws {
        var p = roadPlan()
        p.segments[0].timing = .allocated
        let approximate = try P.predict(plan: p, vehicle: car)
        XCTAssertTrue(approximate.estimatedSegmentTimes)
        XCTAssertFalse(approximate.styleApplicable)
        XCTAssertNil(approximate.breakdown?.signalsKWh)
        XCTAssertEqual(approximate.coverage.plannedTiming, 0)
        XCTAssertEqual(approximate, try P.predict(plan: p, vehicle: car, style: .aggressive))
        p.segments[0].timing = .planned
        for count: Int? in [nil, 0] {
            p.segments[0].signalCount = count
            let a = try P.predict(plan: p, vehicle: car, style: .smooth)
            XCTAssertFalse(a.styleApplicable)
            XCTAssertEqual(a, try P.predict(plan: p, vehicle: car, style: .aggressive))
            XCTAssertEqual(a.breakdown?.signalsKWh == nil, count == nil)
            XCTAssertEqual(a.coverage.signals, count == nil ? 0 : 1)
        }
    }

    func testNearestHourTemperatureStaysOnSampledSegments() throws {
        for shift in [0.0, 840.0] {
            let start = departure.addingTimeInterval(shift)
            let checkpoints = [0: 0.0, 15: 10_800.0, 29: 21_600.0]
            let segments: [P.Segment] = (0..<30).map { index in
                .init(distanceM: 18_300, durationS: 720, timing: .allocated,
                      weather: checkpoints[index].map {
                          .init(validAt: departure.addingTimeInterval($0), temperatureC: -5, headwindKph: nil)
                      })
            }
            let p = P.Plan(departureAt: start, distanceM: 549_000, durationS: 21_600,
                           segments: segments, useForecastWeather: true)
            let r = try P.predict(plan: p, vehicle: car)
            XCTAssertEqual(r.coverage.temperature, 0.1, accuracy: 1e-12)
            XCTAssertEqual(r.coverage.wind, 0)
            XCTAssertNil(r.estimateKWh)
        }
    }

    func testNearestHourBoundaryDoesNotWidenProjectedWindGate() throws {
        var p = roadPlan()
        let midpoint = departure.addingTimeInterval(300)
        p.segments[0].weather = .init(validAt: midpoint.addingTimeInterval(-1800),
                                     temperatureC: 2, headwindKph: 25)
        let boundary = try P.predict(plan: p, vehicle: car)
        XCTAssertEqual(boundary.coverage.temperature, 1)
        XCTAssertEqual(boundary.coverage.wind, 0)
        p.segments[0].weather?.validAt = midpoint.addingTimeInterval(1801)
        let outside = try P.predict(plan: p, vehicle: car)
        XCTAssertEqual(outside.coverage.temperature, 0)
        XCTAssertEqual(outside.coverage.wind, 0)
        p.manualTemperatureC = 18
        XCTAssertEqual(try P.predict(plan: p, vehicle: car).temperatureSource, .manual)
    }

    func testCoverageUsesTimeForClimateAndDistanceForRoadInputs() throws {
        var p = roadPlan()
        p.segments = [
            .init(distanceM: 2500, durationS: 300, timing: .planned, elevationDeltaM: 2,
                  weather: .init(validAt: departure, temperatureC: 22, headwindKph: -8)),
            .init(distanceM: 7500, durationS: 300, timing: .allocated,
                  weather: .init(validAt: departure.addingTimeInterval(8000), temperatureC: -20, headwindKph: 80))
        ]
        let partial = try P.predict(plan: p, vehicle: car)
        XCTAssertEqual(partial.coverage.temperature, 0.5)
        XCTAssertEqual(partial.coverage.wind, 0.25)
        XCTAssertEqual(partial.coverage.plannedTiming, 0.25)
        XCTAssertEqual(partial.coverage.elevation, 0.25)
        XCTAssertEqual(partial.temperatureSource, .forecast)
        XCTAssertNil(partial.temperatureC)
        XCTAssertNil(partial.estimateKWh)
        p.useForecastWeather = false
        let disabled = try P.predict(plan: p, vehicle: car)
        XCTAssertEqual(disabled.coverage.temperature, 0)
        XCTAssertEqual(disabled.coverage.wind, 0)
        p.manualTemperatureC = 15
        let manual = try P.predict(plan: p, vehicle: car)
        XCTAssertEqual(manual.coverage.temperature, 1)
        XCTAssertEqual(manual.temperatureSource, .manual)
        XCTAssertNotNil(manual.estimateKWh)
    }

    func testGradeRecoveryAndInvalidPlans() throws {
        var p = roadPlan()
        p.segments[0].signalCount = 0
        p.segments[0].elevationDeltaM = 50
        let hill = try P.predict(plan: p, vehicle: car)
        XCTAssertEqual(try XCTUnwrap(hill.breakdown?.gradeKWh),
                       2200 * 9.80665 * 50 / 0.9 / 3_600_000, accuracy: 1e-9)
        p.segments[0].elevationDeltaM = -500
        XCTAssertEqual(try P.predict(plan: p, vehicle: car).status, .insufficientData)
        p.segments[0].speedLimitKph = 40
        XCTAssertTrue(try P.predict(plan: p, vehicle: car).missingInputs.contains("consistent_eta"))
        p.segments[0].durationS = .nan
        XCTAssertThrowsError(try P.predict(plan: p, vehicle: car))
    }

    func testAdapterRejectsAnotherPlanTokenRouteTotalsOrOldNonce() throws {
        let token = String(repeating: "a", count: 64)
        let instant = try XCTUnwrap(ISO8601DateFormatter().date(from: "2026-12-14T10:00:00Z"))
        func request(_ nonce: String) throws -> DepartureRouteFeaturesRequest {
            try DepartureRouteFeaturesRequest(planToken: token, routeID: "r-1", departureAt: instant,
                                              fetchWeather: false, requestID: nonce)
        }
        func selected(_ id: String, _ distance: Double) throws -> PlannedRouteOption {
            let object: [String: Any] = [
                "route_id": id, "energy_input": ["distance_m": distance, "duration_s": 1200.0]
            ]
            return try JSONDecoder().decode(PlannedRouteOption.self, from: JSONSerialization.data(withJSONObject: object))
        }
        let json = """
        {
          "request_id":"req-1", "route_id":"r-1", "departure_at":"2026-12-14T10:00:00Z",
          "distance_m":18000, "duration_s":1200,
          "segments":[{"distance_m":18000,"duration_s":1200,"timing":"allocated"}],
          "missing_inputs":["elevation","temperature","wind","traffic_lights","road_speed_limits"],
          "geometry_source":"nio_steps", "terrain_source":"unavailable", "weather_source":"unavailable"
        }
        """
        let features = try JSONDecoder().decode(DepartureRouteFeatures.self, from: Data(json.utf8))
        func calculate(_ id: String = "r-1", _ distance: Double = 18000,
                       _ planToken: String? = nil, _ nonce: String = "req-1") throws -> P.Estimate {
            try P.predict(features: features, for: request(nonce), selectedPlan: selected(id, distance),
                          selectedPlanToken: planToken ?? token, vehicle: car, manualTemperatureC: 17)
        }
        let result = try calculate()
        XCTAssertTrue(result.estimatedSegmentTimes)
        XCTAssertNotNil(result.estimateKWh)
        XCTAssertFalse(result.missingInputs.contains("temperature"))
        XCTAssertThrowsError(try calculate("r-2"))
        XCTAssertThrowsError(try calculate("r-1", 19000))
        XCTAssertThrowsError(try calculate("r-1", 18000, "other-plan"))
        XCTAssertThrowsError(try calculate("r-1", 18000, token, "req-2"))
    }

    func testAdapterRejectsUnrequestedTerrainAndDropsRevokedTerrainKeepingConsentedWind() throws {
        let key = "synthetic-plan"
        let request = try DepartureRouteFeaturesRequest(planToken: key, routeID: "r-1", departureAt: departure,
                                                         fetchWeather: true, fetchTerrain: true, requestID: "a")
        let refused = try DepartureRouteFeaturesRequest(planToken: key, routeID: "r-1", departureAt: departure,
                                                         fetchWeather: true, fetchTerrain: false, requestID: "a")
        let selected = try JSONDecoder().decode(PlannedRouteOption.self, from: Data("""
        {"route_id":"r-1","energy_input":{"distance_m":10000,"duration_s":600}}
        """.utf8))
        let format = ISO8601DateFormatter()
        let data = Data("""
        {
          "request_id":"a", "route_id":"r-1", "departure_at":"\(format.string(from: departure))",
          "distance_m":10000, "duration_s":600,
          "segments":[{"distance_m":10000, "duration_s":600, "timing":"planned", "elevation_delta_m":75,
            "weather":{"valid_at":"\(format.string(from: departure.addingTimeInterval(300)))",
                       "headwind_kph":20, "temperature_c":-10}}],
          "missing_inputs":["traffic_lights","road_speed_limits"],
          "geometry_source":"nio_steps_wgs84","terrain_source":"copernicus_dem","weather_source":"open_meteo"
        }
        """.utf8)
        let features = try JSONDecoder().decode(DepartureRouteFeatures.self, from: data)
        func apply(_ input: DepartureRouteFeaturesRequest, weather: Bool, terrain: Bool) throws -> P.Estimate {
            try P.predict(features: features, for: input, selectedPlan: selected, selectedPlanToken: key,
                          vehicle: car, manualTemperatureC: 18, useForecastWeather: weather, useTerrain: terrain)
        }
        XCTAssertThrowsError(try apply(refused, weather: true, terrain: true))
        let active = try apply(request, weather: true, terrain: true)
        let revoked = try apply(request, weather: true, terrain: false)
        let offline = try apply(request, weather: false, terrain: false)
        XCTAssertEqual(active.coverage.elevation, 1)
        XCTAssertNil(revoked.breakdown?.gradeKWh)
        XCTAssertEqual(revoked.coverage.elevation, 0)
        XCTAssertTrue(revoked.missingInputs.contains("elevation"))
        XCTAssertEqual(revoked.coverage.wind, 1)
        XCTAssertEqual(revoked.temperatureSource, .manual)
        XCTAssertEqual(revoked.temperatureC, 18)
        XCTAssertEqual(revoked.breakdown?.cabinKWh, 0)
        XCTAssertEqual(offline.coverage.wind, 0)
        XCTAssertGreaterThan(try XCTUnwrap(revoked.estimateKWh), try XCTUnwrap(offline.estimateKWh))
    }
}
