package com.lockcanvas.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.lockcanvas.app.HistoryActivity
import com.lockcanvas.app.R

/** A static launcher. The widget host never receives notification data or counts. */
class HistoryWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        manager.updateAppWidget(ids, views(context))
    }

    internal fun views(context: Context) = RemoteViews(context.packageName, R.layout.widget_history).apply {
        setOnClickPendingIntent(R.id.search_history, PendingIntent.getActivity(
            context, 68, Intent(context, HistoryActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        ))
    }
}
