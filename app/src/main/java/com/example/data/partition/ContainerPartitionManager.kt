package com.example.data.partition

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.UserManager
import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebStorage
import com.example.data.local.ContainerProfileEntity
import com.example.model.HardwareTelemetry
import com.example.model.SocialBlueprintCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

private const val TAG = "ContainerPartitionMgr"

class ContainerPartitionManager(private val context: Context) {

    private val rootContainersDir: File
        get() = File(context.filesDir, "containers").apply { if (!exists()) mkdirs() }

    private val rootSpacesDir: File
        get() = File(context.filesDir, "spaces").apply { if (!exists()) mkdirs() }

    fun createSpacePartitionRoot(spaceId: String): String {
        val dir = File(rootSpacesDir, spaceId).apply { if (!exists()) mkdirs() }
        val manifest = File(dir, "space_manifest.json")
        if (!manifest.exists()) {
            val json = JSONObject().apply {
                put("spaceId", spaceId)
                put("type", "SECOND_SPACE_ISOLATED_CONTAINER")
                put("createdAt", System.currentTimeMillis())
            }
            manifest.writeText(json.toString(2))
        }
        return dir.absolutePath
    }

    suspend fun calculateSpaceBytes(spaceId: String): Long = withContext(Dispatchers.IO) {
        calculateDirBytes(File(rootSpacesDir, spaceId))
    }

    suspend fun deleteSpacePartition(spaceId: String) = withContext(Dispatchers.IO) {
        val dir = File(rootSpacesDir, spaceId)
        if (dir.exists()) {
            dir.deleteRecursively()
        }
    }

    fun createAppPartitionRoot(appId: String): String {
        val dir = File(rootContainersDir, appId)
        if (!dir.exists()) dir.mkdirs()
        return dir.absolutePath
    }

    suspend fun initializeProfilePartition(
        appId: String,
        profileId: String,
        profileName: String,
        launchUrl: String
    ): Long = withContext(Dispatchers.IO) {
        val profileDir = getProfileDir(appId, profileId)
        if (!profileDir.exists()) profileDir.mkdirs()

        val manifestFile = File(profileDir, "partition_manifest.json")
        val json = JSONObject().apply {
            put("appId", appId)
            put("profileId", profileId)
            put("profileName", profileName)
            put("launchUrl", launchUrl)
            put("isolationMode", "APP_CONTAINER_SANDBOX_V2")
            put("createdAt", System.currentTimeMillis())
            put("partitionToken", UUID.randomUUID().toString())
        }
        manifestFile.writeText(json.toString(2))

        val cookiesFile = File(profileDir, "cookies_vault.json")
        if (!cookiesFile.exists()) {
            cookiesFile.writeText("[]")
        }
        val cacheDir = File(profileDir, "cache_sandbox").apply { if (!exists()) mkdirs() }
        val cacheIndex = File(cacheDir, "render_cache_meta.json")
        if (!cacheIndex.exists()) {
            cacheIndex.writeText("{\"engine\":\"chromium_isolated\",\"cacheEntries\":0}")
        }
        calculateDirBytes(profileDir)
    }

    fun getProfileDir(appId: String, profileId: String): File {
        val appDir = File(rootContainersDir, appId).apply { if (!exists()) mkdirs() }
        return File(appDir, profileId).apply { if (!exists()) mkdirs() }
    }

    suspend fun calculateProfileBytes(appId: String, profileId: String): Long =
        withContext(Dispatchers.IO) {
            calculateDirBytes(getProfileDir(appId, profileId))
        }

    suspend fun deleteProfilePartition(appId: String, profileId: String) =
        withContext(Dispatchers.IO) {
            val dir = File(File(rootContainersDir, appId), profileId)
            if (dir.exists()) {
                dir.deleteRecursively()
            }
        }

    suspend fun deleteAppPartition(appId: String) = withContext(Dispatchers.IO) {
        val dir = File(rootContainersDir, appId)
        if (dir.exists()) {
            dir.deleteRecursively()
        }
    }

    suspend fun wipeProfileSessionVault(appId: String, profileId: String): Long =
        withContext(Dispatchers.IO) {
            val profileDir = getProfileDir(appId, profileId)
            val cookiesFile = File(profileDir, "cookies_vault.json")
            cookiesFile.writeText("[]")
            calculateDirBytes(profileDir)
        }

    suspend fun calculateProfileCacheBytes(appId: String, profileId: String): Long =
        withContext(Dispatchers.IO) {
            val profileCacheDir = File(getProfileDir(appId, profileId), "cache_sandbox")
            calculateDirBytes(profileCacheDir)
        }

