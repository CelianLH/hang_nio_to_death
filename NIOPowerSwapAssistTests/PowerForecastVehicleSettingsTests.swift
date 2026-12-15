import Foundation
import Testing
@testable import NIOPowerSwapAssist

struct PowerForecastVehicleSettingsTests {
    private typealias Settings = PowerForecastVehicleSettings

    @Test func existingProfilesKeepTheirValuesAndDefaultToDaily() throws {
        var profile = Settings()
        profile.massKg = 2380
        profile.rollingCoefficient = 0.015
        let legacy = try JSONEncoder().encode(profile)
        #expect(!String(decoding: legacy, as: UTF8.self).contains("drivingStyle"))
        let restored = try JSONDecoder().decode(Settings.self, from: legacy)
        #expect(restored.massKg == 2380)
        #expect(restored.rollingCoefficient == 0.015)
        #expect(restored.drivingStyle == .daily)
        for style in DeparturePhysics.DrivingStyle.allCases {
            profile.drivingStyle = style
            let saved = try JSONEncoder().encode(profile)
            let copy = try JSONDecoder().decode(Settings.self, from: saved)
            #expect(copy.drivingStyle == style)
            #expect(copy.vehicle == restored.vehicle)
        }
    }

    @Test func exampleMatchesTheForecastContract() {
        let settings = Settings()
        #expect(settings.validationIssue == nil)
        #if NIO_PERSONAL_ROLLING_DEFAULT
        let expectedRollingCoefficient = 0.020
        #else
        let expectedRollingCoefficient = 0.010
        #endif
        #expect(settings.vehicle == PowerForecastVehicle(
            massKg: 2200, payloadKg: 0, rollingCoefficient: expectedRollingCoefficient, cdAreaM2: 0.65,
            accessoryCdAreaM2: 0, driveEfficiency: 0.9, regenEfficiency: 0.65,
            maxAcceptedRegenKW: 35, baseAuxKW: 0.5, climateMode: "auto",
            heatBelowC: 10, coolAboveC: 20, parkedMinutes: nil, preconditioned: false
        ))
    }

    @Test func requestUsesPayloadAndAccessoryWithoutSendingLocalLabels() throws {
        var profile = Settings()
        profile.vehicleName = "local vehicle name"
        profile.tireLabel = "front and rear private tire notes"
        #expect(profile.vehicle == Settings().vehicle)
        profile.climateMode = .cool
        profile.roof = .rack
        let edited = profile.applying([.passengers: "140", .luggage: "20.5", .accessory: "0,08"], parking: "42")
        #expect(edited.validationIssue == nil)
        #expect(edited.vehicle.payloadKg == 160.5)
        #expect(edited.vehicle.accessoryCdAreaM2 == 0.08)
        #expect(edited.vehicle.climateMode == "cool")
        #expect(edited.vehicle.parkedMinutes == 42)
        let encoded = try JSONEncoder().encode(edited.vehicle)
        let json = try #require(JSONSerialization.jsonObject(with: encoded) as? [String: Any])
        #expect(Set(json.keys) == Set([
            "mass_kg", "payload_kg", "rolling_coefficient", "cd_area_m2", "accessory_cd_area_m2",
            "drive_efficiency", "regen_efficiency", "max_accepted_regen_kw", "base_aux_kw",
            "climate_mode", "heat_below_c", "cool_above_c", "parked_minutes", "preconditioned"
        ]))
        let text = String(decoding: encoded, as: UTF8.self)
        #expect(!text.contains(profile.vehicleName))
        #expect(!text.contains(profile.tireLabel))
        var withoutRoof = edited
        withoutRoof.roof = .none
        #expect(withoutRoof.vehicle.accessoryCdAreaM2 == 0)
    }

    @Test func decimalEditingUsesWholeInputAndDeviceSeparator() {
        for id in ["en_US", "fr_FR", "ar_EG"] {
            let locale = Locale(identifier: id)
            let text = Settings.format(2100.35, locale: locale)
            #expect(Settings.parse(text, locale: locale) == 2100.35)
            #expect(Settings.parse(" 0,009 ", locale: locale) == 0.009)
            #expect(Settings.parse("0.009", locale: locale) == 0.009)
        }
        for input in ["", "9.", "1 23", "2,200.5", "1e2", "nan", "inf", "-5", "0.9x", "12 kg"] {
            #expect(Settings.parse(input) == nil)
        }
    }

    @Test func invalidEditsDoNotReuseThePreviousValue() {
        let initial = Settings()
        for field in Settings.Field.allCases {
            let range = field.spec.range
            var edited = initial
            edited[keyPath: field.spec.key] = range.lowerBound
            #expect(edited.validationIssue == nil)
            edited[keyPath: field.spec.key] = range.upperBound
            #expect(edited.validationIssue == nil)
            edited[keyPath: field.spec.key] = range.upperBound.nextUp
            #expect(edited.validationIssue != nil)
            #expect(initial.applying([field: "bad"], parking: "").validationIssue != nil)
        }
        let overloaded = initial.applying([.mass: "7900", .passengers: "101"], parking: "")
        #expect(overloaded.validationIssue != nil)
        #expect(initial.applying([.passengers: "2000", .luggage: "1001"], parking: "").validationIssue != nil)
        for invalid in ["12.5", "1000001", "1:00", "-1"] {
            #expect(initial.applying([:], parking: invalid).validationIssue != nil)
        }
        var invalidClimate = initial
        invalidClimate.heatBelowC = invalidClimate.coolAboveC
        #expect(invalidClimate.validationIssue != nil)
    }

    @Test func profilesAreScopedAndTripOnlyInputsAreForgotten() throws {
        let suite = "test.forecast.\(UUID().uuidString)"
        let defaults = try #require(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }

        let scope = Settings.Scope(baseURLString: "https://fixture.example/t/a", vehicleID: "test-vehicle")
        let equivalent = Settings.Scope(baseURLString: "https://fixture.example:443/t/a/", vehicleID: "test-vehicle")
        let otherTenant = Settings.Scope(baseURLString: "https://fixture.example/t/b", vehicleID: "test-vehicle")
        let otherCar = Settings.Scope(baseURLString: "https://fixture.example/t/a", vehicleID: "second-vehicle")
        #expect(scope == equivalent)
        #expect(scope.isVehicleSpecific)
        #expect(!scope.storageKey.contains("fixture.example"))
        #expect(!scope.storageKey.contains("test-vehicle"))
        #expect(!Settings.Scope(baseURLString: "https://fixture.example", vehicleID: " ").isVehicleSpecific)
        #expect(!Settings.Scope(baseURLString: "https://fixture.example/?token=bad", vehicleID: "test-vehicle").isVehicleSpecific)

        var profile = Settings()
        profile.vehicleName = "Mock EV"
        profile.tireLabel = "Tire A"
        profile.climateMode = .off
        profile.roof = .box
        profile.extraCdA = 0.14
        var departure = profile
        departure.parkedMinutes = 110
        departure.preconditioned = true
        try departure.save(scope: scope, defaults: defaults)
        #expect(Settings.load(scope: equivalent, defaults: defaults) == profile)
        #expect(Settings.load(scope: otherTenant, defaults: defaults) == Settings())
        #expect(Settings.load(scope: otherCar, defaults: defaults) == Settings())
        #expect(Settings.load(defaults: defaults) == Settings())

        var invalid = profile
        invalid.massKg = 0
        #expect(throws: Settings.SaveError.self) { try invalid.save(scope: scope, defaults: defaults) }
        #expect(Settings.load(scope: scope, defaults: defaults) == profile)
        defaults.set(try JSONEncoder().encode(invalid), forKey: scope.storageKey)
        #expect(Settings.load(scope: scope, defaults: defaults) == Settings())
        defaults.set(Data("broken".utf8), forKey: scope.storageKey)
        #expect(Settings.load(scope: scope, defaults: defaults) == Settings())
    }
}
