package com.example.isolation

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

enum class MlKitOcrHandoffPhase(val label: String) {
    OCR_RECOGNIZED_PRE_GROQ("OCR xong • Chờ AI Agent"),
    SOLVED_DIRECT_ZERO_TOKEN("ML Kit giải 0-Token"),
    GROQ_AGENT_RESPONDED("AI Agent đã xử lý"),
    GROQ_AGENT_FAILED("AI Agent lỗi");

    companion object {
        fun fromNameOrDefault(raw: String): MlKitOcrHandoffPhase {
            return entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) }
                ?: OCR_RECOGNIZED_PRE_GROQ
        }
    }
}

data class MlKitOcrDebugEvent(
    val eventId: String,
    val timestampMs: Long,
    val slotIndex: Int,
    val appName: String,
    val pageUrl: String,
    val pageTextSnippet: String = "",
    val usedCroppedRegion: Boolean = false,
    val cropSummary: String = "Full viewport",
    val rawRecognizedLines: List<String> = emptyList(),
    val rawRecognizedNumbers: List<String> = emptyList(),
    val selectedCandidate: String = "",
    val detectedNumber: String = "",
    val mlKitReason: String = "",
    val phase: MlKitOcrHandoffPhase = MlKitOcrHandoffPhase.OCR_RECOGNIZED_PRE_GROQ,
    val targetAgentName: String = "",
    val targetAgentProvider: String = "",
    val targetAgentModel: String = "",
    val promptPayloadToAgent: String = "",
    val agentResponseSummary: String = ""
) {
    fun toJsonObject(): JSONObject {
        return JSONObject().apply {
            put("eventId", eventId)
            put("timestampMs", timestampMs)
            put("slotIndex", slotIndex)
            put("appName", appName)
            put("pageUrl", pageUrl)
            put("pageTextSnippet", pageTextSnippet)
            put("usedCroppedRegion", usedCroppedRegion)
            put("cropSummary", cropSummary)
            put("rawRecognizedLines", JSONArray(rawRecognizedLines))
            put("rawRecognizedNumbers", JSONArray(rawRecognizedNumbers))
            put("selectedCandidate", selectedCandidate)
            put("detectedNumber", detectedNumber)
            put("mlKitReason", mlKitReason)
            put("phase", phase.name)
            put("targetAgentName", targetAgentName)
            put("targetAgentProvider", targetAgentProvider)
            put("targetAgentModel", targetAgentModel)
            put("promptPayloadToAgent", promptPayloadToAgent)
            put("agentResponseSummary", agentResponseSummary)
        }
    }

    fun toJsonString(): String = toJsonObject().toString()

    fun formatShareableSummary(): String = buildString {
        appendLine("[$appName • :prism_clone_$slotIndex] ${phase.label}")
        appendLine("URL: $pageUrl")
        appendLine("Region: $cropSummary (cropped=$usedCroppedRegion)")
        if (selectedCandidate.isNotBlank()) appendLine("Candidate: $selectedCandidate")
        if (detectedNumber.isNotBlank()) appendLine("Detected Number: $detectedNumber")
        if (rawRecognizedNumbers.isNotEmpty()) {
            appendLine("Numbers: ${rawRecognizedNumbers.joinToString(", ")}")
        }
        if (rawRecognizedLines.isNotEmpty()) {
            appendLine("Raw Lines: ${rawRecognizedLines.joinToString(" | ")}")
        }
        if (promptPayloadToAgent.isNotBlank()) {
            appendLine("Pre-Groq Prompt: $promptPayloadToAgent")
        }
        if (agentResponseSummary.isNotBlank()) {
            appendLine("Agent Result ($targetAgentName / $targetAgentModel): $agentResponseSummary")
        }
    }.trim()

    companion object {
        fun fromJsonObject(obj: JSONObject): MlKitOcrDebugEvent {
            fun readStringList(key: String): List<String> {
                val arr = obj.optJSONArray(key) ?: return emptyList()
                return buildList {
                    for (i in 0 until arr.length()) {
                        val value = arr.optString(i, "").trim()
                        if (value.isNotEmpty()) add(value)
                    }
                }
            }
            return MlKitOcrDebugEvent(
                eventId = obj.optString("eventId", "").ifBlank { java.util.UUID.randomUUID().toString() },
                timestampMs = obj.optLong("timestampMs", System.currentTimeMillis()),
                slotIndex = obj.optInt("slotIndex", 0),
                appName = obj.optString("appName", ""),
                pageUrl = obj.optString("pageUrl", ""),
                pageTextSnippet = obj.optString("pageTextSnippet", ""),
                usedCroppedRegion = obj.optBoolean("usedCroppedRegion", false),
                cropSummary = obj.optString("cropSummary", "Full viewport"),
                rawRecognizedLines = readStringList("rawRecognizedLines"),
                rawRecognizedNumbers = readStringList("rawRecognizedNumbers"),
                selectedCandidate = obj.optString("selectedCandidate", ""),
                detectedNumber = obj.optString("detectedNumber", ""),
                mlKitReason = obj.optString("mlKitReason", ""),
                phase = MlKitOcrHandoffPhase.fromNameOrDefault(obj.optString("phase", "")),
                targetAgentName = obj.optString("targetAgentName", ""),
                targetAgentProvider = obj.optString("targetAgentProvider", ""),
                targetAgentModel = obj.optString("targetAgentModel", ""),
                promptPayloadToAgent = obj.optString("promptPayloadToAgent", ""),
                agentResponseSummary = obj.optString("agentResponseSummary", "")
            )
        }

        fun fromJsonOrNull(raw: String?): MlKitOcrDebugEvent? {
            if (raw.isNullOrBlank()) return null
            return try {
                fromJsonObject(JSONObject(raw))
            } catch (_: Exception) {
                null
            }
        }
    }
}

