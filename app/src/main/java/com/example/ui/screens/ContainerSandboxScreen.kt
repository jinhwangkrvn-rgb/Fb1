package com.example.ui.screens

import android.annotation.SuppressLint
import android.widget.Toast
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.accounts.FacebookAccountCodec
import com.example.data.local.ClonedAppWithProfiles
import com.example.data.local.ContainerProfileEntity
import com.example.data.local.FacebookAccountEntity
import com.example.model.UserAgentPreset
import com.example.ui.components.ProfilePinUnlockDialog
import com.example.ui.components.StatusPill
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.EmeraldShield
import com.example.vpn.VpnConnectionPhase
import com.example.vpn.VpnTunnelState
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Stop
import androidx.compose.runtime.rememberCoroutineScope
import com.example.data.ai.AutoFillCapability
import com.example.data.ai.AutoFillPolicyHelper
import com.example.data.local.PrismVaultDatabase
import com.example.isolation.AiAutomationHost
import com.example.isolation.CustomAiAgentConfig
import com.example.isolation.IsolatedAiAutomationExecutor
import com.example.isolation.IsolatedAiPersona
import com.example.isolation.IsolatedAiPersonaEngine
import com.example.isolation.SwarmAgentRole
import com.example.isolation.TempMailboxSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private const val DOCK_DARK_BG_INT = 0xFF090D16.toInt()
private val DockDarkBgColor = Color(0xFF090D16)

private fun safeDestroyDockWebView(wv: WebView?) {
    com.example.isolation.WebViewStabilityHelper.safeDestroyWebView(wv)
}

private class DockWebViewHolder {
    var instance: WebView? = null
    var lastLoadedProfileKey: String? = null
    var retriedNetworkChange: Boolean = false
    var documentStartScriptHandler: androidx.webkit.ScriptHandler? = null
}

