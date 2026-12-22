package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.ai.AiModelCatalogClient
import com.example.data.ai.AiModelFetchResult
import com.example.data.ai.AiModelOption
import com.example.data.ai.GroqAgentConfig
import com.example.data.local.AiAgentEntity
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElectricViolet
import com.example.ui.theme.EmeraldShield
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiAgentEditorDialog(
    existing: AiAgentEntity?,
    onDismiss: () -> Unit,
    onSave: (String?, String, String, String, String, String, String, String, Boolean) -> Unit,
    onFetchModels: suspend (modelsEndpointUrl: String, apiKey: String, provider: String) -> AiModelFetchResult = { url, key, prov ->
        AiModelCatalogClient.fetchModelsFromEndpoint(url, key, prov)
    }
) {
    val scope = rememberCoroutineScope()

    var name by remember { mutableStateOf(existing?.agentName ?: "Groq Llama 4 Agent") }
    var role by remember { mutableStateOf(existing?.roleDescription.orEmpty()) }
    var provider by remember { mutableStateOf(existing?.provider ?: "Groq") }
    var apiKey by remember { mutableStateOf(existing?.apiKey.orEmpty()) }
    var endpointUrl by remember {
        mutableStateOf(existing?.endpointUrl ?: GroqAgentConfig.GROQ_CHAT_COMPLETIONS_ENDPOINT)
    }
    var modelsEndpointUrl by remember {
        mutableStateOf(
            AiModelCatalogClient.deriveModelsEndpointUrl(
                existing?.endpointUrl ?: GroqAgentConfig.GROQ_CHAT_COMPLETIONS_ENDPOINT,
                existing?.provider ?: "Groq"
            )
        )
    }
    var hasCustomModelsEndpoint by remember { mutableStateOf(false) }
    var modelName by remember {
        mutableStateOf(existing?.modelName ?: GroqAgentConfig.GROQ_DEFAULT_VISION_MODEL)
    }
    var systemPrompt by remember { mutableStateOf(existing?.systemPrompt.orEmpty()) }
    var isActive by remember { mutableStateOf(existing?.isActive ?: true) }

    var availableModels by remember(existing?.agentId) {
        mutableStateOf(
            AiModelCatalogClient.getCuratedModelsForProvider(
                existing?.provider ?: "Groq",
                existing?.endpointUrl ?: GroqAgentConfig.GROQ_CHAT_COMPLETIONS_ENDPOINT
            )
        )
    }
    var onlyFreeModels by remember { mutableStateOf(true) }
    var onlyVisionModels by remember { mutableStateOf(false) }
    var modelSearchQuery by remember { mutableStateOf("") }
    var showAllModels by remember { mutableStateOf(false) }
    var isFetchingModels by remember { mutableStateOf(false) }
    var fetchStatusMessage by remember { mutableStateOf<String?>(null) }
    var fetchStatusIsError by remember { mutableStateOf(false) }

    val providers = remember { AiModelCatalogClient.PROVIDER_PRESETS.map { it.providerName } }
    val isGeminiFree = GroqAgentConfig.isGeminiFreeProviderOrEndpoint(provider, endpointUrl)
    val isNvidia = GroqAgentConfig.isNvidiaProviderOrEndpoint(provider, endpointUrl)
    val enteredLiteralEnvNameInKey = !isGeminiFree && (
        apiKey.trim().equals("GROQ_API_KEY", ignoreCase = true) ||
            apiKey.trim().equals("NVIDIA_API_KEY", ignoreCase = true)
        )
    var hasUserEditedName by remember(existing?.agentId) { mutableStateOf(existing != null) }

    val filteredModels = remember(availableModels, onlyFreeModels, onlyVisionModels, modelSearchQuery) {
        val q = modelSearchQuery.trim()
        availableModels.filter { option ->
            val freeMatch = !onlyFreeModels || option.isFree
            val visionMatch = !onlyVisionModels || option.supportsVision
            val queryMatch = q.isEmpty() ||
                option.id.contains(q, ignoreCase = true) ||
                option.displayName.contains(q, ignoreCase = true) ||
                option.note.contains(q, ignoreCase = true)
            freeMatch && visionMatch && queryMatch
        }
    }
    val visibleModels = remember(filteredModels, showAllModels) {
        if (showAllModels) filteredModels else filteredModels.take(12)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Thêm AI Agent mới" else "Cấu hình AI Agent") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        hasUserEditedName = it.isNotBlank()
                    },
                    label = { Text("Tên Agent (VD: NVIDIA NIM Agent, Groq Auto-Fill Agent)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = role,
                    onValueChange = { role = it },
                    label = { Text("Mô tả chức năng / Nhiệm vụ") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Nhà cung cấp / Model Provider:", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(providers, key = { it }) { prov ->
                        FilterChip(
                            selected = provider == prov,
                            onClick = {
                                provider = prov
                                val preset = AiModelCatalogClient.findPreset(prov)
                                if (preset != null && preset.providerName != "Custom REST API") {
                                    if (preset.chatCompletionsEndpoint.isNotBlank()) {
                                        endpointUrl = preset.chatCompletionsEndpoint
                                    }
                                    if (preset.defaultModelId.isNotBlank()) {
                                        modelName = preset.defaultModelId
                                    }
                                    modelsEndpointUrl = preset.modelsEndpoint
                                    hasCustomModelsEndpoint = false
                                    availableModels = preset.freePresets
                                    fetchStatusMessage = "Đã nạp ${preset.freePresets.size} model đề xuất cho $prov. Nhấn \"Tải DS Model\" để đồng bộ live từ API."
                                    fetchStatusIsError = false
                                    if (!hasUserEditedName || name.isBlank()) {
                                        name = "$prov Agent"
                                    }
                                } else {
                                    availableModels = emptyList()
                                    modelsEndpointUrl = AiModelCatalogClient.deriveModelsEndpointUrl(endpointUrl, prov)
                                    fetchStatusMessage = null
                                }
                            },
                            label = { Text(prov) },
                            modifier = Modifier.testTag("provider_chip_${prov.lowercase().replace(Regex("[^a-z0-9]+"), "_")}")
                        )
                    }
                }

                // Endpoint /models discovery & free model catalog selector
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("models_catalog_section")
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Endpoint lấy Model AI (/models)",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = ElectricCyan
                            )
                            StatusPill(
                                label = "${filteredModels.size} MODEL",
                                accentColor = if (filteredModels.any { it.isFree }) EmeraldShield else ElectricViolet
                            )
                        }

                        OutlinedTextField(
                            value = modelsEndpointUrl,
                            onValueChange = {
                                modelsEndpointUrl = it
                                hasCustomModelsEndpoint = true
                            },
                            label = { Text("Models API Endpoint URL") },
                            placeholder = { Text("https://openrouter.ai/api/v1/models") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("models_endpoint_url_input")
                        )

                        Button(
                            onClick = {
                                if (!isFetchingModels) {
                                    isFetchingModels = true
                                    fetchStatusMessage = "Đang tải danh sách model từ $modelsEndpointUrl..."
                                    fetchStatusIsError = false
                                    scope.launch {
                                        val res = onFetchModels(modelsEndpointUrl, apiKey, provider)
                                        if (res.modelsEndpointUrl.isNotBlank()) {
                                            modelsEndpointUrl = res.modelsEndpointUrl
                                        }
                                        availableModels = res.models
                                        fetchStatusMessage = res.statusMessage
                                        fetchStatusIsError = res.isError
                                        isFetchingModels = false
                                    }
                                }
                            },
                            enabled = !isFetchingModels,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("fetch_models_endpoint_button")
                        ) {
                            if (isFetchingModels) {
                                CircularProgressIndicator(
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Đang tải từ /models...")
                            } else {
                                Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Tải DS Model Free từ API")
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            FilterChip(
                                selected = onlyFreeModels,
                                onClick = { onlyFreeModels = !onlyFreeModels },
                                label = { Text("Chỉ model Free") },
                                modifier = Modifier.testTag("filter_free_models_chip")
                            )
                            FilterChip(
                                selected = onlyVisionModels,
                                onClick = { onlyVisionModels = !onlyVisionModels },
                                label = { Text("Chỉ Vision (CAPTCHA)") },
                                modifier = Modifier.testTag("filter_vision_models_chip")
                            )
                        }

                        if (availableModels.size > 4 || modelSearchQuery.isNotBlank()) {
                            OutlinedTextField(
                                value = modelSearchQuery,
                                onValueChange = { modelSearchQuery = it },
                                label = { Text("Tìm kiếm mã model...") },
                                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("search_models_input")
                            )
                        }

                        fetchStatusMessage?.let { status ->
                            Text(
                                text = status,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (fetchStatusIsError) AmberCaution else EmeraldShield,
                                modifier = Modifier.testTag("models_fetch_status_text")
                            )
                        }

                        if (visibleModels.isEmpty()) {
                            Text(
                                text = if (onlyFreeModels && availableModels.any { !it.isFree }) {
                                    "Không có model Free khớp bộ lọc hiện tại. Bỏ chọn 'Chỉ model Free' để xem tất cả (${availableModels.size})."
                                } else {
                                    "Chưa có model nào — hãy dán Endpoint /models và nhấn 'Tải DS Model Free từ API'."
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("models_empty_hint_text")
                            )
                        } else {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("models_selector_list")
                            ) {
                                visibleModels.forEach { option ->
                                    ModelOptionRow(
                                        option = option,
                                        selected = modelName == option.id,
                                        onSelect = {
                                            modelName = option.id
                                            if (endpointUrl.isBlank()) {
                                                endpointUrl = AiModelCatalogClient
                                                    .findPreset(provider)
                                                    ?.chatCompletionsEndpoint
                                                    .orEmpty()
                                            }
                                        }
                                    )
                                }
                            }
                            if (filteredModels.size > 12) {
                                OutlinedButton(
                                    onClick = { showAllModels = !showAllModels },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                ) {
                                    Text(
                                        if (showAllModels) {
                                            "Thu gọn còn 12 model"
                                        } else {
                                            "Xem tất cả ${filteredModels.size} model"
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = modelName,
                    onValueChange = { modelName = it },
                    label = { Text("Tên Model (VD: gemini-4-hydrogen, meta-llama/llama-4-scout-17b-16e-instruct)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("agent_model_name_input")
                )
                if (isGeminiFree) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = EmeraldShield.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, EmeraldShield.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Gemini Free chạy trực tiếp qua Firebase AI Logic & App Check — miễn phí hoàn toàn, không cần nhập API Key hay Endpoint thủ công.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                } else {
                    OutlinedTextField(
                        value = endpointUrl,
                        onValueChange = {
                            endpointUrl = it
                            if (!hasCustomModelsEndpoint) {
                                modelsEndpointUrl = AiModelCatalogClient.deriveModelsEndpointUrl(it, provider)
                            }
                        },
                        label = { Text("Endpoint Chat Completions URL") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("agent_endpoint_url_input")
                    )
                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = { apiKey = it },
                        label = {
                            Text(
                                when {
                                    isNvidia -> "NVIDIA API Key (Dán chuỗi nvapi-... vào đây)"
                                    GroqAgentConfig.isGroqProviderOrEndpoint(provider, endpointUrl) ->
                                        "API Key (Dán chuỗi gsk_... vào đây)"
                                    else -> "API Key / Secret Token"
                                }
                            )
                        },
                        placeholder = {
                            Text(
                                when {
                                    isNvidia -> "VD: nvapi-xxxxxxxxxxxxxxxxxxxx"
                                    GroqAgentConfig.isGroqProviderOrEndpoint(provider, endpointUrl) ->
                                        "VD: gsk_xxxxxxxxxxxxxxxxxxxx"
                                    else -> "Dán API Key / Token của nhà cung cấp"
                                }
                            )
                        },
                        isError = enteredLiteralEnvNameInKey,
                        supportingText = if (enteredLiteralEnvNameInKey) {
                            {
                                Text(
                                    if (apiKey.trim().equals("NVIDIA_API_KEY", ignoreCase = true)) {
                                        "Đây là tên biến, hãy dán token thực (nvapi-...)"
                                    } else {
                                        "Đây là tên biến, hãy dán token thực (gsk_...)"
                                    }
                                )
                            }
                        } else null,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                OutlinedTextField(
                    value = systemPrompt,
                    onValueChange = { systemPrompt = it },
                    label = { Text("System Prompt hướng dẫn Agent") },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Kích hoạt Agent", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = isActive, onCheckedChange = { isActive = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        existing?.agentId,
                        name,
                        role,
                        provider,
                        apiKey,
                        endpointUrl,
                        modelName,
                        systemPrompt,
                        isActive
                    )
                },
                modifier = Modifier.testTag("save_ai_agent_confirm_button")
            ) {
                Text("Lưu Agent")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Hủy") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelOptionRow(
    option: AiModelOption,
    selected: Boolean,
    onSelect: () -> Unit
) {
    val borderColor = if (selected) EmeraldShield else MaterialTheme.colorScheme.outlineVariant
    val bgColor = if (selected) {
        EmeraldShield.copy(alpha = 0.12f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLowest
    }
    val safeTag = remember(option.id) {
        "model_option_${option.id.lowercase().replace(Regex("[^a-z0-9._-]+"), "_")}"
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = bgColor,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onSelect)
            .testTag(safeTag)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = option.id,
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                    color = if (selected) EmeraldShield else MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (option.isFree) {
                        StatusPill(label = "FREE", accentColor = EmeraldShield)
                    }
                    if (option.supportsVision) {
                        StatusPill(label = "VISION", accentColor = ElectricCyan)
                    }
                    if (option.note.isNotBlank()) {
                        Text(
                            text = option.note,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            if (selected) {
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = "Đã chọn",
                    tint = EmeraldShield,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
