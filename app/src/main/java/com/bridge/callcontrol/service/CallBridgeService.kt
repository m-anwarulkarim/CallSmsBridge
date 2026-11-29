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
import android.view.KeyEvent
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
    private var telephonyCallback: TelephonyCallback? = null
    @Suppress("DEPRECATION")
    private var phoneStateListener: PhoneStateListener? = null

    private val processedCommandIds = LinkedHashSet<String>()
    private val callStateLock = Any()

    @Volatile private var activeCallId: String = ""
    @Volatile private var activeCustomerPhone: String = ""
    @Volatile private var activeCallSimSlot: Int = 0
    @Volatile private var activeCallAudioRoute: String = "Phone Audio"
    @Volatile private var activeCallVoicePreset: String? = null
    @Volatile private var hasCallReachedActiveOrRinging: Boolean = false
    @Volatile private var callInitiatedAtMs: Long = 0L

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
                bluetoothBridge.releaseCallAudioRouting()
                BridgeStateHolder.updateConnection(ConnectionStatus.DISCONNECTED, "Disconnected by user")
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

        val disconnectIntent = Intent(this, CallBridgeService::class.java).apply {
            action = ACTION_STOP
        }
        val disconnectPendingIntent = PendingIntent.getService(
            this,
            1,
            disconnectIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Bridge Server Active")
            .setContentText("Connected to Website gateway & Bluetooth")
            .setSmallIcon(android.R.drawable.sym_action_call)
            .setContentIntent(openAppIntent)
            .addAction(
                android.R.drawable.ic_menu_manage,
                "Manage",
                openAppIntent
            )
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Disconnect",
                disconnectPendingIntent
            )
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
        synchronized(callStateLock) {
            bluetoothBridge.releaseCallAudioRouting()
            activeCustomerPhone = ""
            activeCallId = ""
            activeCallVoicePreset = null
            hasCallReachedActiveOrRinging = false
            callInitiatedAtMs = 0L
            BridgeStateHolder.updateActiveVoicePreset(null)
        }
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
                                "HANGUP" -> hangUpOngoingCall(cmd.id)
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

    private fun hangUpOngoingCall(commandId: String) {
        var endedViaTelecom = false
        try {
            val telecomManager = getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED) {
                    endedViaTelecom = telecomManager?.endCall() == true
                }
            }
        } catch (e: Exception) {
            Log.w("CallBridgeService", "telecom endCall: ${e.message}")
        }

        // Reflection fallback for legacy Android or custom OEM telephony
        if (!endedViaTelecom) {
            try {
                val telephonyClass = Class.forName(telephonyManager.javaClass.name)
                val method = telephonyClass.getDeclaredMethod("getITelephony")
                method.isAccessible = true
                val iTelephony = method.invoke(telephonyManager)
                val iTelephonyClass = Class.forName(iTelephony.javaClass.name)
                val endCallMethod = iTelephonyClass.getDeclaredMethod("endCall")
                endCallMethod.invoke(iTelephony)
            } catch (_: Exception) {
            }

            // Universal Headset Hook Simulation (Simulates clicking wired/BT headset button to hangup)
            try {
                val audioManager = getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
                audioManager?.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_HEADSETHOOK))
                audioManager?.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_HEADSETHOOK))
            } catch (_: Exception) {
            }
        }

        val targetCallId = activeCallId.ifBlank { commandId }
        val targetPhone = activeCustomerPhone
        val targetSlot = activeCallSimSlot
        val targetRoute = activeCallAudioRoute
        val targetPreset = activeCallVoicePreset

        clearActiveCallState()

        if (targetPhone.isNotBlank()) {
            recordAndReportCall(
                callId = targetCallId,
                phone = targetPhone,
                simSlot = targetSlot,
                status = "ENDED",
                audioRoute = targetRoute,
                voicePreset = targetPreset,
                error = "অ্যাডমিন ওয়েবসাইট থেকে কল কেটে দিয়েছেন"
            )
        }
    }

    private fun ensureCallStateObserverRegistered() {
        if (isCallObserverRegistered) return
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            return
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val callback = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                    override fun onCallStateChanged(state: Int) {
                        handleCallStateUpdate(state)
                    }
                }
                telephonyManager.registerTelephonyCallback(mainExecutor, callback)
                telephonyCallback = callback
            } else {
                @Suppress("DEPRECATION")
                val listener = object : PhoneStateListener() {
                    @Deprecated("Deprecated in Java")
                    override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                        handleCallStateUpdate(state)
                    }
                }
                @Suppress("DEPRECATION")
                telephonyManager.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
                phoneStateListener = listener
            }
            isCallObserverRegistered = true
        } catch (e: Exception) {
            Log.e("CallBridgeService", "Failed to register call observer: ${e.message}")
        }
    }

    private fun unregisterCallStateObserver() {
        if (!isCallObserverRegistered) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                telephonyCallback?.let { telephonyManager.unregisterTelephonyCallback(it) }
                telephonyCallback = null
            } else {
                @Suppress("DEPRECATION")
                phoneStateListener?.let { telephonyManager.listen(it, PhoneStateListener.LISTEN_NONE) }
                phoneStateListener = null
            }
        } catch (e: Exception) {
            Log.w("CallBridgeService", "Failed to unregister call observer: ${e.message}")
        } finally {
            isCallObserverRegistered = false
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
        unregisterCallStateObserver()
        smsHelper.unregisterReceivers()
        bluetoothBridge.stopMonitoring()
        pollingJob?.cancel()
        serviceScope.cancel()
        BridgeStateHolder.setServiceRunning(false)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
