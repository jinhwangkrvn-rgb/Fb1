package com.example.isolation

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import android.webkit.WebView
import com.example.data.ai.FirebaseGeminiFormAgent
import com.example.data.ai.GroqAgentConfig
import com.example.data.ai.GroqDiagnosticClient
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

private const val SWARM_TAG = "IsolatedAiAgentSwarm"

enum class SwarmAgentRole(val shortLabel: String) {
    PERSONA("Persona"),
    DOM_FORM("Form/DOM"),
    VISION_UI("Vision UI"),
    CAPTCHA("Captcha"),
    GESTURE("Kéo/Chạm")
}

data class VisionUiActionPlan(
    val actionType: String,
    val targetText: String = "",
    val inputText: String = "",
    val tapXNorm: Float = -1f,
    val tapYNorm: Float = -1f,
    val dragStartXNorm: Float = -1f,
    val dragStartYNorm: Float = -1f,
    val dragEndXNorm: Float = -1f,
    val dragEndYNorm: Float = -1f,
    val scrollDirection: String = "DOWN",
    val reasoning: String = ""
)

object IsolatedTouchGestureExecutor {

    fun clampNorm(value: Float): Float = value.coerceIn(0.02f, 0.98f)

    internal fun humanTriangularRandom(min: Float, max: Float): Float {
        if (max <= min) return min
        val u1 = Math.random().toFloat()
        val u2 = Math.random().toFloat()
        return min + ((u1 + u2) * 0.5f) * (max - min)
    }

    internal fun humanTriangularLong(minMs: Long, maxMs: Long): Long {
        if (maxMs <= minMs) return minMs
        val u1 = Math.random()
        val u2 = Math.random()
        return (minMs + ((u1 + u2) * 0.5) * (maxMs - minMs)).toLong().coerceIn(minMs, maxMs)
    }

    internal fun humanEaseProgress(tRaw: Float): Float {
        val t = tRaw.coerceIn(0f, 1f)
        // Asymmetric human velocity: slightly quicker launch, smooth mid glide, gentle deceleration tail
        val inv = 1f - t
        val cubicOut = 1f - inv * inv * inv
        val smoothStep = t * t * (3f - 2f * t)
        return (0.42f * cubicOut + 0.58f * smoothStep).coerceIn(0f, 1f)
    }

    private fun obtainFingerMotionEvent(
        downTime: Long,
        eventTime: Long,
        action: Int,
        x: Float,
        y: Float,
        pressure: Float,
        touchMajor: Float,
        touchMinor: Float
    ): MotionEvent {
        val props = arrayOf(
            MotionEvent.PointerProperties().apply {
                id = 0
                toolType = MotionEvent.TOOL_TYPE_FINGER
            }
        )
        val coords = arrayOf(
            MotionEvent.PointerCoords().apply {
                this.x = x
                this.y = y
                this.pressure = pressure
                this.size = ((touchMajor + touchMinor) / 200f).coerceIn(0.08f, 0.45f)
                this.touchMajor = touchMajor
                this.touchMinor = touchMinor
            }
        )
        return MotionEvent.obtain(
            downTime,
            eventTime,
            action,
            1,
            props,
            coords,
            0,
            0,
            1.0f,
            1.0f,
            0,
            0,
            InputDevice.SOURCE_TOUCHSCREEN,
            0
        )
    }

