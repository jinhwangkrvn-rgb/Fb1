package com.example.isolation

import android.content.Context
import android.os.SystemClock
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.webkit.CookieManager
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.example.data.accounts.FacebookAccountCodec
import com.example.data.ai.AutoFillCapability
import com.example.data.ai.FirebaseGeminiFormAgent
import com.example.data.ai.GeminiFormStepPlan
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

internal data class AiLoopMutableCounters(
    var idleCount: Int = 0,
    var scrollOrIdleToRegCount: Int = 0,
    var navigatedDirectReg: Boolean = false,
    var hasSubmittedSignupOrConsent: Boolean = false,
    var lastAutoFilledOtp: String = "",
    var otpSubmitAttemptsForSameCode: Int = 0,
    var lastSelfieAttemptAt: Long = 0L,
    var selfieUploadAttempts: Int = 0,
    var visionAttemptCount: Int = 0,
    var visionNavFallbackCount: Int = 0,
    var lastVisionActionHint: String = "",
    var lastActionSignature: String = "",
    var consecutiveSameActionCount: Int = 0,
    var lastMlKitCaptchaUrl: String = "",
    var mlKitCaptchaAttemptsOnUrl: Int = 0,
    var incorrectPwdRecoverCount: Int = 0,
    var hasEnteredRegFlow: Boolean = false,
    var geminiFormAssistCount: Int = 0,
    var lastGeminiAssistHint: String = "",
    var hasCompleted282Submit: Boolean = false
)

internal enum class LoopStepControl {
    PROCEED,
    CONTINUE,
    BREAK
}

internal interface AiAutomationHost {
    val appContext: Context
    val hostSlotIndex: Int
    val hostAppName: String
    val hostProfileName: String
    val hostVpnCountryShort: String?
    val hostGeoCountryCode: String
    val hostLinkedUid: String
    val hostLinkedEmail: String
    val hostLinked2fa: String
    val hostIsFacebookApp: Boolean
    val hostInitialUrl: String
    val hostContainerSwitchedInSlot: Boolean

    val hostStartupConfigJob: Job?
    val hostMainWebView: WebView?
    val hostRendererCrashed: Boolean
    var hostIsPageLoading: Boolean
    var hostIsAiRunning: Boolean
    var hostIsWaitingForOtpPoll: Boolean
    var hostShowTempMailInboxDialog: Boolean
    var hostAiStatusText: String
    var hostCurrentUrl: String
    var hostActiveSwarmAgent: SwarmAgentRole
    var hostActiveExecutingAgent: CustomAiAgentConfig
    var hostActiveExecutingRoleLabel: String
    val hostLatestAgentConfig: CustomAiAgentConfig
    var hostActivePersona: IsolatedAiPersona
    var hostMailboxSession: TempMailboxSession?
    var hostIsEmailLockedForSession: Boolean
    var hostHasResetVookMailStorage: Boolean
    val hostVookMailWebView: WebView?
    val hostVookMailCrashExhausted: Boolean
    val hostActiveTempMailProvider: TempMailProvider get() = TempMailProvider.VOOKMAIL
    val hostSelfieDeliveredCount: Int get() = 0
    val hostHasCachedSelfieUri: Boolean get() = false

    fun selectAgentForCapability(capability: AutoFillCapability): CustomAiAgentConfig?

    suspend fun awaitLiveMailboxSession(
        preferredLocalPart: String,
        resetExistingSession: Boolean,
        previousEmail: String
    ): TempMailboxSession

    suspend fun triggerSelfieUpload(wv: WebView?)
}

internal object IsolatedAiAutomationExecutor {

    private val englishHeaders = mapOf("Accept-Language" to "en-US,en;q=0.9")
    private const val TARGET_HOME_URL = "https://m.facebook.com/?locale=en_US"
    private const val TARGET_REG_URL = "https://m.facebook.com/reg/?locale=en_US"
    private val blockedRecoveryRegex = Regex(
        "find my account|find your account|find account|already have an account|i already have an account|tìm tài khoản|đã có tài khoản",
        RegexOption.IGNORE_CASE
    )
    private val splashGetStartedRegex = Regex(
        "\\b(get started|bắt đầu)\\b",
        RegexOption.IGNORE_CASE
    )
    private val backOrCancelControlRegex = Regex(
        "^(back|go back|navigate up|previous|cancel|quay lại|trở lại|hủy)$",
        RegexOption.IGNORE_CASE
    )

