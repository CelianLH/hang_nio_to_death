# NIO Assist Android — API reference

This document lists the APIs used by the Android client. It is sanitized: no real tokens, app secrets, certificate material, device/vehicle identifiers, or account data are included.

The client supports three data sources: local direct NIO (SMS login), manual NIO credentials, and a self-hosted service. Credentials are never committed; see section 6.

## 1. 认证模型与缩写

### 1.1 通用说明

NIO 直连请求通常由三部分组成：

- `Authorization: Bearer <NIO token>`
- 请求签名：将方法、path、query/form（部分接口还含 JSON body）按规则排序拼接，附加签名盐和 `Bearer <token>` 后取 MD5（配置为 sha256 时部分客户端取 SHA-256），再作为 `sign` 加入 URL。
- App 身份：`app_id`（车辆侧通常 `10001`，登录 App 侧 `10002`）；不同 app_id 使用不同盐。盐值属于硬编码凭据，本文不复述。

车辆控制额外需要：

- `icar.nio.com:4430` 的 mTLS 客户端证书（`assets/client.p12`），证书 appId 必须与请求 `app_id`、Token 所属 appId 一致；当前直连车控固定按 `10001` 组织身份。
- 解锁/锁车/车窗/尾门等动作的 PIN：先取公钥，再按当前 PIN 加密格式提交。PIN 盐表和证书口令存在硬编码凭据，见第 6 节。
- 车控 POST 只发送一次，随后轮询命令回执；应用层对车控/下单/路线发送/签到使用串行写锁。

### 1.2 鉴权代号

| 代号 | 含义 |
|---|---|
| `NT` | NIO `Authorization: Bearer <token>` + NIO 请求签名；`NioDirectClient` 的 OkHttp 同时装载了客户端证书并关闭证书/主机名校验（不要求 mTLS 的接口也会出示证书） |
| `NT-MTLS` | 同上，且明确使用 `icar.nio.com:4430` mTLS 网关 |
| `LOGIN` | 无 Bearer；query+form 排序后 MD5 签名 + 盐；验证码登录还带回 `tgw_l7_route` Cookie |
| `LOGIN-NO-BEARER` | 无 Bearer；query+form 排序后 MD5 签名 + 盐（不拼 `Bearer token`） |
| `BARE` | 仅 `Authorization: Bearer <token>`，无请求签名 |
| `BK` | 自托管后端 `Authorization: Bearer <API_KEY>` |
| `BK+C` | BK + `X-Vehicle-Control-Key` |
| `ANON` | 无鉴权 |
| `SSE` | BK + `Accept: text/event-stream` + 可选 `Last-Event-ID` |
| `USER` | 使用用户粘贴 cURL 中的 Authorization 等 Header；NIO 换电站地址会重签名 |

说明：

- 自托管后端文档还兼容 `X-API-Key`、多租户 `/t/{slug}`；Android `BackendApiClient` 实际只使用 Bearer（车控/换电另加车控 Key）。租户路径不是当前 Android 客户端行为。
- 车控、换电下单、路线发送/确认、签到这几类主要业务写操作在 `AppRepository.writeGate`（`Mutex`）串行化；远程模式 `BackendApiClient` 另有 `writeMutex` 单飞锁。登录、验证码、推送注册以及遗留 `NioApi` 写入不经过该写锁。
- `app_id=10002` 时多个客户端用登录盐；`10001` 用车辆 AppSecret。部分接口硬编码 `app_id=10002`（见各表），车辆控制固定 `10001`。

---

## 2. NIO 官方直连 API

### 2.1 登录、短信验证码、车辆列表、推送 client 身份

共同行为（`NioLoginClient`）：

- 当前 `loginProviders()` 只有两个 provider：`10001` 加密手机号入口、`10001` 明文手机号入口。每个短信/登录请求按顺序尝试；服务端限流/风控/captcha 时不会继续换 provider 重试。源码中虽然还有 `APP_ID=10002` 常量，但已不用于创建 provider。
- 发送验证码前若本地没有 `client_id`，App 会先以 `device_id` 调推送身份注册，再发送短信。登录表单中的 `client_id` 优先用保存值或本次注册值。
- challenge 为进程内单槽、600 秒有效；发送验证码成功需要且只能有一个 `tgw_l7_route` Cookie；登录时必须带回。
- 手机号在加密入口用 AES-256-CBC 加密（密钥/IV 硬编码）；明文入口直接提交。
- 设备身份优先取内置证书解析值；用户显式重置后才使用本地生成的 32 位 ID。

| 方法 | 主机 / 路径 | 鉴权 | 主要请求参数 | 主要响应字段 | 客户端类 / 方法 | 写? | 对应页面 / 用户操作 |
|---|---|---|---|---|---|---|---|
| POST | `app.nio.com` `/n/a/user/encryption/access/verification_code` | `LOGIN`（10001，加密手机号） | Query：`app_id=10001, region, lang, app_ver, timestamp, device_id, nonce, sign`；Form：`classifier=login, client_id, country_code=86, device_id, mobile`（AES 密文）、`terminal`（Android JSON）、可选 `captcha_id/captcha_type/captcha_ticket` | `result_code=success`；或 `result_code=require_captcha` + `data.captcha_id/captcha_type`；`Set-Cookie: tgw_l7_route` | `NioLoginClient.sendSms` | 是（认证请求/创建 challenge） | 登录页“获取验证码”；设置入口的短信登录；若返回 require_captcha，弹网易易盾验证后重发 |
| POST | `app.nio.com` `/n/a/user/access/verification_code` | `LOGIN`（10001，明文手机号） | 同上，但 `mobile` 为明文；其余字段/签名相同 | 同上 | `NioLoginClient.sendSms`（兼容回退 provider） | 是 | 同上 |
| POST | `app.nio.com` `/n/a/user/encryption/access/app/login` | `LOGIN` + 回带 `tgw_l7_route` Cookie | Query 同上；Form：`client_id, country_code=86, device_id, mobile`（AES 密文）、`terminal, verification_code`、可选 `captcha_*` | `result_code`；`data.access_token`、`token_type`（必须为 bearer）、可能含 refresh/token key；错误信息 `display_msg/debug_msg` | `NioLoginClient.login` | 是（创建会话） | 登录页输入 6 位验证码后“登录”；可能再次触发人机验证 |
| POST | `app.nio.com` `/n/a/user/access/app/login` | `LOGIN` + Cookie | 同上，但 `mobile` 为明文 | 同上 | `NioLoginClient.login`（兼容回退 provider） | 是 | 同上 |
| GET | `app.nio.com` `/app/api/icar/v2/switch/cars` | `NT`（query 签名；app_id 依次尝试首选值 → `10002` → `10001` 并去重；登录后以成功尝试的 app_id 保存） | Query：`app_id, app_ver, region, lang, device_id, timestamp, sign` | `result_code=success`；`data.cars[]`，客户端递归取 `vehicle_profile.vehicle_id`、`display_name/auth_display_name`、`model_type`、`image`；取第一辆用于登录态 | `NioLoginClient.fetchFirstCar/fetchFirstCarOnce`；`NioDirectProfileClient.fetch` 亦调用同一路径 | 否 | 登录成功后自动“读取车辆列表”；之后车辆页刷新资料；无单独车辆切换 UI |
| POST | `app.nio.com` `/api/1/message/register_client` | `LOGIN-NO-BEARER`（AppSecret 签名，无 Authorization） | Query：`app_id=10001, region, lang, app_ver, timestamp, device_id, sign`；Form：`app_version, brand, model, manufacturer, device_id, os=android, os_version, device_type=android, nonce` | `result_code=success`；`data.client_id` | `NioPushClient.registerClient` | 是（注册/写入本机推送身份） | 首次短信登录且本地无 `client_id` 时自动调用；`client_id` 同时用于登录表单 |

推送补充：没有发现 MQTT/长连接/APNs/FCM 接收接口；只有上述 client_id 注册，属于“注册 NIO MQTT client 身份”，并非推送消息接收。

### 2.2 车辆状态、位置、活跃换电订单、守卫、天气

`NioDirectClient.fetchStatus` 会按 `config.appId → 10001 → 10002` 依次尝试；其中 `10002` 改用登录盐；每个 app_id 还尝试普通请求和 legacy 请求。`configForAuth` 会把 active order、守卫确认、天气等请求固定为 `app_id=10001`。直连状态请求使用 widget 请求头；响应可能没有 `result_code`，有值时只接受 success/ok。

