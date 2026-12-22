package com.example

import com.example.isolation.IsolatedAiAutomationExecutor
import com.example.isolation.IsolatedAiPersonaEngine
import com.example.isolation.IsolatedTouchGestureExecutor
import com.example.isolation.ShieldInjectionEngine
import org.junit.Assert.*
import org.junit.Test

/**
 * Example local unit test, which will execute on the development machine (host).
 *
 * See [testing documentation](http://d.android.com/tools/testing).
 */
class ExampleUnitTest {
  @Test
  fun addition_isCorrect() {
    assertEquals(4, 2 + 2)
  }

  @Test
  fun `navigation locale guard preserves reg redirects without explicit locale and rewrites vi_VN`() {
    assertNull(ShieldInjectionEngine.shouldOverrideNavigationWithEnglishLocale("https://m.facebook.com/reg/"))
    assertNull(ShieldInjectionEngine.shouldOverrideNavigationWithEnglishLocale("https://m.facebook.com/nt/screen/?params=123"))
    assertNull(ShieldInjectionEngine.shouldOverrideNavigationWithEnglishLocale("https://m.facebook.com/r.php?next=1"))
    assertNull(ShieldInjectionEngine.shouldOverrideNavigationWithEnglishLocale("https://m.facebook.com/reg/?locale=en_US"))

    val rewritten = ShieldInjectionEngine.shouldOverrideNavigationWithEnglishLocale(
      "https://m.facebook.com/reg/?locale=vi_VN&next=step2"
    )
    assertNotNull(rewritten)
    assertTrue(rewritten!!.contains("locale=en_US"))
    assertFalse(rewritten.contains("locale=vi_VN"))
  }

  @Test
  fun `executor guards prevent mid-form bounce back to get started and decode js strings`() {
    assertTrue(
      IsolatedAiAutomationExecutor.isEnteredRegFlowSignal(
        rawAction = "HUMAN_TYPE_FIELD",
        planTag = "Họ",
        currentUrl = "https://m.facebook.com/reg/"
      )
    )
    assertTrue(
      IsolatedAiAutomationExecutor.isEnteredRegFlowSignal(
        rawAction = "HUMAN_TAP_AND_ADVANCE",
        planTag = "CLICKED_GET_STARTED",
        currentUrl = "https://m.facebook.com/reg/"
      )
    )
    assertTrue(
      IsolatedAiAutomationExecutor.isEnteredRegFlowSignal(
        rawAction = "IDLE_SCAN",
        planTag = "",
        currentUrl = "https://m.facebook.com/nt/screen/?step=2"
      )
    )
    assertFalse(
      IsolatedAiAutomationExecutor.isEnteredRegFlowSignal(
        rawAction = "IDLE_SCAN",
        planTag = "",
        currentUrl = "https://m.facebook.com/reg/"
      )
    )

    assertFalse(
      IsolatedAiAutomationExecutor.shouldReloadRegOnFindAccountRecovery(
        currentUrl = "https://m.facebook.com/reg/",
        hasEnteredRegFlow = true
      )
    )
    assertTrue(
      IsolatedAiAutomationExecutor.shouldReloadRegOnFindAccountRecovery(
        currentUrl = "https://m.facebook.com/login/identify/?ctx=recover",
        hasEnteredRegFlow = true
      )
    )
    assertTrue(
      IsolatedAiAutomationExecutor.shouldReloadRegOnFindAccountRecovery(
        currentUrl = "https://m.facebook.com/",
        hasEnteredRegFlow = false
      )
    )

    assertTrue(
      IsolatedAiAutomationExecutor.isPostSignupOrProtectedUrl(
        curUrl = "https://m.facebook.com/",
        hasSubmittedSignupOrConsent = false,
        hasEnteredRegFlow = true
      )
    )
    assertTrue(
      IsolatedAiAutomationExecutor.isPostSignupOrProtectedUrl(
        curUrl = "https://m.facebook.com/nt/screen/?a=1",
        hasSubmittedSignupOrConsent = false,
        hasEnteredRegFlow = false
      )
    )

    assertEquals("hello\"world", IsolatedAiAutomationExecutor.decodeJsStringResult("\"hello\\\"world\""))
    assertEquals("", IsolatedAiAutomationExecutor.decodeJsStringResult("null"))
  }

