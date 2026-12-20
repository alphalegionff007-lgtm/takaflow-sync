package com.paygateway.sync

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var statusBadge: TextView
    private lateinit var apiUrlInput: EditText
    private lateinit var appKeyInput: EditText
    private lateinit var logView: TextView

    private val qrScannerLauncher = registerForActivityResult(ScanContract()) { result ->
        val raw = result.contents
        if (raw.isNullOrBlank()) {
            Toast.makeText(this, "QR স্ক্যান বাতিল করা হয়েছে", Toast.LENGTH_SHORT).show()
        } else {
            applyPairingPayload(raw, "QR Code")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "TakaFlow Sync — MFS Auto Forwarder"

        val prefs = getSharedPreferences(SmsNotificationService.PREFS_NAME, Context.MODE_PRIVATE)

        val scrollView = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#F3F4F6"))
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18.dp(), 18.dp(), 18.dp(), 28.dp())
        }

        // Status Banner
        statusBadge = TextView(this).apply {
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setPadding(16.dp(), 14.dp(), 16.dp(), 14.dp())
        }
        root.addView(statusBadge, marginParams(0, 0, 0, 14))

        // Instant Pairing Card (QR Code + Pairing JSON)
        val pairingCard = createCard()
        pairingCard.addView(createLabel("Instant Connect (সবচেয়ে সহজ উপায়)"))

        pairingCard.addView(createButton("Scan Dashboard QR Code", "#059669") {
            val options = ScanOptions().apply {
                setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                setPrompt("ড্যাশবোর্ডের Android Sync QR কোড স্ক্যান করুন")
                setBeepEnabled(true)
                setOrientationLocked(true)
            }
            qrScannerLauncher.launch(options)
        }, marginParams(0, 10, 0, 8))

        pairingCard.addView(createButton("Paste Pairing JSON from Clipboard", "#0D9488") {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clipText = clipboard.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()?.trim()
            if (clipText.isNullOrEmpty()) {
                Toast.makeText(this, "Clipboard খালি! আগে ড্যাশবোর্ড থেকে Copy Pairing JSON করুন", Toast.LENGTH_LONG).show()
            } else {
                applyPairingPayload(clipText, "Pairing JSON")
            }
        })
        root.addView(pairingCard, marginParams(0, 0, 0, 14))

        // Manual Configuration Card
        val configCard = createCard()
        configCard.addView(createLabel("Manual Configuration"))

        configCard.addView(createSubLabel("1. API Sync Endpoint URL (ওয়েবসাইটের লিংক)"), marginParams(0, 8, 0, 2))
        apiUrlInput = createInput("https://takaflow.pages.dev/api/v1/app/sync-sms").apply {
            setText(prefs.getString(SmsNotificationService.KEY_API_URL, ""))
        }
        configCard.addView(apiUrlInput, marginParams(0, 2, 0, 10))

        configCard.addView(createSubLabel("2. Android App Sync Key (sk_app_... দিয়ে শুরু)"), marginParams(0, 2, 0, 2))
        appKeyInput = createInput("sk_app_xxxxxxxx").apply {
            setText(prefs.getString(SmsNotificationService.KEY_APP_KEY, ""))
        }
        configCard.addView(appKeyInput, marginParams(0, 2, 0, 12))

        val saveBtn = createButton("Save Manual Configuration", "#111827") {
            var url = apiUrlInput.text.toString().trim()
            val key = appKeyInput.text.toString().trim()

            if (url.startsWith("pk_live_") || url.startsWith("pk_test_") || url.startsWith("sk_app_")) {
                Toast.makeText(this, "১ম বক্সে API Key না, https://.../api/v1/app/sync-sms URL দিন!", Toast.LENGTH_LONG).show()
                return@createButton
            }
            if (!url.startsWith("https://")) {
                Toast.makeText(this, "সঠিক https:// Endpoint URL দিন", Toast.LENGTH_SHORT).show()
                return@createButton
            }
            url = normalizeSyncUrl(url)

            if (key.isEmpty()) {
                Toast.makeText(this, "Android App Sync Key (sk_app_...) দিন", Toast.LENGTH_SHORT).show()
                return@createButton
            }
            if (key.startsWith("pk_live_") || key.startsWith("pk_test_")) {
                Toast.makeText(this, "এখানে Live API Key (pk_live_) না, App Sync Key (sk_app_...) দিন!", Toast.LENGTH_LONG).show()
                return@createButton
            }

            apiUrlInput.setText(url)
            prefs.edit()
                .putString(SmsNotificationService.KEY_API_URL, url)
                .putString(SmsNotificationService.KEY_APP_KEY, key)
                .apply()
            SmsNotificationService.appendLog(this, "Saved manually")
            refreshUI()
            Toast.makeText(this, "কনফিগারেশন সেভ হয়েছে!", Toast.LENGTH_SHORT).show()
        }
        configCard.addView(saveBtn)
        root.addView(configCard, marginParams(0, 0, 0, 14))

        // Permissions & Testing Card
        val permCard = createCard()
        permCard.addView(createLabel("Permissions & Live Connection Test"))

        permCard.addView(createButton("1. Enable Notification Access", "#2563EB") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }, marginParams(0, 8, 0, 8))

        permCard.addView(createButton("2. Android 13+ Restricted Settings Fix", "#4B5563") {
            Toast.makeText(this, "ওপরে ডানদিকে 3-dot মেনু থেকে Allow restricted settings অন করুন", Toast.LENGTH_LONG).show()
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        }, marginParams(0, 0, 0, 8))

        permCard.addView(createButton("3. Disable Battery Restriction", "#D97706") {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            } else {
                Toast.makeText(this, "Battery Optimization আগেই বন্ধ করা আছে", Toast.LENGTH_SHORT).show()
            }
        }, marginParams(0, 0, 0, 8))

        permCard.addView(createButton("Send Test bKash Sync to Server", "#10B981") {
            val fakeTrx = "TEST" + (100000..999999).random()
            val sampleMsg = "You have received Tk 10.00 from 01700000000. Ref Test. Fee Tk 0.00. Balance Tk 100.00. TrxID $fakeTrx"
            Toast.makeText(this, "সার্ভারে টেস্ট সিঙ্ক পাঠানো হচ্ছে...", Toast.LENGTH_SHORT).show()
            SmsNotificationService.sendToServer(this, "bKash", sampleMsg) { ok, msg ->
                runOnUiThread {
                    refreshUI()
                    Toast.makeText(this, if (ok) "কানেকশন সফল! $msg" else "ব্যর্থ: $msg", Toast.LENGTH_LONG).show()
                }
            }
        })
        root.addView(permCard, marginParams(0, 0, 0, 14))

        // Live Logs Card
        val logCard = createCard()
        logCard.addView(createLabel("Recent Sync Logs"))
        logView = TextView(this).apply {
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#374151"))
            setPadding(0, 8.dp(), 0, 0)
        }
        logCard.addView(logView)
        root.addView(logCard)

        scrollView.addView(root)
        setContentView(scrollView)
    }

    override fun onResume() {
        super.onResume()
        refreshUI()
    }

    private fun normalizeSyncUrl(rawUrl: String): String {
        val clean = rawUrl.trim().trimEnd('/')
        return if (clean.contains("/api/")) clean else "$clean/api/v1/app/sync-sms"
    }

    private fun applyPairingPayload(raw: String, source: String) {
        try {
            val json = JSONObject(raw.trim())

            val urlKeys = listOf("apiUrl", "api_url", "endpoint", "endpointUrl", "endpoint_url", "syncUrl", "sync_url", "url", "baseUrl", "base_url")
            val keyKeys = listOf("appSyncKey", "app_sync_key", "appKey", "app_key", "syncKey", "sync_key", "xAppKey", "x_app_key", "key")

            var foundUrl = ""
            for (k in urlKeys) {
                val v = json.optString(k, "").trim()
                if (v.isNotEmpty()) {
                    foundUrl = v
                    break
                }
            }

            var foundKey = ""
            for (k in keyKeys) {
                val v = json.optString(k, "").trim()
                if (v.isNotEmpty()) {
                    foundKey = v
                    break
                }
            }

            if (foundUrl.isEmpty() || foundKey.isEmpty()) {
                Toast.makeText(this, "সঠিক Pairing ডাটা পাওয়া যায়নি (URL বা App Sync Key মিসিং)", Toast.LENGTH_LONG).show()
                return
            }

            val finalUrl = normalizeSyncUrl(foundUrl)
            val prefs = getSharedPreferences(SmsNotificationService.PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit()
                .putString(SmsNotificationService.KEY_API_URL, finalUrl)
                .putString(SmsNotificationService.KEY_APP_KEY, foundKey)
                .apply()

            apiUrlInput.setText(finalUrl)
            appKeyInput.setText(foundKey)
            SmsNotificationService.appendLog(this, "Connected via $source")
            refreshUI()
            Toast.makeText(this, "$source দিয়ে সফলভাবে কানেক্ট হয়েছে!", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "ভ্যালিড Pairing JSON/QR কোড নয়", Toast.LENGTH_LONG).show()
        }
    }

    private fun refreshUI() {
        val enabledListeners = Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: ""
        val isGranted = enabledListeners.contains(packageName)

        val prefs = getSharedPreferences(SmsNotificationService.PREFS_NAME, Context.MODE_PRIVATE)
        val hasConfig = !prefs.getString(SmsNotificationService.KEY_API_URL, "").isNullOrBlank() &&
                        !prefs.getString(SmsNotificationService.KEY_APP_KEY, "").isNullOrBlank()

        statusBadge.text = when {
            isGranted && hasConfig -> "ACTIVE & CONNECTED — অটো-সিঙ্ক চালু আছে"
            !hasConfig -> "NOT PAIRED — ড্যাশবোর্ডের QR কোড স্ক্যান করুন"
            else -> "PERMISSION NEEDED — নিচে থেকে Notification Access চালু করুন"
        }
        statusBadge.setTextColor(Color.WHITE)
        statusBadge.background = GradientDrawable().apply {
            cornerRadius = 12.dp().toFloat()
            setColor(Color.parseColor(if (isGranted && hasConfig) "#059669" else "#DC2626"))
        }

        val logs = prefs.getString(SmsNotificationService.KEY_LOGS, "") ?: ""
        logView.text = if (logs.isEmpty()) "এখনো কোনো SMS সিঙ্ক হয়নি।" else logs
    }

    private fun createCard(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16.dp(), 16.dp(), 16.dp(), 16.dp())
            background = GradientDrawable().apply {
                cornerRadius = 12.dp().toFloat()
                setColor(Color.WHITE)
                setStroke(1.dp(), Color.parseColor("#E5E7EB"))
            }
        }
    }

    private fun createLabel(textStr: String): TextView {
        return TextView(this).apply {
            text = textStr
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#111827"))
        }
    }

    private fun createSubLabel(textStr: String): TextView {
        return TextView(this).apply {
            text = textStr
            textSize = 12f
            setTextColor(Color.parseColor("#4B5563"))
        }
    }

    private fun createInput(hintText: String): EditText {
        return EditText(this).apply {
            hint = hintText
            textSize = 13f
            setSingleLine(true)
            setPadding(12.dp(), 10.dp(), 12.dp(), 10.dp())
            background = GradientDrawable().apply {
                cornerRadius = 8.dp().toFloat()
                setColor(Color.parseColor("#F9FAFB"))
                setStroke(1.dp(), Color.parseColor("#D1D5DB"))
            }
        }
    }

    private fun createButton(label: String, hexColor: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            isAllCaps = false
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            setPadding(12.dp(), 12.dp(), 12.dp(), 12.dp())
            background = GradientDrawable().apply {
                cornerRadius = 8.dp().toFloat()
                setColor(Color.parseColor(hexColor))
            }
            setOnClickListener { onClick() }
        }
    }

    private fun marginParams(l: Int, t: Int, r: Int, b: Int): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            setMargins(l.dp(), t.dp(), r.dp(), b.dp())
        }
    }

    private fun Int.dp(): Int = (this * resources.displayMetrics.density).toInt()
}
