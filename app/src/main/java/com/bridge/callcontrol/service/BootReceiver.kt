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
