package app.mimic.vpn.core.captcha

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import app.mimic.vpn.MainActivity
import app.mimic.vpn.R

/** Уведомление «откройте Mimic» для запроса подтверждения VK. */
object CaptchaNotifier {
    private const val CHANNEL_ID = "mimic_captcha"
    private const val NOTIFICATION_ID = 1002

    fun update(context: Context, prompt: CaptchaPrompt?) {
        runCatching {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (prompt == null) {
                manager.cancel(NOTIFICATION_ID)
                return
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.captcha_notification_channel),
                    NotificationManager.IMPORTANCE_DEFAULT,
                )
                manager.createNotificationChannel(channel)
            }
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pending = PendingIntent.getActivity(
                context,
                NOTIFICATION_ID,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_mimic)
                .setContentTitle(context.getString(R.string.captcha_notification_title))
                .setContentText(context.getString(R.string.captcha_notification_text))
                .setContentIntent(pending)
                .setAutoCancel(true)
                .build()
            manager.notify(NOTIFICATION_ID, notification)
        }
    }
}
