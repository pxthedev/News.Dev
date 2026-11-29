package app.radar.radar

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import es.antonborri.home_widget.HomeWidgetProvider
import org.json.JSONArray
import java.time.Duration
import java.time.Instant

/** Manchete gravada pelo app (lib/services/news_widgets.dart, chave news_items). */
private data class Headline(
    val id: String,
    val title: String,
    val publisher: String,
    val publishedAt: Instant?,
)

private fun headlines(data: SharedPreferences): List<Headline> {
    val raw = data.getString("news_items", null) ?: return emptyList()
    return try {
        val array = JSONArray(raw)
        (0 until array.length()).map { i ->
            val item = array.getJSONObject(i)
            Headline(
                id = item.optString("id"),
                title = item.optString("title"),
                publisher = item.optString("publisher"),
                publishedAt = runCatching { Instant.parse(item.optString("publishedAt")) }.getOrNull(),
            )
        }.filter { it.id.isNotEmpty() && it.title.isNotEmpty() }
    } catch (e: Exception) {
        emptyList()
    }
}

/** "agora", "há 12 min", "há 3 h", "há 2 dias". */
private fun ago(instant: Instant?): String {
    if (instant == null) return ""
    val minutes = Duration.between(instant, Instant.now()).toMinutes().coerceAtLeast(0)
    val days = minutes / (60 * 24)
    return when {
        minutes < 1 -> "agora"
        minutes < 60 -> "há $minutes min"
        minutes < 60 * 24 -> "há ${minutes / 60} h"
        days == 1L -> "há 1 dia"
        else -> "há $days dias"
    }
}

private fun meta(headline: Headline): String =
    listOf(headline.publisher, ago(headline.publishedAt))
        .filter { it.isNotBlank() }
        .joinToString(" · ")

private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

/** Toque abre a matéria no app pelo mesmo deep link das notificações. */
private fun openArticle(context: Context, headline: Headline, requestCode: Int): PendingIntent {
    val intent = Intent(context, MainActivity::class.java).apply {
        action = Intent.ACTION_VIEW
        data = Uri.parse("radar://materia/${Uri.encode(headline.id)}?source=widget")
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
    }
    return PendingIntent.getActivity(context, requestCode, intent, FLAGS)
}

private fun openApp(context: Context, requestCode: Int): PendingIntent {
    val intent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
    }
    return PendingIntent.getActivity(context, requestCode, intent, FLAGS)
}

/** Widget pequeno: a notícia mais recente dos tópicos seguidos. */
class NewsWidgetSmall : HomeWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
        widgetData: SharedPreferences,
    ) {
        val first = headlines(widgetData).firstOrNull()
        for (widgetId in appWidgetIds) {
            val views = RemoteViews(context.packageName, R.layout.news_widget_small)
            if (first == null) {
                views.setTextViewText(R.id.item0_title, "Abra o app para carregar as notícias")
                views.setTextViewText(R.id.item0_meta, "")
                views.setOnClickPendingIntent(R.id.widget_root, openApp(context, widgetId))
            } else {
                views.setTextViewText(R.id.item0_title, first.title)
                views.setTextViewText(R.id.item0_meta, meta(first))
                views.setOnClickPendingIntent(R.id.widget_root, openArticle(context, first, widgetId))
            }
            appWidgetManager.updateAppWidget(widgetId, views)
        }
    }
}

/** Widget médio: as 3 notícias mais recentes; cada uma abre a sua matéria. */
class NewsWidgetMedium : HomeWidgetProvider() {
    private val rows = listOf(
        Triple(R.id.item0, R.id.item0_title, R.id.item0_meta),
        Triple(R.id.item1, R.id.item1_title, R.id.item1_meta),
        Triple(R.id.item2, R.id.item2_title, R.id.item2_meta),
    )

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
        widgetData: SharedPreferences,
    ) {
        val items = headlines(widgetData)
        for (widgetId in appWidgetIds) {
            val views = RemoteViews(context.packageName, R.layout.news_widget_medium)
            views.setTextViewText(R.id.widget_updated, ago(items.firstOrNull()?.publishedAt))
            views.setOnClickPendingIntent(R.id.widget_brand, openApp(context, widgetId * 10))
            views.setViewVisibility(R.id.widget_empty, if (items.isEmpty()) View.VISIBLE else View.GONE)
            if (items.isEmpty()) {
                views.setOnClickPendingIntent(R.id.widget_empty, openApp(context, widgetId * 10 + 9))
            }
            rows.forEachIndexed { index, (row, title, metaId) ->
                val headline = items.getOrNull(index)
                if (headline == null) {
                    views.setViewVisibility(row, View.GONE)
                } else {
                    views.setViewVisibility(row, View.VISIBLE)
                    views.setTextViewText(title, headline.title)
                    views.setTextViewText(metaId, meta(headline))
                    views.setOnClickPendingIntent(
                        row, openArticle(context, headline, widgetId * 10 + index + 1),
                    )
                }
            }
            appWidgetManager.updateAppWidget(widgetId, views)
        }
    }
}
