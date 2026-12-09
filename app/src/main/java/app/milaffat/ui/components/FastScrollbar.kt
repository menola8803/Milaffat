package app.milaffat.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.milaffat.ui.theme.Inter
import app.milaffat.ui.theme.M
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Hjälp för rullningslisten (ren logik, testbar). */
object Scrollbar {
    /** Vilken rad som hör till en position 0..1 längs listen. */
    fun itemFor(fraction: Float, count: Int): Int =
        if (count <= 0) 0 else (fraction.coerceIn(0f, 1f) * (count - 1)).toInt().coerceIn(0, count - 1)

    /** Var tummen ska stå (0..1) för den första synliga raden. */
    fun fractionFor(firstVisible: Int, count: Int): Float =
        if (count <= 1) 0f else (firstVisible.toFloat() / (count - 1)).coerceIn(0f, 1f)
}

/**
 * Rullningslist längs högra kanten: dra i den för att snabbt flytta i långa listor.
 * Medan man drar visas en bubbla med var man är, t.ex. "320 / 1770".
 */
@Composable
fun FastScrollbar(state: LazyListState, count: Int = -1, modifier: Modifier = Modifier, tag: String = "scrollbar") {
    val total by remember(count) { derivedStateOf { if (count >= 0) count else state.layoutInfo.totalItemsCount } }
    FastScrollbarImpl(state, total, modifier, tag)
}

@Composable
private fun FastScrollbarImpl(state: LazyListState, count: Int, modifier: Modifier, tag: String) {
    val c = M.colors
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val canScroll by remember { derivedStateOf { state.canScrollForward || state.canScrollBackward } }
    if (!canScroll || count < 2) return
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var visible by remember { mutableStateOf(false) }
    val first by remember { derivedStateOf { state.firstVisibleItemIndex } }
    LaunchedEffect(first, dragging) {
        visible = true
        if (!dragging) { delay(1800); visible = false }
    }
    val fraction = if (dragging) dragFraction else Scrollbar.fractionFor(first, count)
    val thumbH = 56.dp
    BoxWithConstraints(
        modifier
            .width(14.dp) // smal, så att markeringsringarna bredvid går att trycka på
            .testTag(tag)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f) }
            .pointerInput(count) {
                fun jump(y: Float) {
                    val track = (size.height - with(density) { thumbH.toPx() }).coerceAtLeast(1f)
                    dragFraction = ((y - with(density) { thumbH.toPx() } / 2) / track).coerceIn(0f, 1f)
                    scope.launch { state.scrollToItem(Scrollbar.itemFor(dragFraction, count)) }
                }
                detectVerticalDragGestures(
                    onDragStart = { dragging = true; jump(it.y) },
                    onDragEnd = { dragging = false },
                    onDragCancel = { dragging = false },
                ) { change, _ -> change.consume(); jump(change.position.y) }
            }

    ) {
        val trackPx = with(density) { (maxHeight - thumbH).toPx() }.coerceAtLeast(0f)
        AnimatedVisibility(visible || dragging, enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize()) {
                Box(
                    Modifier
                        .offset { IntOffset(0, (trackPx * fraction).toInt()) }
                        .align(Alignment.TopEnd)
                        .padding(end = 2.dp)
                        .size(width = 6.dp, height = thumbH)
                        .clip(RoundedCornerShape(3.dp))
                        .background(if (dragging) c.gold else c.gold.copy(alpha = 0.6f))
                        .testTag("${tag}_thumb"),
                )
            }
        }
        if (dragging) {
            val pos = Scrollbar.itemFor(dragFraction, count) + 1
            Box(
                Modifier
                    .offset { IntOffset(-with(density) { 96.dp.roundToPx() }, (trackPx * fraction).toInt()) }
                    .clip(RoundedCornerShape(16.dp))
                    .background(c.gold)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .testTag("${tag}_bubble"),
            ) { Text("$pos / $count", fontFamily = Inter, fontSize = 14.sp, color = c.card) }
        }
    }
}
