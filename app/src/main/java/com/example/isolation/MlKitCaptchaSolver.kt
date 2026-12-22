package com.example.isolation

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.Locale
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject

private const val MLKIT_CAPTCHA_TAG = "MlKitCaptchaSolver"

data class CaptchaCropRect(
    val found: Boolean,
    val leftNorm: Float,
    val topNorm: Float,
    val rightNorm: Float,
    val bottomNorm: Float
)

data class MlKitCaptchaResult(
    val solved: Boolean,
    val captchaText: String = "",
    val rawRecognizedLines: List<String> = emptyList(),
    val rawRecognizedNumbers: List<String> = emptyList(),
    val detectedNumber: String = "",
    val usedCroppedRegion: Boolean = false,
    val reason: String = ""
)

object MlKitCaptchaSolver {

    private val NON_CAPTCHA_STOP_WORDS = setOf(
        "continue", "confirm", "submit", "cancel", "facebook", "captcha",
        "security", "english", "reload", "another", "verify", "human",
        "robot", "enter", "characters", "character", "type", "text",
        "image", "audio", "refresh", "help", "privacy", "terms",
        "cookies", "cookie", "next", "back", "skip", "save", "login",
        "signup", "create", "account", "hear", "listen", "check",
        "challenge", "please", "code", "try", "meta", "google",
        "number", "numbers", "digit", "digits"
    )

    private val NON_TEXT_CAPTCHA_REGEX = Regex(
        "slide to verify|drag the slider|drag the puzzle|kéo để xác minh|ghép hình|slide right|select all images|squares with|traffic lights|crosswalks|bicycles|buses|upload a selfie|upload a photo|take a selfie|photo of yourself|180 days|disagree with decision",
        RegexOption.IGNORE_CASE
    )

    private val TEXT_CAPTCHA_HINT_REGEX = Regex(
        "type the text|enter the characters|enter the text|enter the numbers?|type the numbers?|enter the digits?|type the digits?|enter the code|what number|security check|security code|confirm you.?re human|captcha|nhập các ký tự|nhập các số|nhập dãy số|nhập 6 số|nhập số|mã số|mã bảo mật",
        RegexOption.IGNORE_CASE
    )

    private val NUMERIC_CHALLENGE_HINT_REGEX = Regex(
        "enter the numbers?|type the numbers?|enter the digits?|type the digits?|what number|only numbers|digits only|numeric|nhập các số|nhập dãy số|nhập 6 số|nhập số|mã số",
        RegexOption.IGNORE_CASE
    )

    private val SPACED_SIX_DIGITS_REGEX = Regex("(?:^|\\D)(\\d(?:[\\s\\-._]{0,2}\\d){5})(?:$|\\D)")

    fun isNumericChallengeHint(pageTextHint: String): Boolean {
        return NUMERIC_CHALLENGE_HINT_REGEX.containsMatchIn(pageTextHint)
    }

