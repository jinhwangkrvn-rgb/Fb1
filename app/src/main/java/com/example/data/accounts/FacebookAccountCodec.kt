package com.example.data.accounts

import com.example.model.UserAgentPreset
import java.nio.ByteBuffer
import java.util.Locale
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

data class ParsedFacebookLine(
    val uid: String,
    val password: String,
    val email: String,
    val twoFactorSecret: String,
    val cookieString: String,
    val configSpec: String
)

data class ParseImportResult(
    val accounts: List<ParsedFacebookLine>,
    val skippedLines: Int
)

data class ParsedConfigHint(
    val spaceName: String? = null,
    val devicePreset: UserAgentPreset? = null,
    val countryCode: String? = null,
    val shieldEnabled: Boolean = true,
    val useDesktopMode: Boolean = false
)

object FacebookAccountCodec {

    private val facebookPackages = setOf(
        "com.facebook.katana",
        "com.facebook.lite"
    )

    fun isFacebookApp(
        packageName: String,
        blueprintKey: String = "",
        displayName: String = ""
    ): Boolean {
        val pkgLower = packageName.lowercase(Locale.ROOT)
        if (pkgLower in facebookPackages) return true
        val bpLower = blueprintKey.lowercase(Locale.ROOT)
        if (bpLower == "facebook" || bpLower == "facebook_lite") return true
        val nameLower = displayName.lowercase(Locale.ROOT)
        return nameLower.contains("facebook") || nameLower == "fb" || nameLower.startsWith("fb ")
    }

    /**
     * Parses multi-line import text in format:
     * Uid|password|email|2FA|cookie|cấu hình
     *
     * Tolerates missing trailing columns (minimum 1 non-empty token) and cleans whitespace.
     */
    fun parseImportBlock(rawText: String): ParseImportResult {
        val accounts = mutableListOf<ParsedFacebookLine>()
        var skipped = 0

        rawText.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .forEach { line ->
                if (!line.contains("|")) {
                    skipped++
                    return@forEach
                }
                val parts = line.split("|", limit = 6)
                val uid = parts.getOrNull(0)?.trim().orEmpty()
                val password = parts.getOrNull(1)?.trim().orEmpty()
                val email = parts.getOrNull(2)?.trim().orEmpty()
                val twoFa = parts.getOrNull(3)?.trim().orEmpty()
                val cookie = parts.getOrNull(4)?.trim().orEmpty()
                val configSpec = parts.getOrNull(5)?.trim().orEmpty()

                if (uid.isEmpty() && email.isEmpty() && cookie.isEmpty()) {
                    skipped++
                } else {
                    val resolvedUid = uid.ifBlank { extractCUserFromCookie(cookie) }
                    accounts += ParsedFacebookLine(
                        uid = resolvedUid,
                        password = password,
                        email = email,
                        twoFactorSecret = twoFa,
                        cookieString = cookie,
                        configSpec = configSpec
                    )
                }
            }

        return ParseImportResult(accounts = accounts, skippedLines = skipped)
    }

    fun formatExportLine(
        uid: String,
        password: String,
        email: String,
        twoFactorSecret: String,
        cookieString: String,
        configSpec: String
    ): String {
        val fields = listOf(uid, password, email, twoFactorSecret, cookieString, configSpec)
            .map { sanitizePipeField(it) }
        return fields.joinToString("|")
    }

    fun buildDefaultConfigSpec(
        spaceName: String?,
        processSlotIndex: Int,
        devicePreset: String,
        boundVpnIp: String?,
        boundVpnCountryShort: String?,
        shieldEnabledCount: Int,
        geoSummary: String? = null
    ): String {
        val parts = mutableListOf<String>()
        if (!spaceName.isNullOrBlank()) {
            parts += "space=${sanitizePipeField(spaceName)}"
        }
        parts += "device=$devicePreset"
        if (!boundVpnIp.isNullOrBlank()) {
            val country = boundVpnCountryShort?.takeIf { it.isNotBlank() } ?: "VPN"
            parts += "vpn=$country($boundVpnIp)"
        }
        if (!geoSummary.isNullOrBlank()) {
            parts += sanitizePipeField(geoSummary)
        }
        parts += "shield=$shieldEnabledCount/4"
        parts += "slot=:prism_clone_$processSlotIndex"
        return parts.joinToString("; ")
    }

