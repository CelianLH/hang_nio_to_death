import Foundation
import SwiftUI

/// Only a button in the selected plan owns this sheet. Opening it never sends
/// a route or requests weather. A new plan or account ends the whole session.
struct PowerForecastEntry: View {
    let plan: PlannedRouteOption
    let planRequestID: String?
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
            PowerForecastSheet(plan: plan, scope: scope, fetch: viewModel.fetchPowerForecast)
                .id(scope)
        }
        .onChange(of: plan) { presented = false }
        .onChange(of: planRequestID) { presented = false }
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

enum PowerForecastSamples {
    private static func eligible(_ poi: SendRoutePoiInput) -> Bool {
        guard (-90...90).contains(poi.latitude), (-180...180).contains(poi.longitude),
              poi.latitude != 0 || poi.longitude != 0 else { return false }
        switch poi.stationType {
        case .orig, .origCandidate, .waypoint, .waypointCandidate, .dest, .destCandidate: return true
        default: return false
        }
    }

    static func available(in plan: PlannedRouteOption) -> Bool {
        plan.energyInput?.isUsable == true && plan.poiList.contains(where: eligible)
    }

    /// Never derive a waypoint or start location from a straight line, current
    /// GPS, or the vehicle dashboard. A real waypoint's time is approximate.
    static func make(plan: PlannedRouteOption, enabled: Bool) -> [PowerForecastWeatherPoint] {
        guard enabled, let input = plan.energyInput, input.isUsable else { return [] }
        let seconds = input.durationS
        let points = plan.poiList.filter(eligible)
        let origin = points.first { $0.stationType == .orig || $0.stationType == .origCandidate }
        let stops = points.filter { $0.stationType == .waypoint || $0.stationType == .waypointCandidate }
        let destination = points.last { $0.stationType == .dest || $0.stationType == .destCandidate }
        let middle = stops.isEmpty ? nil : stops[stops.count / 2]
        let samples: [(SendRoutePoiInput?, Double)] = [(origin, 0), (middle, seconds / 2), (destination, seconds)]
        return samples.compactMap { poi, offset in
            guard let poi else { return nil }
            return PowerForecastWeatherPoint(
                latitude: (poi.latitude * 10).rounded() / 10,
                longitude: (poi.longitude * 10).rounded() / 10,
                offsetS: Int(offset.rounded())
            )
        }
    }
}

struct PowerForecastSheet: View {
    private enum Weather: Hashable { case unknown, manual, forecast }
    private enum StateOfEstimate: Equatable {
        case idle
        case loading
        case failed(String)
        case received(PowerForecastResponse, departure: Date)
    }

    let plan: PlannedRouteOption
    let scope: PowerForecastVehicleSettings.Scope
    let fetch: @MainActor (PowerForecastRequest) async throws -> PowerForecastResponse

    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var scenePhase
    @FocusState private var typingTemperature: Bool
    @AccessibilityFocusState private var resultFocused: Bool
    @State private var settings: PowerForecastVehicleSettings
    @State private var editingVehicle = false
    @State private var leaveNow = true
    @State private var departure = Date().addingTimeInterval(3_600)
    @State private var weather = Weather.unknown
    @State private var degrees = ""
    @State private var state = StateOfEstimate.idle
    @State private var gate = PowerForecastRequestGate()
    @State private var task: Task<Void, Never>?
    @State private var expiresAt: Date?

