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
            val isLastPart = intent.getBooleanExtra("isLastPart", true)

            when (intent.action) {
                actionSmsSent -> {
                    if (resultCode == Activity.RESULT_OK) {
                        if (isLastPart) {
                            updateAndReport(smsId, phone, message, simSlot, "SENT", null)
                        }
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

            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

            for (i in messageParts.indices) {
                val isLastPart = (i == messageParts.lastIndex)
                val sentIntent = Intent(actionSmsSent).apply {
                    setPackage(context.packageName)
                    putExtra("smsId", smsId)
                    putExtra("phone", phoneNumber)
                    putExtra("message", message)
                    putExtra("simSlot", simSlot)
                    putExtra("isLastPart", isLastPart)
                }
                sentIntents.add(PendingIntent.getBroadcast(context, smsId.hashCode() + i, sentIntent, flags))

                if (isLastPart) {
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
