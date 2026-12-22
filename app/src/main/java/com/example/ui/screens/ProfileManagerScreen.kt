package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.accounts.FacebookAccountCodec
import com.example.data.local.ClonedAppWithProfiles
import com.example.data.local.ContainerProfileEntity
import com.example.model.UserAgentPreset
import com.example.ui.components.CreateProfileDialog
import com.example.ui.components.EditProfileDialog
import com.example.ui.components.ProfilePinUnlockDialog
import com.example.ui.components.StatusPill
import com.example.ui.components.formatBytes
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.EmeraldShield
import com.example.ui.viewmodel.SmartPlanUiState
import com.example.ui.viewmodel.UnifiedFacebookAccount
import com.example.vpn.VpnConnectionPhase
import com.example.vpn.VpnTunnelState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileManagerScreen(
    appWithProfiles: ClonedAppWithProfiles?,
    vpnTunnelState: VpnTunnelState,
    lastSwitchLatencyMs: Long?,
    smartPlanState: SmartPlanUiState,
    onBack: () -> Unit,
    onCreateProfile: (
        profileName: String,
        alias: String,
        categoryLabel: String,
        uaPreset: UserAgentPreset,
        colorHex: Long,
        blockThirdParty: Boolean,
        blockWebRtc: Boolean,
        dnsShield: Boolean,
        autoWipe: Boolean,
        preferredCountry: String?,
        pinCode: String?,
        notes: String
    ) -> Unit,
    onEditProfileCustomization: (
        profile: ContainerProfileEntity,
        newName: String,
        newAlias: String,
        newCategory: String,
        newColorHex: Long,
        newNotes: String,
        newPin: String?,
        keepExistingPinIfBlank: Boolean
    ) -> Unit,
    onVerifyProfilePin: (ContainerProfileEntity, String) -> Boolean,
    onGenerateAiPlan: (appName: String, goal: String) -> Unit,
    onResetAiPlan: () -> Unit,
    onSwitchProfile: (profileId: String) -> Unit,
    onUpdateHardening: (ContainerProfileEntity) -> Unit,
    onSmartRotateDevice: (ContainerProfileEntity) -> Unit = {},
    onBindVpnNode: (profileId: String) -> Unit,
    onConnectVpn: (ContainerProfileEntity) -> Unit,
    onLaunchSandbox: (profileId: String) -> Unit,
    onClearCacheOnly: (profileId: String) -> Unit,
    onWipeSession: (profileId: String) -> Unit,
    onDeleteProfile: (profileId: String) -> Unit,
    onRunAudit: (ContainerProfileEntity) -> Unit,
    facebookAccounts: List<UnifiedFacebookAccount> = emptyList(),
    aiCreatingProfileIds: Set<String> = emptySet(),
    onAutoCreateAiFacebookAccount: (appId: String, profileId: String, spaceId: String) -> Unit = { _, _, _ -> }
) {
    BackHandler(onBack = onBack)

    var showCreateDialog by remember { mutableStateOf(false) }
    var editingProfile by remember { mutableStateOf<ContainerProfileEntity?>(null) }
    var pendingPinProfile by remember { mutableStateOf<ContainerProfileEntity?>(null) }
    var pendingPinAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var profilePinError by remember { mutableStateOf<String?>(null) }

    if (appWithProfiles == null) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Quản lý Hồ sơ") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại")
                        }
                    }
                )
            }
        ) { padding ->
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                Text("Không tìm thấy dữ liệu container.")
            }
        }
        return
    }

    val app = appWithProfiles.app
    val profiles = appWithProfiles.profiles.sortedByDescending { it.isActive }

    fun runWithProfilePinGate(profile: ContainerProfileEntity, action: () -> Unit) {
        if (!profile.pinHash.isNullOrBlank()) {
            profilePinError = null
            pendingPinProfile = profile
            pendingPinAction = action
        } else {
            action()
        }
    }

    pendingPinProfile?.let { lockedProf ->
        ProfilePinUnlockDialog(
            appName = app.displayName,
            profile = lockedProf,
            errorMessage = profilePinError,
            onDismiss = {
                pendingPinProfile = null
                pendingPinAction = null
                profilePinError = null
            },
            onSubmitPin = { attempt ->
                if (onVerifyProfilePin(lockedProf, attempt)) {
                    val action = pendingPinAction
                    pendingPinProfile = null
                    pendingPinAction = null
                    profilePinError = null
                    action?.invoke()
                } else {
                    profilePinError = "Mã PIN riêng không đúng. Thử lại."
                }
            }
        )
    }

    editingProfile?.let { targetProf ->
        EditProfileDialog(
            profile = targetProf,
            onDismiss = { editingProfile = null },
            onSave = { newName, newAlias, newCategory, newColor, newNotes, newPin, keepExisting ->
                onEditProfileCustomization(
                    targetProf,
                    newName,
                    newAlias,
                    newCategory,
                    newColor,
                    newNotes,
                    newPin,
                    keepExisting
                )
            }
        )
    }

    if (showCreateDialog) {
        CreateProfileDialog(
            appName = app.displayName,
            smartPlanState = smartPlanState,
            onGenerateAiPlan = { goal -> onGenerateAiPlan(app.displayName, goal) },
            onResetAiPlan = onResetAiPlan,
            onDismiss = { showCreateDialog = false },
            onCreate = { name, alias, category, ua, color, block3p, blockRtc, dns, wipe, country, pin, notes ->
                onCreateProfile(name, alias, category, ua, color, block3p, blockRtc, dns, wipe, country, pin, notes)
                showCreateDialog = false
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Hồ sơ • ${app.displayName}",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = "${profiles.size} phân vùng cô lập độc lập",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("profile_manager_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showCreateDialog = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("fab_add_profile")
            ) {
                Icon(Icons.Default.Add, contentDescription = "Thêm hồ sơ mới")
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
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
                            Text(
                                text = "Kiến trúc Cô lập Dữ liệu",
                                style = MaterialTheme.typography.titleMedium
                            )
                            if (lastSwitchLatencyMs != null) {
                                StatusPill(
                                    label = "Switch ${lastSwitchLatencyMs}ms",
                                    accentColor = EmeraldShield
                                )
                            }
                        }
                        Text(
                            text = "Mỗi tài khoản lưu trữ Cookie Jar, Cache, nhãn phân loại, khóa PIN riêng và nút VPNGate hoàn toàn độc lập.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            items(profiles, key = { it.profileId }) { profile ->
                val isFacebookApp = FacebookAccountCodec.isFacebookApp(app.packageName, app.blueprintKey, app.displayName)
                val linkedAccount = facebookAccounts.firstOrNull { it.profile.profileId == profile.profileId }
                ProfileDetailCard(
                    profile = profile,
                    vpnTunnelState = vpnTunnelState,
                    canDelete = profiles.size > 1,
                    isFacebookApp = isFacebookApp,
                    linkedAccount = linkedAccount,
                    isAiCreatingAccount = profile.profileId in aiCreatingProfileIds,
                    onAutoCreateAiAccount = {
                        onAutoCreateAiFacebookAccount(app.appId, profile.profileId, app.spaceId)
                    },
                    onEditCustomization = {
                        runWithProfilePinGate(profile) { editingProfile = profile }
                    },
                    onSwitch = {
                        runWithProfilePinGate(profile) { onSwitchProfile(profile.profileId) }
                    },
                    onUpdateHardening = onUpdateHardening,
                    onSmartRotateDevice = { onSmartRotateDevice(profile) },
                    onBindVpnNode = { onBindVpnNode(profile.profileId) },
                    onConnectVpn = { onConnectVpn(profile) },
                    onLaunchSandbox = {
                        runWithProfilePinGate(profile) { onLaunchSandbox(profile.profileId) }
                    },
                    onClearCacheOnly = { onClearCacheOnly(profile.profileId) },
                    onWipeSession = { onWipeSession(profile.profileId) },
                    onDelete = { onDeleteProfile(profile.profileId) },
                    onRunAudit = { onRunAudit(profile) }
                )
            }

            item { Spacer(modifier = Modifier.height(72.dp)) }
        }
    }
}

