package com.example.isolation

import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

data class GeoLocaleProfile(
    val countryCode: String,
    val countryLabel: String,
    val cityName: String,
    val timezoneId: String,
    val utcOffsetMinutes: Int,
    val utcOffsetLabel: String,
    val primaryLanguage: String,
    val acceptLanguageHeader: String,
    val languagesList: List<String>,
    val latitude: Double,
    val longitude: Double,
    val isFromVpnIp: Boolean
)

enum class GeoConsistencyStatus {
    SYNCED_WITH_VPN,
    SYNCED_LOCAL_REGION,
    COUNTRY_MISMATCH,
    SYNC_DISABLED
}

data class GeoConsistencyReport(
    val status: GeoConsistencyStatus,
    val profile: GeoLocaleProfile,
    val vpnCountryCode: String?,
    val vpnIp: String?,
    val deviceSystemTimezone: String,
    val deviceSystemLocale: String,
    val timezoneMatchesTarget: Boolean,
    val headline: String,
    val detail: String
)

object GeoLocaleSyncEngine {

    private data class CountryGeoPreset(
        val code: String,
        val label: String,
        val cityName: String,
        val timezoneId: String,
        val primaryLanguage: String,
        val acceptLanguage: String,
        val languages: List<String>,
        val baseLat: Double,
        val baseLon: Double
    )

