package com.example.data.ai

import com.example.BuildConfig

/**
 * Central configuration and runtime key resolution for Groq Cloud AI Agents.
 * Keys are read from BuildConfig.GROQ_API_KEY (injected via AI Studio Secrets / .env)
 * or explicit user entry in the AI Agents Hub, never hardcoded in source.
 */
object GroqAgentConfig {

    const val DEFAULT_AGENT_ID = "agent_groq_default"
    const val NVIDIA_AGENT_ID = "agent_nvidia_nim_default"
    const val GEMINI_FREE_AGENT_ID = "agent_gemini_free_default"
    const val GEMINI_FREE_PROVIDER_NAME = "Gemini Free (Firebase AI)"
    const val GEMINI_FREE_ENDPOINT = "firebase://ai/gemini"
    const val GEMINI_DEFAULT_PRIMARY_MODEL = "gemini-4-hydrogen"
    const val GEMINI_DEFAULT_FALLBACK_MODEL = "gemini-3.5-flash-lite"

    const val GROQ_PROVIDER_NAME = "Groq"
    const val GROQ_CHAT_COMPLETIONS_ENDPOINT = "https://api.groq.com/openai/v1/chat/completions"
    const val GROQ_DEFAULT_VISION_MODEL = "meta-llama/llama-4-scout-17b-16e-instruct"
    const val GROQ_DEFAULT_TEXT_MODEL = "llama-3.3-70b-versatile"
    const val GROQ_FAST_TEXT_MODEL = "llama-3.1-8b-instant"

    const val NVIDIA_PROVIDER_NAME = "NVIDIA NIM"
    const val NVIDIA_CHAT_COMPLETIONS_ENDPOINT = "https://integrate.api.nvidia.com/v1/chat/completions"
    const val NVIDIA_MODELS_ENDPOINT = "https://integrate.api.nvidia.com/v1/models"
    const val NVIDIA_DEFAULT_VISION_MODEL = "meta/llama-3.2-90b-vision-instruct"
    const val NVIDIA_DEFAULT_TEXT_MODEL = "meta/llama-3.3-70b-instruct"
    const val NVIDIA_FAST_TEXT_MODEL = "meta/llama-3.1-8b-instruct"

    private val PLACEHOLDER_VALUES = setOf(
        "GROQ_API_KEY_DEFAULT_VALUE",
        "GROQ_API_KEY",
        "NVIDIA_API_KEY_DEFAULT_VALUE",
        "NVIDIA_API_KEY",
        "YOUR_API_KEY",
        "YOUR_GROQ_API_KEY",
        "YOUR_NVIDIA_API_KEY"
    )

    fun readBuildConfigGroqKey(): String {
        val raw = runCatching { BuildConfig.GROQ_API_KEY }.getOrDefault("")
        return sanitizeApiKey(raw)
    }

    fun readBuildConfigNvidiaKey(): String {
        val raw = runCatching { BuildConfig.NVIDIA_API_KEY }.getOrDefault("")
        return sanitizeApiKey(raw)
    }

    fun sanitizeApiKey(rawKey: String?): String {
        val trimmed = rawKey.orEmpty().trim()
        if (trimmed.isEmpty() || trimmed.uppercase() in PLACEHOLDER_VALUES) return ""
        return trimmed
    }

    fun isGeminiFreeProviderOrEndpoint(provider: String, endpointUrl: String): Boolean {
        val p = provider.trim()
        val e = endpointUrl.trim()
        return p.equals(GEMINI_FREE_PROVIDER_NAME, ignoreCase = true) ||
            p.contains("gemini free", ignoreCase = true) ||
            p.contains("firebase", ignoreCase = true) ||
            e.startsWith("firebase://", ignoreCase = true)
    }

    fun isGroqProviderOrEndpoint(provider: String, endpointUrl: String): Boolean {
        return provider.contains("groq", ignoreCase = true) ||
            endpointUrl.contains("api.groq.com", ignoreCase = true)
    }

    fun isNvidiaProviderOrEndpoint(provider: String, endpointUrl: String): Boolean {
        return provider.contains("nvidia", ignoreCase = true) ||
            endpointUrl.contains("api.nvidia.com", ignoreCase = true) ||
            endpointUrl.contains("integrate.api.nvidia.com", ignoreCase = true)
    }

    fun resolveAgentApiKey(
        provider: String,
        endpointUrl: String,
        explicitApiKey: String
    ): String {
        val sanitizedExplicit = sanitizeApiKey(explicitApiKey)
        if (sanitizedExplicit.isNotBlank()) return sanitizedExplicit
        return when {
            isGroqProviderOrEndpoint(provider, endpointUrl) -> readBuildConfigGroqKey()
            isNvidiaProviderOrEndpoint(provider, endpointUrl) -> readBuildConfigNvidiaKey()
            else -> ""
        }
    }

    fun resolveEffectiveEndpoint(provider: String, endpointUrl: String): String {
        val trimmed = endpointUrl.trim()
        if (trimmed.isNotBlank()) return trimmed
        if (provider.contains("groq", ignoreCase = true)) {
            return GROQ_CHAT_COMPLETIONS_ENDPOINT
        }
        if (provider.contains("nvidia", ignoreCase = true)) {
            return NVIDIA_CHAT_COMPLETIONS_ENDPOINT
        }
        return AiModelCatalogClient.findPreset(provider)?.chatCompletionsEndpoint.orEmpty()
    }

    fun isGroqConfigured(explicitApiKey: String = ""): Boolean {
        return resolveAgentApiKey(
            provider = GROQ_PROVIDER_NAME,
            endpointUrl = GROQ_CHAT_COMPLETIONS_ENDPOINT,
            explicitApiKey = explicitApiKey
        ).isNotBlank()
    }

    fun isNvidiaConfigured(explicitApiKey: String = ""): Boolean {
        return resolveAgentApiKey(
            provider = NVIDIA_PROVIDER_NAME,
            endpointUrl = NVIDIA_CHAT_COMPLETIONS_ENDPOINT,
            explicitApiKey = explicitApiKey
        ).isNotBlank()
    }

    fun resolveVisionModel(endpointUrl: String, configuredModel: String): String {
        val trimmed = configuredModel.trim()
        return when {
            endpointUrl.contains("api.groq.com", ignoreCase = true) ->
                trimmed.ifBlank { GROQ_DEFAULT_VISION_MODEL }
            endpointUrl.contains("api.nvidia.com", ignoreCase = true) ->
                trimmed.ifBlank { NVIDIA_DEFAULT_VISION_MODEL }
            else -> trimmed.ifBlank { "gpt-4o-mini" }
        }
    }

    fun resolveTextModel(endpointUrl: String, configuredModel: String): String {
        val trimmed = configuredModel.trim()
        return when {
            endpointUrl.contains("api.groq.com", ignoreCase = true) ->
                trimmed.ifBlank { GROQ_DEFAULT_TEXT_MODEL }
            endpointUrl.contains("api.nvidia.com", ignoreCase = true) ->
                trimmed.ifBlank { NVIDIA_DEFAULT_TEXT_MODEL }
            else -> trimmed.ifBlank { "gpt-4o-mini" }
        }
    }
}
