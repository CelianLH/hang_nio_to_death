import Foundation

extension PowerForecastVehicle: DepartureVehicleParameters {}

extension DeparturePhysics {
    /// Recheck identity here as well as at the network boundary. The caller's
    /// generation gate must also discard responses after changing plans or settings.
    static func predict(
        features: DepartureRouteFeatures,
        for request: DepartureRouteFeaturesRequest,
        selectedPlan: PlannedRouteOption,
        selectedPlanToken: String?,
        vehicle: PowerForecastVehicle,
        style: DrivingStyle = .daily,
        manualTemperatureC: Double? = nil,
        useForecastWeather: Bool = false,
        useTerrain: Bool = false
    ) throws -> Estimate {
        try features.validate(for: request)
        guard selectedPlanToken == request.planToken,
              selectedPlan.routeID == request.routeID,
              let input = selectedPlan.energyInput, input.isUsable,
              abs(input.distanceM - features.distanceM) <= 0.01,
              abs(input.durationS - features.durationS) <= 0.01 else {
            throw PowerForecastError.mismatchedResponse
        }
        let allowWeather = useForecastWeather && request.fetchWeather && vehicle.climateMode != "off"
        let allowTerrain = useTerrain && request.fetchTerrain
        let steps = features.segments.map { item -> Segment in
            let weather = item.weather.map {
                Weather(validAt: $0.validAt, temperatureC: $0.temperatureC, headwindKph: $0.headwindKph)
            }
            return Segment(
                distanceM: item.distanceM, durationS: item.durationS,
                timing: item.timing == .planned ? .planned : .allocated,
                elevationDeltaM: allowTerrain ? item.elevationDeltaM : nil,
                speedLimitKph: item.speedLimitKph,
                signalCount: item.signalCount, weather: allowWeather ? weather : nil
            )
        }
        let plan = Plan(
            departureAt: request.departureAt, distanceM: features.distanceM, durationS: features.durationS,
            segments: steps, manualTemperatureC: manualTemperatureC, useForecastWeather: allowWeather
        )
        var output = try predict(plan: plan, vehicle: vehicle, style: style)
        // Keep upstream gaps alongside locally discarded (e.g. misaligned)
        // weather. A manual override supplies the missing ambient value.
        for key in features.missingInputs where !output.missingInputs.contains(key) {
            if key == "temperature" && manualTemperatureC != nil { continue }
            output.missingInputs.append(key)
        }
        return output
    }
}
