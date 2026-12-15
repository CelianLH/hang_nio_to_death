// Local, departure-only, uncalibrated scenarios. No vehicle, history, network or clock access.
// The adapter supplies the application's PowerForecastVehicle; no settings are uploaded.
import Foundation

protocol DepartureVehicleParameters: Sendable {
    var massKg: Double { get }
    var payloadKg: Double { get }
    var rollingCoefficient: Double { get }
    var cdAreaM2: Double { get }
    var accessoryCdAreaM2: Double { get }
    var driveEfficiency: Double { get }
    var regenEfficiency: Double { get }
    var maxAcceptedRegenKW: Double { get }
    var baseAuxKW: Double { get }
    var climateMode: String { get }
    var heatBelowC: Double { get }
    var coolAboveC: Double { get }
    var parkedMinutes: Int? { get }
    var preconditioned: Bool { get }
}

enum DeparturePhysics {
    enum DrivingStyle: String, CaseIterable, Codable, Hashable, Sendable {
        case smooth, daily, aggressive

        var label: String {
            switch self {
            case .smooth: return "平顺"
            case .daily: return "日常"
            case .aggressive: return "偏激进"
            }
        }
    }

    enum Timing: Sendable {
        case planned       // verified ETA for this segment, including traffic delays
        case allocated     // e.g. ETA split according to length, not observed speed
    }

    struct Weather: Sendable {
        // Forecast validity, NOT the time the provider response was fetched.
        var validAt: Date
        var temperatureC: Double?
        var headwindKph: Double? // projected on road direction; tailwind is negative
    }

    struct Segment: Sendable {
        var distanceM: Double
        var durationS: Double
        var timing: Timing
        var elevationDeltaM: Double? = nil // smoothed signed change, not absolute elevation
        var speedLimitKph: Double? = nil  // explicit only, never inferred from flags
        var signalCount: Int? = nil       // explicit only; nil is not zero
        var weather: Weather? = nil
    }

    struct Plan: Sendable {
        var departureAt: Date
        var distanceM: Double
        var durationS: Double             // driving ETA, excluding charging
        var segments: [Segment] = []      // ordered; empty means summary only
        var manualTemperatureC: Double? = nil
        var useForecastWeather = false    // consent at calculation time
    }

    struct Breakdown: Equatable, Sendable {
        var rollingKWh = 0.0
        var aeroKWh = 0.0
        var gradeKWh: Double?             // signed delta from flat, includes recovery
        var signalsKWh: Double?           // net kinetic stop/restart losses only
        var cabinKWh: Double?
        var otherKWh = 0.0                // base auxiliaries excluding cabin
    }

    /// Usable fractions, not confidence scores. Cabin weather is weighted by
    /// time; road attributes and projected wind by distance. Zero signal count
    /// is evidence of no lights; absent counts are not evidence of zero.
    struct Coverage: Equatable, Sendable {
        var elevation = 0.0
        var temperature = 0.0
        var wind = 0.0
        var speedLimits = 0.0
        var signals = 0.0
        var plannedTiming = 0.0
    }

    struct Estimate: Equatable, Sendable {
        var coverage = Coverage()
        enum Status: Sendable { case scenarioEstimate, insufficientData }
        enum TemperatureSource: Sendable { case manual, forecast, unavailable }
        var status = Status.insufficientData
        var estimateKWh: Double?
        // The baseline scenario is useful even with assumed cabin load; it
        // must not be mistaken for estimateKWh with complete climate inputs.
        var typicalScenarioKWh: Double?
        var lowKWh: Double?
        var highKWh: Double?
        var breakdown: Breakdown?
        var missingInputs: [String] = []
        var temperatureSource = TemperatureSource.unavailable
        var temperatureC: Double?
        var estimatedSegmentTimes = false
        var styleApplicable = false
        let calibrated = false
    }

    enum InputError: Error { case route, vehicle, climate, segment, totals }