    init(plan: PlannedRouteOption, scope: PowerForecastVehicleSettings.Scope,
         fetch: @escaping @MainActor (PowerForecastRequest) async throws -> PowerForecastResponse) {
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

    private var canFetchWeather: Bool {
        settings.climateMode != .off && PowerForecastSamples.available(in: plan)
    }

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
                Text("按蔚来规划的里程和行车时长估算，不含停车补能时间。")
                    .font(.subheadline).foregroundStyle(.secondary)
            case .loading:
                ProgressView("正在预估耗电…").progressViewStyle(.circular)
            case .failed(let message):
                Label(message, systemImage: "exclamationmark.circle")
                    .font(.subheadline).foregroundStyle(AppPalette.amber)
                    .accessibilityFocused($resultFocused)
            case .received(let response, let date):
                PowerForecastResult(response: response, departure: date, requestedWeather: weather == .forecast)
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
                Text("点「预估耗电」即同意后台将起点、途经点或终点的粗略位置（最多 3 处，精度 0.1°）和预计时间发给 Open-Meteo 查询气温。途经点按行车时间过半估算。")
                    .font(.caption).foregroundStyle(.secondary)
            } else if settings.climateMode == .off {
                Text("空调已关闭，不联网查天气。").font(.caption).foregroundStyle(.secondary)
            } else {
                Text(canFetchWeather ? "不向天气服务发送坐标。气温未知时只给出耗电区间。" : "路线缺少可用坐标。可以手动输入气温。")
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
        do {
            let request = try PowerForecastRequest(
                requestID: nonce.uuidString, departureAt: start, plan: plan, vehicle: settings.vehicle,
                temperatureC: temperature, fetchWeather: online,
                points: PowerForecastSamples.make(plan: plan, enabled: online)
            )
            task = Task { @MainActor in
                do {
                    try Task.checkCancellation()
                    let result = try await fetch(request)
                    guard !Task.isCancelled, gate.accepts(nonce) else { return }
                    state = .received(result, departure: start)
                    task = nil
                    expireIfNeeded()
                } catch {
                    guard !Task.isCancelled, gate.accepts(nonce) else { return }
                    invalidate()
                    state = .failed(error.localizedDescription)
                }
            }
        } catch {
            invalidate()
            state = .failed(error.localizedDescription)
        }
    }
}

private struct PowerForecastResult: View {
    let response: PowerForecastResponse
    let departure: Date
    let requestedWeather: Bool

    private func number(_ value: Double) -> String {
        value.formatted(.number.precision(.fractionLength(abs(value) < 1 && value != 0 ? 2 : 1)))
    }

    private var reason: String {
        if response.missingInputs.contains("consistent_eta") { return "行车时长与路段限速不符，请重新规划。" }
        if response.missingInputs.contains("battery_acceptance") { return "缺少电池回收能力数据，无法估算这条下坡路线。" }
        return "路线信息不足，请重新规划或换一条路线。"
    }

    private var missing: String {
        let names = [
            "road_geometry": "路段详情", "road_speed_limits": "限速", "elevation": "坡度",
            "traffic_lights": "红绿灯", "temperature": "气温", "wind": "风速"
        ]
        return response.missingInputs.compactMap { names[$0] }.joined(separator: "、")
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            if response.status == .scenarioEstimate, let low = response.lowKWh, let high = response.highKWh {
                if let estimate = response.estimateKWh {
                    Text("约 \(number(estimate)) kWh")
                        .font(.largeTitle.bold()).monospacedDigit()
                    Text("情景区间 \(number(low))–\(number(high)) kWh").font(.subheadline)
                } else {
                    Text("\(number(low))–\(number(high)) kWh").font(.title.bold()).monospacedDigit()
                    Text("气温未知，空调耗电只能按区间估算。")
                        .font(.subheadline).foregroundStyle(.secondary)
                }
                Text("\(departure.formatted(date: .abbreviated, time: .shortened)) 出发 · \(response.routeSource == "nio_summary" ? "蔚来路线摘要" : "分段路线")")
                    .font(.caption).foregroundStyle(.secondary)
                weatherLine
                if !missing.isEmpty {
                    Text("缺少：\(missing)").font(.caption).foregroundStyle(.secondary)
                }
                Text(response.calibrated ? "情景范围仅供参考，补能请以车机提示为准。" : "未经实车校准。区间仅供参考，补能请以车机提示为准。")
                    .font(.caption).foregroundStyle(.secondary)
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
        if let temperature = response.temperatureC {
            if response.weatherSource == "open_meteo" {
                let time = response.weatherFetchedAt.map { " · \($0.formatted(date: .abbreviated, time: .shortened)) 获取" } ?? ""
                Link("预报 \(number(temperature)) °C · Open-Meteo\(time)", destination: URL(string: "https://open-meteo.com/")!)
                    .font(.caption)
            } else {
                Text("\(response.weatherSource == "manual" ? "手动输入" : "路段气温") \(number(temperature)) °C")
                    .font(.caption).foregroundStyle(.secondary)
            }
        } else if requestedWeather {
            Label("未获取到预报，可改为手动输入。", systemImage: "cloud.slash")
                .font(.caption).foregroundStyle(AppPalette.amber)
        }
    }
}
