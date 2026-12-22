package com.example.isolation

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Hearing
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import com.example.configureAppCheck
import com.example.data.accounts.FacebookAccountCodec
import com.example.data.ai.AutoFillCapability
import com.example.data.ai.AutoFillPolicyHelper
import com.example.model.UserAgentPreset
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.EmeraldShield
import com.example.ui.theme.PrismVaultTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume

private const val SANDBOX_DARK_BG_INT = 0xFF090D16.toInt()
private val SandboxDarkBgColor = Color(0xFF090D16)
private val AiBannerBg = Color(0xFF0D291A)
private val AiBannerBorder = Color(0xFF1F6A42)
private val AiChipBg = Color(0xFF123724)
private val AiActionTonalBg = Color(0xFF19442D)
private val AiStopRed = Color(0xFF991B1B)
private val BottomBarBg = Color(0xFF151B26)
private val SaveExitBg = Color(0xFF3E3016)
private val SaveExitAmber = Color(0xFFF5C451)

private class IsolatedWebViewHolder {
    var instance: WebView? = null
    var lastAppliedConfig: String? = null
    var retriedNetworkChange: Boolean = false
    var documentStartScriptHandler: androidx.webkit.ScriptHandler? = null
}

open class BaseIsolatedContainerActivity : ComponentActivity() {

    private var activeSlotIndex: Int = 0
    private var activeSpaceId: String = ""
    private var activeAppId: String = ""
    private var activeProfileId: String = ""
    private var activeLaunchUrl: String = ""
    private var activeAutoWipe: Boolean = false
    private var customAgentConfigState by mutableStateOf(CustomAiAgentConfig())
    private var customAgentPoolState by mutableStateOf<List<CustomAiAgentConfig>>(emptyList())
    private var autoStartAiState by mutableStateOf(false)
    private var autoStartAiNonceState by mutableIntStateOf(0)

    private fun parseCustomAiAgentConfig(srcIntent: Intent): CustomAiAgentConfig {
        return CustomAiAgentConfig(
            agentId = srcIntent.getStringExtra(EXTRA_AI_AGENT_ID).orEmpty(),
            agentName = srcIntent.getStringExtra(EXTRA_AI_AGENT_NAME).orEmpty(),
            provider = srcIntent.getStringExtra(EXTRA_AI_AGENT_PROVIDER).orEmpty(),
            endpointUrl = srcIntent.getStringExtra(EXTRA_AI_AGENT_ENDPOINT).orEmpty(),
            apiKey = srcIntent.getStringExtra(EXTRA_AI_AGENT_API_KEY).orEmpty(),
            modelName = srcIntent.getStringExtra(EXTRA_AI_AGENT_MODEL).orEmpty(),
            systemPrompt = srcIntent.getStringExtra(EXTRA_AI_AGENT_PROMPT).orEmpty(),
            canAutoFillPersona = srcIntent.getBooleanExtra(EXTRA_AI_PERM_PERSONA, true),
            canAutoFillOtp = srcIntent.getBooleanExtra(EXTRA_AI_PERM_OTP, true),
            canSolveCaptcha = srcIntent.getBooleanExtra(EXTRA_AI_PERM_CAPTCHA, true),
            canHandleCheckpoint282 = srcIntent.getBooleanExtra(EXTRA_AI_PERM_282, true),
            canAutoTapAndDrag = srcIntent.getBooleanExtra(EXTRA_AI_PERM_TAP_DRAG, true),
            autoStepDelayMs = srcIntent.getLongExtra(EXTRA_AI_STEP_DELAY_MS, 1800L).coerceIn(600L, 5000L),
            autoSubmitForms = srcIntent.getBooleanExtra(EXTRA_AI_AUTO_SUBMIT, true),
            customBirthdayDdMmYyyy = srcIntent.getStringExtra(EXTRA_AI_CUSTOM_BIRTHDAY).orEmpty(),
            maxVisionRetries = srcIntent.getIntExtra(EXTRA_AI_MAX_VISION_RETRIES, 6).coerceIn(1, 12),
            isActive = true,
            isAutoFillAssigned = true
        )
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        customAgentConfigState = parseCustomAiAgentConfig(intent)
        customAgentPoolState = CustomAiAgentConfig.fromPoolJson(intent.getStringExtra(EXTRA_AI_AGENT_POOL_JSON))
        val autoStart = intent.getBooleanExtra(EXTRA_AUTO_START_AI, false)
        autoStartAiState = autoStart
        if (autoStart) {
            autoStartAiNonceState++
        }
    }

    private fun prepareSlotIsolationBoundary(
        slotIndex: Int,
        spaceId: String,
        appId: String,
        profileId: String,
        launchUrl: String,
        autoWipeOnExit: Boolean,
        linkedCookie: String,
        linkedEmail: String
    ): Boolean {
        val partitionManager = com.example.data.partition.ContainerPartitionManager(this)
        val prefs = getSharedPreferences("prism_slot_boundary_$slotIndex", MODE_PRIVATE)
        val currentKey = "$spaceId|$appId|$profileId"
        val prevKey = prefs.getString("last_container_key", null)
        val prevLaunchUrl = prefs.getString("last_launch_url", null).orEmpty()
        val prevAutoWipe = prefs.getBoolean("last_auto_wipe", false)
        val containerChanged = prevKey != null && prevKey != currentKey

        if (containerChanged) {
            val prevParts = prevKey!!.split('|')
            val prevAppId = prevParts.getOrNull(1).orEmpty()
            val prevProfileId = prevParts.getOrNull(2).orEmpty()
            if (!prevAutoWipe && prevAppId.isNotBlank() && prevProfileId.isNotBlank()) {
                partitionManager.snapshotCookiesSync(
                    appId = prevAppId,
                    profileId = prevProfileId,
                    targetUrls = partitionManager.buildCookieUrlsForTarget(
                        prevLaunchUrl.ifBlank { launchUrl }
                    )
                )
            }
            partitionManager.clearWebViewCookiesAndStorageSync()
            IsolatedTempMailClient.clearVookMailCookies()
        } else if (prevKey == null) {
            partitionManager.clearWebViewCookiesAndStorageSync()
            if (linkedEmail.isBlank()) {
                IsolatedTempMailClient.clearVookMailCookies()
            }
        }

        if (containerChanged || prevKey == null) {
            if (appId.isNotBlank() && profileId.isNotBlank()) {
                partitionManager.hydrateCookiesSync(
                    appId = appId,
                    profileId = profileId,
                    fallbackUrl = launchUrl,
                    extraLinkedCookie = linkedCookie
                )
            }
        } else if (linkedCookie.isNotBlank()) {
            partitionManager.hydrateCookiesSync(
                appId = appId,
                profileId = profileId,
                fallbackUrl = launchUrl,
                extraLinkedCookie = linkedCookie
            )
        }

        prefs.edit()
            .putString("last_container_key", currentKey)
            .putString("last_launch_url", launchUrl)
            .putBoolean("last_auto_wipe", autoWipeOnExit)
            .commit()

        return containerChanged || prevKey == null
    }

    override fun onPause() {
        super.onPause()
        if (!activeAutoWipe && activeAppId.isNotBlank() && activeProfileId.isNotBlank()) {
            val pm = com.example.data.partition.ContainerPartitionManager(this)
            pm.snapshotCookiesSync(
                appId = activeAppId,
                profileId = activeProfileId,
                targetUrls = pm.buildCookieUrlsForTarget(activeLaunchUrl)
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        configureAppCheck(this, intent)

        val slotIndex = intent.getIntExtra(EXTRA_SLOT_INDEX, 0).coerceIn(0, 3)
        ensureSlotDataDirectorySuffix(slotIndex)

        enableEdgeToEdge()

        val appId = intent.getStringExtra(EXTRA_APP_ID).orEmpty()
        val spaceId = intent.getStringExtra(EXTRA_SPACE_ID).orEmpty()
        val appName = intent.getStringExtra(EXTRA_APP_NAME) ?: "Cloned Container"
        val packageNameExtra = intent.getStringExtra(EXTRA_PACKAGE_NAME) ?: "com.prismvault.clone"
        val launchUrl = ShieldInjectionEngine.sanitizeLaunchUrl(intent.getStringExtra(EXTRA_LAUNCH_URL))
        val profileId = intent.getStringExtra(EXTRA_PROFILE_ID).orEmpty()
        val profileName = intent.getStringExtra(EXTRA_PROFILE_NAME) ?: "Hồ sơ Chính"
        val uaPresetName = intent.getStringExtra(EXTRA_UA_PRESET) ?: UserAgentPreset.S24_ULTRA_MOBILE.name
        val blockThirdParty = intent.getBooleanExtra(EXTRA_BLOCK_3P_COOKIES, true)
        val blockWebRtc = intent.getBooleanExtra(EXTRA_BLOCK_WEBRTC, true)
        val dnsShield = intent.getBooleanExtra(EXTRA_DNS_SHIELD, true)
        val fingerprintShield = intent.getBooleanExtra(EXTRA_FINGERPRINT_SHIELD, true)
        val geoSyncEnabled = intent.getBooleanExtra(EXTRA_GEO_SYNC_ENABLED, true)
        val geoCountryCode = intent.getStringExtra(EXTRA_GEO_COUNTRY_CODE) ?: "AUTO"
        val autoWipeOnExit = intent.getBooleanExtra(EXTRA_AUTO_WIPE, false)
        val isolatedToken = intent.getStringExtra(EXTRA_ISOLATED_TOKEN).orEmpty()
        val vpnCountry = intent.getStringExtra(EXTRA_VPN_COUNTRY)
        val vpnCountryShort = intent.getStringExtra(EXTRA_VPN_COUNTRY_SHORT)
        val vpnIp = intent.getStringExtra(EXTRA_VPN_IP)

        val linkedDisplayName = intent.getStringExtra(EXTRA_LINKED_DISPLAY_NAME).orEmpty()
        val linkedEmail = intent.getStringExtra(EXTRA_LINKED_EMAIL).orEmpty()
        val linkedPassword = intent.getStringExtra(EXTRA_LINKED_PASSWORD).orEmpty()
        val linkedUid = intent.getStringExtra(EXTRA_LINKED_UID).orEmpty()
        val linked2fa = intent.getStringExtra(EXTRA_LINKED_2FA).orEmpty()
        val linkedCookie = intent.getStringExtra(EXTRA_LINKED_COOKIE).orEmpty()

        activeSlotIndex = slotIndex
        activeSpaceId = spaceId
        activeAppId = appId
        activeProfileId = profileId
        activeLaunchUrl = launchUrl
        activeAutoWipe = autoWipeOnExit

        val containerSwitchedInSlot = prepareSlotIsolationBoundary(
            slotIndex = slotIndex,
            spaceId = spaceId,
            appId = appId,
            profileId = profileId,
            launchUrl = launchUrl,
            autoWipeOnExit = autoWipeOnExit,
            linkedCookie = linkedCookie,
            linkedEmail = linkedEmail
        )

        customAgentConfigState = parseCustomAiAgentConfig(intent)
        customAgentPoolState = CustomAiAgentConfig.fromPoolJson(intent.getStringExtra(EXTRA_AI_AGENT_POOL_JSON))
        autoStartAiState = intent.getBooleanExtra(EXTRA_AUTO_START_AI, false)
        autoStartAiNonceState = if (autoStartAiState) 1 else 0

        if (geoSyncEnabled) {
            val resolvedGeo = GeoLocaleSyncEngine.resolveGeoProfile(
                configuredCountryCode = geoCountryCode,
                vpnCountryShort = vpnCountryShort,
                vpnCountryLong = vpnCountry,
                containerSalt = "${spaceId}_${appId}_${profileId}_${packageNameExtra}"
            )
            try {
                java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone(resolvedGeo.timezoneId))
            } catch (_: Exception) {
            }
        }

        val osProcessPid = Process.myPid()

        setContent {
            PrismVaultTheme {
                IsolatedProcessSandboxContent(
                    appId = appId,
                    spaceId = spaceId,
                    appName = appName,
                    packageName = packageNameExtra,
                    launchUrl = launchUrl,
                    profileId = profileId,
                    profileName = profileName,
                    uaPresetName = uaPresetName,
                    blockThirdPartyCookies = blockThirdParty,
                    blockWebRtcLeak = blockWebRtc,
                    dnsShieldEnabled = dnsShield,
                    fingerprintShieldEnabled = fingerprintShield,
                    geoLocaleSyncEnabled = geoSyncEnabled,
                    geoCountryCode = geoCountryCode,
                    autoWipeOnExit = autoWipeOnExit,
                    slotIndex = slotIndex,
                    osProcessPid = osProcessPid,
                    isolatedToken = isolatedToken,
                    vpnCountry = vpnCountry,
                    vpnCountryShort = vpnCountryShort,
                    vpnIp = vpnIp,
                    linkedDisplayName = linkedDisplayName,
                    linkedEmail = linkedEmail,
                    linkedPassword = linkedPassword,
                    linkedUid = linkedUid,
                    linked2fa = linked2fa,
                    linkedCookie = linkedCookie,
                    customAgentConfig = customAgentConfigState,
                    customAgentPool = customAgentPoolState,
                    autoStartAi = autoStartAiState,
                    autoStartAiNonce = autoStartAiNonceState,
                    containerSwitchedInSlot = containerSwitchedInSlot,
                    onSyncAndExit = { persona, capturedCookies ->
                        if (appId.isNotBlank() && profileId.isNotBlank()) {
                            val syncIntent = Intent(IsolatedSessionSyncReceiver.ACTION_SYNC_ISOLATED_ACCOUNT).apply {
                                setPackage(this@BaseIsolatedContainerActivity.packageName)
                                putExtra(EXTRA_APP_ID, appId)
                                putExtra(EXTRA_SPACE_ID, spaceId)
                                putExtra(EXTRA_PROFILE_ID, profileId)
                                putExtra(EXTRA_LINKED_DISPLAY_NAME, persona.fullName)
                                putExtra(EXTRA_LINKED_EMAIL, persona.email)
                                putExtra(EXTRA_LINKED_PASSWORD, persona.password)
                                putExtra(EXTRA_LINKED_UID, persona.uid)
                                putExtra(EXTRA_LINKED_2FA, persona.twoFactorSecret)
                                putExtra(EXTRA_LINKED_COOKIE, capturedCookies)
                            }
                            sendBroadcast(syncIntent)
                        }
                        finish()
                    },
                    onExitProcess = { finish() }
                )
            }
        }
    }

    companion object {
        const val EXTRA_APP_ID = "extra_app_id"
        const val EXTRA_SPACE_ID = "extra_space_id"
        const val EXTRA_APP_NAME = "extra_app_name"
        const val EXTRA_PACKAGE_NAME = "extra_package_name"
        const val EXTRA_LAUNCH_URL = "extra_launch_url"
        const val EXTRA_PROFILE_ID = "extra_profile_id"
        const val EXTRA_PROFILE_NAME = "extra_profile_name"
        const val EXTRA_UA_PRESET = "extra_ua_preset"
        const val EXTRA_BLOCK_3P_COOKIES = "extra_block_3p_cookies"
        const val EXTRA_BLOCK_WEBRTC = "extra_block_webrtc"
        const val EXTRA_DNS_SHIELD = "extra_dns_shield"
        const val EXTRA_FINGERPRINT_SHIELD = "extra_fingerprint_shield"
        const val EXTRA_GEO_SYNC_ENABLED = "extra_geo_sync_enabled"
        const val EXTRA_GEO_COUNTRY_CODE = "extra_geo_country_code"
        const val EXTRA_AUTO_WIPE = "extra_auto_wipe"
        const val EXTRA_SLOT_INDEX = "extra_slot_index"
        const val EXTRA_ISOLATED_TOKEN = "extra_isolated_token"
        const val EXTRA_VPN_COUNTRY = "extra_vpn_country"
        const val EXTRA_VPN_COUNTRY_SHORT = "extra_vpn_country_short"
        const val EXTRA_VPN_IP = "extra_vpn_ip"

        const val EXTRA_LINKED_DISPLAY_NAME = "extra_linked_display_name"
        const val EXTRA_LINKED_EMAIL = "extra_linked_email"
        const val EXTRA_LINKED_PASSWORD = "extra_linked_password"
        const val EXTRA_LINKED_UID = "extra_linked_uid"
        const val EXTRA_LINKED_2FA = "extra_linked_2fa"
        const val EXTRA_LINKED_COOKIE = "extra_linked_cookie"

        const val EXTRA_AI_AGENT_ID = "extra_ai_agent_id"
        const val EXTRA_AI_AGENT_NAME = "extra_ai_agent_name"
        const val EXTRA_AI_AGENT_PROVIDER = "extra_ai_agent_provider"
        const val EXTRA_AI_AGENT_ENDPOINT = "extra_ai_agent_endpoint"
        const val EXTRA_AI_AGENT_API_KEY = "extra_ai_agent_api_key"
        const val EXTRA_AI_AGENT_MODEL = "extra_ai_agent_model"
        const val EXTRA_AI_AGENT_PROMPT = "extra_ai_agent_prompt"
        const val EXTRA_AI_PERM_PERSONA = "extra_ai_perm_persona"
        const val EXTRA_AI_PERM_OTP = "extra_ai_perm_otp"
        const val EXTRA_AI_PERM_CAPTCHA = "extra_ai_perm_captcha"
        const val EXTRA_AI_PERM_282 = "extra_ai_perm_282"
        const val EXTRA_AI_PERM_TAP_DRAG = "extra_ai_perm_tap_drag"
        const val EXTRA_AI_AUTO_SUBMIT = "extra_ai_auto_submit"
        const val EXTRA_AI_STEP_DELAY_MS = "extra_ai_step_delay_ms"
        const val EXTRA_AI_CUSTOM_BIRTHDAY = "extra_ai_custom_birthday"
        const val EXTRA_AI_MAX_VISION_RETRIES = "extra_ai_max_vision_retries"
        const val EXTRA_AI_AGENT_POOL_JSON = "extra_ai_agent_pool_json"
        const val EXTRA_AUTO_START_AI = "extra_auto_start_ai"

        @Volatile
        private var suffixConfigured = false

        private fun ensureSlotDataDirectorySuffix(slotIndex: Int) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && !suffixConfigured) {
                synchronized(this) {
                    if (!suffixConfigured) {
                        try {
                            WebView.setDataDirectorySuffix("prism_clone_slot_$slotIndex")
                        } catch (_: IllegalStateException) {
                        }
                        suffixConfigured = true
                    }
                }
            }
        }
    }
}

