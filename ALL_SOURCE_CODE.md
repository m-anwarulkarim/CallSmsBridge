# Complete Source Code Archive — Bridge Server v2.4

## `README.md`

```markdown
# Bridge Server v2.4 — Complete Website-to-SIM, Voice Changer & Call Recording Suite

Everything you need to trigger calls and Bangla/English SMS directly from your main website using your own SIM cards, modify your voice via PC Bluetooth HFP, and auto-record both sides of every call to your website.

## Package Contents
1. **`app/` & `.github/workflows/build-apk.yml`** — Complete Android app (`Kotlin + Jetpack Compose + OkHttp`) with In-App API Key/Secret generator, Multi-Website switcher, Dual SIM control, and Bluetooth HFP Audio Bridge.
2. **`pc-bluetooth-recorder/`** — Windows PC dual-stream WASAPI recorder (`pc_bluetooth_call_recorder.py` + `requirements.txt`) that captures both your modified voice and the customer's Bluetooth audio and uploads the recording to your website.
3. **`WEBSITE_API_DOCUMENTATION.md`** — Full API contract, HMAC-SHA256 verification helper, Prisma schema, and endpoint specifications for your website backend.

## Quick Start
1. **Build APK:** Push this folder to a private GitHub repository and download **`CallSmsBridge-v2.4-APK`** from the **Actions** tab.
2. **Setup Website:** Implement the 5 routes in `WEBSITE_API_DOCUMENTATION.md` on your main website.
3. **Connect Phone & PC:** Install `app-debug.apk`, generate your `API Key` & `Secret`, paste them into your website `.env`, pair PC Bluetooth (`Calls` enabled), and run `python pc_bluetooth_call_recorder.py` on your PC.

```

## `WEBSITE_API_DOCUMENTATION.md`

```markdown
# Website Integration API Documentation (Bridge Protocol v2.4)

Complete developer specification for integrating your main website (`https://yourwebsite.com`) with the **Bridge Server v2.4** Android app and **PC Bluetooth Call Recorder**.

---

## 1. Environment Variables
Generate your credentials inside the **Bridge Server** Android app (`API Credentials` -> `Copy .env`) and add them to your website's `.env` file:

```env
BRIDGE_API_KEY="brg_live_xxxxxxxxxxxxxxxxxxxx"
BRIDGE_API_SECRET="sec_xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx"
```

---

## 2. Security & HMAC-SHA256 Authentication

Every request from the Android app and PC recorder includes three headers:
- `X-API-KEY`: Your public key (`BRIDGE_API_KEY`)
- `X-TIMESTAMP`: Unix epoch milliseconds
- `X-SIGNATURE`: Hex-encoded `HMAC-SHA256` signature generated with `BRIDGE_API_SECRET` over:
  ```text
  {timestamp}:{HTTP_METHOD}:{PATH_WITH_QUERY}:{SIGN_BODY}
  ```
  - For `GET` requests (`/api/bridge/poll`, `/api/bridge/active-call`): `SIGN_BODY` is empty `""`.
  - For JSON `POST` requests (`/api/bridge/connect`, `/api/bridge/status`): `SIGN_BODY` is the raw JSON string.
  - For Multipart file upload (`POST /api/bridge/recording`): `SIGN_BODY` is the `commandId` form field string.

### TypeScript / Node.js Verification Helper (`lib/bridge-auth.ts`)
```typescript
import crypto from 'crypto';

export function verifyBridgeSignature(
  req: Request,
  signBody: string = ''
): boolean {
  const apiKey = req.headers.get('x-api-key') || '';
  const timestamp = req.headers.get('x-timestamp') || '';
  const signature = req.headers.get('x-signature') || '';

  if (!process.env.BRIDGE_API_KEY || apiKey !== process.env.BRIDGE_API_KEY) {
    return false;
  }

  // Reject replay attacks older than 5 minutes
  const ageMs = Math.abs(Date.now() - Number(timestamp));
  if (!Number.isFinite(ageMs) || ageMs > 5 * 60 * 1000) {
    return false;
  }

  const url = new URL(req.url);
  const pathWithQuery = url.pathname + url.search;
  const payload = `${timestamp}:${req.method.toUpperCase()}:${pathWithQuery}:${signBody}`;

  const expected = crypto
    .createHmac('sha256', process.env.BRIDGE_API_SECRET || '')
    .update(payload)
    .digest('hex');

  const sigBuf = Buffer.from(signature, 'utf8');
  const expBuf = Buffer.from(expected, 'utf8');
  if (sigBuf.length !== expBuf.length) return false;

  return crypto.timingSafeEqual(sigBuf, expBuf);
}
```

---

## 3. Database Schema (Prisma ORM Example)

```prisma
model BridgeCommand {
  id           String   @id @default(cuid())
  type         String   // "CALL" | "SMS"
  phone        String
  message      String?  // Required for SMS
  simSlot      Int      @default(0) // 0 = SIM 1, 1 = SIM 2
  voicePreset  String?  // Optional e.g. "Deep Male"
  status       String   @default("PENDING") // PENDING, DISPATCHED, DIALING, RINGING, IN_CALL, ENDED, QUEUED, SENT, DELIVERED, FAILED
  audioRoute   String?  // e.g. "Bluetooth HFP (DESKTOP-PC)"
  recordingUrl String?  // Uploaded WAV/MP3 URL
  durationSec  Float?
  error        String?
  createdAt    DateTime @default(now())
  updatedAt    DateTime @updatedAt
}
```

---

## 4. Required 5 API Endpoints on Your Website

### Endpoint 1: `POST /api/bridge/connect` (Handshake & Ping Check)
Verifies credentials when you tap **Test Ping** or **Save & Connect Website** in the app.
- **Response (`200 OK`):**
  ```json
  {
    "success": true,
    "siteName": "Main Store",
    "message": "Bridge verified and connected"
  }
  ```

### Endpoint 2: `GET /api/bridge/poll` (Fetch Pending Call & SMS Commands)
Polled every 2.5 seconds by the Android app. Fetch `PENDING` commands, atomically mark them `DISPATCHED`, and return them.
- **Response (`200 OK`):**
  ```json
  {
    "success": true,
    "commands": [
      {
        "id": "clx901call",
        "type": "CALL",
        "phone": "01712345678",
        "simSlot": 0,
        "voicePreset": "Deep Male"
      },
      {
        "id": "clx902sms",
        "type": "SMS",
        "phone": "01819876543",
        "message": "আপনার অর্ডারটি কনফার্ম করা হয়েছে।",
        "simSlot": 0
      }
    ]
  }
  ```

### Endpoint 3: `POST /api/bridge/status` (Live Execution & Delivery Status)
Receives real-time call states (`DIALING`, `RINGING`, `IN_CALL`, `ENDED`, `FAILED`) and SMS states (`QUEUED`, `SENT`, `DELIVERED`, `FAILED`) from the phone.
- **Request Body:**
  ```json
  {
    "commandId": "clx901call",
    "type": "CALL",
    "phone": "01712345678",
    "status": "IN_CALL",
    "simSlot": 0,
    "audioRoute": "Bluetooth HFP (DESKTOP-PC)",
    "voicePreset": "Deep Male",
    "error": null
  }
  ```
- **Response (`200 OK`):** `{ "success": true }`

### Endpoint 4: `GET /api/bridge/active-call` (PC Recorder Trigger)
Polled every 1.5 seconds by `pc_bluetooth_call_recorder.py`. Returns the most recent `CALL` command currently in `IN_CALL` status so the PC automatically records both audio channels.
- **Response (`200 OK` when call is active):**
  ```json
  {
    "activeCall": {
      "commandId": "clx901call",
      "phone": "01712345678",
      "status": "IN_CALL",
      "voicePreset": "Deep Male"
    }
  }
  ```
- **Response (`200 OK` when idle):**
  ```json
  {
    "activeCall": null
  }
  ```

### Endpoint 5: `POST /api/bridge/recording` (Auto-Upload Call Recording)
Receives `multipart/form-data` from the PC Bluetooth recorder immediately after a call ends:
- `audio`: Stereo `.wav` file (`Left = Agent Voice`, `Right = Customer Voice`)
- `commandId`: Command ID string (also used as `signBody` for `X-SIGNATURE`)
- `phone`: Customer phone number
- `voicePreset`: Active voice preset label
- `durationSec`: Call duration in seconds
- **Response (`200 OK`):**
  ```json
  {
    "success": true,
    "recordingUrl": "/uploads/recordings/20261128_01712345678_clx901call.wav"
  }
  ```

```

## `build.gradle.kts`

```kotlin
plugins {
    id("com.android.application") version "8.5.2" apply false
    id("org.jetbrains.kotlin.android") version "2.0.0" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.0" apply false
}

```

## `gradle.properties`

```properties
org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8
android.useAndroidX=true
kotlin.code.style=official
android.nonTransitiveRClass=true

```

## `settings.gradle.kts`

```kotlin
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "CallSmsBridge"
include(":app")

```

## `app/build.gradle.kts`

```kotlin
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.bridge.callcontrol"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.bridge.callcontrol"
        minSdk = 26
        targetSdk = 34
        versionCode = 7
        versionName = "2.4.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }

    lint {
        abortOnError = false
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.3")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    // Jetpack Compose BOM & Material 3
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // OkHttp for direct HTTPS polling & handshake
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}

```

## `app/proguard-rules.pro`

```text
# Keep OkHttp classes intact
-dontwarn okhttp3.**
-dontwarn okio.**

```

## `app/src/main/AndroidManifest.xml`

```xml
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">

    <uses-permission android:name="android.permission.INTERNET" />
    <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />
    <uses-permission android:name="android.permission.CALL_PHONE" />
    <uses-permission android:name="android.permission.SEND_SMS" />
    <uses-permission android:name="android.permission.READ_PHONE_STATE" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_DATA_SYNC" />
    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
    <uses-permission android:name="android.permission.SYSTEM_ALERT_WINDOW" />
    <uses-permission android:name="android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS" />
    <uses-permission android:name="android.permission.RECEIVE_BOOT_COMPLETED" />

    <!-- Bluetooth HFP Audio Bridge Permissions -->
    <uses-permission android:name="android.permission.BLUETOOTH" android:maxSdkVersion="30" />
    <uses-permission android:name="android.permission.BLUETOOTH_ADMIN" android:maxSdkVersion="30" />
    <uses-permission android:name="android.permission.BLUETOOTH_CONNECT" />
    <uses-permission android:name="android.permission.MODIFY_AUDIO_SETTINGS" />

    <application
        android:allowBackup="true"
        android:icon="@drawable/ic_launcher"
        android:label="@string/app_name"
        android:roundIcon="@drawable/ic_launcher"
        android:supportsRtl="true"
        android:theme="@style/Theme.CallSmsBridge"
        android:usesCleartextTraffic="true">

        <activity
            android:name=".MainActivity"
            android:exported="true"
            android:theme="@style/Theme.CallSmsBridge">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>

        <service
            android:name=".service.CallBridgeService"
            android:enabled="true"
            android:exported="false"
            android:foregroundServiceType="dataSync" />

        <receiver
            android:name=".service.BootReceiver"
            android:enabled="true"
            android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.BOOT_COMPLETED" />
                <action android:name="android.intent.action.MY_PACKAGE_REPLACED" />
            </intent-filter>
        </receiver>

    </application>
