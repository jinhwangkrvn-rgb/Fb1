package com.example.data.ai

import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

data class AiModelOption(
    val id: String,
    val displayName: String = id,
    val provider: String = "",
    val isFree: Boolean = false,
    val supportsVision: Boolean = false,
    val contextLength: Int? = null,
    val note: String = ""
)

data class AiProviderPreset(
    val providerName: String,
    val chatCompletionsEndpoint: String,
    val modelsEndpoint: String,
    val defaultModelId: String,
    val supportsAnonymousModelsList: Boolean = false,
    val freePresets: List<AiModelOption> = emptyList()
)

data class AiModelFetchResult(
    val modelsEndpointUrl: String,
    val models: List<AiModelOption>,
    val fetchedFromNetwork: Boolean,
    val statusMessage: String,
    val isError: Boolean = false
)

object AiModelCatalogClient {

    private val defaultHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    val PROVIDER_PRESETS: List<AiProviderPreset> = listOf(
        AiProviderPreset(
            providerName = GroqAgentConfig.GEMINI_FREE_PROVIDER_NAME,
            chatCompletionsEndpoint = GroqAgentConfig.GEMINI_FREE_ENDPOINT,
            modelsEndpoint = GroqAgentConfig.GEMINI_FREE_ENDPOINT,
            defaultModelId = GroqAgentConfig.GEMINI_DEFAULT_PRIMARY_MODEL,
            supportsAnonymousModelsList = true,
            freePresets = listOf(
                AiModelOption(
                    id = GroqAgentConfig.GEMINI_DEFAULT_PRIMARY_MODEL,
                    displayName = "Gemini 4 Hydrogen (Free)",
                    provider = GroqAgentConfig.GEMINI_FREE_PROVIDER_NAME,
                    isFree = true,
                    supportsVision = true,
                    contextLength = 1048576,
                    note = "0$ • Không cần API Key • Vision & Điền Form"
                ),
                AiModelOption(
                    id = GroqAgentConfig.GEMINI_DEFAULT_FALLBACK_MODEL,
                    displayName = "Gemini 3.5 Flash-Lite (Free)",
                    provider = GroqAgentConfig.GEMINI_FREE_PROVIDER_NAME,
                    isFree = true,
                    supportsVision = true,
                    contextLength = 1048576,
                    note = "0$ • Không cần API Key • Siêu nhanh"
                )
            )
        ),
        AiProviderPreset(
            providerName = "Groq",
            chatCompletionsEndpoint = GroqAgentConfig.GROQ_CHAT_COMPLETIONS_ENDPOINT,
            modelsEndpoint = "https://api.groq.com/openai/v1/models",
            defaultModelId = GroqAgentConfig.GROQ_DEFAULT_VISION_MODEL,
            freePresets = listOf(
                AiModelOption(
                    id = GroqAgentConfig.GROQ_DEFAULT_VISION_MODEL,
                    displayName = "Llama 4 Scout 17B Vision",
                    provider = "Groq",
                    isFree = true,
                    supportsVision = true,
                    contextLength = 131072,
                    note = "Free tier • Vision + OCR CAPTCHA"
                ),
                AiModelOption(
                    id = "meta-llama/llama-4-maverick-17b-128e-instruct",
                    displayName = "Llama 4 Maverick 17B Vision",
                    provider = "Groq",
                    isFree = true,
                    supportsVision = true,
                    contextLength = 131072,
                    note = "Free tier • Multimodal"
                ),
                AiModelOption(
                    id = GroqAgentConfig.GROQ_DEFAULT_TEXT_MODEL,
                    displayName = "Llama 3.3 70B Versatile",
                    provider = "Groq",
                    isFree = true,
                    supportsVision = false,
                    contextLength = 131072,
                    note = "Free tier • Suy luận Form & OTP"
                ),
                AiModelOption(
                    id = GroqAgentConfig.GROQ_FAST_TEXT_MODEL,
                    displayName = "Llama 3.1 8B Instant",
                    provider = "Groq",
                    isFree = true,
                    supportsVision = false,
                    contextLength = 131072,
                    note = "Free tier • Siêu nhanh"
                ),
                AiModelOption(
                    id = "qwen/qwen3-32b",
                    displayName = "Qwen 3 32B",
                    provider = "Groq",
                    isFree = true,
                    supportsVision = false,
                    contextLength = 131072,
                    note = "Free tier • Suy luận nhanh"
                )
            )
        ),
        AiProviderPreset(
            providerName = "OpenRouter",
            chatCompletionsEndpoint = "https://openrouter.ai/api/v1/chat/completions",
            modelsEndpoint = "https://openrouter.ai/api/v1/models",
            defaultModelId = "google/gemma-3-27b-it:free",
            supportsAnonymousModelsList = true,
            freePresets = listOf(
                AiModelOption(
                    id = "google/gemma-3-27b-it:free",
                    displayName = "Gemma 3 27B (:free)",
                    provider = "OpenRouter",
                    isFree = true,
                    supportsVision = true,
                    contextLength = 96000,
                    note = "0$ OpenRouter • Vision"
                ),
                AiModelOption(
                    id = "meta-llama/llama-4-scout:free",
                    displayName = "Llama 4 Scout (:free)",
                    provider = "OpenRouter",
                    isFree = true,
                    supportsVision = true,
                    contextLength = 131072,
                    note = "0$ OpenRouter • Vision"
                ),
                AiModelOption(
                    id = "deepseek/deepseek-r1-0528:free",
                    displayName = "DeepSeek R1 0528 (:free)",
                    provider = "OpenRouter",
                    isFree = true,
                    supportsVision = false,
                    contextLength = 163840,
                    note = "0$ OpenRouter • Reasoning"
                ),
                AiModelOption(
                    id = "qwen/qwen3-235b-a22b:free",
                    displayName = "Qwen 3 235B (:free)",
                    provider = "OpenRouter",
                    isFree = true,
                    supportsVision = false,
                    contextLength = 40960,
                    note = "0$ OpenRouter"
                ),
                AiModelOption(
                    id = "mistralai/mistral-small-3.1-24b-instruct:free",
                    displayName = "Mistral Small 3.1 24B (:free)",
                    provider = "OpenRouter",
                    isFree = true,
                    supportsVision = true,
                    contextLength = 96000,
                    note = "0$ OpenRouter • Vision"
                )
            )
        ),
        AiProviderPreset(
            providerName = "Gemini (OpenAI)",
            chatCompletionsEndpoint = "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
            modelsEndpoint = "https://generativelanguage.googleapis.com/v1beta/openai/models",
            defaultModelId = GroqAgentConfig.GEMINI_DEFAULT_PRIMARY_MODEL,
            freePresets = listOf(
                AiModelOption(
                    id = GroqAgentConfig.GEMINI_DEFAULT_PRIMARY_MODEL,
                    displayName = "Gemini 4 Hydrogen",
                    provider = "Gemini (OpenAI)",
                    isFree = true,
                    supportsVision = true,
                    contextLength = 1048576,
                    note = "Google AI Free Tier • Vision"
                ),
                AiModelOption(
                    id = GroqAgentConfig.GEMINI_DEFAULT_FALLBACK_MODEL,
                    displayName = "Gemini 3.5 Flash-Lite",
                    provider = "Gemini (OpenAI)",
                    isFree = true,
                    supportsVision = true,
                    contextLength = 1048576,
                    note = "Google AI Free Tier • Nhanh"
                ),
                AiModelOption(
                    id = "gemini-3.8-flash",
                    displayName = "Gemini 3.8 Flash",
                    provider = "Gemini (OpenAI)",
                    isFree = true,
                    supportsVision = true,
                    contextLength = 1048576,
                    note = "Google AI Free Tier • Vision"
                )
            )
        ),
        AiProviderPreset(
            providerName = "Cerebras",
            chatCompletionsEndpoint = "https://api.cerebras.ai/v1/chat/completions",
            modelsEndpoint = "https://api.cerebras.ai/v1/models",
            defaultModelId = "llama-3.3-70b",
            freePresets = listOf(
                AiModelOption(
                    id = "llama-3.3-70b",
                    displayName = "Llama 3.3 70B",
                    provider = "Cerebras",
                    isFree = true,
                    supportsVision = false,
                    note = "Cerebras Free Tier • Ultra-fast"
                ),
                AiModelOption(
                    id = "llama3.1-8b",
                    displayName = "Llama 3.1 8B",
                    provider = "Cerebras",
                    isFree = true,
                    supportsVision = false,
                    note = "Cerebras Free Tier"
                ),
                AiModelOption(
                    id = "qwen-3-32b",
                    displayName = "Qwen 3 32B",
                    provider = "Cerebras",
                    isFree = true,
                    supportsVision = false,
                    note = "Cerebras Free Tier"
                )
            )
        ),
        AiProviderPreset(
            providerName = "Mistral",
            chatCompletionsEndpoint = "https://api.mistral.ai/v1/chat/completions",
            modelsEndpoint = "https://api.mistral.ai/v1/models",
            defaultModelId = "pixtral-12b-2409",
            freePresets = listOf(
                AiModelOption(
                    id = "pixtral-12b-2409",
                    displayName = "Pixtral 12B",
                    provider = "Mistral",
                    isFree = true,
                    supportsVision = true,
                    note = "La Plateforme Free Tier • Vision"
                ),
                AiModelOption(
                    id = "mistral-small-latest",
                    displayName = "Mistral Small Latest",
                    provider = "Mistral",
                    isFree = true,
                    supportsVision = false,
                    note = "La Plateforme Free Tier"
                ),
                AiModelOption(
                    id = "open-mistral-nemo",
                    displayName = "Open Mistral Nemo",
                    provider = "Mistral",
                    isFree = true,
                    supportsVision = false,
                    note = "La Plateforme Free Tier"
                )
            )
        ),
        AiProviderPreset(
            providerName = "HuggingFace",
            chatCompletionsEndpoint = "https://router.huggingface.co/v1/chat/completions",
            modelsEndpoint = "https://router.huggingface.co/v1/models",
            defaultModelId = "Qwen/Qwen2.5-VL-7B-Instruct",
            supportsAnonymousModelsList = true,
            freePresets = listOf(
                AiModelOption(
                    id = "Qwen/Qwen2.5-VL-7B-Instruct",
                    displayName = "Qwen 2.5 VL 7B",
                    provider = "HuggingFace",
                    isFree = true,
                    supportsVision = true,
                    note = "HF Serverless • Vision"
                ),
                AiModelOption(
                    id = "meta-llama/Llama-3.3-70B-Instruct",
                    displayName = "Llama 3.3 70B",
                    provider = "HuggingFace",
                    isFree = true,
                    supportsVision = false,
                    note = "HF Serverless"
                )
            )
        ),
        AiProviderPreset(
            providerName = GroqAgentConfig.NVIDIA_PROVIDER_NAME,
            chatCompletionsEndpoint = GroqAgentConfig.NVIDIA_CHAT_COMPLETIONS_ENDPOINT,
            modelsEndpoint = GroqAgentConfig.NVIDIA_MODELS_ENDPOINT,
            defaultModelId = GroqAgentConfig.NVIDIA_DEFAULT_VISION_MODEL,
            supportsAnonymousModelsList = true,
            freePresets = listOf(
                AiModelOption(
                    id = GroqAgentConfig.NVIDIA_DEFAULT_VISION_MODEL,
                    displayName = "Llama 3.2 90B Vision",
                    provider = GroqAgentConfig.NVIDIA_PROVIDER_NAME,
                    isFree = true,
                    supportsVision = true,
                    contextLength = 131072,
                    note = "NVIDIA Free Credits • Vision & CAPTCHA"
                ),
                AiModelOption(
                    id = "meta/llama-3.2-11b-vision-instruct",
                    displayName = "Llama 3.2 11B Vision",
                    provider = GroqAgentConfig.NVIDIA_PROVIDER_NAME,
                    isFree = true,
                    supportsVision = true,
                    contextLength = 131072,
                    note = "NVIDIA Free Credits • Vision nhanh"
                ),
                AiModelOption(
                    id = "nvidia/nemotron-nano-12b-v2-vl",
                    displayName = "Nemotron Nano 12B VL",
                    provider = GroqAgentConfig.NVIDIA_PROVIDER_NAME,
                    isFree = true,
                    supportsVision = true,
                    contextLength = 131072,
                    note = "NVIDIA Free Credits • Multimodal"
                ),
                AiModelOption(
                    id = GroqAgentConfig.NVIDIA_DEFAULT_TEXT_MODEL,
                    displayName = "Llama 3.3 70B Instruct",
                    provider = GroqAgentConfig.NVIDIA_PROVIDER_NAME,
                    isFree = true,
                    supportsVision = false,
                    contextLength = 131072,
                    note = "NVIDIA Free Credits • Form & Chat"
                ),
                AiModelOption(
                    id = "deepseek-ai/deepseek-r1",
                    displayName = "DeepSeek R1 (NVIDIA NIM)",
                    provider = GroqAgentConfig.NVIDIA_PROVIDER_NAME,
                    isFree = true,
                    supportsVision = false,
                    contextLength = 131072,
                    note = "NVIDIA Free Credits • Reasoning"
                ),
                AiModelOption(
                    id = GroqAgentConfig.NVIDIA_FAST_TEXT_MODEL,
                    displayName = "Llama 3.1 8B Instruct",
                    provider = GroqAgentConfig.NVIDIA_PROVIDER_NAME,
                    isFree = true,
                    supportsVision = false,
                    contextLength = 131072,
                    note = "NVIDIA Free Credits • Siêu nhanh"
                )
            )
        ),
        AiProviderPreset(
            providerName = "OpenAI GPT-4",
            chatCompletionsEndpoint = "https://api.openai.com/v1/chat/completions",
            modelsEndpoint = "https://api.openai.com/v1/models",
            defaultModelId = "gpt-4o",
            freePresets = listOf(
                AiModelOption("gpt-4o", "GPT-4o", "OpenAI GPT-4", isFree = false, supportsVision = true),
                AiModelOption("gpt-4o-mini", "GPT-4o Mini", "OpenAI GPT-4", isFree = false, supportsVision = true)
            )
        ),
        AiProviderPreset(
            providerName = "Z.ai GLM 4.6",
            chatCompletionsEndpoint = "https://api.z.ai/v1/chat/completions",
            modelsEndpoint = "https://api.z.ai/v1/models",
            defaultModelId = "glm-4.6",
            freePresets = listOf(
                AiModelOption("glm-4.6", "GLM 4.6", "Z.ai GLM 4.6", isFree = false, supportsVision = false),
                AiModelOption("glm-4.5-flash", "GLM 4.5 Flash (Free)", "Z.ai GLM 4.6", isFree = true, supportsVision = false, note = "Zhipu/Z.ai Free")
            )
        ),
        AiProviderPreset(
            providerName = "DeepSeek",
            chatCompletionsEndpoint = "https://api.deepseek.com/v1/chat/completions",
            modelsEndpoint = "https://api.deepseek.com/v1/models",
            defaultModelId = "deepseek-chat",
            freePresets = listOf(
                AiModelOption("deepseek-chat", "DeepSeek Chat", "DeepSeek", isFree = false, supportsVision = false),
                AiModelOption("deepseek-reasoner", "DeepSeek Reasoner", "DeepSeek", isFree = false, supportsVision = false)
            )
        ),
        AiProviderPreset(
            providerName = "Custom REST API",
            chatCompletionsEndpoint = "",
            modelsEndpoint = "",
            defaultModelId = "",
            freePresets = emptyList()
        )
    )