    private val presets: List<CountryGeoPreset> = listOf(
        CountryGeoPreset(
            code = "VN",
            label = "Việt Nam (VN)",
            cityName = "Hồ Chí Minh",
            timezoneId = "Asia/Ho_Chi_Minh",
            primaryLanguage = "vi-VN",
            acceptLanguage = "vi-VN,vi;q=0.9,en-US;q=0.8,en;q=0.7",
            languages = listOf("vi-VN", "vi", "en-US", "en"),
            baseLat = 10.7769,
            baseLon = 106.7009
        ),
        CountryGeoPreset(
            code = "JP",
            label = "Nhật Bản (JP)",
            cityName = "Tokyo",
            timezoneId = "Asia/Tokyo",
            primaryLanguage = "ja-JP",
            acceptLanguage = "ja-JP,ja;q=0.9,en-US;q=0.8,en;q=0.7",
            languages = listOf("ja-JP", "ja", "en-US", "en"),
            baseLat = 35.6762,
            baseLon = 139.6503
        ),
        CountryGeoPreset(
            code = "KR",
            label = "Hàn Quốc (KR)",
            cityName = "Seoul",
            timezoneId = "Asia/Seoul",
            primaryLanguage = "ko-KR",
            acceptLanguage = "ko-KR,ko;q=0.9,en-US;q=0.8,en;q=0.7",
            languages = listOf("ko-KR", "ko", "en-US", "en"),
            baseLat = 37.5665,
            baseLon = 126.9780
        ),
        CountryGeoPreset(
            code = "SG",
            label = "Singapore (SG)",
            cityName = "Singapore",
            timezoneId = "Asia/Singapore",
            primaryLanguage = "en-SG",
            acceptLanguage = "en-SG,en;q=0.9,zh-CN;q=0.7",
            languages = listOf("en-SG", "en", "zh-CN"),
            baseLat = 1.3521,
            baseLon = 103.8198
        ),
        CountryGeoPreset(
            code = "US",
            label = "Hoa Kỳ (US)",
            cityName = "New York",
            timezoneId = "America/New_York",
            primaryLanguage = "en-US",
            acceptLanguage = "en-US,en;q=0.9",
            languages = listOf("en-US", "en"),
            baseLat = 40.7128,
            baseLon = -74.0060
        ),
        CountryGeoPreset(
            code = "GB",
            label = "Anh (GB)",
            cityName = "London",
            timezoneId = "Europe/London",
            primaryLanguage = "en-GB",
            acceptLanguage = "en-GB,en;q=0.9",
            languages = listOf("en-GB", "en"),
            baseLat = 51.5074,
            baseLon = -0.1278
        ),
        CountryGeoPreset(
            code = "DE",
            label = "Đức (DE)",
            cityName = "Frankfurt",
            timezoneId = "Europe/Berlin",
            primaryLanguage = "de-DE",
            acceptLanguage = "de-DE,de;q=0.9,en-US;q=0.8,en;q=0.7",
            languages = listOf("de-DE", "de", "en-US", "en"),
            baseLat = 50.1109,
            baseLon = 8.6821
        ),
        CountryGeoPreset(
            code = "FR",
            label = "Pháp (FR)",
            cityName = "Paris",
            timezoneId = "Europe/Paris",
            primaryLanguage = "fr-FR",
            acceptLanguage = "fr-FR,fr;q=0.9,en-US;q=0.8,en;q=0.7",
            languages = listOf("fr-FR", "fr", "en-US", "en"),
            baseLat = 48.8566,
            baseLon = 2.3522
        ),
        CountryGeoPreset(
            code = "TH",
            label = "Thái Lan (TH)",
            cityName = "Bangkok",
            timezoneId = "Asia/Bangkok",
            primaryLanguage = "th-TH",
            acceptLanguage = "th-TH,th;q=0.9,en-US;q=0.8,en;q=0.7",
            languages = listOf("th-TH", "th", "en-US", "en"),
            baseLat = 13.7563,
            baseLon = 100.5018
        ),
        CountryGeoPreset(
            code = "ID",
            label = "Indonesia (ID)",
            cityName = "Jakarta",
            timezoneId = "Asia/Jakarta",
            primaryLanguage = "id-ID",
            acceptLanguage = "id-ID,id;q=0.9,en-US;q=0.8,en;q=0.7",
            languages = listOf("id-ID", "id", "en-US", "en"),
            baseLat = -6.2088,
            baseLon = 106.8456
        ),
        CountryGeoPreset(
            code = "TW",
            label = "Đài Loan (TW)",
            cityName = "Taipei",
            timezoneId = "Asia/Taipei",
            primaryLanguage = "zh-TW",
            acceptLanguage = "zh-TW,zh;q=0.9,en-US;q=0.8,en;q=0.7",
            languages = listOf("zh-TW", "zh", "en-US", "en"),
            baseLat = 25.0330,
            baseLon = 121.5654
        ),
        CountryGeoPreset(
            code = "HK",
            label = "Hồng Kông (HK)",
            cityName = "Hong Kong",
            timezoneId = "Asia/Hong_Kong",
            primaryLanguage = "zh-HK",
            acceptLanguage = "zh-HK,zh;q=0.9,en-US;q=0.8,en;q=0.7",
            languages = listOf("zh-HK", "zh", "en-US", "en"),
            baseLat = 22.3193,
            baseLon = 114.1694
        ),
        CountryGeoPreset(
            code = "AU",
            label = "Úc (AU)",
            cityName = "Sydney",
            timezoneId = "Australia/Sydney",
            primaryLanguage = "en-AU",
            acceptLanguage = "en-AU,en;q=0.9",
            languages = listOf("en-AU", "en"),
            baseLat = -33.8688,
            baseLon = 151.2093
        ),
        CountryGeoPreset(
            code = "CA",
            label = "Canada (CA)",
            cityName = "Toronto",
            timezoneId = "America/Toronto",
            primaryLanguage = "en-CA",
            acceptLanguage = "en-CA,en;q=0.9,fr-CA;q=0.7",
            languages = listOf("en-CA", "en", "fr-CA"),
            baseLat = 43.6532,
            baseLon = -79.3832
        ),
        CountryGeoPreset(
            code = "NL",
            label = "Hà Lan (NL)",
            cityName = "Amsterdam",
            timezoneId = "Europe/Amsterdam",
            primaryLanguage = "nl-NL",
            acceptLanguage = "nl-NL,nl;q=0.9,en-US;q=0.8,en;q=0.7",
            languages = listOf("nl-NL", "nl", "en-US", "en"),
            baseLat = 52.3676,
            baseLon = 4.9041
        ),
        CountryGeoPreset(
            code = "IN",
            label = "Ấn Độ (IN)",
            cityName = "Mumbai",
            timezoneId = "Asia/Kolkata",
            primaryLanguage = "en-IN",
            acceptLanguage = "en-IN,en;q=0.9,hi-IN;q=0.8",
            languages = listOf("en-IN", "en", "hi-IN"),
            baseLat = 19.0760,
            baseLon = 72.8777
        ),
        CountryGeoPreset(
            code = "BR",
            label = "Brazil (BR)",
            cityName = "São Paulo",
            timezoneId = "America/Sao_Paulo",
            primaryLanguage = "pt-BR",
            acceptLanguage = "pt-BR,pt;q=0.9,en-US;q=0.8,en;q=0.7",
            languages = listOf("pt-BR", "pt", "en-US", "en"),
            baseLat = -23.5505,
            baseLon = -46.6333
        ),
        CountryGeoPreset(
            code = "RU",
            label = "Nga (RU)",
            cityName = "Moscow",
            timezoneId = "Europe/Moscow",
            primaryLanguage = "ru-RU",
            acceptLanguage = "ru-RU,ru;q=0.9,en-US;q=0.8,en;q=0.7",
            languages = listOf("ru-RU", "ru", "en-US", "en"),
            baseLat = 55.7558,
            baseLon = 37.6173
        )
    )

