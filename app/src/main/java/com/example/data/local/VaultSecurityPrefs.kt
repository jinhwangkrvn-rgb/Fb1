package com.example.data.local

import android.content.Context
import java.security.MessageDigest

class VaultSecurityPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        "prismvault_security_prefs",
        Context.MODE_PRIVATE
    )

    fun getMasterPinHash(): String? = prefs.getString(KEY_MASTER_PIN_HASH, null)

    fun hasMasterPin(): Boolean = !getMasterPinHash().isNullOrBlank()

    fun setMasterPin(rawPin: String?) {
        val clean = rawPin?.trim().orEmpty()
        prefs.edit().apply {
            if (clean.length >= 4) {
                putString(KEY_MASTER_PIN_HASH, sha256(clean))
            } else {
                remove(KEY_MASTER_PIN_HASH)
            }
        }.apply()
    }

    fun verifyMasterPin(attempt: String): Boolean {
        val expected = getMasterPinHash() ?: return true
        return sha256(attempt.trim()) == expected
    }

    fun isStealthDisguiseEnabled(): Boolean = prefs.getBoolean(KEY_STEALTH_DISGUISE, false)

    fun setStealthDisguiseEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_STEALTH_DISGUISE, enabled).apply()
    }

    companion object {
        private const val KEY_MASTER_PIN_HASH = "master_pin_hash"
        private const val KEY_STEALTH_DISGUISE = "stealth_disguise_enabled"

        fun sha256(input: String): String {
            return try {
                MessageDigest.getInstance("SHA-256")
                    .digest(input.toByteArray())
                    .joinToString("") { "%02x".format(it) }
            } catch (_: Exception) {
                input.hashCode().toString()
            }
        }
    }
}
