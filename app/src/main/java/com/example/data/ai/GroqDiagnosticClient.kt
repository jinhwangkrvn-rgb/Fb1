package com.example.data.ai

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

enum class GroqDiagnosticStatus {
    IDLE,
    PINGING,
    SUCCESS,
    MISSING_KEY,
    AUTH_ERROR,
    RATE_LIMITED,
    HTTP_ERROR,
    NETWORK_ERROR
}

data class GroqPingDiagnosticResult(
    val status: GroqDiagnosticStatus = GroqDiagnosticStatus.IDLE,
    val envKeyPresent: Boolean = false,
    val maskedKeyPreview: String = "Chưa kiểm tra",
    val keySourceLabel: String = "Environment (BuildConfig.GROQ_API_KEY)",
    val endpointUrl: String = GroqAgentConfig.GROQ_CHAT_COMPLETIONS_ENDPOINT,
    val modelUsed: String = GroqAgentConfig.GROQ_FAST_TEXT_MODEL,
    val httpCode: Int? = null,
    val latencyMs: Long? = null,
    val responseText: String = "",
    val statusMessage: String = "Nhấn \"Ping Groq API\" để kiểm tra kết nối mạng và GROQ_API_KEY.",
    val checkedAtLabel: String = ""
)

object GroqDiagnosticClient {

    private val defaultHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    fun maskApiKey(sanitizedKey: String): String {
        if (sanitizedKey.isBlank()) return "Trống / Chưa cấu hình"
        return if (sanitizedKey.length <= 8) {
            "••••${sanitizedKey.takeLast(2)} (${sanitizedKey.length} ký tự)"
        } else {
            "${sanitizedKey.take(4)}••••${sanitizedKey.takeLast(4)} (${sanitizedKey.length} ký tự)"
        }
    }

