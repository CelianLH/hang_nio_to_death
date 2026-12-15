# 出发前耗电预测 V2

蔚来规划给出路线，Rust 准备路段、地形和天气，iPhone 结合车辆设置本地计算。预测和发送路线到车机是两个独立动作。该分支提供的是可验证的开发版，不代表线上已开启，也不代表实际续航误差已验证。

## 怎么用

1. 规划路线，选择一条方案，再打开耗电预测。设置出发时间、车辆、轮胎、载重和外挂等。
2. 驾驶风格可以选平顺、日常、偏激进，留在手机本地。只有拿到停车-再起步信息时，才调整起步和再生回收的净损耗；缺数据不虚构急加速次数。
3. 地形和沿途天气各自默认关闭，可以独立打开或撤回。也可手填气温。遇到旧后端、计划过期、第三方超时或数据不足，手机仍能用路线摘要估算，并说明缺了哪些输入。
4. 切换路线、出发时间、车辆或设置，旧结果不会覆盖新结果。估算只用驾驶时长；补能停留不当成驾驶，补能后的分段到达时间仍为近似。

## 后端与数据边界

- **路线**：正常规划的响应可带顶层 `forecast_plan_token`。`POST /api/v1/vehicle/route/forecast-inputs` 只接受普通后端 API 密钥，以及 `request_id`、`plan_token`、`route_id`、含时区的 `departure_at`、`fetch_weather`（须显式提供）和 `fetch_terrain`（省略时为 false）。每个租户最多保留 12 份计划、估算 1 MiB，10 分钟失效。只保留少量采样点，不持久化或向手机返回原始路线点。
- **路段**：检查相邻点串和路线总长度；最多返回 256 段的长度、是否高速、时间和可用数据。当前逐段时间按里程分摊，明确标为 `allocated`，不是实测车速。限速、红绿灯、迎风没有可靠输入，保持缺失。路线、地形和天气的来源与缺失项分开返回。
- **地形**：查询 [Copernicus GLO-30 公开 COG](https://registry.opendata.aws/copernicus-dem/) 时用 HTTP Range 只取所需图块，不保存原始瓦片、不写磁盘；进程最多并行读取或解码两块。单次最多读取 8 张瓦片中的 24 个图块、累计传输不超过 32 MiB；这是传输上限，不是常驻内存。只缓存完整读取后计算出的紧凑坡度剖面（30 分钟过期，进程上限 8 MiB 和 1024 条），按租户、采样点、坐标基准和 DEM 版本隔离。改出发时间可以复用地形；撤回地形授权不会返回缓存剖面。缺值不补成海拔零；DEM 是地表而不是路面，桥隧或复杂路段不保证准确。
- **天气**：Rust 向 [Open-Meteo](https://open-meteo.com/en/docs) 查询最多 3 个取整到 0.1° 的沿线样点，不发账号、精确坐标或路线 ID。采用供应商实际返回的整点预报时间；缺数据不冒充预报。天气失败与地形失败相互独立。
- **模型**：手机使用 Swift 物理模型计算滚阻、风阻、可信坡度、受限回收和空调；短途考虑暖机影响。当前不是用行后 Core ML 模型冒充行前模型；也没有声称此次修改测到了 ET5T 实车误差。

## 部署和验证

- V2 需要 `NIO_DEPARTURE_ENERGY_ENABLED=1` 和 `NIO_DEPARTURE_FORECAST_INPUTS_ENABLED=1`。还要分别启用 `NIO_DEPARTURE_TERRAIN_ENABLED`、`NIO_DEPARTURE_WEATHER_ENABLED` 才提供对应数据；不改变手机侧的默认关闭和各自授权。
- `NIO_DEPARTURE_NIO_CRS` 默认不信任上游坐标系，不对外查地形或天气。只有确认来源后才用 `wgs84` 或 `gcj02_cn`。GCJ‑02 转换是中国大陆场景的近似处理，不能从数值自动判断坐标系。
- 独立北京公开路线样本：三条候选的分段距离相加均与上游摘要相符，纯驾驶时间字段用秒。对照 [Overture 道路数据](https://docs.overturemaps.org/guides/transportation/)，样本路线点到道路的中位距离约从 26 m 降到 2.3 m，但不代表每条路线或各地区都如此。
- 独立公开 DEM 探针两点与 Rasterio 读取一致；三块验证的调试进程峰值约 21 MiB，未写原始瓦片。云代理在正式时限下超时后会返回缺失值；上线前应在部署环境复测出口、正式时限和代表性的短途/长途。对外提供 DEM 派生结果前，核对并展示 [Copernicus 数据许可要求的署名](https://dataspace.copernicus.eu/explore-data/data-collections/copernicus-contributing-missions/collections-description/COP-DEM#licensing-and-citation-guidelines)。
- Rust 离线测试覆盖授权、过期、跨租户、地形边界、天气时次和缺失回退；在线 DEM 冒烟默认不运行。iOS 工程和 XCTest 目标已通过 Xcode 编译；独立 Swift 测试核对了生产代码的 JSON 字段、坡度、授权撤回和串路线保护。此次未在实机运行完整新链路、未更换线上服务。
