package com.example.data.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.isolation.CaptchaVisionDecision
import com.example.isolation.VisionUiActionPlan
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "FirebaseGeminiFormAgent"

data class GeminiFormStepPlan(
    val actionType: String,
    val targetId: String = "",
    val personaField: String = "NONE",
    val literalValue: String = "",
    val buttonText: String = "",
    val tapXNorm: Float = -1f,
    val tapYNorm: Float = -1f,
    val reasoning: String = ""
)

object FirebaseGeminiFormAgent {

    const val PRIMARY_MODEL = GroqAgentConfig.GEMINI_DEFAULT_PRIMARY_MODEL
    const val FALLBACK_MODEL = GroqAgentConfig.GEMINI_DEFAULT_FALLBACK_MODEL

    private const val PRIMARY_TIMEOUT_MS = 25_000L
    private const val FALLBACK_TIMEOUT_MS = 35_000L

    private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
    private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
    private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
        "unavailable",
        "overloaded",
        "high demand",
        "resource exhausted",
        "resource_exhausted",
        "quota",
        "rate limit",
        "too many requests",
        "deadline exceeded"
    )

    private val personaSchema = Schema.obj(
        properties = mapOf(
            "fullName" to Schema.string("Full natural local name strictly in ASCII Latin romanization (no diacritics, no Kanji/Hangul/Cyrillic)"),
            "firstName" to Schema.string("First / given name in ASCII Latin romanization"),
            "lastName" to Schema.string("Last / family name in ASCII Latin romanization"),
            "dobMonth" to Schema.integer("Birth month 1..12"),
            "dobDay" to Schema.integer("Birth day 1..28"),
            "dobYear" to Schema.integer("Birth year 1962..1984 (age strictly over 40)"),
            "gender" to Schema.enumeration(listOf("Male", "Female"), "Gender"),
            "password" to Schema.string("Strong unique password >= 10 chars"),
            "twoFactorSecret" to Schema.string("16-char Base32 [A-Z2-7] secret")
        )
    )

    private val accountAutoFillSchema = Schema.obj(
        properties = mapOf(
            "displayName" to Schema.string("Realistic local display name strictly in ASCII Latin romanization"),
            "uid" to Schema.string("15-digit numeric UID starting with 1000"),
            "password" to Schema.string("Strong password"),
            "email" to Schema.string("Valid email ending in @vookmail.com"),
            "twoFactorSecret" to Schema.string("16-char Base32 [A-Z2-7] secret"),
            "configSpec" to Schema.string("Container config summary")
        )
    )

    private val formStepSchema = Schema.obj(
        properties = mapOf(
            "actionType" to Schema.enumeration(
                listOf("TYPE_VALUE", "SELECT_OPTION", "CLICK_BUTTON", "SCROLL_DOWN", "WAIT", "DONE"),
                "Next form interaction action"
            ),
            "targetId" to Schema.string("Exact pvId from domSnapshot for input/select/button, or empty"),
            "personaField" to Schema.enumeration(
                listOf(
                    "FULL_NAME",
                    "FIRST_NAME",
                    "LAST_NAME",
                    "EMAIL",
                    "PASSWORD",
                    "DOB_DAY",
                    "DOB_MONTH",
                    "DOB_YEAR",
                    "DOB_MM_DD_YYYY",
                    "DOB_YYYY_MM_DD",
                    "GENDER",
                    "LITERAL",
                    "NONE"
                ),
                "Which persona value to fill, LITERAL for custom value, or NONE"
            ),
            "literalValue" to Schema.string("Value when personaField is LITERAL or SELECT_OPTION, otherwise empty"),
            "buttonText" to Schema.string("Exact visible label of button to click when actionType is CLICK_BUTTON"),
            "tapXNorm" to Schema.double("Normalized tap X 0.0..1.0 or -1.0"),
            "tapYNorm" to Schema.double("Normalized tap Y 0.0..1.0 or -1.0"),
            "reasoning" to Schema.string("Brief explanation in Vietnamese")
        )
    )

    private val captchaSchema = Schema.obj(
        properties = mapOf(
            "screenType" to Schema.enumeration(
                listOf("TEXT_CAPTCHA", "CHECKBOX_CLICK", "SLIDER_DRAG", "IMAGE_GRID", "SELFIE_UPLOAD", "APPEAL_BUTTON", "NONE"),
                "Detected checkpoint or CAPTCHA type"
            ),
            "captchaText" to Schema.string("Exact characters/digits for TEXT_CAPTCHA or empty"),
            "buttonToClick" to Schema.string("Submit/verify button label"),
            "gridIndices" to Schema.array(Schema.integer(), "1-based indices for IMAGE_GRID"),
            "tapXNorm" to Schema.double("Normalized tap X 0.0..1.0 or -1.0"),
            "tapYNorm" to Schema.double("Normalized tap Y 0.0..1.0 or -1.0"),
            "dragStartXNorm" to Schema.double("Normalized slider start X or -1.0"),
            "dragStartYNorm" to Schema.double("Normalized slider start Y or -1.0"),
            "dragEndXNorm" to Schema.double("Normalized slider end X or -1.0"),
            "dragEndYNorm" to Schema.double("Normalized slider end Y or -1.0"),
            "reasoning" to Schema.string("Brief explanation in Vietnamese")
        )
    )

    private val visionNavSchema = Schema.obj(
        properties = mapOf(
            "actionType" to Schema.enumeration(
                listOf("TAP_COORDINATE", "DRAG_DROP", "SOLVE_CAPTCHA", "UPLOAD_SELFIE", "TYPE_TEXT", "SCROLL_SWIPE", "WAIT"),
                "Most effective UI action"
            ),
            "targetText" to Schema.string("Button or target label"),
            "inputText" to Schema.string("Text to type when TYPE_TEXT"),
            "tapXNorm" to Schema.double("Normalized tap X 0.0..1.0 or -1.0"),
            "tapYNorm" to Schema.double("Normalized tap Y 0.0..1.0 or -1.0"),
            "dragStartXNorm" to Schema.double("Normalized drag start X or -1.0"),
            "dragStartYNorm" to Schema.double("Normalized drag start Y or -1.0"),
            "dragEndXNorm" to Schema.double("Normalized drag end X or -1.0"),
            "dragEndYNorm" to Schema.double("Normalized drag end Y or -1.0"),
            "scrollDirection" to Schema.enumeration(listOf("DOWN", "UP"), "Scroll direction"),
            "reasoning" to Schema.string("Brief explanation in Vietnamese")
        )
    )

    private val audioCaptchaSchema = Schema.obj(
        properties = mapOf(
            "code" to Schema.string("Exact spoken CAPTCHA digits or alphanumeric characters concatenated without spaces"),
            "spokenTranscript" to Schema.string("Verbatim transcript of the spoken CAPTCHA audio clip"),
            "confidence" to Schema.enumeration(listOf("HIGH", "MEDIUM", "LOW"), "Confidence in transcription")
        )
    )

    private fun createPlainModel(
        modelName: String,
        level: ThinkingLevel,
        maxTokens: Int = 4096
    ): GenerativeModel = Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
        modelName = modelName,
        generationConfig = generationConfig {
            maxOutputTokens = maxTokens
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
        }
    )

    private fun createJsonModel(
        modelName: String,
        level: ThinkingLevel,
        schema: Schema,
        maxTokens: Int = 4096
    ): GenerativeModel = Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
        modelName = modelName,
        generationConfig = generationConfig {
            responseMimeType = "application/json"
            responseSchema = schema
            maxOutputTokens = maxTokens
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
        }
    )

    private fun resolveModelPair(
        requestedModel: String,
        primaryFactory: () -> GenerativeModel,
        fallbackFactory: () -> GenerativeModel
    ): Pair<GenerativeModel, GenerativeModel> {
        return if (requestedModel.equals(FALLBACK_MODEL, ignoreCase = true)) {
            fallbackFactory() to primaryFactory()
        } else {
            primaryFactory() to fallbackFactory()
        }
    }

    private val primaryTextModel by lazy { createPlainModel(PRIMARY_MODEL, ThinkingLevel.LOW, 4096) }
    private val fallbackTextModel by lazy { createPlainModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL, 4096) }

    private val primaryPersonaModel by lazy { createJsonModel(PRIMARY_MODEL, ThinkingLevel.LOW, personaSchema) }
    private val fallbackPersonaModel by lazy { createJsonModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL, personaSchema) }

    private val primaryAccountModel by lazy { createJsonModel(PRIMARY_MODEL, ThinkingLevel.LOW, accountAutoFillSchema) }
    private val fallbackAccountModel by lazy { createJsonModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL, accountAutoFillSchema) }

    private val primaryFormStepModel by lazy { createJsonModel(PRIMARY_MODEL, ThinkingLevel.LOW, formStepSchema) }
    private val fallbackFormStepModel by lazy { createJsonModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL, formStepSchema) }

    private val primaryCaptchaModel by lazy { createJsonModel(PRIMARY_MODEL, ThinkingLevel.LOW, captchaSchema) }
    private val fallbackCaptchaModel by lazy { createJsonModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL, captchaSchema) }

    private val primaryVisionNavModel by lazy { createJsonModel(PRIMARY_MODEL, ThinkingLevel.LOW, visionNavSchema) }
    private val fallbackVisionNavModel by lazy { createJsonModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL, visionNavSchema) }

    private val primaryAudioCaptchaModel by lazy { createJsonModel(PRIMARY_MODEL, ThinkingLevel.LOW, audioCaptchaSchema, 1024) }
    private val fallbackAudioCaptchaModel by lazy { createJsonModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL, audioCaptchaSchema, 1024) }

    internal fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase(Locale.US)
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary Gemini model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary Gemini model hit transient failure; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun pingGeminiFree(
        modelHint: String = PRIMARY_MODEL,
        agentLabel: String = GroqAgentConfig.GEMINI_FREE_PROVIDER_NAME
    ): GroqPingDiagnosticResult = withContext(Dispatchers.IO) {
        val checkedAt = GroqDiagnosticClient.currentTimestampLabel()
        val chosenModel = if (modelHint.equals(FALLBACK_MODEL, ignoreCase = true)) FALLBACK_MODEL else PRIMARY_MODEL
        val startNs = System.nanoTime()
        try {
            val (first, second) = resolveModelPair(chosenModel, { primaryTextModel }, { fallbackTextModel })
            val reply = runWithFallback(first, second) { model ->
                val sb = StringBuilder()
                model.generateContentStream("Reply with PONG only.").collect { chunk ->
                    chunk.text?.let { sb.append(it) }
                }
                sb.toString().trim()
            }
            val latency = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs).coerceAtLeast(1L)
            GroqPingDiagnosticResult(
                status = GroqDiagnosticStatus.SUCCESS,
                envKeyPresent = true,
                maskedKeyPreview = "App Check (Không cần API Key)",
                keySourceLabel = "$agentLabel • Firebase AI Logic",
                endpointUrl = GroqAgentConfig.GEMINI_FREE_ENDPOINT,
                modelUsed = "$chosenModel (Free)",
                httpCode = 200,
                latencyMs = latency,
                responseText = reply.ifBlank { "PONG" },
                statusMessage = "Kết nối Gemini Free thành công qua Firebase AI Logic (${latency}ms, model $chosenModel). Miễn phí & không cần API Key.",
                checkedAtLabel = checkedAt
            )
        } catch (e: TimeoutCancellationException) {
            val latency = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs).coerceAtLeast(1L)
            Log.e(TAG, "Gemini Free ping timed out", e)
            GroqPingDiagnosticResult(
                status = GroqDiagnosticStatus.NETWORK_ERROR,
                envKeyPresent = true,
                maskedKeyPreview = "App Check (Không cần API Key)",
                keySourceLabel = "$agentLabel • Firebase AI Logic",
                endpointUrl = GroqAgentConfig.GEMINI_FREE_ENDPOINT,
                modelUsed = chosenModel,
                latencyMs = latency,
                responseText = "TimeoutCancellationException",
                statusMessage = "Gemini Free hết thời gian chờ sau ${latency}ms. Kiểm tra kết nối mạng và thử lại.",
                checkedAtLabel = checkedAt
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val latency = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs).coerceAtLeast(1L)
            Log.e(TAG, "Gemini Free ping failed", e)
            val msg = e.localizedMessage.orEmpty()
            val status = when {
                msg.contains("app check", ignoreCase = true) || msg.contains("403") -> GroqDiagnosticStatus.AUTH_ERROR
                e is QuotaExceededException || msg.contains("429") -> GroqDiagnosticStatus.RATE_LIMITED
                else -> GroqDiagnosticStatus.HTTP_ERROR
            }
            GroqPingDiagnosticResult(
                status = status,
                envKeyPresent = true,
                maskedKeyPreview = "App Check (Không cần API Key)",
                keySourceLabel = "$agentLabel • Firebase AI Logic",
                endpointUrl = GroqAgentConfig.GEMINI_FREE_ENDPOINT,
                modelUsed = chosenModel,
                latencyMs = latency,
                responseText = msg.ifBlank { e.javaClass.simpleName },
                statusMessage = "Lỗi Gemini Free (${e.javaClass.simpleName}): ${msg.ifBlank { "Kiểm tra App Check hoặc kết nối mạng" }}",
                checkedAtLabel = checkedAt
            )
        }
    }

    suspend fun generatePersonaJson(
        profileName: String,
        countryHint: String,
        customSystemPrompt: String = "",
        modelHint: String = PRIMARY_MODEL
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val prompt = buildString {
                if (customSystemPrompt.isNotBlank()) append(customSystemPrompt).append("\n")
                val targetRegion = countryHint.trim().ifBlank { "local/VPN" }
                append("Tạo một nhân thân đăng ký Facebook hoàn toàn mới, ngẫu nhiên và tự nhiên cho hồ sơ '$profileName' (vùng local: $targetRegion). ")
                append("BẮT BUỘC: fullName, firstName, lastName đặt theo chuẩn tên địa phương của $targetRegion và viết hoàn toàn bằng chữ phiên âm Latin ASCII KHÔNG DẤU (ví dụ VN: 'Nguyen Van Hung', JP: 'Haruto Sato', KR: 'Minjun Kim', TH: 'Somchai Srisai'). ")
                append("TUỔI BẮT BUỘC TRÊN 40 TUỔI: dobYear trong khoảng 1962-1984. ")
                append("Trả về JSON khớp schema: fullName, firstName, lastName, dobMonth (1-12), dobDay (1-28), dobYear (1962-1984), gender ('Male' hoặc 'Female'), password mạnh (>=10 ký tự có chữ hoa, thường, số, ký tự đặc biệt), twoFactorSecret (16 ký tự Base32 [A-Z2-7]).")
            }
            val (first, second) = resolveModelPair(modelHint, { primaryPersonaModel }, { fallbackPersonaModel })
            val jsonString = runWithFallback(first, second) { model ->
                val buffer = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    chunk.text?.let { buffer.append(it) }
                }
                buffer.toString()
            }
            if (jsonString.isBlank()) {
                return@withContext Result.failure(IllegalStateException("Gemini Free trả về JSON rỗng."))
            }
            JSONObject(jsonString)
            Result.success(jsonString)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "generatePersonaJson timed out", e)
            Result.failure(IllegalStateException("Gemini Free tạo persona quá thời gian chờ.", e))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "generatePersonaJson failed", e)
            Result.failure(e)
        }
    }

    suspend fun generateAccountAutoFillJson(
        prompt: String,
        customSystemPrompt: String = "",
        modelHint: String = PRIMARY_MODEL
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val fullPrompt = buildString {
                if (customSystemPrompt.isNotBlank()) append(customSystemPrompt).append("\n")
                append(prompt)
            }
            val (first, second) = resolveModelPair(modelHint, { primaryAccountModel }, { fallbackAccountModel })
            val jsonString = runWithFallback(first, second) { model ->
                val buffer = StringBuilder()
                model.generateContentStream(fullPrompt).collect { chunk ->
                    chunk.text?.let { buffer.append(it) }
                }
                buffer.toString()
            }
            if (jsonString.isBlank()) {
                return@withContext Result.failure(IllegalStateException("Gemini Free trả về JSON tài khoản rỗng."))
            }
            JSONObject(jsonString)
            Result.success(jsonString)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "generateAccountAutoFillJson timed out", e)
            Result.failure(IllegalStateException("Gemini Free tạo tài khoản quá thời gian chờ.", e))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "generateAccountAutoFillJson failed", e)
            Result.failure(e)
        }
    }

    suspend fun decideSmartFormStep(
        pageUrl: String,
        pageTextSnippet: String,
        domSnapshotJson: String,
        personaGender: String,
        personaDobFormatted: String,
        previousHint: String = "",
        customSystemPrompt: String = "",
        screenshot: Bitmap? = null,
        modelHint: String = PRIMARY_MODEL
    ): Result<GeminiFormStepPlan> = withContext(Dispatchers.IO) {
        try {
            val prompt = buildString {
                if (customSystemPrompt.isNotBlank()) {
                    append("Chỉ dẫn bổ sung: $customSystemPrompt\n")
                }
                append("Bạn là AI Form-Filling Agent điều khiển biểu mẫu đăng ký trên WebView (URL: $pageUrl).\n")
                append("Thông tin cấu hình Persona: gender=$personaGender, birthday(MM/DD/YYYY)=$personaDobFormatted.\n")
                if (previousHint.isNotBlank()) {
                    append("Ghi chú bước trước: $previousHint\n")
                }
                if (pageTextSnippet.isNotBlank()) {
                    append("Văn bản trang (tóm tắt): ${pageTextSnippet.take(700)}\n")
                }
                append("Danh sách phần tử DOM hiển thị (mỗi phần tử có pvId, tag, type, label, value, disabled, xNorm, yNorm, options):\n")
                append(domSnapshotJson.take(3500))
                append("\n\nQuy tắc BẮT BUỘC:\n")
                append("1. Nếu thấy ô nhập tên/họ/email/mật khẩu/ngày sinh chưa có giá trị (value rỗng): chọn actionType='TYPE_VALUE', đặt targetId=pvId của ô đó, chọn đúng personaField (FIRST_NAME, LAST_NAME, FULL_NAME, EMAIL, PASSWORD, DOB_DAY, DOB_MONTH, DOB_YEAR, DOB_MM_DD_YYYY, DOB_YYYY_MM_DD) hoặc LITERAL.\n")
                append("2. Nếu thấy thẻ <select> hoặc combobox/dropdown ngày sinh/giới tính cần chọn: chọn actionType='SELECT_OPTION', targetId=pvId, và đặt personaField + literalValue phù hợp.\n")
                append("3. Nếu thấy nút radio/card giới tính (Female/Male/Nữ/Nam) chưa chọn: chọn actionType='CLICK_BUTTON' vào giới tính khớp '$personaGender'.\n")
                append("4. Nếu các ô nhập trên màn hiện tại đã có đủ giá trị (hoặc chỉ còn nút điều hướng) và có nút Next / Continue / Tiếp / Agree to all / I agree / Sign Up / Get started / Create new account đang bật: chọn actionType='CLICK_BUTTON', targetId=pvId của nút đó, buttonText=label chính xác của nút.\n")
                append("5. TUYỆT ĐỐI KHÔNG bấm 'Find my account', 'Find your account', 'I already have an account', 'Log in', 'Back', 'Cancel'. Trên màn có 'Get started' và 'Find my account', LUÔN bấm 'Get started'.\n")
                append("6. Nếu màn hình yêu cầu xác minh danh tính hoặc xác nhận con người ('confirm you're human', 'security check', 'checkpoint'): LUÔN chọn actionType='CLICK_BUTTON', targetId=pvId của nút 'Continue' hoặc 'Tiếp tục'.\n")
                append("7. Nếu nút xác nhận nằm ngoài màn hình bên dưới -> actionType='SCROLL_DOWN'. Nếu trang đang tải -> actionType='WAIT'.")
            }

            val (first, second) = resolveModelPair(modelHint, { primaryFormStepModel }, { fallbackFormStepModel })
            val jsonString = runWithFallback(first, second) { model ->
                val buffer = StringBuilder()
                val flow = if (screenshot != null && !screenshot.isRecycled) {
                    model.generateContentStream(
                        content {
                            image(screenshot)
                            text(prompt)
                        }
                    )
                } else {
                    model.generateContentStream(prompt)
                }
                flow.collect { chunk ->
                    chunk.text?.let { buffer.append(it) }
                }
                buffer.toString()
            }
            if (jsonString.isBlank()) {
                return@withContext Result.failure(IllegalStateException("Gemini Free không trả về kế hoạch điền form."))
            }
            Result.success(parseGeminiFormStepPlan(jsonString))
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "decideSmartFormStep timed out", e)
            Result.failure(IllegalStateException("Gemini Free phân tích form quá thời gian chờ.", e))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "decideSmartFormStep failed", e)
            Result.failure(e)
        }
    }

    internal fun parseGeminiFormStepPlan(jsonString: String): GeminiFormStepPlan {
        val root = JSONObject(jsonString)
        return GeminiFormStepPlan(
            actionType = root.optString("actionType", "WAIT").uppercase(Locale.US),
            targetId = root.optString("targetId").trim(),
            personaField = root.optString("personaField", "NONE").uppercase(Locale.US),
            literalValue = root.optString("literalValue").trim(),
            buttonText = root.optString("buttonText").trim(),
            tapXNorm = root.optDouble("tapXNorm", -1.0).toFloat(),
            tapYNorm = root.optDouble("tapYNorm", -1.0).toFloat(),
            reasoning = root.optString("reasoning").trim()
        )
    }

    suspend fun solveCheckpoint282WithVision(
        bitmap: Bitmap,
        prompt: String,
        customSystemPrompt: String = "",
        modelHint: String = PRIMARY_MODEL
    ): Result<CaptchaVisionDecision> = withContext(Dispatchers.IO) {
        try {
            val fullPrompt = buildString {
                if (customSystemPrompt.isNotBlank()) append(customSystemPrompt).append("\n")
                append(prompt)
            }
            val (first, second) = resolveModelPair(modelHint, { primaryCaptchaModel }, { fallbackCaptchaModel })
            val jsonString = runWithFallback(first, second) { model ->
                val buffer = StringBuilder()
                model.generateContentStream(
                    content {
                        image(bitmap)
                        text(fullPrompt)
                    }
                ).collect { chunk ->
                    chunk.text?.let { buffer.append(it) }
                }
                buffer.toString()
            }
            if (jsonString.isBlank()) {
                return@withContext Result.failure(IllegalStateException("Gemini Free Vision trả về rỗng."))
            }
            val root = JSONObject(jsonString)
            val arr = root.optJSONArray("gridIndices")
            val indices = buildList {
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val v = arr.optInt(i, -1)
                        if (v > 0) add(v)
                    }
                }
            }
            Result.success(
                CaptchaVisionDecision(
                    screenType = root.optString("screenType", "NONE"),
                    captchaText = root.optString("captchaText").trim(),
                    buttonToClick = root.optString("buttonToClick").trim(),
                    gridIndices = indices,
                    tapXNorm = root.optDouble("tapXNorm", -1.0).toFloat(),
                    tapYNorm = root.optDouble("tapYNorm", -1.0).toFloat(),
                    dragStartXNorm = root.optDouble("dragStartXNorm", -1.0).toFloat(),
                    dragStartYNorm = root.optDouble("dragStartYNorm", -1.0).toFloat(),
                    dragEndXNorm = root.optDouble("dragEndXNorm", -1.0).toFloat(),
                    dragEndYNorm = root.optDouble("dragEndYNorm", -1.0).toFloat(),
                    reasoning = root.optString("reasoning").trim()
                )
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "solveCheckpoint282WithVision timed out", e)
            Result.failure(IllegalStateException("Gemini Free giải CAPTCHA/282 quá thời gian chờ.", e))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "solveCheckpoint282WithVision failed", e)
            Result.failure(e)
        }
    }

    data class AudioCaptchaTranscription(
        val code: String = "",
        val spokenTranscript: String = "",
        val confidence: String = "LOW"
    )

    suspend fun transcribeAudioCaptcha(
        audioBytes: ByteArray,
        mimeType: String,
        pageTextHint: String = "",
        modelHint: String = PRIMARY_MODEL
    ): Result<AudioCaptchaTranscription> = withContext(Dispatchers.IO) {
        if (audioBytes.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Audio bytes trống"))
        }
        if (audioBytes.size > 15 * 1024 * 1024) {
            return@withContext Result.failure(IllegalArgumentException("Audio vượt quá 15MB"))
        }
        val safeMime = mimeType.trim().lowercase(Locale.US).ifBlank { "audio/mpeg" }
        try {
            val prompt = buildString {
                append("Listen carefully to this background audio CAPTCHA ('Hear this code') recording.\n")
                append("The speaker reads out a 6-digit verification code (e.g. '4 8 2 9 1 3', 'double four', 'oh' = 0), sometimes repeating the same 6-digit code twice through background noise.\n")
                if (pageTextHint.isNotBlank()) {
                    append("Page hint: ${pageTextHint.replace(Regex("\\s+"), " ").trim().take(240)}\n")
                }
                append("Return ONLY JSON matching the schema:\n")
                append("- spokenTranscript: exact words/digits heard in the audio.\n")
                append("- code: exact single 6-digit verification code (or alphanumeric characters if non-numeric), concatenated once with NO spaces, NO repetition, NO punctuation.\n")
                append("- confidence: HIGH, MEDIUM, or LOW.")
            }
            val (first, second) = resolveModelPair(modelHint, { primaryAudioCaptchaModel }, { fallbackAudioCaptchaModel })
            val jsonString = runWithFallback(first, second) { model ->
                val buffer = StringBuilder()
                model.generateContentStream(
                    content {
                        inlineData(audioBytes, safeMime)
                        text(prompt)
                    }
                ).collect { chunk ->
                    chunk.text?.let { buffer.append(it) }
                }
                buffer.toString()
            }
            if (jsonString.isBlank()) {
                return@withContext Result.failure(IllegalStateException("Gemini trả về kết quả nghe audio rỗng."))
            }
            val obj = JSONObject(jsonString)
            Result.success(
                AudioCaptchaTranscription(
                    code = obj.optString("code", "").trim(),
                    spokenTranscript = obj.optString("spokenTranscript", "").trim(),
                    confidence = obj.optString("confidence", "MEDIUM").trim()
                )
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "transcribeAudioCaptcha timed out", e)
            Result.failure(IllegalStateException("Nghe audio CAPTCHA quá thời gian chờ.", e))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "transcribeAudioCaptcha failed", e)
            Result.failure(e)
        }
    }

    suspend fun analyzeVisionScreenAction(
        bitmap: Bitmap,
        prompt: String,
        customSystemPrompt: String = "",
        modelHint: String = PRIMARY_MODEL
    ): Result<VisionUiActionPlan> = withContext(Dispatchers.IO) {
        try {
            val fullPrompt = buildString {
                if (customSystemPrompt.isNotBlank()) append(customSystemPrompt).append("\n")
                append(prompt)
            }
            val (first, second) = resolveModelPair(modelHint, { primaryVisionNavModel }, { fallbackVisionNavModel })
            val jsonString = runWithFallback(first, second) { model ->
                val buffer = StringBuilder()
                model.generateContentStream(
                    content {
                        image(bitmap)
                        text(fullPrompt)
                    }
                ).collect { chunk ->
                    chunk.text?.let { buffer.append(it) }
                }
                buffer.toString()
            }
            if (jsonString.isBlank()) {
                return@withContext Result.failure(IllegalStateException("Gemini Free Vision UI trả về rỗng."))
            }
            val root = JSONObject(jsonString)
            Result.success(
                VisionUiActionPlan(
                    actionType = root.optString("actionType", "WAIT").uppercase(Locale.US),
                    targetText = root.optString("targetText").trim(),
                    inputText = root.optString("inputText").trim(),
                    tapXNorm = root.optDouble("tapXNorm", -1.0).toFloat(),
                    tapYNorm = root.optDouble("tapYNorm", -1.0).toFloat(),
                    dragStartXNorm = root.optDouble("dragStartXNorm", -1.0).toFloat(),
                    dragStartYNorm = root.optDouble("dragStartYNorm", -1.0).toFloat(),
                    dragEndXNorm = root.optDouble("dragEndXNorm", -1.0).toFloat(),
                    dragEndYNorm = root.optDouble("dragEndYNorm", -1.0).toFloat(),
                    scrollDirection = root.optString("scrollDirection", "DOWN").uppercase(Locale.US),
                    reasoning = root.optString("reasoning").trim()
                )
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "analyzeVisionScreenAction timed out", e)
            Result.failure(IllegalStateException("Gemini Free Vision UI quá thời gian chờ.", e))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "analyzeVisionScreenAction failed", e)
            Result.failure(e)
        }
    }

    suspend fun generateTextReply(
        systemPrompt: String,
        messages: List<Pair<String, String>>,
        modelHint: String = PRIMARY_MODEL
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val combinedPrompt = buildString {
                if (systemPrompt.isNotBlank()) {
                    append("System instructions:\n").append(systemPrompt.trim()).append("\n\n")
                }
                messages.forEach { (role, text) ->
                    append(role.uppercase(Locale.US)).append(": ").append(text).append("\n")
                }
            }.trim()
            val (first, second) = resolveModelPair(modelHint, { primaryTextModel }, { fallbackTextModel })
            val reply = runWithFallback(first, second) { model ->
                val buffer = StringBuilder()
                model.generateContentStream(combinedPrompt).collect { chunk ->
                    chunk.text?.let { buffer.append(it) }
                }
                buffer.toString().trim()
            }
            if (reply.isBlank()) {
                Result.failure(IllegalStateException("Gemini Free trả về phản hồi rỗng."))
            } else {
                Result.success(reply)
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "generateTextReply timed out", e)
            Result.failure(IllegalStateException("Gemini Free quá thời gian chờ.", e))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "generateTextReply failed", e)
            Result.failure(e)
        }
    }

    fun streamTextReply(
        systemPrompt: String,
        messages: List<Pair<String, String>>,
        modelHint: String = PRIMARY_MODEL
    ): Flow<String> = flow {
        val combinedPrompt = buildString {
            if (systemPrompt.isNotBlank()) {
                append("System instructions:\n").append(systemPrompt.trim()).append("\n\n")
            }
            messages.forEach { (role, text) ->
                append(role.uppercase(Locale.US)).append(": ").append(text).append("\n")
            }
        }.trim()
        val (first, second) = resolveModelPair(modelHint, { primaryTextModel }, { fallbackTextModel })
        runWithFallback(first, second) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(combinedPrompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    emit(buffer.toString())
                }
            }
            if (buffer.isEmpty()) {
                throw IllegalStateException("Gemini Free trả về phản hồi rỗng.")
            }
        }
    }

    fun buildDomFormSnapshotJs(): String = """
        (function(){
            try {
                var vw = Math.max(1, window.innerWidth || 360);
                var vh = Math.max(1, window.innerHeight || 640);
                var seq = 1;
                var items = [];
                var els = Array.from(document.querySelectorAll(
                    'input, textarea, select, button, a, [role="button"], [role="link"], [role="radio"], [role="checkbox"], [role="switch"], [role="combobox"], div[aria-label], span[aria-label]'
                ));
                for(var i = 0; i < els.length && items.length < 32; i++){
                    var el = els[i];
                    var st = window.getComputedStyle(el);
                    if(!st || st.display === 'none' || st.visibility === 'hidden' || st.opacity === '0') continue;
                    var hiddenAnc = el.closest && el.closest('[aria-hidden="true"], [hidden], [inert]');
                    if(hiddenAnc) continue;
                    var r = el.getBoundingClientRect();
                    if(r.width < 6 || r.height < 6) continue;
                    var tag = el.tagName.toLowerCase();
                    var type = (el.type || '').toLowerCase();
                    if(tag === 'input' && type === 'hidden') continue;
                    var lbl = ((el.getAttribute('aria-label') || el.placeholder || el.innerText || el.textContent || '') + '').replace(/\s+/g, ' ').trim().slice(0, 56);
                    var href = (el.getAttribute && el.getAttribute('href') || '');
                    if(/\b(find my account|find your account|find account|already have an account|i already have an account|tìm tài khoản|đã có tài khoản)\b/i.test(lbl) || /\/login\/identify|\/recover\//i.test(href)) continue;
                    if(/^(back|go back|navigate up|previous|cancel|quay lại|trở lại|hủy)$/i.test(lbl)) continue;
                    var pvId = el.getAttribute('data-pv-gemini-id');
                    if(!pvId){
                        pvId = 'pvg_' + (seq++) + '_' + Date.now();
                        el.setAttribute('data-pv-gemini-id', pvId);
                    }
                    var opts = '';
                    if(tag === 'select' && el.options){
                        opts = Array.from(el.options).slice(0, 8).map(function(o){ return (o.text || o.value || '').trim(); }).join(',');
                    }
                    items.push({
                        pvId: pvId,
                        tag: tag,
                        type: type,
                        name: (el.name || el.id || '').slice(0, 32),
                        label: lbl,
                        value: (tag === 'input' || tag === 'textarea' || tag === 'select') ? String(el.value || '').slice(0, 32) : '',
                        disabled: !!el.disabled || el.getAttribute('aria-disabled') === 'true',
                        checked: !!el.checked || el.getAttribute('aria-checked') === 'true',
                        xNorm: Number(((r.left + r.width / 2) / vw).toFixed(2)),
                        yNorm: Number(((r.top + r.height / 2) / vh).toFixed(2)),
                        options: opts
                    });
                }
                return JSON.stringify({
                    url: String(window.location && window.location.href || ''),
                    text: ((document.body && document.body.innerText) ? document.body.innerText : '').replace(/\s+/g, ' ').trim().slice(0, 700),
                    elements: items
                });
            } catch(e) {
                return '';
            }
        })();
    """.trimIndent()

    fun buildFocusOrResolveGeminiElementJs(pvId: String): String {
        val qId = JSONObject.quote(pvId)
        return """
            (function(){
                try {
                    var el = document.querySelector('[data-pv-gemini-id="' + $qId + '"]');
                    if(!el) return JSON.stringify({found:false});
                    try { el.scrollIntoView({behavior:'auto', block:'center'}); } catch(_e){}
                    var vw = Math.max(1, window.innerWidth || 360);
                    var vh = Math.max(1, window.innerHeight || 640);
                    var r = el.getBoundingClientRect();
                    var tag = String(el.tagName || '');
                    var tid = el.getAttribute('data-pv-human-target');
                    if(!tid){
                        tid = 'pv_g_t_' + Date.now() + '_' + Math.floor(Math.random()*10000);
                        el.setAttribute('data-pv-human-target', tid);
                    }
                    return JSON.stringify({
                        found: true,
                        humanTargetId: tid,
                        tagName: tag,
                        inputType: String(el.type || ''),
                        label: ((el.getAttribute('aria-label') || el.placeholder || el.innerText || '') + '').trim().slice(0, 48),
                        xNorm: r.width > 0 ? Math.max(0.03, Math.min(0.97, (r.left + r.width / 2) / vw)) : -1,
                        yNorm: r.height > 0 ? Math.max(0.03, Math.min(0.97, (r.top + r.height / 2) / vh)) : -1
                    });
                } catch(e) {
                    return JSON.stringify({found:false});
                }
            })();
        """.trimIndent()
    }
}
