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
