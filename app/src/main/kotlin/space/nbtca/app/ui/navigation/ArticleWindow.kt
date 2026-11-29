package space.nbtca.app.ui.navigation

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.dp

/** Keep the reader laid out at its final size while the visible window expands from the tapped card. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ArticleWindow(
    cardBounds: Rect,
    onClosed: () -> Unit,
    content: @Composable (expanded: Boolean, onBack: () -> Unit) -> Unit
) {
    var closing by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val progress = remember { Animatable(0f) }
    val spec = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    LaunchedEffect(closing) {
        progress.animateTo(if (closing) 0f else 1f, spec)
        if (closing) onClosed() else expanded = true
    }
    val start = cardBounds.translate(-origin)
    Box(Modifier.fillMaxSize()
        .onGloballyPositioned { origin = it.positionInWindow() }
        // Own taps outside the expanding window so they cannot open a second article underneath.
        .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
        .drawWithCache {
            val full = Rect(Offset.Zero, size)
            val outline = Path()
            val radius = 20.dp.toPx()
            onDrawWithContent {
                val fraction = progress.value.coerceIn(0f, 1f)
                if (fraction == 1f) {
                    drawContent()
                } else {
                    outline.reset()
                    outline.addRoundRect(RoundRect(lerp(start, full, fraction), CornerRadius(radius * (1f - fraction))))
                    clipPath(outline) { this@onDrawWithContent.drawContent() }
                }
            }
        }
    ) {
        Box(Modifier.fillMaxSize().graphicsLayer {
            val fraction = progress.value.coerceIn(0f, 1f)
            val frame = lerp(start, Rect(Offset.Zero, size), fraction)
            val scale = maxOf(frame.width / size.width, frame.height / size.height)
            transformOrigin = TransformOrigin(0f, 0f)
            scaleX = scale
            scaleY = scale
            translationX = frame.left
            translationY = frame.top
            alpha = (fraction * 3f).coerceIn(0f, 1f)
        }) {
            content(expanded) { closing = true }
        }
    }
}
