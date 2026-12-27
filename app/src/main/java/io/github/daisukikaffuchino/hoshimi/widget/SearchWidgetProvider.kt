package io.github.daisukikaffuchino.hoshimi.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.widget.RemoteViews
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.routing.ShellIntents

/**
 * Standard home-screen search widget.
 * Always dispatches explicit PendingIntents directly into [ShellActivity] (safe on cold start).
 */
open class SearchWidgetProvider : AppWidgetProvider() {

    protected open val layoutResId: Int = R.layout.widget_search

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (widgetId in appWidgetIds) {
            val views = RemoteViews(context.packageName, layoutResId)
            val searchPending = PendingIntent.getActivity(
                context,
                1001,
                ShellIntents.focusSearch(context, source = "widget_search"),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val scanPending = PendingIntent.getActivity(
                context,
                1002,
                ShellIntents.openScanner(context, source = "widget_scan"),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widgetSearchPrompt, searchPending)
            views.setOnClickPendingIntent(R.id.widgetScanAction, scanPending)
            appWidgetManager.updateAppWidget(widgetId, views)
        }
    }
}

/**
 * Translucent variant of the home-screen search widget.
 */
class TransparentSearchWidgetProvider : SearchWidgetProvider() {
    override val layoutResId: Int = R.layout.widget_search_transparent
}
