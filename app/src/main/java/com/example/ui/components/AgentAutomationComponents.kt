package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.SpaceTaskEntity
import com.example.data.local.VirtualSpaceEntity
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.EmeraldShield
import com.example.ui.viewmodel.AiAgentUiState

object AiAgentDirectivePresets {
    val samples: List<Pair<String, String>> = listOf(
        "Đa kênh Bán hàng (3 Space)" to
            "Tạo 3 không gian riêng: TikTok Live (JP), Zalo CSKH chế độ Desktop (SG) và Facebook Ads (US) kèm đầy đủ Shield & tác vụ tự động.",
        "Ẩn danh Telegram & X" to
            "Khởi tạo 2 không gian ẩn danh cho Telegram và X (Twitter) qua VPN Đức và Hàn Quốc, bật chặn WebRTC & Fingerprint.",
        "Reels & Threads Creator" to
            "Tạo 2 không gian Instagram và Threads giả lập Pixel 10 Pro XL và Xiaomi 15 Ultra kèm tác vụ mở app và dọn cache.",
        "VIP Công việc SG" to
            "Thiết lập 1 không gian VIP cho WhatsApp Business và LinkedIn dùng VPN Singapore cố định và 4 lớp Shield."
    )
}

@Composable
fun AiAgentOrchestratorPanel(
    agentState: AiAgentUiState,
    totalSpacesCount: Int,
    totalTasksCount: Int,
    onRunDirective: (String) -> Unit,
    onResetAgent: () -> Unit,
    onGoToCreatedSpace: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var directiveInput by remember { mutableStateOf("") }
    val isBusy = agentState is AiAgentUiState.Planning || agentState is AiAgentUiState.Executing

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, ElectricViolet.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(16.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        StatusPill(
                            label = "AI AGENT • TỰ ĐỘNG HÓA",
                            accentColor = ElectricViolet
                        )
                        StatusPill(
                            label = "$totalSpacesCount Không gian • $totalTasksCount Tác vụ",
                            accentColor = EmeraldShield
                        )
                    }

                    Text(
                        text = "Ra lệnh cho AI Agent Tạo Không gian & Tác vụ",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = "Nhập chỉ thị bằng tiếng Việt tự nhiên. AI Agent sẽ tự tạo nhiều Không gian cô lập, gắn IP VPNGate riêng, đổi thiết bị Android đời mới, nhân bản app và tạo tác vụ tự động bên trong từng Không gian.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedTextField(
                        value = directiveInput,
                        onValueChange = { directiveInput = it },
                        label = { Text("Chỉ thị cho AI Agent") },
                        placeholder = {
                            Text("VD: Tạo 3 không gian TikTok Shop (JP), Zalo Web (SG), Facebook (US) kèm Shield & tác vụ")
                        },
                        minLines = 3,
                        maxLines = 5,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ai_agent_directive_input")
                    )

                    Text(
                        text = "Mẫu chỉ thị nhanh:",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(AiAgentDirectivePresets.samples, key = { it.first }) { (label, prompt) ->
                            FilterChip(
                                selected = directiveInput == prompt,
                                onClick = { directiveInput = prompt },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.AutoAwesome,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                },
                                label = { Text(label) }
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            onClick = { onRunDirective(directiveInput) },
                            enabled = directiveInput.isNotBlank() && !isBusy,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("ai_agent_run_button")
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Icon(Icons.Default.SmartToy, contentDescription = null)
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(if (isBusy) "AI Agent đang thực thi..." else "Chạy AI Agent Tự động")
                        }
                        if (agentState !is AiAgentUiState.Idle && !isBusy) {
                            OutlinedButton(
                                onClick = onResetAgent,
                                modifier = Modifier.height(48.dp)
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = "Đặt lại")
                            }
                        }
                    }
                }
            }
        }

        item {
            AiAgentStateFeedbackCard(
                agentState = agentState,
                onGoToCreatedSpace = onGoToCreatedSpace,
                onRetry = {
                    if (directiveInput.isNotBlank()) onRunDirective(directiveInput)
                }
            )
        }
    }
}

