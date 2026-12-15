import CoreData
import MapKit
import SwiftUI

struct RequestEditorView: View {
    @Binding var isPresented: Bool
    let viewContext: NSManagedObjectContext
    let onSaved: (InfoRequest, String, String?) -> Void

    @FetchRequest(sortDescriptors: [NSSortDescriptor(keyPath: \SwapStations.index, ascending: true)])
    private var items: FetchedResults<SwapStations>

    @State private var name = ""
    @State private var curlCommand = ""
    @State private var errorMessage: String?

    var body: some View {
        NavigationStack {
            Form {
                Section("站点名称") {
                    TextField("例如：滨江换电站", text: $name)
                        .textInputAutocapitalization(.never)
                }
                Section {
                    TextEditor(text: $curlCommand)
                        .font(.system(.caption, design: .monospaced))
                        .frame(minHeight: 220)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                } header: {
                    Text("cURL 请求")
                } footer: {
                    Text("BFF 换电接口会在每次刷新前自动更新时间戳和 sign。授权信息仅用于访问接口，请勿分享请求内容。")
                }
                if let errorMessage {
                    Section { Text(errorMessage).foregroundStyle(.red) }
                }
            }
            .navigationTitle("添加换电站")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { isPresented = false }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存", action: save)
                        .disabled(name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || curlCommand.isEmpty)
                }
            }
        }
    }

    private func save() {
        do {
            let request = try CurlCommandParser.parse(curlCommand)
            let normalizedName = name.trimmingCharacters(in: .whitespacesAndNewlines)
            let stationID = NIOSwapRequestSigner.stationID(from: request.url)
            let insertionIndex = nextIndex
            let item = stationID.flatMap { stationID in
                items.first {
                    ($0.stationID ?? NIOSwapRequestSigner.stationID(from: $0.url)) == stationID
                }
            } ?? SwapStations(context: viewContext)

            if item.isInserted { item.index = insertionIndex }
            item.name = normalizedName
            item.url = request.url
            item.headers = request.headers
            item.stationID = stationID
            for savedItem in items {
                savedItem.selected = (savedItem == item)
            }
            item.selected = true
            try viewContext.save()
            onSaved(request, normalizedName, stationID)
            isPresented = false
        } catch {
            viewContext.rollback()
            errorMessage = (error as? LocalizedError)?.errorDescription ?? "保存失败：\(error.localizedDescription)"
        }
    }

    private var nextIndex: Int16 {
        let maximum = items.map(\.index).max() ?? -1
        return maximum == Int16.max ? Int16.max : maximum + 1
    }
}

struct SavedRequestsView: View {
    @Environment(\.managedObjectContext) private var viewContext
    @FetchRequest(
        sortDescriptors: [NSSortDescriptor(keyPath: \SwapStations.index, ascending: true)],
        animation: .default
    ) private var items: FetchedResults<SwapStations>

    @Binding var isPresented: Bool
    let onRequestSelected: (InfoRequest?, String?, String?) -> Void
    @State private var errorMessage: String?

    var body: some View {
        NavigationStack {
            List {
                if items.isEmpty {
                    ContentUnavailableView("还没有保存的站点", systemImage: "bolt.car")
                }
                ForEach(items) { item in
                    Button {
                        select(item)
                    } label: {
                        HStack(spacing: 12) {
                            Image(systemName: item.selected ? "checkmark.circle.fill" : "circle")
                                .foregroundStyle(item.selected ? .teal : .secondary)
                            VStack(alignment: .leading, spacing: 4) {
                                Text(item.name ?? "未命名站点").font(.headline)
                                if let stationID = item.stationID
                                    ?? NIOSwapRequestSigner.stationID(from: item.url) {
                                    Text(stationID)
                                        .font(.caption.monospaced())
                                        .foregroundStyle(.secondary)
                                } else if let host = item.url?.host {
                                    Text(host).font(.caption).foregroundStyle(.secondary)
                                }
                            }
                        }
                    }
                    .foregroundStyle(.primary)
                }
                .onDelete(perform: deleteItems)

                if let errorMessage {
                    Text(errorMessage).foregroundStyle(.red).font(.footnote)
                }
            }
            .navigationTitle("换电站")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("完成") { isPresented = false }
                }
            }
        }
    }

    private func select(_ item: SwapStations) {
        for savedItem in items {
            savedItem.selected = (savedItem == item)
        }
        do {
            try viewContext.save()
            onRequestSelected(
                InfoRequest(url: item.url, headers: item.headers),
                item.name,
                item.stationID ?? NIOSwapRequestSigner.stationID(from: item.url)
            )
            isPresented = false
        } catch {
            viewContext.rollback()
            errorMessage = "无法保存站点选择：\(error.localizedDescription)"
        }
    }

    private func deleteItems(offsets: IndexSet) {
        let deletingSelected = offsets.contains { items[$0].selected }
        offsets.map { items[$0] }.forEach(viewContext.delete)
        let replacement = deletingSelected ? items.first(where: { !$0.isDeleted }) : nil
        if let replacement {
            replacement.selected = true
        }
        do {
            try viewContext.save()
            if deletingSelected {
                onRequestSelected(
                    replacement.map { InfoRequest(url: $0.url, headers: $0.headers) },
                    replacement?.name,
                    replacement.flatMap {
                        $0.stationID ?? NIOSwapRequestSigner.stationID(from: $0.url)
                    }
                )
            }
        } catch {
            viewContext.rollback()
            errorMessage = "删除失败：\(error.localizedDescription)"
        }
    }
}


@MainActor
private final class StationLiveBoard: ObservableObject {
    @Published private(set) var records: [String: StationLiveSummary] = [:]
    @Published private(set) var failed = Set<String>()
    @Published private(set) var refreshing = Set<String>()
    private var visible = Set<String>()
    private var firstVisible = [String: Date]()
    private var retry = [String: Date]()
    private var active = [String: Task<Void, Never>]()
    private var owner = UUID()
    private var nextExpiration = Date.distantFuture
    var pins = [String]()
    var mapVisible = false
    var focus: String?
    var detailVisible = false

    func row(_ id: String, visible shown: Bool) {
        if shown {
            if visible.insert(id).inserted { firstVisible[id] = Date() }
        } else {
            visible.remove(id)
            firstVisible[id] = nil
        }
    }

    private func stop() {
        active.values.forEach { $0.cancel() }
        active.removeAll()
        refreshing.removeAll()
    }

