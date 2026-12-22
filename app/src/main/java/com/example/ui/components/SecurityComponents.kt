package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.ClonedAppWithProfiles
import com.example.data.local.ContainerProfileEntity
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.EmeraldShield

@Composable
fun SecureNumericPinPad(
    title: String,
    subtitle: String,
    errorMessage: String?,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    maxDigits: Int = 6,
    minDigits: Int = 4,
    onSubmitPin: (String) -> Unit,
    onCancel: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var digits by remember { mutableStateOf("") }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(accentColor.copy(alpha = 0.16f))
                .border(1.dp, accentColor.copy(alpha = 0.5f), CircleShape)
        ) {
            Icon(
                imageVector = Icons.Default.Lock,
                contentDescription = title,
                tint = accentColor,
                modifier = Modifier.size(28.dp)
            )
        }

        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )

        // PIN Dot Indicators
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(vertical = 4.dp)
        ) {
            repeat(maxDigits) { idx ->
                val filled = idx < digits.length
                Box(
                    modifier = Modifier
                        .size(if (filled) 14.dp else 12.dp)
                        .clip(CircleShape)
                        .background(
                            if (filled) accentColor else MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                        .border(
                            1.dp,
                            if (filled) accentColor else MaterialTheme.colorScheme.outline,
                            CircleShape
                        )
                )
            }
        }

        if (!errorMessage.isNullOrBlank()) {
            Text(
                text = errorMessage,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center
            )
        }

        // Tactile Numeric Keypad (0-9)
        val rows = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
            listOf("C", "0", "⌫")
        )

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            rows.forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    row.forEach { key ->
                        Surface(
                            onClick = {
                                when (key) {
                                    "C" -> digits = ""
                                    "⌫" -> if (digits.isNotEmpty()) digits = digits.dropLast(1)
                                    else -> if (digits.length < maxDigits) digits += key
                                }
                            },
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .size(64.dp)
                                .testTag("pin_key_$key")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (key == "⌫") {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Backspace,
                                        contentDescription = "Xóa số",
                                        tint = MaterialTheme.colorScheme.onSurface
                                    )
                                } else {
                                    Text(
                                        text = key,
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (key == "C") MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (onCancel != null) {
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Text("Hủy")
                }
            }
            Button(
                onClick = {
                    val attempt = digits
                    digits = ""
                    onSubmitPin(attempt)
                },
                enabled = digits.length >= minDigits,
                modifier = Modifier
                    .weight(1.4f)
                    .height(48.dp)
                    .testTag("pin_pad_submit_button")
            ) {
                Text("Mở khóa (${digits.length}/$minDigits+)")
            }
        }
    }
}

@Composable
fun MasterLockScreen(
    errorMessage: String?,
    onUnlock: (String) -> Boolean
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp)
    ) {
        CardShell {
            SecureNumericPinPad(
                title = "Khóa Tổng App Vault",
                subtitle = "Nhập Master PIN để truy cập các Không gian và tài khoản mạng xã hội cô lập.",
                errorMessage = errorMessage,
                accentColor = MaterialTheme.colorScheme.primary,
                onSubmitPin = { onUnlock(it) }
            )
        }
    }
}

@Composable
fun ProfilePinUnlockDialog(
    appName: String,
    profile: ContainerProfileEntity,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onSubmitPin: (String) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        text = {
            SecureNumericPinPad(
                title = "Khóa riêng • ${profile.profileName}",
                subtitle = "$appName (${profile.categoryLabel}) đang bật bảo vệ mã PIN riêng.",
                errorMessage = errorMessage,
                accentColor = Color(profile.avatarColorHex),
                onSubmitPin = onSubmitPin,
                onCancel = onDismiss
            )
        },
        confirmButton = {}
    )
}

