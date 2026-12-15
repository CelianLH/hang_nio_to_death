//! Offline API-contract export. It never loads credentials, starts monitors,
//! opens a database, or sends an upstream/vehicle request.
//!
//! JSON uses `description` for human-readable comments. Models and operations
//! are kept explicit because vehicle/widget responses pass through upstream
//! JSON while the history and order endpoints have stable Rust models.

use std::path::Path;

use serde_json::{Map, Value, json};

use crate::vehicle_control::VehicleAction;

pub fn export(path: &Path) -> Result<(), Box<dyn std::error::Error>> {
    let mut output = serde_json::to_string_pretty(&document())?;
    output.push('\n');
    std::fs::write(path, output)?;
    Ok(())
}

pub fn document() -> Value {
    let mut paths = Map::new();
    let mut add = |path: &str, method: &str, operation: Value| {
        let entry = paths
            .entry(path.to_owned())
            .or_insert_with(|| Value::Object(Map::new()));
        if let Value::Object(methods) = entry {
            methods.insert(method.to_owned(), operation);
        }
    };
    add(
        "/healthz",
        "get",
        operation(
            "health",
            "健康检查",
            "只确认 HTTP 服务可响应，不代表上游凭证、车控或数据同步已就绪。",
            "服务",
            "HealthResponse",
            false,
        ),
    );
    add(
        "/api/v1/status",
        "get",
        operation(
            "serviceStatus",
            "服务配置与轮询状态",
            "返回配置标志、轮询状态与本地数据库计数。原有单租户模式公开；PostgreSQL 多租户模式要求租户 API key。",
            "服务",
            "ServiceStatus",
            false,
        ),
    );
    let mut events = operation(
        "subscribeEvents",
        "订阅租户车辆与进行中订单变化",
        "只读 SSE。首次连接发送 ready；Last-Event-ID 在最近 256 条窗口内按序补发，否则发送 resync。车辆与订单事件仅在规范化状态变化时发送；15 秒 comment heartbeat 不触发刷新。每租户独立事件表和广播通道。App 应在 ready/resync 后合并防抖地刷新 dashboard 和 active orders；业务事件按 id 去重并刷新对应 REST 接口。断线重连使用 Last-Event-ID，401/403 等待凭证更新，429/5xx/超时使用带 jitter 的指数退避（1s、2s、4s，最高 30s）。前台只保持一条连接，进入后台取消连接。",
        "服务",
        "Error",
        true,
    );
    events["parameters"] = json!([{"name":"Last-Event-ID","in":"header","required":false,"schema":{"type":"string"},"description":"上次已处理的业务事件 id；省略时发送 ready。"}]);
    events["responses"]["200"] = json!({"description":"SSE stream；retry: 3000，id 为租户内递增整数；响应头含 no-cache 和 X-Accel-Buffering: no。","content":{"text/event-stream":{"schema":{"type":"string"},"examples":{"ready":{"value":"id: 42\nevent: ready\nretry: 3000\ndata: {\"schema_version\":1,\"revision\":42,\"reason\":\"initial_connect\",\"occurred_at\":\"2026-11-05T00:00:00Z\"}\n\n"},"changed":{"value":"id: 43\nevent: vehicle_changed\nretry: 3000\ndata: {\"schema_version\":1,\"revision\":43,\"reason\":\"vehicle_status_changed\",\"occurred_at\":\"2026-11-05T00:00:03Z\"}\n\n"},"resync":{"value":"id: 43\nevent: resync\nretry: 3000\ndata: {\"schema_version\":1,\"revision\":43,\"reason\":\"cursor_unavailable\",\"occurred_at\":\"2026-11-05T00:01:00Z\"}\n\n"}}}}});
    add("/api/v1/events", "get", events);

    let mut sms = operation(
        "sendNioLoginSms",
        "发送 NIO 登录验证码",
        "需配置 API_KEY 与 32 位 NIO_DEVICE_ID；每次调用只向 NIO 发送一条短信请求。进程内只保留一个挑战，600 秒有效；不自动重试。上游请求不带 Black-Box。",
        "账户",
        "NioSmsChallenge",
        true,
    );
    sms["requestBody"] = request_body("NioSmsInput", "中国大陆 11 位手机号；只用于本次上游请求。");
    error(&mut sms, "400", "手机号无效。");
    error(&mut sms, "502", "NIO 拒绝请求或上游不可用。");
    error(&mut sms, "503", "缺少 API_KEY 或 NIO_DEVICE_ID。");
    add("/api/v1/auth/sms", "post", sms);
    let mut login = operation(
        "loginWithNioSms",
        "提交 NIO 短信验证码",
        "挑战在发送上游请求前即消费；请求结果不明时也不重试。成功响应含敏感 token，Cache-Control: no-store。租户模式加密回写 PostgreSQL；同时热更新当前进程中运行中的车辆客户端 token（或由待登录配置热初始化客户端），无需重启服务。",
        "账户",
        "NioLoginResult",
        true,
    );
    login["requestBody"] = request_body(
        "NioLoginInput",
        "使用最近一条短信请求的 challenge_id 与 6 位验证码。",
    );
    error(&mut login, "400", "验证码或挑战无效、过期、已使用。");
    error(&mut login, "502", "NIO 拒绝登录或上游不可用。");
    error(&mut login, "503", "缺少 API_KEY 或 NIO_DEVICE_ID。");
    add("/api/v1/auth/login", "post", login);

    let mut swaps = operation(
        "listSwaps",
        "换电历史",
        "默认只返回 confirmed 记录；include_candidates=true 时包含站点观察候选。多租户模式要求租户 API key。",
        "换电与订单",
        "SwapEventPage",
        false,
    );
    swaps["parameters"] = json!([
        integer_query(
            "limit",
            50,
            1,
            200,
            "每页条数；服务端会将越界数值夹到 1…200。"
        ),
        offset_query(),
        query(
            "include_candidates",
            json!({"type":"boolean", "default":false}),
            "是否包含未由订单确认的候选记录。"
        )
    ]);
    query_errors(&mut swaps);
    add("/api/v1/swaps", "get", swaps);
    let mut stats = operation(
        "energyStats",
        "换电与充电区间统计",
        "按 [from,to) 统计已确认换电；当月换电次数按北京时间自然月单独统计。费用和换电电量仅汇总已知数据并附覆盖条数；充电电量优先由相邻功率采样积分，缺功率时用最近一次换上电池容量乘 SOC 增量估算；超过 15 分钟的采样间隔不推算。",
        "换电与订单",
        "EnergyStats",
        true,
    );
    stats["parameters"] = json!([
        {"name":"from","in":"query","required":true,"schema":{"type":"string","format":"date-time"},"description":"起点，含；RFC3339。"},
        {"name":"to","in":"query","required":true,"schema":{"type":"string","format":"date-time"},"description":"终点，不含；RFC3339，最多十年。"}
    ]);
    query_errors(&mut stats);
    add("/api/v1/energy/stats", "get", stats);

    let mut swap = operation(
        "getSwap",
        "换电记录详情",
        "按本地记录 ID 查询，不以订单号替代记录 ID。多租户模式要求租户 API key。",
        "换电与订单",
        "SwapEvent",
        false,
    );
    swap["parameters"] = json!([path_parameter("id", "本地换电记录 ID。")]);
    error(&mut swap, "404", "not_found：记录不存在。");
    add("/api/v1/swaps/{id}", "get", swap);
    add(
        "/api/v1/orders/active",
        "get",
        operation(
            "activeOrders",
            "进行中服务订单",
            "最多返回 20 条当前进行中的订单，与已完成换电历史分开。站点身份只有取得可核验 ID 后才补充。",
            "换电与订单",
            "ActiveServiceOrderPage",
            true,
        ),
    );
    let mut create_swap_order = operation(
        "createSwapOrder",
        "一键创建换电订单",
        "有真实订单副作用。客户端只提交换电站 ID 和精确确认文字；后端在下单锁内重新核对同一站点的实时状态、采集时间和坐标，再顺序执行一次 /swap/scan 和一次 /swap。状态未知或过期时不发创建请求。车辆、车型和目标电池档位全部来自服务端配置，任何一步失败都不会自动重试。",
        "换电与订单",
        "CreateSwapOrderOutcome",
        true,
    );
    create_swap_order["security"] = json!([
        {"BearerAuth":[], "VehicleControlKey":[]}, {"ApiKeyAuth":[], "VehicleControlKey":[]}
    ]);
    create_swap_order["requestBody"] = request_body(
        "CreateSwapOrderInput",
        "仅接受站点 ID 和精确确认文字；不接受客户端坐标、车辆 ID、车型或电池档位。",
    );
    error(
        &mut create_swap_order,
        "400",
        "invalid_request / invalid_swap_order：JSON、站点 ID 或确认文字无效。",
    );
    error(
        &mut create_swap_order,
        "401",
        "unauthorized：普通 API Key 或复用的车控 Key 缺失/不匹配。",
    );
    error(
        &mut create_swap_order,
        "409",
        "swap_station_not_verified：站点、可换状态或新鲜度未核实，未发创建请求；swap_order_rejected：上游业务拒绝；不得自动重试。",
    );
    error(
        &mut create_swap_order,
        "502",
        "upstream_error / swap_order_failed：站点查询、解密、签名、传输或响应处理失败。",
    );
    error(
        &mut create_swap_order,
        "503",
        "swap_order_disabled / station_template_not_configured：换电下单或站点模板未配置。",
    );
    create_swap_order["x-side-effects"] = json!("creates-real-swap-order");
    create_swap_order["x-no-automatic-retry"] = json!(true);
    add("/api/v1/swap-orders", "post", create_swap_order);

    let mut coupons = operation(
        "availableCoupons",
        "可用卡券",
        "按国内版卡包的 available 状态查询，可分页；使用服务端已配置的 NIO 账号，不接受客户端上游凭据。",
        "卡券与签到",
        "AvailableCouponsPage",
        true,
    );
    coupons["parameters"] = json!([
        integer_query("limit", 20, 1, 100, "每页条数，1…100。"),
        offset_query()
    ]);
    query_errors(&mut coupons);
    upstream_errors(&mut coupons, "rewards_disabled：NIO 账号未配置。");
    add("/api/v1/coupons/available", "get", coupons);

    let mut check_in = operation(
        "checkIn",
        "立即签到",
        "手动调用一次国内版每日签到，与服务器每日随机签到共用北京时间日期去重记录。请求明确未发出（连接失败）时最多自动重试 3 次；可能已被上游处理的失败不重试。返回本次签到状态、积分和连续天数。",
        "卡券与签到",
        "CheckInOutcome",
        true,
    );
    upstream_errors(&mut check_in, "rewards_disabled：NIO 账号未配置。");
    error(
        &mut check_in,
        "409",
        "check_in_already_attempted：该北京时间日期已有签到尝试。",
    );
    error(
        &mut check_in,
        "500",
        "check_in_result_not_recorded：签到结果未能写入数据库；请先核对 App 内签到状态。",
    );
    check_in["x-side-effects"] = json!("performs-daily-check-in");
    check_in["x-retry-policy"] = json!(
        "Retry only connection failures before the request is sent, up to 3 attempts per Beijing day; ambiguous failures are not retried."
    );
    add("/api/v1/check-in", "post", check_in);

    let mut stations = operation(
        "listStations",
        "站点目录与搜索",
        "无关键词时读取站点目录，有关键词时并行搜索蔚来与缓存，按站点 ID 合并。",
        "站点",
        "SwapStationPage",
        true,
    );
    stations["parameters"] = json!([
        integer_query("limit", 50, 1, 200, "每页条数，越界数值夹到 1…200。"),
        offset_query(),
        query(
            "q",
            json!({"type":"string"}),
            "可选搜索词，去除前后空白；在站点 ID、名称、地址和运营商名称中做不区分大小写的包含匹配。"
        )
    ]);
    query_errors(&mut stations);
    upstream_errors(
        &mut stations,
        "vehicle_not_configured：未配置 NIO 会话且本地无匹配结果。",
    );
    add("/api/v1/stations", "get", stations);
    let mut remote_station_search = operation(
        "searchSwapStations",
        "按名称搜索蔚来换电站",
        "每次查询蔚来远端地图，按站点 ID 合并本地目录，仅保留 recharge 分类中 sub_type=PowerSwap 且 ID 为 PS-NIO-* 的项目，并把名称、ID、地址和经纬度幂等写回本地目录。",
        "站点",
        "SwapStationSearchResult",
        true,
    );
    remote_station_search["parameters"] = json!([{
        "name":"name", "in":"query", "required":true,
        "description":"换电站名称关键词；服务端移除首尾空白，限制为 1…100 个非控制字符。",
        "schema":{"type":"string", "minLength":1, "maxLength":100}
    }]);
    error(
        &mut remote_station_search,
        "400",
        "invalid_request：名称为空、过长或含控制字符。",
    );
    upstream_errors(
        &mut remote_station_search,
        "vehicle_not_configured：远端搜索所需 NIO 会话未配置。",
    );
    add("/api/v1/stations/search", "get", remote_station_search);
    let mut nearby = operation(
        "nearbySwapStations",
        "附近换电站地图结果",
        "按视窗中心和缩放查询换电站。提供车辆坐标时按距车直线距离排序。上游失败时可按视野跨度返回缓存，结果不保证完整。",
        "站点",
        "NearbyStationResult",
        true,
    );
    nearby["requestBody"] = request_body(
        "NearbyStationsRequest",
        "搜索中心坐标仅发送给上游地图接口，不写入响应。",
    );
    error(&mut nearby, "400", "invalid_request：经纬度无效。");
    upstream_errors(&mut nearby, "vehicle_not_configured：NIO 会话未配置。");
    nearby["x-read-only-calculation"] = json!(true);
    add("/api/v1/stations/nearby", "post", nearby);
    let mut station = operation(
        "getStation",
        "站点目录详情",
        "只读取本地站点目录，不请求实时库存。",
        "站点",
        "SwapStation",
        true,
    );
    station["parameters"] = json!([path_parameter("id", "站点 ID。")]);
    error(
        &mut station,
        "404",
        "station_not_found：目录中不存在该站点。",
    );
    add("/api/v1/stations/{id}", "get", station);
    let mut live = operation(
        "liveStation",
        "站点实时库存与费率",
        "通过已配置站点模板发送一次实时只读请求。保留上游完整分时费率、当前费率、状态标签、扫码可用性和通知；队列及电池充电时间字段明确区分未知。可换 75 kWh 电池仍按容量=75、未占用、progress≥92 筛选，但不保证到站即可换。未知目录 ID 仍可通过有效模板查询。",
        "站点",
        "StationLiveStatus",
        true,
    );
    live["parameters"] = json!([{
        "name":"id", "in":"path", "required":true, "description":"PS-NIO- 开头的站点 ID，最长 128 字节，只允许 ASCII 字母、数字、连字符与下划线。",
        "schema":{"type":"string", "pattern":"^PS-NIO-[A-Za-z0-9_-]*$", "maxLength":128}
    }]);
    error(&mut live, "400", "invalid_request：站点 ID 无效。");
    upstream_errors(
        &mut live,
        "station_template_not_configured：站点请求模板未配置。",
    );
    add("/api/v1/stations/{id}/live", "get", live);
    let mut nearest = operation(
        "nearestStationLive",
        "离车最近换电站实时库存与费率",
        "读取一次车辆状态中的定位，使用 NIO CN 只读地图接口查找直线距离最近的换电站，再按站点模板查询一次实时库存与费率。响应与 liveStation 相同，并附带车到站的地理直线距离；不返回车辆坐标。最近站点的名称与坐标会幂等写入本地站点目录。",
        "站点",
        "NearestStationLive",
        true,
    );
    upstream_errors(
        &mut nearest,
        "vehicle_not_configured / vehicle_position_unavailable / no_nearby_station / station_template_not_configured：NIO 会话、车辆定位、附近站点或站点模板不可用。",
    );
    add("/api/v1/stations/nearest", "get", nearest);

    let mut straight_line = operation(
        "estimateStraightLineEnergy",
        "直线距离与粗估电耗",
        "只读试算：使用请求体中的车辆坐标与站点坐标计算地理直线距离，能耗只读取后端每日计算并持久化的最近累计100公里缓存；本请求不查询行程上游、不写数据库。未知目录站点可同时提供附近查询得到的站点坐标，坐标只做范围校验，不独立核验其与站点ID的对应关系。不会返回车辆原始坐标；不是道路驾车路线，不含实时路况或通行费。",
        "站点",
        "StraightLineEnergyEstimate",
        true,
    );
    straight_line["parameters"] = json!([{
        "name":"id", "in":"path", "required":true,
        "description":"PS-NIO- 开头的站点 ID；目录未知时需在请求体提供站点坐标。",
        "schema":{"type":"string","pattern":"^PS-NIO-[A-Za-z0-9_-]+$","maxLength":128}
    }]);
    straight_line["requestBody"] = request_body(
        "StraightLineEnergyRequest",
        "车辆坐标只用于本次直线计算，不写入结果；可选站点坐标必须成对提供。",
    );
    error(
        &mut straight_line,
        "400",
        "invalid_request：站点 ID、车辆坐标或可选站点坐标无效。",
    );
    error(
        &mut straight_line,
        "404",
        "station_not_found：目录中不存在该站点，且未提供站点坐标。",
    );
    error(
        &mut straight_line,
        "422",
        "station_coordinates_unavailable：目录站点无有效坐标，且未提供站点坐标。",
    );
    error(
        &mut straight_line,
        "500",
        "energy_cache_error：每日能耗缓存读取失败。",
    );
    straight_line["x-read-only-calculation"] = json!(true);
    add(
        "/api/v1/stations/{id}/straight-line-energy",
        "post",
        straight_line,
    );

    let mut status = operation(
        "vehicleStatus",
        "车辆状态",
        "透传 NIO 车辆状态 JSON；有有效 GPS 时尝试保存本地快照。保存失败只记录日志，不丢弃成功的上游状态响应。",
        "车辆",
        "UpstreamVehicleStatus",
        true,
    );
    upstream_errors(&mut status, "vehicle_not_configured：车辆凭证未配置。");
    add("/api/v1/vehicle/status", "get", status);
    let mut widget = operation(
        "vehicleWidgetInfo",
        "车辆 Widget 状态",
        "透传 NIO Widget 信息 JSON。调用方需检查 result_code，并与车辆状态接口核对 vehicle_id。",
        "车辆",
        "UpstreamWidgetInfo",
        true,
    );
    upstream_errors(&mut widget, "vehicle_not_configured：车辆凭证未配置。");
    add("/api/v1/vehicle/widget-info", "get", widget);
    let mut history = operation(
        "vehicleHistory",
        "本地位置采样历史",
        "按采样时间倒序返回历史 GPS 点；采样轨迹不等同于 NIO 官方行程，不能用它替代行程里程或推导能耗。",
        "车辆",
        "VehicleSnapshotPage",
        true,
    );
    history["parameters"] = json!([integer_query(
        "limit",
        2000,
        1,
        2000,
        "单次返回点数，越界数值夹到 1…2000；历史采样不再滚动删除。"
    )]);
    query_errors(&mut history);
    add("/api/v1/vehicle/history", "get", history);

    let mut current = operation(
        "currentCharging",
        "最新充电会话采样",
        "读取最近最多 5000 个充电采样点，按车辆变化或相邻点间隔超过 15 分钟划分会话，再以时间正序返回最新会话。最新会话不必仍在充电。",
        "充电",
        "VehicleChargingSamplePage",
        true,
    );
    current["responses"]["200"]["description"] = json!("最新充电会话采样；没有数据时 items=[]。");
    add("/api/v1/vehicle/charging/current", "get", current);
    let mut sessions = operation(
        "chargingSessions",
        "充电会话列表",
        "从历史充电采样点生成会话摘要；保留现有 15 分钟分段规则，以最新会话在前返回。",
        "充电",
        "VehicleChargingSessionPage",
        true,
    );
    sessions["parameters"] = json!([integer_query(
        "limit",
        50,
        1,
        100,
        "会话数，越界数值夹到 1…100。"
    )]);
    query_errors(&mut sessions);
    add("/api/v1/vehicle/charging/sessions", "get", sessions);
    let mut session = operation(
        "chargingSession",
        "指定充电会话采样",
        "使用会话列表返回的 ID 查询，采样按时间正序返回。ID 由会话起点生成。",
        "充电",
        "VehicleChargingSamplePage",
        true,
    );
    session["parameters"] = json!([path_parameter(
        "id",
        "会话列表返回的 ID，例如 1791534600000:vehicle-example；作为路径片段需 URL 编码。"
    )]);
    error(
        &mut session,
        "404",
        "charging_session_not_found：历史数据中找不到会话。",
    );
    add("/api/v1/vehicle/charging/sessions/{id}", "get", session);

    let mut trips = operation(
        "vehicleTrips",
        "已保存行程",
        "立即返回数据库中已保存的行程，不等待上游；每次读取异步触发一次去重的上游同步，更新后的数据需再次查询才能看到。首次回填过程中可能返回空页或不完整历史。最高速度、累计里程及急加速/急减速/急转弯次数为可选字段，上游缺失时为 null。能耗只接受上游详情实际返回的 trip_eng，不从 SOC、价格或电池容量猜测。",
        "行程",
        "VehicleTripPage",
        true,
    );
    trips["parameters"] = json!([
        integer_query(
            "count",
            20,
            1,
            100,
            "目标条数，越界数值夹到 1…100；同一秒内的行程不会跨页拆分，实际数量可能略多。"
        ),
        query(
            "query_time",
            json!({"type":"integer", "format":"int64"}),
            "数据库查询时间上界（不含），Unix 秒。省略时从最新开始；下一页使用响应的 next_query_time。"
        )
    ]);
    query_errors(&mut trips);
    error(&mut trips, "500", "database_error：行程表读取失败。");
    error(
        &mut trips,
        "503",
        "vehicle_not_configured：车辆凭证未配置。",
    );
    add("/api/v1/vehicle/trips", "get", trips);

    let mut trip_track = operation(
        "vehicleTripTrack",
        "行程轨迹",
        "返回数据库中已保存的官方 GPS 轨迹点，按采样时间升序。数据来自上游行程详情的 track 字段，约每 10 秒一个采样点；首次同步完成前可能返回 404。轨迹只属于该行程，不与其他行程拼接，也不用于推导里程或能耗。",
        "行程",
        "VehicleTripTrack",
        true,
    );
    trip_track["parameters"] = json!([path_parameter(
        "journey_id",
        "上游 journey_id；只允许 ASCII 字母、数字、连字符与下划线，最长 128 字节。"
    )]);
    error(
        &mut trip_track,
        "400",
        "invalid_journey_id：journey_id 含不允许的字符或为空。",
    );
    error(
        &mut trip_track,
        "404",
        "trip_track_not_found：该行程没有已保存的轨迹。",
    );
    error(
        &mut trip_track,
        "503",
        "vehicle_not_configured：车辆凭证未配置。",
    );
    add(
        "/api/v1/vehicle/trips/{journey_id}/track",
        "get",
        trip_track,
    );

    let mut route_switch = operation(
        "vehicleRouteSwitch",
        "查询发送到车机功能开关",
        "代理 NIO `/app/api/pe/v1/route/send-vehicle/switch`，始终使用当前租户绑定的 vehicle_id，不接受调用方指定任意车辆。",
        "车辆",
        "SendRouteSwitchOutcome",
        true,
    );
    error(
        &mut route_switch,
        "502",
        "send_route_upstream_error：上游失败。",
    );
    error(
        &mut route_switch,
        "503",
        "vehicle_not_configured：车辆凭证未配置。",
    );
    add("/api/v1/vehicle/route/switch", "get", route_switch);

    let mut route_plan = operation(
        "planVehicleRoute",
        "规划加电路线（获取官方 route_id 与沿途补能方案）",
        "只读代理 NIO `POST /app/api/pe/v6/power/energymap-multi`，默认以当前绑定车辆定位为起点，自动规划至目的地（可含途经点），返回官方 route_id、行程摘要、沿途推荐换电/充电站与可直接发车机的 poi_list。",
        "车辆",
        "PlanRouteOutcome",
        true,
    );
    route_plan["requestBody"] = request_body("PlanRouteInput", "目标目的地与可选途经点列表。");
    error(
        &mut route_plan,
        "400",
        "invalid_send_route_input：POI 列表为空或坐标/字段无效。",
    );
    error(
        &mut route_plan,
        "422",
        "vehicle_position_unavailable：未提供显式起点且车辆当前位置不可用。",
    );
    error(
        &mut route_plan,
        "502",
        "route_plan_failed / send_route_rejected / send_route_upstream_error：上游规划失败或不可用。",
    );
    error(
        &mut route_plan,
        "503",
        "vehicle_not_configured：车辆凭证未配置。",
    );
    add("/api/v1/vehicle/route/plan", "post", route_plan);

    let mut inputs = operation(
        "departureForecastInputs",
        "读取已规划路线的出发前估算参数（默认关闭）",
        "使用同一租户、同一组规划令牌及选中的方案 ID。需要普通 API_KEY、NIO_DEPARTURE_ENERGY_ENABLED 和 NIO_DEPARTURE_FORECAST_INPUTS_ENABLED。未确认坐标系不查地形和天气。每项查询另需服务端开关和本次明确同意。只读，不发车机、不写数据库。",
        "行程",
        "ForecastInputs",
        true,
    );
    inputs["requestBody"] = request_body(
        "InputsRequest",
        "最多 8 KiB；只接受已有规划，不接受任意坐标、网址或外部路线。",
    );
    error(
        &mut inputs,
        "400",
        "invalid_request：参数、时间或令牌格式无效。",
    );
    error(
        &mut inputs,
        "404",
        "departure_inputs_disabled：未启用；forecast_plan_unavailable：规划过期、重启或被淘汰，或与当前租户和方案不匹配，请重新规划。",
    );
    error(&mut inputs, "413", "payload_too_large：正文超过 8 KiB。");
    add("/api/v1/vehicle/route/forecast-inputs", "post", inputs);

    let mut preview = operation(
        "previewRouteEnergy",
        "按选中路线估算出发前耗电（默认关闭）",
        "只读试算，始终需要普通 API_KEY。仅读取提交的路线和车辆参数，不读车况、不发车机、不落库。仅在服务端开启天气、用户明确同意、无手工温度且空调未关闭时，向 Open-Meteo 查询粗略格点气温。天气不可用仍可试算。结果不是实测或补能承诺。",
        "行程",
        "ForecastResponse",
        true,
    );
    preview["requestBody"] = request_body(
        "ForecastRequest",
        "最多 128 KiB；使用米、秒、摄氏度、kW、kWh。",
    );
    error(
        &mut preview,
        "400",
        "invalid_request：请求不是 JSON、字段未知或输入超出范围。",
    );
    error(
        &mut preview,
        "404",
        "departure_forecast_disabled：未启用 NIO_DEPARTURE_ENERGY_ENABLED。",
    );
    error(&mut preview, "413", "payload_too_large：正文超过 128 KiB。");
    add("/api/v1/vehicle/route/energy-preview", "post", preview);

    let mut route_send = operation(
        "sendVehicleRoute",
        "发送导航路线/目的地到车机",
        "单次代理 NIO `POST /app/api/pe/v1/route/send-vehicle`，不自动重试。当未提供 route_id 且未禁用 auto_plan 时，后端会先以车辆当前定位调用 `POST /app/api/pe/v6/power/energymap-multi` 自动获取官方 route_id、行程摘要与沿途推荐补能站点后再下发车机。若上游返回 popup_message 且包含非空按钮 action，后端会签发 5 分钟内有效的单次 confirmation_token 供确认接口原样重放。",
        "车辆",
        "SendRouteOutcome",
        true,
    );
    route_send["requestBody"] = request_body("SendRouteInput", "路线 POI 列表与可选行程摘要。");
    route_send["x-no-automatic-retry"] = json!(true);
    error(
        &mut route_send,
        "400",
        "invalid_send_route_input：POI 列表为空或坐标/字段无效。",
    );
    error(
        &mut route_send,
        "422",
        "vehicle_position_unavailable：自动规划时缺少车辆当前位置。",
    );
    error(
        &mut route_send,
        "502",
        "route_plan_failed / send_route_rejected / send_route_upstream_error：上游规划或发送被拒绝或不可用。",
    );
    error(
        &mut route_send,
        "503",
        "vehicle_not_configured：车辆凭证未配置。",
    );
    error(
        &mut route_send,
        "504",
        "send_route_result_unknown：上游超时或断连，无法确认车机是否已收到路线，切勿自动重试。",
    );
    add("/api/v1/vehicle/route/send", "post", route_send);

    let mut route_confirm = operation(
        "confirmSendVehicleRoute",
        "确认服务端发送路线弹窗",
        "消费 confirmation_token 并以用户选择的 btn_action 原样重放绑定到当前租户与车辆的原始路线，单次发送不自动重试。",
        "车辆",
        "SendRouteOutcome",
        true,
    );
    route_confirm["requestBody"] = request_body(
        "ConfirmSendRouteInput",
        "确认令牌与服务端弹窗返回的非空 btn_action。",
    );
    route_confirm["x-no-automatic-retry"] = json!(true);
    error(
        &mut route_confirm,
        "400",
        "invalid_btn_action：action 不在弹窗允许集合内。",
    );
    error(
        &mut route_confirm,
        "409",
        "vehicle_changed：绑定车辆已变更。",
    );
    error(
        &mut route_confirm,
        "410",
        "confirmation_expired：确认令牌无效、已使用或已过期。",
    );
    error(
        &mut route_confirm,
        "502",
        "send_route_rejected / send_route_upstream_error：上游拒绝或不可用。",
    );
    error(
        &mut route_confirm,
        "504",
        "send_route_result_unknown：上游超时或断连，发送结果未知。",
    );
    add("/api/v1/vehicle/route/send/confirm", "post", route_confirm);

    let mut profile = operation(
        "vehicleProfile",
        "车辆身份与图片地址",
        "返回车辆显示名、车型、颜色和上游图片地址，并说明后端是否已缓存图片字节。启动时后台从上游 switch/cars 拉取并写入当前租户的 vehicle_profile；图片按上游 URL 缓存，URL 不变就复用，不按天轮询。首次尚未完成或上游失败时本接口会同步补拉一次，仍失败返回 404。",
        "车辆",
        "VehicleProfile",
        true,
    );
    error(
        &mut profile,
        "404",
        "vehicle_profile_not_found：车辆画像尚未成功拉取。",
    );
    error(
        &mut profile,
        "503",
        "vehicle_not_configured：车辆凭证未配置。",
    );
    add("/api/v1/vehicle/profile", "get", profile);

    let mut image = json!({
        "operationId": "vehicleImage",
        "summary": "车辆图片",
        "description": "返回后端缓存的车辆图片字节，Content-Type 取自上游响应。图片按上游 URL 缓存：URL 不变就一直复用，只有 URL 变化或本地缺字节时才重新下载；启动时拉取一次，不按天轮询。响应带 Cache-Control: public, max-age=86400 与 ETag（图片 sha256），If-None-Match 命中时返回 304。",
        "tags": ["车辆"],
        "security": [{"BearerAuth": []}, {"ApiKeyAuth": []}],
        "responses": {"200": {"description": "图片字节。", "content": {
            "image/png": {"schema": {"type": "string", "format": "binary"}},
            "image/jpeg": {"schema": {"type": "string", "format": "binary"}}
        }}}
    });
    error(
        &mut image,
        "401",
        "unauthorized：普通 API Key 缺失/不匹配。",
    );
    error(
        &mut image,
        "404",
        "vehicle_image_not_found：后端尚未缓存图片。",
    );
    error(
        &mut image,
        "503",
        "vehicle_not_configured：车辆凭证未配置。",
    );
    add("/api/v1/vehicle/image", "get", image);

    let mut action = operation(
        "vehicleAction",
        "远程车辆指令",
        "有真实车辆副作用。需普通 API Key 和独立车控 Key；车控默认关闭。客户端必须显式确认，禁止自动重试。解锁车门与启动授权是不同动作。服务端保留车控配置、PIN、TLS、状态检查和单指令互斥规则。",
        "车控",
        "ActionOutcome",
        true,
    );
    action["security"] = json!([
        {"BearerAuth":[], "VehicleControlKey":[]}, {"ApiKeyAuth":[], "VehicleControlKey":[]}
    ]);
    action["requestBody"] = request_body(
        "ActionInput",
        "单次车控指令。PIN、Token 与证书始终来自服务端，不能由客户端提交。",
    );
    error(
        &mut action,
        "401",
        "unauthorized：普通 API Key 或独立车控 Key 缺失/不匹配。",
    );
    error(
        &mut action,
        "400",
        "invalid_request / invalid_vehicle_action：JSON、确认文字或动作参数无效。",
    );
    error(
        &mut action,
        "409",
        "vehicle_state_unsafe / vehicle_action_unverified：状态不安全，或已接受指令但未确认目标状态；不得自动重试。",
    );
    error(
        &mut action,
        "502",
        "vehicle_action_failed：TLS、上游传输、动作接受或响应处理失败。",
    );
    error(
        &mut action,
        "503",
        "vehicle_control_disabled / vehicle_pin_unavailable：服务端车控未配置或缺少可用 PIN。",
    );
    action["x-side-effects"] = json!("physical-vehicle-control");
    add("/api/v1/vehicle/action", "post", action);

    let mut register_la_token = operation(
        "registerLiveActivityToken",
        "注册 iOS Live Activity APNs 推送令牌",
        "上传设备的 pushToStartToken（iOS 17.2+ 远程启动实时活动）或单个活动专属的 pushToken（用于远程更新与结束活动）。服务端不会在日志或状态接口中暴露原始令牌。",
        "车辆",
        "LiveActivityTokenResponse",
        true,
    );
    register_la_token["requestBody"] = request_body(
        "LiveActivityTokenRegistration",
        "设备标识、令牌类型（push_to_start 或 activity_update）、十六进制 APNs Token 与可选活动上下文。",
    );
    error(
        &mut register_la_token,
        "400",
        "invalid_live_activity_token：device_id、push_token 或 activity_id 格式无效。",
    );
    add("/api/v1/live-activities/tokens", "post", register_la_token);

    let mut delete_la_token = operation(
        "deleteLiveActivityToken",
        "注销 iOS Live Activity APNs 推送令牌",
        "按 device_id（及可选 token_kind、activity_id）移除已注册的 Live Activity 推送令牌。",
        "车辆",
        "DeleteLiveActivityTokensResponse",
        true,
    );
    delete_la_token["requestBody"] = request_body(
        "LiveActivityTokenDeleteInput",
        "需要注销的设备标识与可选活动过滤条件。",
    );
    error(
        &mut delete_la_token,
        "400",
        "invalid_live_activity_token：device_id 或 activity_id 格式无效。",
    );
    add("/api/v1/live-activities/tokens", "delete", delete_la_token);

    let la_status = operation(
        "liveActivityStatus",
        "查询 Live Activity APNs 推送状态",
        "返回服务端 APNs 推送是否已配置、当前有效令牌数量、最近活跃会话摘要与模拟推送运行状态，不返回任何原始推送令牌。",
        "车辆",
        "LiveActivityPushStatus",
        true,
    );
    add("/api/v1/live-activities/status", "get", la_status);

    let mut start_la_sim = operation(
        "startLiveActivitySimulation",
        "启动 Live Activity 后端模拟推送测试",
        "立即向已注册的 pushToStart 令牌发送模拟 start 推送，随后在后台按设定间隔连续发送多步 update 推送（如充电电量持续增长或换电排队倒计时）并自动发送 end 结束。运行期间暂停真实车况轮询对实时活动的覆盖。",
        "车辆",
        "LiveActivitySimulationOutcome",
        true,
    );
    start_la_sim["requestBody"] = request_body(
        "LiveActivitySimulationRequest",
        "模拟模式（charging 或 swapQueue）、推送间隔、步数及可选目标设备 ID。",
    );
    error(
        &mut start_la_sim,
        "400",
        "no_live_activity_tokens / invalid_live_activity_token：无有效推送令牌或参数无效。",
    );
    error(
        &mut start_la_sim,
        "503",
        "apns_not_configured：服务端未配置 APNs 凭证。",
    );
    add("/api/v1/live-activities/simulation", "post", start_la_sim);

    let mut stop_la_sim = operation(
        "stopLiveActivitySimulation",
        "停止 Live Activity 后端模拟推送测试",
        "立即终止正在运行的后端模拟推送任务，并向活动更新令牌发送 APNs end 推送以关闭灵动岛与锁屏实时活动。",
        "车辆",
        "LiveActivitySimulationStopOutcome",
        true,
    );
    stop_la_sim["requestBody"] =
        request_body("LiveActivitySimulationStopInput", "可选目标设备 ID。");
    add("/api/v1/live-activities/simulation", "delete", stop_la_sim);

    let mut poll = operation(
        "manualPoll",
        "手动站点轮询",
        "请求一次已配置站点库存读取并保存快照，可能形成站点差分候选。已有轮询时返回 skipped；不会排队重复请求。候选不等同于已确认订单。",
        "维护",
        "PollOutcome",
        true,
    );
    upstream_errors(&mut poll, "station_not_configured：站点轮询未配置。");
    poll["x-side-effects"] = json!("database-write-and-upstream-read");
    add("/api/v1/poll", "post", poll);
    let mut import = operation(
        "importOrder",
        "导入已完成换电订单",
        "按 order_no 幂等插入或更新本地记录，保留现有候选匹配与电量来源规则。满足匹配窗口和站点条件时会异步触发一次站点轮询。请求体上限 256 KiB。",
        "维护",
        "SwapEvent",
        true,
    );
    import["requestBody"] = request_body(
        "ImportedOrder",
        "已完成订单资料；精确换电量仅由 energy_kwh 提供。",
    );
    error(
        &mut import,
        "400",
        "invalid_request：JSON、订单号或电池/电量数值无效。",
    );
    import["x-side-effects"] = json!("database-write-and-conditional-upstream-read");
    add("/api/v1/orders/import", "post", import);
    add(
        "/mcp",
        "post",
        json!({
            "operationId":"mcpJsonRpc",
            "summary":"MCP Streamable HTTP endpoint",
            "description":"受 API_KEY 或已启用的 OAuth Bearer token 保护的 MCP JSON-RPC 端点，支持 2026-07-28 无会话协议及 2025-11-25 初始化。暴露除车控外的后端能力，包括可用卡券、签到和真实换电下单。换电下单仍要求 X-Vehicle-Control-Key；签到仅对未发出的连接失败重试，下单不自动重试。",
            "tags":["服务"],
            "security":[{"ApiKeyAuth":[]},{"BearerAuth":[]}],
            "requestBody":{"required":true,"content":{"application/json":{"schema":{"type":"object"}}}},
            "responses":{"200":{"description":"MCP JSON-RPC response"},"401":{"description":"Unauthorized"}}
        }),
    );
    add(
        "/.well-known/oauth-protected-resource/mcp",
        "get",
        json!({"operationId":"mcpProtectedResourceMetadata","summary":"MCP OAuth 资源元数据","responses":{"200":{"description":"OAuth 已启用"},"404":{"description":"OAuth 未启用"}}}),
    );
    add(
        "/.well-known/oauth-authorization-server",
        "get",
        json!({"operationId":"mcpAuthorizationServerMetadata","summary":"OAuth 授权服务器元数据","responses":{"200":{"description":"OAuth 已启用"},"404":{"description":"OAuth 未启用"}}}),
    );
    add(
        "/oauth/register",
        "post",
        json!({"operationId":"registerMcpClient","summary":"注册 OAuth 公共客户端","responses":{"201":{"description":"客户端已注册"},"400":{"description":"回调地址无效"}}}),
    );
    add(
        "/oauth/token",
        "post",
        json!({"operationId":"exchangeMcpToken","summary":"兑换或续期 MCP OAuth 令牌","responses":{"200":{"description":"令牌"},"400":{"description":"授权无效"}}}),
    );
    paths.insert("/oauth/authorize".to_owned(),json!({
        "get":{"operationId":"mcpAuthorizePage","summary":"显示 MCP 授权页面","responses":{"200":{"description":"登录表单"},"400":{"description":"授权请求无效"}}},
        "post":{"operationId":"mcpAuthorizeSubmit","summary":"提交 MCP 授权","responses":{"302":{"description":"回调并携带授权码"},"401":{"description":"登录失败"}}}
    }));

    json!({
        "openapi":"3.1.0", "jsonSchemaDialect":"https://json-schema.org/draft/2020-12/schema",
        "info":{
            "title":"NIOPowerSwapAssist Rust API", "version":env!("CARGO_PKG_VERSION"),
            "description":"Actix Web / PostgreSQL + Diesel 后端的实际 HTTP 契约。注释写在 description 中，文件保持合法 JSON。所有日期时间为 RFC3339，距离为 km，功率为 W，电量为 kWh。车控、订单确认、候选匹配、分组与采样分段规则以服务端实现为准。公开只读接口与受保护接口的区别在每个 operation 中明确标注。export-openapi 是离线文档命令，不会启动服务或发送车辆指令。"
        },
        "servers":[
            {"url":"http://127.0.0.1:8080", "description":"默认租户；实际部署请替换为自己的 HTTPS 服务地址。"},
            {"url":"http://127.0.0.1:8080/t/{tenant}", "description":"额外租户的独立业务 schema 和 API key。", "variables":{"tenant":{"default":"second_account","description":"租户 slug。"}}}
        ],
        "tags":[
            {"name":"服务", "description":"健康、配置标志与轮询状态。"},
            {"name":"账户", "description":"手机号短信验证码登录 NIO。"},
            {"name":"车辆", "description":"上游车辆状态与本地 GPS 采样。"},
            {"name":"站点", "description":"本地站点目录和实时可换电池。"},
            {"name":"换电与订单", "description":"已确认历史与进行中订单分开返回。"},
            {"name":"卡券与签到", "description":"国内版可用卡券与每日签到。"},
            {"name":"充电", "description":"充电采样与会话摘要。"},
            {"name":"行程", "description":"NIO 官方行程与实际详情能耗。"},
            {"name":"车控", "description":"需明确确认的真实车辆动作。"},
            {"name":"维护", "description":"会写入数据库的轮询和导入操作。"}
        ],
        "paths":paths,
        "components":{
            "securitySchemes":{
                "BearerAuth":{"type":"http", "scheme":"bearer", "description":"普通 API_KEY。配置后按 Bearer <key> 比较；不在文档中保存真实密钥。"},
                "ApiKeyAuth":{"type":"apiKey", "in":"header", "name":"X-API-Key", "description":"普通 API_KEY 的另一种传法。若同时提供该头和 Bearer，服务端优先检查 X-API-Key。仅 loopback 环境可不配置 API_KEY。"},
                "VehicleControlKey":{"type":"apiKey", "in":"header", "name":"X-Vehicle-Control-Key", "description":"独立 NIO_CONTROL_API_KEY，用于车控和真实换电下单，不能代替普通 API_KEY。App 保存该 Key 不会启用服务端能力。"},
            },
            "schemas":schemas()
        }
    })
}

