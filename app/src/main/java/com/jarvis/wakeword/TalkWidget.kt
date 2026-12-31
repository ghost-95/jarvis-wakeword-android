package com.jarvis.wakeword

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

/** Home screen button that opens JARVIS listening. */
class TalkWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val talk = PendingIntent.getActivity(
            context, 9,
            Guard.mark(context, Intent(context, HudActivity::class.java)).putExtra("action", "@talk")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val views = RemoteViews(context.packageName, R.layout.widget_talk)
        views.setOnClickPendingIntent(R.id.widget_talk, talk)
        ids.forEach { manager.updateAppWidget(it, views) }
    }
}
