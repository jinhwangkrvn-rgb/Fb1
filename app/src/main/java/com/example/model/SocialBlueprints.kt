package com.example.model

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color

object Routes {
    const val DASHBOARD = "dashboard"
    const val ACCOUNTS = "accounts"
    const val VPNGATE = "vpngate"
    const val AI_SECURITY = "ai_security"
    const val PROFILE_MANAGER = "profile_manager/{appId}"
    const val CONTAINER_SANDBOX = "container_sandbox/{appId}/{profileId}"

    fun profileManager(appId: String) = "profile_manager/$appId"
    fun containerSandbox(appId: String, profileId: String) = "container_sandbox/$appId/$profileId"
}

data class SocialBlueprint(
    val key: String,
    val name: String,
    val packageName: String,
    val launchUrl: String,
    val category: String,
    val accentHex: Long,
    val defaultTrackingRisk: String
)

data class InstalledAppInfo(
    val packageName: String,
    val appName: String,
    val versionName: String,
    val apkSizeBytes: Long,
    val targetSdkVersion: Int = 0,
    val signingDigestShort: String = "",
    val isSocialApp: Boolean,
    val categoryLabel: String,
    val fallbackWebUrl: String,
    val accentHex: Long,
    val iconBitmap: Bitmap? = null,
    val availableUserSerials: List<Long> = emptyList()
)

data class IsolatedProcessReceipt(
    val isolatedPid: Int,
    val isolatedUid: Int,
    val isOsIsolated: Boolean,
    val isolatedToken: String,
    val slotIndex: Int,
    val processLabel: String
)

