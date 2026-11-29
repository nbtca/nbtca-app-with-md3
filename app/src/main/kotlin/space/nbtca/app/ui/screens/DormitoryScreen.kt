package space.nbtca.app.ui.screens

import space.nbtca.app.ui.components.RefreshContent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import space.nbtca.app.core.academic.AcademicStore
import space.nbtca.app.core.academic.DormitoryInspection
import space.nbtca.app.core.academic.DormitoryInspectionKind
import space.nbtca.app.core.academic.DormitoryReport
import space.nbtca.app.core.academic.DormitorySessionExpired
import space.nbtca.app.core.academic.DormitoryWebSession
import space.nbtca.app.core.academic.SchoolCookieSession
import space.nbtca.app.ui.components.DormitoryPage
import space.nbtca.app.ui.components.DormitoryWebView

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DormitoryScreen(store: AcademicStore, onBack: () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var connection by remember { mutableIntStateOf(0) }
    var page by remember(connection) { mutableStateOf<DormitoryPage>(DormitoryPage.Connecting) }
    var refresh by remember { mutableIntStateOf(0) }
    var active by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    var querying by remember { mutableStateOf(false) }
    var browsingSchool by remember { mutableStateOf(false) }
    var sessionRetried by remember { mutableStateOf(false) }
    var showAcademicLogin by remember { mutableStateOf(false) }
    var queryError by remember { mutableStateOf<String?>(null) }
    var reports by remember { mutableStateOf<List<DormitoryReport>?>(null) }
    var detail by remember { mutableStateOf<DormitoryReport?>(null) }

    fun reconnect() {
        reports = null
        detail = null
        queryError = null
        browsingSchool = false
        connection++
    }

    if (showAcademicLogin) {
        CampusLoginScreen(store, onBack = { showAcademicLogin = false }, onLoggedIn = {
            showAcademicLogin = false
            sessionRetried = false
            reconnect()
        })
        return
    }

    BackHandler(onBack = onBack)
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> active = true
                Lifecycle.Event.ON_STOP -> {
                    active = false
                    reports = null
                    detail = null
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(page, refresh, active, browsingSchool) {
        val service = page as? DormitoryPage.Service ?: return@LaunchedEffect
        if (!active || browsingSchool) return@LaunchedEffect
        val session = DormitoryWebSession(service.view)
        queryError = null
        querying = true
        try {
            check(session.waitForService()) { "学校页面尚未加载检查列表，请重试。" }
            reports = session.loadReports()
            sessionRetried = false
            SchoolCookieSession.persist()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: DormitorySessionExpired) {
            reports = null
            if (!sessionRetried) {
                sessionRetried = true
                reconnect()
            } else {
                page = DormitoryPage.AcademicLoginRequired
            }
        } catch (failure: Exception) {
            queryError = (failure as? IllegalStateException)?.message ?: "学工查询暂不可用，请重试。"
        } finally {
            querying = false
        }
    }

    val showSchoolPage = browsingSchool && page is DormitoryPage.Service
    val loading = page == DormitoryPage.Connecting || querying
    Scaffold(topBar = {
        Column {
            TopAppBar(
                title = { Text("寝室文明查询") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
                },
                actions = {
                    if (browsingSchool) {
                        TextButton(onClick = {
                            if (page is DormitoryPage.Service) browsingSchool = false else reconnect()
                        }) { Text("返回查询") }
                    } else if (page is DormitoryPage.Service && (reports != null || queryError != null)) {
                        TextButton(onClick = { browsingSchool = true }) { Text("学校原页") }
                    }
                }
            )
        }
    }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            key(connection) {
                DormitoryWebView(showSchoolPage, Modifier.fillMaxSize()) { next ->
                    page = next
                    if (next == DormitoryPage.AcademicLoginRequired || next is DormitoryPage.Failure) {
                        browsingSchool = false
                        reports = null
                        detail = null
                    }
                }
            }
            if (!showSchoolPage) {
                Surface(Modifier.fillMaxSize()) {
                    val result = reports
                    val failure = (page as? DormitoryPage.Failure)?.message ?: queryError
                    when {
                        page == DormitoryPage.AcademicLoginRequired ->
                            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("学校要求重新认证，完成教务网页登录后会自动继续查询。")
                                Button(onClick = { showAcademicLogin = true }) { Text("去教务登录") }
                            }
                        result != null && failure == null -> RefreshContent(querying, { refresh++ }, Modifier.fillMaxSize()) {
                            DormitoryReportList(result, onSelect = { detail = it })
                        }
                        else -> RefreshContent(loading, { sessionRetried = false; reconnect() }, Modifier.fillMaxSize()) {
                            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(failure ?: if (page == DormitoryPage.Connecting) {
                                    "正在使用教务会话连接学工系统…"
                                } else "正在读取学校公布的检查记录…")
                                if (failure != null) Button(onClick = {
                                    sessionRetried = false
                                    reconnect()
                                }) { Text("重试连接") }
                            }
                        }
                    }
                }
            }
        }
    }
    detail?.let { report -> DormitoryReportDialog(report, onDismiss = { detail = null }) }
}

