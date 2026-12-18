package app.milaffat.ui.vault

import app.milaffat.ui.components.MDialog
import app.milaffat.ui.components.DialogConfirm
import app.milaffat.ui.components.DialogDismiss
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.milaffat.R
import app.milaffat.fs.Archives
import app.milaffat.fs.VaultBio
import app.milaffat.fs.VaultItem
import app.milaffat.ui.components.CircleButton
import app.milaffat.ui.components.FileBadge
import app.milaffat.ui.components.ScreenTopBar
import app.milaffat.ui.components.SectionLabel
import app.milaffat.ui.files.Format
import app.milaffat.ui.files.PasswordField
import app.milaffat.ui.theme.Inter
import app.milaffat.ui.theme.LabelCaps
import app.milaffat.ui.theme.M
import app.milaffat.ui.theme.Serif
import kotlinx.coroutines.launch

private val Navy = Color(0xFF14233A)

@Composable
fun VaultScreen(vm: VaultViewModel, onBack: () -> Unit, onOpenFile: (String) -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        vm.messages.collect { m ->
            snackbar.currentSnackbarData?.dismiss()
            val text = if (m.count != null) ctx.resources.getQuantityString(m.res, m.count, *m.args.toTypedArray())
            else ctx.getString(m.res, *m.args.toTypedArray())
            scope.launch { snackbar.showSnackbar(text) }
        }
    }
    val leave = { vm.close(); vm.clearPending(); onBack() }
    BackHandler { leave() }

    Scaffold(
        containerColor = M.colors.background,
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).systemBarsPadding()) {
            ScreenTopBar(stringResource(R.string.vault_title), onBack = leave) {
                if (ui.mode == VaultMode.OPEN) {
                    CircleButton(Icons.Outlined.Lock, stringResource(R.string.vault_lock), modifier = Modifier.testTag("vault_lock")) { vm.lock() }
                }
            }
            if (ui.busy) {
                LinearProgressIndicator(
                    progress = { ui.progress }, color = M.colors.gold, trackColor = M.colors.line,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).testTag("vault_busy"),
                )
                if (ui.busyName.isNotEmpty()) {
                    Text(ui.busyName, fontFamily = Inter, fontSize = 13.sp, color = M.colors.textMuted, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
                }
            }
            when (ui.mode) {
                VaultMode.SETUP -> SetupView(vm, ui)
                VaultMode.LOCKED -> LockedView(vm, ui)
                VaultMode.OPEN -> OpenView(vm, ui, onOpenFile)
            }
        }
    }

    if (ui.mode == VaultMode.OPEN && ui.pending.isNotEmpty() && !ui.busy) {
        MDialog(
            onDismissRequest = { vm.clearPending() },
            containerColor = M.colors.card,
            title = { Text(stringResource(R.string.vault_add_title), fontFamily = Serif, color = M.colors.text) },
            text = { Text(stringResource(R.string.vault_add_text, ui.pending.size), color = M.colors.textMuted) },
            confirmButton = {
                DialogConfirm(onClick = { vm.movePending() }, modifier = Modifier.testTag("vault_move")) {
                    Text(stringResource(R.string.vault_move).uppercase())
                }
            },
            dismissButton = { DialogDismiss(onClick = { vm.clearPending() }) { Text(stringResource(R.string.action_cancel).uppercase()) } },
        )
    }
}

@Composable
private fun LockBadge(open: Boolean = false) {
    Box(Modifier.size(84.dp).border(1.5.dp, M.colors.gold, CircleShape), contentAlignment = Alignment.Center) {
        Icon(if (open) Icons.Outlined.LockOpen else Icons.Outlined.Lock, null, tint = M.colors.gold, modifier = Modifier.size(38.dp))
    }
}

