package com.example.ui.screens

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.ClonedAppWithProfiles
import com.example.data.local.VirtualSpaceEntity
import com.example.data.local.VpnServerEntity
import com.example.ui.components.StatusPill
import com.example.ui.theme.AmberCaution
import com.example.ui.theme.EmeraldShield
import com.example.ui.viewmodel.QuickNodeInsightState
import com.example.ui.viewmodel.VpnSyncState
import com.example.vpn.VpnConnectionPhase
import com.example.vpn.VpnTunnelState

private enum class VpnSortMode(val label: String) {
    SCORE("Điểm cao"),
    PING("Ping thấp"),
    SPEED("Tốc độ")
}

@Composable
fun VpnGateScreen(
    servers: List<VpnServerEntity>,
    vpnSyncState: VpnSyncState,
    vpnTunnelState: VpnTunnelState,
    bindingTargetProfileId: String?,
    bindingTargetSpaceId: String?,
    spaces: List<VirtualSpaceEntity>,
    appsWithProfiles: List<ClonedAppWithProfiles>,
    quickNodeInsight: QuickNodeInsightState,
    onRefreshServers: () -> Unit,
    onCancelBindingMode: () -> Unit,
    onBindServerToTarget: (profileId: String, server: VpnServerEntity) -> Unit,
    onBindServerToSpace: (spaceId: String, server: VpnServerEntity) -> Unit,
    onConnectWithServer: (VpnServerEntity) -> Unit,
    onDisconnectVpn: () -> Unit,
    onAnalyzeNodeQuick: (VpnServerEntity) -> Unit,
    onExportOvpn: (VpnServerEntity, onReady: (Intent) -> Unit, onError: (String) -> Unit) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var selectedCountry by remember { mutableStateOf("ALL") }
    var sortMode by remember { mutableStateOf(VpnSortMode.SCORE) }
    var exportMessage by remember { mutableStateOf<String?>(null) }

    val targetSpace = remember(bindingTargetSpaceId, spaces) {
        if (bindingTargetSpaceId == null) null
        else spaces.firstOrNull { it.spaceId == bindingTargetSpaceId }
    }

    val targetProfilePair = remember(bindingTargetProfileId, appsWithProfiles) {
        if (bindingTargetProfileId == null) null
        else appsWithProfiles.firstNotNullOfOrNull { item ->
            item.profiles.firstOrNull { it.profileId == bindingTargetProfileId }?.let { item.app to it }
        }
    }

    val countries = remember(servers) {
        listOf("ALL") + servers.map { it.countryShort }.distinct().take(10)
    }

    val filteredServers = remember(servers, searchQuery, selectedCountry, sortMode) {
        servers
            .filter { server ->
                val matchesCountry = selectedCountry == "ALL" ||
                    server.countryShort.equals(selectedCountry, ignoreCase = true)
                val matchesQuery = searchQuery.isBlank() ||
                    server.countryLong.contains(searchQuery, ignoreCase = true) ||
                    server.countryShort.contains(searchQuery, ignoreCase = true) ||
                    server.ip.contains(searchQuery, ignoreCase = true) ||
                    server.hostName.contains(searchQuery, ignoreCase = true)
                matchesCountry && matchesQuery
            }
            .let { list ->
                when (sortMode) {
                    VpnSortMode.SCORE -> list.sortedByDescending { it.score }
                    VpnSortMode.PING -> list.sortedBy { it.pingMs }
                    VpnSortMode.SPEED -> list.sortedByDescending { it.speedMbps }
                }
            }
            .take(60)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            VpnGateHeaderCard(
                vpnSyncState = vpnSyncState,
                vpnTunnelState = vpnTunnelState,
                onRefreshServers = onRefreshServers,
                onDisconnectVpn = onDisconnectVpn
            )
        }

        if (targetSpace != null) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.padding(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Gán máy chủ VPNGate cho Không gian",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Đang chọn cho: ${targetSpace.spaceName}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        IconButton(onClick = onCancelBindingMode) {
                            Icon(Icons.Default.Close, contentDescription = "Hủy chọn VPN")
                        }
                    }
                }
            }
        } else if (targetProfilePair != null) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.padding(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Chế độ Gán Nút VPNGate",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Đang chọn cho: ${targetProfilePair.first.displayName} → ${targetProfilePair.second.profileName}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        IconButton(onClick = onCancelBindingMode) {
                            Icon(Icons.Default.Close, contentDescription = "Hủy chọn VPN")
                        }
                    }
                }
            }
        }

        if (!exportMessage.isNullOrBlank()) {
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.padding(12.dp)
                    ) {
                        Text(exportMessage!!, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        TextButton(onClick = { exportMessage = null }) { Text("Đóng") }
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    placeholder = { Text("Tìm quốc gia (JP, SG, US), IP hoặc hostname...") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vpngate_search_input")
                )

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(VpnSortMode.entries) { mode ->
                        FilterChip(
                            selected = sortMode == mode,
                            onClick = { sortMode = mode },
                            label = { Text(mode.label) }
                        )
                    }
                    items(countries) { code ->
                        FilterChip(
                            selected = selectedCountry == code,
                            onClick = { selectedCountry = code },
                            label = { Text(if (code == "ALL") "Tất cả" else code) }
                        )
                    }
                }
            }
        }

        if (vpnSyncState is VpnSyncState.Error && servers.isEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Text(
                            text = "Không kết nối được tới vpngate.net",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(text = vpnSyncState.message, style = MaterialTheme.typography.bodySmall)
                        Button(onClick = onRefreshServers) {
                            Text("Thử đồng bộ lại")
                        }
                    }
                }
            }
        }

        items(filteredServers, key = { it.ip }) { server ->
            val pinnedSpace = spaces.firstOrNull { it.boundVpnIp == server.ip }
            VpnGateServerCard(
                server = server,
                pinnedSpaceName = pinnedSpace?.spaceName,
                isCurrentlyConnected = vpnTunnelState.phase == VpnConnectionPhase.CONNECTED &&
                    vpnTunnelState.serverIp == server.ip,
                bindingTargetProfileId = bindingTargetProfileId,
                bindingTargetSpaceId = bindingTargetSpaceId,
                quickNodeInsight = quickNodeInsight,
                onBindToTarget = { targetId -> onBindServerToTarget(targetId, server) },
                onBindToSpace = { spaceId -> onBindServerToSpace(spaceId, server) },
                onConnect = { onConnectWithServer(server) },
                onAnalyzeQuick = { onAnalyzeNodeQuick(server) },
                onExportOvpn = {
                    onExportOvpn(
                        server,
                        { intent -> context.startActivity(intent) },
                        { err -> exportMessage = err }
                    )
                }
            )
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun VpnGateHeaderCard(
    vpnSyncState: VpnSyncState,
    vpnTunnelState: VpnTunnelState,
    onRefreshServers: () -> Unit,
    onDisconnectVpn: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Image(
                painter = painterResource(id = R.drawable.img_vpn_shield_node),
                contentDescription = stringResource(R.string.vpn_shield_cd),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(145.dp)
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(145.dp)
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(Color(0xEE090D16), Color(0x99090D16))
                        )
                    )
            )
            Column(
                verticalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    StatusPill(
                        label = "API TRỰC TIẾP: VPNGATE.NET",
                        accentColor = MaterialTheme.colorScheme.primary
                    )
                    IconButton(
                        onClick = onRefreshServers,
                        modifier = Modifier.testTag("refresh_vpngate_button")
                    ) {
                        if (vpnSyncState is VpnSyncState.Syncing) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(
                                Icons.Default.Refresh,
                                contentDescription = "Đồng bộ VPNGate",
                                tint = Color.White
                            )
                        }
                    }
                }
                Text(
                    text = "Mạng chuyển tiếp OpenVPN phân tán",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White
                )
                Text(
                    text = when (vpnSyncState) {
                        is VpnSyncState.Syncing -> "Đang tải danh sách nút trực tiếp từ vpngate.net/api/iphone/..."
                        is VpnSyncState.Ready -> "Đã đồng bộ ${vpnSyncState.serverCount} máy chủ thực tế"
                        is VpnSyncState.Error -> "Lỗi đồng bộ: ${vpnSyncState.message}"
                        VpnSyncState.Idle -> "Sẵn sàng đồng bộ máy chủ VPNGate"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFCBD5E1)
                )
            }
        }

        if (vpnTunnelState.phase == VpnConnectionPhase.CONNECTED) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(EmeraldShield.copy(alpha = 0.14f))
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text(
                    text = "Đang kết nối: ${vpnTunnelState.serverCountry} (${vpnTunnelState.serverIp}) • ${vpnTunnelState.statusDetail}",
                    style = MaterialTheme.typography.labelMedium,
                    color = EmeraldShield,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onDisconnectVpn) {
                    Text("Ngắt", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun VpnGateServerCard(
    server: VpnServerEntity,
    pinnedSpaceName: String?,
    isCurrentlyConnected: Boolean,
    bindingTargetProfileId: String?,
    bindingTargetSpaceId: String?,
    quickNodeInsight: QuickNodeInsightState,
    onBindToTarget: (String) -> Unit,
    onBindToSpace: (String) -> Unit,
    onConnect: () -> Unit,
    onAnalyzeQuick: () -> Unit,
    onExportOvpn: () -> Unit
) {
    val pingColor = when {
        server.pingMs <= 50 -> EmeraldShield
        server.pingMs <= 140 -> AmberCaution
        else -> MaterialTheme.colorScheme.error
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(
            width = if (isCurrentlyConnected) 1.5.dp else 1.dp,
            color = if (isCurrentlyConnected) EmeraldShield else MaterialTheme.colorScheme.outline
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("vpngate_server_card_${server.ip}")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                    ) {
                        Text(
                            text = server.countryShort,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "${server.countryLong} • ${server.hostName}",
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${server.ip} • ${server.ovpnProto}/${server.ovpnPort} (${server.ovpnCipher})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                StatusPill(label = "${server.pingMs} ms", accentColor = pingColor)
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Tốc độ: ${"%.1f".format(server.speedMbps)} Mbps",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Phiên: ${server.numSessions}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Log: ${server.logType}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (!pinnedSpaceName.isNullOrBlank()) {
                StatusPill(
                    label = "IP Cố định Độc quyền: $pinnedSpaceName",
                    accentColor = EmeraldShield
                )
            }

            // Inline Gemini 3.1 Flash-Lite Quick Insight
            when {
                quickNodeInsight is QuickNodeInsightState.Loading && quickNodeInsight.ip == server.ip -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Gemini 3.1 Flash-Lite đang đánh giá nút...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                quickNodeInsight is QuickNodeInsightState.Ready && quickNodeInsight.ip == server.ip -> {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                    ) {
                        Text(
                            text = quickNodeInsight.summary,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
                quickNodeInsight is QuickNodeInsightState.Error && quickNodeInsight.ip == server.ip -> {
                    Text(
                        text = quickNodeInsight.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (bindingTargetSpaceId != null) {
                    Button(
                        onClick = { onBindToSpace(bindingTargetSpaceId) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("bind_space_server_button_${server.ip}")
                    ) {
                        Icon(Icons.Default.VpnKey, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Gán cho Không gian")
                    }
                } else if (bindingTargetProfileId != null) {
                    Button(
                        onClick = { onBindToTarget(bindingTargetProfileId) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("bind_server_button_${server.ip}")
                    ) {
                        Icon(Icons.Default.VpnKey, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Gán cho Hồ sơ")
                    }
                } else {
                    Button(
                        onClick = onConnect,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("connect_server_button_${server.ip}")
                    ) {
                        Icon(Icons.Default.Speed, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (isCurrentlyConnected) "Đang kết nối" else "Gán & Kết nối")
                    }
                }

                FilledTonalButton(
                    onClick = onAnalyzeQuick,
                    modifier = Modifier.height(48.dp)
                ) {
                    Icon(
                        Icons.Default.AutoAwesome,
                        contentDescription = "Đánh giá nhanh AI",
                        modifier = Modifier.size(17.dp)
                    )
                }

                OutlinedButton(
                    onClick = onExportOvpn,
                    modifier = Modifier.height(48.dp)
                ) {
                    Icon(
                        Icons.Default.Share,
                        contentDescription = "Xuất cấu hình .ovpn",
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
        }
    }
}