    fun currentTimestampLabel(nowMs: Long = System.currentTimeMillis()): String {
        return SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(nowMs))
    }

    suspend fun pingNvidiaApi(
        rawApiKey: String = GroqAgentConfig.readBuildConfigNvidiaKey(),
        keySourceLabel: String = "Env (BuildConfig.NVIDIA_API_KEY)",
        endpointUrl: String = GroqAgentConfig.NVIDIA_CHAT_COMPLETIONS_ENDPOINT,
        modelName: String = GroqAgentConfig.NVIDIA_FAST_TEXT_MODEL,
        httpClient: OkHttpClient = defaultHttpClient
    ): GroqPingDiagnosticResult = pingGroqApi(
        rawApiKey = rawApiKey,
        keySourceLabel = keySourceLabel,
        endpointUrl = endpointUrl,
        modelName = modelName,
        httpClient = httpClient
    )

    suspend fun pingGroqApi(
        rawApiKey: String = GroqAgentConfig.readBuildConfigGroqKey(),
        keySourceLabel: String = "Env (BuildConfig.GROQ_API_KEY)",
        endpointUrl: String = GroqAgentConfig.GROQ_CHAT_COMPLETIONS_ENDPOINT,
        modelName: String = GroqAgentConfig.GROQ_FAST_TEXT_MODEL,
        httpClient: OkHttpClient = defaultHttpClient
    ): GroqPingDiagnosticResult = withContext(Dispatchers.IO) {
        val isNvidia = GroqAgentConfig.isNvidiaProviderOrEndpoint(keySourceLabel, endpointUrl)
        val isGroq = !isNvidia && GroqAgentConfig.isGroqProviderOrEndpoint(keySourceLabel, endpointUrl)
        val providerLabel = when {
            isNvidia -> "NVIDIA NIM"
            isGroq -> "Groq"
            else -> "AI API"
        }
        val expectedEnvVar = when {
            isNvidia -> "NVIDIA_API_KEY"
            isGroq -> "GROQ_API_KEY"
            else -> "API_KEY"
        }
        val keyPrefixHint = when {
            isNvidia -> "nvapi-..."
            isGroq -> "gsk_..."
            else -> "API token"
        }

        val sanitizedKey = GroqAgentConfig.sanitizeApiKey(rawApiKey)
        val masked = maskApiKey(sanitizedKey)
        val checkedAt = currentTimestampLabel()

        if (sanitizedKey.isBlank()) {
            val trimmedRaw = rawApiKey.trim()
            val enteredVarName = trimmedRaw.equals("GROQ_API_KEY", ignoreCase = true) ||
                trimmedRaw.equals("NVIDIA_API_KEY", ignoreCase = true)
            return@withContext GroqPingDiagnosticResult(
                status = GroqDiagnosticStatus.MISSING_KEY,
                envKeyPresent = false,
                maskedKeyPreview = masked,
                keySourceLabel = keySourceLabel,
                endpointUrl = endpointUrl,
                modelUsed = modelName,
                httpCode = null,
                latencyMs = null,
                responseText = "",
                statusMessage = if (enteredVarName) {
                    "Bạn đã nhập tên biến '$trimmedRaw' thay vì token thực. Vui lòng dán chuỗi khóa API (bắt đầu bằng $keyPrefixHint)."
                } else {
                    "Chưa có $expectedEnvVar trong môi trường (.env / Secrets Panel). Hãy dán khóa API ($keyPrefixHint) ngay bên dưới hoặc vào AI Agent."
                },
                checkedAtLabel = checkedAt
            )
        }

        val startNs = System.nanoTime()
        try {
            val payload = JSONObject().apply {
                put("model", modelName)
                put(
                    "messages",
                    JSONArray().apply {
                        put(JSONObject().put("role", "system").put("content", "Reply with PONG only."))
                        put(JSONObject().put("role", "user").put("content", "ping"))
                    }
                )
                put("max_tokens", 16)
                put("temperature", 0.0)
            }

            val request = Request.Builder()
                .url(endpointUrl)
                .addHeader("Authorization", "Bearer $sanitizedKey")
                .addHeader("Accept", "application/json")
                .addHeader("Content-Type", "application/json")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            httpClient.newCall(request).execute().use { resp ->
                val latency = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs).coerceAtLeast(1L)
                val bodyStr = resp.body?.string().orEmpty()

                if (resp.isSuccessful) {
                    val replyText = extractAssistantReply(bodyStr).ifBlank { "(HTTP ${resp.code} OK)" }
                    val resolvedModel = runCatching {
                        JSONObject(bodyStr).optString("model").ifBlank { modelName }
                    }.getOrDefault(modelName)

                    return@withContext GroqPingDiagnosticResult(
                        status = GroqDiagnosticStatus.SUCCESS,
                        envKeyPresent = true,
                        maskedKeyPreview = masked,
                        keySourceLabel = keySourceLabel,
                        endpointUrl = endpointUrl,
                        modelUsed = resolvedModel,
                        httpCode = resp.code,
                        latencyMs = latency,
                        responseText = replyText,
                        statusMessage = "Kết nối $providerLabel API thành công (HTTP ${resp.code}, ${latency}ms). API Key hợp lệ và mạng thông suốt.",
                        checkedAtLabel = checkedAt
                    )
                }

                val parsedError = extractGroqErrorDetail(bodyStr)
                val status = when (resp.code) {
                    401, 403 -> GroqDiagnosticStatus.AUTH_ERROR
                    429 -> GroqDiagnosticStatus.RATE_LIMITED
                    else -> GroqDiagnosticStatus.HTTP_ERROR
                }
                val friendlyPrefix = when (status) {
                    GroqDiagnosticStatus.AUTH_ERROR -> "API Key bị từ chối (HTTP ${resp.code})"
                    GroqDiagnosticStatus.RATE_LIMITED -> "Vượt giới hạn Rate Limit (HTTP 429)"
                    else -> "Lỗi phản hồi $providerLabel HTTP ${resp.code}"
                }

                return@withContext GroqPingDiagnosticResult(
                    status = status,
                    envKeyPresent = true,
                    maskedKeyPreview = masked,
                    keySourceLabel = keySourceLabel,
                    endpointUrl = endpointUrl,
                    modelUsed = modelName,
                    httpCode = resp.code,
                    latencyMs = latency,
                    responseText = parsedError,
                    statusMessage = if (parsedError.isNotBlank()) {
                        "$friendlyPrefix: $parsedError"
                    } else {
                        "$friendlyPrefix (${resp.message.ifBlank { "Không có nội dung lỗi" }})"
                    },
                    checkedAtLabel = checkedAt
                )
            }
        } catch (e: Exception) {
            val latency = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs).coerceAtLeast(1L)
            val errType = e.javaClass.simpleName.ifBlank { "Exception" }
            val errDetail = e.localizedMessage?.takeIf { it.isNotBlank() } ?: "Không thể kết nối tới máy chủ $providerLabel"
            return@withContext GroqPingDiagnosticResult(
                status = GroqDiagnosticStatus.NETWORK_ERROR,
                envKeyPresent = true,
                maskedKeyPreview = masked,
                keySourceLabel = keySourceLabel,
                endpointUrl = endpointUrl,
                modelUsed = modelName,
                httpCode = null,
                latencyMs = latency,
                responseText = "$errType: $errDetail",
                statusMessage = "Lỗi kết nối mạng tới $providerLabel ($errType): $errDetail",
                checkedAtLabel = checkedAt
            )
        }
    }

    internal fun stripThinkingTags(rawText: String): String {
        return rawText
            .replace(Regex("(?is)<think>.*?</think>"), "")
            .trim()
    }

    internal fun extractAssistantReply(bodyStr: String): String {
        if (bodyStr.isBlank()) return ""
        return runCatching {
            val choices = JSONObject(bodyStr).optJSONArray("choices") ?: return@runCatching ""
            if (choices.length() == 0) return@runCatching ""
            val content = choices.getJSONObject(0)
                .optJSONObject("message")
                ?.optString("content")
                .orEmpty()
                .trim()
            stripThinkingTags(content).ifBlank { content }
        }.getOrDefault("")
    }

    internal fun extractGroqErrorDetail(bodyStr: String): String {
        if (bodyStr.isBlank()) return ""
        return runCatching {
            val root = JSONObject(bodyStr)
            val errObj = root.optJSONObject("error")
            when {
                errObj != null -> {
                    val msg = errObj.optString("message").trim()
                    val code = errObj.optString("code").trim()
                    val type = errObj.optString("type").trim()
                    listOfNotNull(
                        msg.takeIf { it.isNotBlank() },
                        listOf(type, code).filter { it.isNotBlank() }.joinToString("/").takeIf { it.isNotBlank() }?.let { "[$it]" }
                    ).joinToString(" ")
                }
                root.has("message") -> root.optString("message").trim()
                root.has("detail") -> root.optString("detail").trim()
                else -> bodyStr.take(240).trim()
            }
        }.getOrDefault(bodyStr.take(240).trim())
    }
}