    fun buildLocateCaptchaImageRectJs(): String = """
        (function(){
            try {
                var vw = Math.max(1, window.innerWidth || 360);
                var vh = Math.max(1, window.innerHeight || 640);
                var inputs = Array.from(document.querySelectorAll('input')).filter(function(inp){
                    var st = window.getComputedStyle(inp);
                    if(!st || st.display === 'none' || st.visibility === 'hidden' || st.opacity === '0') return false;
                    var r = inp.getBoundingClientRect();
                    return r.width > 30 && r.height > 12;
                });
                var captchaInput = inputs.find(function(inp){
                    var hint = ((inp.name||'') + ' ' + (inp.id||'') + ' ' + (inp.getAttribute('aria-label')||'') + ' ' + (inp.placeholder||'') + ' ' + (inp.getAttribute('inputmode')||'') + ' ' + (inp.type||'')).toLowerCase();
                    return /captcha|character|security|code|text|number|digit|numeric|answer|ký tự|mã|số/.test(hint);
                }) || inputs[0] || null;
                var inpRect = captchaInput ? captchaInput.getBoundingClientRect() : null;

                var best = null;
                var bestScore = -999;
                var bgNodes = Array.from(document.querySelectorAll('div, span')).filter(function(el){
                    var st = window.getComputedStyle(el);
                    return st && st.backgroundImage && st.backgroundImage.indexOf('url(') !== -1;
                });
                var nodes = Array.from(document.querySelectorAll('img, canvas, svg, [role="img"], [data-testid*="captcha" i], [class*="captcha" i], [id*="captcha" i]')).concat(bgNodes);
                for(var i = 0; i < nodes.length; i++){
                    var el = nodes[i];
                    var tag = (el.tagName || '').toLowerCase();
                    if(tag === 'input' || tag === 'button' || tag === 'form') continue;
                    var st = window.getComputedStyle(el);
                    if(!st || st.display === 'none' || st.visibility === 'hidden' || st.opacity === '0') continue;
                    var r = el.getBoundingClientRect();
                    if(r.width < 40 || r.height < 16 || r.right <= 0 || r.bottom <= 0 || r.left >= vw || r.top >= vh) continue;
                    if(r.height > vh * 0.65) continue;

                    var meta = ((el.src||'') + ' ' + (el.alt||'') + ' ' + (el.id||'') + ' ' + (el.className||'') + ' ' + (el.getAttribute('aria-label')||'') + ' ' + (el.getAttribute('data-testid')||'')).toLowerCase();
                    var score = 0;
                    if(/captcha|security|challenge|bot|distort|verify|number|digit/.test(meta)) score += 120;
                    if(/data:image|blob:/.test(meta)) score += 25;
                    if(st.backgroundImage && st.backgroundImage.indexOf('url(') !== -1) score += 20;
                    if(r.width >= r.height * 1.25) score += 30;
                    if(r.width >= 60 && r.height >= 24 && r.width <= vw * 0.94) score += 20;
                    if(inpRect && r.bottom <= inpRect.bottom + 40 && (inpRect.top - r.bottom) <= 280 && (inpRect.top - r.bottom) >= -50){
                        score += 75;
                    }
                    if(/logo|icon|avatar|profile|emoji/.test(meta)) score -= 90;

                    if(score > bestScore){
                        bestScore = score;
                        best = r;
                    }
                }
                if(!best || bestScore < 20){
                    return JSON.stringify({found:false});
                }
                return JSON.stringify({
                    found:true,
                    leftNorm: Math.max(0, best.left / vw),
                    topNorm: Math.max(0, best.top / vh),
                    rightNorm: Math.min(1, best.right / vw),
                    bottomNorm: Math.min(1, best.bottom / vh)
                });
            } catch(e) {
                return JSON.stringify({found:false});
            }
        })();
    """.trimIndent()