@Composable
private fun DormitoryReportList(reports: List<DormitoryReport>, onSelect: (DormitoryReport) -> Unit) {
    var keyword by remember { mutableStateOf("") }
    var year by remember { mutableStateOf("") }
    var semester by remember { mutableStateOf("") }
    val years = reports.map { it.inspection }.filter { it.year.isNotBlank() }
        .associate { it.year to it.yearLabel.ifBlank { it.year } }.toSortedMap(reverseOrder())
    val semesters = reports.map { it.inspection }
        .filter { (year.isBlank() || it.year == year) && it.semester.isNotBlank() }
        .associate { it.semester to it.semesterLabel.ifBlank { it.semester } }.toSortedMap()
    LaunchedEffect(years.keys, semesters.keys) {
        if (year.isNotBlank() && year !in years) year = ""
        if (semester.isNotBlank() && semester !in semesters) semester = ""
    }
    val visible = reports.filter {
        (year.isBlank() || it.inspection.year == year) &&
            (semester.isBlank() || it.inspection.semester == semester) &&
            it.matches(keyword.trim())
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            OutlinedTextField(
                value = keyword, onValueChange = { keyword = it },
                label = { Text("搜索日期、寝室、分数或扣分说明") },
                singleLine = true, modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DormitoryFilter(years, year, "全部学年") { year = it; semester = "" }
                DormitoryFilter(semesters, semester, "全部学期") { semester = it }
            }
            Text("检查记录 · ${visible.size} 条", style = MaterialTheme.typography.titleMedium)
        }
        if (visible.isEmpty()) item { Text("暂无匹配的检查记录。") }
        items(visible, key = { it.id }) { report ->
            Card(onClick = { onSelect(report) }, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(report.inspection.date.ifBlank { "检查日期未公布" }, style = MaterialTheme.typography.titleMedium)
                    if (report.inspection.location.isNotBlank()) Text(report.inspection.location)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DormitoryScore("宿舍", report.roomScore, Modifier.weight(1f))
                        DormitoryScore("个人", report.personalScore, Modifier.weight(1f))
                        DormitoryScore("总分", report.totalScore, Modifier.weight(1f))
                    }
                    InspectionCaption(report.inspection)
                }
            }
        }
    }
}

@Composable
private fun DormitoryFilter(options: Map<String, String>, selected: String, fallback: String, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        FilterChip(selected = selected.isNotBlank(), onClick = { expanded = true },
            label = { Text(options[selected] ?: fallback) })
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text(fallback) }, onClick = { expanded = false; onSelect("") })
            options.forEach { (key, label) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { expanded = false; onSelect(key) })
            }
        }
    }
}

@Composable
private fun DormitoryScore(label: String, score: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.secondaryContainer
    ) {
        Column(Modifier.padding(10.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(score.ifBlank { "未公布" }, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun InspectionCaption(row: DormitoryInspection) {
    val caption = listOf(row.yearLabel, row.semesterLabel, row.type, row.week.takeIf { it.isNotBlank() }?.let { "第 $it 周" }.orEmpty())
        .filter(String::isNotBlank).joinToString(" · ")
    if (caption.isNotBlank()) Text(caption, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun DormitoryReportDialog(report: DormitoryReport, onDismiss: () -> Unit) {
    val row = report.inspection
    val personal = row.takeIf { it.kind == DormitoryInspectionKind.Personal }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("检查详情") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(listOf(row.date, row.location).filter(String::isNotBlank).joinToString(" · "))
                InspectionCaption(row)
                DormitoryScore("宿舍检查情况", report.roomScore, Modifier.fillMaxWidth())
                Text("备注 · ${report.roomInspection?.remark.display()}")
                Text("违规类型 · ${report.roomInspection?.deductions.display()}")
                DormitoryScore("个人检查情况", report.personalScore, Modifier.fillMaxWidth())
                Text("个人卫生扣分 · ${personal?.deductions.display()}")
                DormitoryScore("总分", report.totalScore, Modifier.fillMaxWidth())
                Text("备注 · ${personal?.remark.display()}")
                if (report.hasAttachments) Text("检查图片可在学校原始页面查看。")
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}

private fun String?.display(): String = this?.ifBlank { "暂无" } ?: "未公布"
