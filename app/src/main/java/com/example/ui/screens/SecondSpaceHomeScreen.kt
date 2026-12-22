package com.example.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.ManageAccounts
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SpaceDashboard
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.accounts.FacebookAccountCodec
import com.example.data.local.ClonedAppEntity
import com.example.data.local.ClonedAppWithProfiles
import com.example.data.local.ContainerProfileEntity
import com.example.data.local.SpaceTaskEntity
import com.example.data.local.VirtualSpaceEntity
import com.example.model.HardwareTelemetry
import com.example.model.InstalledAppInfo
import com.example.model.IsolatedProcessReceipt
import com.example.model.SocialBlueprint
import com.example.model.SocialBlueprintCatalog
import com.example.model.UserAgentPreset
import com.example.ui.components.AiAgentDirectiveDialog
import com.example.ui.components.AiAgentQuickCommandCard
import com.example.ui.components.BatchAutoRegisterSpacesDialog
import com.example.ui.components.CreateSpaceDialog
import com.example.ui.components.CustomCloneDialog
import com.example.ui.components.MasterPinSetupDialog
import com.example.ui.components.ProfilePinUnlockDialog
import com.example.ui.components.ProfileSwitchChip
import com.example.ui.components.SandboxShieldDeviceSheetContent
import com.example.ui.components.SecureNumericPinPad
import com.example.ui.components.SetSpacePinDialog
import com.example.ui.components.SpaceAppPickerSheet
import com.example.ui.components.SpaceTasksCard
import com.example.ui.components.StatusPill
import com.example.ui.components.StorageOptimizerSheet
import com.example.ui.components.formatBytes
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.EmeraldShield
import com.example.ui.viewmodel.AiAgentUiState
import com.example.ui.viewmodel.UnifiedFacebookAccount
import com.example.ui.viewmodel.VpnSyncState
import com.example.vpn.VpnConnectionPhase
import com.example.vpn.VpnTunnelState
import com.example.workprofile.WorkProfileStatus

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

