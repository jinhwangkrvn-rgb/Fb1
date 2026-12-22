package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.isolation.MlKitOcrDebugEvent
import com.example.isolation.MlKitOcrHandoffPhase
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.EmeraldShield
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MlKitOcrDebugCard(
    events: List<MlKitOcrDebugEvent>,
    isPaused: Boolean,
    onTogglePause: () -> Unit,
    onClearLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val latest = events.firstOrNull()
    var showHistory by remember { mutableStateOf(false) }

    val accentColor = when {
        isPaused -> AmberCaution
        latest == null -> ElectricCyan
        latest.phase == MlKitOcrHandoffPhase.OCR_RECOGNIZED_PRE_GROQ -> ElectricCyan
        latest.phase == MlKitOcrHandoffPhase.SOLVED_DIRECT_ZERO_TOKEN -> EmeraldShield
        latest.phase == MlKitOcrHandoffPhase.GROQ_AGENT_RESPONDED -> ElectricViolet
        latest.phase == MlKitOcrHandoffPhase.GROQ_AGENT_FAILED -> MaterialTheme.colorScheme.error
        else -> ElectricCyan
    }

    val statusLabel = when {
        isPaused -> "TẠM DỪNG STREAM"
        latest == null -> "CHỜ QUÉT OCR"
        else -> latest.phase.label.uppercase(Locale.ROOT)
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.55f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("mlkit_ocr_debug_card")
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
                        Icon(
                            imageVector = Icons.Default.DocumentScanner,
                            contentDescription = "ML Kit OCR Live Debug",
                            tint = accentColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "Hear Code & OCR Live Debug (AutoFill)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Nhật ký nghe 'Hear this code' & ML Kit OCR tự điền CAPTCHA (${events.size} bản ghi)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                StatusPill(
                    label = statusLabel,
                    accentColor = accentColor,
                    modifier = Modifier.testTag("mlkit_ocr_debug_status_badge")
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = onTogglePause,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("mlkit_ocr_debug_pause_button")
                ) {
                    Icon(
                        imageVector = if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isPaused) "Tiếp tục" else "Tạm dừng",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = onClearLogs,
                    enabled = events.isNotEmpty(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("mlkit_ocr_debug_clear_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteSweep,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Xóa log",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (latest != null) {
                    IconButton(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(
                                ClipData.newPlainText("ML Kit OCR Debug", latest.formatShareableSummary())
                            )
                            Toast.makeText(context, "Đã sao chép dữ liệu ML Kit OCR", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("mlkit_ocr_debug_copy_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = "Sao chép dữ liệu ML Kit OCR",
                            tint = accentColor
                        )
                    }
                }
            }

            if (latest == null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("mlkit_ocr_debug_empty_state")
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(12.dp)
                    ) {
                        Text(
                            text = "Chưa có dữ liệu ML Kit OCR nào được ghi nhận.",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Khi container cách ly gặp CAPTCHA, AutoFill sẽ ưu tiên bấm 'Hear this code' để nghe mã âm thanh và gõ từng phím giống người thật (dự phòng ML Kit OCR), ghi log tại đây.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                val timeLabel = remember(latest.timestampMs) {
                    SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date(latest.timestampMs))
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("mlkit_ocr_latest_capture_card")
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(12.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "${latest.appName.ifBlank { "Container" }} • :prism_clone_${latest.slotIndex} • $timeLabel",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = accentColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            StatusPill(
                                label = if (latest.usedCroppedRegion) "CROPPED" else "FULL",
                                accentColor = if (latest.usedCroppedRegion) EmeraldShield else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (latest.pageUrl.isNotBlank()) {
                            Text(
                                text = "URL: ${latest.pageUrl}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Text(
                            text = "Vùng quét: ${latest.cropSummary}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        // Candidate & Number highlights
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            StatusPill(
                                label = "Ứng viên: ${latest.selectedCandidate.ifBlank { "(trống)" }}",
                                accentColor = if (latest.selectedCandidate.isNotBlank()) EmeraldShield else AmberCaution,
                                modifier = Modifier.testTag("mlkit_ocr_selected_candidate")
                            )
                            if (latest.detectedNumber.isNotBlank()) {
                                StatusPill(
                                    label = "Số chính: ${latest.detectedNumber}",
                                    accentColor = ElectricCyan,
                                    modifier = Modifier.testTag("mlkit_ocr_detected_number")
                                )
                            }
                        }

                        // Numbers recognized
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Các số ML Kit đọc được (trước Groq):",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (latest.rawRecognizedNumbers.isEmpty()) {
                                Text(
                                    text = "(Không phát hiện chuỗi số)",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.testTag("mlkit_ocr_latest_numbers")
                                )
                            } else {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .semantics(mergeDescendants = true) {}
                                        .testTag("mlkit_ocr_latest_numbers")
                                ) {
                                    latest.rawRecognizedNumbers.forEach { num ->
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = ElectricCyan.copy(alpha = 0.14f),
                                            border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.4f))
                                        ) {
                                            Text(
                                                text = num,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = FontWeight.Bold,
                                                color = ElectricCyan,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Raw OCR Lines
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(10.dp)
                            ) {
                                Text(
                                    text = "Văn bản ML Kit OCR thô (${latest.rawRecognizedLines.size} dòng):",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (latest.rawRecognizedLines.isNotEmpty()) {
                                        latest.rawRecognizedLines.joinToString("\n")
                                    } else {
                                        "(ML Kit chưa trích xuất được dòng chữ nào)"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = if (latest.rawRecognizedLines.isNotEmpty()) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.testTag("mlkit_ocr_latest_raw_text")
                                )
                                if (latest.mlKitReason.isNotBlank()) {
                                    Text(
                                        text = "Ghi chú ML Kit: ${latest.mlKitReason}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        // Pre-Groq Handoff Prompt Payload
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = ElectricViolet.copy(alpha = 0.08f),
                            border = BorderStroke(1.dp, ElectricViolet.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(10.dp)
                            ) {
                                Text(
                                    text = "Payload chuyển sang AI Agent (${latest.targetAgentName.ifBlank { "Groq" }} • ${latest.targetAgentModel.ifBlank { "default" }}):",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = ElectricViolet
                                )
                                Text(
                                    text = latest.promptPayloadToAgent.ifBlank {
                                        "(Không có OCR hint bổ sung — Groq sẽ dùng ảnh/DOM trực tiếp)"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.testTag("mlkit_ocr_handoff_payload")
                                )
                            }
                        }

                        // Agent / Local Result
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            border = BorderStroke(1.dp, accentColor.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                                modifier = Modifier.padding(10.dp)
                            ) {
                                Text(
                                    text = "Trạng thái xử lý tiếp theo:",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = accentColor
                                )
                                Text(
                                    text = latest.agentResponseSummary.ifBlank {
                                        "Đang chờ ${latest.targetAgentName.ifBlank { "Groq AI Agent" }} xử lý kết quả ML Kit OCR..."
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.testTag("mlkit_ocr_agent_response")
                                )
                            }
                        }
                    }
                }

                if (events.size > 1) {
                    OutlinedButton(
                        onClick = { showHistory = !showHistory },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("mlkit_ocr_toggle_history_button")
                    ) {
                        Text(
                            text = if (showHistory) {
                                "Thu gọn lịch sử (${events.size - 1} lượt trước)"
                            } else {
                                "Xem lịch sử (${events.size - 1} lượt trước)"
                            }
                        )
                    }

                    AnimatedVisibility(visible = showHistory) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("mlkit_ocr_debug_history_list")
                        ) {
                            events.drop(1).take(6).forEach { item ->
                                val itemTime = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(item.timestampMs))
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(3.dp),
                                        modifier = Modifier.padding(10.dp)
                                    ) {
                                        Row(
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = "$itemTime • ${item.appName.ifBlank { "Container" }}",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = item.phase.label,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = ElectricCyan
                                            )
                                        }
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                        Text(
                                            text = "OCR: ${item.selectedCandidate.ifBlank { item.rawRecognizedLines.joinToString(" | ").ifBlank { "--" } }}" +
                                                if (item.rawRecognizedNumbers.isNotEmpty()) " | Số: ${item.rawRecognizedNumbers.joinToString(", ")}" else "",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = FontFamily.Monospace,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (item.agentResponseSummary.isNotBlank()) {
                                            Text(
                                                text = "→ ${item.agentResponseSummary}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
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
}