    fun parseConfigSpec(configSpec: String): ParsedConfigHint {
        if (configSpec.isBlank()) return ParsedConfigHint()
        var spaceName: String? = null
        var devicePreset: UserAgentPreset? = null
        var countryCode: String? = null
        var shieldEnabled = true
        var desktopMode = false

        val tokens = configSpec.split(";", ",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        for (token in tokens) {
            val eqIdx = token.indexOf('=')
            if (eqIdx > 0) {
                val key = token.substring(0, eqIdx).trim().lowercase(Locale.ROOT)
                val value = token.substring(eqIdx + 1).trim()
                when (key) {
                    "space", "khonggian", "không gian" -> if (value.isNotBlank()) spaceName = value
                    "device", "ua", "model" -> {
                        val matched = matchDevicePreset(value)
                        if (matched != null) {
                            devicePreset = matched
                            if (matched.isDesktop) desktopMode = true
                        }
                    }
                    "vpn", "ip", "country" -> {
                        val codeMatch = Regex("^([A-Za-z]{2})(?:\\(|$)").find(value)
                        if (codeMatch != null) {
                            countryCode = codeMatch.groupValues[1].uppercase(Locale.ROOT)
                        }
                    }
                    "shield" -> {
                        shieldEnabled = !value.equals("0/4", true) &&
                            !value.equals("off", true) &&
                            !value.equals("false", true)
                    }
                    "desktop", "pc" -> {
                        desktopMode = value.equals("true", true) || value.equals("1", true) || value.equals("on", true)
                    }
                }
            } else {
                // Free-form token matching
                val matched = matchDevicePreset(token)
                if (matched != null) {
                    devicePreset = matched
                    if (matched.isDesktop) desktopMode = true
                }
                if (token.contains("desktop", ignoreCase = true) || token.contains("pc", ignoreCase = true)) {
                    desktopMode = true
                }
            }
        }

        if (desktopMode && devicePreset == null) {
            devicePreset = UserAgentPreset.DESKTOP_LINUX_ISOLATED
        }

        return ParsedConfigHint(
            spaceName = spaceName,
            devicePreset = devicePreset,
            countryCode = countryCode,
            shieldEnabled = shieldEnabled,
            useDesktopMode = desktopMode
        )
    }

    fun extractCUserFromCookie(cookieString: String): String {
        val match = Regex("(?:^|;|\\s)c_user=([0-9]+)").find(cookieString)
        return match?.groupValues?.getOrNull(1).orEmpty()
    }

    private fun matchDevicePreset(raw: String): UserAgentPreset? {
        if (raw.isBlank()) return null
        UserAgentPreset.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }?.let { return it }
        UserAgentPreset.entries.firstOrNull {
            it.label.contains(raw, ignoreCase = true) || it.modelCode.equals(raw, ignoreCase = true)
        }?.let { return it }
        return null
    }

    private fun sanitizePipeField(value: String): String {
        return value
            .replace("|", "/")
            .replace("\r", " ")
            .replace("\n", " ")
            .trim()
    }

    /**
     * Generates a standard 6-digit RFC 6238 TOTP code from a Base32 2FA secret key.
     * Returns null if the secret is blank or invalid Base32.
     */
    fun computeTotpCode(base32Secret: String, timeMillis: Long = System.currentTimeMillis()): String? {
        val keyBytes = decodeBase32(base32Secret) ?: return null
        if (keyBytes.isEmpty()) return null
        return try {
            val step = (timeMillis / 1000L) / 30L
            val data = ByteBuffer.allocate(8).putLong(step).array()
            val mac = Mac.getInstance("HmacSHA1")
            mac.init(SecretKeySpec(keyBytes, "HmacSHA1"))
            val hash = mac.doFinal(data)
            val offset = hash[hash.size - 1].toInt() and 0x0F
            val binary =
                ((hash[offset].toInt() and 0x7F) shl 24) or
                    ((hash[offset + 1].toInt() and 0xFF) shl 16) or
                    ((hash[offset + 2].toInt() and 0xFF) shl 8) or
                    (hash[offset + 3].toInt() and 0xFF)
            val otp = binary % 1_000_000
            String.format(Locale.US, "%06d", otp)
        } catch (_: Exception) {
            null
        }
    }

    fun totpRemainingSeconds(timeMillis: Long = System.currentTimeMillis()): Int {
        val elapsedInStep = ((timeMillis / 1000L) % 30L).toInt()
        return 30 - elapsedInStep
    }

    private fun decodeBase32(input: String): ByteArray? {
        val clean = input.uppercase(Locale.ROOT)
            .replace(" ", "")
            .replace("-", "")
            .trimEnd('=')
        if (clean.length < 8) return null
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
        var buffer = 0
        var bitsLeft = 0
        val out = ArrayList<Byte>(clean.length * 5 / 8)
        for (ch in clean) {
            val valIdx = alphabet.indexOf(ch)
            if (valIdx < 0) return null
            buffer = (buffer shl 5) or valIdx
            bitsLeft += 5
            if (bitsLeft >= 8) {
                out.add(((buffer shr (bitsLeft - 8)) and 0xFF).toByte())
                bitsLeft -= 8
            }
        }
        return out.toByteArray()
    }
}