@Composable
fun SecondSpaceHomeScreen(
    spaces: List<VirtualSpaceEntity>,
    activeSpace: VirtualSpaceEntity?,
    isSpaceLocked: Boolean,
    pinError: String?,
    hasMasterPin: Boolean,
    activeSpaceApps: List<ClonedAppWithProfiles>,
    activeSpaceTasks: List<SpaceTaskEntity> = emptyList(),
    aiAgentState: AiAgentUiState = AiAgentUiState.Idle,
    installedDeviceApps: List<InstalledAppInfo>,
    isScanningApps: Boolean,
    cloningPackageName: String?,
    lastIsolatedReceipt: IsolatedProcessReceipt?,
    clonedAppIcons: Map<String, Bitmap>,
    hardwareTelemetry: HardwareTelemetry?,
    workProfileStatus: WorkProfileStatus,
    vpnSyncState: VpnSyncState,
    vpnTunnelState: VpnTunnelState,
    containerVpnTunnels: Map<String, VpnTunnelState>,
    lastSwitchLatencyMs: Long?,
    statusBanner: String?,
    onDismissBanner: () -> Unit,
    onRunAiAgentDirective: (String) -> Unit = {},
    onOpenAiAgentTab: () -> Unit = {},
    onExecuteAllAutoTasks: () -> Unit = {},
    onExecuteSpaceTask: (SpaceTaskEntity) -> Unit = {},
    onToggleSpaceTaskDone: (SpaceTaskEntity) -> Unit = {},
    onDeleteSpaceTask: (String) -> Unit = {},
    onAddManualSpaceTask: (title: String, description: String, taskType: String, priority: Int) -> Unit = { _, _, _, _ -> },
    onSwitchSpace: (spaceId: String) -> Unit,
    onCreateSpace: (name: String, subtitle: String, accentHex: Long, pin: String?, country: String?) -> Unit,
    onUnlockSpace: (pin: String) -> Unit,
    onLockSpace: () -> Unit,
    onSetSpacePin: (pin: String?) -> Unit,
    onDeleteSpace: (spaceId: String) -> Unit,
    onSaveMasterPin: (pin: String?) -> Unit,
    onLockMasterAppNow: () -> Unit,
    onEnableStealthMode: () -> Unit,
    onVerifyProfilePin: (ContainerProfileEntity, String) -> Boolean,
    onClearProfileCacheOnly: (appId: String, profileId: String) -> Unit,
    onClearAllCachesOnly: () -> Unit,
    onCleanBeforeCloning: () -> Unit,
    onRescanDeviceApps: () -> Unit,
    onCloneInstalledApp: (InstalledAppInfo) -> Unit,
    onCloneSocialBlueprint: (SocialBlueprint, InstalledAppInfo?) -> Unit,
    onCloneCustomApp: (name: String, packageName: String, url: String, initialProfile: String) -> Unit,
    onSwitchProfile: (appId: String, profileId: String) -> Unit,
    onOpenProfileManager: (appId: String) -> Unit,
    onOpenWebDockSandbox: (appId: String, profileId: String) -> Unit,
    onLaunchIsolatedProcess: (ClonedAppEntity, ContainerProfileEntity) -> Unit,
    onLaunchNativeApp: (ClonedAppEntity, ContainerProfileEntity) -> Unit,
    onRunDeepAudit: (ClonedAppWithProfiles) -> Unit,
    onConnectSpaceVpn: (VirtualSpaceEntity) -> Unit,
    onQuickPickCountryVpn: (spaceId: String, countryCode: String?) -> Unit,
    onOpenVpnDirectoryForSpace: (spaceId: String) -> Unit,
    onRefreshVpnDirectory: () -> Unit,
    onDisconnectVpn: () -> Unit,
    onSmartRotateSpaceDevice: (spaceId: String) -> Unit = {},
    onSelectSpaceDevicePreset: (spaceId: String, UserAgentPreset) -> Unit = { _, _ -> },
    onUpdateSpaceShield: (spaceId: String, block3p: Boolean, blockWebRtc: Boolean, dnsShield: Boolean, fingerprintShield: Boolean) -> Unit = { _, _, _, _, _ -> },
    onUpdateSpaceGeoLocale: (spaceId: String, enabled: Boolean, countryCode: String) -> Unit = { _, _, _ -> },
    onSyncSpaceGeoToVpn: (spaceId: String) -> Unit = {},
    onTriggerContainerVpn: (ClonedAppEntity, ContainerProfileEntity) -> Unit,
    onProvisionWorkProfile: () -> Unit,
    onOpenSamsungContainerSettings: () -> Unit,
    onDeleteApp: (appId: String) -> Unit,
    facebookAccounts: List<UnifiedFacebookAccount> = emptyList(),
    aiCreatingProfileIds: Set<String> = emptySet(),
    onAutoCreateAiFacebookAccount: (appId: String, profileId: String, spaceId: String) -> Unit = { _, _, _ -> },
    onBatchCreateSpaces: (createCount: Int, openCount: Int, preferredCountry: String) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier
) {
    var showCreateSpaceDialog by remember { mutableStateOf(false) }
    var showBatchDialog by remember { mutableStateOf(false) }
    var showSetPinDialog by remember { mutableStateOf(false) }
    var showMasterPinDialog by remember { mutableStateOf(false) }
    var showStorageOptimizer by remember { mutableStateOf(false) }
    var showAppPickerSheet by remember { mutableStateOf(false) }
    var showCustomUrlDialog by remember { mutableStateOf(false) }
    var showSpaceShieldDeviceSheet by remember { mutableStateOf(false) }
    var showAiAgentDialog by remember { mutableStateOf(false) }

    var pendingProfilePinTarget by remember { mutableStateOf<Pair<ClonedAppEntity, ContainerProfileEntity>?>(null) }
    var pendingProfilePinAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var profilePinError by remember { mutableStateOf<String?>(null) }

    fun executeWithProfilePinGate(
        app: ClonedAppEntity,
        profile: ContainerProfileEntity,
        action: () -> Unit
    ) {
        if (!profile.pinHash.isNullOrBlank()) {
            profilePinError = null
            pendingProfilePinTarget = app to profile
            pendingProfilePinAction = action
        } else {
            action()
        }
    }

    pendingProfilePinTarget?.let { (lockedApp, lockedProfile) ->
        ProfilePinUnlockDialog(
            appName = lockedApp.displayName,
            profile = lockedProfile,
            errorMessage = profilePinError,
            onDismiss = {
                pendingProfilePinTarget = null
                pendingProfilePinAction = null
                profilePinError = null
            },
            onSubmitPin = { attempt ->
                if (onVerifyProfilePin(lockedProfile, attempt)) {
                    val action = pendingProfilePinAction
                    pendingProfilePinTarget = null
                    pendingProfilePinAction = null
                    profilePinError = null
                    action?.invoke()
                } else {
                    profilePinError = "Mã PIN riêng không đúng. Thử lại."
                }
            }
        )
    }

    if (showMasterPinDialog) {
        MasterPinSetupDialog(
            hasMasterPin = hasMasterPin,
            onDismiss = { showMasterPinDialog = false },
            onSaveMasterPin = onSaveMasterPin
        )
    }

    if (showStorageOptimizer) {
        StorageOptimizerSheet(
            spaceName = activeSpace?.spaceName ?: "Không gian thứ 2",
            appsInSpace = activeSpaceApps,
            onClearProfileCache = onClearProfileCacheOnly,
            onClearAllCache = onClearAllCachesOnly,
            onCleanBeforeCloning = onCleanBeforeCloning,
            onDismiss = { showStorageOptimizer = false }
        )
    }

    if (showCreateSpaceDialog) {
        CreateSpaceDialog(
            onDismiss = { showCreateSpaceDialog = false },
            onConfirm = { name, subtitle, color, pin, country ->
                onCreateSpace(name, subtitle, color, pin, country)
                showCreateSpaceDialog = false
            }
        )
    }

    if (showBatchDialog) {
        BatchAutoRegisterSpacesDialog(
            onDismiss = { showBatchDialog = false },
            onConfirm = { createCount, openCount, country ->
                onBatchCreateSpaces(createCount, openCount, country)
                showBatchDialog = false
            }
        )
    }

    if (showAiAgentDialog) {
        AiAgentDirectiveDialog(
            agentState = aiAgentState,
            onDismiss = { showAiAgentDialog = false },
            onExecuteDirective = onRunAiAgentDirective
        )
    }

    if (showSetPinDialog && activeSpace != null) {
        SetSpacePinDialog(
            spaceName = activeSpace.spaceName,
            hasExistingPin = !activeSpace.pinHash.isNullOrBlank(),
            onDismiss = { showSetPinDialog = false },
            onSavePin = { newPin ->
                onSetSpacePin(newPin)
                showSetPinDialog = false
            }
        )
    }

    if (showCustomUrlDialog) {
        CustomCloneDialog(
            onDismiss = { showCustomUrlDialog = false },
            onConfirm = { name, pkg, url, initial ->
                onCloneCustomApp(name, pkg, url, initial)
                showCustomUrlDialog = false
            }
        )
    }

    if (showAppPickerSheet) {
        SpaceAppPickerSheet(
            spaceName = activeSpace?.spaceName ?: "Không gian thứ 2",
            installedApps = installedDeviceApps,
            clonedPackagesInSpace = activeSpaceApps.map { it.app.packageName }.toSet(),
            isScanning = isScanningApps,
            cloningPackageName = cloningPackageName,
            onRescan = onRescanDeviceApps,
            onAddInstalledApp = onCloneInstalledApp,
            onAddSocialBlueprint = onCloneSocialBlueprint,
            onAddCustomUrl = {
                showAppPickerSheet = false
                showCustomUrlDialog = true
            },
            onDismiss = { showAppPickerSheet = false }
        )
    }

    if (showSpaceShieldDeviceSheet && activeSpace != null) {
        val spacePreset = UserAgentPreset.fromNameOrDefault(activeSpace.preferredDevicePreset)
        val spaceGeoReport = com.example.isolation.GeoLocaleSyncEngine.evaluateConsistency(
            geoLocaleSyncEnabled = activeSpace.geoLocaleSyncEnabled,
            configuredCountryCode = activeSpace.geoCountryCode,
            vpnIp = activeSpace.boundVpnIp,
            vpnCountryShort = activeSpace.boundVpnCountryShort,
            vpnCountryLong = activeSpace.boundVpnCountry,
            containerSalt = activeSpace.spaceId
        )
        androidx.compose.material3.ModalBottomSheet(
            onDismissRequest = { showSpaceShieldDeviceSheet = false }
        ) {
            SandboxShieldDeviceSheetContent(
                activePreset = spacePreset,
                isDesktopMode = spacePreset.isDesktop,
                blockThirdPartyCookies = activeSpace.blockThirdPartyCookies,
                blockWebRtcLeak = activeSpace.blockWebRtcLeak,
                dnsShieldEnabled = activeSpace.dnsShieldEnabled,
                fingerprintShieldEnabled = activeSpace.fingerprintShieldEnabled,
                geoLocaleSyncEnabled = activeSpace.geoLocaleSyncEnabled,
                geoCountryCode = activeSpace.geoCountryCode,
                geoReport = spaceGeoReport,
                containerSalt = activeSpace.spaceId,
                vpnIp = activeSpace.boundVpnIp,
                onSmartRotateDevice = { onSmartRotateSpaceDevice(activeSpace.spaceId) },
                onSelectPreset = { preset -> onSelectSpaceDevicePreset(activeSpace.spaceId, preset) },
                onToggle3pCookies = {
                    onUpdateSpaceShield(
                        activeSpace.spaceId,
                        it,
                        activeSpace.blockWebRtcLeak,
                        activeSpace.dnsShieldEnabled,
                        activeSpace.fingerprintShieldEnabled
                    )
                },
                onToggleWebRtc = {
                    onUpdateSpaceShield(
                        activeSpace.spaceId,
                        activeSpace.blockThirdPartyCookies,
                        it,
                        activeSpace.dnsShieldEnabled,
                        activeSpace.fingerprintShieldEnabled
                    )
                },
                onToggleDnsShield = {
                    onUpdateSpaceShield(
                        activeSpace.spaceId,
                        activeSpace.blockThirdPartyCookies,
                        activeSpace.blockWebRtcLeak,
                        it,
                        activeSpace.fingerprintShieldEnabled
                    )
                },
                onToggleFingerprintShield = {
                    onUpdateSpaceShield(
                        activeSpace.spaceId,
                        activeSpace.blockThirdPartyCookies,
                        activeSpace.blockWebRtcLeak,
                        activeSpace.dnsShieldEnabled,
                        it
                    )
                },
                onToggleGeoSync = { enabled ->
                    onUpdateSpaceGeoLocale(activeSpace.spaceId, enabled, activeSpace.geoCountryCode)
                },
                onSelectGeoCountry = { code ->
                    onUpdateSpaceGeoLocale(activeSpace.spaceId, true, code)
                },
                onSyncGeoToVpn = {
                    onSyncSpaceGeoToVpn(activeSpace.spaceId)
                },
                onClose = { showSpaceShieldDeviceSheet = false }
            )
        }
    }

    val socialAppsOnDevice = remember(installedDeviceApps) {
        installedDeviceApps.filter { it.isSocialApp }
    }
    val quickSuggestApps = remember(installedDeviceApps, socialAppsOnDevice) {
        if (socialAppsOnDevice.isNotEmpty()) socialAppsOnDevice else installedDeviceApps.take(12)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Second Space Switcher Strip + Vault Security Toolbar
        item {
            SpaceSwitcherStrip(
                spaces = spaces,
                activeSpaceId = activeSpace?.spaceId,
                onSwitchSpace = onSwitchSpace,
                onCreateNewSpace = { showCreateSpaceDialog = true }
            )
        }

        item {
            VaultSecurityControlBar(
                hasMasterPin = hasMasterPin,
                onConfigureMasterPin = { showMasterPinDialog = true },
                onLockMasterApp = onLockMasterAppNow,
                onEnableStealthMode = onEnableStealthMode,
                onOpenStorageOptimizer = { showStorageOptimizer = true },
                onOpenBatchRegister = { showBatchDialog = true }
            )
        }

        item {
            Button(
                onClick = { showBatchDialog = true },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("one_tap_batch_ai_reg_button")
            ) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = "Tạo hàng loạt không gian và chạy AI",
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "1 Chạm: Tạo Không Gian + FB + VPN + Chạy AI",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        if (!statusBanner.isNullOrBlank()) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = statusBanner,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onDismissBanner) { Text("OK") }
                    }
                }
            }
        }

        item {
            AiAgentQuickCommandCard(
                agentState = aiAgentState,
                onOpenDirectiveModal = { showAiAgentDialog = true },
                onOpenFullAiTab = onOpenAiAgentTab
            )
        }

        // 2. Active Space PIN Lock Gate OR Active Second Space Launcher
        if (activeSpace != null && isSpaceLocked) {
            item {
                SpacePinLockCard(
                    space = activeSpace,
                    pinError = pinError,
                    onUnlock = onUnlockSpace
                )
            }
        } else if (activeSpace != null) {
            // Active Second Space Banner
            item {
                SecondSpaceIdentityCard(
                    space = activeSpace,
                    appsCount = activeSpaceApps.size,
                    hardwareTelemetry = hardwareTelemetry,
                    lastIsolatedReceipt = lastIsolatedReceipt,
                    lastSwitchLatencyMs = lastSwitchLatencyMs,
                    canDeleteSpace = spaces.size > 1,
                    onLockSpace = onLockSpace,
                    onConfigurePin = { showSetPinDialog = true },
                    onOpenSamsungContainerSettings = onOpenSamsungContainerSettings,
                    onDeleteSpace = { onDeleteSpace(activeSpace.spaceId) }
                )
            }

            // Integrated vpngate.net Control Panel inside this Space (1 IP <-> 1 Space)
            item {
                IntegratedSpaceVpnCard(
                    space = activeSpace,
                    vpnSyncState = vpnSyncState,
                    vpnTunnelState = vpnTunnelState,
                    onConnectSpaceVpn = { onConnectSpaceVpn(activeSpace) },
                    onDisconnectVpn = onDisconnectVpn,
                    onQuickCountry = { code -> onQuickPickCountryVpn(activeSpace.spaceId, code) },
                    onOpenDirectory = { onOpenVpnDirectoryForSpace(activeSpace.spaceId) },
                    onRefreshVpn = onRefreshVpnDirectory
                )
            }

            // Integrated Shield + User-Agent + Smart Latest Android Device Changer + Geo-Locale Sync
            item {
                SpaceShieldAndDeviceCard(
                    space = activeSpace,
                    onSmartRotateDevice = { onSmartRotateSpaceDevice(activeSpace.spaceId) },
                    onOpenFullDeviceAndShieldSheet = { showSpaceShieldDeviceSheet = true },
                    onSelectQuickPreset = { preset -> onSelectSpaceDevicePreset(activeSpace.spaceId, preset) },
                    onSyncGeoToVpn = { onSyncSpaceGeoToVpn(activeSpace.spaceId) }
                )
            }

            // Space Tasks (Created by AI Agent or Manual)
            item {
                SpaceTasksCard(
                    space = activeSpace,
                    tasks = activeSpaceTasks,
                    onExecuteAllAutoTasks = onExecuteAllAutoTasks,
                    onExecuteTask = onExecuteSpaceTask,
                    onToggleTaskDone = onToggleSpaceTaskDone,
                    onDeleteTask = onDeleteSpaceTask,
                    onAddManualTask = onAddManualSpaceTask
                )
            }

            // Android Work Profile (Managed Profile) & OS Partition Status
            item {
                WorkProfileStatusCard(
                    workProfileStatus = workProfileStatus,
                    onProvisionWorkProfile = onProvisionWorkProfile,
                    onOpenSamsungKnox = onOpenSamsungContainerSettings
                )
            }

            // Apps inside THIS Space Header
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Ứng dụng trong ${activeSpace.spaceName}",
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${activeSpaceApps.size} ứng dụng • Cô lập dữ liệu & tiến trình :prism_clone_${activeSpace.processSlotIndex}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(
                        onClick = { showAppPickerSheet = true },
                        modifier = Modifier.testTag("open_space_app_picker")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Thêm App")
                    }
                }
            }

            if (activeSpaceApps.isEmpty()) {
                item {
                    EmptySecondSpaceCard(
                        spaceName = activeSpace.spaceName,
                        installedSocialCount = socialAppsOnDevice.size,
                        totalInstalledCount = installedDeviceApps.size,
                        onOpenPicker = { showAppPickerSheet = true }
                    )
                }
            } else {
                items(activeSpaceApps, key = { it.app.appId }) { item ->
                    SpaceClonedAppCard(
                        item = item,
                        realAppIcon = clonedAppIcons[item.app.appId],
                        spaceSlotIndex = activeSpace.processSlotIndex,
                        vpnTunnelState = vpnTunnelState,
                        containerVpnTunnels = containerVpnTunnels,
                        onSwitchProfile = { profileId ->
                            val target = item.profiles.firstOrNull { it.profileId == profileId }
                            if (target != null) {
                                executeWithProfilePinGate(item.app, target) {
                                    onSwitchProfile(item.app.appId, profileId)
                                }
                            }
                        },
                        onOpenProfileManager = { onOpenProfileManager(item.app.appId) },
                        onOpenWebDock = { profile ->
                            executeWithProfilePinGate(item.app, profile) {
                                onOpenWebDockSandbox(item.app.appId, profile.profileId)
                            }
                        },
                        onLaunchIsolatedProcess = { profile ->
                            executeWithProfilePinGate(item.app, profile) {
                                onLaunchIsolatedProcess(item.app, profile)
                            }
                        },
                        onLaunchNativeApp = { profile ->
                            executeWithProfilePinGate(item.app, profile) {
                                onLaunchNativeApp(item.app, profile)
                            }
                        },
                        onTriggerContainerVpn = { profile ->
                            onTriggerContainerVpn(item.app, profile)
                        },
                        onRunDeepAudit = { onRunDeepAudit(item) },
                        onDeleteApp = { onDeleteApp(item.app.appId) },
                        facebookAccounts = facebookAccounts,
                        aiCreatingProfileIds = aiCreatingProfileIds,
                        onAutoCreateAiFacebookAccount = onAutoCreateAiFacebookAccount
                    )
                }
            }

            // Quick-Add Strip combining S24 Ultra PackageManager & Social Blueprints
            item {
                QuickPackageManagerAddStrip(
                    spaceName = activeSpace.spaceName,
                    installedDeviceApps = installedDeviceApps,
                    clonedPackagesInSpace = activeSpaceApps.map { it.app.packageName }.toSet(),
                    cloningPackageName = cloningPackageName,
                    isScanning = isScanningApps,
                    onCloneInstalled = onCloneInstalledApp,
                    onCloneBlueprint = onCloneSocialBlueprint,
                    onViewAllApps = { showAppPickerSheet = true }
                )
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun SpaceSwitcherStrip(
    spaces: List<VirtualSpaceEntity>,
    activeSpaceId: String?,
    onSwitchSpace: (String) -> Unit,
    onCreateNewSpace: () -> Unit
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        items(spaces, key = { it.spaceId }) { space ->
            val selected = space.spaceId == activeSpaceId
            val accent = Color(space.accentHex)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (selected) accent.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(
                    width = if (selected) 1.5.dp else 1.dp,
                    color = if (selected) accent else MaterialTheme.colorScheme.outline
                ),
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { onSwitchSpace(space.spaceId) }
                    .testTag("space_chip_${space.spaceId}")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(accent)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = space.spaceName,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface
                        )
                        if (!space.boundVpnIp.isNullOrBlank()) {
                            Text(
                                text = "IP ${space.boundVpnIp} (${space.boundVpnCountryShort ?: "VPN"})",
                                style = MaterialTheme.typography.labelSmall,
                                color = accent
                            )
                        }
                    }
                    if (!space.pinHash.isNullOrBlank()) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "Có khóa PIN",
                            tint = accent,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
            }
        }

        item {
            FilledTonalButton(
                onClick = onCreateNewSpace,
                shape = RoundedCornerShape(16.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                modifier = Modifier.testTag("create_new_space_button")
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Không gian mới")
            }
        }
    }
}