</manifest>

```

## `app/src/main/java/com/bridge/callcontrol/MainActivity.kt`

```kotlin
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

```

## `app/src/main/java/com/bridge/callcontrol/ui/screens/DashboardScreen.kt`

```kotlin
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
                    color = if (isServiceRunning) EmeraldGlow.copy(alpha = 0.18f) else CardElevated,
                    border = BorderStroke(
                        1.dp,
                        if (isServiceRunning) EmeraldGlow.copy(alpha = 0.65f) else BorderGlass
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
                            text = if (isServiceRunning) "STOP BRIDGE" else "START BRIDGE",
                            color = TextPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.9.sp
                        )
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(if (isServiceRunning) EmeraldGlow else TextSecondary),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PowerSettingsNew,
                                contentDescription = null,
                                tint = BgObsidian,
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

```

## `app/src/main/java/com/bridge/callcontrol/ui/screens/SecondaryScreens.kt`

```kotlin
package com.bridge.callcontrol.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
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
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("ALL", "DELIVERED", "SENT", "FAILED").forEach { filter ->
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

```

## `app/src/main/java/com/bridge/callcontrol/ui/components/WebsiteSetupDialog.kt`

```kotlin
package com.bridge.callcontrol.ui.components

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.bridge.callcontrol.model.WebsiteProfile
import com.bridge.callcontrol.security.CryptoKeyManager
import com.bridge.callcontrol.ui.theme.*

@Composable
fun WebsiteSetupDialog(
    allProfiles: List<WebsiteProfile>,
    existingProfile: WebsiteProfile?,
    onDismiss: () -> Unit,
    onSelectExistingProfile: (String) -> Unit,
    onSaveAndConnect: (existingId: String?, label: String, websiteUrl: String, apiKey: String, apiSecret: String) -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var editingId by remember { mutableStateOf(existingProfile?.id) }
    var labelInput by remember { mutableStateOf(existingProfile?.label ?: "") }
    var urlInput by remember { mutableStateOf(existingProfile?.websiteUrl ?: "") }
    var apiKey by remember { mutableStateOf(existingProfile?.apiKey ?: CryptoKeyManager.generateApiKey()) }
    var apiSecret by remember { mutableStateOf(existingProfile?.apiSecret ?: CryptoKeyManager.generateApiSecret()) }
    var errorText by remember { mutableStateOf<String?>(null) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = CardDark,
            border = BorderStroke(1.dp, BorderGlass),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Key,
                            contentDescription = null,
                            tint = EmeraldGlow,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (editingId != null) "Website Bridge Setup" else "Add Main Website",
                            color = TextPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = TextSecondary)
                    }
                }

                if (allProfiles.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Saved Websites (Tap to Switch or Add New)",
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(allProfiles, key = { it.id }) { item ->
                                val isCurrent = item.id == existingProfile?.id && editingId != null
                                FilterChip(
                                    selected = isCurrent,
                                    onClick = { onSelectExistingProfile(item.id) },
                                    label = {
                                        Text(
                                            text = item.label,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = EmeraldGlow.copy(alpha = 0.2f),
                                        selectedLabelColor = EmeraldBright
                                    )
                                )
                            }
                            item {
                                FilterChip(
                                    selected = editingId == null,
                                    onClick = {
                                        editingId = null
                                        labelInput = ""
                                        urlInput = ""
                                        apiKey = CryptoKeyManager.generateApiKey()
                                        apiSecret = CryptoKeyManager.generateApiSecret()
                                        errorText = null
                                    },
                                    label = { Text("+ New", fontSize = 11.sp) }
                                )
                            }
                        }
                    }
                }

                Text(
                    text = "Enter your main website URL. Copy the generated API Key & Secret below into your website's admin panel.",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )

                OutlinedTextField(
                    value = urlInput,
                    onValueChange = {
                        urlInput = it
                        errorText = null
                    },
                    label = { Text("Main Website URL", fontSize = 12.sp) },
                    placeholder = { Text("https://yourwebsite.com", color = TextSecondary.copy(alpha = 0.5f)) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = EmeraldGlow,
                        unfocusedBorderColor = BorderSubtle,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    )
                )

                OutlinedTextField(
                    value = labelInput,
                    onValueChange = { labelInput = it },
                    label = { Text("Site Label (Optional)", fontSize = 12.sp) },
                    placeholder = { Text("Main Store", color = TextSecondary.copy(alpha = 0.5f)) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = EmeraldGlow,
                        unfocusedBorderColor = BorderSubtle,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    )
                )

                CredentialCopyCard(
                    title = "Generated API Key",
                    value = apiKey,
                    onCopy = {
                        clipboard.setText(AnnotatedString(apiKey))
                        Toast.makeText(context, "API Key copied", Toast.LENGTH_SHORT).show()
                    }
                )

                CredentialCopyCard(
                    title = "Generated API Secret",
                    value = apiSecret,
                    onCopy = {
                        clipboard.setText(AnnotatedString(apiSecret))
                        Toast.makeText(context, "API Secret copied", Toast.LENGTH_SHORT).show()
                    }
                )

                TextButton(
                    onClick = {
                        apiKey = CryptoKeyManager.generateApiKey()
                        apiSecret = CryptoKeyManager.generateApiSecret()
                        Toast.makeText(context, "New Key & Secret generated", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, tint = CyanAccent, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Regenerate Key & Secret", color = CyanAccent, fontSize = 12.sp)
                }

                if (errorText != null) {
                    Text(text = errorText!!, color = RedOffline, fontSize = 12.sp)
                }

                Button(
                    onClick = {
                        val trimmedUrl = urlInput.trim()
                        if (trimmedUrl.isEmpty()) {
                            errorText = "Please enter your main website URL"
                            return@Button
                        }
                        onSaveAndConnect(editingId, labelInput.trim(), trimmedUrl, apiKey, apiSecret)
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldGlow),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Icon(Icons.Rounded.Bolt, contentDescription = null, tint = Color(0xFF022C22), modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Save & Connect Website",
                        color = Color(0xFF022C22),
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                }
            }
        }
    }
}

@Composable
fun CredentialCopyCard(
    title: String,
    value: String,
    onCopy: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = CardElevated,
        border = BorderStroke(1.dp, BorderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, color = TextSecondary, fontSize = 11.sp)
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = value,
                    color = EmeraldBright,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onCopy, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = "Copy",
                    tint = TextPrimary,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

```

## `app/src/main/java/com/bridge/callcontrol/ui/theme/Theme.kt`

```kotlin
package com.bridge.callcontrol.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val BgObsidian = Color(0xFF070B14)
val CardDark = Color(0xFF0F172A)
val CardElevated = Color(0xFF162033)
val BorderSubtle = Color(0xFF1E293B)
val BorderGlass = Color(0xFF2B3B55)
val EmeraldGlow = Color(0xFF10B981)
val EmeraldBright = Color(0xFF34D399)
val EmeraldDeep = Color(0xFF052E24)
val TextPrimary = Color(0xFFF8FAFC)
val TextSecondary = Color(0xFF94A3B8)
val AmberWarning = Color(0xFFF59E0B)
val RedOffline = Color(0xFFEF4444)
val CyanAccent = Color(0xFF38BDF8)

private val DarkBridgeColors = darkColorScheme(
    primary = EmeraldGlow,
    onPrimary = Color(0xFF022C22),
    background = BgObsidian,
    surface = CardDark,
    onBackground = TextPrimary,
    onSurface = TextPrimary,
    outline = BorderSubtle
)

@Composable
fun CallSmsBridgeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkBridgeColors,
        content = content
    )
}

```

## `app/src/main/java/com/bridge/callcontrol/service/BootReceiver.kt`

```kotlin
package com.bridge.callcontrol.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import com.bridge.callcontrol.data.BridgePreferences

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            val prefs = BridgePreferences(context)
            if (prefs.hasConfiguredWebsite()) {
                try {
                    val serviceIntent = Intent(context, CallBridgeService::class.java).apply {
                        this.action = CallBridgeService.ACTION_START
                    }
                    ContextCompat.startForegroundService(context, serviceIntent)
                } catch (e: Exception) {
                    Log.w("BootReceiver", "Deferred service start until app launch: ${e.message}")
                }
            }
        }
    }
}

```

## `app/src/main/java/com/bridge/callcontrol/service/CallBridgeService.kt`

```kotlin
package com.bridge.callcontrol.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.PhoneStateListener
import android.telephony.SubscriptionManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import com.bridge.callcontrol.MainActivity
import com.bridge.callcontrol.audio.BluetoothAudioBridge
import com.bridge.callcontrol.data.BridgePreferences
import com.bridge.callcontrol.data.BridgeStateHolder
import com.bridge.callcontrol.model.CallLogItem
import com.bridge.callcontrol.model.ConnectionStatus
import com.bridge.callcontrol.network.PollResponse
import com.bridge.callcontrol.network.WebsiteBridgeClient
import kotlinx.coroutines.*
import java.util.UUID

class CallBridgeService : Service() {

