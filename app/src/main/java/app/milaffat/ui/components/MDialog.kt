package app.milaffat.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.milaffat.ui.theme.Inter
import app.milaffat.ui.theme.M
import app.milaffat.ui.theme.Serif

/**
 * Dialogruta i Milaffats stil: rubrik i serif, text i Inter och runda knappar
 * (guld för OK, kantlinje för Avbryt) sida vid sida.
 * Samma parametrar som AlertDialog så att alla dialoger ser likadana ut.
 */
@Composable
fun MDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    @Suppress("UNUSED_PARAMETER") containerColor: Color = Color.Unspecified,
    properties: DialogProperties = DialogProperties(),
) {
    val c = M.colors
    Dialog(onDismissRequest = onDismissRequest, properties = properties) {
        Surface(
            modifier.widthIn(min = 280.dp, max = 560.dp),
            shape = RoundedCornerShape(22.dp),
            color = c.card,
            contentColor = c.text,
            border = BorderStroke(1.dp, c.line),
        ) {
            Column(Modifier.testTag("m_dialog").padding(start = 22.dp, end = 22.dp, top = 22.dp, bottom = 18.dp)) {
                if (title != null) {
                    ProvideTextStyle(TextStyle(fontFamily = Serif, fontWeight = FontWeight.Bold, fontSize = 23.sp, color = c.text)) { title() }
                    Spacer(Modifier.height(14.dp))
                }
                if (text != null) {
                    Box(Modifier.weight(1f, fill = false)) {
                        CompositionLocalProvider(LocalContentColor provides c.text) {
                            ProvideTextStyle(TextStyle(fontFamily = Inter, fontSize = 15.sp, color = c.text)) { text() }
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (dismissButton != null) Box(Modifier.weight(1f)) { dismissButton() }
                    Box(Modifier.weight(1f)) { confirmButton() }
                }
            }
        }
    }
}

private val ButtonText = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 12.sp, letterSpacing = 1.8.sp, textAlign = TextAlign.Center)

/** Guldknapp för det man vill göra (OK, Skapa, Radera …). */
@Composable
fun DialogConfirm(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    val c = M.colors
    Button(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
        enabled = enabled,
        shape = RoundedCornerShape(50),
        colors = ButtonDefaults.buttonColors(
            containerColor = c.gold, contentColor = c.background,
            disabledContainerColor = c.gold.copy(alpha = 0.35f), disabledContentColor = c.background.copy(alpha = 0.7f),
        ),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
    ) { ProvideTextStyle(ButtonText) { content() } }
}

/** Knapp med kantlinje för Avbryt/Stäng. */
@Composable
fun DialogDismiss(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    val c = M.colors
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp),
        enabled = enabled,
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, c.gold),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = c.text),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
    ) { ProvideTextStyle(ButtonText) { content() } }
}
