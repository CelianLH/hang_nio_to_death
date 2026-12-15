import CryptoKit
import Foundation
import SwiftUI

/// A local, editable scenario, not a vehicle specification or a measured tire model.
/// Vehicle and driver parameters stay local during departure forecasts.
struct PowerForecastVehicleSettings: Codable, Equatable, Sendable {
    struct Scope: Hashable, Sendable {
        private static let prefix = "departure.vehicle.v1"
        let storageKey: String

        init(baseURLString: String = "", vehicleID: String? = nil) {
            // Keep tenant paths distinct. Never put an account, token, URL or VIN in defaults keys.
            guard let id = vehicleID?.trimmingCharacters(in: .whitespacesAndNewlines), !id.isEmpty,
                  let url = URLComponents(string: baseURLString.trimmingCharacters(in: .whitespacesAndNewlines)),
                  let scheme = url.scheme?.lowercased(), ["http", "https"].contains(scheme),
                  let host = url.host?.lowercased(), !host.isEmpty,
                  url.user == nil, url.password == nil, url.query == nil, url.fragment == nil
            else {
                storageKey = Self.prefix
                return
            }
            let port = url.port ?? (scheme == "https" ? 443 : 80)
            let path = url.percentEncodedPath.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
            let key = [scheme, host, String(port), path, id].joined(separator: "\u{0}")
            storageKey = Self.prefix + "." + Data(SHA256.hash(data: Data(key.utf8))).base64EncodedString()
        }

        var isVehicleSpecific: Bool { storageKey != Self.prefix }
    }

    enum Climate: String, CaseIterable, Codable, Sendable {
        case auto, off, heat, cool
        var label: String {
            switch self {
            case .auto: return "自动"
            case .off: return "关闭"
            case .heat: return "仅制热"
            case .cool: return "仅制冷"
            }
        }
    }

    enum Roof: String, CaseIterable, Codable, Sendable {
        case none, rack, box
        var label: String {
            switch self {
            case .none: return "无"
            case .rack: return "行李架"
            case .box: return "车顶箱"
            }
        }

        // Editable examples for scenario comparison, never inferred from vehicle or tire names.
        var exampleCdA: Double {
            switch self {
            case .none: return 0
            case .rack: return 0.04
            case .box: return 0.12
            }
        }
    }

    var vehicleName = ""
    var tireLabel = ""
    var massKg = 2200.0
    var passengersKg = 0.0
    var luggageKg = 0.0
    var roof = Roof.none
    var extraCdA = 0.0
    var climateMode = Climate.auto
    // Optional storage lets pre-style profiles load without discarding edits.
    private var savedDrivingStyle: DeparturePhysics.DrivingStyle?
    var drivingStyle: DeparturePhysics.DrivingStyle {
        get { savedDrivingStyle ?? .daily }
        set { savedDrivingStyle = newValue == .daily ? nil : newValue }
    }
    var heatBelowC = 10
    var coolAboveC = 20
    // A personal planning assumption, not a measured tire specification.
    #if NIO_PERSONAL_ROLLING_DEFAULT
    var rollingCoefficient = 0.020
    #else
    var rollingCoefficient = 0.010
    #endif
    var cdAreaM2 = 0.65
    var driveEfficiency = 0.90
    var regenEfficiency = 0.65
    var maxAcceptedRegenKW = 35.0
    var baseAuxKW = 0.5

    // A previous departure's parking duration / preconditioning is not a vehicle property.
    var parkedMinutes: Int?
    var preconditioned = false
    private enum CodingKeys: String, CodingKey {
        case vehicleName, tireLabel, massKg, passengersKg, luggageKg, roof, extraCdA
        case climateMode, heatBelowC, coolAboveC, rollingCoefficient, cdAreaM2
        case savedDrivingStyle = "drivingStyle"
        case driveEfficiency, regenEfficiency, maxAcceptedRegenKW, baseAuxKW
    }

    var payloadKg: Double { passengersKg + luggageKg }

    var summary: String {
        var labels = [vehicleName.isEmpty ? "通用示例" : vehicleName,
                      "载重 \(Self.format(payloadKg)) kg"]
        if roof != .none { labels.append(roof.label) }
        labels.append(drivingStyle.label + "驾驶")
        labels.append("空调" + climateMode.label)
        return labels.joined(separator: " · ")
    }

