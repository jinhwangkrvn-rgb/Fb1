package com.example.isolation

import android.content.Context
import android.net.Uri
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.ScriptHandler
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.example.model.UserAgentPreset
import java.security.MessageDigest

data class RuntimeChromeVersion(
    val major: String,
    val fullVersion: String
)

data class ShieldDeviceIdentity(
    val brand: String,
    val model: String,
    val serialNumber: String,
    val imei1: String,
    val imei2: String,
    val androidId: String,
    val soc: String,
    val gpu: String,
    val ramGb: Int,
    val cpuCores: Int,
    val screenWidth: Int,
    val screenHeight: Int,
    val densityDpi: Int,
    val phoneNumber: String,
    val carrierName: String,
    val mccMnc: String,
    val isoCountry: String,
    val iccid: String,
    val imsi: String,
    val networkType: String,
    val effectiveType: String,
    val downlinkMbps: Double,
    val rttMs: Int,
    val wifiSsid: String,
    val localIp: String,
    val publicIp: String,
    val macAddress: String,
    val dnsServers: String,
    val androidVersion: String,
    val sdkInt: Int,
    val osSkin: String,
    val buildId: String,
    val buildFingerprint: String,
    val securityPatch: String,
    val basebandVersion: String,
    val kernelVersion: String,
    val bootloaderVersion: String,
    val webViewEngine: String
)

/**
 * Generates unified Shield + User-Agent + Latest Android Device Fingerprint scripts
 * injected into isolated WebView containers so every clone presents a coherent, non-colliding
 * device identity and blocks WebRTC / Canvas / Audio / Tracker fingerprinting leaks.
 */
object ShieldInjectionEngine {

    const val DEFAULT_FALLBACK_URL = "https://duckduckgo.com"

    fun resolveUserAgent(
        presetName: String?,
        forceDesktopMode: Boolean = false
    ): UserAgentPreset {
        if (forceDesktopMode) return UserAgentPreset.DESKTOP_LINUX_ISOLATED
        return UserAgentPreset.fromNameOrDefault(presetName)
    }

    fun getSafeSystemDefaultUserAgent(context: Context): String? {
        return runCatching { WebSettings.getDefaultUserAgent(context) }.getOrNull()
    }

    /**
     * Resolves the real Chromium WebView major/full version running on the device so that
     * HTTP Client Hints, User-Agent, and navigator.userAgentData match the actual Blink/TLS engine.
     */
    fun resolveRuntimeChromeVersion(
        runtimeDefaultUa: String?,
        fallbackPreset: UserAgentPreset
    ): RuntimeChromeVersion {
        val fullRegex = Regex("""Chrome/(\d+)\.(\d+\.\d+\.\d+)""")
        val runtimeMatch = runtimeDefaultUa?.let { fullRegex.find(it) }
        if (runtimeMatch != null) {
            val major = runtimeMatch.groupValues[1]
            val rest = runtimeMatch.groupValues[2]
            val full = if (rest == "0.0.0") {
                defaultFullVersionForMajor(major)
            } else {
                "$major.$rest"
            }
            return RuntimeChromeVersion(major = major, fullVersion = full)
        }
        val majorOnlyMatch = runtimeDefaultUa?.let { Regex("""Chrome/(\d+)""").find(it) }
        if (majorOnlyMatch != null) {
            val major = majorOnlyMatch.groupValues[1]
            return RuntimeChromeVersion(major = major, fullVersion = defaultFullVersionForMajor(major))
        }
        val presetMajor = Regex("""Chrome/(\d+)""").find(fallbackPreset.userAgentString)?.groupValues?.getOrNull(1)
            ?: if (fallbackPreset.androidVersion == "16") "135" else "134"
        return RuntimeChromeVersion(
            major = presetMajor,
            fullVersion = defaultFullVersionForMajor(presetMajor)
        )
    }

    private fun defaultFullVersionForMajor(major: String): String = when (major) {
        "136" -> "136.0.7103.60"
        "135" -> "135.0.7049.111"
        "134" -> "134.0.6998.135"
        "133" -> "133.0.6943.137"
        "132" -> "132.0.6834.163"
        else -> "$major.0.0.0"
    }

    /**
     * Produces an authentic Chrome Mobile / Desktop User-Agent string with NO `; wv` token and
     * synchronized to the host WebView's real Chromium major version (reduced Chrome/M.0.0.0 token).
     */
    fun resolveEffectiveUserAgentString(
        preset: UserAgentPreset,
        runtimeDefaultUa: String? = null
    ): String {
        val chromeVer = resolveRuntimeChromeVersion(runtimeDefaultUa, preset)
        val withoutWv = preset.userAgentString
            .replace("; wv)", ")")
            .replace("; wv;", ";")
        return withoutWv.replace(Regex("""Chrome/\d+(?:\.\d+)*"""), "Chrome/${chromeVer.major}.0.0.0")
    }

    /**
     * Chromium limits navigator.deviceMemory to [0.25, 0.5, 1, 2, 4, 8]. Exposing 12 or 16
     * immediately reveals JS spoofing.
     */
    fun resolveEffectiveDeviceMemoryGb(preset: UserAgentPreset): Double = when {
        preset.ramGb >= 8 -> 8.0
        preset.ramGb >= 4 -> 4.0
        preset.ramGb >= 2 -> 2.0
        else -> 1.0
    }

    fun resolveWebGlVendorAndRenderer(preset: UserAgentPreset): Pair<String, String> {
        val gpu = preset.gpuRenderer.trim()
        if (preset.isDesktop) {
            val renderer = if (gpu.startsWith("ANGLE", ignoreCase = true)) gpu else "ANGLE (Intel, Mesa Intel(R) Graphics, OpenGL 4.6)"
            return "Google Inc. (Intel)" to renderer
        }
        return when {
            gpu.contains("Adreno", ignoreCase = true) -> {
                val renderer = if (gpu.startsWith("ANGLE", ignoreCase = true)) gpu else "ANGLE (Qualcomm, $gpu, OpenGL ES 3.2)"
                "Google Inc. (Qualcomm)" to renderer
            }
            gpu.contains("Mali", ignoreCase = true) -> {
                val renderer = if (gpu.startsWith("ANGLE", ignoreCase = true)) gpu else "ANGLE (ARM, $gpu, OpenGL ES 3.2)"
                "Google Inc. (ARM)" to renderer
            }
            gpu.contains("PowerVR", ignoreCase = true) -> {
                val renderer = if (gpu.startsWith("ANGLE", ignoreCase = true)) gpu else "ANGLE (Imagination Technologies, $gpu, OpenGL ES 3.2)"
                "Google Inc. (Imagination Technologies)" to renderer
            }
            else -> {
                val renderer = if (gpu.startsWith("ANGLE", ignoreCase = true)) gpu else "ANGLE (ARM, $gpu, OpenGL ES 3.2)"
                "Google Inc. (ARM)" to renderer
            }
        }
    }

    fun resolveDevicePixelRatio(preset: UserAgentPreset): Double {
        if (preset.isDesktop) return 1.0
        return when {
            preset.screenWidth <= 395 -> 3.0
            else -> 2.625
        }
    }

    /**
     * Applies full real-device WebView hardening:
     * - Strips X-Requested-With package leak header
     * - Aligns HTTP Sec-CH-UA* User-Agent Metadata to the selected device + host Chromium version
     * - Aligns WebSettings to Chrome Mobile defaults
     * - Registers DOCUMENT_START JavaScript injection (before any page script executes)
     */
    fun configureRealDeviceWebView(
        webView: WebView,
        preset: UserAgentPreset,
        blockWebRtcLeak: Boolean,
        dnsShieldEnabled: Boolean,
        fingerprintShieldEnabled: Boolean,
        containerSalt: String,
        geoProfile: GeoLocaleProfile?,
        forceEnglishLanguage: Boolean,
        vpnIp: String?,
        previousScriptHandler: ScriptHandler? = null
    ): ScriptHandler? {
        runCatching { WebView.setWebContentsDebuggingEnabled(false) }

        val runtimeDefaultUa = getSafeSystemDefaultUserAgent(webView.context)
        val chromeVer = resolveRuntimeChromeVersion(runtimeDefaultUa, preset)
        val effectiveUa = resolveEffectiveUserAgentString(preset, runtimeDefaultUa)

        webView.isFocusable = true
        webView.isFocusableInTouchMode = true
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
            loadsImagesAutomatically = true
            mediaPlaybackRequiresUserGesture = false
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(false)
            cacheMode = WebSettings.LOAD_DEFAULT
            allowFileAccess = false
            allowContentAccess = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            setGeolocationEnabled(geoProfile != null)
            textZoom = 100
            @Suppress("DEPRECATION")
            savePassword = false
            @Suppress("DEPRECATION")
            saveFormData = false
            userAgentString = effectiveUa
        }

