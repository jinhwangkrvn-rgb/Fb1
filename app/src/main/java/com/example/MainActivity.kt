package com.example

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ManageAccounts
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.SpaceDashboard
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.outlined.ManageAccounts
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.SpaceDashboard
import androidx.compose.material.icons.outlined.VpnKey
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.data.local.ClonedAppEntity
import com.example.data.local.ContainerProfileEntity
import com.example.data.local.VirtualSpaceEntity
import com.example.data.local.VpnServerEntity
import com.example.model.Routes
import com.example.ui.components.MasterLockScreen
import com.example.ui.components.StealthCalculatorDisguiseScreen
import com.example.ui.screens.AccountsScreen
import com.example.ui.screens.AiAgentsHubScreen
import com.example.ui.screens.ContainerSandboxScreen
import com.example.ui.screens.ProfileManagerScreen
import com.example.ui.screens.SecondSpaceHomeScreen
import com.example.ui.screens.VpnGateScreen
import com.example.ui.theme.PrismVaultTheme
import com.example.ui.viewmodel.BatchSpaceLaunchTarget
import com.example.ui.viewmodel.VaultViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        configureAppCheck(this, intent)

        enableEdgeToEdge()

        setContent {
            PrismVaultTheme {
                PrismVaultApp()
            }
        }
    }
}

