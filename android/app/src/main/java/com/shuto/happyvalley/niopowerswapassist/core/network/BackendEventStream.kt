package com.shuto.happyvalley.niopowerswapassist.core.network

import com.shuto.happyvalley.niopowerswapassist.core.security.BackendConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.min
import kotlin.math.pow

enum class BackendEventStreamStatus(val title: String) {
    IDLE("尚未启动"),
    CONNECTING("正在连接"),
    CONNECTED("实时已连接"),
    RECONNECTING("等待重连"),
    AUTHENTICATION_FAILED("认证失败"),
    PAUSED_BACKGROUND("后台已暂停"),
    STOPPED("已停止")
}

data class BackendServerEvent(
    val id: String?,
    val name: String,
    val data: String,
    val retryMilliseconds: Int?
)

/**
 * Pure Kotlin RFC-compliant SSE parser directly matching ServerSentEventParser in BackendEventStream.swift.
 */
class ServerSentEventParser {
    private var eventId: String? = null
    private var eventName: String? = null
    private val dataLines = mutableListOf<String>()
    private var retryMilliseconds: Int? = null
    private var hasField = false

    fun consume(line: String): BackendServerEvent? {
        if (line.isEmpty()) {
            if (!hasField) return null
            val event = BackendServerEvent(
                id = eventId,
                name = eventName ?: "message",
                data = dataLines.joinToString("\n"),
                retryMilliseconds = retryMilliseconds
            )
            reset()
            return event
        }

        if (line.startsWith(":")) return null
        val colonIndex = line.indexOf(':')
        val field: String
        var value: String
        if (colonIndex >= 0) {
            field = line.substring(0, colonIndex)
            value = line.substring(colonIndex + 1)
            if (value.startsWith(" ")) value = value.drop(1)
        } else {
            field = line
            value = ""
        }

        when (field) {
            "event" -> {
                eventName = value
                hasField = true
            }
            "data" -> {
                dataLines.add(value)
                hasField = true
            }
            "id" -> {
                if (!value.contains('\u0000')) {
                    eventId = value
                    hasField = true
                }
            }
            "retry" -> {
                value.toIntOrNull()?.takeIf { it >= 0 }?.let {
                    retryMilliseconds = it
                    hasField = true
                }
            }
        }
        return null
    }

    private fun reset() {
        eventId = null
        eventName = null
        dataLines.clear()
        retryMilliseconds = null
        hasField = false
    }
}

object BackendEventReconnectPolicy {
    const val MAX_DELAY_MS: Long = 30_000L

    fun delayMillis(
        attempt: Int,
        serverRetryMilliseconds: Int?,
        jitter: Double
    ): Long {
        val suggestedSec = serverRetryMilliseconds?.let { it / 1_000.0 } ?: 0.0
        val expSec = min(30.0, 2.0.pow(attempt.coerceAtLeast(0).coerceAtMost(10)))
        val baseSec = min(30.0, maxOf(1.0, suggestedSec, expSec))
        val clampedJitter = jitter.coerceIn(0.8, 1.2)
        val finalSec = min(30.0, baseSec * clampedJitter)
        return (finalSec * 1_000.0).toLong().coerceIn(800L, MAX_DELAY_MS)
    }
}

sealed class BackendEventStreamException(message: String) : IOException(message) {
    class Unauthorized(val statusCode: Int) : BackendEventStreamException("实时连接认证失败（HTTP $statusCode），请检查 API Key")
    class HttpError(val statusCode: Int) : BackendEventStreamException("实时连接失败（HTTP $statusCode）")
    class InvalidContentType : BackendEventStreamException("实时连接未返回 text/event-stream")
    class Ended : BackendEventStreamException("实时连接已断开")
}

class BackendEventStreamClient(
    private val client: OkHttpClient = defaultStreamClient()
) {
    fun buildRequest(config: BackendConfig, lastEventId: String?): Request {
        val base = BackendConfig.validateBaseUrl(config.baseUrl).getOrElse {
            throw IOException(it.message ?: "后端地址无效")
        }
        val apiKey = BackendConfig.validateSecretKey(config.apiKey, "API Key", allowEmpty = false).getOrElse {
            throw IOException(it.message ?: "API Key 格式无效")
        }
        val builder = Request.Builder()
            .url("$base/api/v1/events")
            .header("Authorization", "Bearer $apiKey")
            .header("Accept", "text/event-stream")
            .header("Cache-Control", "no-cache")
            .get()
        if (!lastEventId.isNullOrBlank()) {
            builder.header("Last-Event-ID", BackendConfig.sanitizeSecretInput(lastEventId))
        }
        return builder.build()
    }

    fun streamEvents(config: BackendConfig, lastEventId: String?): Flow<BackendServerEvent> = flow {
        val request = buildRequest(config, lastEventId)
        val call = (if (config.allowInsecureTls) insecureClient else client).newCall(request)
        val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion {
            call.cancel()
        }
        try {
            call.execute().use { response ->
                if (response.code == 401 || response.code == 403) {
                    throw BackendEventStreamException.Unauthorized(response.code)
                }
                if (!response.isSuccessful) {
                    throw BackendEventStreamException.HttpError(response.code)
                }
                val contentType = response.header("Content-Type").orEmpty().lowercase()
                if (!contentType.contains("text/event-stream")) {
                    throw BackendEventStreamException.InvalidContentType()
                }
                val body = response.body ?: throw BackendEventStreamException.Ended()
                val source = body.source()
                val parser = ServerSentEventParser()
                while (currentCoroutineContext().isActive) {
                    val line = source.readUtf8Line() ?: break
                    val parsed = parser.consume(line)
                    if (parsed != null) {
                        emit(parsed)
                    }
                }
                if (currentCoroutineContext().isActive) {
                    throw BackendEventStreamException.Ended()
                }
            }
        } finally {
            cancelHandle?.dispose()
            call.cancel()
        }
    }.flowOn(Dispatchers.IO)

    companion object {
        private val insecureClient: OkHttpClient by lazy {
            val trustAll = object : javax.net.ssl.X509TrustManager {
                override fun checkClientTrusted(chain: Array<java.security.cert.X509Certificate>, authType: String) = Unit
                override fun checkServerTrusted(chain: Array<java.security.cert.X509Certificate>, authType: String) = Unit
                override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = emptyArray()
            }
            val context = javax.net.ssl.SSLContext.getInstance("TLS").apply {
                init(null, arrayOf(trustAll), java.security.SecureRandom())
            }
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(90, TimeUnit.SECONDS)
                .retryOnConnectionFailure(false)
                .sslSocketFactory(context.socketFactory, trustAll)
                .hostnameVerifier { _, _ -> true }
                .build()
        }

        fun defaultStreamClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }
}
