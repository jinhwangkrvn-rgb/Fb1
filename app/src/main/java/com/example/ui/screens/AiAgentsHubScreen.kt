package com.example.ui.screens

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.ai.AiModelCatalogClient
import com.example.data.ai.AiModelFetchResult
import com.example.data.ai.AutoFillPolicyHelper
import com.example.data.ai.AutoFillSpeedPreset
import com.example.data.ai.GroqAgentConfig
import com.example.data.ai.GroqDiagnosticStatus
import com.example.data.ai.GroqPingDiagnosticResult
import com.example.data.local.AiAgentEntity
import com.example.isolation.MlKitOcrDebugEvent
import com.example.ui.components.AiAgentEditorDialog
import com.example.ui.components.AiAgentOrchestratorPanel
import com.example.ui.components.GroqApiDiagnosticCard
import com.example.ui.components.MlKitOcrDebugCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.EmeraldShield
import com.example.ui.viewmodel.AiAgentUiState
import com.example.ui.viewmodel.ChatMessage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiAgentsHubScreen(
    aiAgents: List<AiAgentEntity>,
    agentState: AiAgentUiState,
    totalSpacesCount: Int,
    totalTasksCount: Int,
    chatMessages: List<ChatMessage>,
    chatError: String?,
    isChatSending: Boolean,
    onSaveAgent: (String?, String, String, String, String, String, String, String, Boolean) -> Unit,
    onDeleteAgent: (String) -> Unit,
    onRunAgentDirective: (String) -> Unit,
    onResetAgent: () -> Unit,
    onGoToCreatedSpace: (String) -> Unit,
    onSendChat: (String) -> Unit,
    onResetChat: () -> Unit,
    groqDiagnostic: GroqPingDiagnosticResult = GroqPingDiagnosticResult(),
    onPingGroqEnv: () -> Unit = {},
    onPingGroqCustomKey: (String, String) -> Unit = { _, _ -> },
    onPingAgent: (AiAgentEntity) -> Unit = { agent ->
        onPingGroqCustomKey(agent.apiKey, "Agent: ${agent.agentName}")
    },
    onQuickSaveGroqKey: ((String) -> Unit)? = null,
    autoFillAgent: AiAgentEntity? = null,
    onAssignAutoFillAgent: (String) -> Unit = {},
    onUpdateAutoFillPolicy: (
        agentId: String,
        canAutoFillPersona: Boolean,
        canAutoFillOtp: Boolean,
        canSolveCaptcha: Boolean,
        canHandleCheckpoint282: Boolean,
        canAutoTapAndDrag: Boolean,
        autoSubmitForms: Boolean,
        autoStepDelayMs: Long,
        customBirthdayDdMmYyyy: String,
        maxVisionRetries: Int,
        systemPrompt: String
    ) -> Unit = { _, _, _, _, _, _, _, _, _, _, _ -> },
    mlKitOcrEvents: List<MlKitOcrDebugEvent> = emptyList(),
    isMlKitOcrPaused: Boolean = false,
    onToggleMlKitOcrPause: () -> Unit = {},
    onClearMlKitOcrEvents: () -> Unit = {},
    onFetchModelsCatalog: suspend (modelsEndpointUrl: String, apiKey: String, provider: String) -> AiModelFetchResult = { url, key, prov ->
        AiModelCatalogClient.fetchModelsFromEndpoint(url, key, prov)
    },
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var editingAgent by remember { mutableStateOf<AiAgentEntity?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var pendingDeleteAgent by remember { mutableStateOf<AiAgentEntity?>(null) }

    val savedAgentWithKey = remember(aiAgents, autoFillAgent) {
        val candidates = listOfNotNull(autoFillAgent) + aiAgents
        candidates.firstOrNull { agent ->
            AutoFillPolicyHelper.hasValidCredentials(agent)
        }
    }

    LaunchedEffect(savedAgentWithKey?.agentId) {
        if (groqDiagnostic.status == GroqDiagnosticStatus.IDLE) {
            val isSavedGeminiFree = savedAgentWithKey?.let {
                GroqAgentConfig.isGeminiFreeProviderOrEndpoint(
                    it.provider.ifBlank { it.agentName },
                    it.endpointUrl
                )
            } == true
            if (isSavedGeminiFree) {
                onPingAgent(savedAgentWithKey!!)
            } else if (GroqAgentConfig.readBuildConfigGroqKey().isNotBlank()) {
                onPingGroqEnv()
            } else if (savedAgentWithKey != null) {
                onPingAgent(savedAgentWithKey)
            } else if (GroqAgentConfig.readBuildConfigNvidiaKey().isNotBlank()) {
                val nvidiaAgent = aiAgents.firstOrNull {
                    GroqAgentConfig.isNvidiaProviderOrEndpoint(it.provider, it.endpointUrl)
                }
                if (nvidiaAgent != null) {
                    onPingAgent(nvidiaAgent)
                } else {
                    onPingGroqEnv()
                }
            } else {
                onPingGroqEnv()
            }
        }
    }

    if (showAddDialog || editingAgent != null) {
        AiAgentEditorDialog(
            existing = editingAgent,
            onDismiss = {
                showAddDialog = false
                editingAgent = null
            },
            onSave = { id, name, role, prov, key, url, model, prompt, active ->
                onSaveAgent(id, name, role, prov, key, url, model, prompt, active)
                showAddDialog = false
                editingAgent = null
            },
            onFetchModels = onFetchModelsCatalog
        )
    }

    pendingDeleteAgent?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteAgent = null },
            title = { Text("Xóa AI Agent?") },
            text = { Text("Bạn có chắc muốn xóa agent '${target.agentName}' (${target.provider}) khỏi hệ thống?") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteAgent(target.agentId)
                        pendingDeleteAgent = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Xóa")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteAgent = null }) { Text("Hủy") }
            }
        )
    }

    Column(modifier = modifier.fillMaxSize()) {
        SecondaryTabRow(selectedTabIndex = selectedTab) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text("AI Agents", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                icon = { Icon(Icons.Default.SmartToy, contentDescription = null) },
                modifier = Modifier.testTag("ai_tab_agents_hub")
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text("Điều phối", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                icon = { Icon(Icons.Default.TaskAlt, contentDescription = null) },
                modifier = Modifier.testTag("ai_tab_agent_orchestrator")
            )
            Tab(
                selected = selectedTab == 2,
                onClick = { selectedTab = 2 },
                text = { Text("Trợ lý AI", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                icon = { Icon(Icons.Default.AutoAwesome, contentDescription = null) },
                modifier = Modifier.testTag("ai_tab_architect_chat")
            )
        }

        when (selectedTab) {
            0 -> AiAgentsListPanel(
                agents = aiAgents,
                autoFillAgent = autoFillAgent,
                groqDiagnostic = groqDiagnostic,
                onPingGroqEnv = onPingGroqEnv,
                savedAgentWithKey = savedAgentWithKey,
                onPingSavedAgentKey = savedAgentWithKey?.let { agent ->
                    { onPingAgent(agent) }
                },
                onQuickSaveGroqKey = onQuickSaveGroqKey,
                onPingAgent = onPingAgent,
                onAddAgent = { showAddDialog = true },
                onEditAgent = { editingAgent = it },
                onDeleteAgent = { pendingDeleteAgent = it },
                onAssignAutoFillAgent = onAssignAutoFillAgent,
                onUpdateAutoFillPolicy = onUpdateAutoFillPolicy,
                mlKitOcrEvents = mlKitOcrEvents,
                isMlKitOcrPaused = isMlKitOcrPaused,
                onToggleMlKitOcrPause = onToggleMlKitOcrPause,
                onClearMlKitOcrEvents = onClearMlKitOcrEvents
            )
            1 -> AiAgentOrchestratorPanel(
                agentState = agentState,
                totalSpacesCount = totalSpacesCount,
                totalTasksCount = totalTasksCount,
                onRunDirective = onRunAgentDirective,
                onResetAgent = onResetAgent,
                onGoToCreatedSpace = onGoToCreatedSpace
            )
            2 -> SecurityArchitectChatPanel(
                messages = chatMessages,
                chatError = chatError,
                isSending = isChatSending,
                groqDiagnostic = groqDiagnostic,
                onPingGroqEnv = onPingGroqEnv,
                onSend = onSendChat,
                onReset = onResetChat
            )
        }
    }
}

@Composable
private fun AiAgentsListPanel(
    agents: List<AiAgentEntity>,
    autoFillAgent: AiAgentEntity?,
    groqDiagnostic: GroqPingDiagnosticResult,
    onPingGroqEnv: () -> Unit,
    savedAgentWithKey: AiAgentEntity?,
    onPingSavedAgentKey: (() -> Unit)?,
    onQuickSaveGroqKey: ((String) -> Unit)?,
    onPingAgent: (AiAgentEntity) -> Unit,
    onAddAgent: () -> Unit,
    onEditAgent: (AiAgentEntity) -> Unit,
    onDeleteAgent: (AiAgentEntity) -> Unit,
    onAssignAutoFillAgent: (String) -> Unit,
    onUpdateAutoFillPolicy: (
        String,
        Boolean,
        Boolean,
        Boolean,
        Boolean,
        Boolean,
        Boolean,
        Long,
        String,
        Int,
        String
    ) -> Unit,
    mlKitOcrEvents: List<MlKitOcrDebugEvent>,
    isMlKitOcrPaused: Boolean,
    onToggleMlKitOcrPause: () -> Unit,
    onClearMlKitOcrEvents: () -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("ai_agents_lazy_column"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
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
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(ElectricViolet.copy(alpha = 0.2f))
                            ) {
                                Icon(
                                    imageVector = Icons.Default.SmartToy,
                                    contentDescription = null,
                                    tint = ElectricViolet
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = "AI Panel • Quản lý AI Agent & Phân quyền",
                                    style = MaterialTheme.typography.titleLarge
                                )
                                Text(
                                    text = "Thêm AI Agent, gán API trực tiếp (Groq, NVIDIA NIM, OpenAI, OpenRouter, GLM, Custom) & điều phối Tự động điền",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Button(
                        onClick = onAddAgent,
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricViolet),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("add_ai_agent_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Thêm AI Agent Mới")
                    }
                }
            }
        }

        item {
            GroqApiDiagnosticCard(
                diagnostic = groqDiagnostic,
                onPingEnvKey = onPingGroqEnv,
                savedAgentKeyPreview = savedAgentWithKey?.let {
                    if (GroqAgentConfig.isGeminiFreeProviderOrEndpoint(it.provider.ifBlank { it.agentName }, it.endpointUrl)) {
                        "Firebase App Check (Free)"
                    } else {
                        GroqAgentConfig.resolveAgentApiKey(
                            it.provider,
                            GroqAgentConfig.resolveEffectiveEndpoint(it.provider, it.endpointUrl),
                            it.apiKey
                        )
                    }
                },
                onPingSavedAgentKey = onPingSavedAgentKey,
                onQuickSaveGroqKey = onQuickSaveGroqKey
            )
        }

        item {
            MlKitOcrDebugCard(
                events = mlKitOcrEvents,
                isPaused = isMlKitOcrPaused,
                onTogglePause = onToggleMlKitOcrPause,
                onClearLogs = onClearMlKitOcrEvents
            )
        }

        item {
            AutoFillAgentControlCard(
                agents = agents,
                assignedAgent = autoFillAgent,
                onAssignAgent = onAssignAutoFillAgent,
                onPingAgent = onPingAgent,
                onSavePolicy = onUpdateAutoFillPolicy
            )
        }

        if (agents.isEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp)
                    ) {
                        Icon(
                            Icons.Default.SmartToy,
                            contentDescription = null,
                            tint = ElectricViolet,
                            modifier = Modifier.size(40.dp)
                        )
                        Text("Chưa có AI Agent nào được cấu hình", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Nhấn 'Thêm AI Agent Mới' để bắt đầu gán API key và endpoint cho agent.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(agents, key = { it.agentId }) { agent ->
                AiAgentCard(
                    agent = agent,
                    isAutoFillAssigned = autoFillAgent?.agentId == agent.agentId,
                    onAssignAutoFill = { onAssignAutoFillAgent(agent.agentId) },
                    onEdit = { onEditAgent(agent) },
                    onDelete = { onDeleteAgent(agent) }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun AutoFillAgentControlCard(
    agents: List<AiAgentEntity>,
    assignedAgent: AiAgentEntity?,
    onAssignAgent: (String) -> Unit,
    onPingAgent: (AiAgentEntity) -> Unit,
    onSavePolicy: (
        String,
        Boolean,
        Boolean,
        Boolean,
        Boolean,
        Boolean,
        Boolean,
        Long,
        String,
        Int,
        String
    ) -> Unit
) {
    var selectedEditAgentId by remember(assignedAgent?.agentId, agents.size) {
        mutableStateOf(assignedAgent?.agentId ?: agents.firstOrNull()?.agentId)
    }
    val targetAgent = agents.firstOrNull { it.agentId == selectedEditAgentId }
        ?: assignedAgent
        ?: agents.firstOrNull()
    val isEditingPrimary = targetAgent != null && assignedAgent?.agentId == targetAgent.agentId
    var canPersona by remember(targetAgent?.agentId, targetAgent?.canAutoFillPersona) {
        mutableStateOf(targetAgent?.canAutoFillPersona ?: true)
    }
    var canOtp by remember(targetAgent?.agentId, targetAgent?.canAutoFillOtp) {
        mutableStateOf(targetAgent?.canAutoFillOtp ?: true)
    }
    var canCaptcha by remember(targetAgent?.agentId, targetAgent?.canSolveCaptcha) {
        mutableStateOf(targetAgent?.canSolveCaptcha ?: true)
    }
    var can282 by remember(targetAgent?.agentId, targetAgent?.canHandleCheckpoint282) {
        mutableStateOf(targetAgent?.canHandleCheckpoint282 ?: true)
    }
    var canTapDrag by remember(targetAgent?.agentId, targetAgent?.canAutoTapAndDrag) {
        mutableStateOf(targetAgent?.canAutoTapAndDrag ?: true)
    }
    var autoSubmit by remember(targetAgent?.agentId, targetAgent?.autoSubmitForms) {
        mutableStateOf(targetAgent?.autoSubmitForms ?: true)
    }
    var stepDelayMs by remember(targetAgent?.agentId, targetAgent?.autoStepDelayMs) {
        mutableStateOf(targetAgent?.autoStepDelayMs ?: 1800L)
    }
    var birthdayInput by remember(targetAgent?.agentId, targetAgent?.customBirthdayDdMmYyyy) {
        mutableStateOf(targetAgent?.customBirthdayDdMmYyyy.orEmpty())
    }
    var maxVisionRetries by remember(targetAgent?.agentId, targetAgent?.maxVisionRetries) {
        mutableStateOf(targetAgent?.maxVisionRetries ?: 6)
    }
    var customPrompt by remember(targetAgent?.agentId, targetAgent?.systemPrompt) {
        mutableStateOf(targetAgent?.systemPrompt.orEmpty())
    }

    val isBirthdayValid = birthdayInput.isBlank() || AutoFillPolicyHelper.parseBirthdayMmDdYyyy(birthdayInput) != null

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, EmeraldShield.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("autofill_agent_control_card")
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Phân quyền AI Agent theo từng bước",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (targetAgent != null) {
                            val roleHint = if (isEditingPrimary) "Auto-Fill chính" else "Agent chuyên trách"
                            "Đang cấu hình: ${targetAgent.agentName} ($roleHint)"
                        } else {
                            "Chưa có AI Agent nào — thêm Agent mới ở trên để phân quyền."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (targetAgent != null) EmeraldShield else AmberCaution
                    )
                }
                StatusPill(
                    label = when {
                        targetAgent == null -> "Chưa gán"
                        isEditingPrimary -> "Agent chính"
                        else -> "Chuyên trách"
                    },
                    accentColor = when {
                        targetAgent == null -> AmberCaution
                        isEditingPrimary -> EmeraldShield
                        else -> ElectricViolet
                    }
                )
            }

            if (agents.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("autofill_routing_summary_box")
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(10.dp)
                    ) {
                        Text(
                            text = "Điều phối tự động chuyển AI khi gặp biểu mẫu:",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        com.example.data.ai.AutoFillCapability.entries.forEach { capability ->
                            val owner = AutoFillPolicyHelper.selectEntityForCapability(
                                agents = agents,
                                primaryAgent = assignedAgent,
                                capability = capability
                            )
                            val ownerText = when {
                                capability == com.example.data.ai.AutoFillCapability.CAPTCHA && owner != null ->
                                    "Nghe Hear this code → AutoFill • Khác: ML Kit OCR (0 token) → ${owner.agentName}"
                                capability == com.example.data.ai.AutoFillCapability.CAPTCHA ->
                                    "Nghe Hear this code → AutoFill • Dự phòng: ML Kit OCR (0 token)"
                                owner != null -> "${owner.agentName} (${owner.provider})"
                                else -> "Tắt (nhập thủ công)"
                            }
                            Text(
                                text = "• ${capability.label}: $ownerText",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (owner != null || capability == com.example.data.ai.AutoFillCapability.CAPTCHA) MaterialTheme.colorScheme.onSurface else AmberCaution,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            if (targetAgent != null) {
                val targetEndpoint = GroqAgentConfig.resolveEffectiveEndpoint(targetAgent.provider, targetAgent.endpointUrl)
                val targetKey = GroqAgentConfig.resolveAgentApiKey(targetAgent.provider, targetEndpoint, targetAgent.apiKey)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (targetKey.isNotBlank()) {
                            "API Key: ••••${targetKey.takeLast(4)} (Sẵn sàng)"
                        } else {
                            "Cảnh báo: Agent này chưa có API Key hợp lệ"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = if (targetKey.isNotBlank()) EmeraldShield else AmberCaution,
                        modifier = Modifier.weight(1f)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (!isEditingPrimary) {
                            TextButton(
                                onClick = { onAssignAgent(targetAgent.agentId) },
                                modifier = Modifier.testTag("set_primary_autofill_button")
                            ) {
                                Text("Đặt làm chính", maxLines = 1)
                            }
                        }
                        if (targetKey.isNotBlank()) {
                            TextButton(onClick = { onPingAgent(targetAgent) }) {
                                Text("Ping Agent", maxLines = 1)
                            }
                        }
                    }
                }
            }

             if (agents.isNotEmpty()) {
                Text(
                    text = "Chọn AI Agent để cấu hình phân quyền riêng:",
                    style = MaterialTheme.typography.labelMedium
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    agents.forEach { agent ->
                        val selected = targetAgent?.agentId == agent.agentId
                        val isPrimary = assignedAgent?.agentId == agent.agentId
                        val ep = GroqAgentConfig.resolveEffectiveEndpoint(agent.provider, agent.endpointUrl)
                        val key = GroqAgentConfig.resolveAgentApiKey(agent.provider, ep, agent.apiKey)
                        val roleCount = AutoFillPolicyHelper.enabledCapabilityCount(agent)
                        val chipTitle = buildString {
                            append(agent.agentName)
                            if (isPrimary) append(" ★")
                            append(" ($roleCount/5)")
                            if (key.isBlank()) append(" [Thiếu key]")
                        }
                        FilterChip(
                            selected = selected,
                            onClick = { selectedEditAgentId = agent.agentId },
                            label = { Text(chipTitle, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            modifier = Modifier.testTag("autofill_assign_chip_${agent.agentId}")
                        )
                    }
                }
            }

            if (targetAgent != null) {
                Text(
                    text = "Chia tự chọn nhiệm vụ cho ${targetAgent.agentName}:",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        FilterChip(
                            selected = canPersona && canOtp && canCaptcha && can282 && canTapDrag,
                            onClick = {
                                canPersona = true
                                canOtp = true
                                canCaptcha = true
                                can282 = true
                                canTapDrag = true
                            },
                            label = { Text("Toàn năng (5/5)") }
                        )
                    }
                    item {
                        FilterChip(
                            selected = canPersona && !canOtp && !canCaptcha && !can282,
                            onClick = {
                                canPersona = true
                                canOtp = false
                                canCaptcha = false
                                can282 = false
                                canTapDrag = false
                            },
                            label = { Text("Chỉ Đăng ký & Form") }
                        )
                    }
                    item {
                        FilterChip(
                            selected = !canPersona && canOtp && !canCaptcha && !can282,
                            onClick = {
                                canPersona = false
                                canOtp = true
                                canCaptcha = false
                                can282 = false
                                canTapDrag = false
                            },
                            label = { Text("Chỉ OTP & Mail") }
                        )
                    }
                    item {
                        FilterChip(
                            selected = !canPersona && !canOtp && canCaptcha && can282,
                            onClick = {
                                canPersona = false
                                canOtp = false
                                canCaptcha = true
                                can282 = true
                                canTapDrag = true
                            },
                            label = { Text("Chỉ CAPTCHA & 282") }
                        )
                    }
                }

                AutoFillPermissionToggleRow(
                    title = "Điền Persona, Họ tên, Giới tính & Ngày sinh",
                    subtitle = "Tự điền biểu mẫu đăng ký Facebook / tài khoản cô lập",
                    checked = canPersona,
                    onCheckedChange = { canPersona = it },
                    testTag = "perm_toggle_persona"
                )
                AutoFillPermissionToggleRow(
                    title = "Tự lấy & điền mã OTP VookMail",
                    subtitle = "Quét hộp thư VookMail và điền mã xác nhận vào DOM",
                    checked = canOtp,
                    onCheckedChange = { canOtp = it },
                    testTag = "perm_toggle_otp"
                )
                AutoFillPermissionToggleRow(
                    title = "Giải CAPTCHA kéo thả / lưới ảnh (Vision AI)",
                    subtitle = "CAPTCHA chữ/số ưu tiên tự bấm 'Hear this code' để nghe & AutoFill (dự phòng ML Kit); nút này bật/tắt Vision cho slider/lưới",
                    checked = canCaptcha,
                    onCheckedChange = { canCaptcha = it },
                    testTag = "perm_toggle_captcha"
                )
                AutoFillPermissionToggleRow(
                    title = "Xử lý Checkpoint 282 (Selfie & Continue)",
                    subtitle = "Tự nhấn Continue / tải ảnh xác minh 282 và chuyển bước",
                    checked = can282,
                    onCheckedChange = { can282 = it },
                    testTag = "perm_toggle_checkpoint282"
                )
                AutoFillPermissionToggleRow(
                    title = "Tự bấm nút (I agree, Next, Continue) & Kéo thả",
                    subtitle = "Điều khiển chạm tọa độ Vision khi DOM không click được",
                    checked = canTapDrag,
                    onCheckedChange = { canTapDrag = it },
                    testTag = "perm_toggle_tap_drag"
                )
                AutoFillPermissionToggleRow(
                    title = "Tự động Submit sau khi điền xong",
                    subtitle = "Tắt nếu chỉ muốn AI điền sẵn dữ liệu để bạn tự bấm gửi",
                    checked = autoSubmit,
                    onCheckedChange = { autoSubmit = it },
                    testTag = "perm_toggle_autosubmit"
                )

                Text(
                    text = "Tốc độ vòng lặp Auto-Fill:",
                    style = MaterialTheme.typography.labelMedium
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(AutoFillSpeedPreset.entries, key = { it.name }) { preset ->
                        FilterChip(
                            selected = AutoFillSpeedPreset.nearest(stepDelayMs) == preset,
                            onClick = { stepDelayMs = preset.delayMs },
                            label = { Text(preset.label) },
                            modifier = Modifier.testTag("autofill_speed_${preset.name}")
                        )
                    }
                }

                Text(
                    text = "Giới hạn gọi Vision AI mỗi trang:",
                    style = MaterialTheme.typography.labelMedium
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf(3, 6, 10), key = { it }) { retries ->
                        FilterChip(
                            selected = maxVisionRetries == retries,
                            onClick = { maxVisionRetries = retries },
                            label = { Text("$retries lần") },
                            modifier = Modifier.testTag("autofill_retries_$retries")
                        )
                    }
                }

                OutlinedTextField(
                    value = birthdayInput,
                    onValueChange = { birthdayInput = it },
                    label = { Text("Ngày sinh mặc định (mm/dd/yyyy, để trống = AI tự sinh)") },
                    placeholder = { Text("VD: 08/15/1998") },
                    singleLine = true,
                    isError = !isBirthdayValid,
                    supportingText = if (!isBirthdayValid) {
                        { Text("Nhập đúng định dạng mm/dd/yyyy (1940–2010), VD: 08/15/1998") }
                    } else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("autofill_birthday_input")
                )

                OutlinedTextField(
                    value = customPrompt,
                    onValueChange = { customPrompt = it },
                    label = { Text("Chỉ thị bổ sung cho ${targetAgent.agentName}") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("autofill_system_prompt_input")
                )

                Button(
                    onClick = {
                        onSavePolicy(
                            targetAgent.agentId,
                            canPersona,
                            canOtp,
                            canCaptcha,
                            can282,
                            canTapDrag,
                            autoSubmit,
                            stepDelayMs,
                            birthdayInput,
                            maxVisionRetries,
                            customPrompt
                        )
                    },
                    enabled = isBirthdayValid,
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldShield),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("save_autofill_policy_button")
                ) {
                    Text("Lưu Phân quyền cho ${targetAgent.agentName}")
                }
            }
        }
    }
}

@Composable
private fun AutoFillPermissionToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun AiAgentCard(
    agent: AiAgentEntity,
    isAutoFillAssigned: Boolean,
    onAssignAutoFill: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val isGeminiFree = GroqAgentConfig.isGeminiFreeProviderOrEndpoint(agent.provider.ifBlank { agent.agentName }, agent.endpointUrl)
    val isGroq = GroqAgentConfig.isGroqProviderOrEndpoint(agent.provider, agent.endpointUrl)
    val isNvidia = GroqAgentConfig.isNvidiaProviderOrEndpoint(agent.provider, agent.endpointUrl)
    val resolvedKey = GroqAgentConfig.resolveAgentApiKey(agent.provider, agent.endpointUrl, agent.apiKey)
    val apiKeyDisplay = when {
        isGeminiFree -> "Firebase App Check (Miễn phí • 0$)"
        agent.apiKey.isNotBlank() -> "••••••••${agent.apiKey.takeLast(4)}"
        isGroq && resolvedKey.isNotBlank() -> "Secrets Panel (GROQ_API_KEY đã cấu hình)"
        isNvidia && resolvedKey.isNotBlank() -> "Secrets Panel (NVIDIA_API_KEY đã cấu hình)"
        isGroq -> "Chờ GROQ_API_KEY trong Secrets Panel hoặc nhập tay"
        isNvidia -> "Chờ NVIDIA_API_KEY (nvapi-...) trong Secrets Panel hoặc nhập tay"
        else -> "Chưa cấu hình API Key"
    }
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(
            width = if (isAutoFillAssigned) 1.5.dp else 1.dp,
            color = if (isAutoFillAssigned) EmeraldShield.copy(alpha = 0.7f) else MaterialTheme.colorScheme.outlineVariant
        ),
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
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Text(
                        text = agent.agentName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    StatusPill(
                        label = agent.provider,
                        accentColor = ElectricViolet
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusPill(
                        label = if (agent.isActive) "Hoạt động" else "Tắt",
                        accentColor = if (agent.isActive) EmeraldShield else MaterialTheme.colorScheme.error
                    )
                    IconButton(onClick = onEdit) {
                        Icon(Icons.Default.Edit, contentDescription = "Sửa", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = "Xóa", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                    }
                }
            }

            if (agent.roleDescription.isNotBlank()) {
                Text(
                    text = agent.roleDescription,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isAutoFillAssigned) {
                        StatusPill(
                            label = "Auto-Fill chính",
                            accentColor = EmeraldShield
                        )
                    } else {
                        OutlinedButton(
                            onClick = onAssignAutoFill,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text("Gán làm Auto-Fill", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                Text(
                    text = "${AutoFillSpeedPreset.nearest(agent.autoStepDelayMs).label} • Vision x${agent.maxVisionRetries}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(10.dp)
                ) {
                    Text(
                        text = "Model: ${agent.modelName}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Endpoint: ${GroqAgentConfig.resolveEffectiveEndpoint(agent.provider, agent.endpointUrl).ifBlank { GroqAgentConfig.GROQ_CHAT_COMPLETIONS_ENDPOINT }}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "API Key: $apiKeyDisplay",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = when {
                            isGeminiFree || resolvedKey.isNotBlank() -> EmeraldShield
                            isGroq || isNvidia -> AmberCaution
                            else -> MaterialTheme.colorScheme.error
                        }
                    )
                }
            }
        }
    }
}



@Composable
private fun SecurityArchitectChatPanel(
    messages: List<ChatMessage>,
    chatError: String?,
    isSending: Boolean,
    groqDiagnostic: GroqPingDiagnosticResult,
    onPingGroqEnv: () -> Unit,
    onSend: (String) -> Unit,
    onReset: () -> Unit
) {
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "AI Panel • Trợ lý & Kiểm tra API",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Trò chuyện trực tiếp với các mô hình AI đã gán API Key",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                OutlinedButton(onClick = onReset) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Làm mới")
                }
            }
        }

        GroqApiDiagnosticCard(
            diagnostic = groqDiagnostic,
            onPingEnvKey = onPingGroqEnv,
            compact = true
        )

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (messages.isEmpty()) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Icon(
                            Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = ElectricViolet,
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = "Bắt đầu trò chuyện với AI Agent",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Hỏi bất kỳ câu hỏi nào về thiết lập không gian, chiến lược tài khoản hoặc kiểm tra phản hồi từ API.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2
                        )
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(messages, key = { it.id }) { msg ->
                        ChatBubble(message = msg)
                    }
                }
            }
        }

        if (!chatError.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = chatError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text("Nhắn tin với AI Agent...") },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("ai_chat_input")
            )
            Button(
                onClick = {
                    if (input.isNotBlank() && !isSending) {
                        onSend(input)
                        input = ""
                    }
                },
                enabled = input.isNotBlank() && !isSending,
                colors = ButtonDefaults.buttonColors(containerColor = ElectricViolet),
                modifier = Modifier
                    .height(56.dp)
                    .testTag("ai_chat_send_button")
            ) {
                if (isSending) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                } else {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Gửi")
                }
            }
        }
    }
}

@Composable
private fun ChatBubble(message: ChatMessage) {
    val isUser = message.isUser
    val bubbleColor = if (isUser) ElectricViolet.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surfaceContainer
    val alignment = if (isUser) Alignment.End else Alignment.Start

    Column(
        horizontalAlignment = alignment,
        modifier = Modifier.fillMaxWidth()
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomStart = if (isUser) 16.dp else 4.dp,
                bottomEnd = if (isUser) 4.dp else 16.dp
            ),
            color = bubbleColor,
            border = BorderStroke(1.dp, if (isUser) ElectricViolet.copy(alpha = 0.4f) else MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.widthIn(max = 320.dp)
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(12.dp)
            ) {
                Text(
                    text = if (isUser) "Bạn" else "AI Agent",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isUser) ElectricViolet else MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }
    }
}