    /**
     * Clears HTTP/disk render cache WITHOUT touching cookies_vault.json or CookieManager login sessions.
     */
    suspend fun clearProfileCachePreservingSessions(appId: String, profileId: String): Long {
        val cleanedLocal = withContext(Dispatchers.IO) {
            val cacheDir = File(getProfileDir(appId, profileId), "cache_sandbox")
            var freed = 0L
            if (cacheDir.exists()) {
                freed += calculateDirBytes(cacheDir)
                cacheDir.deleteRecursively()
                cacheDir.mkdirs()
                File(cacheDir, "render_cache_meta.json").writeText(
                    "{\"engine\":\"chromium_isolated\",\"cacheEntries\":0,\"cleanedAt\":${System.currentTimeMillis()}}"
                )
            }
            freed += clearDiskHttpCachesOnly()
            freed
        }
        try {
            // Ensure cookie jar stays flushed & intact after clearing HTTP cache
            CookieManager.getInstance().flush()
        } catch (_: Exception) {
        }
        return cleanedLocal
    }

    suspend fun clearAllAppCachesPreservingSessions(): Long = withContext(Dispatchers.IO) {
        var totalFreed = clearDiskHttpCachesOnly()
        rootContainersDir.listFiles()?.forEach { appDir ->
            appDir.listFiles()?.forEach { profileDir ->
                val cacheDir = File(profileDir, "cache_sandbox")
                if (cacheDir.exists()) {
                    totalFreed += calculateDirBytes(cacheDir)
                    cacheDir.deleteRecursively()
                    cacheDir.mkdirs()
                }
            }
        }
        totalFreed
    }

    private fun computeSharedWebViewCacheBytes(): Long {
        var total = 0L
        total += calculateDirBytes(context.cacheDir)
        val appWebViewDir = context.getDir("webview", Context.MODE_PRIVATE)
        listOf("Default/Cache", "Default/Code Cache", "Default/GPUCache").forEach { rel ->
            total += calculateDirBytes(File(appWebViewDir, rel))
        }
        return total
    }

    private fun clearDiskHttpCachesOnly(): Long {
        var freed = 0L
        context.cacheDir.listFiles()?.forEach { child ->
            if (child.name != "ovpn_exports") {
                freed += calculateDirBytes(child)
                child.deleteRecursively()
            }
        }
        val appWebViewDir = context.getDir("webview", Context.MODE_PRIVATE)
        listOf("Default/Cache", "Default/Code Cache", "Default/GPUCache").forEach { rel ->
            val target = File(appWebViewDir, rel)
            if (target.exists()) {
                freed += calculateDirBytes(target)
                target.deleteRecursively()
            }
        }
        return freed
    }

    /**
     * Snapshot cookies from active CookieManager into the outgoing profile's isolated partition.
     */
    suspend fun snapshotActiveCookiesToPartition(
        appId: String,
        profileId: String,
        targetUrl: String,
        extraUrls: List<String> = emptyList()
    ): Long = withContext(Dispatchers.IO) {
        snapshotCookiesSync(
            appId = appId,
            profileId = profileId,
            targetUrls = buildCookieUrlsForTarget(targetUrl, extraUrls)
        )
    }

    fun buildCookieUrlsForTarget(targetUrl: String, extraUrls: List<String> = emptyList()): List<String> {
        val urls = linkedSetOf<String>()
        if (targetUrl.isNotBlank()) urls += targetUrl
        extraUrls.filter { it.isNotBlank() }.forEach { urls += it }
        if (urls.any { it.contains("facebook.com", ignoreCase = true) }) {
            urls += "https://m.facebook.com"
            urls += "https://www.facebook.com"
            urls += "https://facebook.com"
        }
        return urls.toList().ifEmpty { listOf("https://m.facebook.com") }
    }

