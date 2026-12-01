package com.hfatech.artu

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

/** Artu's notifications: reminders, jobs to run, messages from a running request, and the services' ongoing notes. */
object Notifier {
    const val CH_REMIND = "reminders"
    const val CH_INFO = "info"
    const val CH_SERVICE = "services"

    fun channels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val l = LocaleHelper.localized(context, Engine.get(context).settings)
        nm.createNotificationChannel(NotificationChannel(CH_REMIND, l.getString(R.string.channel_reminders), NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_INFO, l.getString(R.string.channel_info), NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_SERVICE, l.getString(R.string.channel_services), NotificationManager.IMPORTANCE_LOW))
    }

    fun openApp(context: Context, extra: String? = null, value: String? = null, code: Int = 0): PendingIntent {
        val i = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (extra != null) i.putExtra(extra, value)
        return PendingIntent.getActivity(context, code, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun post(context: Context, id: Int, b: NotificationCompat.Builder) {
        try {
            NotificationManagerCompat.from(context).notify(id, b.build())
        } catch (e: SecurityException) {
            // notifications not allowed: the chat still shows everything
        }
    }

    fun show(context: Context, title: String, message: String) = post(context, (System.currentTimeMillis() % 100000).toInt(),
        NotificationCompat.Builder(context, CH_INFO).setSmallIcon(R.drawable.ic_stat_artu).setContentTitle(title).setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message)).setAutoCancel(true).setContentIntent(openApp(context)))

    fun reminder(context: Context, text: String) {
        val l = LocaleHelper.localized(context, Engine.get(context).settings)
        post(context, text.hashCode(), NotificationCompat.Builder(context, CH_REMIND).setSmallIcon(R.drawable.ic_stat_artu)
            .setContentTitle(l.getString(R.string.reminder_title)).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH).setCategory(NotificationCompat.CATEGORY_REMINDER).setAutoCancel(true)
            .setContentIntent(openApp(context)))
    }

    /** A scheduled job: Android does not let an app run long work at any moment, so one tap starts it. */
    fun job(context: Context, command: String) {
        val l = LocaleHelper.localized(context, Engine.get(context).settings)
        val run = openApp(context, MainActivity.EXTRA_RUN, command, command.hashCode())
        post(context, command.hashCode(), NotificationCompat.Builder(context, CH_REMIND).setSmallIcon(R.drawable.ic_stat_artu)
            .setContentTitle(l.getString(R.string.job_title)).setContentText(command).setAutoCancel(true).setContentIntent(run)
            .addAction(0, l.getString(R.string.job_run_now), run))
    }
}