fn operation(
    id: &str,
    summary: &str,
    description: &str,
    tag: &str,
    response: &str,
    protected: bool,
) -> Value {
    let mut value = json!({
        "operationId":id, "summary":summary, "description":description, "tags":[tag],
        "security":if protected {json!([{"BearerAuth":[]},{"ApiKeyAuth":[]}])} else {json!([])},
        "responses":{
            "200":{"description":"请求成功。", "content":{"application/json":{"schema":reference(response)}}},
            "500":{"description":"database_error：本地数据库操作失败。", "content":{"application/json":{"schema":reference("Error")}}}
        }
    });
    if protected {
        error(
            &mut value,
            "401",
            "unauthorized：普通 API Key 缺失/不匹配。",
        );
    }
    if matches!(
        id,
        "health"
            | "vehicleStatus"
            | "vehicleWidgetInfo"
            | "vehicleTrips"
            | "vehicleAction"
            | "previewRouteEnergy"
            | "departureForecastInputs"
    ) {
        value["responses"].as_object_mut().unwrap().remove("500");
    }
    value
}

fn error(operation: &mut Value, status: &str, description: &str) {
    operation["responses"][status] = json!({"description":description, "content":{"application/json":{"schema":reference("Error")}}});
}

fn upstream_errors(operation: &mut Value, unavailable: &str) {
    error(
        operation,
        "502",
        "upstream_error：上游 HTTP、协议、解密或数据形状失败。",
    );
    error(operation, "503", unavailable);
}