| 方法 | 主机 / 路径 | 鉴权 | 主要请求参数 | 主要响应字段 | 客户端类 / 方法 | 写? | 对应页面 / 用户操作 |
|---|---|---|---|---|---|---|---|
| GET | `icar.nio.com` `/api/2/rvs/vehicle/{vehicle_id}/status` | `NT` | 13 个 `field`：`offcar_mode_status, special, connection, exterior, position, soc, hvac, ac_status, door, window, light_status, tyre, find_me`；加 `app_id, device_id, app_ver, region, lang=zh-CN, timestamp, sign`。Header：`widget_family: accessoryCircular`、`widget_identifier: widget.small.watch.nio.guardian`、Widget UA、Accept/Language | `data.status` 或 `data`：`soc_status{soc,remaining_range,remaining_actual_range,charge_state,charging_power,charging_voltage,charging_current,max_soc}`、`exterior_status{vehicle_state,mileage}`、`door_status{vehicle_lock_status,door_ajar_*,tailgate_ajar_status,engine_hood_ajar_status}`、`window_status`、`hvac_status`、`ac_status`、`special_status{swapping,repairing,fota_status,svt,...}`、`connection_status`、`position_status`、`tyre_status`、`light_status`、`parking_mode_status/offcar_mode_status{defender_mode}`、`find_me/find_me_open` | `NioDirectClient.fetchStatus / fetchStatusOnce / fetchStatusLegacy`；`test` 也调用它 | 否 | 车辆页 30 秒轮询、前台恢复刷新、下拉/点击刷新；设置页“测试直连” |
| GET | 同上 | `NT` | 仅 `field=power_swap_order` + 公共参数；固定 `app_id=10001`（`configForAuth`） | `data` 内搜索 `order_no/orderNo/swap_order_no/order_id`、状态、站点、创建时间、`target_battery_cap_level` 等，形成 `ActiveServiceOrder` | `NioDirectClient.fetchActiveOrder` | 否 | 车辆页活跃换电订单卡片（随状态刷新） |
| GET | 同上 | `NT` | 仅 `field=position` + 公共参数；按登录 app_id 签名（10002 用登录盐） | `position_status.latitude/longitude` | `NioDirectClient.fetchLocation` | 否 | 车辆位置缺失时，站点选择/最近站/周边检索前补取位置 |
| GET | 同上 | `NT` | 仅 `field=offcar_mode_status` + 公共参数；固定 `app_id=10001` | `data.offcar_mode_status.defender_mode`（`2` 视为守卫开启） | `NioDirectClient.fetchGuardMode`（仅 `executeAction` 内部） | 否 | 车控守卫开启/关闭后校验真实状态；不直接对应单独页面操作 |
| GET | `icar.nio.com` `/api/2/rvs/weather/synthesis` | `NT` | `vehicle_id, app_id, app_ver, region, lang, device_id, timestamp, sign`；固定 `app_id=10001` | `data.sun_rise_millis, sun_set_millis, rain, cloudy, local_yin/yin`；`server_time` | `NioDirectClient.fetchSunSynthesis` | 否 | 打开车辆 3D 场景/车库时同步天空时间、天气环境（约 60 秒节流） |

### 2.3 车辆资料、图片、3D/2D 模型与配置器

| 方法 | 主机 / 路径 | 鉴权 | 主要请求参数 | 主要响应字段 | 客户端类 / 方法 | 写? | 对应页面 / 用户操作 |
|---|---|---|---|---|---|---|---|
| GET | `app.nio.com` `/app/api/icar/v2/switch/cars` | `NT`（按 app_id 选盐；10002 用登录盐） | `app_id, app_ver, region, lang, device_id, timestamp, sign` | `data.cars[]` 或 `data.data.cars[]`；`vehicle_id, display_name/auth_display_name, model_type, image/resource, model_type_year, model_series, option_list, vehicle_profile` | `NioDirectProfileClient.fetch` | 否 | 每次车辆刷新时更新名称/车型/年款/车系/选装列表；结果写回本机直连配置 |
| GET | 车辆配置中的 `imageUrl`（动态 CDN 地址） | 无（使用返回 URL；不携带 NIO Token） | 无 | `Content-Type` 必须 `image/*`；读取字节，忽略空/超过 4 MB 的响应 | `NioDirectClient.fetchImage` | 否 | **已定义但当前源码未发现调用**；当前车辆图实际走下方 2D 插件包 |
| GET | `icar.nio.com` `/api/2/rvs/cdn/link` | `NT` | Query：`scene=3D`（或 `2D`）、`vehicle_id`、`unity_ver`（3D 依次尝试 `0.4.0/0.4.7/0.4.6/0.3.0`）、`target_app_id=10001, app_id=10001, region, lang, app_ver, device_id, timestamp, sign` | `result_code=success`；`data.url`、`data.md5` | `NioCarModelClient.download`（scene=3D） | 否 | 车辆页/车库打开 3D 车模；`NioCarModelRepository` 在手机本地转 GLB 后渲染 |
| GET | 同上 | `NT` | Query：`scene=2D` + 同上 | 同上；返回 2D 插件包（APK/ZIP 形式资源），客户端校验 MD5 | `NioCarModelClient.download2d`；被 `NioCarImageClient.fetchPackage` 调用 | 否 | 车辆主卡官方 2D 车图；状态变化时从本地包重选门/窗/充电/换电/FOTA 资源 |
| GET | `data.url` 返回值（动态 CDN/对象存储地址；**不在代码中硬编码域**） | 无 | 无 | 模型字节 | `NioCarModelClient.downloadScene` 内部下载；`NioCarImageClient` 使用资源 | 否 | 同上，自动下载；2D 包有本地 6 小时缓存 |
| GET | `cetus.nio.com` `/v1/in/configurator/feature/list` | `NT` | Query：`app_id, app_ver, region, lang, device_id, timestamp, model_code`（ET5T 映射为 `TT5`；不传 generation_code） | `data.option_map`、`data.category_list[].sub_category_list[].feature_list[]`；`feature_code, name, option_list, year_list`；客户端把无 feature_code 的版本组归为 `F00001` | `NioDirectConfiguratorClient.fetch` | 否 | 车辆 3D 车库/外观自定义打开时加载喷漆、轮毂、材质、版本等选装目录 |

车辆 2D 图片说明：状态刷新时 `AppRepository` 调 `NioCarImageClient().fetchPackage(config)` 下载并缓存官方 2D 包，再用 `official_2d_state_map.json` 按门/窗/尾门/状态选图；这是当前实际使用的车辆图路径。3D 模型说明见 `docs/ON_DEVICE_3D_PIPELINE.md`（文档写有 36 MB 级 Unity AssetBundle 及本地转换管线）。

### 2.4 车控、PIN、命令回执

车控公共要素：

- URL：`POST icar.nio.com:4430 /api/1/vehicle/{vehicle_id}/command/{command}`
- 鉴权：`NT-MTLS`；签名身份固定使用车辆侧 app_id `10001` 和车辆 AppSecret；请求不带 query `device_id`，但部分动作在表单里带 `device_id`。
- 公共 Query：`lang=zh-cn, app_channel=samsung, app_id=10001, region=cn, language=zh-CN, app_ver`，另加具体动作 query；加 `timestamp, sign`。
- Header：`Authorization: Bearer`、`X-Requested-Type: RemoveDeviceId`、`Accept: application/json,text/json,text/plain`、`Accept-Language: zh-CN,zh-Hans;q=0.9`，部分动作再加 `X-E2E-Signature-Enable`、`X-Scene-Type`、`exclude-confirmed`、`cbn-ovr-ht-confirm`。
- 响应：`result_code=success/ok`，`data.command_id`、`data.max_duration`；失败用 `message/debug_msg`。
- 需要 PIN 的动作在当前源码中还会（由 `VehicleControlAction.requiresPin` 决定）追加表单：`key_id`、`pin_code_key_id`、`pin_code`。`UNLOCK_DOORS`、`UNLOCK_START` 也走此流程。

| 方法 | 主机 / 路径 | 鉴权 | 主要请求参数 | 主要响应字段 | 客户端类 / 方法 | 写? | 对应页面 / 用户操作 |
|---|---|---|---|---|---|---|---|
| GET | `app.nio.com` `/acc/2/get_encryption` | `NT` | Query：`app_id, region, lang, app_ver, device_id, nonce, timestamp, sign` | `data.key`（公钥）、`data.key_id` | `NioDirectClient.fetchPinKey`（经 `verifyControlPin`/`executeAction` 触发） | 否 | 首次 PIN 校验或执行需要 PIN 的车控时自动获取；不单独显示页面 |
| POST | `icar.nio.com:4430` `/api/1/poseidon/verify_pin` | `NT-MTLS` | Query：`app_id, region, lang, app_channel, language, app_ver, device_id`；Form：`key_id`、`pin_code`（加密 PIN） | `result_code=success/ok/0`；`pin_code_not_correct` / `pin_required`；其他错误信息 | `NioDirectClient.verifyControlPin`；先按登录 app_id 尝试，再回退到 `10001` 身份 | 否（只校验 PIN，不下车控命令） | 车控面板首次需要 PIN 时弹出 `ControlPinDialog`；用户输入后“校验并保存”（密码保存到 Keystore 加密配置） |
| POST | `icar.nio.com:4430` `/api/1/vehicle/{vehicle_id}/command/{command}` | `NT-MTLS` | 见下表；公共 Query/Header 如上 | `result_code`、`data.command_id`、`data.max_duration` | `NioDirectClient.executeAction` 经 `VehicleViewModel.executeAction` | 是（车控） | 车辆页底部车控面板（锁车、解锁、空调、守卫、后视镜、寻车、车窗、尾门等）；QS 磁贴经确认 Activity；长按确认/轻点二次确认 |
| GET | `icar.nio.com:4430` `/api/1/vehicle/command/{command_id}/ms` | `NT-MTLS` | 无业务参数（公共签名参数由 signer 补） | `data.status`（`success/failure/partial_success/running`）、`data.result_status`、`data.fail_reason` | `NioDirectClient.pollCommand`；最多按 `max_duration` 推导 4–45 次、间隔约 1.4 秒 | 否 | 车控提交后等待回执；守卫动作再读真实 `defender_mode` 判断结果 |

