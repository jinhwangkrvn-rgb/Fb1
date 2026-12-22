package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.ai.GroqDiagnosticStatus
import com.example.data.ai.GroqPingDiagnosticResult
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.EmeraldShield

@Composable
fun GroqApiDiagnosticCard(
    diagnostic: GroqPingDiagnosticResult,
    onPingEnvKey: () -> Unit,
    modifier: Modifier = Modifier,
    savedAgentKeyPreview: String? = null,
    onPingSavedAgentKey: (() -> Unit)? = null,
    onQuickSaveGroqKey: ((String) -> Unit)? = null,
    compact: Boolean = false
) {
    val accentColor = when (diagnostic.status) {
        GroqDiagnosticStatus.SUCCESS -> EmeraldShield
        GroqDiagnosticStatus.PINGING -> ElectricCyan
        GroqDiagnosticStatus.IDLE -> ElectricViolet
        GroqDiagnosticStatus.MISSING_KEY,
        GroqDiagnosticStatus.RATE_LIMITED -> AmberCaution
        GroqDiagnosticStatus.AUTH_ERROR,
        GroqDiagnosticStatus.HTTP_ERROR,
        GroqDiagnosticStatus.NETWORK_ERROR -> MaterialTheme.colorScheme.error
    }

    val statusBadgeLabel = when (diagnostic.status) {
        GroqDiagnosticStatus.IDLE -> "CHỜ PING"
        GroqDiagnosticStatus.PINGING -> "ĐANG PING..."
        GroqDiagnosticStatus.SUCCESS -> "ONLINE • HTTP ${diagnostic.httpCode ?: 200}"
        GroqDiagnosticStatus.MISSING_KEY -> "THIẾU ENV KEY"
        GroqDiagnosticStatus.AUTH_ERROR -> "SAI KEY • HTTP ${diagnostic.httpCode ?: 401}"
        GroqDiagnosticStatus.RATE_LIMITED -> "RATE LIMIT • 429"
        GroqDiagnosticStatus.HTTP_ERROR -> "HTTP ${diagnostic.httpCode ?: "ERR"}"
        GroqDiagnosticStatus.NETWORK_ERROR -> "LỖI MẠNG"
    }

    val statusIcon = when (diagnostic.status) {
        GroqDiagnosticStatus.SUCCESS -> Icons.Default.CheckCircle
        GroqDiagnosticStatus.PINGING -> Icons.Default.NetworkCheck
        GroqDiagnosticStatus.MISSING_KEY,
        GroqDiagnosticStatus.RATE_LIMITED -> Icons.Default.WarningAmber
        GroqDiagnosticStatus.AUTH_ERROR,
        GroqDiagnosticStatus.HTTP_ERROR,
        GroqDiagnosticStatus.NETWORK_ERROR -> Icons.Default.ErrorOutline
        GroqDiagnosticStatus.IDLE -> Icons.Default.Bolt
    }

    val isPinging = diagnostic.status == GroqDiagnosticStatus.PINGING

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.55f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("groq_diagnostic_card")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            accentColor.copy(alpha = 0.10f),
                            Color.Transparent
                        )
                    )
                )
                .padding(14.dp)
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
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(accentColor.copy(alpha = 0.18f))
                    ) {
                        if (isPinging) {
                            CircularProgressIndicator(
                                color = accentColor,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                        } else {
                            Icon(
                                imageVector = statusIcon,
                                contentDescription = statusBadgeLabel,
                                tint = accentColor,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "Chẩn đoán AI API (Ping)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = diagnostic.keySourceLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                StatusPill(
                    label = statusBadgeLabel,
                    accentColor = accentColor,
                    modifier = Modifier.testTag("groq_diagnostic_status_badge")
                )
            }

            if (!compact) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Key,
                                contentDescription = null,
                                tint = if (diagnostic.envKeyPresent) EmeraldShield else AmberCaution,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "API Key: ${diagnostic.maskedKeyPreview}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = if (diagnostic.envKeyPresent) EmeraldShield else AmberCaution,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = "Model: ${diagnostic.modelUsed}\nĐộ trễ: ${diagnostic.latencyMs?.let { "${it}ms" } ?: "--"}" +
                                if (diagnostic.checkedAtLabel.isNotBlank()) " • Lúc ${diagnostic.checkedAtLabel}" else "",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(10.dp)
                ) {
                    Text(
                        text = diagnostic.statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag("groq_diagnostic_status_message")
                    )
                    AnimatedVisibility(visible = diagnostic.responseText.isNotBlank()) {
                        Text(
                            text = "Phản hồi API: ${diagnostic.responseText}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = accentColor,
                            modifier = Modifier.testTag("groq_diagnostic_response_text")
                        )
                    }
                }
            }

            if (!compact && onQuickSaveGroqKey != null && diagnostic.status != GroqDiagnosticStatus.SUCCESS) {
                var quickKeyInput by remember { mutableStateOf("") }
                val trimmedQuick = quickKeyInput.trim()
                val enteredVarName = trimmedQuick.equals("GROQ_API_KEY", ignoreCase = true) ||
                    trimmedQuick.equals("NVIDIA_API_KEY", ignoreCase = true)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = quickKeyInput,
                        onValueChange = { quickKeyInput = it },
                        placeholder = { Text("Dán API Key (gsk_... hoặc nvapi-...)") },
                        singleLine = true,
                        isError = enteredVarName,
                        supportingText = if (enteredVarName) {
                            { Text("Không nhập tên biến, hãy dán token thực (gsk_... hoặc nvapi-...)") }
                        } else null,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("groq_quick_key_input")
                    )
                    Button(
                        onClick = {
                            if (quickKeyInput.isNotBlank()) {
                                onQuickSaveGroqKey(quickKeyInput.trim())
                                quickKeyInput = ""
                            }
                        },
                        enabled = quickKeyInput.isNotBlank() && !isPinging && !enteredVarName,
                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldShield),
                        modifier = Modifier
                            .height(52.dp)
                            .minimumInteractiveComponentSize()
                            .testTag("groq_quick_save_ping_button")
                    ) {
                        Text("Lưu & Ping", maxLines = 1)
                    }
                }
            }

            val showAgentPing = !compact && !savedAgentKeyPreview.isNullOrBlank() && onPingSavedAgentKey != null
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = onPingEnvKey,
                    enabled = !isPinging,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (diagnostic.status == GroqDiagnosticStatus.SUCCESS) EmeraldShield else ElectricCyan,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .minimumInteractiveComponentSize()
                        .testTag("groq_diagnostic_ping_button")
                ) {
                    if (isPinging) {
                        CircularProgressIndicator(
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Đang kiểm tra...", maxLines = 1)
                    } else {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (showAgentPing) "Ping Env Key" else "Ping Groq API",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (showAgentPing) {
                    OutlinedButton(
                        onClick = { onPingSavedAgentKey?.invoke() },
                        enabled = !isPinging,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .minimumInteractiveComponentSize()
                            .testTag("groq_diagnostic_ping_agent_button")
                    ) {
                        Text("Ping Agent Key", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
