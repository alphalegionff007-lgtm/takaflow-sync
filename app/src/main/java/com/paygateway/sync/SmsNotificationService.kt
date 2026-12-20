package com.paygateway.sync

import android.app.Notification
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class SmsNotificationService : NotificationListenerService() {

    companion object {
        const val PREFS_NAME = "PaySyncPrefs"
        const val KEY_API_URL = "api_url"
        const val KEY_APP_KEY = "app_sync_key"
        const val KEY_LOGS = "sync_logs"

        private val executor = Executors.newSingleThreadExecutor()
        private val recentHashes = LinkedHashSet<Int>()

        fun appendLog(context: Context, entry: String) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val time = SimpleDateFormat("hh:mm:ss a", Locale.getDefault()).format(Date())
            val oldLogs = prefs.getString(KEY_LOGS, "") ?: ""
            val lines = ("[$time] $entry\n$oldLogs").split("\n").take(30)
            prefs.edit().putString(KEY_LOGS, lines.joinToString("\n").trim()).apply()
        }

        fun sendToServer(
            context: Context,
            sender: String,
            rawMessage: String,
            onResult: ((Boolean, String) -> Unit)? = null
        ) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val apiUrl = prefs.getString(KEY_API_URL, "")?.trim() ?: ""
            val appKey = prefs.getString(KEY_APP_KEY, "")?.trim() ?: ""

            if (apiUrl.isEmpty() || appKey.isEmpty()) {
                appendLog(context, "Skipped: API URL or App Sync Key not set")
                onResult?.invoke(false, "আগে QR স্ক্যান অথবা URL ও App Sync Key সেভ করুন")
                return
            }

            executor.execute {
                var attempt = 0
                var success = false
                var lastMsg = "Unknown error"

                while (attempt < 2 && !success) {
                    attempt++
                    var conn: HttpURLConnection? = null
                    try {
                        val url = URL(apiUrl)
                        conn = (url.openConnection() as HttpURLConnection).apply {
                            requestMethod = "POST"
                            connectTimeout = 15000
                            readTimeout = 15000
                            doOutput = true
                            setRequestProperty("Content-Type", "application/json")
                            setRequestProperty("X-APP-KEY", appKey)
                        }

                        val payload = JSONObject().apply {
                            put("sender", sender)
                            put("raw_message", rawMessage)
                        }

                        OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                            writer.write(payload.toString())
                            writer.flush()
                        }

                        val code = conn.responseCode
                        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                        val responseText = stream?.bufferedReader()?.use { it.readText() } ?: ""

                        if (code in 200..299) {
                            success = true
                            lastMsg = "Synced ($code): $sender"
                        } else {
                            lastMsg = "Server Error ($code): ${responseText.take(100)}"
                        }
                    } catch (e: Exception) {
                        lastMsg = "Network Error: ${e.message}"
                    } finally {
                        conn?.disconnect()
                    }

                    if (!success && attempt < 2) {
                        try { Thread.sleep(3000) } catch (_: InterruptedException) {}
                    }
                }

                appendLog(context, lastMsg)
                onResult?.invoke(success, lastMsg)
            }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val extras = sbn?.notification?.extras ?: return

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim() ?: ""
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim()
        val normalText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim()
        val message = if (!bigText.isNullOrEmpty()) bigText else (normalText ?: "")

        if (message.isEmpty()) return

        val combined = "$title $message".lowercase(Locale.getDefault())

        val hasTrxId = combined.contains("trxid") || combined.contains("txnid")
        if (!hasTrxId) return

        val detectedSender = when {
            combined.contains("bkash") -> "bKash"
            combined.contains("nagad") -> "Nagad"
            combined.contains("16216") || combined.contains("rocket") -> "16216"
            combined.contains("upay") -> "Upay"
            else -> return
        }

        val hash = "$detectedSender|$message".hashCode()
        synchronized(recentHashes) {
            if (recentHashes.contains(hash)) return
            recentHashes.add(hash)
            if (recentHashes.size > 50) {
                recentHashes.remove(recentHashes.first())
            }
        }

        sendToServer(applicationContext, detectedSender, message)
    }
}