    func run(_ model: VehicleViewModel) async {
        let current = UUID()
        owner = current
        stop()
        defer { if current == owner { stop() } }
        while !Task.isCancelled && current == owner {
            let now = Date()
            if now >= nextExpiration {
                nextExpiration = records.values.lazy.compactMap { $0.observed?.addingTimeInterval(90) }
                    .filter { $0 > now }.min() ?? .distantFuture
                objectWillChange.send()
            }
            let rows = visible.filter { now.timeIntervalSince(firstVisible[$0] ?? now) > 0.30 }.sorted()
            let desired = ((mapVisible || detailVisible) ? [focus].compactMap { $0 } : []) + rows + (mapVisible ? pins : [])
            for id in Array(active.keys) where !desired.contains(id) && !refreshing.contains(id) {
                active.removeValue(forKey: id)?.cancel()
            }
            for id in desired where active.count < 3 {
                if active[id] != nil || (retry[id] ?? .distantPast) > now { continue }
                if let observed = records[id]?.observed, now.timeIntervalSince(observed) < 45 && !failed.contains(id) { continue }
                start(id, model: model, direct: false)
            }
            if records.count > 180, records.values.contains(where: { $0.expired(at: now) && !desired.contains($0.stationID) }) {
                let keep = Set(desired).union(active.keys)
                records = records.filter { keep.contains($0.key) || !$0.value.expired(at: now) }
                failed = failed.intersection(keep)
                retry = retry.filter { $0.value > now }
            }
            do { try await Task.sleep(for: .milliseconds(420)) } catch { return }
        }
    }

    func refresh(_ id: String, model: VehicleViewModel) {
        guard !refreshing.contains(id) else { return }
        for prev in Array(refreshing) {
            active.removeValue(forKey: prev)?.cancel()
            refreshing.remove(prev)
        }
        active.removeValue(forKey: id)?.cancel()
        if active.count >= 3, let other = active.keys.first { active.removeValue(forKey: other)?.cancel() }
        refreshing.insert(id)
        start(id, model: model, direct: true)
    }

    private func start(_ id: String, model: VehicleViewModel, direct: Bool) {
        active[id] = Task { [weak self] in
            do {
                let live = try await model.fetchStationLive(id: id, preview: !direct)
                guard !Task.isCancelled, let self else { return }
                records[id] = live.summary()
                if let observed = live.observedAt {
                    nextExpiration = min(nextExpiration, observed.addingTimeInterval(90))
                    failed.remove(id)
                    retry[id] = Date().addingTimeInterval(3)
                } else {
                    failed.insert(id)
                    retry[id] = Date().addingTimeInterval(30)
                }
            } catch {
                guard !Task.isCancelled, let self else { return }
                failed.insert(id)
                retry[id] = Date().addingTimeInterval(30)
            }
            self?.active[id] = nil
            self?.refreshing.remove(id)
        }
    }
}

private extension StationLiveSummary.Service {
    var tint: Color {
        switch self {
        case .open: return .green
        case .busy: return .orange
        case .closed: return .red
        case .unknown: return .gray
        }
    }
    var symbol: String {
        switch self {
        case .open: return "bolt.fill"
        case .busy: return "clock.fill"
        case .closed: return "wrench.fill"
        case .unknown: return "questionmark"
        }
    }
}

private struct StationStatusLine: View {
    let live: StationLiveSummary?
    let failed: Bool
    var expanded = false
    var refreshing = false

    var body: some View {
        if let live {
            let stale = failed || live.expired(at: Date())
            let color = stale ? Color.secondary : live.service.tint
            VStack(alignment: .leading, spacing: 5) {
                HStack(spacing: 8) {
                    Label(stale ? "已过期" : live.title, systemImage: stale ? "clock.arrow.circlepath" : live.service.symbol)
                        .font(.caption.weight(.semibold))
                        .foregroundStyle(color)
                        .padding(.horizontal, 7).padding(.vertical, 3)
                        .background(color.opacity(0.12), in: Capsule())
                    Text(live.queueText)
                    if expanded, let nav = live.navigationText { Text(nav) }
                    if refreshing { ProgressView().controlSize(.mini) }
                }
                if live.service != .closed {
                    Text(live.breakdown).lineLimit(expanded ? nil : 2).fixedSize(horizontal: false, vertical: true)
                }
                if expanded, let notice = live.notice, !notice.isEmpty {
                    Text(notice).foregroundStyle(.orange).fixedSize(horizontal: false, vertical: true)
                }
                if stale || expanded {
                    Text(live.observed.map { (stale ? "上次数据 · " : "更新于 ") + $0.formatted(date: .omitted, time: .standard) }
                         ?? "采集时间未知")
                        .font(.caption2).foregroundStyle(stale ? Color.orange : Color.secondary)
                }
            }
            .font(.caption.monospacedDigit()).foregroundStyle(.secondary)
        } else {
            Label(failed ? "状态未知 · 暂时无法更新" : "正在查询实况…", systemImage: failed ? "questionmark.circle" : "clock")
                .font(.caption).foregroundStyle(.secondary)
        }
    }
}

private struct StationMapBadge: View {
    let live: StationLiveSummary?
    let selected: Bool
    let failed: Bool
    var body: some View {
        let stale = failed || live?.expired(at: Date()) == true
        let state: StationLiveSummary.Service = stale ? .unknown : (live?.service ?? .unknown)
        HStack(spacing: 3) {
            Image(systemName: stale ? "clock.arrow.circlepath" : state.symbol)
            if let live, !stale, state == .open || state == .busy {
                Text("\(live.ready.map(String.init) ?? "–")可换")
                Text("排\(live.queue.map(String.init) ?? "–")")
            } else if selected || state == .closed {
                Text(stale ? (live == nil ? "未知" : "已过期") : (live?.title ?? "查询中"))
                    .lineLimit(1)
            }
        }
        .font(.system(size: selected ? 12 : 10, weight: .bold).monospacedDigit())
        .foregroundStyle(.white).padding(.horizontal, selected ? 9 : 6).frame(minHeight: selected ? 32 : 25)
        .background(state.tint.gradient, in: Capsule())
        .overlay(Capsule().stroke(.white, lineWidth: selected ? 2.5 : 1.5))
        .shadow(color: Color.black.opacity(0.2), radius: selected ? 5 : 2)
        .fixedSize()
        .accessibilityLabel(stale ? "状态未知" : (live.map { "\($0.title)，\($0.breakdown)，\($0.queueText)" } ?? "实况未加载"))
    }
}