  @Test
  fun `dom interactive map excludes back cancel and recovery controls`() {
    val domMapJs = IsolatedTouchGestureExecutor.buildDomInteractiveMapJs()
    assertTrue(domMapJs.contains("textarea"))
    assertTrue(domMapJs.contains("combobox"))
    assertTrue(domMapJs.contains("quay lại|trở lại|hủy"))
    assertTrue(domMapJs.contains("find my account|find your account"))
  }

  @Test
  fun `anti282 cookie policy persona diversity and completion signals behave correctly`() {
    assertTrue(ShieldInjectionEngine.resolveAcceptThirdPartyCookies(isFacebookApp = true, blockThirdPartyCookies = true))
    assertFalse(ShieldInjectionEngine.resolveAcceptThirdPartyCookies(isFacebookApp = false, blockThirdPartyCookies = true))
    assertTrue(ShieldInjectionEngine.resolveAcceptThirdPartyCookies(isFacebookApp = false, blockThirdPartyCookies = false))

    assertTrue(
      IsolatedAiAutomationExecutor.isEnteredRegFlowSignal(
        rawAction = "ACCOUNT_CREATED_SUCCESS",
        planTag = "",
        currentUrl = "https://m.facebook.com/"
      )
    )

    val jpPersona = IsolatedAiPersonaEngine.generateLocalFallbackPersona(countryHint = "JP")
    assertFalse(jpPersona.password.startsWith("Eaux"))
    assertFalse(jpPersona.password.contains("!Fb#"))
    assertTrue(jpPersona.password.length >= 10)
    assertTrue(jpPersona.gender == "Male" || jpPersona.gender == "Female")

    val usPersona = IsolatedAiPersonaEngine.generateLocalFallbackPersona(countryHint = "US")
    assertFalse(usPersona.password.startsWith("Eaux"))
    assertTrue(usPersona.password.length >= 10)

    val vnPersona = IsolatedAiPersonaEngine.generateLocalFallbackPersona(countryHint = "VN")
    assertFalse(vnPersona.password.startsWith("Eaux"))
    assertTrue(vnPersona.password.length >= 10)
  }

  @Test
  fun `gemini free config catalog presets and next-step click fallback behave correctly`() {
    assertTrue(
      com.example.data.ai.GroqAgentConfig.isGeminiFreeProviderOrEndpoint(
        provider = com.example.data.ai.GroqAgentConfig.GEMINI_FREE_PROVIDER_NAME,
        endpointUrl = com.example.data.ai.GroqAgentConfig.GEMINI_FREE_ENDPOINT
      )
    )
    assertFalse(
      com.example.data.ai.GroqAgentConfig.isGeminiFreeProviderOrEndpoint(
        provider = "Groq",
        endpointUrl = com.example.data.ai.GroqAgentConfig.GROQ_CHAT_COMPLETIONS_ENDPOINT
      )
    )

    val geminiFreePreset = com.example.data.ai.AiModelCatalogClient.findPreset(
      com.example.data.ai.GroqAgentConfig.GEMINI_FREE_PROVIDER_NAME
    )
    assertNotNull(geminiFreePreset)
    assertEquals(com.example.data.ai.GroqAgentConfig.GEMINI_DEFAULT_PRIMARY_MODEL, geminiFreePreset!!.defaultModelId)
    assertTrue(geminiFreePreset.freePresets.all { it.isFree })

    val allPresetModelIds = com.example.data.ai.AiModelCatalogClient.PROVIDER_PRESETS
      .flatMap { it.freePresets.map { m -> m.id } + it.defaultModelId }
    assertTrue(allPresetModelIds.none { id ->
      id.contains("gemini-1.5", ignoreCase = true) ||
        id.contains("gemini-2.0", ignoreCase = true) ||
        id.contains("gemini-2.5", ignoreCase = true)
    })

    val geminiAgent = com.example.data.local.AiAgentEntity(
      agentId = com.example.data.ai.GroqAgentConfig.GEMINI_FREE_AGENT_ID,
      agentName = "Gemini 4 Hydrogen (Free)",
      roleDescription = "Gemini Free Form Agent",
      provider = com.example.data.ai.GroqAgentConfig.GEMINI_FREE_PROVIDER_NAME,
      apiKey = "",
      endpointUrl = com.example.data.ai.GroqAgentConfig.GEMINI_FREE_ENDPOINT,
      modelName = com.example.data.ai.GroqAgentConfig.GEMINI_DEFAULT_PRIMARY_MODEL,
      systemPrompt = "Fill form accurately",
      isActive = true
    )
    assertTrue(com.example.data.ai.AutoFillPolicyHelper.hasValidCredentials(geminiAgent))
  }