    companion object {
        const val ACTION_START = "com.bridge.callcontrol.ACTION_START"
        const val ACTION_RECONNECT = "com.bridge.callcontrol.ACTION_RECONNECT"
        const val ACTION_REFRESH_BT = "com.bridge.callcontrol.ACTION_REFRESH_BT"
        const val ACTION_STOP = "com.bridge.callcontrol.ACTION_STOP"
        private const val CHANNEL_ID = "bridge_service_channel"
        private const val NOTIF_ID = 1001
        private const val MAX_DEDUP_IDS = 250
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollingJob: Job? = null

    private lateinit var prefs: BridgePreferences
    private lateinit var smsHelper: SmsBridgeHelper
    private lateinit var bluetoothBridge: BluetoothAudioBridge
    private lateinit var telephonyManager: TelephonyManager
    private var isCallObserverRegistered = false

    private val processedCommandIds = LinkedHashSet<String>()

    private var activeCallId: String = ""
    private var activeCustomerPhone: String = ""
    private var activeCallSimSlot: Int = 0
    private var activeCallAudioRoute: String = "Phone Audio"
    private var activeCallVoicePreset: String? = null
    private var hasCallReachedActiveOrRinging: Boolean = false
    private var callInitiatedAtMs: Long = 0L

    override fun onCreate() {
        super.onCreate()
        prefs = BridgePreferences(this)
        telephonyManager = getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
        bluetoothBridge = BluetoothAudioBridge(this)
        bluetoothBridge.startMonitoring()
        smsHelper = SmsBridgeHelper(this, prefs, serviceScope)
        smsHelper.registerReceivers()
        startForegroundNotification()
        ensureCallStateObserverRegistered()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureCallStateObserverRegistered()
        bluetoothBridge.refreshBluetoothState()

        when (intent?.action) {
            ACTION_STOP -> {
                pollingJob?.cancel()
                clearActiveCallState()
                BridgeStateHolder.setServiceRunning(false)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_REFRESH_BT -> {
                bluetoothBridge.startMonitoring()
            }
            ACTION_RECONNECT -> {
                BridgeStateHolder.setServiceRunning(true)
                startPollingLoop()
            }
            else -> {
                BridgeStateHolder.setServiceRunning(true)
                if (pollingJob == null || pollingJob?.isActive != true) {
                    startPollingLoop()
                }
            }
        }
        return START_STICKY
    }

    private fun startForegroundNotification() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Bridge Background Service",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }

        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Bridge Server Active")
            .setContentText("Website gateway & Bluetooth HFP bridge ready")
            .setSmallIcon(android.R.drawable.sym_action_call)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun markCommandProcessed(commandId: String): Boolean {
        synchronized(processedCommandIds) {
            if (processedCommandIds.contains(commandId)) {
                return false
            }
            if (processedCommandIds.size >= MAX_DEDUP_IDS) {
                val oldest = processedCommandIds.firstOrNull()
                if (oldest != null) processedCommandIds.remove(oldest)
            }
            processedCommandIds.add(commandId)
            return true
        }
    }

    private fun clearActiveCallState() {
        bluetoothBridge.releaseCallAudioRouting()
        activeCustomerPhone = ""
        activeCallId = ""
        activeCallVoicePreset = null
        hasCallReachedActiveOrRinging = false
        callInitiatedAtMs = 0L
        BridgeStateHolder.updateActiveVoicePreset(null)
    }

    private fun startPollingLoop() {
        pollingJob?.cancel()
        pollingJob = serviceScope.launch {
            var retryDelayMs = 2500L

            while (isActive) {
                // Safety auto-reset if a call stayed stuck in DIALING for > 60s without modem state transition
                if (activeCustomerPhone.isNotEmpty() &&
                    !hasCallReachedActiveOrRinging &&
                    System.currentTimeMillis() - callInitiatedAtMs > 60_000L
                ) {
                    val staleId = activeCallId
                    val stalePhone = activeCustomerPhone
                    val staleSlot = activeCallSimSlot
                    val staleRoute = activeCallAudioRoute
                    val stalePreset = activeCallVoicePreset
                    clearActiveCallState()
                    recordAndReportCall(staleId, stalePhone, staleSlot, "ENDED", staleRoute, stalePreset, null)
                }

                val activeProfile = prefs.getActiveProfile()
                if (activeProfile == null) {
                    BridgeStateHolder.updateConnection(ConnectionStatus.DISCONNECTED, "No Website Configured")
                    delay(3000L)
                    continue
                }

                when (val result = WebsiteBridgeClient.pollCommands(activeProfile)) {
                    is PollResponse.Success -> {
                        retryDelayMs = 2500L
                        BridgeStateHolder.updateConnection(
                            status = ConnectionStatus.CONNECTED,
                            message = "Syncing with ${activeProfile.label}",
                            latency = result.latencyMs
                        )

                        for (cmd in result.commands) {
                            if (!markCommandProcessed(cmd.id)) continue

                            when (cmd.type) {
                                "CALL" -> placeDirectCall(cmd.id, cmd.phone, cmd.simSlot, cmd.voicePreset)
                                "SMS" -> smsHelper.sendSms(cmd.id, cmd.phone, cmd.message, cmd.simSlot)
                            }
                        }
                        delay(2500L)
                    }
                    is PollResponse.AuthError -> {
                        BridgeStateHolder.updateConnection(ConnectionStatus.ERROR, result.message)
                        delay(8000L)
                    }
                    is PollResponse.EndpointError -> {
                        BridgeStateHolder.updateConnection(ConnectionStatus.ERROR, result.message)
                        delay(8000L)
                    }
                    is PollResponse.NetworkError -> {
                        BridgeStateHolder.updateConnection(ConnectionStatus.CONNECTING, "Reconnecting (${result.message})...")
                        delay(retryDelayMs)
                        retryDelayMs = (retryDelayMs * 1.5).toLong().coerceAtMost(10000L)
                    }
                }
            }
        }
    }

    private fun resolvePhoneAccountHandleForSlot(telecomManager: TelecomManager, simSlot: Int): PhoneAccountHandle? {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            return null
        }
        return try {
            val subManager = getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as SubscriptionManager
            val subInfo = subManager.activeSubscriptionInfoList?.find { it.simSlotIndex == simSlot }

            if (subInfo != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val subTelephony = telephonyManager.createForSubscriptionId(subInfo.subscriptionId)
                subTelephony.phoneAccountHandle?.let { return it }
            }

            val accounts = telecomManager.callCapablePhoneAccounts
            if (subInfo != null) {
                val matched = accounts.find { handle ->
                    handle.id.contains(subInfo.iccId, ignoreCase = true) ||
                        handle.id.contains(subInfo.subscriptionId.toString())
                }
                if (matched != null) return matched
            }

            if (simSlot in accounts.indices) accounts[simSlot] else accounts.firstOrNull()
        } catch (e: Exception) {
            Log.w("CallBridgeService", "PhoneAccount resolution fallback: ${e.message}")
            null
        }
    }

    private fun placeDirectCall(rawCallId: String, phoneNumber: String, simSlot: Int, voicePreset: String?) {
        ensureCallStateObserverRegistered()
        val callId = rawCallId.ifBlank { UUID.randomUUID().toString() }

        if (!prefs.allowRemoteCalls) {
            recordAndReportCall(callId, phoneNumber, simSlot, "FAILED", "Phone Audio", voicePreset, "Remote Calls disabled in Bridge App")
            return
        }

        if (phoneNumber.isBlank()) {
            recordAndReportCall(callId, phoneNumber, simSlot, "FAILED", "Phone Audio", voicePreset, "Phone number is empty")
            return
        }

        if (!prefs.isSimSlotEnabled(simSlot)) {
            recordAndReportCall(callId, phoneNumber, simSlot, "FAILED", "Phone Audio", voicePreset, "SIM ${simSlot + 1} is disabled in Bridge App")
            return
        }

        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            recordAndReportCall(callId, phoneNumber, simSlot, "FAILED", "Phone Audio", voicePreset, "CALL_PHONE permission missing")
            return
        }

        if (activeCustomerPhone.isNotEmpty()) {
            recordAndReportCall(callId, phoneNumber, simSlot, "FAILED", activeCallAudioRoute, voicePreset, "Line busy: another call is active")
            return
        }

        val resolvedRoute = bluetoothBridge.engageCallAudioRouting(prefs.autoRouteBluetoothAudio)

        activeCallId = callId
        activeCustomerPhone = phoneNumber
        activeCallSimSlot = simSlot
        activeCallAudioRoute = resolvedRoute
        activeCallVoicePreset = voicePreset
        hasCallReachedActiveOrRinging = false
        callInitiatedAtMs = System.currentTimeMillis()
        BridgeStateHolder.updateActiveVoicePreset(voicePreset)

        recordAndReportCall(callId, phoneNumber, simSlot, "DIALING", resolvedRoute, voicePreset, null)

        try {
            val telecomManager = getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            val uri = Uri.fromParts("tel", phoneNumber, null)
            val extras = Bundle()

            val targetHandle = resolvePhoneAccountHandleForSlot(telecomManager, simSlot)
            if (targetHandle != null) {
                extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, targetHandle)
            }

            telecomManager.placeCall(uri, extras)
        } catch (e: Exception) {
            Log.w("CallBridgeService", "TelecomManager fallback to Intent: ${e.message}")
            try {
                val intent = Intent(Intent.ACTION_CALL, Uri.parse("tel:$phoneNumber")).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(intent)
            } catch (ex: Exception) {
                clearActiveCallState()
                recordAndReportCall(callId, phoneNumber, simSlot, "FAILED", resolvedRoute, voicePreset, ex.message ?: "Call dial failed")
            }
        }
    }

    private fun ensureCallStateObserverRegistered() {
        if (isCallObserverRegistered) return
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            return
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                telephonyManager.registerTelephonyCallback(
                    mainExecutor,
                    object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                        override fun onCallStateChanged(state: Int) {
                            handleCallStateUpdate(state)
                        }
                    }
                )
            } else {
                @Suppress("DEPRECATION")
                telephonyManager.listen(object : PhoneStateListener() {
                    @Deprecated("Deprecated in Java")
                    override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                        handleCallStateUpdate(state)
                    }
                }, PhoneStateListener.LISTEN_CALL_STATE)
            }
            isCallObserverRegistered = true
        } catch (e: Exception) {
            Log.e("CallBridgeService", "Failed to register call observer: ${e.message}")
        }
    }

    private fun handleCallStateUpdate(state: Int) {
        if (activeCustomerPhone.isEmpty()) return

        when (state) {
            TelephonyManager.CALL_STATE_RINGING -> {
                hasCallReachedActiveOrRinging = true
                val callId = activeCallId.ifBlank { UUID.randomUUID().toString() }
                recordAndReportCall(callId, activeCustomerPhone, activeCallSimSlot, "RINGING", activeCallAudioRoute, activeCallVoicePreset, null)
            }
            TelephonyManager.CALL_STATE_OFFHOOK -> {
                hasCallReachedActiveOrRinging = true
                activeCallAudioRoute = bluetoothBridge.engageCallAudioRouting(prefs.autoRouteBluetoothAudio)
                val callId = activeCallId.ifBlank { UUID.randomUUID().toString() }
                recordAndReportCall(callId, activeCustomerPhone, activeCallSimSlot, "IN_CALL", activeCallAudioRoute, activeCallVoicePreset, null)
            }
            TelephonyManager.CALL_STATE_IDLE -> {
                // Ignore initial sticky IDLE callback fired right as dialer launches (< 2s before OFFHOOK)
                val elapsed = System.currentTimeMillis() - callInitiatedAtMs
                if (!hasCallReachedActiveOrRinging && elapsed < 2000L) {
                    return
                }
                val callId = activeCallId.ifBlank { UUID.randomUUID().toString() }
                val phone = activeCustomerPhone
                val slot = activeCallSimSlot
                val route = activeCallAudioRoute
                val preset = activeCallVoicePreset
                clearActiveCallState()
                recordAndReportCall(callId, phone, slot, "ENDED", route, preset, null)
            }
        }
    }

    private fun recordAndReportCall(
        callId: String,
        phone: String,
        simSlot: Int,
        status: String,
        audioRoute: String,
        voicePreset: String?,
        error: String?
    ) {
        prefs.upsertCallLog(CallLogItem(callId, phone, simSlot, status, audioRoute, voicePreset, error))
        val activeProfile = prefs.getActiveProfile() ?: return
        serviceScope.launch {
            WebsiteBridgeClient.reportStatus(
                profile = activeProfile,
                commandId = callId,
                type = "CALL",
                phone = phone,
                status = status,
                simSlot = simSlot,
                audioRoute = audioRoute,
                voicePreset = voicePreset,
                error = error
            )
        }
    }

    override fun onDestroy() {
        smsHelper.unregisterReceivers()
        bluetoothBridge.stopMonitoring()
        pollingJob?.cancel()
        serviceScope.cancel()
        BridgeStateHolder.setServiceRunning(false)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

```

## `app/src/main/java/com/bridge/callcontrol/service/SmsBridgeHelper.kt`

```kotlin
package com.bridge.callcontrol.service

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import android.util.Log
import androidx.core.app.ActivityCompat
import com.bridge.callcontrol.data.BridgePreferences
import com.bridge.callcontrol.model.SmsLogItem
import com.bridge.callcontrol.network.WebsiteBridgeClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.UUID

class SmsBridgeHelper(
    private val context: Context,
    private val prefs: BridgePreferences,
    private val serviceScope: CoroutineScope
) {
    private val actionSmsSent = "com.bridge.callcontrol.SMS_SENT"
    private val actionSmsDelivered = "com.bridge.callcontrol.SMS_DELIVERED"

    private val smsStatusReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val smsId = intent?.getStringExtra("smsId") ?: return
            val phone = intent.getStringExtra("phone") ?: ""
            val message = intent.getStringExtra("message") ?: ""
            val simSlot = intent.getIntExtra("simSlot", 0)

            when (intent.action) {
                actionSmsSent -> {
                    if (resultCode == Activity.RESULT_OK) {
                        updateAndReport(smsId, phone, message, simSlot, "SENT", null)
                    } else {
                        val reason = when (resultCode) {
                            SmsManager.RESULT_ERROR_GENERIC_FAILURE -> "Generic failure (Check SIM balance)"
                            SmsManager.RESULT_ERROR_NO_SERVICE -> "No mobile network service"
                            SmsManager.RESULT_ERROR_RADIO_OFF -> "Airplane mode is ON"
                            else -> "Send error (Code: $resultCode)"
                        }
                        updateAndReport(smsId, phone, message, simSlot, "FAILED", reason)
                    }
                }
                actionSmsDelivered -> {
                    if (resultCode == Activity.RESULT_OK) {
                        updateAndReport(smsId, phone, message, simSlot, "DELIVERED", null)
                    }
                }
            }
        }
    }

    fun registerReceivers() {
        val filter = IntentFilter().apply {
            addAction(actionSmsSent)
            addAction(actionSmsDelivered)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(smsStatusReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(smsStatusReceiver, filter)
        }
    }

    fun unregisterReceivers() {
        try {
            context.unregisterReceiver(smsStatusReceiver)
        } catch (e: Exception) {
            Log.w("SmsBridgeHelper", "Receiver already unregistered")
        }
    }

    private fun getSmsManagerForSlot(simSlot: Int): SmsManager {
        if (ActivityCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
            val subManager = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as SubscriptionManager
            val activeSubs = subManager.activeSubscriptionInfoList
            val targetSub = activeSubs?.find { it.simSlotIndex == simSlot } ?: activeSubs?.firstOrNull()

            if (targetSub != null) {
                return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    context.getSystemService(SmsManager::class.java).createForSubscriptionId(targetSub.subscriptionId)
                } else {
                    @Suppress("DEPRECATION")
                    SmsManager.getSmsManagerForSubscriptionId(targetSub.subscriptionId)
                }
            }
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(SmsManager::class.java)
        } else {
            @Suppress("DEPRECATION")
            SmsManager.getDefault()
        }
    }

    fun sendSms(rawSmsId: String, phoneNumber: String, message: String, simSlot: Int) {
        val smsId = rawSmsId.ifBlank { UUID.randomUUID().toString() }

        if (!prefs.allowRemoteSms) {
            updateAndReport(smsId, phoneNumber, message, simSlot, "FAILED", "Remote SMS disabled in Bridge App")
            return
        }

        if (!prefs.isSimSlotEnabled(simSlot)) {
            updateAndReport(smsId, phoneNumber, message, simSlot, "FAILED", "SIM ${simSlot + 1} is disabled in Bridge App")
            return
        }

        val todaySent = prefs.getTodaySmsCount()
        if (todaySent >= prefs.dailySmsLimit) {
            updateAndReport(smsId, phoneNumber, message, simSlot, "FAILED", "Daily SMS limit (${prefs.dailySmsLimit}) reached")
            return
        }

        if (ActivityCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            updateAndReport(smsId, phoneNumber, message, simSlot, "FAILED", "SEND_SMS permission missing on device")
            return
        }

        if (phoneNumber.isBlank() || message.isBlank()) {
            updateAndReport(smsId, phoneNumber, message, simSlot, "FAILED", "Phone number or message cannot be empty")
            return
        }

        try {
            val smsManager = getSmsManagerForSlot(simSlot)
            val messageParts: ArrayList<String> = smsManager.divideMessage(message)

            val sentIntents = ArrayList<PendingIntent?>()
            val deliveryIntents = ArrayList<PendingIntent?>()

            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }

            for (i in messageParts.indices) {
                val sentIntent = Intent(actionSmsSent).apply {
                    setPackage(context.packageName)
                    putExtra("smsId", smsId)
                    putExtra("phone", phoneNumber)
                    putExtra("message", message)
                    putExtra("simSlot", simSlot)
                }
                sentIntents.add(PendingIntent.getBroadcast(context, smsId.hashCode() + i, sentIntent, flags))

                if (i == messageParts.lastIndex) {
                    val deliveredIntent = Intent(actionSmsDelivered).apply {
                        setPackage(context.packageName)
                        putExtra("smsId", smsId)
                        putExtra("phone", phoneNumber)
                        putExtra("message", message)
                        putExtra("simSlot", simSlot)
                    }
                    deliveryIntents.add(PendingIntent.getBroadcast(context, smsId.hashCode() + 2000 + i, deliveredIntent, flags))
                } else {
                    deliveryIntents.add(null)
                }
            }

            smsManager.sendMultipartTextMessage(
                phoneNumber,
                null,
                messageParts,
                sentIntents,
                deliveryIntents
            )

            prefs.incrementTodaySmsCount()
            updateAndReport(smsId, phoneNumber, message, simSlot, "QUEUED", null)
        } catch (e: Exception) {
            updateAndReport(smsId, phoneNumber, message, simSlot, "FAILED", e.message ?: "Unexpected SMS error")
        }
    }

    private fun updateAndReport(
        smsId: String,
        phone: String,
        message: String,
        simSlot: Int,
        status: String,
        error: String?
    ) {
        prefs.upsertSmsLog(SmsLogItem(smsId, phone, message, simSlot, status, error))
        val activeProfile = prefs.getActiveProfile() ?: return
        serviceScope.launch {
            WebsiteBridgeClient.reportStatus(
                profile = activeProfile,
                commandId = smsId,
                type = "SMS",
                phone = phone,
                status = status,
                simSlot = simSlot,
                error = error
            )
        }
    }
}