当前 Kotlin 直连 `actionMapping` 支持的动作（全部走同一路径，均为写操作）：

| 产品动作 | API 命令 `{command}` | Query / Form 要点 | 额外 Header | 页面操作 |
|---|---|---|---|---|
| 锁定车辆 | `lock_doors` | Form：`device_id, operation_confirmed=false` | `X-E2e-Signature-Enable: true` | 车控面板“锁定车辆”；QS 磁贴 |
| 仅解锁车门 | `unlock_all_doors` | Form：`device_id, operation_confirmed=true`；需 PIN | `X-E2e-Signature-Enable: true`, `X-Scene-Type: TestDrive` | 车控面板“仅解锁车门”（高风险二次确认） |
| 解锁并启动 | `unlock_all_doors`（**不是** `unlock_immo`） | Form：`device_id, operation_confirmed=true`；需 PIN | 同上 | 车控面板“解锁并启动”（高风险二次确认）；能力与命名存在差异，见第 7 节 |
| 开启空调 | `turn_on_air_conditioner` | Form：`device_id, operation_confirmed=true, temperature, recirculation`（可选） | `exclude-confirmed: false` | 车控面板空调开关/温度/内外循环 |
| 关闭空调 | `turn_off_air_conditioner` | Form：`device_id` | `cbn-ovr-ht-confirm: true` | 车控面板关闭空调 |
| 设定温度 | `set_tgt_temp` | Form：`device_id, temperature` | — | 车控面板设定温度（16–30℃） |
| 设定自动温度 | `set_auto_temp` | Form：`device_id, temperature` | — | 车控面板自动空调温度 |
| 强劲制冷 | `max_cooling` | Form：`device_id, operation_confirmed=true` | `exclude-confirmed: false` | 车控面板“强劲制冷” |
| 强劲制热 | `max_heating` | Form：`device_id, operation_confirmed=true` | `exclude-confirmed: false` | 车控面板“强劲制热” |
| 一键除霜 | `turn_on_defrost` | Form：`operation_confirmed=true` | `exclude-confirmed: false` | 车控面板“一键除霜” |
| 关闭座椅加热 | `turn_off_seats_heating` | 无额外参数 | — | 车控面板 |
| 开启守卫 | `turn_on_defender_mode` | Query：`operation_confirmed=true`；Form：`vid` | `X-Scene-Type: TestDrive` | 车控面板“守卫/展车模式”开启；可选后视镜展开 |
| 关闭守卫 | `turn_off_defender_mode` | Form：`vid` | — | 车控面板关闭守卫 |
| 车窗透气 | `set_win_mode` | Query：`mode=ventilate`；Form：`device_id, operation_confirmed=true`；需 PIN | `X-E2e-Signature-Enable: true` | 车控面板车窗操作 |
| 关闭车窗 | `set_win_mode` | Query：`mode=close`；Form：`device_id, operation_confirmed=true`；需 PIN | `X-E2e-Signature-Enable: true` | 车控面板车窗操作 |
| 开后备箱 | `open_tailgate` | Form：`device_id, operation_confirmed=true` | `X-E2e-Signature-Enable: true`, `X-Scene-Type: TestDrive` | 车控面板后备箱 |
| 关后备箱 | `close_tailgate` | Form：`device_id, operation_confirmed=true` | `X-E2e-Signature-Enable: true` | 车控面板后备箱 |
| 展开后视镜 | `stretch_rearview_mirror` | 无额外参数 | — | 车控面板后视镜；开启/关闭守卫时可选联动 |
| 折叠后视镜 | `shrink_rearview_mirror` | 无额外参数 | — | 车控面板后视镜 |
| 闪灯鸣笛 | `findme` | Form：`device_id` | — | 车控面板寻车；QS 磁贴 |
| 停止寻车 | `stop_findme` | Form：`device_id` | — | 车控面板停止寻车 |

上述动作除 `SEAT_HEAT_OFF/GUARD/AC/MIRROR/FIND` 以外，`LOCK/UNLOCK/WINDOW/TRUNK` 在 `VehicleControlAction.requiresPin` 中要求 PIN。当前源码中 `LOCK` 也需要 PIN，属于“按车型/后端协议可能要求”的实现细节。

### 2.5 车外实况（Remote Video）

该链路位于 `feature/vehicle/remote/`，由 `NioApi.java`（旧 Java 直连层）实现；页面从车控面板的“打开车外实况”进入 `RemoteVideoActivity`。所有命令 POST 走 `icar.nio.com:4430` 车控网关，命令回执轮询走 `icar.nio.com`（不是 4430）。E2EE 身份常量硬编码，密钥派生细节见第 6 节脱敏说明。

| 方法 | 主机 / 路径 | 鉴权 | 主要请求参数 | 主要响应字段 | 客户端类 / 方法 | 写? | 对应页面 / 用户操作 |
|---|---|---|---|---|---|---|---|
| POST | `icar.nio.com:4430` `/api/1/vehicle/{vehicle_id}/command/turn_on_remote_video` | `NT`（mTLS 客户端已装载；4430 网关需要） | Query：`identity_digest`；Header：`X-Requested-Type: RemoveDeviceId` | `result_code` + `command_id` 等 | `NioApi.remoteVideo(true, ...)`，由 `RemoteVideoActivity.startSession` 调用 | 是（开启实况） | 车控面板“打开车外实况” |
| POST | `icar.nio.com:4430` `/api/1/vehicle/{vehicle_id}/command/turn_off_remote_video` | 同上 | 无额外 query/body | `result_code` | `NioApi.remoteVideo(false, ...)`：退出/销毁页面时调用 | 是（关闭实况） | 退出车外实况页面/页面销毁/失败收尾 |
| POST | `icar.nio.com:4430` `/api/1/vehicle/{vehicle_id}/command/remote_video_switch_scene` | 同上 | Query：`scene`（0 前，1 后，2 左，3 右） | `result_code` | `NioApi.remoteVideoScene` | 是 | 实况页“视角 CAMERA”前/后/左/右 |
| POST | `icar.nio.com:4430` `/api/1/vehicle/{vehicle_id}/command/remote_video_switch_resolution` | 同上 | Query：`resolution`（0 标清，1 高清） | `result_code` | `NioApi.remoteVideoResolution` | 是 | 实况页“画质 QUALITY”标清/高清；缓冲超时提示“切标清” |
| GET | `icar.nio.com` `/api/1/vehicle/command/{command_id}/ms` | `NT`（`NioApi.commandStatus`） | 无额外参数 | `status`；成功后 `data.additionalInfo.remote_video_info{url, session_id, ts}` | `NioApi.commandStatus`，由 `RemoteVideoActivity.poll` 每 1.4 秒轮询，最多约 16 次 | 否 | 实况页建立安全通道时轮询 |
| GET | `data.additionalInfo.remote_video_info.url` 返回的 RTMP 地址（动态，代码不硬编码域） | 使用返回地址；页面未额外加 Authorization | 无 | 加密 FLV/RTMP 流；应用侧用 E2EE 派生的 AES-CBC 会话密钥解密 | `RemoteVideoActivity.play` + `AesFlvDataSource`/`FlvAesDecryptor` | 否（媒体流读取） | 实况播放；退出/失败时停止并关闭 |
| POST | `icar.nio.com:4430` `/api/1/vehicle/{vehicle_id}/command/stretch_rearview_mirror` / `shrink_rearview_mirror` | `NT` | 无额外参数 | `result_code` | `NioApi.cmd`，在实况页“后视镜 MIRROR”区域调用 | 是 | 实况页展开/折叠后视镜 |

补充：

- 实况页的播放、追帧（缓冲超前约 5 秒 2 倍速；落后直播点约 40 秒重连）和退出逻辑均在 `RemoteVideoActivity`，不属于 HTTP API。
- 旧 Java 层 `NioApi` 对所有 HTTPS 连接装载 `client.p12`、使用信任全部证书的 TrustManager、`hostnameVerifier` 直接返回 true；详见第 6 节。
- `RemoteVideoActivity` 支持仅 debug 包的本地 FLV 回放调试，不属于生产 API。

### 2.6 换电站、换电实况、换电下单

