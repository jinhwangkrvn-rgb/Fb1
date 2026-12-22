package com.example.isolation

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.data.accounts.FacebookAccountCodec
import com.example.data.local.FacebookAccountEntity
import com.example.data.local.PrismVaultDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Runs in the main application process and safely persists Facebook accounts & captured cookies
 * synced from isolated :prism_clone_N WebView processes ("Save & Exit" or AI auto-create).
 */
class IsolatedSessionSyncReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_SYNC_ISOLATED_ACCOUNT) return
        val appId = intent.getStringExtra(BaseIsolatedContainerActivity.EXTRA_APP_ID).orEmpty()
        val profileId = intent.getStringExtra(BaseIsolatedContainerActivity.EXTRA_PROFILE_ID).orEmpty()
        val spaceId = intent.getStringExtra(BaseIsolatedContainerActivity.EXTRA_SPACE_ID).orEmpty()
        if (appId.isBlank() || profileId.isBlank()) return

        val displayName = intent.getStringExtra(BaseIsolatedContainerActivity.EXTRA_LINKED_DISPLAY_NAME).orEmpty()
        val email = intent.getStringExtra(BaseIsolatedContainerActivity.EXTRA_LINKED_EMAIL).orEmpty()
        val password = intent.getStringExtra(BaseIsolatedContainerActivity.EXTRA_LINKED_PASSWORD).orEmpty()
        val twoFa = intent.getStringExtra(BaseIsolatedContainerActivity.EXTRA_LINKED_2FA).orEmpty()
        val cookieString = intent.getStringExtra(BaseIsolatedContainerActivity.EXTRA_LINKED_COOKIE).orEmpty()
        val rawUid = intent.getStringExtra(BaseIsolatedContainerActivity.EXTRA_LINKED_UID).orEmpty()
        val extractedUid = FacebookAccountCodec.extractCUserFromCookie(cookieString)
        val finalUid = extractedUid.ifBlank { rawUid }

        if (displayName.isBlank() && email.isBlank() && password.isBlank() && cookieString.isBlank() && finalUid.isBlank()) {
            return
        }

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val db = PrismVaultDatabase.getInstance(context.applicationContext)
                val dao = db.facebookAccountDao()
                val existing = dao.getAccountByProfileId(profileId)
                val now = System.currentTimeMillis()
                val resolvedSpaceId = spaceId.ifBlank {
                    existing?.spaceId ?: db.clonedAppDao().getAppById(appId)?.spaceId.orEmpty()
                }
                val resolvedStatus = when {
                    cookieString.contains("c_user=", ignoreCase = true) -> "LIVE"
                    existing != null -> existing.status
                    else -> "NEW"
                }

                val entity = FacebookAccountEntity(
                    accountId = existing?.accountId ?: "acc_$profileId",
                    spaceId = resolvedSpaceId,
                    appId = appId,
                    profileId = profileId,
                    uid = finalUid.ifBlank { existing?.uid.orEmpty() },
                    password = password.ifBlank { existing?.password.orEmpty() },
                    email = email.ifBlank { existing?.email.orEmpty() },
                    twoFactorSecret = twoFa.ifBlank { existing?.twoFactorSecret.orEmpty() },
                    cookieString = cookieString.ifBlank { existing?.cookieString.orEmpty() },
                    configSpec = existing?.configSpec.orEmpty(),
                    displayName = displayName.ifBlank { existing?.displayName ?: "Facebook User" },
                    status = resolvedStatus,
                    createdAt = existing?.createdAt ?: now,
                    updatedAt = now
                )
                dao.insertAccount(entity)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_SYNC_ISOLATED_ACCOUNT = "com.example.action.SYNC_ISOLATED_ACCOUNT"
    }
}
