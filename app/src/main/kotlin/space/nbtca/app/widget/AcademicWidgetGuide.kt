package space.nbtca.app.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.view.LayoutInflater
import android.widget.TextView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import space.nbtca.app.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AcademicWidgetGuide(onDismiss: () -> Unit, onOpenTimetable: () -> Unit) {
    val context = LocalContext.current
    val manager = remember(context) { AppWidgetManager.getInstance(context) }
    var canPin by remember(manager) { mutableStateOf(manager?.isRequestPinAppWidgetSupported == true) }
    val widgetName = stringResource(R.string.academic_widget_name)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("把课表放到桌面", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "关闭引导")
                }
            }
            // Share the launcher's sample layout without exposing a student's actual schedule.
            AndroidView(
                modifier = Modifier.fillMaxWidth(),
                factory = { ctx ->
                    LayoutInflater.from(ctx).inflate(R.layout.academic_widget_preview, null).apply {
                        findViewById<TextView>(R.id.academic_widget_date).text = "示例"
                    }
                }
            )
            Text(
                "小组件显示今天剩余的课程。上课前 30 分钟会突出显示下一节课，考试当天优先显示考场和座位号。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            GuideStep("1", "同步本学期课表", "打开「课表」，点「立即同步」并选择本学期。已同步可跳过。")
            GuideStep("2", "添加「$widgetName」", "长按桌面空白处，打开「小组件」，找到「拔电关机」下的「$widgetName」并拖到桌面。")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(onClick = onOpenTimetable, modifier = Modifier.weight(1f)) {
                    Text("打开课表")
                }
                if (canPin) {
                    Button(
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val provider = ComponentName(context, AcademicWidgetProvider::class.java)
                            val requested = try {
                                manager.requestPinAppWidget(provider, null, null)
                            } catch (_: IllegalStateException) {
                                false
                            } catch (_: SecurityException) {
                                false
                            }
                            if (requested) onDismiss() else canPin = false
                        }
                    ) { Text("添加到桌面") }
                } else {
                    Button(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("知道了") }
                }
            }
        }
    }
}

@Composable
private fun GuideStep(number: String, title: String, description: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(number, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