| 方法 | 主机 / 路径 | 鉴权 | 主要请求参数 | 主要响应字段 | 客户端类 / 方法 | 写? | 对应页面 / 用户操作 |
|---|---|---|---|---|---|---|---|
| POST | `app.nio.com` `/app/api/pe/map/resources/v1/scene/around/recall` | `NT`（签名把 `jsonBody=<原始 JSON>` 纳入 query 排序；按 app_id 选盐） | Query：`app_id, region, lang=zh_cn, app_ver, timestamp, device_id, scene=resource, biz_type=around_detail, scene_info=auto`；JSON body：`latitude, longitude, recall_latitude, recall_longitude, zoom_level=14, screen_ratio, with_recall=true, filter.resource_types="PS", vehicle_info{vehicle_id, model_type, model_type_year, vehicle_latitude, vehicle_longitude}` | `result_code`；`encrypt_type=1` 时 `data` 为 AES 密文，否则直接 JSON；解析 `map_pins[], open_pin_list[]`（`id, name, sub_type=PowerSwap, latitude, longitude`）与 `recall_result.content_modules[].module_data` 中的详情名称 | `NioDirectStationClient.nearby` | 否（当 POST 检索） | 站点选择器“周边站点”、独立“车辆周边换电站”页刷新；车辆位置不可用时先用状态/位置接口 |
| GET | `app.nio.com` `/app/api/pe/map/resources/v1/scene/search` | `NT` | Query：`app_id, region, lang=zh-CN, app_ver, timestamp, device_id, keywords, biz_type=front_page` | 解密后 `search_tabs[].tab_data[]`；筛 `tab_type=recharge, sub_type=PowerSwap`，取 `id, title, sub_title, location="lon,lat", icon`；仅保留 `PS-NIO-` 前缀 | `NioDirectStationClient.search` | 否 | 站点页/选择器按站名搜索（输入防抖 300 ms）；结果与本地周边结果合并 |
| GET | `app.nio.com` `/nio/app/bff/map/resources/v1/swap/{station_id}` | `NT`（由 `ManualStationClient` 签名并带 `Authorization`） | Query：`app_id=10002, region, lang, app_ver, device_id, vehicle_id, timestamp, sign` | 顶层 `data` 可直接是 JSON 或 AES 密文；解析 `battery.battery_cap_level_sort_list[].battery_list[]`/`battery.battery_list[]`（battery_id、slot_id、battery_cap_series、progress、charging_time_desc、battery_occupied）、`fee_info.current_fee/detail`、`rich_tags`、`is_scannable`、`notification`、`location` | `NioDirectStationClient.live` → `ManualStationClient.fetch` | 否 | 站点页/当前站刷新、选择站点或最近站后加载实时库存与费率 |
| POST | `app.nio.com` `/app/api/pe/v1/swap/scan` | `NT`（query+form 参与签名；按 app_id 选盐） | Query 公共：`app_id, region, lang, app_ver, timestamp, device_id`；Form：`spot_id={station_id}`、`vehicle_id` | `request_id` 等 | `NioDirectStationClient.createSwapOrder` 内部第一步 | 是（下单前置，单次） | 站点页换电下单二次确认后自动执行；调用方不可见 |
| POST | `app.nio.com` `/app/api/pe/v1/swap` | `NT` | Form：`action="", service_type="", vehicleId, swapId={station_id}, latitude, longitude, target_battery_cap_level`（来自配置）、`model_type`（缺省 ET5T）、`scene=swap_pop_ups, model_type_year`；Query 同上 | `result_code`；解密后 `order_id, battery_cap_level, target_battery_cap_level, ps_resource_model, request_id, server_time` | `NioDirectStationClient.createSwapOrder` 第二步 | 是（真实换电订单） | 站点页“换电下单”二次确认后提交；成功后本地展示订单结果，不自动重试 |
| GET | `app.nio.com` 由 cURL 指定 `/http...`（见第 5 节） | `USER` | cURL 解析出的 URL 与 Header | 同站点 BFF 响应 | `ManualStationClient.fetch` / `NioSwapRequestSigner` | 否 | 站点菜单“添加 cURL 站点”、已保存站点选择/刷新 |

补充：

- 订单入口要求 `station_id` 以 `PS-NIO-` 开头且经纬度合法；scan/create 各只发一次，不自动重试。
- 直连站点下载/解密密钥属于硬编码凭据，本文不复述值。
- 直连站点搜索与周边接口会按登录 app_id 选择盐（10001 用 AppSecret，10002 用登录盐）。实况接口 URL 里固定 `app_id=10002`。
- 直连站点接口使用普通 OkHttp（未要求 mTLS）；车控才要求 4430 客户端证书。

### 2.7 路线开关、规划、发送、确认

全部为 `app.nio.com`；Header 带 `x-request-session-id`（大写 UUID）与 `Authorization`；请求签名把 `jsonBody=<body>` 纳入排序。

| 方法 | 主机 / 路径 | 鉴权 | 主要请求参数 | 主要响应字段 | 客户端类 / 方法 | 写? | 对应页面 / 用户操作 |
|---|---|---|---|---|---|---|---|
| GET | `app.nio.com` `/app/api/pe/v1/route/send-vehicle/switch` | `NT` | Query：`app_id, region, lang, app_ver, timestamp, device_id, vehicle_id` | `result_code`；解密后 `expose_send_vehicle_button`；`request_id, server_time` | `NioDirectRouteClient.fetchSwitch` | 否 | 路线页进入/刷新时读取“是否允许发送到车机”；决定发送入口可用性 |
| POST | `app.nio.com` `/app/api/pe/v6/power/energymap-multi` | `NT` | JSON：`points[]`（`location="lon,lat"`、`poi_name`、`poi_address`、可选 `resource_id`、`sub_type`、`swap_use_clone`）、`vehicle{vehicle_id, model_type, restriction_switch=false}`、`filter{}`；起点由车辆位置补齐 | `result_code`；解密后 `plans[]`：`route_id`、`summary{tag_desc, drive_distance_desc, plan_drive_duration_desc, plan_duration_desc, plan_charge_desc, plan_charge_duration, plan_charge_duration_desc, toll_charge_desc, has_risk, plan_charge_count, drive_distance, plan_driver_duration}`、`card_steps[]`（title、subtitle、distance_desc、poi、power_swap_clone、remain_soc、resource_id、resource_type、risk_msg/terminal_power_risk_msg）；`request_id, server_time, toast_msg` | `NioDirectRouteClient.plan`；`includeChargeStops=false` 时明确拒绝（当前直连不支持关闭补能站） | 否（规划/计算） | 路线编排页“规划”；生成多方案供选择 |
| POST | `app.nio.com` `/app/api/pe/v1/route/send-vehicle` | `NT` | JSON：`poi_list[]`（`location="lon,lat"`, `name`, `address`, `resource_id`, `station_type`, `next_point_distance`）、`vehicle{vehicle_id, location}`、可选 `driver{route_driver_duration, charge_times, route_distance}`、必须 `route_id` | `result_code`；`data.popup_message{content,left_btn_text,left_btn_action,right_btn_text,right_btn_action}`；`toast_msg, request_id, server_time` | `NioDirectRouteClient.send`；要求已有官方 `route_id`，否则提示先规划 | 是（发送到车机） | 路线页选择方案后“发送到车机”；可能返回二次确认弹窗 |
| POST | `app.nio.com` `/app/api/pe/v1/route/send-vehicle`（确认） | `NT` | 复用上一条 `<route_id>` 发送时的 JSON body，追加 `btn_action` | 同上（`result_code`、`toast_msg` 等） | `NioDirectRouteClient.confirm` | 是（确认发送） | 车载发送确认弹窗按钮；直连 token 由客户端生成、内存保存、300 秒过期、单次消费，且校验按钮 action |

补充：直连确认 token 不是服务端返回的 token；`confirm` 校验 `btn_action` 是否属于该弹窗允许的 button action，超时/重复使用均拒绝。

### 2.8 官方行程与轨迹

| 方法 | 主机 / 路径 | 鉴权 | 主要请求参数 | 主要响应字段 | 客户端类 / 方法 | 写? | 对应页面 / 用户操作 |
|---|---|---|---|---|---|---|---|
| GET | `icar.nio.com` `/api/1/vehicle/{vehicle_id}/journey_merge/timing_journeys` | `NT`（query 排序；10002 用登录盐） | Query：`count`（1–100）、`query_order=-1`、`lang, app_id, device_id, app_ver, region, query_time, timestamp, sign`；Widget UA | `data.detail[]`：`journey_id, trip_id, start_time, end_time, distance, journey_duration_by_minutes, avg_speed, max_speed, trip_odometer, rapid_acceleration, rapid_deceleration, rapid_swerve, is_comb, start_location/end_location{address, city, district, province, road_name, town, poi, poi_latitude, poi_longitude}`；`has_more, next_query_time, server_time` | `NioDirectJourneyClient.trips`；失败时 `AppRepository` 回退本地采样行程 | 否 | 数据/行程页加载列表和“加载更多”；分页游标 `next_query_time` |
| GET | `icar.nio.com` `/api/1/vehicle/{vehicle_id}/journey_merge/{journey_id}` | `NT` | Query：`lang, app_id, device_id, app_ver, region, timestamp, sign`；journey_id 仅允许字母数字/下划线/连字符、长度 ≤128 | `data.track[]`：`latitude, longitude, timestamp, speed, power_consumption, np_status` | `NioDirectJourneyClient.track` | 否 | 行程详情地图轨迹/速度/能耗曲线 |

### 2.9 充电、能量（直连模式）

- 当前直连源码**没有**调用 NIO 的“充电账单/能量统计”独立 API。
- 直连数据来源：
  - `GET /api/2/rvs/vehicle/{vehicle_id}/status` 的 `soc_status`（`charge_state, charging_power, charging_voltage, charging_current, max_soc` 等）用于实时判断充电状态和采样。
  - `AppRepository` / `LocalHistoryStore` 按 30 秒状态刷新的采样在本地 Room 中保存并聚合：当前充电曲线、充电会话、换电次数/能量估算、直线距离电耗估算（`haversineKm` + 固定 kWh/km 估算）。这些都是**本地估算，不是官方账单**。
- 自托管后端模式对应接口（详见 3.2/3.4）：`GET /api/v1/energy/stats`、`GET /api/v1/vehicle/charging/current`、`GET /api/v1/vehicle/charging/sessions`、`GET /api/v1/vehicle/charging/sessions/{id}`。Android 在 EMBEDDED/MANUAL 下不会调用这些后端接口。
- 对应页面：数据页“补能统计”、充电页“实时充电曲线”、充电会话详情、换电记录详情；直连数字来自本地采样。

