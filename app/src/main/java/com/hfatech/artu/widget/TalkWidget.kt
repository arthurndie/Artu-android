package com.hfatech.artu.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.hfatech.artu.MainActivity
import com.hfatech.artu.R

/** Home-screen widget: the orb and "Talk to Artu". One tap opens Artu listening. */
class TalkWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val i = Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_LISTEN)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pi = PendingIntent.getActivity(context, 11, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val views = RemoteViews(context.packageName, R.layout.widget_talk)
        views.setOnClickPendingIntent(R.id.widget_root, pi)
        manager.updateAppWidget(ids, views)
    }
}
