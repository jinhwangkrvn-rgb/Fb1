package com.example.data.ai

import com.example.data.local.AiAgentEntity
import com.example.isolation.CustomAiAgentConfig
import java.util.Locale

enum class AutoFillCapability(val label: String) {
    PERSONA("Form / Persona"),
    OTP("OTP VookMail"),
    CAPTCHA("Giải CAPTCHA"),
    CHECKPOINT_282("Checkpoint 282"),
    TAP_DRAG("Chạm & Kéo thả")
}

enum class AutoFillSpeedPreset(val delayMs: Long, val label: String) {
    FAST(900L, "Nhanh (0.9s)"),
    STANDARD(1800L, "Tiêu chuẩn (1.8s)"),
    SAFE(3000L, "An toàn (3.0s)");

    companion object {
        fun nearest(delayMs: Long): AutoFillSpeedPreset {
            return entries.minByOrNull { kotlin.math.abs(it.delayMs - delayMs) } ?: STANDARD
        }
    }
}

object AutoFillPolicyHelper {

    /**
     * Parses mm/dd/yyyy (also tolerating mm-dd-yyyy or mm.dd.yyyy).
     * Returns Triple(month, day, year) or null if invalid.
     */
    fun parseBirthdayMmDdYyyy(raw: String): Triple<Int, Int, Int>? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val match = Regex("^(\\d{1,2})[/\\-.](\\d{1,2})[/\\-.](\\d{4})$").matchEntire(trimmed)
            ?: return null
        val m = match.groupValues[1].toIntOrNull() ?: return null
        val d = match.groupValues[2].toIntOrNull() ?: return null
        val y = match.groupValues[3].toIntOrNull() ?: return null
        if (m !in 1..12 || y !in 1940..2010) return null
        val maxDay = maxDaysInMonth(m, y)
        if (d !in 1..maxDay) return null
        return Triple(m, d, y)
    }

    /**
     * Runtime-tolerant parser: prioritizes mm/dd/yyyy, and safely converts legacy dd/mm/yyyy
     * records stored before the format switch when first > 12 and second <= 12.
     */
    fun parseBirthdayForExecution(raw: String): Triple<Int, Int, Int>? {
        parseBirthdayMmDdYyyy(raw)?.let { return it }
        val trimmed = raw.trim()
        val match = Regex("^(\\d{1,2})[/\\-.](\\d{1,2})[/\\-.](\\d{4})$").matchEntire(trimmed)
            ?: return null
        val first = match.groupValues[1].toIntOrNull() ?: return null
        val second = match.groupValues[2].toIntOrNull() ?: return null
        val y = match.groupValues[3].toIntOrNull() ?: return null
        if (first in 13..31 && second in 1..12 && y in 1940..2010 && first <= maxDaysInMonth(second, y)) {
            return Triple(second, first, y)
        }
        return null
    }

    private fun maxDaysInMonth(month: Int, year: Int): Int = when (month) {
        2 -> if ((year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)) 29 else 28
        4, 6, 9, 11 -> 30
        else -> 31
    }

    fun normalizeBirthdayMmDdYyyy(raw: String): String {
        val parsed = parseBirthdayMmDdYyyy(raw) ?: return ""
        return String.format(Locale.US, "%02d/%02d/%04d", parsed.first, parsed.second, parsed.third)
    }

    fun selectAutoFillAgent(agents: List<AiAgentEntity>): AiAgentEntity? {
        return agents.firstOrNull { it.isAutoFillAssigned && it.isActive }
            ?: agents.firstOrNull { it.isActive && hasValidCredentials(it) }
            ?: agents.firstOrNull { it.isActive }
            ?: agents.firstOrNull { it.isAutoFillAssigned }
            ?: agents.firstOrNull()
    }

    fun toResolvedCustomConfig(agent: AiAgentEntity): CustomAiAgentConfig {
        val resolvedEndpoint = GroqAgentConfig.resolveEffectiveEndpoint(
            agent.provider,
            agent.endpointUrl
        )
        val resolvedKey = GroqAgentConfig.resolveAgentApiKey(
            agent.provider,
            resolvedEndpoint,
            agent.apiKey
        )
        return CustomAiAgentConfig(
            agentId = agent.agentId,
            agentName = agent.agentName,
            provider = agent.provider,
            endpointUrl = resolvedEndpoint,
            apiKey = resolvedKey,
            modelName = agent.modelName,
            systemPrompt = agent.systemPrompt,
            canAutoFillPersona = agent.canAutoFillPersona,
            canAutoFillOtp = agent.canAutoFillOtp,
            canSolveCaptcha = agent.canSolveCaptcha,
            canHandleCheckpoint282 = agent.canHandleCheckpoint282,
            canAutoTapAndDrag = agent.canAutoTapAndDrag,
            autoStepDelayMs = agent.autoStepDelayMs,
            autoSubmitForms = agent.autoSubmitForms,
            customBirthdayDdMmYyyy = agent.customBirthdayDdMmYyyy,
            maxVisionRetries = agent.maxVisionRetries,
            isActive = agent.isActive,
            isAutoFillAssigned = agent.isAutoFillAssigned
        )
    }

    fun hasValidCredentials(agent: AiAgentEntity): Boolean {
        val providerHint = agent.provider.ifBlank { agent.agentName }
        if (GroqAgentConfig.isGeminiFreeProviderOrEndpoint(providerHint, agent.endpointUrl)) {
            return true
        }
        val endpoint = GroqAgentConfig.resolveEffectiveEndpoint(providerHint, agent.endpointUrl)
        val key = GroqAgentConfig.resolveAgentApiKey(providerHint, endpoint, agent.apiKey)
        return endpoint.isNotBlank() && key.isNotBlank()
    }

    fun hasCapability(agent: AiAgentEntity, capability: AutoFillCapability): Boolean = when (capability) {
        AutoFillCapability.PERSONA -> agent.canAutoFillPersona
        AutoFillCapability.OTP -> agent.canAutoFillOtp
        AutoFillCapability.CAPTCHA -> agent.canSolveCaptcha
        AutoFillCapability.CHECKPOINT_282 -> agent.canHandleCheckpoint282
        AutoFillCapability.TAP_DRAG -> agent.canAutoTapAndDrag
    }

    fun enabledCapabilityCount(agent: AiAgentEntity): Int =
        AutoFillCapability.entries.count { hasCapability(agent, it) }

    fun selectEntityForCapability(
        agents: List<AiAgentEntity>,
        primaryAgent: AiAgentEntity?,
        capability: AutoFillCapability
    ): AiAgentEntity? {
        val combined = buildList {
            if (primaryAgent != null) add(primaryAgent)
            addAll(agents)
        }.distinctBy { it.agentId.ifBlank { "${it.agentName}|${it.modelName}" } }
        val activePool = combined.filter { it.isActive }.ifEmpty { combined }
        val eligible = activePool.filter { hasCapability(it, capability) }
        if (eligible.isEmpty()) return null
        val primaryId = primaryAgent?.agentId
        return eligible.maxByOrNull { candidate ->
            val keyScore = if (hasValidCredentials(candidate)) 1000 else 0
            val specializationScore = (6 - enabledCapabilityCount(candidate).coerceIn(1, 5)) * 40
            val primaryTieBreaker = if (
                (primaryId != null && candidate.agentId == primaryId) || candidate.isAutoFillAssigned
            ) 25 else 0
            keyScore + specializationScore + primaryTieBreaker
        }
    }

    fun hasCapability(config: CustomAiAgentConfig, capability: AutoFillCapability): Boolean = when (capability) {
        AutoFillCapability.PERSONA -> config.canAutoFillPersona
        AutoFillCapability.OTP -> config.canAutoFillOtp
        AutoFillCapability.CAPTCHA -> config.canSolveCaptcha
        AutoFillCapability.CHECKPOINT_282 -> config.canHandleCheckpoint282
        AutoFillCapability.TAP_DRAG -> config.canAutoTapAndDrag
    }

    fun enabledCapabilityCount(config: CustomAiAgentConfig): Int =
        AutoFillCapability.entries.count { hasCapability(config, it) }

    fun selectConfigForCapability(
        pool: List<CustomAiAgentConfig>,
        primary: CustomAiAgentConfig?,
        capability: AutoFillCapability
    ): CustomAiAgentConfig? {
        val combined = buildList {
            if (primary != null && (primary.agentName.isNotBlank() || primary.agentId.isNotBlank() || primary.endpointUrl.isNotBlank() || primary.apiKey.isNotBlank())) {
                add(primary)
            }
            addAll(pool)
        }.distinctBy {
            it.agentId.ifBlank { "${it.agentName}|${it.provider}|${it.modelName}" }
        }
        val activePool = combined.filter { it.isActive }.ifEmpty { combined }
        val eligible = activePool.filter { hasCapability(it, capability) }
        if (eligible.isEmpty()) return null
        val primaryId = primary?.agentId?.takeIf { it.isNotBlank() }
        return eligible.maxByOrNull { candidate ->
            val keyScore = if (candidate.isGeminiFree() || candidate.resolveEndpointAndKey() != null) 1000 else 0
            val specializationScore = (6 - enabledCapabilityCount(candidate).coerceIn(1, 5)) * 40
            val primaryTieBreaker = if (
                (primaryId != null && candidate.agentId == primaryId) || candidate.isAutoFillAssigned
            ) 25 else 0
            keyScore + specializationScore + primaryTieBreaker
        }
    }
}
