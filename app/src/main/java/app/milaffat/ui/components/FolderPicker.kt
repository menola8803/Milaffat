package app.milaffat.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.milaffat.R
import app.milaffat.ui.theme.Inter
import app.milaffat.ui.theme.M
import app.milaffat.ui.theme.Serif
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Enkel mappväljare: bläddra bland mappar och tryck på [confirmLabel]. */
@Composable
fun FolderPickerDialog(start: String, root: String, confirmLabel: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val c = M.colors
    var current by remember { mutableStateOf(start) }
    var folders by remember { mutableStateOf<List<File>>(emptyList()) }
    LaunchedEffect(current) {
        folders = withContext(Dispatchers.IO) {
            File(current).listFiles { f -> f.isDirectory && !f.name.startsWith(".") }.orEmpty().sortedBy { it.name.lowercase() }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.card,
        modifier = Modifier.testTag("folder_picker"),
        title = {
            Column {
                Text(stringResource(R.string.pick_folder), fontFamily = Serif, color = c.text)
                MiddleText(
                    current.removePrefix(root).trimStart('/').ifEmpty { File(root).name.ifEmpty { "/" } },
                    TextStyle(fontFamily = Inter, fontSize = 13.sp), c.textMuted, Modifier.testTag("picker_path"),
                )
            }
        },
        text = {
            val list = rememberLazyListState()
            Box(Modifier.heightIn(max = 380.dp)) {
                LazyColumn(state = list, modifier = Modifier.testTag("picker_list")) {
                    if (current != root) {
                        item {
                            Row(
                                Modifier.fillMaxWidth().clickable { current = File(current).parent ?: root }.padding(vertical = 10.dp).testTag("picker_up"),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Outlined.ArrowUpward, null, tint = c.gold)
                                Spacer(Modifier.width(12.dp))
                                Text(stringResource(R.string.action_up), color = c.text)
                            }
                        }
                    }
                    items(folders, key = { it.path }) { f ->
                        Row(
                            Modifier.fillMaxWidth().clickable { current = f.path }.padding(vertical = 10.dp).testTag("picker_${f.name}"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FolderGlyph(22.dp)
                            Spacer(Modifier.width(12.dp))
                            MiddleText(f.name, TextStyle(fontFamily = Inter, fontSize = 15.sp), c.text, Modifier.weight(1f))
                        }
                    }
                }
                FastScrollbar(list, modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(), tag = "picker_scrollbar")
            }
        },
        confirmButton = {
            TextButton(onClick = { onPick(current) }, modifier = Modifier.testTag("picker_ok")) { Text(confirmLabel, color = c.gold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel), color = c.text) } },
    )
}