    val quickCountryOptions: List<Pair<String, String>> = listOf(
        "AUTO" to "Auto theo IP VPN",
        "VN" to "Việt Nam (VN)",
        "JP" to "Nhật Bản (JP)",
        "KR" to "Hàn Quốc (KR)",
        "SG" to "Singapore (SG)",
        "US" to "Hoa Kỳ (US)",
        "GB" to "Anh (GB)",
        "DE" to "Đức (DE)",
        "TH" to "Thái Lan (TH)",
        "TW" to "Đài Loan (TW)",
        "AU" to "Úc (AU)"
    )

    private val byCode = presets.associateBy { it.code }

    fun normalizeCountryCode(rawCodeOrName: String?): String? {
        val raw = rawCodeOrName?.trim().orEmpty()
        if (raw.isBlank() || raw.equals("AUTO", ignoreCase = true)) return null
        val upper = raw.uppercase(Locale.ROOT)
        if (byCode.containsKey(upper)) return upper
        if (upper == "UK") return "GB"

        val lower = raw.lowercase(Locale.ROOT)
        return when {
            lower.contains("viet") || lower.contains("việt") -> "VN"
            lower.contains("japan") || lower.contains("nhật") -> "JP"
            lower.contains("korea") || lower.contains("hàn") -> "KR"
            lower.contains("singapore") -> "SG"
            lower.contains("united states") || lower.contains("usa") || lower.contains("america") || lower.contains("hoa kỳ") || lower.contains("mỹ") -> "US"
            lower.contains("united kingdom") || lower.contains("britain") || lower.contains("england") -> "GB"
            lower.contains("germany") || lower.contains("đức") -> "DE"
            lower.contains("france") || lower.contains("pháp") -> "FR"
            lower.contains("thailand") || lower.contains("thái") -> "TH"
            lower.contains("indonesia") -> "ID"
            lower.contains("taiwan") || lower.contains("đài loan") -> "TW"
            lower.contains("hong kong") || lower.contains("hồng kông") -> "HK"
            lower.contains("australia") || lower.contains("úc") -> "AU"
            lower.contains("canada") -> "CA"
            lower.contains("netherlands") || lower.contains("hà lan") -> "NL"
            lower.contains("india") || lower.contains("ấn độ") -> "IN"
            lower.contains("brazil") -> "BR"
            lower.contains("russia") || lower.contains("nga") -> "RU"
            upper.length == 2 -> upper
            else -> null
        }
    }

