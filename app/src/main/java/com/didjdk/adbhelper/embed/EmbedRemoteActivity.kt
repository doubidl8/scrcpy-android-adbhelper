package com.didjdk.adbhelper.embed

import android.annotation.SuppressLint
import android.app.Activity
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import org.las2mile.scrcpy.SendCommands

/**
 * In-place replacement for ADBHelper's old (scrcpy 1.18) remote-control client.
 *
 * Launched from ADBHelper's remote-control settings panel (h0) with the same extras.
 * Deploys the scrcpy 5.0.1 server via SendCommands (libadb + the app's own adbkey),
 * then renders the stream with EmbedEngine (the fork's Scrcpy service as a plain class).
 * UI is built in code (no resource/layout dependencies) so it can live inside ADBHelper's APK.
 */
class EmbedRemoteActivity : Activity(), EmbedEngine.ServiceCallbacks, SurfaceHolder.Callback {

    companion object {
        private const val TAG = "EmbedRemote"
        private const val SERVER_PORT = 7007
        private const val DEFAULT_BITRATE = 8_000_000
        private const val DEFAULT_MAX_SIZE = 1920
        private const val VIDEO_CODEC = "h264"
        private const val AUDIO_CODEC = "opus"
        private const val AUDIO_ENABLED = false
        private const val CONTROL_ENABLED = true
        private const val KEEP_ACTIVE = true
    }

