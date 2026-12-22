package com.example.isolation

import android.util.Base64
import android.webkit.CookieManager
import com.example.data.ai.FirebaseGeminiFormAgent
import com.example.data.ai.GroqAgentConfig
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

data class HearButtonLocation(
    val found: Boolean,
    val targetId: String = "",
    val tapXNorm: Float = -1f,
    val tapYNorm: Float = -1f,
    val needsScrollWait: Boolean = false,
    val label: String = "",
    val hasAudioElement: Boolean = false,
    val audioSrc: String = ""
)

data class CapturedAudioPayload(
    val ready: Boolean,
    val hasData: Boolean,
    val url: String = "",
    val mimeType: String = "",
    val b64Data: String = "",
    val captureCount: Int = 0
)

data class BackgroundCaptchaDetection(
    val ready: Boolean,
    val hasHearControl: Boolean = false,
    val hasAudioElement: Boolean = false,
    val expectSixDigits: Boolean = false,
    val signature: String = ""
)

data class AudioCaptchaSolveResult(
    val solved: Boolean,
    val code: String = "",
    val spokenTranscript: String = "",
    val engineUsed: String = "",
    val reason: String = ""
)

object AudioCaptchaSolver {

    private const val GROQ_AUDIO_TRANSCRIPTIONS_ENDPOINT = "https://api.groq.com/openai/v1/audio/transcriptions"
    private const val GROQ_WHISPER_MODEL = "whisper-large-v3-turbo"
    private const val MAX_AUDIO_BYTES = 12 * 1024 * 1024

    private val AUDIO_CAPTCHA_NAV_URL_REGEX = Regex(
        "(?i)(^data:audio/|tfbimageaudio|captcha[^?#]*audio|audio[^?#]*captcha|getaudio|audio_challenge|recaptcha/api2/payload|[?&](?:mime|type|format)=audio|\\.(?:mp3|wav|ogg|m4a|aac|opus)(?:[?#]|$))"
    )

    fun isAudioCaptchaNavigationUrl(url: String?): Boolean {
        val raw = url?.trim().orEmpty()
        if (raw.isEmpty()) return false
        return AUDIO_CAPTCHA_NAV_URL_REGEX.containsMatchIn(raw)
    }

    private val audioHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val WORD_TO_DIGIT = mapOf(
        "zero" to "0", "oh" to "0", "o" to "0", "naught" to "0", "nil" to "0",
        "không" to "0", "khong" to "0", "linh" to "0", "lẻ" to "0", "le" to "0",
        "one" to "1", "won" to "1", "một" to "1", "mot" to "1", "mốt" to "1",
        "two" to "2", "too" to "2", "hai" to "2",
        "three" to "3", "tree" to "3", "ba" to "3",
        "four" to "4", "for" to "4", "bốn" to "4", "bon" to "4", "tư" to "4", "tu" to "4",
        "five" to "5", "năm" to "5", "nam" to "5", "lăm" to "5", "lam" to "5", "nhăm" to "5",
        "six" to "6", "sáu" to "6", "sau" to "6",
        "seven" to "7", "bảy" to "7", "bay" to "7", "bẩy" to "7",
        "eight" to "8", "ate" to "8", "tám" to "8", "tam" to "8",
        "nine" to "9", "niner" to "9", "chín" to "9", "chin" to "9"
    )

    private val MULTIPLIER_WORDS = mapOf(
        "double" to 2,
        "triple" to 3
    )

    private val PHONETIC_LETTER_MAP = mapOf(
        "alpha" to "A", "alfa" to "A",
        "bravo" to "B",
        "charlie" to "C",
        "delta" to "D",
        "echo" to "E",
        "foxtrot" to "F",
        "golf" to "G",
        "hotel" to "H",
        "india" to "I",
        "juliet" to "J", "juliett" to "J",
        "kilo" to "K",
        "lima" to "L",
        "mike" to "M",
        "november" to "N",
        "oscar" to "O",
        "papa" to "P",
        "quebec" to "Q",
        "romeo" to "R",
        "sierra" to "S",
        "tango" to "T",
        "uniform" to "U",
        "victor" to "V",
        "whiskey" to "W",
        "xray" to "X", "x-ray" to "X",
        "yankee" to "Y",
        "zulu" to "Z"
    )

    private val FILLER_PHRASES_REGEX = Regex(
        "(?i)\\b(please|enter|type|the|security|verification|confirmation|captcha|audio|code|number|numbers|digits?|characters?|is|are|was|once|again|repeat|repeated|hear|listen|your|this|mã|của|bạn|là|vui|lòng|nhập|nghe|lại)\\b"
    )