    suspend fun performNativeTouchTapOnly(
        webView: WebView,
        xNorm: Float,
        yNorm: Float,
        jitterRadiusNorm: Float = 0.010f
    ): Boolean = withContext(Dispatchers.Main) {
        val w = webView.width
        val h = webView.height
        if (w <= 0 || h <= 0) return@withContext false

        val jitterX = ((Math.random().toFloat() + Math.random().toFloat()) - 1.0f) * jitterRadiusNorm
        val jitterY = ((Math.random().toFloat() + Math.random().toFloat()) - 1.0f) * jitterRadiusNorm
        val effXNorm = clampNorm(xNorm + jitterX)
        val effYNorm = clampNorm(yNorm + jitterY)
        val x = effXNorm * w
        val y = effYNorm * h
        val baseMajor = humanTriangularRandom(26f, 44f)
        val baseMinor = (baseMajor * humanTriangularRandom(0.72f, 0.88f)).coerceAtLeast(18f)
        val initialPressure = humanTriangularRandom(0.46f, 0.72f)

        runCatching {
            val downTime = SystemClock.uptimeMillis()
            val downEvent = obtainFingerMotionEvent(
                downTime = downTime,
                eventTime = downTime,
                action = MotionEvent.ACTION_DOWN,
                x = x,
                y = y,
                pressure = initialPressure,
                touchMajor = baseMajor * 0.92f,
                touchMinor = baseMinor * 0.92f
            )
            webView.dispatchTouchEvent(downEvent)
            downEvent.recycle()

            val pressDuration = humanTriangularLong(58L, 142L)
            val microMoveCount = if (pressDuration >= 92L && Math.random() < 0.65) 2 else 1
            var curX = x
            var curY = y
            var remainingMs = pressDuration
            for (step in 1..microMoveCount) {
                val slice = if (step == microMoveCount) {
                    (remainingMs * 0.55).toLong().coerceAtLeast(18L)
                } else {
                    humanTriangularLong(18L, (remainingMs / 2L).coerceAtLeast(22L))
                }
                delay(slice)
                remainingMs = (remainingMs - slice).coerceAtLeast(14L)
                curX += (Math.random().toFloat() - 0.5f) * 2.8f
                curY += (Math.random().toFloat() - 0.5f) * 2.8f
                val peakRatio = if (step == 1) 1.07f else 1.02f
                val moveEvent = obtainFingerMotionEvent(
                    downTime = downTime,
                    eventTime = SystemClock.uptimeMillis(),
                    action = MotionEvent.ACTION_MOVE,
                    x = curX,
                    y = curY,
                    pressure = (initialPressure + humanTriangularRandom(0.05f, 0.16f)).coerceAtMost(0.94f),
                    touchMajor = baseMajor * peakRatio,
                    touchMinor = baseMinor * peakRatio
                )
                webView.dispatchTouchEvent(moveEvent)
                moveEvent.recycle()
            }

            delay(remainingMs.coerceAtLeast(18L))

            val upTime = SystemClock.uptimeMillis()
            val upEvent = obtainFingerMotionEvent(
                downTime = downTime,
                eventTime = upTime,
                action = MotionEvent.ACTION_UP,
                x = curX,
                y = curY,
                pressure = 0f,
                touchMajor = baseMajor * 0.66f,
                touchMinor = baseMinor * 0.66f
            )
            webView.dispatchTouchEvent(upEvent)
            upEvent.recycle()
            true
        }.getOrDefault(false)
    }

    suspend fun performHumanTap(
        webView: WebView,
        xNorm: Float,
        yNorm: Float
    ): Boolean = withContext(Dispatchers.Main) {
        val tapped = performNativeTouchTapOnly(webView, xNorm, yNorm, jitterRadiusNorm = 0.008f)
        if (tapped) return@withContext true
        runCatching {
            webView.evaluateJavascript(buildJsTapAtPointFallback(clampNorm(xNorm), clampNorm(yNorm)), null)
            true
        }.getOrDefault(false)
    }