```

## `app/src/main/java/com/bridge/callcontrol/data/BridgePreferences.kt`

```kotlin
package com.bridge.callcontrol.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SubscriptionManager
import androidx.core.app.ActivityCompat
import com.bridge.callcontrol.model.CallLogItem
import com.bridge.callcontrol.model.ConnectionStatus
import com.bridge.callcontrol.model.SimInfoItem
import com.bridge.callcontrol.model.SmsLogItem
import com.bridge.callcontrol.model.WebsiteProfile
import com.bridge.callcontrol.security.CryptoKeyManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

object BridgeStateHolder {
    private val _connectionStatus = MutableStateFlow(ConnectionStatus.DISCONNECTED)
    val connectionStatus: StateFlow<ConnectionStatus> = _connectionStatus.asStateFlow()

    private val _statusMessage = MutableStateFlow("Bridge Paused")
    val statusMessage: StateFlow<String> = _statusMessage.asStateFlow()

    private val _latencyMs = MutableStateFlow<Long?>(null)
    val latencyMs: StateFlow<Long?> = _latencyMs.asStateFlow()

    private val _isServiceRunning = MutableStateFlow(false)
    val isServiceRunning: StateFlow<Boolean> = _isServiceRunning.asStateFlow()

    private val _isBluetoothPcConnected = MutableStateFlow(false)
    val isBluetoothPcConnected: StateFlow<Boolean> = _isBluetoothPcConnected.asStateFlow()

    private val _connectedBluetoothDevice = MutableStateFlow("No PC Connected")
    val connectedBluetoothDevice: StateFlow<String> = _connectedBluetoothDevice.asStateFlow()

    private val _isScoAudioActive = MutableStateFlow(false)
    val isScoAudioActive: StateFlow<Boolean> = _isScoAudioActive.asStateFlow()

    private val _activeVoicePreset = MutableStateFlow<String?>(null)
    val activeVoicePreset: StateFlow<String?> = _activeVoicePreset.asStateFlow()

    fun updateConnection(status: ConnectionStatus, message: String, latency: Long? = null) {
        _connectionStatus.value = status
        _statusMessage.value = message
        if (latency != null) {
            _latencyMs.value = latency
        } else if (status != ConnectionStatus.CONNECTED) {
            _latencyMs.value = null
        }
    }

    fun setServiceRunning(running: Boolean) {
        _isServiceRunning.value = running
        if (!running) {
            _connectionStatus.value = ConnectionStatus.DISCONNECTED
            _statusMessage.value = "Bridge Paused"
            _latencyMs.value = null
        }
    }

    fun updateBluetoothState(isConnected: Boolean, deviceName: String, isScoActive: Boolean) {
        _isBluetoothPcConnected.value = isConnected
        _connectedBluetoothDevice.value = deviceName
        _isScoAudioActive.value = isScoActive
    }

    fun updateActiveVoicePreset(preset: String?) {
        _activeVoicePreset.value = preset
    }
}

