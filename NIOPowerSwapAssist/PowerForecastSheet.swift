import Foundation
import SwiftUI

/// The planner enriches only its selected route and shares that request with
/// the details sheet. It never sends anything to the vehicle.
struct InitialRouteForecastLoad {
    let departure: Date
    let result: Task<DeparturePreview, Error>
}
struct PowerForecastEntry: View {
    let plan: PlannedRouteOption
    let planRequestID: String?
    let planToken: String?
    let scope: PowerForecastVehicleSettings.Scope
    let fetch: DeparturePreview.Fetch
    @AppStorage private var profileData: Data
    @State private var presented = false
    @State private var cached: CachedBaseline?
    @State private var onlineKey: OnlineKey?
    @State private var initialLoad: InitialRouteForecastLoad?
    @State private var onlinePreview: DeparturePreview?

    private struct OnlineKey: Equatable {
        let baseline: BaselineKey
        let routeID: String?
        let requestID: String?
        let token: String?
    }

    private var currentOnlineKey: OnlineKey {
        OnlineKey(baseline: baselineKey, routeID: plan.routeID, requestID: planRequestID, token: planToken)
    }

    private var canEnrich: Bool {
        PowerForecastRouteDataDefaults.enabled && DeparturePreview.canLoad(plan: plan, token: planToken)
    }

    private var freshLoad: InitialRouteForecastLoad? {
        guard onlineKey == currentOnlineKey, let initialLoad,
              Date().timeIntervalSince(initialLoad.departure) < 600 else { return nil }
        return initialLoad
    }

    private var enriched: DeparturePreview? { freshLoad == nil ? nil : onlinePreview }

    private struct BaselineKey: Equatable {
        let scope: PowerForecastVehicleSettings.Scope
        let input: PlannedRouteEnergyInput?
        let profileData: Data
    }
    private struct CachedBaseline {
        let key: BaselineKey
        let value: DeparturePreview?
    }

    init(plan: PlannedRouteOption, planRequestID: String?, planToken: String?,
         scope: PowerForecastVehicleSettings.Scope, fetch: @escaping DeparturePreview.Fetch) {
        self.plan = plan
        self.planRequestID = planRequestID
        self.planToken = planToken
        self.scope = scope
        self.fetch = fetch
        _profileData = AppStorage(wrappedValue: Data(), scope.storageKey)
    }

    private var baselineKey: BaselineKey {
        BaselineKey(scope: scope, input: plan.energyInput, profileData: profileData)
    }

    private func refreshBaseline() {
        let key = baselineKey
        guard cached?.key != key else { return }
        let settings = PowerForecastVehicleSettings.load(scope: scope)
        let estimate = try? DeparturePreview.localSummary(plan: plan, departure: .now, settings: settings)
        cached = CachedBaseline(key: key, value: estimate)
    }

    @MainActor private func enrichSelection() async {
        let key = currentOnlineKey
        onlineKey = key
        onlinePreview = nil
        initialLoad = nil
        guard canEnrich, !Task.isCancelled else { return }
        let start = Date()
        let route = plan
        let token = planToken
        let profile = PowerForecastVehicleSettings.load(scope: scope)
        let fetch = fetch
        let result = Task { @MainActor in
            try await DeparturePreview.calculate(
                plan: route, token: token, departure: start, nonce: UUID(),
                settings: profile, manualTemperatureC: nil, weather: true, terrain: true, fetch: fetch
            )
        }
        initialLoad = InitialRouteForecastLoad(departure: start, result: result)
        let value = await withTaskCancellationHandler {
            try? await result.value
        } onCancel: { result.cancel() }
        guard !Task.isCancelled, onlineKey == key else { return }
        onlinePreview = value
        if value == nil { initialLoad = nil }
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 9) {
            Label("典型耗电", systemImage: "bolt.fill")
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(AppPalette.blue)
            let baseline = cached?.key == baselineKey ? cached?.value : nil
            if let estimate = (enriched ?? baseline)?.estimate,
               let typical = estimate.typicalScenarioKWh, let high = estimate.highKWh {
                Text("约 \(Self.energy(typical)) kWh")
                    .font(.title2.bold()).monospacedDigit()
                    .foregroundStyle(.primary)
                    .accessibilityIdentifier("route.forecast.baseline")
                Text("保守用电预算 \(Self.energy(high)) kWh")
                    .font(.subheadline.weight(.semibold)).monospacedDigit()
                    .accessibilityIdentifier("route.forecast.baseline.budget")
                if let estimate = enriched?.estimate {
                    let climate = estimate.temperatureSource == .forecast
                        ? "气温覆盖 \(Self.percent(estimate.coverage.temperature))" : "未计入预报气温"
                    let terrain = estimate.coverage.elevation > 0
                        ? "地形覆盖 \(Self.percent(estimate.coverage.elevation))" : "未计入坡度"
                    Text("\(climate) · \(terrain)")
                        .font(.caption).foregroundStyle(.secondary)
                    if let notice = enriched?.notice {
                        Text(notice).font(.caption).foregroundStyle(.secondary)
                    }
                } else if freshLoad != nil {
                    ProgressView("正在补充天气与地形…").controlSize(.small)
                        .font(.caption)
                } else {
                    Text("按路线摘要估算，未计天气和坡度。")
                        .font(.caption).foregroundStyle(.secondary)
                }
                Text("预算不含到站余量。").font(.caption).foregroundStyle(.secondary)
            } else {
                Text(plan.energyInput?.isUsable == true && cached?.key != baselineKey
                     ? "正在估算…" : "暂时无法估算")
                    .font(.subheadline).foregroundStyle(.secondary)
            }
            Button {
                presented = true
            } label: {
                Label("调整条件与查看依据", systemImage: "slider.horizontal.3")
                    .font(.subheadline.weight(.semibold))
                    .frame(minHeight: 44, alignment: .leading)
            }
            .buttonStyle(.plain)
            .foregroundStyle(AppPalette.blue)
            .accessibilityIdentifier("route.forecast.open")
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(14)
        .background(AppPalette.surface, in: RoundedRectangle(cornerRadius: 15))
        .overlay {
            RoundedRectangle(cornerRadius: 15)
                .strokeBorder(AppPalette.blue.opacity(0.15), lineWidth: 1)
        }
        .sheet(isPresented: $presented) {
            PowerForecastSheet(plan: plan, token: planToken, scope: scope,
                               initialLoad: freshLoad, fetch: fetch)
                .id(scope)
        }
        .onChange(of: plan.id) { presented = false }
        .onChange(of: baselineKey, initial: true) { refreshBaseline() }
        .task(id: currentOnlineKey) { await enrichSelection() }
        .onChange(of: planRequestID) { presented = false }
        .onChange(of: planToken) { presented = false }
        .onChange(of: scope) { presented = false }
    }