    suspend fun performSmoothDragDrop(
        webView: WebView,
        startXNorm: Float,
        startYNorm: Float,
        endXNorm: Float,
        endYNorm: Float,
        durationMs: Long = 680L,
        triggerDragDropFallback: Boolean = true
    ): Boolean = withContext(Dispatchers.Main) {
        val w = webView.width
        val h = webView.height
        if (w <= 0 || h <= 0) return@withContext false

        val sJitterX = ((Math.random().toFloat() - 0.5f) * 0.008f)
        val sJitterY = ((Math.random().toFloat() - 0.5f) * 0.008f)
        val eJitterX = ((Math.random().toFloat() - 0.5f) * 0.006f)
        val eJitterY = ((Math.random().toFloat() - 0.5f) * 0.006f)
        val sx = clampNorm(startXNorm + sJitterX) * w
        val sy = clampNorm(startYNorm + sJitterY) * h
        val ex = clampNorm(endXNorm + eJitterX) * w
        val ey = clampNorm(endYNorm + eJitterY) * h
        val dx = ex - sx
        val dy = ey - sy
        val distPx = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat().coerceAtLeast(1f)
        val perpX = -dy / distPx
        val perpY = dx / distPx

        val baseMajor = humanTriangularRandom(28f, 44f)
        val baseMinor = (baseMajor * humanTriangularRandom(0.72f, 0.88f)).coerceAtLeast(20f)
        val basePressure = humanTriangularRandom(0.50f, 0.74f)
        val bowSign = if (Math.random() < 0.5) 1f else -1f
        val bowAmplitude = bowSign * humanTriangularRandom(4.5f, 15.0f)
        val controlT = humanTriangularRandom(0.36f, 0.64f)
        val ctrlX = sx + dx * controlT + perpX * bowAmplitude
        val ctrlY = sy + dy * controlT + perpY * bowAmplitude

        val effDuration = (durationMs * humanTriangularRandom(0.84f, 1.20f)).toLong().coerceIn(260L, 1250L)
        val steps = (effDuration / 18L).toInt().coerceIn(14, 28)

        runCatching {
            val downTime = SystemClock.uptimeMillis()
            val downEvent = obtainFingerMotionEvent(
                downTime = downTime,
                eventTime = downTime,
                action = MotionEvent.ACTION_DOWN,
                x = sx,
                y = sy,
                pressure = basePressure * 0.9f,
                touchMajor = baseMajor * 0.94f,
                touchMinor = baseMinor * 0.94f
            )
            webView.dispatchTouchEvent(downEvent)
            downEvent.recycle()

            if (triggerDragDropFallback) {
                delay(humanTriangularLong(28L, 65L))
            }

            var lastX = sx
            var lastY = sy
            val baseStepMs = (effDuration.toFloat() / steps.toFloat()).coerceIn(11f, 48f)
            for (i in 1..steps) {
                val rawT = i.toFloat() / steps.toFloat()
                val u = humanEaseProgress(rawT)
                val oneMinusU = 1f - u
                val bezX = oneMinusU * oneMinusU * sx + 2f * oneMinusU * u * ctrlX + u * u * ex
                val bezY = oneMinusU * oneMinusU * sy + 2f * oneMinusU * u * ctrlY + u * u * ey

                val tremorEnv = sin(PI * rawT).toFloat()
                val jitterX = ((Math.random().toFloat() - 0.5f) * 2.6f) * tremorEnv
                val jitterY = ((Math.random().toFloat() - 0.5f) * 2.6f) * tremorEnv
                val curX = (bezX + jitterX).coerceIn(1f, (w - 1).toFloat())
                val curY = (bezY + jitterY).coerceIn(1f, (h - 1).toFloat())
                lastX = curX
                lastY = curY

                val moveTime = SystemClock.uptimeMillis()
                val dynPressure = (basePressure + tremorEnv * 0.14f + (Math.random().toFloat() - 0.5f) * 0.04f)
                    .coerceIn(0.38f, 0.94f)
                val contactScale = 0.96f + tremorEnv * 0.10f
                val moveEvent = obtainFingerMotionEvent(
                    downTime = downTime,
                    eventTime = moveTime,
                    action = MotionEvent.ACTION_MOVE,
                    x = curX,
                    y = curY,
                    pressure = dynPressure,
                    touchMajor = baseMajor * contactScale,
                    touchMinor = baseMinor * contactScale
                )
                webView.dispatchTouchEvent(moveEvent)
                moveEvent.recycle()

                val jitteredDelay = (baseStepMs * humanTriangularRandom(0.72f, 1.32f)).toLong().coerceIn(8L, 42L)
                delay(jitteredDelay)
            }

            val preLiftPause = if (triggerDragDropFallback) {
                humanTriangularLong(62L, 148L)
            } else {
                humanTriangularLong(10L, 30L)
            }
            delay(preLiftPause)

            val upTime = SystemClock.uptimeMillis()
            val upEvent = obtainFingerMotionEvent(
                downTime = downTime,
                eventTime = upTime,
                action = MotionEvent.ACTION_UP,
                x = lastX,
                y = lastY,
                pressure = 0f,
                touchMajor = baseMajor * 0.68f,
                touchMinor = baseMinor * 0.68f
            )
            webView.dispatchTouchEvent(upEvent)
            upEvent.recycle()

            if (triggerDragDropFallback) {
                webView.evaluateJavascript(
                    buildJsDragDropFallbackScript(
                        clampNorm(startXNorm),
                        clampNorm(startYNorm),
                        clampNorm(endXNorm),
                        clampNorm(endYNorm)
                    ),
                    null
                )
            }
            true
        }.getOrDefault(false)
    }

