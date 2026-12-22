package com.example.isolation

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Build
import android.util.Base64
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

private const val TAG = "IsolatedSelfieFetcher"

object IsolatedSelfieFetcher {

    const val SOURCE_URL = "https://thispersondoesnotexist.com/"
    const val DIRECT_IMAGE_URL = "https://thispersondoesnotexist.com/image"

    private const val CHROME_MOBILE_UA =
        "Mozilla/5.0 (Linux; Android 15; SM-S938B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Mobile Safari/537.36"

    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    internal fun isLikelyImageBytes(bytes: ByteArray, contentType: String = ""): Boolean {
        if (bytes.size < 512) return false
        val ct = contentType.lowercase()
        val isJpeg = bytes.size >= 3 &&
            (bytes[0].toInt() and 0xFF) == 0xFF &&
            (bytes[1].toInt() and 0xFF) == 0xD8 &&
            (bytes[2].toInt() and 0xFF) == 0xFF
        val isPng = bytes.size >= 4 &&
            (bytes[0].toInt() and 0xFF) == 0x89 &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte()
        val isWebp = bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() &&
            bytes[11] == 'P'.code.toByte()
        if (isJpeg || isPng || isWebp) return true
        return ct.startsWith("image/") && !ct.contains("svg")
    }

    internal fun extractImageSrcFromHtml(html: String, baseUrl: String = SOURCE_URL): String? {
        val dataUriMatch = Regex(
            """data:image/(?:jpeg|jpg|png|webp);base64,[A-Za-z0-9+/=]+""",
            RegexOption.IGNORE_CASE
        ).find(html)
        if (dataUriMatch != null) return dataUriMatch.value

        val imgTagRegex = Regex(
            """<img\b[^>]*?\bsrc\s*=\s*["']([^"']+)["']""",
            RegexOption.IGNORE_CASE
        )
        for (match in imgTagRegex.findAll(html)) {
            val rawSrc = match.groupValues[1].trim()
            if (rawSrc.isBlank() || rawSrc.startsWith("data:image/svg", ignoreCase = true)) continue
            return resolveRelativeUrl(baseUrl, rawSrc)
        }
        return null
    }

    private fun resolveRelativeUrl(baseUrl: String, relative: String): String {
        return try {
            URI(baseUrl).resolve(relative).toString()
        } catch (_: Exception) {
            relative
        }
    }

    private fun decodeDataImageUri(dataUri: String): ByteArray? {
        val commaIdx = dataUri.indexOf(',')
        if (commaIdx < 0) return null
        val base64Part = dataUri.substring(commaIdx + 1).trim()
        return runCatching { Base64.decode(base64Part, Base64.DEFAULT) }.getOrNull()
    }

