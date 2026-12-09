package app.milaffat.ui.components

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp

/**
 * Kortar ett namn i mitten så att slutet (filändelsen) alltid syns:
 * "HMA-OSS-ZYGISK-HideMyApplist-v1.zip" → "HMA-OSS-ZYG…v1.zip".
 */
object MiddleEllipsis {
    const val DOTS = "…"

    /** Hur många tecken från slutet som alltid ska synas: ändelsen och några tecken före. */
    fun tailLength(name: String): Int {
        val dot = name.lastIndexOf('.')
        val ext = if (dot > 0 && name.length - dot <= 9) name.length - dot else 0
        return (ext + 4).coerceAtMost(name.length)
    }

    /**
     * Ren logik (testbar utan skärm): kortar [text] tills [fits] säger ja.
     * Behåller slutet ([tailLength]) och så mycket som möjligt av början.
     */
    fun shorten(text: String, fits: (String) -> Boolean): String {
        if (text.isEmpty() || fits(text)) return text
        var tail = tailLength(text)
        // Om inte ens slutet får plats, korta slutet också
        while (tail > 1 && !fits(DOTS + text.takeLast(tail))) tail--
        val end = text.takeLast(tail)
        var lo = 0
        var hi = text.length - tail
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (fits(text.take(mid) + DOTS + end)) lo = mid else hi = mid - 1
        }
        return text.take(lo) + DOTS + end
    }

    fun shorten(measurer: TextMeasurer, text: String, style: TextStyle, maxPx: Int): String =
        shorten(text) { s ->
            measurer.measure(s, style, maxLines = 1, softWrap = false, constraints = Constraints()).size.width <= maxPx
        }
}

private fun Modifier.fullName(text: String) =
    clearAndSetSemantics { this.text = androidx.compose.ui.text.AnnotatedString(text) }

/** Text på en rad som kortas i mitten när den inte får plats. */
@Composable
fun MiddleText(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier, maxWidth: Dp? = null) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    if (maxWidth != null) {
        val px = with(density) { maxWidth.roundToPx() }
        val shown = remember(text, style, px) { MiddleEllipsis.shorten(measurer, text, style, px) }
        // Hela namnet i semantiken: skärmläsare och tester ser det fulla namnet även när det visas kortat.
        Text(shown, style = style, color = color, maxLines = 1, softWrap = false, modifier = modifier.fullName(text))
    } else {
        BoxWithConstraints(modifier.fullName(text)) {
            val px = constraints.maxWidth
            val shown = remember(text, style, px) { MiddleEllipsis.shorten(measurer, text, style, px) }
            Text(shown, style = style, color = color, maxLines = 1, softWrap = false)
        }
    }
}
