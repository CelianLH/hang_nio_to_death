# 换电助手 Android 客户端（NIO / 乐道 ONVO）

面向主干 Rust 后端的原生 Kotlin + Jetpack Compose 客户端，支持 **NIO 蔚来** 与 **ONVO 乐道**（含 `60 / 85 kWh` 电池与 `widget-info 404` 静默兼容），并在单个 APK 内支持一键秒切双视觉风格。

## 核心特性

1. **单 APK 双风格秒切（无重启 / 共享全部数据内核）**
   - **经典质感（Classic）**：忠实还原原作者 iOS `Theme.swift` 配色体系、1dp 极细描边卡片、长按顺时针环形确认 (`HoldToExecuteBox`) 与高信息密度布局。
   - **Material You**：支持 Android 12+ 动态壁纸取色、Tonal 容器层次、大圆角与分段按钮，顶栏右上角徽章一键切换。
2. **车辆实时遥测 & 11 项远程车控**
   - SSE `/api/v1/events` 增量实时流（含 `Last-Event-ID` 断点续接、指数退避重连与前后台感知暂停/恢复）。
   - Room + 磁盘首屏秒开缓存（车辆官方图片按 SHA-256 缓存）。
   - 全功能车控面板：锁车 / 解锁 / 启动、空调调温（16–30°C）与内外循环、守卫模式（可选展开后视镜）、寻车；全部写操作严格通过无重试客户端与单飞互斥锁发出。
3. **换电站与 60/85/75/100/102/150 kWh 兼容**
   - 支持最近换电站、站名全国搜索、车辆周边探索、分时电价表、直达能耗估算以及确认防误触的一键换电下单。
4. **30 天洞察 · Canvas 充电曲线 · 行程轨迹 · 路线发车机**
   - 30 天换电/充电电量与费用统计、卡券查询、每日一次防重放签到。
   - 120Hz Compose Canvas 交互充电曲线（功率 kW / 电压 V / 电流 A / SOC 拖动查看点位）。
   - 行程地图轨迹与速度分布、OSM Nominatim 地点搜索、常用路线收藏、路线规划与车机确认弹窗。
5. **Android 13–16 原生系统集成**
   - **Glance 桌面微件**：支持 1×2 / 2×2 / 4×2 响应式尺寸的爱车电量续航微件与换电站实时库存微件，由 WorkManager 定期/手动刷新。
   - **快捷设置磁贴（Quick Settings Tiles）**：一键锁车、开启空调、寻车（点击弹出防误触确认弹窗，杜绝口袋误触）。
   - **实时进度通知与 Android 16 实时更新（Live Updates）**：充电与换电排队自动展示常驻进度条通知；在 Android 16（API 36）自动启用 `NotificationCompat.ProgressStyle` 分段色条与状态栏置顶提升，结束后自动清除。

## 双地图引擎架构（Flavor）

- **`foss`（默认零 Key 免费构建）**：内置 **MapLibre Android + 高德中文路网栅格瓦片（GCJ-02）**，直接对齐国内车况与换电站 GCJ-02 坐标，支持地图 `+`/`-` 比例尺快捷缩放、双指缩放防页面滚动冲突，以及一键拉起高德/百度/腾讯地图外部导航。
- **`amap`（高德插件槽位）**：保留商业高德 SDK 接入槽位与独立源集，仓库不内置任何商业 API Key。本地如需注入高德 Key，可通过环境变量或 Gradle 属性传入：

```bash
AMAP_API_KEY=your_own_amap_key ./gradlew :app:assembleAmapDebug
```

## 构建与 CI APK 获取

- GitHub Actions 工作流（`.github/workflows/android.yml`）会在每次推送至 `feat/android-client` 或 `main`（涉及 `android/**` 变更）时自动运行单元测试、Android Lint、`amap` 变体编译检查，并构建 **`android-foss-debug-apk`** 与 **`android-foss-release-apk`**（若配置了仓库签名 Secrets 则自动使用持久正式签名，未配置时回落为 Debug 签名以便本地/个人验证）。
- 从仓库的 **Actions → Android → Artifacts** 下载解压后即可直接在安卓手机上安装（同签名构建支持保留配置直接覆盖升级）。

### 本地命令行构建（需 JDK 17 与 Gradle 8.11.1+）

```bash
cd android
gradle :app:testFossDebugUnitTest :app:lintFossDebug :app:assembleFossDebug :app:assembleFossRelease
```