fn query_errors(operation: &mut Value) {
    operation["responses"]["400"] = json!({
        "description":"查询参数类型无法解析；Actix Query 提取器返回文本错误。",
        "content":{"text/plain":{"schema":{"type":"string"}}}
    });
}

fn request_body(schema: &str, description: &str) -> Value {
    json!({"required":true,"description":description,"content":{"application/json":{"schema":reference(schema)}}})
}

fn query(name: &str, schema: Value, description: &str) -> Value {
    json!({"name":name,"in":"query","required":false,"description":description,"schema":schema})
}

fn integer_query(name: &str, default: u32, min: u32, max: u32, description: &str) -> Value {
    query(
        name,
        json!({"type":"integer","minimum":min,"maximum":max,"default":default}),
        description,
    )
}

fn offset_query() -> Value {
    query(
        "offset",
        json!({"type":"integer","minimum":0,"default":0,"maximum":u32::MAX}),
        "从 0 开始的分页偏移。",
    )
}

fn path_parameter(name: &str, description: &str) -> Value {
    json!({"name":name,"in":"path","required":true,"description":description,"schema":{"type":"string"}})
}

fn reference(name: &str) -> Value {
    json!({"$ref":format!("#/components/schemas/{name}")})
}
fn nullable(schema: Value) -> Value {
    json!({"anyOf":[schema,{"type":"null"}]})
}
fn text(description: &str) -> Value {
    json!({"type":"string","description":description})
}
fn text_enum(description: &str, values: &[&str]) -> Value {
    json!({"type":"string","enum":values,"description":description})
}
fn number(description: &str) -> Value {
    json!({"type":"number","description":description})
}
fn integer(description: &str) -> Value {
    json!({"type":"integer","description":description})
}
fn boolean(description: &str) -> Value {
    json!({"type":"boolean","description":description})
}
fn date_time(description: &str) -> Value {
    json!({"type":"string","format":"date-time","description":description})
}
fn date(description: &str) -> Value {
    json!({"type":"string","format":"date","description":description})
}
fn array(schema: &str, description: &str) -> Value {
    json!({"type":"array","items":reference(schema),"description":description})
}
fn opt(schema: Value, description: &str) -> Value {
    let mut schema = nullable(schema);
    schema["description"] = json!(description);
    schema
}
fn bounded_number(description: &str, max: f64) -> Value {
    json!({"type":"number","minimum":0,"maximum":max,"description":description})
}

fn object(description: &str, properties: &[(&str, Value)], required: Option<&[&str]>) -> Value {
    let fields: Map<String, Value> = properties
        .iter()
        .map(|(name, value)| ((*name).to_owned(), value.clone()))
        .collect();
    let required: Vec<&str> = required
        .map(|items| items.to_vec())
        .unwrap_or_else(|| properties.iter().map(|(name, _)| *name).collect());
    json!({"type":"object","description":description,"properties":fields,"required":required})
}