    var vehicle: PowerForecastVehicle {
        PowerForecastVehicle(
            massKg: massKg, payloadKg: payloadKg, rollingCoefficient: rollingCoefficient,
            cdAreaM2: cdAreaM2, accessoryCdAreaM2: roof == .none ? 0 : extraCdA,
            driveEfficiency: driveEfficiency, regenEfficiency: regenEfficiency,
            maxAcceptedRegenKW: maxAcceptedRegenKW, baseAuxKW: baseAuxKW,
            climateMode: climateMode.rawValue, heatBelowC: Double(heatBelowC), coolAboveC: Double(coolAboveC),
            parkedMinutes: parkedMinutes, preconditioned: preconditioned
        )
    }

    static func load(scope: Scope = Scope(), defaults: UserDefaults = .standard) -> Self {
        guard let data = defaults.data(forKey: scope.storageKey),
              let saved = try? JSONDecoder().decode(Self.self, from: data),
              saved.validationIssue == nil else { return Self() }
        return saved
    }

    enum SaveError: Error { case invalidSettings }

    func save(scope: Scope = Scope(), defaults: UserDefaults = .standard) throws {
        guard validationIssue == nil else { throw SaveError.invalidSettings }
        defaults.set(try JSONEncoder().encode(self), forKey: scope.storageKey)
    }

    // One set of ranges for both typed input and restored profiles. Energies use SI units.
    enum Field: CaseIterable {
        case mass, passengers, luggage, accessory, rolling, drag, drive, regen, regenLimit, auxiliary
        var spec: (title: String, unit: String, range: ClosedRange<Double>,
                   key: WritableKeyPath<PowerForecastVehicleSettings, Double>) {
            switch self {
            case .mass:       return ("整备质量", "kg", 300...8000, \.massKg)
            case .passengers: return ("驾乘人员", "kg", 0...3000, \.passengersKg)
            case .luggage:    return ("行李与附件", "kg", 0...3000, \.luggageKg)
            case .accessory:  return ("附加风阻面积", "m²", 0...3, \.extraCdA)
            case .rolling:    return ("滚阻系数 Crr", "", 0.001...0.06, \.rollingCoefficient)
            case .drag:       return ("原车风阻面积 CdA", "m²", 0.1...5, \.cdAreaM2)
            case .drive:      return ("驱动效率", "", 0.3...1, \.driveEfficiency)
            case .regen:      return ("回收效率", "", 0...1, \.regenEfficiency)
            case .regenLimit: return ("回收功率上限", "kW", 0...400, \.maxAcceptedRegenKW)
            case .auxiliary:  return ("基础用电功率", "kW", 0...20, \.baseAuxKW)
            }
        }
    }

    var validationIssue: String? {
        if vehicleName.count > 32 || tireLabel.count > 80 { return "车型最多 32 个字，轮胎备注最多 80 个字。" }
        for field in Field.allCases {
            let (title, unit, range, key) = field.spec
            guard self[keyPath: key].isFinite, range.contains(self[keyPath: key]) else {
                return "\(title)请填 \(Self.format(range.lowerBound)) 至 \(Self.format(range.upperBound)) \(unit)"
            }
        }
        if payloadKg > 3000 { return "驾乘人员和行李附件合计最多 3000 kg。" }
        if massKg + payloadKg > 8000 { return "整备质量与载重合计最多 8000 kg。" }
        guard (-30...55).contains(heatBelowC), (-25...60).contains(coolAboveC),
              heatBelowC < coolAboveC else { return "制热温度应低于制冷温度。" }
        if let parkedMinutes, !(0...1_000_000).contains(parkedMinutes) {
            return "停车时长请填 0 至 1000000 的整数分钟，或留空。"
        }
        return nil
    }

    static func format(_ value: Double, locale: Locale = .current) -> String {
        value.formatted(.number.locale(locale).grouping(.never).precision(.fractionLength(0...6)))
    }