    suspend fun performSwipeScroll(
        webView: WebView,
        scrollUp: Boolean = false
    ): Boolean {
        val startX = humanTriangularRandom(0.36f, 0.70f)
        val endX = clampNorm(startX + humanTriangularRandom(-0.06f, 0.06f))
        val spanY = humanTriangularRandom(0.24f, 0.42f)
        val startY = if (scrollUp) {
            humanTriangularRandom(0.24f, 0.36f)
        } else {
            humanTriangularRandom(0.64f, 0.78f)
        }
        val endY = if (scrollUp) {
            clampNorm(startY + spanY)
        } else {
            clampNorm(startY - spanY)
        }
        val durationMs = humanTriangularLong(320L, 610L)
        return performSmoothDragDrop(
            webView = webView,
            startXNorm = startX,
            startYNorm = startY,
            endXNorm = endX,
            endYNorm = endY,
            durationMs = durationMs,
            triggerDragDropFallback = false
        )
    }

    fun buildJsTapAtPointFallback(xNorm: Float, yNorm: Float): String {
        return """
            (function(){
                try {
                    var px = Math.round(window.innerWidth * $xNorm);
                    var py = Math.round(window.innerHeight * $yNorm);
                    var el = document.elementFromPoint(px, py);
                    if(!el) return false;
                    var target = el.closest ? (el.closest('a, button, [role="button"], [role="checkbox"], [role="radio"], input, label') || el) : el;
                    if(typeof PointerEvent !== 'undefined'){
                        target.dispatchEvent(new PointerEvent('pointerdown', {bubbles:true, cancelable:true, clientX:px, clientY:py}));
                        target.dispatchEvent(new PointerEvent('pointerup', {bubbles:true, cancelable:true, clientX:px, clientY:py}));
                    }
                    target.dispatchEvent(new MouseEvent('mousedown', {bubbles:true, cancelable:true, clientX:px, clientY:py}));
                    target.dispatchEvent(new MouseEvent('mouseup', {bubbles:true, cancelable:true, clientX:px, clientY:py}));
                    if(target.click) target.click();
                    return true;
                } catch(e) { return false; }
            })();
        """.trimIndent()
    }