    fun parseCaptchaCropRect(rawJsResult: String): CaptchaCropRect? {
        val trimmed = rawJsResult.trim()
        if (trimmed.isEmpty() || trimmed == "null") return null
        return try {
            val jsonObj = when {
                trimmed.startsWith("{") -> JSONObject(trimmed)
                else -> {
                    val unescaped = JSONObject("{\"v\":$trimmed}").optString("v")
                    if (unescaped.isNotBlank()) JSONObject(unescaped) else return null
                }
            }
            if (!jsonObj.optBoolean("found", false)) return null
            val left = jsonObj.optDouble("leftNorm", -1.0).toFloat()
            val top = jsonObj.optDouble("topNorm", -1.0).toFloat()
            val right = jsonObj.optDouble("rightNorm", -1.0).toFloat()
            val bottom = jsonObj.optDouble("bottomNorm", -1.0).toFloat()
            if (left !in 0f..1f || top !in 0f..1f || right <= left || bottom <= top) {
                null
            } else {
                CaptchaCropRect(
                    found = true,
                    leftNorm = left.coerceIn(0f, 1f),
                    topNorm = top.coerceIn(0f, 1f),
                    rightNorm = right.coerceIn(0f, 1f),
                    bottomNorm = bottom.coerceIn(0f, 1f)
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    fun isTextCaptchaCandidatePage(pageTextHint: String, cropRect: CaptchaCropRect?): Boolean {
        if (NON_TEXT_CAPTCHA_REGEX.containsMatchIn(pageTextHint)) return false
        return cropRect?.found == true || TEXT_CAPTCHA_HINT_REGEX.containsMatchIn(pageTextHint)
    }

    fun cropBitmapToRect(
        screenshot: Bitmap,
        rect: CaptchaCropRect?,
        paddingRatio: Float = 0.08f
    ): Bitmap? {
        if (rect == null || !rect.found || screenshot.width <= 0 || screenshot.height <= 0) return null
        val w = screenshot.width
        val h = screenshot.height
        val padW = ((rect.rightNorm - rect.leftNorm) * paddingRatio).coerceAtLeast(0.015f)
        val padH = ((rect.bottomNorm - rect.topNorm) * paddingRatio).coerceAtLeast(0.015f)
        val leftPx = ((rect.leftNorm - padW).coerceIn(0f, 1f) * w).toInt()
        val topPx = ((rect.topNorm - padH).coerceIn(0f, 1f) * h).toInt()
        val rightPx = ((rect.rightNorm + padW).coerceIn(0f, 1f) * w).toInt()
        val bottomPx = ((rect.bottomNorm + padH).coerceIn(0f, 1f) * h).toInt()
        val cropW = (rightPx - leftPx).coerceAtLeast(1)
        val cropH = (bottomPx - topPx).coerceAtLeast(1)
        if (leftPx + cropW > w || topPx + cropH > h) return null
        return runCatching {
            Bitmap.createBitmap(screenshot, leftPx, topPx, cropW, cropH)
        }.getOrNull()
    }

    private fun padBitmapWithWhiteMargin(source: Bitmap, padPx: Int = 18): Bitmap? {
        return runCatching {
            val out = Bitmap.createBitmap(
                source.width + padPx * 2,
                source.height + padPx * 2,
                Bitmap.Config.ARGB_8888
            )
            val canvas = Canvas(out)
            canvas.drawColor(android.graphics.Color.WHITE)
            canvas.drawBitmap(source, padPx.toFloat(), padPx.toFloat(), null)
            out
        }.getOrNull()
    }

    internal fun buildEnhancedOcrVariants(
        source: Bitmap,
        includeInverted: Boolean = false
    ): List<Bitmap> {
        val variants = mutableListOf<Bitmap>()
        val minTargetWidth = 640
        val scale = if (source.width in 1 until minTargetWidth) {
            (minTargetWidth.toFloat() / source.width.toFloat()).coerceIn(1f, 3.5f)
        } else {
            1f
        }
        val upscaled = if (scale > 1.05f) {
            runCatching {
                Bitmap.createScaledBitmap(
                    source,
                    (source.width * scale).toInt().coerceAtLeast(1),
                    (source.height * scale).toInt().coerceAtLeast(1),
                    true
                )
            }.getOrNull()
        } else {
            null
        }
        val scaledSource = upscaled ?: source
        // Adding white padding helps ML Kit recognize leading/trailing digits near crop borders
        val padded = padBitmapWithWhiteMargin(scaledSource)
        if (padded != null && upscaled != null && upscaled !== source && !upscaled.isRecycled) {
            upscaled.recycle()
        }
        val base = padded ?: scaledSource
        variants.add(base)

        // High-contrast grayscale pass helps ML Kit read distorted dark digits/characters over noisy backgrounds
        val contrastCopy = runCatching {
            val out = Bitmap.createBitmap(base.width, base.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            val satMatrix = ColorMatrix().apply { setSaturation(0f) }
            val contrast = 2.1f
            val translate = (-0.5f * contrast + 0.5f) * 255f
            val contrastMatrix = ColorMatrix(
                floatArrayOf(
                    contrast, 0f, 0f, 0f, translate,
                    0f, contrast, 0f, 0f, translate,
                    0f, 0f, contrast, 0f, translate,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            satMatrix.postConcat(contrastMatrix)
            paint.colorFilter = ColorMatrixColorFilter(satMatrix)
            canvas.drawBitmap(base, 0f, 0f, paint)
            out
        }.getOrNull()
        if (contrastCopy != null) {
            variants.add(contrastCopy)
        }

        // Crisp binarized black-on-white pass for faint or colored numeric CAPTCHAs
        val binaryCopy = runCatching {
            val w = base.width
            val h = base.height
            val pixels = IntArray(w * h)
            base.getPixels(pixels, 0, w, 0, 0, w, h)
            for (idx in pixels.indices) {
                val c = pixels[idx]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                val luma = (r * 30 + g * 59 + b * 11) / 100
                pixels[idx] = if (luma < 152) android.graphics.Color.BLACK else android.graphics.Color.WHITE
            }
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
                setPixels(pixels, 0, w, 0, 0, w, h)
            }
        }.getOrNull()
        if (binaryCopy != null) {
            variants.add(binaryCopy)
        }

        if (includeInverted) {
            val invertedCopy = runCatching {
                val w = base.width
                val h = base.height
                val pixels = IntArray(w * h)
                base.getPixels(pixels, 0, w, 0, 0, w, h)
                for (idx in pixels.indices) {
                    val c = pixels[idx]
                    val r = (c shr 16) and 0xFF
                    val g = (c shr 8) and 0xFF
                    val b = c and 0xFF
                    val luma = (r * 30 + g * 59 + b * 11) / 100
                    pixels[idx] = if (luma >= 145) android.graphics.Color.BLACK else android.graphics.Color.WHITE
                }
                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
                    setPixels(pixels, 0, w, 0, 0, w, h)
                }
            }.getOrNull()
            if (invertedCopy != null) {
                variants.add(invertedCopy)
            }
        }
        return variants
    }

    private fun normalizeLookalikeDigits(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            when (ch) {
                in '0'..'9' -> sb.append(ch)
                'O', 'o', 'D', 'Q' -> sb.append('0')
                'I', 'l', '|', '!' -> sb.append('1')
                'Z', 'z' -> sb.append('2')
                'S', 's' -> sb.append('5')
                'G' -> sb.append('6')
                'B' -> sb.append('8')
                'q' -> sb.append('9')
                else -> return ""
            }
        }
        return sb.toString()
    }

    private fun findSpacedSixDigits(rawLine: String): String? {
        val match = SPACED_SIX_DIGITS_REGEX.find(rawLine) ?: return null
        val digits = match.groupValues.getOrNull(1).orEmpty().replace(Regex("[^0-9]"), "")
        return digits.takeIf { it.length == 6 }
    }

    fun extractAllNumericTokens(
        recognizedLines: List<String>,
        hasCroppedBox: Boolean
    ): List<String> {
        val found = linkedSetOf<String>()
        // Prioritize 6-digit tokens first (standard 6-digit CAPTCHA / security code)
        for (rawLine in recognizedLines) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue
            Regex("\\b\\d{6}\\b").findAll(trimmed).forEach { m ->
                found.add(m.value)
            }
            findSpacedSixDigits(trimmed)?.let { found.add(it) }
        }
        for (rawLine in recognizedLines) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue
            val parts = trimmed.split(Regex("\\s+")).filter { it.isNotBlank() }
            if (parts.isNotEmpty() && (hasCroppedBox || parts.all { it.length <= 6 })) {
                val collapsedDigits = parts.joinToString("").replace(Regex("[^0-9]"), "")
                if (collapsedDigits.length in 3..10) {
                    found.add(collapsedDigits)
                }
            }
            Regex("\\d{3,10}").findAll(trimmed).forEach { m ->
                found.add(m.value)
            }
        }
        return found.toList()
    }

    fun extractBestCaptchaCandidate(
        recognizedLines: List<String>,
        hasCroppedBox: Boolean,
        pageTextHint: String = ""
    ): String? {
        val numericHint = isNumericChallengeHint(pageTextHint) || recognizedLines.any {
            it.contains(Regex("\\d{6}")) || findSpacedSixDigits(it) != null
        }
        val minLen = if (hasCroppedBox || numericHint) 3 else 4
        val maxLen = if (hasCroppedBox || numericHint) 10 else 8
        val candidates = linkedMapOf<String, Boolean>() // candidate -> isRepairedLookalike

        // First check explicitly for any 6-digit pure number token (contiguous or spaced like "4 8 2 9 1 3" / "482-913")
        for (rawLine in recognizedLines) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue
            val match6 = Regex("\\b\\d{6}\\b").find(trimmed)
            if (match6 != null) {
                return match6.value
            }
            findSpacedSixDigits(trimmed)?.let { return it }

            val parts = trimmed.split(Regex("\\s+")).filter { it.isNotBlank() }
            if (parts.isNotEmpty() && (hasCroppedBox || parts.all { it.length <= 6 })) {
                val collapsed = parts.joinToString("").replace(Regex("[^A-Za-z0-9]"), "")
                if (collapsed.length == 6 && collapsed.all { it.isDigit() }) {
                    return collapsed
                }
                if (collapsed.length in minLen..maxLen) {
                    candidates.putIfAbsent(collapsed, false)
                    val realDigits = collapsed.count { it.isDigit() }
                    if (realDigits >= 2 || (numericHint && hasCroppedBox && realDigits >= 1)) {
                        val repaired = normalizeLookalikeDigits(collapsed)
                        if (repaired.length == 6 && repaired.all { it.isDigit() }) return repaired
                        if (repaired.length in minLen..maxLen) {
                            candidates.putIfAbsent(repaired, true)
                        }
                    }
                }
            }
            for (token in parts) {
                val clean = token.replace(Regex("[^A-Za-z0-9]"), "")
                if (clean.length == 6 && clean.all { it.isDigit() }) {
                    return clean
                }
                if (clean.length in minLen..maxLen) {
                    candidates.putIfAbsent(clean, false)
                    val realDigits = clean.count { it.isDigit() }
                    if (realDigits >= 2 || (numericHint && hasCroppedBox && realDigits >= 1)) {
                        val repaired = normalizeLookalikeDigits(clean)
                        if (repaired.length == 6 && repaired.all { it.isDigit() }) return repaired
                        if (repaired.length in minLen..maxLen) {
                            candidates.putIfAbsent(repaired, true)
                        }
                    }
                }
            }
        }

        // Cross-line 6-digit reconstruction when ML Kit splits pure digit chunks across adjacent lines in the same CAPTCHA box
        if (hasCroppedBox) {
            val shortDigitLines = recognizedLines.mapNotNull { line ->
                val t = line.trim()
                if (t.length > 10 || t.any { it.isLetter() }) return@mapNotNull null
                val cleaned = t.replace(Regex("[^0-9]"), "")
                val isYear = cleaned.length == 4 && (cleaned.toIntOrNull() in 1900..2099)
                cleaned.takeIf { it.length in 1..5 && !isYear }
            }
            for (i in 0 until shortDigitLines.size - 1) {
                val pair = shortDigitLines[i] + shortDigitLines[i + 1]
                if (pair.length == 6) return pair
            }
        }

        var bestCandidate: String? = null
        var bestScore = Int.MIN_VALUE
        for ((cand, isLookalikeRepair) in candidates) {
            val lower = cand.lowercase(Locale.US)
            if (lower in NON_CAPTCHA_STOP_WORDS) continue
            val isFourDigitYear = cand.length == 4 && cand.all { it.isDigit() } && (cand.toIntOrNull() in 1900..2099)
            if (isFourDigitYear && !hasCroppedBox && !numericHint) {
                continue
            }

            val hasDigit = cand.any { it.isDigit() }
            val hasUpper = cand.any { it.isUpperCase() }
            val hasLower = cand.any { it.isLowerCase() }
            val hasLetter = hasUpper || hasLower
            val isPureDigits = hasDigit && !hasLetter

            var score = 0
            if (cand.length == 6 && isPureDigits) score += 150 // Massive priority for 6-digit CAPTCHA
            else if (cand.length in 5..8) score += 50
            else if (cand.length == 4) score += 32
            else score += 20

            if (numericHint) {
                if (isPureDigits) score += if (isLookalikeRepair) 60 else 90
                else if (hasDigit && hasLetter) score += 20
                else score -= 30
            } else {
                if (hasDigit && hasLetter) score += 40
                else if (isPureDigits) score += 38
            }

            if (hasUpper && hasLower) score += 25
            if (hasCroppedBox) score += 20
            if (isFourDigitYear && !numericHint) score -= 35
            if (!hasDigit && cand.all { it.isLowerCase() } && cand.length >= 6 && !hasCroppedBox) {
                score -= 25
            }

            if (score > bestScore) {
                bestScore = score
                bestCandidate = cand
            }
        }

        val minThreshold = if (hasCroppedBox) 10 else 35
        return if (bestCandidate != null && bestScore >= minThreshold) bestCandidate else null
    }

    /**
     * Strictly extracts a 6-digit numeric CAPTCHA code (`^\d{6}$`) from ML Kit OCR lines.
     * Supports contiguous 6 digits, spaced/hyphenated digits, lookalike-repaired tokens, and
     * 2-to-3-line chunk joins without ever handing off to an AI Agent.
     */
    fun extractStrictSixDigitCandidate(
        recognizedLines: List<String>,
        hasCroppedBox: Boolean,
        pageTextHint: String = ""
    ): String? {
        if (recognizedLines.isEmpty()) return null

        val numericHint = isNumericChallengeHint(pageTextHint) || hasCroppedBox

        // 1. Direct 6-digit match or spaced/hyphenated 6-digit match
        for (rawLine in recognizedLines) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue
            Regex("(?<!\\d)(\\d{6})(?!\\d)").find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }
            findSpacedSixDigits(trimmed)?.let { return it }
        }

