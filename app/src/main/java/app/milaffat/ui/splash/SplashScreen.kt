package app.milaffat.ui.splash

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.milaffat.R
import app.milaffat.ui.theme.Amiri
import app.milaffat.ui.theme.Inter
import app.milaffat.ui.theme.M
import app.milaffat.ui.theme.Serif
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

/**
 * Slutlig startbild: ملفات i mitten, svaga mappar där filer hoppar fram och tillbaka,
 * lodrät guldlinje och "Milaffat" längst ner. Ingen sol, måne, moln eller stjärnor.
 */
@Composable
fun SplashScreen(onFinished: () -> Unit) {
    val c = M.colors
    val bg = if (c.isDark) Color(0xFF101C2E) else Color(0xFFF4EFE6)
    val gold = if (c.isDark) Color(0xFFC99A3A) else Color(0xFFB8892F)
    val folderColor = gold.copy(alpha = if (c.isDark) 0.28f else 0.25f)

    val fade = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        fade.animateTo(1f, tween(450))
        delay(1700)
        fade.animateTo(0f, tween(300))
        onFinished()
    }
    val t by rememberInfiniteTransition(label = "files").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart),
        label = "t",
    )

    // Startbilden ritas alltid vänster-till-höger, oavsett språk
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    Box(Modifier.fillMaxSize().background(bg).alpha(fade.value)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val h = maxHeight
            // Lodrät guldlinje
            Box(
                Modifier
                    .offset(x = 44.dp, y = h * 0.13f)
                    .width(1.dp)
                    .height(h * 0.87f - 64.dp)
                    .background(gold),
            )
            // ملفات i mitten
            Text(
                "مِلَفَّات",
                fontFamily = Amiri,
                fontSize = 104.sp,
                color = gold,
                modifier = Modifier.align(Alignment.Center).offset(y = (-24).dp),
            )
            // Mappar och filer som hoppar
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(110.dp)
                    .align(Alignment.TopStart)
                    .offset(y = h * 0.66f),
            ) {
                val w = size.width
                val folderW = 64.dp.toPx()
                val folderH = 60.dp.toPx()
                val leftX = w * 0.15f
                val rightX = w * 0.85f - folderW
                val baseY = 40.dp.toPx()
                drawFolder(Offset(leftX, baseY), folderW, folderH, folderColor)
                drawFolder(Offset(rightX, baseY), folderW, folderH, folderColor)
                // Tre filer med olika fas, två åt höger och en åt vänster
                val phases = listOf(0f to true, 0.33f to false, 0.66f to true)
                for ((ph, toRight) in phases) {
                    val p = (t + ph) % 1f
                    val eased = (1 - kotlin.math.cos(p * PI).toFloat()) / 2f
                    val from = leftX + folderW * 0.35f
                    val to = rightX + folderW * 0.35f
                    val x = if (toRight) from + (to - from) * eased else to + (from - to) * eased
                    val y = baseY + 8.dp.toPx() - sin(p * PI).toFloat() * 46.dp.toPx()
                    val a = when {
                        p < 0.12f -> p / 0.12f
                        p > 0.88f -> (1f - p) / 0.12f
                        else -> 1f
                    }
                    drawFile(Offset(x, y), 18.dp.toPx(), folderColor.copy(alpha = folderColor.alpha * a))
                }
            }
            // Namnet längst ner
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 66.dp, end = 24.dp, bottom = 64.dp),
            ) {
                Text("Milaffat", fontFamily = Serif, fontSize = 54.sp, color = c.text, lineHeight = 56.sp)
                Spacer(Modifier.height(10.dp))
                Text(stringResource(R.string.tagline), fontFamily = Inter, fontSize = 13.sp, color = c.textMuted, letterSpacing = 0.5.sp)
            }
        }
    }
}
}

private fun DrawScope.drawFolder(at: Offset, w: Float, h: Float, color: Color) {
    val stroke = Stroke(width = 2.dp.toPx())
    val tab = h * 0.14f
    val path = Path().apply {
        moveTo(at.x, at.y + tab)
        lineTo(at.x + w * 0.35f, at.y + tab)
        lineTo(at.x + w * 0.45f, at.y)
        lineTo(at.x + w, at.y)
        lineTo(at.x + w, at.y + h)
        lineTo(at.x, at.y + h)
        close()
    }
    drawPath(path, color, style = stroke)
    drawLine(color, Offset(at.x, at.y + tab * 2.2f), Offset(at.x + w, at.y + tab * 2.2f), 1.4.dp.toPx())
}

private fun DrawScope.drawFile(at: Offset, w: Float, color: Color) {
    val h = w * 1.25f
    val fold = w * 0.32f
    translate(at.x, at.y) {
        val path = Path().apply {
            moveTo(0f, 0f)
            lineTo(w - fold, 0f)
            lineTo(w, fold)
            lineTo(w, h)
            lineTo(0f, h)
            close()
            moveTo(w - fold, 0f)
            lineTo(w - fold, fold)
            lineTo(w, fold)
        }
        drawPath(path, color, style = Stroke(width = 1.6.dp.toPx()))
    }
}