    fun buildJsDragDropFallbackScript(
        startXNorm: Float,
        startYNorm: Float,
        endXNorm: Float,
        endYNorm: Float
    ): String {
        return """
            (function(){
                try {
                    var sx = Math.round(window.innerWidth * $startXNorm);
                    var sy = Math.round(window.innerHeight * $startYNorm);
                    var ex = Math.round(window.innerWidth * $endXNorm);
                    var ey = Math.round(window.innerHeight * $endYNorm);
                    var src = document.elementFromPoint(sx, sy);
                    var dst = document.elementFromPoint(ex, ey);
                    if(!src) return false;
                    var rangeTarget = src.closest ? src.closest('input[type="range"]') : (src.tagName === 'INPUT' && src.type === 'range' ? src : null);
                    if(rangeTarget){
                        var rect = rangeTarget.getBoundingClientRect();
                        var ratio = Math.max(0, Math.min(1, (ex - rect.left) / Math.max(1, rect.width)));
                        var minV = parseFloat(rangeTarget.min || '0');
                        var maxV = parseFloat(rangeTarget.max || '100');
                        rangeTarget.value = String(minV + (maxV - minV) * ratio);
                        rangeTarget.dispatchEvent(new Event('input', {bubbles:true}));
                        rangeTarget.dispatchEvent(new Event('change', {bubbles:true}));
                        return true;
                    }
                    var htmlDragTarget = src.closest ? src.closest('[draggable="true"]') : (src.getAttribute && src.getAttribute('draggable') === 'true' ? src : null);
                    if(htmlDragTarget && typeof DataTransfer !== 'undefined' && typeof DragEvent !== 'undefined'){
                        try {
                            var dt = new DataTransfer();
                            htmlDragTarget.dispatchEvent(new DragEvent('dragstart', {bubbles:true, cancelable:true, dataTransfer:dt, clientX:sx, clientY:sy}));
                            if(dst){
                                dst.dispatchEvent(new DragEvent('dragenter', {bubbles:true, cancelable:true, dataTransfer:dt, clientX:ex, clientY:ey}));
                                dst.dispatchEvent(new DragEvent('dragover', {bubbles:true, cancelable:true, dataTransfer:dt, clientX:ex, clientY:ey}));
                                dst.dispatchEvent(new DragEvent('drop', {bubbles:true, cancelable:true, dataTransfer:dt, clientX:ex, clientY:ey}));
                            }
                            htmlDragTarget.dispatchEvent(new DragEvent('dragend', {bubbles:true, cancelable:true, dataTransfer:dt, clientX:ex, clientY:ey}));
                        } catch(_de){}
                    }
                    return true;
                } catch(e) { return false; }
            })();
        """.trimIndent()
    }

    fun buildDomInteractiveMapJs(): String = """
        (function(){
            try {
                var vw = Math.max(1, window.innerWidth || 360);
                var vh = Math.max(1, window.innerHeight || 640);
                var candidates = Array.from(document.querySelectorAll(
                    'a, button, input, textarea, select, [role="button"], [role="link"], [role="combobox"], [role="option"], [role="checkbox"], [role="radio"], [role="slider"], [draggable="true"], [class*="slider" i], [class*="captcha" i], [class*="drag" i]'
                ));
                var items = [];
                for(var i = 0; i < candidates.length && items.length < 28; i++){
                    var el = candidates[i];
                    var st = window.getComputedStyle(el);
                    if(!st || st.display === 'none' || st.visibility === 'hidden' || st.opacity === '0') continue;
                    var hiddenAnc = el.closest && el.closest('[aria-hidden="true"], [hidden], [inert]');
                    if(hiddenAnc) continue;
                    var r = el.getBoundingClientRect();
                    if(r.width < 8 || r.height < 8 || r.bottom < 0 || r.top > vh || r.right <= 2 || r.left >= vw - 2) continue;
                    var label = ((el.innerText || el.value || el.getAttribute('aria-label') || el.placeholder || el.getAttribute('title') || '') + '').replace(/\s+/g, ' ').trim().slice(0, 48);
                    var href = (el.getAttribute && el.getAttribute('href') || '');
                    if(/\b(find my account|find your account|find account|already have an account|i already have an account|tìm tài khoản|đã có tài khoản)\b/i.test(label) || /\/login\/identify|\/recover\//i.test(href)) continue;
                    if(/^(back|go back|navigate up|previous|cancel|quay lại|trở lại|hủy)$/i.test(label)) continue;
                    var xNorm = ((r.left + r.width / 2) / vw).toFixed(2);
                    var yNorm = ((r.top + r.height / 2) / vh).toFixed(2);
                    var tag = el.tagName.toLowerCase();
                    var role = el.getAttribute('role') || (el.getAttribute('draggable') === 'true' ? 'draggable' : '');
                    items.push(tag + (role ? '[' + role + ']' : '') + '@(' + xNorm + ',' + yNorm + '):' + label);
                }
                return items.join(' | ');
            } catch(e) {
                return '';
            }
        })();
    """.trimIndent()
}

