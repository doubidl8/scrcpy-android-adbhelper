package com.didjdk.adbhelper.embed

import android.annotation.SuppressLint
import android.app.Activity
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * In-place replacement for ADBHelper's old (scrcpy 1.18) remote-control client.
 *
 * Launched from ADBHelper's remote-control settings panel (h0) with the same extras.
 * Server deployment uses ADBHelper's own adb CLI (`files/adb -t <id> push/shell`) —
 * the same transport the app itself uses — then the scrcpy 5.0.1 stream is rendered
 * by EmbedEngine (the fork's Scrcpy service as a plain class).
 * UI is built in code (no resource/layout dependencies) so it can live inside ADBHelper's APK.
 */
class EmbedRemoteActivity : Activity(), EmbedEngine.ServiceCallbacks, SurfaceHolder.Callback {

    companion object {
        private const val TAG = "EmbedRemote"
        private const val SERVER_PORT = 7007
        private const val REMOTE_SERVER_PATH = "/data/local/tmp/scrcpy-server.jar"
        private const val DEFAULT_BITRATE = 8_000_000
        private const val VIDEO_CODEC = "h264"
        private const val AUDIO_CODEC = "raw"
        private const val CONTROL_ENABLED = true
        private const val KEEP_ACTIVE = true
    }

    private var engine: EmbedEngine? = null
    private var surfaceView: SurfaceView? = null
    private var surface: Surface? = null
    // "ADB" extra from h0 is a command prefix like "adb -t 2 ", not an address.
    private var adbPrefix: String = ""
    private var adbPath: String = ""
    private var adbArgs: List<String> = emptyList()
    private var remoteAddr: String = ""
    private var bitrate: Int = DEFAULT_BITRATE
    private var maxSize: Int = 0
    // options from ADBHelper's remote-control settings page
    private var audioEnabled: Boolean = true
    private var fullScreen: Boolean = false
    private var turnScreenOff: Boolean = false
    private var keepAspectRatio: Boolean = true
    private var navPosition: Int = 0   // 0 = floating, 1 = bottom, 2 = hidden
    private var screenOffApplied = false
    private var navBar: LinearLayout? = null
    private var serverProcess: Process? = null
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
        fullScreen = intent?.getBooleanExtra("fullScreen", false) ?: false
        turnScreenOff = intent?.getBooleanExtra("turnScreenOff", false) ?: false
        keepAspectRatio = intent?.getBooleanExtra("keepAspectRatio", true) ?: true
        navPosition = intent?.getIntExtra("navigation", 0) ?: 0
        // audio: ADBHelper's page has no audio toggle -> forwarding is on by default
        audioEnabled = true
        Log.i(TAG, "options: bitrate=$bitrate maxSize=$maxSize audio=$audioEnabled(ok) fullScreen=$fullScreen " +
                "turnScreenOff=$turnScreenOff keepAspectRatio=$keepAspectRatio navigation=$navPosition")
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val sv = SurfaceView(this)
        sv.holder.addCallback(this)
        surfaceView = sv
        val root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)
        root.addView(sv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        setContentView(root)
        applySystemUi()
        setupNavBar(root)
        setupTouch()

        if (adbPrefix.isEmpty()) {
            Log.e(TAG, "ADB extra is empty, finish")
            finish()
        } else {
            deploy()
        }
    }

    private fun applySystemUi() {
        if (fullScreen) {
            hideSystemUi()
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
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

    /**
     * ADBHelper's "导航栏位置" (navigation extra): 0 = 悬浮 (floating at right edge),
     * 1 = 底部 (bottom bar), 2 = 不显示 (hidden). Sends BACK / HOME / APP_SWITCH keys
     * through the same scrcpy control channel.
     */
    private fun setupNavBar(root: FrameLayout) {
        if (navPosition == 2) return
        val bar = LinearLayout(this)
        bar.orientation = if (navPosition == 1) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        val bg = GradientDrawable()
        bg.setColor(0x99000000.toInt())
        bg.cornerRadius = 36f
        bar.background = bg
        bar.setPadding(8, 8, 8, 8)
        val items = listOf(
            "返回" to KeyEvent.KEYCODE_BACK,
            "主页" to KeyEvent.KEYCODE_HOME,
            "多任务" to KeyEvent.KEYCODE_APP_SWITCH
        )
        for ((label, keyCode) in items) {
            val b = TextView(this)
            b.text = label
            b.textSize = 15f
            b.setTextColor(Color.WHITE)
            b.setPadding(26, 20, 26, 20)
            b.setOnClickListener { engine?.sendKeyevent(keyCode) }
            bar.addView(b)
        }
        val lp = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT)
        if (navPosition == 1) {
            lp.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            lp.setMargins(0, 0, 0, 36)
        } else {
            lp.gravity = Gravity.END or Gravity.CENTER_VERTICAL
            lp.setMargins(0, 0, 10, 0)
        }
        root.addView(bar, lp)
        navBar = bar
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupTouch() {
        surfaceView?.setOnTouchListener { v, event ->
            val e = engine
            if (e == null) false else e.touchevent(event, v.width, v.height)
        }
    }

    private fun adbProcessBuilder(args: List<String>): ProcessBuilder {
        val pb = ProcessBuilder(listOf(adbPath) + args)
        val home = java.io.File(filesDir, "home")
        val tmp = java.io.File(filesDir, "home/tmp")
        tmp.mkdirs()
        pb.environment()["HOME"] = home.absolutePath
        pb.environment()["TMPDIR"] = tmp.absolutePath
        pb.redirectErrorStream(true)
        return pb
    }

    private fun saveSerial(prefix: String, serial: String) {
        try {
            getSharedPreferences("embed_remote", MODE_PRIVATE).edit()
                .putString("serial:" + prefix.trim(), serial).apply()
        } catch (ignored: Exception) {
        }
    }

    private fun loadSerial(prefix: String): String? = try {
        getSharedPreferences("embed_remote", MODE_PRIVATE).getString("serial:" + prefix.trim(), null)
    } catch (ignored: Exception) {
        null
    }

    /**
     * Resolve the serial for ADBHelper's transport prefix ("adb -t 2 ").
     * If ADBHelper's adb server lost its transports (it sometimes dies/goes stale),
     * remember the serial from a previous run, bring the adb server back with
     * `start-server` and reconnect to that serial.
     */
    private fun resolveSerialOrSaved(prefix: String): String? {
        val direct = resolveSerial(prefix)
        if (direct != null) {
            saveSerial(prefix, direct)
            return direct
        }
        val saved = loadSerial(prefix)
        Log.i(TAG, "resolveSerial failed; saved serial=$saved -> trying to revive adb server")
        runAdbSync(listOf("start-server"), 15000)
        if (saved != null) {
            val conn = runAdbSync(listOf("connect", saved), 10000)
            Log.i(TAG, "adb connect $saved -> $conn")
            Thread.sleep(500)
            return saved
        }
        // no memory: ask the fresh adb server for its device list and take the first net serial
        val devs = runAdbSync(listOf("devices", "-l"), 10000)
        Log.i(TAG, "adb devices -l -> $devs")
        val serial = devs.lines().map { it.trim() }.firstOrNull { it.contains(":") && it.contains(" device") }?.split(Regex("\\s+"))?.firstOrNull()
        if (serial != null) {
            saveSerial(prefix, serial)
            return serial
        }
        return null
    }

    /** Run an adb CLI command to completion, returning its combined output. */
    private fun runAdbSync(args: List<String>, timeoutMs: Long): String {
        val p = adbProcessBuilder(args).start()
        val sb = StringBuilder()
        val reader = Thread({
            try {
                p.inputStream.bufferedReader().use { r ->
                    while (true) {
                        val line = r.readLine() ?: break
                        sb.append(line).append('\n')
                    }
                }
            } catch (ignored: Exception) {
            }
        }, "embed-adb-reader")
        reader.start()
        val done = p.waitFor(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
        if (!done) {
            Log.w(TAG, "adb timeout: $args")
            p.destroy()
        }
        reader.join(2000)
        return sb.toString().trim()
    }

    /**
     * Resolve the target "host:port" serial from ADBHelper's own adb ("adb -t 2 " prefix).
     * `files/adb -t 2 get-serialno` -> e.g. "11.1.1.111:5555".
     */
    private fun resolveSerial(prefix: String): String? {
        return try {
            val tokens = prefix.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (tokens.isEmpty()) return null
            val adb = java.io.File(filesDir, tokens[0])
            if (!adb.exists()) {
                Log.e(TAG, "adb binary not found: ${adb.absolutePath}")
                return null
            }
            val out = runAdbSync(tokens.drop(1) + listOf("get-serialno"), 15000)
            Log.i(TAG, "get-serialno output: $out")
            out.lines().map { it.trim() }.lastOrNull { it.contains(":") && !it.contains(" ") }
        } catch (t: Throwable) {
            Log.e(TAG, "resolveSerial failed", t)
            null
        }
    }

    private fun buildServerCommand(): String {
        val sb = StringBuilder()
        sb.append("CLASSPATH=").append(REMOTE_SERVER_PATH).append(" app_process / com.genymobile.scrcpy.Server 5.0.1")
        sb.append(" port=").append(SERVER_PORT)
        sb.append(" tunnel_forward=true")
        sb.append(" video_bit_rate=").append(bitrate)
        if (maxSize > 0) sb.append(" max_size=").append(maxSize)
        sb.append(" video_codec=").append(VIDEO_CODEC)
        sb.append(" audio=").append(audioEnabled)
        if (audioEnabled) sb.append(" audio_codec=").append(AUDIO_CODEC)
        sb.append(" control=").append(CONTROL_ENABLED)
        sb.append(" stay_awake=").append(KEEP_ACTIVE)
        sb.append(" keep_active=").append(KEEP_ACTIVE)
        sb.append(" cleanup=false")
        sb.append(" send_device_meta=true")
        sb.append(" send_frame_meta=true")
        sb.append(" send_stream_meta=true")
        sb.append(" send_dummy_byte=true")
        return sb.toString()
    }

    private fun deploy() {
        Thread({
            try {
                deployInner()
            } catch (t: Throwable) {
                Log.e(TAG, "deploy failed", t)
                runOnUiThread { if (!destroyed) finish() }
            }
        }, "embed-deploy").start()
    }

    private fun deployInner() {
        val tokens = adbPrefix.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) {
            Log.e(TAG, "empty ADB prefix")
            runOnUiThread { if (!destroyed) finish() }
            return
        }
        val adb = java.io.File(filesDir, tokens[0])
        if (!adb.exists()) {
            Log.e(TAG, "adb binary missing: ${adb.absolutePath}")
            runOnUiThread { if (!destroyed) finish() }
            return
        }
        adbPath = adb.absolutePath
        adbArgs = tokens.drop(1)

        val raw = assets.open("scrcpy_server").use { it.readBytes() }
        Log.i(TAG, "server asset bytes=${raw.size}")
        val localServer = java.io.File(filesDir, "embed_scrcpy_server.jar")
        if (localServer.length() != raw.size.toLong()) localServer.writeBytes(raw)

        val serial = resolveSerialOrSaved(adbPrefix)
        if (serial == null) {
            Log.e(TAG, "cannot resolve target serial from prefix: $adbPrefix")
            runOnUiThread { if (!destroyed) finish() }
            return
        }
        remoteAddr = serial
        // from here on address the transport by its serial (independent of transport ids)
        adbArgs = listOf("-s", serial)

        // push the 5.0.1 server via ADBHelper's own adb
        val pushOut = runAdbSync(adbArgs + listOf("push", localServer.absolutePath, REMOTE_SERVER_PATH), 30000)
        Log.i(TAG, "adb push -> $pushOut")
        if (pushOut.contains("error:", true) || pushOut.contains("failed", true)) {
            runOnUiThread {
                if (!destroyed) {
                    Toast.makeText(this, "推送 server 失败: $pushOut", Toast.LENGTH_LONG).show()
                    finish()
                }
            }
            return
        }

        // stop previous server instance on the target (best effort)
        runAdbSync(adbArgs + listOf("shell", "pkill -f com.genymobile.scrcpy.Server 2>/dev/null; true"), 5000)

        // Start the scrcpy 5.0.1 server DETACHED from the adb shell session (setsid,
        // new session; stdout/stderr -> log file on the target). The data sockets are
        // plain TCP from the client to target:7007, so the stream no longer depends on
        // the adb shell/session staying alive.
        val cmd = buildServerCommand()
        val serverLog = "/data/local/tmp/scrcpy501_server.log"
        val fullCmd = "setsid sh -c '" + cmd + " >" + serverLog + " 2>&1' </dev/null >/dev/null 2>&1 & echo started"
        Log.i(TAG, "server command: $cmd")
        val startOut = runAdbSync(adbArgs + listOf("shell", fullCmd), 10000)
        Log.i(TAG, "server start -> $startOut")
        Thread.sleep(700)
        runOnUiThread {
            if (!destroyed) {
                deployed = true
                maybeStartEngine()
            }
        }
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
        e.start(surf, remoteAddr, SERVER_PORT, dm.heightPixels, dm.widthPixels, audioEnabled)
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
                    if (ok) {
                        applyLayout()
                    } else {
                        finish()
                    }
                }
            }
        }, "embed-wait").start()
    }

    private fun applyScreenOffIfNeeded() {
        if (turnScreenOff && !screenOffApplied) {
            screenOffApplied = true
            Log.i(TAG, "turnScreenOff: setDisplayPower(false)")
            engine?.setDisplayPower(false)
        }
    }

    private fun restoreDisplayIfNeeded() {
        if (screenOffApplied) {
            screenOffApplied = false
            try {
                engine?.setDisplayPower(true)
                engine?.sendKeyevent(KeyEvent.KEYCODE_WAKEUP)
            } catch (ignored: Exception) {
            }
        }
    }

    private fun applyLayout() {
        val e = engine ?: return
        val res = e.get_remote_device_resolution()
        if (res.size < 2 || res[0] <= 0 || res[1] <= 0) return
        val sv = surfaceView ?: return
        if (!keepAspectRatio) {
            // ADBHelper "画面比例: 拉伸屏幕"
            sv.layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER)
            return
        }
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
        runOnUiThread {
            applyLayout()
            // wait for the first session packet: the server's Controller may power the
            // screen on during its own startup, so turning it off earlier would be undone.
            applyScreenOffIfNeeded()
        }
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
            restoreDisplayIfNeeded()
        } catch (ignored: Exception) {
        }
        try {
            engine?.StopService()
        } catch (ignored: Exception) {
        }
        engine = null
        try {
            serverProcess?.destroy()
        } catch (ignored: Exception) {
        }
        serverProcess = null
        super.onDestroy()
    }
}
