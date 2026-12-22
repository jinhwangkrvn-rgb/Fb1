package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import com.example.data.ai.GroqDiagnosticClient
import com.example.data.ai.GroqDiagnosticStatus
import com.example.data.ai.GroqPingDiagnosticResult
import com.example.ui.components.GroqApiDiagnosticCard
import com.example.ui.theme.PrismVaultTheme
import java.net.UnknownHostException
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GroqDiagnosticUiRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `diagnostic card displays status error and triggers ping action`() {
        var pingClicked = false
        val sampleErrorResult = GroqPingDiagnosticResult(
            status = GroqDiagnosticStatus.AUTH_ERROR,
            envKeyPresent = true,
            maskedKeyPreview = "gsk_••••1234 (56 ký tự)",
            httpCode = 401,
            latencyMs = 142L,
            responseText = "Invalid API Key [invalid_request_error/invalid_api_key]",
            statusMessage = "API Key bị từ chối (HTTP 401): Invalid API Key",
            checkedAtLabel = "10:30:00"
        )

        composeTestRule.setContent {
            PrismVaultTheme {
                GroqApiDiagnosticCard(
                    diagnostic = sampleErrorResult,
                    onPingEnvKey = { pingClicked = true }
                )
            }
        }

        composeTestRule.onNodeWithTag("groq_diagnostic_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("groq_diagnostic_status_badge")
            .assertTextContains("SAI KEY • HTTP 401")
        composeTestRule.onNodeWithTag("groq_diagnostic_status_message")
            .assertTextContains("Invalid API Key", substring = true)
        composeTestRule.onNodeWithTag("groq_diagnostic_ping_button").performClick()

        assertTrue(pingClicked)
    }

    @Test
    fun `groq diagnostic client handles missing key, success pong, http 401, and network error`() = runTest {
        val missingRes = GroqDiagnosticClient.pingGroqApi(
            rawApiKey = "GROQ_API_KEY_DEFAULT_VALUE"
        )
        assertEquals(GroqDiagnosticStatus.MISSING_KEY, missingRes.status)
        assertFalse(missingRes.envKeyPresent)
        assertTrue(missingRes.statusMessage.contains("GROQ_API_KEY"))

        val jsonMediaType = "application/json; charset=utf-8".toMediaType()
        val okClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                assertEquals("Bearer gsk_test_1234567890", req.header("Authorization"))
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(
                        """{"id":"chatcmpl-1","model":"llama-3.1-8b-instant","choices":[{"message":{"role":"assistant","content":"PONG"}}]}"""
                            .toResponseBody(jsonMediaType)
                    )
                    .build()
            }
            .build()

        val okRes = GroqDiagnosticClient.pingGroqApi(
            rawApiKey = "gsk_test_1234567890",
            httpClient = okClient
        )
        assertEquals(GroqDiagnosticStatus.SUCCESS, okRes.status)
        assertTrue(okRes.envKeyPresent)
        assertEquals(200, okRes.httpCode)
        assertEquals("PONG", okRes.responseText)
        assertTrue(okRes.maskedKeyPreview.startsWith("gsk_••••7890"))

        val authErrClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(401)
                    .message("Unauthorized")
                    .body(
                        """{"error":{"message":"Invalid API Key","type":"invalid_request_error","code":"invalid_api_key"}}"""
                            .toResponseBody(jsonMediaType)
                    )
                    .build()
            }
            .build()

        val authRes = GroqDiagnosticClient.pingGroqApi(
            rawApiKey = "gsk_bad_key_9999",
            httpClient = authErrClient
        )
        assertEquals(GroqDiagnosticStatus.AUTH_ERROR, authRes.status)
        assertEquals(401, authRes.httpCode)
        assertTrue(authRes.statusMessage.contains("Invalid API Key"))

        val netErrClient = OkHttpClient.Builder()
            .addInterceptor { _ ->
                throw UnknownHostException("Unable to resolve host api.groq.com")
            }
            .build()

        val netRes = GroqDiagnosticClient.pingGroqApi(
            rawApiKey = "gsk_net_key_1234",
            httpClient = netErrClient
        )
        assertEquals(GroqDiagnosticStatus.NETWORK_ERROR, netRes.status)
        assertTrue(netRes.statusMessage.contains("UnknownHostException"))
    }

    @Test
    fun `ai panel allows toggling autofill permissions, entering birthday mm_dd_yyyy, and saving policy`() {
        val sampleAgent = com.example.data.local.AiAgentEntity(
            agentId = "groq_default",
            agentName = "Groq Llama 4 Scout Agent",
            roleDescription = "Auto-Fill",
            provider = "Groq",
            apiKey = "gsk_test_12345",
            endpointUrl = "https://api.groq.com/openai/v1/chat/completions",
            modelName = "meta-llama/llama-4-scout-17b-16e-instruct",
            systemPrompt = "Ưu tiên điền nhanh",
            isActive = true,
            isAutoFillAssigned = true
        )
        var savedAgentId = ""
        var savedBirthday = ""
        var savedCan282 = true
        var savedAutoSubmit = true

        composeTestRule.setContent {
            PrismVaultTheme {
                com.example.ui.screens.AiAgentsHubScreen(
                    aiAgents = listOf(sampleAgent),
                    agentState = com.example.ui.viewmodel.AiAgentUiState.Idle,
                    totalSpacesCount = 1,
                    totalTasksCount = 0,
                    chatMessages = emptyList(),
                    chatError = null,
                    isChatSending = false,
                    onSaveAgent = { _, _, _, _, _, _, _, _, _ -> },
                    onDeleteAgent = {},
                    onRunAgentDirective = {},
                    onResetAgent = {},
                    onGoToCreatedSpace = {},
                    onSendChat = {},
                    onResetChat = {},
                    groqDiagnostic = GroqPingDiagnosticResult(
                        status = GroqDiagnosticStatus.SUCCESS,
                        envKeyPresent = true,
                        maskedKeyPreview = "gsk_••••2345",
                        statusMessage = "OK"
                    ),
                    autoFillAgent = sampleAgent,
                    onUpdateAutoFillPolicy = { id, _, _, _, can282, _, autoSubmit, _, birthday, _, _ ->
                        savedAgentId = id
                        savedCan282 = can282
                        savedAutoSubmit = autoSubmit
                        savedBirthday = birthday
                    }
                )
            }
        }

        composeTestRule.onNodeWithTag("ai_agents_lazy_column")
            .performScrollToNode(hasTestTag("autofill_agent_control_card"))
        composeTestRule.onNodeWithTag("autofill_agent_control_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("perm_toggle_checkpoint282")
            .performScrollTo()
            .performClick()
        composeTestRule.onNodeWithTag("perm_toggle_autosubmit")
            .performScrollTo()
            .performClick()
        composeTestRule.onNodeWithTag("autofill_birthday_input")
            .performScrollTo()
            .performTextReplacement("05/19/1997")
        composeTestRule.onNodeWithTag("save_autofill_policy_button")
            .performScrollTo()
            .performClick()

        assertEquals("groq_default", savedAgentId)
        assertFalse(savedCan282)
        assertFalse(savedAutoSubmit)
        assertEquals("05/19/1997", savedBirthday)
    }

    @Test
    fun `diagnostic client rejects literal GROQ_API_KEY variable name and diagnostic card supports quick save`() = runTest {
        assertEquals("", com.example.data.ai.GroqAgentConfig.sanitizeApiKey("GROQ_API_KEY"))
        val varNameRes = GroqDiagnosticClient.pingGroqApi(rawApiKey = "GROQ_API_KEY")
        assertEquals(GroqDiagnosticStatus.MISSING_KEY, varNameRes.status)
        assertTrue(varNameRes.statusMessage.contains("tên biến"))

        var quickSavedKey = ""
        composeTestRule.setContent {
            PrismVaultTheme {
                GroqApiDiagnosticCard(
                    diagnostic = varNameRes,
                    onPingEnvKey = {},
                    onQuickSaveGroqKey = { quickSavedKey = it }
                )
            }
        }

        composeTestRule.onNodeWithTag("groq_quick_key_input")
            .performTextReplacement("gsk_real_user_token_12345")
        composeTestRule.onNodeWithTag("groq_quick_save_ping_button")
            .performClick()

        assertEquals("gsk_real_user_token_12345", quickSavedKey)
    }

    @Test
    fun `ai panel auto-pings saved explicit agent key on launch when env key is absent`() {
        val explicitAgent = com.example.data.local.AiAgentEntity(
            agentId = "groq_manual",
            agentName = "My Groq Agent",
            roleDescription = "Auto-Fill",
            provider = "Groq",
            apiKey = "gsk_manual_key_9999",
            endpointUrl = "https://api.groq.com/openai/v1/chat/completions",
            modelName = "meta-llama/llama-4-scout-17b-16e-instruct",
            systemPrompt = "",
            isActive = true,
            isAutoFillAssigned = true
        )
        var pingedAgentId = ""
        var pingedEnv = false

        composeTestRule.setContent {
            PrismVaultTheme {
                com.example.ui.screens.AiAgentsHubScreen(
                    aiAgents = listOf(explicitAgent),
                    agentState = com.example.ui.viewmodel.AiAgentUiState.Idle,
                    totalSpacesCount = 1,
                    totalTasksCount = 0,
                    chatMessages = emptyList(),
                    chatError = null,
                    isChatSending = false,
                    onSaveAgent = { _, _, _, _, _, _, _, _, _ -> },
                    onDeleteAgent = {},
                    onRunAgentDirective = {},
                    onResetAgent = {},
                    onGoToCreatedSpace = {},
                    onSendChat = {},
                    onResetChat = {},
                    groqDiagnostic = GroqPingDiagnosticResult(status = GroqDiagnosticStatus.IDLE),
                    onPingGroqEnv = { pingedEnv = true },
                    onPingAgent = { pingedAgentId = it.agentId },
                    autoFillAgent = explicitAgent
                )
            }
        }

        composeTestRule.waitForIdle()
        assertEquals("groq_manual", pingedAgentId)
        assertFalse(pingedEnv)
    }

    @Test
    fun `ai panel allows configuring secondary agent permissions independently and shows routing summary`() {
        val primaryAgent = com.example.data.local.AiAgentEntity(
            agentId = "groq_main",
            agentName = "Groq Main",
            roleDescription = "Form & OTP",
            provider = "Groq",
            apiKey = "gsk_main_1234",
            endpointUrl = "https://api.groq.com/openai/v1/chat/completions",
            modelName = "llama-3.3-70b-versatile",
            systemPrompt = "",
            isActive = true,
            isAutoFillAssigned = true,
            canAutoFillPersona = true,
            canAutoFillOtp = true,
            canSolveCaptcha = false,
            canHandleCheckpoint282 = false,
            canAutoTapAndDrag = true
        )
        val captchaSpecialist = com.example.data.local.AiAgentEntity(
            agentId = "vision_282",
            agentName = "Vision 282",
            roleDescription = "Captcha & 282",
            provider = "OpenAI GPT-4",
            apiKey = "sk-vision-5678",
            endpointUrl = "https://api.openai.com/v1/chat/completions",
            modelName = "gpt-4o",
            systemPrompt = "",
            isActive = true,
            isAutoFillAssigned = false,
            canAutoFillPersona = false,
            canAutoFillOtp = false,
            canSolveCaptcha = true,
            canHandleCheckpoint282 = true,
            canAutoTapAndDrag = false
        )
        var savedId = ""
        var savedCaptcha = false
        var reassignedId = ""

        composeTestRule.setContent {
            PrismVaultTheme {
                com.example.ui.screens.AiAgentsHubScreen(
                    aiAgents = listOf(primaryAgent, captchaSpecialist),
                    agentState = com.example.ui.viewmodel.AiAgentUiState.Idle,
                    totalSpacesCount = 1,
                    totalTasksCount = 0,
                    chatMessages = emptyList(),
                    chatError = null,
                    isChatSending = false,
                    onSaveAgent = { _, _, _, _, _, _, _, _, _ -> },
                    onDeleteAgent = {},
                    onRunAgentDirective = {},
                    onResetAgent = {},
                    onGoToCreatedSpace = {},
                    onSendChat = {},
                    onResetChat = {},
                    groqDiagnostic = GroqPingDiagnosticResult(
                        status = GroqDiagnosticStatus.SUCCESS,
                        envKeyPresent = true,
                        maskedKeyPreview = "gsk_••••1234",
                        statusMessage = "OK"
                    ),
                    autoFillAgent = primaryAgent,
                    onAssignAutoFillAgent = { reassignedId = it },
                    onUpdateAutoFillPolicy = { id, _, _, captcha, _, _, _, _, _, _, _ ->
                        savedId = id
                        savedCaptcha = captcha
                    }
                )
            }
        }

        composeTestRule.onNodeWithTag("ai_agents_lazy_column")
            .performScrollToNode(hasTestTag("autofill_routing_summary_box"))
        composeTestRule.onNodeWithTag("autofill_routing_summary_box").assertIsDisplayed()
        composeTestRule.onNodeWithText("ML Kit OCR (0 token) → Vision 282", substring = true)
            .performScrollTo()
            .assertIsDisplayed()

        composeTestRule.onNodeWithTag("autofill_assign_chip_vision_282")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        // Selecting chip for permission editing must not wipe primary assignment
        assertEquals("", reassignedId)
        composeTestRule.onNodeWithText("Đang cấu hình: Vision 282", substring = true)
            .performScrollTo()
            .assertIsDisplayed()

        composeTestRule.onNodeWithTag("save_autofill_policy_button")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals("vision_282", savedId)
        assertTrue(savedCaptcha)
    }

    @Test
    fun `ai panel live mlkit ocr debug card displays pre-groq ocr text numbers handoff payload and supports pause and clear`() {
        val eventsState = androidx.compose.runtime.mutableStateOf<List<com.example.isolation.MlKitOcrDebugEvent>>(emptyList())
        val pausedState = androidx.compose.runtime.mutableStateOf(false)

        composeTestRule.setContent {
            PrismVaultTheme {
                com.example.ui.screens.AiAgentsHubScreen(
                    aiAgents = emptyList(),
                    agentState = com.example.ui.viewmodel.AiAgentUiState.Idle,
                    totalSpacesCount = 1,
                    totalTasksCount = 0,
                    chatMessages = emptyList(),
                    chatError = null,
                    isChatSending = false,
                    onSaveAgent = { _, _, _, _, _, _, _, _, _ -> },
                    onDeleteAgent = {},
                    onRunAgentDirective = {},
                    onResetAgent = {},
                    onGoToCreatedSpace = {},
                    onSendChat = {},
                    onResetChat = {},
                    groqDiagnostic = GroqPingDiagnosticResult(status = GroqDiagnosticStatus.IDLE),
                    mlKitOcrEvents = eventsState.value,
                    isMlKitOcrPaused = pausedState.value,
                    onToggleMlKitOcrPause = { pausedState.value = !pausedState.value },
                    onClearMlKitOcrEvents = { eventsState.value = emptyList() }
                )
            }
        }

        composeTestRule.onNodeWithTag("ai_agents_lazy_column")
            .performScrollToNode(hasTestTag("mlkit_ocr_debug_card"))
        composeTestRule.onNodeWithTag("mlkit_ocr_debug_empty_state").assertIsDisplayed()

        val preGroqEvent = com.example.isolation.MlKitOcrDebugEvent(
            eventId = "live_1",
            timestampMs = 1_700_000_005_000L,
            slotIndex = 1,
            appName = "Facebook",
            pageUrl = "https://m.facebook.com/checkpoint/",
            usedCroppedRegion = true,
            cropSummary = "Crop(0.10,0.20..0.90,0.42)",
            rawRecognizedLines = listOf("Code: 849201", "Enter the numbers"),
            rawRecognizedNumbers = listOf("849201"),
            selectedCandidate = "849201",
            detectedNumber = "849201",
            phase = com.example.isolation.MlKitOcrHandoffPhase.OCR_RECOGNIZED_PRE_GROQ,
            targetAgentName = "Groq Agent",
            targetAgentProvider = "Groq",
            targetAgentModel = "meta-llama/llama-4-scout-17b-16e-instruct",
            promptPayloadToAgent = "Ứng viên chính ML Kit đọc được: 849201. Các số ML Kit đọc được: 849201."
        )

        composeTestRule.runOnIdle {
            eventsState.value = listOf(preGroqEvent)
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("mlkit_ocr_latest_capture_card")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("mlkit_ocr_latest_raw_text")
            .assertTextContains("Code: 849201", substring = true)
        composeTestRule.onNodeWithTag("mlkit_ocr_latest_numbers")
            .assertTextContains("849201", substring = true)
        composeTestRule.onNodeWithTag("mlkit_ocr_handoff_payload")
            .assertTextContains("Ứng viên chính ML Kit đọc được: 849201", substring = true)
        composeTestRule.onNodeWithTag("mlkit_ocr_agent_response")
            .assertTextContains("Đang chờ Groq Agent", substring = true)

        // Simulate Groq response arriving for the same OCR event
        composeTestRule.runOnIdle {
            eventsState.value = listOf(
                preGroqEvent.copy(
                    phase = com.example.isolation.MlKitOcrHandoffPhase.GROQ_AGENT_RESPONDED,
                    agentResponseSummary = "type=TEXT_CAPTCHA • text='849201'"
                )
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("mlkit_ocr_agent_response")
            .assertTextContains("type=TEXT_CAPTCHA", substring = true)

        // Toggle Pause
        composeTestRule.onNodeWithTag("mlkit_ocr_debug_pause_button")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertTrue(pausedState.value)

        // Clear logs -> returns to empty state
        composeTestRule.onNodeWithTag("mlkit_ocr_debug_clear_button")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertTrue(eventsState.value.isEmpty())
        composeTestRule.onNodeWithTag("mlkit_ocr_debug_empty_state")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun `ai agent editor dialog fetches models from endpoint filters free models and saves chosen model`() {
        var savedProvider = ""
        var savedEndpoint = ""
        var savedModel = ""
        var requestedModelsUrl = ""

        val fakeFetchedModels = listOf(
            com.example.data.ai.AiModelOption(
                id = "google/gemma-3-27b-it:free",
                displayName = "Gemma 3 27B Free",
                provider = "OpenRouter",
                isFree = true,
                supportsVision = true,
                note = "FREE • Vision"
            ),
            com.example.data.ai.AiModelOption(
                id = "qwen/qwen3-coder:free",
                displayName = "Qwen 3 Coder Free",
                provider = "OpenRouter",
                isFree = true,
                supportsVision = false,
                note = "FREE"
            ),
            com.example.data.ai.AiModelOption(
                id = "anthropic/claude-3.7-sonnet",
                displayName = "Claude 3.7 Sonnet",
                provider = "OpenRouter",
                isFree = false,
                supportsVision = true,
                note = "Paid/Key"
            )
        )

        composeTestRule.setContent {
            PrismVaultTheme {
                com.example.ui.screens.AiAgentsHubScreen(
                    aiAgents = emptyList(),
                    agentState = com.example.ui.viewmodel.AiAgentUiState.Idle,
                    totalSpacesCount = 1,
                    totalTasksCount = 0,
                    chatMessages = emptyList(),
                    chatError = null,
                    isChatSending = false,
                    onSaveAgent = { _, _, _, prov, _, url, model, _, _ ->
                        savedProvider = prov
                        savedEndpoint = url
                        savedModel = model
                    },
                    onDeleteAgent = {},
                    onRunAgentDirective = {},
                    onResetAgent = {},
                    onGoToCreatedSpace = {},
                    onSendChat = {},
                    onResetChat = {},
                    groqDiagnostic = GroqPingDiagnosticResult(status = GroqDiagnosticStatus.IDLE),
                    onFetchModelsCatalog = { modelsUrl, _, _ ->
                        requestedModelsUrl = modelsUrl
                        com.example.data.ai.AiModelFetchResult(
                            modelsEndpointUrl = modelsUrl,
                            models = fakeFetchedModels,
                            fetchedFromNetwork = true,
                            statusMessage = "Đã tải 3 model (2 model Free) từ $modelsUrl",
                            isError = false
                        )
                    }
                )
            }
        }

        composeTestRule.onNodeWithTag("add_ai_agent_button")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("provider_chip_openrouter")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("models_endpoint_url_input")
            .assertTextContains("https://openrouter.ai/api/v1/models", substring = true)

        composeTestRule.onNodeWithTag("fetch_models_endpoint_button")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        assertEquals("https://openrouter.ai/api/v1/models", requestedModelsUrl)
        composeTestRule.onNodeWithTag("models_fetch_status_text")
            .assertTextContains("2 model Free", substring = true)

        // By default "Chỉ model Free" is ON -> paid model is hidden while free models are visible
        composeTestRule.onNodeWithTag("model_option_qwen_qwen3-coder_free")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("agent_model_name_input")
            .assertTextContains("qwen/qwen3-coder:free", substring = true)

        composeTestRule.onNodeWithTag("save_ai_agent_confirm_button").performClick()
        composeTestRule.waitForIdle()

        assertEquals("OpenRouter", savedProvider)
        assertEquals("https://openrouter.ai/api/v1/chat/completions", savedEndpoint)
        assertEquals("qwen/qwen3-coder:free", savedModel)
    }

    @Test
    fun `nvidia diagnostic client handles nvapi ping and strips thinking tags`() = runTest {
        val jsonMediaType = "application/json; charset=utf-8".toMediaType()
        val okClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                assertEquals("Bearer nvapi-ok-12345678", req.header("Authorization"))
                assertEquals(
                    com.example.data.ai.GroqAgentConfig.NVIDIA_CHAT_COMPLETIONS_ENDPOINT,
                    req.url.toString()
                )
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(
                        """{"model":"meta/llama-3.1-8b-instruct","choices":[{"message":{"role":"assistant","content":"<think>checking</think>PONG"}}]}"""
                            .toResponseBody(jsonMediaType)
                    )
                    .build()
            }
            .build()

        val okRes = GroqDiagnosticClient.pingNvidiaApi(
            rawApiKey = "nvapi-ok-12345678",
            httpClient = okClient
        )
        assertEquals(GroqDiagnosticStatus.SUCCESS, okRes.status)
        assertEquals("PONG", okRes.responseText)
        assertTrue(okRes.statusMessage.contains("NVIDIA NIM"))
        assertTrue(okRes.maskedKeyPreview.startsWith("nvap••••5678"))
    }

    @Test
    fun `accounts screen supports multi select and batch isolated launch`() {
        val space1 = com.example.data.local.VirtualSpaceEntity(
            spaceId = "sp_1",
            spaceName = "Space 1",
            processSlotIndex = 0,
            isActive = true
        )
        val app1 = com.example.data.local.ClonedAppEntity(
            appId = "app_1",
            spaceId = "sp_1",
            blueprintKey = "facebook",
            displayName = "Facebook",
            packageName = "com.facebook.katana",
            launchUrl = "https://m.facebook.com",
            accentHex = 0xFF1877F2,
            partitionRootPath = "/tmp/p1",
            isolatedSlotIndex = 0,
            isolatedToken = "tok_1"
        )
        val prof1 = com.example.data.local.ContainerProfileEntity(
            profileId = "prof_1",
            appId = "app_1",
            profileName = "Acc 1",
            aliasHandle = "@acc1",
            partitionSuffix = "p1",
            avatarColorHex = 0xFF1877F2,
            userAgentPreset = "GALAXY_S25_ULTRA"
        )
        val prof2 = com.example.data.local.ContainerProfileEntity(
            profileId = "prof_2",
            appId = "app_1",
            profileName = "Acc 2",
            aliasHandle = "@acc2",
            partitionSuffix = "p2",
            avatarColorHex = 0xFF1877F2,
            userAgentPreset = "GALAXY_S25_ULTRA"
        )
        val accounts = listOf(
            com.example.ui.viewmodel.UnifiedFacebookAccount(
                accountId = "fb_1",
                space = space1,
                app = app1,
                profile = prof1,
                uid = "100001",
                password = "pass1",
                email = "a1@example.com",
                twoFactorSecret = "",
                cookieString = "c_user=100001;",
                configSpec = "",
                status = "LIVE",
                updatedAt = 1L
            ),
            com.example.ui.viewmodel.UnifiedFacebookAccount(
                accountId = "fb_2",
                space = space1,
                app = app1,
                profile = prof2,
                uid = "100002",
                password = "pass2",
                email = "a2@example.com",
                twoFactorSecret = "",
                cookieString = "c_user=100002;",
                configSpec = "",
                status = "LIVE",
                updatedAt = 2L
            )
        )

        var launchedProfiles: List<String> = emptyList()
        var launchedWithAi = false

        composeTestRule.setContent {
            PrismVaultTheme {
                com.example.ui.screens.AccountsScreen(
                    accounts = accounts,
                    spaces = listOf(space1),
                    activeSpaceId = "sp_1",
                    statusBanner = null,
                    batchWallCheckState = com.example.data.accounts.BatchWallCheckState(),
                    onStartBatchWallCheck = {},
                    onCancelBatchWallCheck = {},
                    onDismissBatchWallCheck = {},
                    onDismissBanner = {},
                    onSaveAccount = { _, _, _, _, _, _, _, _, _, _, _, _ -> },
                    onImportAccountsText = { _, _, _ -> },
                    onExportText = { "" },
                    onShareExport = { _, _, _ -> },
                    onLaunchIsolated = {},
                    onLaunchBatchIsolated = { list, ai ->
                        launchedProfiles = list.map { it.profile.profileId }
                        launchedWithAi = ai
                    },
                    onOpenWebDock = {},
                    onDeleteAccount = { _, _ -> }
                )
            }
        }

        composeTestRule.onNodeWithTag("accounts_select_all_button")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("accounts_batch_selection_bar")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("accounts_batch_launch_selected_button")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        assertEquals(listOf("prof_1", "prof_2"), launchedProfiles)
        assertFalse(launchedWithAi)

        val slotAssignments = com.example.ui.viewmodel.VaultViewModel.assignDistinctSlotsForBatch(accounts, 4)
        assertEquals(listOf(0, 1), slotAssignments.map { it.second })
    }
}
