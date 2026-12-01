package space.nbtca.app.core.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import space.nbtca.app.core.model.AssociationCalendar
import space.nbtca.app.core.model.AssociationEvent
import space.nbtca.app.core.network.ApiException
import space.nbtca.app.core.network.NbtcaEndpoints
import space.nbtca.app.core.network.NbtcaHttp
import space.nbtca.app.core.parse.IcsEvent
import space.nbtca.app.core.parse.IcsParser
import space.nbtca.app.core.parse.SchoolCalendar
import space.nbtca.app.core.parse.SchoolWeek
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/**
 * 校历与协会活动直连 ical.nbtca.space，替代旧 BFF 的 /tools/calendar 与
 * /tools/association-calendar。解析结果缓存 30 分钟，失败时回退上一次成功数据。
 */
class CalendarRepository(
    private val http: OkHttpClient,
    private val cache: DiskCache,
    private val onSchoolWeekCached: () -> Unit = {}
) {
    private val china = ZoneId.of("Asia/Shanghai")
    private val mutex = Mutex()

    @Volatile
    private var weekMemory: SchoolWeek? = null

    @Volatile
    private var weekMemoryAt = 0L

    @Volatile
    private var eventsMemory: AssociationCalendar? = null

    @Volatile
    private var eventsMemoryAt = 0L

    suspend fun getSchoolWeek(): SchoolWeek? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val now = System.currentTimeMillis()
            weekMemory?.let {
                if (now - weekMemoryAt < CALENDAR_TTL_MS) return@withLock it
            }
            cache.read(WEEK_CACHE_KEY, SchoolWeek.serializer(), CALENDAR_TTL_MS)?.takeIf { it.termMondays != null }?.let { cached ->
                weekMemory = cached
                weekMemoryAt = now
                return@withLock cached
            }

            try {
                val text = NbtcaHttp.getText(http, NbtcaEndpoints.SCHOOL_ICS, "text/calendar,*/*")
                val events = IcsParser.parse(text)
                val week = SchoolCalendar.currentWeek(events, ZonedDateTime.now(china))
                if (cache.write(WEEK_CACHE_KEY, SchoolWeek.serializer(), week)) onSchoolWeekCached()
                weekMemory = week
                weekMemoryAt = now
                week
            } catch (_: Exception) {
                val stale = cachedSchoolWeek(cache)
                if (stale != null) {
                    weekMemory = stale
                    weekMemoryAt = 0L
                    stale
                } else {
                    null
                }
            }
        }
    }

    suspend fun getAssociationCalendar(forceRefresh: Boolean = false): Result<AssociationCalendar> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val now = System.currentTimeMillis()
            if (!forceRefresh) {
                eventsMemory?.let {
                    if (now - eventsMemoryAt < CALENDAR_TTL_MS) return@withLock Result.success(it)
                }
                cache.read(EVENTS_CACHE_KEY, AssociationCalendar.serializer(), CALENDAR_TTL_MS)?.let { cached ->
                    eventsMemory = cached
                    eventsMemoryAt = now
                    return@withLock Result.success(cached)
                }
            }

            try {
                val text = NbtcaHttp.getText(http, NbtcaEndpoints.EVENTS_ICS, "text/calendar,*/*")
                val calendar = buildCalendar(IcsParser.parse(text), ZonedDateTime.now(china))
                cache.write(EVENTS_CACHE_KEY, AssociationCalendar.serializer(), calendar)
                eventsMemory = calendar
                eventsMemoryAt = now
                Result.success(calendar)
            } catch (error: Exception) {
                val stale = cache.readStale(EVENTS_CACHE_KEY, AssociationCalendar.serializer())
                if (stale != null) {
                    eventsMemory = stale
                    eventsMemoryAt = 0L
                    Result.success(stale)
                } else {
                    Result.failure(
                        ApiException(
                            error.message ?: "协会日历暂时不可用",
                            null
                        )
                    )
                }
            }
        }
    }

    private fun buildCalendar(events: List<IcsEvent>, now: ZonedDateTime): AssociationCalendar {
        val from = now.toLocalDate().atStartOfDay(china)
        val to = now.plusDays(180)
        val output = events.mapNotNull { event ->
            val start = event.start ?: return@mapNotNull null
            if (start.isBefore(from) || start.isAfter(to)) return@mapNotNull null
            val end = event.end ?: if (event.allDay) start.plusDays(1) else start.plusHours(1)
            AssociationEvent(
                id = event.uid,
                title = event.title,
                description = event.description,
                location = event.location,
                url = event.url.ifBlank { firstUrl(event.description) },
                start = start.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
                end = end.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
                allDay = event.allDay
            )
        }.sortedBy { it.start }

        return AssociationCalendar(
            name = "NBTCA 计算机协会日历",
            updated = now.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
            events = output
        )
    }

    private fun firstUrl(text: String): String {
        val match = Regex("https?://[^\\s，。；）]+").find(text) ?: return ""
        return match.value.trimEnd('.', ',', ';', ':')
    }

    companion object {
        internal fun cachedSchoolWeek(cache: DiskCache): SchoolWeek? =
            cache.readStale(WEEK_CACHE_KEY, SchoolWeek.serializer())

        private const val WEEK_CACHE_KEY = "school-week"
        private const val EVENTS_CACHE_KEY = "association-calendar"
        private const val CALENDAR_TTL_MS = 30 * 60 * 1000L
    }
}