class IsolatedContainerSlot0Activity : BaseIsolatedContainerActivity()
class IsolatedContainerSlot1Activity : BaseIsolatedContainerActivity()
class IsolatedContainerSlot2Activity : BaseIsolatedContainerActivity()
class IsolatedContainerSlot3Activity : BaseIsolatedContainerActivity()

private const val WEBVIEW_DESTROYED_TAG = WebViewStabilityHelper.DESTROYED_WEBVIEW_TAG

private fun safeDestroyWebView(wv: WebView?) {
    WebViewStabilityHelper.safeDestroyWebView(wv)
}

internal suspend fun evaluateJsAsync(webView: WebView, script: String): String =
    withContext(Dispatchers.Main) {
        if (webView.tag == WEBVIEW_DESTROYED_TAG || !webView.isAttachedToWindow) {
            return@withContext ""
        }
        withTimeoutOrNull(4_000L) {
            suspendCancellableCoroutine { cont ->
                try {
                    if (webView.tag == WEBVIEW_DESTROYED_TAG) {
                        if (cont.isActive) cont.resume("")
                        return@suspendCancellableCoroutine
                    }
                    webView.evaluateJavascript(script) { result ->
                        if (cont.isActive) {
                            cont.resume(result.orEmpty())
                        }
                    }
                } catch (_: Throwable) {
                    if (cont.isActive) {
                        cont.resume("")
                    }
                }
            }
        }.orEmpty()
    }

internal suspend fun captureWebViewBitmap(webView: WebView): Bitmap? =
    WebViewStabilityHelper.captureBitmapSafely(webView)