    fun resolveGeoProfile(
        configuredCountryCode: String?,
        vpnCountryShort: String?,
        vpnCountryLong: String? = null,
        customTimezoneId: String? = null,
        customLanguageTag: String? = null,
        customLatitude: Double? = null,
        customLongitude: Double? = null,
        containerSalt: String = "default",
        nowMillis: Long = System.currentTimeMillis()
    ): GeoLocaleProfile {
        val explicitCode = normalizeCountryCode(configuredCountryCode)
        val vpnCode = normalizeCountryCode(vpnCountryShort) ?: normalizeCountryCode(vpnCountryLong)
        val fromVpn = explicitCode == null && vpnCode != null
        val targetCode = explicitCode ?: vpnCode ?: "VN"

        val preset = byCode[targetCode] ?: CountryGeoPreset(
            code = targetCode,
            label = vpnCountryLong?.takeIf { it.isNotBlank() } ?: targetCode,
            cityName = vpnCountryLong?.takeIf { it.isNotBlank() } ?: targetCode,
            timezoneId = "UTC",
            primaryLanguage = "en-US",
            acceptLanguage = "en-US,en;q=0.9",
            languages = listOf("en-US", "en"),
            baseLat = 0.0,
            baseLon = 0.0
        )

        val resolvedTzId = customTimezoneId?.takeIf { it.isNotBlank() } ?: preset.timezoneId
        val tz = TimeZone.getTimeZone(resolvedTzId)
        val offsetMin = tz.getOffset(nowMillis) / 60_000
        val offsetLabel = formatUtcOffset(offsetMin)

        val resolvedLang = customLanguageTag?.takeIf { it.isNotBlank() } ?: preset.primaryLanguage
        val resolvedLangShort = resolvedLang.substringBefore('-')
        val acceptLang = if (customLanguageTag.isNullOrBlank()) {
            preset.acceptLanguage
        } else {
            if (resolvedLangShort != resolvedLang) {
                "$resolvedLang,$resolvedLangShort;q=0.9,en-US;q=0.8,en;q=0.7"
            } else {
                "$resolvedLang,en-US;q=0.8,en;q=0.7"
            }
        }
        val langList = if (customLanguageTag.isNullOrBlank()) {
            preset.languages
        } else {
            listOfNotNull(
                resolvedLang,
                resolvedLangShort.takeIf { it != resolvedLang },
                "en-US".takeIf { resolvedLang != "en-US" }
            )
        }

        // Deterministic micro-offset inside the same city (~1.2 km radius) per Space/Container
        val hash = containerSalt.hashCode()
        val latJitter = ((hash and 0xFF) - 128) * 0.0001
        val lonJitter = (((hash shr 8) and 0xFF) - 128) * 0.0001

        val finalLat = customLatitude ?: round4(preset.baseLat + latJitter)
        val finalLon = customLongitude ?: round4(preset.baseLon + lonJitter)

        return GeoLocaleProfile(
            countryCode = preset.code,
            countryLabel = preset.label,
            cityName = preset.cityName,
            timezoneId = resolvedTzId,
            utcOffsetMinutes = offsetMin,
            utcOffsetLabel = offsetLabel,
            primaryLanguage = resolvedLang,
            acceptLanguageHeader = acceptLang,
            languagesList = langList,
            latitude = finalLat,
            longitude = finalLon,
            isFromVpnIp = fromVpn
        )
    }