@Composable
private fun ProfileDetailCard(
    profile: ContainerProfileEntity,
    vpnTunnelState: VpnTunnelState,
    canDelete: Boolean,
    isFacebookApp: Boolean = false,
    linkedAccount: UnifiedFacebookAccount? = null,
    isAiCreatingAccount: Boolean = false,
    onAutoCreateAiAccount: () -> Unit = {},
    onEditCustomization: () -> Unit,
    onSwitch: () -> Unit,
    onUpdateHardening: (ContainerProfileEntity) -> Unit,
    onSmartRotateDevice: () -> Unit,
    onBindVpnNode: () -> Unit,
    onConnectVpn: () -> Unit,
    onLaunchSandbox: () -> Unit,
    onClearCacheOnly: () -> Unit,
    onWipeSession: () -> Unit,
    onDelete: () -> Unit,
    onRunAudit: () -> Unit
) {
    val accent = Color(profile.avatarColorHex)
    val isVpnConnectedHere = vpnTunnelState.phase == VpnConnectionPhase.CONNECTED &&
        vpnTunnelState.serverIp == profile.boundVpnIp
    val uaPreset = UserAgentPreset.fromNameOrDefault(profile.userAgentPreset)
    val uaLabel = uaPreset.label

    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (profile.isActive) {
                MaterialTheme.colorScheme.surfaceContainerHigh
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            }
        ),
        border = BorderStroke(
            width = if (profile.isActive) 1.5.dp else 1.dp,
            color = if (profile.isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("profile_detail_card_${profile.profileId}")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = 0.22f))
                    ) {
                        Text(
                            text = profile.profileName.take(2).uppercase(),
                            style = MaterialTheme.typography.titleSmall,
                            color = accent
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = profile.profileName,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (!profile.pinHash.isNullOrBlank()) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = "Có PIN riêng",
                                    tint = ElectricViolet,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                            if (profile.isActive) {
                                Spacer(modifier = Modifier.width(6.dp))
                                StatusPill(label = "ĐANG BẬT", accentColor = EmeraldShield)
                            }
                        }
                        Text(
                            text = "${profile.aliasHandle} • [${profile.categoryLabel}] • Cache ${formatBytes(profile.cacheBytes)} • Session ${formatBytes(profile.partitionBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (profile.notes.isNotBlank()) {
                            Text(
                                text = "Ghi chú: ${profile.notes}",
                                style = MaterialTheme.typography.labelSmall,
                                color = accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Row {
                    IconButton(onClick = onEditCustomization) {
                        Icon(
                            Icons.Default.Edit,
                            contentDescription = "Tùy chỉnh tên, nhãn, màu & PIN",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (canDelete) {
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier.testTag("delete_profile_${profile.profileId}")
                        ) {
                            Icon(
                                Icons.Default.DeleteOutline,
                                contentDescription = "Xóa hồ sơ ${profile.profileName}",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // User-Agent & VPNGate Binding Panel
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Thiết bị / UA: $uaLabel",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "GPU: ${uaPreset.gpuRenderer} • ${uaPreset.ramGb}GB RAM",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = onSmartRotateDevice) {
                            Text("Đổi thiết bị")
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (profile.boundVpnIp != null) {
                                    "VPNGate: ${profile.boundVpnCountry} (${profile.boundVpnIp}:${profile.boundVpnPort})"
                                } else {
                                    "Chưa gán nút VPNGate.net"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isVpnConnectedHere) EmeraldShield else MaterialTheme.colorScheme.primary
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(
                                onClick = onBindVpnNode,
                                modifier = Modifier.testTag("bind_vpn_${profile.profileId}")
                            ) {
                                Text("Chọn VPN")
                            }
                            if (profile.boundVpnIp != null && !isVpnConnectedHere) {
                                TextButton(onClick = onConnectVpn) {
                                    Text("Kết nối", color = EmeraldShield)
                                }
                            }
                        }
                    }
                }
            }

            // Hardening Switches
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                CompactHardeningToggle(
                    label = "Chặn Cookie bên thứ ba",
                    checked = profile.blockThirdPartyCookies,
                    onCheckedChange = { onUpdateHardening(profile.copy(blockThirdPartyCookies = it)) }
                )
                CompactHardeningToggle(
                    label = "Chặn rò rỉ WebRTC IP",
                    checked = profile.blockWebRtcLeak,
                    onCheckedChange = { onUpdateHardening(profile.copy(blockWebRtcLeak = it)) }
                )
                CompactHardeningToggle(
                    label = "DNS Shield & DoNotTrack / GPC",
                    checked = profile.dnsShieldEnabled,
                    onCheckedChange = { onUpdateHardening(profile.copy(dnsShieldEnabled = it)) }
                )
                CompactHardeningToggle(
                    label = "Fake Canvas / WebGL / RAM Fingerprint",
                    checked = profile.fingerprintShieldEnabled,
                    onCheckedChange = { onUpdateHardening(profile.copy(fingerprintShieldEnabled = it)) }
                )
                CompactHardeningToggle(
                    label = "Tự xóa phiên khi đóng Sandbox",
                    checked = profile.autoWipeOnExit,
                    onCheckedChange = { onUpdateHardening(profile.copy(autoWipeOnExit = it)) }
                )
            }

            if (isFacebookApp) {
                val hasSavedAccount = linkedAccount != null && (
                    linkedAccount.email.isNotBlank() ||
                        linkedAccount.uid.isNotBlank() ||
                        linkedAccount.password.isNotBlank()
                    )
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
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(12.dp)
                    ) {
                        if (hasSavedAccount && linkedAccount != null) {
                            Text(
                                text = "Tài khoản Facebook: ${linkedAccount.displayName} (${linkedAccount.status})",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = EmeraldShield
                            )
                            Text(
                                text = "Email/UID: ${linkedAccount.email.ifBlank { linkedAccount.uid }}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (linkedAccount.twoFactorSecret.isNotBlank()) {
                                val totp = FacebookAccountCodec.computeTotpCode(linkedAccount.twoFactorSecret)
                                Text(
                                    text = "2FA Secret: ${linkedAccount.twoFactorSecret}${totp?.let { " • TOTP: $it" }.orEmpty()}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        } else {
                            Text(
                                text = "Hồ sơ nhân bản này chưa có tài khoản Facebook riêng.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        FilledTonalButton(
                            onClick = onAutoCreateAiAccount,
                            enabled = !isAiCreatingAccount,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("profile_ai_create_fb_${profile.profileId}")
                        ) {
                            if (isAiCreatingAccount) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("AI đang suy nghĩ & tạo tài khoản...")
                            } else {
                                Icon(
                                    imageVector = Icons.Default.AutoAwesome,
                                    contentDescription = null,
                                    tint = ElectricViolet,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    if (hasSavedAccount) "AI Suy nghĩ & Tạo lại tài khoản FB"
                                    else "AI Tự suy nghĩ & Tạo tài khoản Facebook"
                                )
                            }
                        }
                    }
                }
            }

            // Actions
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (!profile.isActive) {
                    Button(
                        onClick = onSwitch,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("switch_to_profile_${profile.profileId}")
                    ) {
                        Icon(Icons.Default.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Chuyển đổi")
                    }
                } else {
                    Button(
                        onClick = onLaunchSandbox,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("launch_profile_${profile.profileId}")
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Mở Sandbox")
                    }
                }

                FilledTonalButton(
                    onClick = onClearCacheOnly,
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("clear_cache_profile_${profile.profileId}")
                ) {
                    Icon(Icons.Default.CleaningServices, contentDescription = "Dọn Cache giữ đăng nhập", modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Dọn Cache")
                }

                OutlinedButton(
                    onClick = onRunAudit,
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("audit_profile_${profile.profileId}")
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = "Kiểm toán AI", modifier = Modifier.size(18.dp))
                }

                OutlinedButton(
                    onClick = onWipeSession,
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("wipe_profile_${profile.profileId}")
                ) {
                    Icon(
                        Icons.Default.DeleteOutline,
                        contentDescription = "Đăng xuất & Xóa sạch phiên",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactHardeningToggle(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