    private var engine: EmbedEngine? = null
    private var surfaceView: SurfaceView? = null
    private var surface: Surface? = null
    // "ADB" extra from h0 is a command prefix like "adb -t 2 ", not an address.
    private var adbPrefix: String = ""
    private var remoteAddr: String = ""
    private var bitrate: Int = DEFAULT_BITRATE
    private var maxSize: Int = 0
    private var deployed = false
    private var engineStarted = false
    @Volatile private var destroyed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val extras = intent?.extras
        if (extras != null) {
            for (key in extras.keySet()) {
                Log.i(TAG, "intent extra: $key = " + extras.get(key))
            }
        }
        adbPrefix = intent?.getStringExtra("ADB") ?: ""
        // h0 passes bitRate as a String (e.g. "12000000")
        bitrate = intent?.getStringExtra("bitRate")?.toIntOrNull() ?: DEFAULT_BITRATE
        maxSize = intent?.getIntExtra("maxSize", 0) ?: 0
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val sv = SurfaceView(this)
        sv.holder.addCallback(this)
        surfaceView = sv
        val root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)
        root.addView(sv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        setContentView(root)
        hideSystemUi()
        setupTouch()

        if (adbPrefix.isEmpty()) {
            Log.e(TAG, "ADB extra is empty, finish")
            finish()
        } else {
            deploy()
        }
    }

    /**
     * Resolve the target "host:port" serial from ADBHelper's own adb ("adb -t 2 " prefix).
     * Runs the app's bundled adb (same uid -> same adb server) and asks for the serial
     * of the selected transport: `files/adb -t 2 get-serialno` -> e.g. "11.1.1.111:5555".
     */
    private fun resolveSerial(prefix: String): String? {
        return try {
            val tokens = prefix.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (tokens.isEmpty()) return null
            val adbPath = java.io.File(filesDir, tokens[0])
            if (!adbPath.exists()) {
                Log.e(TAG, "adb binary not found: ${adbPath.absolutePath}")
                return null
            }
            val args = tokens.drop(1) + listOf("get-serialno")
            val pb = ProcessBuilder(listOf(adbPath.absolutePath) + args)
            val home = java.io.File(filesDir, "home")
            val tmp = java.io.File(filesDir, "home/tmp")
            tmp.mkdirs()
            pb.environment()["HOME"] = home.absolutePath
            pb.environment()["TMPDIR"] = tmp.absolutePath
            pb.redirectErrorStream(true)
            val p = pb.start()
            val out = p.inputStream.bufferedReader().use { it.readText() }.trim()
            p.waitFor()
            Log.i(TAG, "get-serialno output: $out")
            out.lines().map { it.trim() }.lastOrNull { it.contains(":") && !it.contains(" ") }
        } catch (t: Throwable) {
            Log.e(TAG, "resolveSerial failed", t)
            null
        }
    }

    private fun hideSystemUi() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupTouch() {
        surfaceView?.setOnTouchListener { v, event ->
            val e = engine
            if (e == null) false else e.touchevent(event, v.width, v.height)
        }
    }

    private fun deploy() {
        Thread({
            try {
                val raw = assets.open("scrcpy_server").use { it.readBytes() }
                Log.i(TAG, "server asset bytes=${raw.size}")
                val serial = resolveSerial(adbPrefix)
                if (serial == null) {
                    Log.e(TAG, "cannot resolve target serial from prefix: $adbPrefix")
                    runOnUiThread { if (!destroyed) finish() }
                    return@Thread
                }
                remoteAddr = serial
                val sender = SendCommands()
                val res = sender.SendAdbCommands(
                    applicationContext, raw, remoteAddr, SERVER_PORT,
                    bitrate, maxSize, 0, VIDEO_CODEC,
                    AUDIO_ENABLED, AUDIO_CODEC, CONTROL_ENABLED, KEEP_ACTIVE
                )
                Log.i(TAG, "SendAdbCommands res=$res err=${sender.lastError}")
                runOnUiThread {
                    if (destroyed) return@runOnUiThread
                    if (res == 0) {
                        deployed = true
                        maybeStartEngine()
                    } else {
                        Toast.makeText(this, "连接失败: " + (sender.lastError ?: "unknown"), Toast.LENGTH_LONG).show()
                        finish()
                    }
                }
            } catch (t: Throwable) {
                Log.e(TAG, "deploy failed", t)
                runOnUiThread { if (!destroyed) finish() }
            }
        }, "embed-deploy").start()
    }

    private fun maybeStartEngine() {
        if (!deployed || engineStarted || destroyed) return
        val surf = surface ?: return
        if (!surf.isValid) return
        engineStarted = true
        val dm = resources.displayMetrics
        val e = EmbedEngine(this)
        engine = e
        e.setServiceCallbacks(this)
        e.start(surf, remoteAddr, SERVER_PORT, dm.heightPixels, dm.widthPixels, AUDIO_ENABLED)
        Thread({
            var count = 60
            while (count > 0) {
                val cur = engine
                if (cur == null || destroyed) break
                if (cur.check_socket_connection()) break
                count--
                try {
                    Thread.sleep(100)
                } catch (ie: InterruptedException) {
                    break
                }
            }
            val ok = count > 0
            Log.i(TAG, "socket wait ok=$ok")
            runOnUiThread {
                if (!destroyed) {
                    if (ok) applyLayout() else finish()
                }
            }
        }, "embed-wait").start()
    }

    private fun applyLayout() {
        val e = engine ?: return
        val res = e.get_remote_device_resolution()
        if (res.size < 2 || res[0] <= 0 || res[1] <= 0) return
        val sv = surfaceView ?: return
        val dm = resources.displayMetrics
        val dw = dm.widthPixels
        val dh = dm.heightPixels
        val scale = minOf(dw.toFloat() / res[0], dh.toFloat() / res[1])
        val w = (res[0] * scale).toInt().coerceAtLeast(1)
        val h = (res[1] * scale).toInt().coerceAtLeast(1)
        sv.layoutParams = FrameLayout.LayoutParams(w, h, Gravity.CENTER)
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        surface = holder.surface
        maybeStartEngine()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        surface = holder.surface
        val s = surface
        if (engine != null && s != null && s.isValid) {
            engine?.setSurface(s)
        }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        surface = null
    }

    override fun loadNewRotation() {
        runOnUiThread { applyLayout() }
    }

    override fun onDisconnected() {
        runOnUiThread {
            if (!isFinishing && !isDestroyed) {
                finish()
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyLayout()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        finish()
    }

    override fun onDestroy() {
        destroyed = true
        try {
            engine?.StopService()
        } catch (ignored: Exception) {
        }
        engine = null
        super.onDestroy()
    }
}
