package space.nbtca.app.ui.screens

import space.nbtca.app.ui.navigation.ReportPage

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import space.nbtca.app.core.academic.SchoolCookieSession
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import space.nbtca.app.core.auth.AuthManager
import space.nbtca.app.core.config.AppearanceSettings
import space.nbtca.app.ui.components.ContentCard
import space.nbtca.app.ui.theme.AppThemeColors
import space.nbtca.app.ui.theme.supportsWallpaperColors

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ProfileScreen(
    authManager: AuthManager,
    academicStore: space.nbtca.app.core.academic.AcademicStore,
    appearance: AppearanceSettings,
    onClearCache: suspend () -> Unit,
    onAppearanceChange: (AppearanceSettings) -> Unit
) {
    val context = LocalContext.current
    val auth by authManager.state.collectAsState()
    val colors = MaterialTheme.colorScheme
    var showAppearance by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    var showLogin by rememberSaveable { mutableStateOf(false) }

    var showAboutDialog by remember { mutableStateOf(false) }
    var showAcademicDialog by remember { mutableStateOf(false) }
    var showUpdateDialog by rememberSaveable { mutableStateOf(false) }
    var clearingCache by remember { mutableStateOf(false) }
    var cacheMessage by remember { mutableStateOf<String?>(null) }
    val appVersion = space.nbtca.app.BuildConfig.VERSION_NAME
    val updateScope = androidx.compose.runtime.rememberCoroutineScope()
    // 学号可能被外部修改，用状态跟踪以便对话框关闭后立即刷新展示
    var academicBound by remember { mutableStateOf(academicStore.studentId) }
    var academicSession by remember {
        mutableStateOf(academicStore.studentId.isNotBlank() && SchoolCookieSession.hasAcademicCookies())
    }
    var showCampusLogin by remember { mutableStateOf(false) }
    var academicSigningOut by remember { mutableStateOf(false) }
    var academicSignOutFailed by remember { mutableStateOf(false) }

    val page = when {
        showLogin -> "login"
        showAppearance -> "appearance"
        showCampusLogin -> "school-login"
        else -> "profile"
    }
    ReportPage(page, depth = if (page == "profile") 0 else 1)

    if (showLogin) {
        LoginScreen(
            authManager = authManager,
            onClose = { showLogin = false }
        )
        return
    }
    if (showAppearance) {
        AppearanceScreen(appearance, onAppearanceChange, onBack = { showAppearance = false })
        return
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = { Text("个人中心", fontWeight = FontWeight.Bold) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AppThemeColors.surface)
            )
        }
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(bottom = 36.dp)
        ) {
            item {
                ContentCard(
                    margin = PaddingValues(16.dp),
                    padding = PaddingValues(20.dp)
                ) {
                    val profile = auth.profile
                    if (auth.isLoggedIn && profile != null) {
                        Row(verticalAlignment = Alignment.Top) {
                            Box(
                                modifier = Modifier
                                    .size(68.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (!profile.avatar.isNullOrEmpty()) {
                                    AsyncImage(
                                        model = profile.avatar,
                                        contentDescription = null,
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Crop
                                    )
                                } else {
                                    Icon(Icons.Default.Person, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(40.dp))
                                }
                            }
                            Spacer(modifier = Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = profile.name,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = AppThemeColors.textPrimary
                                )
                                Text(
                                    text = profile.email,
                                    modifier = Modifier.padding(top = 4.dp),
                                    fontSize = 13.sp,
                                    color = AppThemeColors.textSecondary
                                )
                                androidx.compose.foundation.layout.FlowRow(
                                    modifier = Modifier.padding(top = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    val roles = profile.roles.ifEmpty { listOf("认证用户") }
                                    roles.forEach { role ->
                                        Box(
                                            modifier = Modifier
                                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f), RoundedCornerShape(8.dp))
                                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                        ) {
                                            Text(
                                                text = role,
                                                color = MaterialTheme.colorScheme.primary,
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                    }
                                }
                            }
                            IconButton(onClick = { authManager.logout() }) {
                                Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "退出登录", tint = Color.Gray)
                            }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier.size(48.dp).clip(CircleShape)
                                        .background(colors.primaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.Person, contentDescription = null, tint = colors.onPrimaryContainer)
                                }
                                Column {
                                    Text("未登录 NBTCA 账号", style = MaterialTheme.typography.titleLarge)
                                    Text(
                                        "登录后可预约维修和查看工单",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.onSurfaceVariant
                                    )
                                }
                            }
                            Button(onClick = { showLogin = true }) { Text("登录 / 注册") }
                        }
                    }
                }
            }

            item { GroupLabel("设置") }

            item {
                ContentCard(margin = PaddingValues(horizontal = 16.dp, vertical = 4.dp), padding = PaddingValues(0.dp)) {
                    SettingRow(
                        icon = Icons.Default.Brightness6,
                        title = "外观",
                        subtitle = appearance.mode.label + " · " +
                            if (appearance.dynamicColor && supportsWallpaperColors) "壁纸配色"
                            else appearance.palette.label,
                        trailing = { Icon(Icons.Default.ChevronRight, contentDescription = null) }
                    ) { showAppearance = true }
                    HorizontalDivider(modifier = Modifier.padding(start = 56.dp), color = AppThemeColors.divider)
                    SettingRow(
                        icon = Icons.Default.SystemUpdate,
                        title = "检查更新",
                        subtitle = "当前版本 $appVersion",
                        trailing = { Icon(Icons.Default.ChevronRight, contentDescription = null, tint = Color.Gray) }
                    ) { showUpdateDialog = true }
                    HorizontalDivider(modifier = Modifier.padding(start = 56.dp), color = AppThemeColors.divider)
                    SettingRow(
                        icon = Icons.Default.DeleteOutline,
                        title = "清除缓存",
                        subtitle = if (clearingCache) "正在清理…" else cacheMessage ?: "清理图片、页面和网络缓存，保留账号与课表",
                        enabled = !clearingCache
                    ) {
                        if (!clearingCache) {
                            clearingCache = true
                            updateScope.launch {
                                try {
                                    onClearCache()
                                    cacheMessage = "缓存已清除"
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    cacheMessage = "部分缓存未能清除，点按重试"
                                } finally {
                                    clearingCache = false
                                }
                            }
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(start = 56.dp), color = AppThemeColors.divider)
                    SettingRow(
                        icon = Icons.Default.School,
                        title = "教务系统账号",
                        subtitle = buildString {
                            if (academicBound.isNotEmpty()) append("学号: $academicBound")
                            append(if (academicBound.isNotEmpty()) " · " else "")
                            append(if (academicSession) "已登录" else "未登录")
                        },
                        trailing = { Icon(Icons.Default.ChevronRight, contentDescription = null, tint = Color.Gray) }
                    ) {
                        academicSignOutFailed = false
                        showAcademicDialog = true
                    }
                }
            }

            item { GroupLabel("社团开源生态") }

            item {
                ContentCard(margin = PaddingValues(horizontal = 16.dp, vertical = 4.dp), padding = PaddingValues(0.dp)) {
                    SettingRow(
                        icon = Icons.Default.Code,
                        title = "GitHub @nbtca 组织主页",
                        subtitle = "浏览协会开源项目与代码仓库",
                        trailing = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp), tint = Color.Gray) }
                    ) { openUrl(context, "https://github.com/nbtca") }
                    HorizontalDivider(modifier = Modifier.padding(start = 56.dp), color = AppThemeColors.divider)
                    SettingRow(
                        icon = Icons.Default.Language,
                        title = "拔电关机官方网站 (nbtca.space)",
                        subtitle = "浏览网页端完整版图文与活动展示",
                        trailing = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp), tint = Color.Gray) }
                    ) { openUrl(context, "https://nbtca.space") }
                    HorizontalDivider(modifier = Modifier.padding(start = 56.dp), color = AppThemeColors.divider)
                    SettingRow(
                        icon = Icons.Default.Info,
                        title = "关于 NBTCA",
                        trailing = { Icon(Icons.Default.ChevronRight, contentDescription = null, tint = Color.Gray) }
                    ) { showAboutDialog = true }
                }
            }
        }
    }

    if (showUpdateDialog) AppUpdateDialog(appVersion) { showUpdateDialog = false }

    if (showAcademicDialog) {
        AlertDialog(
            onDismissRequest = { if (!academicSigningOut) showAcademicDialog = false },
            title = { Text("教务系统账号") },
            text = {
                Column {
                    Text("教务同步和寝室文明查询共用此账号，退出会同时清除两者的登录状态。")
                    Text(
                        text = if (academicSession) {
                            "教务会话：已登录" + (if (academicBound.isNotBlank()) "（学号 $academicBound）" else "")
                        } else {
                            "教务会话：未登录"
                        },
                        color = if (academicSession) MaterialTheme.colorScheme.primary else AppThemeColors.textSecondary
                    )
                    if (academicSignOutFailed) {
                        Text("未能清除教务会话，请重试", color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !academicSigningOut,
                    onClick = {
                        showAcademicDialog = false
                        showCampusLogin = true
                    }
                ) { Text("登录") }
            },
            dismissButton = {
                TextButton(
                    enabled = !academicSigningOut,
                    onClick = {
                        academicSigningOut = true
                        academicSignOutFailed = false
                        updateScope.launch {
                            try {
                                academicStore.signOut()
                                academicBound = ""
                                academicSession = false
                                showAcademicDialog = false
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                academicSignOutFailed = true
                            } finally {
                                academicSigningOut = false
                            }
                        }
                    }
                ) { Text(if (academicSigningOut) "登出中…" else "登出") }
            }
        )
    }

    if (showCampusLogin) {
        CampusLoginScreen(
            store = academicStore,
            onBack = { showCampusLogin = false },
            onLoggedIn = {
                academicSession = true
                academicBound = academicStore.studentId
                showCampusLogin = false
            }
        )
    }

    if (showAboutDialog) {
        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            title = { Text("关于 拔电关机 (NBTCA)") },
            text = {
                Column {
                    Text("NBTCA Android App v$appVersion", fontWeight = FontWeight.Bold)
                    Text(
                        "“To be at the intersection of technology and liberal arts.”",
                        modifier = Modifier.padding(top = 8.dp),
                        fontStyle = FontStyle.Italic
                    )
                    Text(
                        "浙大宁波理工学院 计算机协会 官方开源移动客户端。\n整合 Newsroom 资讯、Saturday 维修系统、基础设施监测等服务。",
                        modifier = Modifier.padding(top = 12.dp)
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showAboutDialog = false }) { Text("关闭") } }
        )
    }
}

@Composable
private fun GroupLabel(text: String) {
    Text(
        text = text,
        modifier = Modifier.padding(start = 20.dp, end = 16.dp, top = 10.dp, bottom = 4.dp),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface
    )
}

@Composable
private fun SettingRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String? = null,
    enabled: Boolean = true,
    trailing: @Composable (() -> Unit)? = null,
    onClick: (() -> Unit)? = null
) {
    ListItem(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick == null) Modifier else Modifier.clickable(enabled = enabled, onClick = onClick)),
        headlineContent = { Text(title) },
        supportingContent = subtitle?.let { label -> { Text(label) } },
        leadingContent = { Icon(icon, contentDescription = null) },
        trailingContent = trailing,
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    )
}