    /// Accept the device's separator, comma and dot, but never partial parses or grouping.
    static func parse(_ text: String, locale: Locale = .current) -> Double? {
        let input = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !input.isEmpty, input.count <= 32 else { return nil }
        var normalized = ""
        for c in input {
            if let digit = c.wholeNumberValue, digit < 10 {
                normalized += String(digit)
            } else if c == "." || c == "," || String(c) == locale.decimalSeparator {
                normalized += "."
            } else {
                return nil
            }
        }
        guard !normalized.hasSuffix("."), let n = Double(normalized), n.isFinite else { return nil }
        return n
    }

    /// Preserve the unparsed fields while typing. Never save an old numeric value after an invalid edit.
    func applying(_ edits: [Field: String], parking: String) -> Self {
        var result = self
        for (field, text) in edits {
            result[keyPath: field.spec.key] = Self.parse(text) ?? .nan
        }
        let minutes = parking.trimmingCharacters(in: .whitespacesAndNewlines)
        if minutes.isEmpty {
            result.parkedMinutes = nil
        } else {
            result.parkedMinutes = Self.parse(minutes).flatMap { Int(exactly: $0) } ?? -1
        }
        result.vehicleName = vehicleName.trimmingCharacters(in: .whitespacesAndNewlines)
        result.tireLabel = tireLabel.trimmingCharacters(in: .whitespacesAndNewlines)
        return result
    }
}

struct PowerForecastVehicleSettingsView: View {
    private typealias Settings = PowerForecastVehicleSettings
    @Environment(\.dismiss) private var dismiss
    @Binding private var settings: PowerForecastVehicleSettings
    private let scope: PowerForecastVehicleSettings.Scope
    @State private var draft: PowerForecastVehicleSettings
    @State private var edits: [Settings.Field: String] = [:]
    @State private var parking: String
    @State private var saveFailed = false
    @State private var showReset = false

    init(settings: Binding<PowerForecastVehicleSettings>,
         scope: PowerForecastVehicleSettings.Scope = .init()) {
        _settings = settings
        self.scope = scope
        _draft = State(initialValue: settings.wrappedValue)
        _parking = State(initialValue: settings.wrappedValue.parkedMinutes.map { String($0) } ?? "")
    }

    private var candidate: Settings { draft.applying(edits, parking: parking) }