@Composable
private fun SetupView(vm: VaultViewModel, ui: VaultUi) {
    val c = M.colors
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    val mismatch = pw2.isNotEmpty() && pw != pw2
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(16.dp))
        LockBadge()
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.vault_create_title), fontFamily = Serif, fontSize = 26.sp, color = c.text)
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.vault_intro), fontFamily = Inter, fontSize = 15.sp, color = c.textMuted, textAlign = TextAlign.Center)
        Spacer(Modifier.height(20.dp))
        PasswordField(pw, { pw = it }, stringResource(R.string.arc_password), "vault_pw", show) { show = !show }
        val st = Archives.strength(pw)
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(4) { i -> Box(Modifier.weight(1f).height(4.dp).background(if (i < st) c.gold else c.line)) }
        }
        if (pw.isNotEmpty()) {
            Text(
                stringResource(when { st <= 1 -> R.string.arc_weak; st <= 2 -> R.string.arc_ok; else -> R.string.arc_strong }),
                fontFamily = Inter, fontSize = 13.sp, color = c.textMuted, modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(6.dp))
        PasswordField(pw2, { pw2 = it }, stringResource(R.string.arc_password2), "vault_pw2", show, null)
        if (mismatch) Text(stringResource(R.string.arc_mismatch), color = MaterialTheme.colorScheme.error, fontSize = 13.sp, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(14.dp))
        Text(
            stringResource(R.string.vault_forget_warning), fontFamily = Inter, fontSize = 14.sp, color = c.textMuted,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).border(1.dp, c.line, RoundedCornerShape(10.dp)).padding(14.dp),
        )
        Spacer(Modifier.height(18.dp))
        Button(
            onClick = { vm.create(pw.toCharArray()) },
            enabled = pw.isNotEmpty() && pw == pw2 && !ui.busy,
            modifier = Modifier.fillMaxWidth().height(52.dp).testTag("vault_create"), shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(containerColor = Navy),
        ) { Text(stringResource(R.string.vault_create_title).uppercase(), style = LabelCaps, color = Color.White) }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun LockedView(vm: VaultViewModel, ui: VaultUi) {
    val c = M.colors
    val ctx = LocalContext.current
    val activity = ctx as? FragmentActivity
    var pw by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    val bio = activity != null && VaultBio.enabled(ctx) && VaultBio.available(ctx)
    val title = stringResource(R.string.vault_bio_prompt)
    val cancel = stringResource(R.string.action_cancel)
    val bioUnlock = {
        if (activity != null) VaultBio.unlock(activity, title, cancel) { key -> if (key != null) vm.unlockWithKey(key) }
    }
    // Fråga direkt efter fingeravtryck om det är påslaget
    LaunchedEffect(Unit) { if (bio) bioUnlock() }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(32.dp))
        LockBadge()
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.vault_locked), fontFamily = Serif, fontSize = 26.sp, color = c.text)
        Spacer(Modifier.height(20.dp))
        PasswordField(pw, { pw = it }, stringResource(R.string.arc_password), "vault_unlock_pw", show) { show = !show }
        if (ui.wrongPassword) {
            Text(stringResource(R.string.vault_wrong), color = MaterialTheme.colorScheme.error, fontSize = 14.sp, modifier = Modifier.fillMaxWidth().testTag("vault_wrong"))
        }
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = { vm.unlock(pw.toCharArray()); pw = "" },
            enabled = pw.isNotEmpty() && !ui.busy,
            modifier = Modifier.fillMaxWidth().height(52.dp).testTag("vault_unlock"), shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(containerColor = Navy),
        ) { Text(stringResource(R.string.vault_unlock).uppercase(), style = LabelCaps, color = Color.White) }
        if (bio) {
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = { bioUnlock() }, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(50)) {
                Icon(Icons.Outlined.Fingerprint, null, tint = c.gold)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.vault_fingerprint).uppercase(), style = LabelCaps, color = c.text)
            }
        }
    }
}

