package io.github.amirabbasjadidi.dabir.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import io.github.amirabbasjadidi.dabir.DabirApp
import io.github.amirabbasjadidi.dabir.MainActivity
import io.github.amirabbasjadidi.dabir.R
import io.github.amirabbasjadidi.dabir.core.Dates
import io.github.amirabbasjadidi.dabir.data.TaskEntity
import io.github.amirabbasjadidi.dabir.localized
import io.github.amirabbasjadidi.dabir.reminders.briefContent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import java.time.LocalTime

/**
 * Home-screen widget: today's and overdue tasks from the local copy (works offline). Tap the circle to tick a task
 * (synced later), the title to open the app, + to add. Plain RemoteViews: no extra library.
 */
class TodayWidget : AppWidgetProvider() {
    companion object {
        const val ACTION_TICK = "io.github.amirabbasjadidi.dabir.WIDGET_TICK"
        const val EXTRA_ID = "task_id"

        fun refresh(context: Context) {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, TodayWidget::class.java))
            if (ids.isEmpty()) return
            ids.forEach { mgr.updateAppWidget(it, views(context, it)) } // labels follow the app language
            mgr.notifyAppWidgetViewDataChanged(ids, R.id.widget_list)
        }

        private fun views(context: Context, widgetId: Int): RemoteViews {
            val c = context.localized()
            val open = { kind: String?, code: Int ->
                PendingIntent.getActivity(context, code, Intent(context, MainActivity::class.java)
                    .apply { if (kind != null) putExtra("kind", kind) }
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE)
            }
            val service = Intent(context, TodayWidgetService::class.java)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                .also { it.data = Uri.parse(it.toUri(Intent.URI_INTENT_SCHEME)) } // one adapter per widget
            return RemoteViews(context.packageName, R.layout.widget_today).apply {
                setTextViewText(R.id.widget_title, c.getString(R.string.widget_title))
                setTextViewText(R.id.widget_empty, c.getString(R.string.widget_empty))
                setContentDescription(R.id.widget_add, c.getString(R.string.widget_add))
                setOnClickPendingIntent(R.id.widget_title, open(null, 1))
                setOnClickPendingIntent(R.id.widget_add, open("add", 2))
                setRemoteAdapter(R.id.widget_list, service)
                setEmptyView(R.id.widget_list, R.id.widget_empty)
                // Rows fill in the task id; the template must be mutable for that.
                setPendingIntentTemplate(R.id.widget_list, PendingIntent.getBroadcast(context, 3,
                    Intent(context, TodayWidget::class.java).setAction(ACTION_TICK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE))
            }
        }
    }

    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        ids.forEach { mgr.updateAppWidget(it, views(context, it)) }
        mgr.notifyAppWidgetViewDataChanged(ids, R.id.widget_list)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action != ACTION_TICK) return
        val id = intent.getStringExtra(EXTRA_ID) ?: return
        val app = DabirApp.get(context)
        val result = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                app.reminders.cancel(id)
                app.repo.complete(id)
                app.syncSoon()
                refresh(context)
            } finally {
                result.finish()
            }
        }
    }
}

class TodayWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory = Factory(applicationContext)

    private class Factory(private val context: Context) : RemoteViewsFactory {
        private var items: List<TaskEntity> = emptyList()

        override fun onDataSetChanged() {
            // Runs on a binder thread, so blocking on the local database is fine here.
            items = runBlocking { briefContent(DabirApp.get(context).repo.allOpen(), LocalDate.now()) }.let { it.overdue + it.today }
        }

        override fun getViewAt(position: Int): RemoteViews {
            val t = items.getOrNull(position) ?: return RemoteViews(context.packageName, R.layout.widget_item)
            val c = context.localized()
            val prefs = DabirApp.get(context).prefs.state.value
            val persian = prefs.persian
            val late = t.dueDate != null && t.dueDate < LocalDate.now().toString()
            return RemoteViews(context.packageName, R.layout.widget_item).apply {
                setTextViewText(R.id.item_title, t.title)
                setTextViewText(R.id.item_time, when {
                    late -> Dates.date(LocalDate.parse(t.dueDate), persian, prefs.calendar)
                    t.dueTime != null -> Dates.time(LocalTime.parse(t.dueTime), persian)
                    else -> ""
                })
                setContentDescription(R.id.item_check, c.getString(R.string.mark_done, t.title))
                setOnClickFillInIntent(R.id.item_check, Intent().putExtra(TodayWidget.EXTRA_ID, t.id))
            }
        }

        override fun onCreate() {}
        override fun onDestroy() {}
        override fun getCount() = items.size
        override fun getLoadingView(): RemoteViews? = null
        override fun getViewTypeCount() = 1
        override fun getItemId(position: Int) = items.getOrNull(position)?.id?.hashCode()?.toLong() ?: position.toLong()
        override fun hasStableIds() = true
    }
}