class BridgePreferences(private val context: Context) {
    private val prefs = context.getSharedPreferences("bridge_master_v2_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_PROFILES_JSON = "website_profiles_json"
        private const val KEY_ACTIVE_PROFILE_ID = "active_profile_id"
        private const val KEY_SIM1_ENABLED = "sim1_enabled"
        private const val KEY_SIM2_ENABLED = "sim2_enabled"
        private const val KEY_ALLOW_CALLS = "allow_remote_calls"
        private const val KEY_ALLOW_SMS = "allow_remote_sms"
        private const val KEY_AUTO_BT_ROUTE = "auto_route_bluetooth_audio"
        private const val KEY_DAILY_SMS_LIMIT = "daily_sms_limit"
        private const val KEY_DAILY_SMS_COUNT = "daily_sms_count"
        private const val KEY_DAILY_SMS_DATE = "daily_sms_date"
        private const val KEY_SMS_LOGS = "sms_logs_json"
        private const val KEY_CALL_LOGS = "call_logs_json"
        private const val MAX_LOGS = 150

        private val stateLock = Any()

        private val _profilesFlow = MutableStateFlow<List<WebsiteProfile>>(emptyList())
        val profilesFlow: StateFlow<List<WebsiteProfile>> = _profilesFlow.asStateFlow()

        private val _activeProfileIdFlow = MutableStateFlow<String?>(null)
        val activeProfileIdFlow: StateFlow<String?> = _activeProfileIdFlow.asStateFlow()

        private val _smsHistoryFlow = MutableStateFlow<List<SmsLogItem>>(emptyList())
        val smsHistoryFlow: StateFlow<List<SmsLogItem>> = _smsHistoryFlow.asStateFlow()

        private val _callLogsFlow = MutableStateFlow<List<CallLogItem>>(emptyList())
        val callLogsFlow: StateFlow<List<CallLogItem>> = _callLogsFlow.asStateFlow()

        private val _dailySmsSentFlow = MutableStateFlow(0)
        val dailySmsSentFlow: StateFlow<Int> = _dailySmsSentFlow.asStateFlow()
    }

    init {
        synchronized(stateLock) {
            if (_profilesFlow.value.isEmpty()) {
                _profilesFlow.value = loadProfilesFromDisk()
            }
            if (_activeProfileIdFlow.value == null) {
                _activeProfileIdFlow.value = prefs.getString(KEY_ACTIVE_PROFILE_ID, null)
                    ?: _profilesFlow.value.firstOrNull()?.id
            }
            if (_smsHistoryFlow.value.isEmpty()) {
                _smsHistoryFlow.value = loadSmsLogsFromDisk()
            }
            if (_callLogsFlow.value.isEmpty()) {
                _callLogsFlow.value = loadCallLogsFromDisk()
            }
            _dailySmsSentFlow.value = getTodaySmsCount()
        }
    }

    fun getActiveProfile(): WebsiteProfile? {
        val activeId = _activeProfileIdFlow.value ?: prefs.getString(KEY_ACTIVE_PROFILE_ID, null)
        return _profilesFlow.value.find { it.id == activeId } ?: _profilesFlow.value.firstOrNull()
    }

    fun hasConfiguredWebsite(): Boolean = getActiveProfile() != null

    fun createOrUpdateProfile(
        existingId: String? = null,
        label: String,
        websiteUrl: String,
        customApiKey: String? = null,
        customApiSecret: String? = null
    ): WebsiteProfile {
        synchronized(stateLock) {
            val cleanUrl = normalizeWebsiteUrl(websiteUrl)
            val currentList = _profilesFlow.value.toMutableList()
            val existing = existingId?.let { id -> currentList.find { it.id == id } }

            val profile = WebsiteProfile(
                id = existing?.id ?: UUID.randomUUID().toString(),
                label = label.trim().ifBlank { extractHostLabel(cleanUrl) },
                websiteUrl = cleanUrl,
                apiKey = customApiKey?.trim()?.ifBlank { null } ?: existing?.apiKey ?: CryptoKeyManager.generateApiKey(),
                apiSecret = customApiSecret?.trim()?.ifBlank { null } ?: existing?.apiSecret ?: CryptoKeyManager.generateApiSecret(),
                createdAt = existing?.createdAt ?: System.currentTimeMillis()
            )

            val idx = currentList.indexOfFirst { it.id == profile.id }
            if (idx >= 0) {
                currentList[idx] = profile
            } else {
                currentList.add(0, profile)
            }

            _profilesFlow.value = currentList
            saveProfilesToDisk(currentList)
            setActiveProfile(profile.id)
            return profile
        }
    }

    fun regenerateCredentials(profileId: String): WebsiteProfile? {
        synchronized(stateLock) {
            val currentList = _profilesFlow.value.toMutableList()
            val idx = currentList.indexOfFirst { it.id == profileId }
            if (idx < 0) return null

            val updated = currentList[idx].copy(
                apiKey = CryptoKeyManager.generateApiKey(),
                apiSecret = CryptoKeyManager.generateApiSecret()
            )
            currentList[idx] = updated
            _profilesFlow.value = currentList
            saveProfilesToDisk(currentList)
            return updated
        }
    }

    fun setActiveProfile(profileId: String) {
        synchronized(stateLock) {
            _activeProfileIdFlow.value = profileId
            prefs.edit().putString(KEY_ACTIVE_PROFILE_ID, profileId).apply()
        }
    }

    fun deleteProfile(profileId: String) {
        synchronized(stateLock) {
            val currentList = _profilesFlow.value.filterNot { it.id == profileId }
            _profilesFlow.value = currentList
            saveProfilesToDisk(currentList)
            if (_activeProfileIdFlow.value == profileId) {
                val nextId = currentList.firstOrNull()?.id
                _activeProfileIdFlow.value = nextId
                prefs.edit().putString(KEY_ACTIVE_PROFILE_ID, nextId).apply()
            }
        }
    }

    private fun normalizeWebsiteUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    private fun extractHostLabel(url: String): String {
        return url.removePrefix("https://").removePrefix("http://").substringBefore("/").ifBlank { "My Website" }
    }

