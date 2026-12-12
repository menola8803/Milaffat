package app.milaffat.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.CreateNewFolder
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Var mapparna finns: på telefonen/en disk eller på en server. Sökvägar använder "/". */
interface FolderSource {
    val root: String
    /** Namnen på mapparna direkt i [path]. */
    fun folders(path: String): List<String>
    fun mkdir(path: String, name: String)
    fun child(path: String, name: String) = if (path.isEmpty()) name else path.trimEnd('/') + "/" + name
    fun parent(path: String): String = path.trimEnd('/').substringBeforeLast('/', "").let { if (it.isEmpty() && path.startsWith("/")) "/" else it }
    /** Sökvägen som visas för användaren. */
    fun label(path: String): String = path
}

/** Mappar på telefonen eller en disk. */
class LocalFolders(override val root: String, private val rootLabel: String = File(root).name) : FolderSource {
    override fun folders(path: String) =
        File(path).listFiles { f -> f.isDirectory && !f.name.startsWith(".") }.orEmpty().map { it.name }.sortedBy { it.lowercase() }

    override fun mkdir(path: String, name: String) {
        if (!File(path, name).mkdirs() && !File(path, name).isDirectory) throw java.io.IOException(name)
    }

    override fun child(path: String, name: String) = File(path, name).path
    override fun parent(path: String) = File(path).parent ?: root
    override fun label(path: String) = (listOf(rootLabel) + path.removePrefix(root).split('/').filter { it.isNotEmpty() }).joinToString(" › ")
}

/** Enkel mappväljare för telefonen: bläddra bland mappar och tryck på [confirmLabel]. */
@Composable
fun FolderPickerDialog(start: String, root: String, confirmLabel: String, onDismiss: () -> Unit, onPick: (String) -> Unit) =
    FolderPickerDialog(remember(root) { LocalFolders(root) }, start, confirmLabel, onDismiss, onPick)

/** Mappväljare: bläddra, skapa ny mapp, och välj. Fungerar för telefon, diskar och servrar. */
@Composable
fun FolderPickerDialog(source: FolderSource, start: String, confirmLabel: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val c = M.colors
    val scope = rememberCoroutineScope()
    var current by remember { mutableStateOf(start) }
    var folders by remember { mutableStateOf<List<String>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var naming by remember { mutableStateOf(false) }
    LaunchedEffect(current) { onMain {
        folders = null
        val r = withContext(Dispatchers.IO) { runCatching { source.folders(current) } }
        folders = r.getOrDefault(emptyList())
        error = r.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName }
    } }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.card,
        modifier = Modifier.testTag("folder_picker"),
        title = {
            Column {
                Text(stringResource(R.string.pick_folder), fontFamily = Serif, color = c.text)
                MiddleText(source.label(current), TextStyle(fontFamily = Inter, fontSize = 13.sp), c.textMuted, Modifier.testTag("picker_path"))
            }
        },
        text = {
            val list = rememberLazyListState()
            Box(Modifier.heightIn(max = 380.dp)) {
                LazyColumn(state = list, modifier = Modifier.testTag("picker_list")) {
                    if (current.trimEnd('/') != source.root.trimEnd('/')) {
                        item {
                            Row(
                                Modifier.fillMaxWidth().clickable { current = source.parent(current) }.padding(vertical = 10.dp).testTag("picker_up"),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Outlined.ArrowUpward, null, tint = c.gold)
                                Spacer(Modifier.width(12.dp))
                                Text(stringResource(R.string.action_up), color = c.text)
                            }
                        }
                    }
                    item {
                        Row(
                            Modifier.fillMaxWidth().clickable { naming = true }.padding(vertical = 10.dp).testTag("picker_new"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.CreateNewFolder, null, tint = c.gold)
                            Spacer(Modifier.width(12.dp))
                            Text(stringResource(R.string.new_folder), color = c.gold)
                        }
                    }
                    if (folders == null) item { CircularProgressIndicator(color = c.gold, modifier = Modifier.padding(12.dp).size(24.dp)) }
                    error?.let { e -> item { Text(stringResource(R.string.operation_failed, e), color = c.textMuted, fontSize = 13.sp) } }
                    items(folders.orEmpty(), key = { it }) { name ->
                        Row(
                            Modifier.fillMaxWidth().clickable { current = source.child(current, name) }.padding(vertical = 10.dp).testTag("picker_$name"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FolderGlyph(22.dp)
                            Spacer(Modifier.width(12.dp))
                            MiddleText(name, TextStyle(fontFamily = Inter, fontSize = 15.sp), c.text, Modifier.weight(1f))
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
    if (naming) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { naming = false },
            containerColor = c.card,
            title = { Text(stringResource(R.string.new_folder), fontFamily = Serif, color = c.text) },
            text = {
                OutlinedTextField(name, { name = it }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("picker_new_name"))
            },
            confirmButton = {
                TextButton(
                    enabled = name.isNotBlank() && '/' !in name && name.trim() != "." && name.trim() != "..",
                    modifier = Modifier.testTag("picker_new_ok"),
                    onClick = {
                        val n = name.trim()
                        naming = false
                        scope.launch {
                            val r = withContext(Dispatchers.IO) { runCatching { source.mkdir(current, n) } }
                            if (r.isSuccess) current = source.child(current, n)
                            else error = r.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName }
                        }
                    },
                ) { Text(stringResource(R.string.action_ok), color = c.gold) }
            },
            dismissButton = { TextButton(onClick = { naming = false }) { Text(stringResource(R.string.action_cancel), color = c.text) } },
        )
    }
}
