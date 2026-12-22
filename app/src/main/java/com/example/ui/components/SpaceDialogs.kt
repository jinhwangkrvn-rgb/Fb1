package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.InstalledAppInfo
import com.example.model.SocialBlueprint
import com.example.model.SocialBlueprintCatalog
import com.example.ui.theme.EmeraldShield

@Composable
fun CreateSpaceDialog(
    onDismiss: () -> Unit,
    onConfirm: (
        name: String,
        subtitle: String,
        accentHex: Long,
        pinCode: String?,
        countryCode: String?
    ) -> Unit
) {
    val palette = listOf(0xFF00E5FFL, 0xFF8B5CF6L, 0xFF10B981L, 0xFF3B82F6L, 0xFFF59E0BL, 0xFFEC4899L)
    var name by remember { mutableStateOf("") }
    var subtitle by remember { mutableStateOf("Cô lập mạng xã hội & VPNGate riêng") }
    var pinCode by remember { mutableStateOf("") }
    var preferredCountry by remember { mutableStateOf("JP") }
    var selectedColor by remember { mutableStateOf(palette[0]) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tạo Không gian Mới", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "Mỗi Không gian có phân vùng dữ liệu, tiến trình cô lập (:prism_clone), khóa PIN và máy chủ vpngate.net riêng biệt.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Tên Không gian *") },
                    placeholder = { Text("VD: Không gian Công việc") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_space_name_input")
                )
                OutlinedTextField(
                    value = subtitle,
                    onValueChange = { subtitle = it },
                    label = { Text("Mô tả ngắn") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = pinCode,
                    onValueChange = { pinCode = it.filter { ch -> ch.isDigit() }.take(6) },
                    label = { Text("Mã PIN bảo vệ (4-6 số, bỏ trống nếu không khóa)") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = preferredCountry,
                    onValueChange = { preferredCountry = it.uppercase().take(2) },
                    label = { Text("Quốc gia VPNGate ưu tiên (JP, KR, SG, US)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Màu nhận diện Không gian", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    palette.forEach { hex ->
                        val picked = selectedColor == hex
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(Color(hex))
                                .border(
                                    width = if (picked) 3.dp else 1.dp,
                                    color = if (picked) Color.White else Color.Transparent,
                                    shape = CircleShape
                                )
                                .clickable { selectedColor = hex }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(
                        name.ifBlank { "Không gian Mới" },
                        subtitle,
                        selectedColor,
                        pinCode.takeIf { it.length >= 4 },
                        preferredCountry.ifBlank { null }
                    )
                },
                enabled = name.isNotBlank(),
                modifier = Modifier.testTag("confirm_create_space_button")
            ) {
                Text("Khởi tạo")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Hủy") }
        }
    )
}

@Composable
fun SetSpacePinDialog(
    spaceName: String,
    hasExistingPin: Boolean,
    onDismiss: () -> Unit,
    onSavePin: (String?) -> Unit
) {
    var pin by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Khóa PIN • $spaceName", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Đặt mã PIN (4–6 chữ số) để bảo vệ Không gian này như Second Space.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it.filter { ch -> ch.isDigit() }.take(6) },
                    label = { Text("Nhập mã PIN mới (tối thiểu 4 số)") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSavePin(pin) },
                enabled = pin.length >= 4
            ) {
                Text("Lưu PIN")
            }
        },
        dismissButton = {
            Row {
                if (hasExistingPin) {
                    TextButton(onClick = { onSavePin(null) }) {
                        Text("Gỡ PIN", color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = onDismiss) { Text("Hủy") }
            }
        }
    )
}

private data class ClonePickerEntry(
    val packageName: String,
    val title: String,
    val subtitle: String,
    val accentHex: Long,
    val isInstalledOnDevice: Boolean,
    val installedApp: InstalledAppInfo?,
    val blueprint: SocialBlueprint?
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpaceAppPickerSheet(
    spaceName: String,
    installedApps: List<InstalledAppInfo>,
    clonedPackagesInSpace: Set<String>,
    isScanning: Boolean,
    cloningPackageName: String?,
    onRescan: () -> Unit,
    onAddInstalledApp: (InstalledAppInfo) -> Unit,
    onAddSocialBlueprint: (SocialBlueprint, InstalledAppInfo?) -> Unit,
    onAddCustomUrl: () -> Unit,
    onDismiss: () -> Unit
) {
    var search by remember { mutableStateOf("") }
    var showDeviceAll by remember { mutableStateOf(false) }

    val installedByPkg = remember(installedApps) {
        installedApps.associateBy { it.packageName }
    }

    val socialCatalogEntries = remember(installedApps) {
        val merged = mutableListOf<ClonePickerEntry>()
        val seenPkgs = mutableSetOf<String>()

        // 1. Prioritize installed social apps from PackageManager
        installedApps.filter { it.isSocialApp }.forEach { app ->
            seenPkgs += app.packageName
            merged += ClonePickerEntry(
                packageName = app.packageName,
                title = app.appName,
                subtitle = "${app.packageName} • v${app.versionName}",
                accentHex = app.accentHex,
                isInstalledOnDevice = true,
                installedApp = app,
                blueprint = SocialBlueprintCatalog.findByPackage(app.packageName)
            )
        }

        // 2. Include full Dual Space catalog (Facebook, Zalo, Messenger, WhatsApp, Telegram, Instagram, TikTok, X, Threads, Discord, Reddit, LinkedIn, YouTube...)
        SocialBlueprintCatalog.presets.forEach { preset ->
            if (seenPkgs.add(preset.packageName)) {
                val matched = installedByPkg[preset.packageName]
                merged += ClonePickerEntry(
                    packageName = preset.packageName,
                    title = preset.name,
                    subtitle = "${preset.category} • ${preset.launchUrl}",
                    accentHex = preset.accentHex,
                    isInstalledOnDevice = matched != null,
                    installedApp = matched,
                    blueprint = preset
                )
            }
        }
        merged
    }

    val allDeviceEntries = remember(installedApps) {
        installedApps.map { app ->
            ClonePickerEntry(
                packageName = app.packageName,
                title = app.appName,
                subtitle = "${app.packageName} • v${app.versionName}",
                accentHex = app.accentHex,
                isInstalledOnDevice = true,
                installedApp = app,
                blueprint = SocialBlueprintCatalog.findByPackage(app.packageName)
            )
        }
    }

    val displayed = remember(showDeviceAll, search, socialCatalogEntries, allDeviceEntries) {
        val source = if (showDeviceAll) allDeviceEntries else socialCatalogEntries
        source.filter { entry ->
            search.isBlank() ||
                entry.title.contains(search, ignoreCase = true) ||
                entry.packageName.contains(search, ignoreCase = true)
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Nhân bản vào $spaceName",
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Tự động quét app trên máy (PackageManager) & kho mạng xã hội",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onRescan) {
                    if (isScanning) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = "Quét lại thiết bị")
                    }
                }
            }

            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                placeholder = { Text("Tìm Facebook, Zalo, Messenger, TikTok, YouTube...") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !showDeviceAll,
                        onClick = { showDeviceAll = false },
                        label = { Text("Mạng xã hội (${socialCatalogEntries.size})") }
                    )
                    FilterChip(
                        selected = showDeviceAll,
                        onClick = { showDeviceAll = true },
                        label = { Text("App trên máy (${allDeviceEntries.size})") }
                    )
                }
                TextButton(onClick = onAddCustomUrl) {
                    Text("+ URL tùy chỉnh")
                }
            }

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 24.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(380.dp)
            ) {
                items(displayed, key = { "${it.packageName}_${it.title}" }) { entry ->
                    val alreadyInSpace = clonedPackagesInSpace.contains(entry.packageName)
                    val isBusy = cloningPackageName == entry.packageName
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(
                            1.dp,
                            if (entry.isInstalledOnDevice) EmeraldShield.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outline
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.padding(10.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                val bmp = entry.installedApp?.iconBitmap
                                if (bmp != null) {
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = entry.title,
                                        modifier = Modifier
                                            .size(42.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                    )
                                } else {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(42.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(Color(entry.accentHex).copy(alpha = 0.2f))
                                    ) {
                                        Text(
                                            text = entry.title.take(2).uppercase(),
                                            fontWeight = FontWeight.Bold,
                                            color = Color(entry.accentHex)
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Column {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = entry.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (entry.isInstalledOnDevice) {
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Surface(
                                                shape = RoundedCornerShape(50),
                                                color = EmeraldShield.copy(alpha = 0.16f),
                                                border = BorderStroke(1.dp, EmeraldShield.copy(alpha = 0.5f))
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.CheckCircle,
                                                        contentDescription = null,
                                                        tint = EmeraldShield,
                                                        modifier = Modifier.size(10.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(3.dp))
                                                    Text(
                                                        text = "Đã có trên máy",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = EmeraldShield
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    Text(
                                        text = entry.subtitle,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            val triggerClone: () -> Unit = {
                                if (entry.installedApp != null) {
                                    onAddInstalledApp(entry.installedApp)
                                } else if (entry.blueprint != null) {
                                    onAddSocialBlueprint(entry.blueprint, null)
                                }
                            }
                            if (alreadyInSpace) {
                                FilledTonalButton(
                                    onClick = triggerClone,
                                    enabled = !isBusy,
                                    contentPadding = PaddingValues(horizontal = 12.dp)
                                ) {
                                    Text(if (isBusy) "..." else "+ Bản nữa")
                                }
                            } else {
                                Button(
                                    onClick = triggerClone,
                                    enabled = !isBusy,
                                    contentPadding = PaddingValues(horizontal = 12.dp)
                                ) {
                                    if (isBusy) {
                                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                    } else {
                                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Nhân bản")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BatchAutoRegisterSpacesDialog(
    onDismiss: () -> Unit,
    onConfirm: (createCount: Int, openCount: Int, preferredCountry: String) -> Unit
) {
    var createCountText by remember { mutableStateOf("3") }
    var openCountText by remember { mutableStateOf("2") }
    var preferredCountry by remember { mutableStateOf("JP") }

    val parsedCreate = createCountText.toIntOrNull()?.coerceIn(1, 8) ?: 3
    val maxConcurrentOpen = minOf(parsedCreate, 4)
    val parsedOpen = (openCountText.toIntOrNull() ?: 2).coerceIn(1, maxConcurrentOpen)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Tạo Hàng Loạt Không gian & Chạy AI Reg",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = EmeraldShield.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, EmeraldShield.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "• Tự động tạo $parsedCreate Không gian mới kèm 4 lớp Shield Anti-282\n" +
                            "• Tự thêm sẵn ứng dụng Facebook (English US)\n" +
                            "• Tự gắn IP riêng & tự động kết nối VPN (VPNGate)\n" +
                            "• Đồng thời mở $parsedOpen Không gian để đăng ký mới & tự bấm Chạy AI",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(10.dp)
                    )
                }

                OutlinedTextField(
                    value = createCountText,
                    onValueChange = { raw ->
                        val digits = raw.filter { it.isDigit() }.take(1)
                        createCountText = digits
                        val newMax = minOf(digits.toIntOrNull()?.coerceIn(1, 8) ?: 1, 4)
                        val curOpen = openCountText.toIntOrNull() ?: 1
                        if (curOpen > newMax) {
                            openCountText = newMax.toString()
                        }
                    },
                    label = { Text("Số Không gian tạo mới (1 - 8)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("batch_spaces_count_input")
                )

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(listOf(2, 3, 4, 6, 8)) { preset ->
                        FilterChip(
                            selected = parsedCreate == preset,
                            onClick = {
                                createCountText = preset.toString()
                                val newMax = minOf(preset, 4)
                                if ((openCountText.toIntOrNull() ?: 1) > newMax) {
                                    openCountText = newMax.toString()
                                }
                            },
                            label = { Text("$preset Không gian") }
                        )
                    }
                }

                OutlinedTextField(
                    value = openCountText,
                    onValueChange = { raw ->
                        openCountText = raw.filter { it.isDigit() }.take(1)
                    },
                    label = { Text("Số Không gian mở chạy AI đồng thời (1 - $maxConcurrentOpen)") },
                    supportingText = { Text("Tối đa 4 tiến trình :prism_clone_0..3 cùng lúc") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("batch_open_count_input")
                )

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items((1..maxConcurrentOpen).toList()) { countOption ->
                        FilterChip(
                            selected = parsedOpen == countOption,
                            onClick = { openCountText = countOption.toString() },
                            label = { Text("Mở $countOption") }
                        )
                    }
                }

                OutlinedTextField(
                    value = preferredCountry,
                    onValueChange = { preferredCountry = it.uppercase().take(4) },
                    label = { Text("Quốc gia VPN ưu tiên (AUTO, JP, KR, SG, US, VN)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("batch_vpn_country_input")
                )

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(listOf("AUTO", "JP", "KR", "SG", "US", "VN")) { code ->
                        FilterChip(
                            selected = preferredCountry.equals(code, ignoreCase = true),
                            onClick = { preferredCountry = code },
                            label = { Text(code) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val safeCreate = createCountText.toIntOrNull()?.coerceIn(1, 8) ?: 3
                    val safeOpen = (openCountText.toIntOrNull() ?: 2)
                        .coerceIn(1, minOf(safeCreate, 4))
                    onConfirm(
                        safeCreate,
                        safeOpen,
                        preferredCountry.trim().uppercase().ifBlank { "AUTO" }
                    )
                },
                modifier = Modifier.testTag("confirm_batch_spaces_button")
            ) {
                Text("Tạo, Kết nối VPN & Chạy AI")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Hủy") }
        }
    )
}
