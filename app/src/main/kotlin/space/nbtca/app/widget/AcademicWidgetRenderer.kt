package space.nbtca.app.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import space.nbtca.app.R
import java.time.format.DateTimeFormatter
import java.util.Locale

internal object AcademicWidgetRenderer {
    private val dateFormat = DateTimeFormatter.ofPattern("M月d日 EEE", Locale.CHINA)
    private val timeFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

    @Suppress("DEPRECATION")
    fun render(
        context: Context,
        appWidgetId: Int,
        state: AcademicWidgetState
    ): RemoteViews = RemoteViews(context.packageName, R.layout.academic_widget).apply {
        val heading = when (state.content) {
            is WidgetContent.Upcoming -> R.string.academic_widget_upcoming
            is WidgetContent.Exams -> R.string.academic_widget_exams
            else -> R.string.academic_widget_timetable
        }
        setTextViewText(R.id.academic_widget_heading, context.getString(heading))
        val date = state.date.format(dateFormat)
        val dateLabel = state.week?.takeUnless { state.content is WidgetContent.Exams }?.let {
            context.getString(R.string.academic_widget_week_date, date, it)
        } ?: date
        setTextViewText(R.id.academic_widget_date, dateLabel)
        setViewVisibility(R.id.academic_widget_loading, View.GONE)
        val exams = state.content as? WidgetContent.Exams
        val openApp = AcademicWidgetLink.open(context, exams?.exams?.firstOrNull()?.termKey)
        setOnClickPendingIntent(android.R.id.background, openApp)
        val rowAction = if (exams == null) openApp else AcademicWidgetLink.examListTemplate(context)
        setPendingIntentTemplate(R.id.academic_widget_list, rowAction)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val items = RemoteViews.RemoteCollectionItems.Builder().setViewTypeCount(1)
            rows(context, state.content).forEachIndexed { index, row ->
                items.addItem(index.toLong(), row)
            }
            setRemoteAdapter(R.id.academic_widget_list, items.build())
        } else {
            val adapter = Intent(context, AcademicWidgetListService::class.java).apply {
                data = Uri.fromParts("academic-widget", appWidgetId.toString(), null)
            }
            setRemoteAdapter(R.id.academic_widget_list, adapter)
        }
    }

    internal fun rows(context: Context, content: WidgetContent): List<RemoteViews> = with(context) {
        when (content) {
            is WidgetContent.Upcoming -> listOf(courseRow(content.course, upcoming = true))
            is WidgetContent.Timetable -> content.courses.map { courseRow(it, upcoming = false) }
                .ifEmpty { listOf(row(getString(R.string.academic_widget_no_courses))) }
            is WidgetContent.Exams -> content.exams.map { (exam, termKey) ->
                val room = getString(R.string.academic_widget_exam_room, exam.location.orPending(this))
                val seat = getString(R.string.academic_widget_seat, exam.seat.orPending(this))
                row(
                    title = exam.courseName.ifBlank { exam.examName.ifBlank { getString(R.string.academic_widget_exam) } },
                    time = exam.timeText,
                    detail = "$room\n$seat",
                    click = AcademicWidgetLink.examRow(termKey)
                )
            }
            is WidgetContent.Unavailable -> {
                val title = when (content.reason) {
                    WidgetUnavailableReason.NO_DATA -> R.string.academic_widget_no_data
                    WidgetUnavailableReason.UNKNOWN_WEEK -> R.string.academic_widget_unknown_week
                    WidgetUnavailableReason.OUTSIDE_TERM -> R.string.academic_widget_outside_term
                }
                val detail = if (content.reason == WidgetUnavailableReason.NO_DATA) {
                    getString(R.string.academic_widget_open_sync)
                } else ""
                listOf(row(getString(title), detail = detail))
            }
        }
    }

    private fun Context.courseRow(item: WidgetCourse, upcoming: Boolean): RemoteViews {
        val course = item.course
        val start = item.start?.format(timeFormat)
        val end = item.end?.format(timeFormat)
        val times = when {
            start != null && end != null -> "$start–$end"
            start != null -> getString(R.string.academic_widget_starts_at, start)
            end != null -> getString(R.string.academic_widget_ends_at, end)
            else -> null
        }
        val period = course.periodText.takeIf { course.startPeriod > 0 && course.endPeriod >= course.startPeriod }
        val subtitle = listOfNotNull(times, period).joinToString(" · ")
        val detail = buildList {
            add(getString(R.string.academic_widget_room, course.location.orPending(this@courseRow)))
            if (upcoming && course.teacher.isNotBlank()) {
                add(getString(R.string.academic_widget_teacher, course.teacher))
            }
        }.joinToString("\n")
        return row(
            title = course.name.ifBlank { getString(R.string.academic_widget_unknown_course) },
            time = subtitle,
            detail = detail,
            focus = upcoming
        )
    }

    private fun String.orPending(context: Context) = ifBlank { context.getString(R.string.academic_widget_pending) }

    private fun Context.row(
        title: String,
        time: String = "",
        detail: String = "",
        focus: Boolean = false,
        click: Intent = Intent()
    ) = RemoteViews(packageName, R.layout.academic_widget_row).apply {
        setTextViewText(R.id.academic_widget_row_title, title)
        setTextViewTextSize(R.id.academic_widget_row_title, TypedValue.COMPLEX_UNIT_SP, if (focus) 22f else 16f)
        setTextViewText(R.id.academic_widget_row_time, time)
        setViewVisibility(R.id.academic_widget_row_time, if (time.isBlank()) View.GONE else View.VISIBLE)
        setTextViewText(R.id.academic_widget_row_detail, detail)
        setViewVisibility(R.id.academic_widget_row_detail, if (detail.isBlank()) View.GONE else View.VISIBLE)
        val background = if (focus) R.drawable.academic_widget_focus_background else R.drawable.academic_widget_row_background
        setInt(R.id.academic_widget_row, "setBackgroundResource", background)
        setOnClickFillInIntent(R.id.academic_widget_row, click)
    }
}

/** Android 8–11 launchers fetch the same rows through a RemoteViewsService. */
class AcademicWidgetListService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory = object : RemoteViewsFactory {
        private var rows = emptyList<RemoteViews>()

        override fun onCreate() = Unit

        override fun onDataSetChanged() {
            rows = AcademicWidgetRenderer.rows(applicationContext, readAcademicWidgetState(applicationContext).content)
        }

        override fun onDestroy() { rows = emptyList() }
        override fun getCount() = rows.size
        override fun getViewAt(position: Int): RemoteViews? = rows.getOrNull(position)
        override fun getLoadingView(): RemoteViews? = null
        override fun getViewTypeCount() = 1
        override fun getItemId(position: Int) = position.toLong()
        override fun hasStableIds() = false
    }
}
