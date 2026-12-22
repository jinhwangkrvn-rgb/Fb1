package com.example.data.remote

import android.util.Base64
import android.util.Log
import com.example.data.local.VpnServerEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

private const val TAG = "VpnGateApiClient"
private const val VPNGATE_API_URL = "https://www.vpngate.net/api/iphone/"

data class ParsedOpenVpnConfig(
    val remoteHost: String = "",
    val remotePort: Int = 1194,
    val proto: String = "TCP",
    val cipher: String = "AES-128-CBC",
    val authDigest: String = "SHA1",
    val devType: String = "tun",
    val tunMtu: Int = 1500,
    val resolvRetry: String = "infinite",
    val dhcpDnsServers: List<String> = emptyList(),
    val caCertPem: String = "",
    val clientCertPem: String = "",
    val clientKeyPem: String = "",
    val routeDirectives: List<String> = emptyList(),
    val rawConfig: String = ""
) {
    val hasValidTransport: Boolean
        get() = remoteHost.isNotBlank() && remotePort in 1..65535

    val hasEmbeddedCredentials: Boolean
        get() = caCertPem.isNotBlank()
}

class VpnGateApiClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun fetchLiveServers(): Result<List<VpnServerEntity>> = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url(VPNGATE_API_URL)
                .header("User-Agent", "PrismVault-Android-S24U/1.0")
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        IllegalStateException("VPNGate API trả về mã lỗi HTTP ${response.code}")
                    )
                }

                val body = response.body?.string().orEmpty()
                if (body.isBlank()) {
                    return@withContext Result.failure(
                        IllegalStateException("Dữ liệu phản hồi từ vpngate.net bị rỗng.")
                    )
                }

                val parsed = parseVpnGateCsv(body)
                if (parsed.isEmpty()) {
                    return@withContext Result.failure(
                        IllegalStateException("Không phân tích được danh sách máy chủ từ vpngate.net.")
                    )
                }

                Result.success(parsed)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to fetch VPNGate servers", e)
            Result.failure(e)
        }
    }

    internal fun parseVpnGateCsv(rawCsv: String): List<VpnServerEntity> {
        val now = System.currentTimeMillis()
        val servers = mutableListOf<VpnServerEntity>()

        val lines = rawCsv.lineSequence()
        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() ||
                trimmed.startsWith("*") ||
                trimmed.startsWith("#")
            ) {
                continue
            }

            val cols = splitCsvLine(trimmed)
            if (cols.size < 15) continue

            val hostName = cols[0].trim()
            val ip = cols[1].trim()
            if (ip.isBlank()) continue

            val score = cols[2].trim().toLongOrNull() ?: 0L
            val ping = cols[3].trim().toIntOrNull() ?: 999
            val speedBps = cols[4].trim().toDoubleOrNull() ?: 0.0
            val speedMbps = speedBps / 1_000_000.0
            val countryLong = cols[5].trim().ifBlank { "Unknown" }
            val countryShort = cols[6].trim().ifBlank { "--" }
            val numSessions = cols[7].trim().toIntOrNull() ?: 0
            val uptimeSeconds = cols[8].trim().toLongOrNull() ?: 0L
            val totalUsers = cols[9].trim().toLongOrNull() ?: 0L
            val logType = cols[11].trim().ifBlank { "2wk" }
            val operatorName = cols[12].trim().ifBlank { "VPNGate Volunteer" }
            val message = cols[13].trim()
            val ovpnBase64 = cols[14].trim()

            val decodedOvpn = decodeOpenVpnConfig(ovpnBase64)
            val parsedOvpn = parseOpenVpnConfig(decodedOvpn)

            servers.add(
                VpnServerEntity(
                    ip = ip,
                    hostName = hostName,
                    score = score,
                    pingMs = ping,
                    speedMbps = speedMbps,
                    countryLong = countryLong,
                    countryShort = countryShort,
                    numSessions = numSessions,
                    uptimeSeconds = uptimeSeconds,
                    totalUsers = totalUsers,
                    logType = logType,
                    operatorName = operatorName,
                    message = message,
                    ovpnPort = parsedOvpn.remotePort,
                    ovpnProto = parsedOvpn.proto,
                    ovpnCipher = parsedOvpn.cipher,
                    ovpnConfigDecoded = decodedOvpn,
                    fetchedAt = now
                )
            )
        }
        return servers
    }

    fun parseOpenVpnConfig(rawOvpn: String): ParsedOpenVpnConfig {
        if (rawOvpn.isBlank()) return ParsedOpenVpnConfig()

        var remoteHost = ""
        var remotePort = 1194
        var proto = "TCP"
        var cipher = "AES-128-CBC"
        var authDigest = "SHA1"
        var devType = "tun"
        var tunMtu = 1500
        var resolvRetry = "infinite"
        val dnsServers = mutableListOf<String>()
        val routes = mutableListOf<String>()

        var activeBlockTag: String? = null
        val caBuilder = StringBuilder()
        val certBuilder = StringBuilder()
        val keyBuilder = StringBuilder()

        rawOvpn.lineSequence().forEach { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith(";")) {
                return@forEach
            }

            when (trimmed.lowercase()) {
                "<ca>" -> { activeBlockTag = "ca"; return@forEach }
                "</ca>" -> { activeBlockTag = null; return@forEach }
                "<cert>" -> { activeBlockTag = "cert"; return@forEach }
                "</cert>" -> { activeBlockTag = null; return@forEach }
                "<key>" -> { activeBlockTag = "key"; return@forEach }
                "</key>" -> { activeBlockTag = null; return@forEach }
            }

            when (activeBlockTag) {
                "ca" -> { caBuilder.appendLine(trimmed); return@forEach }
                "cert" -> { certBuilder.appendLine(trimmed); return@forEach }
                "key" -> { keyBuilder.appendLine(trimmed); return@forEach }
            }

            val tokens = trimmed.split(Regex("\\s+"))
            when (tokens.firstOrNull()?.lowercase()) {
                "remote" -> {
                    if (tokens.size >= 2) remoteHost = tokens[1]
                    if (tokens.size >= 3) remotePort = tokens[2].toIntOrNull() ?: remotePort
                    if (tokens.size >= 4) proto = tokens[3].uppercase()
                }
                "proto" -> {
                    proto = trimmed.removePrefix("proto").trim().uppercase().ifBlank { proto }
                }
                "cipher", "data-ciphers" -> {
                    val value = tokens.drop(1).joinToString(" ").trim()
                    if (value.isNotBlank()) {
                        cipher = value.substringBefore(":").uppercase()
                    }
                }
                "auth" -> {
                    tokens.getOrNull(1)?.takeIf { it.isNotBlank() }?.let {
                        authDigest = it.uppercase()
                    }
                }
                "dev" -> {
                    tokens.getOrNull(1)?.takeIf { it.isNotBlank() }?.let {
                        devType = it.lowercase()
                    }
                }
                "tun-mtu" -> {
                    tunMtu = tokens.getOrNull(1)?.toIntOrNull()?.coerceIn(576, 1500) ?: tunMtu
                }
                "resolv-retry" -> {
                    resolvRetry = tokens.getOrNull(1)?.lowercase() ?: resolvRetry
                }
                "route" -> {
                    routes.add(tokens.drop(1).joinToString(" "))
                }
                "dhcp-option" -> {
                    if (tokens.size >= 3 && tokens[1].equals("DNS", ignoreCase = true)) {
                        dnsServers.add(tokens[2])
                    }
                }
            }
        }

        return ParsedOpenVpnConfig(
            remoteHost = remoteHost,
            remotePort = remotePort,
            proto = proto,
            cipher = cipher,
            authDigest = authDigest,
            devType = devType,
            tunMtu = tunMtu,
            resolvRetry = resolvRetry,
            dhcpDnsServers = dnsServers.distinct(),
            caCertPem = caBuilder.toString().trim(),
            clientCertPem = certBuilder.toString().trim(),
            clientKeyPem = keyBuilder.toString().trim(),
            routeDirectives = routes,
            rawConfig = rawOvpn
        )
    }

    private fun splitCsvLine(line: String): List<String> {
        val result = ArrayList<String>(16)
        val current = StringBuilder()
        var inQuotes = false
        for (ch in line) {
            when {
                ch == '"' -> inQuotes = !inQuotes
                ch == ',' && !inQuotes -> {
                    result.add(current.toString())
                    current.setLength(0)
                }
                else -> current.append(ch)
            }
        }
        result.add(current.toString())
        return result
    }

    private fun decodeOpenVpnConfig(base64: String): String {
        if (base64.isBlank()) return ""
        return try {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            String(bytes, Charsets.UTF_8)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to decode OpenVPN base64", e)
            ""
        }
    }
}