    fun parseHearButtonLocation(rawJsResult: String): HearButtonLocation? {
        val decoded = IsolatedAiAutomationExecutor.decodeJsStringResult(rawJsResult)
        if (decoded.isBlank() || decoded == "null") return null
        return runCatching {
            val obj = JSONObject(decoded)
            HearButtonLocation(
                found = obj.optBoolean("found", false),
                targetId = obj.optString("targetId", "").trim(),
                tapXNorm = obj.optDouble("tapXNorm", -1.0).toFloat(),
                tapYNorm = obj.optDouble("tapYNorm", -1.0).toFloat(),
                needsScrollWait = obj.optBoolean("needsScrollWait", false),
                label = obj.optString("label", "").trim(),
                hasAudioElement = obj.optBoolean("hasAudioElement", false),
                audioSrc = obj.optString("audioSrc", "").trim()
            )
        }.getOrNull()
    }

    fun parseCapturedAudioPayload(rawJsResult: String): CapturedAudioPayload? {
        val decoded = IsolatedAiAutomationExecutor.decodeJsStringResult(rawJsResult)
        if (decoded.isBlank() || decoded == "null") return null
        return runCatching {
            val obj = JSONObject(decoded)
            CapturedAudioPayload(
                ready = obj.optBoolean("ready", false),
                hasData = obj.optBoolean("hasData", false),
                url = obj.optString("url", "").trim(),
                mimeType = obj.optString("mimeType", "").trim(),
                b64Data = obj.optString("b64Data", "").trim(),
                captureCount = obj.optInt("captureCount", 0)
            )
        }.getOrNull()
    }

    fun parseBackgroundCaptchaDetection(rawJsResult: String): BackgroundCaptchaDetection? {
        val decoded = IsolatedAiAutomationExecutor.decodeJsStringResult(rawJsResult)
        if (decoded.isBlank() || decoded == "null") return null
        return runCatching {
            val obj = JSONObject(decoded)
            BackgroundCaptchaDetection(
                ready = obj.optBoolean("ready", false),
                hasHearControl = obj.optBoolean("hasHearControl", false),
                hasAudioElement = obj.optBoolean("hasAudioElement", false),
                expectSixDigits = obj.optBoolean("expectSixDigits", false),
                signature = obj.optString("signature", "").trim()
            )
        }.getOrNull()
    }

    fun decodeBase64AudioOrNull(b64Data: String): ByteArray? {
        val cleaned = b64Data.trim()
            .substringAfter("base64,", b64Data.trim())
            .replace("\\s+".toRegex(), "")
        if (cleaned.length < 32) return null
        return runCatching {
            Base64.decode(cleaned, Base64.DEFAULT).takeIf { it.size >= 256 }
        }.getOrNull()
    }

