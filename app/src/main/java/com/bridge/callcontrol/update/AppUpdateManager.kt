package com.bridge.callcontrol.update

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

data class UpdateInfo(
    val versionName: String,
    val versionCode: Int,
    val downloadUrl: String,
    val changelog: String,
    val forceUpdate: Boolean = false
)

object AppUpdateManager {
    private const val TAG = "AppUpdateManager"
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    val availableUpdate = MutableStateFlow<UpdateInfo?>(null)
    val isDownloading = MutableStateFlow(false)
    val downloadProgress = MutableStateFlow(0) // 0 - 100

    fun getCurrentVersionCode(context: Context): Int {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode.toInt()
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0).versionCode
            }
        } catch (_: Exception) {
            7
        }
    }

    fun getCurrentVersionName(context: Context): String {
        return try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "2.4.0"
        } catch (_: Exception) {
            "2.4.0"
        }
    }

    fun checkForUpdate(context: Context, websiteUrl: String, scope: CoroutineScope) {
        if (websiteUrl.isBlank()) return
        scope.launch(Dispatchers.IO) {
            try {
                val baseUrl = websiteUrl.trim().trimEnd('/')
                val url = "$baseUrl/api/bridge/version"
                val request = Request.Builder().url(url).build()
                client.newCall(request).execute().use { response ->
                    if (response.isSuccessful) {
                        val body = response.body?.string().orEmpty()
                        val json = JSONObject(body)
                        if (json.optBoolean("success", false)) {
                            val serverCode = json.optInt("versionCode", 0)
                            val currentCode = getCurrentVersionCode(context)
                            if (serverCode > currentCode) {
                                val info = UpdateInfo(
                                    versionName = json.optString("versionName", "New"),
                                    versionCode = serverCode,
                                    downloadUrl = json.optString("downloadUrl", ""),
                                    changelog = json.optString("changelog", "New improvements and fixes"),
                                    forceUpdate = json.optBoolean("forceUpdate", false)
                                )
                                availableUpdate.value = info
                            } else {
                                availableUpdate.value = null
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Update check failed: ${e.message}")
            }
        }
    }

    fun startDownloadAndInstall(context: Context, updateInfo: UpdateInfo) {
        val downloadUrl = updateInfo.downloadUrl.ifBlank { return }
        val fileName = "CallSmsBridge-v${updateInfo.versionName}.apk"

        val destinationDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: context.filesDir
        val targetFile = File(destinationDir, fileName)
        if (targetFile.exists()) {
            targetFile.delete()
        }

        try {
            val downloadManager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val uri = Uri.parse(downloadUrl)

            val request = DownloadManager.Request(uri).apply {
                setTitle("CallSmsBridge Update (v${updateInfo.versionName})")
                setDescription("Downloading latest update...")
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationUri(Uri.fromFile(targetFile))
                setAllowedOverMetered(true)
                setAllowedOverRoaming(true)
            }

            val downloadId = downloadManager.enqueue(request)
            isDownloading.value = true
            Toast.makeText(context, "আপডেট ডাউনলোড শুরু হয়েছে...", Toast.LENGTH_SHORT).show()

            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    val id = intent?.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
                    if (id == downloadId) {
                        isDownloading.value = false
                        try {
                            ctx?.unregisterReceiver(this)
                        } catch (_: Exception) {}

                        if (targetFile.exists()) {
                            installApk(context, targetFile)
                        } else {
                            Toast.makeText(context, "ডাউনলোড ফাইল পাওয়া যায়নি", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(
                    receiver,
                    IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
                    Context.RECEIVER_EXPORTED
                )
            } else {
                context.registerReceiver(
                    receiver,
                    IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
                )
            }
        } catch (e: Exception) {
            isDownloading.value = false
            Log.e(TAG, "DownloadManager error: ${e.message}", e)
            // Fallback: open in browser
            try {
                val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse(downloadUrl)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(browserIntent)
            } catch (_: Exception) {}
        }
    }

    fun installApk(context: Context, file: File) {
        try {
            // Android 8+ Check unknown app install permission
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (!context.packageManager.canRequestPackageInstalls()) {
                    Toast.makeText(context, "অনুগ্রহ করে অ্যাপ ইনস্টল করার পারমিশন দিন", Toast.LENGTH_LONG).show()
                    val permissionIntent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                        data = Uri.parse("package:${context.packageName}")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(permissionIntent)
                    return
                }
            }

            val apkUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.provider",
                file
            )

            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }

            context.startActivity(installIntent)
        } catch (e: Exception) {
            Log.e(TAG, "Install error: ${e.message}", e)
            Toast.makeText(context, "ইনস্টল করতে সমস্যা: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }
}
