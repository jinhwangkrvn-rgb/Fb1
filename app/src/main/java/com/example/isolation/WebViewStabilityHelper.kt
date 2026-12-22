package com.example.isolation

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import java.util.Locale
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Centralizes WebView rendering stability guards to prevent Chromium renderer crashes
 * (`aw_browser_terminator.cc` code -1) and DRM `Failed to open rendernode` errors on
 * virtualized emulators or after renderer crash recovery.
 */
object WebViewStabilityHelper {

    const val DESTROYED_WEBVIEW_TAG = "__pv_wv_destroyed"

    fun isVirtualizedEmulatorEnvironment(
        fingerprint: String = Build.FINGERPRINT.orEmpty(),
        hardware: String = Build.HARDWARE.orEmpty(),
        model: String = Build.MODEL.orEmpty(),
        product: String = Build.PRODUCT.orEmpty(),
        brand: String = Build.BRAND.orEmpty()
    ): Boolean {
        val fp = fingerprint.lowercase(Locale.US)
        val hw = hardware.lowercase(Locale.US)
        val md = model.lowercase(Locale.US)
        val pr = product.lowercase(Locale.US)
        val br = brand.lowercase(Locale.US)
        return fp.startsWith("generic") ||
            fp.startsWith("unknown") ||
            fp.contains("emulator") ||
            fp.contains("test-keys") && (pr.contains("sdk") || hw.contains("ranchu") || hw.contains("goldfish")) ||
            hw.contains("ranchu") ||
            hw.contains("goldfish") ||
            hw.contains("cutf") ||
            md.contains("emulator") ||
            md.contains("android sdk built for") ||
            md.contains("sdk_gphone") ||
            pr.contains("sdk_gphone") ||
            pr.contains("emulator") ||
            pr.contains("vbox") ||
            (br == "generic" && hw != "qcom")
    }

    fun resolveRecommendedLayerType(
        forceSoftware: Boolean = false,
        isOffscreenOrHidden: Boolean = false,
        isEmulator: Boolean = isVirtualizedEmulatorEnvironment()
    ): Int {
        return if (forceSoftware || isOffscreenOrHidden || isEmulator) {
            View.LAYER_TYPE_SOFTWARE
        } else {
            View.LAYER_TYPE_NONE
        }
    }

    fun applySafeWebViewLayer(
        webView: WebView,
        forceSoftware: Boolean = false,
        isOffscreenOrHidden: Boolean = false
    ) {
        val layerType = resolveRecommendedLayerType(
            forceSoftware = forceSoftware,
            isOffscreenOrHidden = isOffscreenOrHidden
        )
        if (webView.layerType != layerType) {
            webView.setLayerType(layerType, null)
        }
    }

    fun safeDestroyWebView(webView: WebView?) {
        if (webView == null || webView.tag == DESTROYED_WEBVIEW_TAG) return
        webView.tag = DESTROYED_WEBVIEW_TAG
        (webView.parent as? ViewGroup)?.removeView(webView)
        runCatching {
            webView.stopLoading()
            webView.onPause()
            webView.removeAllViews()
            webView.webChromeClient = null
            webView.webViewClient = WebViewClient()
            webView.destroy()
        }
    }

    private tailrec fun findActivity(context: Context): Activity? = when (context) {
        is Activity -> context
        is ContextWrapper -> findActivity(context.baseContext)
        else -> null
    }

    suspend fun captureBitmapSafely(webView: WebView): Bitmap? = withContext(Dispatchers.Main) {
        if (webView.tag == DESTROYED_WEBVIEW_TAG || !webView.isAttachedToWindow || webView.windowToken == null) {
            return@withContext null
        }
        val w = webView.width
        val h = webView.height
        if (w <= 0 || h <= 0) return@withContext null

        val maxWidth = 720f
        val maxHeight = 1280f
        val scale = minOf(
            if (w > maxWidth) maxWidth / w.toFloat() else 1f,
            if (h > maxHeight) maxHeight / h.toFloat() else 1f
        )
        val targetW = (w * scale).toInt().coerceAtLeast(1)
        val targetH = (h * scale).toInt().coerceAtLeast(1)

        // When hardware-accelerated on API 26+, try PixelCopy first to avoid software readback stalls
        if (webView.layerType != View.LAYER_TYPE_SOFTWARE && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val activityWindow = findActivity(webView.context)?.window
            if (activityWindow != null) {
                val loc = IntArray(2)
                webView.getLocationInWindow(loc)
                val srcRect = Rect(loc[0], loc[1], loc[0] + w, loc[1] + h)
                if (srcRect.width() > 0 && srcRect.height() > 0) {
                    val copyBitmap = runCatching {
                        Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                    }.getOrNull()
                    if (copyBitmap != null) {
                        val copySuccess = withTimeoutOrNull(1_500L) {
                            suspendCancellableCoroutine { cont ->
                                try {
                                    PixelCopy.request(
                                        activityWindow,
                                        srcRect,
                                        copyBitmap,
                                        { result ->
                                            if (cont.isActive) {
                                                cont.resume(result == PixelCopy.SUCCESS)
                                            }
                                        },
                                        Handler(Looper.getMainLooper())
                                    )
                                } catch (_: Throwable) {
                                    if (cont.isActive) cont.resume(false)
                                }
                            }
                        } == true
                        if (copySuccess) {
                            return@withContext copyBitmap
                        }
                        if (!copyBitmap.isRecycled) copyBitmap.recycle()
                    }
                }
            }
        }

        // Software draw fallback (safe and fast when LAYER_TYPE_SOFTWARE is active)
        runCatching {
            val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            if (scale < 1f) {
                canvas.scale(scale, scale)
            }
            webView.draw(canvas)
            bmp
        }.getOrNull()
    }
}
