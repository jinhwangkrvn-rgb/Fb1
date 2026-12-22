package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.ManageAccounts
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.accounts.BatchWallCheckState
import com.example.data.accounts.FacebookAccountCodec
import com.example.data.accounts.WallCheckItemResult
import com.example.data.accounts.WallCheckVerdict
import com.example.data.local.VirtualSpaceEntity
import com.example.ui.components.StatusPill
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.EmeraldShield
import com.example.ui.viewmodel.AiAccountAutoFillResult
import com.example.ui.viewmodel.UnifiedFacebookAccount
import kotlinx.coroutines.delay

private val FacebookBlue = Color(0xFF1877F2)

@Composable
fun AccountsScreen(
    accounts: List<UnifiedFacebookAccount>,
    spaces: List<VirtualSpaceEntity>,
    activeSpaceId: String?,
    statusBanner: String?,
    batchWallCheckState: BatchWallCheckState,
    onStartBatchWallCheck: (List<UnifiedFacebookAccount>) -> Unit,
    onCancelBatchWallCheck: () -> Unit,
    onDismissBatchWallCheck: () -> Unit,
    onDismissBanner: () -> Unit,
    onSaveAccount: (
        existingAccountId: String?,
        existingAppId: String?,
        existingProfileId: String?,
        targetSpaceId: String,
        displayName: String,
        uid: String,
        password: String,
        email: String,
        twoFactorSecret: String,
        cookieString: String,
        configSpec: String,
        status: String
    ) -> Unit,
    onImportAccountsText: (rawText: String, targetSpaceId: String?, createSeparateSpacePerAccount: Boolean) -> Unit,
    onExportText: (List<UnifiedFacebookAccount>) -> String,
    onShareExport: (List<UnifiedFacebookAccount>, (Intent) -> Unit, (String) -> Unit) -> Unit,
    onLaunchIsolated: (UnifiedFacebookAccount) -> Unit,
    onLaunchBatchIsolated: (List<UnifiedFacebookAccount>, Boolean) -> Unit = { _, _ -> },
    onOpenWebDock: (UnifiedFacebookAccount) -> Unit,
    onDeleteAccount: (UnifiedFacebookAccount, deleteContainerProfileToo: Boolean) -> Unit,
    onAiAutoFill: (( (AiAccountAutoFillResult) -> Unit, (String) -> Unit ) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current

    var searchQuery by remember { mutableStateOf("") }
    var selectedSpaceFilterId by remember { mutableStateOf<String?>(null) }
    var selectedStatusFilter by remember { mutableStateOf<String?>(null) }
    var onlyWithCookie by remember { mutableStateOf(false) }
    var onlyWith2Fa by remember { mutableStateOf(false) }
    var selectedProfileIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var autoStartAiOnBatch by remember { mutableStateOf(false) }

    var showImportDialog by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var editingAccount by remember { mutableStateOf<UnifiedFacebookAccount?>(null) }
    var showAddNewDialog by remember { mutableStateOf(false) }
    var pendingDeleteTarget by remember { mutableStateOf<UnifiedFacebookAccount?>(null) }

    // Tick every second only when there is at least one account with a 2FA secret
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val hasAny2Fa = remember(accounts) { accounts.any { it.twoFactorSecret.isNotBlank() } }
    LaunchedEffect(hasAny2Fa) {
        if (hasAny2Fa) {
            while (true) {
                nowMillis = System.currentTimeMillis()
                delay(1000L)
            }
        }
    }

    val filteredAccounts = remember(
        accounts,
        searchQuery,
        selectedSpaceFilterId,
        selectedStatusFilter,
        onlyWithCookie,
        onlyWith2Fa
    ) {
        val q = searchQuery.trim().lowercase()
        accounts.filter { acc ->
            val spaceMatch = selectedSpaceFilterId == null || acc.space?.spaceId == selectedSpaceFilterId
            val statusMatch = selectedStatusFilter == null || acc.status.equals(selectedStatusFilter, ignoreCase = true)
            val cookieMatch = !onlyWithCookie || acc.cookieString.isNotBlank()
            val twoFaMatch = !onlyWith2Fa || acc.twoFactorSecret.isNotBlank()
            val queryMatch = q.isEmpty() ||
                acc.uid.lowercase().contains(q) ||
                acc.email.lowercase().contains(q) ||
                acc.displayName.lowercase().contains(q) ||
                acc.configSpec.lowercase().contains(q) ||
                acc.space?.spaceName?.lowercase()?.contains(q) == true
            spaceMatch && statusMatch && cookieMatch && twoFaMatch && queryMatch
        }
    }

    val selectedTargets = remember(filteredAccounts, selectedProfileIds) {
        if (selectedProfileIds.isEmpty()) emptyList()
        else filteredAccounts.filter { it.profile.profileId in selectedProfileIds }
    }
    val wallCheckTargets = selectedTargets.ifEmpty { filteredAccounts }
    val batchLaunchTargets = selectedTargets.ifEmpty { filteredAccounts }

    if (showImportDialog) {
        ImportAccountsDialog(
            spaces = spaces,
            defaultSpaceId = activeSpaceId,
            onDismiss = { showImportDialog = false },
            onConfirmImport = { rawText, targetSpaceId, separateSpaces ->
                onImportAccountsText(rawText, targetSpaceId, separateSpaces)
                showImportDialog = false
            }
        )
    }

    if (showExportDialog) {
        ExportAccountsDialog(
            accounts = filteredAccounts,
            exportContent = onExportText(filteredAccounts),
            onDismiss = { showExportDialog = false },
            onShareFile = {
                onShareExport(
                    filteredAccounts,
                    { chooser -> context.startActivity(chooser) },
                    { err -> Toast.makeText(context, err, Toast.LENGTH_SHORT).show() }
                )
            }
        )
    }

    if (showAddNewDialog || editingAccount != null) {
        AccountEditorDialog(
            existing = editingAccount,
            spaces = spaces,
            defaultSpaceId = editingAccount?.space?.spaceId ?: activeSpaceId ?: spaces.firstOrNull()?.spaceId.orEmpty(),
            onAiAutoFill = onAiAutoFill,
            onDismiss = {
                showAddNewDialog = false
                editingAccount = null
            },
            onSave = { spaceId, name, uid, pass, email, twoFa, cookie, cfg, status ->
                val target = editingAccount
                onSaveAccount(
                    target?.accountId,
                    target?.app?.appId,
                    target?.profile?.profileId,
                    spaceId,
                    name,
                    uid,
                    pass,
                    email,
                    twoFa,
                    cookie,
                    cfg,
                    status
                )
                showAddNewDialog = false
                editingAccount = null
            }
        )
    }

    pendingDeleteTarget?.let { target ->
        var removeContainerProfile by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { pendingDeleteTarget = null },
            title = { Text("Xóa tài khoản Facebook?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Xóa '${target.displayName}'${if (target.uid.isNotBlank()) " (UID ${target.uid})" else ""} khỏi danh sách quản lý.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { removeContainerProfile = !removeContainerProfile }
                    ) {
                        Checkbox(
                            checked = removeContainerProfile,
                            onCheckedChange = { removeContainerProfile = it }
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Xóa luôn hồ sơ & cookie khỏi Không gian '${target.space?.spaceName ?: ""}'",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        selectedProfileIds = selectedProfileIds - target.profile.profileId
                        onDeleteAccount(target, removeContainerProfile)
                        pendingDeleteTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Xóa")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteTarget = null }) {
                    Text("Hủy")
                }
            }
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Hero Summary & Bulk Import/Export Controls
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, FacebookBlue.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth()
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
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(FacebookBlue.copy(alpha = 0.2f))
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ManageAccounts,
                                    contentDescription = null,
                                    tint = FacebookBlue
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "Quản lý Tài khoản Facebook",
                                    style = MaterialTheme.typography.titleLarge
                                )
                                Text(
                                    text = "Tổng hợp từ tất cả Không gian • Định dạng chuẩn 6 trường",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val withCookie = accounts.count { it.cookieString.isNotBlank() }
                        val with2Fa = accounts.count { it.twoFactorSecret.isNotBlank() }
                        StatusPill(
                            label = "${accounts.size} Tài khoản",
                            accentColor = FacebookBlue
                        )
                        StatusPill(
                            label = "$withCookie Cookie",
                            accentColor = EmeraldShield
                        )
                        StatusPill(
                            label = "$with2Fa 2FA",
                            accentColor = ElectricViolet
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Định dạng: Uid|password|email|2FA|cookie|cấu hình",
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            onClick = { showImportDialog = true },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("accounts_import_button")
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Nhập")
                        }
                        FilledTonalButton(
                            onClick = { showExportDialog = true },
                            enabled = filteredAccounts.isNotEmpty(),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("accounts_export_button")
                        ) {
                            Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Xuất (${filteredAccounts.size})")
                        }
                        OutlinedButton(
                            onClick = { showAddNewDialog = true },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("accounts_add_button")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "Thêm tài khoản Facebook")
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (batchWallCheckState.isRunning) {
                            Button(
                                onClick = onCancelBatchWallCheck,
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("accounts_stop_wall_check_button")
                            ) {
                                Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Dừng Check (${batchWallCheckState.completed}/${batchWallCheckState.total})", maxLines = 1)
                            }
                        } else {
                            FilledTonalButton(
                                onClick = { onStartBatchWallCheck(wallCheckTargets) },
                                enabled = wallCheckTargets.isNotEmpty(),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("accounts_batch_check_wall_button")
                            ) {
                                Icon(Icons.Default.FactCheck, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                val labelSuffix = if (selectedTargets.isNotEmpty()) {
                                    "đã chọn (${selectedTargets.size})"
                                } else {
                                    "hàng loạt (${filteredAccounts.size})"
                                }
                                Text("Check Wall $labelSuffix", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                selectedProfileIds = if (selectedProfileIds.size == filteredAccounts.size && filteredAccounts.isNotEmpty()) {
                                    emptySet()
                                } else {
                                    filteredAccounts.map { it.profile.profileId }.toSet()
                                }
                            },
                            enabled = filteredAccounts.isNotEmpty(),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("accounts_select_all_button")
                        ) {
                            Icon(Icons.Default.SelectAll, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (selectedTargets.isNotEmpty()) "Bỏ (${selectedTargets.size})" else "Chọn hết",
                                maxLines = 1
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            onClick = { onLaunchBatchIsolated(batchLaunchTargets, autoStartAiOnBatch) },
                            enabled = batchLaunchTargets.isNotEmpty(),
                            colors = ButtonDefaults.buttonColors(containerColor = FacebookBlue),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("accounts_batch_launch_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            val openLabel = if (selectedTargets.isNotEmpty()) {
                                "Mở đã chọn (${minOf(selectedTargets.size, 4)}${if (selectedTargets.size > 4) "/${selectedTargets.size}" else ""})"
                            } else {
                                "Mở hàng loạt (${minOf(filteredAccounts.size, 4)})"
                            }
                            Text(openLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }

                        FilterChip(
                            selected = autoStartAiOnBatch,
                            onClick = { autoStartAiOnBatch = !autoStartAiOnBatch },
                            label = { Text("Kèm AI", maxLines = 1) },
                            leadingIcon = if (autoStartAiOnBatch) {
                                {
                                    Icon(
                                        Icons.Default.AutoAwesome,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            } else null,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("accounts_batch_ai_toggle")
                        )
                    }
                }
            }
        }

        if (selectedTargets.isNotEmpty()) {
            item {
                BatchSelectionActionBar(
                    selectedCount = selectedTargets.size,
                    autoStartAi = autoStartAiOnBatch,
                    isBatchChecking = batchWallCheckState.isRunning,
                    onToggleAutoStartAi = { autoStartAiOnBatch = !autoStartAiOnBatch },
                    onClearSelection = { selectedProfileIds = emptySet() },
                    onLaunchSelected = { onLaunchBatchIsolated(selectedTargets, autoStartAiOnBatch) },
                    onCheckSelectedWall = { onStartBatchWallCheck(selectedTargets) }
                )
            }
        }

        if (batchWallCheckState.isRunning || batchWallCheckState.total > 0) {
            item {
                BatchWallCheckProgressCard(
                    state = batchWallCheckState,
                    onCancel = onCancelBatchWallCheck,
                    onDismiss = onDismissBatchWallCheck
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

        // 2. Search & Space/Status Filter Strip
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Tìm UID, email, tên tài khoản, không gian...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("accounts_search_input")
                )

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = selectedSpaceFilterId == null && selectedStatusFilter == null,
                            onClick = {
                                selectedSpaceFilterId = null
                                selectedStatusFilter = null
                            },
                            label = { Text("Tất cả") }
                        )
                    }
                    items(listOf("LIVE", "DIE", "CHECKPOINT", "NEW"), key = { "st_$it" }) { st ->
                        FilterChip(
                            selected = selectedStatusFilter == st,
                            onClick = {
                                selectedStatusFilter = if (selectedStatusFilter == st) null else st
                            },
                            label = { Text(st) }
                        )
                    }
                    items(spaces, key = { it.spaceId }) { space ->
                        FilterChip(
                            selected = selectedSpaceFilterId == space.spaceId,
                            onClick = {
                                selectedSpaceFilterId = if (selectedSpaceFilterId == space.spaceId) null else space.spaceId
                            },
                            label = { Text(space.spaceName) }
                        )
                    }
                    item {
                        FilterChip(
                            selected = onlyWithCookie,
                            onClick = { onlyWithCookie = !onlyWithCookie },
                            label = { Text("Có Cookie") }
                        )
                    }
                    item {
                        FilterChip(
                            selected = onlyWith2Fa,
                            onClick = { onlyWith2Fa = !onlyWith2Fa },
                            label = { Text("Có 2FA") }
                        )
                    }
                }
            }
        }

        // 3. Account List or Empty State
        if (filteredAccounts.isEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ManageAccounts,
                            contentDescription = null,
                            tint = FacebookBlue,
                            modifier = Modifier.size(44.dp)
                        )
                        Text(
                            text = if (accounts.isEmpty()) {
                                "Chưa có tài khoản Facebook nào trong các Không gian"
                            } else {
                                "Không có tài khoản nào khớp bộ lọc"
                            },
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Nhấn 'Nhập' để dán danh sách Uid|password|email|2FA|cookie|cấu hình, hoặc nhân bản Facebook ở tab Không gian — hệ thống sẽ tự động gom về đây.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(filteredAccounts, key = { it.profile.profileId }) { account ->
                val isSelected = account.profile.profileId in selectedProfileIds
                val wallResult = batchWallCheckState.resultsByProfileId[account.profile.profileId]
                FacebookAccountCard(
                    account = account,
                    nowMillis = nowMillis,
                    isSelected = isSelected,
                    wallCheckResult = wallResult,
                    isBatchChecking = batchWallCheckState.isRunning,
                    onToggleSelect = {
                        selectedProfileIds = if (isSelected) {
                            selectedProfileIds - account.profile.profileId
                        } else {
                            selectedProfileIds + account.profile.profileId
                        }
                    },
                    onCheckSingleWall = { onStartBatchWallCheck(listOf(account)) },
                    onCopyValue = { label, text ->
                        clipboard.setText(AnnotatedString(text))
                        Toast.makeText(context, "Đã sao chép $label", Toast.LENGTH_SHORT).show()
                    },
                    onCopyLine = {
                        clipboard.setText(AnnotatedString(account.toExportLine()))
                        Toast.makeText(context, "Đã sao chép dòng Uid|password|email|2FA|cookie|cấu hình", Toast.LENGTH_SHORT).show()
                    },
                    onLaunchIsolated = { onLaunchIsolated(account) },
                    onOpenWebDock = { onOpenWebDock(account) },
                    onEdit = { editingAccount = account },
                    onDelete = { pendingDeleteTarget = account }
                )
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun BatchSelectionActionBar(
    selectedCount: Int,
    autoStartAi: Boolean,
    isBatchChecking: Boolean,
    onToggleAutoStartAi: () -> Unit,
    onClearSelection: () -> Unit,
    onLaunchSelected: () -> Unit,
    onCheckSelectedWall: () -> Unit
) {
    val concurrentCount = minOf(selectedCount, 4)
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)),
        border = BorderStroke(1.dp, FacebookBlue.copy(alpha = 0.7f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("accounts_batch_selection_bar")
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Đã chọn $selectedCount tài khoản",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (selectedCount > 4) {
                            "Mở tối đa 4 cửa sổ cô lập (:prism_clone_0..3) cùng lúc"
                        } else {
                            "Mỗi tài khoản sẽ mở ở 1 tiến trình cô lập riêng"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selectedCount > 4) AmberCaution else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(
                    onClick = onClearSelection,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("accounts_clear_selection_button")
                ) {
                    Text("Bỏ chọn")
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = onLaunchSelected,
                    colors = ButtonDefaults.buttonColors(containerColor = FacebookBlue),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("accounts_batch_launch_selected_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Mở $concurrentCount tài khoản${if (autoStartAi) " + AI" else ""}",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                FilledTonalButton(
                    onClick = onCheckSelectedWall,
                    enabled = !isBatchChecking,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("accounts_batch_check_selected_button")
                ) {
                    Icon(Icons.Default.FactCheck, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Wall", maxLines = 1)
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleAutoStartAi)
            ) {
                Checkbox(
                    checked = autoStartAi,
                    onCheckedChange = { onToggleAutoStartAi() },
                    modifier = Modifier.minimumInteractiveComponentSize()
                )
                Text(
                    text = "Tự động bật AI Agent sau khi mở hàng loạt",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

@Composable
private fun BatchWallCheckProgressCard(
    state: BatchWallCheckState,
    onCancel: () -> Unit,
    onDismiss: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        border = BorderStroke(
            1.dp,
            if (state.isRunning) FacebookBlue.copy(alpha = 0.65f) else EmeraldShield.copy(alpha = 0.6f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("batch_wall_check_progress_card")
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
                    if (state.isRunning) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(
                            Icons.Default.FactCheck,
                            contentDescription = null,
                            tint = EmeraldShield,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Check Wall Hàng Loạt (${state.completed}/${state.total})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                if (state.isRunning) {
                    TextButton(onClick = onCancel) {
                        Text("Dừng", color = MaterialTheme.colorScheme.error)
                    }
                } else {
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Đóng tóm tắt check wall", modifier = Modifier.size(18.dp))
                    }
                }
            }

            LinearProgressIndicator(
                progress = { state.progressFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                StatusPill(label = "LIVE: ${state.liveCount}", accentColor = EmeraldShield)
                StatusPill(label = "DIE: ${state.dieCount}", accentColor = MaterialTheme.colorScheme.error)
                StatusPill(label = "CP: ${state.checkpointCount}", accentColor = AmberCaution)
                if (state.errorCount > 0) {
                    StatusPill(label = "Lỗi: ${state.errorCount}", accentColor = MaterialTheme.colorScheme.outline)
                }
            }

            if (state.currentTargetLabel.isNotBlank()) {
                Text(
                    text = state.currentTargetLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun FacebookAccountCard(
    account: UnifiedFacebookAccount,
    nowMillis: Long,
    isSelected: Boolean,
    wallCheckResult: WallCheckItemResult?,
    isBatchChecking: Boolean,
    onToggleSelect: () -> Unit,
    onCheckSingleWall: () -> Unit,
    onCopyValue: (label: String, text: String) -> Unit,
    onCopyLine: () -> Unit,
    onLaunchIsolated: () -> Unit,
    onOpenWebDock: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    var showPassword by remember { mutableStateOf(false) }
    val spaceAccent = account.space?.let { Color(it.accentHex) } ?: FacebookBlue
    val statusColor = when (account.status.uppercase()) {
        "LIVE" -> EmeraldShield
        "DIE", "CHECKPOINT", "LOCKED" -> MaterialTheme.colorScheme.error
        else -> AmberCaution
    }
    val liveOtp = remember(account.twoFactorSecret, nowMillis / 1000L) {
        if (account.twoFactorSecret.isNotBlank()) {
            FacebookAccountCodec.computeTotpCode(account.twoFactorSecret, nowMillis)
        } else null
    }
    val otpRemaining = remember(nowMillis / 1000L) {
        FacebookAccountCodec.totpRemainingSeconds(nowMillis)
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            }
        ),
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else spaceAccent.copy(alpha = 0.45f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("fb_account_card_${account.profile.profileId}")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            // Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Checkbox(
                        checked = isSelected,
                        onCheckedChange = { onToggleSelect() },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("accounts_select_${account.profile.profileId}")
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(FacebookBlue.copy(alpha = 0.2f))
                    ) {
                        Text(
                            text = "FB",
                            color = FacebookBlue,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = account.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${account.space?.spaceName ?: "Không gian"} • :prism_clone_${account.space?.processSlotIndex ?: account.app.isolatedSlotIndex}" +
                                (account.space?.boundVpnIp?.let { " • IP $it (${account.space.boundVpnCountryShort ?: "VPN"})" } ?: ""),
                            style = MaterialTheme.typography.labelSmall,
                            color = spaceAccent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusPill(label = account.status, accentColor = statusColor)
                    IconButton(
                        onClick = onCheckSingleWall,
                        enabled = !isBatchChecking,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("accounts_check_wall_${account.profile.profileId}")
                    ) {
                        Icon(
                            Icons.Default.FactCheck,
                            contentDescription = "Check Wall tài khoản này",
                            tint = EmeraldShield,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onCopyLine,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            Icons.Default.ContentCopy,
                            contentDescription = "Sao chép 1 dòng đầy đủ",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            if (wallCheckResult != null) {
                val badgeColor = when (wallCheckResult.verdict) {
                    WallCheckVerdict.LIVE -> EmeraldShield
                    WallCheckVerdict.DIE, WallCheckVerdict.CHECKPOINT -> MaterialTheme.colorScheme.error
                    WallCheckVerdict.ERROR -> AmberCaution
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = badgeColor.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Check Wall: ${wallCheckResult.detail}",
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeColor,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            // Credentials Matrix
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(10.dp)
                ) {
                    CredentialFieldRow(
                        label = "UID",
                        value = account.uid.ifBlank { "Chưa có UID" },
                        hasValue = account.uid.isNotBlank(),
                        onCopy = { onCopyValue("UID", account.uid) }
                    )
                    CredentialFieldRow(
                        label = "Email",
                        value = account.email.ifBlank { "Chưa có Email" },
                        hasValue = account.email.isNotBlank(),
                        onCopy = { onCopyValue("Email", account.email) }
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Mật khẩu:",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(68.dp)
                        )
                        Text(
                            text = when {
                                account.password.isBlank() -> "Chưa lưu"
                                showPassword -> account.password
                                else -> "••••••••"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (account.password.isNotBlank()) {
                            IconButton(
                                onClick = { showPassword = !showPassword },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = "Hiện hoặc ẩn mật khẩu",
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            IconButton(
                                onClick = { onCopyValue("Mật khẩu", account.password) },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = "Sao chép mật khẩu",
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    // 2FA Row with live TOTP code if valid Base32 secret
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "2FA:",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(68.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            if (liveOtp != null) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Default.Key,
                                        contentDescription = null,
                                        tint = EmeraldShield,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "$liveOtp (${otpRemaining}s)",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontFamily = FontFamily.Monospace,
                                        color = EmeraldShield
                                    )
                                }
                            }
                            Text(
                                text = account.twoFactorSecret.ifBlank { "Chưa có mã 2FA" },
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (liveOtp != null) {
                            IconButton(
                                onClick = { onCopyValue("mã OTP 2FA", liveOtp) },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    Icons.Default.ContentCopy,
                                    contentDescription = "Sao chép mã OTP",
                                    tint = EmeraldShield,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        } else if (account.twoFactorSecret.isNotBlank()) {
                            IconButton(
                                onClick = { onCopyValue("khóa 2FA", account.twoFactorSecret) },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    Icons.Default.ContentCopy,
                                    contentDescription = "Sao chép khóa 2FA",
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    CredentialFieldRow(
                        label = "Cookie",
                        value = account.cookieString.ifBlank { "Chưa có cookie (sẽ tự lưu khi đăng nhập)" },
                        hasValue = account.cookieString.isNotBlank(),
                        onCopy = { onCopyValue("Cookie", account.cookieString) }
                    )

                    CredentialFieldRow(
                        label = "Cấu hình",
                        value = account.configSpec.ifBlank { "Mặc định Không gian" },
                        hasValue = account.configSpec.isNotBlank(),
                        onCopy = { onCopyValue("Cấu hình", account.configSpec) }
                    )
                }
            }

            // Action Buttons
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = onLaunchIsolated,
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("accounts_launch_isolated_${account.profile.profileId}")
                ) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Mở cô lập", maxLines = 1)
                }
                FilledTonalButton(
                    onClick = onOpenWebDock,
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("accounts_open_dock_${account.profile.profileId}")
                ) {
                    Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Dock", maxLines = 1)
                }
                IconButton(
                    onClick = onEdit,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("accounts_edit_${account.profile.profileId}")
                ) {
                    Icon(Icons.Default.Edit, contentDescription = "Chỉnh sửa tài khoản")
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("accounts_delete_${account.profile.profileId}")
                ) {
                    Icon(
                        Icons.Default.DeleteOutline,
                        contentDescription = "Xóa tài khoản",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
private fun CredentialFieldRow(
    label: String,
    value: String,
    hasValue: Boolean,
    onCopy: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = "$label:",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(68.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            fontFamily = if (hasValue) FontFamily.Monospace else FontFamily.Default,
            color = if (hasValue) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (hasValue) {
            IconButton(
                onClick = onCopy,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.ContentCopy,
                    contentDescription = "Sao chép $label",
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun ImportAccountsDialog(
    spaces: List<VirtualSpaceEntity>,
    defaultSpaceId: String?,
    onDismiss: () -> Unit,
    onConfirmImport: (rawText: String, targetSpaceId: String?, createSeparateSpacePerAccount: Boolean) -> Unit
) {
    val context = LocalContext.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current

    var rawText by remember { mutableStateOf("") }
    var selectedSpaceId by remember { mutableStateOf(defaultSpaceId ?: spaces.firstOrNull()?.spaceId) }
    var separateSpacePerAccount by remember { mutableStateOf(false) }

    val parsedPreview = remember(rawText) {
        FacebookAccountCodec.parseImportBlock(rawText)
    }

    val openDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                if (!text.isNullOrBlank()) {
                    rawText = text
                }
            } catch (e: Exception) {
                Toast.makeText(context, "Không đọc được file: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nhập tài khoản Facebook") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "Mỗi dòng 1 tài khoản theo định dạng:\nUid|password|email|2FA|cookie|cấu hình",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val clip = clipboard.getText()?.text.orEmpty()
                            if (clip.isNotBlank()) rawText = clip
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Dán")
                    }
                    OutlinedButton(
                        onClick = { openDocLauncher.launch(arrayOf("text/*", "*/*")) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.FileOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Chọn .txt")
                    }
                }

                OutlinedTextField(
                    value = rawText,
                    onValueChange = { rawText = it },
                    label = { Text("Danh sách tài khoản") },
                    placeholder = {
                        Text("100089123456|Pass123|user@vookmail.com|JBSWY3DPEHPK3PXP|c_user=100089123456;xs=abc|device=GALAXY_S26_ULTRA;vpn=JP")
                    },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("import_accounts_text_input")
                )

                if (rawText.isNotBlank()) {
                    Text(
                        text = "Hợp lệ: ${parsedPreview.accounts.size} dòng" +
                            if (parsedPreview.skippedLines > 0) " • Bỏ qua: ${parsedPreview.skippedLines}" else "",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (parsedPreview.accounts.isNotEmpty()) EmeraldShield else MaterialTheme.colorScheme.error
                    )
                }

                HorizontalDivider()

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Tạo 1 Không gian riêng cho mỗi dòng",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = separateSpacePerAccount,
                        onCheckedChange = { separateSpacePerAccount = it }
                    )
                }

                if (!separateSpacePerAccount && spaces.isNotEmpty()) {
                    Text(
                        text = "Không gian đích mặc định:",
                        style = MaterialTheme.typography.labelMedium
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(spaces, key = { it.spaceId }) { space ->
                            FilterChip(
                                selected = selectedSpaceId == space.spaceId,
                                onClick = { selectedSpaceId = space.spaceId },
                                label = { Text(space.spaceName) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirmImport(rawText, selectedSpaceId, separateSpacePerAccount) },
                enabled = parsedPreview.accounts.isNotEmpty(),
                modifier = Modifier.testTag("import_accounts_confirm_button")
            ) {
                Text("Nhập (${parsedPreview.accounts.size})")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Hủy") }
        }
    )
}

@Composable
private fun ExportAccountsDialog(
    accounts: List<UnifiedFacebookAccount>,
    exportContent: String,
    onDismiss: () -> Unit,
    onShareFile: () -> Unit
) {
    val context = LocalContext.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current

    val saveFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use {
                    it.write(exportContent)
                }
                Toast.makeText(context, "Đã lưu ${accounts.size} tài khoản ra file.", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(context, "Lỗi lưu file: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Xuất ${accounts.size} tài khoản Facebook") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "Định dạng: Uid|password|email|2FA|cookie|cấu hình",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                OutlinedTextField(
                    value = exportContent,
                    onValueChange = {},
                    readOnly = true,
                    minLines = 5,
                    maxLines = 10,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("export_accounts_preview_text")
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Button(
                        onClick = {
                            clipboard.setText(AnnotatedString(exportContent))
                            Toast.makeText(context, "Đã sao chép ${accounts.size} tài khoản.", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("export_copy_all_button")
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Copy")
                    }
                    FilledTonalButton(
                        onClick = { saveFileLauncher.launch("fb_accounts_${System.currentTimeMillis()}.txt") },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("export_save_file_button")
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Lưu .txt")
                    }
                }
                OutlinedButton(
                    onClick = onShareFile,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("export_share_button")
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Chia sẻ file xuất")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Đóng") }
        }
    )
}

@Composable
private fun AccountEditorDialog(
    existing: UnifiedFacebookAccount?,
    spaces: List<VirtualSpaceEntity>,
    defaultSpaceId: String,
    onAiAutoFill: (( (AiAccountAutoFillResult) -> Unit, (String) -> Unit ) -> Unit)? = null,
    onDismiss: () -> Unit,
    onSave: (
        targetSpaceId: String,
        displayName: String,
        uid: String,
        password: String,
        email: String,
        twoFactorSecret: String,
        cookieString: String,
        configSpec: String,
        status: String
    ) -> Unit
) {
    val context = LocalContext.current
    var selectedSpaceId by remember { mutableStateOf(defaultSpaceId) }
    var displayName by remember { mutableStateOf(existing?.displayName.orEmpty()) }
    var uid by remember { mutableStateOf(existing?.uid.orEmpty()) }
    var password by remember { mutableStateOf(existing?.password.orEmpty()) }
    var email by remember { mutableStateOf(existing?.email.orEmpty()) }
    var twoFa by remember { mutableStateOf(existing?.twoFactorSecret.orEmpty()) }
    var cookie by remember { mutableStateOf(existing?.cookieString.orEmpty()) }
    var configSpec by remember { mutableStateOf(existing?.configSpec.orEmpty()) }
    var status by remember { mutableStateOf(existing?.status ?: "LIVE") }
    var isAiGenerating by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Thêm tài khoản Facebook" else "Sửa tài khoản Facebook") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                if (onAiAutoFill != null) {
                    Button(
                        onClick = {
                            isAiGenerating = true
                            onAiAutoFill(
                                { res ->
                                    isAiGenerating = false
                                    displayName = res.displayName
                                    uid = res.uid
                                    password = res.password
                                    email = res.email
                                    twoFa = res.twoFactorSecret
                                    configSpec = res.configSpec
                                    Toast.makeText(context, "Đã tự động điền hồ sơ & 2FA bằng Gemini AI!", Toast.LENGTH_SHORT).show()
                                },
                                { err ->
                                    isAiGenerating = false
                                    Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                                }
                            )
                        },
                        enabled = !isAiGenerating,
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricViolet),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("account_editor_ai_autofill_button")
                    ) {
                        if (isAiGenerating) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Gemini AI đang tạo thông tin...")
                        } else {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Tự động điền AI (1 Chạm)")
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                }

                if (existing == null && spaces.isNotEmpty()) {
                    Text("Không gian:", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(spaces, key = { it.spaceId }) { space ->
                            FilterChip(
                                selected = selectedSpaceId == space.spaceId,
                                onClick = { selectedSpaceId = space.spaceId },
                                label = { Text(space.spaceName) }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("Tên hiển thị") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = uid,
                    onValueChange = { uid = it },
                    label = { Text("UID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Email") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = twoFa,
                    onValueChange = { twoFa = it },
                    label = { Text("2FA Secret") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = cookie,
                    onValueChange = { cookie = it },
                    label = { Text("Cookie (c_user=...;xs=...)") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = configSpec,
                    onValueChange = { configSpec = it },
                    label = { Text("Cấu hình (device=...;vpn=...;shield=...)") },
                    minLines = 2,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Trạng thái:", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(listOf("LIVE", "DIE", "NEW", "CHECKPOINT", "LOCKED")) { st ->
                        FilterChip(
                            selected = status == st,
                            onClick = { status = st },
                            label = { Text(st) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        selectedSpaceId,
                        displayName,
                        uid,
                        password,
                        email,
                        twoFa,
                        cookie,
                        configSpec,
                        status
                    )
                },
                modifier = Modifier.testTag("account_editor_save_button")
            ) {
                Text("Lưu")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Hủy") }
        }
    )
}