    private fun saveProfilesToDisk(list: List<WebsiteProfile>) {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("label", p.label)
                put("websiteUrl", p.websiteUrl)
                put("apiKey", p.apiKey)
                put("apiSecret", p.apiSecret)
                put("createdAt", p.createdAt)
            })
        }
        prefs.edit().putString(KEY_PROFILES_JSON, arr.toString()).apply()
    }

    private fun loadProfilesFromDisk(): List<WebsiteProfile> {
        val raw = prefs.getString(KEY_PROFILES_JSON, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                WebsiteProfile(
                    id = obj.getString("id"),
                    label = obj.optString("label", "Website"),
                    websiteUrl = obj.getString("websiteUrl"),
                    apiKey = obj.getString("apiKey"),
                    apiSecret = obj.getString("apiSecret"),
                    createdAt = obj.optLong("createdAt", System.currentTimeMillis())
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    var isSim1Enabled: Boolean
        get() = prefs.getBoolean(KEY_SIM1_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_SIM1_ENABLED, value).apply()

    var isSim2Enabled: Boolean
        get() = prefs.getBoolean(KEY_SIM2_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_SIM2_ENABLED, value).apply()

    var allowRemoteCalls: Boolean
        get() = prefs.getBoolean(KEY_ALLOW_CALLS, true)
        set(value) = prefs.edit().putBoolean(KEY_ALLOW_CALLS, value).apply()

    var allowRemoteSms: Boolean
        get() = prefs.getBoolean(KEY_ALLOW_SMS, true)
        set(value) = prefs.edit().putBoolean(KEY_ALLOW_SMS, value).apply()

    var autoRouteBluetoothAudio: Boolean
        get() = prefs.getBoolean(KEY_AUTO_BT_ROUTE, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_BT_ROUTE, value).apply()

    var dailySmsLimit: Int
        get() = prefs.getInt(KEY_DAILY_SMS_LIMIT, 150)
        set(value) = prefs.edit().putInt(KEY_DAILY_SMS_LIMIT, value.coerceIn(1, 5000)).apply()

    fun isSimSlotEnabled(slotIndex: Int): Boolean = if (slotIndex == 1) isSim2Enabled else isSim1Enabled

    private fun todayKey(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    fun getTodaySmsCount(): Int {
        val savedDate = prefs.getString(KEY_DAILY_SMS_DATE, "")
        return if (savedDate == todayKey()) {
            prefs.getInt(KEY_DAILY_SMS_COUNT, 0)
        } else {
            0
        }
    }

    fun incrementTodaySmsCount(): Int {
        synchronized(stateLock) {
            val today = todayKey()
            val current = getTodaySmsCount() + 1
            prefs.edit()
                .putString(KEY_DAILY_SMS_DATE, today)
                .putInt(KEY_DAILY_SMS_COUNT, current)
                .apply()
            _dailySmsSentFlow.value = current
            return current
        }
    }

    fun resetTodaySmsCount() {
        synchronized(stateLock) {
            prefs.edit()
                .putString(KEY_DAILY_SMS_DATE, todayKey())
                .putInt(KEY_DAILY_SMS_COUNT, 0)
                .apply()
            _dailySmsSentFlow.value = 0
        }
    }

    fun getDeviceSims(): List<SimInfoItem> {
        val defaultList = listOf(
            SimInfoItem(0, "SIM 1", "Primary SIM", "Slot 1", false),
            SimInfoItem(1, "SIM 2", "Secondary SIM", "Slot 2", false)
        )

        if (ActivityCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            return defaultList
        }

        return try {
            val subManager = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as SubscriptionManager
            val activeList = subManager.activeSubscriptionInfoList ?: emptyList()

            listOf(0, 1).map { slot ->
                val sub = activeList.find { it.simSlotIndex == slot }
                if (sub != null) {
                    val number = try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            subManager.getPhoneNumber(sub.subscriptionId).ifBlank { "Active SIM" }
                        } else {
                            @Suppress("DEPRECATION")
                            sub.number?.ifBlank { "Active SIM" } ?: "Active SIM"
                        }
                    } catch (secEx: SecurityException) {
                        "Active SIM"
                    }
                    SimInfoItem(
                        slotIndex = slot,
                        label = "SIM ${slot + 1}",
                        carrierName = sub.carrierName?.toString()?.ifBlank { "Carrier ${slot + 1}" } ?: "Carrier ${slot + 1}",
                        number = number,
                        isInserted = true
                    )
                } else {
                    SimInfoItem(slot, "SIM ${slot + 1}", "No SIM Detected", "Empty Slot", false)
                }
            }
        } catch (e: Exception) {
            defaultList
        }
    }

    fun upsertSmsLog(item: SmsLogItem) {
        synchronized(stateLock) {
            val current = _smsHistoryFlow.value.toMutableList()
            val existingIdx = current.indexOfFirst { it.id == item.id }
            if (existingIdx >= 0) {
                val prev = current[existingIdx]
                val finalStatus = if (prev.status == "DELIVERED" && item.status == "SENT") "DELIVERED" else item.status
                current[existingIdx] = prev.copy(
                    status = finalStatus,
                    error = item.error ?: prev.error
                )
            } else {
                current.add(0, item)
            }
            val trimmed = current.take(MAX_LOGS)
            _smsHistoryFlow.value = trimmed
            saveSmsLogsToDisk(trimmed)
        }
    }

    fun clearSmsHistory() {
        synchronized(stateLock) {
            _smsHistoryFlow.value = emptyList()
            prefs.edit().remove(KEY_SMS_LOGS).apply()
        }
    }

    private fun saveSmsLogsToDisk(list: List<SmsLogItem>) {
        val arr = JSONArray()
        list.forEach { item ->
            arr.put(JSONObject().apply {
                put("id", item.id)
                put("phone", item.phone)
                put("message", item.message)
                put("simSlot", item.simSlot)
                put("status", item.status)
                put("error", item.error ?: "")
                put("timestamp", item.timestamp)
            })
        }
        prefs.edit().putString(KEY_SMS_LOGS, arr.toString()).apply()
    }

    private fun loadSmsLogsFromDisk(): List<SmsLogItem> {
        val raw = prefs.getString(KEY_SMS_LOGS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                SmsLogItem(
                    id = obj.getString("id"),
                    phone = obj.getString("phone"),
                    message = obj.getString("message"),
                    simSlot = obj.optInt("simSlot", 0),
                    status = obj.getString("status"),
                    error = obj.optString("error").ifBlank { null },
                    timestamp = obj.optLong("timestamp", System.currentTimeMillis())
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun upsertCallLog(item: CallLogItem) {
        synchronized(stateLock) {
            val current = _callLogsFlow.value.toMutableList()
            val existingIdx = current.indexOfFirst { it.id == item.id }
            if (existingIdx >= 0) {
                val prev = current[existingIdx]
                current[existingIdx] = prev.copy(
                    status = item.status,
                    audioRoute = item.audioRoute.ifBlank { prev.audioRoute },
                    voicePreset = item.voicePreset ?: prev.voicePreset,
                    error = item.error ?: prev.error
                )
            } else {
                current.add(0, item)
            }
            val trimmed = current.take(MAX_LOGS)
            _callLogsFlow.value = trimmed
            saveCallLogsToDisk(trimmed)
        }
    }

    fun clearCallLogs() {
        synchronized(stateLock) {
            _callLogsFlow.value = emptyList()
            prefs.edit().remove(KEY_CALL_LOGS).apply()
        }
    }

    private fun saveCallLogsToDisk(list: List<CallLogItem>) {
        val arr = JSONArray()
        list.forEach { item ->
            arr.put(JSONObject().apply {
                put("id", item.id)
                put("phone", item.phone)
                put("simSlot", item.simSlot)
                put("status", item.status)
                put("audioRoute", item.audioRoute)
                put("voicePreset", item.voicePreset ?: "")
                put("error", item.error ?: "")
                put("timestamp", item.timestamp)
            })
        }
        prefs.edit().putString(KEY_CALL_LOGS, arr.toString()).apply()
    }

    private fun loadCallLogsFromDisk(): List<CallLogItem> {
        val raw = prefs.getString(KEY_CALL_LOGS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                CallLogItem(
                    id = obj.getString("id"),
                    phone = obj.getString("phone"),
                    simSlot = obj.optInt("simSlot", 0),
                    status = obj.getString("status"),
                    audioRoute = obj.optString("audioRoute", "Phone Audio"),
                    voicePreset = obj.optString("voicePreset").ifBlank { null },
                    error = obj.optString("error").ifBlank { null },
                    timestamp = obj.optLong("timestamp", System.currentTimeMillis())
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }
}

```

## `app/src/main/java/com/bridge/callcontrol/network/WebsiteBridgeClient.kt`

```kotlin
package com.bridge.callcontrol.network

import com.bridge.callcontrol.model.HandshakeResult
import com.bridge.callcontrol.model.WebsiteProfile
import com.bridge.callcontrol.security.CryptoKeyManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.TimeUnit

data class BridgeCommand(
    val id: String,
    val type: String, // "CALL" or "SMS"
    val phone: String,
    val message: String,
    val simSlot: Int,
    val voicePreset: String? = null
)

sealed class PollResponse {
    data class Success(val commands: List<BridgeCommand>, val latencyMs: Long) : PollResponse()
    data class AuthError(val message: String) : PollResponse()
    data class EndpointError(val message: String) : PollResponse()
    data class NetworkError(val message: String) : PollResponse()
}

object WebsiteBridgeClient {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private fun extractPath(fullUrl: String): String {
        return try {
            val uri = URI(fullUrl)
            val path = uri.rawPath.ifBlank { "/" }
            if (uri.rawQuery != null) "$path?${uri.rawQuery}" else path
        } catch (e: Exception) {
            "/"
        }
    }

    private fun buildSignedRequest(
        profile: WebsiteProfile,
        endpointPath: String,
        method: String,
        jsonBody: String? = null
    ): Request {
        val baseUrl = profile.websiteUrl.trim().trimEnd('/')
        val fullUrl = "$baseUrl$endpointPath"
        val timestamp = System.currentTimeMillis().toString()
        val bodyStr = jsonBody ?: ""
        val signPath = extractPath(fullUrl)
        val signature = CryptoKeyManager.signRequest(
            secret = profile.apiSecret,
            timestamp = timestamp,
            method = method,
            path = signPath,
            body = bodyStr
        )

        val builder = Request.Builder()
            .url(fullUrl)
            .header("Accept", "application/json")
            .header("X-API-KEY", profile.apiKey)
            .header("X-TIMESTAMP", timestamp)
            .header("X-SIGNATURE", signature)

        if (method.uppercase() == "POST") {
            builder.post(bodyStr.toRequestBody(jsonMediaType))
        } else {
            builder.get()
        }

        return builder.build()
    }

    suspend fun testHandshake(profile: WebsiteProfile): HandshakeResult = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        try {
            val body = JSONObject().apply {
                put("client", "BridgeServerAndroid")
                put("version", "2.4.0")
            }.toString()

            val request = buildSignedRequest(profile, "/api/bridge/connect", "POST", body)
            client.newCall(request).execute().use { response ->
                val latency = System.currentTimeMillis() - start
                val rawResp = response.body?.string().orEmpty()

                when {
                    response.isSuccessful -> {
                        val parsedMsg = try {
                            JSONObject(rawResp).optString("message", "Verified & Connected")
                        } catch (e: Exception) {
                            "Verified & Connected"
                        }
                        HandshakeResult(true, latency, parsedMsg)
                    }
                    response.code == 401 || response.code == 403 -> {
                        HandshakeResult(false, latency, "Invalid API Key or Secret (${response.code})")
                    }
                    response.code == 404 -> {
                        HandshakeResult(false, latency, "Route /api/bridge/connect not found (404)")
                    }
                    else -> {
                        HandshakeResult(false, latency, "Server returned HTTP ${response.code}")
                    }
                }
            }
        } catch (e: Exception) {
            val latency = System.currentTimeMillis() - start
            HandshakeResult(false, latency, e.localizedMessage ?: "Network unreachable")
        }
    }

    suspend fun pollCommands(profile: WebsiteProfile): PollResponse = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        try {
            val request = buildSignedRequest(profile, "/api/bridge/poll", "GET", null)
            client.newCall(request).execute().use { response ->
                val latency = System.currentTimeMillis() - start
                val rawBody = response.body?.string().orEmpty()

                when {
                    response.isSuccessful -> {
                        val commands = parseCommands(rawBody)
                        PollResponse.Success(commands, latency)
                    }
                    response.code == 401 || response.code == 403 -> {
                        PollResponse.AuthError("Invalid API Key / Secret")
                    }
                    response.code == 404 -> {
                        PollResponse.EndpointError("Missing /api/bridge/poll")
                    }
                    else -> {
                        PollResponse.NetworkError("HTTP ${response.code}")
                    }
                }
            }
        } catch (e: Exception) {
            PollResponse.NetworkError(e.localizedMessage ?: "Network offline")
        }
    }

    suspend fun reportStatus(
        profile: WebsiteProfile,
        commandId: String,
        type: String,
        phone: String,
        status: String,
        simSlot: Int? = null,
        audioRoute: String? = null,
        voicePreset: String? = null,
        error: String? = null
    ) = withContext(Dispatchers.IO) {
        try {
            val payload = JSONObject().apply {
                put("commandId", commandId)
                put("type", type)
                put("phone", phone)
                put("status", status)
                if (simSlot != null) put("simSlot", simSlot)
                if (audioRoute != null) put("audioRoute", audioRoute)
                if (voicePreset != null) put("voicePreset", voicePreset)
                if (error != null) put("error", error)
            }.toString()

            val request = buildSignedRequest(profile, "/api/bridge/status", "POST", payload)
            client.newCall(request).execute().close()
        } catch (_: Exception) {
        }
    }

    private fun parseCommands(rawJson: String): List<BridgeCommand> {
        if (rawJson.isBlank()) return emptyList()
        return try {
            val root = JSONObject(rawJson)
            val arr: JSONArray = root.optJSONArray("commands") ?: return emptyList()
            (0 until arr.length()).mapNotNull { i ->
                val item = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = item.optString("id").ifBlank { return@mapNotNull null }
                val type = item.optString("type").uppercase()
                val phone = item.optString("phone").trim()
                val message = item.optString("message", "")
                val simSlot = item.optInt("simSlot", 0)
                val voicePreset = item.optString("voicePreset").ifBlank { null }
                if (phone.isBlank() || (type != "CALL" && type != "SMS")) {
                    null
                } else {
                    BridgeCommand(id, type, phone, message, simSlot, voicePreset)
                }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }
}

```

## `app/src/main/java/com/bridge/callcontrol/audio/BluetoothAudioBridge.kt`

```kotlin
package com.bridge.callcontrol.audio

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.bridge.callcontrol.data.BridgeStateHolder

/**
 * Monitors Bluetooth Hands-Free Profile (HFP / SCO) connection to the user's PC
 * and routes call audio across Android 8 - 15 so PC-side voice changers
 * (Voicemod / Clownfish / Virtual Mic) feed directly into cellular SIM calls.
 */
class BluetoothAudioBridge(private val context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter? = bluetoothManager?.adapter
    private val mainHandler = Handler(Looper.getMainLooper())

    private var headsetProxy: BluetoothHeadset? = null
    private var isReceiverRegistered = false
    private var isAudioCallbackRegistered = false

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            refreshBluetoothState()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            refreshBluetoothState()
        }
    }

    private val profileListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            if (profile == BluetoothProfile.HEADSET) {
                headsetProxy = proxy as? BluetoothHeadset
                refreshBluetoothState()
            }
        }

        override fun onServiceDisconnected(profile: Int) {
            if (profile == BluetoothProfile.HEADSET) {
                headsetProxy = null
                refreshBluetoothState()
            }
        }
    }

    private val btStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED,
                BluetoothAdapter.ACTION_STATE_CHANGED,
                AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED -> {
                    refreshBluetoothState()
                }
            }
        }
    }

    fun startMonitoring() {
        if (!isAudioCallbackRegistered) {
            try {
                audioManager.registerAudioDeviceCallback(audioDeviceCallback, mainHandler)
                isAudioCallbackRegistered = true
            } catch (e: Exception) {
                Log.w("BluetoothAudioBridge", "AudioDeviceCallback warning: ${e.message}")
            }
        }

        if (!isReceiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                addAction(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED)
            }
            ContextCompat.registerReceiver(
                context,
                btStateReceiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
            isReceiverRegistered = true
        }

        try {
            if (hasBluetoothConnectPermission() && bluetoothAdapter?.isEnabled == true && headsetProxy == null) {
                bluetoothAdapter.getProfileProxy(context, profileListener, BluetoothProfile.HEADSET)
            }
        } catch (e: Exception) {
            Log.w("BluetoothAudioBridge", "Profile proxy warning: ${e.message}")
        }
        refreshBluetoothState()
    }

    fun stopMonitoring() {
        releaseCallAudioRouting()
        if (isAudioCallbackRegistered) {
            try {
                audioManager.unregisterAudioDeviceCallback(audioDeviceCallback)
            } catch (_: Exception) {
            }
            isAudioCallbackRegistered = false
        }
        if (isReceiverRegistered) {
            try {
                context.unregisterReceiver(btStateReceiver)
            } catch (_: Exception) {
            }
            isReceiverRegistered = false
        }
        try {
            headsetProxy?.let {
                bluetoothAdapter?.closeProfileProxy(BluetoothProfile.HEADSET, it)
            }
            headsetProxy = null
        } catch (_: Exception) {
        }
    }

    fun hasBluetoothConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ActivityCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun refreshBluetoothState() {
        if (bluetoothAdapter == null || !bluetoothAdapter.isEnabled) {
            BridgeStateHolder.updateBluetoothState(
                isConnected = false,
                deviceName = "Bluetooth Off",
                isScoActive = false
            )
            return
        }

        if (!hasBluetoothConnectPermission()) {
            BridgeStateHolder.updateBluetoothState(
                isConnected = false,
                deviceName = "Permission Needed",
                isScoActive = false
            )
            return
        }

        try {
            val connectedDevices: List<BluetoothDevice> = headsetProxy?.connectedDevices ?: emptyList()
            val hfpDevice = connectedDevices.firstOrNull()

            val audioOutputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            val scoDeviceInfo = audioOutputs.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
            }

            val isConnected = hfpDevice != null || scoDeviceInfo != null
            val resolvedName = when {
                hfpDevice != null -> hfpDevice.name?.ifBlank { "PC Bluetooth HFP" } ?: "PC Bluetooth HFP"
                scoDeviceInfo != null -> scoDeviceInfo.productName?.toString()?.ifBlank { "PC Audio Bridge" } ?: "PC Audio Bridge"
                else -> "No PC Connected"
            }

            val scoActive = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val commType = audioManager.communicationDevice?.type
                @Suppress("DEPRECATION")
                commType == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    commType == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                    audioManager.isBluetoothScoOn
            } else {
                @Suppress("DEPRECATION")
                audioManager.isBluetoothScoOn
            }

            BridgeStateHolder.updateBluetoothState(
                isConnected = isConnected,
                deviceName = resolvedName,
                isScoActive = scoActive
            )
        } catch (se: SecurityException) {
            BridgeStateHolder.updateBluetoothState(
                isConnected = false,
                deviceName = "Permission Needed",
                isScoActive = false
            )
        } catch (e: Exception) {
            Log.w("BluetoothAudioBridge", "Refresh error: ${e.message}")
        }
    }

    /**
     * Engages Bluetooth HFP / SCO routing across Android 8 - 15 so PC voice changer audio is used.
     */
    fun engageCallAudioRouting(autoRouteEnabled: Boolean): String {
        refreshBluetoothState()
        if (!autoRouteEnabled || !BridgeStateHolder.isBluetoothPcConnected.value) {
            return "Phone Audio"
        }

        return try {
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION

            // Modern Android 12+ Communication Device API
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val btCommDevice = audioManager.availableCommunicationDevices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
                }
                if (btCommDevice != null) {
                    audioManager.setCommunicationDevice(btCommDevice)
                }
            }

            // Legacy SCO fallback for broader OEM compatibility
            @Suppress("DEPRECATION")
            if (!audioManager.isBluetoothScoOn) {
                audioManager.startBluetoothSco()
                audioManager.isBluetoothScoOn = true
            }

            refreshBluetoothState()
            "Bluetooth HFP (${BridgeStateHolder.connectedBluetoothDevice.value})"
        } catch (e: Exception) {
            Log.w("BluetoothAudioBridge", "SCO start fallback: ${e.message}")
            "Bluetooth HFP (System Auto)"
        }
    }

    /**
     * Releases SCO / CommunicationDevice routing cleanly after call ends.
     */
    fun releaseCallAudioRouting() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.clearCommunicationDevice()
            }
            @Suppress("DEPRECATION")
            if (audioManager.isBluetoothScoOn) {
                audioManager.isBluetoothScoOn = false
                audioManager.stopBluetoothSco()
            }
            audioManager.mode = AudioManager.MODE_NORMAL
            refreshBluetoothState()
        } catch (_: Exception) {
        }
    }
}

