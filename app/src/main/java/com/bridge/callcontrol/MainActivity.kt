package com.bridge.callcontrol

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.bridge.callcontrol.data.BridgePreferences
import com.bridge.callcontrol.data.BridgeStateHolder
import com.bridge.callcontrol.model.ConnectionStatus
import com.bridge.callcontrol.model.DrawerRoute
import com.bridge.callcontrol.service.CallBridgeService
import com.bridge.callcontrol.ui.components.WebsiteSetupDialog
import com.bridge.callcontrol.ui.screens.*
import com.bridge.callcontrol.ui.theme.*
import com.bridge.callcontrol.update.AppUpdateManager
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            CallSmsBridgeTheme {
                BridgeAppRoot()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BridgeAppRoot() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val prefs = remember { BridgePreferences(context) }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    var currentRoute by remember { mutableStateOf(DrawerRoute.DASHBOARD) }
    var showSetupDialog by remember { mutableStateOf(false) }
    var editingActiveProfile by remember { mutableStateOf(false) }

    val connectionStatus by BridgeStateHolder.connectionStatus.collectAsState()
    val statusMessage by BridgeStateHolder.statusMessage.collectAsState()
    val latencyMs by BridgeStateHolder.latencyMs.collectAsState()
    val isServiceRunning by BridgeStateHolder.isServiceRunning.collectAsState()

    val isBluetoothConnected by BridgeStateHolder.isBluetoothPcConnected.collectAsState()
    val bluetoothDeviceName by BridgeStateHolder.connectedBluetoothDevice.collectAsState()
    val isScoAudioActive by BridgeStateHolder.isScoAudioActive.collectAsState()
    val activeVoicePreset by BridgeStateHolder.activeVoicePreset.collectAsState()

    val profiles by BridgePreferences.profilesFlow.collectAsState()
    val activeProfileId by BridgePreferences.activeProfileIdFlow.collectAsState()
    val smsHistory by BridgePreferences.smsHistoryFlow.collectAsState()
    val callLogs by BridgePreferences.callLogsFlow.collectAsState()
    val dailySmsSent by BridgePreferences.dailySmsSentFlow.collectAsState()

    val activeProfile = remember(profiles, activeProfileId) {
        profiles.find { it.id == activeProfileId } ?: profiles.firstOrNull()
    }

    var sim1Enabled by remember { mutableStateOf(prefs.isSim1Enabled) }
    var sim2Enabled by remember { mutableStateOf(prefs.isSim2Enabled) }
    var allowRemoteCalls by remember { mutableStateOf(prefs.allowRemoteCalls) }
    var allowRemoteSms by remember { mutableStateOf(prefs.allowRemoteSms) }
    var autoRouteBluetooth by remember { mutableStateOf(prefs.autoRouteBluetoothAudio) }
    var dailySmsLimit by remember { mutableIntStateOf(prefs.dailySmsLimit) }
    var deviceSims by remember { mutableStateOf(prefs.getDeviceSims()) }

    fun checkCallPerm() = ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
    fun checkSmsPerm() = ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED
    fun checkBluetoothPerm(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }
    fun checkOverlayPerm() = Settings.canDrawOverlays(context)
    fun checkBatteryPerm(): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    var hasCallPerm by remember { mutableStateOf(checkCallPerm()) }
    var hasSmsPerm by remember { mutableStateOf(checkSmsPerm()) }
    var hasBluetoothPerm by remember { mutableStateOf(checkBluetoothPerm()) }
    var hasOverlayPerm by remember { mutableStateOf(checkOverlayPerm()) }
    var isBatteryUnrestricted by remember { mutableStateOf(checkBatteryPerm()) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasCallPerm = checkCallPerm()
                hasSmsPerm = checkSmsPerm()
                hasBluetoothPerm = checkBluetoothPerm()
                hasOverlayPerm = checkOverlayPerm()
                isBatteryUnrestricted = checkBatteryPerm()
                deviceSims = prefs.getDeviceSims()
                if (BridgeStateHolder.isServiceRunning.value) {
                    val refreshIntent = Intent(context, CallBridgeService::class.java).apply {
                        action = CallBridgeService.ACTION_REFRESH_BT
                    }
                    context.startService(refreshIntent)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    BackHandler(enabled = currentRoute != DrawerRoute.DASHBOARD) {
        currentRoute = DrawerRoute.DASHBOARD
    }

    val requiredPermissions = remember {
        buildList {
            add(Manifest.permission.CALL_PHONE)
            add(Manifest.permission.SEND_SMS)
            add(Manifest.permission.READ_PHONE_STATE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                add(Manifest.permission.ANSWER_PHONE_CALLS)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_CONNECT)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasCallPerm = results[Manifest.permission.CALL_PHONE] ?: checkCallPerm()
        hasSmsPerm = results[Manifest.permission.SEND_SMS] ?: checkSmsPerm()
        hasBluetoothPerm = checkBluetoothPerm()
        deviceSims = prefs.getDeviceSims()
        if (BridgeStateHolder.isServiceRunning.value) {
            val refreshIntent = Intent(context, CallBridgeService::class.java).apply {
                action = CallBridgeService.ACTION_REFRESH_BT
            }
            context.startService(refreshIntent)
        }
    }

    LaunchedEffect(Unit) {
        permissionLauncher.launch(requiredPermissions)
        val currentProfile = prefs.getActiveProfile()
        if (currentProfile != null) {
            AppUpdateManager.checkForUpdate(context, currentProfile.websiteUrl, lifecycleScope)
        }
        if (prefs.hasConfiguredWebsite() && !BridgeStateHolder.isServiceRunning.value) {
            val intent = Intent(context, CallBridgeService::class.java).apply {
                action = CallBridgeService.ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = CardDark,
                drawerContentColor = TextPrimary,
                modifier = Modifier.width(280.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 24.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(EmeraldGlow.copy(alpha = 0.16f))
                            .border(1.dp, EmeraldGlow.copy(alpha = 0.55f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bolt,
                            contentDescription = null,
                            tint = EmeraldGlow,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "BRIDGE CONTROL",
                            color = TextPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )
                        Text(
                            text = activeProfile?.label ?: "No Active Website",
                            color = EmeraldBright,
                            fontSize = 11.sp
                        )
                    }
                }

                HorizontalDivider(color = BorderSubtle)
                Spacer(modifier = Modifier.height(10.dp))

                DrawerRoute.entries.forEach { route ->
                    val isSelected = currentRoute == route
                    NavigationDrawerItem(
                        icon = {
                            Icon(
                                imageVector = getRouteIcon(route),
                                contentDescription = route.title,
                                tint = if (isSelected) EmeraldGlow else TextSecondary
                            )
                        },
                        label = {
                            Text(
                                text = route.title,
                                color = if (isSelected) EmeraldGlow else TextPrimary,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                fontSize = 14.sp
                            )
                        },
                        selected = isSelected,
                        onClick = {
                            currentRoute = route
                            scope.launch { drawerState.close() }
                        },
                        colors = NavigationDrawerItemDefaults.colors(
                            selectedContainerColor = CardElevated,
                            unselectedContainerColor = CardDark
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                    )
                }

                Spacer(modifier = Modifier.weight(1f))

                Text(
                    text = "Bridge Protocol v2.4",
                    color = TextSecondary.copy(alpha = 0.6f),
                    fontSize = 12.sp,
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(bottom = 20.dp)
                )
            }
        }
    ) {
        Scaffold(
            containerColor = BgObsidian,
            topBar = {
                CenterAlignedTopAppBar(
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = BgObsidian,
                        titleContentColor = TextPrimary
                    ),
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(
                                imageVector = Icons.Rounded.Menu,
                                contentDescription = "Open Sidebar",
                                tint = TextPrimary
                            )
                        }
                    },
                    title = {
                        Text(
                            text = if (currentRoute == DrawerRoute.DASHBOARD) "Bridge Server" else currentRoute.title,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    actions = {
                        IconButton(onClick = { currentRoute = DrawerRoute.CREDENTIALS }) {
                            Box {
                                Icon(
                                    imageVector = Icons.Rounded.Key,
                                    contentDescription = "API Credentials",
                                    tint = TextPrimary
                                )
                                if (connectionStatus == ConnectionStatus.CONNECTED) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(EmeraldGlow)
                                            .align(Alignment.TopEnd)
                                    )
                                }
                            }
                        }
                    }
                )
            }
        ) { innerPadding ->
            Box(modifier = Modifier.padding(innerPadding)) {
                when (currentRoute) {
                    DrawerRoute.DASHBOARD -> DashboardScreen(
                        connectionStatus = connectionStatus,
                        statusMessage = statusMessage,
                        latencyMs = latencyMs,
                        isServiceRunning = isServiceRunning,
                        activeProfile = activeProfile,
                        isBluetoothConnected = isBluetoothConnected,
                        bluetoothDeviceName = bluetoothDeviceName,
                        isScoAudioActive = isScoAudioActive,
                        activeVoicePreset = activeVoicePreset,
                        autoRouteBluetooth = autoRouteBluetooth,
                        sims = deviceSims,
                        sim1Enabled = sim1Enabled,
                        sim2Enabled = sim2Enabled,
                        allowRemoteCalls = allowRemoteCalls,
                        allowRemoteSms = allowRemoteSms,
                        dailySmsSent = dailySmsSent,
                        dailySmsLimit = dailySmsLimit,
                        hasCallPermission = hasCallPerm,
                        hasSmsPermission = hasSmsPerm,
                        onOpenSwitchWebsite = {
                            editingActiveProfile = true
                            showSetupDialog = true
                        },
                        onOpenCredentials = { currentRoute = DrawerRoute.CREDENTIALS },
                        onToggleService = { turnOn ->
                            if (turnOn) {
                                if (!prefs.hasConfiguredWebsite()) {
                                    editingActiveProfile = false
                                    showSetupDialog = true
                                } else {
                                    val intent = Intent(context, CallBridgeService::class.java).apply {
                                        action = CallBridgeService.ACTION_START
                                    }
                                    ContextCompat.startForegroundService(context, intent)
                                }
                            } else {
                                val intent = Intent(context, CallBridgeService::class.java).apply {
                                    action = CallBridgeService.ACTION_STOP
                                }
                                context.startService(intent)
                            }
                        },
                        onToggleAutoBluetooth = { enabled ->
                            autoRouteBluetooth = enabled
                            prefs.autoRouteBluetoothAudio = enabled
                        },
                        onToggleSim1 = { enabled ->
                            sim1Enabled = enabled
                            prefs.isSim1Enabled = enabled
                        },
                        onToggleSim2 = { enabled ->
                            sim2Enabled = enabled
                            prefs.isSim2Enabled = enabled
                        },
                        onToggleRemoteCalls = { enabled ->
                            allowRemoteCalls = enabled
                            prefs.allowRemoteCalls = enabled
                        },
                        onToggleRemoteSms = { enabled ->
                            allowRemoteSms = enabled
                            prefs.allowRemoteSms = enabled
                        },
                        onRequestPermissions = { permissionLauncher.launch(requiredPermissions) }
                    )

                    DrawerRoute.CREDENTIALS -> ApiCredentialsScreen(
                        profiles = profiles,
                        activeProfileId = activeProfile?.id,
                        onAddNewWebsite = {
                            editingActiveProfile = false
                            showSetupDialog = true
                        },
                        onSelectProfile = { id ->
                            prefs.setActiveProfile(id)
                            val intent = Intent(context, CallBridgeService::class.java).apply {
                                action = CallBridgeService.ACTION_RECONNECT
                            }
                            ContextCompat.startForegroundService(context, intent)
                        },
                        onRegenerateKeys = { id ->
                            prefs.regenerateCredentials(id)
                            val intent = Intent(context, CallBridgeService::class.java).apply {
                                action = CallBridgeService.ACTION_RECONNECT
                            }
                            ContextCompat.startForegroundService(context, intent)
                        },
                        onDeleteProfile = { id ->
                            prefs.deleteProfile(id)
                        }
                    )

                    DrawerRoute.SMS_HISTORY -> SmsHistoryScreen(
                        logs = smsHistory,
                        onClearHistory = { prefs.clearSmsHistory() }
                    )

                    DrawerRoute.CALL_LOGS -> CallLogsScreen(
                        logs = callLogs,
                        onClearLogs = { prefs.clearCallLogs() }
                    )

                    DrawerRoute.SIM_GUARD -> SimAndGuardScreen(
                        sims = deviceSims,
                        sim1Enabled = sim1Enabled,
                        sim2Enabled = sim2Enabled,
                        allowRemoteCalls = allowRemoteCalls,
                        allowRemoteSms = allowRemoteSms,
                        autoRouteBluetooth = autoRouteBluetooth,
                        isBluetoothConnected = isBluetoothConnected,
                        bluetoothDeviceName = bluetoothDeviceName,
                        dailySmsSent = dailySmsSent,
                        dailySmsLimit = dailySmsLimit,
                        hasCallPermission = hasCallPerm,
                        hasSmsPermission = hasSmsPerm,
                        hasBluetoothPermission = hasBluetoothPerm,
                        hasOverlayPermission = hasOverlayPerm,
                        isBatteryUnrestricted = isBatteryUnrestricted,
                        onToggleSim1 = { enabled ->
                            sim1Enabled = enabled
                            prefs.isSim1Enabled = enabled
                        },
                        onToggleSim2 = { enabled ->
                            sim2Enabled = enabled
                            prefs.isSim2Enabled = enabled
                        },
                        onToggleRemoteCalls = { enabled ->
                            allowRemoteCalls = enabled
                            prefs.allowRemoteCalls = enabled
                        },
                        onToggleRemoteSms = { enabled ->
                            allowRemoteSms = enabled
                            prefs.allowRemoteSms = enabled
                        },
                        onToggleAutoBluetooth = { enabled ->
                            autoRouteBluetooth = enabled
                            prefs.autoRouteBluetoothAudio = enabled
                        },
                        onUpdateDailySmsLimit = { limit ->
                            dailySmsLimit = limit
                            prefs.dailySmsLimit = limit
                        },
                        onResetDailyCounter = { prefs.resetTodaySmsCount() },
                        onRequestPermissions = { permissionLauncher.launch(requiredPermissions) }
                    )
                }
            }
        }
    }

    if (showSetupDialog) {
        WebsiteSetupDialog(
            allProfiles = profiles,
            existingProfile = if (editingActiveProfile) activeProfile else null,
            onDismiss = { showSetupDialog = false },
            onSelectExistingProfile = { selectedId ->
                prefs.setActiveProfile(selectedId)
                showSetupDialog = false
                val intent = Intent(context, CallBridgeService::class.java).apply {
                    action = CallBridgeService.ACTION_RECONNECT
                }
                ContextCompat.startForegroundService(context, intent)
            },
            onSaveAndConnect = { existingId, label, websiteUrl, apiKey, apiSecret ->
                prefs.createOrUpdateProfile(
                    existingId = existingId,
                    label = label,
                    websiteUrl = websiteUrl,
                    customApiKey = apiKey,
                    customApiSecret = apiSecret
                )
                showSetupDialog = false

                val intent = Intent(context, CallBridgeService::class.java).apply {
                    action = CallBridgeService.ACTION_RECONNECT
                }
                ContextCompat.startForegroundService(context, intent)
            }
        )
    }
}

private fun getRouteIcon(route: DrawerRoute): ImageVector {
    return when (route) {
        DrawerRoute.DASHBOARD -> Icons.Rounded.Dashboard
        DrawerRoute.CREDENTIALS -> Icons.Rounded.Key
        DrawerRoute.SMS_HISTORY -> Icons.Rounded.Sms
        DrawerRoute.CALL_LOGS -> Icons.Rounded.Call
        DrawerRoute.SIM_GUARD -> Icons.Rounded.Shield
    }
}
