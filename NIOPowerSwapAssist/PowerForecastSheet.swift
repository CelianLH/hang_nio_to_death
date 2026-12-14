import Foundation
import SwiftUI

/// Only a button in the selected plan owns this sheet. Opening it never sends
/// a route or requests weather. A new plan or account ends the whole session.
struct PowerForecastEntry: View {
    let plan: PlannedRouteOption
    let planRequestID: String?
    let planToken: String?
    @ObservedObject var viewModel: VehicleViewModel
    @State private var presented = false

    private var scope: PowerForecastVehicleSettings.Scope {
        .init(baseURLString: viewModel.baseURLString,
              vehicleID: viewModel.dashboard?.vehicleID ?? viewModel.vehicleProfile?.vehicleID)
    }

    var body: some View {
        Button {
            presented = true
        } label: {
            HStack(spacing: 10) {
                Image(systemName: "bolt.fill").foregroundStyle(AppPalette.blue)
                VStack(alignment: .leading, spacing: 2) {
                    Text("预估耗电").font(.subheadline.weight(.semibold))
                    Text(plan.energyInput?.isUsable != true ? "缺少路线数据，查看原因" : "按所选方案估算，不会发送到车机")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
                Spacer(minLength: 0)
                Image(systemName: "chevron.right").font(.caption).foregroundStyle(.secondary)
            }
            .frame(minHeight: 44)
            .padding(.horizontal, 12)
            .padding(.vertical, 6)
            .background(AppPalette.surface, in: RoundedRectangle(cornerRadius: 12))
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("route.forecast.open")
        .sheet(isPresented: $presented) {
            PowerForecastSheet(plan: plan, token: planToken, scope: scope, fetch: viewModel.fetchDepartureRouteFeatures)
                .id(scope)
        }
        .onChange(of: plan) { presented = false }
        .onChange(of: planRequestID) { presented = false }
        .onChange(of: planToken) { presented = false }
        .onChange(of: scope) { presented = false }
        .onChange(of: viewModel.monitorConfigurationRevision) { presented = false }
    }
}

/// Cancellation is cooperative; a former A response must never satisfy a
/// later A request after the user changed a setting, plan or departure time.
struct PowerForecastRequestGate {
    private var current: UUID?

    init() {}

    mutating func begin() -> UUID {
        let id = UUID()
        current = id
        return id
    }

    mutating func invalidate() { current = nil }
    func accepts(_ id: UUID) -> Bool { current == id }
}

/// A plan token authorizes reading features for a particular planned route.
/// No vehicle settings, driving style, manual temperature or coordinates are
/// encoded in that request. A legacy plan can still be evaluated offline.
struct DeparturePreview: Equatable, Sendable {
    typealias Fetch = @MainActor (DepartureRouteFeaturesRequest) async throws -> DepartureRouteFeatures

    let estimate: DeparturePhysics.Estimate
    let geometrySource: String
    let notice: String?

    static func canLoad(plan: PlannedRouteOption, token: String?) -> Bool {
        guard let routeID = plan.routeID, let token, plan.energyInput?.isUsable == true else { return false }
        return !routeID.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            && !token.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    @MainActor static func calculate(
        plan: PlannedRouteOption, token: String?, departure: Date, nonce: UUID,
        settings: PowerForecastVehicleSettings, manualTemperatureC: Double?,
        weather: Bool, terrain: Bool, fetch: Fetch
    ) async throws -> Self {
        try Task.checkCancellation()
        guard let input = plan.energyInput, input.isUsable else { throw PowerForecastError.missingRouteInput }
        func summary(_ notice: String) throws -> Self {
            let local = DeparturePhysics.Plan(
                departureAt: departure, distanceM: input.distanceM, durationS: input.durationS,
                manualTemperatureC: manualTemperatureC
            )
            let estimate = try DeparturePhysics.predict(plan: local, vehicle: settings.vehicle, style: settings.drivingStyle)
            return Self(estimate: estimate, geometrySource: "nio_summary", notice: notice)
        }

        guard canLoad(plan: plan, token: token), let token, let routeID = plan.routeID else {
            return try summary("本次规划没有分段数据，仅按蔚来路线摘要估算。")
        }
        let online = weather && settings.climateMode != .off && manualTemperatureC == nil
        do {
            let request = try DepartureRouteFeaturesRequest(
                planToken: token, routeID: routeID, departureAt: departure,
                fetchWeather: online, fetchTerrain: terrain, requestID: nonce.uuidString
            )
            let features = try await fetch(request)
            try Task.checkCancellation()
            let estimate = try DeparturePhysics.predict(
                features: features, for: request, selectedPlan: plan, selectedPlanToken: token,
                vehicle: settings.vehicle, style: settings.drivingStyle,
                manualTemperatureC: manualTemperatureC, useForecastWeather: online, useTerrain: terrain
            )
            let source = features.segments.isEmpty ? "nio_summary" : features.geometrySource
            return Self(estimate: estimate, geometrySource: source, notice: nil)
        } catch {
            if Task.isCancelled || error.isTaskCancellation { throw CancellationError() }
            if let backend = error as? BackendClientError, backend == .configurationChanged || backend == .vehicleMismatch {
                throw backend
            }
            // Never display server text containing tokens, and never fall back to
            // the remote energy-preview endpoint. Only locally trusted totals.
            let message: String
            switch error {
            case PowerForecastError.unsupported, PowerForecastError.disabled:
                message = "路线详情暂不可用或已过期，已按摘要估算。可返回重新规划。"
            case let error as URLError where error.code == .notConnectedToInternet:
                message = "当前离线，已按路线摘要估算。"
            case BackendClientError.unauthorized:
                message = "路线服务未通过认证，已按摘要估算。"
            default:
                message = "未取得可核对的路线详情，已按摘要估算。"
            }
            return try summary(message)
        }
    }
}

struct PowerForecastSheet: View {
    private enum Weather: Hashable { case unknown, manual, forecast }
    private enum StateOfEstimate: Equatable {
        case idle
        case loading
        case failed(String)
        case received(DeparturePreview, departure: Date)
    }

    let plan: PlannedRouteOption
    let token: String?
    let scope: PowerForecastVehicleSettings.Scope
    let fetch: DeparturePreview.Fetch

    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var scenePhase
    @FocusState private var typingTemperature: Bool
    @AccessibilityFocusState private var resultFocused: Bool
    @State private var settings: PowerForecastVehicleSettings
    @State private var editingVehicle = false
    @State private var leaveNow = true
    @State private var departure = Date().addingTimeInterval(3_600)
    @State private var weather = Weather.unknown
    @State private var terrain = false
    @State private var degrees = ""
    @State private var state = StateOfEstimate.idle
    @State private var gate = PowerForecastRequestGate()
    @State private var task: Task<Void, Never>?
    @State private var expiresAt: Date?

    init(plan: PlannedRouteOption, token: String?, scope: PowerForecastVehicleSettings.Scope,
         fetch: @escaping DeparturePreview.Fetch) {
        self.token = token
        self.plan = plan
        self.scope = scope
        self.fetch = fetch
        _settings = State(initialValue: PowerForecastVehicleSettings.load(scope: scope))
    }

    private var temperature: Double? {
        guard weather == .manual else { return nil }
        let text = degrees.trimmingCharacters(in: .whitespacesAndNewlines)
            .replacingOccurrences(of: ",", with: ".")
            .replacingOccurrences(of: "−", with: "-")
        guard let value = Double(text), (-65...70).contains(value) else { return nil }
        return value
    }

    private var hasFeatures: Bool { DeparturePreview.canLoad(plan: plan, token: token) }

    private var canFetchWeather: Bool { settings.climateMode != .off && hasFeatures }

    private var loading: Bool {
        if case .loading = state { return true }
        return false
    }

    var body: some View {
        NavigationStack {
            Group {
                if let input = plan.energyInput, input.isUsable {
                    ScrollViewReader { proxy in
                        ScrollView {
                            VStack(spacing: 14) {
                                summary(input).id("forecast.summary")
                                conditions
                                vehicleButton
                            }
                            .padding(16)
                        }
                        .scrollDismissesKeyboard(.interactively)
                        .onChange(of: state) {
                            guard state != .idle else { return }
                            proxy.scrollTo("forecast.summary", anchor: .top)
                            resultFocused = !loading
                        }
                    }
                    .safeAreaInset(edge: .bottom) { actionBar }
                } else {
                    ContentUnavailableView("暂时无法估算", systemImage: "map",
                        description: Text("蔚来路线缺少可核对的行驶里程或行车时长。请返回重新规划，或换一条路线。"))
                }
            }
            .background(AppPalette.canvas.ignoresSafeArea())
            .navigationTitle("预估耗电")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("关闭") { invalidate(); dismiss() }
                }
            }
            .sheet(isPresented: $editingVehicle) {
                PowerForecastVehicleSettingsView(settings: changing($settings), scope: scope)
            }
            .onChange(of: plan) { invalidate() }
            .onChange(of: token) { invalidate() }
            .onChange(of: settings.climateMode) {
                if weather == .forecast && !canFetchWeather { weather = .unknown }
            }
            .onChange(of: scenePhase) {
                if scenePhase == .active {
                    var latest = PowerForecastVehicleSettings.load(scope: scope)
                    // These two assumptions belong to this trip, not the saved profile.
                    latest.parkedMinutes = settings.parkedMinutes
                    latest.preconditioned = settings.preconditioned
                    if latest != settings { invalidate(); settings = latest }
                    expireIfNeeded()
                }
            }
            .task(id: expiresAt) {
                guard let deadline = expiresAt else { return }
                do {
                    try await Task.sleep(for: .seconds(max(0, deadline.timeIntervalSinceNow)))
                    try Task.checkCancellation()
                    expireIfNeeded()
                } catch { /* Dismissed or invalidated. */ }
            }
            .onDisappear { invalidate() }
        }
    }

    private func summary(_ input: PlannedRouteEnergyInput) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            let tag = plan.tagDesc?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            Label(tag.isEmpty ? "所选路线" : tag, systemImage: "map.fill")
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(AppPalette.blue)
            let km = (input.distanceM / 1_000).formatted(.number.precision(.fractionLength(0...2)))
            let duration = Duration.seconds(input.durationS)
                .formatted(.units(allowed: [.hours, .minutes, .seconds], maximumUnitCount: 2))
            Text("\(km) km · 行车 \(duration)").font(.headline).monospacedDigit()
            Divider()
            switch state {
            case .idle:
                Text(hasFeatures ? "点击预估后获取路线详情，由本机计算。车辆设置和驾驶风格不上传。" : "当前路线仅支持在本机按里程和行车时长估算，不含停车补能时间。")
                    .font(.subheadline).foregroundStyle(.secondary)
            case .loading:
                ProgressView("正在预估耗电…").progressViewStyle(.circular)
            case .failed(let message):
                Label(message, systemImage: "exclamationmark.circle")
                    .font(.subheadline).foregroundStyle(AppPalette.amber)
                    .accessibilityFocused($resultFocused)
            case .received(let response, let date):
                PowerForecastResult(preview: response, departure: date, style: settings.drivingStyle,
                                    requestedWeather: weather == .forecast, requestedTerrain: terrain)
                    .accessibilityFocused($resultFocused)
            }
        }
        .nioCard(cornerRadius: 18, padding: 16)
        .accessibilityIdentifier("route.forecast.summary")
    }

    private var conditions: some View {
        VStack(alignment: .leading, spacing: 12) {
            Toggle("现在出发", isOn: changing($leaveNow))
            if !leaveNow {
                DatePicker("出发时间", selection: changing($departure),
                           in: Date.now...Date.now.addingTimeInterval(6 * 86_400))
                Text("使用当前路线，不会按新时间重新规划。")
                    .font(.caption).foregroundStyle(.secondary)
            }
            Divider()
            Label("沿途气温", systemImage: "thermometer.medium").font(.subheadline.weight(.semibold))
            Picker("气温来源", selection: changing($weather)) {
                Text("未知").tag(Weather.unknown)
                Text("手动输入").tag(Weather.manual)
                if canFetchWeather { Text("查预报").tag(Weather.forecast) }
            }
            .pickerStyle(.segmented)
            .accessibilityIdentifier("route.forecast.weather")
            if weather == .manual {
                HStack {
                    TextField("例如 −5", text: changing($degrees))
                        .keyboardType(.numbersAndPunctuation)
                        .focused($typingTemperature)
                        .accessibilityLabel("全程气温，摄氏度")
                    Text("°C").foregroundStyle(.secondary)
                }
                .padding(12)
                .background(AppPalette.canvas, in: RoundedRectangle(cornerRadius: 10))
                if temperature == nil {
                    Text("请输入 −65 至 70 °C 之间的气温。")
                        .font(.caption).foregroundStyle(AppPalette.amber)
                }
            } else if weather == .forecast {
                Text("点「预估耗电」即同意后台把沿途最多 3 处粗略位置（精度 0.1°）和预计时间发给 Open-Meteo 查询气温。")
                    .font(.caption).foregroundStyle(.secondary)
            } else if settings.climateMode == .off {
                Text("空调已关闭，不联网查天气。").font(.caption).foregroundStyle(.secondary)
            } else {
                Text(canFetchWeather ? "不向天气服务发送坐标。气温未知时只给出耗电区间。" : "当前路线无法查询预报，可手动输入气温。")
                    .font(.caption).foregroundStyle(.secondary)
            }
            if hasFeatures {
                Divider()
                Toggle("查询沿途地形", isOn: changing($terrain))
                    .accessibilityIdentifier("route.forecast.terrain")
                Text(terrain
                     ? "点「预估耗电」即同意后台向 AWS 请求沿途所需的 Copernicus 高程图块。数据源可见大致区域与服务端 IP，不发送坐标列表。"
                     : "默认不向地形服务请求图块。")
                    .font(.caption).foregroundStyle(.secondary)
            }
        }
        .tint(AppPalette.blue)
        .nioCard(cornerRadius: 18, padding: 16)
    }

    private var vehicleButton: some View {
        Button {
            typingTemperature = false
            editingVehicle = true
        } label: {
            HStack {
                VStack(alignment: .leading, spacing: 6) {
                    Label("车辆设置", systemImage: "car.fill").font(.headline)
                    Text(settings.summary).font(.subheadline).foregroundStyle(.secondary)
                    Text("按设定值估算，默认参数并非车辆实测值。")
                        .font(.caption).foregroundStyle(.secondary)
                }
                Spacer(minLength: 0)
                Image(systemName: "chevron.right").foregroundStyle(.secondary)
            }
            .nioCard(cornerRadius: 18, padding: 16)
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("route.forecast.vehicle")
    }

    private var actionBar: some View {
        Button {
            if loading { invalidate() } else { calculate() }
        } label: {
            Text(loading ? "取消预估" : "预估耗电")
                .font(.headline)
                .frame(maxWidth: .infinity, minHeight: 44)
        }
        .buttonStyle(.borderedProminent)
        .tint(AppPalette.blue)
        .disabled(!loading && weather == .manual && temperature == nil)
        .accessibilityIdentifier("route.forecast.calculate")
        .padding(.horizontal, 16)
        .padding(.vertical, 10)
        .background(.bar)
    }

    // Invalidate synchronously in the binding, including rapid A → B → A
    // edits which SwiftUI could coalesce into a single rendering pass.
    private func changing<Value: Equatable>(_ source: Binding<Value>) -> Binding<Value> {
        Binding(get: { source.wrappedValue }, set: { value in
            guard value != source.wrappedValue else { return }
            invalidate()
            source.wrappedValue = value
        })
    }

    private func invalidate() {
        gate.invalidate()
        task?.cancel()
        task = nil
        expiresAt = nil
        state = .idle
    }

    private func expireIfNeeded() {
        guard let expiresAt, expiresAt <= .now else { return }
        invalidate()
        state = .failed(leaveNow ? "出发时间已变化，请重新预估。" : "出发时间已过，请选择新的时间。")
    }

    private func calculate() {
        typingTemperature = false
        invalidate()
        let now = Date()
        let start = leaveNow ? now : departure
        guard start >= now else {
            state = .failed("出发时间已过，请选择新的时间。")
            return
        }
        guard weather != .manual || temperature != nil else { return }
        let online = weather == .forecast && canFetchWeather
        let nonce = gate.begin()
        state = .loading
        expiresAt = leaveNow ? now.addingTimeInterval(600) : start
        let profile = settings
        let manual = temperature
        let useTerrain = terrain && hasFeatures
        task = Task { @MainActor in
            do {
                let preview = try await DeparturePreview.calculate(
                    plan: plan, token: token, departure: start, nonce: nonce, settings: profile,
                    manualTemperatureC: manual, weather: online, terrain: useTerrain, fetch: fetch
                )
                guard !Task.isCancelled, gate.accepts(nonce) else { return }
                state = .received(preview, departure: start)
                task = nil
                expireIfNeeded()
            } catch {
                guard !Task.isCancelled, gate.accepts(nonce) else { return }
                invalidate()
                if !error.isTaskCancellation {
                    state = .failed((error as? LocalizedError)?.errorDescription ?? "请核对路线和车辆参数后重试。")
                }
            }
        }
    }
}