@MainActor
final class StationRegionTracker: NSObject, ObservableObject, @preconcurrency CLLocationManagerDelegate {
    static let preference = "prioritizeLocalStationRegion"
    @Published private(set) var message = "未启用时按全国顺序更新"
    @Published private(set) var needsRetry = false
    private lazy var manager: CLLocationManager = {
        let manager = CLLocationManager()
        manager.desiredAccuracy = kCLLocationAccuracyThreeKilometers
        manager.delegate = self
        return manager
    }()
    private let geocoder = CLGeocoder()
    private weak var model: VehicleViewModel?
    private var waiting = false
    private var resolving = false
    private var lastSuccess = Date.distantPast
    private var syncing = false
    private var lastAuthorization: CLAuthorizationStatus?
    private var job: Task<Void, Never>?
    private var generation = UUID()

    static let provinces = [
        "北京":"11", "天津":"12", "河北":"13", "山西":"14", "内蒙古":"15",
        "辽宁":"21", "吉林":"22", "黑龙江":"23", "上海":"31", "江苏":"32",
        "浙江":"33", "安徽":"34", "福建":"35", "江西":"36", "山东":"37",
        "河南":"41", "湖北":"42", "湖南":"43", "广东":"44", "广西":"45",
        "海南":"46", "重庆":"50", "四川":"51", "贵州":"52", "云南":"53",
        "西藏":"54", "陕西":"61", "甘肃":"62", "青海":"63", "宁夏":"64", "新疆":"65"
    ]

    func update(_ model: VehicleViewModel, userInitiated: Bool = false) {
        guard model.isConfigured else { return }
        self.model = model
        let enabled = UserDefaults.standard.object(forKey: Self.preference) as? Bool ?? true
        if !enabled && !userInitiated { return }
        if !userInitiated && (waiting || resolving || syncing) { return }
        if enabled && !userInitiated && Date().timeIntervalSince(lastSuccess) < 1800 &&
            manager.authorizationStatus == lastAuthorization { return }
        generation = UUID()
        job?.cancel()
        geocoder.cancelGeocode()
        manager.stopUpdatingLocation()
        waiting = false
        resolving = false
        syncing = false
        if !enabled {
            lastSuccess = .distantPast
            publish("00", message: "已恢复全国轮询")
            return
        }
        message = "正在确认手机所在省份…"
        waiting = true
        if manager.authorizationStatus == .notDetermined {
            manager.requestWhenInUseAuthorization()
        } else {
            startLocation()
        }
    }

    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        guard manager.authorizationStatus != .notDetermined else { return }
        if waiting { startLocation() }
    }

    private func startLocation() {
        waiting = false
        switch manager.authorizationStatus {
        case .authorizedWhenInUse, .authorizedAlways:
            resolving = true
            manager.requestLocation()
        default:
            lastSuccess = .distantPast
            publish("00", message: "未获得定位权限，按全国顺序更新")
        }
    }

    func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
        guard resolving else { return }
        resolving = false
        message = "定位失败，可稍后重新定位"
    }

    func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard resolving else { return }
        resolving = false
        guard let fix = locations.last, fix.horizontalAccuracy >= 0,
              abs(fix.timestamp.timeIntervalSinceNow) < 600 else {
            message = "位置暂不可用，请重新定位"
            return
        }
        let token = generation
        syncing = true
        job = Task {
            do {
                let placemarks = try await geocoder.reverseGeocodeLocation(fix, preferredLocale: Locale(identifier: "zh_CN"))
                guard !Task.isCancelled, generation == token else { return }
                guard let area = placemarks.first?.administrativeArea,
                      let (name, code) = Self.provinces.first(where: { area.hasPrefix($0.key) }) else {
                    publish("00", message: "未识别到支持的省份，按全国顺序更新")
                    return
                }
                publish(code, message: "优先更新\(name) · 其他地区继续轮询")
            } catch {
                if !Task.isCancelled && generation == token {
                    syncing = false
                    message = "暂时无法确定省份，请重新定位"
                }
            }
        }
    }

    private func publish(_ code: String, message success: String) {
        guard let model else { return }
        let token = generation
        needsRetry = false
        message = "正在同步目录偏好…"
        syncing = true
        job = Task {
            defer { if generation == token { syncing = false } }
            do {
                try await model.setStationRegion(code)
                guard !Task.isCancelled, generation == token else { return }
                lastSuccess = Date()
                lastAuthorization = manager.authorizationStatus
                message = success
            } catch {
                if !Task.isCancelled && generation == token {
                    needsRetry = true
                    message = "后端未确认更新，原优先设置最长保留 24 小时"
                }
            }
        }
    }
}


private struct StationRegionPreference: View {
    @ObservedObject var tracker: StationRegionTracker
    let model: VehicleViewModel
    @AppStorage(StationRegionTracker.preference) private var enabled = true

    var body: some View {
        Section {
            Toggle("优先更新所在省份", isOn: $enabled)
                .onChange(of: enabled) { _, _ in
                    tracker.update(model, userInitiated: true)
                }
            HStack {
                Text(tracker.message).font(.footnote).foregroundStyle(.secondary)
                Spacer()
                if enabled || tracker.needsRetry {
                    Button(enabled ? "重新定位" : "重试") {
                        tracker.update(model, userInitiated: true)
                    }
                    .font(.footnote).buttonStyle(.borderless)
                }
            }
        } footer: {
            Text("开启后，进入换电站时使用手机大致位置。由系统识别省份，只向换电站后端发送省级代码。优先设置 24 小时后失效。")
        }
    }
}

struct BackendStationPickerView: View {
    @Environment(\.managedObjectContext) private var viewContext
    @FetchRequest(
        sortDescriptors: [NSSortDescriptor(keyPath: \SwapStations.index, ascending: true)],
        animation: .default
    ) private var savedStations: FetchedResults<SwapStations>

    @Binding var isPresented: Bool
    @ObservedObject var vehicleViewModel: VehicleViewModel
    let templateRequest: InfoRequest?
    let onAdded: (InfoRequest, String, String) -> Void

    @Environment(\.scenePhase) private var scenePhase
    @StateObject private var board = StationLiveBoard()
    @State private var query = ""
    @State private var directory = StationDirectory()
    @State private var matches: [StationDirectoryItem] = []
    @State private var matchedTerm = ""
    @State private var revision = UUID()
    private struct Lookup: Hashable {
        let term: String
        let revision: UUID
    }
    @State private var remoteRows: [StationDirectoryItem] = []
    @State private var errorMessage: String?
    @State private var syncFailed = false
    @State private var syncing = false
    @State private var onlineQuery: String?
    @State private var completedQuery: String?
    @State private var searchTask: Task<Void, Never>?
    @State private var generation = UUID()
    @State private var syncGeneration = UUID()

