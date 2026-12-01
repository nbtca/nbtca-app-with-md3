package space.nbtca.app.widget

import android.app.AlarmManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect

@Composable
internal fun WidgetTimingSetting() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val context = LocalContext.current
    var show by remember { mutableStateOf(false) }
    LifecycleResumeEffect(context) {
        show = AcademicWidgetProvider.hasWidgets(context) &&
            !context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
        onPauseOrDispose { }
    }
    if (show) {
        TextButton(onClick = {
            val uri = Uri.fromParts("package", context.packageName, null)
            try {
                context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, uri))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(context, "请在系统设置中允许本应用设置闹钟和提醒", Toast.LENGTH_LONG).show()
            }
        }) {
            Text("允许小组件准时切换")
        }
    }
}
