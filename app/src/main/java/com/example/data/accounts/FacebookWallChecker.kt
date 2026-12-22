package com.example.data.accounts

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit

enum class WallCheckVerdict(val statusString: String) {
    LIVE("LIVE"),
    DIE("DIE"),
    CHECKPOINT("CHECKPOINT"),
    ERROR("ERROR")
}

data class WallCheckItemResult(
    val profileId: String,
    val accountId: String,
    val uid: String,
    val verdict: WallCheckVerdict,
    val detail: String,
    val checkedAtMs: Long = System.currentTimeMillis()
)

data class BatchWallCheckState(
    val isRunning: Boolean = false,
    val total: Int = 0,
    val completed: Int = 0,
    val liveCount: Int = 0,
    val dieCount: Int = 0,
    val checkpointCount: Int = 0,
    val errorCount: Int = 0,
    val currentTargetLabel: String = "",
    val resultsByProfileId: Map<String, WallCheckItemResult> = emptyMap()
) {
    val progressFraction: Float
        get() = if (total <= 0) 0f else (completed.toFloat() / total.toFloat()).coerceIn(0f, 1f)
}

/**
 * Checks Facebook account wall / live-die / checkpoint status using real HTTP requests:
 * 1) Authenticated cookie session probe (`https://m.facebook.com/me`) when cookie is present.
 * 2) Public Graph API wall avatar probe (`https://graph.facebook.com/{uid}/picture?redirect=false`)
 *    + public mobile wall confirmation (`https://m.facebook.com/profile.php?id={uid}`) when ambiguous.
 */
