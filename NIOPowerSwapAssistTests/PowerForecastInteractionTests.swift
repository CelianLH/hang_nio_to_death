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

    @Test func onlyExplicitWeatherOptInUsesCoarsePlannedPoints() throws {
        let plan = try JSONDecoder().decode(PlannedRouteOption.self, from: Data("""
        {
          "route_id":"public-test-route",
          "energy_input":{"distance_m":280000,"duration_s":14400},
          "poi_list":[
            {"name":"A","latitude":10.041,"longitude":20.024,"station_type":"orig"},
            {"name":"Non-driving suggestion","latitude":17.314,"longitude":27.241,"station_type":"candidate"},
            {"name":"Via","latitude":11.224,"longitude":21.262,"station_type":"waypoint"},
            {"name":"B","latitude":12.026,"longitude":22.013,"station_type":"dest"}
          ],
          "charge_stations":[],
          "steps":[]
        }
        """.utf8))
        #expect(PowerForecastSamples.make(plan: plan, enabled: false).isEmpty)
        let samples = PowerForecastSamples.make(plan: plan, enabled: true)
        #expect(samples.count == 3)
        #expect(samples.map(\.latitude) == [10, 11.2, 12])
        #expect(samples.map(\.longitude) == [20, 21.3, 22])
    }
}