        // 2. Single-line collapsed / lookalike-repaired 6-digit candidate
        val candidatePairs = mutableListOf<Pair<String, Int>>() // repaired6 -> realDigitCount
        for (rawLine in recognizedLines) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue
            val parts = trimmed.split(Regex("\\s+")).filter { it.isNotBlank() }
            if (parts.isNotEmpty() && (hasCroppedBox || parts.all { it.length <= 6 })) {
                val collapsed = parts.joinToString("").replace(Regex("[^A-Za-z0-9]"), "")
                if (collapsed.length == 6) {
                    val realDigits = collapsed.count { it.isDigit() }
                    if (realDigits == 6) return collapsed
                    if (realDigits >= 3 || (numericHint && realDigits >= 2)) {
                        val repaired = normalizeLookalikeDigits(collapsed)
                        if (repaired.length == 6 && repaired.all { it.isDigit() }) {
                            candidatePairs.add(repaired to realDigits)
                        }
                    }
                }
            }
            for (token in parts) {
                val clean = token.replace(Regex("[^A-Za-z0-9]"), "")
                if (clean.length == 6) {
                    val realDigits = clean.count { it.isDigit() }
                    if (realDigits == 6) return clean
                    if (realDigits >= 3 || (numericHint && realDigits >= 2)) {
                        val repaired = normalizeLookalikeDigits(clean)
                        if (repaired.length == 6 && repaired.all { it.isDigit() }) {
                            candidatePairs.add(repaired to realDigits)
                        }
                    }
                }
            }
        }

        candidatePairs.maxByOrNull { it.second }?.first?.let { return it }

        // 3. Cross-line 6-digit reconstruction (2 or 3 adjacent short digit chunks)
        val shortDigitLines = recognizedLines.mapNotNull { line ->
            val t = line.trim()
            if (t.length > 10 || t.any { it.isLetter() }) return@mapNotNull null
            val cleaned = t.replace(Regex("[^0-9]"), "")
            val isYear = cleaned.length == 4 && (cleaned.toIntOrNull() in 1900..2099)
            cleaned.takeIf { it.length in 1..5 && !isYear }
        }
        for (i in 0 until shortDigitLines.size - 1) {
            val pair = shortDigitLines[i] + shortDigitLines[i + 1]
            if (pair.length == 6) return pair
            if (i + 2 < shortDigitLines.size) {
                val triple = pair + shortDigitLines[i + 2]
                if (triple.length == 6) return triple
            }
        }
        val allShortJoined = shortDigitLines.joinToString("")
        if (allShortJoined.length == 6) return allShortJoined

        return null
    }

    internal fun buildAdaptiveDigitOcrVariants(source: Bitmap): List<Bitmap> {
        val variants = mutableListOf<Bitmap>()
        val minTargetWidth = 640
        val scale = if (source.width in 1 until minTargetWidth) {
            (minTargetWidth.toFloat() / source.width.toFloat()).coerceIn(1f, 3.5f)
        } else {
            1f
        }
        val upscaled = if (scale > 1.05f) {
            runCatching {
                Bitmap.createScaledBitmap(
                    source,
                    (source.width * scale).toInt().coerceAtLeast(1),
                    (source.height * scale).toInt().coerceAtLeast(1),
                    true
                )
            }.getOrNull()
        } else null
        val scaledSource = upscaled ?: source
        val padded = padBitmapWithWhiteMargin(scaledSource)
        if (padded != null && upscaled != null && upscaled !== source && !upscaled.isRecycled) {
            upscaled.recycle()
        }
        val base = padded ?: scaledSource
        val w = base.width
        val h = base.height
        val srcPixels = IntArray(w * h)
        base.getPixels(srcPixels, 0, w, 0, 0, w, h)

        for (threshold in intArrayOf(124, 178)) {
            val bmp = runCatching {
                val outPixels = IntArray(w * h)
                for (idx in srcPixels.indices) {
                    val c = srcPixels[idx]
                    val r = (c shr 16) and 0xFF
                    val g = (c shr 8) and 0xFF
                    val b = c and 0xFF
                    val luma = (r * 30 + g * 59 + b * 11) / 100
                    outPixels[idx] = if (luma < threshold) android.graphics.Color.BLACK else android.graphics.Color.WHITE
                }
                Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
                    setPixels(outPixels, 0, w, 0, 0, w, h)
                }
            }.getOrNull()
            if (bmp != null) variants.add(bmp)
        }
        if (base !== source && !base.isRecycled) {
            base.recycle()
        }
        return variants
    }

    suspend fun solveSixDigitCaptchaFromBitmap(
        screenshot: Bitmap,
        cropRect: CaptchaCropRect?,
        pageTextHint: String,
        allowFullPageFallback: Boolean = true
    ): MlKitCaptchaResult = withContext(Dispatchers.Default) {
        if (!allowFullPageFallback && !isTextCaptchaCandidatePage(pageTextHint, cropRect)) {
            return@withContext MlKitCaptchaResult(
                solved = false,
                reason = "Màn hình không phải CAPTCHA 6 số."
            )
        }

        val cropped = cropBitmapToRect(screenshot, cropRect)
        val hasCrop = cropped != null
        val cropVariants = if (cropped != null) {
            buildEnhancedOcrVariants(cropped, includeInverted = true) +
                buildAdaptiveDigitOcrVariants(cropped)
        } else {
            emptyList()
        }
        val fullFormVariants = buildEnhancedOcrVariants(screenshot, includeInverted = true)
        val allPasses = mutableListOf<Pair<Bitmap, Boolean>>()
        cropVariants.forEach { allPasses.add(it to true) }
        fullFormVariants.forEach { allPasses.add(it to false) }

        val cropLines = mutableListOf<String>()
        val fullFormLines = mutableListOf<String>()
        var mlKitUnavailableError: String? = null

        try {
            val recognizer = runCatching {
                TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            }.getOrElse { err ->
                Log.w(MLKIT_CAPTCHA_TAG, "ML Kit TextRecognizer init failed", err)
                return@withContext MlKitCaptchaResult(
                    solved = false,
                    usedCroppedRegion = hasCrop,
                    reason = "ML Kit OCR không khả dụng: ${err.localizedMessage ?: "init error"}"
                )
            }

            try {
                for ((bmp, isCropPass) in allPasses) {
                    val result = runTextRecognitionOnBitmap(recognizer, bmp)
                    result.onSuccess { visionText ->
                        val targetList = if (isCropPass) cropLines else fullFormLines
                        visionText.textBlocks.forEach { block ->
                            block.lines.forEach { line ->
                                if (line.text.isNotBlank()) targetList.add(line.text)
                            }
                            if (block.lines.isEmpty() && block.text.isNotBlank()) {
                                targetList.add(block.text)
                            }
                        }
                    }.onFailure { err ->
                        mlKitUnavailableError = err.localizedMessage
                        Log.w(MLKIT_CAPTCHA_TAG, "ML Kit OCR pass failed", err)
                    }

                    val cropHit = extractStrictSixDigitCandidate(
                        recognizedLines = cropLines.distinct(),
                        hasCroppedBox = true,
                        pageTextHint = pageTextHint
                    )
                    val combinedSoFar = (cropLines + fullFormLines).distinct()
                    val sixDigits = cropHit ?: extractStrictSixDigitCandidate(
                        recognizedLines = combinedSoFar,
                        hasCroppedBox = isCropPass || hasCrop,
                        pageTextHint = pageTextHint
                    )
                    if (!sixDigits.isNullOrBlank()) {
                        val detectedNums = extractAllNumericTokens(combinedSoFar, hasCrop || isCropPass)
                        return@withContext MlKitCaptchaResult(
                            solved = true,
                            captchaText = sixDigits,
                            rawRecognizedLines = combinedSoFar,
                            rawRecognizedNumbers = detectedNums,
                            detectedNumber = sixDigits,
                            usedCroppedRegion = cropHit != null || isCropPass,
                            reason = "ML Kit OCR lấy chuẩn 6 số thành công (Không dùng AI Agent)"
                        )
                    }
                }
            } finally {
                runCatching { recognizer.close() }
            }

            val distinctAll = (cropLines + fullFormLines).distinct()
            val detectedNums = extractAllNumericTokens(distinctAll, hasCrop)
            MlKitCaptchaResult(
                solved = false,
                captchaText = "",
                rawRecognizedLines = distinctAll,
                rawRecognizedNumbers = detectedNums,
                detectedNumber = detectedNums.firstOrNull().orEmpty(),
                usedCroppedRegion = hasCrop,
                reason = mlKitUnavailableError ?: "ML Kit OCR chưa thấy đủ 6 số CAPTCHA."
            )
        } finally {
            (cropVariants + fullFormVariants).forEach { bmp ->
                if (bmp !== screenshot && bmp !== cropped && !bmp.isRecycled) {
                    bmp.recycle()
                }
            }
            if (cropped != null && cropped !== screenshot && !cropped.isRecycled) {
                cropped.recycle()
            }
        }
    }

    suspend fun solveTextCaptchaFromBitmap(
        screenshot: Bitmap,
        cropRect: CaptchaCropRect?,
        pageTextHint: String
    ): MlKitCaptchaResult = withContext(Dispatchers.Default) {
        if (!isTextCaptchaCandidatePage(pageTextHint, cropRect)) {
            return@withContext MlKitCaptchaResult(
                solved = false,
                reason = "Màn hình không phải CAPTCHA chữ/số."
            )
        }

        val cropped = cropBitmapToRect(screenshot, cropRect)
        val hasCrop = cropped != null
        val cropVariants = if (cropped != null) {
            buildEnhancedOcrVariants(cropped, includeInverted = true)
        } else {
            emptyList()
        }
        val fullFormVariants = buildEnhancedOcrVariants(screenshot, includeInverted = true)
        val allPasses = mutableListOf<Pair<Bitmap, Boolean>>()
        cropVariants.forEach { allPasses.add(it to true) }
        fullFormVariants.forEach { allPasses.add(it to false) }

        val cropLines = mutableListOf<String>()
        val fullFormLines = mutableListOf<String>()
        var mlKitUnavailableError: String? = null

        try {
            val recognizer = runCatching {
                TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            }.getOrElse { err ->
                Log.w(MLKIT_CAPTCHA_TAG, "ML Kit TextRecognizer init failed", err)
                return@withContext MlKitCaptchaResult(
                    solved = false,
                    usedCroppedRegion = hasCrop,
                    reason = "ML Kit OCR không khả dụng: ${err.localizedMessage ?: "init error"}"
                )
            }

            try {
                for ((bmp, isCropPass) in allPasses) {
                    val result = runTextRecognitionOnBitmap(recognizer, bmp)
                    result.onSuccess { visionText ->
                        val targetList = if (isCropPass) cropLines else fullFormLines
                        visionText.textBlocks.forEach { block ->
                            block.lines.forEach { line ->
                                if (line.text.isNotBlank()) targetList.add(line.text)
                            }
                            if (block.lines.isEmpty() && block.text.isNotBlank()) {
                                targetList.add(block.text)
                            }
                        }
                    }.onFailure { err ->
                        mlKitUnavailableError = err.localizedMessage
                        Log.w(MLKIT_CAPTCHA_TAG, "ML Kit OCR pass failed", err)
                    }

                    // Only early-return immediately when we find an exact 6-digit number;
                    // otherwise finish scanning the entire form + all enhanced variants so no digit is missed.
                    val combinedSoFar = (cropLines + fullFormLines).distinct()
                    val sixDigitMatch = extractBestCaptchaCandidate(
                        recognizedLines = combinedSoFar,
                        hasCroppedBox = isCropPass || hasCrop,
                        pageTextHint = pageTextHint
                    )?.takeIf { it.length == 6 && it.all { ch -> ch.isDigit() } }
                    if (!sixDigitMatch.isNullOrBlank()) {
                        val detectedNums = extractAllNumericTokens(combinedSoFar, hasCrop || !isCropPass)
                        return@withContext MlKitCaptchaResult(
                            solved = true,
                            captchaText = sixDigitMatch,
                            rawRecognizedLines = combinedSoFar,
                            rawRecognizedNumbers = detectedNums,
                            detectedNumber = sixDigitMatch,
                            usedCroppedRegion = isCropPass,
                            reason = "ML Kit OCR quét form/ảnh lấy chuẩn 6 số thành công (0 token)"
                        )
                    }
                }
            } finally {
                runCatching { recognizer.close() }
            }

            val distinctCrop = cropLines.distinct()
            val distinctFull = fullFormLines.distinct()
            val distinctAll = (distinctCrop + distinctFull).distinct()
            val detectedNums = extractAllNumericTokens(distinctAll, hasCrop)

            val bestCandidate = (distinctCrop.takeIf { it.isNotEmpty() }?.let {
                extractBestCaptchaCandidate(it, hasCroppedBox = true, pageTextHint = pageTextHint)
            }?.takeIf { it.length == 6 && it.all { ch -> ch.isDigit() } })
                ?: extractBestCaptchaCandidate(
                    recognizedLines = distinctAll,
                    hasCroppedBox = hasCrop,
                    pageTextHint = pageTextHint
                )

            if (!bestCandidate.isNullOrBlank()) {
                val primaryNum = if (bestCandidate.all { it.isDigit() }) {
                    bestCandidate
                } else {
                    detectedNums.firstOrNull().orEmpty()
                }
                return@withContext MlKitCaptchaResult(
                    solved = true,
                    captchaText = bestCandidate,
                    rawRecognizedLines = distinctAll,
                    rawRecognizedNumbers = detectedNums,
                    detectedNumber = primaryNum,
                    usedCroppedRegion = hasCrop,
                    reason = "ML Kit OCR giải thành công (0 token)"
                )
            }

            MlKitCaptchaResult(
                solved = false,
                rawRecognizedLines = distinctAll,
                rawRecognizedNumbers = detectedNums,
                detectedNumber = detectedNums.firstOrNull().orEmpty(),
                usedCroppedRegion = hasCrop,
                reason = mlKitUnavailableError ?: "ML Kit OCR chưa nhận diện đủ rõ ký tự/số CAPTCHA."
            )
        } finally {
            (cropVariants + fullFormVariants).forEach { bmp ->
                if (bmp !== screenshot && bmp !== cropped && !bmp.isRecycled) {
                    bmp.recycle()
                }
            }
            if (cropped != null && cropped !== screenshot && !cropped.isRecycled) {
                cropped.recycle()
            }
        }
    }

    private suspend fun runTextRecognitionOnBitmap(
        recognizer: com.google.mlkit.vision.text.TextRecognizer,
        bitmap: Bitmap
    ): Result<Text> = suspendCancellableCoroutine { cont ->
        try {
            val image = InputImage.fromBitmap(bitmap, 0)
            recognizer.process(image)
                .addOnSuccessListener { text ->
                    if (cont.isActive) cont.resume(Result.success(text))
                }
                .addOnFailureListener { e ->
                    if (cont.isActive) cont.resume(Result.failure(e))
                }
                .addOnCanceledListener {
                    if (cont.isActive) cont.resume(Result.failure(IllegalStateException("ML Kit OCR cancelled")))
                }
        } catch (t: Throwable) {
            if (cont.isActive) cont.resume(Result.failure(t))
        }
    }
}
