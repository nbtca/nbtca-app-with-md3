package space.nbtca.app.ui.navigation

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

private data class Location(val tab: Int, val page: String, val depth: Int, val order: Int)

private val LocalReport = staticCompositionLocalOf<(String, Int, Int) -> Unit> { { _, _, _ -> } }

@Composable
internal fun ReportPage(page: String, depth: Int = 0, order: Int = 0) {
    val report = LocalReport.current
    SideEffect { report(page, depth, order) }
}

/** Animate the current page only, so outgoing WebViews and back handlers are disposed immediately. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PageMotionHost(tab: Int, modifier: Modifier, content: @Composable () -> Unit) {
    var location by remember { mutableStateOf<Location?>(null) }
    var previous by remember { mutableStateOf<Location?>(null) }
    var direction by remember { mutableIntStateOf(1) }
    val progress = remember { Animatable(1f) }
    val spec = MaterialTheme.motionScheme.slowEffectsSpec<Float>()
    val layoutDirection = LocalLayoutDirection.current
    val destination = location
    LaunchedEffect(destination) {
        if (destination == null) return@LaunchedEffect
        val from = previous
        previous = destination
        if (from == null || coroutineContext[MotionDurationScale]?.scaleFactor == 0f) {
            progress.snapTo(1f)
            return@LaunchedEffect
        }
        direction = compareValuesBy(destination, from, Location::tab, Location::depth, Location::order)
            .let { if (it < 0) -1 else 1 }
        progress.snapTo(0f)
        progress.animateTo(1f, spec)
    }
    val report = remember(tab) {
        { page: String, depth: Int, order: Int -> location = Location(tab, page, depth, order) }
    }
    Box(modifier.clipToBounds().graphicsLayer {
        alpha = 0.45f + progress.value * 0.55f
        translationX = (1f - progress.value) * 16.dp.toPx() * direction *
            if (layoutDirection == LayoutDirection.Rtl) -1 else 1
    }) {
        CompositionLocalProvider(LocalReport provides report) { content() }
    }
}