    private static func percent(_ value: Double) -> String {
        value.formatted(.percent.precision(.fractionLength(0)))
    }

    private static func energy(_ kWh: Double) -> String {
        kWh.formatted(.number.precision(.fractionLength(1)))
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

    static func localSummary(
        plan: PlannedRouteOption,
        departure: Date,
        settings: PowerForecastVehicleSettings,
        manualTemperatureC: Double? = nil,
        notice: String? = nil
    ) throws -> Self {
        guard let input = plan.energyInput, input.isUsable else { throw PowerForecastError.missingRouteInput }
        let local = DeparturePhysics.Plan(
            departureAt: departure, distanceM: input.distanceM, durationS: input.durationS,
            manualTemperatureC: manualTemperatureC
        )
        let estimate = try DeparturePhysics.predict(plan: local, vehicle: settings.vehicle, style: settings.drivingStyle)
        return Self(estimate: estimate, geometrySource: "nio_summary", notice: notice)
    }

    @MainActor static func calculate(
        plan: PlannedRouteOption, token: String?, departure: Date, nonce: UUID,
        settings: PowerForecastVehicleSettings, manualTemperatureC: Double?,
        weather: Bool, terrain: Bool, fetch: Fetch
    ) async throws -> Self {
        try Task.checkCancellation()
        guard let input = plan.energyInput, input.isUsable else { throw PowerForecastError.missingRouteInput }
        func summary(_ notice: String) throws -> Self {
            try localSummary(plan: plan, departure: departure, settings: settings,
                             manualTemperatureC: manualTemperatureC, notice: notice)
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

enum PowerForecastRouteDataDefaults {
    // Personal distribution only: users of ordinary builds still explicitly
    // choose whether to query external route-data providers.
    static var enabled: Bool {
        #if NIO_PERSONAL_DEFAULT_ROUTE_DATA
        true
        #else
        false
        #endif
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
    let initialLoad: InitialRouteForecastLoad?
    let fetch: DeparturePreview.Fetch

    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var scenePhase
    @FocusState private var typingTemperature: Bool
    @AccessibilityFocusState private var resultFocused: Bool
    @State private var settings: PowerForecastVehicleSettings
    @State private var editingVehicle = false
    @State private var showingConditions = false
    @State private var leaveNow = true
    @State private var departure = Date().addingTimeInterval(3_600)
    @State private var weather = Weather.unknown
    @State private var terrain = false
    @State private var performedInitialLookup = false
    @State private var degrees = ""
    @State private var state = StateOfEstimate.idle
    @State private var gate = PowerForecastRequestGate()
    @State private var task: Task<Void, Never>?
    @State private var expiresAt: Date?

    init(plan: PlannedRouteOption, token: String?, scope: PowerForecastVehicleSettings.Scope,
         initialLoad: InitialRouteForecastLoad? = nil, fetch: @escaping DeparturePreview.Fetch) {
        self.initialLoad = initialLoad
        self.token = token
        self.plan = plan
        self.scope = scope
        self.fetch = fetch
        let profile = PowerForecastVehicleSettings.load(scope: scope)
        _settings = State(initialValue: profile)
        if PowerForecastRouteDataDefaults.enabled && DeparturePreview.canLoad(plan: plan, token: token) {
            _weather = State(initialValue: profile.climateMode == .off ? .unknown : .forecast)
            _terrain = State(initialValue: true)
        }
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
                                DisclosureGroup("调整条件", isExpanded: $showingConditions) {
                                    VStack(spacing: 12) {
                                        conditions
                                        vehicleButton
                                    }
                                    .padding(.top, 8)
                                }
                                .nioCard(cornerRadius: 18, padding: 16)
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
                    .safeAreaInset(edge: .bottom) {
                        if showingConditions || loading { actionBar }
                    }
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
            .onAppear {
                guard !performedInitialLookup else { return }
                performedInitialLookup = true
                guard PowerForecastRouteDataDefaults.enabled && hasFeatures else { return }
                if let initialLoad, Date().timeIntervalSince(initialLoad.departure) < 600 {
                    adopt(initialLoad)
                } else {
                    calculate()
                }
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
                localBaseline
            case .loading:
                localBaseline
                ProgressView("正在补充路线数据…").progressViewStyle(.circular)
            case .failed(let message):
                localBaseline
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

    @ViewBuilder private var localBaseline: some View {
        let start = leaveNow ? Date() : departure
        if let preview = try? DeparturePreview.localSummary(
            plan: plan, departure: start, settings: settings, manualTemperatureC: temperature
        ) {
            PowerForecastResult(preview: preview, departure: start, style: settings.drivingStyle,
                                requestedWeather: false, requestedTerrain: false, isLoadingRouteData: loading)
        } else {
            Text("路线信息不足，暂时无法估算。")
                .font(.subheadline).foregroundStyle(.secondary)
        }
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
                Text("查询时后台会向 Open-Meteo 发送沿途最多 3 处粗略位置（精度 0.1°）及预计时间。")
                    .font(.caption).foregroundStyle(.secondary)
            } else if settings.climateMode == .off {
                Text("空调已关闭，不联网查天气。").font(.caption).foregroundStyle(.secondary)
            } else {
                Text(canFetchWeather ? "不向天气服务发送坐标。未知路段使用模型的空调情景假设。" : "当前路线无法查询预报，可手动输入气温。")
                    .font(.caption).foregroundStyle(.secondary)
            }
            if hasFeatures {
                Divider()
                Toggle("查询沿途地形", isOn: changing($terrain))
                    .accessibilityIdentifier("route.forecast.terrain")
                Text(terrain
                     ? "查询时后台向 AWS 请求沿途所需的 Copernicus 高程图块。数据源可见大致区域和服务端 IP，不接收坐标列表。"
                     : "关闭后不向地形服务请求图块。")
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
            Text(loading ? "取消补充" : "应用条件")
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

    private func adopt(_ initial: InitialRouteForecastLoad) {
        invalidate()
        let nonce = gate.begin()
        state = .loading
        expiresAt = initial.departure.addingTimeInterval(600)
        task = Task { @MainActor in
            do {
                let preview = try await initial.result.value
                guard !Task.isCancelled, gate.accepts(nonce) else { return }
                state = .received(preview, departure: initial.departure)
                task = nil
                expireIfNeeded()
            } catch {
                guard !Task.isCancelled, gate.accepts(nonce) else { return }
                invalidate()
                state = .failed("未取得可核对的天气或地形，可应用条件重试。")
            }
        }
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
    var isLoadingRouteData = false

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
            if response.status == .scenarioEstimate, let low = response.lowKWh,
               let typical = response.typicalScenarioKWh, let high = response.highKWh {
                Text("典型耗电").font(.subheadline.weight(.semibold))
                Text("约 \(number(typical)) kWh")
                    .font(.largeTitle.bold()).monospacedDigit()
                    .accessibilityIdentifier("route.forecast.typical")
                LabeledContent("保守用电预算", value: "\(number(high)) kWh")
                    .font(.subheadline.weight(.semibold)).monospacedDigit()
                    .accessibilityIdentifier("route.forecast.budget")
                Text("预算不含到站余量。").font(.caption).foregroundStyle(.secondary)
                if response.missingInputs.contains("temperature") {
                    Text("气温未覆盖全程，缺失路段的空调用电按模型假设估算。")
                        .font(.caption).foregroundStyle(.secondary)
                }
                DisclosureGroup("情景范围与假设") {
                    LabeledContent("有利到不利", value: "\(number(low))–\(number(high)) kWh")
                    Text("范围来自不同工况，不是实车误差范围。保守预算取模型中耗电最高的情景，不保证够用。")
                        .font(.caption).foregroundStyle(.secondary)
                    if response.estimateKWh == nil {
                        Text("缺气温的路段，典型情景采用 2.5 kW 空调负荷，不利情景采用 5.0 kW（空调已关闭时不计）。")
                            .font(.caption).foregroundStyle(.secondary)
                    }
                }.font(.subheadline)
                Text("\(departure.formatted(date: .abbreviated, time: .shortened)) 出发 · \(routeLabel)")
                    .font(.caption).foregroundStyle(.secondary)
                if response.estimatedSegmentTimes {
                    Text("分段用时按路线总时长分配，并非实际车速。").font(.caption).foregroundStyle(.secondary)
                }
                if !isLoadingRouteData {
                    weatherLine
                    terrainLine
                }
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
