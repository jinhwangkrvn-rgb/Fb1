package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.VpnService
import android.util.Log
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.accounts.BatchWallCheckState
import com.example.data.accounts.FacebookAccountCodec
import com.example.data.accounts.FacebookWallChecker
import com.example.data.accounts.WallCheckItemResult
import com.example.data.accounts.WallCheckVerdict
import com.example.data.ai.AgentAppClonePlan
import com.example.data.ai.AgentDirectivePlan
import com.example.data.ai.AgentSpacePlan
import com.example.data.ai.AutoFillPolicyHelper
import com.example.data.ai.FirebaseGeminiFormAgent
import com.example.data.ai.GeminiSecurityRepository
import com.example.data.ai.GroqAgentConfig
import com.example.data.ai.GroqDiagnosticClient
import com.example.data.ai.GroqDiagnosticStatus
import com.example.data.ai.GroqPingDiagnosticResult
import com.example.data.ai.SmartProfilePlan
import com.example.data.local.AiAgentEntity
import com.example.data.local.ClonedAppEntity
import com.example.data.local.ClonedAppWithProfiles
import com.example.data.local.ContainerProfileEntity
import com.example.data.local.DEFAULT_SECOND_SPACE_ID
import com.example.data.local.FacebookAccountEntity
import com.example.data.local.PrismVaultDatabase
import com.example.data.local.SpaceTaskEntity
import com.example.data.local.VaultSecurityPrefs
import com.example.data.local.VirtualSpaceEntity
import com.example.data.local.VpnServerEntity
import com.example.data.partition.ContainerPartitionManager
import com.example.data.partition.InstalledAppScanner
import com.example.data.remote.ParsedOpenVpnConfig
import com.example.data.remote.VpnGateApiClient
import com.example.isolation.IsolatedProcessBridge
import com.example.isolation.MlKitOcrDebugBus
import com.example.isolation.MlKitOcrDebugEvent
import com.example.isolation.ShieldInjectionEngine
import com.example.model.HardwareTelemetry
import com.example.model.InstalledAppInfo
import com.example.model.IsolatedProcessReceipt
import com.example.model.SocialBlueprint
import com.example.model.SocialBlueprintCatalog
import com.example.model.UserAgentPreset
import com.example.vpn.PrismVpnService
import com.example.vpn.VpnConnectionPhase
import com.example.vpn.VpnTunnelState
import com.example.workprofile.CloneStorageLayout
import com.example.workprofile.WorkProfileManager
import com.example.workprofile.WorkProfileStatus
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.security.MessageDigest
import java.util.UUID

data class AiAccountAutoFillResult(
    val displayName: String,
    val uid: String,
    val password: String,
    val email: String,
    val twoFactorSecret: String,
    val configSpec: String
)

data class BatchSpaceLaunchTarget(
    val space: VirtualSpaceEntity,
    val app: ClonedAppEntity,
    val profile: ContainerProfileEntity
)

private const val TAG = "VaultViewModel"

sealed interface AiAuditUiState {
    data object Idle : AiAuditUiState
    data object Loading : AiAuditUiState
    data class Streaming(val thoughts: String, val answer: String) : AiAuditUiState
    data class Success(val thoughts: String, val answer: String, val targetLabel: String) : AiAuditUiState
    data class Error(val message: String) : AiAuditUiState
}

sealed interface VpnSyncState {
    data object Idle : VpnSyncState
    data object Syncing : VpnSyncState
    data class Ready(val serverCount: Int, val syncedAtMs: Long) : VpnSyncState
    data class Error(val message: String) : VpnSyncState
}

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val isUser: Boolean,
    val text: String,
    val isStreaming: Boolean = false
)

sealed interface SmartPlanUiState {
    data object Idle : SmartPlanUiState
    data object Generating : SmartPlanUiState
    data class Ready(val plan: SmartProfilePlan) : SmartPlanUiState
    data class Error(val message: String) : SmartPlanUiState
}

sealed interface QuickNodeInsightState {
    data object Idle : QuickNodeInsightState
    data class Loading(val ip: String) : QuickNodeInsightState
    data class Ready(val ip: String, val summary: String) : QuickNodeInsightState
    data class Error(val ip: String, val message: String) : QuickNodeInsightState
}

sealed interface AiAgentUiState {
    data object Idle : AiAgentUiState
    data class Planning(val directive: String) : AiAgentUiState
    data class Executing(
        val summary: String,
        val completedSpaces: Int,
        val totalSpaces: Int,
        val currentStep: String,
        val logs: List<String>
    ) : AiAgentUiState
    data class Completed(
        val summary: String,
        val spacesCreated: Int,
        val appsCreated: Int,
        val tasksCreated: Int,
        val firstCreatedSpaceId: String?,
        val logs: List<String>
    ) : AiAgentUiState
    data class Error(val message: String) : AiAgentUiState
}

data class UnifiedFacebookAccount(
    val accountId: String,
    val space: VirtualSpaceEntity?,
    val app: ClonedAppEntity,
    val profile: ContainerProfileEntity,
    val uid: String,
    val password: String,
    val email: String,
    val twoFactorSecret: String,
    val cookieString: String,
    val configSpec: String,
    val status: String,
    val updatedAt: Long
) {
    val displayName: String get() = profile.profileName

    fun toExportLine(): String = FacebookAccountCodec.formatExportLine(
        uid = uid,
        password = password,
        email = email,
        twoFactorSecret = twoFactorSecret,
        cookieString = cookieString,
        configSpec = configSpec
    )
}

class VaultViewModel(application: Application) : AndroidViewModel(application) {

    private val db = PrismVaultDatabase.getInstance(application)
    private val spaceDao = db.virtualSpaceDao()
    private val appDao = db.clonedAppDao()
    private val profileDao = db.containerProfileDao()
    private val vpnServerDao = db.vpnServerDao()
    private val spaceTaskDao = db.spaceTaskDao()
    private val facebookAccountDao = db.facebookAccountDao()
    private val aiAgentDao = db.aiAgentDao()
    private val securityPrefs = VaultSecurityPrefs(application)

    val partitionManager = ContainerPartitionManager(application)
    val workProfileManager = WorkProfileManager(application)
    private val appScanner = InstalledAppScanner(application)
    private val isolatedBridge = IsolatedProcessBridge(application)
    private val vpnGateApi = VpnGateApiClient()
    private val geminiRepo = GeminiSecurityRepository()
    private val wallChecker = FacebookWallChecker()