    var body: some View {
        NavigationStack {
            Form {
                vehicleSection
                drivingSection
                loadSection
                climateSection
                advancedSection
                Section {
                    Button("恢复通用示例", role: .destructive) { showReset = true }
                } footer: {
                    Text(scope.isVehicleSpecific
                         ? "保存在本机，仅供当前服务下的这辆车使用。"
                         : "暂未识别车辆，设置保存在本机，供本应用共用。")
                }
            }
            .scrollDismissesKeyboard(.interactively)
            .navigationTitle("车辆与载荷")
            .navigationBarTitleDisplayMode(.inline)
            .safeAreaInset(edge: .bottom) {
                if let issue = candidate.validationIssue {
                    Text(issue).font(.footnote).foregroundStyle(AppPalette.red)
                        .padding().frame(maxWidth: .infinity).background(.bar)
                }
            }
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("取消") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存", action: save).disabled(candidate.validationIssue != nil)
                        .accessibilityIdentifier("route.forecast.vehicle.save")
                }
            }
            .alert("恢复通用示例？", isPresented: $showReset) {
                Button("恢复", role: .destructive) {
                    draft = Settings()
                    edits.removeAll()
                    parking = ""
                }
                Button("取消", role: .cancel) {}
            } message: {
                Text("会清空车型和轮胎备注，保存后生效。")
            }
            .alert("未能保存这组参数，请检查后重试。", isPresented: $saveFailed) {
                Button("好", role: .cancel) {}
            }
        }
    }

    private var vehicleSection: some View {
        Section {
            LabeledContent("车型") {
                TextField("如 ET5 Touring", text: $draft.vehicleName).multilineTextAlignment(.trailing)
            }
            LabeledContent("轮胎") {
                TextField("品牌、型号或前后轮规格", text: $draft.tireLabel, axis: .vertical)
                    .multilineTextAlignment(.trailing)
            }
            numberRow(.mass)
        } header: {
            Text("车辆")
        } footer: {
            Text("车型和轮胎只作本机备注。默认参数是通用示例，并非原厂数据。请按车辆资料填写不含人员和行李的整备质量。")
        }
    }

    private var drivingSection: some View {
        Section {
            Picker("驾驶风格", selection: $draft.drivingStyle) {
                ForEach(DeparturePhysics.DrivingStyle.allCases, id: \.self) { style in
                    Text(style.label).tag(style)
                }
            }
            .pickerStyle(.segmented)
            .accessibilityIdentifier("route.forecast.vehicle.style")
        } header: {
            Text("驾驶风格")
        } footer: {
            Text("仅保存在本机。路段有可靠的行车时间和红绿灯数据时，按驾驶风格估算启停耗电。")
        }
    }

    private var loadSection: some View {
        Section {
            numberRow(.passengers)
            numberRow(.luggage)
            Picker("车顶附件", selection: $draft.roof) {
                ForEach(Settings.Roof.allCases, id: \.self) { option in
                    Text(option.label).tag(option)
                }
            }
            .onChange(of: draft.roof) { _, selection in
                edits.removeValue(forKey: .accessory)
                draft.extraCdA = selection.exampleCdA
            }
            if draft.roof != .none { numberRow(.accessory) }
        } header: {
            Text("载重与风阻")
        } footer: {
            Text(draft.roof == .none
                 ? "驾乘人员包括司机。保存后下次沿用，出发前可按实际人数和行李调整。"
                 : "驾乘人员包括司机。车顶附件的重量计入行李与附件。附加风阻面积为示例，可按实测修改。")
        }
    }

    private var climateSection: some View {
        Group {
            Section {
                Picker("空调", selection: $draft.climateMode) {
                    ForEach(Settings.Climate.allCases, id: \.self) { mode in
                        Text(mode.label).tag(mode)
                    }
                }.pickerStyle(.segmented)
                if draft.climateMode == .auto || draft.climateMode == .heat {
                    Stepper("低于 \(draft.heatBelowC)℃ 制热", value: $draft.heatBelowC,
                            in: -30...min(55, draft.coolAboveC - 1))
                }
                if draft.climateMode == .auto || draft.climateMode == .cool {
                    Stepper("高于 \(draft.coolAboveC)℃ 制冷", value: $draft.coolAboveC,
                            in: max(-25, draft.heatBelowC + 1)...60)
                }
            } header: {
                Text("空调假设")
            } footer: {
                Text("按室外温度估算空调用电，不会控制车辆。")
            }
            Section {
                LabeledContent("停车时长（分钟）") {
                    TextField("未知", text: $parking).keyboardType(.numberPad)
                        .multilineTextAlignment(.trailing)
                }
                Toggle("出发前已调好车内温度", isOn: $draft.preconditioned)
            } header: {
                Text("仅本次预测")
            } footer: {
                Text("不确定停车时长可留空。退出本次预测后，这两项会重置。")
            }
        }
    }

    private var advancedSection: some View {
        Section {
            DisclosureGroup("高级参数") {
                numberRow(.rolling)
                numberRow(.drag)
                numberRow(.drive)
                numberRow(.regen)
                numberRow(.regenLimit)
                numberRow(.auxiliary)
                Text("轮胎名称不会自动换算滚阻。效率按小数填写，如 0.9 表示 90%。基础用电不含空调。")
                    .font(.footnote).foregroundStyle(.secondary)
            }
        }
    }

    private func numberRow(_ field: Settings.Field) -> some View {
        let (title, unit, _, key) = field.spec
        let input = Binding<String>(
            get: { edits[field] ?? Settings.format(draft[keyPath: key]) },
            set: { edits[field] = $0 }
        )
        return LabeledContent(title) {
            TextField(title, text: input)
                .multilineTextAlignment(.trailing)
                .keyboardType(.decimalPad)
                .monospacedDigit()
                .accessibilityLabel(unit.isEmpty ? title : "\(title)，\(unit)")
            if !unit.isEmpty { Text(unit).foregroundStyle(.secondary) }
        }
    }

    private func save() {
        let value = candidate
        do {
            try value.save(scope: scope)
            settings = value
            dismiss()
        } catch {
            saveFailed = true
        }
    }
}