  @Test
  fun `real device emulation hardens user agent client hints memory webgl prototypes and timezone`() {
    val runtimeUa = "Mozilla/5.0 (Linux; Android 15; Pixel 8 Build/AP3A; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/137.0.7151.68 Mobile Safari/537.36"
    val chromeVer = ShieldInjectionEngine.resolveRuntimeChromeVersion(
      runtimeDefaultUa = runtimeUa,
      fallbackPreset = com.example.model.UserAgentPreset.GALAXY_S26_ULTRA
    )
    assertEquals("137", chromeVer.major)
    assertEquals("137.0.7151.68", chromeVer.fullVersion)

    val effectiveUa = ShieldInjectionEngine.resolveEffectiveUserAgentString(
      preset = com.example.model.UserAgentPreset.GALAXY_S26_ULTRA,
      runtimeDefaultUa = runtimeUa
    )
    assertTrue(effectiveUa.contains("SM-S948B"))
    assertTrue(effectiveUa.contains("Chrome/137.0.0.0 Mobile Safari/537.36"))
    assertFalse(effectiveUa.contains("; wv"))

    // Chromium caps navigator.deviceMemory at 8
    assertEquals(8.0, ShieldInjectionEngine.resolveEffectiveDeviceMemoryGb(com.example.model.UserAgentPreset.GALAXY_S26_ULTRA), 0.01)
    assertEquals(8.0, ShieldInjectionEngine.resolveEffectiveDeviceMemoryGb(com.example.model.UserAgentPreset.PIXEL_10_PRO_XL), 0.01)

    // Authentic ANGLE WebGL vendor & renderer per GPU family
    val (qVendor, qRenderer) = ShieldInjectionEngine.resolveWebGlVendorAndRenderer(com.example.model.UserAgentPreset.GALAXY_S25_ULTRA)
    assertEquals("Google Inc. (Qualcomm)", qVendor)
    assertEquals("ANGLE (Qualcomm, Adreno (TM) 830, OpenGL ES 3.2)", qRenderer)

    val (mVendor, mRenderer) = ShieldInjectionEngine.resolveWebGlVendorAndRenderer(com.example.model.UserAgentPreset.PIXEL_9_PRO_XL)
    assertEquals("Google Inc. (ARM)", mVendor)
    assertTrue(mRenderer.contains("ANGLE (ARM, Mali-G715 MC7, OpenGL ES 3.2)"))

    val (pVendor, pRenderer) = ShieldInjectionEngine.resolveWebGlVendorAndRenderer(com.example.model.UserAgentPreset.PIXEL_10_PRO_XL)
    assertEquals("Google Inc. (Imagination Technologies)", pVendor)
    assertTrue(pRenderer.contains("PowerVR DXT-48-1536"))

    val script = ShieldInjectionEngine.buildShieldSpoofScript(
      preset = com.example.model.UserAgentPreset.GALAXY_S26_ULTRA,
      blockWebRtcLeak = true,
      dnsShieldEnabled = true,
      fingerprintShieldEnabled = true,
      containerSalt = "real_phone_salt_1",
      runtimeDefaultUa = runtimeUa
    )
    assertTrue(script.contains("Chrome/137.0.0.0"))
    assertTrue(script.contains("137.0.7151.68"))
    assertTrue(script.contains("__pvDefProtoGetter(__navProto, 'deviceMemory', function(){ return 8.0; }"))
    assertTrue(script.contains("Google Inc. (Qualcomm)"))
    assertTrue(script.contains("ANGLE (Qualcomm, Adreno (TM) 840, OpenGL ES 3.2)"))
    assertTrue(script.contains("__pvNativeMap"))
    assertTrue(script.contains("Function.prototype"))
    assertTrue(script.contains("Navigator.prototype"))
    assertTrue(script.contains("toBlob"))
    assertTrue(script.contains("pointer\\\\s*:\\\\s*coarse") || script.contains("pointer"))
  }