fn add_forecast_schemas(add: &mut impl FnMut(&str, Value)) {
    fn input(description: &str, fields: &[(&str, Value)], optional: &[&str]) -> Value {
        let required: Vec<_> = fields
            .iter()
            .map(|(name, _)| *name)
            .filter(|name| !optional.contains(name))
            .collect();
        let mut schema = object(description, fields, Some(&required));
        schema["additionalProperties"] = json!(false);
        schema
    }
    let range = |min: f64, max: f64, description: &str| json!({"type":"number", "minimum":min, "maximum":max, "description":description});
    let temperature = || nullable(range(-65.0, 70.0, "气温（℃），缺失不按零度处理。"));
    let source = || {
        text_enum(
            "官方摘要或调用方提供的分段。",
            &["nio_summary", "road_segments"],
        )
    };
    let request_id = || json!({"type":"string","minLength":1,"maxLength":96,"description":"本次试算的随机标识。"});
    let route_id = || {
        nullable(json!({"type":"string","minLength":1,"maxLength":512,"description":"方案标识。"}))
    };
    add(
        "InputsRequest",
        input(
            "读取某条备选路线。令牌只在本租户短时有效；重复试算请使用新请求标识。",
            &[
                ("request_id", request_id()),
                (
                    "plan_token",
                    json!({"type":"string","format":"uuid","description":"规划响应顶层 forecast_plan_token。"}),
                ),
                (
                    "route_id",
                    json!({"type":"string","minLength":1,"maxLength":512,"description":"用户选中的官方方案 ID。"}),
                ),
                (
                    "departure_at",
                    date_time("带时区的出发时间，年份 2000–2100。"),
                ),
                (
                    "fetch_weather",
                    boolean("本次同意向 Open-Meteo 发送至多三个保留一位小数的粗略格点，查询气温。"),
                ),
                (
                    "fetch_terrain",
                    json!({"type":"boolean","default":false,"description":"本次同意向 Copernicus DEM 服务请求沿线地形瓦片与字节范围。"}),
                ),
            ],
            &["fetch_terrain"],
        ),
    );
    add(
        "ForecastInputs",
        object(
            "按已选路线返回只读输入。来源或覆盖不足时报告缺项，不返回坐标。没有有效分段时仅返回摘要及空数组。",
            &[
                ("request_id", request_id()),
                ("route_id", text("官方方案标识。")),
                ("departure_at", date_time("出发时间。")),
                ("distance_m", number("官方规划距离（米）。")),
                ("duration_s", integer("官方驾驶时长（秒），不含补能停留。")),
                (
                    "segments",
                    json!({"type":"array","maxItems":256,"items":reference("InputSegment")}),
                ),
                (
                    "missing_inputs",
                    json!({"type":"array","items":{"type":"string"},"description":"缺失或不完整的输入，包括未提供的真实分段时长。"}),
                ),
                (
                    "geometry_source",
                    text_enum(
                        "校正后的路线、仅官方步距或只有摘要。",
                        &["nio_steps_wgs84", "nio_steps", "nio_summary"],
                    ),
                ),
                (
                    "coordinate_basis",
                    text_enum(
                        "仅显式配置允许坐标转换。近似逆算非官方测绘。",
                        &[
                            "unverified",
                            "declared_wgs84",
                            "configured_gcj02_inverse_approx",
                        ],
                    ),
                ),
                (
                    "terrain_source",
                    text_enum(
                        "数字表面模型估算，非实测道路高程。",
                        &["copernicus_dem", "unavailable"],
                    ),
                ),
                (
                    "weather_source",
                    text_enum("气温来源。", &["open_meteo", "unavailable"]),
                ),
            ],
            None,
        ),
    );
    add(
        "InputSegment",
        object(
            "上游步骤按顺序汇总。只提供有依据的信息，不从驾驶均速反推限速。",
            &[
                (
                    "distance_m",
                    number("分段距离（米）；小幅归一以符合规划总距离。"),
                ),
                ("duration_s", number("分段驾驶时长（秒）。")),
                (
                    "timing",
                    text_enum(
                        "当前均为按距离分摊，非上游分段 ETA。",
                        &["planned", "allocated"],
                    ),
                ),
                (
                    "is_highway",
                    nullable(boolean("上游明确给出的高速标识，同组冲突或缺失则未知。")),
                ),
                (
                    "elevation_delta_m",
                    nullable(number(
                        "高程变化近似值（米）；短段、缺测、噪声或异常坡度时为空。",
                    )),
                ),
                (
                    "speed_limit_kph",
                    nullable(number("限速（km/h），未知时为空。")),
                ),
                (
                    "signal_count",
                    nullable(integer("信号灯数量，未知时为空。")),
                ),
                ("weather", nullable(reference("InputWeather"))),
            ],
            None,
        ),
    );
    add(
        "InputWeather",
        object(
            "取距离预计经过时刻最近的整点预报；不向未采样路段外推。",
            &[
                (
                    "valid_at",
                    date_time("供应商返回的整点预报时刻，不是取数时刻或预报发布时间。"),
                ),
                ("temperature_c", range(-65.0, 70.0, "气温（℃）。")),
                (
                    "headwind_kph",
                    nullable(number("沿行驶方向的迎风分量（km/h），未知时为空。")),
                ),
            ],
            None,
        ),
    );
    add(
        "ForecastRequest",
        input(
            "出发前情景参数。请求与路线标识均不可为空白或包含控制字符。",
            &[
                ("request_id", request_id()),
                (
                    "departure_at",
                    date_time("带时区的出发时间，年份 2000–2100。"),
                ),
                ("route", reference("ForecastRoute")),
                ("vehicle", reference("VehicleSettings")),
                ("weather", reference("WeatherRequest")),
            ],
            &[],
        ),
    );
    add(
        "ForecastRoute",
        input(
            "平均速度至多 250 km/h。摘要不含分段；分段的距离、时长合计与总值偏差分别不超过 1 米或 0.1%、1 秒或 0.1%（取较大值）。",
            &[
                ("route_id", route_id()),
                ("source", source()),
                ("distance_m", range(1.0, 10_000_000.0, "距离（米）。")),
                ("duration_s", range(1.0, 604_800.0, "驾驶时长（秒）。")),
                (
                    "segments",
                    json!({"type":"array","items":reference("RoadSegment"),"maxItems":256,"default":[]}),
                ),
            ],
            &["route_id", "segments"],
        ),
    );
    add(
        "RoadSegment",
        input(
            "沿途路段，按行驶顺序提供。只用规划时可得的数据。",
            &[
                ("distance_m", range(0.01, 10_000_000.0, "路段距离（米）。")),
                ("duration_s", range(0.01, 604_800.0, "路段驾驶时长（秒）。")),
                (
                    "speed_limit_kph",
                    nullable(range(1.0, 250.0, "限速（km/h），不是预计速度。")),
                ),
                (
                    "elevation_delta_m",
                    nullable(number("终点减起点海拔（米）；坡度绝对值不超过 25%。")),
                ),
                (
                    "heading_deg",
                    nullable(range(0.0, 360.0, "行驶方向（度）。")),
                ),
                (
                    "headwind_kph",
                    nullable(range(-220.0, 220.0, "迎风分量（km/h），顺风为负。")),
                ),
                ("temperature_c", temperature()),
                (
                    "signal_count",
                    nullable(
                        json!({"type":"integer","minimum":0,"maximum":1000,"description":"信号灯个数。"}),
                    ),
                ),
            ],
            &[
                "speed_limit_kph",
                "elevation_delta_m",
                "heading_deg",
                "headwind_kph",
                "temperature_c",
                "signal_count",
            ],
        ),
    );
    add(
        "VehicleSettings",
        input(
            "用户设置的工况假设，不是车辆出厂参数或实测。开启制热的阈值须小于制冷阈值。",
            &[
                (
                    "mass_kg",
                    range(
                        300.0,
                        8000.0,
                        "车重（kg），不含载荷；含载荷不超过 8000 kg。",
                    ),
                ),
                ("payload_kg", range(0.0, 3000.0, "乘员与行李等载荷（kg）。")),
                (
                    "rolling_coefficient",
                    range(0.001, 0.06, "无量纲滚阻系数。"),
                ),
                (
                    "cd_area_m2",
                    range(0.1, 5.0, "基础风阻系数乘正面面积（m²）。"),
                ),
                (
                    "accessory_cd_area_m2",
                    range(0.0, 3.0, "外挂配件增加的风阻面积（m²）。"),
                ),
                ("drive_efficiency", range(0.3, 1.0, "驱动效率。")),
                ("regen_efficiency", range(0.0, 1.0, "回收效率。")),
                (
                    "max_accepted_regen_kw",
                    range(0.0, 400.0, "电池可接收的最大回收功率（kW）。"),
                ),
                ("base_aux_kw", range(0.0, 20.0, "非空调辅助负载（kW）。")),
                (
                    "climate_mode",
                    text_enum("空调模式。", &["auto", "off", "heat", "cool"]),
                ),
                ("heat_below_c", range(-30.0, 55.0, "低于此温度制热（℃）。")),
                ("cool_above_c", range(-25.0, 60.0, "高于此温度制冷（℃）。")),
                (
                    "parked_minutes",
                    nullable(range(0.0, 1_000_000.0, "出发前停车时长（分钟）。")),
                ),
                ("preconditioned", boolean("出发前已预调温。")),
            ],
            &["parked_minutes"],
        ),
    );
    add(
        "WeatherRequest",
        input(
            "手工温度优先。未授权时不传点；授权查询且未提供手工温度时提供 1–3 个沿线采样点。",
            &[
                ("temperature_c", temperature()),
                (
                    "fetch_weather",
                    boolean("本次明确允许从第三方获取沿线气温。"),
                ),
                (
                    "points",
                    json!({"type":"array","items":reference("WeatherPoint"),"maxItems":3,"default":[]}),
                ),
            ],
            &["temperature_c", "points"],
        ),
    );
    add(
        "WeatherPoint",
        input(
            "用于气温查询。粗略经纬度、不含地址，偏移按时间升序且不超过路线时长。",
            &[
                ("latitude", range(-90.0, 90.0, "纬度。")),
                ("longitude", range(-180.0, 180.0, "经度。")),
                (
                    "offset_s",
                    json!({"type":"integer","minimum":0,"maximum":604800,"description":"距出发时刻的秒数。"}),
                ),
            ],
            &[],
        ),
    );
    add(
        "ForecastResponse",
        object(
            "场景估算及上下界，非统计置信区间。保留请求标识和原始路线来源，不返回坐标。",
            &[
                ("request_id", request_id()),
                ("route_id", route_id()),
                ("departure_at", date_time("出发时间。")),
                (
                    "status",
                    text_enum("预估状态。", &["scenario_estimate", "insufficient_data"]),
                ),
                ("route_source", source()),
                (
                    "estimate_kwh",
                    nullable(number(
                        "预计耗电（kWh）；需要空调但气温未知时仅提供上下界。",
                    )),
                ),
                ("low_kwh", nullable(number("低耗情景（kWh）。"))),
                ("high_kwh", nullable(number("高耗情景（kWh）。"))),
                ("breakdown", nullable(reference("EnergyBreakdown"))),
                (
                    "weather_source",
                    text_enum(
                        "温度来源。",
                        &["manual", "open_meteo", "segment_input", "unavailable"],
                    ),
                ),
                ("temperature_c", temperature()),
                (
                    "weather_fetched_at",
                    nullable(date_time("本次获取天气的时间，不是预报发布时间。")),
                ),
                (
                    "missing_inputs",
                    json!({"type":"array","items":{"type":"string"},"description":"未提供或缺失的输入项。"}),
                ),
                (
                    "calibrated",
                    json!({"type":"boolean","const":false,"description":"当前物理估算未经个车标定。"}),
                ),
            ],
            None,
        ),
    );
    add(
        "EnergyBreakdown",
        object(
            "分项电量（kWh）。未知项为 null。",
            &[
                ("rolling_kwh", number("轮胎滚阻。")),
                ("aero_kwh", number("空气阻力。")),
                ("grade_kwh", nullable(number("坡度影响。"))),
                ("signals_kwh", nullable(number("红绿灯影响。"))),
                ("cabin_kwh", nullable(number("座舱空调。"))),
                ("other_kwh", number("其他负载。")),
            ],
            None,
        ),
    );
}

