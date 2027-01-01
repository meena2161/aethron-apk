package com.aethron.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private val AETHRON_URL = "https://aethron.aethron-ai.workers.dev"

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        requestRuntimePermissions()

        webView = WebView(this)
        setContentView(webView)

        val settings: WebSettings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.allowFileAccess = true

        webView.webViewClient = WebViewClient()
        webView.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest?) {
                runOnUiThread {
                    request?.grant(request.resources)
                }
            }
        }

        webView.addJavascriptInterface(AndroidBridge(this), "AndroidBridge")
        webView.loadUrl(AETHRON_URL)
    }

    private fun requestRuntimePermissions() {
        val perms = arrayOf(
            Manifest.permission.CAMERA,
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.ACCESS_FINE_LOCATION
        )
        val needed = perms.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (needed.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, needed.toTypedArray(), 101)
        }
    }

    override fun onBackPressed() {
        if (webView.canGoBack()) webView.goBack()
        else super.onBackPressed()
    }

    inner class AndroidBridge(private val context: Context) {

        @JavascriptInterface
        fun executeAction(name: String, jsonArgs: String): String {
            return try {
                val args = if (jsonArgs.isNotBlank()) JSONObject(jsonArgs) else JSONObject()
                when (name) {
                    "openApp" -> openApp(args.optString("appName", ""))
                    "toggleFlashlight" -> toggleFlashlight(args.optBoolean("state", false))
                    "setVolume" -> setVolume(args.optInt("level", 50))
                    "tapScreenText" -> tapScreenText(args.optString("text", ""))
                    "typeText" -> typeText(args.optString("text", ""))
                    "pressSystemButton" -> pressSystemButton(args.optString("action", ""))
                    "readNotifications" -> readNotifications()
                    "getDeviceInfo" -> getDeviceInfo()
                    "readScreen" -> readScreen()
                    "scrollScreen" -> scrollScreen(args.optString("direction", "down"))
                    "startOverlay" -> startOverlay()
                    "stopOverlay" -> stopOverlay()
                    else -> JSONObject().put("ok", false).put("message", "Unknown action: $name").toString()
                }
            } catch (e: Exception) {
                JSONObject().put("ok", false).put("error", e.message ?: "Error").toString()
            }
        }

        private fun openApp(appName: String): String {
            val pm = context.packageManager
            val packages = pm.getInstalledApplications(PackageManager.GET_META_DATA)
            val target = packages.firstOrNull {
                val label = pm.getApplicationLabel(it).toString()
                label.contains(appName, ignoreCase = true) ||
                    it.packageName.contains(appName, ignoreCase = true)
            }
            return if (target != null) {
                val intent = pm.getLaunchIntentForPackage(target.packageName)
                if (intent != null) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                    JSONObject().put("ok", true).put("output", "Opened ${pm.getApplicationLabel(target)}").toString()
                } else {
                    JSONObject().put("ok", false).put("message", "App launch intent not found").toString()
                }
            } else {
                JSONObject().put("ok", false).put("message", "App '$appName' not found").toString()
            }
        }

        private fun toggleFlashlight(state: Boolean): String {
            val camManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = camManager.cameraIdList[0]
            camManager.setTorchMode(cameraId, state)
            return JSONObject().put("ok", true).put("output", if (state) "Flashlight ON" else "Flashlight OFF").toString()
        }

        private fun setVolume(level: Int): String {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val target = ((level.coerceIn(0, 100) / 100.0) * max).toInt()
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, AudioManager.FLAG_SHOW_UI)
            return JSONObject().put("ok", true).put("output", "Volume set to $level%").toString()
        }

        private fun tapScreenText(text: String): String {
            val service = AethronAccessibilityService.instance
                ?: return JSONObject().put("ok", false).put("message", "Enable AETHRON Accessibility Service in Settings").toString()
            val clicked = service.tapByText(text)
            return JSONObject().put("ok", clicked).put("output", if (clicked) "Tapped '$text'" else "Text '$text' not found").toString()
        }

        private fun typeText(text: String): String {
            val service = AethronAccessibilityService.instance
                ?: return JSONObject().put("ok", false).put("message", "Enable AETHRON Accessibility Service in Settings").toString()
            val typed = service.typeIntoFocused(text)
            return JSONObject().put("ok", typed).put("output", if (typed) "Typed text" else "No input field focused").toString()
        }

        private fun pressSystemButton(action: String): String {
            val service = AethronAccessibilityService.instance
                ?: return JSONObject().put("ok", false).put("message", "Enable AETHRON Accessibility Service in Settings").toString()
            val done = service.triggerGlobalAction(action)
            return JSONObject().put("ok", done).put("output", "Action: $action").toString()
        }

        private fun readNotifications(): String {
            val arr = JSONArray()
            for (note in AethronNotificationService.recentNotifications) {
                arr.put(note)
            }
            return JSONObject().put("ok", true).put("notifications", arr).toString()
        }

        private fun getDeviceInfo(): String {
            val bm = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = bm?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = bm?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            val pct = if (level >= 0 && scale > 0) (level * 100 / scale) else -1
            val status = bm?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            return JSONObject()
                .put("ok", true)
                .put("batteryPercent", pct)
                .put("charging", charging)
                .toString()
        }

        private fun readScreen(): String {
            val service = AethronAccessibilityService.instance
                ?: return JSONObject().put("ok", false).put("message", "Enable AETHRON Accessibility Service in Settings").toString()
            val screenText = service.readScreenText()
            return JSONObject().put("ok", true).put("screenText", screenText).toString()
        }

        private fun scrollScreen(direction: String): String {
            val service = AethronAccessibilityService.instance
                ?: return JSONObject().put("ok", false).put("message", "Enable AETHRON Accessibility Service in Settings").toString()
            val done = service.scrollScreen(direction)
            return JSONObject().put("ok", done).put("output", "Scrolled $direction").toString()
        }

        private fun startOverlay(): String {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(context)) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                context.startActivity(intent)
                return JSONObject().put("ok", false).put("message", "Allow 'Display over other apps' permission and tap again").toString()
            }
            val intent = Intent(context, FloatingOverlayService::class.java)
            context.startService(intent)
            return JSONObject().put("ok", true).put("output", "Floating Orb started").toString()
        }

        private fun stopOverlay(): String {
            val intent = Intent(context, FloatingOverlayService::class.java)
            context.stopService(intent)
            return JSONObject().put("ok", true).put("output", "Floating Orb stopped").toString()
        }
    }
}
