package com.example.isolation

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.util.Log
import com.example.data.local.AiAgentEntity
import com.example.data.local.ClonedAppEntity
import com.example.data.local.ContainerProfileEntity
import com.example.data.local.FacebookAccountEntity
import com.example.model.IsolatedProcessReceipt
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.security.MessageDigest
import kotlin.coroutines.resume

private const val TAG = "IsolatedProcessBridge"

class IsolatedProcessBridge(private val context: Context) {

    suspend fun provisionInIsolatedProcess(
        packageName: String,
        appId: String,
        profileId: String,
        signingDigest: String
    ): IsolatedProcessReceipt {
        val slotIndex = (appId.hashCode() and Int.MAX_VALUE) % SLOT_COUNT

        val ipcReceipt = withTimeoutOrNull(4_500L) {
            bindAndProvisionOnce(
                packageName = packageName,
                appId = appId,
                profileId = profileId,
                signingDigest = signingDigest,
                slotIndex = slotIndex
            )
        }

        if (ipcReceipt != null) {
            return ipcReceipt
        }

        // Deterministic fallback if OS/test runner blocks secondary service bind
        val fallbackSeed = "$packageName|$appId|$profileId|$signingDigest|${Process.myPid()}"
        val token = try {
            MessageDigest.getInstance("SHA-256")
                .digest(fallbackSeed.toByteArray())
                .take(8)
                .joinToString("") { "%02x".format(it) }
        } catch (_: Exception) {
            Integer.toHexString(fallbackSeed.hashCode())
        }

        return IsolatedProcessReceipt(
            isolatedPid = Process.myPid(),
            isolatedUid = Process.myUid(),
            isOsIsolated = false,
            isolatedToken = token,
            slotIndex = slotIndex,
            processLabel = ":prism_clone_$slotIndex"
        )
    }

    private suspend fun bindAndProvisionOnce(
        packageName: String,
        appId: String,
        profileId: String,
        signingDigest: String,
        slotIndex: Int
    ): IsolatedProcessReceipt? = suspendCancellableCoroutine { cont ->
        val intent = Intent(context, IsolatedCloneProcessService::class.java)
        var unbound = false

        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                if (service == null) {
                    safeUnbind(this)
                    if (cont.isActive) cont.resume(null)
                    return
                }
                val serviceConn = this
                val remoteMessenger = Messenger(service)
                val replyMessenger = Messenger(object : Handler(Looper.getMainLooper()) {
                    override fun handleMessage(msg: Message) {
                        if (msg.what == IsolatedCloneProcessService.MSG_PROVISION_RESULT) {
                            val b = msg.data
                            val receipt = IsolatedProcessReceipt(
                                isolatedPid = b.getInt(IsolatedCloneProcessService.KEY_RESULT_PID, Process.myPid()),
                                isolatedUid = b.getInt(IsolatedCloneProcessService.KEY_RESULT_UID, Process.myUid()),
                                isOsIsolated = b.getBoolean(IsolatedCloneProcessService.KEY_RESULT_IS_ISOLATED, false),
                                isolatedToken = b.getString(IsolatedCloneProcessService.KEY_RESULT_TOKEN).orEmpty(),
                                slotIndex = b.getInt(IsolatedCloneProcessService.KEY_SLOT_INDEX, slotIndex),
                                processLabel = ":prism_clone_$slotIndex"
                            )
                            safeUnbind(serviceConn)
                            if (cont.isActive) cont.resume(receipt)
                        }
                    }
                })

                val payload = Bundle().apply {
                    putString(IsolatedCloneProcessService.KEY_PACKAGE_NAME, packageName)
                    putString(IsolatedCloneProcessService.KEY_APP_ID, appId)
                    putString(IsolatedCloneProcessService.KEY_PROFILE_ID, profileId)
                    putString(IsolatedCloneProcessService.KEY_SIGNING_DIGEST, signingDigest)
                    putInt(IsolatedCloneProcessService.KEY_SLOT_INDEX, slotIndex)
                }

                val requestMsg = Message.obtain(null, IsolatedCloneProcessService.MSG_PROVISION_CLONE).apply {
                    data = payload
                    replyTo = replyMessenger
                }

                try {
                    remoteMessenger.send(requestMsg)
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to send IPC message to isolated process", e)
                    safeUnbind(this)
                    if (cont.isActive) cont.resume(null)
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                if (cont.isActive) cont.resume(null)
            }

            private fun safeUnbind(conn: ServiceConnection) {
                if (!unbound) {
                    unbound = true
                    try {
                        context.unbindService(conn)
                    } catch (_: Exception) {
                    }
                }
            }
        }