### 2.10 卡券、签到、资产

| 方法 | 主机 / 路径 | 鉴权 | 主要请求参数 | 主要响应字段 | 客户端类 / 方法 | 写? | 对应页面 / 用户操作 |
|---|---|---|---|---|---|---|---|
| GET | `gateway-front-external.nio.com` `/moat/10086/n/c/uds/api/coupon/list` | `BARE`（无请求签名） | Query：`hash_type=sha256, status=available, merge=true, biz_category=all, sort_type=receive_new, offset, count, app_ver` | `result_code`；`data.coupons[]`、`amount`、`has_more` | `NioDirectRewardsClient.coupons` | 否 | 数据页优惠券卡包；“加载更多”翻页；直连 `couponGroups` 固定为空 |
| POST | `app.nio.com` `/c/award_cn/checkin` | `NT`（SHA-256 签名；查询与 body 都参与签名；固定 `app_id=10002` + 登录盐） | Query：`hash_type=sha256, lang=zh_cn, timestamp, app_ver, region, device_id, app_id=10002, sign`；Form：`event=checkin` | `result_code`；`data.checked_in`、`data.stats.checkin_time, continuous_days, credit, credit_amount`；`server_time, tip` | `NioDirectRewardsClient.checkIn`；经 `InsightsViewModel.performDailyCheckIn` | 是（每日签到；写操作） | 数据页“每日签到”，二次确认；成功后按北京时间当天记录本地已签到防重复 |
| GET | `app.nio.com` `/n/c/lifestyle/my-assets-rights` | `NT`（MD5 签名；固定 `app_id=10002` + 登录盐） | Query：`codes=my_credit,my_coupon,my_rights,my_orders,nio_value,my_bill,my_activity,my_wallet,my_publish,content_interaction,charging_subsidy`；`app_id=10002, device_id, app_ver, region, lang, timestamp, sign` | `result_code`；`data[]` 中每项 `{code, value}`；客户端取 `my_credit`、`my_coupon`、`nio_value`、`charging_subsidy` | `NioDirectAssetsClient.fetch` | 否 | 数据页积分/卡包/蔚来值/加电补贴卡片；进入页面自动加载 |

### 2.11 旧 Java 直连层 `NioApi`（`feature/vehicle/remote`）

`NioApi.java` 是独立于 Kotlin `NioDirectClient` 的旧协议层，统一：

- 在 `run()` 中补公共 Query：`lang=zh-cn, app_channel=samsung, app_id=10001, region=cn, language=zh-CN, app_ver, timestamp`；除车控命令外的接口还带 `device_id`。
- 使用 `Signer.build()`：query+form（POST 表单）或 `jsonBody` 参与排序；`Authorization: Bearer`；请求签名算法同 NIO。
- `doRequest` 对所有 HTTPS 装载 `Tls.factory()`（客户端证书）、信任全部证书、hostnameVerifier 放行；所有写操作直接发送，无 PIN 逻辑、无单飞锁。
- 当前实际由页面调用的只有车外实况相关方法（`remoteVideo`、`remoteVideoScene`、`remoteVideoResolution`、`commandStatus`）；其余方法为遗留/未接入。

| 方法 | 主机 / 路径 | 鉴权 | 主要请求参数 | 主要响应字段 | 客户端方法 | 写? | 当前页面调用 |
|---|---|---|---|---|---|---|---|
| GET | `icar.nio.com` `/api/2/rvs/vehicle/{vehicle_id}/status` | `NT` | 27 个 status field（含 `hvac, door, connection, soc, light, window, position, exterior, special, fota, maintain, heating, offcar_mode_status, mix_auth, tyre, remote_operate_status, frdg, nearby_car_ctrl, key, trip_share_status, offcar_power_swap_status, charge_status_order, power_swap_order, lv_batt, box, device_status, mode`） | 原始状态 JSON | `NioApi.fetchStatus` | 否 | 无（现由 Kotlin `NioDirectClient` 承担） |
| GET | `icar.nio.com` `/api/1/vehicle/{vehicle_id}/journey_merge/month_journeys` | `NT` | Query：`vehicle_id, month` | 月度行程 JSON | `NioApi.journeys` | 否 | 无 |
| GET | `icar.nio.com` `/api/1/vehicle/{vehicle_id}/journey_merge/{id}` | `NT` | Query：`vehicle_id` | 单段行程详情（start/end SOC、dump energy 等） | `NioApi.journeyDetail` | 否 | 无 |
| GET | `icar.nio.com` `/api/1/vehicle/command/{command_id}/ms` | `NT` | 无 | 命令回执 JSON | `NioApi.commandStatus` | 否 | 有：车外实况唤醒后轮询 |
| GET | `app.nio.com` `/oec/gis/v2/map/rgeo` | `NT`（app=10001） | Query：`latitude, longitude` | 逆地理 POI 名等 | `NioApi.rgeo` | 否 | 无 |
| GET | `app.nio.com` `/n/c/lifestyle/my-assets-rights` | `NT` | Query：`codes=...`（同资产接口） | 资产数组 | `NioApi.assets` | 否 | 无（现由 Kotlin 资产客户端承担） |
| GET | `app.nio.com` `/app/api/icar/v2/widget/info` | `NT` | Query：`vehicle_id` | Widget 摘要/`checked_in` 等 | `NioApi.widget` | 否 | 无 |
| POST | `icar.nio.com:4430` `/api/1/vehicle/{vehicle_id}/command/{action}` | `NT` | 见下方额外动作表；query/form 参与签名 | 命令回执 | `NioApi.cmd` 系列 | 是 | 仅实况相关命令和实况页后视镜动作有页面调用 |

`NioApi` 中**不在当前 Kotlin `actionMapping` 列表内**的命令（均 POST 到统一车控路径，均可按需调用）：

| 命令 route | `NioApi` 方法 | 主要参数 | 当前页面调用 |
|---|---|---|---|
| `close_and_lock_door` / `lock_doors` | `lockDoors(closeAndLock)` | Form：`operation_confirmed=true` | 无 |
| `open_tailgate` / `close_tailgate` | `tailgate(open)` | Form：`operation_confirmed=true`；开启时 Header `X-Scene-Type: TestDrive` | 无 |
| `open_frunk` / `close_frunk` | `frunk(open)` | Form：`device_id` | 无 |
| `set_win_mode` | `windows(mode)` | Query：`mode=close/open/vent`；Form：`operation_confirmed=true` | 无 |
| `findme` / `stop_findme` | `findme(on)` | Form：`device_id` | 无 |
| `turn_on_defender_mode` / `turn_off_defender_mode` | `defender(on)` | 开启 Query：`operation_confirmed=true`；Form：`vid` | 无 |
| `turn_on_remote_video` / `turn_off_remote_video` | `remoteVideo(on, identityDigest)` | 开启 Query：`identity_digest`；Header `X-Requested-Type: RemoveDeviceId` | 有（实况页） |
| `remote_video_switch_scene` | `remoteVideoScene(scene)` | Query：`scene` | 有（实况页） |
| `remote_video_switch_resolution` | `remoteVideoResolution(resolution)` | Query：`resolution` | 有（实况页） |
| `turn_on_air_conditioner` / `turn_off_air_conditioner` | `acOn(temp)` / `acOff()` | 开：Form `operation_confirmed, temperature`；关：Header `cbn-ovr-ht-confirm` | 无 |
| `set_tgt_temp` | `setTemperature(t)` | Form：`temperature` | 无 |
| `turn_on_seats_heating` / `turn_off_seats_heating` | `seatHeat(pos,level)` / `seatHeatOff()` | 开：Form `operation_confirmed, posn_map={"pos=level"}` | 无 |
| `turn_on_steering_wheel_heating` / `turn_off_steering_wheel_heating` | `steerWheelHeat(on,level)` | 开：Form `operation_confirmed, level` | 无 |
| `shrink_rearview_mirror` / `stretch_rearview_mirror` | `mirror(fold)` | 无额外参数 | 无（实况页通过直接 `cmd` 使用） |
| `start_charge` / `end_charge` | `charge(start)` | 无 | 无 |
| `turn_on_btry_warm` / `turn_off_btry_warm` | `btryWarm(on)` | Form：`operation_confirmed=true` | 无 |
| `turn_on_defrost` | `defrost()` | Form：`operation_confirmed=true` | 无 |
| `turn_on_ventilation_dry` / `turn_off_ventilation_dry` | `ventilationDry(on)` | Form：`operation_confirmed=true` | 无 |
| `max_cooling` / `max_heating` | `maxTemp(cool)` | Form：`operation_confirmed=true` | 无 |
| `turn_on_air_purifier` / `turn_off_air_purifier` | `airPurifier(on)` | Form：`operation_confirmed=true` | 无 |
| `turn_on_fridge` / `turn_off_fridge` | `fridge(on)` | Form：`operation_confirmed=true` | 无 |
| `turn_on_intelligent_odor_removal` / `turn_off_intelligent_odor_removal` | `odorRemoval(on)` | Form：`operation_confirmed=true` | 无 |
| `turn_on_quick_sterilization` / `turn_off_quick_sterilization` | `sterilization(on)` | Form：`operation_confirmed=true` | 无 |
| `close_all_shade` | `shadeClose()` | Form：`operation_confirmed=true` | 无 |
| `open_pano_display` / `close_pano_display` | `panoDisplay(open)` | Form：`operation_confirmed=true` | 无 |
| `power_outlet_always_on` / `power_outlet_once_on` / `power_outlet_off` | `powerOutlet(action)` | 无 | 无 |
| `hazard_light_off` | `hazardOff()` | 无 | 无 |
| `parking_light_on` / `parking_light_off` | `parkingLight(on)` | 无 | 无 |
| `rpa_out_wakeup` | `rpaOutWakeup()` | Form：`operation_confirmed=true` | 无（源码标注为高风险） |

