package com.bridge.callcontrol.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bridge.callcontrol.model.ConnectionStatus
import com.bridge.callcontrol.model.SimInfoItem
import com.bridge.callcontrol.model.WebsiteProfile
import com.bridge.callcontrol.ui.theme.*
import com.bridge.callcontrol.update.AppUpdateManager
import kotlin.math.sin

@Composable
fun DashboardScreen(
    connectionStatus: ConnectionStatus,
    statusMessage: String,
    latencyMs: Long?,
    isServiceRunning: Boolean,
    activeProfile: WebsiteProfile?,
    isBluetoothConnected: Boolean,
    bluetoothDeviceName: String,
    isScoAudioActive: Boolean,
    activeVoicePreset: String?,
    autoRouteBluetooth: Boolean,
    sims: List<SimInfoItem>,
    sim1Enabled: Boolean,
    sim2Enabled: Boolean,
    allowRemoteCalls: Boolean,
    allowRemoteSms: Boolean,
    dailySmsSent: Int,
    dailySmsLimit: Int,
    hasCallPermission: Boolean,
    hasSmsPermission: Boolean,
    onOpenSwitchWebsite: () -> Unit,
    onOpenCredentials: () -> Unit,
    onToggleService: (Boolean) -> Unit,
    onToggleAutoBluetooth: (Boolean) -> Unit,
    onToggleSim1: (Boolean) -> Unit,
    onToggleSim2: (Boolean) -> Unit,
    onToggleRemoteCalls: (Boolean) -> Unit,
    onToggleRemoteSms: (Boolean) -> Unit,
    onRequestPermissions: () -> Unit
) {
    val context = LocalContext.current

    val statusColor = when (connectionStatus) {
        ConnectionStatus.CONNECTED -> EmeraldGlow
        ConnectionStatus.CONNECTING -> AmberWarning
        ConnectionStatus.ERROR -> RedOffline
        ConnectionStatus.DISCONNECTED -> TextSecondary
    }

    val statusHeadline = when (connectionStatus) {
        ConnectionStatus.CONNECTED -> "CONNECTED & ONLINE"
        ConnectionStatus.CONNECTING -> "SYNCING..."
        ConnectionStatus.ERROR -> "AUTH / ROUTE ERROR"
        ConnectionStatus.DISCONNECTED -> "OFFLINE & PAUSED"
    }

    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (connectionStatus == ConnectionStatus.CONNECTED) 1.35f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dotScale"
    )

    val wavePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 6.28318f,
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wavePhase"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        val updateInfo by AppUpdateManager.availableUpdate.collectAsState()
        val isDownloadingUpdate by AppUpdateManager.isDownloading.collectAsState()

        if (updateInfo != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color(0xFF1E3A8A), Color(0xFF1E40AF))
                        )
                    )
                    .border(1.dp, Color(0xFF60A5FA).copy(alpha = 0.5f), RoundedCornerShape(22.dp))
                    .padding(16.dp)
            ) {
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                tint = Color(0xFF93C5FD),
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "🎉 নতুন আপডেট (v${updateInfo?.versionName})",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = updateInfo?.changelog ?: "নতুন ফিচার ও উন্নতি যুক্ত করা হয়েছে।",
                        color = Color(0xFFDBEAFE),
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )

                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = {
                            updateInfo?.let { AppUpdateManager.startDownloadAndInstall(context, it) }
                        },
                        enabled = !isDownloadingUpdate,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2563EB)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isDownloadingUpdate) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = Color.White,
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("ডাউনলোড হচ্ছে...", color = Color.White, fontWeight = FontWeight.Bold)
                        } else {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("এখনই আপডেট ডাউনলোড ও ইনস্টল করুন", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // 1. HERO STATUS CARD
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            if (connectionStatus == ConnectionStatus.CONNECTED) EmeraldDeep else CardElevated,
                            CardDark
                        )
                    )
                )
                .border(
                    width = 1.dp,
                    color = if (connectionStatus == ConnectionStatus.CONNECTED) EmeraldGlow.copy(alpha = 0.5f) else BorderGlass,
                    shape = RoundedCornerShape(24.dp)
                )
                .padding(18.dp)
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (latencyMs != null && connectionStatus == ConnectionStatus.CONNECTED) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = EmeraldGlow.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, EmeraldGlow.copy(alpha = 0.35f)),
                        modifier = Modifier.align(Alignment.End)
                    ) {
                        Text(
                            text = "${latencyMs}ms",
                            color = EmeraldBright,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .scale(pulseScale)
                            .clip(CircleShape)
                            .background(statusColor)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = statusHeadline,
                        color = TextPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.7.sp
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = statusMessage,
                    color = TextSecondary,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = onOpenCredentials,
                        shape = RoundedCornerShape(50),
                        color = Color.White.copy(alpha = 0.06f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.15f)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = "Masked Website",
                                tint = if (activeProfile != null) EmeraldGlow else AmberWarning,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (activeProfile != null) "Private Website" else "No Site Set",
                                color = TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Surface(
                        onClick = onOpenSwitchWebsite,
                        shape = RoundedCornerShape(50),
                        color = EmeraldGlow.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, EmeraldGlow.copy(alpha = 0.7f)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Sync,
                                contentDescription = "Switch Website",
                                tint = EmeraldBright,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (activeProfile != null) "Switch Site" else "Setup Site",
                                color = TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // 2. BLUETOOTH AUDIO BRIDGE CARD (PC Voice Changer HFP Routing)
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = CardDark,
            border = BorderStroke(
                1.dp,
                if (isBluetoothConnected && autoRouteBluetooth) CyanAccent.copy(alpha = 0.45f) else BorderSubtle
            ),
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    try {
                        context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                    } catch (_: Exception) {
                    }
                }
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (isBluetoothConnected) CyanAccent.copy(alpha = 0.15f) else CardElevated
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.BluetoothAudio,
                                contentDescription = "Bluetooth Audio Bridge",
                                tint = if (isBluetoothConnected) CyanAccent else TextSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Bluetooth Audio Bridge",
                                color = TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(if (isBluetoothConnected) EmeraldGlow else AmberWarning)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (isBluetoothConnected) "Connected to $bluetoothDeviceName" else bluetoothDeviceName,
                                    color = if (isBluetoothConnected) EmeraldBright else TextSecondary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Switch(
                        checked = autoRouteBluetooth,
                        onCheckedChange = onToggleAutoBluetooth,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = TextPrimary,
                            checkedTrackColor = CyanAccent,
                            uncheckedThumbColor = TextSecondary,
                            uncheckedTrackColor = CardElevated
                        )
                    )
                }

                // Routing Subtitle + Waveform Bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = when {
                            isScoAudioActive -> "Routing: HFP Live Voice Stream"
                            isBluetoothConnected && autoRouteBluetooth -> "Routing: HFP Hands-Free Ready"
                            else -> "Tap to pair PC Bluetooth (Calls)"
                        },
                        color = TextSecondary,
                        fontSize = 11.sp
                    )

                    if (activeVoicePreset != null) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = CyanAccent.copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = activeVoicePreset,
                                color = CyanAccent,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                // Sleek Mini Audio Waveform Visualizer
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(22.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(CardElevated.copy(alpha = 0.7f))
                        .padding(horizontal = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    for (i in 0 until 28) {
                        val normalized = if (isBluetoothConnected && autoRouteBluetooth) {
                            val amp = if (isScoAudioActive) 0.9f else 0.45f
                            val wave = (sin(wavePhase + i * 0.45f) + 1f) / 2f
                            (0.2f + wave * amp).coerceIn(0.18f, 1f)
                        } else {
                            0.18f
                        }
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .fillMaxHeight(normalized)
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (isBluetoothConnected && autoRouteBluetooth) {
                                        if (i % 2 == 0) EmeraldGlow else CyanAccent
                                    } else {
                                        BorderGlass
                                    }
                                )
                        )
                    }
                }
            }
        }

        // 3. SERVICE MASTER TOGGLE CARD
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = CardDark,
            border = BorderStroke(1.dp, BorderSubtle),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Bridge Engine",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "SMS Quota: $dailySmsSent / $dailySmsLimit",
                        color = if (dailySmsSent >= dailySmsLimit) RedOffline else TextSecondary,
                        fontSize = 11.sp
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Surface(
                    onClick = { onToggleService(!isServiceRunning) },
                    shape = RoundedCornerShape(50),
                    color = if (isServiceRunning) Color(0xFF7F1D1D).copy(alpha = 0.25f) else EmeraldGlow.copy(alpha = 0.18f),
                    border = BorderStroke(
                        1.dp,
                        if (isServiceRunning) Color(0xFFEF4444).copy(alpha = 0.65f) else EmeraldGlow.copy(alpha = 0.65f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Spacer(modifier = Modifier.width(28.dp))
                        Text(
                            text = if (isServiceRunning) "DISCONNECT BRIDGE" else "CONNECT BRIDGE",
                            color = if (isServiceRunning) Color(0xFFFCA5A5) else EmeraldBright,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.9.sp
                        )
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(if (isServiceRunning) Color(0xFFDC2626) else EmeraldGlow),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PowerSettingsNew,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }

        // 4. ACTIVE SIMS CARD
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = CardDark,
            border = BorderStroke(1.dp, BorderSubtle),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Active SIMs",
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )

                val sim1 = sims.getOrNull(0) ?: SimInfoItem(0, "SIM 1", "Primary SIM", "Slot 1", false)
                val sim2 = sims.getOrNull(1) ?: SimInfoItem(1, "SIM 2", "Secondary SIM", "Slot 2", false)

                SimSlotRow(sim = sim1, isEnabled = sim1Enabled, onToggle = onToggleSim1)
                HorizontalDivider(color = BorderSubtle.copy(alpha = 0.7f))
                SimSlotRow(sim = sim2, isEnabled = sim2Enabled, onToggle = onToggleSim2)
            }
        }

        // 5. REMOTE CHANNEL GUARD
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = CardDark,
            border = BorderStroke(1.dp, BorderSubtle),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ChannelToggleChip(
                    label = "Calls",
                    isPermGranted = hasCallPermission,
                    isChannelEnabled = allowRemoteCalls,
                    onClick = {
                        if (!hasCallPermission) onRequestPermissions() else onToggleRemoteCalls(!allowRemoteCalls)
                    }
                )
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(24.dp)
                        .background(BorderSubtle)
                )
                ChannelToggleChip(
                    label = "SMS",
                    isPermGranted = hasSmsPermission,
                    isChannelEnabled = allowRemoteSms,
                    onClick = {
                        if (!hasSmsPermission) onRequestPermissions() else onToggleRemoteSms(!allowRemoteSms)
                    }
                )
            }
        }
    }
}