    fun detectAudioMimeType(
        rawMime: String,
        urlHint: String,
        bytes: ByteArray? = null
    ): String {
        if (bytes != null && bytes.size >= 12) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            val b2 = bytes[2].toInt() and 0xFF
            val b3 = bytes[3].toInt() and 0xFF
            if (b0 == 'R'.code && b1 == 'I'.code && b2 == 'F'.code && b3 == 'F'.code) return "audio/wav"
            if (b0 == 'O'.code && b1 == 'g'.code && b2 == 'g'.code && b3 == 'S'.code) return "audio/ogg"
            if (b0 == 'f'.code && b1 == 'L'.code && b2 == 'a'.code && b3 == 'C'.code) return "audio/flac"
            if (b0 == 'I'.code && b1 == 'D'.code && b2 == '3'.code) return "audio/mpeg"
            if (b0 == 0xFF && (b1 and 0xE0) == 0xE0) return "audio/mpeg"
            if (bytes[4].toInt() == 'f'.code && bytes[5].toInt() == 't'.code &&
                bytes[6].toInt() == 'y'.code && bytes[7].toInt() == 'p'.code
            ) return "audio/mp4"
        }
        val m = rawMime.lowercase(Locale.US).substringBefore(";").trim()
        if (m.startsWith("audio/")) return m
        val u = urlHint.lowercase(Locale.US)
        return when {
            u.contains(".wav") -> "audio/wav"
            u.contains(".ogg") || u.contains(".opus") -> "audio/ogg"
            u.contains(".m4a") || u.contains(".mp4") -> "audio/mp4"
            u.contains(".webm") -> "audio/webm"
            else -> "audio/mpeg"
        }
    }

    suspend fun downloadAudioWithWebViewCookies(
        audioUrl: String,
        pageUrl: String,
        userAgent: String
    ): Pair<ByteArray, String>? = withContext(Dispatchers.IO) {
        val url = audioUrl.trim()
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            return@withContext null
        }
        val cookieHeader = runCatching {
            val mgr = CookieManager.getInstance()
            mgr.getCookie(url).orEmpty().ifBlank { mgr.getCookie(pageUrl).orEmpty() }
        }.getOrDefault("")
        val reqBuilder = Request.Builder()
            .url(url)
            .get()
            .header("Accept", "audio/*,*/*;q=0.8")
        if (userAgent.isNotBlank()) reqBuilder.header("User-Agent", userAgent)
        if (pageUrl.isNotBlank()) reqBuilder.header("Referer", pageUrl)
        if (cookieHeader.isNotBlank()) reqBuilder.header("Cookie", cookieHeader)

        runCatching {
            audioHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val bytes = resp.body?.bytes() ?: return@use null
                if (bytes.size < 256 || bytes.size > MAX_AUDIO_BYTES) return@use null
                val headerMime = resp.header("Content-Type").orEmpty()
                val mime = detectAudioMimeType(headerMime, url, bytes)
                bytes to mime
            }
        }.getOrNull()
    }

    fun normalizeSpokenCaptchaCode(
        rawCode: String,
        spokenTranscript: String = "",
        expectNumericOnly: Boolean = false
    ): String {
        val directClean = rawCode.replace(Regex("[^A-Za-z0-9]"), "")
        if (directClean.length == 6 && directClean.all { it.isDigit() }) {
            return directClean
        }
        if (directClean.length == 12 && directClean.all { it.isDigit() } &&
            directClean.substring(0, 6) == directClean.substring(6, 12)
        ) {
            return directClean.substring(0, 6)
        }
        if (expectNumericOnly && directClean.length == 6) {
            val repaired = directClean.map { ch ->
                when (ch) {
                    'O', 'o', 'Q' -> '0'
                    'I', 'i', 'l' -> '1'
                    'Z', 'z' -> '2'
                    'S', 's' -> '5'
                    'B' -> '8'
                    else -> ch
                }
            }.joinToString("")
            if (repaired.all { it.isDigit() }) return repaired
        }
        if (!expectNumericOnly && directClean.length in 5..8 && directClean.all { it.isLetterOrDigit() }) {
            return directClean
        }

        val combined = listOf(rawCode, spokenTranscript)
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .trim()
        if (combined.isBlank()) return ""

        // Try direct 6 digits inside combined text first
        Regex("(?<!\\d)(\\d{6})(?!\\d)").find(combined)?.groupValues?.getOrNull(1)?.let {
            return it
        }
        // Try spaced/punctuated 6 digits (e.g. "4, 8, 2, 9, 1, 3")
        Regex("(?:^|\\D)(\\d(?:[\\s,.;\\-]{1,3}\\d){5})(?:$|\\D)").find(combined)?.groupValues?.getOrNull(1)?.let { spaced ->
            val onlyDigits = spaced.replace(Regex("\\D"), "")
            if (onlyDigits.length == 6) return onlyDigits
        }

        val stripped = FILLER_PHRASES_REGEX.replace(combined, " ")
        val tokens = stripped
            .replace(Regex("[,.;:!?()\\[\\]\"]"), " ")
            .trim()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }

        val mappedDigits = StringBuilder()
        val mappedAlphaNum = StringBuilder()
        var pendingRepeat = 1
        for (tok in tokens) {
            val lower = tok.lowercase(Locale.US)
            val mult = MULTIPLIER_WORDS[lower]
            if (mult != null) {
                pendingRepeat = mult
                continue
            }
            val repeatCount = pendingRepeat
            pendingRepeat = 1
            val wordDigit = WORD_TO_DIGIT[lower]
            if (wordDigit != null) {
                repeat(repeatCount) {
                    mappedDigits.append(wordDigit)
                    mappedAlphaNum.append(wordDigit)
                }
                continue
            }
            val phonetic = PHONETIC_LETTER_MAP[lower]
            if (phonetic != null) {
                repeat(repeatCount) { mappedAlphaNum.append(phonetic) }
                continue
            }
            val digitsOnly = tok.filter { it.isDigit() }
            if (digitsOnly.isNotEmpty() && tok.all { it.isDigit() || it == '-' || it == '_' }) {
                repeat(repeatCount) {
                    mappedDigits.append(digitsOnly)
                    mappedAlphaNum.append(digitsOnly)
                }
                continue
            }
            if (tok.length == 1 && tok[0].isLetterOrDigit()) {
                repeat(repeatCount) {
                    if (tok[0].isDigit()) mappedDigits.append(tok[0])
                    mappedAlphaNum.append(tok[0])
                }
            } else if (tok.length in 2..8 && tok.all { it.isLetterOrDigit() } && !expectNumericOnly) {
                mappedAlphaNum.append(tok)
            }
        }

        val digitsStr = mappedDigits.toString()
        if (digitsStr.length == 6) return digitsStr
        // When Facebook repeats the 6-digit code twice in the audio ("4 8 2 9 1 3 ... 4 8 2 9 1 3")
        if (digitsStr.length == 12 && digitsStr.substring(0, 6) == digitsStr.substring(6, 12)) {
            return digitsStr.substring(0, 6)
        }
        if (digitsStr.length > 6) {
            // Look for an identical repeated 6-digit window or take first 6 digits
            for (i in 0..(digitsStr.length - 6)) {
                val window = digitsStr.substring(i, i + 6)
                if (digitsStr.indexOf(window, i + 6) >= 0) return window
            }
            return digitsStr.take(6)
        }

        val alphaNumStr = mappedAlphaNum.toString()
        if (alphaNumStr.length in 4..8 && (!expectNumericOnly || alphaNumStr.all { it.isDigit() })) {
            return alphaNumStr
        }
        if (directClean.length in 4..8) return directClean
        return ""
    }

    private suspend fun transcribeViaGroqWhisperIfConfigured(
        audioBytes: ByteArray,
        mimeType: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val groqKey = GroqAgentConfig.readBuildConfigGroqKey()
        if (groqKey.isBlank()) {
            return@withContext Result.failure(IllegalStateException("GROQ_API_KEY chưa được cấu hình"))
        }
        val ext = when {
            mimeType.contains("wav") -> "wav"
            mimeType.contains("ogg") -> "ogg"
            mimeType.contains("mp4") || mimeType.contains("m4a") -> "m4a"
            mimeType.contains("webm") -> "webm"
            else -> "mp3"
        }
        try {
            val multipart = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart(
                    "file",
                    "captcha.$ext",
                    audioBytes.toRequestBody(mimeType.toMediaType())
                )
                .addFormDataPart("model", GROQ_WHISPER_MODEL)
                .addFormDataPart("language", "en")
                .addFormDataPart("prompt", "Spoken verification code digits one by one, e.g. 4 8 2 9 1 3.")
                .addFormDataPart("response_format", "json")
                .build()

            val request = Request.Builder()
                .url(GROQ_AUDIO_TRANSCRIPTIONS_ENDPOINT)
                .header("Authorization", "Bearer $groqKey")
                .post(multipart)
                .build()

            audioHttpClient.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("Groq Whisper HTTP ${resp.code}"))
                }
                val text = JSONObject(body).optString("text", "").trim()
                if (text.isBlank()) {
                    Result.failure(IllegalStateException("Groq Whisper trả về rỗng"))
                } else {
                    Result.success(text)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun solveAudioCaptcha(
        audioBytes: ByteArray,
        mimeType: String,
        pageTextHint: String
    ): AudioCaptchaSolveResult {
        if (audioBytes.size < 256) {
            return AudioCaptchaSolveResult(
                solved = false,
                reason = "Dữ liệu audio CAPTCHA quá ngắn hoặc rỗng."
            )
        }
        val expectNumericOnly = MlKitCaptchaSolver.isNumericChallengeHint(pageTextHint)
        val safeMime = detectAudioMimeType(mimeType, "", audioBytes)

        val geminiRes = FirebaseGeminiFormAgent.transcribeAudioCaptcha(
            audioBytes = audioBytes,
            mimeType = safeMime,
            pageTextHint = pageTextHint
        )
        geminiRes.onSuccess { tr ->
            val normalized = normalizeSpokenCaptchaCode(
                rawCode = tr.code,
                spokenTranscript = tr.spokenTranscript,
                expectNumericOnly = expectNumericOnly
            )
            if (normalized.isNotBlank()) {
                return AudioCaptchaSolveResult(
                    solved = true,
                    code = normalized,
                    spokenTranscript = tr.spokenTranscript.ifBlank { tr.code },
                    engineUsed = "HearCode + Gemini Audio",
                    reason = "Nghe 'Hear this code' thành công ($normalized)"
                )
            }
        }

        val whisperRes = transcribeViaGroqWhisperIfConfigured(audioBytes, safeMime)
        whisperRes.onSuccess { transcript ->
            val normalized = normalizeSpokenCaptchaCode(
                rawCode = transcript,
                spokenTranscript = transcript,
                expectNumericOnly = expectNumericOnly
            )
            if (normalized.isNotBlank()) {
                return AudioCaptchaSolveResult(
                    solved = true,
                    code = normalized,
                    spokenTranscript = transcript,
                    engineUsed = "HearCode + Whisper",
                    reason = "Nghe 'Hear this code' (Whisper) thành công ($normalized)"
                )
            }
        }

        val errMsg = geminiRes.exceptionOrNull()?.localizedMessage
            ?: whisperRes.exceptionOrNull()?.localizedMessage
            ?: "Không nhận diện được mã từ file âm thanh"
        return AudioCaptchaSolveResult(
            solved = false,
            engineUsed = "HearCode Audio",
            reason = errMsg
        )
    }
}