    private var term: String { query.trimmingCharacters(in: .whitespacesAndNewlines) }
    private var results: [StationDirectoryItem] {
        guard !term.isEmpty else { return [] }
        let local = matchedTerm == term ? matches : []
        let known = Set(local.map(\.id))
        return local + ((completedQuery == term || errorMessage != nil) ? remoteRows.filter { !known.contains($0.id) } : [])
    }

    var body: some View {
        let savedIDs = savedStationIDs
        let rows = results
        NavigationStack {
            List {
                if !vehicleViewModel.isConfigured {
                    Label("请先在换电站页面右上角配置后端。", systemImage: "server.rack")
                        .foregroundStyle(.secondary)
                } else if term.isEmpty {
                    StationRegionPreference(tracker: vehicleViewModel.stationRegion, model: vehicleViewModel)
                    Section {
                        ContentUnavailableView("搜索换电站", systemImage: "magnifyingglass",
                            description: Text("输入城市、区县、站名、地址或站点 ID。名称匹配在本机完成，可见站点自动查询实况。"))
                    }
                } else {
                    Section {
                        Button { supplement() } label: {
                            HStack {
                                if onlineQuery != nil { ProgressView().controlSize(.small) }
                                else { Image(systemName: "network") }
                                Text(onlineQuery == nil ? "联网补查「\(term)」" : "正在联网补查…").lineLimit(1)
                            }
                        }
                        .disabled(onlineQuery != nil)
                        if let errorMessage {
                            Text(errorMessage).font(.footnote).foregroundStyle(.orange)
                        } else if rows.isEmpty && matchedTerm == term && onlineQuery == nil {
                            Text(completedQuery == term ? "没有查到匹配站点，试试区县或地标名称。" :
                                 (syncing ? "正在同步站点目录…" : "本机暂无匹配，可联网补查。"))
                                .font(.subheadline).foregroundStyle(.secondary)
                        }
                    }
                    if !rows.isEmpty {
                        Section(completedQuery == term ? "合并结果 · \(rows.count)" : "本机匹配 · \(rows.count)") {
                            ForEach(rows) { station in
                                Button { add(station) } label: {
                                    stationRow(station, isSaved: savedIDs.contains(station.stationID))
                                }
                                .foregroundStyle(.primary)
                                .onScrollVisibilityChange(threshold: 0.15) { visible in
                                    board.row(station.id, visible: visible)
                                }
                                .onDisappear { board.row(station.id, visible: false) }
                            }
                        }
                    }
                }
                if vehicleViewModel.isConfigured {
                    Section {
                        HStack {
                            if syncing { ProgressView().controlSize(.small) }
                            else { Image(systemName: syncFailed ? "wifi.slash" : "externaldrive") }
                            Text(syncing ? "同步目录中 · 本机 \(directory.items.count) 座" :
                                 (syncFailed ? "同步失败 · 本机 \(directory.items.count) 座" : "本机目录 · \(directory.items.count) 座"))
                            Spacer()
                            if !syncing {
                                Button("更新") { Task { await sync(force: true) } }.buttonStyle(.borderless)
                            }
                        }
                        .font(.footnote).foregroundStyle(.secondary)
                    } footer: {
                        Text("目录可能不全。实况按需更新，选中站点后重新查询。")
                    }
                }
            }
            .navigationTitle("搜索换电站")
            .navigationBarTitleDisplayMode(.inline)
            .searchable(text: $query, prompt: "城市、区县、名称、地址或 ID")
            .task(id: Lookup(term: term, revision: revision)) {
                let (q, version) = (term, revision)
                let found = await directory.find(q)
                guard !Task.isCancelled, q == term, version == revision else { return }
                matches = found
                matchedTerm = q
            }
            .task(id: scenePhase) {
                guard scenePhase == .active else { return }
                await board.run(vehicleViewModel)
            }
            .onSubmit(of: .search) { supplement() }
            .onChange(of: query) { _, _ in clearSupplement() }
            .refreshable { await sync(force: true) }
            .task {
                vehicleViewModel.stationRegion.update(vehicleViewModel)
                directory = vehicleViewModel.cachedDirectory()
                revision = UUID()
                await sync(force: false)
            }
            .onDisappear { clearSupplement() }
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { isPresented = false }
                }
            }
        }
    }

    private func clearSupplement() {
        generation = UUID()
        searchTask?.cancel()
        onlineQuery = nil
        completedQuery = nil
        remoteRows = []
        errorMessage = nil
    }

    private func sync(force: Bool) async {
        guard vehicleViewModel.isConfigured else { return }
        let current = UUID()
        syncGeneration = current
        syncing = true
        defer { if current == syncGeneration { syncing = false } }
        do {
            let snapshot = try await vehicleViewModel.refreshDirectory(force: force)
            guard current == syncGeneration, !Task.isCancelled else { return }
            directory = snapshot
            revision = UUID()
            syncFailed = false
        } catch {
            if current == syncGeneration && !error.isTaskCancellation { syncFailed = true }
        }
    }

    private func supplement() {
        let q = term
        guard !q.isEmpty, onlineQuery == nil, vehicleViewModel.isConfigured else { return }
        clearSupplement()
        let token = generation
        onlineQuery = q
        searchTask = Task { @MainActor in
            defer { if token == generation { onlineQuery = nil } }
            do {
                let (snapshot, rows, localOnly) = try await vehicleViewModel.supplementDirectory(q)
                guard token == generation, !Task.isCancelled, q == term else { return }
                directory.items.merge(snapshot.items) { _, fresh in fresh }
                revision = UUID()
                remoteRows = rows
                if localOnly { errorMessage = "蔚来搜索暂时不可用，已保留目录中的站点。" }
                else { completedQuery = q }
            } catch {
                guard token == generation, !Task.isCancelled, !error.isTaskCancellation else { return }
                errorMessage = "联网补查失败，请稍后重试。本机搜索仍可用。"
            }
        }
    }


    private func stationRow(_ station: StationDirectoryItem, isSaved: Bool) -> some View {
        HStack(spacing: 12) {
            Image(systemName: isSaved ? "checkmark.circle.fill" : "plus.circle.fill")
                .font(.title3)
                .foregroundStyle(isSaved ? .green : .teal)
            VStack(alignment: .leading, spacing: 4) {
                Text(station.stationName)
                    .font(.headline)
                StationStatusLine(live: board.records[station.id], failed: board.failed.contains(station.id))
                if term.lowercased().hasPrefix("ps-") || station.stationAddress == nil {
                    Text(station.stationID).font(.caption2.monospaced()).foregroundStyle(.secondary)
                }
                if let address = station.stationAddress, !address.isEmpty {
                    Text(address)
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .lineLimit(2)
                }
            }
            Spacer()
            if isSaved {
                Text("已添加")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
        }
        .padding(.vertical, 4)
    }

    private var savedStationIDs: Set<String> {
        Set(savedStations.compactMap {
            $0.stationID ?? NIOSwapRequestSigner.stationID(from: $0.url)
        })
    }

    private func add(_ station: StationDirectoryItem) {
        do {
            if let item = savedStations.first(where: {
                ($0.stationID ?? NIOSwapRequestSigner.stationID(from: $0.url)) == station.stationID
            }) {
                savedStations.forEach { $0.selected = ($0 == item) }
                try viewContext.save()
                onAdded(InfoRequest(url: item.url, headers: item.headers), item.name ?? station.stationName, station.stationID)
                isPresented = false
                return
            }
            // The backend queries saved stations itself, so a captured request is
            // only needed when there is no backend to ask.
            let request: InfoRequest
            if let templateRequest {
                request = try templateRequest.replacingStationID(station.stationID)
            } else if vehicleViewModel.isConfigured {
                request = InfoRequest(url: NIOSwapRequestSigner.stationURL(for: station.stationID), headers: [:])
            } else {
                errorMessage = "请先配置车辆后端，或通过 cURL 添加一个可用的换电站请求。"
                return
            }
            let insertionIndex = nextIndex
            let newItem = SwapStations(context: viewContext)
            newItem.stationID = station.stationID
            newItem.name = station.stationName
            newItem.url = request.url
            newItem.headers = request.headers
            newItem.index = insertionIndex
            savedStations.forEach { $0.selected = false }
            newItem.selected = true
            try viewContext.save()
            onAdded(request, station.stationName, station.stationID)
            isPresented = false
        } catch {
            viewContext.rollback()
            errorMessage = (error as? LocalizedError)?.errorDescription
                ?? "添加换电站失败：\(error.localizedDescription)"
        }
    }

    private var nextIndex: Int16 {
        let maximum = savedStations.map(\.index).max() ?? -1
        return maximum == Int16.max ? Int16.max : maximum + 1
    }
}

