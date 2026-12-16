package com.mrluma.maya.service

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.mrluma.maya.MainActivity
import com.mrluma.maya.R
import com.mrluma.maya.app
import com.mrluma.maya.data.gb
import com.mrluma.maya.tools.Reminders
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Restores scheduled WorkManager reminders after reboot / app update,
 * and safely resumes or prompts to resume MAYA Global Voice Mode.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            action != "android.intent.action.QUICKBOOT_POWERON"
        ) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                withTimeoutOrNull(8000L) {
                    val app = context.app
                    // 1. Reschedule all enabled reminders
                    val enabledReminders = app.db.dao().remindersOnce().filter { it.enabled }
                    enabledReminders.forEach { Reminders.schedule(context, it) }

                    // 2. Check whether Global Voice or Floating Assistant was active before reboot
                    val prefs = app.settings.flow.first()
                    val globalOn = prefs.gb("global_voice_on", false)
                    val floatOn = prefs.gb("float_on", false)
                    val glowOn = prefs.gb("glow_on", false)
                    if (!globalOn && !floatOn && !glowOn) return@withTimeoutOrNull

                    if (BatteryOptimizationHelper.canStartMicForegroundFromBackground(context)) {
                        runCatching {
                            ContextCompat.startForegroundService(context, Intent(context, FloatingService::class.java))
                        }
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        // Android 14+ blocks starting microphone FGS directly from BOOT_COMPLETED:
                        // post a 1-tap notification so the user can resume Global Voice safely.
                        postTapToResumeNotification(context)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun postTapToResumeNotification(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val resumeIntent = Intent(context, FloatingService::class.java).apply {
            action = FloatingService.ACTION_SPEAK_NOW
        }
        val resumePi = PendingIntent.getForegroundService(
            context,
            4201,
            resumeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openAppPi = PendingIntent.getActivity(
            context,
            4202,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(context, "maya_bg")
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(context.getString(R.string.boot_resume_title))
            .setContentText(context.getString(R.string.boot_resume_body))
            .setAutoCancel(true)
            .setContentIntent(openAppPi)
            .addAction(0, context.getString(R.string.boot_resume_action), resumePi)
            .build()
        runCatching { nm.notify(4201, notif) }
    }
}
