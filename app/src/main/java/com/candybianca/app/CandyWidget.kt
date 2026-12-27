package com.candybianca.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat

/** Widget de l'écran d'accueil : état, temps restant, Pause, Arrêter, Relancer. */
class CandyWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        CandyWidget.refresh(context)
    }
}

object CandyWidget {

    /** Mémorise le relevé (même texte que la notification permanente) et met le widget à jour. */
    fun update(context: Context, st: MachineStatus, failures: Int = 0) {
        val prefs = Prefs(context)
        val retry = MonitorSchedule.label(
            MonitorSchedule.intervalMs(st.online, st.state, failures, prefs.offlineAlerted)
        )
        val (title, text) = OngoingStatus.text(st, failures, retry)
        prefs.setWidgetSnapshot(
            state = st.state,
            online = st.online,
            title = title,
            text = text,
            remainingSeconds = if (st.online && st.remainingSeconds != null) st.remainingSeconds else -1,
        )
        render(context)
    }

    /** Réaffiche le widget avec le dernier relevé enregistré (sans interroger la machine). */
    fun refresh(context: Context) = render(context)

    private fun render(context: Context) {
        val mgr = AppWidgetManager.getInstance(context) ?: return
        val ids = mgr.getAppWidgetIds(ComponentName(context, CandyWidgetProvider::class.java))
        if (ids.isEmpty()) return
        val views = buildViews(context)
        for (id in ids) mgr.updateAppWidget(id, views)
    }

    private fun buildViews(context: Context): RemoteViews {
        val prefs = Prefs(context)
        val firstFavorite = Favorites.load(prefs.favoritesJson).firstOrNull()
        val model = WidgetState.model(
            online = prefs.widgetOnline,
            state = prefs.widgetState,
            monitorEnabled = prefs.monitorEnabled,
            hasReplay = prefs.lastFinishedFields != null,
            title = prefs.widgetTitle,
            text = prefs.widgetText,
            remainingSeconds = prefs.widgetRemainingSeconds.takeIf { it > 0 },
            favoriteLabel = firstFavorite?.label,
        )
        val views = RemoteViews(context.packageName, R.layout.widget_candy)
        views.setTextViewText(R.id.tvWidgetTitle, model.title)
        views.setTextViewText(R.id.tvWidgetText, model.text)
        views.setTextViewText(R.id.tvWidgetRemaining, model.remaining)
        views.setViewVisibility(R.id.tvWidgetRemaining, if (model.remaining.isEmpty()) View.GONE else View.VISIBLE)
        views.setTextColor(R.id.tvWidgetDot, dotColor(context, model.dot))
        views.setOnClickPendingIntent(R.id.widgetRoot, openApp(context))

        views.setViewVisibility(R.id.btnWidgetPause, if (model.pause) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.btnWidgetStop, if (model.stop) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.btnWidgetReplay, if (model.replay) View.VISIBLE else View.GONE)
        views.setViewVisibility(
            R.id.widgetButtons,
            if (model.pause || model.stop || model.replay) View.VISIBLE else View.GONE,
        )
        val hasFavorite = model.favoriteLabel != null
        views.setViewVisibility(R.id.btnWidgetFavorite, if (hasFavorite) View.VISIBLE else View.GONE)
        if (hasFavorite) {
            views.setTextViewText(R.id.btnWidgetFavorite, "▶ Lancer ${model.favoriteLabel}")
            views.setOnClickPendingIntent(
                R.id.btnWidgetFavorite,
                serviceAction(context, CycleMonitorService.ACTION_LAUNCH_FAVORITE, REQ_FAVORITE),
            )
        }
        views.setOnClickPendingIntent(R.id.btnWidgetPause, serviceAction(context, CycleMonitorService.ACTION_PAUSE, REQ_PAUSE))
        views.setOnClickPendingIntent(R.id.btnWidgetStop, serviceAction(context, CycleMonitorService.ACTION_STOP, REQ_STOP))
        views.setOnClickPendingIntent(R.id.btnWidgetReplay, serviceAction(context, CycleMonitorService.ACTION_REPLAY, REQ_REPLAY))
        return views
    }

    private fun dotColor(context: Context, dot: String): Int {
        val res = when (dot) {
            WidgetState.DOT_OFFLINE -> R.color.text_dim
            WidgetState.DOT_PAUSED -> R.color.amber
            WidgetState.DOT_ACTIVE -> R.color.accent
            WidgetState.DOT_FINISHED -> R.color.green
            WidgetState.DOT_ERROR -> R.color.red
            else -> R.color.accent
        }
        return ContextCompat.getColor(context, res)
    }

    private fun openApp(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            context, REQ_OPEN, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /** Envoie l'action au service de surveillance (déjà en avant-plan ; sinon il est démarré). */
    private fun serviceAction(context: Context, action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, CycleMonitorService::class.java).setAction(action)
        return PendingIntent.getForegroundService(
            context, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private const val REQ_OPEN = 20
    private const val REQ_PAUSE = 21
    private const val REQ_STOP = 22
    private const val REQ_REPLAY = 23
    private const val REQ_FAVORITE = 24
}