struct NearbyStationsSheetView: View {
    @Environment(\.managedObjectContext) private var viewContext
    @FetchRequest(
        sortDescriptors: [NSSortDescriptor(keyPath: \SwapStations.index, ascending: true)],
        animation: .default
    ) private var savedStations: FetchedResults<SwapStations>

    @Binding var isPresented: Bool
    @ObservedObject var vehicleViewModel: VehicleViewModel
    let templateRequest: InfoRequest?
    let onStationSelected: (InfoRequest, String, String) -> Void

    @Environment(\.scenePhase) private var scenePhase
    @StateObject private var board = StationLiveBoard()
    @State private var stations: [NearbyStation] = []
    @State private var selectedStationID: String?
    @State private var energyEstimates: [String: StraightLineEnergyEstimate] = [:]
    @State private var loadingEstimateID: String?
    @State private var estimateErrorMessage: String?
    @State private var isLoading = false
    @State private var errorMessage: String?
    @State private var cameraPosition: MapCameraPosition = .automatic
    @State private var viewport: StationViewport?
    @State private var mapRequest = UUID()
    @State private var localPins: [String: NearbyStation] = [:]
    @State private var mapUsesCache = false
    @State private var stationToSendToVehicle: NearbyStation?

    private var vehicleCoordinate: VehicleCoordinate? {
        guard let location = vehicleViewModel.dashboard?.location, location.isValid else { return nil }
        return location
    }

    private var selectedStation: NearbyStation? {
        guard let selectedStationID else { return stations.first }
        return stations.first(where: { $0.stationID == selectedStationID }) ?? stations.first
    }