  @Test
  fun `nvidia nim api config catalog models and diagnostic ping work properly`() {
    val cfg = com.example.data.ai.GroqAgentConfig
    assertTrue(cfg.isNvidiaProviderOrEndpoint("NVIDIA NIM", ""))
    assertTrue(cfg.isNvidiaProviderOrEndpoint("", "https://integrate.api.nvidia.com/v1/chat/completions"))
    assertFalse(cfg.isNvidiaProviderOrEndpoint("Groq", cfg.GROQ_CHAT_COMPLETIONS_ENDPOINT))

    assertEquals("", cfg.sanitizeApiKey("NVIDIA_API_KEY_DEFAULT_VALUE"))
    assertEquals("", cfg.sanitizeApiKey("NVIDIA_API_KEY"))
    assertEquals("nvapi-test-1234", cfg.sanitizeApiKey("  nvapi-test-1234  "))

    assertEquals(
      cfg.NVIDIA_CHAT_COMPLETIONS_ENDPOINT,
      cfg.resolveEffectiveEndpoint("NVIDIA NIM", "")
    )
    assertEquals(
      cfg.NVIDIA_DEFAULT_VISION_MODEL,
      cfg.resolveVisionModel(cfg.NVIDIA_CHAT_COMPLETIONS_ENDPOINT, "")
    )
    assertEquals(
      cfg.NVIDIA_DEFAULT_TEXT_MODEL,
      cfg.resolveTextModel(cfg.NVIDIA_CHAT_COMPLETIONS_ENDPOINT, "")
    )

    val nvidiaPreset = com.example.data.ai.AiModelCatalogClient.findPreset(cfg.NVIDIA_PROVIDER_NAME)
    assertNotNull(nvidiaPreset)
    assertEquals(cfg.NVIDIA_CHAT_COMPLETIONS_ENDPOINT, nvidiaPreset!!.chatCompletionsEndpoint)
    assertEquals(cfg.NVIDIA_MODELS_ENDPOINT, nvidiaPreset.modelsEndpoint)
    assertTrue(nvidiaPreset.supportsAnonymousModelsList)
    assertTrue(nvidiaPreset.freePresets.any { it.supportsVision })
    assertTrue(nvidiaPreset.freePresets.any { it.id == "deepseek-ai/deepseek-r1" })

    val nvidiaCustomConfig = com.example.isolation.CustomAiAgentConfig(
      agentId = cfg.NVIDIA_AGENT_ID,
      agentName = "NVIDIA NIM Vision Agent",
      provider = cfg.NVIDIA_PROVIDER_NAME,
      endpointUrl = "",
      apiKey = "nvapi-sample-9999",
      modelName = cfg.NVIDIA_DEFAULT_VISION_MODEL
    )
    val resolvedAuth = nvidiaCustomConfig.resolveEndpointAndKey()
    assertNotNull(resolvedAuth)
    assertEquals(cfg.NVIDIA_CHAT_COMPLETIONS_ENDPOINT, resolvedAuth!!.first)
    assertEquals("nvapi-sample-9999", resolvedAuth.second)

    val cleanedReply = com.example.data.ai.GroqDiagnosticClient.stripThinkingTags(
      "<think>reasoning step</think>\n{\"screenType\":\"NONE\"}"
    )
    assertEquals("{\"screenType\":\"NONE\"}", cleanedReply)

    val missingRes = kotlinx.coroutines.runBlocking {
      com.example.data.ai.GroqDiagnosticClient.pingNvidiaApi(rawApiKey = "NVIDIA_API_KEY_DEFAULT_VALUE")
    }
    assertEquals(com.example.data.ai.GroqDiagnosticStatus.MISSING_KEY, missingRes.status)
    assertTrue(missingRes.statusMessage.contains("NVIDIA_API_KEY"))
    assertTrue(missingRes.statusMessage.contains("nvapi-"))
  }

  @Test
  fun `checkpoint 282 scripts cover attachment check upload image clicks submit and stop signal`() {
    val attachedJs = IsolatedAiPersonaEngine.buildHas282FileAttachedJs()
    assertTrue(attachedJs.contains("input[type=\"file\"]"))
    assertTrue(attachedJs.contains("hasPreviewImg"))

    val uploadImageJs = IsolatedAiPersonaEngine.buildClickUploadImage282Js()
    assertTrue(uploadImageJs.contains("upload"))
    assertTrue(uploadImageJs.contains("submit"))
    assertTrue(uploadImageJs.contains("smartClick"))

    val submitJs = IsolatedAiPersonaEngine.buildClickSubmit282Js()
    assertTrue(submitJs.contains("submit|gửi"))
    assertTrue(submitJs.contains("foundDisabled"))
    assertTrue(submitJs.contains("smartClick"))

    assertTrue(
      IsolatedAiAutomationExecutor.isEnteredRegFlowSignal(
        rawAction = "CHECKPOINT_282_COMPLETED",
        planTag = "",
        currentUrl = "https://m.facebook.com/checkpoint/"
      )
    )
  }