    val spaces: StateFlow<List<VirtualSpaceEntity>> =
        spaceDao.observeAllSpaces()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeSpace: StateFlow<VirtualSpaceEntity?> =
        spaces
            .combine(MutableStateFlow(Unit)) { list, _ ->
                list.firstOrNull { it.isActive } ?: list.firstOrNull()
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val appsWithProfiles: StateFlow<List<ClonedAppWithProfiles>> =
        appDao.observeAppsWithProfiles()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeSpaceApps: StateFlow<List<ClonedAppWithProfiles>> =
        combine(appsWithProfiles, activeSpace) { allApps, space ->
            val targetSpaceId = space?.spaceId ?: DEFAULT_SECOND_SPACE_ID
            allApps.filter { it.app.spaceId == targetSpaceId }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val vpnServers: StateFlow<List<VpnServerEntity>> =
        vpnServerDao.observeAllServers()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val activeSpaceTasks: StateFlow<List<SpaceTaskEntity>> =
        activeSpace
            .flatMapLatest { space ->
                if (space == null) flowOf(emptyList())
                else spaceTaskDao.observeTasksForSpace(space.spaceId)
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allTasks: StateFlow<List<SpaceTaskEntity>> =
        spaceTaskDao.observeAllTasks()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _liveProfileCookies = MutableStateFlow<Map<String, String>>(emptyMap())

    val unifiedFacebookAccounts: StateFlow<List<UnifiedFacebookAccount>> =
        combine(
            spaces,
            appsWithProfiles,
            facebookAccountDao.observeAllAccounts(),
            _liveProfileCookies
        ) { spaceList, appItems, storedAccounts, liveCookies ->
            val spaceMap = spaceList.associateBy { it.spaceId }
            val credByProfile = storedAccounts.associateBy { it.profileId }

            appItems
                .filter { item ->
                    FacebookAccountCodec.isFacebookApp(
                        packageName = item.app.packageName,
                        blueprintKey = item.app.blueprintKey,
                        displayName = item.app.displayName
                    )
                }
                .flatMap { item ->
                    val parentSpace = spaceMap[item.app.spaceId]
                    val shieldCount = listOf(
                        parentSpace?.blockThirdPartyCookies ?: true,
                        parentSpace?.blockWebRtcLeak ?: true,
                        parentSpace?.dnsShieldEnabled ?: true,
                        parentSpace?.fingerprintShieldEnabled ?: true
                    ).count { it }
                    val parentGeo = if (parentSpace?.geoLocaleSyncEnabled != false) {
                        com.example.isolation.GeoLocaleSyncEngine.resolveGeoProfile(
                            configuredCountryCode = parentSpace?.geoCountryCode,
                            vpnCountryShort = parentSpace?.boundVpnCountryShort,
                            vpnCountryLong = parentSpace?.boundVpnCountry,
                            containerSalt = parentSpace?.spaceId ?: item.app.appId
                        )
                    } else null
                    val defaultCfg = FacebookAccountCodec.buildDefaultConfigSpec(
                        spaceName = parentSpace?.spaceName,
                        processSlotIndex = parentSpace?.processSlotIndex ?: item.app.isolatedSlotIndex,
                        devicePreset = parentSpace?.preferredDevicePreset ?: "",
                        boundVpnIp = parentSpace?.boundVpnIp,
                        boundVpnCountryShort = parentSpace?.boundVpnCountryShort,
                        shieldEnabledCount = shieldCount,
                        geoSummary = parentGeo?.let { "tz=${it.timezoneId}; lang=${it.primaryLanguage}; geo=${it.latitude},${it.longitude}" }
                    )

                    item.profiles.map { profile ->
                        val creds = credByProfile[profile.profileId]
                        val profileGeo = if (profile.geoLocaleSyncEnabled && (parentSpace?.geoLocaleSyncEnabled != false)) {
                            val effectiveCode = if (profile.geoCountryCode != "AUTO") profile.geoCountryCode else parentSpace?.geoCountryCode
                            com.example.isolation.GeoLocaleSyncEngine.resolveGeoProfile(
                                configuredCountryCode = effectiveCode,
                                vpnCountryShort = profile.boundVpnCountryShort ?: parentSpace?.boundVpnCountryShort,
                                vpnCountryLong = profile.boundVpnCountry ?: parentSpace?.boundVpnCountry,
                                containerSalt = "${item.app.appId}_${profile.profileId}"
                            )
                        } else null
                        val profileCfg = FacebookAccountCodec.buildDefaultConfigSpec(
                            spaceName = parentSpace?.spaceName,
                            processSlotIndex = parentSpace?.processSlotIndex ?: item.app.isolatedSlotIndex,
                            devicePreset = profile.userAgentPreset.ifBlank {
                                parentSpace?.preferredDevicePreset ?: UserAgentPreset.GALAXY_S25_ULTRA.name
                            },
                            boundVpnIp = profile.boundVpnIp ?: parentSpace?.boundVpnIp,
                            boundVpnCountryShort = profile.boundVpnCountryShort ?: parentSpace?.boundVpnCountryShort,
                            shieldEnabledCount = listOf(
                                profile.blockThirdPartyCookies,
                                profile.blockWebRtcLeak,
                                profile.dnsShieldEnabled,
                                profile.fingerprintShieldEnabled
                            ).count { it },
                            geoSummary = profileGeo?.let { "tz=${it.timezoneId}; lang=${it.primaryLanguage}; geo=${it.latitude},${it.longitude}" }
                        )
                        val resolvedCookie = liveCookies[profile.profileId]
                            ?.takeIf { it.isNotBlank() }
                            ?: creds?.cookieString.orEmpty()
                        val resolvedUid = creds?.uid.orEmpty().ifBlank {
                            FacebookAccountCodec.extractCUserFromCookie(resolvedCookie)
                        }
                        UnifiedFacebookAccount(
                            accountId = creds?.accountId ?: "acc_${profile.profileId}",
                            space = parentSpace,
                            app = item.app,
                            profile = profile,
                            uid = resolvedUid,
                            password = creds?.password.orEmpty(),
                            email = creds?.email.orEmpty(),
                            twoFactorSecret = creds?.twoFactorSecret.orEmpty(),
                            cookieString = resolvedCookie,
                            configSpec = creds?.configSpec?.takeIf { it.isNotBlank() }
                                ?: profileCfg.ifBlank { defaultCfg },
                            status = creds?.status ?: if (resolvedCookie.isNotBlank()) "LIVE" else "NEW",
                            updatedAt = creds?.updatedAt ?: profile.lastSwitchedAt
                        )
                    }
                }
                .sortedByDescending { it.updatedAt }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val vpnTunnelState: StateFlow<VpnTunnelState> = PrismVpnService.tunnelState
    val containerVpnTunnels: StateFlow<Map<String, VpnTunnelState>> = PrismVpnService.containerTunnels

    private val _workProfileStatus = MutableStateFlow(WorkProfileStatus())
    val workProfileStatus: StateFlow<WorkProfileStatus> = _workProfileStatus.asStateFlow()

    private val _installedDeviceApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    val installedDeviceApps: StateFlow<List<InstalledAppInfo>> = _installedDeviceApps.asStateFlow()

    private val _isScanningApps = MutableStateFlow(false)
    val isScanningApps: StateFlow<Boolean> = _isScanningApps.asStateFlow()

    private val _cloningPackageName = MutableStateFlow<String?>(null)
    val cloningPackageName: StateFlow<String?> = _cloningPackageName.asStateFlow()

    private val _lastIsolatedReceipt = MutableStateFlow<IsolatedProcessReceipt?>(null)
    val lastIsolatedReceipt: StateFlow<IsolatedProcessReceipt?> = _lastIsolatedReceipt.asStateFlow()

    private val _clonedAppIcons = MutableStateFlow<Map<String, Bitmap>>(emptyMap())
    val clonedAppIcons: StateFlow<Map<String, Bitmap>> = _clonedAppIcons.asStateFlow()

    private val _hardwareTelemetry = MutableStateFlow<HardwareTelemetry?>(null)
    val hardwareTelemetry: StateFlow<HardwareTelemetry?> = _hardwareTelemetry.asStateFlow()

    private val _vpnSyncState = MutableStateFlow<VpnSyncState>(VpnSyncState.Idle)
    val vpnSyncState: StateFlow<VpnSyncState> = _vpnSyncState.asStateFlow()

    private val _aiAuditState = MutableStateFlow<AiAuditUiState>(AiAuditUiState.Idle)
    val aiAuditState: StateFlow<AiAuditUiState> = _aiAuditState.asStateFlow()

    private val _smartPlanState = MutableStateFlow<SmartPlanUiState>(SmartPlanUiState.Idle)
    val smartPlanState: StateFlow<SmartPlanUiState> = _smartPlanState.asStateFlow()

    private val _quickNodeInsight = MutableStateFlow<QuickNodeInsightState>(QuickNodeInsightState.Idle)
    val quickNodeInsight: StateFlow<QuickNodeInsightState> = _quickNodeInsight.asStateFlow()

    private val _aiAgentState = MutableStateFlow<AiAgentUiState>(AiAgentUiState.Idle)
    val aiAgentState: StateFlow<AiAgentUiState> = _aiAgentState.asStateFlow()

    private val _aiCreatingProfileIds = MutableStateFlow<Set<String>>(emptySet())
    val aiCreatingProfileIds: StateFlow<Set<String>> = _aiCreatingProfileIds.asStateFlow()

    private val _chatMessages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val chatMessages: StateFlow<List<ChatMessage>> = _chatMessages.asStateFlow()

    private val _chatError = MutableStateFlow<String?>(null)
    val chatError: StateFlow<String?> = _chatError.asStateFlow()

    private val _isChatSending = MutableStateFlow(false)
    val isChatSending: StateFlow<Boolean> = _isChatSending.asStateFlow()

    private val _groqDiagnosticState = MutableStateFlow(
        GroqAgentConfig.readBuildConfigGroqKey().let { envKey ->
            GroqPingDiagnosticResult(
                status = GroqDiagnosticStatus.IDLE,
                envKeyPresent = envKey.isNotBlank(),
                maskedKeyPreview = GroqDiagnosticClient.maskApiKey(envKey),
                statusMessage = if (envKey.isNotBlank()) {
                    "Đã phát hiện GROQ_API_KEY trong môi trường. Nhấn \"Ping Groq API\" để kiểm tra kết nối mạng và xác thực key."
                } else {
                    "Chưa phát hiện GROQ_API_KEY trong BuildConfig (.env / Secrets Panel). Nhấn Ping để xác nhận trạng thái."
                }
            )
        }
    )
    val groqDiagnosticState: StateFlow<GroqPingDiagnosticResult> = _groqDiagnosticState.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _lastSwitchLatencyMs = MutableStateFlow<Long?>(null)
    val lastSwitchLatencyMs: StateFlow<Long?> = _lastSwitchLatencyMs.asStateFlow()

    private val _bindingTargetProfileId = MutableStateFlow<String?>(null)
    val bindingTargetProfileId: StateFlow<String?> = _bindingTargetProfileId.asStateFlow()

    private val _bindingTargetSpaceId = MutableStateFlow<String?>(null)
    val bindingTargetSpaceId: StateFlow<String?> = _bindingTargetSpaceId.asStateFlow()

    private val _unlockedSpaceIds = MutableStateFlow<Set<String>>(emptySet())
    private val _pinError = MutableStateFlow<String?>(null)
    val pinError: StateFlow<String?> = _pinError.asStateFlow()

    private val _hasMasterPin = MutableStateFlow(securityPrefs.hasMasterPin())
    val hasMasterPin: StateFlow<Boolean> = _hasMasterPin.asStateFlow()

    private val _isMasterLocked = MutableStateFlow(securityPrefs.hasMasterPin())
    val isMasterLocked: StateFlow<Boolean> = _isMasterLocked.asStateFlow()

    private val _masterPinError = MutableStateFlow<String?>(null)
    val masterPinError: StateFlow<String?> = _masterPinError.asStateFlow()

    private val _isStealthDisguiseActive = MutableStateFlow(securityPrefs.isStealthDisguiseEnabled())
    val isStealthDisguiseActive: StateFlow<Boolean> = _isStealthDisguiseActive.asStateFlow()

    val isActiveSpaceLocked: StateFlow<Boolean> =
        combine(activeSpace, _unlockedSpaceIds) { space, unlocked ->
            space != null && !space.pinHash.isNullOrBlank() && !unlocked.contains(space.spaceId)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    private val _batchWallCheckState = MutableStateFlow(BatchWallCheckState())
    val batchWallCheckState: StateFlow<BatchWallCheckState> = _batchWallCheckState.asStateFlow()

    val mlKitOcrDebugEvents: StateFlow<List<MlKitOcrDebugEvent>> = MlKitOcrDebugBus.events
    val isMlKitOcrDebugPaused: StateFlow<Boolean> = MlKitOcrDebugBus.isPaused

    private var auditJob: Job? = null
    private var chatJob: Job? = null
    private var agentJob: Job? = null
    private var batchWallCheckJob: Job? = null

    init {
        MlKitOcrDebugBus.init(application)
        ensureDefaultSecondSpace()
        ensureDefaultGroqAgent()
        refreshHardwareTelemetry()
        scanInstalledDeviceApps()
        syncVpnGateServers()
        observeClonedAppIcons()
        observeLiveFacebookCookies()
    }

    fun toggleMlKitOcrDebugPaused() {
        MlKitOcrDebugBus.setPaused(getApplication(), !MlKitOcrDebugBus.isPaused.value)
    }

    fun clearMlKitOcrDebugEvents() {
        MlKitOcrDebugBus.clear(getApplication())
    }

    private fun ensureDefaultGroqAgent() {
        viewModelScope.launch {
            val existing = aiAgentDao.getAllAgentsOnce()
            val hasGeminiFree = existing.any {
                it.agentId == GroqAgentConfig.GEMINI_FREE_AGENT_ID ||
                    GroqAgentConfig.isGeminiFreeProviderOrEndpoint(
                        it.provider.ifBlank { it.agentName },
                        it.endpointUrl
                    )
            }
            if (!hasGeminiFree) {
                aiAgentDao.upsertAgent(
                    AiAgentEntity(
                        agentId = GroqAgentConfig.GEMINI_FREE_AGENT_ID,
                        agentName = "Gemini 4 Hydrogen (Free)",
                        roleDescription = "Gemini Free (Firebase AI Logic • Không cần API Key) — Tự điền form, Vision & Trợ lý AI",
                        provider = GroqAgentConfig.GEMINI_FREE_PROVIDER_NAME,
                        apiKey = "",
                        endpointUrl = GroqAgentConfig.GEMINI_FREE_ENDPOINT,
                        modelName = GroqAgentConfig.GEMINI_DEFAULT_PRIMARY_MODEL,
                        systemPrompt = "Bạn là AI Agent Gemini Free hỗ trợ phân tích biểu mẫu WebView thông minh, tự động điền tài khoản và hỗ trợ người dùng an toàn.",
                        isActive = true,
                        isAutoFillAssigned = false,
                        createdAt = System.currentTimeMillis()
                    )
                )
            }

            aiAgentDao.deleteAgentById("agent_gmail_reg_dedicated")

            val hasGroq = existing.any {
                GroqAgentConfig.isGroqProviderOrEndpoint(it.provider, it.endpointUrl)
            }
            if (!hasGroq) {
                val configured = GroqAgentConfig.isGroqConfigured()
                aiAgentDao.upsertAgent(
                    AiAgentEntity(
                        agentId = GroqAgentConfig.DEFAULT_AGENT_ID,
                        agentName = "Groq Llama 4 Scout Agent",
                        roleDescription = "AI Agent siêu tốc • Vision CAPTCHA, kéo thả, tự điền & trợ lý chat (GROQ_API_KEY)",
                        provider = GroqAgentConfig.GROQ_PROVIDER_NAME,
                        apiKey = "",
                        endpointUrl = GroqAgentConfig.GROQ_CHAT_COMPLETIONS_ENDPOINT,
                        modelName = GroqAgentConfig.GROQ_DEFAULT_VISION_MODEL,
                        systemPrompt = "Bạn là AI Agent Groq siêu tốc hỗ trợ phân tích UI, giải CAPTCHA, tự động điền và điều phối tài khoản an toàn.",
                        isActive = configured,
                        isAutoFillAssigned = false,
                        createdAt = System.currentTimeMillis()
                    )
                )
            } else {
                val defaultGroq = existing.firstOrNull { it.agentId == GroqAgentConfig.DEFAULT_AGENT_ID }
                if (GroqAgentConfig.isGroqConfigured() && defaultGroq != null && !defaultGroq.isActive && defaultGroq.apiKey.isBlank()) {
                    aiAgentDao.upsertAgent(defaultGroq.copy(isActive = true))
                }
            }

            val hasNvidia = existing.any {
                it.agentId == GroqAgentConfig.NVIDIA_AGENT_ID ||
                    GroqAgentConfig.isNvidiaProviderOrEndpoint(it.provider, it.endpointUrl)
            }
            if (!hasNvidia) {
                val nvidiaConfigured = GroqAgentConfig.isNvidiaConfigured()
                aiAgentDao.upsertAgent(
                    AiAgentEntity(
                        agentId = GroqAgentConfig.NVIDIA_AGENT_ID,
                        agentName = "NVIDIA NIM Vision Agent",
                        roleDescription = "NVIDIA NIM API (nvapi-...) • Llama 3.2 Vision 90B, DeepSeek R1 & Tự điền Form",
                        provider = GroqAgentConfig.NVIDIA_PROVIDER_NAME,
                        apiKey = "",
                        endpointUrl = GroqAgentConfig.NVIDIA_CHAT_COMPLETIONS_ENDPOINT,
                        modelName = GroqAgentConfig.NVIDIA_DEFAULT_VISION_MODEL,
                        systemPrompt = "Bạn là AI Agent NVIDIA NIM hỗ trợ phân tích màn hình, giải CAPTCHA, tự động điền biểu mẫu và trợ lý kỹ thuật chính xác.",
                        isActive = nvidiaConfigured,
                        isAutoFillAssigned = false,
                        createdAt = System.currentTimeMillis()
                    )
                )
            } else {
                val defaultNvidia = existing.firstOrNull { it.agentId == GroqAgentConfig.NVIDIA_AGENT_ID }
                if (GroqAgentConfig.isNvidiaConfigured() && defaultNvidia != null && !defaultNvidia.isActive && defaultNvidia.apiKey.isBlank()) {
                    aiAgentDao.upsertAgent(defaultNvidia.copy(isActive = true))
                }
            }

            val refreshed = aiAgentDao.getAllAgentsOnce()
            val currentAutoFill = refreshed.firstOrNull { it.isAutoFillAssigned }
            val hasExplicit3pKey = refreshed.any {
                !GroqAgentConfig.isGeminiFreeProviderOrEndpoint(it.provider.ifBlank { it.agentName }, it.endpointUrl) &&
                    AutoFillPolicyHelper.hasValidCredentials(it)
            }
            if (currentAutoFill == null) {
                val target = if (hasExplicit3pKey) {
                    refreshed.firstOrNull {
                        it.isActive &&
                            !GroqAgentConfig.isGeminiFreeProviderOrEndpoint(it.provider.ifBlank { it.agentName }, it.endpointUrl) &&
                            AutoFillPolicyHelper.hasValidCredentials(it)
                    }
                } else {
                    refreshed.firstOrNull { it.agentId == GroqAgentConfig.GEMINI_FREE_AGENT_ID }
                } ?: refreshed.firstOrNull { it.isActive } ?: refreshed.firstOrNull()
                if (target != null) {
                    aiAgentDao.assignAutoFillAgentExclusive(target.agentId)
                }
            } else if (!hasExplicit3pKey &&
                currentAutoFill.agentId == GroqAgentConfig.DEFAULT_AGENT_ID &&
                currentAutoFill.apiKey.isBlank()
            ) {
                val geminiDefault = refreshed.firstOrNull { it.agentId == GroqAgentConfig.GEMINI_FREE_AGENT_ID }
                if (geminiDefault != null) {
                    aiAgentDao.assignAutoFillAgentExclusive(geminiDefault.agentId)
                }
            }
        }
    }

    private fun observeLiveFacebookCookies() {
        viewModelScope.launch {
            appsWithProfiles.collectLatest { items ->
                val fbItems = items.filter {
                    FacebookAccountCodec.isFacebookApp(it.app.packageName, it.app.blueprintKey, it.app.displayName)
                }
                val map = mutableMapOf<String, String>()
                for (item in fbItems) {
                    for (profile in item.profiles) {
                        val raw = partitionManager.readProfileCookiesRaw(item.app.appId, profile.profileId)
                        if (raw.isNotBlank()) {
                            map[profile.profileId] = raw
                        }
                    }
                }
                if (map.isNotEmpty()) {
                    _liveProfileCookies.update { current -> current + map }
                }
            }
        }
    }

    private fun ensureDefaultSecondSpace() {
        viewModelScope.launch {
            val existing = spaceDao.getAllSpacesOnce()
            if (existing.isEmpty()) {
                partitionManager.createSpacePartitionRoot(DEFAULT_SECOND_SPACE_ID)
                val receipt = isolatedBridge.provisionInIsolatedProcess(
                    packageName = getApplication<Application>().packageName,
                    appId = DEFAULT_SECOND_SPACE_ID,
                    profileId = "space_root",
                    signingDigest = ""
                )
                _lastIsolatedReceipt.value = receipt

                val serverPool = vpnServers.value
                val initialServer = pickUnassignedVpnServer(serverPool, emptySet())
                val defaultSecondSpace = VirtualSpaceEntity(
                    spaceId = DEFAULT_SECOND_SPACE_ID,
                    spaceName = "Không gian thứ 2",
                    subtitle = "Cô lập dữ liệu • IP cố định & Shield thông minh",
                    accentHex = 0xFF00E5FF,
                    processSlotIndex = 0,
                    isolatedProcessPid = receipt.isolatedPid,
                    isOsIsolatedVerified = receipt.isOsIsolated,
                    isolatedToken = receipt.isolatedToken,
                    autoConnectVpn = true,
                    boundVpnIp = initialServer?.ip,
                    boundVpnCountry = initialServer?.countryLong,
                    boundVpnCountryShort = initialServer?.countryShort,
                    boundVpnHost = initialServer?.hostName,
                    boundVpnPort = initialServer?.ovpnPort,
                    boundVpnProto = initialServer?.ovpnProto,
                    preferredDevicePreset = UserAgentPreset.pickForSpaceSlot(0).name,
                    isActive = true,
                    spaceBytes = partitionManager.calculateSpaceBytes(DEFAULT_SECOND_SPACE_ID)
                )
                spaceDao.insertSpace(defaultSecondSpace)
            } else if (vpnServers.value.isNotEmpty()) {
                assignUniqueFixedIpsToAllSpaces(vpnServers.value)
            }
        }
    }

    private fun observeClonedAppIcons() {
        viewModelScope.launch {
            appsWithProfiles.collectLatest { list ->
                val current = _clonedAppIcons.value.toMutableMap()
                var changed = false
                for (item in list) {
                    val app = item.app
                    if (!current.containsKey(app.appId)) {
                        val bmp = appScanner.loadIconBitmap(app.iconPath, app.packageName)
                        if (bmp != null) {
                            current[app.appId] = bmp
                            changed = true
                        }
                    }
                }
                if (changed) {
                    _clonedAppIcons.value = current
                }
            }
        }
    }

    fun clearStatusBanner() {
        _statusBanner.value = null
    }

    fun refreshHardwareTelemetry() {
        viewModelScope.launch {
            _hardwareTelemetry.value = partitionManager.collectHardwareTelemetry()
            _workProfileStatus.value = workProfileManager.inspectWorkProfileStatus()
        }
    }

    fun buildWorkProfileProvisionIntent(): Intent = workProfileManager.buildProvisionManagedProfileIntent()

    fun onWorkProfileProvisionResult(success: Boolean) {
        refreshHardwareTelemetry()
        _statusBanner.value = if (success) {
            "Đã tạo Android Work Profile độc lập — mỗi clone tách biệt UID & /data/user/ riêng."
        } else {
            "Thiết bị chưa kích hoạt Managed Work Profile (hoặc đã có sẵn hồ sơ công việc). Vẫn đang cô lập bằng :prism_clone_0..3 & Secure Folder."
        }
    }

    fun launchAppInWorkProfile(packageName: String, userSerialNumber: Long) {
        val res = workProfileManager.launchInOsProfile(packageName, userSerialNumber)
        res.onSuccess { msg ->
            _statusBanner.value = msg
        }.onFailure { err ->
            _statusBanner.value = err.localizedMessage ?: "Không thể khởi chạy trong Work Profile."
        }
    }

    fun describeStorageLayoutForClone(
        app: ClonedAppEntity,
        profile: ContainerProfileEntity
    ): CloneStorageLayout {
        val secondaryOsUserId = _workProfileStatus.value.osProfiles
            .firstOrNull { it.isManagedWorkProfile }
            ?.estimatedUserId ?: 10
        return workProfileManager.describeCloneStorageLayout(
            packageName = app.packageName,
            appId = app.appId,
            profileId = profile.profileId,
            processSlotIndex = app.isolatedSlotIndex,
            osUserId = secondaryOsUserId
        )
    }

    fun scanInstalledDeviceApps() {
        viewModelScope.launch {
            _isScanningApps.value = true
            try {
                _installedDeviceApps.value = appScanner.scanInstalledLauncherApps()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed scanning installed apps", e)
                _statusBanner.value = "Không thể quét danh sách ứng dụng trên máy: ${e.localizedMessage}"
            } finally {
                _isScanningApps.value = false
            }
        }
    }

    // --- Second Space Management ---

    fun createSpace(
        spaceName: String,
        subtitle: String,
        accentHex: Long,
        pinCode: String?,
        preferredCountryCode: String?
    ) {
        viewModelScope.launch {
            val existingSpaces = spaceDao.getAllSpacesOnce()
            val existingCount = existingSpaces.size
            val spaceId = "space_${UUID.randomUUID().toString().take(8)}"
            partitionManager.createSpacePartitionRoot(spaceId)

            val receipt = isolatedBridge.provisionInIsolatedProcess(
                packageName = getApplication<Application>().packageName,
                appId = spaceId,
                profileId = "space_init",
                signingDigest = ""
            )
            _lastIsolatedReceipt.value = receipt

            val slotIndex = pickLeastUsedSlotIndex(existingSpaces)
            val occupiedIps = existingSpaces.mapNotNull { it.boundVpnIp }.toSet()
            val matchedServer = pickUnassignedVpnServer(
                pool = vpnServers.value,
                occupiedIps = occupiedIps,
                preferredCountryCode = preferredCountryCode
            )
            val spaceDevicePreset = UserAgentPreset.pickForSpaceSlot(slotIndex + existingCount)

            val cleanPin = pinCode?.trim().orEmpty()
            val pinHash = if (cleanPin.length >= 4) sha256Hex(cleanPin) else null

            val newSpace = VirtualSpaceEntity(
                spaceId = spaceId,
                spaceName = spaceName.trim().ifBlank { "Không gian ${existingCount + 2}" },
                subtitle = subtitle.trim().ifBlank { "Cô lập :prism_clone_$slotIndex • ${spaceDevicePreset.brand} ${spaceDevicePreset.modelCode}" },
                accentHex = accentHex,
                processSlotIndex = slotIndex,
                isolatedProcessPid = receipt.isolatedPid,
                isOsIsolatedVerified = receipt.isOsIsolated,
                isolatedToken = receipt.isolatedToken,
                pinHash = pinHash,
                autoConnectVpn = true,
                boundVpnIp = matchedServer?.ip,
                boundVpnCountry = matchedServer?.countryLong,
                boundVpnCountryShort = matchedServer?.countryShort,
                boundVpnHost = matchedServer?.hostName,
                boundVpnPort = matchedServer?.ovpnPort,
                boundVpnProto = matchedServer?.ovpnProto,
                preferredDevicePreset = spaceDevicePreset.name,
                isActive = false,
                spaceBytes = partitionManager.calculateSpaceBytes(spaceId)
            )
            spaceDao.insertSpace(newSpace)
            if (pinHash != null) {
                // Keep freshly created Space unlocked during current session
                _unlockedSpaceIds.update { it + spaceId }
            }
            switchSpace(spaceId)
            if (matchedServer != null) {
                _statusBanner.value = "Đã tạo '${newSpace.spaceName}' • Gắn cố định IP ${matchedServer.ip} (${matchedServer.countryShort}) & ${spaceDevicePreset.brand} ${spaceDevicePreset.modelCode}."
            }
        }
    }

    fun switchSpace(spaceId: String) {
        viewModelScope.launch {
            val startNanos = System.nanoTime()
            val prevSpace = activeSpace.value
            if (prevSpace != null && prevSpace.spaceId != spaceId) {
                val prevApps = appDao.getAppsInSpaceOnce(prevSpace.spaceId)
                val prevApp = prevApps.firstOrNull { it.activeProfileId.isNotBlank() }
                if (prevApp != null) {
                    val savedBytes = partitionManager.snapshotActiveCookiesToPartition(
                        appId = prevApp.appId,
                        profileId = prevApp.activeProfileId,
                        targetUrl = prevApp.launchUrl
                    )
                    profileDao.updatePartitionBytes(prevApp.activeProfileId, savedBytes)
                }
            }

            val target = spaceDao.getSpaceById(spaceId) ?: return@launch
            spaceDao.switchActiveSpaceAtomically(spaceId)

            val targetApps = appDao.getAppsInSpaceOnce(spaceId)
            val targetApp = targetApps.firstOrNull { it.activeProfileId.isNotBlank() }
            val targetProfile = targetApp?.let { profileDao.getProfileById(it.activeProfileId) }
            if (targetApp != null && targetProfile != null) {
                partitionManager.hydrateProfileCookiePartition(
                    appId = targetApp.appId,
                    profile = targetProfile,
                    targetUrl = targetApp.launchUrl
                )
            } else {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    partitionManager.clearWebViewCookiesAndStorageSync()
                }
            }

            val spaceBytes = partitionManager.calculateSpaceBytes(spaceId)
            spaceDao.updateSpaceBytes(spaceId, spaceBytes)

            val currentTunnel = vpnTunnelState.value
            if (currentTunnel.phase == VpnConnectionPhase.CONNECTED &&
                target.boundVpnIp != null &&
                target.boundVpnIp != currentTunnel.serverIp
            ) {
                val spacePackages = appDao.getAppsInSpaceOnce(spaceId).map { it.packageName }
                val matched = vpnServers.value.firstOrNull { it.ip == target.boundVpnIp }
                val parsedCfg = matched?.ovpnConfigDecoded?.takeIf { it.isNotBlank() }?.let {
                    vpnGateApi.parseOpenVpnConfig(it)
                }
                PrismVpnService.startConnectForContainer(
                    context = getApplication(),
                    containerId = target.spaceId,
                    profileId = null,
                    ip = target.boundVpnIp,
                    port = parsedCfg?.remotePort ?: target.boundVpnPort ?: 1194,
                    proto = parsedCfg?.proto ?: target.boundVpnProto ?: "TCP",
                    country = target.boundVpnCountry ?: "VPNGate",
                    containerName = target.spaceName,
                    profileName = "Slot :prism_clone_${target.processSlotIndex}",
                    parsedConfig = parsedCfg,
                    allowedPackages = spacePackages
                )
            }

            val elapsed = ((System.nanoTime() - startNanos) / 1_000_000L).coerceAtLeast(1L)
            _lastSwitchLatencyMs.value = elapsed
            _pinError.value = null
            _statusBanner.value = "Đã chuyển sang '${target.spaceName}' trong ${elapsed}ms (:prism_clone_${target.processSlotIndex})."
        }
    }

    fun unlockActiveSpace(pinAttempt: String) {
        val space = activeSpace.value ?: return
        val expectedHash = space.pinHash ?: return
        if (sha256Hex(pinAttempt.trim()) == expectedHash) {
            _unlockedSpaceIds.update { it + space.spaceId }
            _pinError.value = null
        } else {
            _pinError.value = "Mã PIN không đúng. Vui lòng thử lại."
        }
    }

    fun lockActiveSpace() {
        val space = activeSpace.value ?: return
        if (space.pinHash.isNullOrBlank()) {
            _statusBanner.value = "Không gian này chưa đặt mã PIN bảo vệ."
            return
        }
        _unlockedSpaceIds.update { it - space.spaceId }
        _statusBanner.value = "Đã khóa '${space.spaceName}'."
    }

    fun setPinForActiveSpace(newPin: String?) {
        viewModelScope.launch {
            val space = activeSpace.value ?: return@launch
            val clean = newPin?.trim().orEmpty()
            val hash = if (clean.length >= 4) sha256Hex(clean) else null
            spaceDao.updateSpacePin(space.spaceId, hash)
            if (hash != null) {
                _unlockedSpaceIds.update { it + space.spaceId }
                _statusBanner.value = "Đã bật khóa PIN bảo vệ cho '${space.spaceName}'."
            } else {
                _statusBanner.value = "Đã gỡ khóa PIN cho '${space.spaceName}'."
            }
        }
    }

    fun deleteSpace(spaceId: String) {
        viewModelScope.launch {
            val all = spaceDao.getAllSpacesOnce()
            if (all.size <= 1) {
                _statusBanner.value = "Cần giữ lại ít nhất 1 Không gian hoạt động."
                return@launch
            }
            val appsInSpace = appDao.getAppsInSpaceOnce(spaceId)
            appsInSpace.forEach { partitionManager.deleteAppPartition(it.appId) }
            appDao.deleteAppsForSpace(spaceId)
            facebookAccountDao.deleteAccountsForSpace(spaceId)
            partitionManager.deleteSpacePartition(spaceId)
            spaceDao.deleteSpaceById(spaceId)
            _unlockedSpaceIds.update { it - spaceId }

            val fallback = all.first { it.spaceId != spaceId }
            switchSpace(fallback.spaceId)
            refreshHardwareTelemetry()
            _statusBanner.value = "Đã xóa Không gian và toàn bộ phân vùng bên trong."
        }
    }

    // --- Master App Vault Lock & Stealth / Disguise Mode ---

    fun setMasterPin(newPin: String?) {
        securityPrefs.setMasterPin(newPin)
        val enabled = securityPrefs.hasMasterPin()
        _hasMasterPin.value = enabled
        _isMasterLocked.value = false
        _masterPinError.value = null
        _statusBanner.value = if (enabled) {
            "Đã bật Khóa Tổng Master PIN bảo vệ toàn bộ không gian."
        } else {
            "Đã tắt Khóa Tổng Master PIN."
        }
    }

    fun unlockMasterApp(attempt: String): Boolean {
        return if (securityPrefs.verifyMasterPin(attempt)) {
            _isMasterLocked.value = false
            _masterPinError.value = null
            true
        } else {
            _masterPinError.value = "Mã Master PIN không đúng. Vui lòng thử lại."
            false
        }
    }

    fun lockMasterAppNow() {
        if (securityPrefs.hasMasterPin()) {
            _masterPinError.value = null
            _isMasterLocked.value = true
        } else {
            _statusBanner.value = "Vui lòng đặt mã Master PIN trước khi khóa ứng dụng."
        }
    }

    fun setStealthDisguiseMode(enabled: Boolean) {
        securityPrefs.setStealthDisguiseEnabled(enabled)
        _isStealthDisguiseActive.value = enabled
        if (!enabled) {
            _statusBanner.value = "Đã thoát Chế độ Ngụy trang."
        }
    }

    fun verifyProfilePin(profile: ContainerProfileEntity, attempt: String): Boolean {
        val expected = profile.pinHash ?: return true
        return sha256Hex(attempt.trim()) == expected
    }

    // --- Storage Optimizer (Preserve Login Sessions) ---

    fun clearProfileCacheOnly(appId: String, profileId: String) {
        viewModelScope.launch {
            val freed = partitionManager.clearProfileCachePreservingSessions(appId, profileId)
            val remainingCache = partitionManager.calculateProfileCacheBytes(appId, profileId)
            profileDao.updateCacheBytes(profileId, remainingCache)
            refreshHardwareTelemetry()
            _statusBanner.value = "Đã dọn ${formatBytesCompact(freed)} bộ nhớ đệm — phiên đăng nhập vẫn được bảo toàn."
        }
    }

    fun clearAllCachesOnly() {
        viewModelScope.launch {
            val freed = partitionManager.clearAllAppCachesPreservingSessions()
            val allApps = appsWithProfiles.value
            allApps.forEach { item ->
                item.profiles.forEach { prof ->
                    val remaining = partitionManager.calculateProfileCacheBytes(item.app.appId, prof.profileId)
                    profileDao.updateCacheBytes(prof.profileId, remaining)
                }
            }
            refreshHardwareTelemetry()
            _statusBanner.value = "Đã tối ưu ${formatBytesCompact(freed)} cache toàn Không gian mà không làm mất đăng nhập."
        }
    }

    fun cleanAppBeforeCloning() {
        viewModelScope.launch {
            val freed = partitionManager.clearAllAppCachesPreservingSessions()
            runCatching {
                android.webkit.WebStorage.getInstance().deleteAllData()
                android.webkit.CookieManager.getInstance().flush()
                val tempDir = File(getApplication<Application>().cacheDir, "temp_downloads")
                if (tempDir.exists()) tempDir.deleteRecursively()
            }
            val allApps = appsWithProfiles.value
            allApps.forEach { item ->
                item.profiles.forEach { prof ->
                    val remaining = partitionManager.calculateProfileCacheBytes(item.app.appId, prof.profileId)
                    profileDao.updateCacheBytes(prof.profileId, remaining)
                }
            }
            refreshHardwareTelemetry()
            _statusBanner.value = "Đã làm sạch toàn bộ cache, WebStorage và tệp tạm (${formatBytesCompact(freed)}) — ứng dụng đã sạch sẽ trước khi nhân bản."
        }
    }

    private fun formatBytesCompact(bytes: Long): String {
        return when {
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> "${"%.1f".format(bytes / 1024.0)} KB"
            else -> "${"%.2f".format(bytes / (1024.0 * 1024.0))} MB"
        }
    }

    // --- VPNGate Binding for Spaces & Profiles ---

    fun setBindingTargetProfile(profileId: String?) {
        _bindingTargetProfileId.value = profileId
        if (profileId != null) _bindingTargetSpaceId.value = null
    }

    fun setBindingTargetSpace(spaceId: String?) {
        _bindingTargetSpaceId.value = spaceId
        if (spaceId != null) _bindingTargetProfileId.value = null
    }

    fun syncVpnGateServers() {
        viewModelScope.launch {
            _vpnSyncState.value = VpnSyncState.Syncing
            val result = vpnGateApi.fetchLiveServers()
            result.fold(
                onSuccess = { servers ->
                    vpnServerDao.replaceAll(servers)
                    assignUniqueFixedIpsToAllSpaces(servers)
                    _vpnSyncState.value = VpnSyncState.Ready(
                        serverCount = servers.size,
                        syncedAtMs = System.currentTimeMillis()
                    )
                },
                onFailure = { error ->
                    _vpnSyncState.value = VpnSyncState.Error(
                        error.localizedMessage ?: "Không thể tải danh sách máy chủ từ vpngate.net"
                    )
                }
            )
        }
    }

    /**
     * Ensures strict 1:1 fixed IP allocation: every Space automatically receives its own unique
     * VPNGate IP address that never collides with another Space.
     */
    private suspend fun assignUniqueFixedIpsToAllSpaces(servers: List<VpnServerEntity>) {
        if (servers.isEmpty()) return
        val allSpaces = spaceDao.getAllSpacesOnce()
        if (allSpaces.isEmpty()) return

        val occupiedIps = mutableSetOf<String>()
        for (space in allSpaces) {
            val currentIp = space.boundVpnIp
            val isUniqueAndValid = !currentIp.isNullOrBlank() && occupiedIps.add(currentIp)
            if (!isUniqueAndValid) {
                val picked = pickUnassignedVpnServer(
                    pool = servers,
                    occupiedIps = occupiedIps,
                    preferredCountryCode = space.boundVpnCountryShort
                ) ?: continue
                occupiedIps += picked.ip
                spaceDao.bindVpnToSpace(
                    spaceId = space.spaceId,
                    ip = picked.ip,
                    country = picked.countryLong,
                    countryShort = picked.countryShort,
                    host = picked.hostName,
                    port = picked.ovpnPort,
                    proto = picked.ovpnProto
                )
                propagateFixedIpToUnboundAppsInSpace(space.spaceId, picked)
            }
        }
    }

    private suspend fun propagateFixedIpToUnboundAppsInSpace(spaceId: String, server: VpnServerEntity) {
        val apps = appDao.getAppsInSpaceOnce(spaceId)
        for (app in apps) {
            val profiles = profileDao.getProfilesForAppOnce(app.appId)
            for (profile in profiles) {
                if (profile.boundVpnIp.isNullOrBlank()) {
                    profileDao.bindVpnToProfile(
                        profileId = profile.profileId,
                        ip = server.ip,
                        country = server.countryLong,
                        countryShort = server.countryShort,
                        host = server.hostName,
                        port = server.ovpnPort,
                        proto = server.ovpnProto
                    )
                }
            }
        }
    }

    fun bindServerToSpace(spaceId: String, server: VpnServerEntity) {
        viewModelScope.launch {
            // Enforce strict 1 IP <-> 1 Space exclusivity
            val allSpaces = spaceDao.getAllSpacesOnce()
            val conflictingSpaces = allSpaces.filter { it.spaceId != spaceId && it.boundVpnIp == server.ip }
            if (conflictingSpaces.isNotEmpty()) {
                val occupied = allSpaces
                    .filter { it.spaceId != spaceId }
                    .mapNotNull { it.boundVpnIp }
                    .toMutableSet()
                occupied += server.ip
                for (conflict in conflictingSpaces) {
                    val replacement = pickUnassignedVpnServer(
                        pool = vpnServers.value,
                        occupiedIps = occupied,
                        preferredCountryCode = conflict.boundVpnCountryShort
                    )
                    if (replacement != null) {
                        occupied += replacement.ip
                        spaceDao.bindVpnToSpace(
                            spaceId = conflict.spaceId,
                            ip = replacement.ip,
                            country = replacement.countryLong,
                            countryShort = replacement.countryShort,
                            host = replacement.hostName,
                            port = replacement.ovpnPort,
                            proto = replacement.ovpnProto
                        )
                    } else {
                        spaceDao.bindVpnToSpace(conflict.spaceId, null, null, null, null, null, null)
                    }
                }
            }

            spaceDao.bindVpnToSpace(
                spaceId = spaceId,
                ip = server.ip,
                country = server.countryLong,
                countryShort = server.countryShort,
                host = server.hostName,
                port = server.ovpnPort,
                proto = server.ovpnProto
            )
            propagateFixedIpToUnboundAppsInSpace(spaceId, server)
            _bindingTargetSpaceId.value = null
            _statusBanner.value = "Đã gắn cố định độc quyền IP ${server.ip} (${server.countryLong}) cho Không gian."
        }
    }

    fun selectBestVpnNodeForSpace(
        spaceId: String,
        countryCode: String? = null,
        onReadyToConnect: (VirtualSpaceEntity, VpnServerEntity) -> Unit
    ) {
        viewModelScope.launch {
            val allSpaces = spaceDao.getAllSpacesOnce()
            val space = allSpaces.firstOrNull { it.spaceId == spaceId } ?: return@launch
            val pool = vpnServers.value
            val occupiedByOtherSpaces = allSpaces
                .filter { it.spaceId != spaceId }
                .mapNotNull { it.boundVpnIp }
                .toSet()

            val picked = pickUnassignedVpnServer(
                pool = pool,
                occupiedIps = occupiedByOtherSpaces,
                preferredCountryCode = countryCode
            )

            if (picked == null) {
                _statusBanner.value = if (pool.isEmpty()) {
                    "Đang đồng bộ danh sách máy chủ từ vpngate.net, vui lòng thử lại sau vài giây."
                } else {
                    "Không còn IP riêng khả dụng cho quốc gia $countryCode. Hãy chọn nút khác ở tab VPNGate."
                }
                return@launch
            }

            bindServerToSpace(spaceId, picked)
            onReadyToConnect(
                space.copy(
                    boundVpnIp = picked.ip,
                    boundVpnCountry = picked.countryLong,
                    boundVpnCountryShort = picked.countryShort,
                    boundVpnHost = picked.hostName,
                    boundVpnPort = picked.ovpnPort,
                    boundVpnProto = picked.ovpnProto
                ),
                picked
            )
        }
    }

    // --- Integrated Shield, User-Agent & Smart Latest-Android Device Identity ---

    fun setSpaceDevicePreset(spaceId: String, preset: UserAgentPreset) {
        viewModelScope.launch {
            val space = spaceDao.getSpaceById(spaceId) ?: return@launch
            spaceDao.updateSpaceDeviceAndShield(
                spaceId = spaceId,
                devicePreset = preset.name,
                blockThirdPartyCookies = space.blockThirdPartyCookies,
                blockWebRtcLeak = space.blockWebRtcLeak,
                dnsShieldEnabled = space.dnsShieldEnabled,
                fingerprintShieldEnabled = space.fingerprintShieldEnabled
            )
            // Sync mobile profiles inside this Space (preserve Desktop QR mode if user picked it)
            val appsInSpace = appDao.getAppsInSpaceOnce(spaceId)
            for (app in appsInSpace) {
                val profiles = profileDao.getProfilesForAppOnce(app.appId)
                for (profile in profiles) {
                    if (profile.userAgentPreset != UserAgentPreset.DESKTOP_LINUX_ISOLATED.name) {
                        profileDao.updateProfile(profile.copy(userAgentPreset = preset.name))
                    }
                }
            }
            _statusBanner.value = "Đã đổi thiết bị Không gian sang ${preset.label}."
        }
    }

    fun smartRotateDeviceForSpace(spaceId: String) {
        viewModelScope.launch {
            val space = spaceDao.getSpaceById(spaceId) ?: return@launch
            val nextPreset = UserAgentPreset.smartNextAndroidFlagship(
                currentName = space.preferredDevicePreset,
                seedKey = space.spaceId
            )
            setSpaceDevicePreset(spaceId, nextPreset)
        }
    }

    fun updateSpaceShieldSettings(
        spaceId: String,
        blockThirdPartyCookies: Boolean,
        blockWebRtcLeak: Boolean,
        dnsShieldEnabled: Boolean,
        fingerprintShieldEnabled: Boolean
    ) {
        viewModelScope.launch {
            val space = spaceDao.getSpaceById(spaceId) ?: return@launch
            spaceDao.updateSpaceDeviceAndShield(
                spaceId = spaceId,
                devicePreset = space.preferredDevicePreset,
                blockThirdPartyCookies = blockThirdPartyCookies,
                blockWebRtcLeak = blockWebRtcLeak,
                dnsShieldEnabled = dnsShieldEnabled,
                fingerprintShieldEnabled = fingerprintShieldEnabled
            )
            val appsInSpace = appDao.getAppsInSpaceOnce(spaceId)
            for (app in appsInSpace) {
                val profiles = profileDao.getProfilesForAppOnce(app.appId)
                for (profile in profiles) {
                    profileDao.updateProfile(
                        profile.copy(
                            blockThirdPartyCookies = blockThirdPartyCookies,
                            blockWebRtcLeak = blockWebRtcLeak,
                            dnsShieldEnabled = dnsShieldEnabled,
                            fingerprintShieldEnabled = fingerprintShieldEnabled
                        )
                    )
                }
            }
            _statusBanner.value = "Đã cập nhật Shield bảo mật (WebRTC / DNS / Fingerprint) cho '${space.spaceName}'."
        }
    }

    fun updateSpaceGeoLocaleSettings(
        spaceId: String,
        geoLocaleSyncEnabled: Boolean,
        geoCountryCode: String
    ) {
        viewModelScope.launch {
            val space = spaceDao.getSpaceById(spaceId) ?: return@launch
            val cleanCode = geoCountryCode.trim().uppercase().ifBlank { "AUTO" }
            spaceDao.updateSpaceGeoLocale(
                spaceId = spaceId,
                geoLocaleSyncEnabled = geoLocaleSyncEnabled,
                geoCountryCode = cleanCode
            )
            val appsInSpace = appDao.getAppsInSpaceOnce(spaceId)
            for (app in appsInSpace) {
                val profiles = profileDao.getProfilesForAppOnce(app.appId)
                for (profile in profiles) {
                    profileDao.updateProfileGeoLocale(
                        profileId = profile.profileId,
                        geoLocaleSyncEnabled = geoLocaleSyncEnabled,
                        geoCountryCode = cleanCode
                    )
                }
            }
            val resolved = com.example.isolation.GeoLocaleSyncEngine.resolveGeoProfile(
                configuredCountryCode = cleanCode,
                vpnCountryShort = space.boundVpnCountryShort,
                vpnCountryLong = space.boundVpnCountry,
                containerSalt = spaceId
            )
            _statusBanner.value = if (geoLocaleSyncEnabled) {
                "Đã đồng bộ ${space.spaceName}: ${resolved.timezoneId} • ${resolved.primaryLanguage} • ${resolved.latitude}, ${resolved.longitude}."
            } else {
                "Đã tắt đồng bộ Múi giờ & Ngôn ngữ cho '${space.spaceName}'."
            }
        }
    }

    fun syncSpaceGeoLocaleToVpn(spaceId: String) {
        updateSpaceGeoLocaleSettings(
            spaceId = spaceId,
            geoLocaleSyncEnabled = true,
            geoCountryCode = "AUTO"
        )
    }

    fun smartRotateDeviceForProfile(profile: ContainerProfileEntity) {
        viewModelScope.launch {
            val nextPreset = UserAgentPreset.smartNextAndroidFlagship(
                currentName = profile.userAgentPreset,
                seedKey = profile.profileId
            )
            profileDao.updateProfile(profile.copy(userAgentPreset = nextPreset.name))
            _statusBanner.value = "Đã đổi thiết bị hồ sơ '${profile.profileName}' sang ${nextPreset.label}."
        }
    }

    fun connectVpnForSpace(
        space: VirtualSpaceEntity,
        explicitServer: VpnServerEntity? = null
    ) {
        viewModelScope.launch {
            val resolvedServer = explicitServer ?: space.boundVpnIp?.let { boundIp ->
                vpnServers.value.firstOrNull { it.ip == boundIp }
            }
            val parsedCfg: ParsedOpenVpnConfig? = resolvedServer?.ovpnConfigDecoded
                ?.takeIf { it.isNotBlank() }
                ?.let { vpnGateApi.parseOpenVpnConfig(it) }

            val ip = explicitServer?.ip ?: space.boundVpnIp
            val port = parsedCfg?.remotePort ?: explicitServer?.ovpnPort ?: space.boundVpnPort ?: 1194
            val proto = parsedCfg?.proto ?: explicitServer?.ovpnProto ?: space.boundVpnProto ?: "TCP"
            val country = explicitServer?.countryLong ?: space.boundVpnCountry ?: "VPNGate"

            if (ip.isNullOrBlank()) {
                _statusBanner.value = "Không gian '${space.spaceName}' chưa gắn nút VPNGate."
                return@launch
            }

            if (explicitServer != null) {
                bindServerToSpace(space.spaceId, explicitServer)
            }

            val spacePackages = appDao.getAppsInSpaceOnce(space.spaceId).map { it.packageName }
            PrismVpnService.startConnectForContainer(
                context = getApplication(),
                containerId = space.spaceId,
                profileId = null,
                ip = ip,
                port = port,
                proto = proto,
                country = country,
                containerName = space.spaceName,
                profileName = "Slot :prism_clone_${space.processSlotIndex}",
                parsedConfig = parsedCfg,
                allowedPackages = spacePackages
            )
        }
    }

    // --- Clone Installed App Into Active Space ---

    fun cloneInstalledApp(
        installedApp: InstalledAppInfo,
        initialProfileName: String = "Tài khoản Chính"
    ) {
        viewModelScope.launch {
            _cloningPackageName.value = installedApp.packageName
            try {
                val targetSpace = activeSpace.value ?: run {
                    ensureDefaultSecondSpace()
                    spaceDao.getAllSpacesOnce().firstOrNull()
                }
                val targetSpaceId = targetSpace?.spaceId ?: DEFAULT_SECOND_SPACE_ID
                val preferredSlot = targetSpace?.processSlotIndex

                val appId = "app_${UUID.randomUUID().toString().take(8)}"
                val profileId = "prof_${UUID.randomUUID().toString().take(8)}"

                val receipt = isolatedBridge.provisionInIsolatedProcess(
                    packageName = installedApp.packageName,
                    appId = appId,
                    profileId = profileId,
                    signingDigest = installedApp.signingDigestShort
                )
                val resolvedSlot = preferredSlot ?: receipt.slotIndex
                val resolvedReceipt = receipt.copy(
                    slotIndex = resolvedSlot,
                    processLabel = ":prism_clone_$resolvedSlot"
                )
                _lastIsolatedReceipt.value = resolvedReceipt

                val partitionRoot = partitionManager.createAppPartitionRoot(appId)
                val iconFile = File(partitionRoot, "app_icon.png")
                val iconPath = appScanner.saveIconBitmap(iconFile, installedApp.iconBitmap)

                val handleSlug = installedApp.appName.lowercase().replace(Regex("[^a-z0-9]"), "").take(8).ifBlank { "user" }

                val existingAppsInSpace = appDao.getAppsInSpaceOnce(targetSpaceId).size
                val spaceDevicePreset = if (existingAppsInSpace == 0) {
                    UserAgentPreset.fromNameOrDefault(targetSpace?.preferredDevicePreset)
                } else {
                    UserAgentPreset.pickForSpaceSlot((targetSpace?.processSlotIndex ?: 0) + existingAppsInSpace)
                }
                val cleanLaunchUrl = com.example.isolation.ShieldInjectionEngine.sanitizeLaunchUrl(installedApp.fallbackWebUrl)

                val initialProfile = buildProfileEntity(
                    appId = appId,
                    profileId = profileId,
                    profileName = initialProfileName.ifBlank { "Tài khoản Chính" },
                    aliasHandle = "@${handleSlug}_p1",
                    categoryLabel = "Cá nhân",
                    userAgentPreset = spaceDevicePreset,
                    avatarColorHex = installedApp.accentHex,
                    isActive = true,
                    blockThirdPartyCookies = targetSpace?.blockThirdPartyCookies ?: true,
                    blockWebRtcLeak = targetSpace?.blockWebRtcLeak ?: true,
                    dnsShieldEnabled = targetSpace?.dnsShieldEnabled ?: true,
                    fingerprintShieldEnabled = targetSpace?.fingerprintShieldEnabled ?: true
                ).copy(
                    boundVpnIp = targetSpace?.boundVpnIp,
                    boundVpnCountry = targetSpace?.boundVpnCountry,
                    boundVpnCountryShort = targetSpace?.boundVpnCountryShort,
                    boundVpnHost = targetSpace?.boundVpnHost,
                    boundVpnPort = targetSpace?.boundVpnPort,
                    boundVpnProto = targetSpace?.boundVpnProto
                )

                val bytes = partitionManager.initializeProfilePartition(
                    appId = appId,
                    profileId = profileId,
                    profileName = initialProfile.profileName,
                    launchUrl = cleanLaunchUrl
                )
                val cacheSize = partitionManager.calculateProfileCacheBytes(appId, profileId)

                val appEntity = ClonedAppEntity(
                    appId = appId,
                    spaceId = targetSpaceId,
                    blueprintKey = installedApp.packageName,
                    displayName = installedApp.appName,
                    packageName = installedApp.packageName,
                    launchUrl = cleanLaunchUrl,
                    versionName = installedApp.versionName,
                    apkSizeBytes = installedApp.apkSizeBytes,
                    iconPath = iconPath,
                    accentHex = installedApp.accentHex,
                    partitionRootPath = partitionRoot,
                    isolatedSlotIndex = resolvedSlot,
                    isolatedProcessPid = resolvedReceipt.isolatedPid,
                    isOsIsolatedVerified = resolvedReceipt.isOsIsolated,
                    signingDigestShort = installedApp.signingDigestShort,
                    isolatedToken = resolvedReceipt.isolatedToken,
                    activeProfileId = profileId
                )

                appDao.insertAppWithProfile(
                    profileDao = profileDao,
                    app = appEntity,
                    profile = initialProfile.copy(partitionBytes = bytes, cacheBytes = cacheSize)
                )
                installedApp.iconBitmap?.let { bmp ->
                    _clonedAppIcons.update { it + (appId to bmp) }
                }
                refreshHardwareTelemetry()
                val spaceLabel = targetSpace?.spaceName ?: "Không gian thứ 2"
                _statusBanner.value = "Đã nhân bản '${installedApp.appName}' vào $spaceLabel (:prism_clone_$resolvedSlot)."
            } finally {
                _cloningPackageName.value = null
            }
        }
    }

    fun cloneSocialBlueprint(
        blueprint: SocialBlueprint,
        installedMatch: InstalledAppInfo? = null,
        initialProfileName: String = "Tài khoản Chính"
    ) {
        if (installedMatch != null) {
            cloneInstalledApp(installedMatch, initialProfileName)
            return
        }
        cloneCustomSocialApp(
            displayName = blueprint.name,
            packageName = blueprint.packageName,
            launchUrl = blueprint.launchUrl,
            blueprintKey = blueprint.key,
            accentHex = blueprint.accentHex,
            initialProfileName = initialProfileName
        )
    }

    fun cloneCustomSocialApp(
        displayName: String,
        packageName: String,
        launchUrl: String,
        blueprintKey: String = "custom",
        accentHex: Long = 0xFF00E5FF,
        initialProfileName: String = "Tài khoản Chính"
    ) {
        viewModelScope.launch {
            val cleanUrl = com.example.isolation.ShieldInjectionEngine.sanitizeLaunchUrl(launchUrl)
            val targetSpace = activeSpace.value
            val targetSpaceId = targetSpace?.spaceId ?: DEFAULT_SECOND_SPACE_ID
            val appId = "app_${UUID.randomUUID().toString().take(8)}"
            val profileId = "prof_${UUID.randomUUID().toString().take(8)}"
            val targetPkg = packageName.trim().ifBlank { "com.prismvault.sandbox" }

            val receipt = isolatedBridge.provisionInIsolatedProcess(
                packageName = targetPkg,
                appId = appId,
                profileId = profileId,
                signingDigest = ""
            )
            val resolvedSlot = targetSpace?.processSlotIndex ?: receipt.slotIndex
            _lastIsolatedReceipt.value = receipt.copy(slotIndex = resolvedSlot)

            val partitionRoot = partitionManager.createAppPartitionRoot(appId)
            val existingAppsInSpace = appDao.getAppsInSpaceOnce(targetSpaceId).size
            val spaceDevicePreset = if (existingAppsInSpace == 0) {
                UserAgentPreset.fromNameOrDefault(targetSpace?.preferredDevicePreset)
            } else {
                UserAgentPreset.pickForSpaceSlot((targetSpace?.processSlotIndex ?: 0) + existingAppsInSpace)
            }
            val initialProfile = buildProfileEntity(
                appId = appId,
                profileId = profileId,
                profileName = initialProfileName.ifBlank { "Tài khoản Chính" },
                aliasHandle = "@${blueprintKey}_p1",
                categoryLabel = "Cá nhân",
                userAgentPreset = spaceDevicePreset,
                avatarColorHex = accentHex,
                isActive = true,
                blockThirdPartyCookies = targetSpace?.blockThirdPartyCookies ?: true,
                blockWebRtcLeak = targetSpace?.blockWebRtcLeak ?: true,
                dnsShieldEnabled = targetSpace?.dnsShieldEnabled ?: true,
                fingerprintShieldEnabled = targetSpace?.fingerprintShieldEnabled ?: true
            ).copy(
                boundVpnIp = targetSpace?.boundVpnIp,
                boundVpnCountry = targetSpace?.boundVpnCountry,
                boundVpnCountryShort = targetSpace?.boundVpnCountryShort,
                boundVpnHost = targetSpace?.boundVpnHost,
                boundVpnPort = targetSpace?.boundVpnPort,
                boundVpnProto = targetSpace?.boundVpnProto
            )

            val bytes = partitionManager.initializeProfilePartition(
                appId = appId,
                profileId = profileId,
                profileName = initialProfile.profileName,
                launchUrl = cleanUrl
            )
            val cacheSize = partitionManager.calculateProfileCacheBytes(appId, profileId)

            val appEntity = ClonedAppEntity(
                appId = appId,
                spaceId = targetSpaceId,
                blueprintKey = blueprintKey,
                displayName = displayName.trim().ifBlank { "Social Sandbox" },
                packageName = targetPkg,
                launchUrl = cleanUrl,
                accentHex = accentHex,
                partitionRootPath = partitionRoot,
                isolatedSlotIndex = resolvedSlot,
                isolatedProcessPid = receipt.isolatedPid,
                isOsIsolatedVerified = receipt.isOsIsolated,
                isolatedToken = receipt.isolatedToken,
                activeProfileId = profileId
            )

            appDao.insertAppWithProfile(
                profileDao = profileDao,
                app = appEntity,
                profile = initialProfile.copy(partitionBytes = bytes, cacheBytes = cacheSize)
            )
            refreshHardwareTelemetry()
            _statusBanner.value = "Đã thêm '${appEntity.displayName}' vào Không gian hiện tại."
        }
    }

    fun launchIsolatedProcessSandbox(
        app: ClonedAppEntity,
        profile: ContainerProfileEntity,
        callerContext: android.content.Context = getApplication()
    ) {
        val space = spaces.value.firstOrNull { it.spaceId == app.spaceId } ?: activeSpace.value
        val vpnCountry = profile.boundVpnCountry ?: space?.boundVpnCountry
        val vpnCountryShort = profile.boundVpnCountryShort ?: space?.boundVpnCountryShort
        val vpnIp = profile.boundVpnIp ?: space?.boundVpnIp
        val effectiveSlot = space?.processSlotIndex ?: app.isolatedSlotIndex
        val effectiveProfile = if (space != null && profile.geoCountryCode == "AUTO" && space.geoCountryCode != "AUTO") {
            profile.copy(
                geoLocaleSyncEnabled = profile.geoLocaleSyncEnabled && space.geoLocaleSyncEnabled,
                geoCountryCode = space.geoCountryCode
            )
        } else {
            profile.copy(
                geoLocaleSyncEnabled = profile.geoLocaleSyncEnabled && (space?.geoLocaleSyncEnabled ?: true)
            )
        }
        val linkedUnified = unifiedFacebookAccounts.value.firstOrNull {
            it.profile.profileId == profile.profileId &&
                (it.email.isNotBlank() || it.uid.isNotBlank() || it.password.isNotBlank() || it.cookieString.isNotBlank())
        }
        val linkedAccountEntity = linkedUnified?.let { u ->
            FacebookAccountEntity(
                accountId = u.accountId,
                spaceId = u.space?.spaceId ?: u.app.spaceId,
                appId = u.app.appId,
                profileId = u.profile.profileId,
                uid = u.uid,
                password = u.password,
                email = u.email,
                twoFactorSecret = u.twoFactorSecret,
                cookieString = u.cookieString,
                configSpec = u.configSpec,
                displayName = u.displayName,
                status = u.status,
                updatedAt = u.updatedAt
            )
        }
        viewModelScope.launch {
            val freshAgents = aiAgentDao.getAllAgentsOnce()
            val activePool = freshAgents.filter { it.isActive }
            val activeAgent = AutoFillPolicyHelper.selectAutoFillAgent(freshAgents)
                ?: selectPreferredActiveAgent(freshAgents)
            val slot = isolatedBridge.launchIsolatedContainerActivity(
                app = app.copy(isolatedSlotIndex = effectiveSlot),
                profile = effectiveProfile,
                vpnCountry = vpnCountry,
                vpnIp = vpnIp,
                vpnCountryShort = vpnCountryShort,
                linkedAccount = linkedAccountEntity,
                activeAiAgent = activeAgent,
                activeAiAgentPool = activePool,
                callerContext = callerContext
            )
            val agentTag = activeAgent?.agentName?.takeIf { it.isNotBlank() }?.let { " • AI: $it" }.orEmpty()
            _statusBanner.value = "Đang chạy '${app.displayName}' (${profile.profileName}) trong :prism_clone_$slot$agentTag."
        }
    }

    fun launchClonedNativeApp(
        app: ClonedAppEntity,
        profile: ContainerProfileEntity,
        targetUserSerial: Long? = null
    ) {
        val res = appScanner.launchInstalledApp(app.packageName, targetUserSerial)
        res.onSuccess { msg ->
            _statusBanner.value = "$msg • Hồ sơ: ${profile.profileName}"
        }.onFailure { err ->
            _statusBanner.value = err.localizedMessage ?: "Không thể mở ứng dụng gốc ${app.packageName}"
        }
    }

    fun openSamsungContainerSettings() {
        val opened = appScanner.openSamsungDualOrSecureFolder()
        if (!opened) {
            _statusBanner.value = "Không thể mở trình quản lý Secure Folder / Cài đặt trên thiết bị này."
        }
    }

    // --- Profile Management Inside Space ---

    fun createProfileForApp(
        appId: String,
        profileName: String,
        aliasHandle: String,
        categoryLabel: String = "Cá nhân",
        userAgentPreset: UserAgentPreset,
        avatarColorHex: Long,
        blockThirdPartyCookies: Boolean,
        blockWebRtcLeak: Boolean,
        dnsShieldEnabled: Boolean,
        autoWipeOnExit: Boolean,
        preferredCountryCode: String? = null,
        pinCode: String? = null,
        notes: String = "",
        switchImmediately: Boolean = true
    ) {
        viewModelScope.launch {
            val app = appDao.getAppById(appId) ?: return@launch
            val profileId = "prof_${UUID.randomUUID().toString().take(8)}"

            val parentSpace = spaceDao.getSpaceById(app.spaceId)
            val occupiedByOtherSpaces = spaceDao.getAllSpacesOnce()
                .filter { it.spaceId != app.spaceId }
                .mapNotNull { it.boundVpnIp }
                .toSet()
            val matchedServer = if (!preferredCountryCode.isNullOrBlank()) {
                pickUnassignedVpnServer(
                    pool = vpnServers.value,
                    occupiedIps = occupiedByOtherSpaces,
                    preferredCountryCode = preferredCountryCode
                )
            } else null

            val bytes = partitionManager.initializeProfilePartition(
                appId = appId,
                profileId = profileId,
                profileName = profileName,
                launchUrl = app.launchUrl
            )
            val cacheBytes = partitionManager.calculateProfileCacheBytes(appId, profileId)
            val cleanPin = pinCode?.trim().orEmpty()
            val pinHash = if (cleanPin.length >= 4) sha256Hex(cleanPin) else null

            val newProfile = buildProfileEntity(
                appId = appId,
                profileId = profileId,
                profileName = profileName.trim().ifBlank { "Hồ sơ mới" },
                aliasHandle = aliasHandle.trim().ifBlank { "@vault_${profileId.takeLast(4)}" },
                categoryLabel = categoryLabel.ifBlank { "Cá nhân" },
                userAgentPreset = userAgentPreset,
                avatarColorHex = avatarColorHex,
                isActive = false,
                blockThirdPartyCookies = blockThirdPartyCookies,
                blockWebRtcLeak = blockWebRtcLeak,
                dnsShieldEnabled = dnsShieldEnabled,
                fingerprintShieldEnabled = parentSpace?.fingerprintShieldEnabled ?: true,
                autoWipeOnExit = autoWipeOnExit,
                pinHash = pinHash,
                notes = notes
            ).copy(
                partitionBytes = bytes,
                cacheBytes = cacheBytes,
                boundVpnIp = matchedServer?.ip ?: parentSpace?.boundVpnIp,
                boundVpnCountry = matchedServer?.countryLong ?: parentSpace?.boundVpnCountry,
                boundVpnCountryShort = matchedServer?.countryShort ?: parentSpace?.boundVpnCountryShort,
                boundVpnHost = matchedServer?.hostName ?: parentSpace?.boundVpnHost,
                boundVpnPort = matchedServer?.ovpnPort ?: parentSpace?.boundVpnPort,
                boundVpnProto = matchedServer?.ovpnProto ?: parentSpace?.boundVpnProto,
                geoLocaleSyncEnabled = parentSpace?.geoLocaleSyncEnabled ?: true,
                geoCountryCode = parentSpace?.geoCountryCode ?: "AUTO"
            )

            profileDao.insertProfile(newProfile)
            if (switchImmediately) {
                performSeamlessProfileSwitch(app, newProfile)
            } else {
                refreshHardwareTelemetry()
                _statusBanner.value = "Đã lưu hồ sơ '${newProfile.profileName}' vào phân vùng riêng."
            }
        }
    }

    fun updateProfileCustomization(
        profile: ContainerProfileEntity,
        newName: String,
        newAlias: String,
        newCategory: String,
        newColorHex: Long,
        newNotes: String,
        newPin: String?,
        keepExistingPinIfBlank: Boolean = true
    ) {
        viewModelScope.launch {
            val cleanPin = newPin?.trim()
            val resolvedPinHash = when {
                cleanPin == null -> null
                cleanPin.length >= 4 -> sha256Hex(cleanPin)
                keepExistingPinIfBlank -> profile.pinHash
                else -> null
            }
            val updated = profile.copy(
                profileName = newName.trim().ifBlank { profile.profileName },
                aliasHandle = newAlias.trim().ifBlank { profile.aliasHandle },
                categoryLabel = newCategory.ifBlank { "Cá nhân" },
                avatarColorHex = newColorHex,
                notes = newNotes.trim(),
                pinHash = resolvedPinHash
            )
            profileDao.updateProfile(updated)
            _statusBanner.value = "Đã cập nhật tùy chỉnh cho '${updated.profileName}'."
        }
    }

    fun switchUserAgentPresetForProfile(profile: ContainerProfileEntity, preset: UserAgentPreset) {
        viewModelScope.launch {
            profileDao.updateProfile(profile.copy(userAgentPreset = preset.name))
        }
    }

    fun switchActiveProfile(appId: String, targetProfileId: String) {
        viewModelScope.launch {
            val app = appDao.getAppById(appId) ?: return@launch
            val targetProfile = profileDao.getProfileById(targetProfileId) ?: return@launch
            performSeamlessProfileSwitch(app, targetProfile)
        }
    }

    private suspend fun performSeamlessProfileSwitch(
        app: ClonedAppEntity,
        targetProfile: ContainerProfileEntity
    ) {
        val startNanos = System.nanoTime()
        val currentActiveId = app.activeProfileId

        if (currentActiveId.isNotBlank() && currentActiveId != targetProfile.profileId) {
            val prevBytes = partitionManager.snapshotActiveCookiesToPartition(
                appId = app.appId,
                profileId = currentActiveId,
                targetUrl = app.launchUrl
            )
            profileDao.updatePartitionBytes(currentActiveId, prevBytes)
        }

        profileDao.switchProfileAtomically(
            appDao = appDao,
            appId = app.appId,
            targetProfileId = targetProfile.profileId
        )

        partitionManager.hydrateProfileCookiePartition(
            appId = app.appId,
            profile = targetProfile,
            targetUrl = app.launchUrl
        )

        val targetBytes = partitionManager.calculateProfileBytes(app.appId, targetProfile.profileId)
        profileDao.updatePartitionBytes(targetProfile.profileId, targetBytes)

        val currentTunnel = vpnTunnelState.value
        if (currentTunnel.phase == VpnConnectionPhase.CONNECTED &&
            targetProfile.boundVpnIp != null &&
            targetProfile.boundVpnIp != currentTunnel.serverIp
        ) {
            val matched = vpnServers.value.firstOrNull { it.ip == targetProfile.boundVpnIp }
            val parsedCfg = matched?.ovpnConfigDecoded?.takeIf { it.isNotBlank() }?.let {
                vpnGateApi.parseOpenVpnConfig(it)
            }
            PrismVpnService.startConnectForContainer(
                context = getApplication(),
                containerId = "${app.appId}:${targetProfile.profileId}",
                profileId = targetProfile.profileId,
                ip = targetProfile.boundVpnIp,
                port = parsedCfg?.remotePort ?: targetProfile.boundVpnPort ?: 1194,
                proto = parsedCfg?.proto ?: targetProfile.boundVpnProto ?: "TCP",
                country = targetProfile.boundVpnCountry ?: "VPNGate",
                containerName = app.displayName,
                profileName = targetProfile.profileName,
                parsedConfig = parsedCfg,
                allowedPackage = app.packageName
            )
        }

        val elapsedMs = ((System.nanoTime() - startNanos) / 1_000_000L).coerceAtLeast(1L)
        _lastSwitchLatencyMs.value = elapsedMs
        refreshHardwareTelemetry()
        _statusBanner.value = "Chuyển sang '${targetProfile.profileName}' trong ${elapsedMs}ms."
    }

    fun snapshotSandboxCookies(appId: String, profileId: String, launchUrl: String) {
        viewModelScope.launch {
            val bytes = partitionManager.snapshotActiveCookiesToPartition(appId, profileId, launchUrl)
            profileDao.updatePartitionBytes(profileId, bytes)
            val rawCookie = partitionManager.readProfileCookiesRaw(appId, profileId)
            if (rawCookie.isNotBlank()) {
                _liveProfileCookies.update { it + (profileId to rawCookie) }
                val existingAcc = facebookAccountDao.getAccountByProfileId(profileId)
                if (existingAcc != null) {
                    val extractedUid = existingAcc.uid.ifBlank {
                        FacebookAccountCodec.extractCUserFromCookie(rawCookie)
                    }
                    facebookAccountDao.updateAccount(
                        existingAcc.copy(
                            uid = extractedUid,
                            cookieString = rawCookie,
                            status = if (existingAcc.status == "NEW") "LIVE" else existingAcc.status,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                }
            }
            refreshHardwareTelemetry()
        }
    }

    fun wipeProfilePartitionData(appId: String, profileId: String) {
        viewModelScope.launch {
            val bytes = partitionManager.wipeProfileSessionVault(appId, profileId)
            profileDao.updatePartitionBytes(profileId, bytes)
            _liveProfileCookies.update { it - profileId }
            val existingAcc = facebookAccountDao.getAccountByProfileId(profileId)
            if (existingAcc != null) {
                facebookAccountDao.updateAccount(
                    existingAcc.copy(cookieString = "", updatedAt = System.currentTimeMillis())
                )
            }
            val app = appDao.getAppById(appId)
            val profile = profileDao.getProfileById(profileId)
            if (app != null && profile != null && profile.isActive) {
                partitionManager.hydrateProfileCookiePartition(appId, profile, app.launchUrl)
            }
            refreshHardwareTelemetry()
            _statusBanner.value = "Đã xóa sạch cookie & phiên đăng nhập của phân vùng."
        }
    }

    fun updateProfileHardening(profile: ContainerProfileEntity) {
        viewModelScope.launch {
            profileDao.updateProfile(profile)
            _statusBanner.value = "Đã cập nhật cấu hình bảo mật cho '${profile.profileName}'."
        }
    }

    fun deleteProfile(appId: String, profileId: String) {
        viewModelScope.launch {
            val profiles = profileDao.getProfilesForAppOnce(appId)
            if (profiles.size <= 1) {
                _statusBanner.value = "Mỗi ứng dụng trong Không gian cần giữ ít nhất 1 hồ sơ."
                return@launch
            }
            val wasActive = profiles.firstOrNull { it.profileId == profileId }?.isActive == true
            profileDao.deleteProfileById(profileId)
            facebookAccountDao.deleteAccountByProfileId(profileId)
            _liveProfileCookies.update { it - profileId }
            partitionManager.deleteProfilePartition(appId, profileId)
            if (wasActive) {
                val fallback = profiles.first { it.profileId != profileId }
                appDao.getAppById(appId)?.let { app ->
                    performSeamlessProfileSwitch(app, fallback)
                }
            }
            refreshHardwareTelemetry()
            _statusBanner.value = "Đã xóa hồ sơ và giải phóng thư mục phân vùng."
        }
    }

    fun deleteClonedApp(appId: String) {
        viewModelScope.launch {
            val profiles = profileDao.getProfilesForAppOnce(appId)
            profiles.forEach { prof ->
                facebookAccountDao.deleteAccountByProfileId(prof.profileId)
            }
            appDao.deleteAppById(appId)
            partitionManager.deleteAppPartition(appId)
            _clonedAppIcons.update { it - appId }
            refreshHardwareTelemetry()
            _statusBanner.value = "Đã gỡ ứng dụng khỏi Không gian hiện tại."
        }
    }

    fun bindServerToProfile(profileId: String, server: VpnServerEntity) {
        viewModelScope.launch {
            profileDao.bindVpnToProfile(
                profileId = profileId,
                ip = server.ip,
                country = server.countryLong,
                countryShort = server.countryShort,
                host = server.hostName,
                port = server.ovpnPort,
                proto = server.ovpnProto
            )
            _bindingTargetProfileId.value = null
            _statusBanner.value = "Đã gán nút VPNGate ${server.countryLong} (${server.ip}) cho hồ sơ."
        }
    }

    fun prepareVpnIntent(): Intent? = VpnService.prepare(getApplication())

    fun connectVpnForProfile(
        app: ClonedAppEntity,
        profile: ContainerProfileEntity,
        explicitServer: VpnServerEntity? = null
    ) {
        val activeSpaceNode = activeSpace.value
        val resolvedIp = explicitServer?.ip
            ?: profile.boundVpnIp
            ?: activeSpaceNode?.boundVpnIp
            ?: vpnServers.value.filter { it.pingMs > 0 }.minByOrNull { it.pingMs }?.ip
            ?: vpnServers.value.firstOrNull()?.ip

        if (resolvedIp.isNullOrBlank()) {
            _statusBanner.value = "Chưa có nút VPNGate khả dụng cho '${profile.profileName}'. Hãy đồng bộ VPNGate trước."
            return
        }

        val resolvedServer = explicitServer ?: vpnServers.value.firstOrNull { it.ip == resolvedIp }
        val parsedCfg = resolvedServer?.ovpnConfigDecoded
            ?.takeIf { it.isNotBlank() }
            ?.let { vpnGateApi.parseOpenVpnConfig(it) }

        val port = parsedCfg?.remotePort ?: resolvedServer?.ovpnPort ?: profile.boundVpnPort ?: activeSpaceNode?.boundVpnPort ?: 1194
        val proto = parsedCfg?.proto ?: resolvedServer?.ovpnProto ?: profile.boundVpnProto ?: activeSpaceNode?.boundVpnProto ?: "TCP"
        val country = resolvedServer?.countryLong ?: profile.boundVpnCountry ?: activeSpaceNode?.boundVpnCountry ?: "VPNGate"

        if (explicitServer != null) {
            bindServerToProfile(profile.profileId, explicitServer)
        } else if (profile.boundVpnIp.isNullOrBlank() && resolvedServer != null) {
            bindServerToProfile(profile.profileId, resolvedServer)
        }

        val containerKey = "${app.appId}:${profile.profileId}"
        PrismVpnService.startConnectForContainer(
            context = getApplication(),
            containerId = containerKey,
            profileId = profile.profileId,
            ip = resolvedIp,
            port = port,
            proto = proto,
            country = country,
            containerName = app.displayName,
            profileName = profile.profileName,
            parsedConfig = parsedCfg,
            allowedPackage = app.packageName
        )
    }

    fun disconnectVpn(containerId: String? = null) {
        PrismVpnService.disconnect(getApplication(), containerId)
    }

    fun buildOvpnShareIntent(server: VpnServerEntity, onReady: (Intent) -> Unit, onError: (String) -> Unit) {
        viewModelScope.launch {
            try {
                if (server.ovpnConfigDecoded.isBlank()) {
                    onError("Máy chủ này không cung cấp cấu hình OpenVPN đầy đủ.")
                    return@launch
                }
                val context = getApplication<Application>()
                val file = partitionManager.writeOvpnExportFile(server.hostName, server.ovpnConfigDecoded)
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file
                )
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/x-openvpn-profile"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "PrismVault VPNGate Profile - ${server.countryLong}")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                onReady(Intent.createChooser(shareIntent, "Xuất cấu hình OpenVPN (.ovpn)"))
            } catch (e: Exception) {
                Log.e(TAG, "Failed to export .ovpn", e)
                onError(e.localizedMessage ?: "Không thể xuất tệp .ovpn")
            }
        }
    }

    // --- AI Panel & Orchestration Features (Pure HTTP AI Agents) ---

    fun runDeepSecurityAudit(app: ClonedAppEntity, profile: ContainerProfileEntity) {
        auditJob?.cancel()
        auditJob = viewModelScope.launch {
            _aiAuditState.value = AiAuditUiState.Loading
            try {
                val activeAgent = selectPreferredActiveAgent(aiAgentDao.getAllAgentsOnce())
                geminiRepo.streamDeepSecurityAudit(
                    app = app,
                    profile = profile,
                    telemetry = _hardwareTelemetry.value,
                    activeAgent = activeAgent
                ).collect { update ->
                    if (update.isDone) {
                        _aiAuditState.value = AiAuditUiState.Success(
                            thoughts = update.thoughtSummary,
                            answer = update.answerText,
                            targetLabel = "${app.displayName} • ${profile.profileName}"
                        )
                    } else {
                        _aiAuditState.value = AiAuditUiState.Streaming(
                            thoughts = update.thoughtSummary,
                            answer = update.answerText
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _aiAuditState.value = AiAuditUiState.Error(
                    e.localizedMessage ?: "Kiểm toán AI thất bại."
                )
            }
        }
    }

    fun generateSmartProfilePlan(appName: String, userGoal: String) {
        viewModelScope.launch {
            _smartPlanState.value = SmartPlanUiState.Generating
            try {
                val activeAgent = selectPreferredActiveAgent(aiAgentDao.getAllAgentsOnce())
                val plan = geminiRepo.generateSmartProfilePlan(appName, userGoal, activeAgent)
                _smartPlanState.value = SmartPlanUiState.Ready(plan)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _smartPlanState.value = SmartPlanUiState.Error(
                    e.localizedMessage ?: "Không thể tạo kế hoạch hồ sơ AI."
                )
            }
        }
    }

    fun resetSmartPlanState() {
        _smartPlanState.value = SmartPlanUiState.Idle
    }

    fun analyzeVpnNodeQuick(server: VpnServerEntity) {
        viewModelScope.launch {
            _quickNodeInsight.value = QuickNodeInsightState.Loading(server.ip)
            try {
                val activeAgent = selectPreferredActiveAgent(aiAgentDao.getAllAgentsOnce())
                val summary = geminiRepo.analyzeVpnNodeQuick(server, activeAgent)
                _quickNodeInsight.value = QuickNodeInsightState.Ready(server.ip, summary)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _quickNodeInsight.value = QuickNodeInsightState.Error(
                    ip = server.ip,
                    message = e.localizedMessage ?: "Không thể phân tích nút VPN."
                )
            }
        }
    }

    fun sendArchitectChatMessage(message: String) {
        val trimmed = message.trim()
        if (trimmed.isEmpty() || _isChatSending.value) return

        _chatError.value = null
        val userMsg = ChatMessage(isUser = true, text = trimmed)
        val assistantMsgId = UUID.randomUUID().toString()
        val placeholderMsg = ChatMessage(
            id = assistantMsgId,
            isUser = false,
            text = "",
            isStreaming = true
        )

        _chatMessages.update { it + userMsg + placeholderMsg }
        _isChatSending.value = true

        val contextSummary = buildString {
            val space = activeSpace.value
            val apps = activeSpaceApps.value
            val hw = _hardwareTelemetry.value
            val vpn = vpnTunnelState.value
            appendLine("Thiết bị: ${hw?.manufacturer} ${hw?.deviceModel} (${hw?.osVersion}), StrongBox=${hw?.hasStrongBoxHardware}")
            appendLine("Không gian hiện tại: ${space?.spaceName} (Slot :prism_clone_${space?.processSlotIndex}, VPN=${space?.boundVpnCountry ?: "Chưa gắn"})")
            appendLine("App trong Không gian này: ${apps.size}")
            apps.forEach { item ->
                val activeProf = item.profiles.firstOrNull { it.isActive }
                appendLine("- ${item.app.displayName} (${item.app.packageName}): ${item.profiles.size} hồ sơ, đang bật='${activeProf?.profileName}'")
            }
            appendLine("Trạng thái VPNGate: ${vpn.phase} (${vpn.statusDetail})")
        }

        chatJob?.cancel()
        chatJob = viewModelScope.launch {
            try {
                val activeCustomAgent = selectPreferredActiveAgent(aiAgentDao.getAllAgentsOnce())
                if (activeCustomAgent != null) {
                    val outcome = callCustomChatEndpointWithDiagnostic(
                        agent = activeCustomAgent,
                        userMessage = trimmed,
                        contextSummary = contextSummary
                    )
                    if (!outcome.reply.isNullOrBlank()) {
                        _chatMessages.update { list ->
                            list.map { msg ->
                                if (msg.id == assistantMsgId) {
                                    msg.copy(text = outcome.reply, isStreaming = false)
                                } else msg
                            }
                        }
                        return@launch
                    } else if (!outcome.errorMessage.isNullOrBlank()) {
                        _chatError.value = outcome.errorMessage
                        _chatMessages.update { list ->
                            list.filterNot { it.id == assistantMsgId && it.text.isBlank() }
                        }
                        return@launch
                    }
                }

                geminiRepo.streamArchitectChat(trimmed, contextSummary, activeCustomAgent).collect { accumulated ->
                    _chatMessages.update { list ->
                        list.map { msg ->
                            if (msg.id == assistantMsgId) {
                                msg.copy(text = accumulated, isStreaming = true)
                            } else msg
                        }
                    }
                }
                _chatMessages.update { list ->
                    list.map { msg ->
                        if (msg.id == assistantMsgId) msg.copy(isStreaming = false) else msg
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _chatError.value = e.localizedMessage ?: "Lỗi kết nối trợ lý AI Agent."
                _chatMessages.update { list -> list.filterNot { it.id == assistantMsgId && it.text.isBlank() } }
            } finally {
                _isChatSending.value = false
            }
        }
    }

    fun resetArchitectChat() {
        chatJob?.cancel()
        geminiRepo.resetChat()
        _chatMessages.value = emptyList()
        _chatError.value = null
        _isChatSending.value = false
    }

    fun pingGroqApi(
        overrideApiKey: String? = null,
        keySourceLabel: String = "Env (BuildConfig.GROQ_API_KEY)",
        endpointUrl: String = GroqAgentConfig.GROQ_CHAT_COMPLETIONS_ENDPOINT,
        modelName: String = GroqAgentConfig.GROQ_FAST_TEXT_MODEL
    ) {
        viewModelScope.launch {
            val rawKey = overrideApiKey ?: GroqAgentConfig.readBuildConfigGroqKey()
            val sanitized = GroqAgentConfig.sanitizeApiKey(rawKey)
            _groqDiagnosticState.value = GroqPingDiagnosticResult(
                status = GroqDiagnosticStatus.PINGING,
                envKeyPresent = sanitized.isNotBlank(),
                maskedKeyPreview = GroqDiagnosticClient.maskApiKey(sanitized),
                keySourceLabel = keySourceLabel,
                endpointUrl = endpointUrl,
                modelUsed = modelName,
                statusMessage = "Đang ping tới $endpointUrl..."
            )
            _groqDiagnosticState.value = GroqDiagnosticClient.pingGroqApi(
                rawApiKey = rawKey,
                keySourceLabel = keySourceLabel,
                endpointUrl = endpointUrl,
                modelName = modelName
            )
        }
    }

    fun pingNvidiaApi(
        overrideApiKey: String? = null,
        keySourceLabel: String = "Env (BuildConfig.NVIDIA_API_KEY)",
        endpointUrl: String = GroqAgentConfig.NVIDIA_CHAT_COMPLETIONS_ENDPOINT,
        modelName: String = GroqAgentConfig.NVIDIA_FAST_TEXT_MODEL
    ) {
        pingGroqApi(
            overrideApiKey = overrideApiKey ?: GroqAgentConfig.readBuildConfigNvidiaKey(),
            keySourceLabel = keySourceLabel,
            endpointUrl = endpointUrl,
            modelName = modelName
        )
    }

    fun pingAgent(agent: AiAgentEntity) {
        if (GroqAgentConfig.isGeminiFreeProviderOrEndpoint(agent.provider.ifBlank { agent.agentName }, agent.endpointUrl)) {
            viewModelScope.launch {
                val chosenModel = agent.modelName.ifBlank { GroqAgentConfig.GEMINI_DEFAULT_PRIMARY_MODEL }
                _groqDiagnosticState.value = GroqPingDiagnosticResult(
                    status = GroqDiagnosticStatus.PINGING,
                    envKeyPresent = true,
                    maskedKeyPreview = "App Check (Không cần API Key)",
                    keySourceLabel = "${agent.agentName} • Firebase AI Logic",
                    endpointUrl = GroqAgentConfig.GEMINI_FREE_ENDPOINT,
                    modelUsed = chosenModel,
                    statusMessage = "Đang ping Gemini Free ($chosenModel) qua Firebase AI Logic..."
                )
                _groqDiagnosticState.value = FirebaseGeminiFormAgent.pingGeminiFree(
                    modelHint = chosenModel,
                    agentLabel = agent.agentName.ifBlank { GroqAgentConfig.GEMINI_FREE_PROVIDER_NAME }
                )
            }
            return
        }
        val resolvedEndpoint = GroqAgentConfig.resolveEffectiveEndpoint(agent.provider, agent.endpointUrl)
            .ifBlank { GroqAgentConfig.GROQ_CHAT_COMPLETIONS_ENDPOINT }
        val resolvedKey = GroqAgentConfig.resolveAgentApiKey(agent.provider, resolvedEndpoint, agent.apiKey)
        val modelForPing = when {
            GroqAgentConfig.isGroqProviderOrEndpoint(agent.provider, resolvedEndpoint) ->
                agent.modelName.ifBlank { GroqAgentConfig.GROQ_FAST_TEXT_MODEL }
            GroqAgentConfig.isNvidiaProviderOrEndpoint(agent.provider, resolvedEndpoint) ->
                agent.modelName.ifBlank { GroqAgentConfig.NVIDIA_FAST_TEXT_MODEL }
            else -> GroqAgentConfig.resolveTextModel(resolvedEndpoint, agent.modelName)
        }
        pingGroqApi(
            overrideApiKey = resolvedKey,
            keySourceLabel = "Agent: ${agent.agentName} (${agent.provider})",
            endpointUrl = resolvedEndpoint,
            modelName = modelForPing
        )
    }

    fun saveAndPingQuickGroqKey(rawApiKey: String) {
        viewModelScope.launch {
            val trimmed = rawApiKey.trim()
            val sanitized = GroqAgentConfig.sanitizeApiKey(trimmed)
            val isNvidiaKey = sanitized.startsWith("nvapi-", ignoreCase = true) ||
                trimmed.equals("NVIDIA_API_KEY", ignoreCase = true)
            if (sanitized.isBlank()) {
                _groqDiagnosticState.value = GroqDiagnosticClient.pingGroqApi(
                    rawApiKey = trimmed,
                    keySourceLabel = if (isNvidiaKey) "Quick NVIDIA Key Input" else "Quick Key Input",
                    endpointUrl = if (isNvidiaKey) GroqAgentConfig.NVIDIA_CHAT_COMPLETIONS_ENDPOINT else GroqAgentConfig.GROQ_CHAT_COMPLETIONS_ENDPOINT,
                    modelName = if (isNvidiaKey) GroqAgentConfig.NVIDIA_FAST_TEXT_MODEL else GroqAgentConfig.GROQ_FAST_TEXT_MODEL
                )
                _statusBanner.value = if (isNvidiaKey) {
                    "Vui lòng nhập chuỗi NVIDIA API Key hợp lệ (VD: nvapi-...), không nhập tên biến NVIDIA_API_KEY."
                } else {
                    "Vui lòng nhập chuỗi API Key hợp lệ (gsk_... hoặc nvapi-...), không nhập tên biến."
                }
                return@launch
            }
            val existingAll = aiAgentDao.getAllAgentsOnce()
            val target = if (isNvidiaKey) {
                existingAll.firstOrNull { it.agentId == GroqAgentConfig.NVIDIA_AGENT_ID }
                    ?: existingAll.firstOrNull { GroqAgentConfig.isNvidiaProviderOrEndpoint(it.provider, it.endpointUrl) }
                    ?: AiAgentEntity(
                        agentId = GroqAgentConfig.NVIDIA_AGENT_ID,
                        agentName = "NVIDIA NIM Vision Agent",
                        roleDescription = "NVIDIA NIM API (nvapi-...) • Llama 3.2 Vision 90B, DeepSeek R1 & Tự điền Form",
                        provider = GroqAgentConfig.NVIDIA_PROVIDER_NAME,
                        apiKey = sanitized,
                        endpointUrl = GroqAgentConfig.NVIDIA_CHAT_COMPLETIONS_ENDPOINT,
                        modelName = GroqAgentConfig.NVIDIA_DEFAULT_VISION_MODEL,
                        systemPrompt = "Bạn là AI Agent NVIDIA NIM hỗ trợ phân tích màn hình, giải CAPTCHA, tự động điền biểu mẫu và trợ lý kỹ thuật chính xác.",
                        isActive = true,
                        isAutoFillAssigned = false
                    )
            } else {
                existingAll.firstOrNull { it.agentId == GroqAgentConfig.DEFAULT_AGENT_ID }
                    ?: existingAll.firstOrNull { GroqAgentConfig.isGroqProviderOrEndpoint(it.provider, it.endpointUrl) }
                    ?: AiAgentEntity(
                        agentId = GroqAgentConfig.DEFAULT_AGENT_ID,
                        agentName = "Groq Llama 4 Scout Agent",
                        roleDescription = "AI Agent siêu tốc • Vision CAPTCHA, kéo thả, tự điền & trợ lý chat",
                        provider = GroqAgentConfig.GROQ_PROVIDER_NAME,
                        apiKey = sanitized,
                        endpointUrl = GroqAgentConfig.GROQ_CHAT_COMPLETIONS_ENDPOINT,
                        modelName = GroqAgentConfig.GROQ_DEFAULT_VISION_MODEL,
                        systemPrompt = "Bạn là AI Agent Groq siêu tốc hỗ trợ phân tích UI, giải CAPTCHA, tự động điền và điều phối tài khoản an toàn.",
                        isActive = true,
                        isAutoFillAssigned = true
                    )
            }
            val currentAutoFill = AutoFillPolicyHelper.selectAutoFillAgent(existingAll)
            val currentAutoFillHas3pKey = currentAutoFill != null &&
                !GroqAgentConfig.isGeminiFreeProviderOrEndpoint(currentAutoFill.provider, currentAutoFill.endpointUrl) &&
                GroqAgentConfig.resolveAgentApiKey(
                    currentAutoFill.provider,
                    GroqAgentConfig.resolveEffectiveEndpoint(currentAutoFill.provider, currentAutoFill.endpointUrl),
                    currentAutoFill.apiKey
                ).isNotBlank()
            val shouldBeAutoFill = target.isAutoFillAssigned || !currentAutoFillHas3pKey

            val defaultEndpoint = if (isNvidiaKey) GroqAgentConfig.NVIDIA_CHAT_COMPLETIONS_ENDPOINT else GroqAgentConfig.GROQ_CHAT_COMPLETIONS_ENDPOINT
            val defaultModel = if (isNvidiaKey) GroqAgentConfig.NVIDIA_DEFAULT_VISION_MODEL else GroqAgentConfig.GROQ_DEFAULT_VISION_MODEL
            val updated = target.copy(
                apiKey = sanitized,
                endpointUrl = target.endpointUrl.ifBlank { defaultEndpoint },
                modelName = target.modelName.ifBlank { defaultModel },
                isActive = true,
                isAutoFillAssigned = shouldBeAutoFill
            )
            if (shouldBeAutoFill) {
                aiAgentDao.upsertAutoFillAgentExclusive(updated)
            } else {
                aiAgentDao.upsertAgent(updated)
            }
            _statusBanner.value = "Đã lưu API Key cho '${updated.agentName}' và đang ping kiểm tra..."
            pingAgent(updated)
        }
    }

    // --- Autonomous Multi-Space & Task AI Agent ---

    fun resetAiAgentState() {
        agentJob?.cancel()
        _aiAgentState.value = AiAgentUiState.Idle
    }

    fun runAiAgentDirective(
        directive: String,
        autoSwitchToFirstCreated: Boolean = true
    ) {
        val trimmed = directive.trim()
        if (trimmed.isEmpty()) {
            _statusBanner.value = "Vui lòng nhập chỉ thị cho AI Agent."
            return
        }

        agentJob?.cancel()
        agentJob = viewModelScope.launch {
            _aiAgentState.value = AiAgentUiState.Planning(trimmed)
            val existingSpacesSnapshot = spaceDao.getAllSpacesOnce()
            val availableCountries = vpnServers.value
                .map { it.countryShort.uppercase() }
                .filter { it.isNotBlank() }
                .distinct()

            val plan: AgentDirectivePlan = try {
                val activeAgent = selectPreferredActiveAgent(aiAgentDao.getAllAgentsOnce())
                geminiRepo.planMultiSpaceAgentDirective(
                    directive = trimmed,
                    existingSpacesCount = existingSpacesSnapshot.size,
                    installedApps = _installedDeviceApps.value,
                    availableCountries = availableCountries,
                    activeAgent = activeAgent
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI Agent directive failed", e)
                _aiAgentState.value = AiAgentUiState.Error(
                    e.localizedMessage ?: "AI Agent không thể phân tích chỉ thị. Kiểm tra kết nối mạng và thử lại."
                )
                return@launch
            }

            try {
                val occupiedIps = existingSpacesSnapshot.mapNotNull { it.boundVpnIp }.toMutableSet()
                val baseCount = existingSpacesSnapshot.size
                val vpnPool = vpnServers.value
                val installedPool = _installedDeviceApps.value
                val logs = mutableListOf<String>()

                var firstCreatedSpaceId: String? = null
                var totalAppsCreated = 0
                var totalTasksCreated = 0

                plan.spaces.forEachIndexed { idx, spacePlan ->
                    _aiAgentState.value = AiAgentUiState.Executing(
                        summary = plan.directiveSummary,
                        completedSpaces = idx,
                        totalSpaces = plan.spaces.size,
                        currentStep = "Đang khởi tạo '${spacePlan.spaceName}'...",
                        logs = logs.toList()
                    )

                    val createdResult = materializeAgentSpace(
                        spacePlan = spacePlan,
                        spaceOrderIndex = baseCount + idx,
                        occupiedIps = occupiedIps,
                        vpnPool = vpnPool,
                        installedPool = installedPool
                    )

                    if (firstCreatedSpaceId == null) {
                        firstCreatedSpaceId = createdResult.space.spaceId
                    }
                    totalAppsCreated += createdResult.appsCreated
                    totalTasksCreated += createdResult.tasksCreated
                    logs.addAll(createdResult.logs)
                }

                if (autoSwitchToFirstCreated && firstCreatedSpaceId != null) {
                    spaceDao.switchActiveSpaceAtomically(firstCreatedSpaceId!!)
                }
                refreshHardwareTelemetry()

                _aiAgentState.value = AiAgentUiState.Completed(
                    summary = plan.directiveSummary,
                    spacesCreated = plan.spaces.size,
                    appsCreated = totalAppsCreated,
                    tasksCreated = totalTasksCreated,
                    firstCreatedSpaceId = firstCreatedSpaceId,
                    logs = logs.toList()
                )
                _statusBanner.value = "AI Agent đã tạo ${plan.spaces.size} không gian, $totalAppsCreated ứng dụng & $totalTasksCreated tác vụ."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI Agent materialization failed", e)
                _aiAgentState.value = AiAgentUiState.Error(
                    e.localizedMessage ?: "Lỗi khi khởi tạo Không gian & Tác vụ từ kế hoạch AI."
                )
            }
        }
    }

    private data class MaterializedSpaceResult(
        val space: VirtualSpaceEntity,
        val appsCreated: Int,
        val tasksCreated: Int,
        val logs: List<String>
    )

    private suspend fun materializeAgentSpace(
        spacePlan: AgentSpacePlan,
        spaceOrderIndex: Int,
        occupiedIps: MutableSet<String>,
        vpnPool: List<VpnServerEntity>,
        installedPool: List<InstalledAppInfo>
    ): MaterializedSpaceResult {
        val logs = mutableListOf<String>()
        val spaceId = "space_${UUID.randomUUID().toString().take(8)}"
        partitionManager.createSpacePartitionRoot(spaceId)

        val receipt = isolatedBridge.provisionInIsolatedProcess(
            packageName = getApplication<Application>().packageName,
            appId = spaceId,
            profileId = "agent_space_init",
            signingDigest = ""
        )
        _lastIsolatedReceipt.value = receipt

        val existingSpaces = spaceDao.getAllSpacesOnce()
        val slotIndex = pickLeastUsedSlotIndex(existingSpaces)
        val countryPref = spacePlan.preferredCountryCode
            .trim()
            .takeIf { it.isNotBlank() && !it.equals("AUTO", ignoreCase = true) }
        val matchedServer = pickUnassignedVpnServer(
            pool = vpnPool,
            occupiedIps = occupiedIps,
            preferredCountryCode = countryPref
        )
        if (matchedServer != null) {
            occupiedIps += matchedServer.ip
        }

        val spacePreset = UserAgentPreset.fromNameOrDefault(spacePlan.devicePreset)
        val accentHex = GeminiSecurityRepository.accentColorHexForName(spacePlan.accentColorName, spaceOrderIndex)
        val newSpace = VirtualSpaceEntity(
            spaceId = spaceId,
            spaceName = spacePlan.spaceName,
            subtitle = spacePlan.subtitle.ifBlank {
                "AI Agent • :prism_clone_$slotIndex • ${spacePreset.brand} ${spacePreset.modelCode}"
            },
            accentHex = accentHex,
            processSlotIndex = slotIndex,
            isolatedProcessPid = receipt.isolatedPid,
            isOsIsolatedVerified = receipt.isOsIsolated,
            isolatedToken = receipt.isolatedToken,
            autoConnectVpn = true,
            boundVpnIp = matchedServer?.ip,
            boundVpnCountry = matchedServer?.countryLong,
            boundVpnCountryShort = matchedServer?.countryShort,
            boundVpnHost = matchedServer?.hostName,
            boundVpnPort = matchedServer?.ovpnPort,
            boundVpnProto = matchedServer?.ovpnProto,
            blockThirdPartyCookies = spacePlan.blockThirdPartyCookies,
            blockWebRtcLeak = spacePlan.blockWebRtcLeak,
            dnsShieldEnabled = spacePlan.dnsShieldEnabled,
            fingerprintShieldEnabled = spacePlan.fingerprintShieldEnabled,
            preferredDevicePreset = spacePreset.name,
            isActive = false,
            spaceBytes = partitionManager.calculateSpaceBytes(spaceId)
        )
        spaceDao.insertSpace(newSpace)

        val vpnSummary = matchedServer?.let { " • IP ${it.ip} (${it.countryShort})" } ?: ""
        logs += "• Tạo '${newSpace.spaceName}' (:prism_clone_$slotIndex • ${spacePreset.modelCode}$vpnSummary)"

        var appsCreated = 0
        for (appPlan in spacePlan.appsToClone) {
            val createdApp = cloneAppPlanIntoSpace(
                space = newSpace,
                appPlan = appPlan,
                spacePreset = spacePreset,
                installedPool = installedPool
            )
            appsCreated++
            logs += "  + Nhân bản ${createdApp.displayName} (${appPlan.profileName})"
        }

        val taskEntities = spacePlan.tasks.mapIndexed { tIdx, taskPlan ->
            SpaceTaskEntity(
                taskId = "task_${UUID.randomUUID().toString().take(8)}_$tIdx",
                spaceId = spaceId,
                title = taskPlan.title,
                description = taskPlan.description,
                taskType = taskPlan.taskType,
                targetAppName = taskPlan.targetAppName,
                targetPackageName = taskPlan.targetPackageName,
                targetLaunchUrl = taskPlan.targetLaunchUrl?.let { ShieldInjectionEngine.sanitizeLaunchUrl(it) },
                status = "PENDING",
                priority = taskPlan.priority.coerceIn(1, 3),
                isAutoExecutable = taskPlan.taskType != "CUSTOM_NOTE",
                createdByAgent = true
            )
        }
        if (taskEntities.isNotEmpty()) {
            spaceTaskDao.insertAll(taskEntities)
            logs += "  ✓ Đã lập ${taskEntities.size} tác vụ trong '${newSpace.spaceName}'"
        }

        val updatedSpaceBytes = partitionManager.calculateSpaceBytes(spaceId)
        spaceDao.updateSpaceBytes(spaceId, updatedSpaceBytes)

        return MaterializedSpaceResult(
            space = newSpace,
            appsCreated = appsCreated,
            tasksCreated = taskEntities.size,
            logs = logs
        )
    }

    private suspend fun cloneAppPlanIntoSpace(
        space: VirtualSpaceEntity,
        appPlan: AgentAppClonePlan,
        spacePreset: UserAgentPreset,
        installedPool: List<InstalledAppInfo>
    ): ClonedAppEntity {
        val installedMatch = installedPool.firstOrNull {
            it.packageName.equals(appPlan.packageName, ignoreCase = true) ||
                it.appName.equals(appPlan.appName, ignoreCase = true)
        }
        val blueprintMatch = SocialBlueprintCatalog.presets.firstOrNull {
            it.packageName.equals(appPlan.packageName, ignoreCase = true) ||
                it.name.equals(appPlan.appName, ignoreCase = true)
        }

        val resolvedPackage = installedMatch?.packageName
            ?: blueprintMatch?.packageName
            ?: appPlan.packageName.ifBlank { "com.prismvault.sandbox" }
        val resolvedName = installedMatch?.appName
            ?: appPlan.appName.ifBlank { blueprintMatch?.name ?: "Social Sandbox" }
        val resolvedUrl = ShieldInjectionEngine.sanitizeLaunchUrl(
            appPlan.launchUrl.ifBlank {
                installedMatch?.fallbackWebUrl ?: blueprintMatch?.launchUrl ?: ShieldInjectionEngine.DEFAULT_FALLBACK_URL
            }
        )
        val resolvedAccent = installedMatch?.accentHex ?: blueprintMatch?.accentHex ?: space.accentHex

        val appId = "app_${UUID.randomUUID().toString().take(8)}"
        val profileId = "prof_${UUID.randomUUID().toString().take(8)}"

        val receipt = isolatedBridge.provisionInIsolatedProcess(
            packageName = resolvedPackage,
            appId = appId,
            profileId = profileId,
            signingDigest = installedMatch?.signingDigestShort.orEmpty()
        )
        val partitionRoot = partitionManager.createAppPartitionRoot(appId)
        val iconPath = if (installedMatch?.iconBitmap != null) {
            appScanner.saveIconBitmap(File(partitionRoot, "app_icon.png"), installedMatch.iconBitmap)
        } else ""

        val profilePreset = if (appPlan.useDesktopMode) {
            UserAgentPreset.DESKTOP_LINUX_ISOLATED
        } else {
            spacePreset
        }
        val slug = resolvedName.lowercase().replace(Regex("[^a-z0-9]"), "").take(8).ifBlank { "agent" }

        val initialProfile = buildProfileEntity(
            appId = appId,
            profileId = profileId,
            profileName = appPlan.profileName.ifBlank { "Tài khoản Chính" },
            aliasHandle = "@${slug}_ai",
            categoryLabel = appPlan.categoryLabel.ifBlank { "Công việc" },
            userAgentPreset = profilePreset,
            avatarColorHex = resolvedAccent,
            isActive = true,
            blockThirdPartyCookies = space.blockThirdPartyCookies,
            blockWebRtcLeak = space.blockWebRtcLeak,
            dnsShieldEnabled = space.dnsShieldEnabled,
            fingerprintShieldEnabled = space.fingerprintShieldEnabled,
            notes = "Khởi tạo bởi AI Agent"
        ).copy(
            boundVpnIp = space.boundVpnIp,
            boundVpnCountry = space.boundVpnCountry,
            boundVpnCountryShort = space.boundVpnCountryShort,
            boundVpnHost = space.boundVpnHost,
            boundVpnPort = space.boundVpnPort,
            boundVpnProto = space.boundVpnProto
        )

        val bytes = partitionManager.initializeProfilePartition(
            appId = appId,
            profileId = profileId,
            profileName = initialProfile.profileName,
            launchUrl = resolvedUrl
        )
        val cacheSize = partitionManager.calculateProfileCacheBytes(appId, profileId)

        val appEntity = ClonedAppEntity(
            appId = appId,
            spaceId = space.spaceId,
            blueprintKey = blueprintMatch?.key ?: resolvedPackage,
            displayName = resolvedName,
            packageName = resolvedPackage,
            launchUrl = resolvedUrl,
            versionName = installedMatch?.versionName.orEmpty(),
            apkSizeBytes = installedMatch?.apkSizeBytes ?: 0L,
            iconPath = iconPath,
            accentHex = resolvedAccent,
            partitionRootPath = partitionRoot,
            isolatedSlotIndex = space.processSlotIndex,
            isolatedProcessPid = receipt.isolatedPid,
            isOsIsolatedVerified = receipt.isOsIsolated,
            signingDigestShort = installedMatch?.signingDigestShort.orEmpty(),
            isolatedToken = receipt.isolatedToken,
            activeProfileId = profileId
        )

        appDao.insertAppWithProfile(
            profileDao = profileDao,
            app = appEntity,
            profile = initialProfile.copy(partitionBytes = bytes, cacheBytes = cacheSize)
        )
        installedMatch?.iconBitmap?.let { bmp ->
            _clonedAppIcons.update { it + (appId to bmp) }
        }
        return appEntity
    }

    fun addManualTaskToActiveSpace(
        title: String,
        description: String,
        taskType: String,
        priority: Int = 1
    ) {
        viewModelScope.launch {
            val space = activeSpace.value ?: return@launch
            val cleanTitle = title.trim()
            if (cleanTitle.isEmpty()) return@launch
            val task = SpaceTaskEntity(
                taskId = "task_${UUID.randomUUID().toString().take(8)}",
                spaceId = space.spaceId,
                title = cleanTitle,
                description = description.trim(),
                taskType = taskType,
                status = "PENDING",
                priority = priority.coerceIn(1, 3),
                isAutoExecutable = taskType != "CUSTOM_NOTE",
                createdByAgent = false
            )
            spaceTaskDao.insertTask(task)
            _statusBanner.value = "Đã thêm tác vụ '$cleanTitle' vào '${space.spaceName}'."
        }
    }

    fun toggleSpaceTaskDone(task: SpaceTaskEntity) {
        viewModelScope.launch {
            val isDone = task.status == "DONE"
            val nextStatus = if (isDone) "PENDING" else "DONE"
            val summary = if (nextStatus == "DONE") "Đánh dấu hoàn thành thủ công" else ""
            spaceTaskDao.updateTaskStatus(
                taskId = task.taskId,
                status = nextStatus,
                summary = summary,
                completedAt = if (nextStatus == "DONE") System.currentTimeMillis() else null
            )
        }
    }

    fun deleteSpaceTask(taskId: String) {
        viewModelScope.launch {
            spaceTaskDao.deleteTaskById(taskId)
        }
    }

    fun executeSpaceTask(
        task: SpaceTaskEntity,
        callerContext: Context,
        onRequestVpnConsent: (VirtualSpaceEntity) -> Unit
    ) {
        viewModelScope.launch {
            val summary = performSingleSpaceTaskExecution(
                task = task,
                callerContext = callerContext,
                allowLaunchActivity = true,
                onRequestVpnConsent = onRequestVpnConsent
            )
            _statusBanner.value = summary
        }
    }

    fun executeAllAutoTasksInActiveSpace(
        callerContext: Context,
        onRequestVpnConsent: (VirtualSpaceEntity) -> Unit
    ) {
        viewModelScope.launch {
            val space = activeSpace.value ?: return@launch
            val pendingTasks = spaceTaskDao.getTasksForSpaceOnce(space.spaceId)
                .filter { it.status != "DONE" }
            if (pendingTasks.isEmpty()) {
                _statusBanner.value = "Tất cả tác vụ trong '${space.spaceName}' đã hoàn thành."
                return@launch
            }

            // Execute non-UI-jumping tasks first; launch at most one isolated container last
            val ordered = pendingTasks.sortedBy { it.taskType == "LAUNCH_ISOLATED" }
            var completedCount = 0
            var launchedSandbox = false

            for (task in ordered) {
                val isLaunch = task.taskType == "LAUNCH_ISOLATED"
                if (isLaunch && launchedSandbox) {
                    continue
                }
                performSingleSpaceTaskExecution(
                    task = task,
                    callerContext = callerContext,
                    allowLaunchActivity = !launchedSandbox,
                    onRequestVpnConsent = onRequestVpnConsent
                )
                if (isLaunch) launchedSandbox = true
                completedCount++
            }
            _statusBanner.value = "Đã tự động thực thi $completedCount tác vụ trong '${space.spaceName}'."
        }
    }

    private suspend fun performSingleSpaceTaskExecution(
        task: SpaceTaskEntity,
        callerContext: Context,
        allowLaunchActivity: Boolean,
        onRequestVpnConsent: (VirtualSpaceEntity) -> Unit
    ): String {
        val space = spaceDao.getSpaceById(task.spaceId)
        if (space == null) {
            spaceTaskDao.updateTaskStatus(task.taskId, "FAILED", "Không tìm thấy Không gian.", null)
            return "Không tìm thấy Không gian cho tác vụ '${task.title}'."
        }

        spaceTaskDao.updateTaskStatus(task.taskId, "RUNNING", "Đang thực thi...", null)

        val summary: String = when (task.taskType) {
            "CONFIGURE_SHIELD" -> {
                spaceDao.updateSpaceDeviceAndShield(
                    spaceId = space.spaceId,
                    devicePreset = space.preferredDevicePreset,
                    blockThirdPartyCookies = true,
                    blockWebRtcLeak = true,
                    dnsShieldEnabled = true,
                    fingerprintShieldEnabled = true
                )
                val appsInSpace = appDao.getAppsInSpaceOnce(space.spaceId)
                for (app in appsInSpace) {
                    val profiles = profileDao.getProfilesForAppOnce(app.appId)
                    for (profile in profiles) {
                        profileDao.updateProfile(
                            profile.copy(
                                blockThirdPartyCookies = true,
                                blockWebRtcLeak = true,
                                dnsShieldEnabled = true,
                                fingerprintShieldEnabled = true
                            )
                        )
                    }
                }
                "Đã kích hoạt 4 lớp Shield bảo mật cho '${space.spaceName}'"
            }
            "ROTATE_DEVICE" -> {
                val nextPreset = UserAgentPreset.smartNextAndroidFlagship(
                    currentName = space.preferredDevicePreset,
                    seedKey = "${space.spaceId}_${task.taskId}"
                )
                spaceDao.updateSpaceDeviceAndShield(
                    spaceId = space.spaceId,
                    devicePreset = nextPreset.name,
                    blockThirdPartyCookies = space.blockThirdPartyCookies,
                    blockWebRtcLeak = space.blockWebRtcLeak,
                    dnsShieldEnabled = space.dnsShieldEnabled,
                    fingerprintShieldEnabled = space.fingerprintShieldEnabled
                )
                val appsInSpace = appDao.getAppsInSpaceOnce(space.spaceId)
                for (app in appsInSpace) {
                    val profiles = profileDao.getProfilesForAppOnce(app.appId)
                    for (profile in profiles) {
                        if (profile.userAgentPreset != UserAgentPreset.DESKTOP_LINUX_ISOLATED.name) {
                            profileDao.updateProfile(profile.copy(userAgentPreset = nextPreset.name))
                        }
                    }
                }
                "Đã xoay định danh sang ${nextPreset.label}"
            }
            "CLEAR_CACHE" -> {
                val appsInSpace = appDao.getAppsInSpaceOnce(space.spaceId)
                var freedTotal = 0L
                for (app in appsInSpace) {
                    val profiles = profileDao.getProfilesForAppOnce(app.appId)
                    for (prof in profiles) {
                        freedTotal += partitionManager.clearProfileCachePreservingSessions(app.appId, prof.profileId)
                        val remaining = partitionManager.calculateProfileCacheBytes(app.appId, prof.profileId)
                        profileDao.updateCacheBytes(prof.profileId, remaining)
                    }
                }
                refreshHardwareTelemetry()
                "Đã dọn ${formatBytesCompact(freedTotal)} cache mà vẫn giữ phiên đăng nhập"
            }
            "BIND_CONNECT_VPN" -> {
                val allSpaces = spaceDao.getAllSpacesOnce()
                val occupiedByOthers = allSpaces
                    .filter { it.spaceId != space.spaceId }
                    .mapNotNull { it.boundVpnIp }
                    .toSet()
                val currentIp = space.boundVpnIp
                val targetSpace = if (!currentIp.isNullOrBlank() && !occupiedByOthers.contains(currentIp)) {
                    space
                } else {
                    val picked = pickUnassignedVpnServer(
                        pool = vpnServers.value,
                        occupiedIps = occupiedByOthers,
                        preferredCountryCode = space.boundVpnCountryShort
                    )
                    if (picked != null) {
                        spaceDao.bindVpnToSpace(
                            spaceId = space.spaceId,
                            ip = picked.ip,
                            country = picked.countryLong,
                            countryShort = picked.countryShort,
                            host = picked.hostName,
                            port = picked.ovpnPort,
                            proto = picked.ovpnProto
                        )
                        propagateFixedIpToUnboundAppsInSpace(space.spaceId, picked)
                        space.copy(
                            boundVpnIp = picked.ip,
                            boundVpnCountry = picked.countryLong,
                            boundVpnCountryShort = picked.countryShort,
                            boundVpnHost = picked.hostName,
                            boundVpnPort = picked.ovpnPort,
                            boundVpnProto = picked.ovpnProto
                        )
                    } else space
                }
                if (!targetSpace.boundVpnIp.isNullOrBlank()) {
                    onRequestVpnConsent(targetSpace)
                    "Đang định tuyến VPN ${targetSpace.boundVpnIp} (${targetSpace.boundVpnCountryShort ?: "VPN"})"
                } else {
                    "Chưa có máy chủ VPNGate khả dụng để kết nối"
                }
            }
            "LAUNCH_ISOLATED" -> {
                val appsInSpace = appDao.getAppsInSpaceOnce(space.spaceId)
                val targetApp = appsInSpace.firstOrNull { app ->
                    (!task.targetPackageName.isNullOrBlank() && app.packageName.equals(task.targetPackageName, ignoreCase = true)) ||
                        (!task.targetAppName.isNullOrBlank() && app.displayName.contains(task.targetAppName, ignoreCase = true))
                } ?: appsInSpace.firstOrNull()
                val resolvedApp = targetApp ?: cloneAppPlanIntoSpace(
                    space = space,
                    appPlan = AgentAppClonePlan(
                        appName = task.targetAppName ?: "Social Sandbox",
                        packageName = task.targetPackageName ?: "com.prismvault.sandbox",
                        launchUrl = task.targetLaunchUrl ?: ShieldInjectionEngine.DEFAULT_FALLBACK_URL,
                        profileName = "Tài khoản Chính",
                        categoryLabel = "Công việc",
                        useDesktopMode = false
                    ),
                    spacePreset = UserAgentPreset.fromNameOrDefault(space.preferredDevicePreset),
                    installedPool = _installedDeviceApps.value
                )
                val profiles = profileDao.getProfilesForAppOnce(resolvedApp.appId)
                val activeProfile = profiles.firstOrNull { it.isActive } ?: profiles.firstOrNull()
                if (activeProfile != null && allowLaunchActivity) {
                    val freshAgents = aiAgentDao.getAllAgentsOnce()
                    val activePool = freshAgents.filter { it.isActive }
                    val activeAgent = AutoFillPolicyHelper.selectAutoFillAgent(freshAgents)
                        ?: selectPreferredActiveAgent(freshAgents)
                    val slot = isolatedBridge.launchIsolatedContainerActivity(
                        app = resolvedApp.copy(isolatedSlotIndex = space.processSlotIndex),
                        profile = activeProfile,
                        vpnCountry = activeProfile.boundVpnCountry ?: space.boundVpnCountry,
                        vpnIp = activeProfile.boundVpnIp ?: space.boundVpnIp,
                        activeAiAgent = activeAgent,
                        activeAiAgentPool = activePool,
                        callerContext = callerContext
                    )
                    "Đã mở '${resolvedApp.displayName}' trong tiến trình :prism_clone_$slot"
                } else {
                    "Đã chuẩn bị sẵn '${resolvedApp.displayName}' trong Không gian"
                }
            }
            else -> {
                "Đã đánh dấu hoàn thành tác vụ '${task.title}'"
            }
        }

        spaceTaskDao.updateTaskStatus(
            taskId = task.taskId,
            status = "DONE",
            summary = summary,
            completedAt = System.currentTimeMillis()
        )
        return summary
    }

    // --- Unified Facebook Accounts Manager (Import / Export Uid|password|email|2FA|cookie|cấu hình) ---

    fun createOrSaveFacebookAccount(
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
    ) {
        viewModelScope.launch {
            val resolvedSpace = spaceDao.getSpaceById(targetSpaceId)
                ?: activeSpace.value
                ?: spaceDao.getAllSpacesOnce().firstOrNull()
                ?: return@launch

            val cleanUid = uid.trim().ifBlank { FacebookAccountCodec.extractCUserFromCookie(cookieString) }
            val cleanCookie = cookieString.trim()
            val cleanLabel = displayName.trim().ifBlank {
                if (cleanUid.isNotBlank()) "FB $cleanUid"
                else if (email.isNotBlank()) "FB ${email.substringBefore('@')}"
                else "Tài khoản Facebook"
            }
            val parsedHint = FacebookAccountCodec.parseConfigSpec(configSpec)

            if (!existingAppId.isNullOrBlank() && !existingProfileId.isNullOrBlank()) {
                val profile = profileDao.getProfileById(existingProfileId)
                if (profile != null) {
                    val updatedPreset = parsedHint.devicePreset?.name ?: profile.userAgentPreset
                    profileDao.updateProfile(
                        profile.copy(
                            profileName = cleanLabel,
                            userAgentPreset = updatedPreset,
                            blockThirdPartyCookies = parsedHint.shieldEnabled,
                            blockWebRtcLeak = parsedHint.shieldEnabled,
                            dnsShieldEnabled = parsedHint.shieldEnabled,
                            fingerprintShieldEnabled = parsedHint.shieldEnabled
                        )
                    )
                }
                val bytes = partitionManager.writeRawCookiesToPartition(
                    appId = existingAppId,
                    profileId = existingProfileId,
                    targetUrl = "https://m.facebook.com",
                    rawCookieString = cleanCookie
                )
                profileDao.updatePartitionBytes(existingProfileId, bytes)
                if (cleanCookie.isNotBlank()) {
                    _liveProfileCookies.update { it + (existingProfileId to cleanCookie) }
                } else {
                    _liveProfileCookies.update { it - existingProfileId }
                }

                val entity = FacebookAccountEntity(
                    accountId = existingAccountId ?: "acc_$existingProfileId",
                    spaceId = resolvedSpace.spaceId,
                    appId = existingAppId,
                    profileId = existingProfileId,
                    uid = cleanUid,
                    password = password.trim(),
                    email = email.trim(),
                    twoFactorSecret = twoFactorSecret.trim(),
                    cookieString = cleanCookie,
                    configSpec = configSpec.trim(),
                    displayName = cleanLabel,
                    status = status,
                    updatedAt = System.currentTimeMillis()
                )
                facebookAccountDao.insertAccount(entity)
                refreshHardwareTelemetry()
                _statusBanner.value = "Đã cập nhật tài khoản '$cleanLabel'."
            } else {
                val created = provisionFacebookProfileInSpace(
                    space = resolvedSpace,
                    profileLabel = cleanLabel,
                    uid = cleanUid,
                    password = password.trim(),
                    email = email.trim(),
                    twoFactorSecret = twoFactorSecret.trim(),
                    cookieString = cleanCookie,
                    configSpec = configSpec.trim(),
                    status = status
                )
                refreshHardwareTelemetry()
                _statusBanner.value = "Đã tạo & lưu '${created.displayName}' trong '${resolvedSpace.spaceName}'."
            }
        }
    }

    fun importFacebookAccountsText(
        rawText: String,
        targetSpaceId: String?,
        createSeparateSpacePerAccount: Boolean = false
    ) {
        viewModelScope.launch {
            val parseResult = FacebookAccountCodec.parseImportBlock(rawText)
            if (parseResult.accounts.isEmpty()) {
                _statusBanner.value = "Không tìm thấy dòng hợp lệ theo định dạng Uid|password|email|2FA|cookie|cấu hình."
                return@launch
            }

            val existingSpaces = spaceDao.getAllSpacesOnce().toMutableList()
            val occupiedIps = existingSpaces.mapNotNull { it.boundVpnIp }.toMutableSet()
            val vpnPool = vpnServers.value
            val fallbackSpace = targetSpaceId?.let { id -> existingSpaces.firstOrNull { it.spaceId == id } }
                ?: activeSpace.value
                ?: existingSpaces.firstOrNull()

            var importedCount = 0
            parseResult.accounts.forEachIndexed { idx, line ->
                val hint = FacebookAccountCodec.parseConfigSpec(line.configSpec)
                val targetSpace = when {
                    createSeparateSpacePerAccount -> {
                        createSpaceForImportedAccount(
                            index = existingSpaces.size + idx,
                            preferredName = hint.spaceName ?: "FB Space ${line.uid.takeLast(4).ifBlank { (idx + 1).toString() }}",
                            preferredCountry = hint.countryCode,
                            preferredPreset = hint.devicePreset,
                            shieldEnabled = hint.shieldEnabled,
                            occupiedIps = occupiedIps,
                            vpnPool = vpnPool
                        ).also { existingSpaces += it }
                    }
                    !hint.spaceName.isNullOrBlank() -> {
                        existingSpaces.firstOrNull { it.spaceName.equals(hint.spaceName, ignoreCase = true) }
                            ?: fallbackSpace
                            ?: createSpaceForImportedAccount(
                                index = existingSpaces.size + idx,
                                preferredName = hint.spaceName,
                                preferredCountry = hint.countryCode,
                                preferredPreset = hint.devicePreset,
                                shieldEnabled = hint.shieldEnabled,
                                occupiedIps = occupiedIps,
                                vpnPool = vpnPool
                            ).also { existingSpaces += it }
                    }
                    else -> {
                        fallbackSpace ?: createSpaceForImportedAccount(
                            index = existingSpaces.size + idx,
                            preferredName = "Không gian Facebook",
                            preferredCountry = hint.countryCode,
                            preferredPreset = hint.devicePreset,
                            shieldEnabled = hint.shieldEnabled,
                            occupiedIps = occupiedIps,
                            vpnPool = vpnPool
                        ).also { existingSpaces += it }
                    }
                }

                val label = when {
                    line.uid.isNotBlank() -> "FB ${line.uid}"
                    line.email.isNotBlank() -> "FB ${line.email.substringBefore('@')}"
                    else -> "FB Nhập #${idx + 1}"
                }

                provisionFacebookProfileInSpace(
                    space = targetSpace,
                    profileLabel = label,
                    uid = line.uid,
                    password = line.password,
                    email = line.email,
                    twoFactorSecret = line.twoFactorSecret,
                    cookieString = line.cookieString,
                    configSpec = line.configSpec,
                    status = if (line.cookieString.isNotBlank()) "LIVE" else "NEW"
                )
                importedCount++
            }

            refreshHardwareTelemetry()
            val skippedNote = if (parseResult.skippedLines > 0) " (bỏ qua ${parseResult.skippedLines} dòng lỗi)" else ""
            _statusBanner.value = "Đã nhập $importedCount tài khoản Facebook$skippedNote."
        }
    }

    private suspend fun createSpaceForImportedAccount(
        index: Int,
        preferredName: String,
        preferredCountry: String?,
        preferredPreset: UserAgentPreset?,
        shieldEnabled: Boolean,
        occupiedIps: MutableSet<String>,
        vpnPool: List<VpnServerEntity>
    ): VirtualSpaceEntity {
        val spaceId = "space_${UUID.randomUUID().toString().take(8)}"
        partitionManager.createSpacePartitionRoot(spaceId)
        val receipt = isolatedBridge.provisionInIsolatedProcess(
            packageName = getApplication<Application>().packageName,
            appId = spaceId,
            profileId = "fb_import_space",
            signingDigest = ""
        )
        val existingSpaces = spaceDao.getAllSpacesOnce()
        val slotIndex = pickLeastUsedSlotIndex(existingSpaces)
        val matchedServer = pickUnassignedVpnServer(
            pool = vpnPool,
            occupiedIps = occupiedIps,
            preferredCountryCode = preferredCountry
        )
        if (matchedServer != null) occupiedIps += matchedServer.ip
        val preset = preferredPreset ?: UserAgentPreset.pickForSpaceSlot(index)
        val newSpace = VirtualSpaceEntity(
            spaceId = spaceId,
            spaceName = preferredName,
            subtitle = "FB Cô lập :prism_clone_$slotIndex • ${preset.brand} ${preset.modelCode}",
            accentHex = GeminiSecurityRepository.accentColorHexForName("", index),
            processSlotIndex = slotIndex,
            isolatedProcessPid = receipt.isolatedPid,
            isOsIsolatedVerified = receipt.isOsIsolated,
            isolatedToken = receipt.isolatedToken,
            autoConnectVpn = true,
            boundVpnIp = matchedServer?.ip,
            boundVpnCountry = matchedServer?.countryLong,
            boundVpnCountryShort = matchedServer?.countryShort,
            boundVpnHost = matchedServer?.hostName,
            boundVpnPort = matchedServer?.ovpnPort,
            boundVpnProto = matchedServer?.ovpnProto,
            blockThirdPartyCookies = shieldEnabled,
            blockWebRtcLeak = shieldEnabled,
            dnsShieldEnabled = shieldEnabled,
            fingerprintShieldEnabled = shieldEnabled,
            preferredDevicePreset = preset.name,
            isActive = false,
            spaceBytes = partitionManager.calculateSpaceBytes(spaceId)
        )
        spaceDao.insertSpace(newSpace)
        return newSpace
    }

    private suspend fun provisionFacebookProfileInSpace(
        space: VirtualSpaceEntity,
        profileLabel: String,
        uid: String,
        password: String,
        email: String,
        twoFactorSecret: String,
        cookieString: String,
        configSpec: String,
        status: String
    ): FacebookAccountEntity {
        val hint = FacebookAccountCodec.parseConfigSpec(configSpec)
        val preset = hint.devicePreset ?: UserAgentPreset.fromNameOrDefault(space.preferredDevicePreset)
        val appsInSpace = appDao.getAppsInSpaceOnce(space.spaceId)
        val existingFbApp = appsInSpace.firstOrNull {
            FacebookAccountCodec.isFacebookApp(it.packageName, it.blueprintKey, it.displayName)
        }

        val profileId = "prof_${UUID.randomUUID().toString().take(8)}"
        val slug = uid.ifBlank { email.substringBefore('@') }.replace(Regex("[^a-zA-Z0-9]"), "").take(8).ifBlank { profileId.takeLast(4) }

        val targetAppId: String
        if (existingFbApp != null) {
            targetAppId = existingFbApp.appId
            val newProfile = buildProfileEntity(
                appId = targetAppId,
                profileId = profileId,
                profileName = profileLabel,
                aliasHandle = "@fb_$slug",
                categoryLabel = "Mạng xã hội",
                userAgentPreset = preset,
                avatarColorHex = existingFbApp.accentHex,
                isActive = false,
                blockThirdPartyCookies = hint.shieldEnabled && space.blockThirdPartyCookies,
                blockWebRtcLeak = hint.shieldEnabled && space.blockWebRtcLeak,
                dnsShieldEnabled = hint.shieldEnabled && space.dnsShieldEnabled,
                fingerprintShieldEnabled = hint.shieldEnabled && space.fingerprintShieldEnabled,
                notes = "FB UID: $uid"
            ).copy(
                boundVpnIp = space.boundVpnIp,
                boundVpnCountry = space.boundVpnCountry,
                boundVpnCountryShort = space.boundVpnCountryShort,
                boundVpnHost = space.boundVpnHost,
                boundVpnPort = space.boundVpnPort,
                boundVpnProto = space.boundVpnProto
            )
            partitionManager.initializeProfilePartition(targetAppId, profileId, profileLabel, existingFbApp.launchUrl)
            val bytes = partitionManager.writeRawCookiesToPartition(targetAppId, profileId, existingFbApp.launchUrl, cookieString)
            val cacheBytes = partitionManager.calculateProfileCacheBytes(targetAppId, profileId)
            profileDao.insertProfile(newProfile.copy(partitionBytes = bytes, cacheBytes = cacheBytes))
        } else {
            targetAppId = "app_${UUID.randomUUID().toString().take(8)}"
            val installedFb = _installedDeviceApps.value.firstOrNull {
                it.packageName == "com.facebook.katana" || it.packageName == "com.facebook.lite"
            }
            val pkg = installedFb?.packageName ?: "com.facebook.katana"
            val launchUrl = "https://m.facebook.com"
            val receipt = isolatedBridge.provisionInIsolatedProcess(
                packageName = pkg,
                appId = targetAppId,
                profileId = profileId,
                signingDigest = installedFb?.signingDigestShort.orEmpty()
            )
            val partitionRoot = partitionManager.createAppPartitionRoot(targetAppId)
            val iconPath = if (installedFb?.iconBitmap != null) {
                appScanner.saveIconBitmap(File(partitionRoot, "app_icon.png"), installedFb.iconBitmap)
            } else ""

            val newProfile = buildProfileEntity(
                appId = targetAppId,
                profileId = profileId,
                profileName = profileLabel,
                aliasHandle = "@fb_$slug",
                categoryLabel = "Mạng xã hội",
                userAgentPreset = preset,
                avatarColorHex = 0xFF1877F2,
                isActive = true,
                blockThirdPartyCookies = hint.shieldEnabled && space.blockThirdPartyCookies,
                blockWebRtcLeak = hint.shieldEnabled && space.blockWebRtcLeak,
                dnsShieldEnabled = hint.shieldEnabled && space.dnsShieldEnabled,
                fingerprintShieldEnabled = hint.shieldEnabled && space.fingerprintShieldEnabled,
                notes = "FB UID: $uid"
            ).copy(
                boundVpnIp = space.boundVpnIp,
                boundVpnCountry = space.boundVpnCountry,
                boundVpnCountryShort = space.boundVpnCountryShort,
                boundVpnHost = space.boundVpnHost,
                boundVpnPort = space.boundVpnPort,
                boundVpnProto = space.boundVpnProto
            )
            partitionManager.initializeProfilePartition(targetAppId, profileId, profileLabel, launchUrl)
            val bytes = partitionManager.writeRawCookiesToPartition(targetAppId, profileId, launchUrl, cookieString)
            val cacheBytes = partitionManager.calculateProfileCacheBytes(targetAppId, profileId)

            val appEntity = ClonedAppEntity(
                appId = targetAppId,
                spaceId = space.spaceId,
                blueprintKey = "facebook",
                displayName = installedFb?.appName ?: "Facebook",
                packageName = pkg,
                launchUrl = launchUrl,
                versionName = installedFb?.versionName.orEmpty(),
                apkSizeBytes = installedFb?.apkSizeBytes ?: 0L,
                iconPath = iconPath,
                accentHex = 0xFF1877F2,
                partitionRootPath = partitionRoot,
                isolatedSlotIndex = space.processSlotIndex,
                isolatedProcessPid = receipt.isolatedPid,
                isOsIsolatedVerified = receipt.isOsIsolated,
                signingDigestShort = installedFb?.signingDigestShort.orEmpty(),
                isolatedToken = receipt.isolatedToken,
                activeProfileId = profileId
            )
            appDao.insertAppWithProfile(
                profileDao = profileDao,
                app = appEntity,
                profile = newProfile.copy(partitionBytes = bytes, cacheBytes = cacheBytes)
            )
            installedFb?.iconBitmap?.let { bmp ->
                _clonedAppIcons.update { it + (targetAppId to bmp) }
            }
        }

        if (cookieString.isNotBlank()) {
            _liveProfileCookies.update { it + (profileId to cookieString) }
        }

        val resolvedConfig = configSpec.ifBlank {
            FacebookAccountCodec.buildDefaultConfigSpec(
                spaceName = space.spaceName,
                processSlotIndex = space.processSlotIndex,
                devicePreset = preset.name,
                boundVpnIp = space.boundVpnIp,
                boundVpnCountryShort = space.boundVpnCountryShort,
                shieldEnabledCount = if (hint.shieldEnabled) 4 else 0
            )
        }

        val entity = FacebookAccountEntity(
            accountId = "acc_$profileId",
            spaceId = space.spaceId,
            appId = targetAppId,
            profileId = profileId,
            uid = uid,
            password = password,
            email = email,
            twoFactorSecret = twoFactorSecret,
            cookieString = cookieString,
            configSpec = resolvedConfig,
            displayName = profileLabel,
            status = status
        )
        facebookAccountDao.insertAccount(entity)
        return entity
    }

    fun deleteFacebookAccount(account: UnifiedFacebookAccount, deleteContainerProfileToo: Boolean) {
        viewModelScope.launch {
            facebookAccountDao.deleteAccountByProfileId(account.profile.profileId)
            if (deleteContainerProfileToo) {
                val profiles = profileDao.getProfilesForAppOnce(account.app.appId)
                if (profiles.size > 1) {
                    deleteProfile(account.app.appId, account.profile.profileId)
                } else {
                    deleteClonedApp(account.app.appId)
                }
            } else {
                _statusBanner.value = "Đã xóa thông tin đăng nhập lưu của '${account.displayName}'."
            }
        }
    }

    fun exportFacebookAccountsText(accounts: List<UnifiedFacebookAccount>): String {
        return accounts.joinToString(separator = "\n") { it.toExportLine() }
    }

    fun generateAiAccountAutoFill(
        onResult: (AiAccountAutoFillResult) -> Unit,
        onError: (String) -> Unit
    ) {
        viewModelScope.launch {
            try {
                val activeAgent = selectPreferredActiveAgent(aiAgentDao.getAllAgentsOnce())
                if (activeAgent == null) {
                    onError("Chưa có AI Agent hoặc GROQ_API_KEY khả dụng. Vui lòng thêm AI Agent trong AI Panel.")
                    return@launch
                }
                val prompt = "Hãy tạo thông tin đăng ký tài khoản Facebook hoàn toàn mới, tự nhiên, kèm displayName, uid 15 chữ số bắt đầu bằng 1000, mật khẩu mạnh, email hợp lệ đuôi @vookmail.com, mã 2FA Base32 chuẩn 16 ký tự (như JBSWY3DPEHPK3PXP), và configSpec cho thiết bị S24 Ultra."
                val jsonStr = tryGenerateAccountViaCustomAgent(activeAgent, prompt).orEmpty()
                if (jsonStr.isBlank()) {
                    onError("${activeAgent.agentName} không phản hồi hợp lệ. Kiểm tra API Key hoặc mạng tại AI Panel.")
                    return@launch
                }
                val json = JSONObject(jsonStr)
                val res = AiAccountAutoFillResult(
                    displayName = json.optString("displayName", "Facebook User"),
                    uid = json.optString("uid", "1000" + (100000000..999999999).random()),
                    password = json.optString("password", "Prism@${(1000..9999).random()}!"),
                    email = json.optString("email", "user${(100..999).random()}@vookmail.com"),
                    twoFactorSecret = json.optString("twoFactorSecret", "JBSWY3DPEHPK3PXP"),
                    configSpec = json.optString("configSpec", "space=Không gian chính; device=GALAXY_S26_ULTRA; shield=4/4")
                )
                onResult(res)
            } catch (e: Exception) {
                Log.e(TAG, "Failed AI account auto-fill", e)
                onError(e.localizedMessage ?: "Lỗi tạo thông tin AI.")
            }
        }
    }

    private val customAiHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private fun selectPreferredActiveAgent(agents: List<AiAgentEntity>): AiAgentEntity? {
        val active = agents.filter { it.isActive }
        val preferred = active.firstOrNull { agent ->
            agent.isAutoFillAssigned && AutoFillPolicyHelper.hasValidCredentials(agent)
        } ?: active.firstOrNull { agent ->
            AutoFillPolicyHelper.hasValidCredentials(agent)
        } ?: active.firstOrNull()

        if (preferred != null) return preferred

        val implicitGroqKey = GroqAgentConfig.readBuildConfigGroqKey()
        if (implicitGroqKey.isNotBlank()) {
            return AiAgentEntity(
                agentId = "implicit_groq",
                agentName = "Groq Llama 4 (Mặc định)",
                roleDescription = "Agent tự động kích hoạt qua Secrets Panel",
                provider = "Groq",
                apiKey = implicitGroqKey,
                endpointUrl = GroqAgentConfig.GROQ_CHAT_COMPLETIONS_ENDPOINT,
                modelName = GroqAgentConfig.GROQ_DEFAULT_TEXT_MODEL,
                systemPrompt = "Bạn là trợ lý AI thông minh tích hợp trên mô hình Groq Llama.",
                isActive = true
            )
        }
        return AiAgentEntity(
            agentId = GroqAgentConfig.GEMINI_FREE_AGENT_ID,
            agentName = "Gemini 4 Hydrogen (Free)",
            roleDescription = "Gemini Free (Firebase AI Logic • Không cần API Key)",
            provider = GroqAgentConfig.GEMINI_FREE_PROVIDER_NAME,
            apiKey = "",
            endpointUrl = GroqAgentConfig.GEMINI_FREE_ENDPOINT,
            modelName = GroqAgentConfig.GEMINI_DEFAULT_PRIMARY_MODEL,
            systemPrompt = "Bạn là trợ lý AI Gemini Free tích hợp qua Firebase AI Logic.",
            isActive = true
        )
    }

    private data class CustomChatOutcome(
        val reply: String? = null,
        val errorMessage: String? = null
    )

    private suspend fun callCustomChatEndpointWithDiagnostic(
        agent: AiAgentEntity,
        userMessage: String,
        contextSummary: String
    ): CustomChatOutcome = withContext(Dispatchers.IO) {
        if (GroqAgentConfig.isGeminiFreeProviderOrEndpoint(agent.provider.ifBlank { agent.agentName }, agent.endpointUrl)) {
            val sysMsg = buildString {
                if (agent.systemPrompt.isNotBlank()) append(agent.systemPrompt).append("\n\n")
                append("Bạn là Trợ lý Bảo mật Container (${agent.agentName} - Gemini Free). Trả lời bằng tiếng Việt thực tế, chuẩn xác.")
                if (contextSummary.isNotBlank()) {
                    append("\n\nNgữ cảnh hiện tại của ứng dụng:\n").append(contextSummary)
                }
            }
            val replyRes = FirebaseGeminiFormAgent.generateTextReply(
                systemPrompt = sysMsg,
                messages = listOf("user" to userMessage),
                modelHint = agent.modelName.ifBlank { FirebaseGeminiFormAgent.PRIMARY_MODEL }
            )
            return@withContext replyRes.fold(
                onSuccess = { CustomChatOutcome(reply = it) },
                onFailure = { err ->
                    CustomChatOutcome(
                        errorMessage = "${agent.agentName} (Gemini Free) lỗi: ${err.localizedMessage ?: "Kiểm tra App Check hoặc mạng"}"
                    )
                }
            )
        }

        val endpoint = GroqAgentConfig.resolveEffectiveEndpoint(agent.provider, agent.endpointUrl)
        val key = GroqAgentConfig.resolveAgentApiKey(agent.provider, endpoint, agent.apiKey)
        if (endpoint.isBlank() || key.isBlank()) {
            val expectedKeyName = if (GroqAgentConfig.isNvidiaProviderOrEndpoint(agent.provider, endpoint)) {
                "NVIDIA_API_KEY"
            } else {
                "API Key"
            }
            return@withContext CustomChatOutcome(
                errorMessage = "${agent.agentName} (${agent.provider}) chưa có API Key hợp lệ ($expectedKeyName trống hoặc thiếu Endpoint)."
            )
        }

        try {
            val sysMsg = buildString {
                if (agent.systemPrompt.isNotBlank()) append(agent.systemPrompt).append("\n\n")
                append("Bạn là Trợ lý Bảo mật Container (${agent.agentName} - ${agent.provider}). Trả lời bằng tiếng Việt thực tế, chuẩn xác.")
                if (contextSummary.isNotBlank()) {
                    append("\n\nNgữ cảnh hiện tại của ứng dụng:\n").append(contextSummary)
                }
            }
            val model = GroqAgentConfig.resolveTextModel(endpoint, agent.modelName)
            val payload = JSONObject().apply {
                put("model", model)
                put(
                    "messages",
                    JSONArray().apply {
                        put(JSONObject().put("role", "system").put("content", sysMsg))
                        put(JSONObject().put("role", "user").put("content", userMessage))
                    }
                )
                put("temperature", 0.5)
                put("max_tokens", 2048)
            }
            val request = Request.Builder()
                .url(endpoint)
                .addHeader("Authorization", "Bearer $key")
                .addHeader("Accept", "application/json")
                .addHeader("Content-Type", "application/json")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            customAiHttpClient.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val detail = GroqDiagnosticClient.extractGroqErrorDetail(body)
                    val msg = "${agent.agentName} (${agent.provider}) trả lỗi HTTP ${resp.code}" +
                        if (detail.isNotBlank()) ": $detail" else ""
                    Log.w(TAG, msg)
                    return@withContext CustomChatOutcome(errorMessage = msg)
                }
                val reply = GroqDiagnosticClient.extractAssistantReply(body).takeIf { it.isNotBlank() }
                if (reply != null) {
                    CustomChatOutcome(reply = reply)
                } else {
                    CustomChatOutcome(errorMessage = "${agent.agentName} trả về phản hồi rỗng.")
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Custom chat API call failed", e)
            CustomChatOutcome(
                errorMessage = "Lỗi kết nối ${agent.agentName} (${e.javaClass.simpleName}): ${e.localizedMessage ?: "Kiểm tra mạng hoặc API Key"}"
            )
        }
    }

    private suspend fun tryGenerateAccountViaCustomAgent(
        agent: AiAgentEntity,
        prompt: String
    ): String? = withContext(Dispatchers.IO) {
        if (GroqAgentConfig.isGeminiFreeProviderOrEndpoint(agent.provider.ifBlank { agent.agentName }, agent.endpointUrl)) {
            return@withContext FirebaseGeminiFormAgent.generateAccountAutoFillJson(
                prompt = prompt,
                customSystemPrompt = agent.systemPrompt,
                modelHint = agent.modelName.ifBlank { FirebaseGeminiFormAgent.PRIMARY_MODEL }
            ).getOrNull()
        }
        val endpoint = GroqAgentConfig.resolveEffectiveEndpoint(agent.provider, agent.endpointUrl)
        val key = GroqAgentConfig.resolveAgentApiKey(agent.provider, endpoint, agent.apiKey)
        if (endpoint.isBlank() || key.isBlank()) return@withContext null
        try {
            val sysMsg = buildString {
                if (agent.systemPrompt.isNotBlank()) append(agent.systemPrompt).append("\n")
                append("Trả về DUY NHẤT một JSON object hợp lệ (không markdown) với các khóa: displayName, uid, password, email, twoFactorSecret, configSpec.")
            }
            val model = GroqAgentConfig.resolveTextModel(endpoint, agent.modelName)
            val payload = JSONObject().apply {
                put("model", model)
                put(
                    "messages",
                    JSONArray().apply {
                        put(JSONObject().put("role", "system").put("content", sysMsg))
                        put(JSONObject().put("role", "user").put("content", prompt))
                    }
                )
                if (GroqAgentConfig.isGroqProviderOrEndpoint(agent.provider, endpoint)) {
                    put("response_format", JSONObject().put("type", "json_object"))
                }
                put("temperature", 0.8)
                put("max_tokens", 1024)
            }
            val request = Request.Builder()
                .url(endpoint)
                .addHeader("Authorization", "Bearer $key")
                .addHeader("Accept", "application/json")
                .addHeader("Content-Type", "application/json")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            customAiHttpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) return@withContext null
                val root = JSONObject(body)
                val choices = root.optJSONArray("choices") ?: return@withContext null
                if (choices.length() == 0) return@withContext null
                val rawContent = choices.getJSONObject(0)
                    .optJSONObject("message")
                    ?.optString("content")
                    .orEmpty()
                    .trim()
                val content = GroqDiagnosticClient.stripThinkingTags(rawContent)
                val startIdx = content.indexOf('{')
                val endIdx = content.lastIndexOf('}')
                if (startIdx in 0 until endIdx) {
                    content.substring(startIdx, endIdx + 1)
                } else null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Custom AI agent endpoint failed", e)
            null
        }
    }

    fun startBatchWallCheck(targets: List<UnifiedFacebookAccount>) {
        if (targets.isEmpty()) {
            _statusBanner.value = "Không có tài khoản Facebook nào để check wall."
            return
        }
        batchWallCheckJob?.cancel()
        batchWallCheckJob = viewModelScope.launch {
            _batchWallCheckState.value = BatchWallCheckState(
                isRunning = true,
                total = targets.size,
                completed = 0,
                currentTargetLabel = "Đang khởi tạo kiểm tra ${targets.size} tài khoản..."
            )
            val semaphore = Semaphore(4)
            try {
                coroutineScope {
                    targets.map { acc ->
                        async {
                            semaphore.withPermit {
                                val label = acc.uid.ifBlank { acc.displayName }
                                _batchWallCheckState.update { state ->
                                    state.copy(currentTargetLabel = "Đang check wall: $label")
                                }
                                val result = wallChecker.checkWall(
                                    profileId = acc.profile.profileId,
                                    accountId = acc.accountId,
                                    explicitUid = acc.uid,
                                    cookieString = acc.cookieString
                                )
                                persistWallCheckVerdict(acc, result)
                                _batchWallCheckState.update { state ->
                                    val newResults = state.resultsByProfileId + (acc.profile.profileId to result)
                                    val completed = state.completed + 1
                                    state.copy(
                                        completed = completed,
                                        liveCount = state.liveCount + if (result.verdict == WallCheckVerdict.LIVE) 1 else 0,
                                        dieCount = state.dieCount + if (result.verdict == WallCheckVerdict.DIE) 1 else 0,
                                        checkpointCount = state.checkpointCount + if (result.verdict == WallCheckVerdict.CHECKPOINT) 1 else 0,
                                        errorCount = state.errorCount + if (result.verdict == WallCheckVerdict.ERROR) 1 else 0,
                                        resultsByProfileId = newResults
                                    )
                                }
                            }
                        }
                    }.awaitAll()
                }
                val finalState = _batchWallCheckState.value
                _batchWallCheckState.update {
                    it.copy(
                        isRunning = false,
                        currentTargetLabel = "Hoàn tất check ${finalState.total} tài khoản"
                    )
                }
                _statusBanner.value =
                    "Check wall xong: ${finalState.liveCount} LIVE • ${finalState.dieCount} DIE • ${finalState.checkpointCount} CHECKPOINT" +
                        if (finalState.errorCount > 0) " • ${finalState.errorCount} Lỗi" else ""
            } catch (e: CancellationException) {
                _batchWallCheckState.update {
                    it.copy(isRunning = false, currentTargetLabel = "Đã dừng check wall hàng loạt.")
                }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Batch wall check failed", e)
                _batchWallCheckState.update {
                    it.copy(isRunning = false, currentTargetLabel = "Lỗi check wall: ${e.localizedMessage}")
                }
                _statusBanner.value = "Lỗi check wall hàng loạt: ${e.localizedMessage}"
            }
        }
    }

    fun cancelBatchWallCheck() {
        batchWallCheckJob?.cancel()
        _batchWallCheckState.update {
            it.copy(isRunning = false, currentTargetLabel = "Đã hủy check wall hàng loạt.")
        }
    }

    fun dismissBatchWallCheckSummary() {
        if (!_batchWallCheckState.value.isRunning) {
            _batchWallCheckState.value = BatchWallCheckState()
        }
    }

    private suspend fun persistWallCheckVerdict(
        acc: UnifiedFacebookAccount,
        result: WallCheckItemResult
    ) {
        if (result.verdict == WallCheckVerdict.ERROR) return
        val existing = facebookAccountDao.getAccountByProfileId(acc.profile.profileId)
        val now = System.currentTimeMillis()
        val resolvedUid = acc.uid.ifBlank { result.uid }
        if (existing != null) {
            facebookAccountDao.updateAccount(
                existing.copy(
                    uid = resolvedUid,
                    status = result.verdict.statusString,
                    updatedAt = now
                )
            )
        } else {
            facebookAccountDao.insertAccount(
                FacebookAccountEntity(
                    accountId = acc.accountId,
                    spaceId = acc.space?.spaceId ?: acc.app.spaceId,
                    appId = acc.app.appId,
                    profileId = acc.profile.profileId,
                    uid = resolvedUid,
                    password = acc.password,
                    email = acc.email,
                    twoFactorSecret = acc.twoFactorSecret,
                    cookieString = acc.cookieString,
                    configSpec = acc.configSpec,
                    displayName = acc.displayName,
                    status = result.verdict.statusString,
                    updatedAt = now
                )
            )
        }
    }

    fun autoCreateAiFacebookAccountForProfile(
        appId: String,
        profileId: String,
        spaceId: String,
        onSuccess: (FacebookAccountEntity) -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        if (profileId in _aiCreatingProfileIds.value) return
        viewModelScope.launch {
            _aiCreatingProfileIds.update { it + profileId }
            try {
                val profile = profileDao.getProfileById(profileId)
                val app = appDao.getAppById(appId)
                val space = spaceDao.getSpaceById(spaceId)
                val existing = facebookAccountDao.getAccountByProfileId(profileId)
                val activeCustomAgent = selectPreferredActiveAgent(aiAgentDao.getAllAgentsOnce())

                val deviceLabel = UserAgentPreset.fromNameOrDefault(
                    profile?.userAgentPreset ?: space?.preferredDevicePreset
                ).label
                val countryHint = profile?.boundVpnCountryShort
                    ?: space?.boundVpnCountryShort
                    ?: profile?.geoCountryCode?.takeIf { it != "AUTO" }
                    ?: space?.geoCountryCode?.takeIf { it != "AUTO" }
                    ?: "US"

                val prompt = buildString {
                    append("Hãy suy nghĩ và tạo một hồ sơ tài khoản Facebook hoàn toàn mới, tự nhiên, độc lập cho bản sao ứng dụng:\n")
                    append("- Ứng dụng: ${app?.displayName ?: "Facebook"}\n")
                    append("- Tên hồ sơ nhân bản: ${profile?.profileName ?: "Clone"}\n")
                    append("- Phân loại / Mục đích: ${profile?.categoryLabel ?: "Cá nhân"} (${profile?.aliasHandle ?: "@clone"})\n")
                    append("- Không gian: ${space?.spaceName ?: "Không gian"} (Slot :prism_clone_${space?.processSlotIndex ?: 0})\n")
                    append("- Thiết bị giả lập: $deviceLabel | Vùng/VPN: $countryHint\n")
                    if (!profile?.notes.isNullOrBlank()) {
                        append("- Ghi chú hồ sơ: ${profile?.notes}\n")
                    }
                    if (!activeCustomAgent?.systemPrompt.isNullOrBlank()) {
                        append("- Phong cách Agent (${activeCustomAgent?.agentName}): ${activeCustomAgent?.systemPrompt}\n")
                    }
                    append("Tạo tên hiển thị ngẫu nhiên chuẩn địa phương vùng $countryHint viết bằng chữ phiên âm Latin ASCII không dấu (ví dụ VN: 'Nguyen Van Hung', JP: 'Haruto Sato', KR: 'Minjun Kim'), UID 15 chữ số bắt đầu bằng 1000, mật khẩu mạnh duy nhất, email hợp lệ đuôi @vookmail.com chưa trùng, mã bí mật 2FA Base32 đúng 16 ký tự [A-Z2-7], và configSpec chuẩn.")
                }

                if (activeCustomAgent == null) {
                    val msg = "Chưa có AI Agent hoặc GROQ_API_KEY khả dụng. Vui lòng thêm AI Agent tại AI Panel."
                    _statusBanner.value = msg
                    onError(msg)
                    return@launch
                }
                val jsonStr = tryGenerateAccountViaCustomAgent(activeCustomAgent, prompt).orEmpty()
                if (jsonStr.isBlank()) {
                    val msg = "${activeCustomAgent.agentName} không phản hồi hợp lệ. Vui lòng Ping kiểm tra API Key tại AI Panel."
                    _statusBanner.value = msg
                    onError(msg)
                    return@launch
                }

                val json = JSONObject(jsonStr)
                val latinDisplay = com.example.isolation.IsolatedAiPersonaEngine.transliterateToLatinName(
                    json.optString("displayName")
                )
                val displayName = latinDisplay.takeIf { it.split(" ").size >= 2 }
                    ?: com.example.isolation.IsolatedAiPersonaEngine.generateLocalFallbackPersona(countryHint = countryHint).fullName
                val uid = json.optString("uid").filter { it.isDigit() }.ifBlank {
                    "1000" + (10000000000L..99999999999L).random()
                }
                val password = json.optString("password").ifBlank {
                    "Prism@${(1000..9999).random()}!Fb"
                }
                val email = json.optString("email").ifBlank {
                    "${displayName.lowercase().replace(Regex("[^a-z0-9]"), "")}${(100..999).random()}@vookmail.com"
                }
                val rawTwoFa = json.optString("twoFactorSecret").uppercase().filter { it in 'A'..'Z' || it in '2'..'7' }
                val twoFa = if (rawTwoFa.length >= 16) rawTwoFa.take(16) else "JBSWY3DPEHPK3PXP"
                val defaultCfg = FacebookAccountCodec.buildDefaultConfigSpec(
                    spaceName = space?.spaceName,
                    processSlotIndex = space?.processSlotIndex ?: app?.isolatedSlotIndex ?: 0,
                    devicePreset = profile?.userAgentPreset ?: space?.preferredDevicePreset ?: UserAgentPreset.GALAXY_S26_ULTRA.name,
                    boundVpnIp = profile?.boundVpnIp ?: space?.boundVpnIp,
                    boundVpnCountryShort = countryHint,
                    shieldEnabledCount = 4
                )
                val configSpec = json.optString("configSpec").ifBlank { defaultCfg }
                val now = System.currentTimeMillis()

                val accountEntity = FacebookAccountEntity(
                    accountId = existing?.accountId ?: "acc_$profileId",
                    spaceId = spaceId,
                    appId = appId,
                    profileId = profileId,
                    uid = uid,
                    password = password,
                    email = email,
                    twoFactorSecret = twoFa,
                    cookieString = existing?.cookieString.orEmpty(),
                    configSpec = configSpec,
                    displayName = displayName,
                    status = "NEW",
                    createdAt = existing?.createdAt ?: now,
                    updatedAt = now
                )
                facebookAccountDao.insertAccount(accountEntity)
                val agentTag = activeCustomAgent.agentName
                _statusBanner.value = "$agentTag đã suy nghĩ & tạo tài khoản '$displayName' ($email) cho '${profile?.profileName ?: "nhân bản"}'!"
                onSuccess(accountEntity)
            } catch (e: Exception) {
                Log.e(TAG, "Failed autoCreateAiFacebookAccountForProfile", e)
                val errMsg = e.localizedMessage ?: "Lỗi AI tạo tài khoản tự động."
                _statusBanner.value = errMsg
                onError(errMsg)
            } finally {
                _aiCreatingProfileIds.update { it - profileId }
            }
        }
    }

    val aiAgents: StateFlow<List<AiAgentEntity>> = aiAgentDao.observeAllAgents()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = emptyList()
        )

    val autoFillAgent: StateFlow<AiAgentEntity?> = aiAgents
        .map { AutoFillPolicyHelper.selectAutoFillAgent(it) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = null
        )

    fun createOrUpdateAiAgent(
        agentId: String?,
        agentName: String,
        roleDescription: String,
        provider: String,
        apiKey: String,
        endpointUrl: String,
        modelName: String,
        systemPrompt: String,
        isActive: Boolean
    ) {
        viewModelScope.launch {
            val id = agentId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
            val existing = aiAgentDao.getAgentById(id)
            val allAgents = aiAgentDao.getAllAgentsOnce()
            val isGeminiFree = GroqAgentConfig.isGeminiFreeProviderOrEndpoint(provider, endpointUrl)
            val resolvedEndpoint = if (isGeminiFree) {
                GroqAgentConfig.GEMINI_FREE_ENDPOINT
            } else {
                GroqAgentConfig.resolveEffectiveEndpoint(provider, endpointUrl)
            }
            val resolvedModel = modelName.ifBlank {
                when {
                    isGeminiFree -> GroqAgentConfig.GEMINI_DEFAULT_PRIMARY_MODEL
                    GroqAgentConfig.isNvidiaProviderOrEndpoint(provider, resolvedEndpoint) ->
                        GroqAgentConfig.NVIDIA_DEFAULT_VISION_MODEL
                    else -> GroqAgentConfig.GROQ_DEFAULT_VISION_MODEL
                }
            }
            val cleanKey = if (isGeminiFree) "" else GroqAgentConfig.sanitizeApiKey(apiKey)
            val newAgentHasKey = isGeminiFree ||
                GroqAgentConfig.resolveAgentApiKey(provider, resolvedEndpoint, cleanKey).isNotBlank()
            val currentAutoFill = AutoFillPolicyHelper.selectAutoFillAgent(allAgents)
            val currentAutoFillHasKey = currentAutoFill != null && AutoFillPolicyHelper.hasValidCredentials(currentAutoFill)
            val shouldAssignAutoFill = existing?.isAutoFillAssigned == true ||
                allAgents.none { it.isAutoFillAssigned } ||
                (newAgentHasKey && !currentAutoFillHasKey) ||
                (existing == null && isActive && newAgentHasKey &&
                    currentAutoFill?.agentId == GroqAgentConfig.DEFAULT_AGENT_ID &&
                    currentAutoFill.apiKey.isBlank())
            val entity = AiAgentEntity(
                agentId = id,
                agentName = agentName.trim().ifBlank {
                    provider.trim().takeIf { it.isNotBlank() }?.let { "$it Agent" } ?: "Groq Llama 4 Agent"
                },
                roleDescription = roleDescription,
                provider = provider,
                apiKey = cleanKey,
                endpointUrl = resolvedEndpoint,
                modelName = resolvedModel,
                systemPrompt = systemPrompt,
                isActive = isActive,
                isAutoFillAssigned = shouldAssignAutoFill,
                canAutoFillPersona = existing?.canAutoFillPersona ?: true,
                canAutoFillOtp = existing?.canAutoFillOtp ?: true,
                canSolveCaptcha = existing?.canSolveCaptcha ?: true,
                canHandleCheckpoint282 = existing?.canHandleCheckpoint282 ?: true,
                canAutoTapAndDrag = existing?.canAutoTapAndDrag ?: true,
                autoStepDelayMs = existing?.autoStepDelayMs ?: 1800L,
                autoSubmitForms = existing?.autoSubmitForms ?: true,
                customBirthdayDdMmYyyy = existing?.customBirthdayDdMmYyyy.orEmpty(),
                maxVisionRetries = existing?.maxVisionRetries ?: 6,
                createdAt = existing?.createdAt ?: System.currentTimeMillis()
            )
            if (shouldAssignAutoFill) {
                aiAgentDao.upsertAutoFillAgentExclusive(entity)
            } else {
                aiAgentDao.upsertAgent(entity)
            }
            _statusBanner.value = "Đã lưu AI Agent '${entity.agentName}' (${entity.provider})."
        }
    }

    fun assignAutoFillAgent(agentId: String) {
        viewModelScope.launch {
            val target = aiAgentDao.getAgentById(agentId) ?: return@launch
            aiAgentDao.assignAutoFillAgentExclusive(agentId)
            _statusBanner.value = "Đã gán '${target.agentName}' làm AI Agent Tự động điền chính."
        }
    }

    fun updateAutoFillAgentPolicy(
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
    ) {
        viewModelScope.launch {
            val target = aiAgentDao.getAgentById(agentId) ?: return@launch
            val allAgents = aiAgentDao.getAllAgentsOnce()
            val rawBirthday = customBirthdayDdMmYyyy.trim()
            val normalizedBirthday = AutoFillPolicyHelper.normalizeBirthdayMmDdYyyy(rawBirthday)
            if (rawBirthday.isNotEmpty() && normalizedBirthday.isEmpty()) {
                _statusBanner.value = "Ngày sinh '$rawBirthday' chưa đúng định dạng mm/dd/yyyy (VD: 08/15/1998)."
                return@launch
            }
            val shouldBePrimary = target.isAutoFillAssigned || allAgents.none { it.isAutoFillAssigned && it.isActive }
            val updated = target.copy(
                canAutoFillPersona = canAutoFillPersona,
                canAutoFillOtp = canAutoFillOtp,
                canSolveCaptcha = canSolveCaptcha,
                canHandleCheckpoint282 = canHandleCheckpoint282,
                canAutoTapAndDrag = canAutoTapAndDrag,
                autoSubmitForms = autoSubmitForms,
                autoStepDelayMs = autoStepDelayMs.coerceIn(700L, 6000L),
                customBirthdayDdMmYyyy = normalizedBirthday,
                maxVisionRetries = maxVisionRetries.coerceIn(1, 15),
                systemPrompt = systemPrompt.trim(),
                isActive = true,
                isAutoFillAssigned = shouldBePrimary
            )
            if (shouldBePrimary) {
                aiAgentDao.upsertAutoFillAgentExclusive(updated)
            } else {
                aiAgentDao.upsertAgent(updated)
            }
            _statusBanner.value = "Đã lưu phân quyền cho '${updated.agentName}' — AI sẽ tự chuyển đổi khi đến bước được cấp quyền."
        }
    }

    fun deleteAiAgent(agentId: String) {
        viewModelScope.launch {
            val deleting = aiAgentDao.getAgentById(agentId)
            aiAgentDao.deleteAgentById(agentId)
            if (deleting?.isAutoFillAssigned == true) {
                val remaining = aiAgentDao.getAllAgentsOnce()
                val fallback = remaining.firstOrNull { it.isActive } ?: remaining.firstOrNull()
                if (fallback != null) {
                    aiAgentDao.assignAutoFillAgentExclusive(fallback.agentId)
                }
            }
        }
    }

    fun buildFacebookAccountsExportShareIntent(
        accounts: List<UnifiedFacebookAccount>,
        onReady: (Intent) -> Unit,
        onError: (String) -> Unit
    ) {
        viewModelScope.launch {
            try {
                if (accounts.isEmpty()) {
                    onError("Không có tài khoản Facebook nào để xuất.")
                    return@launch
                }
                val content = exportFacebookAccountsText(accounts)
                val context = getApplication<Application>()
                val file = partitionManager.writeAccountExportFile(content)
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file
                )
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_TEXT, content)
                    putExtra(Intent.EXTRA_SUBJECT, "PrismVault Facebook Accounts (${accounts.size})")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                onReady(Intent.createChooser(shareIntent, "Xuất danh sách tài khoản Facebook"))
            } catch (e: Exception) {
                Log.e(TAG, "Failed to export Facebook accounts", e)
                onError(e.localizedMessage ?: "Không thể xuất danh sách tài khoản.")
            }
        }
    }

    private fun sha256Hex(input: String): String {
        return try {
            MessageDigest.getInstance("SHA-256")
                .digest(input.toByteArray())
                .joinToString("") { "%02x".format(it) }
        } catch (_: Exception) {
            input.hashCode().toString()
        }
    }

    private fun buildProfileEntity(
        appId: String,
        profileId: String,
        profileName: String,
        aliasHandle: String,
        categoryLabel: String = "Cá nhân",
        userAgentPreset: UserAgentPreset,
        avatarColorHex: Long,
        isActive: Boolean,
        blockThirdPartyCookies: Boolean = true,
        blockWebRtcLeak: Boolean = true,
        dnsShieldEnabled: Boolean = true,
        fingerprintShieldEnabled: Boolean = true,
        autoWipeOnExit: Boolean = false,
        pinHash: String? = null,
        notes: String = ""
    ): ContainerProfileEntity {
        return ContainerProfileEntity(
            profileId = profileId,
            appId = appId,
            profileName = profileName,
            aliasHandle = aliasHandle,
            categoryLabel = categoryLabel,
            partitionSuffix = "vault_${appId.takeLast(4)}_${profileId.takeLast(5)}",
            avatarColorHex = avatarColorHex,
            userAgentPreset = userAgentPreset.name,
            blockThirdPartyCookies = blockThirdPartyCookies,
            blockWebRtcLeak = blockWebRtcLeak,
            dnsShieldEnabled = dnsShieldEnabled,
            fingerprintShieldEnabled = fingerprintShieldEnabled,
            autoWipeOnExit = autoWipeOnExit,
            pinHash = pinHash,
            isActive = isActive,
            lastSwitchedAt = System.currentTimeMillis(),
            notes = notes
        )
    }

    fun setStatusBannerMessage(message: String) {
        _statusBanner.value = message
    }

    fun batchCreateSpacesAndRegisterFacebook(
        createCount: Int = 3,
        openCount: Int = minOf(createCount, IsolatedProcessBridge.SLOT_COUNT),
        preferredCountry: String = "AUTO",
        onBatchReadyToConnectAndLaunch: (
            primaryVpnSpace: VirtualSpaceEntity?,
            launchTargets: List<BatchSpaceLaunchTarget>
        ) -> Unit = { _, _ -> }
    ) {
        viewModelScope.launch {
            val safeCreateCount = createCount.coerceIn(1, 8)
            val safeOpenCount = openCount.coerceIn(1, minOf(safeCreateCount, IsolatedProcessBridge.SLOT_COUNT))
            val normalizedCountry = preferredCountry.trim().uppercase().ifBlank { "AUTO" }
            val baseTimestamp = System.currentTimeMillis()

            _statusBanner.value = "Đang khởi tạo $safeCreateCount Không gian Facebook, đồng bộ VPN & AI..."

            var serverPool = vpnServers.value
            if (serverPool.isEmpty()) {
                val cachedServers = vpnServerDao.observeAllServers().first()
                if (cachedServers.isNotEmpty()) {
                    serverPool = cachedServers
                } else {
                    val liveResult = vpnGateApi.fetchLiveServers()
                    liveResult.onSuccess { fetched ->
                        if (fetched.isNotEmpty()) {
                            vpnServerDao.replaceAll(fetched)
                            serverPool = fetched
                        }
                    }
                }
            }

            val existingSpaces = spaceDao.getAllSpacesOnce()
            val existingCount = existingSpaces.size
            val occupiedIps = existingSpaces.mapNotNull { it.boundVpnIp }.toMutableSet()
            val installedFacebook = _installedDeviceApps.value.firstOrNull {
                it.packageName.equals("com.facebook.katana", ignoreCase = true)
            }

            val createdTargets = mutableListOf<BatchSpaceLaunchTarget>()
            var latestReceipt: IsolatedProcessReceipt? = null

            for (i in 1..safeCreateCount) {
                val spaceId = "space_batch_${baseTimestamp}_$i"
                partitionManager.createSpacePartitionRoot(spaceId)

                val appId = "app_fb_batch_${baseTimestamp}_$i"
                val profileId = "prof_fb_batch_${baseTimestamp}_$i"

                val receipt = isolatedBridge.provisionInIsolatedProcess(
                    packageName = "com.facebook.katana",
                    appId = appId,
                    profileId = profileId,
                    signingDigest = installedFacebook?.signingDigestShort.orEmpty()
                )

                // Guarantee distinct process slots (0..3) for all spaces scheduled to open concurrently
                val slotIndex = if (i <= safeOpenCount) {
                    (i - 1) % IsolatedProcessBridge.SLOT_COUNT
                } else {
                    (existingCount + i - 1) % IsolatedProcessBridge.SLOT_COUNT
                }
                latestReceipt = receipt.copy(
                    slotIndex = slotIndex,
                    processLabel = ":prism_clone_$slotIndex"
                )

                val matchedServer = pickUnassignedVpnServer(
                    pool = serverPool,
                    occupiedIps = occupiedIps,
                    preferredCountryCode = normalizedCountry
                )
                if (matchedServer != null) {
                    occupiedIps += matchedServer.ip
                }

                val spaceDevicePreset = UserAgentPreset.pickForSpaceSlot(slotIndex + existingCount + i)
                val resolvedCountryCode = matchedServer?.countryShort ?: normalizedCountry

                val newSpace = VirtualSpaceEntity(
                    spaceId = spaceId,
                    spaceName = "FB Auto $i • $resolvedCountryCode",
                    subtitle = "Cô lập :prism_clone_$slotIndex • ${spaceDevicePreset.modelCode}",
                    accentHex = when (i % 5) {
                        0 -> 0xFF00E5FF
                        1 -> 0xFFFF0050
                        2 -> 0xFF10B981
                        3 -> 0xFF8B5CF6
                        else -> 0xFFF59E0B
                    },
                    processSlotIndex = slotIndex,
                    isolatedProcessPid = receipt.isolatedPid,
                    isOsIsolatedVerified = receipt.isOsIsolated,
                    isolatedToken = receipt.isolatedToken,
                    autoConnectVpn = true,
                    boundVpnIp = matchedServer?.ip,
                    boundVpnCountry = matchedServer?.countryLong,
                    boundVpnCountryShort = matchedServer?.countryShort,
                    boundVpnHost = matchedServer?.hostName,
                    boundVpnPort = matchedServer?.ovpnPort,
                    boundVpnProto = matchedServer?.ovpnProto,
                    preferredDevicePreset = spaceDevicePreset.name,
                    geoLocaleSyncEnabled = true,
                    geoCountryCode = resolvedCountryCode,
                    isActive = (i == 1),
                    spaceBytes = partitionManager.calculateSpaceBytes(spaceId)
                )
                spaceDao.insertSpace(newSpace)

                val partitionRoot = partitionManager.createAppPartitionRoot(appId)
                val iconPath = installedFacebook?.iconBitmap?.let { bmp ->
                    appScanner.saveIconBitmap(File(partitionRoot, "app_icon.png"), bmp)
                }

                val appEntity = ClonedAppEntity(
                    appId = appId,
                    spaceId = spaceId,
                    blueprintKey = "facebook",
                    displayName = "Facebook",
                    packageName = "com.facebook.katana",
                    launchUrl = "https://m.facebook.com/?locale=en_US",
                    versionName = installedFacebook?.versionName ?: "Mobile Web",
                    apkSizeBytes = installedFacebook?.apkSizeBytes ?: 0L,
                    iconPath = iconPath.orEmpty(),
                    accentHex = 0xFF1877F2,
                    partitionRootPath = partitionRoot,
                    isolatedSlotIndex = slotIndex,
                    isolatedProcessPid = receipt.isolatedPid,
                    isOsIsolatedVerified = receipt.isOsIsolated,
                    signingDigestShort = installedFacebook?.signingDigestShort.orEmpty(),
                    isolatedToken = receipt.isolatedToken,
                    activeProfileId = profileId
                )

                val initialProfile = buildProfileEntity(
                    appId = appId,
                    profileId = profileId,
                    profileName = "Auto Acc $i",
                    aliasHandle = "@fb_auto_$i",
                    categoryLabel = "Đăng ký AI",
                    userAgentPreset = spaceDevicePreset,
                    avatarColorHex = newSpace.accentHex,
                    isActive = true,
                    blockThirdPartyCookies = true,
                    blockWebRtcLeak = true,
                    dnsShieldEnabled = true,
                    fingerprintShieldEnabled = true
                ).copy(
                    geoLocaleSyncEnabled = true,
                    geoCountryCode = resolvedCountryCode,
                    boundVpnIp = matchedServer?.ip,
                    boundVpnCountry = matchedServer?.countryLong,
                    boundVpnCountryShort = matchedServer?.countryShort,
                    boundVpnHost = matchedServer?.hostName,
                    boundVpnPort = matchedServer?.ovpnPort,
                    boundVpnProto = matchedServer?.ovpnProto
                )

                val bytes = partitionManager.initializeProfilePartition(
                    appId = appId,
                    profileId = profileId,
                    profileName = initialProfile.profileName,
                    launchUrl = appEntity.launchUrl
                )
                val cacheSize = partitionManager.calculateProfileCacheBytes(appId, profileId)
                val savedProfile = initialProfile.copy(partitionBytes = bytes, cacheBytes = cacheSize)

                appDao.insertAppWithProfile(profileDao, appEntity, savedProfile)
                installedFacebook?.iconBitmap?.let { bmp ->
                    _clonedAppIcons.update { it + (appId to bmp) }
                }

                createdTargets += BatchSpaceLaunchTarget(
                    space = newSpace,
                    app = appEntity,
                    profile = savedProfile
                )
            }

            latestReceipt?.let { _lastIsolatedReceipt.value = it }

            val firstBatchSpace = createdTargets.firstOrNull()?.space
            if (firstBatchSpace != null) {
                spaceDao.switchActiveSpaceAtomically(firstBatchSpace.spaceId)
            }
            refreshHardwareTelemetry()

            val launchTargets = createdTargets.take(safeOpenCount)
            val primaryVpnSpace = launchTargets.firstOrNull { !it.space.boundVpnIp.isNullOrBlank() }?.space
                ?: createdTargets.firstOrNull { !it.space.boundVpnIp.isNullOrBlank() }?.space

            val vpnMsg = if (primaryVpnSpace != null) {
                "VPN ${primaryVpnSpace.boundVpnCountryShort ?: ""} (${primaryVpnSpace.boundVpnIp})"
            } else {
                "chưa có node VPNGate (mạng trực tiếp)"
            }
            _statusBanner.value = "Đã tạo $safeCreateCount Không gian + Facebook ($vpnMsg) • Đang mở ${launchTargets.size} không gian & tự động Chạy AI..."

            onBatchReadyToConnectAndLaunch(primaryVpnSpace, launchTargets)
        }
    }

    fun launchBatchIsolatedAiRegistration(
        targets: List<BatchSpaceLaunchTarget>,
        callerContext: Context = getApplication()
    ) {
        if (targets.isEmpty()) return
        viewModelScope.launch {
            val freshAgents = aiAgentDao.getAllAgentsOnce()
            val targetPool = freshAgents.filter { it.isActive }
            val targetAgent = AutoFillPolicyHelper.selectAutoFillAgent(freshAgents)
                ?: selectPreferredActiveAgent(freshAgents)
            val prepared = targets.map { target ->
                val vpnCountry = target.profile.boundVpnCountry ?: target.space.boundVpnCountry
                val vpnCountryShort = target.profile.boundVpnCountryShort ?: target.space.boundVpnCountryShort
                val vpnIp = target.profile.boundVpnIp ?: target.space.boundVpnIp
                isolatedBridge.buildIsolatedContainerIntent(
                    app = target.app.copy(isolatedSlotIndex = target.space.processSlotIndex),
                    profile = target.profile,
                    vpnCountry = vpnCountry,
                    vpnIp = vpnIp,
                    vpnCountryShort = vpnCountryShort,
                    activeAiAgent = targetAgent,
                    activeAiAgentPool = targetPool,
                    autoStartAi = true,
                    callerContext = callerContext
                )
            }
            prepared.forEach { (_, intent) ->
                callerContext.startActivity(intent)
            }
            val slotLabels = prepared.joinToString(", ") { (slot, _) -> ":prism_clone_$slot" }
            _statusBanner.value = "Đã mở ${prepared.size} Không gian ($slotLabels) & tự động kích hoạt Chạy AI!"
        }
    }

    fun launchBatchIsolatedAccounts(
        accounts: List<UnifiedFacebookAccount>,
        callerContext: Context = getApplication(),
        autoStartAi: Boolean = false
    ) {
        val uniqueAccounts = accounts.distinctBy { it.profile.profileId }
        if (uniqueAccounts.isEmpty()) return

        val assignments = assignDistinctSlotsForBatch(uniqueAccounts, IsolatedProcessBridge.SLOT_COUNT)
        val skippedCount = (uniqueAccounts.size - assignments.size).coerceAtLeast(0)

        viewModelScope.launch {
            val freshAgents = aiAgentDao.getAllAgentsOnce()
            val activePool = freshAgents.filter { it.isActive }
            val activeAgent = AutoFillPolicyHelper.selectAutoFillAgent(freshAgents)
                ?: selectPreferredActiveAgent(freshAgents)

            val prepared = assignments.map { (account, assignedSlot) ->
                val space = account.space ?: spaces.value.firstOrNull { it.spaceId == account.app.spaceId }
                val vpnCountry = account.profile.boundVpnCountry ?: space?.boundVpnCountry
                val vpnCountryShort = account.profile.boundVpnCountryShort ?: space?.boundVpnCountryShort
                val vpnIp = account.profile.boundVpnIp ?: space?.boundVpnIp
                val effectiveProfile = if (space != null && account.profile.geoCountryCode == "AUTO" && space.geoCountryCode != "AUTO") {
                    account.profile.copy(
                        geoLocaleSyncEnabled = account.profile.geoLocaleSyncEnabled && space.geoLocaleSyncEnabled,
                        geoCountryCode = space.geoCountryCode
                    )
                } else {
                    account.profile.copy(
                        geoLocaleSyncEnabled = account.profile.geoLocaleSyncEnabled && (space?.geoLocaleSyncEnabled ?: true)
                    )
                }
                val linkedAccountEntity = if (
                    account.email.isNotBlank() ||
                    account.uid.isNotBlank() ||
                    account.password.isNotBlank() ||
                    account.cookieString.isNotBlank()
                ) {
                    FacebookAccountEntity(
                        accountId = account.accountId,
                        spaceId = space?.spaceId ?: account.app.spaceId,
                        appId = account.app.appId,
                        profileId = account.profile.profileId,
                        uid = account.uid,
                        password = account.password,
                        email = account.email,
                        twoFactorSecret = account.twoFactorSecret,
                        cookieString = account.cookieString,
                        configSpec = account.configSpec,
                        displayName = account.displayName,
                        status = account.status,
                        updatedAt = account.updatedAt
                    )
                } else {
                    null
                }
                isolatedBridge.buildIsolatedContainerIntent(
                    app = account.app.copy(isolatedSlotIndex = assignedSlot),
                    profile = effectiveProfile,
                    vpnCountry = vpnCountry,
                    vpnIp = vpnIp,
                    vpnCountryShort = vpnCountryShort,
                    linkedAccount = linkedAccountEntity,
                    activeAiAgent = activeAgent,
                    activeAiAgentPool = activePool,
                    autoStartAi = autoStartAi,
                    callerContext = callerContext
                )
            }

            prepared.forEach { (_, intent) ->
                callerContext.startActivity(intent)
            }

            val slotLabels = prepared.joinToString(", ") { (slot, _) -> ":prism_clone_$slot" }
            val aiNote = if (autoStartAi) " • Tự chạy AI" else ""
            val limitNote = if (skippedCount > 0) {
                " (tối đa ${IsolatedProcessBridge.SLOT_COUNT} tiến trình cùng lúc, bỏ qua $skippedCount tài khoản)"
            } else {
                ""
            }
            _statusBanner.value = "Đã mở ${prepared.size} tài khoản ($slotLabels)$aiNote$limitNote."
        }
    }

    companion object {
        fun assignDistinctSlotsForBatch(
            accounts: List<UnifiedFacebookAccount>,
            slotCount: Int = IsolatedProcessBridge.SLOT_COUNT
        ): List<Pair<UnifiedFacebookAccount, Int>> {
            val safeSlotCount = slotCount.coerceAtLeast(1)
            val unique = accounts.distinctBy { it.profile.profileId }.take(safeSlotCount)
            val usedSlots = mutableSetOf<Int>()
            return unique.map { account ->
                val preferred = (account.space?.processSlotIndex ?: account.app.isolatedSlotIndex)
                    .coerceIn(0, safeSlotCount - 1)
                val assigned = if (preferred !in usedSlots) {
                    preferred
                } else {
                    (0 until safeSlotCount).first { it !in usedSlots }
                }
                usedSlots += assigned
                account to assigned
            }
        }

        fun pickLeastUsedSlotIndex(
            existingSpaces: List<VirtualSpaceEntity>,
            slotCount: Int = IsolatedProcessBridge.SLOT_COUNT
        ): Int {
            val safeSlotCount = slotCount.coerceAtLeast(1)
            val usage = IntArray(safeSlotCount)
            existingSpaces.forEach { space ->
                val idx = space.processSlotIndex
                if (idx in 0 until safeSlotCount) {
                    usage[idx]++
                }
            }
            var bestSlot = 0
            var minUsage = usage[0]
            for (i in 1 until safeSlotCount) {
                if (usage[i] < minUsage) {
                    minUsage = usage[i]
                    bestSlot = i
                }
            }
            return bestSlot
        }

        fun pickUnassignedVpnServer(
            pool: List<VpnServerEntity>,
            occupiedIps: Set<String>,
            preferredCountryCode: String? = null
        ): VpnServerEntity? {
            val available = pool.filter { it.ip.isNotBlank() && !occupiedIps.contains(it.ip) }
            if (available.isEmpty()) return null
            val cleanCode = preferredCountryCode?.trim().orEmpty()
            val countryFiltered = if (cleanCode.isNotBlank() && !cleanCode.equals("AUTO", ignoreCase = true)) {
                available.filter { it.countryShort.equals(cleanCode, ignoreCase = true) }
            } else {
                available
            }
            val candidates = countryFiltered.ifEmpty { available }
            return candidates.filter { it.pingMs > 0 }.minByOrNull { it.pingMs }
                ?: candidates.maxByOrNull { it.score }
                ?: candidates.firstOrNull()
        }
    }
}