class FacebookWallChecker(
    private val httpClient: OkHttpClient = defaultClient()
) {

    suspend fun checkWall(
        profileId: String,
        accountId: String,
        explicitUid: String,
        cookieString: String
    ): WallCheckItemResult = withContext(Dispatchers.IO) {
        val uid = resolveTargetUid(explicitUid, cookieString)
        val cleanCookie = cookieString.trim()

        if (uid.isBlank() && cleanCookie.isBlank()) {
            return@withContext WallCheckItemResult(
                profileId = profileId,
                accountId = accountId,
                uid = "",
                verdict = WallCheckVerdict.ERROR,
                detail = "Thiếu cả UID và Cookie để check wall."
            )
        }

        // Step 1: If cookie exists, verify active session + checkpoint status first
        var cookieCheckNote: String? = null
        if (cleanCookie.isNotBlank()) {
            val cookieProbe = probeCookieSession(cleanCookie)
            if (cookieProbe.first == WallCheckVerdict.CHECKPOINT) {
                return@withContext WallCheckItemResult(
                    profileId = profileId,
                    accountId = accountId,
                    uid = uid,
                    verdict = WallCheckVerdict.CHECKPOINT,
                    detail = cookieProbe.second
                )
            }
            if (cookieProbe.first == WallCheckVerdict.LIVE) {
                return@withContext WallCheckItemResult(
                    profileId = profileId,
                    accountId = accountId,
                    uid = uid,
                    verdict = WallCheckVerdict.LIVE,
                    detail = cookieProbe.second
                )
            }
            cookieCheckNote = cookieProbe.second
        }

        // Step 2: Public UID wall probe via Graph picture + mobile wall fallback
        if (uid.isNotBlank()) {
            val graphOutcome = probeGraphWallByUid(uid)
            if (graphOutcome != null) {
                val (verdict, detail) = graphOutcome
                val combinedDetail = if (cookieCheckNote != null && verdict == WallCheckVerdict.LIVE) {
                    "$detail • $cookieCheckNote"
                } else {
                    detail
                }
                return@withContext WallCheckItemResult(
                    profileId = profileId,
                    accountId = accountId,
                    uid = uid,
                    verdict = verdict,
                    detail = combinedDetail
                )
            }
        }

        WallCheckItemResult(
            profileId = profileId,
            accountId = accountId,
            uid = uid,
            verdict = if (cookieCheckNote != null) WallCheckVerdict.DIE else WallCheckVerdict.ERROR,
            detail = cookieCheckNote ?: "Không thể xác minh trạng thái wall."
        )
    }

    private fun probeCookieSession(cookieString: String): Pair<WallCheckVerdict, String> {
        return try {
            val req = Request.Builder()
                .url("https://m.facebook.com/me")
                .addHeader("Cookie", cookieString)
                .addHeader("User-Agent", MOBILE_USER_AGENT)
                .addHeader("Accept-Language", "en-US,en;q=0.9")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val finalUrl = resp.request.url.toString()
                val bodySnippet = resp.body?.string()?.take(24_000).orEmpty()
                classifyCookieResponse(resp.code, finalUrl, bodySnippet)
            }
        } catch (e: Exception) {
            WallCheckVerdict.ERROR to "Lỗi kiểm tra cookie: ${e.localizedMessage ?: "Timeout"}"
        }
    }

    private fun probeGraphWallByUid(uid: String): Pair<WallCheckVerdict, String>? {
        return try {
            val graphUrl = "https://graph.facebook.com/$uid/picture?redirect=false&type=normal"
            val req = Request.Builder()
                .url(graphUrl)
                .addHeader("User-Agent", MOBILE_USER_AGENT)
                .get()
                .build()
            val graphResult = httpClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                classifyGraphPictureResponse(resp.code, body)
            }
            if (graphResult.first == WallCheckVerdict.LIVE) {
                return graphResult
            }
            // Cross-check m.facebook.com/profile.php?id={uid} if Graph returned error/ambiguous
            val mobileWall = probePublicMobileProfile(uid)
            if (mobileWall != null && mobileWall.first != WallCheckVerdict.ERROR) {
                return mobileWall
            }
            graphResult
        } catch (e: Exception) {
            WallCheckVerdict.ERROR to "Lỗi kết nối Graph: ${e.localizedMessage ?: "Network error"}"
        }
    }

    private fun probePublicMobileProfile(uid: String): Pair<WallCheckVerdict, String>? {
        return try {
            val url = "https://m.facebook.com/profile.php?id=$uid"
            val req = Request.Builder()
                .url(url)
                .addHeader("User-Agent", MOBILE_USER_AGENT)
                .addHeader("Accept-Language", "en-US,en;q=0.9")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val finalUrl = resp.request.url.toString()
                val bodySnippet = resp.body?.string()?.take(24_000).orEmpty()
                classifyPublicWallResponse(resp.code, finalUrl, bodySnippet)
            }
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val MOBILE_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 15; SM-S938B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Mobile Safari/537.36"

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()

        fun resolveTargetUid(explicitUid: String, cookieString: String): String {
            val trimmed = explicitUid.trim()
            if (trimmed.isNotBlank()) return trimmed
            return FacebookAccountCodec.extractCUserFromCookie(cookieString)
        }

        fun classifyGraphPictureResponse(httpCode: Int, responseBody: String): Pair<WallCheckVerdict, String> {
            return try {
                val json = JSONObject(responseBody)
                val errorObj = json.optJSONObject("error")
                if (errorObj != null) {
                    val code = errorObj.optInt("code", httpCode)
                    val msg = errorObj.optString("message", "Graph error").take(60)
                    return if (code == 803 || msg.contains("does not exist", true) || msg.contains("Unsupported get request", true)) {
                        WallCheckVerdict.DIE to "Wall DIE (Graph $code)"
                    } else {
                        WallCheckVerdict.DIE to "Wall không khả dụng ($code: $msg)"
                    }
                }
                val dataObj = json.optJSONObject("data")
                val picUrl = dataObj?.optString("url").orEmpty()
                if (httpCode in 200..299 && picUrl.isNotBlank()) {
                    val silhouette = dataObj?.optBoolean("is_silhouette", false) ?: false
                    val note = if (silhouette) "Wall LIVE (avatar mặc định)" else "Wall LIVE (Graph 200)"
                    WallCheckVerdict.LIVE to note
                } else if (httpCode == 404 || httpCode == 400) {
                    WallCheckVerdict.DIE to "Wall DIE (HTTP $httpCode)"
                } else {
                    WallCheckVerdict.ERROR to "Graph HTTP $httpCode"
                }
            } catch (_: Exception) {
                when (httpCode) {
                    in 200..299 -> WallCheckVerdict.LIVE to "Wall LIVE (HTTP $httpCode)"
                    404, 400 -> WallCheckVerdict.DIE to "Wall DIE (HTTP $httpCode)"
                    else -> WallCheckVerdict.ERROR to "Phản hồi Graph HTTP $httpCode"
                }
            }
        }

        fun classifyCookieResponse(
            httpCode: Int,
            finalUrl: String,
            bodySnippet: String
        ): Pair<WallCheckVerdict, String> {
            val urlLower = finalUrl.lowercase(Locale.US)
            val bodyLower = bodySnippet.lowercase(Locale.US)

            if (urlLower.contains("/checkpoint") ||
                urlLower.contains("login/checkpoint") ||
                bodyLower.contains("we suspended your account") ||
                bodyLower.contains("confirm your identity") ||
                bodyLower.contains("tài khoản của bạn đã bị tạm khóa") ||
                bodyLower.contains("180 days")
            ) {
                return WallCheckVerdict.CHECKPOINT to "Checkpoint / Khóa 282"
            }

            if (urlLower.contains("/login") || urlLower.contains("login.php")) {
                return WallCheckVerdict.DIE to "Cookie hết hạn / Login redirect"
            }

            if (httpCode in 200..299 &&
                (urlLower.contains("facebook.com/") && !urlLower.contains("/recover"))
            ) {
                return WallCheckVerdict.LIVE to "Cookie & Wall LIVE"
            }

            return WallCheckVerdict.ERROR to "Cookie HTTP $httpCode"
        }

        fun classifyPublicWallResponse(
            httpCode: Int,
            finalUrl: String,
            bodySnippet: String
        ): Pair<WallCheckVerdict, String> {
            val urlLower = finalUrl.lowercase(Locale.US)
            val bodyLower = bodySnippet.lowercase(Locale.US)

            if (urlLower.contains("/checkpoint")) {
                return WallCheckVerdict.CHECKPOINT to "Wall Checkpoint"
            }
            if (httpCode == 404 ||
                bodyLower.contains("content isn't available") ||
                bodyLower.contains("page isn't available") ||
                bodyLower.contains("this page isn't available") ||
                bodyLower.contains("nội dung này hiện không khả dụng") ||
                bodyLower.contains("trang này không hiển thị")
            ) {
                return WallCheckVerdict.DIE to "Wall DIE / Bị vô hiệu hóa"
            }
            if (httpCode in 200..299 && !urlLower.contains("/login")) {
                return WallCheckVerdict.LIVE to "Wall LIVE (Profile 200)"
            }
            if (urlLower.contains("/login")) {
                // Login wall on m.facebook without Graph live confirmation can't confirm LIVE
                return WallCheckVerdict.ERROR to "Yêu cầu đăng nhập để xem wall"
            }
            return WallCheckVerdict.ERROR to "Mobile Wall HTTP $httpCode"
        }
    }
}