  @Test
  fun `temp mail provider uses vookmail cleanly without getnada`() {
    assertEquals(1, com.example.isolation.TempMailProvider.entries.size)
    assertEquals(
      com.example.isolation.TempMailProvider.VOOKMAIL,
      com.example.isolation.IsolatedTempMailClient.pickRandomProvider()
    )
    assertEquals(
      com.example.isolation.TempMailProvider.VOOKMAIL,
      com.example.isolation.IsolatedTempMailClient.pickRandomProvider(
        com.example.isolation.TempMailProvider.VOOKMAIL
      )
    )

    val mailbox = com.example.isolation.IsolatedTempMailClient.createRandomMailbox(
      preferredLocalPart = "Alex Carter",
      previousProvider = com.example.isolation.TempMailProvider.VOOKMAIL
    )
    assertEquals(com.example.isolation.TempMailProvider.VOOKMAIL, mailbox.provider)
    assertTrue(mailbox.address.endsWith("@vookmail.com"))
    assertEquals("https://www.vookmail.com/", mailbox.inboxUrl)

    assertEquals(
      "user_912@vookmail.com",
      com.example.isolation.IsolatedTempMailClient.extractMailboxEmailAddress(
        "vookmail@vookmail.com Welcome user_912@vookmail.com"
      )
    )
    assertFalse(
      com.example.isolation.IsolatedTempMailClient.shouldBlockAdOrHeavyThirdPartyResource(
        "https://www.vookmail.com/main.js"
      )
    )
    val extractJs = com.example.isolation.IsolatedTempMailClient.buildExtractTempMailJs()
    assertTrue(extractJs.contains("vookmail@vookmail.com"))
    assertFalse(extractJs.contains("getnada"))
    assertTrue(extractJs.contains("data-clipboard-text"))
    assertTrue(extractJs.contains("querySelectorAll('iframe')"))

    val inspectJs = com.example.isolation.IsolatedTempMailClient.buildInspectAndOpenInboxOtpJs()
    assertTrue(inspectJs.contains("openMailStrong"))
    assertTrue(inspectJs.contains("openMailExclude"))
    assertTrue(inspectJs.contains("clickedLabel"))
    assertTrue(inspectJs.contains("querySelectorAll('iframe')"))
    assertTrue(inspectJs.contains("button, a, [role=\"button\"]"))
  }

  @Test
  fun `humanized gestures drag script and locale force avoid synthetic bursts`() {
    assertEquals(0f, IsolatedTouchGestureExecutor.humanEaseProgress(0f), 0.001f)
    assertEquals(1f, IsolatedTouchGestureExecutor.humanEaseProgress(1f), 0.001f)
    val quarter = IsolatedTouchGestureExecutor.humanEaseProgress(0.25f)
    val mid = IsolatedTouchGestureExecutor.humanEaseProgress(0.5f)
    val threeQuarter = IsolatedTouchGestureExecutor.humanEaseProgress(0.75f)
    assertTrue(quarter in 0.1f..0.45f)
    assertTrue(mid in 0.5f..0.8f)
    assertTrue(threeQuarter in 0.8f..0.98f)
    assertTrue(quarter < mid && mid < threeQuarter)

    repeat(20) {
      val sample = IsolatedTouchGestureExecutor.humanTriangularRandom(10f, 20f)
      assertTrue(sample in 10f..20f)
    }

    val dragJs = IsolatedTouchGestureExecutor.buildJsDragDropFallbackScript(0.4f, 0.7f, 0.5f, 0.3f)
    assertTrue(dragJs.contains("rangeTarget"))
    assertTrue(dragJs.contains("htmlDragTarget"))

    val forceEnJs = IsolatedAiPersonaEngine.buildForceEnglishJs()
    assertFalse(forceEnJs.contains("Object.defineProperty(navigator"))
  }
}


