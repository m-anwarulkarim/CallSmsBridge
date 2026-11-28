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