@Composable
private fun OpenView(vm: VaultViewModel, ui: VaultUi, onOpenFile: (String) -> Unit) {
    val c = M.colors
    val ctx = LocalContext.current
    val activity = ctx as? FragmentActivity
    var deleting by remember { mutableStateOf<VaultItem?>(null) }
    var bioOn by remember { mutableStateOf(VaultBio.enabled(ctx)) }
    val bioAvailable = activity != null && VaultBio.available(ctx)
    val title = stringResource(R.string.vault_bio_prompt)
    val cancel = stringResource(R.string.action_cancel)

    LazyColumn(Modifier.fillMaxSize().testTag("vault_list"), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 88.dp)) {
        item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(c.card).border(1.dp, c.line, RoundedCornerShape(10.dp)).padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(48.dp).border(1.5.dp, c.gold, CircleShape), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.LockOpen, null, tint = c.gold)
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            pluralStringResource(R.plurals.vault_summary, ui.items.size, ui.items.size, Format.size(ctx, ui.items.sumOf { it.size })),
                            fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, color = c.text,
                            modifier = Modifier.testTag("vault_summary"),
                        )
                        Text(stringResource(R.string.vault_aes), fontFamily = Inter, fontSize = 13.sp, color = c.textMuted)
                    }
                }
                if (bioAvailable) {
                    HorizontalDivider(Modifier.padding(vertical = 12.dp), color = c.line)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Fingerprint, null, tint = c.gold)
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(R.string.vault_use_fingerprint), fontFamily = Inter, fontSize = 15.sp, color = c.text, modifier = Modifier.weight(1f))
                        Switch(
                            checked = bioOn,
                            onCheckedChange = { on ->
                                if (!on) { VaultBio.disable(ctx); bioOn = false }
                                else vm.masterKey()?.let { k ->
                                    VaultBio.enable(activity!!, k, title, cancel) { ok -> bioOn = ok }
                                }
                            },
                            colors = SwitchDefaults.colors(checkedTrackColor = Navy, checkedThumbColor = c.gold),
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            if (ui.items.isNotEmpty()) SectionLabel(stringResource(R.string.vault_files))
        }
        if (ui.items.isEmpty()) {
            item {
                Text(
                    stringResource(R.string.vault_empty), fontFamily = Inter, fontSize = 15.sp, color = c.textMuted, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp).testTag("vault_empty"),
                )
            }
        }
        items(ui.items, key = { it.id }) { item ->
            Row(
                Modifier.fillMaxWidth().clickable(enabled = !ui.busy) { vm.open(item, onOpenFile) }.padding(vertical = 10.dp).testTag("vault_item_${item.fileName}"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FileBadge(item.extension, size = 36.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.name, fontFamily = Inter, fontSize = 16.sp, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        Format.size(ctx, item.size) + " · " + Format.date(item.added),
                        fontFamily = Inter, fontSize = 13.sp, color = c.textMuted,
                    )
                }
                IconButton(onClick = { vm.restore(item) }, enabled = !ui.busy, modifier = Modifier.testTag("vault_restore_${item.fileName}")) {
                    Icon(Icons.Outlined.Restore, stringResource(R.string.vault_restore), tint = c.text)
                }
                IconButton(onClick = { deleting = item }, enabled = !ui.busy, modifier = Modifier.testTag("vault_delete_${item.fileName}")) {
                    Icon(Icons.Outlined.Delete, stringResource(R.string.action_delete), tint = c.text)
                }
            }
            HorizontalDivider(color = c.line)
        }
    }

    deleting?.let { item ->
        MDialog(
            onDismissRequest = { deleting = null },
            containerColor = c.card,
            title = { Text(stringResource(R.string.vault_delete_title), fontFamily = Serif, color = c.text) },
            text = { Text(stringResource(R.string.vault_delete_text, item.fileName), color = c.textMuted) },
            confirmButton = {
                DialogConfirm(onClick = { vm.delete(item); deleting = null }, modifier = Modifier.testTag("vault_delete_ok")) {
                    Text(stringResource(R.string.action_delete).uppercase())
                }
            },
            dismissButton = { DialogDismiss(onClick = { deleting = null }) { Text(stringResource(R.string.action_cancel).uppercase()) } },
        )
    }
}