@Composable
private fun SimSlotRow(
    sim: SimInfoItem,
    isEnabled: Boolean,
    onToggle: (Boolean) -> Unit
) {
    val effectiveActive = sim.isInserted && isEnabled
    val subtitleText = when {
        !sim.isInserted -> "Empty Slot"
        isEnabled -> "${sim.carrierName} - Active"
        else -> "${sim.carrierName} - Inactive"
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (effectiveActive) EmeraldGlow.copy(alpha = 0.16f) else CardElevated),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "${sim.slotIndex + 1}",
                    color = if (effectiveActive) EmeraldGlow else TextSecondary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    text = sim.label,
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = subtitleText,
                    color = if (effectiveActive) EmeraldGlow else TextSecondary,
                    fontSize = 12.sp
                )
            }
        }

        Switch(
            checked = isEnabled,
            onCheckedChange = onToggle,
            colors = SwitchDefaults.colors(
                checkedThumbColor = TextPrimary,
                checkedTrackColor = EmeraldGlow,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = CardElevated
            )
        )
    }
}

@Composable
private fun ChannelToggleChip(
    label: String,
    isPermGranted: Boolean,
    isChannelEnabled: Boolean,
    onClick: () -> Unit
) {
    val active = isPermGranted && isChannelEnabled
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = when {
                !isPermGranted -> Icons.Rounded.Warning
                isChannelEnabled -> Icons.Rounded.Check
                else -> Icons.Rounded.Block
            },
            contentDescription = null,
            tint = when {
                !isPermGranted -> AmberWarning
                isChannelEnabled -> EmeraldGlow
                else -> TextSecondary
            },
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            color = if (active) TextPrimary else TextSecondary,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}