    static func predict(
        plan: Plan, vehicle: any DepartureVehicleParameters, style: DrivingStyle = .daily
    ) throws -> Estimate {
        try validate(plan, vehicle)
        let summary = plan.segments.isEmpty
        var segments = summary
            ? [Segment(distanceM: plan.distanceM, durationS: plan.durationS, timing: .planned)]
            : plan.segments
        var output = Estimate()
        var elapsed = 0.0
        var weightedTemperature = 0.0
        var hasTemperature = false
        var missingTemperature = false
        var inconsistentETA = false
        for index in segments.indices {
            let step = segments[index]
            // The provider attaches the nearest hourly temperature to this
            // segment only. It may be up to 30 min from the midpoint, even
            // on a short segment. Do not copy that sample to adjacent segments.
            let midpoint = plan.departureAt.addingTimeInterval(elapsed + step.durationS / 2)
            var weather: Weather?
            if plan.useForecastWeather, vehicle.climateMode != "off", let w = step.weather {
                let offset = abs(w.validAt.timeIntervalSince(midpoint))
                let temperature = plan.manualTemperatureC == nil && offset <= 1_800
                    ? w.temperatureC.flatMap { (-65...70).contains($0) ? $0 : nil } : nil
                // Projected wind is a separate route input. Keep its existing validity gate.
                let wind = offset <= min(3600, step.durationS / 2 + 1)
                    ? w.headwindKph.flatMap { (-220...220).contains($0) ? $0 : nil } : nil
                if temperature != nil || wind != nil {
                    weather = Weather(validAt: w.validAt, temperatureC: temperature, headwindKph: wind)
                }
            }
            segments[index].weather = weather
            if let t = plan.manualTemperatureC ?? weather?.temperatureC {
                weightedTemperature += step.durationS * t
                hasTemperature = true
            } else {
                missingTemperature = true
            }
            elapsed += step.durationS
            if step.timing == .allocated {
                output.estimatedSegmentTimes = true
                // A share of route ETA cannot establish approach speed at a stop.
                if (step.signalCount ?? 0) > 0 { segments[index].signalCount = nil }
            } else {
                if (step.signalCount ?? 0) > 0 { output.styleApplicable = true }
                if let limit = step.speedLimitKph, step.distanceM * 3.6 > limit * (step.durationS + 1) {
                    inconsistentETA = true
                }
            }
        }
        let totalDistance = segments.reduce(0.0) { $0 + $1.distanceM }
        func distanceFraction(_ usable: (Segment) -> Bool) -> Double {
            segments.reduce(0.0) { $0 + (usable($1) ? $1.distanceM : 0) } / totalDistance
        }
        output.coverage.elevation = distanceFraction { $0.elevationDeltaM != nil }
        output.coverage.speedLimits = distanceFraction { $0.speedLimitKph != nil }
        output.coverage.signals = distanceFraction { $0.signalCount != nil }
        output.coverage.wind = distanceFraction { $0.weather?.headwindKph != nil }
        output.coverage.plannedTiming = summary ? 0 : distanceFraction { $0.timing == .planned }
        let coveredSeconds = segments.reduce(0.0) { sum, segment in
            sum + (plan.manualTemperatureC != nil || segment.weather?.temperatureC != nil ? segment.durationS : 0)
        }
        output.coverage.temperature = coveredSeconds / elapsed
        if hasTemperature {
            output.temperatureSource = plan.manualTemperatureC == nil ? .forecast : .manual
            if !missingTemperature { output.temperatureC = weightedTemperature / elapsed }
        }
        if summary { output.missingInputs.append("road_geometry") }
        if output.estimatedSegmentTimes { output.missingInputs.append("segment_timing") }
        if segments.contains(where: { $0.speedLimitKph == nil }) { output.missingInputs.append("road_speed_limits") }
        if segments.contains(where: { $0.elevationDeltaM == nil }) { output.missingInputs.append("elevation") }
        if segments.contains(where: { $0.signalCount == nil }) { output.missingInputs.append("traffic_lights") }
        if missingTemperature { output.missingInputs.append("temperature") }
        if segments.contains(where: { $0.weather?.headwindKph == nil }) { output.missingInputs.append("wind") }
        if inconsistentETA {
            output.missingInputs.append("consistent_eta")
            return output
        }
        func run(_ scenario: Scenario) -> (energy: Double, parts: Breakdown) {
            simulate(vehicle, segments, plan.manualTemperatureC, style, scenario)
        }
        let typical = run(.typical)
        guard typical.energy > 0 else {
            // A net descent is not a promise of usable charge without pack data.
            output.missingInputs.append("battery_acceptance")
            return output
        }
        let favorable = run(.favorable).energy
        let demanding = run(.demanding).energy
        output.status = .scenarioEstimate
        output.lowKWh = max(0, min(favorable, typical.energy, demanding))
        output.highKWh = max(favorable, typical.energy, demanding)
        output.breakdown = typical.parts
        output.typicalScenarioKWh = typical.energy
        if typical.parts.cabinKWh != nil { output.estimateKWh = typical.energy }
        return output
    }