private data class QuickDockTarget(
    val appId: String,
    val appName: String,
    val profile: ContainerProfileEntity
)

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ContainerSandboxScreen(
    appWithProfiles: ClonedAppWithProfiles?,
    allSpaceApps: List<ClonedAppWithProfiles> = emptyList(),
    initialProfileId: String,
    vpnTunnelState: VpnTunnelState,
    lastSwitchLatencyMs: Long?,
    spaceVpnIp: String? = null,
    spaceVpnCountry: String? = null,
    spaceVpnCountryShort: String? = null,
    spaceGeoSyncEnabled: Boolean = true,
    spaceGeoCountryCode: String = "AUTO",
    onSwitchProfile: (profileId: String) -> Unit,
    onJumpToAccountInSpace: (appId: String, profileId: String) -> Unit = { _, _ -> },
    onVerifyProfilePin: (ContainerProfileEntity, String) -> Boolean = { _, _ -> true },
    onToggleUserAgentPreset: (ContainerProfileEntity, UserAgentPreset) -> Unit = { _, _ -> },
    onUpdateHardening: (ContainerProfileEntity) -> Unit = {},
    onSmartRotateDevice: (ContainerProfileEntity) -> Unit = {},
    onClearCacheOnly: (appId: String, profileId: String) -> Unit = { _, _ -> },
    onSnapshotCookies: (appId: String, profileId: String, url: String) -> Unit,
    onWipeProfileOnExit: (appId: String, profileId: String) -> Unit,
    onConnectVpn: (ContainerProfileEntity) -> Unit,
    linkedFacebookAccount: FacebookAccountEntity? = null,
    onAutoCreateAiAccount: (
        appId: String,
        profileId: String,
        spaceId: String,
        onSuccess: (FacebookAccountEntity) -> Unit,
        onError: (String) -> Unit
    ) -> Unit = { _, _, _, _, _ -> },
    onBack: () -> Unit
) {
    val context = LocalContext.current
    if (appWithProfiles == null) {
        BackHandler(onBack = onBack)
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .background(DockDarkBgColor)
        ) {
            Text("Container không tồn tại.")
        }
        return
    }

    val app = appWithProfiles.app
    val activeProfile = appWithProfiles.profiles.firstOrNull { it.profileId == app.activeProfileId }
        ?: appWithProfiles.profiles.firstOrNull { it.profileId == initialProfileId }
        ?: appWithProfiles.profiles.firstOrNull()

    if (activeProfile == null) {
        BackHandler(onBack = onBack)
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .background(DockDarkBgColor)
                .padding(24.dp)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CircularProgressIndicator(color = EmeraldShield)
                Text("Đang chuẩn bị phân vùng hồ sơ cho ${app.displayName}...")
                OutlinedButton(onClick = onBack) { Text("Quay lại") }
            }
        }
        return
    }

    val isFacebookApp = remember(app.packageName, app.blueprintKey, app.displayName, app.launchUrl) {
        com.example.data.accounts.FacebookAccountCodec.isFacebookApp(app.packageName, app.blueprintKey, app.displayName) ||
            com.example.isolation.ShieldInjectionEngine.isFacebookUrl(app.launchUrl)
    }

    val sanitizedLaunchUrl = remember(app.launchUrl, isFacebookApp) {
        val base = com.example.isolation.ShieldInjectionEngine.sanitizeLaunchUrl(app.launchUrl)
        if (isFacebookApp) {
            com.example.isolation.ShieldInjectionEngine.enforceFacebookEnglishUrl(base)
        } else {
            base
        }
    }

    // Isolate CookieManager + WebStorage synchronously before WebView loads this container
    remember(app.appId, activeProfile.profileId) {
        val pm = com.example.data.partition.ContainerPartitionManager(context)
        pm.clearWebViewCookiesAndStorageSync()
        pm.hydrateCookiesSync(
            appId = app.appId,
            profileId = activeProfile.profileId,
            fallbackUrl = sanitizedLaunchUrl,
            extraLinkedCookie = linkedFacebookAccount?.cookieString.orEmpty()
        )
        true
    }

    var showProfileSwitcher by remember { mutableStateOf(false) }
    var showShieldDeviceSheet by remember { mutableStateOf(false) }
    var showAiAgentSandboxSheet by remember { mutableStateOf(false) }
    var isAiCreatingAccount by remember { mutableStateOf(false) }
    val dockScope = rememberCoroutineScope()
    var dockAiJob by remember { mutableStateOf<Job?>(null) }
    var isDockAiRunning by remember { mutableStateOf(false) }
    var dockAiStatusText by remember { mutableStateOf("") }
    var dockActivePersona by remember(activeProfile.profileId) {
        mutableStateOf(IsolatedAiPersonaEngine.generateLocalFallbackPersona())
    }
    var dockAgentPool by remember { mutableStateOf<List<CustomAiAgentConfig>>(emptyList()) }
    var dockPrimaryAgent by remember {
        mutableStateOf(CustomAiAgentConfig())
    }
    var dockExecutingAgent by remember { mutableStateOf(dockPrimaryAgent) }
    var dockExecutingRoleLabel by remember { mutableStateOf(AutoFillCapability.PERSONA.label) }
    var dockSwarmAgent by remember { mutableStateOf(SwarmAgentRole.DOM_FORM) }
    var dockIsEmailLocked by remember(activeProfile.profileId) { mutableStateOf(false) }
    DisposableEffect(Unit) {
        onDispose {
            dockAiJob?.cancel()
        }
    }
    var lastCreatedAccountInDock by remember(activeProfile.profileId) {
        mutableStateOf<FacebookAccountEntity?>(null)
    }
    val effectiveLinkedAccount = linkedFacebookAccount ?: lastCreatedAccountInDock
    var isPageLoading by remember { mutableStateOf(true) }
    var loadProgress by remember { mutableIntStateOf(5) }
    var hasFirstPaint by remember { mutableStateOf(false) }
    var pageError by remember { mutableStateOf<String?>(null) }
    var currentUrl by remember(app.appId) { mutableStateOf(sanitizedLaunchUrl) }
    var showEditUrlDialog by remember { mutableStateOf(false) }
    var editableUrlInput by remember(currentUrl) { mutableStateOf(currentUrl) }
    val webViewHolder = remember { DockWebViewHolder() }
    var rendererCrashDetected by remember { mutableStateOf(false) }
    var dockRendererRecoverCount by remember { mutableIntStateOf(0) }
    var dockRendererPendingRecover by remember { mutableStateOf(false) }
    var webViewInstanceNonce by remember { mutableIntStateOf(0) }

    LaunchedEffect(dockRendererPendingRecover) {
        if (dockRendererPendingRecover) {
            delay(450L)
            dockRendererPendingRecover = false
            rendererCrashDetected = false
            webViewInstanceNonce++
        }
    }
    var isDesktopUa by remember(activeProfile.profileId, activeProfile.userAgentPreset) {
        mutableStateOf(activeProfile.userAgentPreset == UserAgentPreset.DESKTOP_LINUX_ISOLATED.name)
    }
    val effectivePreset = remember(activeProfile.userAgentPreset, isDesktopUa) {
        com.example.isolation.ShieldInjectionEngine.resolveUserAgent(activeProfile.userAgentPreset, isDesktopUa)
    }

    val effectiveVpnIp = activeProfile.boundVpnIp ?: spaceVpnIp ?: vpnTunnelState.serverIp
    val effectiveVpnCountry = activeProfile.boundVpnCountry ?: spaceVpnCountry
    val effectiveVpnCountryShort = activeProfile.boundVpnCountryShort ?: spaceVpnCountryShort
    val effectiveGeoSyncEnabled = activeProfile.geoLocaleSyncEnabled && spaceGeoSyncEnabled
    val effectiveGeoCountryCode = if (activeProfile.geoCountryCode != "AUTO") activeProfile.geoCountryCode else spaceGeoCountryCode

    val geoReport = remember(
        effectiveGeoSyncEnabled,
        effectiveGeoCountryCode,
        effectiveVpnIp,
        effectiveVpnCountryShort,
        effectiveVpnCountry,
        app.appId,
        activeProfile.profileId
    ) {
        com.example.isolation.GeoLocaleSyncEngine.evaluateConsistency(
            geoLocaleSyncEnabled = effectiveGeoSyncEnabled,
            configuredCountryCode = effectiveGeoCountryCode,
            vpnIp = effectiveVpnIp,
            vpnCountryShort = effectiveVpnCountryShort,
            vpnCountryLong = effectiveVpnCountry,
            containerSalt = "${app.appId}_${activeProfile.profileId}"
        )
    }
    val activeGeoProfile = if (effectiveGeoSyncEnabled) geoReport.profile else null

    // Per-clone PIN prompt when jumping to a PIN-locked account from the Quick Dock
    var pendingPinDockTarget by remember { mutableStateOf<QuickDockTarget?>(null) }
    var dockPinError by remember { mutableStateOf<String?>(null) }

    // Standard Android File / Photo Upload Callback
    var pendingFileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    val fileChooserLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        pendingFileCallback?.onReceiveValue(uris.toTypedArray())
        pendingFileCallback = null
    }

    val dockAccounts = remember(appWithProfiles, allSpaceApps) {
        val pool = if (allSpaceApps.isNotEmpty()) allSpaceApps else listOf(appWithProfiles)
        pool.flatMap { item ->
            item.profiles.map { prof ->
                QuickDockTarget(
                    appId = item.app.appId,
                    appName = item.app.displayName,
                    profile = prof
                )
            }
        }
    }

    val handleExit: () -> Unit = {
        pendingFileCallback?.onReceiveValue(null)
        pendingFileCallback = null
        if (activeProfile.autoWipeOnExit) {
            onWipeProfileOnExit(app.appId, activeProfile.profileId)
        } else {
            onSnapshotCookies(app.appId, activeProfile.profileId, app.launchUrl)
        }
        onBack()
    }

    BackHandler {
        val wv = webViewHolder.instance
        if (!rendererCrashDetected && wv != null && wv.canGoBack()) {
            pageError = null
            wv.goBack()
        } else {
            handleExit()
        }
    }

    DisposableEffect(app.appId, activeProfile.profileId) {
        onDispose {
            pendingFileCallback?.onReceiveValue(null)
            pendingFileCallback = null
            if (activeProfile.autoWipeOnExit) {
                onWipeProfileOnExit(app.appId, activeProfile.profileId)
            } else {
                onSnapshotCookies(app.appId, activeProfile.profileId, app.launchUrl)
            }
        }
    }

    // Update WebView seamlessly when switching profile, app, Shield, Geo-Locale, or Latest-Android Device Preset
    val profileConfigKey = "${app.appId}_${activeProfile.profileId}_${effectivePreset.name}_${activeProfile.blockThirdPartyCookies}_${activeProfile.blockWebRtcLeak}_${activeProfile.dnsShieldEnabled}_${activeProfile.fingerprintShieldEnabled}_${effectiveGeoSyncEnabled}_${effectiveGeoCountryCode}_${effectiveVpnCountryShort.orEmpty()}"
    LaunchedEffect(profileConfigKey) {
        val wv = webViewHolder.instance ?: return@LaunchedEffect
        val prev = webViewHolder.lastLoadedProfileKey
        if (prev == null) {
            webViewHolder.lastLoadedProfileKey = profileConfigKey
            return@LaunchedEffect
        }
        if (prev != profileConfigKey) {
            webViewHolder.lastLoadedProfileKey = profileConfigKey
            pageError = null
            isPageLoading = true
            val isFbPage = isFacebookApp || com.example.isolation.ShieldInjectionEngine.isFacebookUrl(sanitizedLaunchUrl)
            webViewHolder.documentStartScriptHandler = com.example.isolation.ShieldInjectionEngine.configureRealDeviceWebView(
                webView = wv,
                preset = effectivePreset,
                blockWebRtcLeak = activeProfile.blockWebRtcLeak,
                dnsShieldEnabled = activeProfile.dnsShieldEnabled,
                fingerprintShieldEnabled = activeProfile.fingerprintShieldEnabled,
                containerSalt = "${app.appId}_${activeProfile.profileId}",
                geoProfile = activeGeoProfile,
                forceEnglishLanguage = isFbPage,
                vpnIp = effectiveVpnIp,
                previousScriptHandler = webViewHolder.documentStartScriptHandler
            )
            CookieManager.getInstance().setAcceptThirdPartyCookies(
                wv,
                com.example.isolation.ShieldInjectionEngine.resolveAcceptThirdPartyCookies(
                    isFacebookApp,
                    activeProfile.blockThirdPartyCookies
                )
            )
            if (isFbPage) {
                com.example.isolation.ShieldInjectionEngine.enforceFacebookEnglishCookies()
            }
            val script = com.example.isolation.ShieldInjectionEngine.buildShieldSpoofScript(
                preset = effectivePreset,
                blockWebRtcLeak = activeProfile.blockWebRtcLeak,
                dnsShieldEnabled = activeProfile.dnsShieldEnabled,
                fingerprintShieldEnabled = activeProfile.fingerprintShieldEnabled,
                containerSalt = "${app.appId}_${activeProfile.profileId}",
                geoProfile = activeGeoProfile,
                forceEnglishLanguage = isFbPage,
                vpnIp = effectiveVpnIp,
                runtimeDefaultUa = com.example.isolation.ShieldInjectionEngine.getSafeSystemDefaultUserAgent(wv.context)
            )
            wv.evaluateJavascript(script, null)
            val headers = com.example.isolation.ShieldInjectionEngine.buildAcceptLanguageHeaders(
                geoProfile = activeGeoProfile,
                forceEnglish = isFbPage
            )
            if (headers.isNotEmpty()) {
                wv.loadUrl(sanitizedLaunchUrl, headers)
            } else {
                wv.loadUrl(sanitizedLaunchUrl)
            }
        }
    }

    if (showEditUrlDialog) {
        AlertDialog(
            onDismissRequest = { showEditUrlDialog = false },
            title = { Text("Mở địa chỉ Web trong Dock") },
            text = {
                OutlinedTextField(
                    value = editableUrlInput,
                    onValueChange = { editableUrlInput = it },
                    label = { Text("URL (VD: m.facebook.com, chat.zalo.me)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    val rawSanitized = com.example.isolation.ShieldInjectionEngine.sanitizeLaunchUrl(editableUrlInput)
                    val isFbTarget = isFacebookApp || com.example.isolation.ShieldInjectionEngine.isFacebookUrl(rawSanitized)
                    val sanitized = if (isFbTarget) {
                        com.example.isolation.ShieldInjectionEngine.enforceFacebookEnglishUrl(rawSanitized)
                    } else {
                        rawSanitized
                    }
                    if (isFbTarget) {
                        com.example.isolation.ShieldInjectionEngine.enforceFacebookEnglishCookies()
                    }
                    showEditUrlDialog = false
                    pageError = null
                    isPageLoading = true
                    hasFirstPaint = false
                    currentUrl = sanitized
                    webViewHolder.retriedNetworkChange = false
                    val headers = com.example.isolation.ShieldInjectionEngine.buildAcceptLanguageHeaders(
                        geoProfile = activeGeoProfile,
                        forceEnglish = isFbTarget
                    )
                    webViewHolder.instance?.loadUrl(sanitized, headers)
                }) {
                    Text("Truy cập")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditUrlDialog = false }) {
                    Text("Hủy")
                }
            }
        )
    }

    fun selectDockTarget(target: QuickDockTarget) {
        if (target.appId == app.appId && target.profile.profileId == activeProfile.profileId) return
        if (!target.profile.pinHash.isNullOrBlank()) {
            dockPinError = null
            pendingPinDockTarget = target
            return
        }
        if (target.appId == app.appId) {
            onSwitchProfile(target.profile.profileId)
        } else {
            onSnapshotCookies(app.appId, activeProfile.profileId, app.launchUrl)
            onJumpToAccountInSpace(target.appId, target.profile.profileId)
        }
    }

    pendingPinDockTarget?.let { target ->
        ProfilePinUnlockDialog(
            appName = target.appName,
            profile = target.profile,
            errorMessage = dockPinError,
            onDismiss = {
                pendingPinDockTarget = null
                dockPinError = null
            },
            onSubmitPin = { attempt ->
                if (onVerifyProfilePin(target.profile, attempt)) {
                    pendingPinDockTarget = null
                    dockPinError = null
                    if (target.appId == app.appId) {
                        onSwitchProfile(target.profile.profileId)
                    } else {
                        onSnapshotCookies(app.appId, activeProfile.profileId, app.launchUrl)
                        onJumpToAccountInSpace(target.appId, target.profile.profileId)
                    }
                } else {
                    dockPinError = "Mã PIN riêng không đúng."
                }
            }
        )
    }

    if (showShieldDeviceSheet) {
        ModalBottomSheet(onDismissRequest = { showShieldDeviceSheet = false }) {
            com.example.ui.components.SandboxShieldDeviceSheetContent(
                activePreset = effectivePreset,
                isDesktopMode = isDesktopUa,
                blockThirdPartyCookies = activeProfile.blockThirdPartyCookies,
                blockWebRtcLeak = activeProfile.blockWebRtcLeak,
                dnsShieldEnabled = activeProfile.dnsShieldEnabled,
                fingerprintShieldEnabled = activeProfile.fingerprintShieldEnabled,
                geoLocaleSyncEnabled = effectiveGeoSyncEnabled,
                geoCountryCode = effectiveGeoCountryCode,
                geoReport = geoReport,
                containerSalt = "${app.appId}_${activeProfile.profileId}",
                vpnIp = effectiveVpnIp,
                onSmartRotateDevice = {
                    isDesktopUa = false
                    onSmartRotateDevice(activeProfile)
                },
                onSelectPreset = { preset ->
                    isDesktopUa = preset.isDesktop
                    onToggleUserAgentPreset(activeProfile, preset)
                },
                onToggle3pCookies = {
                    onUpdateHardening(activeProfile.copy(blockThirdPartyCookies = it))
                },
                onToggleWebRtc = {
                    onUpdateHardening(activeProfile.copy(blockWebRtcLeak = it))
                },
                onToggleDnsShield = {
                    onUpdateHardening(activeProfile.copy(dnsShieldEnabled = it))
                },
                onToggleFingerprintShield = {
                    onUpdateHardening(activeProfile.copy(fingerprintShieldEnabled = it))
                },
                onToggleGeoSync = {
                    onUpdateHardening(activeProfile.copy(geoLocaleSyncEnabled = it))
                },
                onSelectGeoCountry = { code ->
                    onUpdateHardening(
                        activeProfile.copy(
                            geoLocaleSyncEnabled = true,
                            geoCountryCode = code
                        )
                    )
                },
                onSyncGeoToVpn = {
                    onUpdateHardening(
                        activeProfile.copy(
                            geoLocaleSyncEnabled = true,
                            geoCountryCode = "AUTO"
                        )
                    )
                },
                onClose = { showShieldDeviceSheet = false }
            )
        }
    }

    if (showProfileSwitcher) {
        ModalBottomSheet(onDismissRequest = { showProfileSwitcher = false }) {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .navigationBarsPadding()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Chuyển đổi Tài khoản Tức thì",
                        style = MaterialTheme.typography.titleLarge
                    )
                    if (lastSwitchLatencyMs != null) {
                        StatusPill(label = "${lastSwitchLatencyMs}ms", accentColor = EmeraldShield)
                    }
                }
                Text(
                    text = "Nhảy nhanh giữa các tài khoản trong Không gian với Cookie Jar cô lập hoàn toàn.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                dockAccounts.forEach { target ->
                    val profile = target.profile
                    val isCurrent = target.appId == app.appId && profile.profileId == activeProfile.profileId
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (isCurrent) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        },
                        border = BorderStroke(
                            1.dp,
                            if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showProfileSwitcher = false
                                selectDockTarget(target)
                            }
                            .testTag("in_sandbox_switch_${profile.profileId}")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.padding(14.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Box(
                                    modifier = Modifier
                                        .size(12.dp)
                                        .clip(CircleShape)
                                        .background(Color(profile.avatarColorHex))
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = "${target.appName} • ${profile.profileName}",
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Text(
                                        text = "[${profile.categoryLabel}] • ${profile.aliasHandle} • ${profile.boundVpnCountry ?: "Local"}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (isCurrent) {
                                Icon(Icons.Default.Check, contentDescription = "Đang bật", tint = EmeraldShield)
                            } else if (!profile.pinHash.isNullOrBlank()) {
                                Icon(Icons.Default.Lock, contentDescription = "Khóa PIN", tint = ElectricViolet)
                            } else {
                                Icon(Icons.Default.SwapHoriz, contentDescription = "Chuyển sang", tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DockDarkBgColor)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Security HUD Header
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
                        .padding(horizontal = 4.dp, vertical = 6.dp)
                ) {
                    IconButton(
                        onClick = handleExit,
                        modifier = Modifier.testTag("sandbox_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Thoát Sandbox")
                    }

                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { showProfileSwitcher = true }
                            .testTag("sandbox_profile_switcher_pill")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${app.displayName} • ${activeProfile.profileName}",
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = currentUrl,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                Icons.Default.SwapHoriz,
                                contentDescription = "Đổi hồ sơ ngay",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    // Shield + Smart Latest Android Device Picker
                    IconButton(
                        onClick = { showShieldDeviceSheet = true },
                        modifier = Modifier.testTag("sandbox_open_shield_device_sheet")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shield,
                            contentDescription = "Shield & Đổi Thiết bị Thông minh",
                            tint = EmeraldShield
                        )
                    }

                    // AI Agent Assistant for Facebook Clone Sandbox
                    IconButton(
                        onClick = { showAiAgentSandboxSheet = true },
                        modifier = Modifier.testTag("sandbox_open_ai_agent_sheet")
                    ) {
                        Icon(
                            imageVector = Icons.Default.SmartToy,
                            contentDescription = "AI Agent Tự động hóa Facebook",
                            tint = ElectricViolet
                        )
                    }

                    // 1-Tap PC Desktop UA / Mobile UA Switcher (for Zalo Web / WhatsApp Web QR login)
                    IconButton(
                        onClick = {
                            val nextDesktop = !isDesktopUa
                            isDesktopUa = nextDesktop
                            val nextPreset = if (nextDesktop) {
                                UserAgentPreset.DESKTOP_LINUX_ISOLATED
                            } else {
                                UserAgentPreset.pickForSpaceSlot(app.isolatedSlotIndex)
                            }
                            onToggleUserAgentPreset(activeProfile, nextPreset)
                        },
                        modifier = Modifier.testTag("sandbox_toggle_desktop_ua")
                    ) {
                        Icon(
                            imageVector = if (isDesktopUa) Icons.Default.Computer else Icons.Default.PhoneAndroid,
                            contentDescription = if (isDesktopUa) "Đang bật Giao diện PC Desktop" else "Chuyển Giao diện Máy tính (QR)",
                            tint = if (isDesktopUa) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    IconButton(onClick = {
                        pageError = null
                        isPageLoading = true
                        webViewHolder.retriedNetworkChange = false
                        if (rendererCrashDetected) {
                            rendererCrashDetected = false
                            hasFirstPaint = false
                            webViewInstanceNonce++
                        } else {
                            webViewHolder.instance?.reload()
                                ?: run {
                                    hasFirstPaint = false
                                    webViewInstanceNonce++
                                }
                        }
                    }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Tải lại trang")
                    }

                    // 1-Tap Cache Cleanup WITHOUT losing login sessions
                    IconButton(
                        onClick = {
                            webViewHolder.instance?.clearCache(false)
                            onClearCacheOnly(app.appId, activeProfile.profileId)
                        },
                        modifier = Modifier.testTag("sandbox_clear_cache_keep_session")
                    ) {
                        Icon(
                            Icons.Default.CleaningServices,
                            contentDescription = "Dọn Cache (Giữ đăng nhập)",
                            tint = ElectricViolet
                        )
                    }
                }

                // Quick Account Switcher Dock (Thanh dock chuyển đổi tài khoản tức thì)
                if (dockAccounts.size > 1) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .testTag("quick_account_switcher_dock")
                    ) {
                        items(dockAccounts, key = { "${it.appId}_${it.profile.profileId}" }) { target ->
                            val isSelected = target.appId == app.appId && target.profile.profileId == activeProfile.profileId
                            FilterChip(
                                selected = isSelected,
                                onClick = { selectDockTarget(target) },
                                leadingIcon = {
                                    if (!target.profile.pinHash.isNullOrBlank()) {
                                        Icon(
                                            imageVector = Icons.Default.Lock,
                                            contentDescription = null,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(Color(target.profile.avatarColorHex))
                                        )
                                    }
                                },
                                label = {
                                    Text(
                                        text = "${target.appName}: ${target.profile.profileName}",
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer
                                )
                            )
                        }
                    }
                }

                val vpnConnected = vpnTunnelState.phase == VpnConnectionPhase.CONNECTED
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            if (vpnConnected) EmeraldShield.copy(alpha = 0.14f)
                            else MaterialTheme.colorScheme.surfaceContainerLow
                        )
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .weight(1f)
                            .clickable { showShieldDeviceSheet = true }
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shield,
                            contentDescription = null,
                            tint = if (vpnConnected) EmeraldShield else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        val shieldScore = listOf(
                            activeProfile.blockThirdPartyCookies,
                            activeProfile.blockWebRtcLeak,
                            activeProfile.dnsShieldEnabled,
                            activeProfile.fingerprintShieldEnabled
                        ).count { it }
                        val deviceLabel = "${effectivePreset.brand} ${effectivePreset.modelCode}"
                        val geoSummary = if (effectiveGeoSyncEnabled) {
                            "${geoReport.profile.timezoneId} • ${geoReport.profile.primaryLanguage}"
                        } else {
                            "GeoSync tắt"
                        }
                        val barColor = when {
                            geoReport.status == com.example.isolation.GeoConsistencyStatus.COUNTRY_MISMATCH -> AmberCaution
                            vpnConnected -> EmeraldShield
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Text(
                            text = if (vpnConnected) {
                                "$deviceLabel • $geoSummary • IP ${vpnTunnelState.serverIp}"
                            } else {
                                activeProfile.boundVpnIp?.let { ip ->
                                    "$deviceLabel • $geoSummary • IP $ip (${activeProfile.boundVpnCountryShort ?: "VPN"})"
                                } ?: "$deviceLabel • $geoSummary • Shield $shieldScore/4"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = barColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (!vpnConnected && activeProfile.boundVpnIp != null) {
                        TextButton(
                            onClick = { onConnectVpn(activeProfile) },
                            modifier = Modifier.height(32.dp)
                        ) {
                            Text("Bật VPN", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }

                if (isPageLoading && !rendererCrashDetected && pageError == null) {
                    LinearProgressIndicator(
                        progress = { (loadProgress.coerceIn(5, 100) / 100f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(DockDarkBgColor)
        ) {
            if (!rendererCrashDetected && !dockRendererPendingRecover) {
                androidx.compose.runtime.key(webViewInstanceNonce) {
                    AndroidView(
                        factory = { ctx ->
                            WebView(ctx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                setBackgroundColor(DOCK_DARK_BG_INT)
                                com.example.isolation.WebViewStabilityHelper.applySafeWebViewLayer(
                                    webView = this,
                                    forceSoftware = dockRendererRecoverCount > 0
                                )
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
                                }
                                webViewHolder.documentStartScriptHandler = com.example.isolation.ShieldInjectionEngine.configureRealDeviceWebView(
                                    webView = this,
                                    preset = effectivePreset,
                                    blockWebRtcLeak = activeProfile.blockWebRtcLeak,
                                    dnsShieldEnabled = activeProfile.dnsShieldEnabled,
                                    fingerprintShieldEnabled = activeProfile.fingerprintShieldEnabled,
                                    containerSalt = "${app.appId}_${activeProfile.profileId}",
                                    geoProfile = activeGeoProfile,
                                    forceEnglishLanguage = isFacebookApp || com.example.isolation.ShieldInjectionEngine.isFacebookUrl(currentUrl),
                                    vpnIp = effectiveVpnIp,
                                    previousScriptHandler = webViewHolder.documentStartScriptHandler
                                )

                                CookieManager.getInstance().setAcceptCookie(true)
                                CookieManager.getInstance().setAcceptThirdPartyCookies(
                                    this,
                                    com.example.isolation.ShieldInjectionEngine.resolveAcceptThirdPartyCookies(
                                        isFacebookApp,
                                        activeProfile.blockThirdPartyCookies
                                    )
                                )

                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        loadProgress = newProgress
                                        if (newProgress >= 85) {
                                            hasFirstPaint = true
                                        }
                                        if (newProgress >= 100) {
                                            isPageLoading = false
                                        }
                                    }

                                    override fun onShowFileChooser(
                                        webView: WebView?,
                                        filePathCallback: ValueCallback<Array<Uri>>?,
                                        fileChooserParams: FileChooserParams?
                                    ): Boolean {
                                        pendingFileCallback?.onReceiveValue(null)
                                        pendingFileCallback = filePathCallback
                                        val mimeTypes = fileChooserParams?.acceptTypes
                                            ?.filter { it.isNotBlank() }
                                            ?.toTypedArray()
                                            ?.takeIf { it.isNotEmpty() }
                                            ?: arrayOf("image/*", "video/*", "*/*")
                                        return try {
                                            fileChooserLauncher.launch(mimeTypes)
                                            true
                                        } catch (_: Exception) {
                                            pendingFileCallback?.onReceiveValue(null)
                                            pendingFileCallback = null
                                            false
                                        }
                                    }
                                }
                                var lastEnforcedFbLocaleUrl = ""
                                var needsInitialDockDomReset = true
                                webViewClient = object : WebViewClient() {
                                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                        isPageLoading = true
                                        pageError = null
                                        if (url != null && url != "about:blank") currentUrl = url
                                        if (needsInitialDockDomReset) {
                                            needsInitialDockDomReset = false
                                            view?.evaluateJavascript(
                                                com.example.data.partition.ContainerPartitionManager(ctx).buildDomStorageClearJs(),
                                                null
                                            )
                                        }
                                        val isFbPage = isFacebookApp || com.example.isolation.ShieldInjectionEngine.isFacebookUrl(url)
                                        if (isFbPage) {
                                            com.example.isolation.ShieldInjectionEngine.enforceFacebookEnglishCookies()
                                        }
                                        val earlyScript = com.example.isolation.ShieldInjectionEngine.buildShieldSpoofScript(
                                            preset = effectivePreset,
                                            blockWebRtcLeak = activeProfile.blockWebRtcLeak,
                                            dnsShieldEnabled = activeProfile.dnsShieldEnabled,
                                            fingerprintShieldEnabled = activeProfile.fingerprintShieldEnabled,
                                            containerSalt = "${app.appId}_${activeProfile.profileId}",
                                            geoProfile = activeGeoProfile,
                                            forceEnglishLanguage = isFbPage,
                                            vpnIp = effectiveVpnIp,
                                            runtimeDefaultUa = view?.context?.let { com.example.isolation.ShieldInjectionEngine.getSafeSystemDefaultUserAgent(it) }
                                        )
                                        view?.evaluateJavascript(earlyScript, null)
                                        if (isFbPage) {
                                            view?.evaluateJavascript(com.example.isolation.IsolatedAiPersonaEngine.buildForceEnglishJs(), null)
                                        }
                                    }

                                    override fun onPageCommitVisible(view: WebView?, url: String?) {
                                        hasFirstPaint = true
                                        isPageLoading = false
                                        if (url != null && url != "about:blank") currentUrl = url
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        hasFirstPaint = true
                                        isPageLoading = false
                                        if (url != null && url != "about:blank") currentUrl = url
                                        val isFbPage = isFacebookApp || com.example.isolation.ShieldInjectionEngine.isFacebookUrl(url)
                                        if (isFbPage) {
                                            com.example.isolation.ShieldInjectionEngine.enforceFacebookEnglishCookies()
                                        }
                                        val script = com.example.isolation.ShieldInjectionEngine.buildShieldSpoofScript(
                                            preset = effectivePreset,
                                            blockWebRtcLeak = activeProfile.blockWebRtcLeak,
                                            dnsShieldEnabled = activeProfile.dnsShieldEnabled,
                                            fingerprintShieldEnabled = activeProfile.fingerprintShieldEnabled,
                                            containerSalt = "${app.appId}_${activeProfile.profileId}",
                                            geoProfile = activeGeoProfile,
                                            forceEnglishLanguage = isFbPage,
                                            vpnIp = effectiveVpnIp,
                                            runtimeDefaultUa = view?.context?.let { com.example.isolation.ShieldInjectionEngine.getSafeSystemDefaultUserAgent(it) }
                                        )
                                        view?.evaluateJavascript(script, null)
                                        if (isFbPage) {
                                            view?.evaluateJavascript(com.example.isolation.IsolatedAiPersonaEngine.buildForceEnglishJs(), null)
                                        }
                                        onSnapshotCookies(app.appId, activeProfile.profileId, currentUrl)
                                    }

                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?
                                    ): Boolean {
                                        val reqUrl = request?.url?.toString() ?: return false
                                        if (reqUrl.startsWith("http://", ignoreCase = true) ||
                                            reqUrl.startsWith("https://", ignoreCase = true) ||
                                            reqUrl.startsWith("about:blank", ignoreCase = true)
                                        ) {
                                            val isFbUrl = isFacebookApp || com.example.isolation.ShieldInjectionEngine.isFacebookUrl(reqUrl)
                                            if (isFbUrl && request?.isForMainFrame == true && request.method.equals("GET", ignoreCase = true)) {
                                                com.example.isolation.ShieldInjectionEngine.enforceFacebookEnglishCookies()
                                                val enOverrideUrl = com.example.isolation.ShieldInjectionEngine.shouldOverrideNavigationWithEnglishLocale(reqUrl)
                                                if (enOverrideUrl != null && enOverrideUrl != lastEnforcedFbLocaleUrl) {
                                                    lastEnforcedFbLocaleUrl = enOverrideUrl
                                                    currentUrl = enOverrideUrl
                                                    view?.loadUrl(enOverrideUrl, mapOf("Accept-Language" to "en-US,en;q=0.9"))
                                                    return true
                                                }
                                            }
                                            return false
                                        }
                                        val fallbackUrl = com.example.isolation.ShieldInjectionEngine.extractBrowserFallbackUrl(reqUrl)
                                        if (fallbackUrl != null) {
                                            val targetFallback = if (isFacebookApp || com.example.isolation.ShieldInjectionEngine.isFacebookUrl(fallbackUrl)) {
                                                com.example.isolation.ShieldInjectionEngine.enforceFacebookEnglishUrl(fallbackUrl)
                                            } else {
                                                fallbackUrl
                                            }
                                            currentUrl = targetFallback
                                            view?.loadUrl(targetFallback)
                                            return true
                                        }
                                        return true
                                    }

                                    override fun onReceivedError(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                        error: WebResourceError?
                                    ) {
                                        if (request?.isForMainFrame != true) return
                                        val code = error?.errorCode ?: -1
                                        val desc = error?.description?.toString().orEmpty()
                                        val failed = request.url?.toString() ?: currentUrl

                                        if ((code == -21 || desc.contains("ERR_NETWORK_CHANGED", ignoreCase = true)) &&
                                            !webViewHolder.retriedNetworkChange
                                        ) {
                                            webViewHolder.retriedNetworkChange = true
                                            view?.postDelayed({ view.loadUrl(failed) }, 450L)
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
                                        safeDestroyDockWebView(view)
                                        if (dockRendererRecoverCount < 2) {
                                            dockRendererRecoverCount++
                                            rendererCrashDetected = false
                                            dockRendererPendingRecover = true
                                        } else {
                                            rendererCrashDetected = true
                                        }
                                        return true
                                    }
                                }

                                runCatching { android.webkit.WebStorage.getInstance().deleteAllData() }
                                clearCache(false)
                                clearFormData()
                                val isFbInit = isFacebookApp || com.example.isolation.ShieldInjectionEngine.isFacebookUrl(currentUrl)
                                if (isFbInit) {
                                    com.example.isolation.ShieldInjectionEngine.enforceFacebookEnglishCookies()
                                }
                                webViewHolder.lastLoadedProfileKey = profileConfigKey
                                webViewHolder.instance = this
                                val initHeaders = com.example.isolation.ShieldInjectionEngine.buildAcceptLanguageHeaders(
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
                            safeDestroyDockWebView(wv)
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("sandbox_webview")
                    )
                }
            }

            if (!hasFirstPaint && pageError == null && !rendererCrashDetected) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(DockDarkBgColor)
                        .padding(24.dp)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(color = EmeraldShield)
                        Text(
                            text = "Đang tải ${app.displayName} • ${activeProfile.profileName}...",
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "${effectivePreset.brand} ${effectivePreset.modelCode} • $loadProgress%",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            if (pageError != null && !rendererCrashDetected) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(DockDarkBgColor)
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
                                text = "Không thể tải trang Web trong Dock",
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
                                    val fallback = com.example.isolation.ShieldInjectionEngine.DEFAULT_FALLBACK_URL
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
                                Text("Mở DuckDuckGo")
                            }
                        }
                    }
                }
            }

            if (rendererCrashDetected) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(DockDarkBgColor)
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
                                text = "Tiến trình hiển thị Sandbox vừa được giải phóng",
                                style = MaterialTheme.typography.titleMedium,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "Dữ liệu phân vùng của '${activeProfile.profileName}' vẫn được bảo toàn an toàn. Nhấn bên dưới để khởi động lại trình kết xuất cô lập.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Button(
                                onClick = {
                                    rendererCrashDetected = false
                                    pageError = null
                                    isPageLoading = true
                                    hasFirstPaint = false
                                    webViewInstanceNonce++
                                },
                                modifier = Modifier.testTag("sandbox_recover_button")
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Khôi phục Sandbox")
                            }
                        }
                    }
                }
            }

            if (isDockAiRunning || dockAiStatusText.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.95f),
                    border = BorderStroke(
                        1.dp,
                        if (isDockAiRunning) ElectricViolet.copy(alpha = 0.7f) else EmeraldShield.copy(alpha = 0.55f)
                    ),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .navigationBarsPadding()
                        .testTag("sandbox_ai_status_banner")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
                    ) {
                        if (isDockAiRunning) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = ElectricViolet,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                tint = EmeraldShield,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Text(
                            text = dockAiStatusText.ifBlank { "AI Agent đang thao tác..." },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                if (isDockAiRunning) {
                                    isDockAiRunning = false
                                    dockAiJob?.cancel()
                                    dockAiStatusText = "Đã dừng AI Agent."
                                } else {
                                    dockAiStatusText = ""
                                }
                            },
                            modifier = Modifier.testTag("sandbox_ai_stop_button")
                        ) {
                            Icon(
                                imageVector = if (isDockAiRunning) Icons.Default.Stop else Icons.Default.Close,
                                contentDescription = if (isDockAiRunning) "Dừng AI" else "Đóng thông báo AI",
                                tint = if (isDockAiRunning) AmberCaution else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAiAgentSandboxSheet) {
        fun launchAutoRegWithPersona(
            fullName: String,
            emailOrPhone: String,
            password: String
        ) {
            val parts = fullName.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
            val firstName = parts.firstOrNull() ?: "Alex"
            val lastName = if (parts.size > 1) parts.drop(1).joinToString(" ") else "Morgan"
            val qFirst = JSONObject.quote(firstName)
            val qLast = JSONObject.quote(lastName)
            val resolvedPassword = password.ifBlank { "PrismVault@2026!" }
            val qPass = JSONObject.quote(resolvedPassword)

            val isFbTarget = FacebookAccountCodec.isFacebookApp(app.packageName, app.blueprintKey, app.displayName) ||
                app.launchUrl.contains("facebook.com", ignoreCase = true)

            val qEmail = JSONObject.quote(emailOrPhone.ifBlank { "clone${(1000..9999).random()}@vookmail.com" })
            val regUrl = if (isFbTarget) {
                "https://m.facebook.com/?locale=en_US"
            } else {
                currentUrl.ifBlank { app.launchUrl }
            }
            if (isFbTarget || webViewHolder.instance?.url.isNullOrBlank()) {
                currentUrl = regUrl
                webViewHolder.instance?.loadUrl(regUrl)
            }
            webViewHolder.instance?.postDelayed({
                val personaJs = "(function() {" +
                    "document.cookie = 'locale=en_US; path=/; domain=.facebook.com';" +
                    "function humanTypeSeq(fields, onDone) {" +
                    "  var idx = 0;" +
                    "  function nextField() {" +
                    "    if (idx >= fields.length) { if (onDone) onDone(); return; }" +
                    "    var item = fields[idx++];" +
                    "    var el = item.el, text = String(item.val || '');" +
                    "    if (!el || !text) { nextField(); return; }" +
                    "    try { el.scrollIntoView({ behavior: 'smooth', block: 'center' }); } catch(_e) {}" +
                    "    setTimeout(function() {" +
                    "      try { el.dispatchEvent(new FocusEvent('focusin', {bubbles:true})); el.focus(); } catch(_e) {}" +
                    "      var c = 0;" +
                    "      function typeChar() {" +
                    "        if (c >= text.length) {" +
                    "          try { el.dispatchEvent(new Event('change', {bubbles:true})); el.dispatchEvent(new Event('blur', {bubbles:true})); } catch(_e) {}" +
                    "          setTimeout(nextField, 240 + Math.floor(Math.random() * 240));" +
                    "          return;" +
                    "        }" +
                    "        var ch = text.charAt(c);" +
                    "        var soFar = text.slice(0, c + 1);" +
                    "        var code = ch.charCodeAt(0);" +
                    "        var desc = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value');" +
                    "        if (desc && desc.set) { desc.set.call(el, soFar); } else { el.value = soFar; }" +
                    "        if (el._valueTracker) { try { el._valueTracker.setValue(''); } catch(_e) {} }" +
                    "        try { el.dispatchEvent(new KeyboardEvent('keydown', {key: ch, keyCode: code, which: code, bubbles: true})); } catch(_e) {}" +
                    "        try { el.dispatchEvent(typeof InputEvent !== 'undefined' ? new InputEvent('beforeinput', {data: ch, inputType: 'insertText', bubbles: true}) : new Event('input', {bubbles: true})); } catch(_e) {}" +
                    "        try { el.dispatchEvent(typeof InputEvent !== 'undefined' ? new InputEvent('input', {data: ch, inputType: 'insertText', bubbles: true}) : new Event('input', {bubbles: true})); } catch(_e) { el.dispatchEvent(new Event('input', {bubbles: true})); }" +
                    "        try { el.dispatchEvent(new KeyboardEvent('keyup', {key: ch, keyCode: code, which: code, bubbles: true})); } catch(_e) {}" +
                    "        c++;" +
                    "        var d = (ch === ' ' || ch === '@' || ch === '.') ? (130 + Math.floor(Math.random() * 110)) : (50 + Math.floor(Math.random() * 75));" +
                    "        setTimeout(typeChar, d);" +
                    "      }" +
                    "      typeChar();" +
                    "    }, 260 + Math.floor(Math.random() * 180));" +
                    "  }" +
                    "  nextField();" +
                    "}" +
                    "setTimeout(function() {" +
                    "var getStartedBtn = Array.from(document.querySelectorAll('a, button, div[role=\"button\"]')).find(function(el){ return (el.innerText||'').match(/Create new account|Get Started|Tạo tài khoản mới|Bắt đầu/i); });" +
                    "if(getStartedBtn){ try { getStartedBtn.scrollIntoView({behavior:'smooth', block:'center'}); } catch(_e){} setTimeout(function(){ getStartedBtn.click(); }, 320); }" +
                    "}, 900 + Math.floor(Math.random() * 350));" +
                    "setTimeout(function() {" +
                    "var switchEmailBtn = Array.from(document.querySelectorAll('a, button, div[role=\"button\"], span[role=\"button\"]')).find(function(el){ var t=(el.innerText||'').trim(); return /Sign up with e-?mail|Use e-?mail|Đăng ký bằng (?:địa chỉ )?e-?mail|Dùng email/i.test(t) && !/mobile|phone|số điện thoại/i.test(t); });" +
                    "if(switchEmailBtn){ try { switchEmailBtn.scrollIntoView({behavior:'smooth', block:'center'}); } catch(_e){} setTimeout(function(){ switchEmailBtn.click(); }, 280); }" +
                    "}, 1750 + Math.floor(Math.random() * 350));" +
                    "setTimeout(function() {" +
                    "var firstname = document.querySelector('input[name=\"firstname\"]') || document.querySelector('input[name*=\"first\"]');" +
                    "var lastname = document.querySelector('input[name=\"lastname\"]') || document.querySelector('input[name*=\"last\"]');" +
                    "var emailCandidate = document.querySelector('input[type=\"email\"]') || document.querySelector('input[name=\"reg_email__\"]') || document.querySelector('input[name*=\"email\"]');" +
                    "var isTelOnly = emailCandidate && (emailCandidate.type === 'tel' || /mobile|phone|số điện thoại/i.test((emailCandidate.placeholder||'') + ' ' + (emailCandidate.getAttribute('aria-label')||'')));" +
                    "var email = isTelOnly ? null : emailCandidate;" +
                    "var pass = document.querySelector('input[name=\"reg_passwd__\"]') || document.querySelector('input[name*=\"pass\"]');" +
                    "humanTypeSeq([" +
                    "  { el: firstname, val: $qFirst }," +
                    "  { el: lastname, val: $qLast }," +
                    "  { el: email, val: $qEmail }," +
                    "  { el: pass, val: $qPass }" +
                    "], function() {" +
                    "  window.scrollBy({top: 380, behavior: 'smooth'});" +
                    "  setTimeout(function() {" +
                    "    var btn = document.querySelector('button[name=\"websubmit\"]') || document.querySelector('button[type=\"submit\"]') || Array.from(document.querySelectorAll('button, div[role=\"button\"]')).find(function(el){ return (el.innerText||'').match(/Tiếp|Next|Đăng ký|Sign Up|Get Started|Tiếp theo/i); });" +
                    "    if(btn){ btn.click(); }" +
                    "  }, 750 + Math.floor(Math.random() * 550));" +
                    "});" +
                    "}, 2950 + Math.floor(Math.random() * 500));" +
                    "})();"
                webViewHolder.instance?.evaluateJavascript(personaJs, null)
            }, 2000L)
        }

        AlertDialog(
            onDismissRequest = { showAiAgentSandboxSheet = false },
            icon = { Icon(Icons.Default.SmartToy, contentDescription = null, tint = ElectricViolet) },
            title = { Text("AI Agent Tự động hóa Facebook") },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = "Hỗ trợ tự động hóa hồ sơ '${activeProfile.profileName}' trong bản sao ${app.displayName}:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (effectiveLinkedAccount != null) {
                        val liveTotp = FacebookAccountCodec.computeTotpCode(effectiveLinkedAccount.twoFactorSecret)
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = EmeraldShield.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, EmeraldShield.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                                modifier = Modifier.padding(10.dp)
                            ) {
                                Text(
                                    text = "Tài khoản đã gắn: ${effectiveLinkedAccount.displayName}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = EmeraldShield
                                )
                                Text(
                                    text = "Email/UID: ${effectiveLinkedAccount.email.ifBlank { effectiveLinkedAccount.uid }}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (!liveTotp.isNullOrBlank()) {
                                    Text(
                                        text = "2FA TOTP hiện tại: $liveTotp",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }

                    Button(
                        onClick = {
                            isAiCreatingAccount = true
                            onAutoCreateAiAccount(
                                app.appId,
                                activeProfile.profileId,
                                app.spaceId,
                                { created ->
                                    isAiCreatingAccount = false
                                    lastCreatedAccountInDock = created
                                    launchAutoRegWithPersona(
                                        fullName = created.displayName,
                                        emailOrPhone = created.email,
                                        password = created.password
                                    )
                                    Toast.makeText(
                                        context,
                                        "AI đã tạo '${created.displayName}' & đang tự điền form English!",
                                        Toast.LENGTH_LONG
                                    ).show()
                                    showAiAgentSandboxSheet = false
                                },
                                { err ->
                                    isAiCreatingAccount = false
                                    Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                                }
                            )
                        },
                        enabled = !isAiCreatingAccount,
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldShield),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("sandbox_ai_auto_create_account_button")
                    ) {
                        if (isAiCreatingAccount) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = Color.White,
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("AI đang suy nghĩ & tạo tài khoản...")
                        } else {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("AI Tự suy nghĩ, Tạo TK & Điền Đăng ký")
                        }
                    }

                    Button(
                        onClick = {
                            val acc = effectiveLinkedAccount
                            launchAutoRegWithPersona(
                                fullName = acc?.displayName ?: activeProfile.profileName,
                                emailOrPhone = acc?.email.orEmpty(),
                                password = acc?.password.orEmpty()
                            )
                            Toast.makeText(
                                context,
                                "AI Agent đang tự bấm 'Create new account', điền form English & bấm tiếp!",
                                Toast.LENGTH_LONG
                            ).show()
                            showAiAgentSandboxSheet = false
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricViolet),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("sandbox_ai_fill_register_button")
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("AI Bấm 'Create new account' & Điền Form")
                    }

                    Button(
                        onClick = {
                            val acc = effectiveLinkedAccount
                            if (acc == null) {
                                Toast.makeText(
                                    context,
                                    "Chưa có tài khoản cho hồ sơ này. Nhấn nút xanh phía trên để AI tạo tự động!",
                                    Toast.LENGTH_LONG
                                ).show()
                                return@Button
                            }
                            val loginId = acc.email.ifBlank { acc.uid }
                            val qLogin = JSONObject.quote(loginId)
                            val qPass = JSONObject.quote(acc.password)
                            val js = "(function() {" +
                                "var e = document.querySelector('input[name=\"email\"]') || document.querySelector('#m_login_email');" +
                                "var p = document.querySelector('input[name=\"pass\"]') || document.querySelector('#m_login_password');" +
                                "if(e){e.value=$qLogin; e.dispatchEvent(new Event('input', {bubbles:true}));}" +
                                "if(p){p.value=$qPass; p.dispatchEvent(new Event('input', {bubbles:true}));}" +
                                "})();"
                            webViewHolder.instance?.evaluateJavascript(js, null)
                            Toast.makeText(context, "Đã điền tài khoản '${acc.displayName}'!", Toast.LENGTH_SHORT).show()
                            showAiAgentSandboxSheet = false
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Tự động điền Tài khoản & Mật khẩu")
                    }

                    OutlinedButton(
                        onClick = {
                            val totp = effectiveLinkedAccount?.twoFactorSecret
                                ?.takeIf { it.isNotBlank() }
                                ?.let { FacebookAccountCodec.computeTotpCode(it) }
                            if (totp.isNullOrBlank()) {
                                Toast.makeText(
                                    context,
                                    "Hồ sơ này chưa có khóa 2FA Secret.",
                                    Toast.LENGTH_SHORT
                                ).show()
                                return@OutlinedButton
                            }
                            val qTotp = JSONObject.quote(totp)
                            val js = "(function() {" +
                                "var c = document.querySelector('input[name=\"approvals_code\"]') || document.querySelector('#approvals_code');" +
                                "if(c){c.value=$qTotp; c.dispatchEvent(new Event('input', {bubbles:true}));}" +
                                "})();"
                            webViewHolder.instance?.evaluateJavascript(js, null)
                            Toast.makeText(context, "Đã điền mã 2FA TOTP: $totp", Toast.LENGTH_SHORT).show()
                            showAiAgentSandboxSheet = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Điền mã 2FA / OTP tự động")
                    }

                    OutlinedButton(
                        onClick = {
                            val js = "window.scrollBy({top: 500, behavior: 'smooth'});"
                            webViewHolder.instance?.evaluateJavascript(js, null)
                            Toast.makeText(context, "AI Agent đã thực hiện thao tác lướt (scroll) tự nhiên như người thật.", Toast.LENGTH_SHORT).show()
                            showAiAgentSandboxSheet = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.SmartToy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Giả lập lướt feed / Tác vụ người thật")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAiAgentSandboxSheet = false }) {
                    Text("Đóng")
                }
            }
        )
    }
}