        if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
            runCatching {
                WebSettingsCompat.setRequestedWithHeaderOriginAllowList(webView.settings, emptySet())
            }
        }

        if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
            runCatching {
                val brandList = listOf(
                    UserAgentMetadata.BrandVersion.Builder()
                        .setBrand("Chromium")
                        .setMajorVersion(chromeVer.major)
                        .setFullVersion(chromeVer.fullVersion)
                        .build(),
                    UserAgentMetadata.BrandVersion.Builder()
                        .setBrand("Google Chrome")
                        .setMajorVersion(chromeVer.major)
                        .setFullVersion(chromeVer.fullVersion)
                        .build(),
                    UserAgentMetadata.BrandVersion.Builder()
                        .setBrand("Not(A:Brand")
                        .setMajorVersion("99")
                        .setFullVersion("99.0.0.0")
                        .build()
                )
                val metadata = UserAgentMetadata.Builder()
                    .setBrandVersionList(brandList)
                    .setArchitecture(if (preset.isDesktop) "x86" else "arm")
                    .setBitness(64)
                    .setFullVersion(chromeVer.fullVersion)
                    .setMobile(!preset.isDesktop)
                    .setModel(preset.modelCode)
                    .setPlatform(if (preset.isDesktop) "Linux" else "Android")
                    .setPlatformVersion(if (preset.isDesktop) "6.8.0" else "${preset.androidVersion}.0.0")
                    .setWow64(false)
                    .build()
                WebSettingsCompat.setUserAgentMetadata(webView.settings, metadata)
            }
        }

        runCatching { previousScriptHandler?.remove() }

        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            val script = buildShieldSpoofScript(
                preset = preset,
                blockWebRtcLeak = blockWebRtcLeak,
                dnsShieldEnabled = dnsShieldEnabled,
                fingerprintShieldEnabled = fingerprintShieldEnabled,
                containerSalt = containerSalt,
                geoProfile = geoProfile,
                forceEnglishLanguage = forceEnglishLanguage,
                vpnIp = vpnIp,
                runtimeDefaultUa = runtimeDefaultUa
            )
            return runCatching {
                WebViewCompat.addDocumentStartJavaScript(webView, script, setOf("*"))
            }.getOrNull()
        }
        return null
    }

    fun sanitizeLaunchUrl(rawUrl: String?): String {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isBlank()) return DEFAULT_FALLBACK_URL
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return trimmed
        }
        return if (trimmed.contains('.') && !trimmed.contains(' ')) {
            "https://$trimmed"
        } else {
            DEFAULT_FALLBACK_URL
        }
    }

    /**
     * Extracts browser fallback URLs from Android `intent://` deep-link redirects commonly
     * triggered by social web apps (Facebook, Zalo, TikTok, Instagram) so the isolated
     * WebView follows the web page instead of stalling on an unhandled blank screen.
     */
    fun extractBrowserFallbackUrl(url: String?): String? {
        if (url.isNullOrBlank()) return null
        if (url.startsWith("intent://", ignoreCase = true)) {
            val fallbackRegex = Regex("S\\.browser_fallback_url=([^;]+)")
            val match = fallbackRegex.find(url)
            if (match != null) {
                val decoded = Uri.decode(match.groupValues[1]).trim()
                if (decoded.startsWith("http://", ignoreCase = true) ||
                    decoded.startsWith("https://", ignoreCase = true)
                ) {
                    return decoded
                }
            }
        }
        return null
    }

    fun isFacebookUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val host = runCatching { java.net.URI(url.trim()).host?.lowercase().orEmpty() }.getOrDefault("")
        return host == "facebook.com" || host.endsWith(".facebook.com") || url.contains("facebook.com/", ignoreCase = true)
    }

    fun enforceFacebookEnglishUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return "https://m.facebook.com/?locale=en_US"
        if (!isFacebookUrl(trimmed)) return trimmed

        val lower = trimmed.lowercase()
        // Do not rewrite static CDN, tracker, or non-page API endpoints
        if (lower.contains("connect.facebook.net") ||
            lower.contains("fbcdn.net") ||
            lower.contains("/ajax/") ||
            lower.contains("/tr/") ||
            lower.contains("/plugins/") ||
            lower.contains("/logout.php") ||
            lower.contains("l.facebook.com/l.php")
        ) {
            return trimmed
        }

        val hashIdx = trimmed.indexOf('#')
        val basePart = if (hashIdx >= 0) trimmed.substring(0, hashIdx) else trimmed
        val fragment = if (hashIdx >= 0) trimmed.substring(hashIdx) else ""

        // If a non-English locale= parameter exists, replace it with locale=en_US
        val localeParamRegex = Regex("([?&])locale=([^&#]+)", RegexOption.IGNORE_CASE)
        val match = localeParamRegex.find(basePart)
        if (match != null) {
            val currentVal = match.groupValues[2]
            if (currentVal.equals("en_US", ignoreCase = true)) {
                return trimmed
            }
            val updated = basePart.replaceRange(match.range, "${match.groupValues[1]}locale=en_US")
            return updated + fragment
        }

        val pathLower = runCatching { java.net.URI(basePart).path?.lowercase().orEmpty() }.getOrDefault(lower)
        val shouldAppendLocale = pathLower.isEmpty() ||
            pathLower == "/" ||
            pathLower.contains("checkpoint") ||
            pathLower.contains("282") ||
            pathLower.contains("/reg") ||
            pathLower.contains("r.php") ||
            pathLower.contains("login") ||
            pathLower.contains("confirm") ||
            pathLower.contains("consent") ||
            pathLower.contains("recover") ||
            pathLower.contains("profile") ||
            pathLower.contains("/nt/") ||
            !pathLower.substringAfterLast('/').contains('.')

        if (!shouldAppendLocale) return trimmed

        val sep = if (basePart.contains('?')) "&" else "?"
        return "${basePart}${sep}locale=en_US${fragment}"
    }

    /**
     * Used inside WebViewClient.shouldOverrideUrlLoading so in-flight registration/consent/OTP
     * redirects without an explicit locale query parameter are NOT aborted & re-issued via loadUrl()
     * (which strips Facebook's transient flow tokens and resets the wizard back to "Get started").
     * Returns a rewritten URL only when a non-English `locale=` parameter is explicitly present.
     */
    fun shouldOverrideNavigationWithEnglishLocale(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank() || !isFacebookUrl(trimmed)) return null
        val lower = trimmed.lowercase()
        if (lower.contains("connect.facebook.net") ||
            lower.contains("fbcdn.net") ||
            lower.contains("/ajax/") ||
            lower.contains("/tr/") ||
            lower.contains("/plugins/") ||
            lower.contains("/logout.php") ||
            lower.contains("l.facebook.com/l.php")
        ) {
            return null
        }
        val hashIdx = trimmed.indexOf('#')
        val basePart = if (hashIdx >= 0) trimmed.substring(0, hashIdx) else trimmed
        val fragment = if (hashIdx >= 0) trimmed.substring(hashIdx) else ""
        val localeParamRegex = Regex("([?&])locale=([^&#]+)", RegexOption.IGNORE_CASE)
        val match = localeParamRegex.find(basePart) ?: return null
        val currentVal = match.groupValues[2]
        if (currentVal.equals("en_US", ignoreCase = true)) return null
        return basePart.replaceRange(match.range, "${match.groupValues[1]}locale=en_US") + fragment
    }

    fun resolveAcceptThirdPartyCookies(
        isFacebookApp: Boolean,
        blockThirdPartyCookies: Boolean
    ): Boolean {
        return if (isFacebookApp) true else !blockThirdPartyCookies
    }

    fun enforceFacebookEnglishCookies() {
        runCatching {
            val cm = android.webkit.CookieManager.getInstance()
            listOf(
                "https://m.facebook.com",
                "https://www.facebook.com",
                "https://mbasic.facebook.com"
            ).forEach { origin ->
                cm.setCookie(origin, "locale=en_US; path=/; domain=.facebook.com")
            }
            cm.flush()
        }
    }

    fun buildAcceptLanguageHeaders(
        geoProfile: GeoLocaleProfile?,
        forceEnglish: Boolean = false
    ): Map<String, String> {
        if (forceEnglish) {
            return mapOf("Accept-Language" to "en-US,en;q=0.9")
        }
        return if (geoProfile != null && geoProfile.acceptLanguageHeader.isNotBlank()) {
            mapOf("Accept-Language" to geoProfile.acceptLanguageHeader)
        } else {
            emptyMap()
        }
    }

    private data class CarrierRegionSpec(
        val carrierName: String,
        val mccMnc: String,
        val phonePrefix: String,
        val iccidPrefix: String
    )

    private fun deterministicBytes(seed: String): ByteArray {
        return try {
            MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.UTF_8))
        } catch (_: Exception) {
            seed.toByteArray(Charsets.UTF_8).copyOf(32)
        }
    }

    private fun digitsFromHash(bytes: ByteArray, offset: Int, count: Int): String {
        val sb = StringBuilder(count)
        for (i in 0 until count) {
            val b = bytes[(offset + i) % bytes.size].toInt() and 0xFF
            sb.append((b % 10).toString())
        }
        return sb.toString()
    }

    private fun alnumFromHash(bytes: ByteArray, offset: Int, count: Int): String {
        val alphabet = "0123456789ABCDEFGHJKLMNPQRSTUVWXYZ"
        val sb = StringBuilder(count)
        for (i in 0 until count) {
            val b = bytes[(offset + i) % bytes.size].toInt() and 0xFF
            sb.append(alphabet[b % alphabet.length])
        }
        return sb.toString()
    }

    private fun computeLuhnImei(prefix14: String): String {
        val digits14 = prefix14.filter { it.isDigit() }.padEnd(14, '0').take(14)
        var sum = 0
        for (i in 0 until 14) {
            var d = digits14[i] - '0'
            if (i % 2 == 1) {
                d *= 2
                if (d > 9) d -= 9
            }
            sum += d
        }
        val checkDigit = (10 - (sum % 10)) % 10
        return digits14 + checkDigit
    }

    private fun carrierForCountry(countryCode: String, selectorByte: Int): CarrierRegionSpec {
        val pool = when (countryCode.uppercase()) {
            "VN" -> listOf(
                CarrierRegionSpec("Viettel", "45204", "+84 98", "898404"),
                CarrierRegionSpec("Vinaphone", "45202", "+84 91", "898402"),
                CarrierRegionSpec("MobiFone", "45201", "+84 90", "898401")
            )
            "JP" -> listOf(
                CarrierRegionSpec("NTT DOCOMO", "44010", "+81 90", "898110"),
                CarrierRegionSpec("SoftBank", "44020", "+81 80", "898120"),
                CarrierRegionSpec("au KDDI", "44050", "+81 70", "898150")
            )
            "KR" -> listOf(
                CarrierRegionSpec("SK Telecom", "45005", "+82 10", "898205"),
                CarrierRegionSpec("KT", "45008", "+82 10", "898208"),
                CarrierRegionSpec("LG U+", "45006", "+82 10", "898206")
            )
            "SG" -> listOf(
                CarrierRegionSpec("Singtel", "52501", "+65 91", "896501"),
                CarrierRegionSpec("StarHub", "52505", "+65 82", "896505"),
                CarrierRegionSpec("M1", "52503", "+65 96", "896503")
            )
            "GB" -> listOf(
                CarrierRegionSpec("EE", "23430", "+44 77", "894430"),
                CarrierRegionSpec("Vodafone UK", "23415", "+44 78", "894415"),
                CarrierRegionSpec("O2-UK", "23410", "+44 79", "894410")
            )
            "DE" -> listOf(
                CarrierRegionSpec("Telekom.de", "26201", "+49 151", "894901"),
                CarrierRegionSpec("Vodafone.de", "26202", "+49 172", "894902")
            )
            "FR" -> listOf(
                CarrierRegionSpec("Orange F", "20801", "+33 6", "893301"),
                CarrierRegionSpec("SFR", "20810", "+33 7", "893310")
            )
            "TH" -> listOf(
                CarrierRegionSpec("AIS", "52003", "+66 81", "896603"),
                CarrierRegionSpec("TrueMove H", "52004", "+66 89", "896604")
            )
            "ID" -> listOf(
                CarrierRegionSpec("Telkomsel", "51010", "+62 812", "896210"),
                CarrierRegionSpec("Indosat", "51001", "+62 815", "896201")
            )
            else -> listOf(
                CarrierRegionSpec("T-Mobile", "310260", "+1 415", "890126"),
                CarrierRegionSpec("Verizon", "311480", "+1 212", "890148"),
                CarrierRegionSpec("AT&T", "310410", "+1 646", "890141")
            )
        }
        return pool[(selectorByte and 0xFF) % pool.size]
    }

    fun buildDeviceIdentity(
        preset: UserAgentPreset,
        containerSalt: String,
        geoProfile: GeoLocaleProfile? = null,
        dnsShieldEnabled: Boolean = true,
        vpnIp: String? = null,
        runtimeDefaultUa: String? = null
    ): ShieldDeviceIdentity {
        val hash = deterministicBytes("${preset.name}|${preset.modelCode}|$containerSalt|${geoProfile?.countryCode ?: "US"}")
        val countryCode = geoProfile?.countryCode?.uppercase()?.ifBlank { "US" } ?: "US"
        val carrier = carrierForCountry(countryCode, hash[0].toInt())
        val chromeVer = resolveRuntimeChromeVersion(runtimeDefaultUa, preset)

        val tacPrefix = when {
            preset.brand.equals("Samsung", ignoreCase = true) -> "35398111"
            preset.brand.equals("Google", ignoreCase = true) -> "35729410"
            preset.brand.equals("Xiaomi", ignoreCase = true) -> "86914205"
            preset.brand.equals("OPPO", ignoreCase = true) -> "86482106"
            preset.brand.equals("vivo", ignoreCase = true) -> "86753007"
            preset.brand.equals("OnePlus", ignoreCase = true) -> "86519306"
            preset.brand.equals("ASUS", ignoreCase = true) -> "35910214"
            preset.brand.equals("Sony", ignoreCase = true) -> "35461209"
            else -> "35681210"
        }
        val imei1 = computeLuhnImei(tacPrefix + digitsFromHash(hash, 1, 6))
        val imei2 = computeLuhnImei(tacPrefix + digitsFromHash(hash, 8, 6))

        val serialNumber = when {
            preset.brand.equals("Samsung", ignoreCase = true) -> "R5CX" + alnumFromHash(hash, 2, 7)
            preset.brand.equals("Google", ignoreCase = true) -> "4B" + alnumFromHash(hash, 3, 10)
            preset.brand.equals("Xiaomi", ignoreCase = true) -> alnumFromHash(hash, 4, 10)
            else -> alnumFromHash(hash, 5, 11)
        }

        val androidId = (0 until 8).joinToString("") { idx ->
            "%02x".format(hash[(idx + 12) % hash.size].toInt() and 0xFF)
        }

        val soc = when (preset) {
            UserAgentPreset.GALAXY_S26_ULTRA -> "Snapdragon 8 Elite Gen 2 (3nm)"
            UserAgentPreset.GALAXY_S25_ULTRA,
            UserAgentPreset.XIAOMI_15_ULTRA,
            UserAgentPreset.ONEPLUS_13,
            UserAgentPreset.ROG_PHONE_9_PRO -> "Snapdragon 8 Elite (3nm)"
            UserAgentPreset.S24_ULTRA_MOBILE,
            UserAgentPreset.GALAXY_Z_FOLD6,
            UserAgentPreset.SONY_XPERIA_1_VI -> "Snapdragon 8 Gen 3 (4nm)"
            UserAgentPreset.PIXEL_10_PRO_XL -> "Google Tensor G5 (3nm)"
            UserAgentPreset.PIXEL_9_PRO_XL -> "Google Tensor G4 (4nm)"
            UserAgentPreset.OPPO_FIND_X8_PRO,
            UserAgentPreset.VIVO_X200_PRO -> "MediaTek Dimensity 9400 (3nm)"
            UserAgentPreset.DESKTOP_LINUX_ISOLATED -> "AMD Ryzen / x86_64 Virtual CPU"
            UserAgentPreset.STEALTH_ANDROID_PIXEL -> "ARMv8-A Octa-Core"
        }

        val subDigits7 = digitsFromHash(hash, 14, 7)
        val phoneNumber = when (countryCode) {
            "JP", "KR" -> "${carrier.phonePrefix}-${subDigits7.substring(0, 4)}-${subDigits7.substring(3, 7)}"
            "US" -> "${carrier.phonePrefix}-${subDigits7.substring(0, 3)}-${subDigits7.substring(3, 7)}"
            else -> "${carrier.phonePrefix} ${subDigits7.substring(0, 3)} ${subDigits7.substring(3, 7)}"
        }

        val iccid = (carrier.iccidPrefix + digitsFromHash(hash, 16, 13)).take(19)
        val imsi = (carrier.mccMnc + digitsFromHash(hash, 19, 10)).take(15)

        val sdkInt = when {
            preset.isDesktop -> 0
            preset.androidVersion == "16" -> 36
            preset.androidVersion == "15" -> 35
            else -> 34
        }

        val osSkin = when {
            preset.isDesktop -> "Ubuntu 24.04 LTS (Wayland)"
            preset.brand.equals("Samsung", ignoreCase = true) ->
                if (preset.androidVersion == "16") "One UI 8.0" else "One UI 7.0"
            preset.brand.equals("Google", ignoreCase = true) -> "Pixel OS ${preset.androidVersion}"
            preset.brand.equals("Xiaomi", ignoreCase = true) -> "HyperOS 2.0"
            preset.brand.equals("OPPO", ignoreCase = true) -> "ColorOS 15.0"
            preset.brand.equals("vivo", ignoreCase = true) -> "Funtouch OS 15"
            preset.brand.equals("OnePlus", ignoreCase = true) -> "OxygenOS 15.0"
            preset.brand.equals("ASUS", ignoreCase = true) -> "ROG UI ${preset.androidVersion}"
            preset.brand.equals("Sony", ignoreCase = true) -> "Xperia UI ${preset.androidVersion}"
            else -> "AOSP ${preset.androidVersion}"
        }

        val buildId = when {
            preset.isDesktop -> "6.8.0-51-generic"
            preset.brand.equals("Samsung", ignoreCase = true) && preset.androidVersion == "16" -> "BP2A.250605.031.A3"
            preset.brand.equals("Samsung", ignoreCase = true) -> "AP3A.240905.015.A2"
            preset.brand.equals("Xiaomi", ignoreCase = true) -> "OS2.0.102.0.VOAMIXM"
            preset.brand.equals("OPPO", ignoreCase = true) -> "CPH2659_15.0.0.501"
            preset.brand.equals("OnePlus", ignoreCase = true) -> "CPH2653_15.0.0.405"
            preset.androidVersion == "16" -> "BP2A.250605.031"
            else -> "AP4A.250105.002"
        }

        val securityPatch = if (preset.androidVersion == "16") "2025-12-01" else "2025-10-05"
        val cleanModelToken = preset.modelCode.lowercase().replace(Regex("[^a-z0-9]"), "")
        val cleanBrandToken = preset.brand.lowercase().replace(Regex("[^a-z0-9]"), "")
        val buildFingerprint = if (preset.isDesktop) {
            "linux/x86_64/desktop:24.04/6.8.0-51:user/release-keys"
        } else {
            "$cleanBrandToken/$cleanModelToken/$cleanModelToken:${preset.androidVersion}/$buildId/${digitsFromHash(hash, 22, 8)}:user/release-keys"
        }

        val basebandVersion = if (preset.isDesktop) {
            "N/A (Wired/Wi-Fi NIC)"
        } else if (preset.brand.equals("Samsung", ignoreCase = true)) {
            "${preset.modelCode.replace("-", "")}XXU2AYK1"
        } else if (preset.brand.equals("Google", ignoreCase = true)) {
            "g5400q-250915-251001-B-13182"
        } else {
            "MPSS.DE.3.1.c2-00142-PINEAPPLE"
        }

        val kernelVersion = if (preset.isDesktop) {
            "6.8.0-51-generic #52-Ubuntu SMP"
        } else if (preset.androidVersion == "16") {
            "6.6.64-android16-4-g7c3a91e2"
        } else {
            "6.6.56-android15-8-g4a9c2d1e"
        }

        val bootloaderVersion = if (preset.isDesktop) {
            "GRUB2 EFI"
        } else {
            "${preset.modelCode.replace("-", "").take(8)}XXU2AYK1 (Verified: Green)"
        }

        val webViewEngine = if (preset.isDesktop) {
            "Chromium / WebView ${chromeVer.fullVersion}"
        } else {
            "Android System WebView (Chrome ${chromeVer.fullVersion})"
        }

        val downlinkMbps = 32.0 + ((hash[24].toInt() and 0x3F) * 0.9)
        val rttMs = 24 + (hash[25].toInt() and 0x1F)
        val wifiSsid = "HomeWiFi_5G_${alnumFromHash(hash, 26, 4)}"
        val localIp = "192.168.${1 + (hash[27].toInt() and 0x03)}.${20 + (hash[28].toInt() and 0x9F)}"
        val publicIp = vpnIp?.takeIf { it.isNotBlank() }
            ?: "10.8.${hash[29].toInt() and 0x1F}.${10 + (hash[30].toInt() and 0x7F)} (Direct)"
        val macAddress = "02:" + (0 until 5).joinToString(":") { idx ->
            "%02X".format(hash[(idx + 7) % hash.size].toInt() and 0xFF)
        }
        val dnsServers = if (dnsShieldEnabled) "1.1.1.1, 8.8.8.8 (DNS Shield)" else "Carrier Auto DNS"

        val densityDpi = when {
            preset.isDesktop -> 96
            preset.screenWidth <= 395 -> 480
            else -> 420
        }

        return ShieldDeviceIdentity(
            brand = preset.brand,
            model = preset.modelCode,
            serialNumber = serialNumber,
            imei1 = imei1,
            imei2 = imei2,
            androidId = androidId,
            soc = soc,
            gpu = preset.gpuRenderer,
            ramGb = preset.ramGb,
            cpuCores = preset.cpuCores,
            screenWidth = preset.screenWidth,
            screenHeight = preset.screenHeight,
            densityDpi = densityDpi,
            phoneNumber = phoneNumber,
            carrierName = carrier.carrierName,
            mccMnc = carrier.mccMnc,
            isoCountry = countryCode.lowercase(),
            iccid = iccid,
            imsi = imsi,
            networkType = if (preset.isDesktop) "Ethernet / Wi-Fi" else "Wi-Fi + 5G NR",
            effectiveType = "4g",
            downlinkMbps = Math.round(downlinkMbps * 10.0) / 10.0,
            rttMs = rttMs,
            wifiSsid = wifiSsid,
            localIp = localIp,
            publicIp = publicIp,
            macAddress = macAddress,
            dnsServers = dnsServers,
            androidVersion = preset.androidVersion,
            sdkInt = sdkInt,
            osSkin = osSkin,
            buildId = buildId,
            buildFingerprint = buildFingerprint,
            securityPatch = securityPatch,
            basebandVersion = basebandVersion,
            kernelVersion = kernelVersion,
            bootloaderVersion = bootloaderVersion,
            webViewEngine = webViewEngine
        )
    }

    fun buildShieldSpoofScript(
        preset: UserAgentPreset,
        blockWebRtcLeak: Boolean,
        dnsShieldEnabled: Boolean,
        fingerprintShieldEnabled: Boolean,
        containerSalt: String,
        geoProfile: GeoLocaleProfile? = null,
        forceEnglishLanguage: Boolean = false,
        vpnIp: String? = null,
        runtimeDefaultUa: String? = null
    ): String {
        val chromeVer = resolveRuntimeChromeVersion(runtimeDefaultUa, preset)
        val effectiveUa = resolveEffectiveUserAgentString(preset, runtimeDefaultUa)
        val safeUa = effectiveUa.replace("'", "\\'")
        val safeModel = preset.modelCode.replace("'", "\\'")
        val safeAndroid = (if (preset.isDesktop) "6.8.0" else "${preset.androidVersion}.0.0").replace("'", "\\'")
        val (webglVendorRaw, webglRendererRaw) = resolveWebGlVendorAndRenderer(preset)
        val safeWebglVendor = webglVendorRaw.replace("'", "\\'")
        val safeWebglRenderer = webglRendererRaw.replace("'", "\\'")
        val safePlatform = if (preset.isDesktop) "Linux x86_64" else "Linux armv8l"
        val isMobile = !preset.isDesktop
        val effectiveDeviceMem = resolveEffectiveDeviceMemoryGb(preset)
        val effectiveDpr = resolveDevicePixelRatio(preset)
        val maxTouchPts = if (isMobile) 5 else 0
        val platformName = if (preset.isDesktop) "Linux" else "Android"
        val archName = if (preset.isDesktop) "x86" else "arm"
        val formFactor = if (preset.isDesktop) "Desktop" else "Mobile"
        val canvasSeedX = ((containerSalt.hashCode() ushr 4) and 0x07)
        val canvasSeedY = ((containerSalt.hashCode() ushr 8) and 0x07)
        val canvasDelta = if ((containerSalt.hashCode() and 0x01) == 0) 1 else -1
        val identity = buildDeviceIdentity(
            preset = preset,
            containerSalt = containerSalt,
            geoProfile = geoProfile,
            dnsShieldEnabled = dnsShieldEnabled,
            vpnIp = vpnIp,
            runtimeDefaultUa = runtimeDefaultUa
        )

        val safeSalt = containerSalt.replace("'", "\\'")
        val batteryHash = deterministicBytes("$containerSalt|battery")
        val batteryLevel = Math.round((0.44 + ((batteryHash[0].toInt() and 0x2F) / 100.0)) * 100.0) / 100.0
        val batteryCharging = (batteryHash[1].toInt() and 0x03) == 0
        val audioSaltEps = (((containerSalt.hashCode() and 0x0F) + 1) * 1.3e-7)
        fun esc(v: String) = v.replace("'", "\\'")

        return buildString {
            appendLine("(function(){")
            appendLine("try {")
            appendLine("if (window.__pvShieldApplied === '$safeSalt') return;")
            appendLine("window.__pvShieldApplied = '$safeSalt';")

            // 0. Native Function.prototype.toString cloak + Prototype-level property installer
            appendLine("var __pvNativeMap = typeof WeakMap !== 'undefined' ? new WeakMap() : null;")
            appendLine("var __pvOrigToString = Function.prototype.toString;")
            appendLine("var __pvMarkNative = function(fn, fnName){")
            appendLine("  if (typeof fn === 'function' && __pvNativeMap) {")
            appendLine("    __pvNativeMap.set(fn, 'function ' + (fnName || '') + '() { [native code] }');")
            appendLine("  }")
            appendLine("  return fn;")
            appendLine("};")
            appendLine("if (__pvNativeMap && !Function.prototype.__pvToStringPatched) {")
            appendLine("  var __pvToStr = function(){")
            appendLine("    if (__pvNativeMap.has(this)) return __pvNativeMap.get(this);")
            appendLine("    return __pvOrigToString.apply(this, arguments);")
            appendLine("  };")
            appendLine("  __pvNativeMap.set(__pvToStr, 'function toString() { [native code] }');")
            appendLine("  try { Object.defineProperty(Function.prototype, 'toString', { value: __pvToStr, writable: true, configurable: true }); } catch(_ts) {}")
            appendLine("  try { Object.defineProperty(Function.prototype, '__pvToStringPatched', { value: true, configurable: true }); } catch(_tsp) {}")
            appendLine("}")
            appendLine("var __navProto = typeof Navigator !== 'undefined' ? Navigator.prototype : null;")
            appendLine("var __scrProto = typeof Screen !== 'undefined' ? Screen.prototype : null;")
            appendLine("var __pvDefProtoGetter = function(proto, prop, getterFn, fallbackObj){")
            appendLine("  __pvMarkNative(getterFn, 'get ' + prop);")
            appendLine("  if (proto) {")
            appendLine("    try { Object.defineProperty(proto, prop, { get: getterFn, enumerable: true, configurable: true }); return; } catch(_pe) {}")
            appendLine("  }")
            appendLine("  if (fallbackObj) {")
            appendLine("    try { Object.defineProperty(fallbackObj, prop, { get: getterFn, configurable: true }); } catch(_fe) {}")
            appendLine("  }")
            appendLine("};")

            // 1. User-Agent, Chrome object, WebDriver mask & Client Hints (Navigator.prototype + userAgentData)
            appendLine("__pvDefProtoGetter(__navProto, 'userAgent', function(){ return '$safeUa'; }, navigator);")
            appendLine("__pvDefProtoGetter(__navProto, 'platform', function(){ return '$safePlatform'; }, navigator);")
            appendLine("__pvDefProtoGetter(__navProto, 'hardwareConcurrency', function(){ return ${preset.cpuCores}; }, navigator);")
            appendLine("__pvDefProtoGetter(__navProto, 'deviceMemory', function(){ return $effectiveDeviceMem; }, navigator);")
            appendLine("__pvDefProtoGetter(__navProto, 'webdriver', function(){ return false; }, navigator);")
            appendLine("__pvDefProtoGetter(__navProto, 'vendor', function(){ return 'Google Inc.'; }, navigator);")
            appendLine("__pvDefProtoGetter(__navProto, 'productSub', function(){ return '20030107'; }, navigator);")
            appendLine("__pvDefProtoGetter(__navProto, 'maxTouchPoints', function(){ return $maxTouchPts; }, navigator);")
            appendLine("try {")
            appendLine("  if (!window.chrome) {")
            if (preset.isDesktop) {
                appendLine("    Object.defineProperty(window, 'chrome', { value: { app: { isInstalled: false }, runtime: {}, csi: __pvMarkNative(function(){ return {}; }, 'csi'), loadTimes: __pvMarkNative(function(){ return {}; }, 'loadTimes') }, configurable: true });")
            } else {
                appendLine("    Object.defineProperty(window, 'chrome', { value: { csi: __pvMarkNative(function(){ return {}; }, 'csi'), loadTimes: __pvMarkNative(function(){ return {}; }, 'loadTimes') }, configurable: true });")
            }
            appendLine("  }")
            appendLine("} catch(e) {}")
            appendLine("var brands = [{brand:'Chromium',version:'${chromeVer.major}'},{brand:'Google Chrome',version:'${chromeVer.major}'},{brand:'Not(A:Brand',version:'99'}];")
            appendLine("var fullVersionList = [{brand:'Chromium',version:'${chromeVer.fullVersion}'},{brand:'Google Chrome',version:'${chromeVer.fullVersion}'},{brand:'Not(A:Brand',version:'99.0.0.0'}];")
            appendLine("var uaDataObj = {")
            appendLine("  brands: brands,")
            appendLine("  mobile: $isMobile,")
            appendLine("  platform: '$platformName',")
            appendLine("  toJSON: __pvMarkNative(function(){ return { brands: brands, mobile: $isMobile, platform: '$platformName' }; }, 'toJSON'),")
            appendLine("  getHighEntropyValues: __pvMarkNative(function(){ return Promise.resolve({ architecture: '$archName', bitness: '64', brands: brands, formFactors: ['$formFactor'], fullVersionList: fullVersionList, mobile: $isMobile, model: '$safeModel', platform: '$platformName', platformVersion: '$safeAndroid', uaFullVersion: '${chromeVer.fullVersion}', wow64: false }); }, 'getHighEntropyValues')")
            appendLine("};")
            appendLine("__pvDefProtoGetter(__navProto, 'userAgentData', function(){ return uaDataObj; }, navigator);")

            // 2. WebRTC IP Leak Shield (preserve RTCPeerConnection signature while stripping LAN/host IP candidates)
            if (blockWebRtcLeak) {
                appendLine("try {")
                appendLine("  var __OrigRTC = window.RTCPeerConnection || window.webkitRTCPeerConnection;")
                appendLine("  if (typeof __OrigRTC === 'function') {")
                appendLine("    var __isLeakyIce = function(candStr){ return !candStr || /(192\\.168\\.|10\\.|172\\.(1[6-9]|2[0-9]|3[01])\\.|\\.local|typ host|typ srflx)/i.test(candStr); };")
                appendLine("    var __WrappedRTC = __pvMarkNative(function(config, constraints){")
                appendLine("      var safeCfg = config && typeof config === 'object' ? Object.assign({}, config, { iceServers: [] }) : { iceServers: [] };")
                appendLine("      var pc = new __OrigRTC(safeCfg, constraints);")
                appendLine("      var origAddEv = pc.addEventListener.bind(pc);")
                appendLine("      pc.addEventListener = __pvMarkNative(function(type, fn, opts){")
                appendLine("        if (type === 'icecandidate' && typeof fn === 'function') {")
                appendLine("          return origAddEv(type, function(ev){ if (!ev || !ev.candidate || !__isLeakyIce(ev.candidate.candidate)) fn.call(this, ev); }, opts);")
                appendLine("        }")
                appendLine("        return origAddEv(type, fn, opts);")
                appendLine("      }, 'addEventListener');")
                appendLine("      try {")
                appendLine("        var origOnIce = Object.getOwnPropertyDescriptor(__OrigRTC.prototype, 'onicecandidate');")
                appendLine("        if (origOnIce && origOnIce.set) {")
                appendLine("          Object.defineProperty(pc, 'onicecandidate', { get: function(){ return origOnIce.get ? origOnIce.get.call(pc) : null; }, set: function(cb){ if (typeof cb === 'function') { origOnIce.set.call(pc, function(ev){ if (!ev || !ev.candidate || !__isLeakyIce(ev.candidate.candidate)) cb.call(this, ev); }); } else { origOnIce.set.call(pc, cb); } }, configurable: true });")
                appendLine("        }")
                appendLine("      } catch(_rtcErr) {}")
                appendLine("      return pc;")
                appendLine("    }, 'RTCPeerConnection');")
                appendLine("    __WrappedRTC.prototype = __OrigRTC.prototype;")
                appendLine("    if (window.RTCPeerConnection) window.RTCPeerConnection = __WrappedRTC;")
                appendLine("    if (window.webkitRTCPeerConnection) window.webkitRTCPeerConnection = __WrappedRTC;")
                appendLine("  }")
                appendLine("} catch(e) {}")
            }

            // 3. Coherent Screen/Viewport/Orientation/DPR, Media Queries, ANGLE WebGL, Safe Canvas & AudioBuffer Shield
            if (fingerprintShieldEnabled) {
                appendLine("try {")
                appendLine("  var __pvScrW = ${preset.screenWidth};")
                appendLine("  var __pvScrH = ${preset.screenHeight};")
                appendLine("  var __pvAvailH = ${if (preset.isDesktop) preset.screenHeight - 40 else preset.screenHeight - 24};")
                appendLine("  __pvDefProtoGetter(__scrProto, 'width', function(){ var iw = window.innerWidth || 0; return (iw > 240 && iw > __pvScrW) ? iw : __pvScrW; }, screen);")
                appendLine("  __pvDefProtoGetter(__scrProto, 'height', function(){ var ih = window.innerHeight || 0; return (ih > 320 && ih > __pvScrH) ? ih : __pvScrH; }, screen);")
                appendLine("  __pvDefProtoGetter(__scrProto, 'availWidth', function(){ return screen.width; }, screen);")
                appendLine("  __pvDefProtoGetter(__scrProto, 'availHeight', function(){ var sh = screen.height; return Math.min(sh, Math.max(__pvAvailH, window.innerHeight || __pvAvailH)); }, screen);")
                appendLine("  __pvDefProtoGetter(__scrProto, 'colorDepth', function(){ return 24; }, screen);")
                appendLine("  __pvDefProtoGetter(__scrProto, 'pixelDepth', function(){ return 24; }, screen);")
                appendLine("  var __pvOri = { type: '${if (preset.isDesktop) "landscape-primary" else "portrait-primary"}', angle: 0, onchange: null, addEventListener: function(){}, removeEventListener: function(){}, unlock: function(){}, lock: function(){ return Promise.resolve(); } };")
                appendLine("  __pvDefProtoGetter(__scrProto, 'orientation', function(){ return __pvOri; }, screen);")
                appendLine("  var __pvOuterW = function(){ return window.innerWidth || screen.width; };")
                appendLine("  var __pvOuterH = function(){ return window.innerHeight || screen.availHeight; };")
                appendLine("  __pvMarkNative(__pvOuterW, 'get outerWidth'); __pvMarkNative(__pvOuterH, 'get outerHeight');")
                appendLine("  Object.defineProperty(window, 'outerWidth', { get: __pvOuterW, configurable: true });")
                appendLine("  Object.defineProperty(window, 'outerHeight', { get: __pvOuterH, configurable: true });")
                appendLine("  var __pvNativeDpr = window.devicePixelRatio || $effectiveDpr;")
                appendLine("  var __pvResolvedDpr = ${if (isMobile) "(__pvNativeDpr >= 1.75 && __pvNativeDpr <= 4.5) ? __pvNativeDpr : $effectiveDpr" else "$effectiveDpr"};")
                appendLine("  var __pvDprFn = __pvMarkNative(function(){ return __pvResolvedDpr; }, 'get devicePixelRatio');")
                appendLine("  try { Object.defineProperty(window, 'devicePixelRatio', { get: __pvDprFn, configurable: true }); } catch(_dpre) {}")
                if (isMobile) {
                    appendLine("  if (typeof window.matchMedia === 'function') {")
                    appendLine("    var __origMM = window.matchMedia;")
                    appendLine("    var __pvMM = __pvMarkNative(function(q){")
                    appendLine("      var res = __origMM.call(window, q);")
                    appendLine("      if (typeof q === 'string' && /\\((?:any-)?(?:pointer|hover)\\s*:/i.test(q)) {")
                    appendLine("        var matched = /\\((?:any-)?pointer\\s*:\\s*coarse\\)/i.test(q) || /\\((?:any-)?hover\\s*:\\s*none\\)/i.test(q);")
                    appendLine("        try { return Object.create(res, { matches: { get: function(){ return matched; } } }); } catch(_mmErr) { return res; }")
                    appendLine("      }")
                    appendLine("      return res;")
                    appendLine("    }, 'matchMedia');")
                    appendLine("    window.matchMedia = __pvMM;")
                    appendLine("  }")
                }
                appendLine("} catch(e) {}")

                appendLine("try {")
                appendLine("  if (typeof WebGLRenderingContext !== 'undefined') {")
                appendLine("    var __origGetParam = WebGLRenderingContext.prototype.getParameter;")
                appendLine("    WebGLRenderingContext.prototype.getParameter = __pvMarkNative(function(p){")
                appendLine("      if (p === 37445) return '$safeWebglVendor';")
                appendLine("      if (p === 37446) return '$safeWebglRenderer';")
                appendLine("      return __origGetParam.apply(this, arguments);")
                appendLine("    }, 'getParameter');")
                appendLine("  }")
                appendLine("} catch(e) {}")
                appendLine("try {")
                appendLine("  if (typeof WebGL2RenderingContext !== 'undefined') {")
                appendLine("    var __origGetParam2 = WebGL2RenderingContext.prototype.getParameter;")
                appendLine("    WebGL2RenderingContext.prototype.getParameter = __pvMarkNative(function(p){")
                appendLine("      if (p === 37445) return '$safeWebglVendor';")
                appendLine("      if (p === 37446) return '$safeWebglRenderer';")
                appendLine("      return __origGetParam2.apply(this, arguments);")
                appendLine("    }, 'getParameter');")
                appendLine("  }")
                appendLine("} catch(e) {}")

                // Safe non-transparent Canvas perturbation (skips blank/rgba(0,0,0,0) sentinel pixels)
                appendLine("try {")
                appendLine("  var __pvClonePatchedCanvas = function(srcCanvas){")
                appendLine("    var __c = document.createElement('canvas'); __c.width = srcCanvas.width; __c.height = srcCanvas.height;")
                appendLine("    var __cctx = __c.getContext && __c.getContext('2d');")
                appendLine("    if (!__cctx) return null;")
                appendLine("    __cctx.drawImage(srcCanvas, 0, 0);")
                appendLine("    var sx = Math.min(__c.width - 1, Math.max(0, $canvasSeedX));")
                appendLine("    var sy = Math.min(__c.height - 1, Math.max(0, $canvasSeedY));")
                appendLine("    var rw = Math.min(__c.width, 32), rh = Math.min(__c.height, 32);")
                appendLine("    var __img = __cctx.getImageData(0, 0, rw, rh);")
                appendLine("    var d = __img.data;")
                appendLine("    var mutated = false;")
                appendLine("    var startOff = ((sy % rh) * rw + (sx % rw)) * 4;")
                appendLine("    for (var step = 0; step < rw * rh; step++) {")
                appendLine("      var idx = (startOff + step * 4) % d.length;")
                appendLine("      if (d[idx + 3] > 20 && d[idx] > 8 && d[idx] < 247) {")
                appendLine("        d[idx] = d[idx] + ($canvasDelta);")
                appendLine("        mutated = true;")
                appendLine("        break;")
                appendLine("      }")
                appendLine("    }")
                appendLine("    if (mutated) __cctx.putImageData(__img, 0, 0);")
                appendLine("    return __c;")
                appendLine("  };")
                appendLine("  var __origToDataUrl = HTMLCanvasElement.prototype.toDataURL;")
                appendLine("  HTMLCanvasElement.prototype.toDataURL = __pvMarkNative(function(){")
                appendLine("    if (this.width > 4 && this.height > 4 && this.width <= 512 && this.height <= 256) {")
                appendLine("      try { var patched = __pvClonePatchedCanvas(this); if (patched) return __origToDataUrl.apply(patched, arguments); } catch(err) {}")
                appendLine("    }")
                appendLine("    return __origToDataUrl.apply(this, arguments);")
                appendLine("  }, 'toDataURL');")
                appendLine("  if (HTMLCanvasElement.prototype.toBlob) {")
                appendLine("    var __origToBlob = HTMLCanvasElement.prototype.toBlob;")
                appendLine("    HTMLCanvasElement.prototype.toBlob = __pvMarkNative(function(){")
                appendLine("      if (this.width > 4 && this.height > 4 && this.width <= 512 && this.height <= 256) {")
                appendLine("        try { var patched = __pvClonePatchedCanvas(this); if (patched) return __origToBlob.apply(patched, arguments); } catch(err) {}")
                appendLine("      }")
                appendLine("      return __origToBlob.apply(this, arguments);")
                appendLine("    }, 'toBlob');")
                appendLine("  }")
                appendLine("} catch(e) {}")

                // Safe non-silence AudioBuffer perturbation
                appendLine("try {")
                appendLine("  if (typeof AudioBuffer !== 'undefined' && AudioBuffer.prototype.getChannelData) {")
                appendLine("    var __origAudioGet = AudioBuffer.prototype.getChannelData;")
                appendLine("    var __audioPatched = typeof WeakSet !== 'undefined' ? new WeakSet() : null;")
                appendLine("    AudioBuffer.prototype.getChannelData = __pvMarkNative(function(){")
                appendLine("      var data = __origAudioGet.apply(this, arguments);")
                appendLine("      try {")
                appendLine("        if (data && data.length > 8 && __audioPatched && !__audioPatched.has(data)) {")
                appendLine("          __audioPatched.add(data);")
                appendLine("          for (var i = 0; i < Math.min(data.length, 64); i++) {")
                appendLine("            if (Math.abs(data[i]) > 1e-5) { data[i] = data[i] + $audioSaltEps; break; }")
                appendLine("          }")
                appendLine("        }")
                appendLine("      } catch(_ae) {}")
                appendLine("      return data;")
                appendLine("    }, 'getChannelData');")
                appendLine("  }")
                appendLine("} catch(e) {}")
            }

            // 4. Privacy Telemetry Alignment (match stock Chrome Android default instead of bot-like DNT/GPC flags)
            if (dnsShieldEnabled) {
                appendLine("__pvDefProtoGetter(__navProto, 'doNotTrack', function(){ return null; }, navigator);")
            }

            // 5. Synchronized Timezone (Date.prototype + Intl.DateTimeFormat), Browser Language & Geolocation Coordinates matching VPN IP
            if (geoProfile != null) {
                val safeTz = esc(geoProfile.timezoneId)
                val effectiveLang = if (forceEnglishLanguage) "en-US" else geoProfile.primaryLanguage
                val safeLang = esc(effectiveLang)
                val safeCountry = esc(geoProfile.countryCode)
                val jsOffsetMinutes = -geoProfile.utcOffsetMinutes
                val effectiveLangList = if (forceEnglishLanguage) listOf("en-US", "en") else geoProfile.languagesList
                val langsArrayJs = effectiveLangList.joinToString(",") { "'${esc(it)}'" }

                appendLine("var __pvTz = '$safeTz';")
                appendLine("var __pvLang = '$safeLang';")
                appendLine("var __pvJsOffset = $jsOffsetMinutes;")
                appendLine("var __pvLangsFrozen = Object.freeze([$langsArrayJs]);")
                appendLine("__pvDefProtoGetter(__navProto, 'language', function(){ return __pvLang; }, navigator);")
                appendLine("__pvDefProtoGetter(__navProto, 'languages', function(){ return __pvLangsFrozen; }, navigator);")

                // Sync Intl.DateTimeFormat and Date.prototype local getters / formatters to __pvTz
                appendLine("try {")
                appendLine("  if (typeof Intl !== 'undefined' && Intl.DateTimeFormat) {")
                appendLine("    var __OrigDTF = Intl.DateTimeFormat;")
                appendLine("    var __pvCustomTzSet = typeof WeakSet !== 'undefined' ? new WeakSet() : null;")
                appendLine("    var __pvPartsDtf = new __OrigDTF('en-US', { timeZone: __pvTz, year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', second: '2-digit', hour12: false });")
                appendLine("    var __pvOffsetMinutesAt = function(ms){")
                appendLine("      try {")
                appendLine("        var parts = __pvPartsDtf.formatToParts(new Date(ms));")
                appendLine("        var map = {}; for (var i = 0; i < parts.length; i++) map[parts[i].type] = parts[i].value;")
                appendLine("        var hr = Number(map.hour); if (hr === 24) hr = 0;")
                appendLine("        var wallUtc = Date.UTC(Number(map.year), Number(map.month) - 1, Number(map.day), hr, Number(map.minute), Number(map.second));")
                appendLine("        return Math.round((wallUtc - ms) / 60000);")
                appendLine("      } catch(_tzErr) { return -__pvJsOffset; }")
                appendLine("    };")
                appendLine("    var __pvShiftedDate = function(dateObj){")
                appendLine("      var t = dateObj.getTime();")
                appendLine("      if (isNaN(t)) return null;")
                appendLine("      var offMin = __pvOffsetMinutesAt(t);")
                appendLine("      return { d: new Date(t + offMin * 60000), offMin: offMin };")
                appendLine("    };")
                appendLine("    var __origResolved = __OrigDTF.prototype.resolvedOptions;")
                appendLine("    __OrigDTF.prototype.resolvedOptions = __pvMarkNative(function(){")
                appendLine("      var r = __origResolved.apply(this, arguments);")
                appendLine("      if (!__pvCustomTzSet || !__pvCustomTzSet.has(this)) { r.timeZone = __pvTz; }")
                appendLine("      return r;")
                appendLine("    }, 'resolvedOptions');")
                appendLine("    var __WrappedDTF = __pvMarkNative(function(locales, options){")
                appendLine("      var hasExplicitTz = Boolean(options && options.timeZone);")
                appendLine("      var effLoc = locales || __pvLang;")
                appendLine("      var effOpt = Object.assign({}, options || {});")
                appendLine("      if (!effOpt.timeZone) effOpt.timeZone = __pvTz;")
                appendLine("      var inst = new __OrigDTF(effLoc, effOpt);")
                appendLine("      if (hasExplicitTz && __pvCustomTzSet) __pvCustomTzSet.add(inst);")
                appendLine("      return inst;")
                appendLine("    }, 'DateTimeFormat');")
                appendLine("    __WrappedDTF.prototype = __OrigDTF.prototype;")
                appendLine("    __WrappedDTF.supportedLocalesOf = __OrigDTF.supportedLocalesOf;")
                appendLine("    Intl.DateTimeFormat = __WrappedDTF;")

                // Patch Date.prototype methods so getTimezoneOffset, getHours, toString, toLocaleString all agree 100%
                appendLine("    var __pvPad2 = function(n){ return n < 10 ? '0' + n : '' + n; };")
                appendLine("    var __pvDays = ['Sun','Mon','Tue','Wed','Thu','Fri','Sat'];")
                appendLine("    var __pvMonths = ['Jan','Feb','Mar','Apr','May','Jun','Jul','Aug','Sep','Oct','Nov','Dec'];")
                appendLine("    var __pvFormatGmt = function(offMin){")
                appendLine("      var sign = offMin >= 0 ? '+' : '-';")
                appendLine("      var abs = Math.abs(offMin);")
                appendLine("      return 'GMT' + sign + __pvPad2(Math.floor(abs / 60)) + __pvPad2(abs % 60) + ' (' + __pvTz + ')';")
                appendLine("    };")
                appendLine("    Date.prototype.getTimezoneOffset = __pvMarkNative(function(){ var t = this.getTime(); return isNaN(t) ? NaN : -__pvOffsetMinutesAt(t); }, 'getTimezoneOffset');")
                appendLine("    Date.prototype.getFullYear = __pvMarkNative(function(){ var s = __pvShiftedDate(this); return s ? s.d.getUTCFullYear() : NaN; }, 'getFullYear');")
                appendLine("    Date.prototype.getMonth = __pvMarkNative(function(){ var s = __pvShiftedDate(this); return s ? s.d.getUTCMonth() : NaN; }, 'getMonth');")
                appendLine("    Date.prototype.getDate = __pvMarkNative(function(){ var s = __pvShiftedDate(this); return s ? s.d.getUTCDate() : NaN; }, 'getDate');")
                appendLine("    Date.prototype.getDay = __pvMarkNative(function(){ var s = __pvShiftedDate(this); return s ? s.d.getUTCDay() : NaN; }, 'getDay');")
                appendLine("    Date.prototype.getHours = __pvMarkNative(function(){ var s = __pvShiftedDate(this); return s ? s.d.getUTCHours() : NaN; }, 'getHours');")
                appendLine("    Date.prototype.getMinutes = __pvMarkNative(function(){ var s = __pvShiftedDate(this); return s ? s.d.getUTCMinutes() : NaN; }, 'getMinutes');")
                appendLine("    Date.prototype.getSeconds = __pvMarkNative(function(){ var s = __pvShiftedDate(this); return s ? s.d.getUTCSeconds() : NaN; }, 'getSeconds');")
                appendLine("    Date.prototype.toDateString = __pvMarkNative(function(){ var s = __pvShiftedDate(this); if (!s) return 'Invalid Date'; return __pvDays[s.d.getUTCDay()] + ' ' + __pvMonths[s.d.getUTCMonth()] + ' ' + __pvPad2(s.d.getUTCDate()) + ' ' + s.d.getUTCFullYear(); }, 'toDateString');")
                appendLine("    Date.prototype.toTimeString = __pvMarkNative(function(){ var s = __pvShiftedDate(this); if (!s) return 'Invalid Date'; return __pvPad2(s.d.getUTCHours()) + ':' + __pvPad2(s.d.getUTCMinutes()) + ':' + __pvPad2(s.d.getUTCSeconds()) + ' ' + __pvFormatGmt(s.offMin); }, 'toTimeString');")
                appendLine("    Date.prototype.toString = __pvMarkNative(function(){ var s = __pvShiftedDate(this); if (!s) return 'Invalid Date'; return this.toDateString() + ' ' + this.toTimeString(); }, 'toString');")
                appendLine("    var __origLocStr = Date.prototype.toLocaleString;")
                appendLine("    var __origLocDate = Date.prototype.toLocaleDateString;")
                appendLine("    var __origLocTime = Date.prototype.toLocaleTimeString;")
                appendLine("    Date.prototype.toLocaleString = __pvMarkNative(function(loc, opt){ var o = Object.assign({}, opt || {}); if (!o.timeZone) o.timeZone = __pvTz; return __origLocStr.call(this, loc || __pvLang, o); }, 'toLocaleString');")
                appendLine("    Date.prototype.toLocaleDateString = __pvMarkNative(function(loc, opt){ var o = Object.assign({}, opt || {}); if (!o.timeZone) o.timeZone = __pvTz; return __origLocDate.call(this, loc || __pvLang, o); }, 'toLocaleDateString');")
                appendLine("    Date.prototype.toLocaleTimeString = __pvMarkNative(function(loc, opt){ var o = Object.assign({}, opt || {}); if (!o.timeZone) o.timeZone = __pvTz; return __origLocTime.call(this, loc || __pvLang, o); }, 'toLocaleTimeString');")
                appendLine("  }")
                appendLine("} catch(e) {}")

                appendLine("try {")
                appendLine("  var __pvCoords = { latitude: ${geoProfile.latitude}, longitude: ${geoProfile.longitude}, accuracy: 18.5, altitude: null, altitudeAccuracy: null, heading: null, speed: null };")
                appendLine("  var __geoMock = {")
                appendLine("    getCurrentPosition: __pvMarkNative(function(ok){ if (typeof ok === 'function') { setTimeout(function(){ ok({ coords: __pvCoords, timestamp: Date.now() }); }, 15); } }, 'getCurrentPosition'),")
                appendLine("    watchPosition: __pvMarkNative(function(ok){ if (typeof ok === 'function') { setTimeout(function(){ ok({ coords: __pvCoords, timestamp: Date.now() }); }, 15); } return 1; }, 'watchPosition'),")
                appendLine("    clearWatch: __pvMarkNative(function(){}, 'clearWatch')")
                appendLine("  };")
                appendLine("  var __geoGetter = __pvMarkNative(function(){ return __geoMock; }, 'get geolocation');")
                appendLine("  if (__navProto) { try { Object.defineProperty(__navProto, 'geolocation', { get: __geoGetter, enumerable: true, configurable: true }); } catch(_gn) { Object.defineProperty(navigator, 'geolocation', { get: __geoGetter, configurable: true }); } }")
                appendLine("  else { Object.defineProperty(navigator, 'geolocation', { get: __geoGetter, configurable: true }); }")
                appendLine("} catch(e) {}")
                appendLine("try { window.__prismGeoSync = { countryCode: '$safeCountry', timeZone: __pvTz, language: __pvLang, latitude: ${geoProfile.latitude}, longitude: ${geoProfile.longitude} }; } catch(e) {}")
            } else if (forceEnglishLanguage) {
                appendLine("var __pvEnLangs = Object.freeze(['en-US', 'en']);")
                appendLine("__pvDefProtoGetter(__navProto, 'language', function(){ return 'en-US'; }, navigator);")
                appendLine("__pvDefProtoGetter(__navProto, 'languages', function(){ return __pvEnLangs; }, navigator);")
            }

            // 6. Anti-282 Full Device Identity: Hardware, Serial, IMEI, Phone/SIM, Network, Battery & Software Info
            appendLine("try {")
            appendLine("  var __hw = { manufacturer: '${esc(identity.brand)}', model: '${esc(identity.model)}', serial: '${esc(identity.serialNumber)}', imei: '${esc(identity.imei1)}', imei2: '${esc(identity.imei2)}', androidId: '${esc(identity.androidId)}', soc: '${esc(identity.soc)}', gpu: '${esc(identity.gpu)}', ramGb: ${identity.ramGb}, cpuCores: ${identity.cpuCores}, screenWidth: ${identity.screenWidth}, screenHeight: ${identity.screenHeight}, densityDpi: ${identity.densityDpi}, touchPoints: $maxTouchPts };")
            appendLine("  var __phone = { phoneNumber: '${esc(identity.phoneNumber)}', carrierName: '${esc(identity.carrierName)}', mccMnc: '${esc(identity.mccMnc)}', isoCountry: '${esc(identity.isoCountry)}', iccid: '${esc(identity.iccid)}', imsi: '${esc(identity.imsi)}', simState: 'READY', networkType: '${esc(identity.networkType)}' };")
            appendLine("  var __os = { version: '${esc(identity.androidVersion)}', sdk: ${identity.sdkInt}, osSkin: '${esc(identity.osSkin)}', buildId: '${esc(identity.buildId)}', fingerprint: '${esc(identity.buildFingerprint)}', securityPatch: '${esc(identity.securityPatch)}', baseband: '${esc(identity.basebandVersion)}', kernel: '${esc(identity.kernelVersion)}', bootloader: '${esc(identity.bootloaderVersion)}', webViewEngine: '${esc(identity.webViewEngine)}', verifiedBootState: 'green' };")
            appendLine("  var __net = { connected: true, type: 'wifi', networkType: '${esc(identity.networkType)}', effectiveType: '${esc(identity.effectiveType)}', downlink: ${identity.downlinkMbps}, rtt: ${identity.rttMs}, saveData: false, carrier: '${esc(identity.carrierName)}', mccMnc: '${esc(identity.mccMnc)}', wifiSsid: '${esc(identity.wifiSsid)}', localIp: '${esc(identity.localIp)}', publicIp: '${esc(identity.publicIp)}', macAddress: '${esc(identity.macAddress)}', dnsServers: '${esc(identity.dnsServers)}', dnsShield: $dnsShieldEnabled };")
            appendLine("  window.__prismHardware = __hw;")
            appendLine("  window.__prismPhone = __phone;")
            appendLine("  window.__prismAndroid = __os;")
            appendLine("  window.__prismNetwork = __net;")
            appendLine("  window.__prismDeviceIdentity = { hardware: __hw, phone: __phone, software: __os, network: __net };")
            appendLine("  var __connObj = { effectiveType: '${esc(identity.effectiveType)}', downlink: ${identity.downlinkMbps}, rtt: ${identity.rttMs}, type: 'wifi', saveData: false, onchange: null, addEventListener: function(){}, removeEventListener: function(){} };")
            appendLine("  __pvDefProtoGetter(__navProto, 'connection', function(){ return __connObj; }, navigator);")
            appendLine("  try {")
            appendLine("    var __batObj = { charging: $batteryCharging, chargingTime: ${if (batteryCharging) 2400 else "Infinity"}, dischargingTime: ${if (batteryCharging) "Infinity" else 18400}, level: $batteryLevel, addEventListener: function(){}, removeEventListener: function(){} };")
            appendLine("    var __getBatteryFn = __pvMarkNative(function(){ return Promise.resolve(__batObj); }, 'getBattery');")
            appendLine("    if (__navProto) { try { Object.defineProperty(__navProto, 'getBattery', { value: __getBatteryFn, configurable: true }); } catch(_bn) { Object.defineProperty(navigator, 'getBattery', { value: __getBatteryFn, configurable: true }); } }")
            appendLine("    else { Object.defineProperty(navigator, 'getBattery', { value: __getBatteryFn, configurable: true }); }")
            appendLine("  } catch(_be) {}")
            appendLine("} catch(e) {}")

            appendLine("} catch(e) {}")
            appendLine("})();")
        }
    }
}