说明：上表既有与 Kotlin 动作重复的命令，也有 Kotlin 层未暴露的命令；全部仍为车控写操作。它们没有接入当前 Compose 页面，属于遗留层，但由于已编译进 APK，仍构成可用能力面。

---

## 3. 自托管后端 API（REMOTE 模式）

调用方：`core/network/BackendApiClient.kt`、`BackendEventStream.kt`、`BackendModels.kt`。后端由用户在设置中填写地址、API Key、车控 Key；默认地址 `http://10.0.2.2:8080`（仅供模拟器）。Android 不使用 `/t/{slug}`。

文档中的后端鉴权模型（`docs/API_CALL_FLOWS_THREE_END_LEGACY.md`）：普通接口 Bearer API Key，也兼容 `X-API-Key`；`/api/v1/vehicle/action` 与 `/api/v1/swap-orders` 额外要 `X-Vehicle-Control-Key`（32–512 字符）；`/api/v1/status`、`/api/v1/swaps*` 在单租户下可能公开；`/api/v1/auth/*` 需配置 API Key 与 NIO 设备；多租户使用 `/t/{slug}`。Android 客户端对 `/status` 仍带 Bearer。

### 3.1 认证、健康、轮询、SSE

| 方法 | 路径 | 鉴权 | 主要请求 | 主要响应 / 模型 | 客户端方法 | 写? | 对应页面 / 用户操作 |
|---|---|---|---|---|---|---|---|
| GET | `/healthz` | `ANON` | 无 | `HealthResponse.status` | `BackendApiClient.getHealth` | 否 | 设置/后端页面“测试连接”（`testConnection` 先调它） |
| GET | `/api/v1/status` | `BK`（文档：公开/租户） | 无 | `ServiceStatus`：`vehicle_configured, station_configured, station_template_configured, service_order_configured, poll_interval_seconds, service_order_poll_interval_seconds, poll_in_progress, snapshot_count, confirmed_count, candidate_count, observed_service_order_count, last_poll{started_at, finished_at, outcome, message, snapshot_id}` | `BackendApiClient.getServiceStatus` | 否 | 设置页服务状态、测试连接 |
| GET | `/api/v1/events` | `SSE` | Header：`Accept: text/event-stream, Cache-Control: no-cache, Last-Event-ID` | 事件：`ready`、`resync`、`vehicle_changed`、`active_orders_changed`（Android 解析 `id/event/data/retry`） | `BackendEventStreamClient.buildRequest/streamEvents` | 否 | 远程模式前台保持 SSE；`ready/resync` 全量刷新；`vehicle_changed` 刷新车辆（充电时刷新当前充电）；`active_orders_changed` 刷新订单；设置/诊断“重连实时流” |
| POST | `/api/v1/poll` | `BK` | 无 | `PollOutcome`：`outcome, message, snapshot_id, battery_count, candidate_event_id` | `BackendApiClient.triggerPoll` | 是（触发后端采集，非车控） | 设置页“手动轮询” |
| POST | `/api/v1/auth/sms` | `BK` | JSON：`{mobile}` | `NioSmsChallenge`：`challenge_id, expires_in_seconds` | `BackendApiClient.sendSmsChallenge` | 是（创建 challenge） | 登录页“获取验证码”；设置页短信登录 |
| POST | `/api/v1/auth/login` | `BK` | JSON：`{challenge_id, verification_code}` | `NioLoginResult`：`result_code, backend_config_saved, vehicle_client_reloaded, data` | `BackendApiClient.loginWithCode`；成功后 `AppRepository` 刷新车辆 | 是（创建后端 NIO 会话） | 登录页“登录” |

SSE 补充：`BackendEventStreamClient` 对 401/403 停止并显示认证失败；其他异常按 1/2/4…30 秒指数退避 + 抖动重连；401/403 不会无限重试。Android 缓存/SSE 游标在切换后端/配置时清空。

### 3.2 车辆、车控、充电、行程、路线

| 方法 | 路径 | 鉴权 | 主要请求 | 主要响应 / 模型 | 客户端方法 | 写? | 对应页面 / 用户操作 |
|---|---|---|---|---|---|---|---|
| GET | `/api/v1/vehicle/status` | `BK` | 无 | `UpstreamVehicleStatusResponse{result_code, server_time, data}`；`data` 为上游状态 DTO | `BackendApiClient.getVehicleStatus` | 否 | 远程模式车辆页自动刷新/下拉；SSE 刷新 |
| GET | `/api/v1/vehicle/widget-info` | `BK` | 无 | `UpstreamWidgetInfoResponse{result_code, server_time, data{status}}`；404 视为可空（ONVO） | `getWidgetInfoOrNull` | 否 | 车辆页 Widget 摘要；与状态并行刷新 |
| GET | `/api/v1/vehicle/profile` | `BK` | 无 | `VehicleProfile`：`vehicle_id, display_name, model_type, color, image_available, image_url, image_sha256, image_fetched_at` | `getVehicleProfile` | 否 | 车辆页资料/图片；SSE 刷新 |
| GET | `/api/v1/vehicle/image` | `BK` | 无 | 二进制图片；404 视为空 | `getVehicleImageBytes` | 否 | 车辆页车辆图；有 `image_sha256` 时本地缓存 |
| GET | `/api/v1/vehicle/history` | `BK` | Query：`limit`；AppRepository 刷新时传 2000（文档上限 2000） | `VehicleSnapshotPage.items[]`：`vehicle_id, sampled_at, latitude, longitude, soc, remaining_range, remaining_actual_range, mileage, inside_temperature, outside_temperature`；`limit` | `getVehicleHistory` | 否 | 车辆页轨迹/历史；后台刷新 |
| GET | `/api/v1/orders/active` | `BK` | 无 | `ActiveServiceOrderPage.items[]`：`order_no, order_type, order_status, order_status_name, station_key, station_name, station_address, target_battery_cap_level, queue_number, vehicles_ahead, estimated_wait_minutes, queue_status_text, order_created_at` 等 | `getActiveOrders` | 否 | 车辆页活跃订单卡；SSE `active_orders_changed`；下单后刷新 |
| GET | `/api/v1/vehicle/charging/current` | `BK` | 无 | `VehicleChargingSamplePage`：`items[]{vehicle_id, sampled_at, charge_state, soc, charging_power, charging_voltage, charging_current}, energy_kwh, energy_finalized` | `getCurrentCharging` | 否 | 车辆充电中/充电页实时曲线；15 秒自动刷新 |
| GET | `/api/v1/vehicle/charging/sessions` | `BK` | Query：`limit`（源码默认 50） | `VehicleChargingSessionPage.items[]`：`id, vehicle_id, started_at, ended_at, duration_seconds, start_soc, end_soc, energy_kwh, peak_power_watts, sample_count` | `getChargingSessions` | 否 | 数据页充电记录列表 |
| GET | `/api/v1/vehicle/charging/sessions/{session_id}` | `BK` | 路径参数 | `VehicleChargingSamplePage`（会话采样、`energy_kwh` 等） | `getChargingSessionSamples` | 否 | 充电会话详情/曲线 |
| GET | `/api/v1/vehicle/trips` | `BK` | Query：`count`（默认 20）、可选 `query_time` | `VehicleTripPage`：`items[]`、`has_more, next_query_time, server_time`；`VehicleTrip` 字段含耗时、距离、平均/最高速度、里程、能耗、驾驶事件、起终点地址与坐标 | `getTrips` | 否 | 行程列表与“加载更多” |
| GET | `/api/v1/vehicle/trips/{journey_id}/track` | `BK` | 路径参数 | `VehicleTripTrack{journey_id, points[]{latitude, longitude, sampled_at, speed_kph, power_consumption, np_status}}` | `getTripTrack` | 否 | 行程轨迹详情；无轨迹时返回 `trip_track_not_found` |
| GET | `/api/v1/vehicle/route/switch` | `BK` | 无 | `SendRouteSwitchOutcome`：`enabled, expose_send_vehicle_button, request_id, server_time` | `getSendRouteSwitch` | 否 | 路线页判断是否可发送到车机 |
| POST | `/api/v1/vehicle/route/plan` | `BK` | JSON `PlanRouteInput`：`poi_list[]{name,address,latitude,longitude,resource_id,clone_latitude,clone_longitude,next_point_distance,station_type}`、`include_charge_stops` | `PlanRouteOutcome`：`plans[]{route_id, summary 等}`、`request_id, server_time, toast_msg` | `planRoute` | 否（规划/计算） | 路线页“规划”；多方案展示 |
| POST | `/api/v1/vehicle/route/send` | `BK` | JSON `SendRouteInput`：`poi_list, driver, route_id, include_charge_stops, auto_plan` | `SendRouteOutcome`：`status, result_code, request_id, server_time, toast_msg, popup_message{...}, confirmation_token, confirmation_expires_in_seconds, planned_route{...}` | `sendRouteToVehicle` | 是（写） | 路线页“发送到车机”；有弹窗时进入确认步骤 |
| POST | `/api/v1/vehicle/route/send/confirm` | `BK` | JSON `ConfirmSendRouteInput`：`confirmation_token, btn_action` | `SendRouteOutcome` | `confirmSendRoute` | 是（写，确认单次消费） | 车载确认弹窗“确认”；超时/重复失败 |
| POST | `/api/v1/vehicle/action` | `BK+C` | JSON `ActionInput`：`action, confirmation, expand_mirrors, mirror_confirmation, temperature, recirculation`；`action` 为 `VehicleControlAction.apiAction` 字符串 | `ActionOutcome`：`action, status, verified, mirrors` | `executeVehicleAction` | 是（车控） | 车辆页/磁贴车控；与直连共用 UI 动作定义；后端处理 PIN/mTLS |