    internal fun decodeJsStringResult(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed == "null" || trimmed == "undefined") return ""
        if (trimmed.length >= 2 && trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
            val inner = trimmed.substring(1, trimmed.length - 1)
            val sb = StringBuilder(inner.length)
            var i = 0
            while (i < inner.length) {
                val c = inner[i]
                if (c == '\\' && i + 1 < inner.length) {
                    when (val nxt = inner[i + 1]) {
                        '"' -> { sb.append('"'); i += 2 }
                        '\\' -> { sb.append('\\'); i += 2 }
                        '/' -> { sb.append('/'); i += 2 }
                        'b' -> { sb.append('\b'); i += 2 }
                        'n' -> { sb.append('\n'); i += 2 }
                        'r' -> { sb.append('\r'); i += 2 }
                        't' -> { sb.append('\t'); i += 2 }
                        'u' -> {
                            if (i + 5 < inner.length) {
                                val hex = inner.substring(i + 2, i + 6)
                                val cp = hex.toIntOrNull(16)
                                if (cp != null) {
                                    sb.append(cp.toChar())
                                    i += 6
                                } else {
                                    sb.append(c)
                                    i++
                                }
                            } else {
                                sb.append(c)
                                i++
                            }
                        }
                        else -> { sb.append(nxt); i += 2 }
                    }
                } else {
                    sb.append(c)
                    i++
                }
            }
            return sb.toString()
        }
        return trimmed
    }

    internal fun isEnteredRegFlowSignal(
        rawAction: String,
        planTag: String,
        currentUrl: String
    ): Boolean {
        val isRecoveryUrl = currentUrl.contains("/login/identify", ignoreCase = true) ||
            currentUrl.contains("/recover/", ignoreCase = true)
        if (!isRecoveryUrl && (
                currentUrl.contains("signup", ignoreCase = true) ||
                currentUrl.contains("create_account", ignoreCase = true) ||
                currentUrl.contains("webcreateaccount", ignoreCase = true) ||
                currentUrl.contains("/lifecycle/", ignoreCase = true) ||
                currentUrl.contains("r.php", ignoreCase = true) ||
                currentUrl.contains("/nt/", ignoreCase = true) ||
                currentUrl.contains("consent", ignoreCase = true) ||
                currentUrl.contains("confirm", ignoreCase = true) ||
                currentUrl.contains("save-device", ignoreCase = true) ||
                currentUrl.contains("checkpoint", ignoreCase = true) ||
                currentUrl.contains("welcome", ignoreCase = true)
            )
        ) {
            return true
        }
        if (rawAction in setOf(
                "HUMAN_TYPE_FIELD",
                "HUMAN_SELECT_VALUE",
                "SWITCH_TO_EMAIL",
                "TERMS_AGREE_ALL",
                "TERMS_TOGGLED",
                "PRONOUN_SELECTED",
                "FILLED",
                "FILLED_AND_NEXT",
                "NEXT_STEP",
                "CREATING_ACCOUNT",
                "WAIT_OTP",
                "MLKIT_AUTOFILL_CAPTCHA",
                "NEED_VISION_CAPTCHA",
                "NEED_SELFIE_UPLOAD",
                "CHECKPOINT_282_COMPLETED",
                "INCORRECT_PWD_TRY_AGAIN",
                "REFRESH_FOR_OTP",
                "ACCOUNT_CREATED_SUCCESS"
            )
        ) {
            return true
        }
        return planTag in setOf(
            "CLICKED_GET_STARTED",
            "CLICKED_CREATE",
            "SWITCH_TO_EMAIL",
            "GENDER_SELECTED",
            "PRONOUN_SELECTED",
            "TERMS_AGREE_ALL",
            "TERMS_TOGGLED",
            "FILLED_AND_NEXT",
            "NEXT_STEP",
            "INCORRECT_PWD_TRY_AGAIN"
        )
    }

    internal fun shouldReloadRegOnFindAccountRecovery(
        currentUrl: String,
        hasEnteredRegFlow: Boolean
    ): Boolean {
        val isExplicitRecoveryUrl = currentUrl.contains("/login/identify", ignoreCase = true) ||
            currentUrl.contains("/recover/", ignoreCase = true)
        return !hasEnteredRegFlow || isExplicitRecoveryUrl
    }

    suspend fun runAutomationLoop(
        host: AiAutomationHost,
        regeneratePersona: Boolean
    ) {
        try {
            val activeInitJob = host.hostStartupConfigJob
            if (activeInitJob?.isActive == true) {
                host.hostAiStatusText = "Đang hoàn tất cấu hình AI & VookMail mới..."
                activeInitJob.join()
            }
            if (regeneratePersona || (host.hostMailboxSession == null && host.hostLinkedEmail.isBlank() && !host.hostIsEmailLockedForSession)) {
                val cfgSnapshot = host.selectAgentForCapability(AutoFillCapability.PERSONA) ?: host.hostLatestAgentConfig
                host.hostActiveExecutingAgent = cfgSnapshot
                host.hostActiveExecutingRoleLabel = AutoFillCapability.PERSONA.label
                host.hostAiStatusText = "[${cfgSnapshot.agentName.ifBlank { "Persona AI" }}] Đang suy nghĩ persona & đồng bộ VookMail mới..."
                val prevEmail = host.hostMailboxSession?.address.orEmpty()
                val shouldResetStorage = regeneratePersona || (!host.hostHasResetVookMailStorage && host.hostContainerSwitchedInSlot)
                val (generated, liveSession) = supervisorScope {
                    val personaTask = async {
                        IsolatedAiPersonaEngine.generatePersona(
                            context = host.appContext,
                            profileName = host.hostProfileName,
                            countryHint = host.hostVpnCountryShort ?: host.hostGeoCountryCode,
                            agentConfig = cfgSnapshot
                        ).first
                    }
                    val mailTask = async {
                        host.awaitLiveMailboxSession(
                            preferredLocalPart = host.hostProfileName,
                            resetExistingSession = shouldResetStorage,
                            previousEmail = if (regeneratePersona) prevEmail else ""
                        )
                    }
                    personaTask.await() to mailTask.await()
                }
                host.hostActivePersona = generated.copy(email = liveSession.address, uid = host.hostLinkedUid)
                host.hostMailboxSession = liveSession
                if (liveSession.isLiveVerified) {
                    host.hostHasResetVookMailStorage = true
                    host.hostIsEmailLockedForSession = true
                }
            }

            if (host.hostLinkedEmail.isBlank() && (!host.hostIsEmailLockedForSession || host.hostMailboxSession?.isLiveVerified != true)) {
                val vmWebNow = host.hostVookMailWebView
                val preSynced = if (vmWebNow != null && !host.hostVookMailCrashExhausted) {
                    IsolatedTempMailClient.syncLiveMailboxFromWebView(
                        webView = vmWebNow,
                        provider = host.hostMailboxSession?.provider ?: host.hostActiveTempMailProvider,
                        preferredLocalPart = host.hostActivePersona.fullName.ifBlank { host.hostProfileName },
                        ensureOpenMail = true,
                        timeoutMs = 5_500L
                    )
                } else null
                val liveChecked = if (preSynced != null && preSynced.isLiveVerified && preSynced.address.isNotBlank()) {
                    preSynced
                } else {
                    host.awaitLiveMailboxSession(
                        preferredLocalPart = host.hostActivePersona.fullName.ifBlank { host.hostProfileName },
                        resetExistingSession = !host.hostHasResetVookMailStorage && host.hostContainerSwitchedInSlot,
                        previousEmail = ""
                    )
                }
                if (liveChecked.isLiveVerified && liveChecked.address.isNotBlank()) {
                    host.hostActivePersona = host.hostActivePersona.copy(email = liveChecked.address)
                    host.hostMailboxSession = liveChecked
                    host.hostHasResetVookMailStorage = true
                    host.hostIsEmailLockedForSession = true
                }
            }

            if (host.hostIsFacebookApp) {
                host.hostAiStatusText = "AI đang kiểm tra ngôn ngữ English (US)..."
                host.hostMainWebView?.let { wv ->
                    ShieldInjectionEngine.enforceFacebookEnglishCookies()
                    wv.evaluateJavascript(IsolatedAiPersonaEngine.buildForceEnglishJs(), null)
                    val cur = wv.url.orEmpty()
                    if (!cur.contains("facebook.com", ignoreCase = true)) {
                        host.hostCurrentUrl = TARGET_HOME_URL
                        host.hostIsPageLoading = true
                        wv.loadUrl(TARGET_HOME_URL, englishHeaders)
                        delay(IsolatedTouchGestureExecutor.humanTriangularLong(1900L, 2700L))
                    }
                    // Organic warm-up & reading pause before interacting with landing page
                    delay(IsolatedTouchGestureExecutor.humanTriangularLong(1800L, 3200L))
                    if (Math.random() < 0.72 && IsolatedTouchGestureExecutor.performSwipeScroll(webView = wv, scrollUp = false)) {
                        delay(IsolatedTouchGestureExecutor.humanTriangularLong(580L, 1180L))
                    }
                }
            } else {
                host.hostMainWebView?.let { wv ->
                    val cur = wv.url.orEmpty()
                    if (cur.isBlank() || cur == "about:blank") {
                        host.hostCurrentUrl = host.hostInitialUrl
                        host.hostIsPageLoading = true
                        wv.loadUrl(host.hostInitialUrl)
                        delay(IsolatedTouchGestureExecutor.humanTriangularLong(1600L, 2400L))
                    }
                }
            }

            host.hostActiveSwarmAgent = SwarmAgentRole.DOM_FORM
            host.hostActiveExecutingAgent = host.selectAgentForCapability(AutoFillCapability.PERSONA) ?: host.hostLatestAgentConfig
            host.hostActiveExecutingRoleLabel = AutoFillCapability.PERSONA.label
            host.hostAiStatusText = "[${host.hostActiveExecutingAgent.agentName.ifBlank { "Form/DOM Agent" }}] Đang quan sát biểu mẫu..."
            delay(IsolatedTouchGestureExecutor.humanTriangularLong(340L, 680L))

            val counters = AiLoopMutableCounters()
            while (currentCoroutineContext().isActive && host.hostIsAiRunning && counters.idleCount < 24) {
                val control = runSingleAutomationIteration(host, counters)
                if (control == LoopStepControl.BREAK) break
            }

            if (host.hostIsAiRunning) {
                host.hostIsAiRunning = false
                host.hostAiStatusText = "AI đã hoàn tất lượt điền tự động cho '${host.hostActivePersona.fullName}'."
            }
        } catch (_: CancellationException) {
            host.hostIsAiRunning = false
        } catch (e: Exception) {
            host.hostIsAiRunning = false
            host.hostAiStatusText = "AI tạm dừng: ${e.localizedMessage ?: "Lỗi thao tác"}"
        } finally {
            host.hostIsWaitingForOtpPoll = false
        }
    }

    private suspend fun runSingleAutomationIteration(
        host: AiAutomationHost,
        counters: AiLoopMutableCounters
    ): LoopStepControl {
        val primaryAgentConfig = host.hostLatestAgentConfig
        val personaAgent = host.selectAgentForCapability(AutoFillCapability.PERSONA)
        val otpAgent = host.selectAgentForCapability(AutoFillCapability.OTP)
        val captchaAgent = host.selectAgentForCapability(AutoFillCapability.CAPTCHA)
        val checkpoint282Agent = host.selectAgentForCapability(AutoFillCapability.CHECKPOINT_282)
        val tapDragAgent = host.selectAgentForCapability(AutoFillCapability.TAP_DRAG)

        val effectiveStepPermissions = primaryAgentConfig.copy(
            canAutoFillPersona = personaAgent != null || primaryAgentConfig.canAutoFillPersona,
            canAutoFillOtp = otpAgent != null || primaryAgentConfig.canAutoFillOtp,
            canSolveCaptcha = captchaAgent != null || primaryAgentConfig.canSolveCaptcha,
            canHandleCheckpoint282 = checkpoint282Agent != null || personaAgent != null || primaryAgentConfig.canHandleCheckpoint282,
            canAutoTapAndDrag = tapDragAgent != null || primaryAgentConfig.canAutoTapAndDrag,
            autoSubmitForms = (personaAgent ?: primaryAgentConfig).autoSubmitForms,
            customBirthdayDdMmYyyy = personaAgent?.customBirthdayDdMmYyyy?.ifBlank { primaryAgentConfig.customBirthdayDdMmYyyy }
                ?: primaryAgentConfig.customBirthdayDdMmYyyy
        )

        val wv = host.hostMainWebView
        if (wv == null || host.hostRendererCrashed) {
            delay(800L)
            return LoopStepControl.CONTINUE
        }

        var waitChecks = 0
        while (currentCoroutineContext().isActive && host.hostIsAiRunning && host.hostIsPageLoading && waitChecks < 12) {
            delay(250L)
            waitChecks++
        }

        host.hostActiveSwarmAgent = SwarmAgentRole.DOM_FORM
        val rawJson = evaluateJsAsync(
            wv,
            IsolatedAiPersonaEngine.buildInspectNextHumanStepJs(host.hostActivePersona, effectiveStepPermissions)
        )
        val stepPlan = IsolatedAiPersonaEngine.parseHumanFormStepPlan(rawJson)
        val rawAction = stepPlan?.action.orEmpty()
        val rawStage = stepPlan?.stage.orEmpty()
        val detail = stepPlan?.detail.orEmpty()

        val stageCapability = when (rawStage) {
            "OTP" -> AutoFillCapability.OTP
            "CAPTCHA" -> AutoFillCapability.CAPTCHA
            "CHECKPOINT_282" -> AutoFillCapability.CHECKPOINT_282
            "TAP_DRAG" -> AutoFillCapability.TAP_DRAG
            "PERSONA" -> AutoFillCapability.PERSONA
            else -> when (rawAction) {
                "WAIT_OTP" -> AutoFillCapability.OTP
                "NEED_VISION_CAPTCHA" -> AutoFillCapability.CAPTCHA
                "NEED_SELFIE_UPLOAD", "CHECKPOINT_282_COMPLETED" -> AutoFillCapability.CHECKPOINT_282
                "MLKIT_AUTOFILL_CAPTCHA", "HUMAN_TYPE_FIELD", "HUMAN_SELECT_VALUE", "FILLED", "FILLED_AND_NEXT", "SWITCH_TO_EMAIL", "CREATING_ACCOUNT" -> AutoFillCapability.PERSONA
                else -> AutoFillCapability.TAP_DRAG
            }
        }
        val stageAuthorizedAgent = host.selectAgentForCapability(stageCapability) ?: primaryAgentConfig
        if (stageAuthorizedAgent.agentId != host.hostActiveExecutingAgent.agentId ||
            host.hostActiveExecutingRoleLabel != stageCapability.label
        ) {
            host.hostActiveExecutingAgent = stageAuthorizedAgent
            host.hostActiveExecutingRoleLabel = stageCapability.label
        }
        if (detail.isNotBlank()) {
            val stageAgentName = stageAuthorizedAgent.agentName.ifBlank { stageCapability.label }
            host.hostAiStatusText = "[$stageAgentName • ${stageCapability.label}] $detail"
        }

        val currentPageUrl = wv.url.orEmpty()
        val planTag = stepPlan?.fieldLabel.orEmpty()
        val stepSig = "$currentPageUrl|$rawAction|$planTag|$detail"
        if (rawAction == "NEXT_STEP" ||
            rawAction == "TERMS_AGREE_ALL" ||
            rawAction == "TERMS_TOGGLED" ||
            (rawAction == "HUMAN_TAP_AND_ADVANCE" && planTag in setOf("NEXT_STEP", "FILLED_AND_NEXT", "TERMS_AGREE_ALL", "TERMS_TOGGLED", "GENDER_SELECTED"))
        ) {
            if (stepSig == counters.lastActionSignature) {
                counters.consecutiveSameActionCount++
            } else {
                counters.lastActionSignature = stepSig
                counters.consecutiveSameActionCount = 1
            }
        } else {
            counters.lastActionSignature = ""
            counters.consecutiveSameActionCount = 0
        }
        val action = if (counters.consecutiveSameActionCount >= 4 && tapDragAgent != null) {
            "IDLE_SCAN"
        } else {
            rawAction
        }
        if (isEnteredRegFlowSignal(rawAction, planTag, currentPageUrl)) {
            counters.hasEnteredRegFlow = true
        }
        if (action == "CREATING_ACCOUNT" ||
            action == "WAIT_OTP" ||
            action == "INCORRECT_PWD_TRY_AGAIN" ||
            action == "REFRESH_FOR_OTP" ||
            planTag == "INCORRECT_PWD_TRY_AGAIN" ||
            detail.contains("I agree", ignoreCase = true) ||
            detail.contains("Tôi đồng ý", ignoreCase = true) ||
            detail.contains("Sign Up", ignoreCase = true) ||
            detail.contains("Đăng ký", ignoreCase = true) ||
            currentPageUrl.contains("confirm", ignoreCase = true) ||
            currentPageUrl.contains("consent", ignoreCase = true) ||
            currentPageUrl.contains("save-device", ignoreCase = true) ||
            currentPageUrl.contains("welcome", ignoreCase = true)
        ) {
            counters.hasSubmittedSignupOrConsent = true
        }

        return when (action) {
            "PERMISSION_BLOCKED" -> {
                host.hostIsAiRunning = false
                LoopStepControl.BREAK
            }
            "MLKIT_AUTOFILL_CAPTCHA" -> {
                counters.idleCount = 0
                counters.scrollOrIdleToRegCount = 0
                counters.geminiFormAssistCount = 0
                executeMlKitAutofillSixDigitCaptcha(
                    host = host,
                    counters = counters,
                    wv = wv,
                    currentPageUrl = currentPageUrl,
                    primaryAgentConfig = primaryAgentConfig,
                    personaAgent = personaAgent,
                    tapDragAgent = tapDragAgent,
                    stepPlan = stepPlan,
                    allowWhenStopped = false
                )
            }
            "NEED_VISION_CAPTCHA" -> {
                val quickHint = evaluateJsAsync(
                    wv,
                    "(function(){ return (document.body && document.body.innerText) ? document.body.innerText.slice(0, 600) : ''; })();"
                )
                val quickCrop = MlKitCaptchaSolver.parseCaptchaCropRect(
                    evaluateJsAsync(wv, MlKitCaptchaSolver.buildLocateCaptchaImageRectJs())
                )
                if (MlKitCaptchaSolver.isTextCaptchaCandidatePage(quickHint, quickCrop)) {
                    executeMlKitAutofillSixDigitCaptcha(
                        host = host,
                        counters = counters,
                        wv = wv,
                        currentPageUrl = currentPageUrl,
                        primaryAgentConfig = primaryAgentConfig,
                        personaAgent = personaAgent,
                        tapDragAgent = tapDragAgent,
                        stepPlan = null,
                        allowWhenStopped = false
                    )
                } else {
                    val activeCaptchaOwner = captchaAgent
                    if (activeCaptchaOwner == null) {
                        host.hostAiStatusText = "Quyền giải CAPTCHA (kéo thả/lưới) đang tắt ở mọi AI Agent — hãy xử lý thủ công."
                        host.hostIsAiRunning = false
                        LoopStepControl.BREAK
                    } else {
                        host.hostActiveExecutingAgent = activeCaptchaOwner
                        host.hostActiveExecutingRoleLabel = AutoFillCapability.CAPTCHA.label
                        counters.idleCount = 0
                        counters.scrollOrIdleToRegCount = 0
                        counters.geminiFormAssistCount = 0
                        counters.visionAttemptCount++
                        if (counters.visionAttemptCount > activeCaptchaOwner.maxVisionRetries) {
                            host.hostAiStatusText = "${activeCaptchaOwner.agentName.ifBlank { "Captcha Agent" }} đã thử ${activeCaptchaOwner.maxVisionRetries} lượt — bạn có thể hỗ trợ thủ công hoặc bấm Chạy AI lại."
                            host.hostIsAiRunning = false
                            LoopStepControl.BREAK
                        } else {
                            executeCaptchaAgentPass(
                                host = host,
                                counters = counters,
                                wv = wv,
                                rawStage = rawStage,
                                currentPageUrl = currentPageUrl,
                                primaryAgentConfig = primaryAgentConfig,
                                personaAgent = personaAgent,
                                captchaAgent = captchaAgent,
                                checkpoint282Agent = checkpoint282Agent,
                                tapDragAgent = tapDragAgent
                            )
                            if (counters.hasCompleted282Submit || !host.hostIsAiRunning) {
                                LoopStepControl.BREAK
                            } else {
                                delay(activeCaptchaOwner.autoStepDelayMs + 700L)
                                LoopStepControl.PROCEED
                            }
                        }
                    }
                }
            }
            "NEED_SELFIE_UPLOAD", "CHECKPOINT_282_COMPLETED" -> {
                performFullResetAndRestartRegistration(host, counters, wv)
            }
            "CREATING_ACCOUNT" -> {
                counters.idleCount = 0
                counters.scrollOrIdleToRegCount = 0
                counters.geminiFormAssistCount = 0
                counters.visionNavFallbackCount = 0
                counters.hasSubmittedSignupOrConsent = true
                delay(2400L)
                LoopStepControl.PROCEED
            }
            "ACCOUNT_CREATED_SUCCESS" -> {
                counters.idleCount = 0
                counters.geminiFormAssistCount = 0
                counters.hasSubmittedSignupOrConsent = true
                runCatching { CookieManager.getInstance().flush() }
                if (tapDragAgent != null) {
                    IsolatedTouchGestureExecutor.performSwipeScroll(webView = wv, scrollUp = false)
                }
                delay((2200L..3200L).random())
                runCatching { CookieManager.getInstance().flush() }
                host.hostIsAiRunning = false
                host.hostAiStatusText = "Đã đăng ký & ổn định phiên thành công cho '${host.hostActivePersona.fullName}'!"
                LoopStepControl.BREAK
            }
            "WAIT_OTP" -> executeOtpWaitAndFill(
                host = host,
                counters = counters,
                wv = wv,
                activeOtpOwner = otpAgent ?: primaryAgentConfig,
                tapDragAgent = tapDragAgent
            )
            "HUMAN_TYPE_FIELD" -> {
                counters.idleCount = 0
                counters.scrollOrIdleToRegCount = 0
                counters.geminiFormAssistCount = 0
                if (stepPlan != null && stepPlan.targetId.isNotBlank()) {
                    var valueToEnter = stepPlan.valueToType
                    if (stepPlan.fieldLabel.equals("Email", ignoreCase = true)) {
                        if (host.hostLinkedEmail.isBlank() && (!host.hostIsEmailLockedForSession || host.hostMailboxSession?.isLiveVerified != true)) {
                            val vmWebNow = host.hostVookMailWebView
                            val openSynced = if (vmWebNow != null && !host.hostVookMailCrashExhausted) {
                                IsolatedTempMailClient.syncLiveMailboxFromWebView(
                                    webView = vmWebNow,
                                    provider = host.hostMailboxSession?.provider ?: host.hostActiveTempMailProvider,
                                    preferredLocalPart = host.hostActivePersona.fullName.ifBlank { host.hostProfileName },
                                    ensureOpenMail = true,
                                    timeoutMs = 5_500L
                                )
                            } else null
                            val syncedMail = if (openSynced != null && openSynced.isLiveVerified && openSynced.address.isNotBlank()) {
                                openSynced
                            } else {
                                host.awaitLiveMailboxSession(
                                    preferredLocalPart = host.hostActivePersona.fullName.ifBlank { host.hostProfileName },
                                    resetExistingSession = !host.hostHasResetVookMailStorage && host.hostContainerSwitchedInSlot,
                                    previousEmail = ""
                                )
                            }
                            if (syncedMail.isLiveVerified && syncedMail.address.isNotBlank()) {
                                host.hostActivePersona = host.hostActivePersona.copy(email = syncedMail.address)
                                host.hostMailboxSession = syncedMail
                                host.hostHasResetVookMailStorage = true
                                valueToEnter = syncedMail.address
                            }
                        } else if (host.hostLinkedEmail.isBlank() && host.hostMailboxSession?.isLiveVerified == true) {
                            valueToEnter = host.hostMailboxSession?.address.orEmpty().ifBlank { valueToEnter }
                        }
                        host.hostIsEmailLockedForSession = true
                    }
                    typeTextHumanLike(
                        host = host,
                        wv = wv,
                        targetId = stepPlan.targetId,
                        value = valueToEnter,
                        tapXNorm = stepPlan.tapXNorm,
                        tapYNorm = stepPlan.tapYNorm,
                        needsScrollWait = stepPlan.needsScrollWait,
                        fieldLabel = stepPlan.fieldLabel
                    )
                }
                delay(IsolatedTouchGestureExecutor.humanTriangularLong(340L, 680L))
                LoopStepControl.PROCEED
            }
            "HUMAN_SELECT_VALUE" -> {
                counters.idleCount = 0
                counters.scrollOrIdleToRegCount = 0
                counters.geminiFormAssistCount = 0
                if (stepPlan != null && stepPlan.targetId.isNotBlank()) {
                    if (stepPlan.needsScrollWait) {
                        delay((220L..360L).random())
                    }
                    var tagName = ""
                    var inputType = ""
                    var effX = stepPlan.tapXNorm
                    var effY = stepPlan.tapYNorm
                    val metaRaw = evaluateJsAsync(
                        wv,
                        IsolatedAiPersonaEngine.buildFocusOrCheckTargetJs(stepPlan.targetId, stepPlan.fieldLabel)
                    )
                    runCatching {
                        val obj = JSONObject(metaRaw)
                        if (obj.optBoolean("found", false)) {
                            tagName = obj.optString("tagName", "")
                            inputType = obj.optString("inputType", "")
                            val fx = obj.optDouble("xNorm", -1.0).toFloat()
                            val fy = obj.optDouble("yNorm", -1.0).toFloat()
                            if (fx in 0f..1f && fy in 0f..1f) {
                                effX = fx
                                effY = fy
                            }
                        }
                    }
                    val isNativeSelectOrDate = tagName.equals("SELECT", ignoreCase = true) ||
                        inputType.equals("date", ignoreCase = true)
                    if (!isNativeSelectOrDate && tagName.isNotBlank() && effX in 0f..1f && effY in 0f..1f) {
                        val safeHit = evaluateJsAsync(
                            wv,
                            IsolatedAiPersonaEngine.buildVerifySafeTapCoordsJs(stepPlan.targetId, effX, effY)
                        ).trim() == "true"
                        if (safeHit) {
                            IsolatedTouchGestureExecutor.performNativeTouchTapOnly(
                                webView = wv,
                                xNorm = effX,
                                yNorm = effY
                            )
                        }
                    }
                    delay((180L..340L).random())
                    evaluateJsAsync(
                        wv,
                        IsolatedAiPersonaEngine.buildSetSelectOrDateValueJs(
                            targetId = stepPlan.targetId,
                            value = stepPlan.valueToType,
                            fieldLabel = stepPlan.fieldLabel
                        )
                    )
                }
                delay((240L..460L).random())
                LoopStepControl.PROCEED
            }
            "HUMAN_TAP_AND_ADVANCE" -> executeHumanTapAndAdvance(
                host = host,
                counters = counters,
                wv = wv,
                stepPlan = stepPlan,
                planTag = planTag,
                otpAgent = otpAgent,
                stageAuthorizedAgent = stageAuthorizedAgent
            )
            "INCORRECT_PWD_TRY_AGAIN", "REFRESH_FOR_OTP" -> {
                counters.idleCount = 0
                counters.scrollOrIdleToRegCount = 0
                counters.geminiFormAssistCount = 0
                counters.visionAttemptCount = 0
                counters.visionNavFallbackCount = 0
                counters.lastVisionActionHint = ""
                val otpAgentLabel = (otpAgent ?: stageAuthorizedAgent).agentName.ifBlank { "OTP Agent" }
                refreshAppForOtpAfterIncorrectPwd(host, counters, wv, otpAgentLabel)
                LoopStepControl.PROCEED
            }
            "BACK_FROM_FIND_ACCOUNT" -> {
                counters.idleCount = 0
                counters.scrollOrIdleToRegCount = 0
                counters.geminiFormAssistCount = 0
                counters.visionAttemptCount = 0
                counters.visionNavFallbackCount = 0
                counters.lastVisionActionHint = ""
                val curUrl = wv.url.orEmpty()
                if (shouldReloadRegOnFindAccountRecovery(curUrl, counters.hasEnteredRegFlow)) {
                    if (host.hostIsFacebookApp) {
                        host.hostAiStatusText = "[Form Agent] Đang quay lại màn hình đăng ký (/reg)..."
                        host.hostCurrentUrl = TARGET_REG_URL
                        host.hostIsPageLoading = true
                        wv.loadUrl(TARGET_REG_URL, englishHeaders)
                        delay(2200L)
                    } else if (wv.canGoBack()) {
                        wv.goBack()
                        delay(1600L)
                    }
                } else {
                    delay(800L)
                }
                LoopStepControl.PROCEED
            }
            "TERMS_AGREE_ALL", "TERMS_TOGGLED" -> {
                counters.idleCount = 0
                counters.scrollOrIdleToRegCount = 0
                counters.geminiFormAssistCount = 0
                counters.visionNavFallbackCount = 0
                delay(950L)
                LoopStepControl.PROCEED
            }
            "CLICKED_CREATE", "CLICKED_GET_STARTED", "FILLED_AND_NEXT", "NEXT_STEP", "SWITCH_TO_EMAIL", "COOKIE_ACCEPTED", "PRONOUN_SELECTED" -> {
                counters.idleCount = 0
                counters.scrollOrIdleToRegCount = 0
                counters.geminiFormAssistCount = 0
                counters.visionAttemptCount = 0
                counters.visionNavFallbackCount = 0
                counters.lastVisionActionHint = ""
                delay(stageAuthorizedAgent.autoStepDelayMs)
                LoopStepControl.PROCEED
            }
            "FILLED" -> {
                counters.idleCount = 0
                counters.scrollOrIdleToRegCount = 0
                counters.geminiFormAssistCount = 0
                delay((stageAuthorizedAgent.autoStepDelayMs * 0.8f).toLong().coerceAtLeast(600L))
                LoopStepControl.PROCEED
            }
            "SCROLLING_FOR_CREATE", "IDLE_SCAN" -> executeScrollingOrIdleScan(
                host = host,
                counters = counters,
                wv = wv,
                rawStage = rawStage,
                currentPageUrl = currentPageUrl,
                primaryAgentConfig = primaryAgentConfig,
                personaAgent = personaAgent,
                captchaAgent = captchaAgent,
                checkpoint282Agent = checkpoint282Agent,
                tapDragAgent = tapDragAgent
            )
            "ERROR" -> {
                delay(1200L)
                LoopStepControl.PROCEED
            }
            else -> {
                counters.idleCount++
                val curUrl = wv.url.orEmpty()
                val isPostSignupUrl = isPostSignupOrProtectedUrl(
                    curUrl = curUrl,
                    hasSubmittedSignupOrConsent = counters.hasSubmittedSignupOrConsent,
                    hasEnteredRegFlow = counters.hasEnteredRegFlow
                )
                if (host.hostIsFacebookApp && !counters.navigatedDirectReg && !counters.hasEnteredRegFlow && !isPostSignupUrl) {
                    counters.scrollOrIdleToRegCount++
                    if (counters.scrollOrIdleToRegCount >= 8) {
                        counters.navigatedDirectReg = true
                        counters.scrollOrIdleToRegCount = 0
                        host.hostAiStatusText = "AI đang chuyển thẳng tới biểu mẫu đăng ký (/reg)..."
                        host.hostCurrentUrl = TARGET_REG_URL
                        host.hostIsPageLoading = true
                        wv.loadUrl(TARGET_REG_URL, englishHeaders)
                        delay(IsolatedTouchGestureExecutor.humanTriangularLong(2200L, 2900L))
                        return LoopStepControl.CONTINUE
                    }
                }
                delay(IsolatedTouchGestureExecutor.humanTriangularLong(1300L, 1950L))
                LoopStepControl.PROCEED
            }
        }
    }

    internal fun isPostSignupOrProtectedUrl(
        curUrl: String,
        hasSubmittedSignupOrConsent: Boolean,
        hasEnteredRegFlow: Boolean = false
    ): Boolean {
        return hasSubmittedSignupOrConsent ||
            hasEnteredRegFlow ||
            curUrl.contains("/reg", ignoreCase = true) ||
            curUrl.contains("signup", ignoreCase = true) ||
            curUrl.contains("create_account", ignoreCase = true) ||
            curUrl.contains("r.php", ignoreCase = true) ||
            curUrl.contains("/nt/", ignoreCase = true) ||
            curUrl.contains("checkpoint", ignoreCase = true) ||
            curUrl.contains("confirm", ignoreCase = true) ||
            curUrl.contains("consent", ignoreCase = true) ||
            curUrl.contains("save-device", ignoreCase = true) ||
            curUrl.contains("welcome", ignoreCase = true)
    }

    private suspend fun executeHumanTapAndAdvance(
        host: AiAutomationHost,
        counters: AiLoopMutableCounters,
        wv: WebView,
        stepPlan: IsolatedAiPersonaEngine.HumanFormStepPlan?,
        planTag: String,
        otpAgent: CustomAiAgentConfig?,
        stageAuthorizedAgent: CustomAiAgentConfig
    ): LoopStepControl {
        counters.idleCount = 0
        counters.scrollOrIdleToRegCount = 0
        counters.visionAttemptCount = 0
        counters.visionNavFallbackCount = 0
        counters.lastVisionActionHint = ""
        if (stepPlan != null && stepPlan.targetId.isNotBlank()) {
            if (stepPlan.needsScrollWait) {
                delay(IsolatedTouchGestureExecutor.humanTriangularLong(340L, 580L))
            }
            val preTapDwellMs = when (planTag) {
                "TERMS_AGREE_ALL", "NEXT_STEP" -> IsolatedTouchGestureExecutor.humanTriangularLong(950L, 1750L)
                "FILLED_AND_NEXT" -> IsolatedTouchGestureExecutor.humanTriangularLong(650L, 1180L)
                else -> IsolatedTouchGestureExecutor.humanTriangularLong(290L, 620L)
            }
            delay(preTapDwellMs)

            var effX = stepPlan.tapXNorm
            var effY = stepPlan.tapYNorm
            val checkRaw = evaluateJsAsync(
                wv,
                IsolatedAiPersonaEngine.buildFocusOrCheckTargetJs(stepPlan.targetId)
            )
            runCatching {
                val obj = JSONObject(checkRaw)
                if (obj.optBoolean("found", false)) {
                    val fx = obj.optDouble("xNorm", -1.0).toFloat()
                    val fy = obj.optDouble("yNorm", -1.0).toFloat()
                    if (fx in 0f..1f && fy in 0f..1f) {
                        effX = fx
                        effY = fy
                    }
                }
            }
            val tapped = if (effX in 0f..1f && effY in 0f..1f) {
                val safeHit = evaluateJsAsync(
                    wv,
                    IsolatedAiPersonaEngine.buildVerifySafeTapCoordsJs(stepPlan.targetId, effX, effY)
                ).trim() == "true"
                if (safeHit) {
                    IsolatedTouchGestureExecutor.performNativeTouchTapOnly(
                        webView = wv,
                        xNorm = effX,
                        yNorm = effY,
                        jitterRadiusNorm = 0.006f
                    )
                } else {
                    false
                }
            } else {
                false
            }
            if (!tapped) {
                evaluateJsAsync(wv, IsolatedAiPersonaEngine.buildClickTargetByIdJs(stepPlan.targetId))
                if (planTag == "GENDER_SELECTED" || planTag == "PRONOUN_SELECTED") {
                    delay(IsolatedTouchGestureExecutor.humanTriangularLong(190L, 320L))
                    evaluateJsAsync(
                        wv,
                        IsolatedAiPersonaEngine.buildEnsureTargetClickedAfterTouchJs(stepPlan.targetId, planTag)
                    )
                }
            } else if (
                planTag == "CLICKED_GET_STARTED" ||
                planTag == "CLICKED_CREATE" ||
                planTag == "GENDER_SELECTED" ||
                planTag == "PRONOUN_SELECTED" ||
                planTag == "TERMS_TOGGLED" ||
                planTag == "SWITCH_TO_EMAIL" ||
                planTag == "INCORRECT_PWD_TRY_AGAIN"
            ) {
                val postTouchWait = when (planTag) {
                    "CLICKED_GET_STARTED", "CLICKED_CREATE" -> IsolatedTouchGestureExecutor.humanTriangularLong(580L, 860L)
                    "SWITCH_TO_EMAIL", "INCORRECT_PWD_TRY_AGAIN" -> IsolatedTouchGestureExecutor.humanTriangularLong(340L, 520L)
                    else -> IsolatedTouchGestureExecutor.humanTriangularLong(240L, 380L)
                }
                delay(postTouchWait)
                if (!host.hostIsPageLoading) {
                    evaluateJsAsync(
                        wv,
                        IsolatedAiPersonaEngine.buildEnsureTargetClickedAfterTouchJs(stepPlan.targetId, planTag)
                    )
                }
            }
        }
        if (planTag == "INCORRECT_PWD_TRY_AGAIN") {
            val otpAgentLabel = (otpAgent ?: stageAuthorizedAgent).agentName.ifBlank { "OTP Agent" }
            refreshAppForOtpAfterIncorrectPwd(host, counters, wv, otpAgentLabel)
            return LoopStepControl.CONTINUE
        }
        if (planTag in setOf("NEXT_STEP", "FILLED_AND_NEXT", "TERMS_AGREE_ALL")) {
            runCatching { CookieManager.getInstance().flush() }
        }
        val stepPause = when {
            planTag in setOf("TERMS_AGREE_ALL", "TERMS_TOGGLED") -> IsolatedTouchGestureExecutor.humanTriangularLong(1800L, 2900L)
            planTag in setOf("GENDER_SELECTED", "PRONOUN_SELECTED") -> IsolatedTouchGestureExecutor.humanTriangularLong(780L, 1280L)
            planTag == "CLICKED_GET_STARTED" || planTag == "CLICKED_CREATE" -> IsolatedTouchGestureExecutor.humanTriangularLong(1450L, 2100L).coerceAtLeast(stageAuthorizedAgent.autoStepDelayMs)
            else -> (stageAuthorizedAgent.autoStepDelayMs + IsolatedTouchGestureExecutor.humanTriangularLong(240L, 640L)).coerceAtLeast(980L)
        }
        delay(stepPause)
        return LoopStepControl.PROCEED
    }

    private suspend fun typeTextHumanLike(
        host: AiAutomationHost,
        wv: WebView,
        targetId: String,
        value: String,
        tapXNorm: Float,
        tapYNorm: Float,
        needsScrollWait: Boolean,
        fieldLabel: String = "",
        allowWhenStopped: Boolean = false
    ) {
        if (needsScrollWait) {
            delay(IsolatedTouchGestureExecutor.humanTriangularLong(340L, 560L))
        }
        var effX = tapXNorm
        var effY = tapYNorm
        val focusMetaRaw = evaluateJsAsync(
            wv,
            IsolatedAiPersonaEngine.buildFocusOrCheckTargetJs(targetId, fieldLabel)
        )
        runCatching {
            val obj = JSONObject(focusMetaRaw)
            if (obj.optBoolean("found", false)) {
                val fx = obj.optDouble("xNorm", -1.0).toFloat()
                val fy = obj.optDouble("yNorm", -1.0).toFloat()
                if (fx in 0f..1f && fy in 0f..1f) {
                    effX = fx
                    effY = fy
                }
            }
        }
        if (effX in 0f..1f && effY in 0f..1f) {
            val safeHit = evaluateJsAsync(
                wv,
                IsolatedAiPersonaEngine.buildVerifySafeTapCoordsJs(targetId, effX, effY)
            ).trim() == "true"
            if (safeHit) {
                IsolatedTouchGestureExecutor.performNativeTouchTapOnly(
                    webView = wv,
                    xNorm = effX,
                    yNorm = effY,
                    jitterRadiusNorm = 0.008f
                )
            }
        }
        delay(IsolatedTouchGestureExecutor.humanTriangularLong(210L, 420L))
        val postTapCheckRaw = evaluateJsAsync(
            wv,
            IsolatedAiPersonaEngine.buildFocusOrCheckTargetJs(targetId, fieldLabel)
        )
        val alreadyFocusedAfterTap = runCatching {
            JSONObject(postTapCheckRaw).optBoolean("alreadyFocused", false)
        }.getOrDefault(false)
        if (!alreadyFocusedAfterTap) {
            delay(IsolatedTouchGestureExecutor.humanTriangularLong(110L, 210L))
        }

        var nativeKeyModeEnabled = true
        val initialVal = decodeJsStringResult(
            evaluateJsAsync(wv, IsolatedAiPersonaEngine.buildReadTargetValueJs(targetId, fieldLabel))
        )
        if (initialVal.isNotEmpty()) {
            nativeKeyModeEnabled = false
        }
        val kcm = runCatching { KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD) }.getOrNull()
        if (kcm == null) {
            nativeKeyModeEnabled = false
        }

        val sessionTypingSpeedFactor = IsolatedTouchGestureExecutor.humanTriangularRandom(0.86f, 1.18f)
        for (idx in value.indices) {
            if (!currentCoroutineContext().isActive || (!allowWhenStopped && !host.hostIsAiRunning)) break
            val chChar = value[idx]
            val ch = chChar.toString()
            val partial = value.substring(0, idx + 1)

            var typedNatively = false
            if (nativeKeyModeEnabled && chChar.code in 32..126) {
                val events = runCatching { kcm?.getEvents(charArrayOf(chChar)) }.getOrNull()
                if (events != null && events.isNotEmpty()) {
                    typedNatively = runCatching {
                        val downIdx = events.indexOfFirst { it.action == KeyEvent.ACTION_DOWN }
                        val upIdx = events.indexOfLast { it.action == KeyEvent.ACTION_UP }
                        var ok = true
                        for (eIdx in events.indices) {
                            val src = events[eIdx]
                            val now = SystemClock.uptimeMillis()
                            val timedEv = KeyEvent(
                                now,
                                now,
                                src.action,
                                src.keyCode,
                                src.repeatCount,
                                src.metaState,
                                src.deviceId,
                                src.scanCode,
                                src.flags,
                                src.source
                            )
                            val dispatched = withContext(Dispatchers.Main) { wv.dispatchKeyEvent(timedEv) }
                            ok = ok && dispatched
                            if (eIdx == downIdx && upIdx > downIdx) {
                                delay(IsolatedTouchGestureExecutor.humanTriangularLong(18L, 44L))
                            }
                        }
                        ok
                    }.getOrDefault(false)
                    if (typedNatively && idx == 0) {
                        delay(95L)
                        val probe = decodeJsStringResult(
                            evaluateJsAsync(wv, IsolatedAiPersonaEngine.buildReadTargetValueJs(targetId, fieldLabel))
                        )
                        if (probe != partial) {
                            typedNatively = false
                            nativeKeyModeEnabled = false
                        }
                    }
                } else {
                    nativeKeyModeEnabled = false
                }
            }

            if (!typedNatively) {
                evaluateJsAsync(
                    wv,
                    IsolatedAiPersonaEngine.buildTypeSingleCharToTargetJs(
                        targetId = targetId,
                        fullValueSoFar = partial,
                        charStr = ch,
                        fieldLabel = fieldLabel
                    )
                )
            }

            val baseCharDelay = when {
                ch == "@" -> IsolatedTouchGestureExecutor.humanTriangularLong(185L, 340L)
                ch == " " || ch == "." || ch == "_" || ch == "/" -> IsolatedTouchGestureExecutor.humanTriangularLong(125L, 245L)
                chChar.isUpperCase() || !chChar.isLetterOrDigit() -> IsolatedTouchGestureExecutor.humanTriangularLong(105L, 210L)
                chChar.isDigit() -> IsolatedTouchGestureExecutor.humanTriangularLong(88L, 175L)
                idx > 0 && chChar.lowercaseChar() == value[idx - 1].lowercaseChar() -> IsolatedTouchGestureExecutor.humanTriangularLong(46L, 88L)
                else -> IsolatedTouchGestureExecutor.humanTriangularLong(52L, 134L)
            }
            val microPause = if (idx > 2 && idx < value.length - 1 && Math.random() < 0.09) {
                IsolatedTouchGestureExecutor.humanTriangularLong(120L, 260L)
            } else 0L
            delay((baseCharDelay * sessionTypingSpeedFactor).toLong().coerceAtLeast(38L) + microPause)
        }
        delay(IsolatedTouchGestureExecutor.humanTriangularLong(220L, 420L))
        evaluateJsAsync(wv, IsolatedAiPersonaEngine.buildFinishFieldTypingJs(targetId, fieldLabel))
        val readBackRaw = evaluateJsAsync(
            wv,
            IsolatedAiPersonaEngine.buildReadTargetValueJs(targetId, fieldLabel)
        )
        val actualVal = decodeJsStringResult(readBackRaw)
        if (actualVal != value) {
            evaluateJsAsync(
                wv,
                IsolatedAiPersonaEngine.buildSetSelectOrDateValueJs(
                    targetId = targetId,
                    value = value,
                    fieldLabel = fieldLabel
                )
            )
        }
    }

    private suspend fun refreshAppForOtpAfterIncorrectPwd(
        host: AiAutomationHost,
        counters: AiLoopMutableCounters,
        wv: WebView,
        agentLabel: String
    ) {
        counters.incorrectPwdRecoverCount++
        if (counters.incorrectPwdRecoverCount > 3) {
            host.hostAiStatusText = "[$agentLabel] Vẫn báo Incorrect password sau 3 lần làm mới — hãy kiểm tra thủ công."
            delay(1600L)
            return
        }
        delay((450L..750L).random())
        host.hostAiStatusText = "[$agentLabel] Đang làm mới app sau 'Try again' để chuyển sang màn hình điền OTP..."
        host.hostIsPageLoading = true
        wv.reload()
        var reloadWait = 0
        while (currentCoroutineContext().isActive && host.hostIsAiRunning && host.hostIsPageLoading && reloadWait < 18) {
            delay(250L)
            reloadWait++
        }
        delay(900L)
        val postReloadProbe = evaluateJsAsync(
            wv,
            "(function(){ var u=(window.location&&window.location.href?window.location.href:'').toLowerCase(); var t=((document.body&&document.body.innerText)?document.body.innerText:'').toLowerCase(); var hasOtp=/confirmation code|verification code|enter code|enter the code|we sent a.*code|we sent an email|mã xác nhận/.test(t)||!!document.querySelector('input[name=\"conf_code\"],input[name=\"approvals_code\"],input[autocomplete=\"one-time-code\"]'); var stillErr=/incorrect password|wrong password|mật khẩu không đúng|sai mật khẩu/.test(t); return JSON.stringify({hasOtp:hasOtp, stillErr:stillErr, u:u}); })();"
        )
        val needsHomeRedirect = runCatching {
            val obj = JSONObject(postReloadProbe)
            !obj.optBoolean("hasOtp", false) &&
                (obj.optBoolean("stillErr", false) || obj.optString("u").contains("/reg") || obj.optString("u").contains("/consent"))
        }.getOrDefault(false)
        if (needsHomeRedirect && host.hostIsFacebookApp && currentCoroutineContext().isActive && host.hostIsAiRunning) {
            host.hostAiStatusText = "[$agentLabel] Đang tải lại Facebook để mở màn hình nhập OTP..."
            host.hostCurrentUrl = TARGET_HOME_URL
            host.hostIsPageLoading = true
            wv.loadUrl(TARGET_HOME_URL, englishHeaders)
            var homeWait = 0
            while (currentCoroutineContext().isActive && host.hostIsAiRunning && host.hostIsPageLoading && homeWait < 16) {
                delay(250L)
                homeWait++
            }
            delay(750L)
        }
    }

    private suspend fun executeOtpWaitAndFill(
        host: AiAutomationHost,
        counters: AiLoopMutableCounters,
        wv: WebView,
        activeOtpOwner: CustomAiAgentConfig,
        tapDragAgent: CustomAiAgentConfig?
    ): LoopStepControl {
        host.hostActiveExecutingAgent = activeOtpOwner
        host.hostActiveExecutingRoleLabel = AutoFillCapability.OTP.label
        counters.idleCount = 0
        counters.scrollOrIdleToRegCount = 0
        counters.hasSubmittedSignupOrConsent = true
        host.hostIsEmailLockedForSession = true

        var foundNewOtp: String? = null
        host.hostIsWaitingForOtpPoll = true
        try {
            val maxPollAttempts = 24
            for (attempt in 1..maxPollAttempts) {
                if (!currentCoroutineContext().isActive || !host.hostIsAiRunning) break

                val vmWeb = host.hostVookMailWebView
                val vookOtp = if (vmWeb != null && !host.hostVookMailCrashExhausted) {
                    scanVookMailForOtp(host, vmWeb)
                } else null

                val totpFallback = if (vookOtp.isNullOrBlank() && host.hostLinkedEmail.isNotBlank() && host.hostLinked2fa.isNotBlank() && attempt >= 3) {
                    FacebookAccountCodec.computeTotpCode(host.hostLinked2fa)
                } else null

                val candidateOtp = vookOtp ?: totpFallback
                if (!candidateOtp.isNullOrBlank()) {
                    if (candidateOtp != counters.lastAutoFilledOtp || counters.otpSubmitAttemptsForSameCode < 2) {
                        foundNewOtp = candidateOtp
                        break
                    }
                }

                val elapsedSec = ((attempt * 2500L) / 1000L).toInt()
                val otpLabel = activeOtpOwner.agentName.ifBlank { "OTP Agent" }
                host.hostAiStatusText = "[$otpLabel] Đang chờ OTP gửi về ${host.hostActivePersona.email} (${elapsedSec}s/60s)..."

                if (vmWeb != null && !host.hostVookMailCrashExhausted) {
                    if (attempt in listOf(3, 6, 9, 12, 15, 18, 21)) {
                        evaluateJsAsync(vmWeb, IsolatedTempMailClient.buildSoftRefreshInboxJs())
                    }
                }
                delay(2500L)
            }
        } finally {
            host.hostIsWaitingForOtpPoll = false
        }

        if (!currentCoroutineContext().isActive || !host.hostIsAiRunning) return LoopStepControl.BREAK

        val mailProvider = host.hostMailboxSession?.provider ?: host.hostActiveTempMailProvider
        if (!foundNewOtp.isNullOrBlank()) {
            if (foundNewOtp == counters.lastAutoFilledOtp) {
                counters.otpSubmitAttemptsForSameCode++
            } else {
                counters.lastAutoFilledOtp = foundNewOtp
                counters.otpSubmitAttemptsForSameCode = 1
            }
            if (counters.otpSubmitAttemptsForSameCode > 2) {
                host.hostShowTempMailInboxDialog = true
                host.hostAiStatusText = "Đã điền OTP ($foundNewOtp) nhưng trang chưa chuyển bước — hãy kiểm tra hoặc bấm Tiếp tục."
                host.hostIsAiRunning = false
                return LoopStepControl.BREAK
            }
            val canOtpSubmit = activeOtpOwner.autoSubmitForms && (tapDragAgent != null)
            delay(IsolatedTouchGestureExecutor.humanTriangularLong(1050L, 1850L))
            val filledRes = evaluateJsAsync(
                wv,
                IsolatedAiPersonaEngine.buildFillOtpJs(
                    otpCode = foundNewOtp,
                    autoSubmit = false
                )
            )
            runCatching { CookieManager.getInstance().flush() }
            host.hostShowTempMailInboxDialog = false
            val otpLabel = activeOtpOwner.agentName.ifBlank { "OTP Agent" }
            host.hostAiStatusText = if (filledRes.trim() == "true") {
                "[$otpLabel] Đã lấy OTP '$foundNewOtp' từ ${mailProvider.label} & điền — đang xác nhận..."
            } else {
                "[$otpLabel] Tìm thấy OTP '$foundNewOtp' — đang thử điền lại..."
            }
            if (filledRes.trim() == "true" && canOtpSubmit) {
                delay(IsolatedTouchGestureExecutor.humanTriangularLong(650L, 1150L))
            } else {
                delay(IsolatedTouchGestureExecutor.humanTriangularLong(2200L, 3000L))
            }
            return LoopStepControl.CONTINUE
        } else {
            host.hostShowTempMailInboxDialog = true
            host.hostAiStatusText = "Chưa thấy OTP gửi về ${mailProvider.label} (${host.hostActivePersona.email}) sau 60s — đã mở hộp thư để kiểm tra."
            host.hostIsAiRunning = false
            return LoopStepControl.BREAK
        }
    }

    private suspend fun scanVookMailForOtp(host: AiAutomationHost, vmWeb: WebView): String? {
        runCatching { vmWeb.onResume() }
        val inspectRaw = evaluateJsAsync(
            vmWeb,
            IsolatedTempMailClient.buildInspectAndOpenInboxOtpJs()
        )
        var (vmText, clickedRow) = IsolatedTempMailClient.parseInspectInboxOtpResult(inspectRaw)
        var candidateOtp = IsolatedTempMailClient.extractOtpFromText(vmText)
        if (clickedRow || candidateOtp.isNullOrBlank()) {
            val retries = if (clickedRow) 3 else 1
            for (attempt in 1..retries) {
                delay(if (clickedRow) 950L else 400L)
                val expandedRaw = evaluateJsAsync(vmWeb, IsolatedTempMailClient.buildExtractTempMailJs())
                val (expandedEmail, expandedText) = IsolatedTempMailClient.parseExtractVookMailResult(expandedRaw)
                if (expandedEmail.isNotBlank() && host.hostLinkedEmail.isBlank() && !host.hostIsEmailLockedForSession && host.hostMailboxSession?.isLiveVerified != true) {
                    val activeProvider = host.hostMailboxSession?.provider ?: host.hostActiveTempMailProvider
                    host.hostActivePersona = host.hostActivePersona.copy(email = expandedEmail)
                    host.hostMailboxSession = TempMailboxSession(
                        address = expandedEmail,
                        inboxUrl = activeProvider.baseUrl,
                        provider = activeProvider,
                        isLiveVerified = true
                    )
                    host.hostIsEmailLockedForSession = true
                }
                if (expandedText.isNotBlank()) {
                    vmText = expandedText
                    candidateOtp = IsolatedTempMailClient.extractOtpFromText(vmText)
                    if (!candidateOtp.isNullOrBlank()) return candidateOtp
                }
                // Handle 2-step flows (e.g. clicking a row reveals an "Open mail" button)
                if (attempt == 1 && clickedRow) {
                    val secondInspectRaw = evaluateJsAsync(
                        vmWeb,
                        IsolatedTempMailClient.buildInspectAndOpenInboxOtpJs()
                    )
                    val (secondText, secondClicked) = IsolatedTempMailClient.parseInspectInboxOtpResult(secondInspectRaw)
                    if (secondText.isNotBlank()) {
                        vmText = secondText
                        candidateOtp = IsolatedTempMailClient.extractOtpFromText(vmText)
                        if (!candidateOtp.isNullOrBlank()) return candidateOtp
                    }
                    if (!secondClicked) continue
                }
            }
        }
        return candidateOtp
    }

    suspend fun runOneShotMlKitSixDigitAutofill(
        host: AiAutomationHost,
        wv: WebView?
    ): String {
        if (wv == null || host.hostRendererCrashed) {
            return "WebView chưa sẵn sàng để nghe CAPTCHA 6 số."
        }
        val counters = AiLoopMutableCounters()
        val primaryCfg = host.hostLatestAgentConfig
        val personaCfg = host.selectAgentForCapability(AutoFillCapability.PERSONA)
        val tapCfg = host.selectAgentForCapability(AutoFillCapability.TAP_DRAG)
        executeMlKitAutofillSixDigitCaptcha(
            host = host,
            counters = counters,
            wv = wv,
            currentPageUrl = wv.url.orEmpty(),
            primaryAgentConfig = primaryCfg,
            personaAgent = personaCfg,
            tapDragAgent = tapCfg,
            stepPlan = null,
            allowWhenStopped = true
        )
        return host.hostAiStatusText
    }

    private suspend fun performFullResetAndRestartRegistration(
        host: AiAutomationHost,
        counters: AiLoopMutableCounters,
        wv: WebView
    ): LoopStepControl {
        host.hostAiStatusText = "[Làm mới toàn bộ] Phát hiện Checkpoint / Captcha 282 — đang reset Shield, IP, tạo persona & hộp thư mới để đăng ký lại từ đầu..."
        runCatching {
            com.example.data.partition.ContainerPartitionManager(host.appContext).clearWebViewCookiesAndStorageSync()
            IsolatedTempMailClient.clearTempMailCookies()
        }
        val freshPersona = IsolatedAiPersonaEngine.generateLocalFallbackPersona(
            countryHint = host.hostVpnCountryShort ?: host.hostGeoCountryCode
        )
        val freshProvider = IsolatedTempMailClient.pickRandomProvider(host.hostActiveTempMailProvider)
        val freshSession = IsolatedTempMailClient.createMailbox(freshPersona.fullName, freshProvider)
        host.hostActivePersona = freshPersona
        host.hostMailboxSession = freshSession
        host.hostIsEmailLockedForSession = true
        host.hostHasResetVookMailStorage = true

        counters.selfieUploadAttempts = 0
        counters.hasCompleted282Submit = false
        counters.navigatedDirectReg = true
        counters.hasSubmittedSignupOrConsent = false
        counters.idleCount = 0
        counters.scrollOrIdleToRegCount = 0

        delay(1400L)
        host.hostCurrentUrl = TARGET_REG_URL
        host.hostIsPageLoading = true
        withContext(Dispatchers.Main) {
            wv.loadUrl(TARGET_REG_URL, englishHeaders)
        }
        delay(IsolatedTouchGestureExecutor.humanTriangularLong(2500L, 3400L))
        return LoopStepControl.CONTINUE
    }

    suspend fun tryAutoSolveBackgroundCaptchaIfReady(
        host: AiAutomationHost,
        wv: WebView?,
        attemptTracker: MutableMap<String, Int>,
        onSolvingChanged: (Boolean) -> Unit = {}
    ): Boolean {
        if (wv == null || host.hostRendererCrashed || host.hostIsAiRunning) return false
        evaluateJsAsync(wv, IsolatedAiPersonaEngine.buildInstallAudioCaptchaHookJs())
        val detectRaw = evaluateJsAsync(wv, IsolatedAiPersonaEngine.buildDetectBackgroundAudioCaptchaReadyJs())
        val det = AudioCaptchaSolver.parseBackgroundCaptchaDetection(detectRaw) ?: return false
        if (!det.ready) return false
        if (!det.hasHearControl && !det.hasAudioElement && !det.expectSixDigits) return false

        val sig = det.signature.ifBlank { wv.url.orEmpty() }
        val prevCount = attemptTracker[sig] ?: 0
        if (prevCount >= 2) return false
        attemptTracker[sig] = prevCount + 1

        onSolvingChanged(true)
        return try {
            host.hostAiStatusText = "[Nghe nền 6 số] Phát hiện CAPTCHA — đang nghe âm thanh trong nền & tự điền..."
            val counters = AiLoopMutableCounters()
            val primaryCfg = host.hostLatestAgentConfig
            val personaCfg = host.selectAgentForCapability(AutoFillCapability.PERSONA)
            val tapCfg = host.selectAgentForCapability(AutoFillCapability.TAP_DRAG)
            executeMlKitAutofillSixDigitCaptcha(
                host = host,
                counters = counters,
                wv = wv,
                currentPageUrl = wv.url.orEmpty(),
                primaryAgentConfig = primaryCfg,
                personaAgent = personaCfg,
                tapDragAgent = tapCfg,
                stepPlan = null,
                allowWhenStopped = true
            )
            true
        } finally {
            onSolvingChanged(false)
        }
    }

    suspend fun solveInPlaceCapturedAudioUrlOrBytesAndAutofill(
        host: AiAutomationHost,
        wv: WebView?,
        audioUrl: String = "",
        mimeHint: String = "",
        b64Data: String = ""
    ): Boolean {
        if (wv == null || host.hostRendererCrashed) return false
        val pageUrl = runCatching {
            withContext(Dispatchers.Main) { wv.url.orEmpty() }
        }.getOrDefault("")
        val wvUserAgent = runCatching {
            withContext(Dispatchers.Main) { wv.settings.userAgentString.orEmpty() }
        }.getOrDefault("")

        val prevMuted = runCatching {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO)) {
                withContext(Dispatchers.Main) { WebViewCompat.isAudioMuted(wv) }
            } else false
        }.getOrDefault(false)

        setWebViewAudioMutedSafely(wv, true)
        val capturedAudio: Pair<ByteArray, String>? = try {
            val fromB64 = AudioCaptchaSolver.decodeBase64AudioOrNull(b64Data)?.let { bytes ->
                bytes to AudioCaptchaSolver.detectAudioMimeType(mimeHint, audioUrl, bytes)
            }
            if (fromB64 != null) {
                fromB64
            } else if (audioUrl.startsWith("http", ignoreCase = true)) {
                host.hostAiStatusText = "[Nghe tại chỗ → AutoFill] Đang tải âm thanh CAPTCHA ngay tại trang..."
                AudioCaptchaSolver.downloadAudioWithWebViewCookies(
                    audioUrl = audioUrl,
                    pageUrl = pageUrl,
                    userAgent = wvUserAgent
                ) ?: captureAudioCaptchaBytesFromWebView(host, wv, pageUrl)
            } else {
                captureAudioCaptchaBytesFromWebView(host, wv, pageUrl)
            }
        } finally {
            if (!prevMuted) {
                setWebViewAudioMutedSafely(wv, false)
            }
        }

        if (capturedAudio == null) {
            host.hostAiStatusText = "[Nghe tại chỗ] Đã giữ nguyên trang CAPTCHA — chưa lấy được dữ liệu âm thanh."
            return false
        }

        val (audioBytes, audioMime) = capturedAudio
        host.hostAiStatusText = "[Nghe tại chỗ → AutoFill] Đang giải mã 6 số tại chỗ (${audioBytes.size / 1024} KB)..."
        val textHint = evaluateJsAsync(
            wv,
            "(function(){ return (document.body && document.body.innerText) ? document.body.innerText.slice(0, 600) : ''; })();"
        )
        val detectRaw = evaluateJsAsync(wv, IsolatedAiPersonaEngine.buildDetectBackgroundAudioCaptchaReadyJs())
        val bgDet = AudioCaptchaSolver.parseBackgroundCaptchaDetection(detectRaw)
        val effectiveHint = if (bgDet?.expectSixDigits == true) "6 digits $textHint" else textHint
        val solveRes = AudioCaptchaSolver.solveAudioCaptcha(
            audioBytes = audioBytes,
            mimeType = audioMime,
            pageTextHint = effectiveHint
        )

        val autoFillOwner = host.selectAgentForCapability(AutoFillCapability.PERSONA) ?: host.hostLatestAgentConfig
        val tapDragAgent = host.selectAgentForCapability(AutoFillCapability.TAP_DRAG)
        val debugEvent = MlKitOcrDebugEvent(
            eventId = UUID.randomUUID().toString(),
            timestampMs = System.currentTimeMillis(),
            slotIndex = host.hostSlotIndex,
            appName = host.hostAppName,
            pageUrl = pageUrl,
            pageTextSnippet = textHint.replace(Regex("\\s+"), " ").trim().take(160),
            usedCroppedRegion = false,
            cropSummary = "Hear this code in-place ($audioMime, ${audioBytes.size} bytes)",
            rawRecognizedLines = listOf("Nghe tại chỗ: ${solveRes.spokenTranscript.ifBlank { solveRes.reason }}"),
            rawRecognizedNumbers = listOfNotNull(solveRes.code.takeIf { it.isNotBlank() }),
            selectedCandidate = solveRes.code,
            detectedNumber = solveRes.code,
            mlKitReason = solveRes.reason,
            phase = if (solveRes.solved) MlKitOcrHandoffPhase.SOLVED_DIRECT_ZERO_TOKEN else MlKitOcrHandoffPhase.OCR_RECOGNIZED_PRE_GROQ,
            targetAgentName = solveRes.engineUsed.ifBlank { "HearCode In-Place" },
            targetAgentProvider = "Audio Captcha Listener",
            targetAgentModel = "hear-this-code-in-place",
            promptPayloadToAgent = "Nghe tại chỗ → AutoFill 6 số"
        )

        if (solveRes.solved && solveRes.code.isNotBlank()) {
            val counters = AiLoopMutableCounters()
            autofillSolvedCaptchaCodeAndSubmit(
                host = host,
                counters = counters,
                wv = wv,
                autoFillOwner = autoFillOwner,
                tapDragAgent = tapDragAgent,
                stepPlan = null,
                allowWhenStopped = true,
                solvedCode = solveRes.code,
                statusPrefix = "[Nghe tại chỗ → AutoFill]",
                debugEventBase = debugEvent,
                responseSummary = "Nghe tại chỗ '${solveRes.code}' → AutoFill gõ phím"
            )
            return true
        }

        MlKitOcrDebugBus.emitFromAnyProcess(
            host.appContext,
            debugEvent.copy(agentResponseSummary = "Nghe tại chỗ thất bại: ${solveRes.reason}")
        )
        host.hostAiStatusText = "[Nghe tại chỗ] ${solveRes.reason}"
        return false
    }

    private suspend fun setWebViewAudioMutedSafely(wv: WebView, muted: Boolean) {
        withContext(Dispatchers.Main) {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO)) {
                runCatching { WebViewCompat.setAudioMuted(wv, muted) }
            }
        }
        evaluateJsAsync(wv, IsolatedAiPersonaEngine.buildSetSilentCaptchaAudioJs(muted))
    }

    private suspend fun autofillSolvedCaptchaCodeAndSubmit(
        host: AiAutomationHost,
        counters: AiLoopMutableCounters,
        wv: WebView,
        autoFillOwner: CustomAiAgentConfig,
        tapDragAgent: CustomAiAgentConfig?,
        stepPlan: IsolatedAiPersonaEngine.HumanFormStepPlan?,
        allowWhenStopped: Boolean,
        solvedCode: String,
        statusPrefix: String,
        debugEventBase: MlKitOcrDebugEvent,
        responseSummary: String
    ): LoopStepControl {
        val locateRaw = evaluateJsAsync(wv, IsolatedAiPersonaEngine.buildLocateCaptchaTargetAndSubmitJs())
        val locateObj = runCatching { JSONObject(locateRaw) }.getOrNull()
        val targetId = locateObj?.optString("targetId").orEmpty().ifBlank {
            stepPlan?.targetId.orEmpty().ifBlank { "pv_captcha_inp" }
        }
        val tapX = locateObj?.optDouble("tapXNorm", -1.0)?.toFloat()?.takeIf { it in 0f..1f }
            ?: stepPlan?.tapXNorm ?: -1f
        val tapY = locateObj?.optDouble("tapYNorm", -1.0)?.toFloat()?.takeIf { it in 0f..1f }
            ?: stepPlan?.tapYNorm ?: -1f
        val needsScroll = locateObj?.optBoolean("needsScrollWait", false) ?: stepPlan?.needsScrollWait ?: false
        val submitTargetId = locateObj?.optString("submitTargetId").orEmpty()
        val submitX = locateObj?.optDouble("submitXNorm", -1.0)?.toFloat() ?: -1f
        val submitY = locateObj?.optDouble("submitYNorm", -1.0)?.toFloat() ?: -1f
        val submitLabel = locateObj?.optString("submitLabel").orEmpty().ifBlank { "Continue" }

        // Fill CAPTCHA strictly via AutoFill human-like typing (keystroke by keystroke + native touch)
        delay(IsolatedTouchGestureExecutor.humanTriangularLong(360L, 720L))
        typeTextHumanLike(
            host = host,
            wv = wv,
            targetId = targetId,
            value = solvedCode,
            tapXNorm = tapX,
            tapYNorm = tapY,
            needsScrollWait = needsScroll,
            fieldLabel = "CAPTCHA",
            allowWhenStopped = allowWhenStopped
        )

        val typedVal = decodeJsStringResult(
            evaluateJsAsync(wv, IsolatedAiPersonaEngine.buildReadTargetValueJs(targetId, "CAPTCHA"))
        )
        if (typedVal != solvedCode) {
            evaluateJsAsync(
                wv,
                IsolatedAiPersonaEngine.buildSetSelectOrDateValueJs(
                    targetId = targetId,
                    value = solvedCode,
                    fieldLabel = "CAPTCHA"
                )
            )
        }

        val canAutoSubmit = autoFillOwner.autoSubmitForms && (tapDragAgent != null || autoFillOwner.canAutoTapAndDrag)
        if (canAutoSubmit && (allowWhenStopped || host.hostIsAiRunning)) {
            delay(IsolatedTouchGestureExecutor.humanTriangularLong(540L, 980L))
            val tappedContinue = if (submitX in 0f..1f && submitY in 0f..1f) {
                val safeHit = submitTargetId.isBlank() || evaluateJsAsync(
                    wv,
                    IsolatedAiPersonaEngine.buildVerifySafeTapCoordsJs(submitTargetId, submitX, submitY)
                ).trim() == "true"
                if (safeHit) {
                    IsolatedTouchGestureExecutor.performNativeTouchTapOnly(
                        webView = wv,
                        xNorm = submitX,
                        yNorm = submitY,
                        jitterRadiusNorm = 0.006f
                    )
                } else false
            } else false

            if (!tappedContinue) {
                val domSubmitOk = submitTargetId.isNotBlank() && evaluateJsAsync(
                    wv,
                    IsolatedAiPersonaEngine.buildClickTargetByIdJs(submitTargetId)
                ).trim() == "true"
                if (!domSubmitOk) {
                    evaluateJsAsync(wv, IsolatedAiPersonaEngine.buildClickButtonByTextJs(submitLabel))
                }
            }
        }

        counters.mlKitCaptchaAttemptsOnUrl++
        host.hostAiStatusText = "$statusPrefix Đã điền '$solvedCode'${if (canAutoSubmit) " & bấm $submitLabel" else ""} qua AutoFill."
        MlKitOcrDebugBus.emitFromAnyProcess(
            host.appContext,
            debugEventBase.copy(
                phase = MlKitOcrHandoffPhase.SOLVED_DIRECT_ZERO_TOKEN,
                agentResponseSummary = "$responseSummary${if (canAutoSubmit) " + bấm $submitLabel" else ""}"
            )
        )
        delay(IsolatedTouchGestureExecutor.humanTriangularLong(1150L, 1750L))
        return LoopStepControl.CONTINUE
    }

    private suspend fun captureAudioCaptchaBytesFromWebView(
        host: AiAutomationHost,
        wv: WebView,
        currentPageUrl: String
    ): Pair<ByteArray, String>? {
        val wvUserAgent = runCatching {
            withContext(Dispatchers.Main) { wv.settings.userAgentString.orEmpty() }
        }.getOrDefault("")
        var fetchedFromUrlTried = false
        var secondaryPlayTried = false
        for (poll in 1..10) {
            delay(if (poll == 1) 650L else 520L)
            val audioRaw = evaluateJsAsync(wv, IsolatedAiPersonaEngine.buildReadCapturedCaptchaAudioJs())
            val payload = AudioCaptchaSolver.parseCapturedAudioPayload(audioRaw)
            if (payload != null) {
                if (payload.hasData) {
                    val decoded = AudioCaptchaSolver.decodeBase64AudioOrNull(payload.b64Data)
                    if (decoded != null) {
                        val mime = AudioCaptchaSolver.detectAudioMimeType(payload.mimeType, payload.url, decoded)
                        return decoded to mime
                    }
                }
                if (payload.url.startsWith("http", ignoreCase = true) && (!fetchedFromUrlTried || poll >= 4)) {
                    fetchedFromUrlTried = true
                    val downloaded = AudioCaptchaSolver.downloadAudioWithWebViewCookies(
                        audioUrl = payload.url,
                        pageUrl = currentPageUrl,
                        userAgent = wvUserAgent
                    )
                    if (downloaded != null) {
                        return downloaded
                    }
                }
            }
            // Handle 2-step audio CAPTCHAs where tapping "Hear this code" reveals a separate "Play" button
            if (poll == 3 && !secondaryPlayTried && (payload == null || (!payload.hasData && payload.url.isBlank()))) {
                secondaryPlayTried = true
                val playLoc = AudioCaptchaSolver.parseHearButtonLocation(
                    evaluateJsAsync(wv, IsolatedAiPersonaEngine.buildLocateAndClickHearThisCodeJs())
                )
                if (playLoc != null && playLoc.found &&
                    playLoc.label.contains("play", ignoreCase = true)
                ) {
                    if (playLoc.tapXNorm in 0f..1f && playLoc.tapYNorm in 0f..1f) {
                        IsolatedTouchGestureExecutor.performNativeTouchTapOnly(
                            webView = wv,
                            xNorm = playLoc.tapXNorm,
                            yNorm = playLoc.tapYNorm,
                            jitterRadiusNorm = 0.005f
                        )
                    } else if (playLoc.targetId.isNotBlank()) {
                        evaluateJsAsync(wv, IsolatedAiPersonaEngine.buildClickTargetByIdJs(playLoc.targetId))
                    }
                }
            }
            if (!host.hostIsAiRunning && poll >= 8) break
        }
        return null
    }

    private suspend fun trySolveHearThisCodeAudioCaptcha(
        host: AiAutomationHost,
        counters: AiLoopMutableCounters,
        wv: WebView,
        currentPageUrl: String,
        textHint: String,
        autoFillOwner: CustomAiAgentConfig,
        tapDragAgent: CustomAiAgentConfig?,
        stepPlan: IsolatedAiPersonaEngine.HumanFormStepPlan?,
        allowWhenStopped: Boolean
    ): LoopStepControl? {
        evaluateJsAsync(wv, IsolatedAiPersonaEngine.buildInstallAudioCaptchaHookJs())
        val detectRaw = evaluateJsAsync(wv, IsolatedAiPersonaEngine.buildDetectBackgroundAudioCaptchaReadyJs())
        val bgDet = AudioCaptchaSolver.parseBackgroundCaptchaDetection(detectRaw)
        val hearRaw = evaluateJsAsync(wv, IsolatedAiPersonaEngine.buildLocateAndClickHearThisCodeJs())
        val hearLoc = AudioCaptchaSolver.parseHearButtonLocation(hearRaw)
        val hasDirectAudioUrl = !hearLoc?.audioSrc.isNullOrBlank()
        if (hearLoc == null || (!hearLoc.found && !hasDirectAudioUrl)) {
            return null
        }

        val prevMuted = runCatching {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO)) {
                withContext(Dispatchers.Main) { WebViewCompat.isAudioMuted(wv) }
            } else false
        }.getOrDefault(false)

        setWebViewAudioMutedSafely(wv, true)
        val capturedAudio = try {
            var directCaptured: Pair<ByteArray, String>? = null
            if (hasDirectAudioUrl) {
                host.hostAiStatusText = "[Nghe nền → AutoFill] Đang bắt luồng âm thanh CAPTCHA trong nền..."
                val wvUa = runCatching {
                    withContext(Dispatchers.Main) { wv.settings.userAgentString.orEmpty() }
                }.getOrDefault("")
                val srcUrl = hearLoc.audioSrc
                if (srcUrl.startsWith("http", ignoreCase = true)) {
                    directCaptured = AudioCaptchaSolver.downloadAudioWithWebViewCookies(
                        audioUrl = srcUrl,
                        pageUrl = currentPageUrl,
                        userAgent = wvUa
                    )
                }
            }
            if (directCaptured != null) {
                directCaptured
            } else {
                if (hearLoc.found) {
                    val btnLabel = hearLoc.label.ifBlank { "Hear this code" }
                    host.hostAiStatusText = "[Nghe nền → AutoFill] Đang kích hoạt '$btnLabel' ngầm..."
                    delay(IsolatedTouchGestureExecutor.humanTriangularLong(280L, 560L))
                    val tapped = if (hearLoc.tapXNorm in 0f..1f && hearLoc.tapYNorm in 0f..1f) {
                        val safeHit = hearLoc.targetId.isBlank() || evaluateJsAsync(
                            wv,
                            IsolatedAiPersonaEngine.buildVerifySafeTapCoordsJs(hearLoc.targetId, hearLoc.tapXNorm, hearLoc.tapYNorm)
                        ).trim() == "true"
                        if (safeHit) {
                            IsolatedTouchGestureExecutor.performNativeTouchTapOnly(
                                webView = wv,
                                xNorm = hearLoc.tapXNorm,
                                yNorm = hearLoc.tapYNorm,
                                jitterRadiusNorm = 0.006f
                            )
                        } else false
                    } else false
                    if (!tapped && hearLoc.targetId.isNotBlank()) {
                        evaluateJsAsync(wv, IsolatedAiPersonaEngine.buildClickTargetByIdJs(hearLoc.targetId))
                    }
                }
                captureAudioCaptchaBytesFromWebView(host, wv, currentPageUrl)
            }
        } finally {
            if (!prevMuted) {
                setWebViewAudioMutedSafely(wv, false)
            }
        }

        if (capturedAudio == null) {
            host.hostAiStatusText = "[Nghe nền] Chưa lấy được luồng âm thanh CAPTCHA — chuyển sang dự phòng..."
            return null
        }

        val (audioBytes, audioMime) = capturedAudio
        host.hostAiStatusText = "[Nghe nền → AutoFill] Đang giải mã 6 số từ âm thanh (${audioBytes.size / 1024} KB)..."
        val effectiveHint = if (bgDet?.expectSixDigits == true) {
            "6 digits $textHint"
        } else {
            textHint
        }
        val solveRes = AudioCaptchaSolver.solveAudioCaptcha(
            audioBytes = audioBytes,
            mimeType = audioMime,
            pageTextHint = effectiveHint
        )

        val debugEvent = MlKitOcrDebugEvent(
            eventId = UUID.randomUUID().toString(),
            timestampMs = System.currentTimeMillis(),
            slotIndex = host.hostSlotIndex,
            appName = host.hostAppName,
            pageUrl = currentPageUrl,
            pageTextSnippet = textHint.replace(Regex("\\s+"), " ").trim().take(160),
            usedCroppedRegion = false,
            cropSummary = "Hear this code silent ($audioMime, ${audioBytes.size} bytes)",
            rawRecognizedLines = listOf("Nghe nền: ${solveRes.spokenTranscript.ifBlank { solveRes.reason }}"),
            rawRecognizedNumbers = listOfNotNull(solveRes.code.takeIf { it.isNotBlank() }),
            selectedCandidate = solveRes.code,
            detectedNumber = solveRes.code,
            mlKitReason = solveRes.reason,
            phase = if (solveRes.solved) MlKitOcrHandoffPhase.SOLVED_DIRECT_ZERO_TOKEN else MlKitOcrHandoffPhase.OCR_RECOGNIZED_PRE_GROQ,
            targetAgentName = solveRes.engineUsed.ifBlank { "HearCode Audio" },
            targetAgentProvider = "Audio Captcha Listener",
            targetAgentModel = "hear-this-code-silent",
            promptPayloadToAgent = "Nghe CAPTCHA trong nền → AutoFill 6 số"
        )

        if (solveRes.solved && solveRes.code.isNotBlank()) {
            return autofillSolvedCaptchaCodeAndSubmit(
                host = host,
                counters = counters,
                wv = wv,
                autoFillOwner = autoFillOwner,
                tapDragAgent = tapDragAgent,
                stepPlan = stepPlan,
                allowWhenStopped = allowWhenStopped,
                solvedCode = solveRes.code,
                statusPrefix = "[Nghe nền → AutoFill]",
                debugEventBase = debugEvent,
                responseSummary = "Nghe nền '${solveRes.code}' → AutoFill gõ phím"
            )
        }

        MlKitOcrDebugBus.emitFromAnyProcess(
            host.appContext,
            debugEvent.copy(agentResponseSummary = "Nghe nền thất bại: ${solveRes.reason}")
        )
        return null
    }

    private suspend fun executeMlKitAutofillSixDigitCaptcha(
        host: AiAutomationHost,
        counters: AiLoopMutableCounters,
        wv: WebView,
        currentPageUrl: String,
        primaryAgentConfig: CustomAiAgentConfig,
        personaAgent: CustomAiAgentConfig?,
        tapDragAgent: CustomAiAgentConfig?,
        stepPlan: IsolatedAiPersonaEngine.HumanFormStepPlan?,
        allowWhenStopped: Boolean
    ): LoopStepControl {
        val autoFillOwner = personaAgent ?: primaryAgentConfig
        host.hostActiveExecutingAgent = autoFillOwner
        host.hostActiveExecutingRoleLabel = "Hear Code + AutoFill"
        host.hostActiveSwarmAgent = SwarmAgentRole.DOM_FORM
        host.hostAiStatusText = "[Hear Code → AutoFill] Đang kiểm tra nút 'Hear this code' để nghe mã CAPTCHA..."

        if (counters.lastMlKitCaptchaUrl != currentPageUrl) {
            counters.lastMlKitCaptchaUrl = currentPageUrl
            counters.mlKitCaptchaAttemptsOnUrl = 0
        }

        if (counters.mlKitCaptchaAttemptsOnUrl >= 6) {
            host.hostAiStatusText = "[Hear Code + AutoFill] Đã thử 6 lượt trên trang CAPTCHA này — hãy kiểm tra thủ công."
            if (!allowWhenStopped) host.hostIsAiRunning = false
            return LoopStepControl.BREAK
        }

        if (counters.mlKitCaptchaAttemptsOnUrl == 3) {
            val refreshed = evaluateJsAsync(wv, IsolatedAiPersonaEngine.buildClickRefreshCaptchaJs()).trim() == "true"
            if (refreshed) {
                host.hostAiStatusText = "[Hear Code + AutoFill] Đang làm mới mã CAPTCHA..."
                delay(IsolatedTouchGestureExecutor.humanTriangularLong(1400L, 2100L))
            }
        }

        val textHint = evaluateJsAsync(
            wv,
            "(function(){ return (document.body && document.body.innerText) ? document.body.innerText.slice(0, 600) : ''; })();"
        )

        // 1. Primary path: Click "Hear this code", listen to audio stream, transcribe & AutoFill
        val audioOutcome = trySolveHearThisCodeAudioCaptcha(
            host = host,
            counters = counters,
            wv = wv,
            currentPageUrl = currentPageUrl,
            textHint = textHint,
            autoFillOwner = autoFillOwner,
            tapDragAgent = tapDragAgent,
            stepPlan = stepPlan,
            allowWhenStopped = allowWhenStopped
        )
        if (audioOutcome != null) {
            return audioOutcome
        }

        // 2. Fallback path (only if page has no "Hear this code" audio or audio could not be decoded): ML Kit 6-digit OCR
        host.hostAiStatusText = "[ML Kit + AutoFill] Dự phòng quét 6 số CAPTCHA bằng ML Kit OCR..."
        val cropRaw = evaluateJsAsync(wv, MlKitCaptchaSolver.buildLocateCaptchaImageRectJs())
        val cropRect = MlKitCaptchaSolver.parseCaptchaCropRect(cropRaw)
        val cropSummary = if (cropRect != null && cropRect.found) {
            String.format(
                Locale.US,
                "Crop(%.2f,%.2f..%.2f,%.2f) + Full form",
                cropRect.leftNorm,
                cropRect.topNorm,
                cropRect.rightNorm,
                cropRect.bottomNorm
            )
        } else {
            "Full form"
        }

        var res: MlKitCaptchaResult? = null
        val maxCapturePasses = 2
        for (pass in 1..maxCapturePasses) {
            val screenshot = captureWebViewBitmap(wv) ?: break
            val scanRes = try {
                MlKitCaptchaSolver.solveSixDigitCaptchaFromBitmap(
                    screenshot = screenshot,
                    cropRect = cropRect,
                    pageTextHint = textHint,
                    allowFullPageFallback = true
                )
            } finally {
                if (!screenshot.isRecycled) screenshot.recycle()
            }
            res = scanRes
            if (scanRes.solved && scanRes.captchaText.length == 6) break
            if (pass < maxCapturePasses) {
                delay(IsolatedTouchGestureExecutor.humanTriangularLong(650L, 950L))
            }
        }

        val finalRes = res ?: MlKitCaptchaResult(
            solved = false,
            reason = "Không chụp được màn hình WebView để quét ML Kit."
        )
        val debugEventId = UUID.randomUUID().toString()
        val ocrCapturedAtMs = System.currentTimeMillis()
        val baseDebugEvent = MlKitOcrDebugEvent(
            eventId = debugEventId,
            timestampMs = ocrCapturedAtMs,
            slotIndex = host.hostSlotIndex,
            appName = host.hostAppName,
            pageUrl = currentPageUrl,
            pageTextSnippet = textHint.replace(Regex("\\s+"), " ").trim().take(160),
            usedCroppedRegion = finalRes.usedCroppedRegion,
            cropSummary = cropSummary,
            rawRecognizedLines = finalRes.rawRecognizedLines,
            rawRecognizedNumbers = finalRes.rawRecognizedNumbers,
            selectedCandidate = finalRes.captchaText,
            detectedNumber = finalRes.detectedNumber,
            mlKitReason = finalRes.reason,
            phase = if (finalRes.solved && finalRes.captchaText.length == 6) {
                MlKitOcrHandoffPhase.SOLVED_DIRECT_ZERO_TOKEN
            } else {
                MlKitOcrHandoffPhase.OCR_RECOGNIZED_PRE_GROQ
            },
            targetAgentName = "AutoFill (ML Kit Fallback)",
            targetAgentProvider = "ML Kit On-Device",
            targetAgentModel = "text-recognition-latin",
            promptPayloadToAgent = "Hear this code chưa có audio → dự phòng ML Kit OCR → AutoFill",
            agentResponseSummary = ""
        )

        if (finalRes.solved && finalRes.captchaText.length == 6) {
            return autofillSolvedCaptchaCodeAndSubmit(
                host = host,
                counters = counters,
                wv = wv,
                autoFillOwner = autoFillOwner,
                tapDragAgent = tapDragAgent,
                stepPlan = stepPlan,
                allowWhenStopped = allowWhenStopped,
                solvedCode = finalRes.captchaText,
                statusPrefix = "[ML Kit → AutoFill]",
                debugEventBase = baseDebugEvent,
                responseSummary = "ML Kit đọc '${finalRes.captchaText}' → AutoFill điền"
            )
        }

        // Did not capture audio or read 6 digits yet — retry cleanly
        counters.mlKitCaptchaAttemptsOnUrl++
        val seenNums = finalRes.rawRecognizedNumbers.joinToString(", ").ifBlank { "chưa rõ" }
        host.hostAiStatusText = "[Hear Code + ML Kit] Chưa lấy được mã CAPTCHA (thấy: $seenNums) — đang thử lại..."
        MlKitOcrDebugBus.emitFromAnyProcess(
            host.appContext,
            baseDebugEvent.copy(
                agentResponseSummary = "Chờ nghe Hear this code / ML Kit đọc đủ 6 số"
            )
        )
        delay(IsolatedTouchGestureExecutor.humanTriangularLong(950L, 1450L))
        return LoopStepControl.PROCEED
    }

    private suspend fun executeCaptchaAgentPass(
        host: AiAutomationHost,
        counters: AiLoopMutableCounters,
        wv: WebView,
        rawStage: String,
        currentPageUrl: String,
        primaryAgentConfig: CustomAiAgentConfig,
        personaAgent: CustomAiAgentConfig?,
        captchaAgent: CustomAiAgentConfig?,
        checkpoint282Agent: CustomAiAgentConfig?,
        tapDragAgent: CustomAiAgentConfig?
    ) {
        val textHint = evaluateJsAsync(
            wv,
            "(function(){ return (document.body && document.body.innerText) ? document.body.innerText.slice(0, 500) : ''; })();"
        )
        val cropRaw = evaluateJsAsync(wv, MlKitCaptchaSolver.buildLocateCaptchaImageRectJs())
        val cropRect = MlKitCaptchaSolver.parseCaptchaCropRect(cropRaw)

        // Strict policy: Any text/6-digit CAPTCHA uses ONLY ML Kit + AutoFill, NEVER AI Agent
        if (MlKitCaptchaSolver.isTextCaptchaCandidatePage(textHint, cropRect)) {
            executeMlKitAutofillSixDigitCaptcha(
                host = host,
                counters = counters,
                wv = wv,
                currentPageUrl = currentPageUrl,
                primaryAgentConfig = primaryAgentConfig,
                personaAgent = personaAgent,
                tapDragAgent = tapDragAgent,
                stepPlan = null,
                allowWhenStopped = false
            )
            return
        }

        val is282Page = rawStage == "CHECKPOINT_282" ||
            currentPageUrl.contains("checkpoint", ignoreCase = true) ||
            currentPageUrl.contains("282", ignoreCase = true)
        val specializedAgent = if (is282Page) {
            checkpoint282Agent ?: captchaAgent ?: primaryAgentConfig
        } else {
            captchaAgent ?: checkpoint282Agent ?: primaryAgentConfig
        }
        val activeRoleCap = if (is282Page && checkpoint282Agent != null) {
            AutoFillCapability.CHECKPOINT_282
        } else {
            AutoFillCapability.CAPTCHA
        }
        host.hostActiveExecutingAgent = specializedAgent
        host.hostActiveExecutingRoleLabel = activeRoleCap.label
        host.hostActiveSwarmAgent = SwarmAgentRole.CAPTCHA
        val activeAgentTag = specializedAgent.agentName.ifBlank { "Captcha Agent" }
        host.hostAiStatusText = "[$activeAgentTag] Đang phân tích CAPTCHA kéo thả / lưới ảnh..."

        val screenshot = captureWebViewBitmap(wv)
        if (screenshot == null) {
            delay(1200L)
            return
        }

        val domMapForCaptcha = evaluateJsAsync(wv, IsolatedTouchGestureExecutor.buildDomInteractiveMapJs())
        val decisionRes = try {
            IsolatedAiPersonaEngine.solveCheckpoint282FromBitmap(
                context = host.appContext,
                screenshot = screenshot,
                pageUrlHint = currentPageUrl,
                pageTextHint = textHint,
                agentConfig = specializedAgent,
                mlKitOcrHint = "",
                mlKitRecognizedNumbers = emptyList(),
                domInteractiveMap = domMapForCaptcha
            )
        } finally {
            if (!screenshot.isRecycled) screenshot.recycle()
        }

        decisionRes.onSuccess { decision ->
            if (decision.reasoning.isNotBlank()) {
                host.hostAiStatusText = "[$activeAgentTag] ${decision.reasoning}"
            }
            applyCaptchaDecision(
                host = host,
                counters = counters,
                wv = wv,
                currentPageUrl = currentPageUrl,
                decision = decision,
                mlKitResult = null,
                primaryAgentConfig = primaryAgentConfig,
                personaAgent = personaAgent,
                specializedAgent = specializedAgent,
                checkpoint282Agent = checkpoint282Agent,
                tapDragAgent = tapDragAgent,
                activeAgentTag = activeAgentTag
            )
        }.onFailure { err ->
            val errMsg = err.localizedMessage ?: "Không thể phân tích"
            host.hostAiStatusText = "[$activeAgentTag] Lỗi phân tích: $errMsg"
        }
    }

    private suspend fun applyCaptchaDecision(
        host: AiAutomationHost,
        counters: AiLoopMutableCounters,
        wv: WebView,
        currentPageUrl: String,
        decision: CaptchaVisionDecision,
        mlKitResult: MlKitCaptchaResult?,
        primaryAgentConfig: CustomAiAgentConfig,
        personaAgent: CustomAiAgentConfig?,
        specializedAgent: CustomAiAgentConfig,
        checkpoint282Agent: CustomAiAgentConfig?,
        tapDragAgent: CustomAiAgentConfig?,
        activeAgentTag: String
    ) {
        when (decision.screenType) {
            "TEXT_CAPTCHA" -> {
                // Strict rule: 6-digit/text CAPTCHA always uses ML Kit + AutoFill only (never AI Agent output)
                executeMlKitAutofillSixDigitCaptcha(
                    host = host,
                    counters = counters,
                    wv = wv,
                    currentPageUrl = currentPageUrl,
                    primaryAgentConfig = primaryAgentConfig,
                    personaAgent = personaAgent,
                    tapDragAgent = tapDragAgent,
                    stepPlan = null,
                    allowWhenStopped = false
                )
            }
            "SLIDER_DRAG" -> {
                val dragOwner = tapDragAgent ?: specializedAgent.takeIf { it.canAutoTapAndDrag }
                if (dragOwner != null && decision.dragStartXNorm in 0f..1f && decision.dragEndXNorm in 0f..1f) {
                    host.hostActiveExecutingAgent = dragOwner
                    host.hostActiveExecutingRoleLabel = AutoFillCapability.TAP_DRAG.label
                    host.hostActiveSwarmAgent = SwarmAgentRole.GESTURE
                    val sy = if (decision.dragStartYNorm in 0f..1f) decision.dragStartYNorm else 0.55f
                    val ey = if (decision.dragEndYNorm in 0f..1f) decision.dragEndYNorm else sy
                    IsolatedTouchGestureExecutor.performSmoothDragDrop(
                        webView = wv,
                        startXNorm = decision.dragStartXNorm,
                        startYNorm = sy,
                        endXNorm = decision.dragEndXNorm,
                        endYNorm = ey
                    )
                    host.hostAiStatusText = "[${dragOwner.agentName.ifBlank { "Gesture Agent" }}] Đã kéo thả thanh trượt CAPTCHA..."
                }
            }
            "IMAGE_GRID" -> {
                if (decision.gridIndices.isNotEmpty()) {
                    evaluateJsAsync(
                        wv,
                        IsolatedAiPersonaEngine.buildClickImageGridTilesJs(decision.gridIndices)
                    )
                    host.hostAiStatusText = "[$activeAgentTag] Đã chọn ô lưới ${decision.gridIndices} & bấm Verify..."
                }
            }
            "CHECKBOX_CLICK", "APPEAL_BUTTON" -> {
                val actionOwner = if (decision.screenType == "APPEAL_BUTTON") {
                    checkpoint282Agent ?: specializedAgent
                } else {
                    tapDragAgent ?: specializedAgent
                }
                host.hostActiveExecutingAgent = actionOwner
                var clicked = false
                if (decision.buttonToClick.isNotBlank()) {
                    val res = evaluateJsAsync(
                        wv,
                        IsolatedAiPersonaEngine.buildClickButtonByTextJs(decision.buttonToClick)
                    )
                    clicked = res.trim() == "true"
                }
                if (!clicked && tapDragAgent != null && decision.tapXNorm in 0f..1f && decision.tapYNorm in 0f..1f) {
                    host.hostActiveSwarmAgent = SwarmAgentRole.GESTURE
                    IsolatedTouchGestureExecutor.performHumanTap(wv, decision.tapXNorm, decision.tapYNorm)
                    host.hostAiStatusText = "[${actionOwner.agentName.ifBlank { "Gesture Agent" }}] Đã chạm tọa độ nút/checkbox..."
                }
            }
            "SELFIE_UPLOAD" -> {
                executeCheckpoint282SelfieUploadAndSubmit(
                    host = host,
                    counters = counters,
                    wv = wv,
                    active282Owner = checkpoint282Agent ?: specializedAgent
                )
            }
            else -> {
                var handled = false
                if (decision.buttonToClick.isNotBlank()) {
                    val res = evaluateJsAsync(
                        wv,
                        IsolatedAiPersonaEngine.buildClickButtonByTextJs(decision.buttonToClick)
                    )
                    handled = res.trim() == "true"
                }
                if (!handled && tapDragAgent != null && decision.tapXNorm in 0f..1f && decision.tapYNorm in 0f..1f) {
                    host.hostActiveSwarmAgent = SwarmAgentRole.GESTURE
                    IsolatedTouchGestureExecutor.performHumanTap(wv, decision.tapXNorm, decision.tapYNorm)
                }
            }
        }
    }

    private suspend fun executeScrollingOrIdleScan(
        host: AiAutomationHost,
        counters: AiLoopMutableCounters,
        wv: WebView,
        rawStage: String,
        currentPageUrl: String,
        primaryAgentConfig: CustomAiAgentConfig,
        personaAgent: CustomAiAgentConfig?,
        captchaAgent: CustomAiAgentConfig?,
        checkpoint282Agent: CustomAiAgentConfig?,
        tapDragAgent: CustomAiAgentConfig?
    ): LoopStepControl {
        counters.idleCount++
        counters.scrollOrIdleToRegCount++
        val quickHint = evaluateJsAsync(
            wv,
            "(function(){ return (document.body && document.body.innerText) ? document.body.innerText.slice(0, 600) : ''; })();"
        )
        val quickCrop = MlKitCaptchaSolver.parseCaptchaCropRect(
            evaluateJsAsync(wv, MlKitCaptchaSolver.buildLocateCaptchaImageRectJs())
        )
        if (MlKitCaptchaSolver.isTextCaptchaCandidatePage(quickHint, quickCrop)) {
            return executeMlKitAutofillSixDigitCaptcha(
                host = host,
                counters = counters,
                wv = wv,
                currentPageUrl = currentPageUrl,
                primaryAgentConfig = primaryAgentConfig,
                personaAgent = personaAgent,
                tapDragAgent = tapDragAgent,
                stepPlan = null,
                allowWhenStopped = false
            )
        }
        if (captchaAgent != null && counters.visionAttemptCount < captchaAgent.maxVisionRetries) {
            // Only non-text (slider/grid/selfie) challenges can invoke vision fallback
        }

        val clickedSplashDirect = !counters.hasEnteredRegFlow && evaluateJsAsync(
            wv,
            "(function(){ var txt=((document.body&&document.body.innerText)?document.body.innerText:'').toLowerCase(); var hasInputs=Array.from(document.querySelectorAll('input,select,[role=\"radio\"],[role=\"switch\"],[role=\"checkbox\"]')).some(function(el){ var r=el.getBoundingClientRect(); var st=window.getComputedStyle(el); return st && st.display!=='none' && st.visibility!=='hidden' && st.opacity!=='0' && r.width>0 && r.height>0; }); if(hasInputs) return false; if(!/get started|bắt đầu/.test(txt) || /what.?s your name|enter your name|what.?s your birthday|when.?s your birthday|date of birth|what.?s your gender|select your pronoun|what.?s your mobile|what.?s your email|create a password|terms and conditions|agree to all|confirmation code|enter the code/.test(txt)) return false; return true; })();"
        ).trim() == "true" && (
            evaluateJsAsync(wv, IsolatedAiPersonaEngine.buildClickButtonByTextJs("Get started")).trim() == "true" ||
                evaluateJsAsync(wv, IsolatedAiPersonaEngine.buildClickButtonByTextJs("Bắt đầu")).trim() == "true"
            )
        if (clickedSplashDirect) {
            counters.idleCount = 0
            counters.scrollOrIdleToRegCount = 0
            counters.geminiFormAssistCount = 0
            counters.hasEnteredRegFlow = true
            host.hostAiStatusText = "[Form Agent] Đã bấm 'Get started' (không chọn Find my account)..."
            delay(1600L)
            return LoopStepControl.CONTINUE
        }

        val geminiFormOwner = personaAgent ?: tapDragAgent
        val shouldUseGeminiFormAssist = geminiFormOwner != null &&
            (geminiFormOwner.isGeminiFree() || geminiFormOwner.resolveEndpointAndKey() == null) &&
            counters.scrollOrIdleToRegCount >= 1 &&
            counters.geminiFormAssistCount < 5
        if (shouldUseGeminiFormAssist) {
            val handledByGemini = executeGeminiSmartFormAssist(
                host = host,
                counters = counters,
                wv = wv,
                currentPageUrl = currentPageUrl,
                geminiOwner = geminiFormOwner,
                tapDragAgent = tapDragAgent
            )
            if (handledByGemini) {
                return LoopStepControl.CONTINUE
            }
        }

        val activeVisionOwner = tapDragAgent
        if (activeVisionOwner != null && counters.scrollOrIdleToRegCount >= 1 && counters.visionNavFallbackCount < 4) {
            val handledByVision = executeVisionNavigationFallback(
                host = host,
                counters = counters,
                wv = wv,
                rawStage = rawStage,
                currentPageUrl = currentPageUrl,
                primaryAgentConfig = primaryAgentConfig,
                activeVisionOwner = activeVisionOwner,
                personaAgent = personaAgent,
                captchaAgent = captchaAgent,
                checkpoint282Agent = checkpoint282Agent,
                tapDragAgent = tapDragAgent
            )
            if (handledByVision) {
                return LoopStepControl.CONTINUE
            }
        }

        if (tapDragAgent != null) {
            IsolatedTouchGestureExecutor.performSwipeScroll(webView = wv, scrollUp = false)
            delay(IsolatedTouchGestureExecutor.humanTriangularLong(480L, 950L))
        }

        val curUrl = wv.url.orEmpty()
        val isPostSignupUrl = isPostSignupOrProtectedUrl(
            curUrl = curUrl,
            hasSubmittedSignupOrConsent = counters.hasSubmittedSignupOrConsent,
            hasEnteredRegFlow = counters.hasEnteredRegFlow
        )
        if (host.hostIsFacebookApp && counters.scrollOrIdleToRegCount >= 8 && !counters.navigatedDirectReg && !counters.hasEnteredRegFlow && !isPostSignupUrl) {
            counters.navigatedDirectReg = true
            counters.scrollOrIdleToRegCount = 0
            host.hostAiStatusText = "[Form Agent] Đang mở thẳng trang đăng ký English (/reg)..."
            host.hostCurrentUrl = TARGET_REG_URL
            host.hostIsPageLoading = true
            wv.loadUrl(TARGET_REG_URL, englishHeaders)
            delay(IsolatedTouchGestureExecutor.humanTriangularLong(2100L, 2900L))
        } else {
            delay(IsolatedTouchGestureExecutor.humanTriangularLong(1250L, 1850L))
        }
        return LoopStepControl.PROCEED
    }

    internal suspend fun resolveGeminiPersonaFieldValue(
        host: AiAutomationHost,
        personaField: String,
        literalValue: String
    ): String {
        val persona = host.hostActivePersona
        return when (personaField.uppercase(Locale.US)) {
            "FIRST_NAME" -> persona.firstName
            "LAST_NAME" -> persona.lastName
            "FULL_NAME" -> persona.fullName
            "EMAIL" -> {
                var emailVal = persona.email
                if (host.hostLinkedEmail.isBlank() && (!host.hostIsEmailLockedForSession || host.hostMailboxSession?.isLiveVerified != true)) {
                    val vmWebNow = host.hostVookMailWebView
                    val openSynced = if (vmWebNow != null && !host.hostVookMailCrashExhausted) {
                        IsolatedTempMailClient.syncLiveMailboxFromWebView(
                            webView = vmWebNow,
                            provider = host.hostMailboxSession?.provider ?: host.hostActiveTempMailProvider,
                            preferredLocalPart = persona.fullName.ifBlank { host.hostProfileName },
                            ensureOpenMail = true,
                            timeoutMs = 5_500L
                        )
                    } else null
                    val syncedMail = if (openSynced != null && openSynced.isLiveVerified && openSynced.address.isNotBlank()) {
                        openSynced
                    } else {
                        host.awaitLiveMailboxSession(
                            preferredLocalPart = persona.fullName.ifBlank { host.hostProfileName },
                            resetExistingSession = !host.hostHasResetVookMailStorage && host.hostContainerSwitchedInSlot,
                            previousEmail = ""
                        )
                    }
                    if (syncedMail.isLiveVerified && syncedMail.address.isNotBlank()) {
                        host.hostActivePersona = host.hostActivePersona.copy(email = syncedMail.address)
                        host.hostMailboxSession = syncedMail
                        host.hostHasResetVookMailStorage = true
                        emailVal = syncedMail.address
                    }
                } else if (host.hostLinkedEmail.isBlank() && host.hostMailboxSession?.isLiveVerified == true) {
                    emailVal = host.hostMailboxSession?.address.orEmpty().ifBlank { emailVal }
                }
                host.hostIsEmailLockedForSession = true
                emailVal
            }
            "PASSWORD" -> persona.password
            "DOB_DAY" -> persona.dobDay.toString()
            "DOB_MONTH" -> persona.dobMonth.toString()
            "DOB_YEAR" -> persona.dobYear.toString()
            "DOB_MM_DD_YYYY" -> persona.dobFormatted
            "DOB_YYYY_MM_DD" -> String.format(Locale.US, "%04d-%02d-%02d", persona.dobYear, persona.dobMonth, persona.dobDay)
            "GENDER" -> persona.gender
            else -> literalValue
        }
    }

    private suspend fun executeGeminiSmartFormAssist(
        host: AiAutomationHost,
        counters: AiLoopMutableCounters,
        wv: WebView,
        currentPageUrl: String,
        geminiOwner: CustomAiAgentConfig,
        tapDragAgent: CustomAiAgentConfig?
    ): Boolean {
        val agentTag = geminiOwner.agentName.ifBlank { "Gemini Free" }
        host.hostActiveExecutingAgent = geminiOwner
        host.hostActiveExecutingRoleLabel = AutoFillCapability.PERSONA.label
        host.hostActiveSwarmAgent = SwarmAgentRole.DOM_FORM
        counters.geminiFormAssistCount++

        val domSnapshotRaw = evaluateJsAsync(wv, FirebaseGeminiFormAgent.buildDomFormSnapshotJs())
        if (domSnapshotRaw.isBlank()) return false

        val snapshotParsed = runCatching { JSONObject(domSnapshotRaw) }.getOrNull() ?: return false
        val elementsArr = snapshotParsed.optJSONArray("elements")
        if (elementsArr == null || elementsArr.length() == 0) return false

        host.hostAiStatusText = "[$agentTag] Đang phân tích biểu mẫu thông minh bằng Gemini Free..."
        val pageTextSnippet = snapshotParsed.optString("text")
        val hint = buildString {
            if (counters.hasEnteredRegFlow) {
                append("Đã vào luồng đăng ký — không bấm Get started, Back hay Find my account. ")
            }
            if (counters.lastGeminiAssistHint.isNotBlank()) {
                append(counters.lastGeminiAssistHint)
            }
        }.trim()

        val resolvedPageUrl = snapshotParsed.optString("url", currentPageUrl)
        val screenshot = captureWebViewBitmap(wv)
        val planRes = try {
            FirebaseGeminiFormAgent.decideSmartFormStep(
                pageUrl = resolvedPageUrl,
                pageTextSnippet = pageTextSnippet,
                domSnapshotJson = domSnapshotRaw,
                personaGender = host.hostActivePersona.gender,
                personaDobFormatted = host.hostActivePersona.dobFormatted,
                previousHint = hint,
                customSystemPrompt = geminiOwner.systemPrompt,
                screenshot = screenshot,
                modelHint = geminiOwner.modelName.ifBlank { FirebaseGeminiFormAgent.PRIMARY_MODEL }
            )
        } finally {
            if (screenshot != null && !screenshot.isRecycled) screenshot.recycle()
        }

        val plan: GeminiFormStepPlan = planRes.getOrElse { err ->
            val msg = err.localizedMessage?.takeIf { it.isNotBlank() } ?: err.javaClass.simpleName
            host.hostAiStatusText = "[$agentTag] Lỗi Gemini Free: $msg"
            return false
        }

        counters.lastGeminiAssistHint = "${plan.actionType}:${plan.personaField}:${plan.buttonText}:${plan.reasoning}".take(160)
        if (plan.reasoning.isNotBlank()) {
            host.hostAiStatusText = "[$agentTag] ${plan.reasoning}"
        }

        var humanTargetId = ""
        var resolvedLabel = plan.buttonText
        var tapX = plan.tapXNorm
        var tapY = plan.tapYNorm
        if (plan.targetId.isNotBlank()) {
            val metaRaw = evaluateJsAsync(wv, FirebaseGeminiFormAgent.buildFocusOrResolveGeminiElementJs(plan.targetId))
            runCatching {
                val meta = JSONObject(metaRaw)
                if (meta.optBoolean("found", false)) {
                    humanTargetId = meta.optString("humanTargetId")
                    resolvedLabel = meta.optString("label").ifBlank { plan.buttonText }
                    val fx = meta.optDouble("xNorm", -1.0).toFloat()
                    val fy = meta.optDouble("yNorm", -1.0).toFloat()
                    if (fx in 0f..1f && fy in 0f..1f) {
                        tapX = fx
                        tapY = fy
                    }
                }
            }
        }

        when (plan.actionType) {
            "TYPE_VALUE" -> {
                val valueToType = resolveGeminiPersonaFieldValue(host, plan.personaField, plan.literalValue)
                if (humanTargetId.isBlank() || valueToType.isBlank()) return false
                counters.idleCount = 0
                counters.scrollOrIdleToRegCount = 0
                counters.hasEnteredRegFlow = true
                typeTextHumanLike(
                    host = host,
                    wv = wv,
                    targetId = humanTargetId,
                    value = valueToType,
                    tapXNorm = tapX,
                    tapYNorm = tapY,
                    needsScrollWait = false,
                    fieldLabel = resolvedLabel
                )
                delay((320L..580L).random())
                return true
            }
            "SELECT_OPTION" -> {
                val valueToSelect = resolveGeminiPersonaFieldValue(host, plan.personaField, plan.literalValue)
                if (humanTargetId.isBlank() || valueToSelect.isBlank()) return false
                counters.idleCount = 0
                counters.scrollOrIdleToRegCount = 0
                counters.hasEnteredRegFlow = true
                val ok = evaluateJsAsync(
                    wv,
                    IsolatedAiPersonaEngine.buildSetSelectOrDateValueJs(
                        targetId = humanTargetId,
                        value = valueToSelect,
                        fieldLabel = resolvedLabel
                    )
                ).trim() == "true"
                if (ok) {
                    delay((300L..540L).random())
                }
                return ok
            }
            "CLICK_BUTTON" -> {
                val combined = "$resolvedLabel ${plan.buttonText} ${plan.reasoning}".trim()
                if (blockedRecoveryRegex.containsMatchIn(combined)) {
                    host.hostAiStatusText = "[$agentTag] Đã chặn nút khôi phục/đăng nhập."
                    return false
                }
                val btnLabel = plan.buttonText.ifBlank { resolvedLabel }.trim()
                if (backOrCancelControlRegex.matches(btnLabel) ||
                    (counters.hasEnteredRegFlow && splashGetStartedRegex.containsMatchIn(btnLabel))
                ) {
                    host.hostAiStatusText = "[$agentTag] Đã chặn chạm nút quay lại '$btnLabel'."
                    return false
                }
                if (btnLabel.contains("get started", ignoreCase = true) ||
                    btnLabel.contains("bắt đầu", ignoreCase = true) ||
                    btnLabel.contains("create new account", ignoreCase = true)
                ) {
                    counters.hasEnteredRegFlow = true
                }
                if (btnLabel.contains("agree", ignoreCase = true) ||
                    btnLabel.contains("sign up", ignoreCase = true) ||
                    btnLabel.contains("đồng ý", ignoreCase = true) ||
                    btnLabel.contains("đăng ký", ignoreCase = true)
                ) {
                    counters.hasSubmittedSignupOrConsent = true
                }
                val tapped = if (tapDragAgent != null && tapX in 0f..1f && tapY in 0f..1f) {
                    val safe = humanTargetId.isBlank() || evaluateJsAsync(
                        wv,
                        IsolatedAiPersonaEngine.buildVerifySafeTapCoordsJs(humanTargetId, tapX, tapY)
                    ).trim() == "true"
                    if (safe) {
                        IsolatedTouchGestureExecutor.performNativeTouchTapOnly(
                            webView = wv,
                            xNorm = tapX,
                            yNorm = tapY,
                            jitterRadiusNorm = 0.004f
                        )
                    } else false
                } else false

                if (tapped) {
                    delay(360L)
                    if (!host.hostIsPageLoading && humanTargetId.isNotBlank()) {
                        evaluateJsAsync(
                            wv,
                            IsolatedAiPersonaEngine.buildEnsureTargetClickedAfterTouchJs(humanTargetId, "NEXT_STEP")
                        )
                    }
                } else {
                    val domClicked = (humanTargetId.isNotBlank() && evaluateJsAsync(
                        wv,
                        IsolatedAiPersonaEngine.buildClickTargetByIdJs(humanTargetId)
                    ).trim() == "true") || (btnLabel.isNotBlank() && evaluateJsAsync(
                        wv,
                        IsolatedAiPersonaEngine.buildClickButtonByTextJs(btnLabel)
                    ).trim() == "true")
                    if (!domClicked) return false
                }
                counters.idleCount = 0
                counters.scrollOrIdleToRegCount = 0
                delay(geminiOwner.autoStepDelayMs.coerceAtLeast(1000L))
                return true
            }
            "SCROLL_DOWN" -> {
                host.hostActiveSwarmAgent = SwarmAgentRole.GESTURE
                val scrolled = IsolatedTouchGestureExecutor.performSwipeScroll(webView = wv, scrollUp = false)
                delay(1200L)
                return scrolled
            }
            else -> return false
        }
    }

    private suspend fun executeVisionNavigationFallback(
        host: AiAutomationHost,
        counters: AiLoopMutableCounters,
        wv: WebView,
        rawStage: String,
        currentPageUrl: String,
        primaryAgentConfig: CustomAiAgentConfig,
        activeVisionOwner: CustomAiAgentConfig,
        personaAgent: CustomAiAgentConfig?,
        captchaAgent: CustomAiAgentConfig?,
        checkpoint282Agent: CustomAiAgentConfig?,
        tapDragAgent: CustomAiAgentConfig?
    ): Boolean {
        host.hostActiveExecutingAgent = activeVisionOwner
        host.hostActiveExecutingRoleLabel = AutoFillCapability.TAP_DRAG.label
        host.hostActiveSwarmAgent = SwarmAgentRole.VISION_UI
        val visionOwnerTag = activeVisionOwner.agentName.ifBlank { "Vision UI Agent" }
        host.hostAiStatusText = "[$visionOwnerTag] Đang quét màn hình tìm nút bấm / kéo thả..."
        val screenshot = captureWebViewBitmap(wv) ?: return false
        val domMap = evaluateJsAsync(wv, IsolatedTouchGestureExecutor.buildDomInteractiveMapJs())
        val visionHint = buildString {
            if (counters.hasEnteredRegFlow) {
                append("ĐÃ VÀO FORM ĐĂNG KÝ — TUYỆT ĐỐI KHÔNG bấm Get started, Back hay Find my account. ")
            }
            if (counters.lastVisionActionHint.isNotBlank()) {
                append(counters.lastVisionActionHint)
            }
        }.trim()
        val activeUrlNow = wv.url.orEmpty()
        val visionPersonaSummary = "${host.hostActivePersona.fullName}, ${host.hostActivePersona.email}, DOB ${host.hostActivePersona.dobFormatted}"
        val planRes = try {
            IsolatedVisionUiNavigator.analyzeScreenForAction(
                context = host.appContext,
                screenshot = screenshot,
                pageUrl = activeUrlNow,
                domInteractiveMap = domMap,
                personaSummary = visionPersonaSummary,
                previousAttemptHint = visionHint,
                agentConfig = activeVisionOwner
            )
        } finally {
            if (!screenshot.isRecycled) screenshot.recycle()
        }
        val plan = planRes.getOrNull() ?: return false
        counters.lastVisionActionHint = "${plan.actionType}: ${plan.reasoning}"
        when (plan.actionType) {
            "TAP_COORDINATE" -> {
                if (plan.tapXNorm in 0f..1f && plan.tapYNorm in 0f..1f) {
                    val targetHitText = evaluateJsAsync(
                        wv,
                        "(function(){ try { var x=Math.round((window.innerWidth||360)*${plan.tapXNorm}); var y=Math.round((window.innerHeight||640)*${plan.tapYNorm}); var el=document.elementFromPoint(x,y); if(!el) return ''; var btn=el.closest('a,button,[role=\"button\"],[role=\"link\"],[tabindex]')||el; return ((btn.innerText||btn.textContent||btn.getAttribute('aria-label')||'')+'').replace(/\\s+/g,' ').trim(); } catch(_e){ return ''; } })();"
                    ).trim()
                    if (blockedRecoveryRegex.containsMatchIn(targetHitText) ||
                        blockedRecoveryRegex.containsMatchIn(plan.targetText) ||
                        blockedRecoveryRegex.containsMatchIn(plan.reasoning)
                    ) {
                        val clickedGetStarted = if (!counters.hasEnteredRegFlow) {
                            evaluateJsAsync(
                                wv,
                                IsolatedAiPersonaEngine.buildClickButtonByTextJs("Get started")
                            ).trim() == "true" || evaluateJsAsync(
                                wv,
                                IsolatedAiPersonaEngine.buildClickButtonByTextJs("Bắt đầu")
                            ).trim() == "true"
                        } else false
                        host.hostAiStatusText = if (clickedGetStarted) {
                            counters.hasEnteredRegFlow = true
                            "[$visionOwnerTag] Đã chặn Find my account — chuyển sang bấm 'Get started'"
                        } else {
                            "[$visionOwnerTag] Đã bỏ qua nút Find my account..."
                        }
                        counters.visionNavFallbackCount++
                        delay(1600L)
                        return true
                    }
                    val combinedTapLabel = targetHitText.ifBlank { plan.targetText }.trim()
                    if (backOrCancelControlRegex.matches(combinedTapLabel) ||
                        (counters.hasEnteredRegFlow && splashGetStartedRegex.containsMatchIn(combinedTapLabel))
                    ) {
                        host.hostAiStatusText = "[$visionOwnerTag] Đã chặn chạm nhầm nút quay lại '$combinedTapLabel'..."
                        counters.visionNavFallbackCount++
                        delay(900L)
                        return true
                    }
                    host.hostActiveSwarmAgent = SwarmAgentRole.GESTURE
                    IsolatedTouchGestureExecutor.performHumanTap(wv, plan.tapXNorm, plan.tapYNorm)
                    host.hostAiStatusText = "[$visionOwnerTag] Chạm nút: ${plan.reasoning.ifBlank { plan.targetText }}"
                    counters.visionNavFallbackCount++
                    delay(2000L)
                    return true
                }
            }
            "DRAG_DROP" -> {
                if (plan.dragStartXNorm in 0f..1f && plan.dragEndXNorm in 0f..1f) {
                    host.hostActiveSwarmAgent = SwarmAgentRole.GESTURE
                    val sy = if (plan.dragStartYNorm in 0f..1f) plan.dragStartYNorm else 0.5f
                    val ey = if (plan.dragEndYNorm in 0f..1f) plan.dragEndYNorm else sy
                    IsolatedTouchGestureExecutor.performSmoothDragDrop(
                        webView = wv,
                        startXNorm = plan.dragStartXNorm,
                        startYNorm = sy,
                        endXNorm = plan.dragEndXNorm,
                        endYNorm = ey
                    )
                    host.hostAiStatusText = "[$visionOwnerTag] Kéo thả: ${plan.reasoning}"
                    counters.visionNavFallbackCount++
                    delay(2200L)
                    return true
                }
            }
            "CLICK_TEXT" -> {
                if (blockedRecoveryRegex.containsMatchIn(plan.targetText) || blockedRecoveryRegex.containsMatchIn(plan.reasoning)) {
                    val clickedGetStarted = if (!counters.hasEnteredRegFlow) {
                        evaluateJsAsync(
                            wv,
                            IsolatedAiPersonaEngine.buildClickButtonByTextJs("Get started")
                        ).trim() == "true" || evaluateJsAsync(
                            wv,
                            IsolatedAiPersonaEngine.buildClickButtonByTextJs("Bắt đầu")
                        ).trim() == "true"
                    } else false
                    host.hostAiStatusText = if (clickedGetStarted) {
                        counters.hasEnteredRegFlow = true
                        "[$visionOwnerTag] Đã chặn '${plan.targetText}' — bấm 'Get started'"
                    } else {
                        "[$visionOwnerTag] Đã bỏ qua '${plan.targetText}'..."
                    }
                    counters.visionNavFallbackCount++
                    delay(1600L)
                    return true
                }
                if (backOrCancelControlRegex.matches(plan.targetText.trim()) ||
                    (counters.hasEnteredRegFlow && splashGetStartedRegex.containsMatchIn(plan.targetText))
                ) {
                    host.hostAiStatusText = "[$visionOwnerTag] Đã chặn quay lại '${plan.targetText}'..."
                    counters.visionNavFallbackCount++
                    delay(900L)
                    return true
                }
                var clicked = false
                if (plan.targetText.isNotBlank()) {
                    if (plan.targetText.contains("agree", ignoreCase = true) ||
                        plan.targetText.contains("sign up", ignoreCase = true) ||
                        plan.targetText.contains("đồng ý", ignoreCase = true) ||
                        plan.targetText.contains("đăng ký", ignoreCase = true)
                    ) {
                        counters.hasSubmittedSignupOrConsent = true
                    }
                    clicked = evaluateJsAsync(
                        wv,
                        IsolatedAiPersonaEngine.buildClickButtonByTextJs(plan.targetText)
                    ).trim() == "true"
                }
                if (!clicked && plan.tapXNorm in 0f..1f && plan.tapYNorm in 0f..1f) {
                    host.hostActiveSwarmAgent = SwarmAgentRole.GESTURE
                    IsolatedTouchGestureExecutor.performHumanTap(wv, plan.tapXNorm, plan.tapYNorm)
                }
                host.hostAiStatusText = "[$visionOwnerTag] Bấm '${plan.targetText}'"
                counters.visionNavFallbackCount++
                delay(2000L)
                return true
            }
            "TYPE_TEXT" -> {
                val typeOwner = personaAgent ?: activeVisionOwner
                host.hostActiveExecutingAgent = typeOwner
                host.hostActiveExecutingRoleLabel = AutoFillCapability.PERSONA.label
                if (plan.tapXNorm in 0f..1f && plan.tapYNorm in 0f..1f) {
                    host.hostActiveSwarmAgent = SwarmAgentRole.GESTURE
                    IsolatedTouchGestureExecutor.performHumanTap(wv, plan.tapXNorm, plan.tapYNorm)
                    delay(250L)
                }
                if (plan.inputText.isNotBlank()) {
                    val qTxt = JSONObject.quote(plan.inputText)
                    evaluateJsAsync(
                        wv,
                        "(function(){var a=document.activeElement;if(a&&'value'in a){a.value=$qTxt;a.dispatchEvent(new Event('input',{bubbles:true}));a.dispatchEvent(new Event('change',{bubbles:true}));return true;}return false;})();"
                    )
                }
                host.hostAiStatusText = "[${typeOwner.agentName.ifBlank { "Form Agent" }}] Đã nhập liệu theo Vision"
                counters.visionNavFallbackCount++
                delay(1800L)
                return true
            }
            "SCROLL_SWIPE" -> {
                host.hostActiveSwarmAgent = SwarmAgentRole.GESTURE
                IsolatedTouchGestureExecutor.performSwipeScroll(
                    webView = wv,
                    scrollUp = plan.scrollDirection == "UP"
                )
                host.hostAiStatusText = "[$visionOwnerTag] Vuốt màn hình (${plan.scrollDirection})..."
                delay(1500L)
                return true
            }
            "SOLVE_CAPTCHA" -> {
                executeCaptchaAgentPass(
                    host = host,
                    counters = counters,
                    wv = wv,
                    rawStage = rawStage,
                    currentPageUrl = currentPageUrl,
                    primaryAgentConfig = primaryAgentConfig,
                    personaAgent = personaAgent,
                    captchaAgent = captchaAgent,
                    checkpoint282Agent = checkpoint282Agent,
                    tapDragAgent = tapDragAgent
                )
                delay(2400L)
                return true
            }
            "UPLOAD_SELFIE" -> {
                executeCheckpoint282SelfieUploadAndSubmit(
                    host = host,
                    counters = counters,
                    wv = wv,
                    active282Owner = checkpoint282Agent
                )
                return true
            }
        }
        return false
    }

    internal data class Checkpoint282ButtonClickResult(
        val clicked: Boolean = false,
        val foundDisabled: Boolean = false,
        val label: String = ""
    )

    internal fun parseCheckpoint282ButtonClickResult(raw: String): Checkpoint282ButtonClickResult {
        val decoded = decodeJsStringResult(raw)
        if (decoded.isBlank()) return Checkpoint282ButtonClickResult()
        return runCatching {
            val obj = JSONObject(decoded)
            Checkpoint282ButtonClickResult(
                clicked = obj.optBoolean("clicked", false),
                foundDisabled = obj.optBoolean("foundDisabled", false),
                label = obj.optString("label", "")
            )
        }.getOrElse {
            Checkpoint282ButtonClickResult(clicked = decoded.trim() == "true")
        }
    }

    internal suspend fun executeCheckpoint282SelfieUploadAndSubmit(
        host: AiAutomationHost,
        counters: AiLoopMutableCounters,
        wv: WebView,
        active282Owner: CustomAiAgentConfig?
    ): LoopStepControl {
        if (active282Owner == null) {
            host.hostAiStatusText = "Quyền xử lý Checkpoint 282 đang tắt ở mọi AI Agent."
            host.hostIsAiRunning = false
            return LoopStepControl.BREAK
        }
        host.hostActiveExecutingAgent = active282Owner
        host.hostActiveExecutingRoleLabel = AutoFillCapability.CHECKPOINT_282.label
        host.hostActiveSwarmAgent = SwarmAgentRole.VISION_UI
        val agentName = active282Owner.agentName.ifBlank { "Checkpoint 282" }
        counters.idleCount = 0
        counters.scrollOrIdleToRegCount = 0
        counters.geminiFormAssistCount = 0
        counters.visionAttemptCount = 0
        counters.visionNavFallbackCount = 0

        if (counters.hasCompleted282Submit) {
            host.hostIsAiRunning = false
            return LoopStepControl.BREAK
        }

        // 1. Ensure selfie image is downloaded & uploaded into the WebView file chooser
        val alreadyAttachedInDom = evaluateJsAsync(
            wv,
            IsolatedAiPersonaEngine.buildHas282FileAttachedJs()
        ).trim() == "true"
        val alreadyUploaded = alreadyAttachedInDom && host.hostHasCachedSelfieUri && host.hostSelfieDeliveredCount > 0

        if (!alreadyUploaded) {
            val beforeDelivered = host.hostSelfieDeliveredCount
            counters.lastSelfieAttemptAt = System.currentTimeMillis()
            counters.selfieUploadAttempts++
            host.hostAiStatusText = "[$agentName • Checkpoint 282] Đang tải ảnh selfie lên..."
            host.triggerSelfieUpload(wv)

            val uploadDeadline = System.currentTimeMillis() + 2400L
            while (currentCoroutineContext().isActive &&
                host.hostIsAiRunning &&
                System.currentTimeMillis() < uploadDeadline
            ) {
                val deliveredNow = host.hostSelfieDeliveredCount > beforeDelivered
                val domAttachedNow = evaluateJsAsync(
                    wv,
                    IsolatedAiPersonaEngine.buildHas282FileAttachedJs()
                ).trim() == "true"
                if (deliveredNow || domAttachedNow) break
                delay(180L)
            }

            val uploadReady = host.hostSelfieDeliveredCount > beforeDelivered ||
                host.hostHasCachedSelfieUri ||
                evaluateJsAsync(wv, IsolatedAiPersonaEngine.buildHas282FileAttachedJs()).trim() == "true"
            if (!uploadReady) {
                if (counters.selfieUploadAttempts >= 3) {
                    host.hostAiStatusText = "[$agentName • Checkpoint 282] Không thể tải ảnh selfie sau 3 lần thử — AI đã dừng."
                    host.hostIsAiRunning = false
                    return LoopStepControl.BREAK
                }
                delay(1800L)
                return LoopStepControl.PROCEED
            }
            delay(950L)
        }

        if (!currentCoroutineContext().isActive || !host.hostIsAiRunning) {
            return LoopStepControl.BREAK
        }

        // 2. Click "Upload image" 2 times after loading the selfie image
        for (clickIndex in 1..2) {
            if (!currentCoroutineContext().isActive || !host.hostIsAiRunning) {
                return LoopStepControl.BREAK
            }
            host.hostAiStatusText = "[$agentName • Checkpoint 282] Đang tự bấm Upload image lần $clickIndex/2..."
            var res = parseCheckpoint282ButtonClickResult(
                evaluateJsAsync(wv, IsolatedAiPersonaEngine.buildClickUploadImage282Js())
            )
            if (!res.clicked && clickIndex == 1) {
                delay(550L)
                res = parseCheckpoint282ButtonClickResult(
                    evaluateJsAsync(wv, IsolatedAiPersonaEngine.buildClickUploadImage282Js())
                )
            }
            if (res.clicked) {
                delay(if (clickIndex == 1) 850L else 950L)
            } else if (clickIndex == 2) {
                // Button already transitioned after the 1st click — continue cleanly to Submit
                delay(500L)
            }
        }

        if (!currentCoroutineContext().isActive || !host.hostIsAiRunning) {
            return LoopStepControl.BREAK
        }

        // 3. Click "Submit" (polling briefly in case React enables Submit right after Upload image x2)
        host.hostAiStatusText = "[$agentName • Checkpoint 282] Đang ấn Submit..."
        var submitResult = Checkpoint282ButtonClickResult()
        for (attempt in 1..6) {
            if (!currentCoroutineContext().isActive || !host.hostIsAiRunning) {
                return LoopStepControl.BREAK
            }
            submitResult = parseCheckpoint282ButtonClickResult(
                evaluateJsAsync(wv, IsolatedAiPersonaEngine.buildClickSubmit282Js())
            )
            if (submitResult.clicked) break
            delay(650L)
        }

        if (submitResult.clicked) {
            delay(1800L)
            runCatching { CookieManager.getInstance().flush() }
            counters.hasCompleted282Submit = true
            host.hostIsAiRunning = false
            val btnLabel = submitResult.label.ifBlank { "Submit" }
            host.hostAiStatusText = "[$agentName • Checkpoint 282] Hoàn thành tải ảnh, bấm Upload image 2 lần & ấn $btnLabel — AI đã dừng."
            return LoopStepControl.BREAK
        }

        // Fallback: if DOM already navigated to 282 review confirmation or retries exhausted, stop AI cleanly
        val postPlan = IsolatedAiPersonaEngine.parseHumanFormStepPlan(
            evaluateJsAsync(
                wv,
                IsolatedAiPersonaEngine.buildInspectNextHumanStepJs(host.hostActivePersona, active282Owner)
            )
        )
        if (postPlan?.action == "CHECKPOINT_282_COMPLETED" || counters.selfieUploadAttempts >= 2) {
            runCatching { CookieManager.getInstance().flush() }
            counters.hasCompleted282Submit = true
            host.hostIsAiRunning = false
            host.hostAiStatusText = "[$agentName • Checkpoint 282] Hoàn thành xác minh 282 — AI đã dừng."
            return LoopStepControl.BREAK
        }
        delay(1000L)
        return LoopStepControl.PROCEED
    }
}
