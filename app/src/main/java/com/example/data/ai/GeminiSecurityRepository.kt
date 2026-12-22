package com.example.data.ai

import android.util.Log
import com.example.data.local.AiAgentEntity
import com.example.data.local.ClonedAppEntity
import com.example.data.local.ContainerProfileEntity
import com.example.data.local.VpnServerEntity
import com.example.model.HardwareTelemetry
import com.example.model.InstalledAppInfo
import com.example.model.SocialBlueprintCatalog
import com.example.model.UserAgentPreset
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

private const val TAG = "AiPanelRepository"

data class SmartProfilePlan(
    val suggestedProfileName: String,
    val suggestedAlias: String,
    val recommendedUserAgent: String,
    val recommendedCountryCode: String,
    val blockThirdPartyCookies: Boolean,
    val blockWebRtcLeak: Boolean,
    val autoWipeOnExit: Boolean,
    val rationale: String
)

data class AgentAppClonePlan(
    val appName: String,
    val packageName: String,
    val launchUrl: String,
    val profileName: String,
    val categoryLabel: String,
    val useDesktopMode: Boolean
)

data class AgentTaskPlan(
    val title: String,
    val description: String,
    val taskType: String,
    val targetAppName: String?,
    val targetPackageName: String?,
    val targetLaunchUrl: String?,
    val priority: Int
)

data class AgentSpacePlan(
    val spaceName: String,
    val subtitle: String,
    val preferredCountryCode: String,
    val devicePreset: String,
    val accentColorName: String,
    val blockThirdPartyCookies: Boolean,
    val blockWebRtcLeak: Boolean,
    val dnsShieldEnabled: Boolean,
    val fingerprintShieldEnabled: Boolean,
    val appsToClone: List<AgentAppClonePlan>,
    val tasks: List<AgentTaskPlan>
)

data class AgentDirectivePlan(
    val directiveSummary: String,
    val spaces: List<AgentSpacePlan>
)

data class ThinkingStreamUpdate(
    val thoughtSummary: String,
    val answerText: String,
    val isDone: Boolean = false
)

class GeminiSecurityRepository {

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    private val chatHistory = mutableListOf<Pair<String, String>>()

    private fun resolveEndpointKeyModel(agent: AiAgentEntity?): Triple<String, String, String>? {
        if (agent != null) {
            val endpoint = GroqAgentConfig.resolveEffectiveEndpoint(agent.provider, agent.endpointUrl)
            val key = GroqAgentConfig.resolveAgentApiKey(agent.provider, endpoint, agent.apiKey)
            if (endpoint.isNotBlank() && key.isNotBlank()) {
                val model = GroqAgentConfig.resolveTextModel(endpoint, agent.modelName)
                return Triple(endpoint, key, model)
            }
        }
        val envGroqKey = GroqAgentConfig.readBuildConfigGroqKey()
        if (envGroqKey.isNotBlank()) {
            return Triple(
                GroqAgentConfig.GROQ_CHAT_COMPLETIONS_ENDPOINT,
                envGroqKey,
                GroqAgentConfig.GROQ_DEFAULT_TEXT_MODEL
            )
        }
        val envNvidiaKey = GroqAgentConfig.readBuildConfigNvidiaKey()
        if (envNvidiaKey.isNotBlank()) {
            return Triple(
                GroqAgentConfig.NVIDIA_CHAT_COMPLETIONS_ENDPOINT,
                envNvidiaKey,
                GroqAgentConfig.NVIDIA_DEFAULT_TEXT_MODEL
            )
        }
        return null
    }

    private fun isGeminiFreeAgent(agent: AiAgentEntity?): Boolean {
        if (agent == null) return false
        return GroqAgentConfig.isGeminiFreeProviderOrEndpoint(
            provider = agent.provider.ifBlank { agent.agentName },
            endpointUrl = agent.endpointUrl
        )
    }