        cont.invokeOnCancellation {
            if (!unbound) {
                unbound = true
                try {
                    context.unbindService(connection)
                } catch (_: Exception) {
                }
            }
        }

        val bound = try {
            context.bindService(intent, connection, Context.BIND_AUTO_CREATE)
        } catch (e: Exception) {
            Log.w(TAG, "bindService to IsolatedCloneProcessService failed", e)
            false
        }

        if (!bound && cont.isActive) {
            cont.resume(null)
        }
    }

    private fun toResolvedCustomConfig(agent: AiAgentEntity): CustomAiAgentConfig {
        val resolvedEndpoint = com.example.data.ai.GroqAgentConfig.resolveEffectiveEndpoint(
            agent.provider,
            agent.endpointUrl
        )
        val resolvedKey = com.example.data.ai.GroqAgentConfig.resolveAgentApiKey(
            agent.provider,
            resolvedEndpoint,
            agent.apiKey
        )
        return CustomAiAgentConfig(
            agentId = agent.agentId,
            agentName = agent.agentName,
            provider = agent.provider,
            endpointUrl = resolvedEndpoint,
            apiKey = resolvedKey,
            modelName = agent.modelName,
            systemPrompt = agent.systemPrompt,
            canAutoFillPersona = agent.canAutoFillPersona,
            canAutoFillOtp = agent.canAutoFillOtp,
            canSolveCaptcha = agent.canSolveCaptcha,
            canHandleCheckpoint282 = agent.canHandleCheckpoint282,
            canAutoTapAndDrag = agent.canAutoTapAndDrag,
            autoStepDelayMs = agent.autoStepDelayMs,
            autoSubmitForms = agent.autoSubmitForms,
            customBirthdayDdMmYyyy = agent.customBirthdayDdMmYyyy,
            maxVisionRetries = agent.maxVisionRetries,
            isActive = agent.isActive,
            isAutoFillAssigned = agent.isAutoFillAssigned
        )
    }

    fun buildIsolatedContainerIntent(
        app: ClonedAppEntity,
        profile: ContainerProfileEntity,
        vpnCountry: String?,
        vpnIp: String?,
        vpnCountryShort: String? = null,
        linkedAccount: FacebookAccountEntity? = null,
        activeAiAgent: AiAgentEntity? = null,
        activeAiAgentPool: List<AiAgentEntity> = emptyList(),
        autoStartAi: Boolean = false,
        callerContext: Context = context
    ): Pair<Int, Intent> {
        val slot = app.isolatedSlotIndex.coerceIn(0, SLOT_COUNT - 1)
        val targetCls = when (slot) {
            0 -> IsolatedContainerSlot0Activity::class.java
            1 -> IsolatedContainerSlot1Activity::class.java
            2 -> IsolatedContainerSlot2Activity::class.java
            else -> IsolatedContainerSlot3Activity::class.java
        }

        val safeUrl = ShieldInjectionEngine.sanitizeLaunchUrl(app.launchUrl)
        val poolConfigs = buildList {
            activeAiAgent?.let { add(toResolvedCustomConfig(it)) }
            activeAiAgentPool.forEach { agent ->
                if (agent.isActive) add(toResolvedCustomConfig(agent))
            }
        }.distinctBy { it.agentId.ifBlank { "${it.agentName}|${it.provider}|${it.modelName}" } }

        val intent = Intent(callerContext, targetCls).apply {
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(BaseIsolatedContainerActivity.EXTRA_APP_ID, app.appId)
            putExtra(BaseIsolatedContainerActivity.EXTRA_SPACE_ID, app.spaceId)
            putExtra(BaseIsolatedContainerActivity.EXTRA_APP_NAME, app.displayName)
            putExtra(BaseIsolatedContainerActivity.EXTRA_PACKAGE_NAME, app.packageName)
            putExtra(BaseIsolatedContainerActivity.EXTRA_LAUNCH_URL, safeUrl)
            putExtra(BaseIsolatedContainerActivity.EXTRA_PROFILE_ID, profile.profileId)
            putExtra(BaseIsolatedContainerActivity.EXTRA_PROFILE_NAME, profile.profileName)
            putExtra(BaseIsolatedContainerActivity.EXTRA_UA_PRESET, profile.userAgentPreset)
            putExtra(BaseIsolatedContainerActivity.EXTRA_BLOCK_3P_COOKIES, profile.blockThirdPartyCookies)
            putExtra(BaseIsolatedContainerActivity.EXTRA_BLOCK_WEBRTC, profile.blockWebRtcLeak)
            putExtra(BaseIsolatedContainerActivity.EXTRA_DNS_SHIELD, profile.dnsShieldEnabled)
            putExtra(BaseIsolatedContainerActivity.EXTRA_FINGERPRINT_SHIELD, profile.fingerprintShieldEnabled)
            putExtra(BaseIsolatedContainerActivity.EXTRA_GEO_SYNC_ENABLED, profile.geoLocaleSyncEnabled)
            putExtra(BaseIsolatedContainerActivity.EXTRA_GEO_COUNTRY_CODE, profile.geoCountryCode)
            putExtra(BaseIsolatedContainerActivity.EXTRA_AUTO_WIPE, profile.autoWipeOnExit)
            putExtra(BaseIsolatedContainerActivity.EXTRA_SLOT_INDEX, slot)
            putExtra(BaseIsolatedContainerActivity.EXTRA_ISOLATED_TOKEN, app.isolatedToken)
            putExtra(BaseIsolatedContainerActivity.EXTRA_VPN_COUNTRY, vpnCountry)
            putExtra(BaseIsolatedContainerActivity.EXTRA_VPN_COUNTRY_SHORT, vpnCountryShort)
            putExtra(BaseIsolatedContainerActivity.EXTRA_VPN_IP, vpnIp)
            putExtra(BaseIsolatedContainerActivity.EXTRA_AUTO_START_AI, autoStartAi)
            linkedAccount?.let { acc ->
                putExtra(BaseIsolatedContainerActivity.EXTRA_LINKED_DISPLAY_NAME, acc.displayName)
                putExtra(BaseIsolatedContainerActivity.EXTRA_LINKED_EMAIL, acc.email)
                putExtra(BaseIsolatedContainerActivity.EXTRA_LINKED_PASSWORD, acc.password)
                putExtra(BaseIsolatedContainerActivity.EXTRA_LINKED_UID, acc.uid)
                putExtra(BaseIsolatedContainerActivity.EXTRA_LINKED_2FA, acc.twoFactorSecret)
                putExtra(BaseIsolatedContainerActivity.EXTRA_LINKED_COOKIE, acc.cookieString)
            }
            activeAiAgent?.let { agent ->
                val cfg = toResolvedCustomConfig(agent)
                putExtra(BaseIsolatedContainerActivity.EXTRA_AI_AGENT_ID, cfg.agentId)
                putExtra(BaseIsolatedContainerActivity.EXTRA_AI_AGENT_NAME, cfg.agentName)
                putExtra(BaseIsolatedContainerActivity.EXTRA_AI_AGENT_PROVIDER, cfg.provider)
                putExtra(BaseIsolatedContainerActivity.EXTRA_AI_AGENT_ENDPOINT, cfg.endpointUrl)
                putExtra(BaseIsolatedContainerActivity.EXTRA_AI_AGENT_API_KEY, cfg.apiKey)
                putExtra(BaseIsolatedContainerActivity.EXTRA_AI_AGENT_MODEL, cfg.modelName)
                putExtra(BaseIsolatedContainerActivity.EXTRA_AI_AGENT_PROMPT, cfg.systemPrompt)
                putExtra(BaseIsolatedContainerActivity.EXTRA_AI_PERM_PERSONA, cfg.canAutoFillPersona)
                putExtra(BaseIsolatedContainerActivity.EXTRA_AI_PERM_OTP, cfg.canAutoFillOtp)
                putExtra(BaseIsolatedContainerActivity.EXTRA_AI_PERM_CAPTCHA, cfg.canSolveCaptcha)
                putExtra(BaseIsolatedContainerActivity.EXTRA_AI_PERM_282, cfg.canHandleCheckpoint282)
                putExtra(BaseIsolatedContainerActivity.EXTRA_AI_PERM_TAP_DRAG, cfg.canAutoTapAndDrag)
                putExtra(BaseIsolatedContainerActivity.EXTRA_AI_AUTO_SUBMIT, cfg.autoSubmitForms)
                putExtra(BaseIsolatedContainerActivity.EXTRA_AI_STEP_DELAY_MS, cfg.autoStepDelayMs)
                putExtra(BaseIsolatedContainerActivity.EXTRA_AI_CUSTOM_BIRTHDAY, cfg.customBirthdayDdMmYyyy)
                putExtra(BaseIsolatedContainerActivity.EXTRA_AI_MAX_VISION_RETRIES, cfg.maxVisionRetries)
            }
            if (poolConfigs.isNotEmpty()) {
                putExtra(
                    BaseIsolatedContainerActivity.EXTRA_AI_AGENT_POOL_JSON,
                    CustomAiAgentConfig.toPoolJson(poolConfigs)
                )
            }
            val debugToken = findActivity(callerContext)?.intent?.getStringExtra("FIREBASE_APPCHECK_DEBUG_TOKEN")
            if (!debugToken.isNullOrBlank()) {
                putExtra("FIREBASE_APPCHECK_DEBUG_TOKEN", debugToken)
            }
        }
        return slot to intent
    }

    private fun findActivity(ctx: Context): android.app.Activity? {
        var current: Context? = ctx
        while (current is android.content.ContextWrapper) {
            if (current is android.app.Activity) return current
            current = current.baseContext
        }
        return null
    }

    fun launchIsolatedContainerActivity(
        app: ClonedAppEntity,
        profile: ContainerProfileEntity,
        vpnCountry: String?,
        vpnIp: String?,
        vpnCountryShort: String? = null,
        linkedAccount: FacebookAccountEntity? = null,
        activeAiAgent: AiAgentEntity? = null,
        activeAiAgentPool: List<AiAgentEntity> = emptyList(),
        autoStartAi: Boolean = false,
        callerContext: Context = context
    ): Int {
        val (slot, intent) = buildIsolatedContainerIntent(
            app = app,
            profile = profile,
            vpnCountry = vpnCountry,
            vpnIp = vpnIp,
            vpnCountryShort = vpnCountryShort,
            linkedAccount = linkedAccount,
            activeAiAgent = activeAiAgent,
            activeAiAgentPool = activeAiAgentPool,
            autoStartAi = autoStartAi,
            callerContext = callerContext
        )
        callerContext.startActivity(intent)
        return slot
    }

    companion object {
        const val SLOT_COUNT = 4
    }
}