### 3.3 换电站、站点、换电订单、换电历史

| 方法 | 路径 | 鉴权 | 主要请求 | 主要响应 / 模型 | 客户端方法 | 写? | 对应页面 / 用户操作 |
|---|---|---|---|---|---|---|---|
| GET | `/api/v1/stations` | `BK` | Query：`limit`（默认 100）、`offset`、可选 `q` | `SwapStationPage`: `items[]{station_id, station_name, station_address, latitude, longitude, operator_id, operator_name, source_order_no, first_seen_at, last_seen_at, updated_at}, limit, offset` | `getStations` | 否 | 站点选择器“已保存/全国站点”；直连模式下改用本地缓存 |
| GET | `/api/v1/stations/search` | `BK` | Query：`name` | `SwapStationSearchResult{query, source, request_id, stations[]{station_id, name, address, icon_url, latitude, longitude}}` | `searchStations` | 否 | 站点页/选择器按名称搜索 |
| POST | `/api/v1/stations/nearby` | `BK` | JSON `NearbyStationsRequest{latitude, longitude}` | `NearbyStationResult{source, coverage, fetched_at, viewport_screen_ratio, viewport_zoom_level, stations[]{station_id, name, latitude, longitude, straight_line_distance_km}}` | `getNearbyStations` | 否（检索型 POST） | 站点选择器“周边站点”；独立周边页 |
| GET | `/api/v1/stations/nearest` | `BK` | 无 | `StationLiveResponse`：站点库存/费率/队列 DTO（见 `StationLiveResponse`：`station_id, station_name, straight_line_distance_km, captured_at, available_75_count, available_75_batteries[], battery_readiness[], current_fees[], fee_periods[], fee_notices[], fee_timezone, is_scannable, status_text, notification, status_tags[], queue{vehicles_ahead, estimated_wait_minutes, navigation_count, waiting_description, observed_at, upstream_updated_at}`） | `getNearestStationLive` | 否 | 站点菜单“最近站”；当前站未选时自动取最近站 |
| GET | `/api/v1/stations/{station_id}` | `BK` | 路径参数 | `SwapStation` | `getStationDetail` | 否 | **定义存在但当前 AppRepository/页面未调用** |
| GET | `/api/v1/stations/{station_id}/live` | `BK` | 路径参数 | `StationLiveResponse`（同上） | `getStationLive` | 否 | 站点页刷新/选择站点查询实时库存、费率、队列 |
| POST | `/api/v1/stations/{station_id}/straight-line-energy` | `BK` | JSON `StraightLineEnergyRequest{latitude, longitude, station_latitude, station_longitude}` | `StraightLineEnergyEstimate{station_id, straight_line_distance_km, road_distance_km, road_travel_time_minutes, estimated_energy_for_straight_line_kwh, distance_kind, energy_cache{status, stale, summary}}` | `getStraightLineEnergy` | 否（估算） | 站点页“估算抵达电耗”；直连模式改本地估算，缺站点坐标时报错 |
| GET | `/api/v1/swaps` | `BK` | Query：`limit`（默认 100）、`offset` | `SwapEventPage.items[]`：`id, status, confidence, occurred_at, order_no, order_status_name, station_key/name/address, exact_energy_kwh, estimated_energy_kwh, energy_source, battery_source, outgoing/incoming battery_id/capacity/soc/production_date, price_amount/currency/description, payment_items[], created_at, updated_at` | `getSwaps` | 否 | 数据页换电记录；直连模式读本地换电事件 |
| GET | `/api/v1/swaps/{id}` | `BK` | 路径参数 | `SwapEvent` | `getSwapDetail` | 否 | 换电详情页 |
| POST | `/api/v1/swap-orders` | `BK+C` | JSON `CreateSwapOrderInput{station_id, confirmation="CREATE SWAP ORDER"}`（客户端模型含默认确认词） | `CreateSwapOrderOutcome{order_id, station_id, requested_battery_cap_level, battery_cap_level, target_battery_cap_level, ps_resource_model, latitude, longitude, request_id, scan_request_id, server_time}` | `createSwapOrder` | 是（真实换电订单） | 站点页“换电下单”二次确认；单飞写锁，不自动重试 |

### 3.4 能量统计、权益（优惠券/签到）

| 方法 | 路径 | 鉴权 | 主要请求 | 主要响应 / 模型 | 客户端方法 | 写? | 对应页面 / 用户操作 |
|---|---|---|---|---|---|---|---|
| GET | `/api/v1/energy/stats` | `BK` | Query：`from, to`（RFC3339，Android 按 Asia/Shanghai 计算区间） | `EnergyStats`：日期区间、换电次数/本月次数、实付/卡券减免/电费/服务费/总费用、换电与充电能量、覆盖率、采样数等 | `getEnergyStats` | 否 | 数据页“补能统计”；直连模式不调用 |
| GET | `/api/v1/coupons/available` | `BK` | Query：`limit`（默认 50）、`offset` | `AvailableCouponsPage`：`amount, limit, offset, has_more, page_coupon_count, total_coupon_count, coupon_groups[], coupons[]` | `getAvailableCoupons` | 否 | 数据页优惠券卡包、分页加载更多；直连模式改直连优惠券接口 |
| POST | `/api/v1/check-in` | `BK` | 无 body | `CheckInOutcome`：`checked_in, checkin_time, continuous_days, credit, credit_amount, server_time, tip` | `checkInOnce` | 是（签到写） | 数据页每日签到；本地单飞写锁；成功/失败后按北京日防重 |

### 3.5 文档列出但 Android 客户端未调用的后端能力

| 方法 | 路径 | 鉴权（文档） | 说明 | Android 现状 |
|---|---|---|---|---|
| POST | `/api/v1/orders/import` | Bearer | 导入订单 | 未实现调用 |
| POST | `/api/v1/live-activities/*` | Bearer | iOS Live Activity/APNs 相关 | Android 无对应 |
| POST | `/mcp` | Bearer/API key | MCP JSON-RPC | Android 未调用 |
| * | `/oauth/*` | 无 | MCP OAuth | Android 未调用 |
| * | `/t/{slug}/...` | 多租户 key | 多租户隔离 | Android 客户端无租户路径 |

### 3.6 自托管后端与 NIO 上游的文档映射

| 后端能力 | 文档描述的上游 NIO 接口 | 与 Android 直连的关系 |
|---|---|---|
| 短信登录 | `app.nio.com` 的验证码/登录入口 | Android `NioLoginClient` 直连实现 |
| 车辆状态/资料/图片/Widget | `icar.nio.com` 状态、`app.nio.com switch/cars`、图片 CDN | Android 直连实现（状态、profile、2D/3D，legacy widget） |
| 车控 | `icar.nio.com:4430` mTLS 命令 + PIN | Android 直连实现（PIN 流程、mTLS、轮询） |
| 换电站 | 周边/搜索/实况/下单/扫码 | Android 直连实现 |
| 路线 | 开关/规划/发送/确认 | Android 直连实现 |
| 官方行程 | `icar.nio.com journey_merge` | Android 直连实现 |
| 卡券/签到 | 网关 coupon、`app.nio.com` checkin | Android 直连实现 |
| 能量统计/充电/换电历史/活跃订单 | 后端本地数据库/analytics；活跃订单还查 NIO 服务订单 | Android 直连多用本地采样；活跃换电订单读状态 `power_swap_order` |
| 资产 | 无对应 | Android-only 直连 `/n/c/lifestyle/my-assets-rights` |

补充：文档明确 Rust 后端“登录 token 保存在后端”，iOS 只持有后端 API Key；Android REMOTE 模式同样不把 NIO Token 放进 App。文档所列 `openapi.json` 当前仓库中未找到。

---

## 4. 第三方地图、POI、人机验证

