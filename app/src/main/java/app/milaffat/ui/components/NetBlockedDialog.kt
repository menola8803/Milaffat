package app.milaffat.ui.components

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import app.milaffat.R
import app.milaffat.ui.theme.M
import app.milaffat.ui.theme.Serif

/** Visas när telefonen har nät men Milaffat inte får använda det. */
@Composable
fun NetBlockedDialog(onOpen: () -> Unit, onDismiss: () -> Unit) {
    val c = M.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.card,
        modifier = Modifier.testTag("net_dialog"),
        title = { Text(stringResource(R.string.net_dialog_title), fontFamily = Serif, color = c.text) },
        text = { Text(stringResource(R.string.net_dialog_text), color = c.text) },
        confirmButton = {
            TextButton(onClick = onOpen, modifier = Modifier.testTag("net_dialog_open")) {
                Text(stringResource(R.string.net_open_settings), color = c.gold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag("net_dialog_later")) {
                Text(stringResource(R.string.net_not_now), color = c.textMuted)
            }
        },
    )
}