@Composable
fun AiAgentStateFeedbackCard(
    agentState: AiAgentUiState,
    onGoToCreatedSpace: ((String) -> Unit)? = null,
    onRetry: (() -> Unit)? = null
) {
    when (agentState) {
        AiAgentUiState.Idle -> {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(16.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.SmartToy,
                        contentDescription = null,
                        tint = ElectricViolet,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = "AI Agent sẵn sàng nhận chỉ thị. Bạn có thể yêu cầu tạo đồng thời nhiều Không gian mạng xã hội với VPN, thiết bị giả lập và danh sách tác vụ riêng biệt.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        is AiAgentUiState.Planning -> {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(16.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = "AI Agent đang lập kế hoạch Không gian & Tác vụ...",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(
                        text = "Chỉ thị: \"${agentState.directive}\"",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        is AiAgentUiState.Executing -> {
            val progress = if (agentState.totalSpaces > 0) {
                (agentState.completedSpaces.toFloat() / agentState.totalSpaces.toFloat()).coerceIn(0.05f, 1f)
            } else 0.3f
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, ElectricViolet.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(16.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Đang khởi tạo ${agentState.completedSpaces}/${agentState.totalSpaces} Không gian",
                            style = MaterialTheme.typography.titleSmall,
                            color = ElectricViolet
                        )
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    }
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = agentState.currentStep,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    agentState.logs.takeLast(6).forEach { line ->
                        Text(
                            text = line,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        is AiAgentUiState.Completed -> {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(1.dp, EmeraldShield.copy(alpha = 0.7f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("ai_agent_completed_card")
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(16.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = EmeraldShield
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Hoàn tất Tự động hóa AI Agent",
                                style = MaterialTheme.typography.titleMedium,
                                color = EmeraldShield
                            )
                        }
                        StatusPill(
                            label = "${agentState.spacesCreated} Space • ${agentState.tasksCreated} Tác vụ",
                            accentColor = EmeraldShield
                        )
                    }

                    Text(
                        text = agentState.summary,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = "Đã tạo ${agentState.spacesCreated} Không gian mới, ${agentState.appsCreated} Ứng dụng nhân bản và ${agentState.tasksCreated} Tác vụ thực thi.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(12.dp)
                        ) {
                            agentState.logs.forEach { line ->
                                Text(
                                    text = line,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    val targetSpaceId = agentState.firstCreatedSpaceId
                    if (targetSpaceId != null && onGoToCreatedSpace != null) {
                        Button(
                            onClick = { onGoToCreatedSpace(targetSpaceId) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("ai_agent_open_created_space_button")
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Mở Không gian & Tác vụ vừa tạo")
                        }
                    }
                }
            }
        }

        is AiAgentUiState.Error -> {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("ai_agent_error_card")
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(16.dp)
                ) {
                    Text(
                        text = "AI Agent gặp sự cố",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    Text(
                        text = agentState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    if (onRetry != null) {
                        TextButton(onClick = onRetry) {
                            Text("Thử lại")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AiAgentQuickCommandCard(
    agentState: AiAgentUiState,
    onOpenDirectiveModal: () -> Unit,
    onOpenFullAiTab: () -> Unit
) {
    val isBusy = agentState is AiAgentUiState.Planning || agentState is AiAgentUiState.Executing
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, ElectricViolet.copy(alpha = 0.6f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_ai_agent_quick_card")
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
                        imageVector = Icons.Default.SmartToy,
                        contentDescription = null,
                        tint = ElectricViolet,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "AI Agent Điều phối Không gian & Tác vụ",
                            style = MaterialTheme.typography.titleSmall
                        )
                        val subtitleText = when (agentState) {
                            is AiAgentUiState.Planning -> "Đang phân tích chỉ thị..."
                            is AiAgentUiState.Executing -> "${agentState.completedSpaces}/${agentState.totalSpaces} Không gian • ${agentState.currentStep}"
                            is AiAgentUiState.Completed -> "Vừa tạo ${agentState.spacesCreated} Space & ${agentState.tasksCreated} Tác vụ"
                            is AiAgentUiState.Error -> "Lỗi: ${agentState.message}"
                            AiAgentUiState.Idle -> "Ra lệnh tạo nhiều Không gian, VPN, thiết bị & tác vụ tự động"
                        }
                        Text(
                            text = subtitleText,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (agentState is AiAgentUiState.Completed) EmeraldShield else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (isBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = onOpenDirectiveModal,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("home_open_ai_agent_dialog_button")
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Giao chỉ thị AI")
                }
                FilledTonalButton(
                    onClick = onOpenFullAiTab,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("home_goto_ai_agent_tab_button")
                ) {
                    Text("Bảng AI Agent")
                }
            }
        }
    }
}

@Composable
fun AiAgentDirectiveDialog(
    agentState: AiAgentUiState,
    onDismiss: () -> Unit,
    onExecuteDirective: (String) -> Unit
) {
    var directive by remember { mutableStateOf("") }
    val isBusy = agentState is AiAgentUiState.Planning || agentState is AiAgentUiState.Executing

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.SmartToy, contentDescription = null, tint = ElectricViolet) },
        title = { Text("Chỉ thị cho AI Agent") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "AI Agent sẽ tự động tạo nhiều Không gian độc lập, gắn IP VPNGate, chọn model Android, nhân bản app và tạo danh sách tác vụ bên trong mỗi Không gian.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = directive,
                    onValueChange = { directive = it },
                    label = { Text("Nhập chỉ thị") },
                    placeholder = { Text("VD: Tạo 3 không gian TikTok JP, Zalo SG, Facebook US...") },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dialog_ai_agent_input")
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(AiAgentDirectivePresets.samples, key = { it.first }) { (label, prompt) ->
                        FilterChip(
                            selected = directive == prompt,
                            onClick = { directive = prompt },
                            label = { Text(label) }
                        )
                    }
                }
                if (agentState !is AiAgentUiState.Idle) {
                    AiAgentStateFeedbackCard(
                        agentState = agentState,
                        onGoToCreatedSpace = { onDismiss() },
                        onRetry = { if (directive.isNotBlank()) onExecuteDirective(directive) }
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onExecuteDirective(directive) },
                enabled = directive.isNotBlank() && !isBusy,
                modifier = Modifier.testTag("dialog_ai_agent_submit")
            ) {
                Text(if (isBusy) "Đang chạy..." else "Thực thi")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Đóng")
            }
        }
    )
}

@Composable
fun SpaceTasksCard(
    space: VirtualSpaceEntity,
    tasks: List<SpaceTaskEntity>,
    onExecuteAllAutoTasks: () -> Unit,
    onExecuteTask: (SpaceTaskEntity) -> Unit,
    onToggleTaskDone: (SpaceTaskEntity) -> Unit,
    onDeleteTask: (String) -> Unit,
    onAddManualTask: (title: String, description: String, taskType: String, priority: Int) -> Unit
) {
    var showAddTaskDialog by remember { mutableStateOf(false) }
    val doneCount = tasks.count { it.status == "DONE" }
    val hasPending = tasks.any { it.status != "DONE" }

    if (showAddTaskDialog) {
        AddSpaceTaskDialog(
            spaceName = space.spaceName,
            onDismiss = { showAddTaskDialog = false },
            onConfirm = { title, desc, type, priority ->
                onAddManualTask(title, desc, type, priority)
                showAddTaskDialog = false
            }
        )
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("space_tasks_card")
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
                        imageVector = Icons.Default.TaskAlt,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "Tác vụ trong ${space.spaceName}",
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (tasks.isEmpty()) "Chưa có tác vụ nào" else "$doneCount/${tasks.size} hoàn thành",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (hasPending) {
                        FilledTonalButton(
                            onClick = onExecuteAllAutoTasks,
                            contentPadding = PaddingValues(horizontal = 10.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("space_tasks_run_all_button")
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Chạy tất cả")
                        }
                    }
                    OutlinedButton(
                        onClick = { showAddTaskDialog = true },
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("space_tasks_add_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Thêm")
                    }
                }
            }

            if (tasks.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Không gian này chưa có tác vụ. Nhấn 'Thêm' để tạo thủ công hoặc dùng AI Agent ở trên để tự động lập không gian và tác vụ.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    tasks.forEach { task ->
                        SpaceTaskItemRow(
                            task = task,
                            onExecute = { onExecuteTask(task) },
                            onToggleDone = { onToggleTaskDone(task) },
                            onDelete = { onDeleteTask(task.taskId) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SpaceTaskItemRow(
    task: SpaceTaskEntity,
    onExecute: () -> Unit,
    onToggleDone: () -> Unit,
    onDelete: () -> Unit
) {
    val isDone = task.status == "DONE"
    val isRunning = task.status == "RUNNING"
    val typeInfo = taskTypeDisplay(task.taskType)

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            1.dp,
            if (isDone) EmeraldShield.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("space_task_row_${task.taskId}")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                IconButton(
                    onClick = onToggleDone,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("space_task_toggle_${task.taskId}")
                ) {
                    Icon(
                        imageVector = if (isDone) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                        contentDescription = if (isDone) "Đánh dấu chưa xong" else "Đánh dấu hoàn thành",
                        tint = if (isDone) EmeraldShield else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = task.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        textDecoration = if (isDone) TextDecoration.LineThrough else TextDecoration.None,
                        color = if (isDone) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                    )
                    if (task.description.isNotBlank()) {
                        Text(
                            text = task.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (isRunning) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .padding(horizontal = 8.dp)
                            .size(20.dp),
                        strokeWidth = 2.dp
                    )
                } else if (!isDone && task.isAutoExecutable) {
                    FilledTonalButton(
                        onClick = onExecute,
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("space_task_run_${task.taskId}")
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = "Chạy tác vụ", modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(3.dp))
                        Text("Chạy")
                    }
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("space_task_delete_${task.taskId}")
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "Xóa tác vụ",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(start = 12.dp)
            ) {
                StatusPill(label = typeInfo.first, accentColor = typeInfo.second)
                if (task.createdByAgent) {
                    StatusPill(label = "AI AGENT", accentColor = ElectricViolet)
                }
                StatusPill(
                    label = "Ưu tiên ${task.priority}",
                    accentColor = if (task.priority == 1) AmberCaution else MaterialTheme.colorScheme.secondary
                )
            }

            if (task.lastRunSummary.isNotBlank()) {
                Text(
                    text = "Kết quả: ${task.lastRunSummary}",
                    style = MaterialTheme.typography.labelSmall,
                    color = EmeraldShield,
                    modifier = Modifier.padding(start = 12.dp, bottom = 2.dp)
                )
            }
        }
    }
}

private fun taskTypeDisplay(taskType: String): Pair<String, Color> {
    return when (taskType) {
        "CONFIGURE_SHIELD" -> "Bật Shield" to EmeraldShield
        "ROTATE_DEVICE" -> "Xoay Thiết bị" to ElectricViolet
        "BIND_CONNECT_VPN" -> "Kết nối VPN" to Color(0xFF00E5FF)
        "LAUNCH_ISOLATED" -> "Mở App Cô lập" to Color(0xFF38BDF8)
        "CLEAR_CACHE" -> "Dọn Cache" to AmberCaution
        else -> "Ghi chú" to Color(0xFF94A3B8)
    }
}

@Composable
private fun AddSpaceTaskDialog(
    spaceName: String,
    onDismiss: () -> Unit,
    onConfirm: (title: String, description: String, taskType: String, priority: Int) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf("CONFIGURE_SHIELD") }
    var priority by remember { mutableIntStateOf(1) }

    val taskTypes = listOf(
        "CONFIGURE_SHIELD" to "Bật Shield",
        "BIND_CONNECT_VPN" to "Kết nối VPN",
        "ROTATE_DEVICE" to "Xoay thiết bị",
        "LAUNCH_ISOLATED" to "Mở App cô lập",
        "CLEAR_CACHE" to "Dọn Cache",
        "CUSTOM_NOTE" to "Checklist"
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Thêm tác vụ vào $spaceName") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Tên tác vụ") },
                    placeholder = { Text("VD: Bật Shield & kiểm tra IP Nhật") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("add_task_title_input")
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Mô tả chi tiết (tuỳ chọn)") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Loại thực thi:", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(taskTypes, key = { it.first }) { (typeKey, label) ->
                        FilterChip(
                            selected = selectedType == typeKey,
                            onClick = { selectedType = typeKey },
                            label = { Text(label) }
                        )
                    }
                }
                Text("Mức ưu tiên:", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1 to "Cao", 2 to "Vừa", 3 to "Thấp").forEach { (p, label) ->
                        FilterChip(
                            selected = priority == p,
                            onClick = { priority = p },
                            label = { Text(label) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(title, description, selectedType, priority) },
                enabled = title.isNotBlank(),
                modifier = Modifier.testTag("add_task_confirm_button")
            ) {
                Text("Lưu tác vụ")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Hủy")
            }
        }
    )
}