object IsolatedVisionUiNavigator {

    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(28, TimeUnit.SECONDS)
            .build()
    }

    private val TRANSIENT_REGEX = Regex("\\b(?:429|503|504)\\b")

    internal fun isTransientFailure(e: Exception): Boolean {
        val msg = e.message.orEmpty().lowercase(Locale.US)
        if (e is SocketTimeoutException || e is IOException) {
            return true
        }
        return TRANSIENT_REGEX.containsMatchIn(msg) ||
            listOf("unavailable", "overloaded", "rate limit", "too many requests", "timeout")
                .any { it in msg }
    }

    suspend fun analyzeScreenForAction(
        @Suppress("UNUSED_PARAMETER") context: Context,
        screenshot: Bitmap,
        pageUrl: String,
        domInteractiveMap: String,
        personaSummary: String,
        previousAttemptHint: String = "",
        agentConfig: CustomAiAgentConfig? = null
    ): Result<VisionUiActionPlan> = withContext(Dispatchers.IO) {
        var scaled: Bitmap? = null
        try {
            val maxW = 768
            val workingBitmap = if (screenshot.width > maxW) {
                val h = (screenshot.height * (maxW.toFloat() / screenshot.width)).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(screenshot, maxW, h, true).also { scaled = it }
            } else {
                screenshot
            }

            val prompt = buildString {
                if (!agentConfig?.systemPrompt.isNullOrBlank()) {
                    append("Chỉ dẫn từ AI Panel: ${agentConfig?.systemPrompt}\n")
                }
                append("Bạn là Vision UI & Gesture Agent phối hợp cùng Form/Captcha Agent trên trình duyệt cô lập (URL: $pageUrl).\n")
                if (personaSummary.isNotBlank()) {
                    append("Persona hiện tại: $personaSummary\n")
                }
                if (domInteractiveMap.isNotBlank()) {
                    append("Bản đồ phần tử DOM (tọa độ chuẩn hóa 0.0..1.0): ${domInteractiveMap.take(900)}\n")
                }
                if (previousAttemptHint.isNotBlank()) {
                    append("Thử nghiệm trước đó chưa qua bước: $previousAttemptHint\n")
                }
                append("Hãy quan sát ảnh chụp màn hình hiện tại và chọn ĐÚNG 1 hành động hiệu quả nhất:\n")
                append("- TAP_COORDINATE: Khi thấy nút bấm, icon, liên kết, checkbox, hoặc hộp thoại (ví dụ 'Agree to all', công tắc 'Terms of Service', 'Create new account', 'Get started', 'Next', 'Continue', 'Allow', 'I agree', 'Verify') cần chạm trực tiếp theo tọa độ chuẩn hóa (tapXNorm, tapYNorm trong khoảng 0.0..1.0). Lưu ý: trên màn Terms and conditions, phải bấm 'Agree to all' hoặc bật công tắc trước khi bấm 'I agree'; trên màn chào mừng có 'Get started' và 'Find my account' / 'I already have an account', LUÔN chọn 'Get started' (hoặc 'Bắt đầu') và TUYỆT ĐỐI KHÔNG bấm 'Find my account', 'Find your account', hay 'I already have an account'.\n")
                append("- DRAG_DROP: Khi thấy thanh trượt CAPTCHA kéo ghép hình (puzzle slider), phần tử kéo thả (drag and drop), hoặc thanh trượt cần kéo từ (dragStartXNorm, dragStartYNorm) tới (dragEndXNorm, dragEndYNorm).\n")
                append("- SOLVE_CAPTCHA: Khi thấy thử thách CAPTCHA chữ/lưới ảnh/xác minh 282 cần chuyển ngay cho Captcha Solver Agent.\n")
                append("- UPLOAD_SELFIE: Khi màn hình yêu cầu tải ảnh selfie / chân dung xác minh.\n")
                append("- TYPE_TEXT: Khi có ô nhập cụ thể cần chạm vào (tapXNorm, tapYNorm) và gõ inputText.\n")
                append("- SCROLL_SWIPE: Khi nút hoặc form bị che khuất bên dưới cần vuốt ('DOWN' hoặc 'UP').\n")
                append("- WAIT: Khi trang đang tải hoặc chuyển tiếp.\n")
                append("Giải thích ngắn gọn bằng tiếng Việt vào reasoning.")
            }

            if (agentConfig?.isGeminiFree() == true) {
                return@withContext FirebaseGeminiFormAgent.analyzeVisionScreenAction(
                    bitmap = workingBitmap,
                    prompt = prompt,
                    customSystemPrompt = agentConfig.systemPrompt,
                    modelHint = agentConfig.modelName
                )
            }

            val allowGroqEnvFallback = agentConfig == null ||
                (agentConfig.provider.isBlank() && agentConfig.agentName.isBlank()) ||
                GroqAgentConfig.isGroqProviderOrEndpoint(
                    agentConfig.provider.ifBlank { agentConfig.agentName },
                    agentConfig.endpointUrl
                )
            val allowNvidiaEnvFallback = agentConfig == null ||
                (agentConfig.provider.isBlank() && agentConfig.agentName.isBlank()) ||
                GroqAgentConfig.isNvidiaProviderOrEndpoint(
                    agentConfig.provider.ifBlank { agentConfig.agentName },
                    agentConfig.endpointUrl
                )
            val resolvedAuth = agentConfig?.resolveEndpointAndKey()
                ?: (if (allowGroqEnvFallback) {
                    GroqAgentConfig.readBuildConfigGroqKey().takeIf { it.isNotBlank() }?.let {
                        GroqAgentConfig.GROQ_CHAT_COMPLETIONS_ENDPOINT to it
                    }
                } else null)
                ?: (if (allowNvidiaEnvFallback) {
                    GroqAgentConfig.readBuildConfigNvidiaKey().takeIf { it.isNotBlank() }?.let {
                        GroqAgentConfig.NVIDIA_CHAT_COMPLETIONS_ENDPOINT to it
                    }
                } else null)

            if (resolvedAuth == null) {
                return@withContext FirebaseGeminiFormAgent.analyzeVisionScreenAction(
                    bitmap = workingBitmap,
                    prompt = prompt,
                    customSystemPrompt = agentConfig?.systemPrompt.orEmpty(),
                    modelHint = agentConfig?.modelName ?: FirebaseGeminiFormAgent.PRIMARY_MODEL
                )
            }

            val isResolvedNvidia = GroqAgentConfig.isNvidiaProviderOrEndpoint("", resolvedAuth.first)
            val effectiveAgent = agentConfig ?: CustomAiAgentConfig(
                agentName = if (isResolvedNvidia) GroqAgentConfig.NVIDIA_PROVIDER_NAME else GroqAgentConfig.GROQ_PROVIDER_NAME,
                provider = if (isResolvedNvidia) GroqAgentConfig.NVIDIA_PROVIDER_NAME else GroqAgentConfig.GROQ_PROVIDER_NAME,
                endpointUrl = resolvedAuth.first,
                apiKey = resolvedAuth.second,
                modelName = if (isResolvedNvidia) GroqAgentConfig.NVIDIA_DEFAULT_VISION_MODEL else GroqAgentConfig.GROQ_DEFAULT_VISION_MODEL
            )

            callCustomVisionActionEndpoint(
                agent = effectiveAgent,
                endpointUrl = resolvedAuth.first,
                apiKey = resolvedAuth.second,
                bitmap = workingBitmap,
                prompt = prompt
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(SWARM_TAG, "analyzeScreenForAction failed", e)
            Result.failure(e)
        } finally {
            scaled?.let { bmp ->
                if (bmp !== screenshot && !bmp.isRecycled) {
                    bmp.recycle()
                }
            }
        }
    }

    internal fun parseVisionUiActionPlan(jsonText: String): VisionUiActionPlan {
        val root = JSONObject(jsonText)
        return VisionUiActionPlan(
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
    }

    private fun callCustomVisionActionEndpoint(
        agent: CustomAiAgentConfig,
        endpointUrl: String,
        apiKey: String,
        bitmap: Bitmap,
        prompt: String
    ): Result<VisionUiActionPlan> {
        return try {
            val baos = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 85, baos)
            val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)

            val contentArr = JSONArray().apply {
                put(JSONObject().put("type", "text").put("text", prompt))
                put(
                    JSONObject()
                        .put("type", "image_url")
                        .put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$b64"))
                )
            }
            val model = GroqAgentConfig.resolveVisionModel(endpointUrl, agent.modelName)
            val payload = JSONObject().apply {
                put("model", model)
                put(
                    "messages",
                    JSONArray().apply {
                        put(
                            JSONObject()
                                .put("role", "system")
                                .put(
                                    "content",
                                    "Trả về DUY NHẤT JSON object với các khóa: actionType, targetText, inputText, tapXNorm, tapYNorm, dragStartXNorm, dragStartYNorm, dragEndXNorm, dragEndYNorm, scrollDirection, reasoning."
                                )
                        )
                        put(JSONObject().put("role", "user").put("content", contentArr))
                    }
                )
                if (GroqAgentConfig.isGroqProviderOrEndpoint(agent.provider.ifBlank { agent.agentName }, endpointUrl)) {
                    put("response_format", JSONObject().put("type", "json_object"))
                }
                put("temperature", 0.2)
                put("max_tokens", 1024)
            }
            val req = Request.Builder()
                .url(endpointUrl.trim())
                .addHeader("Authorization", "Bearer ${apiKey.trim()}")
                .addHeader("Accept", "application/json")
                .addHeader("Content-Type", "application/json")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val errDetail = GroqDiagnosticClient.extractGroqErrorDetail(raw)
                    return Result.failure(
                        IllegalStateException("Vision UI HTTP ${resp.code}" + if (errDetail.isNotBlank()) ": $errDetail" else "")
                    )
                }
                val text = GroqDiagnosticClient.stripThinkingTags(
                    JSONObject(raw)
                        .optJSONArray("choices")
                        ?.optJSONObject(0)
                        ?.optJSONObject("message")
                        ?.optString("content")
                        .orEmpty()
                        .trim()
                )
                val s = text.indexOf('{')
                val e = text.lastIndexOf('}')
                if (s !in 0 until e) {
                    return Result.failure(IllegalStateException("Vision UI không trả về JSON hợp lệ."))
                }
                Result.success(parseVisionUiActionPlan(text.substring(s, e + 1)))
            }
        } catch (e: Exception) {
            Log.w(SWARM_TAG, "Custom Vision UI action endpoint failed", e)
            Result.failure(e)
        }
    }
}