    fun evaluateConsistency(
        geoLocaleSyncEnabled: Boolean,
        configuredCountryCode: String?,
        vpnIp: String?,
        vpnCountryShort: String?,
        vpnCountryLong: String?,
        customTimezoneId: String? = null,
        customLanguageTag: String? = null,
        customLatitude: Double? = null,
        customLongitude: Double? = null,
        containerSalt: String = "default",
        nowMillis: Long = System.currentTimeMillis()
    ): GeoConsistencyReport {
        val profile = resolveGeoProfile(
            configuredCountryCode = configuredCountryCode,
            vpnCountryShort = vpnCountryShort,
            vpnCountryLong = vpnCountryLong,
            customTimezoneId = customTimezoneId,
            customLanguageTag = customLanguageTag,
            customLatitude = customLatitude,
            customLongitude = customLongitude,
            containerSalt = containerSalt,
            nowMillis = nowMillis
        )
        val resolvedVpnCode = normalizeCountryCode(vpnCountryShort) ?: normalizeCountryCode(vpnCountryLong)
        val systemTz = TimeZone.getDefault().id
        val systemLocale = Locale.getDefault().toLanguageTag()

        if (!geoLocaleSyncEnabled) {
            return GeoConsistencyReport(
                status = GeoConsistencyStatus.SYNC_DISABLED,
                profile = profile,
                vpnCountryCode = resolvedVpnCode,
                vpnIp = vpnIp,
                deviceSystemTimezone = systemTz,
                deviceSystemLocale = systemLocale,
                timezoneMatchesTarget = false,
                headline = "Đang tắt đồng bộ Múi giờ & Ngôn ngữ",
                detail = "Trình duyệt có thể lộ $systemTz / $systemLocale khác với IP VPN."
            )
        }

        if (resolvedVpnCode != null && !resolvedVpnCode.equals(profile.countryCode, ignoreCase = true)) {
            return GeoConsistencyReport(
                status = GeoConsistencyStatus.COUNTRY_MISMATCH,
                profile = profile,
                vpnCountryCode = resolvedVpnCode,
                vpnIp = vpnIp,
                deviceSystemTimezone = systemTz,
                deviceSystemLocale = systemLocale,
                timezoneMatchesTarget = false,
                headline = "Lệch vùng: VPN $resolvedVpnCode ≠ Hồ sơ ${profile.countryCode}",
                detail = "IP đang ở $resolvedVpnCode nhưng múi giờ/ngôn ngữ đang đặt ${profile.timezoneId} (${profile.primaryLanguage}). Nhấn đồng bộ để khớp."
            )
        }

        if (resolvedVpnCode != null && !vpnIp.isNullOrBlank()) {
            return GeoConsistencyReport(
                status = GeoConsistencyStatus.SYNCED_WITH_VPN,
                profile = profile,
                vpnCountryCode = resolvedVpnCode,
                vpnIp = vpnIp,
                deviceSystemTimezone = systemTz,
                deviceSystemLocale = systemLocale,
                timezoneMatchesTarget = true,
                headline = "Khớp IP VPN ($resolvedVpnCode) • 3/3 Tín hiệu",
                detail = "${profile.timezoneId} (${profile.utcOffsetLabel}) • ${profile.primaryLanguage} • ${profile.cityName} (${profile.latitude}, ${profile.longitude})"
            )
        }

        return GeoConsistencyReport(
            status = GeoConsistencyStatus.SYNCED_LOCAL_REGION,
            profile = profile,
            vpnCountryCode = resolvedVpnCode,
            vpnIp = vpnIp,
            deviceSystemTimezone = systemTz,
            deviceSystemLocale = systemLocale,
            timezoneMatchesTarget = systemTz == profile.timezoneId,
            headline = "Đồng bộ nội bộ (${profile.countryCode}) • Chưa gắn IP VPN",
            detail = "${profile.timezoneId} (${profile.utcOffsetLabel}) • ${profile.primaryLanguage} • ${profile.latitude}, ${profile.longitude}"
        )
    }

    private fun formatUtcOffset(totalMinutes: Int): String {
        val sign = if (totalMinutes >= 0) "+" else "-"
        val absMin = abs(totalMinutes)
        val hours = absMin / 60
        val mins = absMin % 60
        return String.format(Locale.US, "UTC%s%02d:%02d", sign, hours, mins)
    }

    private fun round4(value: Double): Double {
        return kotlin.math.round(value * 10_000.0) / 10_000.0
    }
}
