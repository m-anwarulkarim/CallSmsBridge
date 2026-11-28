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