object MlKitOcrDebugBus {
    const val ACTION_MLKIT_OCR_DEBUG_EVENT = "com.example.action.MLKIT_OCR_DEBUG_EVENT"
    const val EXTRA_EVENT_JSON = "extra_mlkit_ocr_debug_event_json"
    private const val PREFS_NAME = "mlkit_ocr_debug_prefs"
    private const val KEY_EVENTS_JSON = "events_json"
    private const val KEY_PAUSED = "stream_paused"
    private const val MAX_EVENTS = 25

    private val lock = Any()
    private var initialized = false

    private val _events = MutableStateFlow<List<MlKitOcrDebugEvent>>(emptyList())
    val events: StateFlow<List<MlKitOcrDebugEvent>> = _events.asStateFlow()

    private val _isPaused = MutableStateFlow(false)
    val isPaused: StateFlow<Boolean> = _isPaused.asStateFlow()

    fun init(context: Context) {
        synchronized(lock) {
            if (initialized) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            _isPaused.value = prefs.getBoolean(KEY_PAUSED, false)
            val rawJson = prefs.getString(KEY_EVENTS_JSON, null)
            _events.value = decodeEventList(rawJson)
            initialized = true
        }
    }

    fun emitFromAnyProcess(context: Context, event: MlKitOcrDebugEvent) {
        try {
            val intent = Intent(ACTION_MLKIT_OCR_DEBUG_EVENT).apply {
                setPackage(context.packageName)
                setClass(context, MlKitOcrDebugReceiver::class.java)
                putExtra(EXTRA_EVENT_JSON, event.toJsonString())
            }
            context.sendBroadcast(intent)
        } catch (_: Exception) {
            // Fallback silently if broadcast cannot be dispatched
        }
    }

    fun recordEvent(context: Context?, event: MlKitOcrDebugEvent) {
        synchronized(lock) {
            if (context != null && !initialized) {
                val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                _isPaused.value = prefs.getBoolean(KEY_PAUSED, false)
                _events.value = decodeEventList(prefs.getString(KEY_EVENTS_JSON, null))
                initialized = true
            }
            if (_isPaused.value) return

            val current = _events.value.toMutableList()
            val existingIdx = current.indexOfFirst { it.eventId == event.eventId }
            if (existingIdx >= 0) {
                current[existingIdx] = event
            } else {
                current.add(0, event)
            }
            val capped = current
                .sortedByDescending { it.timestampMs }
                .take(MAX_EVENTS)
            _events.value = capped
            if (context != null) {
                persistEventsLocked(context, capped)
            }
        }
    }

    fun setPaused(context: Context?, paused: Boolean) {
        synchronized(lock) {
            _isPaused.value = paused
            context?.applicationContext
                ?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                ?.edit()
                ?.putBoolean(KEY_PAUSED, paused)
                ?.apply()
        }
    }

    fun clear(context: Context?) {
        synchronized(lock) {
            _events.value = emptyList()
            context?.applicationContext
                ?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                ?.edit()
                ?.remove(KEY_EVENTS_JSON)
                ?.apply()
        }
    }

    fun resetForTests() {
        synchronized(lock) {
            initialized = false
            _isPaused.value = false
            _events.value = emptyList()
        }
    }

    private fun persistEventsLocked(context: Context, list: List<MlKitOcrDebugEvent>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJsonObject()) }
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_EVENTS_JSON, arr.toString())
            .apply()
    }

    internal fun decodeEventList(rawJson: String?): List<MlKitOcrDebugEvent> {
        if (rawJson.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(rawJson)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    add(MlKitOcrDebugEvent.fromJsonObject(obj))
                }
            }.sortedByDescending { it.timestampMs }.take(MAX_EVENTS)
        } catch (_: Exception) {
            emptyList()
        }
    }
}
