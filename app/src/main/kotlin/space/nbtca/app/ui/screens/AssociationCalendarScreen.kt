package space.nbtca.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import space.nbtca.app.ui.components.RefreshableList
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Schedule
import space.nbtca.app.ui.components.OfflineBanner
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import space.nbtca.app.core.model.AssociationCalendar
import space.nbtca.app.core.model.AssociationEvent
import space.nbtca.app.core.network.ApiClient
import space.nbtca.app.core.util.formatChinaDateTime
import space.nbtca.app.core.util.htmlUnescape
import space.nbtca.app.core.util.withoutPlaceholders
import space.nbtca.app.ui.components.ContentCard
import space.nbtca.app.ui.theme.AppThemeColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssociationCalendarScreen(
    calendar: AssociationCalendar?,
    apiClient: ApiClient,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var data by remember { mutableStateOf(calendar) }
    var isLoading by remember { mutableStateOf(calendar == null) }

    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }

    suspend fun load(forceRefresh: Boolean) {
        isLoading = true
        try {
            error = null
            apiClient.getAssociationCalendar(forceRefresh)
                .onSuccess { data = it }
                .onFailure { error = it.message ?: "活动日历加载失败" }
        } finally {
            isLoading = false
        }
    }
    LaunchedEffect(calendar) {
        if (calendar == null) load(false) else data = calendar
    }

    BackHandler { onBack() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            TopAppBar(
                title = { Text("协会活动日历", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AppThemeColors.surface)
            )
        }
    ) { padding ->
        RefreshableList(
            isRefreshing = isLoading,
            onRefresh = { scope.launch { load(true) } },
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(vertical = 8.dp)
        ) {
            error?.let { message -> item { OfflineBanner(message) } }
            if (data?.events.isNullOrEmpty() && !isLoading && error == null) item {
                Column(
                    modifier = Modifier.fillParentMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        Icons.Default.Event,
                        contentDescription = null,
                        modifier = Modifier.size(52.dp),
                        tint = AppThemeColors.textSecondary
                    )
                    Text(
                        "近期暂无公开活动安排",
                        modifier = Modifier.padding(top = 12.dp),
                        color = AppThemeColors.textSecondary
                    )
                }
            }
            data?.name?.takeIf { it.isNotBlank() }?.let { name ->
                item {
                    Text(
                        text = name,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                        fontSize = 13.sp,
                        color = AppThemeColors.textSecondary
                    )
                }
            }
            // ics 的周期性活动会产生多条相同 UID，key 必须带下标，否则 Compose 会
            // 抛 "Key ... was already used" 直接崩溃；占位日程（「新建日程」）直接隐藏。
            itemsIndexed(
                data?.events.orEmpty().withoutPlaceholders(),
                key = { index, event -> "${event.id}#$index" }
            ) { _, event ->
                EventCard(event) {
                    if (event.url.isNotBlank()) openUrl(context, event.url)
                }
            }
        }
    }
}

@Composable
private fun EventCard(event: AssociationEvent, onClick: () -> Unit) {
    ContentCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = htmlUnescape(event.title),
                modifier = Modifier.weight(1f),
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = AppThemeColors.textPrimary
            )
            if (event.url.isNotBlank()) {
                Icon(
                    Icons.Default.OpenInBrowser,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        if (event.description.isNotBlank()) {
            Text(
                text = htmlUnescape(event.description),
                modifier = Modifier.padding(top = 6.dp),
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = AppThemeColors.textSecondary
            )
        }
        Box(
            modifier = Modifier
                .padding(vertical = 10.dp)
                .fillMaxWidth()
                .height(1.dp)
                .background(AppThemeColors.divider)
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Default.Schedule,
                contentDescription = null,
                modifier = Modifier.size(13.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = buildString {
                    append(formatChinaDateTime(event.start))
                    if (event.end != null) append(" — ").append(formatChinaDateTime(event.end))
                },
                fontSize = 12.sp,
                color = AppThemeColors.textSecondary
            )
        }
    }
}
