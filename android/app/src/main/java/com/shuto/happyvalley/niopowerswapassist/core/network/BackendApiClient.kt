package com.shuto.happyvalley.niopowerswapassist.core.network

import com.shuto.happyvalley.niopowerswapassist.core.security.BackendConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

class BackendApiException(
    val statusCode: Int,
    val errorCode: String,
    override val message: String
) : IOException(message)

class BackendApiClient(
    private val configProvider: suspend () -> BackendConfig,
    private val readClient: OkHttpClient = defaultReadClient(),
    private val writeClient: OkHttpClient = defaultWriteClient(),
    private val insecureClient: OkHttpClient = insecureClient()
) {
    /** Single-flight write lock so car control, swap orders, route send & check-in never overlap. */
    private val writeMutex = Mutex()

    suspend fun getHealth(): HealthResponse = get("healthz", requiresAuth = false)

    suspend fun getServiceStatus(): ServiceStatus = get("api/v1/status")

    suspend fun triggerPoll(): PollOutcome = postJson("api/v1/poll", null, isWriteGuard = false)

    suspend fun sendSmsChallenge(mobile: String): NioSmsChallenge =
        postJson("api/v1/auth/sms", BackendJson.encodeToString(NioSmsInput(mobile)), isWriteGuard = false)

    suspend fun loginWithCode(challengeId: String, verificationCode: String): NioLoginResult =
        postJson(
            "api/v1/auth/login",
            BackendJson.encodeToString(NioLoginInput(challengeId, verificationCode)),
            isWriteGuard = false
        )

    suspend fun getVehicleProfile(): VehicleProfile = get("api/v1/vehicle/profile")

    suspend fun getVehicleStatus(): UpstreamVehicleStatusResponse = get("api/v1/vehicle/status")

    /**
     * ONVO (乐道) vehicles do not expose NIO widget-info and legitimately return HTTP 404.
     * Silently return null on 404 instead of surfacing an error.
     */
    suspend fun getWidgetInfoOrNull(): UpstreamWidgetInfoResponse? = try {
        get("api/v1/vehicle/widget-info")
    } catch (e: BackendApiException) {
        if (e.statusCode == 404) null else throw e
    }

    suspend fun getVehicleHistory(limit: Int = 200): VehicleSnapshotPage =
        get("api/v1/vehicle/history", mapOf("limit" to limit.toString()))

    suspend fun getVehicleImageBytes(): ByteArray? = withContext(Dispatchers.IO) {
        val config = requireConfigured(requireControl = false)
        val url = buildUrl(config.baseUrl, "api/v1/vehicle/image", emptyMap())
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${config.apiKey}")
            .get()
            .build()
        clientFor(config, write = false).newCall(request).execute().use { response ->
            if (response.code == 404) return@withContext null
            if (!response.isSuccessful) {
                throw parseHttpError(response.code, response.body?.string().orEmpty())
            }
            response.body?.bytes()
        }
    }

    suspend fun getActiveOrders(): ActiveServiceOrderPage = get("api/v1/orders/active")

    suspend fun getNearestStationLive(): StationLiveResponse = get("api/v1/stations/nearest")

    suspend fun getStations(limit: Int = 100, offset: Int = 0, query: String? = null): SwapStationPage {
        val params = buildMap {
            put("limit", limit.toString())
            put("offset", offset.toString())
            if (!query.isNullOrBlank()) put("q", query.trim())
        }
        return get("api/v1/stations", params)
    }

    suspend fun searchStations(name: String): SwapStationSearchResult =
        get("api/v1/stations/search", mapOf("name" to name.trim()))

    suspend fun getNearbyStations(latitude: Double, longitude: Double): NearbyStationResult =
        postJson(
            "api/v1/stations/nearby",
            BackendJson.encodeToString(NearbyStationsRequest(latitude, longitude)),
            isWriteGuard = false
        )

    suspend fun getStationDetail(stationId: String): SwapStation =
        get("api/v1/stations/${encodeSegment(stationId)}")

    suspend fun getStationLive(stationId: String): StationLiveResponse =
        get("api/v1/stations/${encodeSegment(stationId)}/live")

    suspend fun getStraightLineEnergy(
        stationId: String,
        input: StraightLineEnergyRequest
    ): StraightLineEnergyEstimate = postJson(
        "api/v1/stations/${encodeSegment(stationId)}/straight-line-energy",
        BackendJson.encodeToString(input),
        isWriteGuard = false
    )

    suspend fun getEnergyStats(fromIso: String, toIso: String): EnergyStats =
        get("api/v1/energy/stats", mapOf("from" to fromIso, "to" to toIso))

    suspend fun getSwaps(limit: Int = 100, offset: Int = 0): SwapEventPage =
        get("api/v1/swaps", mapOf("limit" to limit.toString(), "offset" to offset.toString()))

    suspend fun getSwapDetail(id: String): SwapEvent =
        get("api/v1/swaps/${encodeSegment(id)}")

    suspend fun getAvailableCoupons(limit: Int = 50, offset: Int = 0): AvailableCouponsPage =
        get("api/v1/coupons/available", mapOf("limit" to limit.toString(), "offset" to offset.toString()))

    suspend fun getCurrentCharging(): VehicleChargingSamplePage = get("api/v1/vehicle/charging/current")

    suspend fun getChargingSessions(limit: Int = 50): VehicleChargingSessionPage =
        get("api/v1/vehicle/charging/sessions", mapOf("limit" to limit.toString()))

    suspend fun getChargingSessionSamples(sessionId: String): VehicleChargingSamplePage =
        get("api/v1/vehicle/charging/sessions/${encodeSegment(sessionId)}")

    suspend fun getTrips(count: Int = 20, queryTime: Long? = null): VehicleTripPage {
        val params = buildMap {
            put("count", count.toString())
            if (queryTime != null) put("query_time", queryTime.toString())
        }
        return get("api/v1/vehicle/trips", params)
    }

    suspend fun getTripTrack(journeyId: String): VehicleTripTrack =
        get("api/v1/vehicle/trips/${encodeSegment(journeyId)}/track")

    suspend fun getSendRouteSwitch(): SendRouteSwitchOutcome = get("api/v1/vehicle/route/switch")

    suspend fun planRoute(input: PlanRouteInput): PlanRouteOutcome =
        postJson("api/v1/vehicle/route/plan", BackendJson.encodeToString(input), isWriteGuard = false)

    // --- Strictly single-flight, non-retrying guarded writes ---

    suspend fun executeVehicleAction(input: ActionInput): ActionOutcome = withSingleFlightWrite {
        postJson(
            "api/v1/vehicle/action",
            BackendJson.encodeToString(input),
            requiresControlKey = true,
            isWriteGuard = true
        )
    }

    suspend fun createSwapOrder(stationId: String): CreateSwapOrderOutcome = withSingleFlightWrite {
        postJson(
            "api/v1/swap-orders",
            BackendJson.encodeToString(CreateSwapOrderInput(stationId = stationId)),
            requiresControlKey = true,
            isWriteGuard = true
        )
    }

    suspend fun checkInOnce(): CheckInOutcome = withSingleFlightWrite {
        postJson("api/v1/check-in", null, requiresControlKey = false, isWriteGuard = true)
    }

    suspend fun sendRouteToVehicle(input: SendRouteInput): SendRouteOutcome = withSingleFlightWrite {
        postJson("api/v1/vehicle/route/send", BackendJson.encodeToString(input), isWriteGuard = true)
    }

    suspend fun confirmSendRoute(token: String, btnAction: Int): SendRouteOutcome = withSingleFlightWrite {
        postJson(
            "api/v1/vehicle/route/send/confirm",
            BackendJson.encodeToString(ConfirmSendRouteInput(confirmationToken = token, btnAction = btnAction)),
            isWriteGuard = true
        )
    }

    private suspend fun <T> withSingleFlightWrite(block: suspend () -> T): T {
        if (!writeMutex.tryLock()) {
            throw BackendApiException(409, "write_in_progress", "上一条指令正在发送，请勿重复操作")
        }
        return try {
            block()
        } finally {
            writeMutex.unlock()
        }
    }

    private suspend inline fun <reified T> get(
        path: String,
        query: Map<String, String> = emptyMap(),
        requiresAuth: Boolean = true
    ): T = withContext(Dispatchers.IO) {
        val config = if (requiresAuth) {
            requireConfigured(requireControl = false)
        } else {
            requireBaseUrlConfig()
        }
        val url = buildUrl(config.baseUrl, path, query)
        val builder = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .get()
        if (requiresAuth) {
            builder.header("Authorization", "Bearer ${config.apiKey}")
        }
        clientFor(config, write = false).newCall(builder.build()).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw parseHttpError(response.code, raw)
            BackendJson.decodeFromString<T>(raw)
        }
    }

    private suspend inline fun <reified T> postJson(
        path: String,
        jsonBody: String?,
        requiresControlKey: Boolean = false,
        isWriteGuard: Boolean
    ): T = withContext(Dispatchers.IO) {
        val config = requireConfigured(requireControl = requiresControlKey)
        val url = buildUrl(config.baseUrl, path, emptyMap())
        val body: RequestBody = (jsonBody ?: "")
            .toRequestBody(if (jsonBody != null) JSON_MEDIA_TYPE else null)
        val builder = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer ${config.apiKey}")
            .header("Accept", "application/json")
            .post(body)
        if (requiresControlKey) {
            builder.header("X-Vehicle-Control-Key", config.controlKey)
        }
        clientFor(config, write = isWriteGuard).newCall(builder.build()).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw parseHttpError(response.code, raw)
            BackendJson.decodeFromString<T>(raw)
        }
    }

    private fun clientFor(config: BackendConfig, write: Boolean): OkHttpClient =
        if (config.allowInsecureTls && config.baseUrl.startsWith("https", ignoreCase = true)) {
            insecureClient
        } else if (write) writeClient else readClient

    private suspend fun requireBaseUrlConfig(): BackendConfig {
        val config = configProvider()
        BackendConfig.validateBaseUrl(config.baseUrl).getOrElse {
            throw BackendApiException(0, "invalid_base_url", it.message ?: "请先配置后端地址")
        }
        return config
    }

    private suspend fun requireConfigured(requireControl: Boolean): BackendConfig {
        val config = configProvider()
        if (!config.isConfigured) {
            throw BackendApiException(0, "not_configured", "请先配置后端地址和 API Key")
        }
        if (requireControl && !config.isControlConfigured) {
            throw BackendApiException(0, "control_key_missing", "请先在设置中配置车控 Key")
        }
        return config
    }

    private fun buildUrl(baseUrl: String, path: String, query: Map<String, String>): String {
        val cleanBase = baseUrl.trim().trimEnd('/')
        val cleanPath = path.trimStart('/')
        val parsed = "$cleanBase/$cleanPath".toHttpUrlOrNull()
            ?: throw BackendApiException(0, "invalid_url", "请求地址无效")
        if (query.isEmpty()) return parsed.toString()
        val builder = parsed.newBuilder()
        query.forEach { (k, v) -> builder.addQueryParameter(k, v) }
        return builder.build().toString()
    }

    private fun encodeSegment(segment: String): String =
        java.net.URLEncoder.encode(segment, Charsets.UTF_8.name()).replace("+", "%20")

    private fun parseHttpError(statusCode: Int, rawBody: String): BackendApiException {
        val decoded = runCatching { BackendJson.decodeFromString<ApiErrorResponse>(rawBody) }.getOrNull()
        val code = decoded?.error?.ifBlank { null } ?: "http_$statusCode"
        val serverMsg = decoded?.message?.ifBlank { null }
        val friendly = mapFriendlyError(statusCode, code, serverMsg)
        return BackendApiException(statusCode, code, friendly)
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun defaultReadClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

        fun insecureClient(): OkHttpClient {
            val trustAll = object : javax.net.ssl.X509TrustManager {
                override fun checkClientTrusted(chain: Array<java.security.cert.X509Certificate>, authType: String) = Unit
                override fun checkServerTrusted(chain: Array<java.security.cert.X509Certificate>, authType: String) = Unit
                override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = emptyArray()
            }
            val context = javax.net.ssl.SSLContext.getInstance("TLS").apply {
                init(null, arrayOf(trustAll), java.security.SecureRandom())
            }
            return OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .readTimeout(90, TimeUnit.SECONDS)
                .retryOnConnectionFailure(false)
                .sslSocketFactory(context.socketFactory, trustAll)
                .hostnameVerifier { _, _ -> true }
                .build()
        }

        fun defaultWriteClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()

        fun mapFriendlyError(statusCode: Int, errorCode: String, serverMessage: String?): String =
            when (errorCode) {
                "vehicle_control_disabled" -> "后端未启用车控功能或未配置允许的 PIN"
                "vehicle_not_configured" -> "后端尚未关联车辆，请先完成账号登录与轮询"
                "vehicle_pin_unavailable" -> "未配置车控 PIN，无法发送远程指令"
                "vehicle_state_unsafe" -> serverMessage ?: "当前车辆状态不允许执行该操作"
                "check_in_already_attempted" -> "今日已尝试签到，已阻止重复请求"
                "confirmation_expired" -> "确认已过期，请重新规划并发送路线"
                "nio_login_rejected" -> serverMessage ?: "验证码登录被上游拒绝，请检查验证码后重试"
                "station_not_configured" -> "未指定或未配置换电站"
                "trip_track_not_found" -> "该行程暂无轨迹采样数据"
                "invalid_api_key", "unauthorized" -> "API Key 无效或已过期，请在设置中重新填写"
                else -> when (statusCode) {
                    401 -> "认证失败（HTTP 401），请检查 API Key"
                    403 -> "没有访问权限（HTTP 403），请检查车控 Key 或后端授权"
                    404 -> serverMessage ?: "接口不存在（HTTP 404）"
                    429 -> "请求过于频繁（HTTP 429），请稍后重试"
                    in 500..599 -> serverMessage ?: "后端服务异常（HTTP $statusCode）"
                    else -> serverMessage ?: "请求失败（HTTP $statusCode）"
                }
            }
    }
}
