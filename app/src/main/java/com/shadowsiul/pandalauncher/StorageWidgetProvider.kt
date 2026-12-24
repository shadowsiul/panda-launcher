package com.shadowsiul.pandalauncher

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews

/** The Storage widget, brought over from the separate StorageWidget app. */
class StorageWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (appWidgetId in appWidgetIds) {
            updateWidget(context, appWidgetManager, appWidgetId)
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        updateWidget(context, appWidgetManager, appWidgetId, newOptions)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        for (appWidgetId in appWidgetIds) {
            WidgetPrefs.remove(context, appWidgetId)
        }
    }

    companion object {
        fun refreshAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(
                ComponentName(context, StorageWidgetProvider::class.java)
            )
            for (id in ids) {
                updateWidget(context, manager, id)
            }
        }

        fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            options: Bundle? = null
        ) {
            val device = StorageInfo.loadAll(context)
            val info = device.internal
            val sd = device.sdCard
            val theme = WidgetPrefs.getTheme(context, appWidgetId)
            val layout = if (theme == WidgetTheme.DARK) {
                R.layout.widget_storage_dark
            } else {
                R.layout.widget_storage
            }

            val openConfig = PendingIntent.getActivity(
                context,
                appWidgetId,
                Intent(context, StorageLookActivity::class.java).apply {
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val sizes = textSizesFor(
                options ?: appWidgetManager.getAppWidgetOptions(appWidgetId)
            )

            val views = RemoteViews(context.packageName, layout).apply {
                if (sd != null) {
                    setViewVisibility(R.id.widget_single, View.GONE)
                    setViewVisibility(R.id.widget_dual, View.VISIBLE)

                    setTextViewText(
                        R.id.widget_phone_percent,
                        context.getString(R.string.percent_used_short, info.usedPercent)
                    )
                    setTextViewText(
                        R.id.widget_phone_usage,
                        context.getString(
                            R.string.widget_usage_line,
                            StorageInfo.formatBytes(info.usedBytes),
                            StorageInfo.formatBytes(info.totalBytes)
                        )
                    )
                    setTextViewText(
                        R.id.widget_sd_percent,
                        context.getString(R.string.percent_used_short, sd.usedPercent)
                    )
                    setTextViewText(
                        R.id.widget_sd_usage,
                        context.getString(
                            R.string.widget_usage_line,
                            StorageInfo.formatBytes(sd.usedBytes),
                            StorageInfo.formatBytes(sd.totalBytes)
                        )
                    )
                    setProgressBar(R.id.widget_phone_progress, 100, info.usedPercent, false)
                    setProgressBar(R.id.widget_sd_progress, 100, sd.usedPercent, false)

                    setTextViewTextSize(
                        R.id.widget_phone_percent,
                        TypedValue.COMPLEX_UNIT_SP,
                        sizes.percent
                    )
                    setTextViewTextSize(
                        R.id.widget_sd_percent,
                        TypedValue.COMPLEX_UNIT_SP,
                        sizes.percent
                    )
                    setTextViewTextSize(
                        R.id.widget_phone_label,
                        TypedValue.COMPLEX_UNIT_SP,
                        sizes.usage
                    )
                    setTextViewTextSize(
                        R.id.widget_sd_label,
                        TypedValue.COMPLEX_UNIT_SP,
                        sizes.usage
                    )
                    setTextViewTextSize(
                        R.id.widget_phone_usage,
                        TypedValue.COMPLEX_UNIT_SP,
                        sizes.detail
                    )
                    setTextViewTextSize(
                        R.id.widget_sd_usage,
                        TypedValue.COMPLEX_UNIT_SP,
                        sizes.detail
                    )
                } else {
                    setViewVisibility(R.id.widget_single, View.VISIBLE)
                    setViewVisibility(R.id.widget_dual, View.GONE)

                    setTextViewText(
                        R.id.widget_percent,
                        context.getString(R.string.percent_used_short, info.usedPercent)
                    )
                    setTextViewText(
                        R.id.widget_usage,
                        context.getString(
                            R.string.widget_usage_line,
                            StorageInfo.formatBytes(info.usedBytes),
                            StorageInfo.formatBytes(info.totalBytes)
                        )
                    )
                    setProgressBar(R.id.widget_progress, 100, info.usedPercent, false)
                    setTextViewTextSize(
                        R.id.widget_percent,
                        TypedValue.COMPLEX_UNIT_SP,
                        sizes.percent
                    )
                    setTextViewTextSize(
                        R.id.widget_usage,
                        TypedValue.COMPLEX_UNIT_SP,
                        sizes.usage
                    )
                }

                setOnClickPendingIntent(R.id.widget_root, openConfig)
            }
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }

        private data class TextSizes(
            val usage: Float,
            val detail: Float,
            val percent: Float
        )

        private fun textSizesFor(options: Bundle?): TextSizes {
            val minWidth = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) ?: 40
            val minHeight = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT) ?: 40

            val widthScale = (minWidth / 40f).coerceIn(0.9f, 3.5f)
            val heightScale = (minHeight / 40f).coerceIn(0.9f, 3.5f)
            val scale = minOf(widthScale, heightScale)

            return TextSizes(
                usage = (9f * scale).coerceIn(8f, 16f),
                detail = (8f * scale).coerceIn(7f, 14f),
                percent = (14f * scale).coerceIn(11f, 28f)
            )
        }
    }
}