```

## `app/src/main/java/com/bridge/callcontrol/security/CryptoKeyManager.kt`

```kotlin
package com.bridge.callcontrol.security

import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object CryptoKeyManager {
    private val secureRandom = SecureRandom()
    private const val ALPHANUM = "abcdefghijklmnopqrstuvwxyz0123456789"

    fun generateApiKey(): String {
        val sb = StringBuilder("brg_live_")
        repeat(20) {
            sb.append(ALPHANUM[secureRandom.nextInt(ALPHANUM.length)])
        }
        return sb.toString()
    }

    fun generateApiSecret(): String {
        val bytes = ByteArray(24)
        secureRandom.nextBytes(bytes)
        val hex = bytes.joinToString("") { "%02x".format(it) }
        return "sec_$hex"
    }

    fun signRequest(
        secret: String,
        timestamp: String,
        method: String,
        path: String,
        body: String = ""
    ): String {
        val payload = "$timestamp:${method.uppercase()}:$path:$body"
        val mac = Mac.getInstance("HmacSHA256")
        val keySpec = SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256")
        mac.init(keySpec)
        val rawHmac = mac.doFinal(payload.toByteArray(Charsets.UTF_8))
        return rawHmac.joinToString("") { "%02x".format(it) }
    }
}

```

## `app/src/main/java/com/bridge/callcontrol/model/BridgeModels.kt`

```kotlin
package com.bridge.callcontrol.model

enum class ConnectionStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR
}

enum class DrawerRoute(val title: String) {
    DASHBOARD("Dashboard"),
    CREDENTIALS("API Credentials"),
    SMS_HISTORY("SMS History"),
    CALL_LOGS("Call Logs"),
    SIM_GUARD("SIM & Audio Guard")
}

data class WebsiteProfile(
    val id: String,
    val label: String,
    val websiteUrl: String,
    val apiKey: String,
    val apiSecret: String,
    val createdAt: Long = System.currentTimeMillis()
)

data class SimInfoItem(
    val slotIndex: Int, // 0 = SIM 1, 1 = SIM 2
    val label: String,
    val carrierName: String,
    val number: String,
    val isInserted: Boolean
)

data class SmsLogItem(
    val id: String,
    val phone: String,
    val message: String,
    val simSlot: Int,
    val status: String, // QUEUED, SENT, DELIVERED, FAILED
    val error: String? = null,
    val timestamp: Long = System.currentTimeMillis()
)

data class CallLogItem(
    val id: String,
    val phone: String,
    val simSlot: Int,
    val status: String, // DIALING, RINGING, IN_CALL, ENDED, FAILED
    val audioRoute: String = "Phone Audio",
    val voicePreset: String? = null,
    val error: String? = null,
    val timestamp: Long = System.currentTimeMillis()
)

data class HandshakeResult(
    val success: Boolean,
    val latencyMs: Long,
    val message: String
)

```

## `app/src/main/res/drawable/ic_launcher.xml`

```xml
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <path
        android:fillColor="#070B14"
        android:pathData="M0,0h108v108h-108z" />
    <path
        android:fillColor="#10B981"
        android:pathData="M58,24L34,58h18l-4,26l24,-34H54L58,24z" />
</vector>

```

## `app/src/main/res/values/strings.xml`

```xml
<resources>
    <string name="app_name">Bridge Server</string>
</resources>

```

## `app/src/main/res/values/themes.xml`

```xml
<resources>
    <style name="Theme.CallSmsBridge" parent="android:Theme.Material.NoActionBar">
        <item name="android:statusBarColor">#070B14</item>
        <item name="android:navigationBarColor">#070B14</item>
    </style>
</resources>

```

## `gradle/wrapper/gradle-wrapper.properties`

```properties
distributionBase=GRADLE_USER_HOME
distributionPath=wrapper/dists
distributionUrl=https\://services.gradle.org/distributions/gradle-8.7-bin.zip
networkTimeout=10000
validateDistributionUrl=true
zipStoreBase=GRADLE_USER_HOME
zipStorePath=wrapper/dists

```

## `.github/workflows/build-apk.yml`

```yaml
name: Build Android APK

on:
  push:
    branches: [ main, master ]
  workflow_dispatch:

jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - name: Checkout Code
        uses: actions/checkout@v4

      - name: Set up JDK 17
        uses: actions/setup-java@v4
        with:
          java-version: '17'
          distribution: 'temurin'

      - name: Setup Gradle
        uses: gradle/actions/setup-gradle@v4
        with:
          gradle-version: '8.7'

      - name: Build Debug APK
        run: gradle assembleDebug --no-daemon

      - name: Upload APK Artifact
        uses: actions/upload-artifact@v4
        with:
          name: CallSmsBridge-v2.4-APK
          path: app/build/outputs/apk/debug/app-debug.apk

```

## `pc-bluetooth-recorder/pc_bluetooth_call_recorder.py`

```python
import os
import sys
import time
import hmac
import wave
import hashlib
import threading
from datetime import datetime
from pathlib import Path
from typing import Optional, Dict, Any, List

