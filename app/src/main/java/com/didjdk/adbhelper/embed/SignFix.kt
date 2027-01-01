package com.didjdk.adbhelper.embed

import android.content.Context
import android.util.Log
import java.io.File
import java.io.FileOutputStream

/**
 * Workaround for Android 13/MIUI: ADBHelper's native code extracts a tiny helper APK
 * (files/c.apk, 9463 bytes, class com.didjdk.adbhelper.Check) at every start and runs
 *     CLASSPATH=files/c.apk app_process ./ com.didjdk.adbhelper.Check <base.apk>
 * Check prints the SHA1 of the APK signing certificate; the app expects the official
 * fingerprint and silently finishes (looks like a crash) when it is re-signed.
 *
 * This watcher swaps files/c.apk for the patched copy bundled as assets/c_fix as soon
 * as the stock helper has been written, so Check prints the official fingerprint.
 * Everything else is untouched.
 */
object SignFix {
    private const val TAG = "EmbedSignFix"
    private const val STOCK_SIZE = 9463L

    @JvmStatic
    fun install(context: Context) {
        try {
            val app = context.applicationContext ?: context
            val dir = app.filesDir
            val target = File(dir, "c.apk")
            val payload = app.assets.open("c_fix").use { it.readBytes() }
            val thread = Thread({
                var lastLen = -1L
                while (true) {
                    try {
                        val len = if (target.exists()) target.length() else -1L
                        if (len == STOCK_SIZE && lastLen == STOCK_SIZE) {
                            // stock helper was just written by the app -> replace it
                            val tmp = File(dir, "c_fix.tmp")
                            FileOutputStream(tmp).use { it.write(payload) }
                            if (!tmp.renameTo(target)) {
                                FileOutputStream(target).use { it.write(payload) }
                                tmp.delete()
                            }
                            Log.i(TAG, "patched Check helper installed (" + payload.size + " bytes)")
                            lastLen = payload.size.toLong()
                            continue
                        }
                        lastLen = len
                    } catch (t: Throwable) {
                        Log.w(TAG, "sign fix tick failed", t)
                    }
                    try {
                        Thread.sleep(15)
                    } catch (ie: InterruptedException) {
                        break
                    }
                }
            }, "embed-sign-fix")
            thread.isDaemon = true
            thread.start()
        } catch (t: Throwable) {
            Log.w(TAG, "sign fix install failed", t)
        }
    }
}
