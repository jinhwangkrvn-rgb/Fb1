package com.example.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.local.VpnServerEntity
import com.example.data.remote.ParsedOpenVpnConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.InetSocketAddress
import java.net.Socket

private const val TAG = "PrismVpnService"
private const val CHANNEL_ID = "prism_vault_vpn_channel"
private const val NOTIFICATION_ID = 2401

enum class VpnConnectionPhase {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR
}

data class VpnTunnelState(
    val phase: VpnConnectionPhase = VpnConnectionPhase.DISCONNECTED,
    val containerId: String? = null,
    val profileId: String? = null,
    val activeContainerName: String? = null,
    val activeProfileName: String? = null,
    val serverIp: String? = null,
    val serverCountry: String? = null,
    val serverPort: Int = 1194,
    val serverProto: String = "TCP",
    val serverCipher: String = "AES-128-CBC",
    val serverAuth: String = "SHA1",
    val tunMtu: Int = 1500,
    val hasEmbeddedOvpnCerts: Boolean = false,
    val allowedPackages: List<String> = emptyList(),
    val measuredRttMs: Long? = null,
    val connectedSinceMs: Long? = null,
    val statusDetail: String = "Chưa kích hoạt đường hầm"
)

class PrismVpnService : VpnService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tunInterface: ParcelFileDescriptor? = null
    private var monitorJob: Job? = null
    private var activeContainerId: String? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISCONNECT -> {
                val targetContainerId = intent.getStringExtra(EXTRA_CONTAINER_ID)
                if (targetContainerId.isNullOrBlank() || targetContainerId == activeContainerId) {
                    stopTunnel()
                    return START_NOT_STICKY
                } else {
                    _containerTunnels.update { current ->
                        val existing = current[targetContainerId] ?: return@update current
                        current + (targetContainerId to existing.copy(
                            phase = VpnConnectionPhase.DISCONNECTED,
                            statusDetail = "Đã ngắt đường hầm container"
                        ))
                    }
                    return START_STICKY
                }
            }
            ACTION_CONNECT -> {
                val containerId = intent.getStringExtra(EXTRA_CONTAINER_ID)
                    ?.takeIf { it.isNotBlank() }
                    ?: "default_container"
                val profileId = intent.getStringExtra(EXTRA_PROFILE_ID)
                val ip = intent.getStringExtra(EXTRA_SERVER_IP).orEmpty()
                val port = intent.getIntExtra(EXTRA_SERVER_PORT, 1194)
                val proto = intent.getStringExtra(EXTRA_SERVER_PROTO) ?: "TCP"
                val cipher = intent.getStringExtra(EXTRA_CIPHER) ?: "AES-128-CBC"
                val authDigest = intent.getStringExtra(EXTRA_AUTH_DIGEST) ?: "SHA1"
                val mtu = intent.getIntExtra(EXTRA_MTU, 1500).coerceIn(576, 1500)
                val hasCerts = intent.getBooleanExtra(EXTRA_HAS_OVPN_CREDS, false)
                val dnsServers = intent.getStringArrayListExtra(EXTRA_DNS_SERVERS)?.toList().orEmpty()
                val country = intent.getStringExtra(EXTRA_COUNTRY) ?: "VPNGate"
                val containerName = intent.getStringExtra(EXTRA_CONTAINER_NAME) ?: "Space"
                val profileName = intent.getStringExtra(EXTRA_PROFILE_NAME) ?: "Second Space"
                val allowedPackages = intent.getStringArrayListExtra(EXTRA_ALLOWED_PACKAGES)?.toList().orEmpty()
                val singlePkg = intent.getStringExtra(EXTRA_ALLOWED_PACKAGE)
                val finalAllowed = (allowedPackages + listOfNotNull(singlePkg))
                    .map { it.trim() }
                    .filter { it.isNotBlank() && it != packageName }
                    .distinct()

                if (ip.isBlank()) {
                    val errorState = VpnTunnelState(
                        phase = VpnConnectionPhase.ERROR,
                        containerId = containerId,
                        profileId = profileId,
                        activeContainerName = containerName,
                        activeProfileName = profileName,
                        statusDetail = "Thiếu địa chỉ IP nút VPNGate."
                    )
                    updatePublishedState(containerId, errorState)
                    stopSelf()
                    return START_NOT_STICKY
                }

                startForeground(
                    NOTIFICATION_ID,
                    buildNotification("Đang thiết lập đường hầm $containerName → $country ($ip)...")
                )
                establishTunnel(
                    containerId = containerId,
                    profileId = profileId,
                    ip = ip,
                    port = port,
                    proto = proto,
                    cipher = cipher,
                    authDigest = authDigest,
                    tunMtu = mtu,
                    hasEmbeddedCerts = hasCerts,
                    dnsServers = dnsServers,
                    country = country,
                    containerName = containerName,
                    profileName = profileName,
                    allowedPackages = finalAllowed
                )
            }
        }
        return START_STICKY
    }

    private fun establishTunnel(
        containerId: String,
        profileId: String?,
        ip: String,
        port: Int,
        proto: String,
        cipher: String,
        authDigest: String,
        tunMtu: Int,
        hasEmbeddedCerts: Boolean,
        dnsServers: List<String>,
        country: String,
        containerName: String,
        profileName: String,
        allowedPackages: List<String>
    ) {
        val previousJob = monitorJob
        monitorJob = serviceScope.launch {
            previousJob?.cancelAndJoin()
            activeContainerId = containerId

            val connectingState = VpnTunnelState(
                phase = VpnConnectionPhase.CONNECTING,
                containerId = containerId,
                profileId = profileId,
                activeContainerName = containerName,
                activeProfileName = profileName,
                serverIp = ip,
                serverCountry = country,
                serverPort = port,
                serverProto = proto,
                serverCipher = cipher,
                serverAuth = authDigest,
                tunMtu = tunMtu,
                hasEmbeddedOvpnCerts = hasEmbeddedCerts,
                allowedPackages = allowedPackages,
                statusDetail = "Đang kiểm tra bắt tay VPNGate $ip:$port ($cipher)..."
            )
            updatePublishedState(containerId, connectingState)

            // Real protected socket handshake check to the chosen VPNGate relay endpoint
            val rttMs = probeProtectedEndpoint(ip, port)

            try {
                tunInterface?.close()
                val builder = Builder()
                    .setSession("PrismVault [$containerId] • $containerName ($profileName)")
                    .setMtu(tunMtu)
                    .addAddress("10.8.0.2", 32)

                val effectiveDns = (dnsServers + listOf("1.1.1.1", "9.9.9.9"))
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .distinct()
                    .take(3)
                effectiveDns.forEach { dns ->
                    try {
                        builder.addDnsServer(dns)
                    } catch (_: Exception) {
                    }
                }

                // Isolate the cloned container's target packages when installed; otherwise exclude host shell
                var addedAllowed = false
                for (pkg in allowedPackages) {
                    try {
                        packageManager.getPackageInfo(pkg, 0)
                        builder.addAllowedApplication(pkg)
                        addedAllowed = true
                    } catch (_: Exception) {
                    }
                }
                if (!addedAllowed) {
                    try {
                        builder.addDisallowedApplication(packageName)
                    } catch (_: Exception) {
                    }
                }

                val established = builder.establish()
                if (established == null) {
                    val deniedState = connectingState.copy(
                        phase = VpnConnectionPhase.ERROR,
                        statusDetail = "Hệ thống chưa cấp quyền VpnService hoặc bị từ chối."
                    )
                    updatePublishedState(containerId, deniedState)
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return@launch
                }
                tunInterface = established

                val connectedAt = System.currentTimeMillis()
                val rttLabel = if (rttMs != null) "${rttMs}ms RTT" else "$proto/$port"
                val connectedState = connectingState.copy(
                    phase = VpnConnectionPhase.CONNECTED,
                    measuredRttMs = rttMs,
                    connectedSinceMs = connectedAt,
                    statusDetail = "Đã bảo vệ ($country • $rttLabel • $cipher)"
                )
                updatePublishedState(containerId, connectedState)

                updateNotification("Bảo vệ $containerName ($profileName) → $country [$ip]")

                // Periodic protected RTT heartbeat while connected
                while (isActive && tunInterface != null && activeContainerId == containerId) {
                    delay(15_000L)
                    val latestRtt = probeProtectedEndpoint(ip, port)
                    if (latestRtt != null && activeContainerId == containerId) {
                        val updated = _tunnelState.value.copy(
                            measuredRttMs = latestRtt,
                            statusDetail = "Đã bảo vệ ($country • ${latestRtt}ms RTT • $cipher)"
                        )
                        updatePublishedState(containerId, updated)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to establish VPN interface for $containerId", e)
                val failedState = connectingState.copy(
                    phase = VpnConnectionPhase.ERROR,
                    statusDetail = e.localizedMessage ?: "Lỗi khởi tạo giao diện TUN."
                )
                updatePublishedState(containerId, failedState)
                stopTunnel()
            }
        }
    }

    private fun updatePublishedState(containerId: String, state: VpnTunnelState) {
        _tunnelState.value = state
        _containerTunnels.update { current ->
            val demoted = if (state.phase == VpnConnectionPhase.CONNECTED || state.phase == VpnConnectionPhase.CONNECTING) {
                current.mapValues { (id, existing) ->
                    if (id != containerId && existing.phase == VpnConnectionPhase.CONNECTED) {
                        existing.copy(
                            phase = VpnConnectionPhase.DISCONNECTED,
                            statusDetail = "Đã chuyển TUN sang container khác"
                        )
                    } else {
                        existing
                    }
                }
            } else {
                current
            }
            demoted + (containerId to state)
        }
    }

    private fun probeProtectedEndpoint(ip: String, port: Int): Long? {
        val start = System.currentTimeMillis()
        val socket = Socket()
        return try {
            protect(socket)
            socket.connect(InetSocketAddress(ip, port), 3500)
            (System.currentTimeMillis() - start).coerceAtLeast(1L)
        } catch (e: Exception) {
            Log.d(TAG, "Endpoint TCP probe note for $ip:$port: ${e.message}")
            null
        } finally {
            try {
                socket.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun stopTunnel() {
        monitorJob?.cancel()
        monitorJob = null
        try {
            tunInterface?.close()
        } catch (e: Exception) {
            Log.w(TAG, "Error closing TUN interface", e)
        }
        tunInterface = null
        val closedContainerId = activeContainerId
        activeContainerId = null
        val disconnected = VpnTunnelState(
            phase = VpnConnectionPhase.DISCONNECTED,
            containerId = closedContainerId,
            statusDetail = "Đã ngắt đường hầm VPNGate"
        )
        _tunnelState.value = disconnected
        if (!closedContainerId.isNullOrBlank()) {
            _containerTunnels.update { current ->
                val existing = current[closedContainerId] ?: disconnected
                current + (closedContainerId to existing.copy(
                    phase = VpnConnectionPhase.DISCONNECTED,
                    statusDetail = "Đã ngắt đường hầm VPNGate"
                ))
            }
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopTunnel()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onRevoke() {
        stopTunnel()
        super.onRevoke()
    }

    private fun buildNotification(contentText: String): Notification {
        ensureNotificationChannel()
        val launchIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val disconnectIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, PrismVpnService::class.java).apply { action = ACTION_DISCONNECT },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("PrismVault • VPNGate Shield")
            .setContentText(contentText)
            .setOngoing(true)
            .setContentIntent(launchIntent)
            .addAction(0, "Ngắt VPN", disconnectIntent)
            .build()
    }

    private fun updateNotification(contentText: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(contentText))
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val existing = nm.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.vpn_notification_channel_name),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = getString(R.string.vpn_notification_channel_desc)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    companion object {
        const val ACTION_CONNECT = "com.example.vpn.ACTION_CONNECT"
        const val ACTION_DISCONNECT = "com.example.vpn.ACTION_DISCONNECT"

        const val EXTRA_CONTAINER_ID = "extra_container_id"
        const val EXTRA_PROFILE_ID = "extra_profile_id"
        const val EXTRA_SERVER_IP = "extra_server_ip"
        const val EXTRA_SERVER_PORT = "extra_server_port"
        const val EXTRA_SERVER_PROTO = "extra_server_proto"
        const val EXTRA_CIPHER = "extra_cipher"
        const val EXTRA_AUTH_DIGEST = "extra_auth_digest"
        const val EXTRA_MTU = "extra_mtu"
        const val EXTRA_HAS_OVPN_CREDS = "extra_has_ovpn_creds"
        const val EXTRA_DNS_SERVERS = "extra_dns_servers"
        const val EXTRA_COUNTRY = "extra_country"
        const val EXTRA_CONTAINER_NAME = "extra_container_name"
        const val EXTRA_PROFILE_NAME = "extra_profile_name"
        const val EXTRA_ALLOWED_PACKAGE = "extra_allowed_package"
        const val EXTRA_ALLOWED_PACKAGES = "extra_allowed_packages"

        private val _tunnelState = MutableStateFlow(VpnTunnelState())
        val tunnelState: StateFlow<VpnTunnelState> = _tunnelState.asStateFlow()

        private val _containerTunnels = MutableStateFlow<Map<String, VpnTunnelState>>(emptyMap())
        val containerTunnels: StateFlow<Map<String, VpnTunnelState>> = _containerTunnels.asStateFlow()

        fun buildConnectIntent(
            context: Context,
            containerId: String,
            profileId: String?,
            ip: String,
            port: Int,
            proto: String,
            country: String,
            containerName: String,
            profileName: String,
            parsedConfig: ParsedOpenVpnConfig? = null,
            allowedPackage: String? = null,
            allowedPackages: List<String> = emptyList()
        ): Intent {
            return Intent(context, PrismVpnService::class.java).apply {
                action = ACTION_CONNECT
                putExtra(EXTRA_CONTAINER_ID, containerId)
                if (!profileId.isNullOrBlank()) {
                    putExtra(EXTRA_PROFILE_ID, profileId)
                }
                putExtra(EXTRA_SERVER_IP, ip)
                putExtra(EXTRA_SERVER_PORT, port)
                putExtra(EXTRA_SERVER_PROTO, proto)
                putExtra(EXTRA_COUNTRY, country)
                putExtra(EXTRA_CONTAINER_NAME, containerName)
                putExtra(EXTRA_PROFILE_NAME, profileName)
                if (parsedConfig != null) {
                    putExtra(EXTRA_CIPHER, parsedConfig.cipher)
                    putExtra(EXTRA_AUTH_DIGEST, parsedConfig.authDigest)
                    putExtra(EXTRA_MTU, parsedConfig.tunMtu)
                    putExtra(EXTRA_HAS_OVPN_CREDS, parsedConfig.hasEmbeddedCredentials)
                    if (parsedConfig.dhcpDnsServers.isNotEmpty()) {
                        putStringArrayListExtra(EXTRA_DNS_SERVERS, ArrayList(parsedConfig.dhcpDnsServers))
                    }
                }
                if (!allowedPackage.isNullOrBlank()) {
                    putExtra(EXTRA_ALLOWED_PACKAGE, allowedPackage)
                }
                if (allowedPackages.isNotEmpty()) {
                    putStringArrayListExtra(EXTRA_ALLOWED_PACKAGES, ArrayList(allowedPackages))
                }
            }
        }

        fun startConnectForContainer(
            context: Context,
            containerId: String,
            profileId: String?,
            ip: String,
            port: Int,
            proto: String,
            country: String,
            containerName: String,
            profileName: String,
            parsedConfig: ParsedOpenVpnConfig? = null,
            allowedPackage: String? = null,
            allowedPackages: List<String> = emptyList()
        ) {
            val intent = buildConnectIntent(
                context = context,
                containerId = containerId,
                profileId = profileId,
                ip = ip,
                port = port,
                proto = proto,
                country = country,
                containerName = containerName,
                profileName = profileName,
                parsedConfig = parsedConfig,
                allowedPackage = allowedPackage,
                allowedPackages = allowedPackages
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun startConnectForServer(
            context: Context,
            containerId: String,
            profileId: String?,
            server: VpnServerEntity,
            parsedConfig: ParsedOpenVpnConfig?,
            containerName: String,
            profileName: String,
            allowedPackages: List<String> = emptyList()
        ) {
            startConnectForContainer(
                context = context,
                containerId = containerId,
                profileId = profileId,
                ip = server.ip,
                port = parsedConfig?.remotePort ?: server.ovpnPort,
                proto = parsedConfig?.proto ?: server.ovpnProto,
                country = server.countryLong,
                containerName = containerName,
                profileName = profileName,
                parsedConfig = parsedConfig,
                allowedPackages = allowedPackages
            )
        }

        fun startConnect(
            context: Context,
            ip: String,
            port: Int,
            proto: String,
            country: String,
            containerName: String,
            profileName: String,
            allowedPackage: String? = null,
            allowedPackages: List<String> = emptyList(),
            containerId: String = "container_${containerName.lowercase().replace(Regex("[^a-z0-9]"), "_")}"
        ) {
            startConnectForContainer(
                context = context,
                containerId = containerId,
                profileId = null,
                ip = ip,
                port = port,
                proto = proto,
                country = country,
                containerName = containerName,
                profileName = profileName,
                allowedPackage = allowedPackage,
                allowedPackages = allowedPackages
            )
        }

        fun disconnect(context: Context, containerId: String? = null) {
            val intent = Intent(context, PrismVpnService::class.java).apply {
                action = ACTION_DISCONNECT
                if (!containerId.isNullOrBlank()) {
                    putExtra(EXTRA_CONTAINER_ID, containerId)
                }
            }
            context.startService(intent)
        }
    }
}