fn schemas() -> Value {
    let mut schemas = Map::new();
    let mut add = |name: &str, schema: Value| {
        schemas.insert(name.to_owned(), schema);
    };

    add_forecast_schemas(&mut add);
    add(
        "NioSmsInput",
        object(
            "发送登录短信。",
            &[("mobile", text("中国大陆 11 位手机号。"))],
            None,
        ),
    );
    add(
        "NioSmsChallenge",
        object(
            "单次登录挑战。",
            &[
                ("challenge_id", text("UUID，提交验证码时原样带回。")),
                ("expires_in_seconds", integer("有效期，固定 600 秒。")),
            ],
            None,
        ),
    );
    add(
        "NioLoginInput",
        object(
            "提交短信验证码。",
            &[
                ("challenge_id", text("前一步返回的 UUID。")),
                ("verification_code", text("6 位数字验证码。")),
            ],
            None,
        ),
    );
    add(
        "NioLoginResult",
        object(
            "敏感的 NIO 登录凭据；不要写入日志。",
            &[
                ("result_code", text("成功时为 success。")),
                (
                    "data",
                    json!({"type":"object","description":"NIO 返回的 access_token、refresh_token、token_key、token_type、过期时间及账户字段。","additionalProperties":true}),
                ),
                (
                    "backend_config_saved",
                    opt(
                        boolean("租户模式下，新 token 是否已加密写入 PostgreSQL。"),
                        "原有单租户模式不返回此字段。",
                    ),
                ),
                (
                    "vehicle_client_reloaded",
                    opt(
                        boolean("当前进程中的车辆业务客户端是否已热更新为新 token。"),
                        "已配置车辆客户端或待登录车辆标识时为 true。",
                    ),
                ),
            ],
            Some(&["result_code", "data"]),
        ),
    );

    add(
        "CouponGroupCount",
        object(
            "合并卡券条目的实际张数。面额仅从明确的券标题识别，不能用 full_price 门槛代替。",
            &[
                ("title", text("券标题。")),
                (
                    "classification",
                    opt(text("上游卡券分类。"), "缺失时为 null。"),
                ),
                (
                    "count",
                    opt(
                        integer("该合并条目代表的实际张数。"),
                        "merge_count 无效时为 null。",
                    ),
                ),
                ("count_source", text("merge_count 或 single_item。")),
                (
                    "face_value_cny",
                    opt(
                        integer("从明确的“X元优惠券”标题解析的面额，人民币元。"),
                        "标题不明确时为 null。",
                    ),
                ),
                (
                    "face_value_source",
                    opt(
                        text("面额来源，为 coupon_title 或 coupon_name。"),
                        "面额未知时为 null。",
                    ),
                ),
            ],
            None,
        ),
    );
    add(
        "AvailableCouponsPage",
        object(
            "当前账号可用卡券分页结果；amount 是上游合并条目数，实际券张数看 coupon_groups 和 page_coupon_count。原始 coupon 对象仍保留上游字段。",
            &[
                (
                    "amount",
                    integer("上游返回的合并条目总数，不是实际券张数。"),
                ),
                (
                    "coupons",
                    json!({"type":"array","items":{"type":"object","additionalProperties":true}}),
                ),
                ("has_more", json!({"type":"boolean"})),
                (
                    "coupon_groups",
                    array(
                        "CouponGroupCount",
                        "当前页每个合并条目的实际张数、分类和可识别面额。",
                    ),
                ),
                (
                    "page_coupon_count",
                    opt(
                        integer("当前页实际券张数之和。"),
                        "任一条目数量无效时为 null。",
                    ),
                ),
                (
                    "total_coupon_count",
                    opt(
                        integer("所有页的实际券张数。"),
                        "只有从第0页取全且上游无更多页时才有值；否则为 null。",
                    ),
                ),
                ("limit", integer("本次每页条数。")),
                ("offset", integer("本次偏移。")),
            ],
            None,
        ),
    );
    add(
        "CheckInOutcome",
        object(
            "一次每日签到的结果；时间戳为上游秒级 Unix 时间。",
            &[
                ("checked_in", json!({"type":"boolean"})),
                ("tip", json!({"type":"string"})),
                ("credit", integer("本次获得的积分。")),
                ("server_time", integer("上游服务时间。")),
                ("checkin_time", integer("签到时间。")),
                ("continuous_days", integer("连续签到天数。")),
                ("credit_amount", integer("连续签到统计中的积分数。")),
            ],
            None,
        ),
    );

    add(
        "EnergyStats",
        object(
            "区间统计；known 字段只汇总有证据的记录，充电电量优先功率积分，缺功率时依据最近换上电池容量与 SOC 增量估算。",
            &[
                ("from", date_time("含起点。")),
                ("to", date_time("不含终点。")),
                ("swap_count", integer("区间换电次数。")),
                (
                    "swap_electricity_fee_cny_known",
                    number("已知换电电费，元。"),
                ),
                ("swap_service_fee_cny_known", number("已知换电服务费，元。")),
                (
                    "swap_total_fee_cny_known",
                    number("已知换电电费与服务费之和，元。"),
                ),
                (
                    "coupon_discount_cny_known",
                    number("已知优惠券减免额，元，正数。"),
                ),
                ("actual_paid_cny_known", number("已知实际支付额，元。")),
                (
                    "fee_breakdown_covered_count",
                    integer("具有费用分项的换电笔数。"),
                ),
                (
                    "paid_amount_covered_count",
                    integer("具有实际支付额的换电笔数。"),
                ),
                ("swap_energy_kwh_known", number("已知换电电量，kWh。")),
                (
                    "swap_energy_covered_count",
                    integer("具有精确换电电量的笔数。"),
                ),
                (
                    "charging_energy_kwh_estimated",
                    opt(
                        number("按功率积分或电池容量乘 SOC 增量估算的充电电量，kWh。"),
                        "没有可估算采样段时为 null。",
                    ),
                ),
                (
                    "charging_energy_kwh_from_power",
                    number("功率积分得到的充电电量，kWh。"),
                ),
                (
                    "charging_energy_kwh_from_soc",
                    number("缺功率时由上次换上电池容量与 SOC 增量估算的充电电量，kWh。"),
                ),
                (
                    "charging_segments_from_power",
                    integer("功率积分覆盖的采样段数。"),
                ),
                (
                    "charging_segments_from_soc",
                    integer("SOC 回退覆盖的采样段数。"),
                ),
                (
                    "charging_segments_uncovered",
                    integer("缺功率且缺少可信容量或 SOC 的采样段数。"),
                ),
                (
                    "charging_sample_count",
                    integer("纳入计算窗口的充电采样数。"),
                ),
                (
                    "total_energy_kwh_known",
                    number("已知换电电量与估算充电电量之和，kWh。"),
                ),
                (
                    "swap_energy_share_percent_of_known",
                    opt(
                        number("换电电量在已知总量中的比例。"),
                        "总量为零时为 null。",
                    ),
                ),
                (
                    "charging_energy_share_percent_of_known",
                    opt(
                        number("充电电量在已知总量中的比例。"),
                        "总量为零时为 null。",
                    ),
                ),
                (
                    "energy_coverage_complete",
                    json!({"type":"boolean","description":"换电电量全部有记录且充电采样段无缺口时为 true；为 false 时占比仅代表已知部分。"}),
                ),
                (
                    "current_month_swap_count",
                    integer("北京时间当前自然月换电次数。"),
                ),
                (
                    "current_month_timezone",
                    json!({"type":"string","const":"Asia/Shanghai"}),
                ),
            ],
            None,
        ),
    );
    add(
        "HealthResponse",
        object(
            "HTTP 服务健康。",
            &[(
                "status",
                json!({"type":"string","const":"ok","description":"服务可响应。"}),
            )],
            None,
        ),
    );
    add(
        "Error",
        object(
            "服务端 JSON 错误；查询参数提取错误可能使用 text/plain。",
            &[
                ("error", text("稳定错误代码。")),
                ("message", text("可读错误说明；不包含密钥或 PIN。")),
            ],
            None,
        ),
    );
    add(
        "PollRunSummary",
        object(
            "最近一次站点轮询记录。",
            &[
                ("started_at", date_time("轮询开始时间。")),
                ("finished_at", date_time("轮询结束时间。")),
                ("outcome", text("success、skipped 或 error。")),
                (
                    "snapshot_id",
                    opt(text("快照 ID。"), "成功保存的快照 ID，失败/跳过时为 null。"),
                ),
                ("message", opt(text("说明。"), "轮询结果说明。")),
            ],
            None,
        ),
    );
    add(
        "ServiceStatus",
        object(
            "配置、轮询状态和本地数据量。",
            &[
                ("station_configured", boolean("默认站点轮询是否已配置。")),
                ("vehicle_configured", boolean("车辆只读凭证是否已配置。")),
                ("service_order_configured", boolean("订单同步是否已配置。")),
                (
                    "station_template_configured",
                    boolean("动态站点请求模板是否已配置。"),
                ),
                ("poll_interval_seconds", integer("默认站点轮询间隔，秒。")),
                (
                    "service_order_poll_interval_seconds",
                    integer("订单同步间隔，秒。"),
                ),
                ("poll_in_progress", boolean("站点轮询当前是否占用执行锁。")),
                (
                    "last_poll",
                    opt(
                        reference("PollRunSummary"),
                        "最近站点轮询；尚未轮询时为 null。",
                    ),
                ),
                ("snapshot_count", integer("站点快照数量。")),
                ("candidate_count", integer("未确认候选数量。")),
                ("confirmed_count", integer("已确认换电记录数量。")),
                (
                    "observed_service_order_count",
                    integer("观察到的订单数量。"),
                ),
            ],
            None,
        ),
    );
    add(
        "PollOutcome",
        object(
            "单次站点轮询结果。",
            &[
                (
                    "outcome",
                    text("success 或 skipped；执行失败使用 HTTP 错误响应。"),
                ),
                ("snapshot_id", opt(text("快照 ID。"), "保存的快照 ID。")),
                (
                    "candidate_event_id",
                    opt(text("候选 ID。"), "形成唯一站点差分候选时返回 ID。"),
                ),
                (
                    "battery_count",
                    opt(integer("电池数。"), "快照中的电池数量；跳过时为 null。"),
                ),
                ("message", text("含触发来源和结果的说明。")),
            ],
            None,
        ),
    );
    add(
        "BatteryObservation",
        object(
            "站点观察到的单块电池。",
            &[
                ("battery_id", text("电池 ID。")),
                (
                    "slot_id",
                    opt(integer("仓位。"), "仓位编号，无法解析时为 null。"),
                ),
                ("battery_type", opt(text("类型。"), "上游电池类型文字。")),
                (
                    "capacity_kwh",
                    opt(number("容量，kWh。"), "解析出的容量，kWh。"),
                ),
                (
                    "soc_percent",
                    opt(number("电量，%。"), "电量，%；无法取得时为 null。"),
                ),
                ("occupied", boolean("是否被占用。")),
                (
                    "production_date",
                    opt(date("生产日期。"), "可核验生产日期；无法解析时为 null。"),
                ),
            ],
            None,
        ),
    );
    add(
        "StationFeeItem",
        object(
            "站点实时费率分项，金额保留上游字符串。",
            &[
                (
                    "fee_type",
                    opt(text("上游费用类型。"), "上游缺失时为 null。"),
                ),
                ("name", text("费用分项名称。")),
                ("fee", text("金额字符串。")),
                ("unit", text("上游计费单位。")),
                ("currency", text("上游货币符号。")),
                ("is_total", boolean("是否为总费用；不能与分项再次相加。")),
            ],
            None,
        ),
    );
    add(
        "StationFeePeriod",
        object(
            "上游给出的完整分时费率。时间段保留原文，不推断缺失的时区。",
            &[
                ("time_period", text("上游原始时段文字。")),
                (
                    "fees",
                    array(
                        "StationFeeItem",
                        "该时段全部费用分项，含服务费、电费和总额（若上游提供）。",
                    ),
                ),
            ],
            None,
        ),
    );
    add(
        "StationLiveQueue",
        object(
            "站点详情中的排队观察；该接口没有已验证的预计等待分钟数或上游更新时间字段。",
            &[
                (
                    "vehicles_ahead",
                    opt(integer("排在前方的车辆数。"), "上游缺失时为 null。"),
                ),
                (
                    "waiting_description",
                    opt(text("上游排队说明。"), "缺失时为 null。"),
                ),
                (
                    "navigation_count",
                    opt(integer("上游导航前往站点的数量。"), "缺失时为 null。"),
                ),
                (
                    "estimated_wait_minutes",
                    opt(
                        integer("预计等待分钟数。"),
                        "该站点响应未提供已验证字段时为 null；可另看进行中订单的估算。",
                    ),
                ),
                (
                    "upstream_updated_at",
                    opt(date_time("上游队列更新时间。"), "无法确认时为 null。"),
                ),
                ("observed_at", date_time("后端收到这次站点响应的时间。")),
            ],
            None,
        ),
    );
    add(
        "StationBatteryReadiness",
        object(
            "站内电池充电进度与预计完成时间；充电完成不保证可立即换入。不会返回电池 ID。",
            &[
                (
                    "slot_id",
                    opt(integer("站内槽位编号。"), "上游缺失时为 null。"),
                ),
                (
                    "battery_cap_series",
                    opt(
                        integer("上游电池系列代码。"),
                        "当前已确认 0=70 kWh、3=75 kWh、2=400V 100 kWh、8=102 kWh；未知代码不猜测。",
                    ),
                ),
                (
                    "capacity_kwh",
                    opt(
                        number("优先由 battery_cap_series 识别的容量，kWh。"),
                        "无法识别时为 null。",
                    ),
                ),
                (
                    "progress_percent",
                    opt(
                        number("上游 progress 百分比。"),
                        "上游缺失或超范围时为 null。",
                    ),
                ),
                (
                    "battery_occupied",
                    opt(
                        boolean("上游 battery_occupied 标志。"),
                        "上游缺失时为 null。",
                    ),
                ),
                (
                    "charging_time_description",
                    opt(
                        text("上游 charging_time_desc 原文。"),
                        "上游缺失时为 null。",
                    ),
                ),
                (
                    "charging_remaining_minutes",
                    opt(
                        integer("上游明确给出的剩余分钟数。"),
                        "非纯数字或无效时为 null。",
                    ),
                ),
                (
                    "estimated_charge_complete_at",
                    opt(
                        date_time("接收时间加上上游剩余分钟数得到的估计充电完成时间。"),
                        "无可信分钟数时为 null；不是保证可换时间。",
                    ),
                ),
            ],
            None,
        ),
    );
    add(
        "StationAvailableBattery",
        object(
            "满足实时可换条件的电池。新版上游不再提供电池 ID 与生产日期。",
            &[
                (
                    "battery_id",
                    opt(text("旧版上游电池 ID。"), "新版上游缺失时为 null。"),
                ),
                ("slot_id", opt(integer("站内槽位编号。"), "缺失时为 null。")),
                (
                    "battery_cap_series",
                    opt(integer("上游电池系列代码。"), "缺失时为 null。"),
                ),
                (
                    "capacity_kwh",
                    opt(number("容量，kWh。"), "无法识别时为 null。"),
                ),
                ("soc_percent", opt(number("电量，%。"), "缺失时为 null。")),
                ("occupied", boolean("是否已经分配。")),
                (
                    "production_date",
                    opt(date("生产日期。"), "新版上游不提供电池 ID 时为 null。"),
                ),
            ],
            None,
        ),
    );
    add(
        "StationStatusTag",
        object(
            "上游站点状态标签；negative 类型可表示维护中等不可用状态。",
            &[
                ("text", text("标签原文。")),
                (
                    "type",
                    opt(
                        text("上游标签类型，如 positive 或 negative。"),
                        "缺失时为 null。",
                    ),
                ),
            ],
            None,
        ),
    );
    add(
        "StationLiveStatus",
        object(
            "一次实时站点查询结果。",
            &[
                ("station_id", text("站点 ID。")),
                ("station_name", text("目录名称，未知目录时使用站点 ID。")),
                ("captured_at", date_time("查询完成时间。")),
                ("current_fees", array("StationFeeItem", "当前费率分项。")),
                (
                    "fee_periods",
                    array("StationFeePeriod", "上游完整分时费率，不只包含当前时段。"),
                ),
                (
                    "fee_notices",
                    json!({"type":"array","items":{"type":"string"},"description":"上游费率特殊说明和适用条件。"}),
                ),
                (
                    "fee_timezone",
                    opt(
                        text("上游显式提供的费率时区。"),
                        "未提供时为 null；time_period 保留原文。",
                    ),
                ),
                (
                    "is_scannable",
                    opt(boolean("上游是否允许发起站点扫码交互。"), "缺失时为 null。"),
                ),
                (
                    "status_tags",
                    array("StationStatusTag", "上游站点状态标签；保留 negative 标签。"),
                ),
                (
                    "notification",
                    opt(
                        text("上游站点通知原文，如维护原因和预计恢复时间。"),
                        "缺失时为 null。",
                    ),
                ),
                ("queue", reference("StationLiveQueue")),
                (
                    "battery_readiness",
                    array(
                        "StationBatteryReadiness",
                        "站内电池充电进度，不等于保证可换。",
                    ),
                ),
                (
                    "available_75_count",
                    integer("满足可换筛选条件的 75 kWh 电池数量。"),
                ),
                (
                    "available_75_batteries",
                    array(
                        "StationAvailableBattery",
                        "所有可换 75 kWh 电池，未截断到 Widget 展示条数。",
                    ),
                ),
            ],
            None,
        ),
    );
    add(
        "NearestStationLive",
        object(
            "离车最近换电站的一次实时查询结果。",
            &[
                ("station_id", text("站点 ID。")),
                (
                    "station_name",
                    text("地图接口返回的站点名称，缺失时使用目录名称。"),
                ),
                (
                    "straight_line_distance_km",
                    number("车辆上报位置到站点的地理直线距离，公里；不是道路距离。"),
                ),
                ("captured_at", date_time("查询完成时间。")),
                ("current_fees", array("StationFeeItem", "当前费率分项。")),
                (
                    "fee_periods",
                    array("StationFeePeriod", "上游完整分时费率，不只包含当前时段。"),
                ),
                (
                    "fee_notices",
                    json!({"type":"array","items":{"type":"string"},"description":"上游费率特殊说明和适用条件。"}),
                ),
                (
                    "fee_timezone",
                    opt(
                        text("上游显式提供的费率时区。"),
                        "未提供时为 null；time_period 保留原文。",
                    ),
                ),
                (
                    "is_scannable",
                    opt(boolean("上游是否允许发起站点扫码交互。"), "缺失时为 null。"),
                ),
                (
                    "status_tags",
                    array("StationStatusTag", "上游站点状态标签；保留 negative 标签。"),
                ),
                (
                    "notification",
                    opt(
                        text("上游站点通知原文，如维护原因和预计恢复时间。"),
                        "缺失时为 null。",
                    ),
                ),
                ("queue", reference("StationLiveQueue")),
                (
                    "battery_readiness",
                    array(
                        "StationBatteryReadiness",
                        "站内电池充电进度，不等于保证可换。",
                    ),
                ),
                (
                    "available_75_count",
                    integer("满足可换筛选条件的 75 kWh 电池数量。"),
                ),
                (
                    "available_75_batteries",
                    array(
                        "StationAvailableBattery",
                        "所有可换 75 kWh 电池，未截断到 Widget 展示条数。",
                    ),
                ),
            ],
            None,
        ),
    );
    add(
        "NearbyStationsRequest",
        object(
            "地图查询中心坐标。车辆坐标、视野跨度分别成对传入。",
            &[
                ("vehicle_latitude", number("车辆纬度")),
                ("vehicle_longitude", number("车辆经度")),
                ("zoom_level", integer("地图缩放级别 4 至 19")),
                ("screen_ratio", number("地图高宽比")),
                ("latitude_delta", number("地图纬度跨度")),
                ("longitude_delta", number("地图经度跨度")),
                (
                    "latitude",
                    json!({"type":"number","minimum":-90,"maximum":90}),
                ),
                (
                    "longitude",
                    json!({"type":"number","minimum":-180,"maximum":180}),
                ),
            ],
            Some(&["latitude", "longitude"]),
        ),
    );
    add(
        "NearbyStation",
        object(
            "上游视窗内的换电站图钉。",
            &[
                ("station_id", text("站点 ID。")),
                ("name", opt(text("站点名称。"), "上游详情缺失时为 null。")),
                ("latitude", number("站点纬度。")),
                ("longitude", number("站点经度。")),
                (
                    "straight_line_distance_km",
                    number("从查询中心到站点的地理直线距离，公里。"),
                ),
            ],
            None,
        ),
    );
    add(
        "NearbyStationResult",
        object(
            "NIO 地图视窗搜索结果，不保证半径内完整。",
            &[
                (
                    "source",
                    text("nio_cn_around_recall 为蔚来返回的图钉，local 为网络异常时的缓存。"),
                ),
                ("fetched_at", date_time("查询完成时间。")),
                ("viewport_zoom_level", integer("请求的地图缩放等级。")),
                ("viewport_screen_ratio", number("请求的屏幕比例。")),
                ("coverage", text("结果覆盖范围说明。")),
                ("stations", array("NearbyStation", "换电站图钉。")),
            ],
            None,
        ),
    );
    let mut straight_line_request = object(
        "车辆坐标只用于本次计算，不写入响应。可选站点坐标从附近查询取得，必须成对提供。",
        &[
            (
                "latitude",
                json!({"type":"number","minimum":-90,"maximum":90,"description":"车辆纬度。"}),
            ),
            (
                "longitude",
                json!({"type":"number","minimum":-180,"maximum":180,"description":"车辆经度。"}),
            ),
            (
                "station_latitude",
                opt(
                    json!({"type":"number","minimum":-90,"maximum":90}),
                    "目录无有效坐标时可提供附近查询结果的站点纬度；不独立验证站点身份。",
                ),
            ),
            (
                "station_longitude",
                opt(
                    json!({"type":"number","minimum":-180,"maximum":180}),
                    "目录无有效坐标时可提供附近查询结果的站点经度；必须与 station_latitude 成对。",
                ),
            ),
        ],
        Some(&["latitude", "longitude"]),
    );
    straight_line_request["dependentRequired"] = json!({
        "station_latitude": ["station_longitude"],
        "station_longitude": ["station_latitude"]
    });
    straight_line_request["additionalProperties"] = json!(false);
    add("StraightLineEnergyRequest", straight_line_request);
    add(
        "TripEnergySummary",
        object(
            "后台每日取最近累计100公里行程后写入的结果。边界行程若只需部分距离，以整段平均能耗按比例折算，绝非该段实测；缺能耗行程占据时间窗口，但不以零能耗计入。",
            &[
                ("target_distance_km", number("目标里程，固定100公里。")),
                (
                    "actual_distance_km",
                    number("时间序列窗口中纳入的实际里程，最多100公里，含缺能耗行程。"),
                ),
                ("covered_distance_km", number("窗口中有有效能耗的里程。")),
                (
                    "missing_energy_distance_km",
                    number("窗口中能耗未知的里程。"),
                ),
                (
                    "included_energy_kwh",
                    number("已知能耗之和；边界行程可能使用整段平均比例折算。"),
                ),
                (
                    "consumption_kwh_per_100km",
                    opt(
                        number("已知能耗/已覆盖里程×100；有缺口时只代表已知部分。"),
                        "无有效能耗时为 null。",
                    ),
                ),
                (
                    "window_start",
                    opt(
                        date_time("窗口最早纳入行程的开始时间；部分边界行程无法给出精确分段时间。"),
                        "无行程时为 null。",
                    ),
                ),
                (
                    "window_end",
                    opt(
                        date_time("窗口最新纳入行程的结束时间。"),
                        "无行程时为 null。",
                    ),
                ),
                (
                    "sample_cutoff_at",
                    date_time("后台查询行程时的样本截止时间。"),
                ),
                ("computed_at", date_time("后台完成计算的时间。")),
                (
                    "included_trip_count",
                    integer("纳入时间窗口的行程数，含缺能耗行程。"),
                ),
                (
                    "energy_known_trip_count",
                    integer("纳入窗口且能耗已知的行程数。"),
                ),
                (
                    "missing_energy_trip_count",
                    integer("纳入窗口但能耗未知的行程数。"),
                ),
                (
                    "skipped_invalid_trip_count",
                    integer("因时间或距离无效而跳过的行程数。"),
                ),
                (
                    "inspected_trip_count",
                    integer("后台实际检查的去重行程数。"),
                ),
                ("pages_fetched", integer("后台获取的行程分页数。")),
                (
                    "coverage_complete",
                    boolean("是否完整覆盖最近100公里且无已知缺口。"),
                ),
                (
                    "coverage_status",
                    text(
                        "complete、incomplete_data、insufficient_distance 或 query_limit_reached。",
                    ),
                ),
                (
                    "boundary_method",
                    text(
                        "whole_trips、proportional_from_trip_average 或 distance_only_energy_unavailable。",
                    ),
                ),
                (
                    "boundary_trip_used_distance_km",
                    opt(
                        number("边界行程纳入的里程。"),
                        "没有部分边界行程时为 null。",
                    ),
                ),
                (
                    "boundary_trip_full_distance_km",
                    opt(number("边界行程完整里程。"), "没有部分边界行程时为 null。"),
                ),
                (
                    "history_fetch_incomplete",
                    boolean("达到分页上限或游标停滞且不足100公里。"),
                ),
            ],
            None,
        ),
    );
    add(
        "TripEnergyCacheState",
        object(
            "最近一次成功计算的持久化缓存与最近尝试状态；读取不会触发行程请求或数据库写入。",
            &[
                (
                    "status",
                    text("fresh、stale、last_attempt_failed、attempt_incomplete 或 unknown。"),
                ),
                ("stale", boolean("缓存已过36小时，或最近计算失败/中断。")),
                ("last_attempt_failed", boolean("最近一次后台计算是否失败。")),
                (
                    "last_attempt_day",
                    opt(
                        date("最近一次后台计算尝试的北京时间日期。"),
                        "未曾尝试时为 null。",
                    ),
                ),
                (
                    "last_attempt_status",
                    opt(text("最近一次任务状态。"), "未曾尝试时为 null。"),
                ),
                (
                    "summary",
                    opt(
                        reference("TripEnergySummary"),
                        "首次尚无成功结果时为 null，不默认零。",
                    ),
                ),
            ],
            None,
        ),
    );
    add(
        "StraightLineEnergyEstimate",
        object(
            "地理直线距离与每日最近100公里能耗缓存的只读试算；不代表道路绕行成本。",
            &[
                ("station_id", text("站点 ID。")),
                (
                    "station_coordinates_source",
                    text(
                        "known_directory 或 caller_supplied；后者只校验范围、不核验与站点ID的关联。",
                    ),
                ),
                (
                    "station_record_updated_at",
                    opt(
                        date_time("本地站点记录更新时间；不代表坐标实测时间。"),
                        "使用调用方提供的站点坐标时为 null。",
                    ),
                ),
                (
                    "straight_line_distance_km",
                    number("地理直线距离，保留一位小数，公里。"),
                ),
                ("energy_cache", reference("TripEnergyCacheState")),
                (
                    "estimated_energy_for_straight_line_kwh",
                    opt(
                        number("直线距离×缓存百公里能耗/100；缓存不完整时仅为已知部分粗估。"),
                        "首次无缓存或无有效能耗时为 null；实际驾车耗电通常不同。",
                    ),
                ),
                ("distance_kind", text("固定为 geodesic_straight_line。")),
                (
                    "road_distance_km",
                    opt(number("道路行驶距离。"), "当前无路线服务，始终为 null。"),
                ),
                (
                    "road_travel_time_minutes",
                    opt(number("道路行驶时间。"), "当前无路线服务，始终为 null。"),
                ),
                ("traffic_and_tolls_included", boolean("固定为 false。")),
            ],
            None,
        ),
    );
    add(
        "SwapStation",
        object(
            "由订单观察建立的本地站点目录项。",
            &[
                ("station_id", text("稳定站点 ID。")),
                ("station_name", text("站点名称。")),
                ("station_address", opt(text("地址。"), "站点地址。")),
                (
                    "latitude",
                    opt(number("纬度。"), "尚未完成坐标补全时为 null。"),
                ),
                (
                    "longitude",
                    opt(number("经度。"), "尚未完成坐标补全时为 null。"),
                ),
                ("operator_id", opt(text("运营商 ID。"), "运营商 ID。")),
                ("operator_name", opt(text("运营商名称。"), "运营商名称。")),
                (
                    "source_order_no",
                    opt(text("来源订单。"), "发现该站点的订单号。"),
                ),
                ("first_seen_at", date_time("首次观察时间。")),
                ("last_seen_at", date_time("最近观察时间。")),
                ("updated_at", date_time("目录更新记录时间。")),
            ],
            None,
        ),
    );
    add("SwapStationPage", page("SwapStation", true));
    add(
        "SwapStationSearchItem",
        object(
            "名称搜索返回的换电站。本地旧记录在后台补全完成前可能暂时缺少坐标。",
            &[
                ("station_id", text("PS-NIO-* 换电站 ID。")),
                ("name", text("站点名称。")),
                ("address", opt(text("站点地址。"), "未知时为 null。")),
                (
                    "longitude",
                    opt(number("经度。"), "本地旧记录尚未补全时为 null。"),
                ),
                (
                    "latitude",
                    opt(number("纬度。"), "本地旧记录尚未补全时为 null。"),
                ),
                (
                    "icon_url",
                    opt(text("远端图标 URL。"), "上游未提供时为 null。"),
                ),
            ],
            None,
        ),
    );
    add(
        "SwapStationSearchResult",
        object(
            "按站点 ID 合并的搜索结果。远端结果只保留换电站。",
            &[
                ("query", text("去除首尾空白后的名称关键词。")),
                (
                    "source",
                    json!({"type":"string","enum":["local","remote","merged"],"description":"本次结果来自缓存、蔚来或两者合并。"}),
                ),
                (
                    "request_id",
                    opt(text("上游请求 ID。"), "上游未提供时为 null。"),
                ),
                ("stations", array("SwapStationSearchItem", "匹配的换电站。")),
            ],
            None,
        ),
    );
    add(
        "SwapPaymentItem",
        object(
            "订单支付分项。",
            &[
                ("name", text("支付分项名称。")),
                (
                    "amount",
                    number("金额；货币由所属订单 price_currency 指定。"),
                ),
                (
                    "payment_type",
                    opt(integer("支付类型代码。"), "上游支付类型代码。"),
                ),
            ],
            Some(&["name", "amount"]),
        ),
    );
    add(
        "ImportedBattery",
        object(
            "订单导入可提供的电池资料，所有字段都可省略或为 null。",
            &[
                (
                    "battery_id",
                    opt(text("电池 ID。"), "前后空白会移除，空字符串规范为 null。"),
                ),
                (
                    "production_date",
                    opt(date("生产日期。"), "ISO 日期 yyyy-MM-dd。"),
                ),
                (
                    "capacity_kwh",
                    opt(bounded_number("容量，kWh。", 300.0), "容量，0…300 kWh。"),
                ),
                (
                    "soc_percent",
                    opt(bounded_number("SOC，%。", 100.0), "电量，0…100%。"),
                ),
            ],
            Some(&[]),
        ),
    );
    add(
        "ImportedOrder",
        object(
            "按订单号幂等导入。未提供的可选字段不会要求客户端推算。",
            &[
                (
                    "order_no",
                    json!({"type":"string","minLength":1,"maxLength":256,"description":"前后空白移除后的订单号；服务端按 UTF-8 字节长度限制到 256。"}),
                ),
                ("occurred_at", date_time("订单完成/发生时间。")),
                (
                    "station_key",
                    opt(
                        text("站点 ID。"),
                        "可选站点 ID；去除空白，空值规范为 null。",
                    ),
                ),
                (
                    "station_name",
                    opt(text("站名。"), "站名；去除空白，空值规范为 null。"),
                ),
                ("station_address", opt(text("站点地址。"), "站点地址。")),
                (
                    "order_status_name",
                    opt(text("订单状态。"), "订单状态名称。"),
                ),
                (
                    "price_amount",
                    opt(number("订单金额。"), "精确金额（若上游有返回）。"),
                ),
                (
                    "price_currency",
                    opt(text("货币。"), "货币代码，例如 CNY。"),
                ),
                (
                    "price_description",
                    opt(text("支付说明。"), "支付说明文字。"),
                ),
                (
                    "payment_items",
                    array(
                        "SwapPaymentItem",
                        "支付分项，省略时默认空数组；不要把总费用与分项重复加总。",
                    ),
                ),
                (
                    "energy_kwh",
                    opt(
                        bounded_number("订单精确换电量，kWh。", 300.0),
                        "订单给出的精确换电量，0…300 kWh；缺失时为 null。",
                    ),
                ),
                (
                    "outgoing_battery",
                    opt(reference("ImportedBattery"), "从车上换下的电池。"),
                ),
                (
                    "incoming_battery",
                    opt(reference("ImportedBattery"), "换到车上的电池。"),
                ),
                (
                    "raw_payload",
                    json!({"description":"可选原始订单 JSON，用于保留证据；请勿提交 Token、PIN 或私钥。"}),
                ),
            ],
            Some(&["order_no", "occurred_at"]),
        ),
    );
    let mut event = vec![
        ("id", text("本地记录 ID。")),
        ("status", text("confirmed 或 observed_candidate。")),
        ("occurred_at", date_time("换电记录时间。")),
        ("station_key", opt(text("站点 ID。"), "站点 ID。")),
        ("station_name", opt(text("站名。"), "站点名称。")),
        ("station_address", opt(text("地址。"), "站点地址。")),
        (
            "order_no",
            opt(
                text("订单号。"),
                "匹配的订单号；站点候选尚未匹配时为 null。",
            ),
        ),
        ("order_status_name", opt(text("状态。"), "订单状态名称。")),
        ("price_amount", opt(number("金额。"), "订单金额。")),
        ("price_currency", opt(text("货币。"), "货币代码。")),
        ("price_description", opt(text("支付说明。"), "支付说明。")),
        ("payment_items", array("SwapPaymentItem", "支付分项。")),
        (
            "exact_energy_kwh",
            opt(number("精确电量。"), "仅来自订单的精确换电量，kWh。"),
        ),
        (
            "estimated_energy_kwh",
            opt(
                number("估算电量。"),
                "站点证据产生的估算量，kWh；不是精确值。",
            ),
        ),
        ("energy_source", text("换电量来源标志，按实现实际值返回。")),
        ("battery_source", text("电池身份来源标志。")),
        ("confidence", text("记录证据可信度标志。")),
        (
            "evidence",
            json!({"description":"站点差分和订单匹配证据，或 null。"}),
        ),
        ("created_at", date_time("本地记录创建时间。")),
        ("updated_at", date_time("本地记录更新时间。")),
    ];
    for (id, date, capacity, soc, description) in [
        (
            "outgoing_battery_id",
            "outgoing_production_date",
            "outgoing_capacity_kwh",
            "outgoing_soc_percent",
            "从车上换下",
        ),
        (
            "incoming_battery_id",
            "incoming_production_date",
            "incoming_capacity_kwh",
            "incoming_soc_percent",
            "换到车上",
        ),
    ] {
        event.push((
            id,
            opt(text("电池 ID。"), &format!("{description}的电池 ID。")),
        ));
        event.push((
            date,
            opt(
                self::date("生产日期。"),
                &format!("{description}的电池生产日期。"),
            ),
        ));
        event.push((
            capacity,
            opt(number("容量。"), &format!("{description}的电池容量，kWh。")),
        ));
        event.push((
            soc,
            opt(number("SOC。"), &format!("{description}的电池电量，%。")),
        ));
    }
    add(
        "SwapEvent",
        object("换电记录，候选与订单确认的数据来源分开标注。", &event, None),
    );
    add("SwapEventPage", page("SwapEvent", true));
    add(
        "ActiveServiceOrder",
        object(
            "当前进行中的服务订单，不等同于已完成换电记录。",
            &[
                ("order_no", text("订单号。")),
                ("order_type", text("订单类型。")),
                ("order_status", opt(text("状态代码。"), "上游状态代码。")),
                (
                    "order_status_name",
                    opt(text("状态名称。"), "订单状态名称。"),
                ),
                ("order_created_at", date_time("上游订单创建时间。")),
                (
                    "station_key",
                    opt(text("站点 ID。"), "从订单详情补充的稳定站点 ID。"),
                ),
                ("station_name", opt(text("站名。"), "站点名称。")),
                ("station_address", opt(text("地址。"), "站点地址。")),
                (
                    "baseline_captured_at",
                    opt(date_time("基线时间。"), "为订单获取站点库存基线的时间。"),
                ),
                (
                    "queue_number",
                    opt(integer("换电号。"), "订单详情返回的换电号。"),
                ),
                (
                    "target_battery_cap_level",
                    opt(integer("目标电池档位。"), "1 为标续，2 为长续。"),
                ),
                (
                    "vehicles_ahead",
                    opt(
                        integer("前方车辆数。"),
                        "优先使用官方订单状态 waiting_count；缺失时回退到目标电池档位的实时排队数。",
                    ),
                ),
                (
                    "estimated_wait_minutes",
                    opt(
                        integer("预计等待分钟数。"),
                        "优先使用官方订单状态 swap_wait_expected_time；否则按前方车辆数估算。",
                    ),
                ),
                (
                    "estimated_wait_source",
                    opt(
                        text("等待时间来源。"),
                        "swap_order_status 或 station_queue_estimate。",
                    ),
                ),
                (
                    "queue_status_text",
                    opt(
                        text("排队状态文案。"),
                        "优先使用订单详情的 order_title（如“等待换电”），缺失时回退到官方状态描述或站点排队文案。",
                    ),
                ),
                (
                    "queue_updated_at",
                    opt(
                        date_time("排队信息更新时间。"),
                        "最近一次成功读取站点排队信息的时间。",
                    ),
                ),
                ("first_seen_at", date_time("首次观察时间。")),
                ("last_seen_at", date_time("最近观察时间。")),
            ],
            None,
        ),
    );
    add(
        "ActiveServiceOrderPage",
        object(
            "进行中订单集合。",
            &[(
                "items",
                array("ActiveServiceOrder", "当前进行中的订单，最多 20 条。"),
            )],
            None,
        ),
    );
    add(
        "VehicleSnapshot",
        object(
            "车辆 GPS 采样；不能替代官方行程。",
            &[
                ("vehicle_id", text("车辆 ID。")),
                ("sampled_at", date_time("车辆位置采样时间。")),
                ("latitude", number("纬度，度。")),
                ("longitude", number("经度，度。")),
                ("soc", opt(number("SOC。"), "车辆电量，%。")),
                (
                    "remaining_range",
                    opt(number("标准续航。"), "标准剩余续航，km。"),
                ),
                (
                    "remaining_actual_range",
                    opt(number("动态续航。"), "动态剩余续航，km。"),
                ),
                ("mileage", opt(number("里程。"), "车辆累计里程，km。")),
                ("inside_temperature", opt(number("温度。"), "车内温度，℃。")),
                (
                    "outside_temperature",
                    opt(number("温度。"), "车外温度，℃。"),
                ),
            ],
            None,
        ),
    );
    add("VehicleSnapshotPage", page("VehicleSnapshot", false));
    add(
        "VehicleChargingSample",
        object(
            "一次充电状态采样。",
            &[
                ("vehicle_id", text("车辆 ID。")),
                ("sampled_at", date_time("采样时间。")),
                ("soc", opt(number("SOC。"), "电量，%。")),
                (
                    "charge_state",
                    integer("上游充电状态代码；会话采样保留实际原始值。"),
                ),
                ("charging_current", opt(number("电流。"), "充电电流，A。")),
                (
                    "charging_power",
                    opt(number("功率。"), "充电功率，W；UI 展示 kW 时需除以 1000。"),
                ),
                ("charging_voltage", opt(number("电压。"), "充电电压，V。")),
            ],
            None,
        ),
    );
    add(
        "VehicleChargingSamplePage",
        object(
            "按时间正序排列的会话采样及功率曲线积分电量。充电中每次请求实时计算；结束后固化，历史缺失时在详情请求中补算。",
            &[
                (
                    "items",
                    array("VehicleChargingSample", "采样点；无数据时空数组。"),
                ),
                (
                    "energy_kwh",
                    opt(
                        number("积分电量。"),
                        "按相邻功率采样梯形积分得到的充入电量，kWh；不足两个有效点时为空。",
                    ),
                ),
                (
                    "energy_finalized",
                    boolean("true 表示充电结束后已持久化；false 表示当前请求实时计算。"),
                ),
            ],
            None,
        ),
    );
    add(
        "VehicleChargingSession",
        object(
            "按历史采样生成的充电会话摘要。",
            &[
                ("id", text("起始采样 Unix 毫秒与车辆 ID 组合的会话 ID。")),
                ("vehicle_id", text("车辆 ID。")),
                ("started_at", date_time("会话起始采样时间。")),
                (
                    "ended_at",
                    date_time("会话最新采样时间，不必是实际充电结束时间。"),
                ),
                ("duration_seconds", integer("首末采样间隔，秒。")),
                ("start_soc", opt(number("SOC。"), "最早可用 SOC，%。")),
                ("end_soc", opt(number("SOC。"), "最新可用 SOC，%。")),
                (
                    "peak_power_watts",
                    opt(number("峰值功率。"), "历史采样中的峰值功率，W。"),
                ),
                (
                    "energy_kwh",
                    opt(number("积分电量。"), "已结束会话持久化的充入电量，kWh。"),
                ),
                ("sample_count", integer("会话采样点数量。")),
            ],
            None,
        ),
    );
    add(
        "VehicleChargingSessionPage",
        page("VehicleChargingSession", false),
    );
    let mut location = Vec::new();
    for (name, description) in [
        ("address", "完整地址"),
        ("poi", "地点名称"),
        ("road_name", "道路名称"),
        ("town", "乡镇/街道"),
        ("district", "区县"),
        ("city", "城市"),
        ("province", "省份"),
    ] {
        location.push((name, opt(text(description), description)));
    }
    location.push(("latitude", opt(number("纬度。"), "纬度，度。")));
    location.push(("longitude", opt(number("经度。"), "经度，度。")));
    add(
        "VehicleTripLocation",
        object(
            "官方行程地点；地址字段可缺失，不按 GPS 采样拼造地点。",
            &location,
            None,
        ),
    );
    add(
        "VehicleTrip",
        object(
            "NIO 官方行程及实际详情返回的能耗。",
            &[
                ("id", text("上游 journey_id。")),
                (
                    "trip_id",
                    opt(text("单次行程 ID。"), "上游 trip_id，可能为空。"),
                ),
                ("started_at", date_time("开始时间。")),
                ("ended_at", date_time("结束时间。")),
                (
                    "distance_kilometers",
                    number(
                        "行程里程，km。列表 distance 为整公里；若详情里程表差值有效且落在同一整公里区间，使用差值保留小数，否则保留列表值。",
                    ),
                ),
                ("duration_minutes", integer("行程时长，分钟。")),
                ("start_location", reference("VehicleTripLocation")),
                ("end_location", reference("VehicleTripLocation")),
                (
                    "average_speed_kph",
                    opt(number("平均速度。"), "平均速度，km/h。"),
                ),
                (
                    "average_energy_consumption_kwh_per_100km",
                    opt(
                        number("百公里能耗。"),
                        "仅在详情提供可用 trip_eng 且距离>0 时计算，kWh/100km；缺失为 null。",
                    ),
                ),
                (
                    "energy_consumed_kwh",
                    opt(
                        number("能耗。"),
                        "详情 trip_eng 的实际行程耗电量，kWh；缺失为 null。",
                    ),
                ),
                (
                    "maximum_speed_kph",
                    opt(number("最高速度。"), "最高速度，km/h。"),
                ),
                (
                    "odometer_kilometers",
                    opt(number("累计里程。"), "行程时车辆里程表，km。"),
                ),
                (
                    "rapid_acceleration_count",
                    opt(integer("急加速次数。"), "急加速次数。"),
                ),
                (
                    "rapid_deceleration_count",
                    opt(integer("急减速次数。"), "急减速次数。"),
                ),
                (
                    "rapid_swerve_count",
                    opt(integer("急转弯次数。"), "急转弯次数。"),
                ),
                ("is_combined", boolean("是否为上游合并行程。")),
            ],
            None,
        ),
    );
    add(
        "VehicleTripPage",
        object(
            "数据库中已保存的行程分页结果。",
            &[
                ("items", array("VehicleTrip", "行程列表。")),
                ("has_more", boolean("数据库中是否有更早的行程。")),
                (
                    "next_query_time",
                    opt(integer("分页时间。"), "下一页 query_time，Unix 秒。"),
                ),
                (
                    "server_time",
                    opt(integer("上游时间。"), "数据库查询时为 null。"),
                ),
            ],
            None,
        ),
    );
    add(
        "VehicleProfile",
        object(
            "车辆身份与缓存图片状态；图片字节不在本结构内，按 image_available 决定是否请求图片接口。",
            &[
                ("vehicle_id", text("上游车辆 ID。")),
                (
                    "display_name",
                    opt(text("显示名。"), "上游 display_name 或昵称；缺失为 null。"),
                ),
                ("model_type", opt(text("车型。"), "如 ET5T；缺失为 null。")),
                (
                    "color",
                    opt(
                        text("颜色代码。"),
                        "上游 color，例如 tech_grey；缺失为 null。",
                    ),
                ),
                (
                    "image_url",
                    opt(
                        text("图片地址。"),
                        "上游 CDN 地址；客户端可直连，也可改走图片接口。",
                    ),
                ),
                ("image_available", boolean("后端是否已缓存图片字节。")),
                (
                    "image_sha256",
                    opt(
                        text("图片摘要。"),
                        "缓存图片的十六进制 SHA-256；未缓存为 null。",
                    ),
                ),
                (
                    "image_fetched_at",
                    opt(date_time("下载时间。"), "未缓存为 null。"),
                ),
            ],
            None,
        ),
    );
    add(
        "VehicleTripTrackPoint",
        object(
            "上游行程轨迹中的一个 GPS 采样点，数值按上游原样保存；坐标非法的点不入库。",
            &[
                ("sampled_at", date_time("采样时间。")),
                ("latitude", number("纬度，WGS-84。")),
                ("longitude", number("经度，WGS-84。")),
                (
                    "speed_kph",
                    opt(number("车速。"), "上游该点车速，km/h；缺失为 null。"),
                ),
                (
                    "power_consumption",
                    opt(
                        number("瞬时功率。"),
                        "上游逐点 power_consumption 原值，可为负；缺失为 null。",
                    ),
                ),
                (
                    "np_status",
                    opt(
                        integer("辅助驾驶状态。"),
                        "上游 np_status 原值；缺失为 null。",
                    ),
                ),
            ],
            None,
        ),
    );
    add(
        "VehicleTripTrack",
        object(
            "单条官方行程的 GPS 轨迹，按采样时间升序；不包含其他行程的采样点。",
            &[
                ("journey_id", text("上游 journey_id。")),
                ("points", array("VehicleTripTrackPoint", "轨迹点列表。")),
            ],
            None,
        ),
    );
    let actions = [
        VehicleAction::UnlockDoors,
        VehicleAction::UnlockStart,
        VehicleAction::Lock,
        VehicleAction::GuardOn,
        VehicleAction::GuardOff,
        VehicleAction::MirrorExpand,
        VehicleAction::Find,
        VehicleAction::FindStop,
        VehicleAction::AcOn,
        VehicleAction::AcOff,
        VehicleAction::SeatHeatOff,
    ];
    let names: Vec<Value> = actions
        .iter()
        .map(|action| serde_json::to_value(action).unwrap())
        .collect();
    let confirmations: Map<String, Value> = actions
        .iter()
        .map(|action| {
            (
                serde_json::to_value(action)
                    .unwrap()
                    .as_str()
                    .unwrap()
                    .to_owned(),
                json!(action.confirmation()),
            )
        })
        .collect();
    add(
        "VehicleAction",
        json!({"type":"string","enum":names,"description":"服务端支持的动作名称，不代表所有动作默认已启用。unlock-start 涉及启动授权，与 unlock-doors 不同。", "x-confirmations":confirmations}),
    );
    let mut create_swap_input = object(
        "一键换电下单输入。服务端拒绝坐标、车辆、车型、电池档位等额外字段。",
        &[
            (
                "station_id",
                json!({"type":"string","pattern":"^PS-NIO-[A-Za-z0-9_-]*$","maxLength":128,"description":"目标换电站 ID。"}),
            ),
            (
                "confirmation",
                json!({"type":"string","const":"CREATE SWAP ORDER","description":"必须精确匹配，表示用户确认创建真实订单。"}),
            ),
        ],
        Some(&["station_id", "confirmation"]),
    );
    create_swap_input["additionalProperties"] = json!(false);
    add("CreateSwapOrderInput", create_swap_input);
    add(
        "CreateSwapOrderOutcome",
        object(
            "完成站点定位查询、scan 预检和真实下单后的结果。上游创建响应可能暂时返回电池档位 0，requested_battery_cap_level 保留服务端实际请求值。",
            &[
                ("station_id", text("目标换电站 ID。")),
                ("latitude", number("从站点详情 location 解析出的纬度。")),
                ("longitude", number("从站点详情 location 解析出的经度。")),
                (
                    "scan_request_id",
                    opt(text("scan 请求 ID。"), "上游未返回时为 null。"),
                ),
                (
                    "request_id",
                    opt(text("创建订单请求 ID。"), "上游未返回时为 null。"),
                ),
                (
                    "server_time",
                    opt(
                        integer("创建响应服务端 Unix 毫秒时间。"),
                        "上游未返回时为 null。",
                    ),
                ),
                ("order_id", text("已创建的真实换电订单号。")),
                (
                    "requested_battery_cap_level",
                    integer("服务端配置并实际发送的目标电池档位。"),
                ),
                (
                    "battery_cap_level",
                    opt(integer("上游创建响应电池档位。"), "响应未给出时为 null。"),
                ),
                (
                    "target_battery_cap_level",
                    opt(integer("上游创建响应目标档位。"), "响应未给出时为 null。"),
                ),
                (
                    "ps_resource_model",
                    opt(text("换电站设备型号。"), "响应未给出时为 null。"),
                ),
            ],
            None,
        ),
    );
    let mut input = object(
        "单次车辆指令。只接受以下字段，不允许传入 PIN、Token、证书或其他未定义字段。",
        &[
            ("action", reference("VehicleAction")),
            (
                "confirmation",
                text("必须与 action 对应的确认文字完全一致，见 VehicleAction.x-confirmations。"),
            ),
            (
                "temperature",
                opt(
                    json!({"type":"number","minimum":16,"maximum":30}),
                    "仅 ac-on 可提供，范围 16…30℃；可省略，其他动作提供该参数会被拒绝。",
                ),
            ),
            (
                "recirculation",
                opt(
                    json!({"type":"integer","enum":[0,1]}),
                    "仅 ac-on 可提供，取值 0 或 1；其他动作提供该参数会被拒绝。",
                ),
            ),
            (
                "expand_mirrors",
                json!({"type":"boolean","default":false,"description":"仅 guard-on / guard-off 可追加展开后视镜；需要独立确认，不是解锁的副作用。"}),
            ),
            (
                "mirror_confirmation",
                opt(
                    text("后视镜确认。"),
                    "expand_mirrors=true 时必须为 EXPAND MIRRORS；不展开时不能提供该精确确认文字。",
                ),
            ),
        ],
        Some(&["action", "confirmation"]),
    );
    input["additionalProperties"] = json!(false);
    let mut conditions: Vec<Value> = actions
        .iter()
        .map(|action| {
            json!({
                "if":{"properties":{"action":{"const":action}},"required":["action"]},
                "then":{"properties":{"confirmation":{"const":action.confirmation()}}}
            })
        })
        .collect();
    conditions.push(json!({
        "if":{"properties":{"action":{"const":"ac-on"}},"required":["action"]},
        "else":{"properties":{"temperature":{"type":"null"},"recirculation":{"type":"null"}}}
    }));
    conditions.push(json!({
        "if":{"properties":{"expand_mirrors":{"const":true}},"required":["expand_mirrors"]},
        "then":{"properties":{"action":{"enum":["guard-on","guard-off"]},"mirror_confirmation":{"const":"EXPAND MIRRORS"}},"required":["mirror_confirmation"]}
    }));
    conditions.push(json!({
        "if":{"properties":{"mirror_confirmation":{"const":"EXPAND MIRRORS"}},"required":["mirror_confirmation"]},
        "then":{"properties":{"expand_mirrors":{"const":true}},"required":["expand_mirrors"]}
    }));
    input["allOf"] = json!(conditions);
    add("ActionInput", input);
    add(
        "ActionOutcome",
        object(
            "车辆指令结果；accepted_unverified 不是已确认成功。",
            &[
                ("action", reference("VehicleAction")),
                (
                    "status",
                    text("already_desired、verified 或 accepted_unverified。"),
                ),
                (
                    "verified",
                    boolean("服务端是否确认目标状态或已处于目标状态。"),
                ),
                (
                    "mirrors",
                    opt(
                        text("后视镜结果。"),
                        "追加后视镜动作的结果，无追加动作时为 null。",
                    ),
                ),
            ],
            None,
        ),
    );
    add(
        "UpstreamVehicleStatus",
        upstream(
            "NIO 车辆状态透传 JSON。仅约束信封，不承诺固定字段集合；调用方需检查 result_code。",
        ),
    );
    add(
        "UpstreamWidgetInfo",
        upstream("NIO Widget 信息透传 JSON，车辆状态通常位于 data.status。"),
    );
    add(
        "RouteNodeType",
        json!({
            "type": "string",
            "enum": [
                "orig",
                "dest",
                "waypoint",
                "resource",
                "candidate",
                "waypoint_candidate",
                "orig_candidate",
                "dest_candidate"
            ],
            "description": "对应原版 RoutePlan.RouteResource.NodeType 枚举值。"
        }),
    );
    add(
        "SendRoutePoiInput",
        object(
            "发送到车机的单个路线节点或目的地 POI。",
            &[
                ("name", text("地点名称。")),
                (
                    "address",
                    opt(text("详细地址。"), "可选；为空时默认使用 name。"),
                ),
                ("latitude", number("纬度（-90…90）。")),
                ("longitude", number("经度（-180…180）。")),
                (
                    "resource_id",
                    opt(text("资源 ID。"), "换电站等资源节点原始 ID，可选。"),
                ),
                (
                    "clone_latitude",
                    opt(
                        number("克隆站点纬度。"),
                        "可选，需与 clone_longitude 成对提供。",
                    ),
                ),
                (
                    "clone_longitude",
                    opt(
                        number("克隆站点经度。"),
                        "可选，需与 clone_latitude 成对提供。",
                    ),
                ),
                (
                    "next_point_distance",
                    opt(integer("下一候选点距离。"), "可选。"),
                ),
                (
                    "station_type",
                    opt(reference("RouteNodeType"), "节点类型，可选。"),
                ),
            ],
            Some(&["name", "latitude", "longitude"]),
        ),
    );
    add(
        "SendRouteDriverInput",
        object(
            "路线摘要信息（可选）。",
            &[
                (
                    "route_driver_duration",
                    opt(integer("预计驾车时长。"), "可选。"),
                ),
                ("charge_times", opt(integer("规划补能次数。"), "可选。")),
                ("route_distance", opt(integer("规划总距离。"), "可选。")),
            ],
            None,
        ),
    );
    add(
        "PlanRouteInput",
        object(
            "加电路线规划请求体；起点默认取绑定车辆当前位置，若首节点为 orig 则使用显式起点。",
            &[
                (
                    "poi_list",
                    array("SendRoutePoiInput", "至少包含 1 个目的地，最多 20 个。"),
                ),
                (
                    "include_charge_stops",
                    opt(
                        boolean("是否包含蔚来自动推荐的沿途补能站。"),
                        "默认 true；为 false 时仍会向蔚来规划生成官方 route_id，但剔除自动插入的 candidate 补能站。",
                    ),
                ),
            ],
            Some(&["poi_list"]),
        ),
    );
    add(
        "PlannedRouteStation",
        object(
            "加电路线沿途推荐补能站点。",
            &[
                ("name", text("站点名称。")),
                ("address", opt(text("站点地址。"), "可选。")),
                (
                    "resource_id",
                    opt(text("换电站/充电站原始资源 ID。"), "可选。"),
                ),
                (
                    "resource_type",
                    opt(
                        text("站点资源类型（如 PowerSwap / ChargeStation）。"),
                        "可选。",
                    ),
                ),
                ("station_type", reference("RouteNodeType")),
                (
                    "duration_desc",
                    opt(
                        text("单站补能用时与电量说明（来自 card_steps.subtitle）。"),
                        "可选。",
                    ),
                ),
                (
                    "distance_desc",
                    opt(text("距上一点或起点距离文案。"), "可选。"),
                ),
                (
                    "remain_soc",
                    opt(integer("到达预计剩余电量百分比。"), "可选。"),
                ),
            ],
            Some(&["name", "station_type"]),
        ),
    );
    add(
        "PlannedRouteStep",
        object(
            "加电路线卡片逐步节点（含各站点单站补能用时、剩余电量与标签）。",
            &[
                ("title", text("节点名称。")),
                (
                    "subtitle",
                    opt(text("补能用时与电量说明（如 预计换电5分钟）。"), "可选。"),
                ),
                ("distance_desc", opt(text("路段距离文案。"), "可选。")),
                ("remain_soc", opt(integer("预计剩余电量百分比。"), "可选。")),
                ("resource_id", opt(text("补能站点原始资源 ID。"), "可选。")),
                ("resource_type", opt(text("补能资源类型。"), "可选。")),
                ("is_poi", boolean("是否为普通地点而非补能资源。")),
                ("is_power_swap_clone", boolean("是否为克隆换电站。")),
                (
                    "tags",
                    json!({"type":"array","items":{"type":"string"},"description":"站点标签列表。"}),
                ),
                ("risk_msg", opt(text("续航或站点风险提示。"), "可选。")),
            ],
            Some(&["title", "is_poi", "is_power_swap_clone", "tags"]),
        ),
    );
    add(
        "PlannedRouteEnergyInput",
        object(
            "官方规划的数值摘要，不解析本地化展示文案；任一值不明确时省略整个字段。",
            &[
                ("distance_m", number("路线总距离（米）。")),
                ("duration_s", integer("纯驾驶时长（秒），不含补能停留。")),
            ],
            None,
        ),
    );
    add(
        "PlannedRouteOption",
        object(
            "单条加电规划方案，可直接传给发送接口。",
            &[
                ("route_id", opt(text("官方规划路线 ID。"), "可选。")),
                ("energy_input", reference("PlannedRouteEnergyInput")),
                (
                    "tag_desc",
                    opt(text("方案标签（如 换电优先 / 推荐路线）。"), "可选。"),
                ),
                ("drive_distance_desc", opt(text("距离文案。"), "可选。")),
                ("drive_duration_desc", opt(text("驾驶时长文案。"), "可选。")),
                (
                    "plan_duration_desc",
                    opt(text("含补能总耗时文案。"), "可选。"),
                ),
                ("charge_desc", opt(text("补能概览文案。"), "可选。")),
                (
                    "charge_duration",
                    opt(integer("总补能耗时数值。"), "可选。"),
                ),
                (
                    "charge_duration_desc",
                    opt(text("总补能耗时文案（如 补能共10分钟）。"), "可选。"),
                ),
                ("toll_charge_desc", opt(text("过路费文案。"), "可选。")),
                ("has_risk", opt(boolean("是否存在续航风险提示。"), "可选。")),
                (
                    "driver",
                    opt(reference("SendRouteDriverInput"), "发车机行程摘要。"),
                ),
                (
                    "poi_list",
                    array("SendRoutePoiInput", "可直接发送车机的官方节点列表。"),
                ),
                (
                    "charge_stations",
                    array("PlannedRouteStation", "沿途推荐换电/充电站点列表。"),
                ),
                (
                    "steps",
                    array("PlannedRouteStep", "含单站补能用时与电量的完整步骤列表。"),
                ),
            ],
            Some(&["poi_list", "charge_stations", "steps"]),
        ),
    );
    add(
        "PlanRouteOutcome",
        object(
            "加电路线规划响应。",
            &[
                (
                    "forecast_plan_token",
                    json!({"type":"string","format":"uuid","description":"可选。仅启用路线输入且有可用方案时提供。同一租户内 10 分钟有效，服务重启或缓存淘汰会提前失效；仅用于按 route_id 读取估算输入。"}),
                ),
                ("request_id", opt(text("上游请求 ID。"), "可选。")),
                ("server_time", opt(integer("上游服务端时间戳。"), "可选。")),
                ("toast_msg", opt(text("上游提示文案。"), "可选。")),
                ("plans", array("PlannedRouteOption", "可用的规划方案列表。")),
            ],
            Some(&["plans"]),
        ),
    );
    add(
        "PlannedRouteSummary",
        object(
            "自动规划并下发车机的路线摘要。",
            &[
                ("route_id", opt(text("官方规划路线 ID。"), "可选。")),
                ("tag_desc", opt(text("方案标签。"), "可选。")),
                ("drive_distance_desc", opt(text("距离文案。"), "可选。")),
                ("plan_duration_desc", opt(text("总耗时文案。"), "可选。")),
                ("charge_desc", opt(text("补能概览文案。"), "可选。")),
                (
                    "charge_duration_desc",
                    opt(text("总补能耗时文案。"), "可选。"),
                ),
                ("charge_times", opt(integer("规划补能次数。"), "可选。")),
                (
                    "charge_station_names",
                    json!({"type":"array","items":{"type":"string"},"description":"沿途补能站点名称列表。"}),
                ),
                ("poi_count", integer("最终下发给车机的节点总数。")),
            ],
            Some(&["charge_station_names", "poi_count"]),
        ),
    );
    add(
        "SendRouteInput",
        object(
            "发送路线到车机请求体；目标车辆由后端按租户凭证自动绑定。",
            &[
                (
                    "poi_list",
                    array("SendRoutePoiInput", "至少包含 1 个节点，最多 20 个。"),
                ),
                (
                    "driver",
                    opt(reference("SendRouteDriverInput"), "可选行程摘要。"),
                ),
                ("route_id", opt(text("规划路线 ID。"), "可选。")),
                (
                    "auto_plan",
                    opt(
                        boolean("是否包含自动补能规划（兼容别名）。"),
                        "可选；未提供 route_id 时后端始终先调用 energymap-multi 生成官方 route_id，设为 false 等同于 include_charge_stops=false。",
                    ),
                ),
                (
                    "include_charge_stops",
                    opt(
                        boolean("是否包含蔚来自动推荐的沿途补能站。"),
                        "默认 true；为 false 时保留官方 route_id 与用户自选节点，剔除自动插入的 candidate 补能站。",
                    ),
                ),
            ],
            Some(&["poi_list"]),
        ),
    );
    add(
        "ConfirmSendRouteInput",
        object(
            "确认服务端弹窗请求体。",
            &[
                ("confirmation_token", text("发送接口返回的短期单次令牌。")),
                (
                    "btn_action",
                    integer("用户所选弹窗按钮对应的非空 action 数值。"),
                ),
            ],
            Some(&["confirmation_token", "btn_action"]),
        ),
    );
    add(
        "SendRouteSwitchOutcome",
        object(
            "发送到车机开关查询结果。",
            &[
                (
                    "expose_send_vehicle_button",
                    opt(boolean("上游原始开关值。"), "上游缺失时为 null。"),
                ),
                (
                    "enabled",
                    boolean("是否明确开启（expose_send_vehicle_button == true）。"),
                ),
                ("request_id", opt(text("上游请求 ID。"), "脱敏诊断用。")),
                ("server_time", opt(integer("上游服务端时间戳。"), "可选。")),
            ],
            None,
        ),
    );
    add(
        "SendRoutePopup",
        object(
            "上游返回的二次确认弹窗内容；左右按钮语义以服务端文本与 action 为准。",
            &[
                ("content", opt(text("弹窗正文。"), "可选。")),
                ("left_btn_text", opt(text("左侧按钮文案。"), "可选。")),
                (
                    "left_btn_action",
                    opt(integer("左侧按钮动作码。"), "为 null 表示仅关闭不再发送。"),
                ),
                ("right_btn_text", opt(text("右侧按钮文案。"), "可选。")),
                (
                    "right_btn_action",
                    opt(integer("右侧按钮动作码。"), "为 null 表示仅关闭不再发送。"),
                ),
            ],
            None,
        ),
    );
    add(
        "SendRouteOutcome",
        object(
            "发送路线到车机响应结果。",
            &[
                ("status", text("completed 或 confirmation_required。")),
                ("result_code", text("上游 result_code。")),
                ("request_id", opt(text("上游请求 ID。"), "可选。")),
                ("server_time", opt(integer("上游服务端时间。"), "可选。")),
                ("toast_msg", opt(text("上游提示文案。"), "无弹窗时展示。")),
                (
                    "popup_message",
                    opt(
                        reference("SendRoutePopup"),
                        "服务端确认弹窗，优先级高于 toast。",
                    ),
                ),
                (
                    "confirmation_token",
                    opt(text("短期确认令牌。"), "仅在弹窗含可执行按钮时返回。"),
                ),
                (
                    "confirmation_expires_in_seconds",
                    opt(integer("确认令牌有效秒数。"), "可选。"),
                ),
                (
                    "planned_route",
                    opt(
                        reference("PlannedRouteSummary"),
                        "后端自动规划路线时返回的路线与沿途补能摘要。",
                    ),
                ),
            ],
            None,
        ),
    );
    schemas.insert(
        "LiveActivityTokenRegistration".into(),
        object(
            "iOS Live Activity APNs 推送令牌注册请求。",
            &[
                ("device_id", text("应用安装级设备标识（UUID）。")),
                (
                    "token_kind",
                    text_enum("令牌类型。", &["push_to_start", "activity_update"]),
                ),
                ("push_token", text("十六进制 APNs Token（32~512 位）。")),
                (
                    "activity_id",
                    opt(
                        text("ActivityKit 活动 ID。"),
                        "token_kind 为 activity_update 时必填。",
                    ),
                ),
                (
                    "session_key",
                    opt(
                        text("活动会话键，如 charging:<vehicle_id> 或 swap:<order_no>。"),
                        "可选。",
                    ),
                ),
                (
                    "activity_mode",
                    opt(
                        text_enum("实时活动模式。", &["charging", "swapQueue"]),
                        "可选。",
                    ),
                ),
                (
                    "bundle_id",
                    opt(
                        text("iOS 应用 Bundle ID。"),
                        "留空则使用服务端默认 APNS_BUNDLE_ID。",
                    ),
                ),
                (
                    "apns_environment",
                    opt(
                        text_enum("APNs 通道环境。", &["production", "sandbox"]),
                        "留空则使用服务端默认 APNS_ENVIRONMENT。",
                    ),
                ),
            ],
            Some(&["device_id", "token_kind", "push_token"]),
        ),
    );
    schemas.insert(
        "LiveActivityTokenDeleteInput".into(),
        object(
            "注销 iOS Live Activity APNs 推送令牌请求。",
            &[
                ("device_id", text("应用安装级设备标识。")),
                (
                    "token_kind",
                    opt(
                        text_enum("令牌类型过滤。", &["push_to_start", "activity_update"]),
                        "留空则删除该设备全部令牌。",
                    ),
                ),
                ("activity_id", opt(text("活动 ID 过滤。"), "可选。")),
            ],
            Some(&["device_id"]),
        ),
    );
    schemas.insert(
        "LiveActivityTokenResponse".into(),
        object(
            "Live Activity 推送令牌注册结果。",
            &[
                ("registered", boolean("是否已保存令牌。")),
                (
                    "apns_configured",
                    boolean("服务端是否已配置 APNs .p8 凭证。"),
                ),
                (
                    "token_kind",
                    text_enum("已注册令牌类型。", &["push_to_start", "activity_update"]),
                ),
                (
                    "apns_environment",
                    text_enum("生效的 APNs 环境。", &["production", "sandbox"]),
                ),
            ],
            None,
        ),
    );
    schemas.insert(
        "DeleteLiveActivityTokensResponse".into(),
        object(
            "Live Activity 推送令牌注销结果。",
            &[("deleted", integer("删除的令牌记录条数。"))],
            None,
        ),
    );
    schemas.insert(
        "LiveActivityPushStatus".into(),
        object(
            "Live Activity 远程推送状态摘要（不含原始令牌）。",
            &[
                ("apns_configured", boolean("服务端是否已启用 APNs 推送。")),
                (
                    "bundle_id",
                    opt(text("服务端默认 Bundle ID。"), "未配置 APNs 时为 null。"),
                ),
                (
                    "default_environment",
                    opt(
                        text_enum("默认 APNs 环境。", &["production", "sandbox"]),
                        "未配置 APNs 时为 null。",
                    ),
                ),
                (
                    "push_to_start_token_count",
                    integer("有效 Push-to-Start 令牌数量。"),
                ),
                (
                    "activity_update_token_count",
                    integer("有效活动更新令牌数量。"),
                ),
                (
                    "active_session_key",
                    opt(text("当前活跃实时活动会话键。"), "无活跃会话时为 null。"),
                ),
                (
                    "active_mode",
                    opt(
                        text_enum("当前活跃实时活动模式。", &["charging", "swapQueue"]),
                        "无活跃会话时为 null。",
                    ),
                ),
                (
                    "last_push_at",
                    opt(
                        date_time("最近一次成功投递 APNs 推送时间。"),
                        "尚未推送时为 null。",
                    ),
                ),
                (
                    "simulation",
                    opt(
                        reference("LiveActivitySimulationSnapshot"),
                        "最近或当前运行的后端模拟推送状态。",
                    ),
                ),
            ],
            None,
        ),
    );
    schemas.insert(
        "LiveActivitySimulationRequest".into(),
        object(
            "启动 Live Activity 后端模拟推送测试请求。",
            &[
                (
                    "mode",
                    opt(
                        text_enum("模拟模式。", &["charging", "swapQueue"]),
                        "默认 charging。",
                    ),
                ),
                (
                    "interval_seconds",
                    opt(
                        integer("每步 update 推送间隔秒数（夹取到 3~30）。"),
                        "默认 5。",
                    ),
                ),
                (
                    "steps",
                    opt(integer("后续 update 推送步数（夹取到 1~20）。"), "默认 6。"),
                ),
                (
                    "device_id",
                    opt(
                        text("仅向指定 device_id 推送。"),
                        "留空则向当前租户全部已注册设备推送。",
                    ),
                ),
            ],
            Some(&[]),
        ),
    );
    schemas.insert(
        "LiveActivitySimulationStopInput".into(),
        object(
            "停止 Live Activity 后端模拟推送测试请求。",
            &[("device_id", opt(text("可选目标设备 ID。"), "可选。"))],
            Some(&[]),
        ),
    );
    schemas.insert(
        "LiveActivitySimulationSnapshot".into(),
        object(
            "Live Activity 后端模拟推送运行状态快照。",
            &[
                ("running", boolean("模拟推送是否正在运行。")),
                ("simulation_id", opt(text("模拟任务 ID。"), "可选。")),
                (
                    "mode",
                    opt(
                        text_enum("模拟模式。", &["charging", "swapQueue"]),
                        "可选。",
                    ),
                ),
                ("session_key", opt(text("模拟会话键（sim:*）。"), "可选。")),
                (
                    "current_step",
                    integer("当前已推送步数（0 表示初始 start）。"),
                ),
                ("total_steps", integer("计划总 update 步数。")),
                ("interval_seconds", integer("每步推送间隔秒数。")),
                ("started_at", opt(date_time("模拟启动时间。"), "可选。")),
                (
                    "last_event",
                    opt(text("最近一次推送事件（start / update / end）。"), "可选。"),
                ),
                (
                    "last_delivered_count",
                    integer("最近一步成功投递到 APNs 的设备数。"),
                ),
                (
                    "last_error",
                    opt(text("最近一步的提示或错误信息。"), "可选。"),
                ),
            ],
            None,
        ),
    );
    schemas.insert(
        "LiveActivitySimulationOutcome".into(),
        object(
            "启动 Live Activity 后端模拟推送测试的立即响应。",
            &[
                ("started", boolean("是否已启动模拟任务。")),
                ("simulation_id", text("模拟任务 ID。")),
                ("mode", text_enum("模拟模式。", &["charging", "swapQueue"])),
                ("session_key", text("模拟会话键。")),
                ("interval_seconds", integer("每步推送间隔秒数。")),
                ("total_steps", integer("后续 update 推送总步数。")),
                (
                    "start_tokens_targeted",
                    integer("本次命中的 push_to_start 令牌数量。"),
                ),
                ("start_delivered", integer("成功投递的 start 推送数量。")),
                (
                    "update_tokens_targeted",
                    integer("直接命中的 activity_update 令牌数量。"),
                ),
                (
                    "update_delivered",
                    integer("成功投递的初始 update 推送数量。"),
                ),
            ],
            None,
        ),
    );
    schemas.insert(
        "LiveActivitySimulationStopOutcome".into(),
        object(
            "停止 Live Activity 后端模拟推送测试结果。",
            &[
                (
                    "stopped",
                    boolean("是否停止了运行中的模拟任务或关闭了模拟活动。"),
                ),
                (
                    "ended_tokens",
                    integer("本次尝试发送 end 的活动更新令牌数量。"),
                ),
                ("end_delivered", integer("成功投递的 end 推送数量。")),
            ],
            None,
        ),
    );
    Value::Object(schemas)
}