    private static func validate(_ p: Plan, _ v: any DepartureVehicleParameters) throws {
        guard p.departureAt.timeIntervalSince1970.isFinite,
              (1...10_000_000).contains(p.distanceM), (1...604_800).contains(p.durationS),
              p.distanceM / p.durationS * 3.6 <= 250, p.segments.count <= 256 else {
            throw InputError.route
        }
        guard (300...8_000).contains(v.massKg), (0...3_000).contains(v.payloadKg),
              v.massKg + v.payloadKg <= 8_000, (0.001...0.06).contains(v.rollingCoefficient),
              (0.1...5).contains(v.cdAreaM2), (0...3).contains(v.accessoryCdAreaM2),
              (0.3...1).contains(v.driveEfficiency), (0...1).contains(v.regenEfficiency),
              (0...400).contains(v.maxAcceptedRegenKW), (0...20).contains(v.baseAuxKW) else {
            throw InputError.vehicle
        }
        guard ["auto", "heat", "cool", "off"].contains(v.climateMode),
              (-30...55).contains(v.heatBelowC), (-25...60).contains(v.coolAboveC),
              v.heatBelowC < v.coolAboveC, (0...1_000_000).contains(v.parkedMinutes ?? 0),
              (-65...70).contains(p.manualTemperatureC ?? 0) else {
            throw InputError.climate
        }
        if p.segments.isEmpty { return }
        var distance = 0.0, duration = 0.0
        for s in p.segments {
            guard (0.01...10_000_000).contains(s.distanceM), (0.01...604_800).contains(s.durationS),
                  s.distanceM / s.durationS * 3.6 <= 250,
                  (1...250).contains(s.speedLimitKph ?? 1),
                  abs(s.elevationDeltaM ?? 0) <= 0.25 * s.distanceM,
                  (0...1000).contains(s.signalCount ?? 0) else { throw InputError.segment }
            distance += s.distanceM
            duration += s.durationS
        }
        guard abs(distance - p.distanceM) <= max(1, p.distanceM * 0.001),
              abs(duration - p.durationS) <= max(1, p.durationS * 0.001) else { throw InputError.totals }
    }

    private struct Scenario: Sendable {
        var rolling, speed, missingWind, stopProbability, regenPower, climate, unknown: Double
        static let favorable = Scenario(rolling: 0.93, speed: 1, missingWind: -8,
            stopProbability: 0.25, regenPower: 1, climate: 0.8, unknown: 0)
        static let typical = Scenario(rolling: 1, speed: 1, missingWind: 0,
            stopProbability: 0.5, regenPower: 1, climate: 1, unknown: 0.5)
        static let demanding = Scenario(rolling: 1.12, speed: 1.20, missingWind: 8,
            stopProbability: 0.75, regenPower: 0, climate: 1.2, unknown: 1)
    }

    private static let cabinCapKW = 5.0

    private static func exposure(_ delta: Double) -> Double {
        let x = max(0, delta)
        return x <= 2 ? x * x / 4 : x - 1
    }

    private static func climateLoad(_ vehicle: any DepartureVehicleParameters, _ t: Double)
        -> (heat: Double, cool: Double) {
        let heat = exposure(vehicle.heatBelowC - t)
        let cool = exposure(t - vehicle.coolAboveC)
        switch vehicle.climateMode {
        case "heat": return (heat, 0)
        case "cool": return (0, cool)
        case "auto": return (heat, cool)
        default: return (0, 0)
        }
    }

    // Integrate min(cap, steady + boost*exp(-t/tau)), once per departure.
    private static func climateKWh(_ steady: Double, _ boost: Double, _ elapsed: Double, _ dt: Double) -> Double {
        let tau = 720.0
        if steady >= cabinCapKW { return cabinCapKW * dt / 3600 }
        let clipped = boost > cabinCapKW - steady
            ? max(0, min(dt, tau * log(boost / (cabinCapKW - steady)) - elapsed)) : 0
        let rest = dt - clipped
        let tail = boost * tau * exp(-(elapsed + clipped) / tau) * (-expm1(-rest / tau))
        return (cabinCapKW * clipped + steady * rest + tail) / 3600
    }

    // Integrate a linearly falling regen power trace clipped at pack acceptance.
    static func brakeRecoveryJ(_ availableJ: Double, _ durationS: Double, _ capW: Double) -> Double {
        guard availableJ > 0, durationS > 0, capW > 0 else { return 0 }
        let peak = 2 * availableJ / durationS
        if peak <= capW { return availableJ }
        return durationS * capW * (1 - capW / (2 * peak))
    }

