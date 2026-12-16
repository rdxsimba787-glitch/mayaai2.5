package com.mrluma.maya.service

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.IntentCompat
import com.mrluma.maya.R
import com.mrluma.maya.app

/** Captures exactly ONE frame after the user approved the system screen-capture dialog, then stops. */
class ScreenCaptureService : Service() {
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val safeIntent = intent ?: run { stopSelf(); return START_NOT_STICKY }
        val code = safeIntent.getIntExtra("code", 0)
        val data = IntentCompat.getParcelableExtra(safeIntent, "data", Intent::class.java)
        if (data == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val n: Notification = NotificationCompat.Builder(this, "maya_scan")
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("MAYA is scanning your screen")
            .setContentText("One screenshot, only because you asked.")
            .setOngoing(true)
            .build()
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        } else {
            0
        }
        ServiceCompat.startForeground(this, 4201, n, fgsType)
        app.scanBusy.value = true
        val delay = safeIntent.getLongExtra("delay", 700L)
        Toast.makeText(
            this,
            if (delay > 1500) "MAYA will scan in ${delay / 1000}s. Switch to the screen you want scanned." else "MAYA: scanning screen…",
            Toast.LENGTH_LONG
        ).show()
        Handler(Looper.getMainLooper()).postDelayed({ capture(code, data) }, delay)
        return START_NOT_STICKY
    }

    private fun notifyDone() {
        val pi = android.app.PendingIntent.getActivity(
            this,
            3,
            Intent(this, com.mrluma.maya.MainActivity::class.java),
            android.app.PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(this, "maya_scan")
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Screen scanned")
            .setContentText("Open MAYA → Screen Scan to see the result.")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        try {
            androidx.core.app.NotificationManagerCompat.from(this).notify(4202, n)
        } catch (_: SecurityException) {
        }
    }

    private fun capture(code: Int, data: Intent) {
        var proj: MediaProjection? = null
        var vd: VirtualDisplay? = null
        var reader: ImageReader? = null
        fun finish() {
            runCatching { vd?.release() }
            runCatching { reader?.close() }
            runCatching { proj?.stop() }
            app.scanBusy.value = false
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        try {
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val pj = mpm.getMediaProjection(code, data) ?: run {
                Toast.makeText(this, "Screen capture session expired. Please try again.", Toast.LENGTH_LONG).show()
                finish()
                return
            }
            proj = pj
            val dm = resources.displayMetrics
            val w = dm.widthPixels.coerceAtLeast(1)
            val h = dm.heightPixels.coerceAtLeast(1)
            val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
            reader = r
            pj.registerCallback(object : MediaProjection.Callback() {}, Handler(Looper.getMainLooper()))
            vd = pj.createVirtualDisplay(
                "maya_scan",
                w,
                h,
                dm.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                r.surface,
                null,
                null
            )
            r.setOnImageAvailableListener({ ir ->
                val img = ir.acquireLatestImage() ?: return@setOnImageAvailableListener
                try {
                    val plane = img.planes[0]
                    val rowPad = (plane.rowStride - plane.pixelStride * w).coerceAtLeast(0)
                    val bmp = Bitmap.createBitmap(w + rowPad / plane.pixelStride, h, Bitmap.Config.ARGB_8888)
                    bmp.copyPixelsFromBuffer(plane.buffer)
                    val cropped = if (bmp.width == w && bmp.height == h) bmp else {
                        Bitmap.createBitmap(bmp, 0, 0, w, h).also { bmp.recycle() }
                    }
                    app.scanBitmap.value = cropped
                    notifyDone()
                } finally {
                    img.close()
                    ir.setOnImageAvailableListener(null, null)
                    finish()
                }
            }, Handler(Looper.getMainLooper()))
        } catch (e: Exception) {
            app.scanBusy.value = false
            Toast.makeText(this, "Screen capture failed: ${e.message}", Toast.LENGTH_LONG).show()
            finish()
        }
    }
}