object SocialBlueprintCatalog {
    val presets: List<SocialBlueprint> = listOf(
        SocialBlueprint(
            key = "facebook",
            name = "Facebook",
            packageName = "com.facebook.katana",
            launchUrl = "https://m.facebook.com",
            category = "Mạng xã hội",
            accentHex = 0xFF1877F2,
            defaultTrackingRisk = "Cao (Cross-site pixel & WebRTC)"
        ),
        SocialBlueprint(
            key = "facebook_lite",
            name = "Facebook Lite",
            packageName = "com.facebook.lite",
            launchUrl = "https://m.facebook.com",
            category = "Mạng xã hội",
            accentHex = 0xFF1877F2,
            defaultTrackingRisk = "Cao (Meta device ID)"
        ),
        SocialBlueprint(
            key = "messenger",
            name = "Messenger",
            packageName = "com.facebook.orca",
            launchUrl = "https://www.messenger.com",
            category = "Nhắn tin",
            accentHex = 0xFF0084FF,
            defaultTrackingRisk = "Cao (Meta cross-app telemetry)"
        ),
        SocialBlueprint(
            key = "tiktok",
            name = "TikTok",
            packageName = "com.zhiliaoapp.musically",
            launchUrl = "https://www.tiktok.com",
            category = "Video ngắn",
            accentHex = 0xFFFF0050,
            defaultTrackingRisk = "Rất cao (Device fingerprint & Telemetry)"
        ),
        SocialBlueprint(
            key = "tiktok_asia",
            name = "TikTok Asia",
            packageName = "com.ss.android.ugc.trill",
            launchUrl = "https://www.tiktok.com",
            category = "Video ngắn",
            accentHex = 0xFFFF0050,
            defaultTrackingRisk = "Rất cao (Device fingerprint)"
        ),
        SocialBlueprint(
            key = "instagram",
            name = "Instagram",
            packageName = "com.instagram.android",
            launchUrl = "https://www.instagram.com",
            category = "Hình ảnh & Reels",
            accentHex = 0xFFE4405F,
            defaultTrackingRisk = "Cao (Meta graph & Cookie linking)"
        ),
        SocialBlueprint(
            key = "threads",
            name = "Threads",
            packageName = "com.instagram.barcelona",
            launchUrl = "https://www.threads.net",
            category = "Cộng đồng",
            accentHex = 0xFFCBD5E1,
            defaultTrackingRisk = "Cao (Meta unified identity)"
        ),
        SocialBlueprint(
            key = "telegram",
            name = "Telegram",
            packageName = "org.telegram.messenger",
            launchUrl = "https://web.telegram.org/k/",
            category = "Nhắn tin mã hóa",
            accentHex = 0xFF26A5E4,
            defaultTrackingRisk = "Trung bình (IP session metadata)"
        ),
        SocialBlueprint(
            key = "telegram_x",
            name = "Telegram X",
            packageName = "org.thunderdog.challegram",
            launchUrl = "https://web.telegram.org/k/",
            category = "Nhắn tin mã hóa",
            accentHex = 0xFF26A5E4,
            defaultTrackingRisk = "Trung bình (IP session metadata)"
        ),
        SocialBlueprint(
            key = "zalo",
            name = "Zalo",
            packageName = "com.zing.zalo",
            launchUrl = "https://chat.zalo.me",
            category = "Liên lạc Việt Nam",
            accentHex = 0xFF0068FF,
            defaultTrackingRisk = "Trung bình (Local session token)"
        ),
        SocialBlueprint(
            key = "whatsapp",
            name = "WhatsApp",
            packageName = "com.whatsapp",
            launchUrl = "https://web.whatsapp.com",
            category = "Nhắn tin",
            accentHex = 0xFF25D366,
            defaultTrackingRisk = "Trung bình (Device metadata)"
        ),
        SocialBlueprint(
            key = "whatsapp_business",
            name = "WhatsApp Business",
            packageName = "com.whatsapp.w4b",
            launchUrl = "https://web.whatsapp.com",
            category = "Nhắn tin doanh nghiệp",
            accentHex = 0xFF25D366,
            defaultTrackingRisk = "Trung bình (Device metadata)"
        ),
        SocialBlueprint(
            key = "x",
            name = "X (Twitter)",
            packageName = "com.twitter.android",
            launchUrl = "https://x.com",
            category = "Microblog",
            accentHex = 0xFF94A3B8,
            defaultTrackingRisk = "Trung bình (Ad tracking & Referrer)"
        ),
        SocialBlueprint(
            key = "reddit",
            name = "Reddit",
            packageName = "com.reddit.frontpage",
            launchUrl = "https://www.reddit.com",
            category = "Diễn đàn",
            accentHex = 0xFFFF4500,
            defaultTrackingRisk = "Thấp - Trung bình (Session cookies)"
        ),
        SocialBlueprint(
            key = "discord",
            name = "Discord",
            packageName = "com.discord",
            launchUrl = "https://discord.com/app",
            category = "Cộng đồng & Voice",
            accentHex = 0xFF5865F2,
            defaultTrackingRisk = "Trung bình (WebRTC IP leak)"
        ),
        SocialBlueprint(
            key = "snapchat",
            name = "Snapchat",
            packageName = "com.snapchat.android",
            launchUrl = "https://web.snapchat.com",
            category = "Mạng xã hội",
            accentHex = 0xFFFFFC00,
            defaultTrackingRisk = "Cao (Device attestation)"
        ),
        SocialBlueprint(
            key = "line",
            name = "LINE",
            packageName = "jp.naver.line.android",
            launchUrl = "https://line.me",
            category = "Nhắn tin",
            accentHex = 0xFF06C755,
            defaultTrackingRisk = "Trung bình"
        ),
        SocialBlueprint(
            key = "viber",
            name = "Viber",
            packageName = "com.viber.voip",
            launchUrl = "https://www.viber.com",
            category = "Nhắn tin",
            accentHex = 0xFF7360F2,
            defaultTrackingRisk = "Trung bình"
        ),
        SocialBlueprint(
            key = "linkedin",
            name = "LinkedIn",
            packageName = "com.linkedin.android",
            launchUrl = "https://www.linkedin.com",
            category = "Mạng nghề nghiệp",
            accentHex = 0xFF0A66C2,
            defaultTrackingRisk = "Trung bình"
        ),
        SocialBlueprint(
            key = "pinterest",
            name = "Pinterest",
            packageName = "com.pinterest",
            launchUrl = "https://www.pinterest.com",
            category = "Hình ảnh",
            accentHex = 0xFFE60023,
            defaultTrackingRisk = "Trung bình"
        ),
        SocialBlueprint(
            key = "wechat",
            name = "WeChat",
            packageName = "com.tencent.mm",
            launchUrl = "https://wx.qq.com",
            category = "Nhắn tin",
            accentHex = 0xFF07C160,
            defaultTrackingRisk = "Cao"
        ),
        SocialBlueprint(
            key = "kakaotalk",
            name = "KakaoTalk",
            packageName = "com.kakao.talk",
            launchUrl = "https://www.kakaocorp.com",
            category = "Nhắn tin",
            accentHex = 0xFFFEE500,
            defaultTrackingRisk = "Trung bình"
        ),
        SocialBlueprint(
            key = "bluesky",
            name = "Bluesky",
            packageName = "xyz.blueskyweb.app",
            launchUrl = "https://bsky.app",
            category = "Microblog",
            accentHex = 0xFF0285FF,
            defaultTrackingRisk = "Thấp"
        ),
        SocialBlueprint(
            key = "youtube",
            name = "YouTube",
            packageName = "com.google.android.youtube",
            launchUrl = "https://m.youtube.com",
            category = "Video & Giải trí",
            accentHex = 0xFFFF0000,
            defaultTrackingRisk = "Cao (Google session cookies)"
        )
    )