private fun currentAgentLabel(config: CustomAiAgentConfig): String {
    val name = config.agentName.ifBlank { "Auto-Fill AI" }
    val provider = config.provider.trim()
    val model = config.modelName.trim().substringAfterLast("/")
    return listOfNotNull(
        name,
        provider.takeIf { it.isNotBlank() && !name.contains(it, ignoreCase = true) },
        model.takeIf { it.isNotBlank() }
    ).joinToString(" • ")
}

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun IsolatedProcessSandboxContent(
    appId: String,
    spaceId: String,
    appName: String,
    packageName: String,
    launchUrl: String,
    profileId: String,
    profileName: String,
    uaPresetName: String,
    blockThirdPartyCookies: Boolean,
    blockWebRtcLeak: Boolean,
    dnsShieldEnabled: Boolean,
    fingerprintShieldEnabled: Boolean,
    geoLocaleSyncEnabled: Boolean,
    geoCountryCode: String,
    autoWipeOnExit: Boolean,
    slotIndex: Int,
    osProcessPid: Int,
    isolatedToken: String,
    vpnCountry: String?,
    vpnCountryShort: String?,
    vpnIp: String?,
    linkedDisplayName: String,
    linkedEmail: String,
    linkedPassword: String,
    linkedUid: String,
    linked2fa: String,
    linkedCookie: String,
    customAgentConfig: CustomAiAgentConfig,
    customAgentPool: List<CustomAiAgentConfig> = emptyList(),
    autoStartAi: Boolean = false,
    autoStartAiNonce: Int = 0,
    containerSwitchedInSlot: Boolean,
    onSyncAndExit: (IsolatedAiPersona, String) -> Unit,
    onExitProcess: () -> Unit
) {
    val context = LocalContext.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    val isFacebookApp = remember(packageName, appName, launchUrl) {
        FacebookAccountCodec.isFacebookApp(packageName, "", appName) ||
            launchUrl.contains("facebook.com", ignoreCase = true)
    }

    val initialUrl = remember(launchUrl, isFacebookApp) {
        if (isFacebookApp) {
            ShieldInjectionEngine.enforceFacebookEnglishUrl(
                launchUrl.ifBlank { "https://m.facebook.com/?locale=en_US" }
            )
        } else {
            launchUrl
        }
    }

    val webViewHolder = remember { IsolatedWebViewHolder() }
    var isPageLoading by remember { mutableStateOf(true) }
    var loadProgress by remember { mutableIntStateOf(5) }
    var hasFirstPaint by remember { mutableStateOf(false) }
    var pageError by remember { mutableStateOf<String?>(null) }
    var currentUrl by remember { mutableStateOf(initialUrl) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var showEditUrlDialog by remember { mutableStateOf(false) }
    var editableUrlInput by remember(currentUrl) { mutableStateOf(currentUrl) }
    var rendererCrashed by remember { mutableStateOf(false) }
    var rendererAutoRecoverCount by remember { mutableIntStateOf(0) }
    var mainRendererPendingRecover by remember { mutableStateOf(false) }
    var instanceNonce by remember { mutableIntStateOf(0) }
    var activeDevicePreset by remember {
        mutableStateOf(
            UserAgentPreset.fromNameOrDefault(uaPresetName).let {
                if (it.isDesktop) UserAgentPreset.GALAXY_S25_ULTRA else it
            }
        )
    }
    var isDesktopUa by remember {
        mutableStateOf(uaPresetName == UserAgentPreset.DESKTOP_LINUX_ISOLATED.name)
    }
    var shieldBlock3p by remember { mutableStateOf(blockThirdPartyCookies) }
    var shieldBlockWebRtc by remember { mutableStateOf(blockWebRtcLeak) }
    var shieldDns by remember { mutableStateOf(dnsShieldEnabled) }
    var shieldFingerprint by remember { mutableStateOf(fingerprintShieldEnabled) }
    var shieldGeoSync by remember { mutableStateOf(geoLocaleSyncEnabled) }
    var shieldGeoCountry by remember { mutableStateOf(geoCountryCode) }
    var showShieldDeviceSheet by remember { mutableStateOf(false) }

    val latestAgentConfig by rememberUpdatedState(customAgentConfig)
    val latestAgentPool by rememberUpdatedState(customAgentPool)

    fun resolveAgentForCapability(capability: AutoFillCapability): CustomAiAgentConfig? =
        AutoFillPolicyHelper.selectConfigForCapability(
            pool = latestAgentPool,
            primary = latestAgentConfig,
            capability = capability
        )

    var activeExecutingAgent by remember(customAgentConfig, customAgentPool) {
        mutableStateOf(
            AutoFillPolicyHelper.selectConfigForCapability(
                pool = customAgentPool,
                primary = customAgentConfig,
                capability = AutoFillCapability.PERSONA
            ) ?: customAgentConfig
        )
    }
    var activeExecutingRoleLabel by remember { mutableStateOf("Form / Persona") }

    // --- Live AI Agent & TempMail (VookMail) State ---
    var activeTempMailProvider by remember { mutableStateOf(IsolatedTempMailClient.pickRandomProvider()) }
    var mailboxSession by remember { mutableStateOf<TempMailboxSession?>(null) }
    var activePersona by remember {
        mutableStateOf(
            if (linkedEmail.isNotBlank() || linkedDisplayName.isNotBlank() || linkedPassword.isNotBlank()) {
                val base = IsolatedAiPersonaEngine.generateLocalFallbackPersona(
                    emailOverride = linkedEmail,
                    customBirthdayDdMmYyyy = customAgentConfig.customBirthdayDdMmYyyy,
                    countryHint = vpnCountryShort ?: geoCountryCode
                )
                val full = linkedDisplayName.ifBlank { profileName }
                val parts = full.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
                base.copy(
                    fullName = full,
                    firstName = parts.firstOrNull() ?: base.firstName,
                    lastName = parts.drop(1).joinToString(" ").ifBlank { base.lastName },
                    email = linkedEmail.ifBlank { base.email },
                    password = linkedPassword.ifBlank { base.password },
                    twoFactorSecret = linked2fa.ifBlank { base.twoFactorSecret },
                    uid = linkedUid
                )
            } else {
                IsolatedAiPersonaEngine.generateLocalFallbackPersona(
                    customBirthdayDdMmYyyy = customAgentConfig.customBirthdayDdMmYyyy,
                    countryHint = vpnCountryShort ?: geoCountryCode
                )
            }
        )
    }
    var showAiBanner by remember { mutableStateOf(true) }
    var isConfiguringAiAndMail by remember { mutableStateOf(false) }
    var isAiRunning by remember { mutableStateOf(false) }
    var activeSwarmAgent by remember { mutableStateOf(SwarmAgentRole.PERSONA) }
    var aiStatusText by remember {
        mutableStateOf(
            if (linkedEmail.isNotBlank()) {
                "AI đang cấu hình thông tin điền form cho '${activePersona.fullName}'..."
            } else {
                "AI đang cấu hình thông tin điền form & khởi tạo New Mail..."
            }
        )
    }
    var aiJob by remember { mutableStateOf<Job?>(null) }
    var startupConfigJob by remember { mutableStateOf<Job?>(null) }
    var isFetchingOtp by remember { mutableStateOf(false) }
    var isSolvingMlKitCaptcha by remember { mutableStateOf(false) }
    var isWaitingForOtpPoll by remember { mutableStateOf(false) }
    var isDownloadingSelfie by remember { mutableStateOf(false) }
    var pendingAutoSelfieUpload by remember { mutableStateOf(false) }
    var preFetchedSelfieUri by remember { mutableStateOf<Uri?>(null) }
    var lastSelfieUriFor282 by remember { mutableStateOf<Uri?>(null) }
    var selfieDeliveredCount by remember { mutableIntStateOf(0) }
    var showTempMailInboxDialog by remember { mutableStateOf(false) }
    var vookMailWebView by remember { mutableStateOf<WebView?>(null) }
    var vookMailPageLoadSeq by remember { mutableIntStateOf(0) }
    var vookMailInstanceNonce by remember { mutableIntStateOf(0) }
    var vookMailRecoverCount by remember { mutableIntStateOf(0) }
    var vookMailPendingRecover by remember { mutableStateOf(false) }
    var vookMailCrashExhausted by remember { mutableStateOf(false) }
    var vookMailBootReady by remember { mutableStateOf(false) }
    var hasResetVookMailStorage by remember(appId, spaceId, profileId) { mutableStateOf(false) }
    var isEmailLockedForSession by remember(appId, spaceId, profileId) { mutableStateOf(linkedEmail.isNotBlank()) }
    var hasCompletedInitialConfig by remember(appId, spaceId, profileId) { mutableStateOf(false) }
    var needsDomStorageReset by remember(appId, spaceId, profileId) { mutableStateOf(containerSwitchedInSlot) }

    LaunchedEffect(hasFirstPaint) {
        if (!vookMailBootReady) {
            delay(if (hasFirstPaint) 250L else 1500L)
            vookMailBootReady = true
        }
    }

    LaunchedEffect(mainRendererPendingRecover) {
        if (mainRendererPendingRecover) {
            delay(450L)
            mainRendererPendingRecover = false
            rendererCrashed = false
            instanceNonce++
        }
    }

    LaunchedEffect(vookMailPendingRecover) {
        if (vookMailPendingRecover) {
            delay(1150L)
            vookMailPendingRecover = false
            vookMailCrashExhausted = false
            vookMailInstanceNonce++
        }
    }

    suspend fun awaitLiveMailboxSessionFromSingleWebView(
        preferredLocalPart: String,
        resetExistingSession: Boolean,
        previousEmail: String = "",
        rotateProvider: Boolean = false,
        preferredProvider: TempMailProvider? = null
    ): TempMailboxSession {
        val targetProvider = when {
            preferredProvider != null -> {
                activeTempMailProvider = preferredProvider
                preferredProvider
            }
            rotateProvider -> {
                val rotated = IsolatedTempMailClient.pickRandomProvider(activeTempMailProvider)
                activeTempMailProvider = rotated
                rotated
            }
            else -> activeTempMailProvider
        }
        if (vookMailWebView == null && !vookMailCrashExhausted) {
            vookMailBootReady = true
            val waitDeadline = android.os.SystemClock.uptimeMillis() + 2_200L
            while (vookMailWebView == null && !vookMailCrashExhausted && android.os.SystemClock.uptimeMillis() < waitDeadline) {
                delay(80L)
            }
        }
        val activeVm = vookMailWebView
        suspend fun tryFetchForProvider(provider: TempMailProvider): TempMailboxSession {
            return if (activeVm != null && !vookMailCrashExhausted && activeVm.tag != WEBVIEW_DESTROYED_TAG) {
                runCatching {
                    if (!resetExistingSession && !rotateProvider) {
                        val quickSync = IsolatedTempMailClient.syncLiveMailboxFromWebView(
                            webView = activeVm,
                            provider = provider,
                            preferredLocalPart = preferredLocalPart,
                            ensureOpenMail = true,
                            timeoutMs = 5_500L
                        )
                        if (quickSync != null && quickSync.isLiveVerified && quickSync.address.isNotBlank()) {
                            return@runCatching quickSync
                        }
                    }
                    IsolatedTempMailClient.resetAndAwaitLiveMailboxOnWebView(
                        webView = activeVm,
                        preferredLocalPart = preferredLocalPart,
                        resetExistingSession = resetExistingSession,
                        previousEmail = previousEmail,
                        provider = provider,
                        timeoutMs = 16_000L
                    )
                }.getOrElse {
                    IsolatedTempMailClient.createMailbox(preferredLocalPart, provider)
                }
            } else {
                runCatching {
                    IsolatedTempMailClient.initializeLiveNewVookMailSession(
                        context = context,
                        preferredLocalPart = preferredLocalPart,
                        resetExistingSession = resetExistingSession,
                        provider = provider,
                        timeoutMs = 16_000L
                    )
                }.getOrElse {
                    IsolatedTempMailClient.createMailbox(preferredLocalPart, provider)
                }
            }
        }

        var session = tryFetchForProvider(targetProvider)
        if (!session.isLiveVerified && preferredProvider == null && TempMailProvider.entries.size > 1) {
            val backupProvider = IsolatedTempMailClient.pickRandomProvider(targetProvider)
            activeTempMailProvider = backupProvider
            session = tryFetchForProvider(backupProvider)
        }
        if (session.isLiveVerified) {
            activeTempMailProvider = session.provider
            hasResetVookMailStorage = true
            isEmailLockedForSession = true
        }
        return session
    }

    fun configureAiPersonaAndNewMail(
        forceNewMail: Boolean = false,
        regenerateAiPersona: Boolean = true,
        preferredProvider: TempMailProvider? = null
    ) {
        startupConfigJob?.cancel()
        showAiBanner = true
        activeSwarmAgent = SwarmAgentRole.PERSONA
        if (forceNewMail) {
            isEmailLockedForSession = false
            hasResetVookMailStorage = false
        }
        startupConfigJob = scope.launch {
            isConfiguringAiAndMail = true
            try {
                val shouldFetchFreshMail = forceNewMail ||
                    (linkedEmail.isBlank() && !isEmailLockedForSession && mailboxSession?.isLiveVerified != true && mailboxSession == null)
                if (shouldFetchFreshMail) {
                    val chosenProvider = preferredProvider ?: if (forceNewMail) {
                        IsolatedTempMailClient.pickRandomProvider(activeTempMailProvider)
                    } else {
                        activeTempMailProvider
                    }
                    activeTempMailProvider = chosenProvider
                    aiStatusText = "AI đang cấu hình thông tin điền form & đồng bộ New Mail (${chosenProvider.label})..."
                    val prevEmail = mailboxSession?.address.orEmpty()
                    val shouldResetStorage = forceNewMail || (!hasResetVookMailStorage && containerSwitchedInSlot)
                    val cfgSnapshot = resolveAgentForCapability(AutoFillCapability.PERSONA) ?: latestAgentConfig
                    activeExecutingAgent = cfgSnapshot
                    activeExecutingRoleLabel = AutoFillCapability.PERSONA.label
                    val (generatedPersona, liveSession) = supervisorScope {
                        val personaTask = async {
                            IsolatedAiPersonaEngine.generatePersona(
                                context = context,
                                profileName = profileName,
                                countryHint = vpnCountryShort ?: geoCountryCode,
                                agentConfig = cfgSnapshot
                            ).first
                        }
                        val mailTask = async {
                            awaitLiveMailboxSessionFromSingleWebView(
                                preferredLocalPart = profileName,
                                resetExistingSession = shouldResetStorage,
                                previousEmail = if (forceNewMail) prevEmail else "",
                                preferredProvider = chosenProvider
                            )
                        }
                        personaTask.await() to mailTask.await()
                    }
                    val configured = generatedPersona.copy(
                        email = liveSession.address,
                        uid = linkedUid
                    )
                    activePersona = configured
                    mailboxSession = liveSession
                    activeTempMailProvider = liveSession.provider
                    if (liveSession.isLiveVerified) {
                        hasResetVookMailStorage = true
                        isEmailLockedForSession = true
                    }
                    val agentLabel = cfgSnapshot.agentName.ifBlank { "AI Auto-Fill" }
                    aiStatusText = if (liveSession.isLiveVerified) {
                        "[$agentLabel] Đã cấu hình (${configured.fullName}) & ${liveSession.provider.label}: ${liveSession.address}"
                    } else {
                        "[$agentLabel] Đang giữ cấu hình (${configured.fullName}) — sẽ đồng bộ ${liveSession.provider.label} trực tiếp..."
                    }
                } else {
                    if (linkedEmail.isNotBlank()) {
                        mailboxSession = TempMailboxSession(
                            address = linkedEmail,
                            inboxUrl = activeTempMailProvider.baseUrl,
                            provider = activeTempMailProvider,
                            isLiveVerified = true
                        )
                        isEmailLockedForSession = true
                    }
                    val cfgSnapshot = resolveAgentForCapability(AutoFillCapability.PERSONA) ?: latestAgentConfig
                    activeExecutingAgent = cfgSnapshot
                    activeExecutingRoleLabel = AutoFillCapability.PERSONA.label
                    if (regenerateAiPersona && !isEmailLockedForSession) {
                        val aiBase = IsolatedAiPersonaEngine.generatePersona(
                            context = context,
                            profileName = profileName,
                            countryHint = vpnCountryShort ?: geoCountryCode,
                            agentConfig = cfgSnapshot
                        ).first
                        val resolvedFullName = linkedDisplayName.ifBlank { activePersona.fullName.ifBlank { aiBase.fullName } }
                        val nameParts = resolvedFullName.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
                        activePersona = aiBase.copy(
                            fullName = resolvedFullName,
                            firstName = nameParts.firstOrNull() ?: aiBase.firstName,
                            lastName = nameParts.drop(1).joinToString(" ").ifBlank { aiBase.lastName },
                            email = linkedEmail.ifBlank { activePersona.email },
                            password = linkedPassword.ifBlank { aiBase.password },
                            twoFactorSecret = linked2fa.ifBlank { aiBase.twoFactorSecret },
                            uid = linkedUid
                        )
                    }
                    val agentLabel = cfgSnapshot.agentName.ifBlank { "AI Auto-Fill" }
                    aiStatusText = "[$agentLabel] Sẵn sàng điền form cho '${activePersona.fullName}' • ${activePersona.email}"
                }
            } catch (_: kotlinx.coroutines.CancellationException) {
            } catch (e: Exception) {
                if (mailboxSession == null) {
                    val fallbackMail = IsolatedTempMailClient.createMailbox(activePersona.fullName, activeTempMailProvider)
                    mailboxSession = fallbackMail
                    activePersona = activePersona.copy(email = fallbackMail.address)
                }
                aiStatusText = "AI & ${activeTempMailProvider.label} sẵn sàng (${activePersona.email})"
            } finally {
                isConfiguringAiAndMail = false
            }
        }
    }

    suspend fun prepareAndTriggerSelfieUpload(wv: WebView?) {
        if (isDownloadingSelfie) return
        isDownloadingSelfie = true
        try {
            aiStatusText = "Đang tải ảnh khuôn mặt từ thispersondoesnotexist.com..."
            val res = IsolatedSelfieFetcher.fetchRandomSelfieUri(context)
            res.onSuccess { uri ->
                preFetchedSelfieUri = uri
                lastSelfieUriFor282 = uri
                pendingAutoSelfieUpload = true
                val triggeredRaw = if (wv != null) {
                    evaluateJsAsync(wv, IsolatedAiPersonaEngine.buildTriggerSelfieUploadJs())
                } else "false"
                if (triggeredRaw.trim() == "true") {
                    aiStatusText = "Đã tải ảnh selfie AI & kích hoạt upload lên Facebook 282..."
                } else {
                    aiStatusText = "Đã tải sẵn ảnh selfie từ thispersondoesnotexist.com — bấm Upload trên web nếu cần."
                }
            }.onFailure { err ->
                aiStatusText = "Lỗi tải ảnh selfie: ${err.localizedMessage ?: "Kết nối thất bại"}"
                Toast.makeText(context, aiStatusText, Toast.LENGTH_SHORT).show()
            }
        } finally {
            isDownloadingSelfie = false
        }
    }

    fun stopAiAutomation(reason: String = "AI đã tạm dừng theo yêu cầu.") {
        aiJob?.cancel()
        aiJob = null
        isAiRunning = false
        isWaitingForOtpPoll = false
        aiStatusText = reason
    }

    val aiAutomationHost = remember(
        appName,
        profileName,
        vpnCountryShort,
        geoCountryCode,
        linkedUid,
        linkedEmail,
        linked2fa,
        isFacebookApp,
        initialUrl,
        containerSwitchedInSlot
    ) {
        object : AiAutomationHost {
            override val appContext get() = context
            override val hostSlotIndex get() = slotIndex
            override val hostAppName get() = appName
            override val hostProfileName get() = profileName
            override val hostVpnCountryShort get() = vpnCountryShort
            override val hostGeoCountryCode get() = geoCountryCode
            override val hostLinkedUid get() = linkedUid
            override val hostLinkedEmail get() = linkedEmail
            override val hostLinked2fa get() = linked2fa
            override val hostIsFacebookApp get() = isFacebookApp
            override val hostInitialUrl get() = initialUrl
            override val hostContainerSwitchedInSlot get() = containerSwitchedInSlot
            override val hostStartupConfigJob get() = startupConfigJob
            override val hostMainWebView get() = webViewHolder.instance
            override val hostRendererCrashed get() = rendererCrashed
            override var hostIsPageLoading
                get() = isPageLoading
                set(value) { isPageLoading = value }
            override var hostIsAiRunning
                get() = isAiRunning
                set(value) { isAiRunning = value }
            override var hostIsWaitingForOtpPoll
                get() = isWaitingForOtpPoll
                set(value) { isWaitingForOtpPoll = value }
            override var hostShowTempMailInboxDialog
                get() = showTempMailInboxDialog
                set(value) { showTempMailInboxDialog = value }
            override var hostAiStatusText
                get() = aiStatusText
                set(value) { aiStatusText = value }
            override var hostCurrentUrl
                get() = currentUrl
                set(value) { currentUrl = value }
            override var hostActiveSwarmAgent
                get() = activeSwarmAgent
                set(value) { activeSwarmAgent = value }
            override var hostActiveExecutingAgent
                get() = activeExecutingAgent
                set(value) { activeExecutingAgent = value }
            override var hostActiveExecutingRoleLabel
                get() = activeExecutingRoleLabel
                set(value) { activeExecutingRoleLabel = value }
            override val hostLatestAgentConfig get() = latestAgentConfig
            override var hostActivePersona
                get() = activePersona
                set(value) { activePersona = value }
            override var hostMailboxSession
                get() = mailboxSession
                set(value) { mailboxSession = value }
            override var hostIsEmailLockedForSession
                get() = isEmailLockedForSession
                set(value) { isEmailLockedForSession = value }
            override var hostHasResetVookMailStorage
                get() = hasResetVookMailStorage
                set(value) { hasResetVookMailStorage = value }
            override val hostVookMailWebView get() = vookMailWebView
            override val hostVookMailCrashExhausted get() = vookMailCrashExhausted
            override val hostActiveTempMailProvider get() = activeTempMailProvider
            override val hostSelfieDeliveredCount get() = selfieDeliveredCount
            override val hostHasCachedSelfieUri get() = (preFetchedSelfieUri ?: lastSelfieUriFor282) != null

            override fun selectAgentForCapability(capability: AutoFillCapability): CustomAiAgentConfig? =
                resolveAgentForCapability(capability)

            override suspend fun awaitLiveMailboxSession(
                preferredLocalPart: String,
                resetExistingSession: Boolean,
                previousEmail: String
            ): TempMailboxSession = awaitLiveMailboxSessionFromSingleWebView(
                preferredLocalPart = preferredLocalPart,
                resetExistingSession = resetExistingSession,
                previousEmail = previousEmail,
                rotateProvider = resetExistingSession
            )

            override suspend fun triggerSelfieUpload(wv: WebView?) {
                prepareAndTriggerSelfieUpload(wv)
            }
        }
    }

    fun startAiAutomation(regeneratePersona: Boolean = linkedEmail.isBlank() && mailboxSession == null) {
        aiJob?.cancel()
        showAiBanner = true
        isAiRunning = true
        isWaitingForOtpPoll = false
        aiJob = scope.launch {
            IsolatedAiAutomationExecutor.runAutomationLoop(
                host = aiAutomationHost,
                regeneratePersona = regeneratePersona
            )
        }
    }

    fun fetchAndFillOtpFromVookMail() {
        if (isFetchingOtp) return
        scope.launch {
            isFetchingOtp = true
            try {
                val providerSnapshot = mailboxSession?.provider ?: activeTempMailProvider
                val vmWeb = vookMailWebView
                var vookMailOtp: String? = null
                if (vmWeb != null) {
                    runCatching { vmWeb.onResume() }
                    val inspectRaw = evaluateJsAsync(vmWeb, IsolatedTempMailClient.buildInspectAndOpenInboxOtpJs())
                    var (vmText, clickedRow) = IsolatedTempMailClient.parseInspectInboxOtpResult(inspectRaw)
                    vookMailOtp = IsolatedTempMailClient.extractOtpFromText(vmText)
                    if (clickedRow && vookMailOtp.isNullOrBlank()) {
                        for (attempt in 1..3) {
                            delay(950L)
                            val vmRaw = evaluateJsAsync(vmWeb, IsolatedTempMailClient.buildExtractTempMailJs())
                            val (detectedEmail, expandedText) = IsolatedTempMailClient.parseExtractVookMailResult(vmRaw)
                            if (detectedEmail.isNotBlank() && linkedEmail.isBlank() && !isEmailLockedForSession && mailboxSession?.isLiveVerified != true) {
                                activePersona = activePersona.copy(email = detectedEmail)
                                mailboxSession = TempMailboxSession(
                                    address = detectedEmail,
                                    inboxUrl = providerSnapshot.baseUrl,
                                    provider = providerSnapshot,
                                    isLiveVerified = true
                                )
                                isEmailLockedForSession = true
                            }
                            if (expandedText.isNotBlank()) {
                                vmText = expandedText
                                vookMailOtp = IsolatedTempMailClient.extractOtpFromText(vmText)
                                if (!vookMailOtp.isNullOrBlank()) break
                            }
                            if (attempt == 1) {
                                val secondRaw = evaluateJsAsync(vmWeb, IsolatedTempMailClient.buildInspectAndOpenInboxOtpJs())
                                val (secondText, _) = IsolatedTempMailClient.parseInspectInboxOtpResult(secondRaw)
                                if (secondText.isNotBlank()) {
                                    vmText = secondText
                                    vookMailOtp = IsolatedTempMailClient.extractOtpFromText(vmText)
                                    if (!vookMailOtp.isNullOrBlank()) break
                                }
                            }
                        }
                    }
                }

                val fallbackTotp = if (linked2fa.isNotBlank()) {
                    FacebookAccountCodec.computeTotpCode(linked2fa)
                } else null
                val codeToFill = vookMailOtp ?: fallbackTotp

                if (!codeToFill.isNullOrBlank()) {
                    webViewHolder.instance?.evaluateJavascript(
                        IsolatedAiPersonaEngine.buildFillOtpJs(codeToFill, autoSubmit = true),
                        null
                    )
                    showTempMailInboxDialog = false
                    aiStatusText = "Đã lấy từ ${providerSnapshot.label} & điền + xác nhận OTP: $codeToFill"
                    Toast.makeText(context, "Đã điền OTP: $codeToFill", Toast.LENGTH_SHORT).show()
                } else {
                    showTempMailInboxDialog = true
                    aiStatusText = "Mở hộp thư ${providerSnapshot.label} (${providerSnapshot.domain}) để nhận & quét OTP"
                    Toast.makeText(context, "Đang mở ${providerSnapshot.label} (${providerSnapshot.domain}) để xem thư OTP.", Toast.LENGTH_SHORT).show()
                }
            } finally {
                isFetchingOtp = false
            }
        }
    }

    // Automatically configure AI form-fill info & initialize a fresh VookMail mailbox ONCE when opening IsolatedContainerActivity,
    // without regenerating/rotating email if AI Panel config updates mid-flow.
    LaunchedEffect(
        customAgentConfig.agentId,
        customAgentConfig.agentName,
        customAgentConfig.provider,
        customAgentConfig.endpointUrl,
        customAgentConfig.modelName,
        customAgentConfig.customBirthdayDdMmYyyy
    ) {
        val parsedCustomDob = com.example.data.ai.AutoFillPolicyHelper.parseBirthdayForExecution(
            customAgentConfig.customBirthdayDdMmYyyy
        )
        if (parsedCustomDob != null) {
            activePersona = activePersona.copy(
                dobMonth = parsedCustomDob.first,
                dobDay = parsedCustomDob.second,
                dobYear = parsedCustomDob.third
            )
        }
        if (!hasCompletedInitialConfig) {
            hasCompletedInitialConfig = true
            configureAiPersonaAndNewMail(
                forceNewMail = linkedEmail.isBlank() && mailboxSession == null,
                regenerateAiPersona = true
            )
        }
    }

    var lastHandledAutoStartNonce by remember(appId, profileId) { mutableIntStateOf(0) }
    LaunchedEffect(autoStartAi, autoStartAiNonce, hasFirstPaint) {
        val triggerNonce = if (autoStartAi && autoStartAiNonce == 0) 1 else autoStartAiNonce
        if (autoStartAi && triggerNonce > lastHandledAutoStartNonce) {
            val deadline = android.os.SystemClock.uptimeMillis() + 3_200L
            while (webViewHolder.instance == null && android.os.SystemClock.uptimeMillis() < deadline) {
                delay(120L)
            }
            delay(if (hasFirstPaint) 450L else 1_100L)
            if (triggerNonce > lastHandledAutoStartNonce) {
                lastHandledAutoStartNonce = triggerNonce
                if (!isAiRunning) {
                    startAiAutomation(regeneratePersona = false)
                }
            }
        }
    }

    val bgCaptchaAttemptTracker = remember(appId, profileId) { mutableMapOf<String, Int>() }
    LaunchedEffect(currentUrl, isPageLoading, hasFirstPaint, isAiRunning, rendererCrashed) {
        if (isSolvingMlKitCaptcha || isPageLoading || !hasFirstPaint || rendererCrashed) {
            return@LaunchedEffect
        }
        if (!currentUrl.startsWith("http", ignoreCase = true)) {
            return@LaunchedEffect
        }
        val delaysMs = longArrayOf(750L, 1800L, 2600L)
        for (waitMs in delaysMs) {
            delay(waitMs)
            if (isAiRunning || isSolvingMlKitCaptcha || isPageLoading || rendererCrashed) break
            val wv = webViewHolder.instance ?: break
            val triggered = IsolatedAiAutomationExecutor.tryAutoSolveBackgroundCaptchaIfReady(
                host = aiAutomationHost,
                wv = wv,
                attemptTracker = bgCaptchaAttemptTracker,
                onSolvingChanged = { solving -> isSolvingMlKitCaptcha = solving }
            )
            if (triggered) break
        }
    }

    var lastInPlaceAudioTriggerAtMs by remember { mutableStateOf(0L) }
    var lastInPlaceAudioSignature by remember { mutableStateOf("") }

    fun triggerInPlaceAudioCaptchaSolve(
        wv: WebView?,
        audioUrl: String = "",
        mimeHint: String = "",
        b64Data: String = ""
    ) {
        val targetWv = wv ?: webViewHolder.instance ?: return
        if (isAiRunning || isSolvingMlKitCaptcha || rendererCrashed) return
        val sig = "${audioUrl.take(120)}|${b64Data.length}"
        val nowMs = android.os.SystemClock.uptimeMillis()
        if (sig == lastInPlaceAudioSignature && nowMs - lastInPlaceAudioTriggerAtMs < 2_500L) return
        if (nowMs - lastInPlaceAudioTriggerAtMs < 950L && b64Data.isBlank()) return
        lastInPlaceAudioTriggerAtMs = nowMs
        lastInPlaceAudioSignature = sig
        scope.launch {
            if (isAiRunning || isSolvingMlKitCaptcha || rendererCrashed) return@launch
            isSolvingMlKitCaptcha = true
            try {
                IsolatedAiAutomationExecutor.solveInPlaceCapturedAudioUrlOrBytesAndAutofill(
                    host = aiAutomationHost,
                    wv = targetWv,
                    audioUrl = audioUrl,
                    mimeHint = mimeHint,
                    b64Data = b64Data
                )
            } finally {
                isSolvingMlKitCaptcha = false
            }
        }
    }

    val effectivePreset = remember(activeDevicePreset, isDesktopUa) {
        ShieldInjectionEngine.resolveUserAgent(activeDevicePreset.name, isDesktopUa)
    }
    val containerSalt = "${spaceId}_${appId}_${profileId}_${packageName}"
    val geoReport = remember(shieldGeoSync, shieldGeoCountry, vpnIp, vpnCountryShort, vpnCountry, containerSalt) {
        GeoLocaleSyncEngine.evaluateConsistency(
            geoLocaleSyncEnabled = shieldGeoSync,
            configuredCountryCode = shieldGeoCountry,
            vpnIp = vpnIp,
            vpnCountryShort = vpnCountryShort,
            vpnCountryLong = vpnCountry,
            containerSalt = containerSalt
        )
    }
    val activeGeoProfile = if (shieldGeoSync) geoReport.profile else null
    val configSignature = "${effectivePreset.name}_${shieldBlock3p}_${shieldBlockWebRtc}_${shieldDns}_${shieldFingerprint}_${shieldGeoSync}_${shieldGeoCountry}"

    var pendingFileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    val fileChooserLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        pendingFileCallback?.onReceiveValue(uris.toTypedArray())
        pendingFileCallback = null
    }

    val wipeAndExit: () -> Unit = {
        stopAiAutomation("Đóng tiến trình cô lập")
        pendingFileCallback?.onReceiveValue(null)
        pendingFileCallback = null
        if (autoWipeOnExit) {
            try {
                com.example.data.partition.ContainerPartitionManager(context)
                    .clearWebViewCookiesAndStorageSync()
            } catch (_: Exception) {
            }
        }
        onExitProcess()
    }

    val saveSessionAndExit: () -> Unit = {
        stopAiAutomation("Lưu phiên & thoát")
        val pm = com.example.data.partition.ContainerPartitionManager(context)
        val capturedCookies = try {
            CookieManager.getInstance().flush()
            if (appId.isNotBlank() && profileId.isNotBlank()) {
                pm.snapshotCookiesSync(
                    appId = appId,
                    profileId = profileId,
                    targetUrls = pm.buildCookieUrlsForTarget(currentUrl)
                )
            }
            val candidateCookieUrls = listOf(
                "https://m.facebook.com",
                "https://www.facebook.com",
                currentUrl
            )
            candidateCookieUrls
                .map { url -> CookieManager.getInstance().getCookie(url).orEmpty() }
                .firstOrNull { it.isNotBlank() }
                .orEmpty()
        } catch (_: Exception) {
            linkedCookie
        }
        Toast.makeText(context, "Đã lưu tài khoản '${activePersona.fullName}' & phiên cô lập!", Toast.LENGTH_SHORT).show()
        onSyncAndExit(activePersona, capturedCookies)
    }

    DisposableEffect(Unit) {
        onDispose {
            startupConfigJob?.cancel()
            aiJob?.cancel()
            pendingFileCallback?.onReceiveValue(null)
            pendingFileCallback = null
        }
    }

    LaunchedEffect(configSignature) {
        val wv = webViewHolder.instance ?: return@LaunchedEffect
        val prev = webViewHolder.lastAppliedConfig
        if (prev == null) {
            webViewHolder.lastAppliedConfig = configSignature
            return@LaunchedEffect
        }
        if (prev != configSignature) {
            webViewHolder.lastAppliedConfig = configSignature
            pageError = null
            isPageLoading = true
            val isFbTarget = isFacebookApp || ShieldInjectionEngine.isFacebookUrl(currentUrl)
            webViewHolder.documentStartScriptHandler = ShieldInjectionEngine.configureRealDeviceWebView(
                webView = wv,
                preset = effectivePreset,
                blockWebRtcLeak = shieldBlockWebRtc,
                dnsShieldEnabled = shieldDns,
                fingerprintShieldEnabled = shieldFingerprint,
                containerSalt = containerSalt,
                geoProfile = activeGeoProfile,
                forceEnglishLanguage = isFbTarget,
                vpnIp = vpnIp,
                previousScriptHandler = webViewHolder.documentStartScriptHandler
            )
            CookieManager.getInstance().setAcceptThirdPartyCookies(
                wv,
                ShieldInjectionEngine.resolveAcceptThirdPartyCookies(isFacebookApp, shieldBlock3p)
            )
            if (activeGeoProfile != null) {
                try {
                    java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone(activeGeoProfile.timezoneId))
                } catch (_: Exception) {
                }
            }
            val script = ShieldInjectionEngine.buildShieldSpoofScript(
                preset = effectivePreset,
                blockWebRtcLeak = shieldBlockWebRtc,
                dnsShieldEnabled = shieldDns,
                fingerprintShieldEnabled = shieldFingerprint,
                containerSalt = containerSalt,
                geoProfile = activeGeoProfile,
                forceEnglishLanguage = isFbTarget,
                vpnIp = vpnIp,
                runtimeDefaultUa = ShieldInjectionEngine.getSafeSystemDefaultUserAgent(wv.context)
            )
            wv.evaluateJavascript(script, null)
            if (isFbTarget) {
                ShieldInjectionEngine.enforceFacebookEnglishCookies()
            }
            val headers = ShieldInjectionEngine.buildAcceptLanguageHeaders(
                geoProfile = activeGeoProfile,
                forceEnglish = isFbTarget
            )
            if (headers.isNotEmpty()) {
                wv.loadUrl(currentUrl, headers)
            } else {
                wv.reload()
            }
        }
    }

    if (showEditUrlDialog) {
        AlertDialog(
            onDismissRequest = { showEditUrlDialog = false },
            title = { Text("Mở địa chỉ Web trong Sandbox") },
            text = {
                OutlinedTextField(
                    value = editableUrlInput,
                    onValueChange = { editableUrlInput = it },
                    label = { Text("URL (VD: m.facebook.com/?locale=en_US)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    val rawSanitized = ShieldInjectionEngine.sanitizeLaunchUrl(editableUrlInput)
                    val isFbTarget = isFacebookApp || ShieldInjectionEngine.isFacebookUrl(rawSanitized)
                    val sanitized = if (isFbTarget) {
                        ShieldInjectionEngine.enforceFacebookEnglishUrl(rawSanitized)
                    } else {
                        rawSanitized
                    }
                    if (isFbTarget) {
                        ShieldInjectionEngine.enforceFacebookEnglishCookies()
                    }
                    showEditUrlDialog = false
                    pageError = null
                    isPageLoading = true
                    hasFirstPaint = false
                    currentUrl = sanitized
                    webViewHolder.retriedNetworkChange = false
                    val headers = ShieldInjectionEngine.buildAcceptLanguageHeaders(
                        geoProfile = activeGeoProfile,
                        forceEnglish = isFbTarget
                    )
                    webViewHolder.instance?.loadUrl(sanitized, headers)
                }) {
                    Text("Truy cập")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditUrlDialog = false }) { Text("Hủy") }
            }
        )
    }

    if (showShieldDeviceSheet) {
        ModalBottomSheet(onDismissRequest = { showShieldDeviceSheet = false }) {
            com.example.ui.components.SandboxShieldDeviceSheetContent(
                activePreset = effectivePreset,
                isDesktopMode = isDesktopUa,
                blockThirdPartyCookies = shieldBlock3p,
                blockWebRtcLeak = shieldBlockWebRtc,
                dnsShieldEnabled = shieldDns,
                fingerprintShieldEnabled = shieldFingerprint,
                geoLocaleSyncEnabled = shieldGeoSync,
                geoCountryCode = shieldGeoCountry,
                geoReport = geoReport,
                containerSalt = containerSalt,
                vpnIp = vpnIp,
                onSmartRotateDevice = {
                    isDesktopUa = false
                    activeDevicePreset = UserAgentPreset.smartNextAndroidFlagship(
                        currentName = activeDevicePreset.name,
                        seedKey = isolatedToken.ifBlank { appName }
                    )
                },
                onSelectPreset = { preset ->
                    if (preset.isDesktop) {
                        isDesktopUa = true
                    } else {
                        isDesktopUa = false
                        activeDevicePreset = preset
                    }
                },
                onToggle3pCookies = { shieldBlock3p = it },
                onToggleWebRtc = { shieldBlockWebRtc = it },
                onToggleDnsShield = { shieldDns = it },
                onToggleFingerprintShield = { shieldFingerprint = it },
                onToggleGeoSync = { shieldGeoSync = it },
                onSelectGeoCountry = { shieldGeoCountry = it },
                onSyncGeoToVpn = {
                    shieldGeoSync = true
                    shieldGeoCountry = "AUTO"
                },
                onClose = { showShieldDeviceSheet = false }
            )
        }
    }

    BackHandler(enabled = showTempMailInboxDialog) {
        showTempMailInboxDialog = false
    }

    BackHandler(enabled = !showTempMailInboxDialog) {
        val wv = webViewHolder.instance
        if (!rendererCrashed && wv != null && wv.canGoBack()) {
            pageError = null
            wv.goBack()
        } else {
            wipeAndExit()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SandboxDarkBgColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(SandboxDarkBgColor)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
        // 1. Top App Bar + Telemetry Badges
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp)
                ) {
                    IconButton(
                        onClick = wipeAndExit,
                        modifier = Modifier.testTag("isolated_activity_back_button")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Thoát tiến trình cô lập")
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clickable {
                                editableUrlInput = currentUrl
                                showEditUrlDialog = true
                            }
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "$appName • $profileName",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "$packageName • $currentUrl",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // Desktop / Mobile UA switcher
                    IconButton(
                        onClick = { isDesktopUa = !isDesktopUa },
                        modifier = Modifier.testTag("isolated_toggle_desktop_ua")
                    ) {
                        Icon(
                            imageVector = if (isDesktopUa) Icons.Default.Computer else Icons.Default.PhoneAndroid,
                            contentDescription = "Chuyển giao diện PC Desktop / Điện thoại",
                            tint = if (isDesktopUa) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // Direct AI Agent Auto button / Active spinner
                    IconButton(
                        onClick = {
                            if (!showAiBanner) {
                                showAiBanner = true
                                if (!isAiRunning) {
                                    startAiAutomation(regeneratePersona = false)
                                }
                            } else if (isAiRunning) {
                                stopAiAutomation()
                            } else {
                                startAiAutomation(regeneratePersona = false)
                            }
                        },
                        modifier = Modifier.testTag("isolated_ai_agent_toggle")
                    ) {
                        if (isAiRunning) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.2.dp,
                                color = ElectricCyan
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = "Bật AI Agent Tự động",
                                tint = if (showAiBanner) ElectricCyan else ElectricViolet
                            )
                        }
                    }

                    // Shield & Smart Device Picker
                    IconButton(
                        onClick = { showShieldDeviceSheet = true },
                        modifier = Modifier.testTag("isolated_open_shield_sheet")
                    ) {
                        Icon(
                            imageVector = Icons.Default.SwapHoriz,
                            contentDescription = "Shield & Đổi Thiết bị",
                            tint = EmeraldShield
                        )
                    }

                    // Refresh
                    IconButton(onClick = {
                        pageError = null
                        isPageLoading = true
                        webViewHolder.retriedNetworkChange = false
                        if (rendererCrashed) {
                            rendererCrashed = false
                            hasFirstPaint = false
                            instanceNonce++
                        } else {
                            webViewHolder.instance?.reload()
                                ?: run {
                                    hasFirstPaint = false
                                    instanceNonce++
                                }
                        }
                    }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Tải lại")
                    }
                }

                // Telemetry Pills Strip (Shield % + Direct/VPN IP + Locale/Device)
                val shieldCount = listOf(shieldBlock3p, shieldBlockWebRtc, shieldDns, shieldFingerprint).count { it }
                val shieldPct = shieldCount * 25
                val geoTag = if (shieldGeoSync) {
                    "${geoReport.profile.primaryLanguage} • ${effectivePreset.brand}"
                } else {
                    "en-US • ${effectivePreset.brand}"
                }
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 5.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                ) {
                    item {
                        TelemetryMiniPill(
                            icon = Icons.Default.Shield,
                            text = "Khiên $shieldPct% + No-Leak",
                            tint = EmeraldShield
                        )
                    }
                    item {
                        TelemetryMiniPill(
                            icon = Icons.Default.Public,
                            text = vpnIp?.let { "VPN: $it" } ?: "Direct: :prism_clone_$slotIndex",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    item {
                        TelemetryMiniPill(
                            icon = Icons.Default.PhoneAndroid,
                            text = "$geoTag ${effectivePreset.modelCode}",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (isPageLoading && !rendererCrashed && pageError == null) {
                    LinearProgressIndicator(
                        progress = { (loadProgress.coerceIn(5, 100) / 100f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // 2. Live AI Agent Control Banner (Matching Screenshot)
        AnimatedVisibility(visible = showAiBanner) {
            Surface(
                color = AiBannerBg,
                border = BorderStroke(1.dp, AiBannerBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("isolated_ai_banner")
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    // Header status + Dismiss
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            if (isConfiguringAiAndMail) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = ElectricCyan
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.AutoAwesome,
                                    contentDescription = null,
                                    tint = ElectricCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = aiStatusText,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = Color.White,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = { showAiBanner = false },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Ẩn bảng AI",
                                tint = Color(0xFFA7D7B8),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    // Active AI Agent pill + Persona line: Name • DOB (mm/dd/yyyy) • Gender
                    val boundAgentTitle = currentAgentLabel(activeExecutingAgent)
                    Text(
                        text = "Agent: $boundAgentTitle • $activeExecutingRoleLabel",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = ElectricCyan,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("isolated_active_agent_badge")
                    )
                    Text(
                        text = "${activePersona.fullName} • DOB: ${activePersona.dobFormatted} • ${activePersona.gender}",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFFBDEBD0),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    // Multi-Agent Swarm collaboration indicator strip
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(SwarmAgentRole.entries.toList()) { role ->
                            val isActiveRole = (isAiRunning || isConfiguringAiAndMail) && activeSwarmAgent == role
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isActiveRole) ElectricCyan.copy(alpha = 0.22f) else AiChipBg,
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = if (isActiveRole) ElectricCyan else Color(0xFF28754A)
                                )
                            ) {
                                Text(
                                    text = if (isActiveRole) "● ${role.shortLabel}" else role.shortLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (isActiveRole) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isActiveRole) ElectricCyan else Color(0xFFA7D7B8),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }

                    // Copyable Credential Pills Row (Email, Password, 2FA)
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        item {
                            val primaryCredential = activePersona.email
                            CopyCredentialChip(
                                icon = Icons.Default.ContentCopy,
                                label = primaryCredential,
                                onClick = {
                                    clipboard.setText(AnnotatedString(primaryCredential))
                                    Toast.makeText(context, "Đã chép email: $primaryCredential", Toast.LENGTH_SHORT).show()
                                }
                            )
                        }
                        item {
                            CopyCredentialChip(
                                icon = Icons.Default.ContentCopy,
                                label = "Pass: ${activePersona.password}",
                                onClick = {
                                    clipboard.setText(AnnotatedString(activePersona.password))
                                    Toast.makeText(context, "Đã chép mật khẩu!", Toast.LENGTH_SHORT).show()
                                }
                            )
                        }
                        item {
                            val totp = FacebookAccountCodec.computeTotpCode(activePersona.twoFactorSecret)
                            CopyCredentialChip(
                                icon = Icons.Default.Key,
                                label = if (!totp.isNullOrBlank()) "2FA: $totp" else "2FA: ${activePersona.twoFactorSecret}",
                                onClick = {
                                    val copyVal = totp ?: activePersona.twoFactorSecret
                                    clipboard.setText(AnnotatedString(copyVal))
                                    Toast.makeText(context, "Đã chép 2FA: $copyVal", Toast.LENGTH_SHORT).show()
                                }
                            )
                        }
                    }

                    // Action Buttons Row: Dừng AI / Chạy AI + Lấy & điền OTP + Mail: VookMail
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        item {
                            if (isAiRunning) {
                                Button(
                                    onClick = { stopAiAutomation() },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = AiStopRed,
                                        contentColor = Color.White
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 14.dp),
                                    modifier = Modifier
                                        .height(40.dp)
                                        .testTag("isolated_stop_ai_button")
                                ) {
                                    Text("Dừng AI", fontWeight = FontWeight.SemiBold)
                                }
                            } else {
                                Button(
                                    onClick = { startAiAutomation(regeneratePersona = false) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color(0xFF16A34A),
                                        contentColor = Color.White
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 14.dp),
                                    modifier = Modifier
                                        .height(40.dp)
                                        .testTag("isolated_start_ai_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.AutoAwesome,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text("Chạy AI", fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }

                        if (!isAiRunning && linkedEmail.isNotBlank()) {
                            item {
                                FilledTonalButton(
                                    onClick = {
                                        val loginId = linkedEmail.ifBlank { linkedUid }
                                        webViewHolder.instance?.evaluateJavascript(
                                            IsolatedAiPersonaEngine.buildFillLoginJs(loginId, activePersona.password),
                                            null
                                        )
                                        aiStatusText = "AI đã điền Email/UID & Mật khẩu đăng nhập."
                                    },
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = AiActionTonalBg,
                                        contentColor = Color.White
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp),
                                    modifier = Modifier.height(40.dp)
                                ) {
                                    Text("Điền Login", maxLines = 1)
                                }
                            }
                        }

                        item {
                            FilledTonalButton(
                                onClick = { fetchAndFillOtpFromVookMail() },
                                enabled = !isFetchingOtp,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = AiActionTonalBg,
                                    contentColor = Color.White
                                ),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                modifier = Modifier
                                    .height(40.dp)
                                    .testTag("isolated_fetch_otp_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MarkEmailRead,
                                    contentDescription = null,
                                    tint = ElectricCyan,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (isFetchingOtp) "Đang lấy OTP..." else "Lấy & điền OTP",
                                    maxLines = 1
                                )
                            }
                        }

                        item {
                            FilledTonalButton(
                                onClick = {
                                    if (!isSolvingMlKitCaptcha) {
                                        scope.launch {
                                            isSolvingMlKitCaptcha = true
                                            try {
                                                IsolatedAiAutomationExecutor.runOneShotMlKitSixDigitAutofill(
                                                    host = aiAutomationHost,
                                                    wv = webViewHolder.instance
                                                )
                                            } finally {
                                                isSolvingMlKitCaptcha = false
                                            }
                                        }
                                    }
                                },
                                enabled = !isSolvingMlKitCaptcha,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = AiActionTonalBg,
                                    contentColor = Color.White
                                ),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("isolated_mlkit_6digit_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Hearing,
                                    contentDescription = "Nghe CAPTCHA trong nền và tự điền 6 số",
                                    tint = ElectricCyan,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (isSolvingMlKitCaptcha) "Đang nghe nền..." else "Nghe nền 6 số",
                                    maxLines = 1
                                )
                            }
                        }

                        item {
                            FilledTonalButton(
                                onClick = { showTempMailInboxDialog = true },
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = AiActionTonalBg,
                                    contentColor = Color.White
                                ),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                modifier = Modifier
                                    .height(40.dp)
                                    .testTag("isolated_open_vookmail_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Email,
                                    contentDescription = null,
                                    tint = ElectricCyan,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Mail: ${activeTempMailProvider.label}",
                                    maxLines = 1
                                )
                            }
                        }

                        item {
                            FilledTonalButton(
                                onClick = {
                                    configureAiPersonaAndNewMail(
                                        forceNewMail = true,
                                        regenerateAiPersona = true
                                    )
                                },
                                enabled = !isConfiguringAiAndMail && !isAiRunning,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = AiActionTonalBg,
                                    contentColor = Color.White
                                ),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                modifier = Modifier
                                    .height(40.dp)
                                    .testTag("isolated_regen_ai_mail_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = null,
                                    tint = ElectricCyan,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (isConfiguringAiAndMail) "Đang cấu hình..." else "AI & Mail mới",
                                    maxLines = 1
                                )
                            }
                        }

                        item {
                            FilledTonalButton(
                                onClick = {
                                    scope.launch {
                                        prepareAndTriggerSelfieUpload(webViewHolder.instance)
                                    }
                                },
                                enabled = !isDownloadingSelfie,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = AiActionTonalBg,
                                    contentColor = Color.White
                                ),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                modifier = Modifier
                                    .height(40.dp)
                                    .testTag("isolated_selfie_282_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PhotoCamera,
                                    contentDescription = null,
                                    tint = ElectricCyan,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (isDownloadingSelfie) "Đang tải ảnh..." else "Selfie 282",
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. Isolated WebView Container
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(SandboxDarkBgColor)
        ) {
            if (!rendererCrashed && !mainRendererPendingRecover) {
                key(instanceNonce) {
                    AndroidView(
                        factory = { ctx ->
                            WebView(ctx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                setBackgroundColor(SANDBOX_DARK_BG_INT)
                                WebViewStabilityHelper.applySafeWebViewLayer(
                                    webView = this,
                                    forceSoftware = rendererAutoRecoverCount > 0
                                )
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
                                }
                                webViewHolder.documentStartScriptHandler = ShieldInjectionEngine.configureRealDeviceWebView(
                                    webView = this,
                                    preset = effectivePreset,
                                    blockWebRtcLeak = shieldBlockWebRtc,
                                    dnsShieldEnabled = shieldDns,
                                    fingerprintShieldEnabled = shieldFingerprint,
                                    containerSalt = containerSalt,
                                    geoProfile = activeGeoProfile,
                                    forceEnglishLanguage = isFacebookApp || ShieldInjectionEngine.isFacebookUrl(currentUrl),
                                    vpnIp = vpnIp,
                                    previousScriptHandler = webViewHolder.documentStartScriptHandler
                                )

                                val cookieMgr = CookieManager.getInstance()
                                cookieMgr.setAcceptCookie(true)
                                cookieMgr.setAcceptThirdPartyCookies(
                                    this,
                                    ShieldInjectionEngine.resolveAcceptThirdPartyCookies(isFacebookApp, shieldBlock3p)
                                )
                                var needsInitialDomJsClear = false
                                if (needsDomStorageReset) {
                                    needsDomStorageReset = false
                                    needsInitialDomJsClear = true
                                    runCatching { WebStorage.getInstance().deleteAllData() }
                                    clearCache(false)
                                    clearFormData()
                                    clearHistory()
                                }
                                if (isFacebookApp) {
                                    ShieldInjectionEngine.enforceFacebookEnglishCookies()
                                }

                                var lastEnforcedFbLocaleUrl = ""

                                addJavascriptInterface(
                                    object {
                                        @JavascriptInterface
                                        fun onInPlaceAudioLinkClicked(url: String?) {
                                            val safeUrl = url.orEmpty().trim()
                                            post {
                                                if (!isAiRunning && !isSolvingMlKitCaptcha) {
                                                    triggerInPlaceAudioCaptchaSolve(
                                                        wv = this@apply,
                                                        audioUrl = safeUrl
                                                    )
                                                }
                                            }
                                        }

                                        @JavascriptInterface
                                        fun onInPlaceAudioCaptured(url: String?, mime: String?, b64: String?) {
                                            val safeUrl = url.orEmpty().trim()
                                            val safeMime = mime.orEmpty().trim()
                                            val safeB64 = b64.orEmpty()
                                            post {
                                                if (!isAiRunning && !isSolvingMlKitCaptcha) {
                                                    triggerInPlaceAudioCaptchaSolve(
                                                        wv = this@apply,
                                                        audioUrl = safeUrl,
                                                        mimeHint = safeMime,
                                                        b64Data = safeB64
                                                    )
                                                }
                                            }
                                        }
                                    },
                                    "__pvAndroidAudioBridge"
                                )

                                setDownloadListener { dlUrl, _, contentDisposition, mimetype, _ ->
                                    val safeDlUrl = dlUrl.orEmpty().trim()
                                    val safeMime = mimetype.orEmpty().trim()
                                    val isAudioDl = safeMime.startsWith("audio/", ignoreCase = true) ||
                                        AudioCaptchaSolver.isAudioCaptchaNavigationUrl(safeDlUrl) ||
                                        contentDisposition.orEmpty().contains("audio", ignoreCase = true)
                                    if (isAudioDl && safeDlUrl.isNotBlank()) {
                                        val qUrl = JSONObject.quote(safeDlUrl)
                                        val qMime = JSONObject.quote(safeMime)
                                        evaluateJavascript(
                                            "(function(){try{if(window.__pvCaptureAudioUrl)window.__pvCaptureAudioUrl($qUrl,$qMime);}catch(e){}})();",
                                            null
                                        )
                                        if (!isAiRunning && !isSolvingMlKitCaptcha) {
                                            triggerInPlaceAudioCaptchaSolve(
                                                wv = this@apply,
                                                audioUrl = safeDlUrl,
                                                mimeHint = safeMime
                                            )
                                        }
                                    }
                                }

                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        loadProgress = newProgress.coerceIn(5, 100)
                                        if (newProgress >= 30) {
                                            hasFirstPaint = true
                                        }
                                        if (newProgress >= 95) {
                                            isPageLoading = false
                                        }
                                    }

                                    override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                                        // Prevent media controls from hijacking fullscreen mode away from the CAPTCHA form
                                        callback?.onCustomViewHidden()
                                    }

                                    override fun onCreateWindow(
                                        view: WebView?,
                                        isDialog: Boolean,
                                        isUserGesture: Boolean,
                                        resultMsg: android.os.Message?
                                    ): Boolean {
                                        val hitUrl = view?.hitTestResult?.extra.orEmpty()
                                        if (AudioCaptchaSolver.isAudioCaptchaNavigationUrl(hitUrl)) {
                                            val qUrl = JSONObject.quote(hitUrl)
                                            view?.evaluateJavascript(
                                                "(function(){try{if(window.__pvCaptureAudioUrl)window.__pvCaptureAudioUrl($qUrl,'');}catch(e){}})();",
                                                null
                                            )
                                            if (!isAiRunning && !isSolvingMlKitCaptcha) {
                                                triggerInPlaceAudioCaptchaSolve(view, audioUrl = hitUrl)
                                            }
                                        }
                                        return false
                                    }

                                    override fun onGeolocationPermissionsShowPrompt(
                                        origin: String?,
                                        callback: android.webkit.GeolocationPermissions.Callback?
                                    ) {
                                        callback?.invoke(origin, activeGeoProfile != null, false)
                                    }

                                    override fun onShowFileChooser(
                                        webView: WebView?,
                                        filePathCallback: ValueCallback<Array<Uri>>?,
                                        fileChooserParams: FileChooserParams?
                                    ): Boolean {
                                        pendingFileCallback?.onReceiveValue(null)
                                        pendingFileCallback = filePathCallback
                                        val types = fileChooserParams?.acceptTypes
                                            ?.filter { it.isNotBlank() }
                                            ?.toTypedArray()
                                            ?.takeIf { it.isNotEmpty() }
                                            ?: arrayOf("image/*", "*/*")

                                        val shouldAutoSelfie = isAiRunning ||
                                            pendingAutoSelfieUpload ||
                                            currentUrl.contains("checkpoint", ignoreCase = true)

                                        if (shouldAutoSelfie) {
                                            val cachedUri = preFetchedSelfieUri ?: lastSelfieUriFor282
                                            if (cachedUri != null) {
                                                preFetchedSelfieUri = null
                                                pendingAutoSelfieUpload = false
                                                lastSelfieUriFor282 = cachedUri
                                                pendingFileCallback?.onReceiveValue(arrayOf(cachedUri))
                                                pendingFileCallback = null
                                                selfieDeliveredCount++
                                                aiStatusText = "AI đã tự động upload ảnh selfie từ thispersondoesnotexist.com!"
                                                Toast.makeText(context, "Đã tự động upload Selfie 282!", Toast.LENGTH_SHORT).show()
                                                return true
                                            }
                                            scope.launch {
                                                aiStatusText = "Đang tự tải ảnh từ thispersondoesnotexist.com để upload..."
                                                val fetched = IsolatedSelfieFetcher.fetchRandomSelfieUri(context)
                                                pendingAutoSelfieUpload = false
                                                val uri = fetched.getOrNull()
                                                if (uri != null) {
                                                    lastSelfieUriFor282 = uri
                                                    pendingFileCallback?.onReceiveValue(arrayOf(uri))
                                                    pendingFileCallback = null
                                                    selfieDeliveredCount++
                                                    aiStatusText = "AI đã tự tải & upload selfie từ thispersondoesnotexist.com!"
                                                    Toast.makeText(context, "Đã tự động upload Selfie 282!", Toast.LENGTH_SHORT).show()
                                                } else {
                                                    fileChooserLauncher.launch(types)
                                                }
                                            }
                                            return true
                                        }

                                        fileChooserLauncher.launch(types)
                                        return true
                                    }
                                }

                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?
                                    ): Boolean {
                                        val reqUrl = request?.url?.toString().orEmpty()
                                        if (AudioCaptchaSolver.isAudioCaptchaNavigationUrl(reqUrl) ||
                                            (request?.isForMainFrame == true && reqUrl.startsWith("blob:", true))
                                        ) {
                                            val qUrl = JSONObject.quote(reqUrl)
                                            view?.evaluateJavascript(
                                                "(function(){try{if(window.__pvCaptureAudioUrl)window.__pvCaptureAudioUrl($qUrl,'');}catch(e){}})();",
                                                null
                                            )
                                            if (!isAiRunning && !isSolvingMlKitCaptcha) {
                                                triggerInPlaceAudioCaptchaSolve(view, audioUrl = reqUrl)
                                            }
                                            return true
                                        }
                                        if (reqUrl.startsWith("http://", true) || reqUrl.startsWith("https://", true)) {
                                            val isFbUrl = isFacebookApp || ShieldInjectionEngine.isFacebookUrl(reqUrl)
                                            if (isFbUrl) {
                                                ShieldInjectionEngine.enforceFacebookEnglishCookies()
                                                val isMainFrame = request?.isForMainFrame == true
                                                val isGet = request?.method.equals("GET", ignoreCase = true)
                                                if (isMainFrame && isGet) {
                                                    val enOverrideUrl = ShieldInjectionEngine.shouldOverrideNavigationWithEnglishLocale(reqUrl)
                                                    if (enOverrideUrl != null && enOverrideUrl != lastEnforcedFbLocaleUrl) {
                                                        lastEnforcedFbLocaleUrl = enOverrideUrl
                                                        currentUrl = enOverrideUrl
                                                        pageError = null
                                                        view?.loadUrl(enOverrideUrl, mapOf("Accept-Language" to "en-US,en;q=0.9"))
                                                        return true
                                                    }
                                                }
                                            }
                                            currentUrl = reqUrl
                                            pageError = null
                                            return false
                                        }
                                        val fallbackUrl = ShieldInjectionEngine.extractBrowserFallbackUrl(reqUrl)
                                        if (fallbackUrl != null) {
                                            val targetFallback = if (isFacebookApp || ShieldInjectionEngine.isFacebookUrl(fallbackUrl)) {
                                                ShieldInjectionEngine.enforceFacebookEnglishUrl(fallbackUrl)
                                            } else {
                                                fallbackUrl
                                            }
                                            currentUrl = targetFallback
                                            if (isFacebookApp || ShieldInjectionEngine.isFacebookUrl(targetFallback)) {
                                                view?.loadUrl(targetFallback, mapOf("Accept-Language" to "en-US,en;q=0.9"))
                                            } else {
                                                view?.loadUrl(targetFallback)
                                            }
                                            return true
                                        }
                                        return true
                                    }

                                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                        if (!url.isNullOrBlank()) currentUrl = url
                                        isPageLoading = true
                                        pageError = null
                                        canGoBack = view?.canGoBack() ?: false
                                        canGoForward = view?.canGoForward() ?: false
                                        if (needsInitialDomJsClear) {
                                            needsInitialDomJsClear = false
                                            view?.evaluateJavascript(
                                                com.example.data.partition.ContainerPartitionManager(ctx).buildDomStorageClearJs(),
                                                null
                                            )
                                        }
                                        val isFbPage = isFacebookApp || ShieldInjectionEngine.isFacebookUrl(url)
                                        if (isFbPage) {
                                            ShieldInjectionEngine.enforceFacebookEnglishCookies()
                                        }
                                        val script = ShieldInjectionEngine.buildShieldSpoofScript(
                                            preset = effectivePreset,
                                            blockWebRtcLeak = shieldBlockWebRtc,
                                            dnsShieldEnabled = shieldDns,
                                            fingerprintShieldEnabled = shieldFingerprint,
                                            containerSalt = containerSalt,
                                            geoProfile = activeGeoProfile,
                                            forceEnglishLanguage = isFbPage,
                                            vpnIp = vpnIp,
                                            runtimeDefaultUa = view?.context?.let { ShieldInjectionEngine.getSafeSystemDefaultUserAgent(it) }
                                        )
                                        view?.evaluateJavascript(script, null)
                                        if (isFbPage) {
                                            view?.evaluateJavascript(IsolatedAiPersonaEngine.buildForceEnglishJs(), null)
                                        }
                                    }

                                    override fun onPageCommitVisible(view: WebView?, url: String?) {
                                        hasFirstPaint = true
                                        pageError = null
                                        val isFbPage = isFacebookApp || ShieldInjectionEngine.isFacebookUrl(url)
                                        val script = ShieldInjectionEngine.buildShieldSpoofScript(
                                            preset = effectivePreset,
                                            blockWebRtcLeak = shieldBlockWebRtc,
                                            dnsShieldEnabled = shieldDns,
                                            fingerprintShieldEnabled = shieldFingerprint,
                                            containerSalt = containerSalt,
                                            geoProfile = activeGeoProfile,
                                            forceEnglishLanguage = isFbPage,
                                            vpnIp = vpnIp,
                                            runtimeDefaultUa = view?.context?.let { ShieldInjectionEngine.getSafeSystemDefaultUserAgent(it) }
                                        )
                                        view?.evaluateJavascript(script, null)
                                        if (isFbPage) {
                                            view?.evaluateJavascript(IsolatedAiPersonaEngine.buildForceEnglishJs(), null)
                                        }
                                        view?.evaluateJavascript(IsolatedAiPersonaEngine.buildInstallAudioCaptchaHookJs(), null)
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        isPageLoading = false
                                        hasFirstPaint = true
                                        if (!url.isNullOrBlank()) currentUrl = url
                                        canGoBack = view?.canGoBack() ?: false
                                        canGoForward = view?.canGoForward() ?: false
                                        val isFbPage = isFacebookApp || ShieldInjectionEngine.isFacebookUrl(url)
                                        if (isFbPage) {
                                            ShieldInjectionEngine.enforceFacebookEnglishCookies()
                                            runCatching { CookieManager.getInstance().flush() }
                                        }
                                        val script = ShieldInjectionEngine.buildShieldSpoofScript(
                                            preset = effectivePreset,
                                            blockWebRtcLeak = shieldBlockWebRtc,
                                            dnsShieldEnabled = shieldDns,
                                            fingerprintShieldEnabled = shieldFingerprint,
                                            containerSalt = containerSalt,
                                            geoProfile = activeGeoProfile,
                                            forceEnglishLanguage = isFbPage,
                                            vpnIp = vpnIp,
                                            runtimeDefaultUa = view?.context?.let { ShieldInjectionEngine.getSafeSystemDefaultUserAgent(it) }
                                        )
                                        view?.evaluateJavascript(script, null)
                                        if (isFbPage) {
                                            view?.evaluateJavascript(IsolatedAiPersonaEngine.buildForceEnglishJs(), null)
                                        }
                                        view?.evaluateJavascript(IsolatedAiPersonaEngine.buildInstallAudioCaptchaHookJs(), null)
                                    }

                                    override fun onReceivedError(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                        error: WebResourceError?
                                    ) {
                                        if (request?.isForMainFrame != true) return
                                        val code = error?.errorCode ?: -1
                                        val desc = error?.description?.toString().orEmpty()
                                        if ((code == ERROR_HOST_LOOKUP || desc.contains("ERR_NETWORK_CHANGED", ignoreCase = true)) &&
                                            !webViewHolder.retriedNetworkChange
                                        ) {
                                            webViewHolder.retriedNetworkChange = true
                                            view?.postDelayed({
                                                if (webViewHolder.instance === view && !rendererCrashed) {
                                                    view.loadUrl(currentUrl)
                                                }
                                            }, 600L)
                                            return
                                        }
                                        if (code == ERROR_UNSUPPORTED_SCHEME || desc.contains("ERR_ABORTED", ignoreCase = true)) {
                                            return
                                        }
                                        isPageLoading = false
                                        hasFirstPaint = true
                                        pageError = desc.ifBlank { "Lỗi kết nối mạng (mã $code)" }
                                    }

                                    override fun onReceivedSslError(
                                        view: WebView?,
                                        handler: SslErrorHandler?,
                                        error: SslError?
                                    ) {
                                        handler?.cancel()
                                        isPageLoading = false
                                        hasFirstPaint = true
                                        pageError = "Chứng chỉ bảo mật SSL/TLS không hợp lệ cho trang này."
                                    }

                                    override fun onRenderProcessGone(
                                        view: WebView?,
                                        detail: RenderProcessGoneDetail?
                                    ): Boolean {
                                        isPageLoading = false
                                        hasFirstPaint = false
                                        if (webViewHolder.instance === view) {
                                            runCatching { webViewHolder.documentStartScriptHandler?.remove() }
                                            webViewHolder.documentStartScriptHandler = null
                                            webViewHolder.instance = null
                                        }
                                        safeDestroyWebView(view)
                                        if (rendererAutoRecoverCount < 3) {
                                            rendererAutoRecoverCount++
                                            rendererCrashed = false
                                            mainRendererPendingRecover = true
                                        } else {
                                            rendererCrashed = true
                                        }
                                        return true
                                    }
                                }

                                webViewHolder.lastAppliedConfig = configSignature
                                webViewHolder.instance = this
                                val isFbInit = isFacebookApp || ShieldInjectionEngine.isFacebookUrl(currentUrl)
                                val initHeaders = ShieldInjectionEngine.buildAcceptLanguageHeaders(
                                    geoProfile = activeGeoProfile,
                                    forceEnglish = isFbInit
                                )
                                if (initHeaders.isNotEmpty()) {
                                    loadUrl(currentUrl, initHeaders)
                                } else {
                                    loadUrl(currentUrl)
                                }
                            }
                        },
                        onRelease = { wv ->
                            if (webViewHolder.instance === wv) {
                                runCatching { webViewHolder.documentStartScriptHandler?.remove() }
                                webViewHolder.documentStartScriptHandler = null
                                webViewHolder.instance = null
                            }
                            safeDestroyWebView(wv)
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("isolated_process_webview")
                    )
                }
            }

            if (!hasFirstPaint && pageError == null && !rendererCrashed) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(SandboxDarkBgColor)
                        .padding(24.dp)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(color = EmeraldShield)
                        Text(
                            text = "Đang khởi chạy $appName ($profileName)...",
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "Tiến trình :prism_clone_$slotIndex • ${effectivePreset.brand} ${effectivePreset.modelCode} • $loadProgress%",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            if (pageError != null && !rendererCrashed) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(SandboxDarkBgColor)
                        .padding(24.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, AmberCaution.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(20.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.WarningAmber,
                                contentDescription = null,
                                tint = AmberCaution,
                                modifier = Modifier.size(40.dp)
                            )
                            Text(
                                text = "Không thể tải trang Web trong :prism_clone_$slotIndex",
                                style = MaterialTheme.typography.titleMedium,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "${pageError.orEmpty()}\nURL: $currentUrl",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Button(
                                    onClick = {
                                        pageError = null
                                        isPageLoading = true
                                        hasFirstPaint = false
                                        webViewHolder.retriedNetworkChange = false
                                        webViewHolder.instance?.loadUrl(currentUrl)
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Tải lại")
                                }
                                FilledTonalButton(
                                    onClick = {
                                        editableUrlInput = currentUrl
                                        showEditUrlDialog = true
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Đổi URL")
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    val fallback = ShieldInjectionEngine.DEFAULT_FALLBACK_URL
                                    pageError = null
                                    isPageLoading = true
                                    hasFirstPaint = false
                                    currentUrl = fallback
                                    webViewHolder.instance?.loadUrl(fallback)
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Public, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Mở DuckDuckGo để tìm trang đăng nhập")
                            }
                        }
                    }
                }
            }

            if (rendererCrashed) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(SandboxDarkBgColor)
                        .padding(24.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, AmberCaution.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(20.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.WarningAmber,
                                contentDescription = null,
                                tint = AmberCaution,
                                modifier = Modifier.size(40.dp)
                            )
                            Text(
                                text = "Tiến trình kết xuất trong :prism_clone_$slotIndex vừa được giải phóng",
                                style = MaterialTheme.typography.titleMedium,
                                textAlign = TextAlign.Center
                            )
                            Button(onClick = {
                                rendererCrashed = false
                                pageError = null
                                isPageLoading = true
                                hasFirstPaint = false
                                instanceNonce++
                            }) {
                                Icon(Icons.Default.Refresh, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Khôi phục WebView")
                            }
                        }
                    }
                }
            }
        }

        // 4. Bottom Browser Control Bar (<-, ->, Home, Mail, Save & Exit)
        Surface(
            color = BottomBarBg,
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                IconButton(
                    onClick = { webViewHolder.instance?.goBack() },
                    enabled = canGoBack
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Quay lại trang trước",
                        tint = if (canGoBack) Color.White else Color.Gray
                    )
                }

                IconButton(
                    onClick = { webViewHolder.instance?.goForward() },
                    enabled = canGoForward
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = "Trang tiếp theo",
                        tint = if (canGoForward) Color.White else Color.Gray
                    )
                }

                IconButton(
                    onClick = {
                        val homeUrl = if (isFacebookApp) "https://m.facebook.com/?locale=en_US" else initialUrl
                        pageError = null
                        isPageLoading = true
                        currentUrl = homeUrl
                        webViewHolder.instance?.loadUrl(
                            homeUrl,
                            if (isFacebookApp) mapOf("Accept-Language" to "en-US,en;q=0.9") else emptyMap()
                        )
                    }
                ) {
                    Icon(
                        imageVector = Icons.Default.Home,
                        contentDescription = "Trang chủ",
                        tint = Color.White
                    )
                }

                IconButton(
                    onClick = {
                        if (mailboxSession == null) {
                            mailboxSession = IsolatedTempMailClient.createMailbox(
                                preferredLocalPart = activePersona.fullName,
                                provider = activeTempMailProvider
                            )
                        }
                        showTempMailInboxDialog = true
                    },
                    modifier = Modifier.testTag("isolated_open_temp_mail_inbox")
                ) {
                    Icon(
                        imageVector = Icons.Default.Email,
                        contentDescription = "Mở hộp thư tạm",
                        tint = Color.White
                    )
                }

                FilledTonalButton(
                    onClick = saveSessionAndExit,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = SaveExitBg,
                        contentColor = SaveExitAmber
                    ),
                    shape = RoundedCornerShape(20.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    modifier = Modifier
                        .height(44.dp)
                        .testTag("isolated_save_and_exit_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Save & Exit", fontWeight = FontWeight.SemiBold)
                }
            }
        }
        }

        val syncAndCloseTempMailDialog = {
            val vm = vookMailWebView
            if (linkedEmail.isBlank() && vm != null && vm.tag != WEBVIEW_DESTROYED_TAG) {
                scope.launch {
                    val urlNow = vm.url.orEmpty()
                    val detectedProvider = TempMailProvider.entries.firstOrNull {
                        urlNow.contains(it.domain, ignoreCase = true)
                    } ?: activeTempMailProvider
                    val synced = IsolatedTempMailClient.syncLiveMailboxFromWebView(
                        webView = vm,
                        provider = detectedProvider,
                        preferredLocalPart = activePersona.fullName,
                        ensureOpenMail = true,
                        timeoutMs = 4_000L
                    )
                    if (synced != null && synced.address.isNotBlank() && !synced.address.equals(activePersona.email, ignoreCase = true)) {
                        activeTempMailProvider = synced.provider
                        activePersona = activePersona.copy(email = synced.address)
                        mailboxSession = synced
                        isEmailLockedForSession = true
                        aiStatusText = "Đã đồng bộ ${synced.provider.label} (đã mở mail): ${synced.address}"
                    }
                }
            }
            showTempMailInboxDialog = false
        }

        if (showTempMailInboxDialog) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(1f)
                    .background(Color.Black.copy(alpha = 0.6f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { syncAndCloseTempMailDialog() }
            )
        }

        // Single persistent TempMail WebView container (placed behind opaque main Column with healthy viewport when hidden)
        Surface(
            shape = if (showTempMailInboxDialog) RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp) else RoundedCornerShape(0.dp),
            color = SandboxDarkBgColor,
            border = if (showTempMailInboxDialog) BorderStroke(1.dp, AiBannerBorder) else null,
            modifier = if (showTempMailInboxDialog) {
                Modifier
                    .align(Alignment.BottomCenter)
                    .zIndex(2f)
                    .fillMaxWidth()
                    .navigationBarsPadding()
            } else {
                Modifier
                    .align(Alignment.BottomStart)
                    .zIndex(-1f)
                    .size(width = 360.dp, height = 400.dp)
                    .alpha(0f)
            }
        ) {
            Column(
                verticalArrangement = if (showTempMailInboxDialog) Arrangement.spacedBy(10.dp) else Arrangement.Top,
                modifier = if (showTempMailInboxDialog) {
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                } else {
                    Modifier.fillMaxSize()
                }
            ) {
                if (showTempMailInboxDialog) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.Email, contentDescription = null, tint = EmeraldShield)
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = "Hộp thư ${activeTempMailProvider.label}",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                                Text(
                                    text = "${activeTempMailProvider.baseUrl} • ${activePersona.email}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = EmeraldShield,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        IconButton(onClick = { vookMailWebView?.reload() }) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Làm mới ${activeTempMailProvider.label}",
                                tint = ElectricCyan
                            )
                        }
                        IconButton(onClick = { syncAndCloseTempMailDialog() }) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Đóng hộp thư",
                                tint = Color.White
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        FilledTonalButton(
                            onClick = {
                                configureAiPersonaAndNewMail(
                                    forceNewMail = true,
                                    regenerateAiPersona = true
                                )
                            },
                            enabled = !isConfiguringAiAndMail && !isAiRunning,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (isConfiguringAiAndMail) "Đang tạo..." else "Xoay Mail", maxLines = 1)
                        }
                        FilledTonalButton(
                            onClick = {
                                val vm = vookMailWebView ?: return@FilledTonalButton
                                scope.launch {
                                    val urlNow = vm.url.orEmpty()
                                    val detectedProvider = TempMailProvider.entries.firstOrNull {
                                        urlNow.contains(it.domain, ignoreCase = true)
                                    } ?: activeTempMailProvider
                                    val synced = IsolatedTempMailClient.syncLiveMailboxFromWebView(
                                        webView = vm,
                                        provider = detectedProvider,
                                        preferredLocalPart = activePersona.fullName,
                                        ensureOpenMail = true,
                                        timeoutMs = 6_500L
                                    )
                                    if (synced != null && synced.address.isNotBlank()) {
                                        activeTempMailProvider = synced.provider
                                        activePersona = activePersona.copy(email = synced.address)
                                        mailboxSession = synced
                                        isEmailLockedForSession = true
                                        aiStatusText = "Đã đồng bộ ${synced.provider.label} (đã mở mail): ${synced.address}"
                                        Toast.makeText(context, "Đã đồng bộ email: ${synced.address}", Toast.LENGTH_SHORT).show()
                                    } else {
                                        Toast.makeText(context, "Hãy tạo & bấm mở hộp thư ${detectedProvider.label} rồi bấm Đồng bộ lại.", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Đồng bộ", maxLines = 1)
                        }
                        Button(
                            onClick = { fetchAndFillOtpFromVookMail() },
                            enabled = !isFetchingOtp,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (isFetchingOtp) "Đang quét..." else "Điền OTP", maxLines = 1)
                        }
                    }
                }

                Surface(
                    shape = if (showTempMailInboxDialog) RoundedCornerShape(14.dp) else RoundedCornerShape(0.dp),
                    border = if (showTempMailInboxDialog) BorderStroke(1.dp, AiBannerBorder) else null,
                    modifier = if (showTempMailInboxDialog) {
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 320.dp, max = 420.dp)
                            .height(400.dp)
                    } else {
                        Modifier.fillMaxSize()
                    }
                ) {
                    val shouldMountVookMail = showTempMailInboxDialog ||
                        isFetchingOtp ||
                        isWaitingForOtpPoll ||
                        (linkedEmail.isBlank() && vookMailBootReady && (isConfiguringAiAndMail || isAiRunning || mailboxSession != null || hasResetVookMailStorage))

                    if (vookMailCrashExhausted) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxSize()
                                .background(SandboxDarkBgColor)
                                .padding(16.dp)
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.WarningAmber,
                                    contentDescription = null,
                                    tint = AmberCaution
                                )
                                Text(
                                    text = "Trình kết xuất ${activeTempMailProvider.label} đã giải phóng bộ nhớ",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = Color.White,
                                    textAlign = TextAlign.Center
                                )
                                Button(
                                    onClick = {
                                        vookMailCrashExhausted = false
                                        vookMailPendingRecover = false
                                        vookMailRecoverCount = 0
                                        vookMailInstanceNonce++
                                    }
                                ) {
                                    Text("Khôi phục ${activeTempMailProvider.label}")
                                }
                            }
                        }
                    } else if (shouldMountVookMail && !vookMailPendingRecover) {
                        key(vookMailInstanceNonce) {
                            AndroidView(
                                factory = { ctx ->
                                    WebView(ctx).apply {
                                        layoutParams = ViewGroup.LayoutParams(
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                            ViewGroup.LayoutParams.MATCH_PARENT
                                        )
                                        WebViewStabilityHelper.applySafeWebViewLayer(
                                            webView = this,
                                            forceSoftware = vookMailRecoverCount > 0,
                                            isOffscreenOrHidden = !showTempMailInboxDialog
                                        )
                                        // Keep IMPORTANT priority in sync with the main WebView so Android/Chromium
                                        // never kills the shared renderer process via RENDERER_PRIORITY_WAIVED (code -1)
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                            setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
                                        }
                                        settings.apply {
                                            javaScriptEnabled = true
                                            domStorageEnabled = true
                                            databaseEnabled = true
                                            useWideViewPort = true
                                            loadWithOverviewMode = true
                                            loadsImagesAutomatically = false
                                            blockNetworkImage = true
                                            javaScriptCanOpenWindowsAutomatically = false
                                            setSupportMultipleWindows(false)
                                            mediaPlaybackRequiresUserGesture = true
                                            cacheMode = WebSettings.LOAD_DEFAULT
                                        }
                                        CookieManager.getInstance().setAcceptCookie(true)
                                        val resetVookMailOnLaunch = !hasResetVookMailStorage &&
                                            linkedEmail.isBlank() &&
                                            mailboxSession?.isLiveVerified != true &&
                                            vookMailInstanceNonce == 0
                                        if (resetVookMailOnLaunch) {
                                            IsolatedTempMailClient.clearTempMailCookies(activeTempMailProvider)
                                            hasResetVookMailStorage = true
                                        }
                                        var needsInitialStorageReset = resetVookMailOnLaunch
                                        webViewClient = object : WebViewClient() {
                                            override fun shouldInterceptRequest(
                                                view: WebView?,
                                                request: WebResourceRequest?
                                            ): WebResourceResponse? {
                                                val reqUrl = request?.url?.toString()
                                                return if (IsolatedTempMailClient.shouldBlockAdOrHeavyThirdPartyResource(reqUrl)) {
                                                    IsolatedTempMailClient.buildEmptyBlockedResourceResponse()
                                                } else {
                                                    super.shouldInterceptRequest(view, request)
                                                }
                                            }

                                            override fun onPageFinished(view: WebView?, url: String?) {
                                                super.onPageFinished(view, url)
                                                val wv = view ?: return
                                                if (wv.tag == WEBVIEW_DESTROYED_TAG || vookMailWebView !== wv) return
                                                if (needsInitialStorageReset) {
                                                    needsInitialStorageReset = false
                                                    hasResetVookMailStorage = true
                                                    wv.evaluateJavascript(
                                                        "(function(){try{localStorage.clear();sessionStorage.clear();}catch(e){} return true;})();"
                                                    ) {
                                                        if (wv.tag != WEBVIEW_DESTROYED_TAG && vookMailWebView === wv) {
                                                            wv.loadUrl(activeTempMailProvider.baseUrl)
                                                        }
                                                    }
                                                    return
                                                }
                                                vookMailPageLoadSeq++
                                                val extractAndSync = {
                                                    if (wv.tag != WEBVIEW_DESTROYED_TAG && vookMailWebView === wv && linkedEmail.isBlank()) {
                                                        val loadedProvider = TempMailProvider.entries.firstOrNull {
                                                            url.orEmpty().contains(it.domain, ignoreCase = true)
                                                        } ?: activeTempMailProvider
                                                        if (!isEmailLockedForSession && mailboxSession?.isLiveVerified != true) {
                                                            wv.evaluateJavascript(IsolatedTempMailClient.buildExtractTempMailJs()) { raw ->
                                                                val (email, _) = IsolatedTempMailClient.parseExtractVookMailResult(raw.orEmpty())
                                                                if (email.isNotBlank() && linkedEmail.isBlank() && !isEmailLockedForSession && mailboxSession?.isLiveVerified != true) {
                                                                    activeTempMailProvider = loadedProvider
                                                                    activePersona = activePersona.copy(email = email)
                                                                    mailboxSession = TempMailboxSession(
                                                                        address = email,
                                                                        inboxUrl = loadedProvider.baseUrl,
                                                                        provider = loadedProvider,
                                                                        isLiveVerified = true
                                                                    )
                                                                    isEmailLockedForSession = true
                                                                    runCatching { CookieManager.getInstance().flush() }
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                                extractAndSync()
                                                wv.postDelayed({ extractAndSync() }, 950L)
                                                wv.postDelayed({ extractAndSync() }, 2100L)
                                            }

                                            override fun onReceivedError(
                                                view: WebView?,
                                                request: WebResourceRequest?,
                                                error: WebResourceError?
                                            ) {
                                                // Ignore subframe / ad-network errors cleanly
                                            }

                                            override fun onReceivedSslError(
                                                view: WebView?,
                                                handler: SslErrorHandler?,
                                                error: SslError?
                                            ) {
                                                handler?.cancel()
                                            }

                                            override fun onRenderProcessGone(
                                                view: WebView?,
                                                detail: RenderProcessGoneDetail?
                                            ): Boolean {
                                                if (vookMailWebView === view) {
                                                    vookMailWebView = null
                                                }
                                                safeDestroyWebView(view)
                                                if (vookMailRecoverCount < 3) {
                                                    vookMailRecoverCount++
                                                    vookMailPendingRecover = true
                                                } else {
                                                    vookMailCrashExhausted = true
                                                }
                                                return true
                                            }
                                        }
                                        vookMailWebView = this
                                        loadUrl(activeTempMailProvider.baseUrl)
                                    }
                                },
                                update = { wv ->
                                    WebViewStabilityHelper.applySafeWebViewLayer(
                                        webView = wv,
                                        forceSoftware = vookMailRecoverCount > 0,
                                        isOffscreenOrHidden = !showTempMailInboxDialog
                                    )
                                },
                                onRelease = { wv ->
                                    if (vookMailWebView === wv) {
                                        vookMailWebView = null
                                    }
                                    safeDestroyWebView(wv)
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TelemetryMiniPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    tint: Color
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = tint.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.3f))
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(13.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = tint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CopyCredentialChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = AiChipBg,
        border = BorderStroke(1.dp, Color(0xFF28754A)),
        modifier = Modifier
            .height(38.dp)
            .clickable(onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = "Sao chép",
                tint = ElectricCyan,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