    /**
     * Cross-process synchronous cookie snapshot usable from both main process and :prism_clone_N.
     */
    fun snapshotCookiesSync(
        appId: String,
        profileId: String,
        targetUrls: List<String>
    ): Long {
        return try {
            val cookieManager = CookieManager.getInstance()
            cookieManager.flush()
            val cookiesArray = JSONArray()
            val seenPairs = linkedSetOf<String>()
            targetUrls.filter { it.isNotBlank() }.distinct().forEach { url ->
                val rawCookie = cookieManager.getCookie(url).orEmpty()
                if (rawCookie.isNotBlank()) {
                    rawCookie.split(";").map { it.trim() }.filter { it.isNotEmpty() }.forEach { pair ->
                        val dedupKey = "$url|$pair"
                        if (seenPairs.add(dedupKey)) {
                            cookiesArray.put(
                                JSONObject().apply {
                                    put("url", url)
                                    put("cookie", pair)
                                }
                            )
                        }
                    }
                }
            }
            val profileDir = getProfileDir(appId, profileId)
            File(profileDir, "cookies_vault.json").writeText(cookiesArray.toString())
            calculateDirBytes(profileDir)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to snapshot cookies for $profileId", e)
            calculateDirBytes(getProfileDir(appId, profileId))
        }
    }

    fun clearWebViewCookiesAndStorageSync() {
        try {
            val cookieManager = CookieManager.getInstance()
            cookieManager.setAcceptCookie(true)
            cookieManager.removeAllCookies(null)
            cookieManager.removeSessionCookies(null)
            cookieManager.flush()
            WebStorage.getInstance().deleteAllData()
        } catch (e: Exception) {
            Log.w(TAG, "Failed clearing WebView cookies/WebStorage", e)
        }
    }