    private val byPackage: Map<String, SocialBlueprint> = presets.associateBy { it.packageName }

    fun findByPackage(packageName: String): SocialBlueprint? = byPackage[packageName]

    fun isLikelySocialApp(packageName: String, appName: String): Boolean {
        if (byPackage.containsKey(packageName)) return true
        val haystack = "$packageName $appName".lowercase()
        val keywords = listOf(
            "facebook", "tiktok", "musically", "instagram", "telegram", "zalo",
            "whatsapp", "messenger", "twitter", "threads", "discord", "reddit",
            "snapchat", "viber", "wechat", "kakaotalk", "bluesky", "mastodon",
            "linkedin", "pinterest", "youtube", "douyin", "weibo", "social"
        )
        return keywords.any { haystack.contains(it) }
    }

    fun inferWebUrl(packageName: String, appName: String): String {
        findByPackage(packageName)?.let { return it.launchUrl }
        val clean = appName.lowercase().replace(Regex("[^a-z0-9]"), "")
        return if (clean.isNotBlank()) "https://www.$clean.com" else "https://duckduckgo.com"
    }

    fun colorForHex(hex: Long): Color = Color(hex)
}

enum class UserAgentPreset(
    val label: String,
    val brand: String,
    val modelCode: String,
    val androidVersion: String,
    val gpuRenderer: String,
    val ramGb: Int,
    val cpuCores: Int,
    val screenWidth: Int,
    val screenHeight: Int,
    val userAgentString: String,
    val isDesktop: Boolean = false
) {
    GALAXY_S26_ULTRA(
        label = "Samsung Galaxy S26 Ultra (Android 16)",
        brand = "Samsung",
        modelCode = "SM-S948B",
        androidVersion = "16",
        gpuRenderer = "Adreno (TM) 840",
        ramGb = 16,
        cpuCores = 8,
        screenWidth = 412,
        screenHeight = 915,
        userAgentString = "Mozilla/5.0 (Linux; Android 16; SM-S948B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/135.0.0.0 Mobile Safari/537.36"
    ),
    GALAXY_S25_ULTRA(
        label = "Samsung Galaxy S25 Ultra (Android 15)",
        brand = "Samsung",
        modelCode = "SM-S938B",
        androidVersion = "15",
        gpuRenderer = "Adreno (TM) 830",
        ramGb = 12,
        cpuCores = 8,
        screenWidth = 412,
        screenHeight = 915,
        userAgentString = "Mozilla/5.0 (Linux; Android 15; SM-S938B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Mobile Safari/537.36"
    ),
    S24_ULTRA_MOBILE(
        label = "Samsung Galaxy S24 Ultra (Android 15)",
        brand = "Samsung",
        modelCode = "SM-S928B",
        androidVersion = "15",
        gpuRenderer = "Adreno (TM) 750",
        ramGb = 12,
        cpuCores = 8,
        screenWidth = 412,
        screenHeight = 915,
        userAgentString = "Mozilla/5.0 (Linux; Android 15; SM-S928B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Mobile Safari/537.36"
    ),
    GALAXY_Z_FOLD6(
        label = "Samsung Galaxy Z Fold6 (Foldable)",
        brand = "Samsung",
        modelCode = "SM-F956B",
        androidVersion = "15",
        gpuRenderer = "Adreno (TM) 750",
        ramGb = 12,
        cpuCores = 8,
        screenWidth = 690,
        screenHeight = 829,
        userAgentString = "Mozilla/5.0 (Linux; Android 15; SM-F956B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Mobile Safari/537.36"
    ),
    PIXEL_10_PRO_XL(
        label = "Google Pixel 10 Pro XL (Android 16)",
        brand = "Google",
        modelCode = "Pixel 10 Pro XL",
        androidVersion = "16",
        gpuRenderer = "PowerVR DXT-48-1536",
        ramGb = 16,
        cpuCores = 8,
        screenWidth = 412,
        screenHeight = 915,
        userAgentString = "Mozilla/5.0 (Linux; Android 16; Pixel 10 Pro XL) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/135.0.0.0 Mobile Safari/537.36"
    ),
    PIXEL_9_PRO_XL(
        label = "Google Pixel 9 Pro XL (Android 15)",
        brand = "Google",
        modelCode = "Pixel 9 Pro XL",
        androidVersion = "15",
        gpuRenderer = "Mali-G715 MC7",
        ramGb = 16,
        cpuCores = 8,
        screenWidth = 412,
        screenHeight = 915,
        userAgentString = "Mozilla/5.0 (Linux; Android 15; Pixel 9 Pro XL) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Mobile Safari/537.36"
    ),
    XIAOMI_15_ULTRA(
        label = "Xiaomi 15 Ultra (HyperOS 2)",
        brand = "Xiaomi",
        modelCode = "25010PN30G",
        androidVersion = "15",
        gpuRenderer = "Adreno (TM) 830",
        ramGb = 16,
        cpuCores = 8,
        screenWidth = 412,
        screenHeight = 915,
        userAgentString = "Mozilla/5.0 (Linux; Android 15; 25010PN30G) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Mobile Safari/537.36"
    ),
    OPPO_FIND_X8_PRO(
        label = "OPPO Find X8 Pro (ColorOS 15)",
        brand = "OPPO",
        modelCode = "CPH2659",
        androidVersion = "15",
        gpuRenderer = "Mali-G925 Immortalis MP12",
        ramGb = 16,
        cpuCores = 8,
        screenWidth = 412,
        screenHeight = 915,
        userAgentString = "Mozilla/5.0 (Linux; Android 15; CPH2659) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Mobile Safari/537.36"
    ),
    VIVO_X200_PRO(
        label = "vivo X200 Pro (Android 15)",
        brand = "vivo",
        modelCode = "V2405A",
        androidVersion = "15",
        gpuRenderer = "Mali-G925 Immortalis MP12",
        ramGb = 16,
        cpuCores = 8,
        screenWidth = 412,
        screenHeight = 915,
        userAgentString = "Mozilla/5.0 (Linux; Android 15; V2405A) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Mobile Safari/537.36"
    ),
    ONEPLUS_13(
        label = "OnePlus 13 (OxygenOS 15)",
        brand = "OnePlus",
        modelCode = "CPH2653",
        androidVersion = "15",
        gpuRenderer = "Adreno (TM) 830",
        ramGb = 16,
        cpuCores = 8,
        screenWidth = 412,
        screenHeight = 915,
        userAgentString = "Mozilla/5.0 (Linux; Android 15; CPH2653) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Mobile Safari/537.36"
    ),
    ROG_PHONE_9_PRO(
        label = "ASUS ROG Phone 9 Pro (165Hz)",
        brand = "ASUS",
        modelCode = "ASUS_AI2501",
        androidVersion = "15",
        gpuRenderer = "Adreno (TM) 830",
        ramGb = 16,
        cpuCores = 8,
        screenWidth = 412,
        screenHeight = 915,
        userAgentString = "Mozilla/5.0 (Linux; Android 15; ASUS_AI2501) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Mobile Safari/537.36"
    ),
    SONY_XPERIA_1_VI(
        label = "Sony Xperia 1 VI (Android 15)",
        brand = "Sony",
        modelCode = "XQ-EC72",
        androidVersion = "15",
        gpuRenderer = "Adreno (TM) 750",
        ramGb = 12,
        cpuCores = 8,
        screenWidth = 390,
        screenHeight = 844,
        userAgentString = "Mozilla/5.0 (Linux; Android 15; XQ-EC72) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Mobile Safari/537.36"
    ),
    STEALTH_ANDROID_PIXEL(
        label = "Android Ẩn danh Chuẩn (Reduced UA)",
        brand = "Android",
        modelCode = "K",
        androidVersion = "15",
        gpuRenderer = "ANGLE (Generic Android GPU)",
        ramGb = 8,
        cpuCores = 8,
        screenWidth = 412,
        screenHeight = 915,
        userAgentString = "Mozilla/5.0 (Linux; Android 15; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Mobile Safari/537.36"
    ),
    DESKTOP_LINUX_ISOLATED(
        label = "PC Desktop Linux Sandbox (QR Login)",
        brand = "Desktop",
        modelCode = "Linux x86_64",
        androidVersion = "Linux",
        gpuRenderer = "ANGLE (Mesa Intel/AMD)",
        ramGb = 16,
        cpuCores = 12,
        screenWidth = 1920,
        screenHeight = 1080,
        userAgentString = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36",
        isDesktop = true
    );

    companion object {
        val latestAndroidFlagships: List<UserAgentPreset>
            get() = entries.filter { !it.isDesktop && it != STEALTH_ANDROID_PIXEL }

        fun fromNameOrDefault(name: String?): UserAgentPreset {
            return entries.firstOrNull { it.name == name } ?: GALAXY_S25_ULTRA
        }

        fun smartNextAndroidFlagship(currentName: String?, seedKey: String = ""): UserAgentPreset {
            val pool = latestAndroidFlagships
            val currentIdx = pool.indexOfFirst { it.name == currentName }
            if (currentIdx >= 0) {
                return pool[(currentIdx + 1) % pool.size]
            }
            val seedIdx = (seedKey.hashCode() and Int.MAX_VALUE) % pool.size
            return pool[seedIdx]
        }

        fun pickForSpaceSlot(spaceIndex: Int): UserAgentPreset {
            val pool = latestAndroidFlagships
            return pool[(spaceIndex and Int.MAX_VALUE) % pool.size]
        }
    }
}

data class HardwareTelemetry(
    val deviceModel: String,
    val manufacturer: String,
    val osVersion: String,
    val abi: String,
    val isSamsungDevice: Boolean,
    val isS24UltraMatch: Boolean,
    val hasStrongBoxHardware: Boolean,
    val hasWorkProfileSupport: Boolean,
    val hasKnoxSecureFolder: Boolean,
    val osProfilesCount: Int,
    val totalPartitionBytes: Long,
    val installedNativePackages: Set<String>
)

object ProfileCategoryPresets {
    val labels: List<String> = listOf(
        "Cá nhân",
        "Công việc",
        "Bán hàng",
        "VIP",
        "Game",
        "Ẩn danh"
    )
}

