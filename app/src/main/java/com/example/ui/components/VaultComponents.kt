package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.ContainerProfileEntity
import com.example.isolation.GeoConsistencyReport
import com.example.isolation.GeoConsistencyStatus
import com.example.isolation.GeoLocaleSyncEngine
import com.example.isolation.ShieldInjectionEngine
import com.example.model.ProfileCategoryPresets
import com.example.model.UserAgentPreset
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldShield
import com.example.ui.viewmodel.SmartPlanUiState

fun formatBytes(bytes: Long): String {
    return when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${"%.1f".format(bytes / 1024.0)} KB"
        else -> "${"%.2f".format(bytes / (1024.0 * 1024.0))} MB"
    }
}

@Composable
fun StatusPill(
    label: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.semantics(mergeDescendants = true) {},
        shape = RoundedCornerShape(50),
        color = accentColor.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.4f))
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = accentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun ProfileSwitchChip(
    profile: ContainerProfileEntity,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isActive = profile.isActive
    val accent = Color(profile.avatarColorHex)
    val borderColor = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
    val bgColor = if (isActive) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f)
    }

    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("profile_switch_chip_${profile.profileId}"),
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        border = BorderStroke(if (isActive) 1.5.dp else 1.dp, borderColor)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(if (isActive) EmeraldShield else accent)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = profile.profileName,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!profile.pinHash.isNullOrBlank()) {
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "Có mã PIN riêng",
                            tint = accent,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
                val vpnLabel = profile.boundVpnCountryShort?.let { "VPN: $it" } ?: profile.categoryLabel
                Text(
                    text = "${profile.aliasHandle} • $vpnLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (isActive) {
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = "Đang kích hoạt",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
fun CustomCloneDialog(
    onDismiss: () -> Unit,
    onConfirm: (name: String, packageName: String, url: String, initialProfile: String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var packageName by remember { mutableStateOf("com.social.custom") }
    var url by remember { mutableStateOf("https://") }
    var initialProfile by remember { mutableStateOf("Hồ sơ Chính") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Nhân bản Ứng dụng / URL Tùy chỉnh",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "Tạo phân vùng container cô lập riêng cho nền tảng mạng xã hội hoặc trang web bất kỳ.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Tên hiển thị *") },
                    placeholder = { Text("VD: Facebook Bán hàng / Bluesky") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("custom_clone_name_input")
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("URL Mạng xã hội / Web *") },
                    placeholder = { Text("https://bsky.app") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("custom_clone_url_input")
                )
                OutlinedTextField(
                    value = packageName,
                    onValueChange = { packageName = it },
                    label = { Text("Mã định danh phân vùng") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = initialProfile,
                    onValueChange = { initialProfile = it },
                    label = { Text("Tên tài khoản đầu tiên") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank() && url.length > 8) {
                        onConfirm(name, packageName, url, initialProfile)
                    }
                },
                enabled = name.isNotBlank() && url.length > 8,
                modifier = Modifier.testTag("confirm_custom_clone_button")
            ) {
                Text("Tạo Bản Sao")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Hủy")
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CreateProfileDialog(
    appName: String,
    smartPlanState: SmartPlanUiState,
    onGenerateAiPlan: (goal: String) -> Unit,
    onResetAiPlan: () -> Unit,
    onDismiss: () -> Unit,
    onCreate: (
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
    ) -> Unit
) {
    val paletteOptions = listOf(
        0xFF00E5FFL,
        0xFF8B5CF6L,
        0xFF10B981L,
        0xFF60A5FAL,
        0xFFF59E0BL,
        0xFFF43F5EL
    )

    var profileName by remember { mutableStateOf("") }
    var alias by remember { mutableStateOf("") }
    var categoryLabel by remember { mutableStateOf(ProfileCategoryPresets.labels.first()) }
    var aiGoal by remember { mutableStateOf("") }
    var selectedUa by remember { mutableStateOf(UserAgentPreset.GALAXY_S25_ULTRA) }
    var selectedColor by remember { mutableLongStateOf(paletteOptions.first()) }
    var blockThirdParty by remember { mutableStateOf(true) }
    var blockWebRtc by remember { mutableStateOf(true) }
    var dnsShield by remember { mutableStateOf(true) }
    var autoWipe by remember { mutableStateOf(false) }
    var preferredCountry by remember { mutableStateOf("") }
    var pinCode by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }

    if (smartPlanState is SmartPlanUiState.Ready) {
        val plan = smartPlanState.plan
        androidx.compose.runtime.LaunchedEffect(plan) {
            profileName = plan.suggestedProfileName
            alias = plan.suggestedAlias
            selectedUa = UserAgentPreset.entries.firstOrNull { it.name == plan.recommendedUserAgent }
                ?: UserAgentPreset.STEALTH_ANDROID_PIXEL
            blockThirdParty = plan.blockThirdPartyCookies
            blockWebRtc = plan.blockWebRtcLeak
            autoWipe = plan.autoWipeOnExit
            preferredCountry = plan.recommendedCountryCode
            notes = plan.rationale
        }
    }

    AlertDialog(
        onDismissRequest = {
            onResetAiPlan()
            onDismiss()
        },
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Tạo Hồ Sơ Cô Lập", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = "Phân vùng mới trong $appName",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(onClick = {
                    onResetAiPlan()
                    onDismiss()
                }) {
                    Icon(Icons.Default.Close, contentDescription = "Đóng")
                }
            }
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(12.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Tự động thiết kế bằng Gemini 4 Hydrogen",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        OutlinedTextField(
                            value = aiGoal,
                            onValueChange = { aiGoal = it },
                            label = { Text("Mục đích (VD: Tài khoản bán hàng / Ẩn danh)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedButton(
                            onClick = {
                                if (aiGoal.isNotBlank()) onGenerateAiPlan(aiGoal)
                            },
                            enabled = aiGoal.isNotBlank() && smartPlanState !is SmartPlanUiState.Generating,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (smartPlanState is SmartPlanUiState.Generating) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Đang tối ưu cấu hình...")
                            } else {
                                Text("AI Đề xuất Cấu hình & Quốc gia VPN")
                            }
                        }
                        if (smartPlanState is SmartPlanUiState.Error) {
                            Text(
                                text = smartPlanState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = profileName,
                    onValueChange = { profileName = it },
                    label = { Text("Tên tài khoản / hồ sơ *") },
                    placeholder = { Text("VD: Facebook Bán hàng / Công việc") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_profile_name_input")
                )
                OutlinedTextField(
                    value = alias,
                    onValueChange = { alias = it },
                    label = { Text("Bí danh (@handle)") },
                    placeholder = { Text("@s24u_alias") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Nhãn phân loại", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ProfileCategoryPresets.labels.forEach { label ->
                        FilterChip(
                            selected = categoryLabel == label,
                            onClick = { categoryLabel = label },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }

                Text("Màu huy hiệu nhận diện", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    paletteOptions.forEach { hex ->
                        val isPicked = selectedColor == hex
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(Color(hex))
                                .border(
                                    width = if (isPicked) 3.dp else 1.dp,
                                    color = if (isPicked) Color.White else Color.Transparent,
                                    shape = CircleShape
                                )
                                .clickable { selectedColor = hex }
                        )
                    }
                }

                OutlinedTextField(
                    value = pinCode,
                    onValueChange = { pinCode = it.filter { ch -> ch.isDigit() }.take(6) },
                    label = { Text("Khóa mã PIN riêng cho bản sao (4–6 số, tùy chọn)") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = preferredCountry,
                    onValueChange = { preferredCountry = it.uppercase().take(2) },
                    label = { Text("Mã quốc gia VPNGate tự động (tùy chọn: JP, SG, US)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Ghi chú tài khoản") },
                    placeholder = { Text("VD: Tài khoản chạy quảng cáo / QR Zalo Web") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Thiết bị Android & User-Agent", style = MaterialTheme.typography.labelLarge)
                    TextButton(onClick = {
                        selectedUa = UserAgentPreset.smartNextAndroidFlagship(selectedUa.name, profileName)
                    }) {
                        Text("Đổi thông minh")
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    UserAgentPreset.entries.forEach { preset ->
                        FilterChip(
                            selected = selectedUa == preset,
                            onClick = { selectedUa = preset },
                            label = {
                                Text(
                                    text = "${preset.brand} ${preset.modelCode}",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer
                            )
                        )
                    }
                }
                Text(
                    text = "${selectedUa.label} • GPU: ${selectedUa.gpuRenderer} • ${selectedUa.ramGb}GB RAM",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )

                ToggleRow("Chặn Cookie bên thứ ba", blockThirdParty) { blockThirdParty = it }
                ToggleRow("Chặn rò rỉ IP WebRTC", blockWebRtc) { blockWebRtc = it }
                ToggleRow("DNS Shield (1.1.1.1 / 9.9.9.9)", dnsShield) { dnsShield = it }
                ToggleRow("Tự xóa phiên khi đóng Container", autoWipe) { autoWipe = it }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (profileName.isNotBlank()) {
                        onCreate(
                            profileName,
                            alias,
                            categoryLabel,
                            selectedUa,
                            selectedColor,
                            blockThirdParty,
                            blockWebRtc,
                            dnsShield,
                            autoWipe,
                            preferredCountry.ifBlank { null },
                            pinCode.takeIf { it.length >= 4 },
                            notes
                        )
                        onResetAiPlan()
                    }
                },
                enabled = profileName.isNotBlank(),
                modifier = Modifier.testTag("confirm_create_profile_button")
            ) {
                Text("Khởi tạo Hồ sơ")
            }
        },
        dismissButton = {
            TextButton(onClick = {
                onResetAiPlan()
                onDismiss()
            }) {
                Text("Hủy")
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditProfileDialog(
    profile: ContainerProfileEntity,
    onDismiss: () -> Unit,
    onSave: (
        newName: String,
        newAlias: String,
        newCategory: String,
        newColorHex: Long,
        newNotes: String,
        newPin: String?,
        keepExistingPinIfBlank: Boolean
    ) -> Unit
) {
    val paletteOptions = listOf(
        0xFF00E5FFL,
        0xFF8B5CF6L,
        0xFF10B981L,
        0xFF60A5FAL,
        0xFFF59E0BL,
        0xFFF43F5EL
    )

    var name by remember { mutableStateOf(profile.profileName) }
    var alias by remember { mutableStateOf(profile.aliasHandle) }
    var category by remember { mutableStateOf(profile.categoryLabel) }
    var selectedColor by remember { mutableLongStateOf(profile.avatarColorHex) }
    var notes by remember { mutableStateOf(profile.notes) }
    var newPin by remember { mutableStateOf("") }
    var removeExistingPin by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tùy chỉnh Tài khoản", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Tên hiển thị") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = alias,
                    onValueChange = { alias = it },
                    label = { Text("Bí danh (@handle)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Nhãn phân loại", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ProfileCategoryPresets.labels.forEach { label ->
                        FilterChip(
                            selected = category == label,
                            onClick = { category = label },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }

                Text("Màu huy hiệu", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    paletteOptions.forEach { hex ->
                        val isPicked = selectedColor == hex
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(Color(hex))
                                .border(
                                    width = if (isPicked) 3.dp else 1.dp,
                                    color = if (isPicked) Color.White else Color.Transparent,
                                    shape = CircleShape
                                )
                                .clickable { selectedColor = hex }
                        )
                    }
                }

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Ghi chú riêng") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = newPin,
                    onValueChange = {
                        newPin = it.filter { ch -> ch.isDigit() }.take(6)
                        if (newPin.isNotEmpty()) removeExistingPin = false
                    },
                    label = {
                        Text(
                            if (!profile.pinHash.isNullOrBlank()) {
                                "Đổi mã PIN riêng (để trống = giữ PIN cũ)"
                            } else {
                                "Đặt mã PIN riêng (4–6 số)"
                            }
                        )
                    },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (!profile.pinHash.isNullOrBlank() && newPin.isEmpty()) {
                    ToggleRow("Gỡ khóa PIN riêng của bản sao này", removeExistingPin) {
                        removeExistingPin = it
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val pinToSend = when {
                        removeExistingPin -> null
                        newPin.length >= 4 -> newPin
                        else -> ""
                    }
                    onSave(
                        name,
                        alias,
                        category,
                        selectedColor,
                        notes,
                        pinToSend,
                        !removeExistingPin
                    )
                    onDismiss()
                },
                enabled = name.isNotBlank()
            ) {
                Text("Lưu Thay đổi")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Hủy") }
        }
    )
}

@Composable
private fun ToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SandboxShieldDeviceSheetContent(
    activePreset: UserAgentPreset,
    isDesktopMode: Boolean,
    blockThirdPartyCookies: Boolean,
    blockWebRtcLeak: Boolean,
    dnsShieldEnabled: Boolean,
    fingerprintShieldEnabled: Boolean,
    geoLocaleSyncEnabled: Boolean = true,
    geoCountryCode: String = "AUTO",
    geoReport: GeoConsistencyReport? = null,
    containerSalt: String = activePreset.name,
    vpnIp: String? = geoReport?.vpnIp,
    onSmartRotateDevice: () -> Unit,
    onSelectPreset: (UserAgentPreset) -> Unit,
    onToggle3pCookies: (Boolean) -> Unit,
    onToggleWebRtc: (Boolean) -> Unit,
    onToggleDnsShield: (Boolean) -> Unit,
    onToggleFingerprintShield: (Boolean) -> Unit,
    onToggleGeoSync: (Boolean) -> Unit = {},
    onSelectGeoCountry: (String) -> Unit = {},
    onSyncGeoToVpn: () -> Unit = {},
    onClose: () -> Unit
) {
    val deviceIdentity = remember(activePreset, containerSalt, geoReport, dnsShieldEnabled, vpnIp) {
        ShieldInjectionEngine.buildDeviceIdentity(
            preset = activePreset,
            containerSalt = containerSalt,
            geoProfile = geoReport?.profile,
            dnsShieldEnabled = dnsShieldEnabled,
            vpnIp = vpnIp
        )
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Shield, User-Agent & Đổi Thiết bị",
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    text = "${activePreset.label} • ${activePreset.gpuRenderer} • ${activePreset.ramGb}GB RAM",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, contentDescription = "Đóng")
            }
        }

        Button(
            onClick = onSmartRotateDevice,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("sheet_smart_rotate_device_button")
        ) {
            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Đổi Thiết bị Thông minh (Android đời mới nhất)")
        }

        Text(
            text = "Chọn Model Android đời mới nhất / Desktop UA",
            style = MaterialTheme.typography.labelLarge
        )

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            UserAgentPreset.entries.forEach { preset ->
                val isSelected = if (isDesktopMode) preset.isDesktop else activePreset == preset
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelectPreset(preset) },
                    label = {
                        Text(
                            text = if (preset.isDesktop) "PC Desktop" else "${preset.brand} ${preset.modelCode}",
                            style = MaterialTheme.typography.labelSmall
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer
                    ),
                    modifier = Modifier.testTag("device_preset_chip_${preset.name}")
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Text(
                    text = "Lá chắn Shield Tích hợp",
                    style = MaterialTheme.typography.titleSmall,
                    color = EmeraldShield
                )
                ToggleRow("Chặn Cookie bên thứ ba", blockThirdPartyCookies, onToggle3pCookies)
                ToggleRow("Chặn rò rỉ IP WebRTC", blockWebRtcLeak, onToggleWebRtc)
                ToggleRow("DNS Shield & DoNotTrack / GPC", dnsShieldEnabled, onToggleDnsShield)
                ToggleRow("Fake Canvas / WebGL / RAM Fingerprint", fingerprintShieldEnabled, onToggleFingerprintShield)
            }
        }

        // Anti-282 Full Device Telemetry Card (Hardware, Serial, IMEI, Phone/SIM, Network & Software)
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, EmeraldShield.copy(alpha = 0.45f)),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("sheet_full_device_shield_card")
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                Text(
                    text = "Thông số Thiết bị Shield (Chống xác minh 282)",
                    style = MaterialTheme.typography.titleSmall,
                    color = EmeraldShield
                )

                Text(
                    text = "Phần cứng & Định danh",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                DeviceSpecRow("Hãng / Model", "${deviceIdentity.brand} • ${deviceIdentity.model}")
                DeviceSpecRow("Số Seri (Serial)", deviceIdentity.serialNumber, monospace = true)
                DeviceSpecRow("IMEI 1", deviceIdentity.imei1, monospace = true)
                DeviceSpecRow("IMEI 2", deviceIdentity.imei2, monospace = true)
                DeviceSpecRow("Android ID", deviceIdentity.androidId, monospace = true)
                DeviceSpecRow("SoC / GPU", "${deviceIdentity.soc} • ${deviceIdentity.gpu}")
                DeviceSpecRow(
                    "RAM / CPU / Màn hình",
                    "${deviceIdentity.ramGb}GB • ${deviceIdentity.cpuCores} nhân • ${deviceIdentity.screenWidth}x${deviceIdentity.screenHeight} (${deviceIdentity.densityDpi} dpi)"
                )

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 2.dp),
                    color = MaterialTheme.colorScheme.outlineVariant
                )

                Text(
                    text = "Số điện thoại & SIM",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                DeviceSpecRow("Số điện thoại", deviceIdentity.phoneNumber, monospace = true)
                DeviceSpecRow(
                    "Nhà mạng",
                    "${deviceIdentity.carrierName} (MCC/MNC ${deviceIdentity.mccMnc} • ${deviceIdentity.isoCountry.uppercase()})"
                )
                DeviceSpecRow("ICCID", deviceIdentity.iccid, monospace = true)
                DeviceSpecRow("IMSI", deviceIdentity.imsi, monospace = true)
                DeviceSpecRow("Trạng thái SIM", "READY (Dual-SIM Active)")

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 2.dp),
                    color = MaterialTheme.colorScheme.outlineVariant
                )

                Text(
                    text = "Mạng & Kết nối",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                DeviceSpecRow(
                    "Kết nối",
                    "${deviceIdentity.networkType} • ${deviceIdentity.effectiveType.uppercase()} (${deviceIdentity.downlinkMbps} Mbps • ${deviceIdentity.rttMs}ms)"
                )
                DeviceSpecRow("Wi-Fi SSID", deviceIdentity.wifiSsid, monospace = true)
                DeviceSpecRow("Địa chỉ MAC", deviceIdentity.macAddress, monospace = true)
                DeviceSpecRow("IP nội bộ", deviceIdentity.localIp, monospace = true)
                DeviceSpecRow("IP VPN / Public", deviceIdentity.publicIp, monospace = true)
                DeviceSpecRow("DNS khả dụng", deviceIdentity.dnsServers)

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 2.dp),
                    color = MaterialTheme.colorScheme.outlineVariant
                )

                Text(
                    text = "Thông tin phần mềm",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                DeviceSpecRow(
                    "Android / SDK",
                    "Android ${deviceIdentity.androidVersion} (SDK ${deviceIdentity.sdkInt}) • ${deviceIdentity.osSkin}"
                )
                DeviceSpecRow("Số bản dựng (Build)", deviceIdentity.buildId, monospace = true)
                DeviceSpecRow("Build Fingerprint", deviceIdentity.buildFingerprint, monospace = true)
                DeviceSpecRow("Bản vá bảo mật", deviceIdentity.securityPatch, monospace = true)
                DeviceSpecRow("Baseband / Radio", deviceIdentity.basebandVersion, monospace = true)
                DeviceSpecRow("Phiên bản Kernel", deviceIdentity.kernelVersion, monospace = true)
                DeviceSpecRow("Bootloader", "${deviceIdentity.bootloaderVersion} (Verified Green)")
                DeviceSpecRow("WebView Engine", deviceIdentity.webViewEngine)
            }
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(
                width = 1.dp,
                color = when (geoReport?.status) {
                    GeoConsistencyStatus.COUNTRY_MISMATCH,
                    GeoConsistencyStatus.SYNC_DISABLED -> AmberCaution.copy(alpha = 0.65f)
                    else -> ElectricCyan.copy(alpha = 0.45f)
                }
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("sheet_geo_locale_sync_card")
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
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
                            tint = ElectricCyan,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Đồng bộ Múi giờ, Ngôn ngữ & Tọa độ/IP",
                            style = MaterialTheme.typography.titleSmall,
                            color = ElectricCyan
                        )
                    }
                    if (geoReport != null) {
                        val badgeColor = when (geoReport.status) {
                            GeoConsistencyStatus.SYNCED_WITH_VPN -> EmeraldShield
                            GeoConsistencyStatus.SYNCED_LOCAL_REGION -> ElectricCyan
                            GeoConsistencyStatus.COUNTRY_MISMATCH,
                            GeoConsistencyStatus.SYNC_DISABLED -> AmberCaution
                        }
                        StatusPill(
                            label = when (geoReport.status) {
                                GeoConsistencyStatus.SYNCED_WITH_VPN -> "Khớp IP VPN"
                                GeoConsistencyStatus.SYNCED_LOCAL_REGION -> "Khớp vùng"
                                GeoConsistencyStatus.COUNTRY_MISMATCH -> "Lệch IP/Vùng"
                                GeoConsistencyStatus.SYNC_DISABLED -> "Đang tắt"
                            },
                            accentColor = badgeColor
                        )
                    }
                }

                ToggleRow(
                    title = "Khớp Múi giờ • Ngôn ngữ trình duyệt • Tọa độ GPS ảo",
                    checked = geoLocaleSyncEnabled,
                    onCheckedChange = onToggleGeoSync
                )

                if (geoReport != null) {
                    val p = geoReport.profile
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(10.dp)
                        ) {
                            Text(
                                text = geoReport.headline,
                                style = MaterialTheme.typography.labelMedium,
                                color = when (geoReport.status) {
                                    GeoConsistencyStatus.COUNTRY_MISMATCH,
                                    GeoConsistencyStatus.SYNC_DISABLED -> AmberCaution
                                    else -> EmeraldShield
                                }
                            )
                            Text(
                                text = "Múi giờ: ${p.timezoneId} (${p.utcOffsetLabel})",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                text = "Ngôn ngữ / Header: ${p.acceptLanguageHeader}",
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Tọa độ ảo: ${p.latitude}, ${p.longitude} (${p.cityName}, ${p.countryCode})" +
                                    (geoReport.vpnIp?.let { " • IP $it" } ?: ""),
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                text = "Múi giờ máy gốc: ${geoReport.deviceSystemTimezone} • Ngôn ngữ gốc: ${geoReport.deviceSystemLocale}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (geoReport.status == GeoConsistencyStatus.COUNTRY_MISMATCH ||
                        geoReport.status == GeoConsistencyStatus.SYNC_DISABLED
                    ) {
                        OutlinedButton(
                            onClick = onSyncGeoToVpn,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("sheet_sync_geo_to_vpn_button")
                        ) {
                            Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Đồng bộ tự động theo IP VPN hiện tại")
                        }
                    }
                }

                Text(
                    text = "Vùng mục tiêu (Auto sẽ tự bám theo IP VPNGate của Không gian):",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    GeoLocaleSyncEngine.quickCountryOptions.forEach { (code, label) ->
                        val selected = geoCountryCode.equals(code, ignoreCase = true)
                        FilterChip(
                            selected = selected,
                            onClick = { onSelectGeoCountry(code) },
                            label = {
                                Text(text = label, style = MaterialTheme.typography.labelSmall)
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer
                            ),
                            modifier = Modifier.testTag("geo_country_chip_$code")
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.size(12.dp))
    }
}

@Composable
private fun DeviceSpecRow(
    label: String,
    value: String,
    monospace: Boolean = false
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.38f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
                fontWeight = FontWeight.Medium
            ),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(0.62f)
        )
    }
}