import numpy as np
import requests
import soundcard as sc

# ==============================================================================
# CONFIGURATION (Matches Bridge Server v2.4 API Credentials)
# ==============================================================================
WEBSITE_URL = os.getenv("BRIDGE_WEBSITE_URL", "https://yourwebsite.com").rstrip("/")
API_KEY = os.getenv("BRIDGE_API_KEY", "brg_live_your_generated_key_here")
API_SECRET = os.getenv("BRIDGE_API_SECRET", "sec_your_generated_secret_here")

RECORDINGS_DIR = Path("./call_recordings")
SAMPLE_RATE = 44100        # Standard Windows WASAPI rate to prevent Bluetooth HFP mismatch
BLOCK_SIZE = 2048          # Audio frames per buffer chunk
POLL_INTERVAL_SEC = 1.5    # How often PC checks website for active IN_CALL state
MAX_CALL_SECONDS = 3600    # Safety cap (1 hour) to prevent runaway disk usage


def validate_config() -> None:
    """Validates required API credentials before starting the background service."""
    if not WEBSITE_URL.startswith(("http://", "https://")):
        raise ValueError("Invalid BRIDGE_WEBSITE_URL. Must start with http:// or https://")
    if not API_KEY or "your_generated_key" in API_KEY:
        raise ValueError("Please set your actual BRIDGE_API_KEY from the mobile app.")
    if not API_SECRET or "your_generated_secret" in API_SECRET:
        raise ValueError("Please set your actual BRIDGE_API_SECRET from the mobile app.")
    RECORDINGS_DIR.mkdir(parents=True, exist_ok=True)


def generate_hmac_headers(method: str, path: str, sign_body: str = "") -> Dict[str, str]:
    """Generates X-API-KEY, X-TIMESTAMP, and HMAC-SHA256 X-SIGNATURE headers."""
    timestamp = str(int(time.time() * 1000))
    payload = f"{timestamp}:{method.upper()}:{path}:{sign_body}"
    signature = hmac.new(
        API_SECRET.encode("utf-8"),
        payload.encode("utf-8"),
        hashlib.sha256,
    ).hexdigest()

    return {
        "Accept": "application/json",
        "X-API-KEY": API_KEY,
        "X-TIMESTAMP": timestamp,
        "X-SIGNATURE": signature,
    }


def find_bluetooth_loopback_mic():
    """
    Finds the Windows WASAPI loopback device for the Bluetooth Hands-Free speaker
    (captures incoming customer voice). Falls back to default speaker loopback.
    """
    all_loopbacks = sc.all_microphones(include_loopback=True)
    bt_keywords = ("hands-free", "headset", "bluetooth", "hfp", "ag audio")

    for device in all_loopbacks:
        name_lower = device.name.lower()
        if any(keyword in name_lower for keyword in bt_keywords):
            return device

    default_speaker = sc.default_speaker()
    return sc.get_microphone(id=str(default_speaker.id), include_loopback=True)


class DualStreamCallRecorder:
    """
    Captures two audio streams simultaneously during an active call:
      - Left Channel:  Agent Voice (Default Communication Mic / Voicemod / Clownfish)
      - Right Channel: Customer Voice (Bluetooth HFP Speaker Loopback)
    """

    def __init__(self) -> None:
        self._stop_event = threading.Event()
        self._threads: List[threading.Thread] = []
        self._mic_chunks: List[np.ndarray] = []
        self._spk_chunks: List[np.ndarray] = []
        self._lock = threading.Lock()
        self.is_recording = False
        self.current_call: Optional[Dict[str, Any]] = None
        self.started_at: float = 0.0

    def start(self, call_meta: Dict[str, Any]) -> None:
        if self.is_recording:
            return

        self._stop_event.clear()
        self._mic_chunks = []
        self._spk_chunks = []
        self.current_call = call_meta
        self.started_at = time.time()
        self.is_recording = True

        mic_thread = threading.Thread(target=self._capture_agent_mic, daemon=True)
        spk_thread = threading.Thread(target=self._capture_customer_loopback, daemon=True)
        self._threads = [mic_thread, spk_thread]

        mic_thread.start()
        spk_thread.start()
        print(f"[REC START] Call ID: {call_meta.get('commandId')} | Phone: {call_meta.get('phone')}")

    def _capture_agent_mic(self) -> None:
        try:
            agent_mic = sc.default_microphone()
            with agent_mic.recorder(samplerate=SAMPLE_RATE, channels=1, blocksize=BLOCK_SIZE) as rec:
                while not self._stop_event.is_set():
                    if time.time() - self.started_at > MAX_CALL_SECONDS:
                        break
                    data = rec.record(numframes=BLOCK_SIZE)
                    with self._lock:
                        self._mic_chunks.append(data[:, 0].copy())
        except Exception as exc:
            print(f"[WARN] Agent microphone capture interrupted: {exc}")

    def _capture_customer_loopback(self) -> None:
        try:
            bt_loopback = find_bluetooth_loopback_mic()
            with bt_loopback.recorder(samplerate=SAMPLE_RATE, channels=1, blocksize=BLOCK_SIZE) as rec:
                while not self._stop_event.is_set():
                    if time.time() - self.started_at > MAX_CALL_SECONDS:
                        break
                    data = rec.record(numframes=BLOCK_SIZE)
                    with self._lock:
                        self._spk_chunks.append(data[:, 0].copy())
        except Exception as exc:
            print(f"[WARN] Bluetooth loopback capture interrupted: {exc}")

    def stop_and_save(self) -> Optional[Path]:
        if not self.is_recording or not self.current_call:
            return None

        self._stop_event.set()
        for t in self._threads:
            t.join(timeout=2.0)

        self.is_recording = False
        duration_sec = round(time.time() - self.started_at, 2)

        with self._lock:
            mic_audio = np.concatenate(self._mic_chunks) if self._mic_chunks else np.array([], dtype=np.float32)
            spk_audio = np.concatenate(self._spk_chunks) if self._spk_chunks else np.array([], dtype=np.float32)

        max_len = max(len(mic_audio), len(spk_audio))
        if max_len == 0:
            print("[WARN] Empty audio buffer; skipping file save.")
            return None

        if len(mic_audio) < max_len:
            mic_audio = np.pad(mic_audio, (0, max_len - len(mic_audio)), mode="constant")
        if len(spk_audio) < max_len:
            spk_audio = np.pad(spk_audio, (0, max_len - len(spk_audio)), mode="constant")

        stereo_float = np.column_stack((mic_audio, spk_audio))
        stereo_int16 = np.clip(stereo_float * 32767.0, -32768, 32767).astype(np.int16)

        cmd_id = self.current_call.get("commandId", "unknown")
        safe_phone = "".join(c for c in str(self.current_call.get("phone", "call")) if c.isalnum())
        timestamp_str = datetime.now().strftime("%Y%m%d_%H%M%S")
        output_path = RECORDINGS_DIR / f"{timestamp_str}_{safe_phone}_{cmd_id}.wav"

        with wave.open(str(output_path), "wb") as wf:
            wf.setnchannels(2)
            wf.setsampwidth(2)
            wf.setframerate(SAMPLE_RATE)
            wf.writeframes(stereo_int16.tobytes())

        print(f"[REC SAVED] {output_path.name} ({duration_sec}s)")
        return output_path


def fetch_active_call() -> Optional[Dict[str, Any]]:
    path = "/api/bridge/active-call"
    headers = generate_hmac_headers("GET", path, "")
    try:
        resp = requests.get(f"{WEBSITE_URL}{path}", headers=headers, timeout=8)
        if resp.status_code == 200:
            return resp.json().get("activeCall")
        if resp.status_code in (401, 403):
            print("[AUTH ERROR] Website rejected API Key or Secret.")
    except requests.RequestException as exc:
        print(f"[NET WARN] Poll failed: {exc}")
    return None


def upload_recording_with_retry(file_path: Path, call_meta: Dict[str, Any], duration_sec: float) -> bool:
    path = "/api/bridge/recording"
    command_id = str(call_meta.get("commandId", ""))
    phone = str(call_meta.get("phone", ""))
    voice_preset = str(call_meta.get("voicePreset") or "")

    for attempt in range(1, 4):
        try:
            headers = generate_hmac_headers("POST", path, command_id)
            with open(file_path, "rb") as audio_file:
                files = {"audio": (file_path.name, audio_file, "audio/wav")}
                data = {
                    "commandId": command_id,
                    "phone": phone,
                    "voicePreset": voice_preset,
                    "durationSec": str(duration_sec),
                }
                resp = requests.post(
                    f"{WEBSITE_URL}{path}",
                    headers=headers,
                    files=files,
                    data=data,
                    timeout=30,
                )
            if resp.status_code in (200, 201):
                print(f"[UPLOAD OK] Synced {file_path.name} to website.")
                return True
            print(f"[UPLOAD WARN] Attempt {attempt} returned HTTP {resp.status_code}")
        except requests.RequestException as exc:
            print(f"[UPLOAD WARN] Attempt {attempt} network error: {exc}")
        time.sleep(2 * attempt)

    print(f"[UPLOAD FAILED] Kept local backup at {file_path}")
    return False


def run_bridge_recorder_loop() -> None:
    validate_config()
    recorder = DualStreamCallRecorder()
    active_meta: Optional[Dict[str, Any]] = None

    print("==========================================================")
    print(" PC Bluetooth Call Recorder & Website Sync Active")
    print(f" Target Website : {WEBSITE_URL}")
    print(f" Local Backup   : {RECORDINGS_DIR.resolve()}")
    print("==========================================================")

    try:
        while True:
            remote_call = fetch_active_call()

            if remote_call and remote_call.get("status") == "IN_CALL":
                if not recorder.is_recording:
                    active_meta = remote_call
                    recorder.start(remote_call)
            elif recorder.is_recording:
                call_duration = round(time.time() - recorder.started_at, 2)
                saved_file = recorder.stop_and_save()
                if saved_file and active_meta:
                    upload_recording_with_retry(saved_file, active_meta, call_duration)
                active_meta = None

            time.sleep(POLL_INTERVAL_SEC)

    except KeyboardInterrupt:
        print("\n[SHUTDOWN] Stopping recorder cleanly...")
        if recorder.is_recording:
            recorder.stop_and_save()
        sys.exit(0)


if __name__ == "__main__":
    run_bridge_recorder_loop()

```

## `pc-bluetooth-recorder/requirements.txt`

```text
soundcard>=0.4.3
numpy>=1.26.0
requests>=2.31.0

```

## `pc-bluetooth-recorder/start_recorder.bat`

```bat
@echo off
title Bridge Server - PC Bluetooth Call Recorder
if not exist "call_recordings" mkdir "call_recordings"
python pc_bluetooth_call_recorder.py
pause

```