    fun findPreset(provider: String): AiProviderPreset? {
        val trimmed = provider.trim()
        if (trimmed.isEmpty()) return null
        return PROVIDER_PRESETS.firstOrNull { it.providerName.equals(trimmed, ignoreCase = true) }
            ?: PROVIDER_PRESETS.firstOrNull {
                it.providerName != "Custom REST API" &&
                    trimmed.contains(it.providerName.substringBefore(" "), ignoreCase = true)
            }
    }

    fun getCuratedModelsForProvider(provider: String, endpointUrl: String = ""): List<AiModelOption> {
        val byProvider = findPreset(provider)
        if (byProvider != null && byProvider.freePresets.isNotEmpty()) {
            return byProvider.freePresets
        }
        val lowerUrl = endpointUrl.lowercase(Locale.US)
        val byHost = PROVIDER_PRESETS.firstOrNull { preset ->
            val host = preset.modelsEndpoint.substringAfter("://").substringBefore("/").lowercase(Locale.US)
            host.isNotBlank() && lowerUrl.contains(host)
        }
        return byHost?.freePresets.orEmpty()
    }

    fun deriveModelsEndpointUrl(chatOrModelsUrl: String, provider: String = ""): String {
        val cleaned = chatOrModelsUrl.trim()
        if (cleaned.isEmpty()) {
            return findPreset(provider)?.modelsEndpoint.orEmpty()
        }
        val query = cleaned.substringAfter("?", "")
        val base = cleaned.substringBefore("?").trimEnd('/')
        val lower = base.lowercase(Locale.US)
        val derivedBase = when {
            lower.endsWith("/models") -> base
            lower.endsWith("/chat/completions") -> base.dropLast("/chat/completions".length) + "/models"
            lower.endsWith("/completions") -> base.dropLast("/completions".length) + "/models"
            lower.endsWith("/v1") || lower.endsWith("/v1beta/openai") || lower.endsWith("/openai") -> "$base/models"
            else -> "$base/models"
        }
        return if (query.isNotEmpty()) "$derivedBase?$query" else derivedBase
    }