@Composable
fun MasterPinSetupDialog(
    hasMasterPin: Boolean,
    onDismiss: () -> Unit,
    onSaveMasterPin: (String?) -> Unit
) {
    var pin by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Khóa Tổng Master PIN", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Đặt mã Master PIN (4–6 chữ số) để khóa toàn bộ ứng dụng ngay khi mở lại hoặc từ nút Khóa nhanh.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it.filter { ch -> ch.isDigit() }.take(6) },
                    label = { Text("Master PIN mới (4–6 số)") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("master_pin_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSaveMasterPin(pin)
                    onDismiss()
                },
                enabled = pin.length >= 4,
                modifier = Modifier.testTag("save_master_pin_button")
            ) {
                Text("Lưu Master PIN")
            }
        },
        dismissButton = {
            Row {
                if (hasMasterPin) {
                    TextButton(onClick = {
                        onSaveMasterPin(null)
                        onDismiss()
                    }) {
                        Text("Tắt Khóa Tổng", color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = onDismiss) { Text("Đóng") }
            }
        }
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StealthCalculatorDisguiseScreen(
    hasMasterPin: Boolean,
    onTryUnlockWithPin: (String) -> Boolean,
    onExitStealthMode: () -> Unit
) {
    var display by remember { mutableStateOf("0") }
    var pendingOp by remember { mutableStateOf<String?>(null) }
    var firstOperand by remember { mutableStateOf<Double?>(null) }
    var resetOnNextDigit by remember { mutableStateOf(false) }

    fun pressDigit(d: String) {
        display = if (resetOnNextDigit || display == "0") {
            resetOnNextDigit = false
            if (d == ".") "0." else d
        } else {
            if (d == "." && display.contains(".")) display else display + d
        }
    }

    fun applyOperation(nextOp: String?) {
        val currentVal = display.toDoubleOrNull() ?: 0.0
        val prev = firstOperand
        val op = pendingOp
        val result = if (prev != null && op != null) {
            when (op) {
                "+" -> prev + currentVal
                "-" -> prev - currentVal
                "×" -> prev * currentVal
                "÷" -> if (currentVal != 0.0) prev / currentVal else 0.0
                else -> currentVal
            }
        } else {
            currentVal
        }
        firstOperand = result
        pendingOp = nextOp
        resetOnNextDigit = true
        display = if (result % 1.0 == 0.0) result.toLong().toString() else "%.4f".format(result).trimEnd('0').trimEnd('.')
    }

    Column(
        verticalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0A0D12))
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(20.dp)
            .testTag("stealth_calculator_screen")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = {},
                    onLongClick = onExitStealthMode
                )
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Calculate,
                    contentDescription = "Máy tính Hệ thống",
                    tint = Color(0xFF64748B)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = "Máy tính Hệ thống",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color(0xFFE2E8F0)
                    )
                    Text(
                        text = if (hasMasterPin) {
                            "Nhập Master PIN + '=' hoặc nhấn giữ tiêu đề để thoát ngụy trang"
                        } else {
                            "Nhập 0000 + '=' hoặc nhấn giữ tiêu đề để mở Vault"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF64748B)
                    )
                }
            }
            TextButton(onClick = onExitStealthMode) {
                Text("Mở Vault", color = Color(0xFF475569))
            }
        }

        Column(
            horizontalAlignment = Alignment.End,
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 24.dp)
        ) {
            Text(
                text = pendingOp?.let { "${firstOperand?.toLong() ?: ""} $it" } ?: "",
                style = MaterialTheme.typography.titleMedium,
                color = Color(0xFF64748B)
            )
            Text(
                text = display,
                fontSize = 52.sp,
                fontWeight = FontWeight.Light,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        val padRows = listOf(
            listOf("AC", "⌫", "%", "÷"),
            listOf("7", "8", "9", "×"),
            listOf("4", "5", "6", "-"),
            listOf("1", "2", "3", "+"),
            listOf("0", ".", "=")
        )

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            padRows.forEach { row ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    row.forEach { key ->
                        val isOperator = key in listOf("÷", "×", "-", "+", "=")
                        val isAction = key in listOf("AC", "⌫", "%")
                        val weight = if (key == "0") 2f else 1f
                        Surface(
                            onClick = {
                                when (key) {
                                    "AC" -> {
                                        display = "0"
                                        firstOperand = null
                                        pendingOp = null
                                        resetOnNextDigit = false
                                    }
                                    "⌫" -> {
                                        display = if (display.length > 1) display.dropLast(1) else "0"
                                    }
                                    "%" -> {
                                        val v = (display.toDoubleOrNull() ?: 0.0) / 100.0
                                        display = v.toString()
                                    }
                                    "+", "-", "×", "÷" -> applyOperation(key)
                                    "=" -> {
                                        val raw = display.trim()
                                        if (pendingOp == null) {
                                            if (hasMasterPin && onTryUnlockWithPin(raw)) {
                                                onExitStealthMode()
                                                return@Surface
                                            } else if (!hasMasterPin && raw == "0000") {
                                                onExitStealthMode()
                                                return@Surface
                                            }
                                        }
                                        applyOperation(null)
                                    }
                                    else -> pressDigit(key)
                                }
                            },
                            shape = RoundedCornerShape(22.dp),
                            color = when {
                                key == "=" -> Color(0xFF0EA5E9)
                                isOperator -> Color(0xFF1E293B)
                                isAction -> Color(0xFF172030)
                                else -> Color(0xFF111827)
                            },
                            modifier = Modifier
                                .weight(weight)
                                .height(68.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = key,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = if (isOperator && key != "=") Color(0xFF38BDF8) else Color.White
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StorageOptimizerSheet(
    spaceName: String,
    appsInSpace: List<ClonedAppWithProfiles>,
    onClearProfileCache: (appId: String, profileId: String) -> Unit,
    onClearAllCache: () -> Unit,
    onCleanBeforeCloning: () -> Unit,
    onDismiss: () -> Unit
) {
    val allEntries = remember(appsInSpace) {
        appsInSpace.flatMap { item ->
            item.profiles.map { prof -> item.app to prof }
        }
    }
    val totalCacheBytes = remember(allEntries) { allEntries.sumOf { it.second.cacheBytes } }
    val totalSessionBytes = remember(allEntries) { allEntries.sumOf { it.second.partitionBytes } }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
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
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(
                        imageVector = Icons.Default.Storage,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "Tối ưu Bộ nhớ • $spaceName",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = "Dọn cache 1 chạm hoặc làm sạch trước nhân bản",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Cache có thể giải phóng: ${formatBytes(totalCacheBytes)}",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Dữ liệu phiên được giữ an toàn: ${formatBytes(totalSessionBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = EmeraldShield
                            )
                        }
                        Button(
                            onClick = onClearAllCache,
                            enabled = allEntries.isNotEmpty(),
                            modifier = Modifier.testTag("clear_all_cache_button")
                        ) {
                            Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Dọn Tất cả")
                        }
                    }

                    OutlinedButton(
                        onClick = onCleanBeforeCloning,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("clean_before_cloning_button")
                    ) {
                        Icon(
                            Icons.Default.CleaningServices,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            "Làm sạch ứng dụng trước khi nhân bản",
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            if (allEntries.isEmpty()) {
                Text(
                    text = "Chưa có tài khoản nhân bản nào trong Không gian này.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp)
                ) {
                    items(allEntries, key = { it.second.profileId }) { (app, prof) ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.padding(12.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(Color(prof.avatarColorHex))
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column {
                                        Text(
                                            text = "${app.displayName} • ${prof.profileName}",
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "[${prof.categoryLabel}] • Cache: ${formatBytes(prof.cacheBytes)} • Session: ${formatBytes(prof.partitionBytes)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                FilledTonalButton(
                                    onClick = { onClearProfileCache(app.appId, prof.profileId) },
                                    contentPadding = PaddingValues(horizontal = 10.dp),
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = ElectricViolet.copy(alpha = 0.2f)
                                    ),
                                    modifier = Modifier.testTag("clear_cache_${prof.profileId}")
                                ) {
                                    Icon(
                                        Icons.Default.Shield,
                                        contentDescription = null,
                                        tint = EmeraldShield,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Dọn Cache")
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
private fun CardShell(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(modifier = Modifier.padding(20.dp)) {
            content()
        }
    }
}