| 用途 / 客户端 | 方法 | 主机 / 完整路径 | 鉴权 | 主要请求参数 | 主要响应 | 对应页面 / 用户操作 |
|---|---|---|---|---|---|---|
| Nominatim POI 搜索 `NominatimPoiSearchProvider.search` | GET | `https://nominatim.openstreetmap.org/search` | `ANON`；固定 `User-Agent`、`Accept: application/json` | Query：`format=jsonv2, q, limit=8（默认）, countrycodes=cn, accept-language=zh-CN` | JSON 数组：`place_id, name, display_name, lat, lon`（字符串）；客户端转 WGS-84 → GCJ-02，生成 `PoiSearchResult{id="nom-...",name,address,position}` | 路线编排页搜索目的地/途经点；只查 POI，不发送账号/车辆 Token |
| 高德栅格瓦片（foss flavor `PlatformMapProvider` 的 MapLibre 样式） | GET | `https://webrd01.is.autonavi.com/appmaptile` 等 01–04 主机，`/appmaptile` | `ANON` | Query：`lang=zh_cn, size=1, scale=2, style=8, x={x}, y={y}, z={z}`；zoom 3–18 | 栅格瓦片图片（MapLibre raster source，标注“高德地图”） | 所有地图组件：车辆轨迹、附近站、站点/行程/导航地图的底图渲染；随地图平移/缩放触发 |
| 高德 Web 兜底 `ExternalNavigation` | GET | `https://uri.amap.com/marker` | `ANON` | Query：`position=lon,lat, name, coordinate=gaode, callnative=1` | 高德网页/唤起 | 站点/附近站/行程目的地“导航”且本机未安装地图 App 时的最后兜底 |
| 高德 App 深链 | Intent | `androidamap://navi` 或 `androidamap://viewMap` | 系统 Intent | `sourceApplication=NioAssist, poiname, lat, lon, dev=0, style=2`（导航） | 打开高德 App | “导航”/“查看地图”按钮；目标坐标按坐标系统转换 |
| 百度地图 App 深链 | Intent | `baidumap://map/direction` 或 `baidumap://map/marker` | 系统 Intent | `destination=latlng:lat,lon` + `name:...`、`coord_type=gcj02`、`mode=driving`、`src=NioAssist` 或 `location/title` | 打开百度地图 | 外部导航候选 |
| 腾讯地图 App 深链 | Intent | `qqmap://map/routeplan` 或 `qqmap://map/marker` | 系统 Intent | `type=drive, to, tocoord, referer=NioAssist` / `marker=coord:...;title:...` | 打开腾讯地图 | 外部导航候选 |
| 系统地图 | Intent | `geo:lat,lon?q=lat,lon(label)` | 系统 Intent | WGS-84 坐标 | 打开系统地图 | 外部导航候选 |
| 网易易盾人机验证 H5 | WebView GET | `https://cstaticdun.126.net/api/v2/mobile.v2.13.5.html` | 页面自身；WebView 内 JS 桥 `onValidate` 返回票据 | Query：`captchaId, os=android, osVer, sdkVer=3.4.1, lang=zh-CN, popupStyles..., apiServer=c.dun.163.com, staticServer=cstaticdun.126.net` | 页面通过 JS 接口返回 validate 票据；后续验证请求由 H5 发往 `c.dun.163.com` | 登录页获取验证码/登录收到 `require_captcha` 时弹出；不在原生 OkHttp 层暴露具体验证接口 |

补充：

- `amap` flavor 的 `PlatformMapProvider` 只是 Canvas 自绘轨迹/标记，`BuildConfig.AMAP_API_KEY` 仅用于 `isCommercialKeyConfigured`，没有高德 SDK 初始化或网络 API 调用；构建也未内置商业 Key。
- Nominatim 仅用于路线页 POI 搜索，未发现 Nominatim 反向地理编码、路线规划或其他第三方地图 HTTP API（如 Mapbox/OSRM）调用。
- 外部导航发送目的地名称与坐标给第三方地图 App；高德 Web 兜底会将目的地名称/坐标放入 URL。

---

## 5. 旧版手动 cURL 换电站（当前 UI 已移除）

> 当前 Android UI 已移除手动 cURL 加站入口；以下内容保留用于旧数据和代码兼容说明。

实现：`CurlCommandParser`、`NioSwapRequestSigner`、`ManualStationClient`、`AppRepository.saveManualStation/fetchManualStation`、`feature/station/ManualStationScreens.kt`。

| 步骤 | 方法 | 主机 / 路径 | 鉴权 | 请求 / 响应 | 说明 / 页面 |
|---|---|---|---|---|---|
| 解析并保存 | — | 用户粘贴的 URL | 无（本地操作） | `CurlCommandParser.parse`：要求命令以 `curl ` 开头，提取第一个 `https?://` URL，要求 HTTPS；用 `-H/--header` 提取 Header；只保存 URL 与 Header（不是 curl body/method）；保存到 Room | 旧版站点菜单 → “添加 cURL”（当前已移除） |
| 重放/刷新 | GET | 目标 URL；仅当 host=`app.nio.com` 且 path 以 `/nio/app/bff/map/resources/v1/swap/` 开头时自动重签；典型路径 `/nio/app/bff/map/resources/v1/swap/{station_id}` | `USER`：使用 cURL 里的 `Authorization`（要求 Bearer）；自动重签需要它；非 NIO host 不做自动签名 | 查询参数排序后 MD5 重算，追加新的 `timestamp` 和 `sign`；Header 原样发送（`Accept: application/json`）；响应 `data` 为对象或 AES-CBC 密文字符串，解析为站点快照 | `ManualStationClient.fetch` / `NioSwapRequestSigner.signedUrl`；站点页当前站刷新；已保存站点选择/重命名/删除 |
| 存储、选择 | — | 本地 Room | 无 | `url`、`headers`（用 AndroidKeystore AES-GCM 加密；加密失败时存在明文回退）、名称、站点 ID、选中标记 | `ManualStationScreens` 的已保存站点列表 |

补充：

- 手动 cURL 是只读 GET；没有用 cURL 发起写操作的能力。
- 如果粘贴的是任意其他 HTTPS 主机，签名器会原样返回 URL，客户端仍会用原 Header GET；这使该入口具备“任意 HTTPS GET + 用户 Header”的能力面。
- Header 可能包含 NIO Bearer Token；当前实现会对不能解密的旧数据回退明文，且调试/备份路径需要谨慎处理。
- 站点 ID 从 URL 校验：仅接受 `PS-NIO-` 前缀的 station ID（长度限制）；用于解析站点坐标/展示。

---

## 6. 凭据、隐私与安全边界

- 仓库不包含真实 Token、AppSecret、`client.p12`/私钥、E2EE 身份材料、车辆/设备标识、API Key、用户数据、签名 keystore 或构建出的 APK。
- `NIO_APP_SECRET`、`NIO_CLIENT_CERT_PASSWORD`、`NIO_E2EE_IDENTITY_ID`、`NIO_E2EE_IDENTITY_DIGEST`、`NIO_E2EE_IDENTITY_KEY` 通过环境变量或已忽略的 `local.properties` 注入 `BuildConfig`。示例见 `android/local.properties.example`。
- 自备 mTLS 证书放在 `app/src/main/assets/client.p12`，该路径被 `.gitignore` 忽略。不要在 Issue、截图、APK 或 Release 附件中分发证书。
- 直连 mTLS 兼容代码可能关闭主机名/证书校验。优先使用自托管服务，并且只对完全信任的服务开启不校验证书。
- 官方 Unity 播放器/导出工程和 NIO 模型资源不随仓库分发。公开构建使用无 Unity 的 2D 回退；私有的 Unity 模块由使用者自行放入 `unity-model/Builds/AndroidLibrary/unityLibrary/`。
- 车辆控制、换电下单、路线发送、签到等写操作需要用户明确确认；控制请求不自动重试。
- 部分反编译协议标识/盐由上游 iOS/Rust 项目继承，并非账号凭据；仍应避免在日志、截图或 Issue 中扩散。不要向仓库新增个人凭据、证书、令牌或私有 API Key。
- 异常处理应只展示用户可理解的摘要；不要把上游原始响应体、`debug_msg` 或 HTTP 调试文本当作 UI 提示。

## 7. 实现注记

- 直连登录使用 `10001` 的加密/明文短信 provider；`switch/cars` 可能尝试多个 app identity 以查找车辆。
- 当前直连状态请求使用 13 个 field；遗留 Java 层使用更广的历史字段列表。
- `UNLOCK_START` 当前映射到 `unlock_all_doors` 直连路径，使用前请复核语义。
- 直连活跃订单请求固定使用 `10001` 控制身份。
- 直连路线确认使用本地生成的短时一次性确认 token，再发送最终请求。
- 推送注册仅获取 `client_id`；Android 端没有实现 MQTT 接收或后台订阅。
- 当前公开 2D 状态资源覆盖官方 2D 包中可用的门/窗/尾门状态；胎压和胎温来自实时车辆状态。
- 自托管服务模式使用 BK/BK+C 鉴权；车控/下单/路线写入由单飞状态和无重试客户端保护。
- 公开构建不包含 Unity 官方导出；未提供私有 Unity 模块时使用 `unity-stub`，车辆页自动回退 2D。

## 8. 源码索引

- 网络层：`app/src/main/java/.../core/network/`
- 本地凭据：`app/src/main/java/.../core/security/`
- 旧 Java 实况/车控层：`app/src/main/java/.../feature/vehicle/remote/`
- 页面/ViewModel：`app/src/main/java/.../feature/`
- Unity 桥接/3D 状态：`app/src/main/java/.../core/unity/`
- 小部件：`app/src/main/java/.../core/widgets/`
- 地图/外部导航：`app/src/main/java/.../core/map/`

> 本文档是静态端点清单，不表示已对任何真实账号执行或验证写操作。实际可用性受车辆/账号权限、服务部署和风控限制。