    var body: some View {
        NavigationStack {
            ZStack {
                AppPalette.canvas.ignoresSafeArea()
                ScrollView {
                    VStack(spacing: 16) {
                        if let vehicleCoordinate {
                            mapSection(vehicleCoordinate: vehicleCoordinate)
                                .onScrollVisibilityChange(threshold: 0.1) { board.mapVisible = $0 }

                            if mapUsesCache {
                                Label("地图服务暂时不可用，显示缓存站点", systemImage: "clock.arrow.circlepath")
                                    .font(.footnote)
                                    .foregroundStyle(.orange)
                            } else if !stations.isEmpty {
                                Text("已合并本机目录 · 绿为营业，橙为排队，红为停运，灰为待确认。")
                                    .font(.footnote).foregroundStyle(.secondary)
                            }

                            if let selected = selectedStation {
                                selectedStationCard(selected, from: vehicleCoordinate)
                            }

                            if let errorMessage {
                                errorCard(errorMessage)
                            } else if isLoading && stations.isEmpty {
                                HStack {
                                    Spacer()
                                    ProgressView("正在搜索地图范围内的换电站…")
                                    Spacer()
                                }
                                .nioCard(cornerRadius: 20, padding: 24)
                            } else if stations.isEmpty {
                                ContentUnavailableView(
                                    "附近暂无换电站",
                                    systemImage: "bolt.car",
                                    description: Text("当前视野范围内未返回蔚来换电站，可刷新重试。")
                                )
                                .nioCard(cornerRadius: 20, padding: 20)
                            } else {
                                stationListCard
                            }
                        } else {
                            ContentUnavailableView {
                                Label("暂未获取到车辆定位", systemImage: "location.slash")
                            } description: {
                                Text("需要车辆最新有效坐标才能查询附近换电站与直线能耗估算。")
                            } actions: {
                                Button("刷新车辆定位") {
                                    Task {
                                        await vehicleViewModel.refreshLiveData()
                                        await loadNearbyStations()
                                    }
                                }
                                .buttonStyle(.borderedProminent)
                            }
                            .nioCard(cornerRadius: 22, padding: 22)
                        }
                    }
                    .padding(16)
                }
                .refreshable { await loadNearbyStations() }
            }
            .navigationTitle("附近换电站")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("关闭") { isPresented = false }
                }
                ToolbarItem(placement: .topBarTrailing) {
                    Button {
                        Task { await loadNearbyStations() }
                    } label: {
                        if isLoading {
                            ProgressView().controlSize(.small)
                        } else {
                            Image(systemName: "arrow.clockwise")
                        }
                    }
                    .disabled(isLoading || vehicleCoordinate == nil)
                    .accessibilityLabel("刷新附近换电站")
                }
            }
            .task {
                mergeDirectory(vehicleViewModel.cachedDirectory())
                if let updated = try? await vehicleViewModel.refreshDirectory(), !Task.isCancelled {
                    mergeDirectory(updated)
                }
            }
            .task(id: scenePhase) {
                guard scenePhase == .active else { return }
                await board.run(vehicleViewModel)
            }
            .task(id: viewport) {
                guard viewport != nil else { return }
                await loadNearbyStations(debounce: true)
            }
            .task(id: selectedStation?.stationID) {
                board.focus = selectedStation?.id
                guard let selected = selectedStation, let vehicleCoordinate else { return }
                await loadEnergyEstimate(for: selected, from: vehicleCoordinate)
            }
            .sheet(item: $stationToSendToVehicle) { station in
                SendRouteToVehicleSheet(
                    isPresented: Binding(
                        get: { stationToSendToVehicle != nil },
                        set: { shown in if !shown { stationToSendToVehicle = nil } }
                    ),
                    viewModel: vehicleViewModel,
                    initialDestination: SendRoutePoiInput(
                        name: station.displayName,
                        address: station.displayName,
                        latitude: station.latitude,
                        longitude: station.longitude,
                        resourceID: station.stationID,
                        stationType: .dest
                    )
                )
            }
        }
    }

    private func mapSection(vehicleCoordinate: VehicleCoordinate) -> some View {
        GeometryReader { geometry in
            stationMap(vehicleCoordinate: vehicleCoordinate)
                .onAppear {
                    if viewport == nil { centerOnVehicle(vehicleCoordinate) }
                }
                .onMapCameraChange(frequency: .onEnd) { context in
                    updateViewport(context.region, size: geometry.size)
                }
        }
        .frame(height: 256)
        .clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous))
        .overlay(alignment: .topLeading) {
            if isLoading || !stations.isEmpty {
                Label(isLoading ? "正在更新站点…" : "视野内 \(stations.count) 座换电站", systemImage: "bolt.fill")
                    .font(.caption.weight(.semibold).monospacedDigit())
                    .padding(.horizontal, 11)
                    .padding(.vertical, 7)
                    .background(.regularMaterial, in: Capsule())
                    .padding(12)
                    .allowsHitTesting(false)
            }
        }
        .overlay(alignment: .bottomTrailing) {
            Button {
                withAnimation(.easeInOut(duration: 0.3)) { centerOnVehicle(vehicleCoordinate) }
            } label: {
                Image(systemName: "location.fill.viewfinder")
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(AppPalette.blue)
                    .frame(width: 38, height: 38)
                    .background(.regularMaterial, in: Circle())
                    .shadow(color: .black.opacity(0.16), radius: 5, y: 2)
            }
            .accessibilityLabel("回到车辆附近")
            .padding(12)
        }
        .nioCard(cornerRadius: 24, padding: 10)
    }

    private func stationMap(vehicleCoordinate: VehicleCoordinate) -> some View {
        Map(position: $cameraPosition) {
            Annotation(
                "当前车辆",
                coordinate: CLLocationCoordinate2D(
                    latitude: vehicleCoordinate.latitude,
                    longitude: vehicleCoordinate.longitude
                )
            ) {
                Image(systemName: "car.fill")
                    .font(.caption.bold())
                    .foregroundStyle(.white)
                    .padding(8)
                    .background(AppPalette.violet, in: Circle())
                    .overlay(Circle().stroke(.white, lineWidth: 2))
                    .shadow(radius: 3)
            }

            ForEach(stations) { station in
                let isSelected = station.stationID == selectedStation?.stationID
                Annotation(
                    station.displayName,
                    coordinate: CLLocationCoordinate2D(
                        latitude: station.latitude,
                        longitude: station.longitude
                    )
                ) {
                    Button {
                        selectStation(station, centerOnMap: true)
                    } label: {
                        StationMapBadge(live: board.records[station.id], selected: isSelected,
                                        failed: board.failed.contains(station.id))
                    }
                    .buttonStyle(.plain)
                }
            }
        }
        .mapStyle(.standard(elevation: .realistic))
    }

    private func selectedStationCard(
        _ station: NearbyStation,
        from vehicleCoordinate: VehicleCoordinate
    ) -> some View {
        let estimate = energyEstimates[station.stationID]
        return VStack(alignment: .leading, spacing: 14) {
            HStack(alignment: .top, spacing: 10) {
                VStack(alignment: .leading, spacing: 4) {
                    Text(station.displayName)
                        .font(.headline)
                    Text(station.stationID)
                        .font(.caption2.monospaced())
                        .foregroundStyle(.secondary)
                }
                Spacer(minLength: 8)
                Text(String(format: "距车 %.1f km", station.straightLineDistanceKm))
                    .font(.caption.weight(.semibold).monospacedDigit())
                    .foregroundStyle(AppPalette.blue)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 5)
                    .background(AppPalette.blue.opacity(0.12), in: Capsule())
            }

            HStack(spacing: 8) {
                StationStatusLine(live: board.records[station.id], failed: board.failed.contains(station.id),
                                  expanded: true, refreshing: board.refreshing.contains(station.id))
                    .onScrollVisibilityChange(threshold: 0.1) { board.detailVisible = $0 }
                    .onDisappear { board.detailVisible = false }
                Spacer(minLength: 0)
                Button { board.refresh(station.id, model: vehicleViewModel) } label: {
                    Image(systemName: "arrow.clockwise").frame(width: 36, height: 36)
                }
                .accessibilityLabel("刷新本站实况")
                .disabled(board.refreshing.contains(station.id))
            }

            VStack(alignment: .leading, spacing: 6) {
                if loadingEstimateID == station.stationID && estimate == nil {
                    HStack(spacing: 8) {
                        ProgressView().controlSize(.mini)
                        Text("正在按近期百公里电耗估算直线能耗…")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                } else if let estimate {
                    HStack(spacing: 12) {
                        if let kwh = estimate.estimatedEnergyForStraightLineKWh {
                            Label(
                                String(format: "直线约耗电 %.2f kWh", kwh),
                                systemImage: "bolt.fill"
                            )
                            .font(.subheadline.weight(.semibold).monospacedDigit())
                            .foregroundStyle(AppPalette.green)
                        } else {
                            Label("暂无近期电耗基准", systemImage: "bolt.slash")
                                .font(.caption.weight(.medium))
                                .foregroundStyle(.secondary)
                        }
                        Spacer(minLength: 0)
                        if let rate = estimate.energyCache.summary?.consumptionKWhPer100Km {
                            Text(String(format: "%.1f kWh/100km", rate))
                                .font(.caption.monospacedDigit())
                                .foregroundStyle(.secondary)
                        }
                    }
                    Text("基于车辆近期行程缓存的直线距离估算，未含路网绕行与实时路况。")
                        .font(.caption2)
                        .foregroundStyle(.tertiary)
                } else if let estimateErrorMessage {
                    Text("能耗估算暂不可用：\(estimateErrorMessage)")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
            }
            .padding(12)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(AppPalette.canvas, in: RoundedRectangle(cornerRadius: 14, style: .continuous))

            HStack(spacing: 10) {
                Button {
                    inspectStation(station)
                } label: {
                    Label("查看该站实况", systemImage: "bolt.car.fill")
                        .font(.subheadline.weight(.semibold))
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 11)
                        .foregroundStyle(.white)
                        .background(AppPalette.blue, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                }
                .buttonStyle(TactileScaleButtonStyle(pressedScale: 0.97))

                Button {
                    stationToSendToVehicle = station
                } label: {
                    Label("发车机", systemImage: "paperplane.fill")
                        .font(.subheadline.weight(.semibold))
                        .padding(.horizontal, 14)
                        .padding(.vertical, 11)
                        .foregroundStyle(AppPalette.green)
                        .background(AppPalette.green.opacity(0.12), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                }
                .buttonStyle(TactileScaleButtonStyle(pressedScale: 0.95))

                Button {
                    openDirections(to: station)
                } label: {
                    Label("导航", systemImage: "arrow.triangle.turn.up.right.diamond.fill")
                        .font(.subheadline.weight(.semibold))
                        .padding(.horizontal, 14)
                        .padding(.vertical, 11)
                        .foregroundStyle(AppPalette.blue)
                        .background(AppPalette.blue.opacity(0.12), in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                }
                .buttonStyle(TactileScaleButtonStyle(pressedScale: 0.95))
            }
        }
        .nioCard(cornerRadius: 22, padding: 18)
    }

    private var stationListCard: some View {
        LazyVStack(alignment: .leading, spacing: 12) {
            HStack {
                Label("按距车直线距离排序", systemImage: "list.bullet")
                    .font(.headline)
                Spacer()
                Text("\(stations.count) 座")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }

            ForEach(stations) { station in
                let isSelected = station.stationID == selectedStation?.stationID
                Button {
                    selectStation(station, centerOnMap: true)
                } label: {
                    HStack(spacing: 12) {
                        Image(systemName: isSelected ? "checkmark.circle.fill" : "bolt.car.circle")
                            .font(.title3)
                            .foregroundStyle(isSelected ? AppPalette.green : AppPalette.blue)
                        VStack(alignment: .leading, spacing: 3) {
                            Text(station.displayName)
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(.primary)
                                .lineLimit(1)
                            StationStatusLine(live: board.records[station.id], failed: board.failed.contains(station.id))
                        }
                        Spacer(minLength: 8)
                        Text(String(format: "%.1f km", station.straightLineDistanceKm))
                            .font(.subheadline.weight(.medium).monospacedDigit())
                            .foregroundStyle(isSelected ? AppPalette.green : .secondary)
                    }
                    .padding(12)
                    .background(
                        isSelected ? AppPalette.green.opacity(0.09) : AppPalette.canvas,
                        in: RoundedRectangle(cornerRadius: 14, style: .continuous)
                    )
                }
                .buttonStyle(.plain)
                .onScrollVisibilityChange(threshold: 0.15) { board.row(station.id, visible: $0) }
                .onDisappear { board.row(station.id, visible: false) }
            }
        }
        .nioCard(cornerRadius: 22, padding: 18)
    }

    private func errorCard(_ message: String) -> some View {
        HStack(spacing: 10) {
            Image(systemName: "exclamationmark.triangle.fill")
                .foregroundStyle(.orange)
            Text(message)
                .font(.caption)
                .frame(maxWidth: .infinity, alignment: .leading)
            Button("重试") {
                Task { await loadNearbyStations() }
            }
            .font(.caption.weight(.semibold))
        }
        .padding(14)
        .background(Color.orange.opacity(0.10), in: RoundedRectangle(cornerRadius: 16))
    }

    private func selectStation(_ station: NearbyStation, centerOnMap: Bool) {
        selectedStationID = station.stationID
        board.refresh(station.id, model: vehicleViewModel)
        if centerOnMap {
            withAnimation(.easeInOut(duration: 0.3)) {
                cameraPosition = .region(MKCoordinateRegion(
                    center: CLLocationCoordinate2D(latitude: station.latitude, longitude: station.longitude),
                    span: MKCoordinateSpan(latitudeDelta: 0.04, longitudeDelta: 0.04)
                ))
            }
        }
    }

    private func centerOnVehicle(_ vehicle: VehicleCoordinate) {
        cameraPosition = .region(MKCoordinateRegion(
            center: .init(latitude: vehicle.latitude, longitude: vehicle.longitude),
            latitudinalMeters: 16000, longitudinalMeters: 16000
        ))
    }

    private func updateViewport(_ region: MKCoordinateRegion, size: CGSize) {
        let lat = region.center.latitude, lon = region.center.longitude
        let height = region.span.latitudeDelta, width = region.span.longitudeDelta
        guard size.width > 0, size.height > 0, width.isFinite, height.isFinite,
              width > 0, height > 0, CLLocationCoordinate2DIsValid(region.center) else { return }
        let zoom = log2(360 * Double(size.width) / (256 * width))
        guard zoom.isFinite else { return }
        let next = StationViewport(
            latitude: lat, longitude: lon,
            latitudeDelta: min(180, height), longitudeDelta: min(360, width),
            zoomLevel: Int(min(19, max(4, zoom.rounded()))),
            screenRatio: Double(size.height / size.width)
        )
        if let old = viewport, old.zoomLevel == next.zoomLevel,
           abs(old.latitude - lat) < height * 0.005,
           abs(old.longitude - lon) < width * 0.005,
           abs(old.latitudeDelta - height) < height * 0.005,
           abs(old.longitudeDelta - width) < width * 0.005 { return }
        mapRequest = UUID()
        viewport = next
    }

    private func mergeDirectory(_ directory: StationDirectory) {
        for item in directory.items.values where localPins[item.id] == nil {
            guard let lat = item.latitude, let lon = item.longitude,
                  (-90.0...90.0).contains(lat), (-180.0...180.0).contains(lon), lat != 0 || lon != 0 else { continue }
            localPins[item.id] = NearbyStation(stationID: item.id, name: item.stationName,
                latitude: lat, longitude: lon, straightLineDistanceKm: 0)
        }
        if let viewport, let vehicleCoordinate {
            showStations(Array(localPins.values), in: viewport, from: vehicleCoordinate)
            if !stations.isEmpty && errorMessage != nil { errorMessage = nil; mapUsesCache = true }
        }
    }

    private func loadNearbyStations(debounce: Bool = false) async {
        guard let vehicle = vehicleCoordinate, let area = viewport else { return }
        let token = UUID()
        mapRequest = token
        isLoading = true
        errorMessage = nil
        mapUsesCache = false
        if !debounce, let selectedStation { board.refresh(selectedStation.id, model: vehicleViewModel) }
        defer { if mapRequest == token { isLoading = false } }
        do {
            showStations(Array(localPins.values), in: area, from: vehicle)
            if debounce { try await Task.sleep(for: .milliseconds(350)) }
            guard mapRequest == token, viewport == area, !Task.isCancelled else { return }
            let result = try await vehicleViewModel.fetchNearbyStations(
                latitude: vehicle.latitude, longitude: vehicle.longitude, viewport: area
            )
            guard mapRequest == token, viewport == area, !Task.isCancelled else { return }
            for station in result.stations {
                let old = localPins[station.id]
                localPins[station.id] = NearbyStation(stationID: station.id, name: station.name ?? old?.name,
                    latitude: station.latitude, longitude: station.longitude, straightLineDistanceKm: station.straightLineDistanceKm)
            }
            mapUsesCache = result.source == "local"
            showStations(Array(localPins.values), in: area, from: vehicle)
        } catch {
            guard mapRequest == token, viewport == area, !Task.isCancelled, !error.isTaskCancellation else { return }
            showStations(Array(localPins.values), in: area, from: vehicle)
            if stations.isEmpty {
                errorMessage = (error as? LocalizedError)?.errorDescription ?? error.localizedDescription
            } else {
                mapUsesCache = true
            }
        }
    }

    private func showStations(_ pins: [NearbyStation], in area: StationViewport, from vehicle: VehicleCoordinate) {
        let origin = CLLocation(latitude: vehicle.latitude, longitude: vehicle.longitude)
        var visible: [NearbyStation] = []
        for pin in pins {
            guard abs(pin.latitude - area.latitude) <= area.latitudeDelta / 2,
                  abs(pin.longitude - area.longitude) <= area.longitudeDelta / 2 else { continue }
            let distance = origin.distance(from: CLLocation(latitude: pin.latitude, longitude: pin.longitude))
            visible.append(NearbyStation(stationID: pin.stationID, name: pin.name,
                latitude: pin.latitude, longitude: pin.longitude, straightLineDistanceKm: distance / 1000))
        }
        stations = visible.sorted { $0.straightLineDistanceKm < $1.straightLineDistanceKm }
        func centerDistance(_ s: NearbyStation) -> Double {
            let y = (s.latitude - area.latitude) / max(area.latitudeDelta, 0.000001)
            let x = (s.longitude - area.longitude) / max(area.longitudeDelta, 0.000001)
            return x * x + y * y
        }
        board.pins = stations.sorted { centerDistance($0) < centerDistance($1) }.prefix(12).map(\.id)
        if !stations.contains(where: { $0.stationID == selectedStationID }) {
            selectedStationID = stations.first?.stationID
        }
    }


    private func loadEnergyEstimate(
        for station: NearbyStation,
        from vehicleCoordinate: VehicleCoordinate
    ) async {
        guard energyEstimates[station.stationID] == nil else { return }
        loadingEstimateID = station.stationID
        estimateErrorMessage = nil
        defer {
            if loadingEstimateID == station.stationID { loadingEstimateID = nil }
        }
        do {
            let estimate = try await vehicleViewModel.fetchStraightLineEnergy(
                stationID: station.stationID,
                latitude: vehicleCoordinate.latitude,
                longitude: vehicleCoordinate.longitude,
                stationLatitude: station.latitude,
                stationLongitude: station.longitude
            )
            energyEstimates[station.stationID] = estimate
        } catch {
            if !error.isTaskCancellation {
                estimateErrorMessage = (error as? LocalizedError)?.errorDescription
                    ?? error.localizedDescription
            }
        }
    }

    private func inspectStation(_ station: NearbyStation) {
        do {
            let request: InfoRequest
            if let templateRequest {
                request = try templateRequest.replacingStationID(station.stationID)
            } else {
                request = InfoRequest(
                    url: NIOSwapRequestSigner.stationURL(for: station.stationID),
                    headers: [:]
                )
            }
            let existing = savedStations.first {
                ($0.stationID ?? NIOSwapRequestSigner.stationID(from: $0.url)) == station.stationID
            }
            let item = existing ?? SwapStations(context: viewContext)
            if item.isInserted {
                let maximum = savedStations.map(\.index).max() ?? -1
                item.index = maximum == Int16.max ? Int16.max : maximum + 1
            }
            item.stationID = station.stationID
            item.name = station.displayName
            item.url = request.url
            item.headers = request.headers
            savedStations.forEach { $0.selected = ($0 == item) }
            item.selected = true
            try viewContext.save()
            onStationSelected(request, station.displayName, station.stationID)
            isPresented = false
        } catch {
            viewContext.rollback()
            errorMessage = (error as? LocalizedError)?.errorDescription
                ?? "切换站点失败：\(error.localizedDescription)"
        }
    }

    private func openDirections(to station: NearbyStation) {
        let placemark = MKPlacemark(
            coordinate: CLLocationCoordinate2D(latitude: station.latitude, longitude: station.longitude)
        )
        let mapItem = MKMapItem(placemark: placemark)
        mapItem.name = station.displayName
        mapItem.openInMaps(launchOptions: [
            MKLaunchOptionsDirectionsModeKey: MKLaunchOptionsDirectionsModeDriving
        ])
    }
}