private struct PowerForecastResult: View {
    let preview: DeparturePreview
    let departure: Date
    let style: DeparturePhysics.DrivingStyle
    let requestedWeather: Bool
    let requestedTerrain: Bool

    private var response: DeparturePhysics.Estimate { preview.estimate }
    private var routeLabel: String {
        switch preview.geometrySource {
        case "nio_steps_wgs84": return "蔚来分段 · 含路线坐标"
        case "nio_steps": return "蔚来分段 · 无可靠坐标"
        default: return "蔚来路线摘要 · 无分段"
        }
    }

    private func number(_ value: Double) -> String {
        value.formatted(.number.precision(.fractionLength(abs(value) < 1 && value != 0 ? 2 : 1)))
    }

    private var reason: String {
        if response.missingInputs.contains("consistent_eta") { return "行车时长与路段限速不符，请重新规划。" }
        if response.missingInputs.contains("battery_acceptance") { return "缺少电池回收能力数据，无法估算这条下坡路线。" }
        return "路线信息不足，请重新规划或换一条路线。"
    }

    private func coverage(_ share: Double) -> String {
        guard share > 0 else { return "未知" }
        if share >= 1 { return "全程" }
        return "约 " + share.formatted(.percent.precision(.fractionLength(0)))
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            if let notice = preview.notice {
                Label(notice, systemImage: "info.circle").font(.caption).foregroundStyle(AppPalette.amber)
            }
            if response.status == .scenarioEstimate, let low = response.lowKWh, let high = response.highKWh {
                if let estimate = response.estimateKWh {
                    Text("约 \(number(estimate)) kWh")
                        .font(.largeTitle.bold()).monospacedDigit()
                    Text("情景区间 \(number(low))–\(number(high)) kWh").font(.subheadline)
                } else {
                    Text("\(number(low))–\(number(high)) kWh").font(.title.bold()).monospacedDigit()
                    Text("气温数据不全，空调耗电只能按区间估算。")
                        .font(.subheadline).foregroundStyle(.secondary)
                }
                Text("\(departure.formatted(date: .abbreviated, time: .shortened)) 出发 · \(routeLabel)")
                    .font(.caption).foregroundStyle(.secondary)
                if response.estimatedSegmentTimes {
                    Text("分段用时按路线总时长分配，并非实际车速。").font(.caption).foregroundStyle(.secondary)
                }
                weatherLine
                terrainLine
                Text(response.styleApplicable ? "\(style.label)驾驶 · 用于路口启停估算" : "缺少可用的启停信息，驾驶风格未参与计算。")
                    .font(.caption).foregroundStyle(.secondary)
                Text("本机物理估算，未经实车校准。补能请以车机提示为准。")
                    .font(.caption).foregroundStyle(.secondary)
                DisclosureGroup("路段数据覆盖") {
                    LabeledContent("规划用时", value: coverage(response.coverage.plannedTiming))
                    LabeledContent("限速", value: coverage(response.coverage.speedLimits))
                    LabeledContent("红绿灯信息", value: coverage(response.coverage.signals))
                    LabeledContent("地形", value: coverage(response.coverage.elevation))
                    LabeledContent("沿途风速", value: coverage(response.coverage.wind))
                    Text("按有数据的路段里程占比计算。未知不代表为零。")
                        .font(.caption).foregroundStyle(.secondary)
                }.font(.subheadline)
                if let parts = response.breakdown {
                    DisclosureGroup("耗电分项") {
                        component("轮胎滚阻", parts.rollingKWh)
                        component("空气阻力", parts.aeroKWh)
                        component("坡度与回收", parts.gradeKWh)
                        component("路口启停", parts.signalsKWh)
                        component("空调", parts.cabinKWh)
                        component("其他用电", parts.otherKWh)
                    }
                    .font(.subheadline)
                }
            } else {
                Label(reason, systemImage: "exclamationmark.circle")
                    .font(.subheadline).foregroundStyle(AppPalette.amber)
            }
        }
        .accessibilityElement(children: .contain)
    }

    private func component(_ name: String, _ kWh: Double?) -> some View {
        LabeledContent(name, value: kWh.map { "\(number($0)) kWh" } ?? "未知").monospacedDigit()
    }

    @ViewBuilder private var weatherLine: some View {
        if response.temperatureSource == .manual, let temperature = response.temperatureC {
            Text("手动输入 \(number(temperature)) °C").font(.caption).foregroundStyle(.secondary)
        } else if response.temperatureSource == .forecast {
            let value = response.temperatureC.map { "\(number($0)) °C" } ?? "部分时段"
            Link("沿途采样预报 · \(value) · Open-Meteo", destination: URL(string: "https://open-meteo.com/")!)
                .font(.caption)
        } else if requestedWeather {
            Label("未获取到有效气温，可改为手动输入。", systemImage: "cloud.slash")
                .font(.caption).foregroundStyle(AppPalette.amber)
        }
    }

    @ViewBuilder private var terrainLine: some View {
        if response.coverage.elevation > 0 {
            Link("地形：Copernicus DEM GLO-30 · \(coverage(response.coverage.elevation))",
                 destination: URL(string: "https://copernicus-dem-30m.s3.amazonaws.com/readme.html")!)
                .font(.caption)
            Text("约 30 米分辨率的地表高程，可能与桥面、隧道不同。")
                .font(.caption).foregroundStyle(.secondary)
        } else if requestedTerrain {
            Text("地形数据不可用，未计入坡度。").font(.caption).foregroundStyle(AppPalette.amber)
        } else {
            Text("未查询地形，未计入坡度。").font(.caption).foregroundStyle(.secondary)
        }
    }
}