    suspend fun fetchModelsFromEndpoint(
        modelsOrChatUrl: String,
        rawApiKey: String,
        provider: String,
        httpClient: OkHttpClient = defaultHttpClient
    ): AiModelFetchResult = withContext(Dispatchers.IO) {
        val modelsUrl = deriveModelsEndpointUrl(modelsOrChatUrl, provider)
        val curatedFallback = getCuratedModelsForProvider(provider, modelsUrl)

        if (GroqAgentConfig.isGeminiFreeProviderOrEndpoint(provider, modelsOrChatUrl)) {
            return@withContext AiModelFetchResult(
                modelsEndpointUrl = GroqAgentConfig.GEMINI_FREE_ENDPOINT,
                models = curatedFallback,
                fetchedFromNetwork = false,
                statusMessage = "Gemini Free dùng Firebase AI Logic + App Check — miễn phí & không cần API Key.",
                isError = false
            )
        }

        if (modelsUrl.isBlank() || (!modelsUrl.startsWith("http://") && !modelsUrl.startsWith("https://"))) {
            return@withContext AiModelFetchResult(
                modelsEndpointUrl = modelsUrl,
                models = curatedFallback,
                fetchedFromNetwork = false,
                statusMessage = "Nhập Endpoint API URL hợp lệ (http/https) để tải danh sách model từ /models.",
                isError = true
            )
        }

        val resolvedKey = GroqAgentConfig.resolveAgentApiKey(provider, modelsUrl, rawApiKey)
        val preset = findPreset(provider)
        val allowsAnonymous = preset?.supportsAnonymousModelsList == true ||
            modelsUrl.contains("openrouter.ai", ignoreCase = true) ||
            modelsUrl.contains("huggingface.co", ignoreCase = true) ||
            modelsUrl.contains("integrate.api.nvidia.com", ignoreCase = true)

        if (resolvedKey.isBlank() && !allowsAnonymous) {
            return@withContext AiModelFetchResult(
                modelsEndpointUrl = modelsUrl,
                models = curatedFallback,
                fetchedFromNetwork = false,
                statusMessage = "Endpoint này yêu cầu API Key để gọi GET /models. Đang hiển thị ${curatedFallback.size} model Free đề xuất.",
                isError = false
            )
        }

        try {
            val reqBuilder = Request.Builder()
                .url(modelsUrl)
                .get()
                .addHeader("Accept", "application/json")
            if (resolvedKey.isNotBlank()) {
                reqBuilder.addHeader("Authorization", "Bearer $resolvedKey")
            }

            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val errDetail = GroqDiagnosticClient.extractGroqErrorDetail(bodyStr)
                    val msg = buildString {
                        append("HTTP ${resp.code} từ $modelsUrl")
                        if (errDetail.isNotBlank()) append(": $errDetail")
                        if (curatedFallback.isNotEmpty()) {
                            append(" — dùng tạm ${curatedFallback.size} model Free đề xuất.")
                        }
                    }
                    return@withContext AiModelFetchResult(
                        modelsEndpointUrl = modelsUrl,
                        models = curatedFallback,
                        fetchedFromNetwork = false,
                        statusMessage = msg,
                        isError = true
                    )
                }

                val parsed = parseModelsJsonResponse(
                    bodyStr = bodyStr,
                    modelsEndpointUrl = modelsUrl,
                    providerHint = provider
                )
                val freeCount = parsed.count { it.isFree }
                return@withContext AiModelFetchResult(
                    modelsEndpointUrl = modelsUrl,
                    models = parsed.ifEmpty { curatedFallback },
                    fetchedFromNetwork = true,
                    statusMessage = if (parsed.isNotEmpty()) {
                        "Đã tải ${parsed.size} model ($freeCount model Free) từ $modelsUrl"
                    } else {
                        "Endpoint trả về 0 model — giữ danh sách Free đề xuất."
                    },
                    isError = false
                )
            }
        } catch (e: Exception) {
            val errMsg = e.localizedMessage?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
            return@withContext AiModelFetchResult(
                modelsEndpointUrl = modelsUrl,
                models = curatedFallback,
                fetchedFromNetwork = false,
                statusMessage = "Không tải được $modelsUrl ($errMsg) — hiển thị ${curatedFallback.size} model đề xuất.",
                isError = true
            )
        }
    }

    internal fun parseModelsJsonResponse(
        bodyStr: String,
        modelsEndpointUrl: String,
        providerHint: String
    ): List<AiModelOption> {
        if (bodyStr.isBlank()) return emptyList()
        val array: JSONArray = try {
            val trimmed = bodyStr.trim()
            if (trimmed.startsWith("[")) {
                JSONArray(trimmed)
            } else {
                val root = JSONObject(trimmed)
                root.optJSONArray("data")
                    ?: root.optJSONArray("models")
                    ?: return emptyList()
            }
        } catch (_: Exception) {
            return emptyList()
        }

        val lowerEndpoint = modelsEndpointUrl.lowercase(Locale.US)
        val isOpenRouter = lowerEndpoint.contains("openrouter.ai") || providerHint.contains("openrouter", ignoreCase = true)
        val isFreeTierHost = lowerEndpoint.contains("api.groq.com") ||
            lowerEndpoint.contains("generativelanguage.googleapis.com") ||
            lowerEndpoint.contains("api.cerebras.ai") ||
            lowerEndpoint.contains("router.huggingface.co") ||
            lowerEndpoint.contains("integrate.api.nvidia.com") ||
            lowerEndpoint.contains("api.mistral.ai")

        val options = mutableListOf<AiModelOption>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val rawId = obj.optString("id").trim().ifBlank { obj.optString("name").trim() }
            if (rawId.isEmpty()) continue
            val cleanId = rawId.removePrefix("models/")
            val lowerId = cleanId.lowercase(Locale.US)

            // Skip non-text-generation models (whisper/tts/embedding/moderation guards)
            if (lowerId.contains("whisper") ||
                lowerId.contains("embedding") ||
                lowerId.contains("tts") ||
                lowerId.contains("imagen") ||
                lowerId.contains("veo-") ||
                lowerId.contains("aqa")
            ) {
                continue
            }

            val displayName = obj.optString("name").trim().ifBlank { cleanId.substringAfterLast("/") }
            val pricingObj = obj.optJSONObject("pricing")
            val hasZeroPricing = if (pricingObj != null) {
                val promptPrice = pricingObj.optString("prompt", "").toDoubleOrNull()
                val completionPrice = pricingObj.optString("completion", "").toDoubleOrNull()
                promptPrice != null && completionPrice != null && promptPrice == 0.0 && completionPrice == 0.0
            } else {
                false
            }
            val freeMarkerInId = lowerId.endsWith(":free") ||
                lowerId.contains("-free") ||
                lowerId.contains(":free") ||
                displayName.contains("(free)", ignoreCase = true)

            val isFree = when {
                freeMarkerInId || hasZeroPricing -> true
                isOpenRouter -> false
                isFreeTierHost -> true
                else -> false
            }

            val archObj = obj.optJSONObject("architecture")
            val modality = archObj?.optString("modality", "").orEmpty().lowercase(Locale.US)
            val inputModalities = archObj?.optJSONArray("input_modalities")?.toString()?.lowercase(Locale.US).orEmpty()
            val supportsVision = modality.contains("image") ||
                inputModalities.contains("image") ||
                lowerId.contains("vision") ||
                lowerId.contains("scout") ||
                lowerId.contains("maverick") ||
                lowerId.contains("llava") ||
                lowerId.contains("pixtral") ||
                lowerId.contains("gemma-3") ||
                lowerId.contains("-vl") ||
                lowerId.contains("vl-") ||
                lowerId.contains("-vlm") ||
                lowerId.contains("neva") ||
                lowerId.contains("vila") ||
                lowerId.contains("multimodal") ||
                lowerId.contains("paligemma") ||
                lowerId.contains("kosmos") ||
                lowerId.contains("gemini") ||
                lowerId.contains("gpt-4o")

            val ctxLen = obj.optInt("context_length", obj.optInt("context_window", 0)).takeIf { it > 0 }
            val ownedBy = obj.optString("owned_by", "").trim()
            val note = buildString {
                if (isFree) append("FREE") else append("Paid/Key")
                if (supportsVision) append(" • Vision")
                if (ctxLen != null) append(" • ${ctxLen / 1000}K ctx")
                if (ownedBy.isNotBlank() && !isOpenRouter) append(" • $ownedBy")
            }

            options.add(
                AiModelOption(
                    id = cleanId,
                    displayName = displayName,
                    provider = providerHint.ifBlank { ownedBy },
                    isFree = isFree,
                    supportsVision = supportsVision,
                    contextLength = ctxLen,
                    note = note
                )
            )
        }

        return options
            .distinctBy { it.id }
            .sortedWith(
                compareByDescending<AiModelOption> { it.isFree }
                    .thenByDescending { it.supportsVision }
                    .thenBy { it.id.lowercase(Locale.US) }
            )
    }
}