    private fun tryFetchImageBytesHttp(url: String, cookieHeader: String? = null): ByteArray? {
        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", CHROME_MOBILE_UA)
            .header("Accept", "image/avif,image/webp,image/apng,image/jpeg,image/*,*/*;q=0.8")
            .header("Referer", SOURCE_URL)
            .header("Cache-Control", "no-cache, no-store, must-revalidate")
            .header("Pragma", "no-cache")
            .get()
        if (!cookieHeader.isNullOrBlank()) {
            reqBuilder.header("Cookie", cookieHeader)
        }
        return client.newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val contentType = resp.header("Content-Type").orEmpty().lowercase()
            val bytes = resp.body?.bytes() ?: return null
            if (isLikelyImageBytes(bytes, contentType)) {
                return bytes
            }
            if (contentType.contains("html") || bytes.take(64).toByteArray().decodeToString().contains("<", ignoreCase = true)) {
                val html = bytes.toString(Charsets.UTF_8)
                val imgSrc = extractImageSrcFromHtml(html, resp.request.url.toString()) ?: return null
                if (imgSrc.startsWith("data:image/", ignoreCase = true)) {
                    val decoded = decodeDataImageUri(imgSrc)
                    return decoded?.takeIf { isLikelyImageBytes(it) }
                }
                if (imgSrc != url) {
                    val nestedCookies = resp.headers("Set-Cookie")
                        .mapNotNull { it.substringBefore(';').trim().takeIf { p -> p.contains('=') } }
                        .joinToString("; ")
                        .ifBlank { cookieHeader.orEmpty() }
                    val imgReq = Request.Builder()
                        .url(imgSrc)
                        .header("User-Agent", CHROME_MOBILE_UA)
                        .header("Accept", "image/avif,image/webp,image/apng,image/jpeg,image/*,*/*;q=0.8")
                        .header("Referer", SOURCE_URL)
                        .apply { if (nestedCookies.isNotBlank()) header("Cookie", nestedCookies) }
                        .get()
                        .build()
                    client.newCall(imgReq).execute().use { imgResp ->
                        if (!imgResp.isSuccessful) return null
                        val imgCt = imgResp.header("Content-Type").orEmpty()
                        val imgBytes = imgResp.body?.bytes() ?: return null
                        if (isLikelyImageBytes(imgBytes, imgCt)) {
                            return imgBytes
                        }
                    }
                }
            }
            null
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun fetchImageBytesViaWebView(context: Context): ByteArray? = withContext(Dispatchers.Main) {
        var webView: WebView? = null
        try {
            var pageLoaded = false
            var rendererGone = false
            val wv = WebView(context).apply {
                WebViewStabilityHelper.applySafeWebViewLayer(
                    webView = this,
                    isOffscreenOrHidden = true
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
                }
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    loadsImagesAutomatically = true
                    userAgentString = CHROME_MOBILE_UA
                    useWideViewPort = true
                    loadWithOverviewMode = true
                }
                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                val sizeSpec = View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY)
                measure(sizeSpec, sizeSpec)
                layout(0, 0, 640, 640)
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        pageLoaded = true
                    }

                    override fun onRenderProcessGone(
                        view: WebView?,
                        detail: RenderProcessGoneDetail?
                    ): Boolean {
                        rendererGone = true
                        WebViewStabilityHelper.safeDestroyWebView(view)
                        if (webView === view) webView = null
                        return true
                    }
                }
            }
            webView = wv
            wv.loadUrl(SOURCE_URL)

            val extractScript = """
                (function(){
                    try {
                        var imgs = Array.from(document.querySelectorAll('img'));
                        var target = imgs.find(function(i){ return i.complete && i.naturalWidth >= 200 && i.naturalHeight >= 200; });
                        if(!target) return JSON.stringify({ ready: false, loaded: document.readyState });
                        var src = target.currentSrc || target.src || '';
                        if(src.indexOf('data:image/') === 0){
                            return JSON.stringify({ ready: true, dataUrl: src, src: src });
                        }
                        try {
                            var c = document.createElement('canvas');
                            c.width = target.naturalWidth;
                            c.height = target.naturalHeight;
                            var ctx = c.getContext('2d');
                            ctx.drawImage(target, 0, 0);
                            var dataUrl = c.toDataURL('image/jpeg', 0.94);
                            return JSON.stringify({ ready: true, dataUrl: dataUrl, src: src });
                        } catch(ce) {
                            var r = target.getBoundingClientRect();
                            return JSON.stringify({
                                ready: true,
                                dataUrl: '',
                                src: src,
                                x: Math.round(r.left),
                                y: Math.round(r.top),
                                w: Math.round(r.width),
                                h: Math.round(r.height)
                            });
                        }
                    } catch(e) {
                        return JSON.stringify({ ready: false, err: e.message });
                    }
                })();
            """.trimIndent()

            for (attempt in 0 until 28) {
                if (rendererGone) break
                delay(500L)
                if (rendererGone) break
                if (!pageLoaded && attempt < 4) continue
                val raw = withTimeoutOrNull(3_000L) {
                    suspendCancellableCoroutine<String> { cont ->
                        try {
                            wv.evaluateJavascript(extractScript) { res ->
                                if (cont.isActive) cont.resume(res.orEmpty())
                            }
                        } catch (_: Throwable) {
                            if (cont.isActive) cont.resume("")
                        }
                    }
                }.orEmpty().trim()
                val obj = runCatching {
                    when {
                        raw.isEmpty() || raw == "null" -> null
                        raw.startsWith("{") -> JSONObject(raw)
                        else -> {
                            val unescaped = JSONObject("{\"v\":$raw}").optString("v")
                            if (unescaped.isNotBlank()) JSONObject(unescaped) else null
                        }
                    }
                }.getOrNull() ?: continue

                if (obj.optBoolean("ready", false)) {
                    val dataUrl = obj.optString("dataUrl")
                    if (dataUrl.startsWith("data:image/", ignoreCase = true)) {
                        val decoded = decodeDataImageUri(dataUrl)
                        if (decoded != null && isLikelyImageBytes(decoded)) {
                            return@withContext decoded
                        }
                    }
                    val src = obj.optString("src")
                    val cookieStr = runCatching { CookieManager.getInstance().getCookie(SOURCE_URL) }.getOrNull()
                    if (src.startsWith("http", ignoreCase = true)) {
                        val fetched = withContext(Dispatchers.IO) {
                            runCatching { tryFetchImageBytesHttp(src, cookieStr) }.getOrNull()
                        }
                        if (fetched != null) return@withContext fetched
                    }
                    if (rendererGone || webView !== wv) return@withContext null
                    // Final fallback: draw the rendered WebView image region directly to JPEG
                    val x = obj.optInt("x", 0).coerceIn(0, 639)
                    val y = obj.optInt("y", 0).coerceIn(0, 639)
                    val w = obj.optInt("w", 640).coerceIn(96, 640 - x)
                    val h = obj.optInt("h", 640).coerceIn(96, 640 - y)
                    var fullBmp: Bitmap? = null
                    var cropBmp: Bitmap? = null
                    try {
                        fullBmp = Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888)
                        wv.draw(Canvas(fullBmp))
                        cropBmp = Bitmap.createBitmap(fullBmp, x, y, w, h)
                        val baos = ByteArrayOutputStream()
                        cropBmp.compress(Bitmap.CompressFormat.JPEG, 90, baos)
                        val jpgBytes = baos.toByteArray()
                        if (isLikelyImageBytes(jpgBytes, "image/jpeg")) {
                            return@withContext jpgBytes
                        }
                    } finally {
                        cropBmp?.let { if (!it.isRecycled) it.recycle() }
                        fullBmp?.let { if (!it.isRecycled) it.recycle() }
                    }
                }
            }
            null
        } catch (e: Exception) {
            Log.w(TAG, "WebView selfie extraction failed", e)
            null
        } finally {
            WebViewStabilityHelper.safeDestroyWebView(webView)
        }
    }

    suspend fun fetchRandomSelfieFile(context: Context): Result<File> {
        return try {
            val httpBytes = withContext(Dispatchers.IO) {
                val existingCookies = runCatching { CookieManager.getInstance().getCookie(SOURCE_URL) }.getOrNull()
                runCatching { tryFetchImageBytesHttp(DIRECT_IMAGE_URL, existingCookies) }.getOrNull()
                    ?: runCatching { tryFetchImageBytesHttp(SOURCE_URL, existingCookies) }.getOrNull()
            }

            val finalBytes = httpBytes ?: fetchImageBytesViaWebView(context)
                ?: return Result.failure(
                    IllegalStateException("Không thể trích xuất ảnh JPEG từ thispersondoesnotexist.com")
                )

            val outFile = withContext(Dispatchers.IO) {
                val dir = File(context.cacheDir, "selfie_uploads").apply {
                    if (!exists()) mkdirs()
                }
                dir.listFiles()
                    ?.sortedByDescending { it.lastModified() }
                    ?.drop(3)
                    ?.forEach { runCatching { it.delete() } }

                File(dir, "selfie_282_${System.currentTimeMillis()}.jpg").apply {
                    writeBytes(finalBytes)
                }
            }
            Log.d(TAG, "Saved selfie (${finalBytes.size} bytes) -> ${outFile.absolutePath}")
            Result.success(outFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchRandomSelfieUri(context: Context): Result<Uri> {
        return fetchRandomSelfieFile(context).mapCatching { file ->
            runCatching {
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            }.getOrElse {
                Uri.fromFile(file)
            }
        }
    }
}