fn page(item: &str, offset: bool) -> Value {
    let mut fields = vec![
        ("items", array(item, "返回的数据项。")),
        ("limit", integer("本次请求经夹取后的条数上限。")),
    ];
    if offset {
        fields.push(("offset", integer("分页偏移。")));
    }
    if item == "SwapStation" {
        fields.push((
            "source",
            text("remote 为蔚来结果，merged 为合并结果，local 为目录或离线回退。"),
        ));
    }
    object("分页集合。", &fields, None)
}

fn upstream(description: &str) -> Value {
    object(
        description,
        &[
            (
                "result_code",
                text("NIO 业务结果码，例如 success；HTTP 200 不自动等于业务成功。"),
            ),
            (
                "server_time",
                json!({"description":"上游时间，字段形状由 NIO 协议决定。"}),
            ),
            (
                "data",
                json!({"description":"原样透传的上游 data，允许任意 JSON 类型与字段。"}),
            ),
        ],
        Some(&[]),
    )
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::collections::BTreeSet;

    #[test]
    fn every_http_route_is_documented_with_correct_method() {
        let spec = document();
        let mut expected = BTreeSet::new();
        for route in include_str!("api.rs").split(".route(").skip(1) {
            let path = route.split('"').nth(1).unwrap();
            let method = if route.contains("web::post()") {
                "post"
            } else if route.contains("web::delete()") {
                "delete"
            } else {
                "get"
            };
            expected.insert((path.to_owned(), method.to_owned()));
        }
        let actual: BTreeSet<_> = spec["paths"]
            .as_object()
            .unwrap()
            .iter()
            .flat_map(|(path, methods)| {
                methods
                    .as_object()
                    .unwrap()
                    .keys()
                    .map(move |method| (path.clone(), method.clone()))
            })
            .collect();
        assert_eq!(actual, expected);
    }

    #[test]
    fn documented_model_properties_match_rust_fields() {
        let spec = document();
        let source = include_str!("models.rs");
        for name in [
            "BatteryObservation",
            "StationFeeItem",
            "StationLiveStatus",
            "NearestStationLive",
            "SwapStation",
            "SwapStationPage",
            "SwapPaymentItem",
            "ImportedBattery",
            "ImportedOrder",
            "SwapEvent",
            "SwapEventPage",
            "ActiveServiceOrder",
            "ActiveServiceOrderPage",
            "PollOutcome",
            "ServiceStatus",
            "PollRunSummary",
            "VehicleSnapshot",
            "VehicleSnapshotPage",
            "VehicleChargingSample",
            "VehicleChargingSamplePage",
            "VehicleChargingSession",
            "VehicleChargingSessionPage",
            "VehicleTripLocation",
            "VehicleTrip",
            "VehicleTripPage",
            "VehicleTripTrack",
            "VehicleTripTrackPoint",
        ] {
            let marker = format!("struct {name} {{");
            let body = source
                .split_once(&marker)
                .unwrap()
                .1
                .split_once('}')
                .unwrap()
                .0;
            let rust_fields: BTreeSet<_> = body
                .lines()
                .filter_map(|line| {
                    line.trim()
                        .strip_prefix("pub ")
                        .and_then(|field| field.split_once(':'))
                        .map(|(name, _)| name.trim())
                })
                .collect();
            let documented_fields: BTreeSet<_> = spec["components"]["schemas"][name]["properties"]
                .as_object()
                .unwrap()
                .keys()
                .map(String::as_str)
                .collect();
            assert_eq!(
                rust_fields, documented_fields,
                "schema fields changed for {name}"
            );
        }
        let control = include_str!("vehicle_control.rs");
        let forecast = include_str!("power_forecast.rs");
        let routes = include_str!("send_route.rs");
        let inputs = include_str!("departure_features.rs");
        for (source, name) in [
            (control, "ActionInput"),
            (control, "ActionOutcome"),
            (routes, "PlannedRouteEnergyInput"),
            (routes, "PlannedRouteOption"),
            (routes, "PlanRouteOutcome"),
            (inputs, "InputsRequest"),
            (inputs, "ForecastInputs"),
            (inputs, "InputSegment"),
            (inputs, "InputWeather"),
            (forecast, "ForecastRequest"),
            (forecast, "ForecastRoute"),
            (forecast, "RoadSegment"),
            (forecast, "VehicleSettings"),
            (forecast, "WeatherRequest"),
            (forecast, "WeatherPoint"),
            (forecast, "ForecastResponse"),
            (forecast, "EnergyBreakdown"),
        ] {
            let marker = format!("struct {name} {{");
            let body = source
                .split_once(&marker)
                .unwrap()
                .1
                .split_once('}')
                .unwrap()
                .0;
            let rust_fields: BTreeSet<_> = body
                .lines()
                .filter_map(|line| {
                    line.trim()
                        .strip_prefix("pub ")
                        .and_then(|field| field.split_once(':'))
                        .map(|(name, _)| name.trim())
                })
                .collect();
            let documented_fields: BTreeSet<_> = spec["components"]["schemas"][name]["properties"]
                .as_object()
                .unwrap()
                .keys()
                .map(String::as_str)
                .collect();
            assert_eq!(
                rust_fields, documented_fields,
                "schema fields changed for {name}"
            );
        }
    }

    #[test]
    fn schema_references_resolve_and_operation_ids_are_unique() {
        let spec = document();
        fn walk(value: &Value, root: &Value) {
            match value {
                Value::Object(fields) => {
                    if let Some(reference) = fields.get("$ref").and_then(Value::as_str) {
                        assert!(
                            root.pointer(reference.strip_prefix('#').unwrap()).is_some(),
                            "missing {reference}"
                        );
                    }
                    for value in fields.values() {
                        walk(value, root);
                    }
                }
                Value::Array(items) => {
                    for value in items {
                        walk(value, root);
                    }
                }
                _ => {}
            }
        }
        walk(&spec, &spec);
        let mut ids = BTreeSet::new();
        for path in spec["paths"].as_object().unwrap().values() {
            for op in path.as_object().unwrap().values() {
                assert!(ids.insert(op["operationId"].as_str().unwrap()));
            }
        }
    }

    #[test]
    fn existing_public_routes_and_dual_key_control_contract_are_preserved() {
        let spec = document();
        for path in [
            "/healthz",
            "/api/v1/status",
            "/api/v1/swaps",
            "/api/v1/swaps/{id}",
        ] {
            assert_eq!(spec["paths"][path]["get"]["security"], json!([]));
        }
        let preview = &spec["paths"]["/api/v1/vehicle/route/energy-preview"]["post"];
        assert_eq!(
            preview["security"],
            json!([{"BearerAuth":[]},{"ApiKeyAuth":[]}])
        );
        for status in ["200", "400", "401", "404", "413"] {
            assert!(preview["responses"].get(status).is_some());
        }
        assert!(preview["responses"].get("500").is_none());
        assert_eq!(
            spec["components"]["schemas"]["ForecastRequest"]["additionalProperties"],
            false
        );
        let control = &spec["paths"]["/api/v1/vehicle/action"]["post"];
        for requirement in control["security"].as_array().unwrap() {
            assert!(requirement.get("VehicleControlKey").is_some());
            assert!(
                requirement.get("BearerAuth").is_some() || requirement.get("ApiKeyAuth").is_some()
            );
        }
        let swap_order = &spec["paths"]["/api/v1/swap-orders"]["post"];
        assert_eq!(swap_order["x-side-effects"], "creates-real-swap-order");
        assert_eq!(swap_order["x-no-automatic-retry"], true);
        for requirement in swap_order["security"].as_array().unwrap() {
            assert!(requirement.get("VehicleControlKey").is_some());
        }
        assert_eq!(
            spec["components"]["schemas"]["CreateSwapOrderInput"]["properties"]
                .as_object()
                .unwrap()
                .keys()
                .cloned()
                .collect::<BTreeSet<_>>(),
            BTreeSet::from(["confirmation".to_owned(), "station_id".to_owned(),])
        );
        assert_eq!(
            spec["components"]["schemas"]["ActionInput"]["additionalProperties"],
            false
        );
    }

    #[test]
    fn exported_json_matches_the_current_generator() {
        let path = Path::new(env!("CARGO_MANIFEST_DIR")).join("openapi.json");
        let saved: Value = serde_json::from_slice(&std::fs::read(path).unwrap()).unwrap();
        assert_eq!(
            saved,
            document(),
            "run cargo run -- export-openapi after API documentation changes"
        );
    }
}