    // Style affects only possible per-stop kinetic losses. Daily matches the
    // Rust v1 baseline. No stops are synthesized from flags, speed or turn count.
    private static func stopLossJ(
        _ style: DrivingStyle, _ mass: Double, _ v: any DepartureVehicleParameters,
        _ speed: Double, _ distance: Double, _ time: Double, _ count: Int, _ capW: Double
    ) -> Double {
        guard count > 0 else { return 0 }
        // Scenario assumptions, not measured driver behavior or an EV control policy.
        let deceleration: Double
        let conversionLossScale: Double
        switch style {
        case .smooth: (deceleration, conversionLossScale) = (1.15, 0.75)
        case .daily: (deceleration, conversionLossScale) = (1.6, 1)
        case .aggressive: (deceleration, conversionLossScale) = (2.25, 1.25)
        }
        let n = Double(count)
        let approach = min(speed, sqrt(deceleration * distance / n), deceleration * time / (2 * n))
        let kinetic = 0.5 * mass * approach * approach
        let recovered = brakeRecoveryJ(kinetic * v.regenEfficiency, approach / deceleration, capW)
        // Alter the conversion loss, never the kinetic work itself or the trip total.
        let draw = kinetic / v.driveEfficiency
        return draw + (conversionLossScale - 1) * (draw - kinetic) - recovered
    }

    private static func simulate(
        _ v: any DepartureVehicleParameters, _ steps: [Segment],
        _ manualTemperature: Double?, _ style: DrivingStyle, _ s: Scenario
    ) -> (Double, Breakdown) {
        let mass = v.massKg + v.payloadKg
        let area = v.cdAreaM2 + v.accessoryCdAreaM2
        let cap = v.maxAcceptedRegenKW * 1000 * s.regenPower
        let soak = v.preconditioned ? 0 : (v.parkedMinutes.map { -expm1(-Double($0) / 90) } ?? s.unknown)
        let start = manualTemperature ?? steps.first?.weather?.temperatureC
        let initialKW = start.map { t -> Double in
            let load = climateLoad(v, t)
            return (load.heat + load.cool) * 0.20 * soak * s.climate
        } ?? 30 * soak * s.unknown

        let joulesPerKWh = 3_600_000.0
        var b = Breakdown()
        var cabin = 0.0, elapsed = 0.0
        var knownCabin = true
        for step in steps {
            let d = step.distanceM, dt = step.durationS
            let stops = Double(step.signalCount ?? 0) * s.stopProbability
            let limit = (step.speedLimitKph ?? 250) / 3.6
            // ETA includes expected waiting. Do not add it to auxiliary time again.
            let moving = max(dt - min(stops * 15, 0.35 * dt), d / limit)
            let speed = min(d / moving * s.speed, limit)
            let wind = step.weather?.headwindKph ?? s.missingWind
            let airSpeed = max(0, speed + wind / 3.6)
            let roll = mass * 9.80665 * v.rollingCoefficient * s.rolling * d
            let drag = 0.5 * 1.225 * area * airSpeed * airSpeed * d
            let flat = roll + drag
            b.rollingKWh += roll / v.driveEfficiency / joulesPerKWh
            b.aeroKWh += drag / v.driveEfficiency / joulesPerKWh

            var remainingW = cap
            if let delta = step.elevationDeltaM {
                let wheel = flat + mass * 9.80665 * delta
                // An allocated ETA can conflict with a lower local limit.
                // Never credit more recovery time than the segment budget.
                let brakeSeconds = min(dt, moving)
                let recoveredW = min(max(0, -wheel) * v.regenEfficiency / brakeSeconds, cap)
                remainingW -= recoveredW
                let change = (max(0, wheel) - flat) / v.driveEfficiency - recoveredW * brakeSeconds
                b.gradeKWh = (b.gradeKWh ?? 0) + change / joulesPerKWh
            }
            if let count = step.signalCount {
                let loss = stopLossJ(style, mass, v, speed, d, moving, count, remainingW)
                b.signalsKWh = (b.signalsKWh ?? 0) + stops * loss / joulesPerKWh
            }
            if v.climateMode != "off" {
                if let t = manualTemperature ?? step.weather?.temperatureC {
                    let load = climateLoad(v, t)
                    let steadyKW = (0.13 * load.heat + 0.09 * load.cool) * s.climate
                    cabin += climateKWh(steadyKW, initialKW, elapsed, dt)
                } else {
                    knownCabin = false
                    cabin += cabinCapKW * s.unknown * dt / 3600
                }
            }
            elapsed += dt
        }
        b.cabinKWh = knownCabin ? cabin : nil
        b.otherKWh = v.baseAuxKW * elapsed / 3600
        let traction = b.rollingKWh + b.aeroKWh + (b.gradeKWh ?? 0) + (b.signalsKWh ?? 0)
        return (traction + cabin + b.otherKWh, b)
    }
}