    fun hydrateCookiesSync(
        appId: String,
        profileId: String,
        fallbackUrl: String,
        extraLinkedCookie: String = ""
    ) {
        try {
            val cookieManager = CookieManager.getInstance()
            cookieManager.setAcceptCookie(true)
            val cookiesFile = File(getProfileDir(appId, profileId), "cookies_vault.json")
            if (cookiesFile.exists()) {
                val rawJson = cookiesFile.readText()
                val arr = runCatching { JSONArray(rawJson) }.getOrNull()
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val url = obj.optString("url", fallbackUrl).ifBlank { fallbackUrl }
                        val cookieVal = obj.optString("cookie", "")
                        if (cookieVal.isNotBlank()) {
                            cookieManager.setCookie(url, cookieVal)
                        }
                    }
                }
            }
            if (extraLinkedCookie.isNotBlank()) {
                val hostTarget = if (fallbackUrl.contains("facebook.com", ignoreCase = true)) {
                    "https://m.facebook.com"
                } else {
                    fallbackUrl.ifBlank { "https://m.facebook.com" }
                }
                extraLinkedCookie.split(";")
                    .map { it.trim() }
                    .filter { it.contains("=") }
                    .forEach { pair ->
                        val cookieStr = if (hostTarget.contains("facebook.com", ignoreCase = true)) {
                            "$pair; path=/; domain=.facebook.com"
                        } else {
                            "$pair; path=/"
                        }
                        cookieManager.setCookie(hostTarget, cookieStr)
                    }
            }
            cookieManager.flush()
        } catch (e: Exception) {
            Log.e(TAG, "Failed syncing partition cookies for $profileId", e)
        }
    }

    /**
     * Instant, isolated partition hydration:
     * Clears global WebView cookies/WebStorage and restores ONLY the target profile's cookie jar.
     */
    suspend fun hydrateProfileCookiePartition(
        appId: String,
        profile: ContainerProfileEntity,
        targetUrl: String
    ) = withContext(Dispatchers.Main) {
        clearWebViewCookiesAndStorageSync()
        val cookiesFile = withContext(Dispatchers.IO) {
            File(getProfileDir(appId, profile.profileId), "cookies_vault.json")
        }
        if (cookiesFile.exists()) {
            withContext(Dispatchers.IO) {
                runCatching { cookiesFile.readText() }.getOrNull()
            }?.let { rawJson ->
                val arr = runCatching { JSONArray(rawJson) }.getOrNull()
                if (arr != null) {
                    val cookieManager = CookieManager.getInstance()
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val url = obj.optString("url", targetUrl).ifBlank { targetUrl }
                        val cookieVal = obj.optString("cookie", "")
                        if (cookieVal.isNotBlank()) {
                            cookieManager.setCookie(url, cookieVal)
                        }
                    }
                    cookieManager.flush()
                }
            }
        }
    }

    fun buildDomStorageClearJs(): String = """
        (function(){
            try { localStorage.clear(); } catch(_e){}
            try { sessionStorage.clear(); } catch(_e){}
            try {
                if (window.indexedDB && window.indexedDB.databases) {
                    window.indexedDB.databases().then(function(dbs){
                        dbs.forEach(function(db){ if(db && db.name) window.indexedDB.deleteDatabase(db.name); });
                    });
                }
            } catch(_e){}
            try {
                if (window.caches && window.caches.keys) {
                    window.caches.keys().then(function(keys){
                        keys.forEach(function(k){ window.caches.delete(k); });
                    });
                }
            } catch(_e){}
            return true;
        })();
    """.trimIndent()

    suspend fun readProfileCookiesRaw(appId: String, profileId: String): String =
        withContext(Dispatchers.IO) {
            try {
                val cookiesFile = File(getProfileDir(appId, profileId), "cookies_vault.json")
                if (!cookiesFile.exists()) return@withContext ""
                val arr = JSONArray(cookiesFile.readText())
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val pair = obj.optString("cookie", "").trim()
                        if (pair.isNotBlank()) add(pair)
                    }
                }.joinToString("; ")
            } catch (_: Exception) {
                ""
            }
        }

    suspend fun writeRawCookiesToPartition(
        appId: String,
        profileId: String,
        targetUrl: String,
        rawCookieString: String
    ): Long = withContext(Dispatchers.IO) {
        val profileDir = getProfileDir(appId, profileId)
        val cookiesFile = File(profileDir, "cookies_vault.json")
        val cookiesArray = JSONArray()
        val trimmed = rawCookieString.trim()
        if (trimmed.isNotBlank()) {
            trimmed.split(";")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .forEach { pair ->
                    val entry = JSONObject().apply {
                        put("url", targetUrl)
                        put("cookie", pair)
                    }
                    cookiesArray.put(entry)
                }
        }
        cookiesFile.writeText(cookiesArray.toString())
        calculateDirBytes(profileDir)
    }

    suspend fun writeOvpnExportFile(hostName: String, ovpnContent: String): File =
        withContext(Dispatchers.IO) {
            val exportDir = File(context.cacheDir, "ovpn_exports").apply { if (!exists()) mkdirs() }
            val safeName = hostName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val file = File(exportDir, "prismvault_${safeName}.ovpn")
            file.writeText(ovpnContent)
            file
        }

    suspend fun writeAccountExportFile(content: String): File =
        withContext(Dispatchers.IO) {
            val exportDir = File(context.cacheDir, "account_exports").apply { if (!exists()) mkdirs() }
            val file = File(exportDir, "prismvault_fb_accounts_${System.currentTimeMillis()}.txt")
            file.writeText(content)
            file
        }

    suspend fun collectHardwareTelemetry(): HardwareTelemetry = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val hasStrongBox = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pm.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)
        } else {
            false
        }

        val userManager = context.getSystemService(Context.USER_SERVICE) as? UserManager
        val supportsMultiUsers = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            UserManager.supportsMultipleUsers()
        } else {
            false
        }

        val launcherApps = context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? android.content.pm.LauncherApps
        val osProfilesCount = launcherApps?.profiles?.size ?: 1

        val hasManagedUsersFeature = pm.hasSystemFeature(PackageManager.FEATURE_MANAGED_USERS)
        val hasKnoxFolder = isPackageInstalled(pm, "com.samsung.knox.securefolder")

        val installedSocials = SocialBlueprintCatalog.presets
            .map { it.packageName }
            .filter { isPackageInstalled(pm, it) }
            .toSet()

        val model = Build.MODEL.orEmpty()
        val manufacturer = Build.MANUFACTURER.orEmpty()
        val isSamsung = manufacturer.equals("samsung", ignoreCase = true)
        val isS24Ultra = isSamsung && (
            model.contains("SM-S928", ignoreCase = true) ||
                model.contains("S24 Ultra", ignoreCase = true)
            )

        val totalBytes = calculateDirBytes(rootContainersDir)

        HardwareTelemetry(
            deviceModel = model.ifBlank { "Android Device" },
            manufacturer = manufacturer.ifBlank { "Unknown" },
            osVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a",
            isSamsungDevice = isSamsung,
            isS24UltraMatch = isS24Ultra,
            hasStrongBoxHardware = hasStrongBox,
            hasWorkProfileSupport = hasManagedUsersFeature || supportsMultiUsers || userManager != null,
            hasKnoxSecureFolder = hasKnoxFolder,
            osProfilesCount = osProfilesCount,
            totalPartitionBytes = totalBytes,
            installedNativePackages = installedSocials
        )
    }

    private fun isPackageInstalled(pm: PackageManager, pkg: String): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkg, 0)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun calculateDirBytes(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        return file.listFiles()?.sumOf { calculateDirBytes(it) } ?: 0L
    }
}
