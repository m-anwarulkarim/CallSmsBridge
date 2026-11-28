package com.bridge.callcontrol.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bridge.callcontrol.model.CallLogItem
import com.bridge.callcontrol.model.HandshakeResult
import com.bridge.callcontrol.model.SimInfoItem
import com.bridge.callcontrol.model.SmsLogItem
import com.bridge.callcontrol.model.WebsiteProfile
import com.bridge.callcontrol.network.WebsiteBridgeClient
import com.bridge.callcontrol.ui.components.CredentialCopyCard
import com.bridge.callcontrol.ui.theme.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ApiCredentialsScreen(
    profiles: List<WebsiteProfile>,
    activeProfileId: String?,
    onAddNewWebsite: () -> Unit,
    onSelectProfile: (String) -> Unit,
    onRegenerateKeys: (String) -> Unit,
    onDeleteProfile: (String) -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var testingProfileId by remember { mutableStateOf<String?>(null) }
    var lastTestResult by remember { mutableStateOf<Pair<String, HandshakeResult>?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Website API Credentials",
                    color = TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Copy API Key & Secret to your website",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
            }

            Button(
                onClick = onAddNewWebsite,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldGlow)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, tint = Color(0xFF022C22), modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Add Site", color = Color(0xFF022C22), fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }

        if (profiles.isEmpty()) {
            EmptyStateCard(
                title = "No Websites Connected",
                description = "Tap 'Add Site' to enter your main website URL and generate your API Key & Secret."
            )
        } else {
            profiles.forEach { profile ->
                val isSelected = profile.id == activeProfileId
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = CardDark,
                    border = BorderStroke(
                        1.dp,
                        if (isSelected) EmeraldGlow.copy(alpha = 0.6f) else BorderSubtle
                    ),
                    modifier = Modifier.fillMaxWidth()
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
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = profile.label,
                                        color = TextPrimary,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    if (isSelected) {
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = EmeraldGlow.copy(alpha = 0.16f)
                                        ) {
                                            Text(
                                                text = "ACTIVE",
                                                color = EmeraldBright,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = profile.websiteUrl,
                                    color = TextSecondary,
                                    fontSize = 12.sp
                                )
                            }

                            if (!isSelected) {
                                OutlinedButton(
                                    onClick = { onSelectProfile(profile.id) },
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, EmeraldGlow.copy(alpha = 0.5f))
                                ) {
                                    Text("Activate", color = EmeraldGlow, fontSize = 12.sp)
                                }
                            }
                        }

                        CredentialCopyCard(
                            title = "API Key (X-API-KEY)",
                            value = profile.apiKey,
                            onCopy = {
                                clipboard.setText(AnnotatedString(profile.apiKey))
                                Toast.makeText(context, "API Key copied", Toast.LENGTH_SHORT).show()
                            }
                        )

                        CredentialCopyCard(
                            title = "API Secret (HMAC Signing Key)",
                            value = profile.apiSecret,
                            onCopy = {
                                clipboard.setText(AnnotatedString(profile.apiSecret))
                                Toast.makeText(context, "API Secret copied", Toast.LENGTH_SHORT).show()
                            }
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val envBlock = "BRIDGE_API_KEY=${profile.apiKey}\nBRIDGE_API_SECRET=${profile.apiSecret}"
                                    clipboard.setText(AnnotatedString(envBlock))
                                    Toast.makeText(context, ".env variables copied", Toast.LENGTH_SHORT).show()
                                },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, BorderGlass),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Code, contentDescription = null, tint = CyanAccent, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Copy .env", color = TextPrimary, fontSize = 12.sp)
                            }

                            Button(
                                onClick = {
                                    testingProfileId = profile.id
                                    scope.launch {
                                        val res = WebsiteBridgeClient.testHandshake(profile)
                                        lastTestResult = Pair(profile.id, res)
                                        testingProfileId = null
                                    }
                                },
                                enabled = testingProfileId != profile.id,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldGlow.copy(alpha = 0.18f)),
                                modifier = Modifier.weight(1.1f)
                            ) {
                                Icon(Icons.Rounded.Bolt, contentDescription = null, tint = EmeraldBright, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = if (testingProfileId == profile.id) "Testing..." else "Test Ping",
                                    color = EmeraldBright,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            TextButton(onClick = {
                                onRegenerateKeys(profile.id)
                                Toast.makeText(context, "Rotated Key & Secret", Toast.LENGTH_SHORT).show()
                            }) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, tint = AmberWarning, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Regenerate Secret", color = AmberWarning, fontSize = 12.sp)
                            }

                            TextButton(onClick = { onDeleteProfile(profile.id) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = RedOffline, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Remove", color = RedOffline, fontSize = 12.sp)
                            }
                        }

                        val testPair = lastTestResult
                        if (testPair != null && testPair.first == profile.id) {
                            val res = testPair.second
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (res.success) EmeraldGlow.copy(alpha = 0.12f) else RedOffline.copy(alpha = 0.12f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "${if (res.success) "✓" else "✕"} ${res.message} (${res.latencyMs}ms)",
                                    color = if (res.success) EmeraldBright else RedOffline,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SmsHistoryScreen(
    logs: List<SmsLogItem>,
    onClearHistory: () -> Unit
) {
    var selectedFilter by remember { mutableStateOf("ALL") }
    val filteredLogs = remember(logs, selectedFilter) {
        if (selectedFilter == "ALL") logs else logs.filter { it.status == selectedFilter }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(18.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "SMS History (${filteredLogs.size})",
                color = TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
            if (logs.isNotEmpty()) {
                TextButton(onClick = onClearHistory) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = RedOffline, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Clear", color = RedOffline, fontSize = 13.sp)
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("ALL", "DELIVERED", "SENT", "QUEUED", "FAILED").forEach { filter ->
                FilterChip(
                    selected = selectedFilter == filter,
                    onClick = { selectedFilter = filter },
                    label = { Text(filter, fontSize = 11.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = EmeraldGlow.copy(alpha = 0.2f),
                        selectedLabelColor = EmeraldBright
                    )
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (filteredLogs.isEmpty()) {
            EmptyStateCard("No SMS records", "Messages triggered from your website will appear here with live delivery tracking.")
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(filteredLogs, key = { it.id }) { item ->
                    val statusColor = when (item.status) {
                        "DELIVERED" -> EmeraldGlow
                        "SENT", "QUEUED" -> AmberWarning
                        else -> RedOffline
                    }
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = CardDark,
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${item.phone}  •  SIM ${item.simSlot + 1}",
                                    color = TextPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp
                                )
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = statusColor.copy(alpha = 0.15f)
                                ) {
                                    Text(
                                        text = item.status,
                                        color = statusColor,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = item.message,
                                color = TextSecondary,
                                fontSize = 13.sp,
                                maxLines = 3
                            )
                            if (item.error != null) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(text = item.error, color = RedOffline, fontSize = 11.sp)
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = formatTime(item.timestamp),
                                color = TextSecondary.copy(alpha = 0.6f),
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CallLogsScreen(
    logs: List<CallLogItem>,
    onClearLogs: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(18.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Call Logs (${logs.size})",
                color = TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
            if (logs.isNotEmpty()) {
                TextButton(onClick = onClearLogs) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = RedOffline, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Clear", color = RedOffline, fontSize = 13.sp)
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (logs.isEmpty()) {
            EmptyStateCard("No calls dialed yet", "Click-to-call commands from your website dashboard will be logged here.")
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(logs, key = { it.id }) { item ->
                    val statusColor = when (item.status) {
                        "IN_CALL", "ENDED" -> EmeraldGlow
                        "DIALING", "RINGING" -> AmberWarning
                        else -> RedOffline
                    }
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = CardDark,
                        border = BorderStroke(1.dp, BorderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.phone,
                                    color = TextPrimary,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 15.sp
                                )
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = "SIM ${item.simSlot + 1}  •  ${item.audioRoute}",
                                    color = CyanAccent,
                                    fontSize = 11.sp
                                )
                                if (item.voicePreset != null) {
                                    Text(
                                        text = "Voice Preset: ${item.voicePreset}",
                                        color = EmeraldBright,
                                        fontSize = 11.sp
                                    )
                                }
                                Text(
                                    text = formatTime(item.timestamp),
                                    color = TextSecondary,
                                    fontSize = 11.sp
                                )
                                if (item.error != null) {
                                    Text(text = item.error, color = RedOffline, fontSize = 11.sp)
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = statusColor.copy(alpha = 0.15f)
                            ) {
                                Text(
                                    text = item.status,
                                    color = statusColor,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SimAndGuardScreen(
    sims: List<SimInfoItem>,
    sim1Enabled: Boolean,
    sim2Enabled: Boolean,
    allowRemoteCalls: Boolean,
    allowRemoteSms: Boolean,
    autoRouteBluetooth: Boolean,
    isBluetoothConnected: Boolean,
    bluetoothDeviceName: String,
    dailySmsSent: Int,
    dailySmsLimit: Int,
    hasCallPermission: Boolean,
    hasSmsPermission: Boolean,
    hasBluetoothPermission: Boolean,
    hasOverlayPermission: Boolean,
    isBatteryUnrestricted: Boolean,
    onToggleSim1: (Boolean) -> Unit,
    onToggleSim2: (Boolean) -> Unit,
    onToggleRemoteCalls: (Boolean) -> Unit,
    onToggleRemoteSms: (Boolean) -> Unit,
    onToggleAutoBluetooth: (Boolean) -> Unit,
    onUpdateDailySmsLimit: (Int) -> Unit,
    onResetDailyCounter: () -> Unit,
    onRequestPermissions: () -> Unit
) {
    val context = LocalContext.current
    var sliderLimit by remember(dailySmsLimit) { mutableFloatStateOf(dailySmsLimit.toFloat()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "SIM Slots, Bluetooth & Guards",
            color = TextPrimary,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
        )

        sims.forEach { sim ->
            val checked = if (sim.slotIndex == 0) sim1Enabled else sim2Enabled
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = CardDark,
                border = BorderStroke(1.dp, BorderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("${sim.label} (${sim.carrierName})", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                        Text(sim.number, color = TextSecondary, fontSize = 12.sp)
                    }
                    Switch(
                        checked = checked,
                        onCheckedChange = { if (sim.slotIndex == 0) onToggleSim1(it) else onToggleSim2(it) },
                        colors = SwitchDefaults.colors(checkedTrackColor = EmeraldGlow)
                    )
                }
            }
        }

        // Bluetooth PC Voice Bridge Settings Card
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = CardDark,
            border = BorderStroke(1.dp, BorderSubtle),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("PC Bluetooth HFP Auto-Route", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text(
                            text = if (isBluetoothConnected) "Paired: $bluetoothDeviceName" else "Status: $bluetoothDeviceName",
                            color = if (isBluetoothConnected) CyanAccent else TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Switch(
                        checked = autoRouteBluetooth,
                        onCheckedChange = onToggleAutoBluetooth,
                        colors = SwitchDefaults.colors(checkedTrackColor = CyanAccent)
                    )
                }
                Text(
                    text = "Routes SIM call audio over Bluetooth Hands-Free Profile so your Windows PC voice changer modifies outgoing voice.",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
                OutlinedButton(
                    onClick = {
                        try {
                            context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                        } catch (_: Exception) {
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, CyanAccent.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Bluetooth, contentDescription = null, tint = CyanAccent, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Open Android Bluetooth Settings", color = CyanAccent, fontSize = 12.sp)
                }
            }
        }

        // Daily SMS Safety Guard Card
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = CardDark,
            border = BorderStroke(1.dp, BorderSubtle),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Daily SMS Safety Guard", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text("$dailySmsSent / ${sliderLimit.toInt()} SMS", color = EmeraldBright, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Text(
                    text = "Protects SIM balance by blocking excess SMS if website triggers a loop.",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
                Slider(
                    value = sliderLimit,
                    onValueChange = { sliderLimit = it },
                    onValueChangeFinished = { onUpdateDailySmsLimit(sliderLimit.toInt()) },
                    valueRange = 10f..1000f,
                    colors = SliderDefaults.colors(thumbColor = EmeraldGlow, activeTrackColor = EmeraldGlow)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = allowRemoteCalls,
                            onCheckedChange = onToggleRemoteCalls,
                            colors = CheckboxDefaults.colors(checkedColor = EmeraldGlow)
                        )
                        Text("Allow Calls", color = TextPrimary, fontSize = 12.sp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Checkbox(
                            checked = allowRemoteSms,
                            onCheckedChange = onToggleRemoteSms,
                            colors = CheckboxDefaults.colors(checkedColor = EmeraldGlow)
                        )
                        Text("Allow SMS", color = TextPrimary, fontSize = 12.sp)
                    }
                    TextButton(onClick = onResetDailyCounter) {
                        Text("Reset Count", color = CyanAccent, fontSize = 12.sp)
                    }
                }
            }
        }

        Text(
            text = "Device Permissions & Health",
            color = TextPrimary,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold
        )

        PermissionActionRow(
            title = "Phone, SMS & Bluetooth Permissions",
            subtitle = if (hasCallPermission && hasSmsPermission && hasBluetoothPermission) {
                "All runtime permissions granted"
            } else {
                "Tap to grant Call, SMS & Bluetooth access"
            },
            isGranted = hasCallPermission && hasSmsPermission && hasBluetoothPermission,
            onClick = onRequestPermissions
        )

        PermissionActionRow(
            title = "Display Over Other Apps",
            subtitle = if (hasOverlayPermission) "Allowed (Required for lock-screen calls)" else "Tap to enable overlay permission",
            isGranted = hasOverlayPermission,
            onClick = {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                )
                context.startActivity(intent)
            }
        )

        PermissionActionRow(
            title = "Unrestricted Battery Mode",
            subtitle = if (isBatteryUnrestricted) "Active (Prevents Android sleep)" else "Tap to disable battery restrictions",
            isGranted = isBatteryUnrestricted,
            onClick = {
                val intent = Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:${context.packageName}")
                )
                context.startActivity(intent)
            }
        )
    }
}

@Composable
private fun PermissionActionRow(
    title: String,
    subtitle: String,
    isGranted: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = CardDark,
        border = BorderStroke(1.dp, if (isGranted) BorderSubtle else AmberWarning.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text(subtitle, color = if (isGranted) EmeraldGlow else AmberWarning, fontSize = 12.sp)
            }
            Icon(
                imageVector = if (isGranted) Icons.Rounded.Check else Icons.Rounded.Warning,
                contentDescription = null,
                tint = if (isGranted) EmeraldGlow else AmberWarning
            )
        }
    }
}

@Composable
private fun EmptyStateCard(title: String, description: String) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = CardDark,
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(title, color = TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Spacer(modifier = Modifier.height(6.dp))
            Text(description, color = TextSecondary, fontSize = 12.sp)
        }
    }
}

private fun formatTime(millis: Long): String {
    val sdf = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault())
    return sdf.format(Date(millis))
}