@Composable
private fun SecondSpaceIdentityCard(
    space: VirtualSpaceEntity,
    appsCount: Int,
    hardwareTelemetry: HardwareTelemetry?,
    lastIsolatedReceipt: IsolatedProcessReceipt?,
    lastSwitchLatencyMs: Long?,
    canDeleteSpace: Boolean,
    onLockSpace: () -> Unit,
    onConfigurePin: () -> Unit,
    onOpenSamsungContainerSettings: () -> Unit,
    onDeleteSpace: () -> Unit
) {
    val accent = Color(space.accentHex)
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Image(
                painter = painterResource(id = R.drawable.img_hero_vault),
                contentDescription = stringResource(R.string.hero_banner_cd),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(175.dp)
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(175.dp)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color(0xCC090D16), Color(0xB8090D16), Color(0xF5090D16))
                        )
                    )
            )
            Column(
                verticalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    StatusPill(
                        label = if (hardwareTelemetry?.isS24UltraMatch == true) {
                            "S24 ULTRA • SLOT :prism_clone_${space.processSlotIndex}"
                        } else {
                            "SECOND SPACE • :prism_clone_${space.processSlotIndex}"
                        },
                        accentColor = accent
                    )
                    Row {
                        IconButton(onClick = onConfigurePin, modifier = Modifier.size(36.dp)) {
                            Icon(
                                imageVector = if (space.pinHash.isNullOrBlank()) Icons.Default.LockOpen else Icons.Default.Lock,
                                contentDescription = "Cài đặt khóa PIN Không gian",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        if (!space.pinHash.isNullOrBlank()) {
                            IconButton(onClick = onLockSpace, modifier = Modifier.size(36.dp)) {
                                Icon(
                                    imageVector = Icons.Default.Security,
                                    contentDescription = "Khóa ngay",
                                    tint = EmeraldShield,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        if (canDeleteSpace) {
                            IconButton(onClick = onDeleteSpace, modifier = Modifier.size(36.dp)) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = "Xóa Không gian",
                                    tint = Color(0xFF94A3B8),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = space.spaceName,
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color.White
                )
                Text(
                    text = space.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFCBD5E1)
                )

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val pidDisplay = lastIsolatedReceipt?.isolatedPid ?: space.isolatedProcessPid
                    StatusPill(
                        label = "$appsCount app • PID $pidDisplay • ${formatBytes(space.spaceBytes)}",
                        accentColor = EmeraldShield
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (lastSwitchLatencyMs != null) {
                            StatusPill(label = "${lastSwitchLatencyMs}ms", accentColor = MaterialTheme.colorScheme.primary)
                        }
                        if (hardwareTelemetry?.isSamsungDevice == true || hardwareTelemetry?.hasKnoxSecureFolder == true) {
                            TextButton(
                                onClick = onOpenSamsungContainerSettings,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text("Knox", color = accent)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IntegratedSpaceVpnCard(
    space: VirtualSpaceEntity,
    vpnSyncState: VpnSyncState,
    vpnTunnelState: VpnTunnelState,
    onConnectSpaceVpn: () -> Unit,
    onDisconnectVpn: () -> Unit,
    onQuickCountry: (String?) -> Unit,
    onOpenDirectory: () -> Unit,
    onRefreshVpn: () -> Unit
) {
    val isConnectedToThisSpace = vpnTunnelState.phase == VpnConnectionPhase.CONNECTED &&
        space.boundVpnIp != null &&
        vpnTunnelState.serverIp == space.boundVpnIp
    val isAnyVpnConnected = vpnTunnelState.phase == VpnConnectionPhase.CONNECTED

    val statusColor = when (vpnTunnelState.phase) {
        VpnConnectionPhase.CONNECTED -> EmeraldShield
        VpnConnectionPhase.CONNECTING -> AmberCaution
        VpnConnectionPhase.ERROR -> MaterialTheme.colorScheme.error
        VpnConnectionPhase.DISCONNECTED -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(
            1.dp,
            if (isConnectedToThisSpace) EmeraldShield.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outline
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("integrated_space_vpn_card")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(
                        imageVector = Icons.Default.Shield,
                        contentDescription = null,
                        tint = if (isAnyVpnConnected) EmeraldShield else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "1 IP Cố định Độc quyền ↔ Không gian",
                                style = MaterialTheme.typography.titleSmall
                            )
                            if (!space.boundVpnIp.isNullOrBlank()) {
                                Spacer(modifier = Modifier.width(6.dp))
                                StatusPill(
                                    label = "CỐ ĐỊNH",
                                    accentColor = EmeraldShield
                                )
                            }
                        }
                        val syncText = when (vpnSyncState) {
                            is VpnSyncState.Syncing -> "Đang đồng bộ máy chủ vpngate.net..."
                            is VpnSyncState.Ready -> "${vpnSyncState.serverCount} IP riêng khả dụng • Không trùng giữa các Không gian"
                            is VpnSyncState.Error -> "Lỗi API: ${vpnSyncState.message}"
                            VpnSyncState.Idle -> "Chưa đồng bộ vpngate.net"
                        }
                        Text(
                            text = syncText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(onClick = onRefreshVpn, modifier = Modifier.size(36.dp)) {
                    if (vpnSyncState is VpnSyncState.Syncing) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = "Đồng bộ vpngate.net", modifier = Modifier.size(18.dp))
                    }
                }
            }

            // Current Bound / Active Tunnel Status
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(statusColor)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = space.boundVpnCountry?.let {
                                    "$it (${space.boundVpnIp}:${space.boundVpnPort ?: 1194} ${space.boundVpnProto ?: "TCP"})"
                                } ?: "Chưa gán nút VPNGate — chọn quốc gia bên dưới",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isConnectedToThisSpace) EmeraldShield else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = vpnTunnelState.statusDetail,
                                style = MaterialTheme.typography.labelSmall,
                                color = statusColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    if (isAnyVpnConnected) {
                        FilledTonalButton(
                            onClick = onDisconnectVpn,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            modifier = Modifier
                                .height(40.dp)
                                .testTag("space_vpn_disconnect_button")
                        ) {
                            Text("Ngắt", color = MaterialTheme.colorScheme.error)
                        }
                    } else {
                        Button(
                            onClick = {
                                if (space.boundVpnIp != null) onConnectSpaceVpn()
                                else onQuickCountry(null)
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            modifier = Modifier
                                .height(40.dp)
                                .testTag("space_vpn_connect_button")
                        ) {
                            Icon(Icons.Default.VpnKey, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (space.boundVpnIp != null) "Bật VPN" else "Auto VPN")
                        }
                    }
                }
            }

            // Quick Country Presets from live vpngate.net API
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = false,
                        onClick = { onQuickCountry(null) },
                        leadingIcon = { Icon(Icons.Default.Public, contentDescription = null, modifier = Modifier.size(15.dp)) },
                        label = { Text("Nhanh nhất") }
                    )
                }
                listOf("JP" to "Nhật (JP)", "KR" to "Hàn (KR)", "SG" to "Sing (SG)", "US" to "Mỹ (US)").forEach { (code, label) ->
                    item {
                        FilterChip(
                            selected = space.boundVpnCountryShort.equals(code, ignoreCase = true),
                            onClick = { onQuickCountry(code) },
                            label = { Text(label) }
                        )
                    }
                }
                item {
                    FilterChip(
                        selected = false,
                        onClick = onOpenDirectory,
                        label = { Text("Chọn máy chủ...") }
                    )
                }
            }
        }
    }
}

@Composable
private fun SpaceShieldAndDeviceCard(
    space: VirtualSpaceEntity,
    onSmartRotateDevice: () -> Unit,
    onOpenFullDeviceAndShieldSheet: () -> Unit,
    onSelectQuickPreset: (UserAgentPreset) -> Unit,
    onSyncGeoToVpn: () -> Unit
) {
    val activePreset = UserAgentPreset.fromNameOrDefault(space.preferredDevicePreset)
    val enabledShields = listOf(
        space.blockThirdPartyCookies,
        space.blockWebRtcLeak,
        space.dnsShieldEnabled,
        space.fingerprintShieldEnabled
    ).count { it }
    val geoReport = remember(
        space.geoLocaleSyncEnabled,
        space.geoCountryCode,
        space.boundVpnIp,
        space.boundVpnCountryShort,
        space.boundVpnCountry,
        space.spaceId
    ) {
        com.example.isolation.GeoLocaleSyncEngine.evaluateConsistency(
            geoLocaleSyncEnabled = space.geoLocaleSyncEnabled,
            configuredCountryCode = space.geoCountryCode,
            vpnIp = space.boundVpnIp,
            vpnCountryShort = space.boundVpnCountryShort,
            vpnCountryLong = space.boundVpnCountry,
            containerSalt = space.spaceId
        )
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, ElectricViolet.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("space_shield_device_card")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(
                        imageVector = Icons.Default.Security,
                        contentDescription = null,
                        tint = ElectricViolet,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "Shield, User-Agent & Đồng bộ Vùng",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "${activePreset.label} • ${activePreset.gpuRenderer}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                StatusPill(
                    label = "Shield $enabledShields/4",
                    accentColor = if (enabledShields == 4) EmeraldShield else AmberCaution
                )
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = "UA: ${activePreset.userAgentString}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val shieldTags = buildList {
                        if (space.blockWebRtcLeak) add("WebRTC Block")
                        if (space.dnsShieldEnabled) add("DNS/GPC Shield")
                        if (space.blockThirdPartyCookies) add("3P Cookie Block")
                        if (space.fingerprintShieldEnabled) add("Canvas/WebGL Fake (${activePreset.ramGb}GB)")
                    }.joinToString(" • ")
                    Text(
                        text = shieldTags.ifBlank { "Shield đang tắt" },
                        style = MaterialTheme.typography.labelSmall,
                        color = EmeraldShield,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Synchronized Timezone, Browser Language & Coordinates/IP Consistency Strip
            val geoAccent = when (geoReport.status) {
                com.example.isolation.GeoConsistencyStatus.SYNCED_WITH_VPN -> EmeraldShield
                com.example.isolation.GeoConsistencyStatus.SYNCED_LOCAL_REGION -> com.example.ui.theme.ElectricCyan
                com.example.isolation.GeoConsistencyStatus.COUNTRY_MISMATCH,
                com.example.isolation.GeoConsistencyStatus.SYNC_DISABLED -> AmberCaution
            }
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, geoAccent.copy(alpha = 0.5f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("space_geo_consistency_card")
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(
                                imageVector = Icons.Default.Public,
                                contentDescription = null,
                                tint = geoAccent,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = geoReport.headline,
                                style = MaterialTheme.typography.labelMedium,
                                color = geoAccent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (geoReport.status == com.example.isolation.GeoConsistencyStatus.COUNTRY_MISMATCH ||
                            geoReport.status == com.example.isolation.GeoConsistencyStatus.SYNC_DISABLED
                        ) {
                            TextButton(
                                onClick = onSyncGeoToVpn,
                                contentPadding = PaddingValues(horizontal = 8.dp),
                                modifier = Modifier
                                    .height(32.dp)
                                    .testTag("space_sync_geo_now_button")
                            ) {
                                Text("Khớp VPN", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }

                    Text(
                        text = "Múi giờ: ${geoReport.profile.timezoneId} (${geoReport.profile.utcOffsetLabel}) • Ngôn ngữ: ${geoReport.profile.primaryLanguage}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Tọa độ ảo: ${geoReport.profile.latitude}, ${geoReport.profile.longitude} (${geoReport.profile.cityName}, ${geoReport.profile.countryCode})" +
                            (space.boundVpnIp?.let { " • IP $it" } ?: " • Chưa gắn IP VPN"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(UserAgentPreset.latestAndroidFlagships, key = { it.name }) { preset ->
                    FilterChip(
                        selected = activePreset == preset,
                        onClick = { onSelectQuickPreset(preset) },
                        label = {
                            Text(
                                text = "${preset.brand} ${preset.modelCode}",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = onSmartRotateDevice,
                    modifier = Modifier
                        .weight(1.3f)
                        .height(48.dp)
                        .testTag("smart_rotate_space_device_button")
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Đổi Thiết bị Thông minh", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                FilledTonalButton(
                    onClick = onOpenFullDeviceAndShieldSheet,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("open_space_shield_sheet_button")
                ) {
                    Icon(Icons.Default.Shield, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Shield & Vùng", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun VaultSecurityControlBar(
    hasMasterPin: Boolean,
    onConfigureMasterPin: () -> Unit,
    onLockMasterApp: () -> Unit,
    onEnableStealthMode: () -> Unit,
    onOpenStorageOptimizer: () -> Unit,
    onOpenBatchRegister: () -> Unit
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        item {
            FilterChip(
                selected = false,
                onClick = onOpenBatchRegister,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = EmeraldShield,
                        modifier = Modifier.size(16.dp)
                    )
                },
                label = { Text("Tạo Hàng Loạt AI Reg") },
                modifier = Modifier.testTag("batch_register_chip")
            )
        }
        item {
            FilterChip(
                selected = hasMasterPin,
                onClick = onConfigureMasterPin,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Key,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                },
                label = { Text(if (hasMasterPin) "Master PIN: Bật" else "Đặt Master PIN") },
                modifier = Modifier.testTag("master_pin_setup_chip")
            )
        }
        if (hasMasterPin) {
            item {
                FilterChip(
                    selected = false,
                    onClick = onLockMasterApp,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    label = { Text("Khóa App") },
                    modifier = Modifier.testTag("lock_master_now_chip")
                )
            }
        }
        item {
            FilterChip(
                selected = false,
                onClick = onEnableStealthMode,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.VisibilityOff,
                        contentDescription = null,
                        tint = ElectricViolet,
                        modifier = Modifier.size(16.dp)
                    )
                },
                label = { Text("Ngụy trang") },
                modifier = Modifier.testTag("stealth_mode_chip")
            )
        }
        item {
            FilterChip(
                selected = false,
                onClick = onOpenStorageOptimizer,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Storage,
                        contentDescription = null,
                        tint = EmeraldShield,
                        modifier = Modifier.size(16.dp)
                    )
                },
                label = { Text("Tối ưu Bộ nhớ") },
                modifier = Modifier.testTag("storage_optimizer_chip")
            )
        }
    }
}

@Composable
private fun WorkProfileStatusCard(
    workProfileStatus: WorkProfileStatus,
    onProvisionWorkProfile: () -> Unit,
    onOpenSamsungKnox: () -> Unit
) {
    val activeWork = workProfileStatus.isCurrentAppProfileOwner ||
        workProfileStatus.isRunningInsideManagedProfile ||
        workProfileStatus.hasSecondaryWorkProfile

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(
            1.dp,
            if (activeWork) EmeraldShield.copy(alpha = 0.55f) else ElectricViolet.copy(alpha = 0.45f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("work_profile_status_card")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(
                        imageVector = Icons.Default.Security,
                        contentDescription = null,
                        tint = if (activeWork) EmeraldShield else ElectricViolet,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "Android Work Profile (Managed Profile)",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = workProfileStatus.activeStrategySummary,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                StatusPill(
                    label = "${workProfileStatus.osProfiles.size} OS User",
                    accentColor = if (activeWork) EmeraldShield else MaterialTheme.colorScheme.primary
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (workProfileStatus.isProvisioningAllowed || !activeWork) {
                    FilledTonalButton(
                        onClick = onProvisionWorkProfile,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("provision_work_profile_button")
                    ) {
                        Icon(Icons.Default.Shield, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Tạo Work Profile", maxLines = 1)
                    }
                }
                if (workProfileStatus.hasSamsungKnoxSecureFolder) {
                    OutlinedButton(
                        onClick = onOpenSamsungKnox,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("open_samsung_knox_button")
                    ) {
                        Text("Knox Secure Folder", maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun SpaceClonedAppCard(
    item: ClonedAppWithProfiles,
    realAppIcon: Bitmap?,
    spaceSlotIndex: Int,
    vpnTunnelState: VpnTunnelState,
    containerVpnTunnels: Map<String, VpnTunnelState>,
    onSwitchProfile: (String) -> Unit,
    onOpenProfileManager: () -> Unit,
    onOpenWebDock: (ContainerProfileEntity) -> Unit,
    onLaunchIsolatedProcess: (ContainerProfileEntity) -> Unit,
    onLaunchNativeApp: (ContainerProfileEntity) -> Unit,
    onTriggerContainerVpn: (ContainerProfileEntity) -> Unit,
    onRunDeepAudit: () -> Unit,
    onDeleteApp: () -> Unit,
    facebookAccounts: List<UnifiedFacebookAccount> = emptyList(),
    aiCreatingProfileIds: Set<String> = emptySet(),
    onAutoCreateAiFacebookAccount: (appId: String, profileId: String, spaceId: String) -> Unit = { _, _, _ -> }
) {
    val app = item.app
    val accent = Color(app.accentHex)
    val activeProfile: ContainerProfileEntity? =
        item.profiles.firstOrNull { it.profileId == app.activeProfileId }
            ?: item.profiles.firstOrNull { it.isActive }
            ?: item.profiles.firstOrNull()
    val containerVpnKey = activeProfile?.let { "${app.appId}:${it.profileId}" }
    val containerTunnel = containerVpnKey?.let { containerVpnTunnels[it] }
    val isContainerVpnActive = containerTunnel?.phase == VpnConnectionPhase.CONNECTED ||
        (vpnTunnelState.phase == VpnConnectionPhase.CONNECTED && vpnTunnelState.containerId == containerVpnKey)

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("cloned_app_card_${app.appId}")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    if (realAppIcon != null) {
                        Image(
                            bitmap = realAppIcon.asImageBitmap(),
                            contentDescription = app.displayName,
                            modifier = Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(12.dp))
                        )
                    } else {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(accent.copy(alpha = 0.2f))
                        ) {
                            Text(
                                text = app.displayName.take(2).uppercase(),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = accent
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = app.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${app.packageName}${if (app.versionName.isNotBlank()) " • v${app.versionName}" else ""}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Memory,
                                contentDescription = null,
                                tint = EmeraldShield,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            val categoryTag = activeProfile?.categoryLabel ?: "Cá nhân"
                            Text(
                                text = ":prism_clone_$spaceSlotIndex • ${item.profiles.size} hồ sơ • [$categoryTag]",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isContainerVpnActive) EmeraldShield else MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
                Row {
                    IconButton(
                        onClick = onRunDeepAudit,
                        modifier = Modifier.testTag("audit_app_${app.appId}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = "Kiểm toán AI",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(onClick = onDeleteApp) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = "Gỡ khỏi Không gian",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(item.profiles.sortedByDescending { it.isActive }, key = { it.profileId }) { profile ->
                    ProfileSwitchChip(
                        profile = profile,
                        onClick = { onSwitchProfile(profile.profileId) }
                    )
                }
            }

            if (activeProfile != null && FacebookAccountCodec.isFacebookApp(app.packageName, app.blueprintKey, app.displayName)) {
                val linkedAccount = facebookAccounts.firstOrNull { it.profile.profileId == activeProfile.profileId }
                val hasSavedAccount = linkedAccount != null && (
                    linkedAccount.email.isNotBlank() ||
                        linkedAccount.uid.isNotBlank() ||
                        linkedAccount.password.isNotBlank()
                    )
                val isAiCreating = activeProfile.profileId in aiCreatingProfileIds

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(
                        1.dp,
                        if (hasSavedAccount) EmeraldShield.copy(alpha = 0.45f)
                        else ElectricViolet.copy(alpha = 0.45f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            if (hasSavedAccount && linkedAccount != null) {
                                Text(
                                    text = "FB: ${linkedAccount.displayName} (${linkedAccount.status})",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = EmeraldShield,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val sub = buildString {
                                    append(linkedAccount.email.ifBlank { linkedAccount.uid })
                                    if (linkedAccount.twoFactorSecret.isNotBlank()) {
                                        FacebookAccountCodec.computeTotpCode(linkedAccount.twoFactorSecret)?.let { code ->
                                            append(" • 2FA $code")
                                        }
                                    }
                                }
                                Text(
                                    text = sub,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            } else {
                                Text(
                                    text = "Chưa có tài khoản Facebook cho '${activeProfile.profileName}'",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        FilledTonalButton(
                            onClick = {
                                onAutoCreateAiFacebookAccount(app.appId, activeProfile.profileId, app.spaceId)
                            },
                            enabled = !isAiCreating,
                            contentPadding = PaddingValues(horizontal = 10.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("ai_create_fb_clone_${app.appId}")
                        ) {
                            if (isAiCreating) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("AI đang tạo...", maxLines = 1)
                            } else {
                                Icon(
                                    imageVector = Icons.Default.AutoAwesome,
                                    contentDescription = null,
                                    tint = ElectricViolet,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (hasSavedAccount) "AI Tạo lại" else "AI Tạo TK",
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = { activeProfile?.let { onLaunchIsolatedProcess(it) } },
                    enabled = activeProfile != null,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier
                        .weight(1.25f)
                        .height(48.dp)
                        .testTag("launch_isolated_${app.appId}")
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(3.dp))
                    Text("Mở Cô Lập", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }

                FilledTonalButton(
                    onClick = { activeProfile?.let { onOpenWebDock(it) } },
                    enabled = activeProfile != null,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("launch_web_dock_${app.appId}")
                ) {
                    Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(3.dp))
                    Text("Dock", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }

                OutlinedButton(
                    onClick = { activeProfile?.let { onTriggerContainerVpn(it) } },
                    enabled = activeProfile != null,
                    border = BorderStroke(
                        1.dp,
                        if (isContainerVpnActive) EmeraldShield else MaterialTheme.colorScheme.outline
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("container_vpn_trigger_${app.appId}")
                ) {
                    Icon(
                        imageVector = Icons.Default.VpnKey,
                        contentDescription = if (isContainerVpnActive) "Ngắt VPNGate riêng" else "Bật VPNGate riêng cho container",
                        tint = if (isContainerVpnActive) EmeraldShield else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }

                OutlinedButton(
                    onClick = { activeProfile?.let { onLaunchNativeApp(it) } },
                    enabled = activeProfile != null,
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("launch_native_${app.appId}")
                ) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Mở App gốc trên máy", modifier = Modifier.size(18.dp))
                }

                OutlinedButton(
                    onClick = onOpenProfileManager,
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("manage_profiles_${app.appId}")
                ) {
                    Icon(Icons.Default.ManageAccounts, contentDescription = "Quản lý hồ sơ", modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

private data class QuickSocialSuggestion(
    val packageName: String,
    val name: String,
    val accentHex: Long,
    val isInstalledOnDevice: Boolean,
    val installedApp: InstalledAppInfo?,
    val blueprint: SocialBlueprint?
)

@Composable
private fun QuickPackageManagerAddStrip(
    spaceName: String,
    installedDeviceApps: List<InstalledAppInfo>,
    clonedPackagesInSpace: Set<String>,
    cloningPackageName: String?,
    isScanning: Boolean,
    onCloneInstalled: (InstalledAppInfo) -> Unit,
    onCloneBlueprint: (SocialBlueprint, InstalledAppInfo?) -> Unit,
    onViewAllApps: () -> Unit
) {
    val suggestions = remember(installedDeviceApps) {
        val byPkg = installedDeviceApps.associateBy { it.packageName }
        val result = mutableListOf<QuickSocialSuggestion>()
        val seen = mutableSetOf<String>()

        installedDeviceApps.filter { it.isSocialApp }.forEach { app ->
            seen += app.packageName
            result += QuickSocialSuggestion(
                packageName = app.packageName,
                name = app.appName,
                accentHex = app.accentHex,
                isInstalledOnDevice = true,
                installedApp = app,
                blueprint = SocialBlueprintCatalog.findByPackage(app.packageName)
            )
        }
        SocialBlueprintCatalog.presets.forEach { preset ->
            if (seen.add(preset.packageName)) {
                val installedMatch = byPkg[preset.packageName]
                result += QuickSocialSuggestion(
                    packageName = preset.packageName,
                    name = preset.name,
                    accentHex = preset.accentHex,
                    isInstalledOnDevice = installedMatch != null,
                    installedApp = installedMatch,
                    blueprint = preset
                )
            }
        }
        result
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Nhân bản Nhanh Mạng xã hội",
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = "Nhận diện app đã cài trên S24 Ultra • Nhấn 1 chạm vào $spaceName",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(onClick = onViewAllApps) {
                Text(if (isScanning) "Đang quét..." else "Xem tất cả")
            }
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(suggestions, key = { "${it.packageName}_${it.name}" }) { entry ->
                val inSpace = clonedPackagesInSpace.contains(entry.packageName)
                val busy = cloningPackageName == entry.packageName
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(
                        1.dp,
                        if (entry.isInstalledOnDevice || inSpace) EmeraldShield.copy(alpha = 0.55f)
                        else MaterialTheme.colorScheme.outline
                    ),
                    modifier = Modifier
                        .width(128.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .clickable(enabled = !busy) {
                            if (entry.installedApp != null) {
                                onCloneInstalled(entry.installedApp)
                            } else if (entry.blueprint != null) {
                                onCloneBlueprint(entry.blueprint, null)
                            }
                        }
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(12.dp)
                    ) {
                        val bmp = entry.installedApp?.iconBitmap
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = entry.name,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                            )
                        } else {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(entry.accentHex).copy(alpha = 0.2f))
                            ) {
                                Text(
                                    text = entry.name.take(2).uppercase(),
                                    fontWeight = FontWeight.Bold,
                                    color = Color(entry.accentHex)
                                )
                            }
                        }
                        Text(
                            text = entry.name,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                        if (entry.isInstalledOnDevice) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = EmeraldShield,
                                    modifier = Modifier.size(11.dp)
                                )
                                Spacer(modifier = Modifier.width(3.dp))
                                Text(
                                    text = "Đã có trên máy",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = EmeraldShield,
                                    maxLines = 1
                                )
                            }
                        } else {
                            Text(
                                text = when {
                                    busy -> "Đang tạo..."
                                    inSpace -> "Đã thêm ✓"
                                    else -> "+ Nhân bản"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (inSpace) EmeraldShield else MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptySecondSpaceCard(
    spaceName: String,
    installedSocialCount: Int,
    totalInstalledCount: Int,
    onOpenPicker: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(
                    imageVector = Icons.Default.SpaceDashboard,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(32.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "$spaceName đang sẵn sàng",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Đã quét $totalInstalledCount app ($installedSocialCount mạng xã hội). Thêm ứng dụng vào Không gian này để chạy cô lập cùng VPNGate.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            FilledTonalButton(onClick = onOpenPicker, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Chọn ứng dụng từ S24 Ultra")
            }
        }
    }
}

@Composable
private fun SpacePinLockCard(
    space: VirtualSpaceEntity,
    pinError: String?,
    onUnlock: (String) -> Unit
) {
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, Color(space.accentHex).copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        SecureNumericPinPad(
            title = "${space.spaceName} đang khóa",
            subtitle = "Nhập mã PIN bằng bàn phím số bảo mật để mở Không gian cô lập này.",
            errorMessage = pinError,
            accentColor = Color(space.accentHex),
            onSubmitPin = onUnlock,
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp)
        )
    }
}