private data class TopNavItem(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val topNavItems = listOf(
    TopNavItem(
        route = Routes.DASHBOARD,
        labelRes = R.string.nav_containers,
        selectedIcon = Icons.Filled.SpaceDashboard,
        unselectedIcon = Icons.Outlined.SpaceDashboard,
        testTag = "nav_tab_spaces"
    ),
    TopNavItem(
        route = Routes.ACCOUNTS,
        labelRes = R.string.nav_accounts,
        selectedIcon = Icons.Filled.ManageAccounts,
        unselectedIcon = Icons.Outlined.ManageAccounts,
        testTag = "nav_tab_accounts"
    ),
    TopNavItem(
        route = Routes.VPNGATE,
        labelRes = R.string.nav_vpngate,
        selectedIcon = Icons.Filled.VpnKey,
        unselectedIcon = Icons.Outlined.VpnKey,
        testTag = "nav_tab_vpngate"
    ),
    TopNavItem(
        route = Routes.AI_SECURITY,
        labelRes = R.string.nav_ai_shield,
        selectedIcon = Icons.Filled.Psychology,
        unselectedIcon = Icons.Outlined.Psychology,
        testTag = "nav_tab_ai"
    )
)

private sealed interface PendingVpnTarget {
    data class ProfileTarget(
        val app: ClonedAppEntity,
        val profile: ContainerProfileEntity,
        val server: VpnServerEntity? = null
    ) : PendingVpnTarget

    data class SpaceTarget(
        val space: VirtualSpaceEntity,
        val server: VpnServerEntity? = null
    ) : PendingVpnTarget

    data class BatchLaunchTarget(
        val primaryVpnSpace: VirtualSpaceEntity?,
        val launchTargets: List<BatchSpaceLaunchTarget>
    ) : PendingVpnTarget
}

@Composable
fun PrismVaultApp(
    viewModel: VaultViewModel = viewModel()
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    val spaces by viewModel.spaces.collectAsStateWithLifecycle()
    val activeSpace by viewModel.activeSpace.collectAsStateWithLifecycle()
    val isSpaceLocked by viewModel.isActiveSpaceLocked.collectAsStateWithLifecycle()
    val pinError by viewModel.pinError.collectAsStateWithLifecycle()
    val hasMasterPin by viewModel.hasMasterPin.collectAsStateWithLifecycle()
    val isMasterLocked by viewModel.isMasterLocked.collectAsStateWithLifecycle()
    val masterPinError by viewModel.masterPinError.collectAsStateWithLifecycle()
    val isStealthDisguiseActive by viewModel.isStealthDisguiseActive.collectAsStateWithLifecycle()
    val activeSpaceApps by viewModel.activeSpaceApps.collectAsStateWithLifecycle()
    val activeSpaceTasks by viewModel.activeSpaceTasks.collectAsStateWithLifecycle()
    val allTasks by viewModel.allTasks.collectAsStateWithLifecycle()
    val appsWithProfiles by viewModel.appsWithProfiles.collectAsStateWithLifecycle()
    val installedDeviceApps by viewModel.installedDeviceApps.collectAsStateWithLifecycle()
    val isScanningApps by viewModel.isScanningApps.collectAsStateWithLifecycle()
    val cloningPackageName by viewModel.cloningPackageName.collectAsStateWithLifecycle()
    val lastIsolatedReceipt by viewModel.lastIsolatedReceipt.collectAsStateWithLifecycle()
    val clonedAppIcons by viewModel.clonedAppIcons.collectAsStateWithLifecycle()
    val vpnServers by viewModel.vpnServers.collectAsStateWithLifecycle()
    val vpnTunnelState by viewModel.vpnTunnelState.collectAsStateWithLifecycle()
    val containerVpnTunnels by viewModel.containerVpnTunnels.collectAsStateWithLifecycle()
    val workProfileStatus by viewModel.workProfileStatus.collectAsStateWithLifecycle()
    val hardwareTelemetry by viewModel.hardwareTelemetry.collectAsStateWithLifecycle()
    val vpnSyncState by viewModel.vpnSyncState.collectAsStateWithLifecycle()
    val aiAuditState by viewModel.aiAuditState.collectAsStateWithLifecycle()
    val aiAgentState by viewModel.aiAgentState.collectAsStateWithLifecycle()
    val smartPlanState by viewModel.smartPlanState.collectAsStateWithLifecycle()
    val quickNodeInsight by viewModel.quickNodeInsight.collectAsStateWithLifecycle()
    val chatMessages by viewModel.chatMessages.collectAsStateWithLifecycle()
    val chatError by viewModel.chatError.collectAsStateWithLifecycle()
    val isChatSending by viewModel.isChatSending.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val lastSwitchLatencyMs by viewModel.lastSwitchLatencyMs.collectAsStateWithLifecycle()
    val bindingTargetProfileId by viewModel.bindingTargetProfileId.collectAsStateWithLifecycle()
    val bindingTargetSpaceId by viewModel.bindingTargetSpaceId.collectAsStateWithLifecycle()
    val unifiedFacebookAccounts by viewModel.unifiedFacebookAccounts.collectAsStateWithLifecycle()
    val aiAgents by viewModel.aiAgents.collectAsStateWithLifecycle()
    val aiCreatingProfileIds by viewModel.aiCreatingProfileIds.collectAsStateWithLifecycle()
    val batchWallCheckState by viewModel.batchWallCheckState.collectAsStateWithLifecycle()
    val groqDiagnosticState by viewModel.groqDiagnosticState.collectAsStateWithLifecycle()
    val autoFillAgent by viewModel.autoFillAgent.collectAsStateWithLifecycle()
    val mlKitOcrDebugEvents by viewModel.mlKitOcrDebugEvents.collectAsStateWithLifecycle()
    val isMlKitOcrDebugPaused by viewModel.isMlKitOcrDebugPaused.collectAsStateWithLifecycle()

    if (isStealthDisguiseActive) {
        StealthCalculatorDisguiseScreen(
            hasMasterPin = hasMasterPin,
            onTryUnlockWithPin = viewModel::unlockMasterApp,
            onExitStealthMode = { viewModel.setStealthDisguiseMode(false) }
        )
        return
    }

    if (isMasterLocked) {
        MasterLockScreen(
            errorMessage = masterPinError,
            onUnlock = viewModel::unlockMasterApp
        )
        return
    }

    var pendingVpnTarget by remember { mutableStateOf<PendingVpnTarget?>(null) }

    fun executePendingTarget(target: PendingVpnTarget) {
        when (target) {
            is PendingVpnTarget.ProfileTarget -> {
                viewModel.connectVpnForProfile(target.app, target.profile, target.server)
            }
            is PendingVpnTarget.SpaceTarget -> {
                viewModel.connectVpnForSpace(target.space, target.server)
            }
            is PendingVpnTarget.BatchLaunchTarget -> {
                if (target.primaryVpnSpace != null && !target.primaryVpnSpace.boundVpnIp.isNullOrBlank()) {
                    viewModel.connectVpnForSpace(target.primaryVpnSpace)
                }
                viewModel.launchBatchIsolatedAiRegistration(
                    targets = target.launchTargets,
                    callerContext = context
                )
            }
        }
    }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val currentTarget = pendingVpnTarget
        if (result.resultCode == Activity.RESULT_OK) {
            currentTarget?.let { executePendingTarget(it) }
        } else if (currentTarget is PendingVpnTarget.BatchLaunchTarget) {
            viewModel.setStatusBannerMessage(
                "Chưa cấp quyền VPN — đang mở ${currentTarget.launchTargets.size} không gian với mạng trực tiếp & Chạy AI."
            )
            viewModel.launchBatchIsolatedAiRegistration(
                targets = currentTarget.launchTargets,
                callerContext = context
            )
        }
        pendingVpnTarget = null
    }

    val workProfileProvisionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        viewModel.onWorkProfileProvisionResult(result.resultCode == Activity.RESULT_OK)
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        pendingVpnTarget?.let { target ->
            val consentIntent = viewModel.prepareVpnIntent()
            if (consentIntent != null) {
                vpnPermissionLauncher.launch(consentIntent)
            } else {
                executePendingTarget(target)
                pendingVpnTarget = null
            }
        }
    }

    fun launchWithVpnConsent(target: PendingVpnTarget) {
        pendingVpnTarget = target
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val notifGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!notifGranted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                return
            }
        }
        val consentIntent = viewModel.prepareVpnIntent()
        if (consentIntent != null) {
            vpnPermissionLauncher.launch(consentIntent)
        } else {
            executePendingTarget(target)
            pendingVpnTarget = null
        }
    }

    fun requestVpnConnection(
        app: ClonedAppEntity,
        profile: ContainerProfileEntity,
        explicitServer: VpnServerEntity? = null
    ) {
        launchWithVpnConsent(PendingVpnTarget.ProfileTarget(app, profile, explicitServer))
    }

    fun requestSpaceVpnConnection(
        space: VirtualSpaceEntity,
        explicitServer: VpnServerEntity? = null
    ) {
        launchWithVpnConsent(PendingVpnTarget.SpaceTarget(space, explicitServer))
    }

    fun requestBatchVpnAndLaunch(
        primaryVpnSpace: VirtualSpaceEntity?,
        launchTargets: List<BatchSpaceLaunchTarget>
    ) {
        if (primaryVpnSpace != null && !primaryVpnSpace.boundVpnIp.isNullOrBlank()) {
            launchWithVpnConsent(PendingVpnTarget.BatchLaunchTarget(primaryVpnSpace, launchTargets))
        } else {
            viewModel.launchBatchIsolatedAiRegistration(
                targets = launchTargets,
                callerContext = context
            )
        }
    }

    val showTopLevelChrome = currentRoute in listOf(
        Routes.DASHBOARD,
        Routes.ACCOUNTS,
        Routes.VPNGATE,
        Routes.AI_SECURITY
    )

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.statusBars,
            bottomBar = {
                if (showTopLevelChrome && !useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.navigationBarsPadding()
                    ) {
                        topNavItems.forEach { item ->
                            val selected = currentRoute == item.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(item.route) {
                                        popUpTo(Routes.DASHBOARD) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = stringResource(item.labelRes)
                                    )
                                },
                                label = { Text(stringResource(item.labelRes)) },
                                modifier = Modifier.testTag(item.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (showTopLevelChrome && useRail) {
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                        topNavItems.forEach { item ->
                            val selected = currentRoute == item.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(item.route) {
                                        popUpTo(Routes.DASHBOARD) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = stringResource(item.labelRes)
                                    )
                                },
                                label = { Text(stringResource(item.labelRes)) },
                                modifier = Modifier.testTag(item.testTag)
                            )
                        }
                    }
                }

                Box(
                    contentAlignment = Alignment.TopCenter,
                    modifier = Modifier
                        .fillMaxSize()
                        .weight(1f)
                ) {
                    val contentModifier = if (currentRoute?.startsWith("container_sandbox") == true) {
                        Modifier.fillMaxSize()
                    } else {
                        Modifier
                            .fillMaxSize()
                            .widthIn(max = 760.dp)
                    }

                    NavHost(
                        navController = navController,
                        startDestination = Routes.DASHBOARD,
                        modifier = contentModifier
                    ) {
                        composable(Routes.DASHBOARD) {
                            SecondSpaceHomeScreen(
                                spaces = spaces,
                                activeSpace = activeSpace,
                                isSpaceLocked = isSpaceLocked,
                                pinError = pinError,
                                hasMasterPin = hasMasterPin,
                                activeSpaceApps = activeSpaceApps,
                                activeSpaceTasks = activeSpaceTasks,
                                aiAgentState = aiAgentState,
                                installedDeviceApps = installedDeviceApps,
                                isScanningApps = isScanningApps,
                                cloningPackageName = cloningPackageName,
                                lastIsolatedReceipt = lastIsolatedReceipt,
                                clonedAppIcons = clonedAppIcons,
                                hardwareTelemetry = hardwareTelemetry,
                                workProfileStatus = workProfileStatus,
                                vpnSyncState = vpnSyncState,
                                vpnTunnelState = vpnTunnelState,
                                containerVpnTunnels = containerVpnTunnels,
                                lastSwitchLatencyMs = lastSwitchLatencyMs,
                                statusBanner = statusBanner,
                                onDismissBanner = viewModel::clearStatusBanner,
                                onRunAiAgentDirective = { directive ->
                                    viewModel.runAiAgentDirective(directive, autoSwitchToFirstCreated = true)
                                },
                                onOpenAiAgentTab = {
                                    navController.navigate(Routes.AI_SECURITY) {
                                        popUpTo(Routes.DASHBOARD) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                onExecuteAllAutoTasks = {
                                    viewModel.executeAllAutoTasksInActiveSpace(
                                        callerContext = context,
                                        onRequestVpnConsent = { space -> requestSpaceVpnConnection(space) }
                                    )
                                },
                                onExecuteSpaceTask = { task ->
                                    viewModel.executeSpaceTask(
                                        task = task,
                                        callerContext = context,
                                        onRequestVpnConsent = { space -> requestSpaceVpnConnection(space) }
                                    )
                                },
                                onToggleSpaceTaskDone = viewModel::toggleSpaceTaskDone,
                                onDeleteSpaceTask = viewModel::deleteSpaceTask,
                                onAddManualSpaceTask = viewModel::addManualTaskToActiveSpace,
                                onSwitchSpace = viewModel::switchSpace,
                                onCreateSpace = viewModel::createSpace,
                                onUnlockSpace = viewModel::unlockActiveSpace,
                                onLockSpace = viewModel::lockActiveSpace,
                                onSetSpacePin = viewModel::setPinForActiveSpace,
                                onDeleteSpace = viewModel::deleteSpace,
                                onSaveMasterPin = viewModel::setMasterPin,
                                onLockMasterAppNow = viewModel::lockMasterAppNow,
                                onEnableStealthMode = { viewModel.setStealthDisguiseMode(true) },
                                onVerifyProfilePin = viewModel::verifyProfilePin,
                                onClearProfileCacheOnly = viewModel::clearProfileCacheOnly,
                                onClearAllCachesOnly = viewModel::clearAllCachesOnly,
                                onCleanBeforeCloning = viewModel::cleanAppBeforeCloning,
                                onRescanDeviceApps = viewModel::scanInstalledDeviceApps,
                                onCloneInstalledApp = { installed ->
                                    viewModel.cloneInstalledApp(installed)
                                },
                                onCloneSocialBlueprint = { blueprint, installedMatch ->
                                    viewModel.cloneSocialBlueprint(blueprint, installedMatch)
                                },
                                onCloneCustomApp = { name, pkg, url, initial ->
                                    viewModel.cloneCustomSocialApp(
                                        displayName = name,
                                        packageName = pkg,
                                        launchUrl = url,
                                        initialProfileName = initial
                                    )
                                },
                                onSwitchProfile = viewModel::switchActiveProfile,
                                onOpenProfileManager = { appId ->
                                    navController.navigate(Routes.profileManager(appId))
                                },
                                onOpenWebDockSandbox = { appId, profileId ->
                                    navController.navigate(Routes.containerSandbox(appId, profileId))
                                },
                                onLaunchIsolatedProcess = { app, profile ->
                                    viewModel.launchIsolatedProcessSandbox(
                                        app = app,
                                        profile = profile,
                                        callerContext = context
                                    )
                                },
                                onLaunchNativeApp = { app, profile ->
                                    val space = activeSpace
                                    if (!profile.boundVpnIp.isNullOrBlank()) {
                                        requestVpnConnection(app, profile)
                                    } else if (space != null && !space.boundVpnIp.isNullOrBlank() &&
                                        vpnTunnelState.phase != com.example.vpn.VpnConnectionPhase.CONNECTED
                                    ) {
                                        requestSpaceVpnConnection(space)
                                    }
                                    viewModel.launchClonedNativeApp(app, profile)
                                },
                                onRunDeepAudit = { item ->
                                    val activeProf = item.profiles.firstOrNull { it.isActive }
                                        ?: item.profiles.firstOrNull()
                                    if (activeProf != null) {
                                        viewModel.runDeepSecurityAudit(item.app, activeProf)
                                        navController.navigate(Routes.AI_SECURITY)
                                    }
                                },
                                onConnectSpaceVpn = { space ->
                                    requestSpaceVpnConnection(space)
                                },
                                onQuickPickCountryVpn = { spaceId, code ->
                                    viewModel.selectBestVpnNodeForSpace(spaceId, code) { updatedSpace, pickedServer ->
                                        requestSpaceVpnConnection(updatedSpace, pickedServer)
                                    }
                                },
                                onOpenVpnDirectoryForSpace = { spaceId ->
                                    viewModel.setBindingTargetSpace(spaceId)
                                    navController.navigate(Routes.VPNGATE)
                                },
                                onRefreshVpnDirectory = viewModel::syncVpnGateServers,
                                onDisconnectVpn = { viewModel.disconnectVpn(null) },
                                onSmartRotateSpaceDevice = viewModel::smartRotateDeviceForSpace,
                                onSelectSpaceDevicePreset = viewModel::setSpaceDevicePreset,
                                onUpdateSpaceShield = viewModel::updateSpaceShieldSettings,
                                onUpdateSpaceGeoLocale = viewModel::updateSpaceGeoLocaleSettings,
                                onSyncSpaceGeoToVpn = viewModel::syncSpaceGeoLocaleToVpn,
                                onTriggerContainerVpn = { app, profile ->
                                    val containerKey = "${app.appId}:${profile.profileId}"
                                    val existing = containerVpnTunnels[containerKey]
                                    if (existing?.phase == com.example.vpn.VpnConnectionPhase.CONNECTED) {
                                        viewModel.disconnectVpn(containerKey)
                                    } else {
                                        requestVpnConnection(app, profile)
                                    }
                                },
                                onProvisionWorkProfile = {
                                    try {
                                        workProfileProvisionLauncher.launch(viewModel.buildWorkProfileProvisionIntent())
                                    } catch (_: Exception) {
                                        viewModel.onWorkProfileProvisionResult(false)
                                        viewModel.openSamsungContainerSettings()
                                    }
                                },
                                onOpenSamsungContainerSettings = viewModel::openSamsungContainerSettings,
                                onDeleteApp = viewModel::deleteClonedApp,
                                facebookAccounts = unifiedFacebookAccounts,
                                aiCreatingProfileIds = aiCreatingProfileIds,
                                onAutoCreateAiFacebookAccount = { appId, profileId, spaceId ->
                                    viewModel.autoCreateAiFacebookAccountForProfile(appId, profileId, spaceId)
                                },
                                onBatchCreateSpaces = { createCount, openCount, preferredCountry ->
                                    viewModel.batchCreateSpacesAndRegisterFacebook(
                                        createCount = createCount,
                                        openCount = openCount,
                                        preferredCountry = preferredCountry
                                    ) { primaryVpnSpace, launchTargets ->
                                        requestBatchVpnAndLaunch(primaryVpnSpace, launchTargets)
                                    }
                                }
                            )
                        }

                        composable(Routes.ACCOUNTS) {
                            AccountsScreen(
                                accounts = unifiedFacebookAccounts,
                                spaces = spaces,
                                activeSpaceId = activeSpace?.spaceId,
                                statusBanner = statusBanner,
                                batchWallCheckState = batchWallCheckState,
                                onStartBatchWallCheck = viewModel::startBatchWallCheck,
                                onCancelBatchWallCheck = viewModel::cancelBatchWallCheck,
                                onDismissBatchWallCheck = viewModel::dismissBatchWallCheckSummary,
                                onDismissBanner = viewModel::clearStatusBanner,
                                onSaveAccount = viewModel::createOrSaveFacebookAccount,
                                onImportAccountsText = viewModel::importFacebookAccountsText,
                                onExportText = viewModel::exportFacebookAccountsText,
                                onShareExport = viewModel::buildFacebookAccountsExportShareIntent,
                                onLaunchIsolated = { acc ->
                                    viewModel.launchIsolatedProcessSandbox(
                                        app = acc.app,
                                        profile = acc.profile,
                                        callerContext = context
                                    )
                                },
                                onLaunchBatchIsolated = { selectedAccounts, autoStartAi ->
                                    viewModel.launchBatchIsolatedAccounts(
                                        accounts = selectedAccounts,
                                        callerContext = context,
                                        autoStartAi = autoStartAi
                                    )
                                },
                                onOpenWebDock = { acc ->
                                    viewModel.switchActiveProfile(acc.app.appId, acc.profile.profileId)
                                    navController.navigate(Routes.containerSandbox(acc.app.appId, acc.profile.profileId))
                                },
                                onDeleteAccount = viewModel::deleteFacebookAccount,
                                onAiAutoFill = viewModel::generateAiAccountAutoFill
                            )
                        }

                        composable(Routes.VPNGATE) {
                            VpnGateScreen(
                                servers = vpnServers,
                                vpnSyncState = vpnSyncState,
                                vpnTunnelState = vpnTunnelState,
                                bindingTargetProfileId = bindingTargetProfileId,
                                bindingTargetSpaceId = bindingTargetSpaceId,
                                spaces = spaces,
                                appsWithProfiles = appsWithProfiles,
                                quickNodeInsight = quickNodeInsight,
                                onRefreshServers = viewModel::syncVpnGateServers,
                                onCancelBindingMode = {
                                    viewModel.setBindingTargetProfile(null)
                                    viewModel.setBindingTargetSpace(null)
                                },
                                onBindServerToTarget = { targetProfileId, server ->
                                    viewModel.bindServerToProfile(targetProfileId, server)
                                    navController.popBackStack()
                                },
                                onBindServerToSpace = { targetSpaceId, server ->
                                    viewModel.bindServerToSpace(targetSpaceId, server)
                                    spaces.firstOrNull { it.spaceId == targetSpaceId }?.let { space ->
                                        requestSpaceVpnConnection(space, server)
                                    }
                                    navController.popBackStack()
                                },
                                onConnectWithServer = { server ->
                                    val currentSpace = activeSpace
                                    if (currentSpace != null) {
                                        requestSpaceVpnConnection(currentSpace, server)
                                    }
                                },
                                onDisconnectVpn = { viewModel.disconnectVpn(null) },
                                onAnalyzeNodeQuick = viewModel::analyzeVpnNodeQuick,
                                onExportOvpn = viewModel::buildOvpnShareIntent
                            )
                        }

                        composable(Routes.AI_SECURITY) {
                            AiAgentsHubScreen(
                                aiAgents = aiAgents,
                                agentState = aiAgentState,
                                totalSpacesCount = spaces.size,
                                totalTasksCount = allTasks.size,
                                chatMessages = chatMessages,
                                chatError = chatError,
                                isChatSending = isChatSending,
                                onSaveAgent = viewModel::createOrUpdateAiAgent,
                                onDeleteAgent = viewModel::deleteAiAgent,
                                onRunAgentDirective = { directive ->
                                    viewModel.runAiAgentDirective(directive, autoSwitchToFirstCreated = true)
                                },
                                onResetAgent = viewModel::resetAiAgentState,
                                onGoToCreatedSpace = { targetSpaceId ->
                                    viewModel.switchSpace(targetSpaceId)
                                    navController.navigate(Routes.DASHBOARD) {
                                        popUpTo(Routes.DASHBOARD) { saveState = true }
                                        launchSingleTop = true
                                    }
                                },
                                onSendChat = viewModel::sendArchitectChatMessage,
                                onResetChat = viewModel::resetArchitectChat,
                                groqDiagnostic = groqDiagnosticState,
                                onPingGroqEnv = { viewModel.pingGroqApi() },
                                onPingGroqCustomKey = { customKey, sourceLabel ->
                                    viewModel.pingGroqApi(
                                        overrideApiKey = customKey,
                                        keySourceLabel = sourceLabel
                                    )
                                },
                                onPingAgent = viewModel::pingAgent,
                                onQuickSaveGroqKey = viewModel::saveAndPingQuickGroqKey,
                                autoFillAgent = autoFillAgent,
                                onAssignAutoFillAgent = viewModel::assignAutoFillAgent,
                                onUpdateAutoFillPolicy = viewModel::updateAutoFillAgentPolicy,
                                mlKitOcrEvents = mlKitOcrDebugEvents,
                                isMlKitOcrPaused = isMlKitOcrDebugPaused,
                                onToggleMlKitOcrPause = viewModel::toggleMlKitOcrDebugPaused,
                                onClearMlKitOcrEvents = viewModel::clearMlKitOcrDebugEvents
                            )
                        }

                        composable(
                            route = Routes.PROFILE_MANAGER,
                            arguments = listOf(navArgument("appId") { type = NavType.StringType })
                        ) { entry ->
                            val appId = entry.arguments?.getString("appId").orEmpty()
                            val appItem = appsWithProfiles.firstOrNull { it.app.appId == appId }

                            ProfileManagerScreen(
                                appWithProfiles = appItem,
                                vpnTunnelState = vpnTunnelState,
                                lastSwitchLatencyMs = lastSwitchLatencyMs,
                                smartPlanState = smartPlanState,
                                onBack = { navController.popBackStack() },
                                onCreateProfile = { name, alias, category, ua, color, block3p, blockRtc, dns, wipe, country, pin, notes ->
                                    viewModel.createProfileForApp(
                                        appId = appId,
                                        profileName = name,
                                        aliasHandle = alias,
                                        categoryLabel = category,
                                        userAgentPreset = ua,
                                        avatarColorHex = color,
                                        blockThirdPartyCookies = block3p,
                                        blockWebRtcLeak = blockRtc,
                                        dnsShieldEnabled = dns,
                                        autoWipeOnExit = wipe,
                                        preferredCountryCode = country,
                                        pinCode = pin,
                                        notes = notes
                                    )
                                },
                                onEditProfileCustomization = viewModel::updateProfileCustomization,
                                onVerifyProfilePin = viewModel::verifyProfilePin,
                                onGenerateAiPlan = viewModel::generateSmartProfilePlan,
                                onResetAiPlan = viewModel::resetSmartPlanState,
                                onSwitchProfile = { profileId ->
                                    viewModel.switchActiveProfile(appId, profileId)
                                },
                                onUpdateHardening = viewModel::updateProfileHardening,
                                onSmartRotateDevice = viewModel::smartRotateDeviceForProfile,
                                onBindVpnNode = { profileId ->
                                    viewModel.setBindingTargetProfile(profileId)
                                    navController.navigate(Routes.VPNGATE)
                                },
                                onConnectVpn = { profile ->
                                    appItem?.let { requestVpnConnection(it.app, profile) }
                                },
                                onLaunchSandbox = { profileId ->
                                    navController.navigate(Routes.containerSandbox(appId, profileId))
                                },
                                onClearCacheOnly = { profileId ->
                                    viewModel.clearProfileCacheOnly(appId, profileId)
                                },
                                onWipeSession = { profileId ->
                                    viewModel.wipeProfilePartitionData(appId, profileId)
                                },
                                onDeleteProfile = { profileId ->
                                    viewModel.deleteProfile(appId, profileId)
                                },
                                onRunAudit = { profile ->
                                    appItem?.let {
                                        viewModel.runDeepSecurityAudit(it.app, profile)
                                        navController.navigate(Routes.AI_SECURITY)
                                    }
                                },
                                facebookAccounts = unifiedFacebookAccounts,
                                aiCreatingProfileIds = aiCreatingProfileIds,
                                onAutoCreateAiFacebookAccount = { targetAppId, targetProfileId, targetSpaceId ->
                                    viewModel.autoCreateAiFacebookAccountForProfile(targetAppId, targetProfileId, targetSpaceId)
                                }
                            )
                        }

                        composable(
                            route = Routes.CONTAINER_SANDBOX,
                            arguments = listOf(
                                navArgument("appId") { type = NavType.StringType },
                                navArgument("profileId") { type = NavType.StringType }
                            )
                        ) { entry ->
                            val appId = entry.arguments?.getString("appId").orEmpty()
                            val profileId = entry.arguments?.getString("profileId").orEmpty()
                            val appItem = appsWithProfiles.firstOrNull { it.app.appId == appId }
                            val targetSpace = spaces.firstOrNull { it.spaceId == appItem?.app?.spaceId } ?: activeSpace
                            val targetSpaceApps = targetSpace?.let { sp ->
                                appsWithProfiles.filter { it.app.spaceId == sp.spaceId }
                            } ?: activeSpaceApps
                            val activeProfId = appItem?.app?.activeProfileId ?: profileId
                            val linkedUnified = unifiedFacebookAccounts.firstOrNull {
                                it.profile.profileId == activeProfId &&
                                    (it.email.isNotBlank() || it.uid.isNotBlank() || it.password.isNotBlank())
                            }
                            val linkedAccountEntity = linkedUnified?.let { u ->
                                com.example.data.local.FacebookAccountEntity(
                                    accountId = u.accountId,
                                    spaceId = u.space?.spaceId ?: u.app.spaceId,
                                    appId = u.app.appId,
                                    profileId = u.profile.profileId,
                                    uid = u.uid,
                                    password = u.password,
                                    email = u.email,
                                    twoFactorSecret = u.twoFactorSecret,
                                    cookieString = u.cookieString,
                                    configSpec = u.configSpec,
                                    displayName = u.displayName,
                                    status = u.status,
                                    updatedAt = u.updatedAt
                                )
                            }

                            ContainerSandboxScreen(
                                appWithProfiles = appItem,
                                allSpaceApps = targetSpaceApps,
                                initialProfileId = profileId,
                                vpnTunnelState = vpnTunnelState,
                                lastSwitchLatencyMs = lastSwitchLatencyMs,
                                spaceVpnIp = targetSpace?.boundVpnIp,
                                spaceVpnCountry = targetSpace?.boundVpnCountry,
                                spaceVpnCountryShort = targetSpace?.boundVpnCountryShort,
                                spaceGeoSyncEnabled = targetSpace?.geoLocaleSyncEnabled ?: true,
                                spaceGeoCountryCode = targetSpace?.geoCountryCode ?: "AUTO",
                                onSwitchProfile = { targetProfileId ->
                                    viewModel.switchActiveProfile(appId, targetProfileId)
                                },
                                onJumpToAccountInSpace = { targetAppId, targetProfileId ->
                                    viewModel.switchActiveProfile(targetAppId, targetProfileId)
                                    navController.navigate(Routes.containerSandbox(targetAppId, targetProfileId)) {
                                        popUpTo(Routes.CONTAINER_SANDBOX) { inclusive = true }
                                    }
                                },
                                onVerifyProfilePin = viewModel::verifyProfilePin,
                                onToggleUserAgentPreset = viewModel::switchUserAgentPresetForProfile,
                                onUpdateHardening = viewModel::updateProfileHardening,
                                onSmartRotateDevice = viewModel::smartRotateDeviceForProfile,
                                onClearCacheOnly = viewModel::clearProfileCacheOnly,
                                onSnapshotCookies = viewModel::snapshotSandboxCookies,
                                onWipeProfileOnExit = viewModel::wipeProfilePartitionData,
                                onConnectVpn = { profile ->
                                    appItem?.let { requestVpnConnection(it.app, profile) }
                                },
                                linkedFacebookAccount = linkedAccountEntity,
                                onAutoCreateAiAccount = viewModel::autoCreateAiFacebookAccountForProfile,
                                onBack = { navController.popBackStack() }
                            )
                        }
                    }
                }
            }
        }
    }
}