    private suspend fun executeChatCompletion(
        agent: AiAgentEntity?,
        systemPrompt: String,
        messages: List<Pair<String, String>>,
        expectJson: Boolean = false,
        temperature: Double = 0.4
    ): Result<String> = withContext(Dispatchers.IO) {
        val resolved3p = if (isGeminiFreeAgent(agent)) null else resolveEndpointKeyModel(agent)
        if (isGeminiFreeAgent(agent) || resolved3p == null) {
            val effectiveSysPrompt = if (expectJson) {
                buildString {
                    if (systemPrompt.isNotBlank()) append(systemPrompt.trim()).append("\n")
                    append("LUÔN trả về DUY NHẤT JSON hợp lệ (không bọc markdown ```json).")
                }
            } else {
                systemPrompt
            }
            val modelHint = agent?.modelName?.takeIf { isGeminiFreeAgent(agent) }.orEmpty()
                .ifBlank { FirebaseGeminiFormAgent.PRIMARY_MODEL }
            return@withContext FirebaseGeminiFormAgent.generateTextReply(
                systemPrompt = effectiveSysPrompt,
                messages = messages,
                modelHint = modelHint
            )
        }

        val (endpoint, apiKey, model) = resolved3p

        try {
            val msgArray = JSONArray().apply {
                put(JSONObject().put("role", "system").put("content", systemPrompt))
                messages.forEach { (role, content) ->
                    put(JSONObject().put("role", role).put("content", content))
                }
            }
            val payload = JSONObject().apply {
                put("model", model)
                put("messages", msgArray)
                put("temperature", temperature)
                if (expectJson && GroqAgentConfig.isGroqProviderOrEndpoint(agent?.provider.orEmpty(), endpoint)) {
                    put("response_format", JSONObject().put("type", "json_object"))
                }
            }

            val req = Request.Builder()
                .url(endpoint)
                .addHeader("Authorization", "Bearer $apiKey")
                .addHeader("Accept", "application/json")
                .addHeader("Content-Type", "application/json")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            httpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val errDetail = GroqDiagnosticClient.extractGroqErrorDetail(body)
                    return@withContext Result.failure(
                        IllegalStateException(
                            "AI API lỗi HTTP ${resp.code}" + if (errDetail.isNotBlank()) ": $errDetail" else ""
                        )
                    )
                }
                val reply = GroqDiagnosticClient.extractAssistantReply(body)
                if (reply.isBlank()) {
                    return@withContext Result.failure(IllegalStateException("AI Agent trả về phản hồi rỗng."))
                }
                Result.success(reply)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "AI Agent request failed", e)
            Result.failure(
                IllegalStateException(
                    "Lỗi kết nối AI Agent (${e.javaClass.simpleName}): ${e.localizedMessage ?: "Kiểm tra mạng hoặc Endpoint"}"
                )
            )
        }
    }

    suspend fun planMultiSpaceAgentDirective(
        directive: String,
        existingSpacesCount: Int,
        installedApps: List<InstalledAppInfo>,
        availableCountries: List<String>,
        activeAgent: AiAgentEntity? = null
    ): AgentDirectivePlan {
        val installedSocialSummary = installedApps
            .filter { it.isSocialApp }
            .take(10)
            .joinToString(", ") { "${it.appName} (${it.packageName})" }
            .ifBlank { "Facebook, Zalo, TikTok, Instagram, Telegram, Messenger, WhatsApp, YouTube" }

        val blueprintHints = SocialBlueprintCatalog.presets
            .take(12)
            .joinToString("; ") { "${it.name}:pkg=${it.packageName},url=${it.launchUrl}" }

        val countriesHint = availableCountries.distinct().take(12).joinToString(", ")
            .ifBlank { "JP, SG, KR, US, DE, NL" }

        val systemPrompt = """
            Bạn là AI Agent Điều phối Tự động hóa của ứng dụng PrismVault trên Samsung Galaxy S24 Ultra.
            Trả về DUY NHẤT một JSON object hợp lệ (không bọc markdown ```json) với cấu trúc:
            {
              "directiveSummary": "Tóm tắt tiếng Việt",
              "spaces": [
                {
                  "spaceName": "Tên không gian",
                  "subtitle": "Mô tả ngắn",
                  "preferredCountryCode": "JP|SG|KR|US|DE|NL|AUTO",
                  "devicePreset": "${UserAgentPreset.latestAndroidFlagships.firstOrNull()?.name ?: "GALAXY_S26_ULTRA"}",
                  "accentColorName": "CYAN|VIOLET|EMERALD|AMBER|PINK|BLUE",
                  "blockThirdPartyCookies": true,
                  "blockWebRtcLeak": true,
                  "dnsShieldEnabled": true,
                  "fingerprintShieldEnabled": true,
                  "appsToClone": [
                    {"appName":"Facebook","packageName":"com.facebook.katana","launchUrl":"https://m.facebook.com","profileName":"Hồ sơ 01","categoryLabel":"Công việc","useDesktopMode":false}
                  ],
                  "tasks": [
                    {"title":"Tên tác vụ","description":"Mô tả","taskType":"BIND_CONNECT_VPN|CONFIGURE_SHIELD|ROTATE_DEVICE|LAUNCH_ISOLATED|CLEAR_CACHE|CUSTOM_NOTE","targetAppName":"Facebook","targetPackageName":"com.facebook.katana","targetLaunchUrl":"https://m.facebook.com","priority":1}
                  ]
                }
              ]
            }
        """.trimIndent()

        val prompt = """
            Chỉ thị của người dùng: "$directive"

            Ngữ cảnh hệ thống hiện tại:
            - Số không gian đã có: $existingSpacesCount
            - Ứng dụng mạng xã hội phát hiện trên máy: $installedSocialSummary
            - Catalog chuẩn: $blueprintHints
            - Quốc gia VPNGate khả dụng: $countriesHint

            Hãy lập kế hoạch tự động hóa chi tiết (1 đến 6 không gian tùy chỉ thị).
        """.trimIndent()

        val rawText = executeChatCompletion(
            agent = activeAgent,
            systemPrompt = systemPrompt,
            messages = listOf("user" to prompt),
            expectJson = true,
            temperature = 0.35
        ).getOrThrow()

        val cleanedRaw = GroqDiagnosticClient.stripThinkingTags(rawText)
        val s = cleanedRaw.indexOf('{')
        val e = cleanedRaw.lastIndexOf('}')
        val jsonSlice = if (s in 0 until e) cleanedRaw.substring(s, e + 1) else cleanedRaw
        return parseAgentDirectivePlanJson(jsonSlice)
    }

    fun streamDeepSecurityAudit(
        app: ClonedAppEntity,
        profile: ContainerProfileEntity,
        telemetry: HardwareTelemetry?,
        activeAgent: AiAgentEntity? = null
    ): Flow<ThinkingStreamUpdate> = flow {
        val sys = """
            Bạn là Chuyên gia Kiến trúc Container & Phân vùng Đa hồ sơ trên Samsung Galaxy S24 Ultra.
            Phân tích rủi ro rò rỉ định danh (WebRTC, cross-site cookies, User-Agent fingerprint) và nút VPNGate.
            Trả lời bằng tiếng Việt súc tích: Điểm rủi ro /100, Điểm mạnh, Lỗ hổng tiềm ẩn, và Khuyến nghị tối ưu.
        """.trimIndent()

        val prompt = buildString {
            appendLine("Kiểm toán phân vùng container cho hồ sơ sau:")
            appendLine("- Ứng dụng: ${app.displayName} (${app.packageName}, URL: ${app.launchUrl})")
            appendLine("- Hồ sơ: ${profile.profileName} (${profile.aliasHandle})")
            appendLine("- User-Agent: ${profile.userAgentPreset}")
            appendLine("- Chặn cookie 3P: ${profile.blockThirdPartyCookies}, Chặn WebRTC: ${profile.blockWebRtcLeak}, DNS Shield: ${profile.dnsShieldEnabled}")
            if (profile.boundVpnIp != null) {
                appendLine("- Nút VPNGate: ${profile.boundVpnCountry} (${profile.boundVpnCountryShort}) - ${profile.boundVpnIp}:${profile.boundVpnPort}")
            } else {
                appendLine("- Nút VPNGate: CHƯA GÁN")
            }
            if (telemetry != null) {
                appendLine("- Thiết bị: ${telemetry.manufacturer} ${telemetry.deviceModel}, ${telemetry.osVersion}")
            }
        }

        val reply = executeChatCompletion(
            agent = activeAgent,
            systemPrompt = sys,
            messages = listOf("user" to prompt),
            expectJson = false,
            temperature = 0.4
        ).getOrThrow()

        emit(
            ThinkingStreamUpdate(
                thoughtSummary = "Phân tích hoàn tất qua ${activeAgent?.agentName ?: "AI Agent"}.",
                answerText = reply,
                isDone = true
            )
        )
    }

    fun streamArchitectChat(
        userMessage: String,
        contextSummary: String,
        activeAgent: AiAgentEntity? = null
    ): Flow<String> = flow {
        val sys = buildString {
            if (!activeAgent?.systemPrompt.isNullOrBlank()) {
                appendLine(activeAgent?.systemPrompt)
            }
            appendLine("Bạn là Trợ lý AI Panel của PrismVault. Hỗ trợ cấu hình AI Agent, phân vùng container, VPNGate và tự động điền. Trả lời bằng tiếng Việt chính xác, thực tế.")
            if (contextSummary.isNotBlank()) {
                appendLine("\nNgữ cảnh hệ thống:\n$contextSummary")
            }
        }
        val historyWithUser = (chatHistory.takeLast(8) + ("user" to userMessage))
        val useGeminiStream = isGeminiFreeAgent(activeAgent) || resolveEndpointKeyModel(activeAgent) == null
        val reply = if (useGeminiStream) {
            var latest = ""
            val modelHint = activeAgent?.modelName?.takeIf { isGeminiFreeAgent(activeAgent) }.orEmpty()
                .ifBlank { FirebaseGeminiFormAgent.PRIMARY_MODEL }
            FirebaseGeminiFormAgent.streamTextReply(
                systemPrompt = sys,
                messages = historyWithUser,
                modelHint = modelHint
            ).collect { accumulated ->
                latest = accumulated
                emit(accumulated)
            }
            latest
        } else {
            val completed = executeChatCompletion(
                agent = activeAgent,
                systemPrompt = sys,
                messages = historyWithUser,
                expectJson = false,
                temperature = 0.5
            ).getOrThrow()
            emit(completed)
            completed
        }

        chatHistory.add("user" to userMessage)
        chatHistory.add("assistant" to reply)
    }

    fun resetChat() {
        chatHistory.clear()
    }

    suspend fun generateSmartProfilePlan(
        appName: String,
        userGoal: String,
        activeAgent: AiAgentEntity? = null
    ): SmartProfilePlan {
        val sys = """
            Trả về DUY NHẤT JSON object hợp lệ với các khóa:
            suggestedProfileName (string), suggestedAlias (string),
            recommendedUserAgent (một trong GALAXY_S26_ULTRA, GALAXY_S25_ULTRA, S24_ULTRA_MOBILE, PIXEL_10_PRO_XL, STEALTH_ANDROID_PIXEL, DESKTOP_LINUX_ISOLATED),
            recommendedCountryCode (mã 2 chữ cái JP/SG/KR/US/DE/NL),
            blockThirdPartyCookies (boolean), blockWebRtcLeak (boolean), autoWipeOnExit (boolean), rationale (string tiếng Việt).
        """.trimIndent()
        val prompt = "Thiết kế hồ sơ phân vùng mới cho ứng dụng \"$appName\" với mục đích: \"$userGoal\"."

        val raw = executeChatCompletion(
            agent = activeAgent,
            systemPrompt = sys,
            messages = listOf("user" to prompt),
            expectJson = true,
            temperature = 0.4
        ).getOrThrow()

        val cleanedRaw = GroqDiagnosticClient.stripThinkingTags(raw)
        val s = cleanedRaw.indexOf('{')
        val e = cleanedRaw.lastIndexOf('}')
        val obj = JSONObject(if (s in 0 until e) cleanedRaw.substring(s, e + 1) else cleanedRaw)
        return SmartProfilePlan(
            suggestedProfileName = obj.optString("suggestedProfileName", "Hồ sơ Stealth"),
            suggestedAlias = obj.optString("suggestedAlias", "@vault_user"),
            recommendedUserAgent = obj.optString("recommendedUserAgent", "STEALTH_ANDROID_PIXEL"),
            recommendedCountryCode = obj.optString("recommendedCountryCode", "JP"),
            blockThirdPartyCookies = obj.optBoolean("blockThirdPartyCookies", true),
            blockWebRtcLeak = obj.optBoolean("blockWebRtcLeak", true),
            autoWipeOnExit = obj.optBoolean("autoWipeOnExit", false),
            rationale = obj.optString("rationale", "Tối ưu cô lập cookie và ẩn danh IP qua nút chuyển tiếp.")
        )
    }

    suspend fun analyzeVpnNodeQuick(
        server: VpnServerEntity,
        activeAgent: AiAgentEntity? = null
    ): String {
        val sys = "Bạn là trợ lý phân tích nút VPNGate. Trả lời ngắn gọn 2-3 câu bằng tiếng Việt."
        val prompt = """
            Đánh giá độ tin cậy và độ trễ của nút VPNGate này:
            Host: ${server.hostName}, IP: ${server.ip}, Quốc gia: ${server.countryLong} (${server.countryShort}),
            Ping: ${server.pingMs}ms, Tốc độ: ${"%.1f".format(server.speedMbps)} Mbps,
            Số phiên: ${server.numSessions}, Log: ${server.logType}, Giao thức: ${server.ovpnProto}/${server.ovpnPort}.
        """.trimIndent()

        return executeChatCompletion(
            agent = activeAgent,
            systemPrompt = sys,
            messages = listOf("user" to prompt),
            expectJson = false,
            temperature = 0.3
        ).getOrThrow()
    }

    companion object {
        fun accentColorHexForName(colorName: String, fallbackIndex: Int = 0): Long {
            return when (colorName.uppercase().trim()) {
                "CYAN" -> 0xFF00E5FF
                "VIOLET" -> 0xFF8B5CF6
                "EMERALD" -> 0xFF10B981
                "AMBER" -> 0xFFF59E0B
                "PINK" -> 0xFFEC4899
                "BLUE" -> 0xFF3B82F6
                else -> listOf(0xFF00E5FF, 0xFF8B5CF6, 0xFF10B981, 0xFFF59E0B, 0xFFEC4899, 0xFF3B82F6)[
                    (fallbackIndex and Int.MAX_VALUE) % 6
                ]
            }
        }

        fun parseAgentDirectivePlanJson(rawJson: String): AgentDirectivePlan {
            val root = JSONObject(rawJson)
            val summary = root.optString("directiveSummary", "Kế hoạch tự động hóa Không gian & Tác vụ")
            val spacesArr = root.optJSONArray("spaces")
            val parsedSpaces = mutableListOf<AgentSpacePlan>()

            if (spacesArr != null) {
                for (i in 0 until spacesArr.length()) {
                    val spaceObj = spacesArr.optJSONObject(i) ?: continue
                    val appsArr = spaceObj.optJSONArray("appsToClone")
                    val apps = mutableListOf<AgentAppClonePlan>()
                    if (appsArr != null) {
                        for (j in 0 until appsArr.length()) {
                            val appObj = appsArr.optJSONObject(j) ?: continue
                            val name = appObj.optString("appName", "Social App").trim().ifBlank { "Social App" }
                            val pkg = appObj.optString("packageName", "").trim().ifBlank {
                                SocialBlueprintCatalog.presets.firstOrNull {
                                    it.name.equals(name, ignoreCase = true)
                                }?.packageName ?: "com.prismvault.sandbox"
                            }
                            val url = appObj.optString("launchUrl", "").trim().ifBlank {
                                SocialBlueprintCatalog.inferWebUrl(pkg, name)
                            }
                            apps.add(
                                AgentAppClonePlan(
                                    appName = name,
                                    packageName = pkg,
                                    launchUrl = url,
                                    profileName = appObj.optString("profileName", "Tài khoản Chính").ifBlank { "Tài khoản Chính" },
                                    categoryLabel = appObj.optString("categoryLabel", "Công việc").ifBlank { "Công việc" },
                                    useDesktopMode = appObj.optBoolean("useDesktopMode", false)
                                )
                            )
                        }
                    }

                    val tasksArr = spaceObj.optJSONArray("tasks")
                    val tasks = mutableListOf<AgentTaskPlan>()
                    if (tasksArr != null) {
                        for (k in 0 until tasksArr.length()) {
                            val tObj = tasksArr.optJSONObject(k) ?: continue
                            val title = tObj.optString("title", "Tác vụ tự động").trim().ifBlank { "Tác vụ tự động" }
                            tasks.add(
                                AgentTaskPlan(
                                    title = title,
                                    description = tObj.optString("description", ""),
                                    taskType = tObj.optString("taskType", "CUSTOM_NOTE").ifBlank { "CUSTOM_NOTE" },
                                    targetAppName = tObj.optString("targetAppName", "").takeIf { it.isNotBlank() && it != "null" },
                                    targetPackageName = tObj.optString("targetPackageName", "").takeIf { it.isNotBlank() && it != "null" },
                                    targetLaunchUrl = tObj.optString("targetLaunchUrl", "").takeIf { it.isNotBlank() && it != "null" },
                                    priority = tObj.optInt("priority", 1).coerceIn(1, 3)
                                )
                            )
                        }
                    }

                    parsedSpaces.add(
                        AgentSpacePlan(
                            spaceName = spaceObj.optString("spaceName", "Không gian AI ${i + 1}").trim().ifBlank { "Không gian AI ${i + 1}" },
                            subtitle = spaceObj.optString("subtitle", "Khởi tạo tự động bởi AI Agent"),
                            preferredCountryCode = spaceObj.optString("preferredCountryCode", "AUTO").uppercase(),
                            devicePreset = UserAgentPreset.fromNameOrDefault(spaceObj.optString("devicePreset", "")).name,
                            accentColorName = spaceObj.optString("accentColorName", "CYAN"),
                            blockThirdPartyCookies = spaceObj.optBoolean("blockThirdPartyCookies", true),
                            blockWebRtcLeak = spaceObj.optBoolean("blockWebRtcLeak", true),
                            dnsShieldEnabled = spaceObj.optBoolean("dnsShieldEnabled", true),
                            fingerprintShieldEnabled = spaceObj.optBoolean("fingerprintShieldEnabled", true),
                            appsToClone = apps,
                            tasks = tasks
                        )
                    )
                }
            }

            if (parsedSpaces.isEmpty()) {
                throw IllegalStateException("AI Agent chưa tạo được Không gian nào từ chỉ thị này.")
            }

            return AgentDirectivePlan(
                directiveSummary = summary,
                spaces = parsedSpaces
            )
        }
    }
}
