package space.nbtca.app.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import space.nbtca.app.MainActivity
import space.nbtca.app.R
import space.nbtca.app.core.academic.AcademicStore
import space.nbtca.app.core.data.CalendarRepository
import space.nbtca.app.core.data.DiskCache
import java.time.ZonedDateTime
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal fun readAcademicWidgetState(context: Context): AcademicWidgetState =
    academicWidgetState(
        AcademicStore.getInstance(context).loadSnapshots(),
        ZonedDateTime.now(),
        CalendarRepository.cachedSchoolWeek(DiskCache(context))
    )

internal class AcademicWidgetLink(val page: String, val termKey: String?) {
    companion object {
        private const val OPEN_TIMETABLE = "space.nbtca.app.widget.OPEN_TIMETABLE"
        private const val OPEN_EXAMS = "space.nbtca.app.widget.OPEN_EXAMS"
        private const val TERM_KEY = "academic_term"

        fun from(intent: Intent): AcademicWidgetLink? = when (intent.action) {
            OPEN_TIMETABLE -> AcademicWidgetLink("timetable", null)
            OPEN_EXAMS -> AcademicWidgetLink("exams", intent.getStringExtra(TERM_KEY))
            else -> null
        }

        private fun activityIntent(context: Context, action: String) =
            Intent(context, MainActivity::class.java).setAction(action).apply {
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }

        fun open(context: Context, examTerm: String?): PendingIntent {
            val intent = if (examTerm == null) activityIntent(context, OPEN_TIMETABLE)
            else activityIntent(context, OPEN_EXAMS).putExtra(TERM_KEY, examTerm)
            return PendingIntent.getActivity(
                context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
        }

        fun examListTemplate(context: Context): PendingIntent {
            // The launcher fills in the tapped exam's term. The target activity and action are fixed.
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            return PendingIntent.getActivity(context, 1, activityIntent(context, OPEN_EXAMS), flags)
        }

        fun examRow(termKey: String): Intent = Intent().putExtra(TERM_KEY, termKey)
    }
}

class AcademicWidgetProvider : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            REFRESH, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> refresh(context)
            else -> super.onReceive(context, intent)
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) =
        refresh(context)

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) = refresh(context)

    override fun onDisabled(context: Context) = refresh(context)

    private fun refresh(context: Context) {
        val pending = goAsync()
        executor.execute {
            try {
                updateWidgets(context.applicationContext)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val REFRESH = "space.nbtca.app.widget.REFRESH"
        private val executor = Executors.newSingleThreadExecutor()

        private fun widgetIds(context: Context) = AppWidgetManager.getInstance(context)
            .getAppWidgetIds(ComponentName(context, AcademicWidgetProvider::class.java))

        internal fun hasWidgets(context: Context) = widgetIds(context).isNotEmpty()

        internal fun requestUpdate(context: Context) {
            if (hasWidgets(context)) context.sendBroadcast(refreshIntent(context))
        }

        private fun refreshIntent(context: Context) =
            Intent(context, AcademicWidgetProvider::class.java).setAction(REFRESH)

        @Suppress("DEPRECATION")
        private fun updateWidgets(context: Context) {
            val ids = widgetIds(context)
            val alarm = context.getSystemService(AlarmManager::class.java)
            val tick = PendingIntent.getBroadcast(context, 0, refreshIntent(context), PendingIntent.FLAG_IMMUTABLE)
            if (ids.isEmpty()) {
                alarm.cancel(tick)
                return
            }

            val state = readAcademicWidgetState(context)
            schedule(alarm, state.nextRefresh.toInstant().toEpochMilli(), tick)
            val manager = AppWidgetManager.getInstance(context)
            for (id in ids) {
                manager.updateAppWidget(id, AcademicWidgetRenderer.render(context, id, state))
            }
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                manager.notifyAppWidgetViewDataChanged(ids, R.id.academic_widget_list)
            }
        }

        private fun schedule(alarm: AlarmManager, next: Long, tick: PendingIntent) {
            // A home-screen update can wait for the device to wake.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarm.canScheduleExactAlarms()) {
                try {
                    alarm.setExact(AlarmManager.RTC, next, tick)
                    return
                } catch (_: SecurityException) {
                    // The user can revoke exact-alarm access between the check and the call.
                }
            }
            alarm.setWindow(AlarmManager.RTC, next, TimeUnit.MINUTES.toMillis(10), tick)
        }
    }
}
