package space.nbtca.app.ui.screens

import space.nbtca.app.ui.components.RefreshableList
import space.nbtca.app.ui.navigation.ReportPage

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import space.nbtca.app.core.card.CardClient
import space.nbtca.app.core.card.MemberCardData
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jsoup.nodes.Document
import space.nbtca.app.core.card.CardAuthorizationException
import space.nbtca.app.core.card.CardEventPage
import space.nbtca.app.core.card.CardHome
import space.nbtca.app.core.card.CardRepository
import space.nbtca.app.core.card.CardLoginRequired
import space.nbtca.app.core.card.CardMembershipRequired
import space.nbtca.app.ui.components.ContentCard
import space.nbtca.app.ui.theme.AppThemeColors

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CardScreen() {
    var path by remember { mutableStateOf("/me") }
    var eventBackPath by remember { mutableStateOf("/e") }
    var doc by remember { mutableStateOf<Document?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<Exception?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var forceRefresh by remember { mutableStateOf(false) }
    var usingCachedCopy by remember { mutableStateOf(false) }
    var login by remember { mutableStateOf(false) }
    var renewSession by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val repository = remember(context) { CardRepository.getInstance(context) }
    val imageLoader = rememberCardImageLoader()
    val config = LocalConfiguration.current
    val cardWidth = minOf(config.screenWidthDp - 64f, (config.screenHeightDp - 300f) / 1.4f).coerceAtLeast(180f).dp
    val scope = rememberCoroutineScope()
    fun navigate(next: String) {
        if (submitting) return
        if (next.startsWith("/e/") && (path == "/me" || path == "/e")) eventBackPath = path
        path = next
        forceRefresh = false
        usingCachedCopy = false
        doc = null
        error = null
        notice = null
    }
    fun refreshPage() {
        forceRefresh = true
        refresh++
    }
    fun showLogin(renew: Boolean = false) {
        renewSession = renew
        login = true
        doc = null
        error = null
        notice = null
        usingCachedCopy = false
    }
    val detail = path.startsWith("/e/") || path.startsWith("/members/")
    // The three tabs share a single scaffold; only its detail screens change the global route.
    val page = when {
        login -> "login"
        editing -> "edit"
        detail -> path
        else -> "card"
    }
    ReportPage(page, depth = if (page == "card") 0 else 1)

    if (login) {
        CardLoginScreen(renewSession, onClose = { login = false }, onLoggedIn = { login = false; refreshPage() })
        return
    }
    LaunchedEffect(path, refresh) {
        val bypassCache = forceRefresh
        forceRefresh = false
        loading = true
        error = null
        if (path.startsWith("/e/")) doc = null
        try {
            val page = repository.load(path, forceRefresh = bypassCache) { cached ->
                if (doc == null) doc = cached
            }
            doc = page.document
            usingCachedCopy = page.usingCachedCopy
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            doc = null
            usingCachedCopy = false
            error = failure
        } finally {
            loading = false
        }
    }
    // A displayed pass is re-read so redeemed/expired codes are not kept on screen.
    LaunchedEffect(path, doc) {
        if (path.startsWith("/e/") && doc?.selectFirst("[data-ticket]") != null) {
            delay(15000)
            refresh++
        }
    }
    val sections = listOf("/me" to "我的卡片", "/e" to "活动券", "/members" to "社员墙")
    val activeSection = sections.indexOfFirst { (route, _) -> path == route || path.startsWith("$route/") }
    fun navigateUp() = navigate(if (path.startsWith("/members/")) "/members" else eventBackPath)
    BackHandler(detail, onBack = ::navigateUp)
    fun post(fields: Map<String,String>) {
        if (submitting || loading) return
        submitting = true
        scope.launch {
            try {
                doc = repository.claim(path, fields)
                notice = "已更新活动券状态"
                error = null
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                if (failure is CardAuthorizationException) doc = null
                error = failure
            }
            finally { submitting = false }
        }
    }
    val home = remember(path, doc) { if (path == "/me") doc?.let { CardHome.parse(it) } else null }
    val events = remember(path, doc) { if (path == "/e") doc?.let { CardEventPage.parse(it) } else null }
    val members = remember(path, doc) { if (path == "/members") doc?.let(MemberCardData::parseWall) else null }
    if (editing && home is CardHome.Member) {
        CardEditScreen(doc!!, imageLoader, repository, onBack = { editing = false }, onWebEditRequired = {
            doc = it
            usingCachedCopy = false
            editing = false
            notice = "检测到已绑定吧唧，本次未保存。请在 Card 网页重新修改并保存。"
        }, onSaved = {
            doc = it
            usingCachedCopy = false
            editing = false
            notice = "卡片已保存"
        })
        return
    }
    Scaffold(topBar = {
        Column {
            TopAppBar(
                title = { Text("Card", style = MaterialTheme.typography.titleLargeEmphasized) },
                navigationIcon = {
                    if (detail) {
                        IconButton(onClick = ::navigateUp) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                        }
                    }
                },
                actions = {
                    Box {
                        IconButton(onClick = { menu = true }, enabled = !submitting) { Icon(Icons.Default.MoreVert, "Card 菜单") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text("重新授权") },
                                onClick = {
                                    menu = false
                                    showLogin(renew = true)
                                }
                            )
                        }
                    }
                }
            )
            if (!detail && activeSection >= 0) {
                SecondaryTabRow(selectedTabIndex = activeSection) {
                    sections.forEachIndexed { index, (route, label) ->
                        Tab(
                            selected = activeSection == index,
                            onClick = { if (path != route) navigate(route) },
                            enabled = !submitting,
                            text = { Text(label) }
                        )
                    }
                }
            }
        }
    }) { padding ->
        RefreshableList(
            isRefreshing = loading,
            onRefresh = { if (!submitting) refreshPage() },
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = 24.dp)
        ) {
            error?.let { failure ->
                item {
                    val authorizationRequired = failure is CardLoginRequired
                    val membershipRequired = failure is CardMembershipRequired
                    val reauthorize = failure is CardAuthorizationException && !authorizationRequired
                    ContentCard {
                        Text(
                            when {
                                authorizationRequired -> "需要 Card 授权"
                                membershipRequired -> "当前 Card 会话缺少社员权限"
                                else -> "无法载入 Card"
                            },
                            style = MaterialTheme.typography.titleMediumEmphasized
                        )
                        Text(
                            if (authorizationRequired) "登录后可查看社员卡、活动券和社员墙。"
                            else failure.message ?: "请稍后重试。",
                            Modifier.padding(top = 8.dp),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { showLogin(renew = reauthorize) }) {
                                Text(if (reauthorize) "重新授权" else "登录 Card")
                            }
                            TextButton(onClick = ::refreshPage) { Text("重试") }
                        }
                    }
                }
            }
            if (usingCachedCopy) item {
                Text("暂时无法更新，正在显示上次加载的内容。", Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall, color = AppThemeColors.textSecondary)
            }
            notice?.let { item { Text(it, Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.primary) } }
            val current = doc
            if (current != null) {
                if (path == "/e") {
                    if (events?.upcoming.isNullOrEmpty()) item {
                        Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            TicketVisual(null, Modifier.width(cardWidth), preview = true)
                            Text("近期暂无活动", Modifier.padding(top = 20.dp), fontWeight = FontWeight.Bold)
                            Text("有新活动时，可在这里领取专属活动券", style = MaterialTheme.typography.bodySmall, color = AppThemeColors.textSecondary)
                        }
                    }
                    cardEventRows(events?.upcoming.orEmpty(), ::navigate)
                    events?.pastTitle?.let { title ->
                        item {
                            Text(title, Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                        cardEventRows(events.past, ::navigate)
                    }
                } else if (members != null) {
                    if (members.isEmpty()) {
                        item { ContentCard { Text("暂无社员卡") } }
                    } else {
                        item { Text("${members.size} 位社员", Modifier.padding(horizontal = 20.dp, vertical = 12.dp), color = AppThemeColors.textSecondary, style = MaterialTheme.typography.bodySmall) }
                    }
                    items(members.chunked(2)) { row ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            row.forEach { card ->
                                MemberCardVisual(card, imageLoader, Modifier.weight(1f), compact = true, onClick = { navigate(card.path) })
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                } else if (path == "/me" && home is CardHome.Guest) {
                    guestCardHome(home, ::navigate)
                } else if (path == "/me" || path.startsWith("/members/")) {
                    current.selectFirst(".card.full")?.let { card -> item {
                        Column(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            MemberCardVisual(MemberCardData.parse(card), imageLoader, Modifier.width(cardWidth))
                            Text("点击翻面 · 轻拖查看光泽", Modifier.padding(top = 20.dp), style = MaterialTheme.typography.bodySmall, color = AppThemeColors.textSecondary)
                            if (path == "/me" && home is CardHome.Member) {
                                Button(onClick = {
                                    if (home.hasPairedBadge) {
                                        try {
                                            uriHandler.openUri(CardClient.ORIGIN + "/me")
                                        } catch (_: IllegalArgumentException) {
                                            notice = "无法打开浏览器，请访问 ${CardClient.ORIGIN}/me"
                                        }
                                    } else {
                                        editing = true
                                    }
                                }, enabled = !loading && !usingCachedCopy, modifier = Modifier.padding(top = 12.dp)) {
                                    Text(if (home.hasPairedBadge) "在网页装扮并同步吧唧" else "装扮我的卡片")
                                }
                                if (home.hasPairedBadge) {
                                    Text("网页保存后会同步吧唧，返回 App 后可下拉刷新。",
                                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                                        style = MaterialTheme.typography.bodySmall, color = AppThemeColors.textSecondary)
                                }
                            }
                        }
                    } }
                } else if (path.startsWith("/e/")) {
                    current.selectFirst(".pass-card.full")?.let { pass -> item {
                        Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { TicketVisual(pass, Modifier.width(cardWidth)) }
                    } }
                    item { ContentCard {
                        Text(current.selectFirst(".info h1")?.text().orEmpty(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text(current.selectFirst(".info > .chip")?.text().orEmpty(), color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(vertical = 8.dp))
                        Text(current.selectFirst(".when")?.text().orEmpty())
                        current.selectFirst(".summary")?.text()?.let { Text(it, Modifier.padding(vertical = 12.dp)) }
                        current.select(".timeline li").forEach { Text(it.text(), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 4.dp)) }
                    } }
                    item { ContentCard {
                        Text("我的活动券", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(current.selectFirst(".who .name")?.text().orEmpty())
                        CardRepository.ticketNotice(current)?.let { Text(it, modifier = Modifier.padding(vertical = 8.dp)) }
                        if (current.selectFirst("form.claim") != null) {
                            val parsed = remember(current) { runCatching { CardRepository.claimFields(current) } }
                            val claimFields = parsed.getOrNull().orEmpty()
                            val values = remember(current) { mutableStateMapOf<String,String>().apply { claimFields.forEach { put(it.name,it.value) } } }
                            parsed.exceptionOrNull()?.message?.let { Text(it,color=MaterialTheme.colorScheme.error) }
                            claimFields.filterNot { it.hidden }.forEach { field ->
                                OutlinedTextField(values[field.name].orEmpty(), { values[field.name]=it.take(field.maxLength) },
                                    label={Text(field.label + if(field.required) " *" else "")},singleLine=true,
                                    modifier=Modifier.fillMaxWidth().padding(top=8.dp),enabled=!submitting)
                            }
                            Button(onClick = { post(values.toMap()) }, enabled = !submitting && !loading && parsed.isSuccess && claimFields.all { !it.required || !values[it.name].isNullOrBlank() }) { Text(if (submitting) "正在领取…" else "领取活动券") }
                        } else if (current.selectFirst(".act a[href^=/login]") != null) {
                            Button(onClick = { showLogin() }) { Text("登录后领取") }
                        }
                    } }
                }
            }
        }
    }
}
