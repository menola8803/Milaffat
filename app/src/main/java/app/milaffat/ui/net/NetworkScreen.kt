package app.milaffat.ui.net

import app.milaffat.ui.components.MDialog
import app.milaffat.ui.components.DialogConfirm
import app.milaffat.ui.components.DialogDismiss
import androidx.activity.compose.BackHandler
import kotlinx.coroutines.withContext
import androidx.activity.result.IntentSenderRequest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.milaffat.R
import app.milaffat.net.ConnStore
import app.milaffat.net.Proto
import app.milaffat.net.RemoteConn
import app.milaffat.net.RemoteEntry
import app.milaffat.ui.components.CircleButton
import app.milaffat.ui.components.FileBadge
import app.milaffat.ui.components.FolderGlyph
import app.milaffat.ui.components.ScreenTopBar
import app.milaffat.ui.components.SectionLabel
import app.milaffat.ui.components.SettingDivider
import app.milaffat.ui.files.Format
import app.milaffat.ui.files.NameDialog
import app.milaffat.ui.theme.Inter
import app.milaffat.ui.theme.LabelCaps
import app.milaffat.ui.theme.M
import app.milaffat.ui.theme.Serif
import kotlinx.coroutines.launch

@Composable
fun NetworkScreen(vm: NetworkViewModel, onBack: () -> Unit, onOpenFile: (String) -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        vm.messages.collect { m ->
            snackbar.currentSnackbarData?.dismiss()
            scope.launch { snackbar.showSnackbar(m) }
        }
    }
    var consentFor by remember { mutableStateOf<RemoteConn?>(null) }
    val consentLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        val c = consentFor
        consentFor = null
        if (r.resultCode == android.app.Activity.RESULT_OK && c != null) vm.open(c)
    }
    LaunchedEffect(Unit) {
        vm.consent.collect { cn ->
            consentFor = cn.conn
            consentLauncher.launch(IntentSenderRequest.Builder(cn.intent).build())
        }
    }
    BackHandler {
        when {
            ui.conn == null -> onBack()
            !vm.up() -> vm.disconnect()
        }
    }
    Scaffold(
        containerColor = M.colors.background,
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad).systemBarsPadding()) {
            val conn = ui.conn
            if (conn == null) ConnectionList(vm, ui, onBack)
            else RemoteBrowser(vm, ui, conn, onOpenFile)
        }
    }
}

private enum class Filter { ALL, LAN, SERVER, CLOUD }

@Composable
private fun ConnectionList(vm: NetworkViewModel, ui: RemoteUi, onBack: () -> Unit) {
    val c = M.colors
    val conns by ConnStore.conns.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf(Filter.ALL) }
    var editing by remember { mutableStateOf<RemoteConn?>(null) }
    var adding by remember { mutableStateOf(false) }
    var addProto by remember { mutableStateOf(Proto.SMB) }

    val driveOn = app.milaffat.data.Settings.state.collectAsStateWithLifecycle().value.googleDrive
    val shown = conns.filter { driveOn || it.proto != Proto.GDRIVE }.filter {
        when (filter) {
            Filter.ALL -> true
            Filter.LAN -> it.proto.group == Proto.Group.LAN
            Filter.SERVER -> it.proto.group == Proto.Group.SERVER
            Filter.CLOUD -> it.proto.group == Proto.Group.CLOUD
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            ScreenTopBar(stringResource(R.string.net_title), onBack)
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Chip(stringResource(R.string.net_all), filter == Filter.ALL) { filter = Filter.ALL }
                Chip(stringResource(R.string.net_lan), filter == Filter.LAN) { filter = Filter.LAN }
                Chip(stringResource(R.string.net_server), filter == Filter.SERVER) { filter = Filter.SERVER }
                Chip(stringResource(R.string.net_cloud), filter == Filter.CLOUD) { filter = Filter.CLOUD }
            }
            Spacer(Modifier.height(10.dp))
            Card {
                if (shown.isEmpty()) {
                    Text(
                        stringResource(R.string.net_empty), color = c.textMuted, fontFamily = Inter, fontSize = 15.sp,
                        modifier = Modifier.padding(20.dp),
                    )
                }
                shown.forEachIndexed { i, conn ->
                    if (i > 0) SettingDivider()
                    ConnRow(
                        conn,
                        connecting = ui.connecting == conn.id,
                        onOpen = { vm.open(conn) },
                        onEdit = { editing = conn },
                    )
                }
            }
            if (filter == Filter.ALL || filter == Filter.CLOUD) {
                Spacer(Modifier.height(14.dp))
                Card {
                    SectionLabel(stringResource(R.string.net_cloud), Modifier.padding(start = 20.dp, top = 18.dp))
                    Row(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        RingIcon(Icons.Outlined.Cloud)
                        Spacer(Modifier.width(14.dp))
                        val hasDrive = conns.any { it.proto == Proto.GDRIVE }
                        Column(Modifier.weight(1f)) {
                            Text("Google Drive", fontFamily = Inter, fontSize = 17.sp, color = c.text)
                            Text(
                                stringResource(
                                    when {
                                        !driveOn -> R.string.net_drive_off
                                        hasDrive -> R.string.net_drive_ready
                                        else -> R.string.net_drive_none
                                    },
                                ),
                                fontFamily = Inter, fontSize = 13.sp, color = c.textMuted,
                                modifier = Modifier.testTag("net_drive_state"),
                            )
                        }
                        if (!driveOn) {
                            androidx.compose.material3.TextButton(
                                onClick = { app.milaffat.data.Settings.update { it.copy(googleDrive = true) } },
                                modifier = Modifier.testTag("net_drive_enable"),
                            ) { Text(stringResource(R.string.net_drive_enable), color = c.gold) }
                        } else if (!hasDrive) {
                            androidx.compose.material3.TextButton(
                                onClick = { addProto = Proto.GDRIVE; adding = true },
                                modifier = Modifier.testTag("net_drive_add"),
                            ) { Text(stringResource(R.string.net_drive_add), color = c.gold) }
                        }
                    }
                }
            }
            Spacer(Modifier.height(110.dp))
        }
        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .padding(24.dp)
                .size(64.dp)
                .clip(CircleShape)
                .background(c.card)
                .border(1.5.dp, c.gold, CircleShape)
                .clickable { addProto = Proto.SMB; adding = true }
                .testTag("net_add"),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Outlined.Add, stringResource(R.string.net_add), tint = c.gold, modifier = Modifier.size(32.dp)) }
    }

    if (adding || editing != null) {
        ConnDialog(
            vm = vm,
            initial = editing,
            startProto = addProto,
            onDismiss = { adding = false; editing = null },
            onSave = { ConnStore.save(it); adding = false; editing = null },
            onDelete = { ConnStore.delete(it.id); editing = null },
        )
    }
}

@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) {
    val c = M.colors
    Column(
        Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(c.card)
            .border(1.dp, c.line, RoundedCornerShape(12.dp)),
        content = content,
    )
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    val c = M.colors
    val shape = RoundedCornerShape(4.dp)
    Box(
        Modifier
            .clip(shape)
            .background(if (selected) c.surface else c.background)
            .border(1.dp, if (selected) c.gold else c.line, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
    ) { Text(label.uppercase(), style = LabelCaps, color = c.text) }
}

@Composable
private fun RingIcon(icon: ImageVector) {
    val c = M.colors
    Box(
        Modifier.size(48.dp).border(1.dp, c.line, CircleShape),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = c.text, modifier = Modifier.size(24.dp)) }
}

private fun iconFor(p: Proto): ImageVector = when (p.group) {
    Proto.Group.LAN -> Icons.Outlined.Dns
    Proto.Group.SERVER -> if (p == Proto.SFTP) Icons.Outlined.Computer else Icons.Outlined.Dns
    Proto.Group.CLOUD -> Icons.Outlined.Cloud
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConnRow(conn: RemoteConn, connecting: Boolean, onOpen: () -> Unit, onEdit: () -> Unit) {
    val c = M.colors
    Row(
        Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onOpen, onLongClick = onEdit)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RingIcon(iconFor(conn.proto))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(conn.name, fontFamily = Inter, fontSize = 17.sp, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(conn.subtitle, fontFamily = Inter, fontSize = 13.sp, color = c.textMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (connecting) {
            CircularProgressIndicator(Modifier.size(20.dp), color = c.gold, strokeWidth = 2.dp)
        } else {
            Text(
                "⋮", color = c.textMuted, fontSize = 22.sp,
                modifier = Modifier.clip(CircleShape).clickable(onClick = onEdit).padding(horizontal = 10.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun ConnDialog(
    vm: NetworkViewModel,
    initial: RemoteConn?,
    startProto: Proto = Proto.SMB,
    onDismiss: () -> Unit,
    onSave: (RemoteConn) -> Unit,
    onDelete: (RemoteConn) -> Unit,
) {
    val c = M.colors
    val scope = rememberCoroutineScope()
    var proto by remember { mutableStateOf(initial?.proto ?: startProto) }
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var host by remember { mutableStateOf(initial?.host ?: "") }
    var port by remember { mutableStateOf((initial?.port ?: Proto.SMB.defaultPort).toString()) }
    var path by remember { mutableStateOf(initial?.path ?: "") }
    var user by remember { mutableStateOf(initial?.user ?: "") }
    var pass by remember { mutableStateOf(initial?.password ?: "") }
    var typeMenu by remember { mutableStateOf(false) }
    var testState by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    val okText = stringResource(R.string.net_test_ok)
    val required = stringResource(R.string.net_required)
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val driveOn = app.milaffat.data.Settings.state.collectAsStateWithLifecycle().value.googleDrive
    val signedIn = stringResource(R.string.drive_signed_in)
    val signIn = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        val res = runCatching { com.google.android.gms.auth.api.identity.Identity.getAuthorizationClient(ctx).getAuthorizationResultFromIntent(r.data) }.getOrNull()
        @Suppress("DEPRECATION")
        val mail = res?.toGoogleSignInAccount()?.email
        if (res?.accessToken != null) {
            if (mail != null) host = mail
            if (name.isBlank()) name = "Google Drive"
            testState = signedIn
        } else testState = ctx.getString(R.string.drive_not_signed_in)
    }
    fun googleSignIn() {
        testing = true; testState = null
        scope.launch {
            val r = withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    com.google.android.gms.tasks.Tasks.await(
                        com.google.android.gms.auth.api.identity.Identity.getAuthorizationClient(ctx)
                            .authorize(app.milaffat.net.DriveAuth.request(host.ifBlank { null })),
                    )
                }
            }
            testing = false
            r.onSuccess { res ->
                if (res.hasResolution()) signIn.launch(IntentSenderRequest.Builder(res.pendingIntent!!).build())
                else {
                    @Suppress("DEPRECATION")
                    res.toGoogleSignInAccount()?.email?.let { host = it }
                    if (name.isBlank()) name = "Google Drive"
                    testState = signedIn
                }
            }.onFailure { testState = (it.message ?: it.javaClass.simpleName).take(160) }
        }
    }

    fun build(): RemoteConn? {
        if (proto == Proto.GDRIVE) {
            if (name.isBlank() || host.isBlank()) return null
            return RemoteConn(id = initial?.id ?: ConnStore.newId(), name = name.trim(), proto = proto, host = host.trim(), user = host.trim())
        }
        if (name.isBlank() || host.isBlank()) return null
        return RemoteConn(
            id = initial?.id ?: ConnStore.newId(),
            name = name.trim(),
            proto = proto,
            host = host.trim().removePrefix("smb://").removePrefix("sftp://").removePrefix("ftp://")
                .removePrefix("https://").removePrefix("http://").trimEnd('/'),
            port = port.toIntOrNull()?.takeIf { it in 1..65535 } ?: proto.defaultPort,
            path = path.trim(),
            user = user.trim(),
            password = pass,
            hostKey = if (initial != null && initial.host == host.trim() && initial.port.toString() == port) initial.hostKey else "",
        )
    }

    MDialog(
        onDismissRequest = onDismiss,
        containerColor = c.card,
        title = { Text(stringResource(if (initial == null) R.string.net_add else R.string.net_edit), fontFamily = Serif, color = c.text) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box {
                    OutlinedButton(onClick = { typeMenu = true }, modifier = Modifier.fillMaxWidth().testTag("f_type")) {
                        Text(stringResource(R.string.net_type) + ": " + proto.label, color = c.text)
                    }
                    DropdownMenu(expanded = typeMenu, onDismissRequest = { typeMenu = false }) {
                        Proto.entries.filter { driveOn || it != Proto.GDRIVE || initial?.proto == Proto.GDRIVE }.forEach { p ->
                            DropdownMenuItem(text = { Text(p.label) }, onClick = {
                                if (port == proto.defaultPort.toString()) port = p.defaultPort.toString()
                                proto = p
                                typeMenu = false
                            })
                        }
                    }
                }
                Field(name, { name = it }, stringResource(R.string.net_name), "f_name")
                if (proto == Proto.GDRIVE) {
                    Field(host, { host = it }, stringResource(R.string.drive_account), "f_account", KeyboardType.Email)
                    Button(
                        onClick = { googleSignIn() }, enabled = !testing,
                        modifier = Modifier.fillMaxWidth().testTag("f_google"),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF14233A)),
                    ) { Text(stringResource(R.string.drive_sign_in), color = Color.White) }
                    Text(stringResource(R.string.drive_info), fontSize = 13.sp, color = c.textMuted)
                    if (testing) CircularProgressIndicator(Modifier.size(18.dp), color = c.gold, strokeWidth = 2.dp)
                    testState?.let { Text(it, fontSize = 13.sp, color = if (it == signedIn) Color(0xFF2E9E5B) else MaterialTheme.colorScheme.error, modifier = Modifier.testTag("f_test_result")) }
                } else {
                Field(host, { host = it }, stringResource(R.string.net_host), "f_host", KeyboardType.Uri)
                Field(port, { port = it.filter(Char::isDigit).take(5) }, stringResource(R.string.net_port), "f_port", KeyboardType.Number)
                Field(
                    path, { path = it },
                    stringResource(if (proto == Proto.SMB) R.string.net_path_smb else R.string.net_path), "f_path", KeyboardType.Uri,
                )
                Field(user, { user = it }, stringResource(R.string.net_user), "f_user")
                Field(pass, { pass = it }, stringResource(R.string.net_password), "f_pass", KeyboardType.Password, password = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        enabled = !testing,
                        onClick = {
                            val conn = build()
                            if (conn == null) { testState = required; return@TextButton }
                            testing = true
                            testState = null
                            scope.launch {
                                val err = vm.test(conn)
                                testing = false
                                testState = err ?: okText
                            }
                        },
                    ) { Text(stringResource(R.string.net_test), color = c.gold) }
                    if (testing) CircularProgressIndicator(Modifier.size(18.dp), color = c.gold, strokeWidth = 2.dp)
                    testState?.let {
                        Text(
                            it, fontSize = 13.sp, color = if (it == okText) Color(0xFF2E9E5B) else MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(start = 6.dp).testTag("f_test_result"),
                        )
                    }
                }
                }
                if (initial != null) {
                    TextButton(onClick = { onDelete(initial) }) {
                        Text(stringResource(R.string.net_remove_conn), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            DialogConfirm(onClick = { build()?.let(onSave) ?: run { testState = required } }) {
                Text(stringResource(R.string.net_save).uppercase())
            }
        },
        dismissButton = { DialogDismiss(onClick = onDismiss) { Text(stringResource(R.string.action_cancel).uppercase()) } },
    )
}

@Composable
private fun Field(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    tag: String,
    keyboard: KeyboardType = KeyboardType.Text,
    password: Boolean = false,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard, autoCorrectEnabled = false),
        visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        modifier = Modifier.fillMaxWidth().testTag(tag),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RemoteBrowser(vm: NetworkViewModel, ui: RemoteUi, conn: RemoteConn, onOpenFile: (String) -> Unit) {
    val c = M.colors
    val ctx = LocalContext.current
    var newFolder by remember { mutableStateOf(false) }
    var actionsFor by remember { mutableStateOf<RemoteEntry?>(null) }
    var confirmDelete by remember { mutableStateOf<RemoteEntry?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.upload(it) }

    Column(Modifier.fillMaxSize()) {
        ScreenTopBar(conn.name, onBack = { if (!vm.up()) vm.disconnect() }) {
            CircleButton(Icons.Outlined.Upload, stringResource(R.string.net_upload), gold = true) { picker.launch(arrayOf("*/*")) }
            CircleButton(Icons.Outlined.CreateNewFolder, stringResource(R.string.new_folder)) { newFolder = true }
            CircleButton(Icons.Outlined.LinkOff, stringResource(R.string.net_disconnect)) { vm.disconnect() }
        }
        Text(
            conn.proto.label + " · " + conn.host + "  /" + ui.path,
            style = LabelCaps, color = c.gold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
        )
        if (ui.busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = c.gold, trackColor = c.line)
        else Spacer(Modifier.height(4.dp))
        if (ui.entries.isEmpty() && !ui.busy) {
            Text(
                stringResource(R.string.net_folder_empty), color = c.textMuted, fontFamily = Inter,
                modifier = Modifier.padding(24.dp),
            )
        }
        LazyColumn(Modifier.fillMaxSize().testTag("remote_list"), contentPadding = PaddingValues(bottom = 88.dp)) {
            items(ui.entries, key = { it.path }) { e ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .combinedClickable(
                            onClick = {
                                if (ui.busy) return@combinedClickable
                                if (e.isDir) vm.cd(e.path) else vm.fetchToOpen(e, onOpenFile)
                            },
                            onLongClick = { actionsFor = e },
                        )
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                        if (e.isDir) FolderGlyph(28.dp) else FileBadge(e.extension, 28.dp)
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(e.name, fontFamily = Inter, fontSize = 16.sp, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val sub = buildList {
                            if (e.modified > 0) add(Format.date(e.modified))
                            if (!e.isDir) add(Format.size(ctx, e.size))
                        }.joinToString(" · ")
                        if (sub.isNotEmpty()) Text(sub, fontFamily = Inter, fontSize = 13.sp, color = c.textMuted)
                    }
                }
                HorizontalDivider(color = c.line, thickness = 0.5.dp, modifier = Modifier.padding(start = 64.dp))
            }
        }
    }

    if (newFolder) {
        NameDialog(
            title = stringResource(R.string.new_folder),
            initial = "",
            confirm = stringResource(R.string.net_save),
            onDismiss = { newFolder = false },
            onConfirm = { n, _ -> newFolder = false; vm.mkdir(n.trim()) },
        )
    }
    actionsFor?.let { e ->
        MDialog(
            onDismissRequest = { actionsFor = null },
            containerColor = c.card,
            title = { Text(e.name, fontFamily = Serif, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column {
                    if (!e.isDir) {
                        TextButton(onClick = { actionsFor = null; vm.download(e) }) { Text(stringResource(R.string.net_download), color = c.text) }
                    }
                    TextButton(onClick = { actionsFor = null; confirmDelete = e }) {
                        Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = { DialogDismiss(onClick = { actionsFor = null }) { Text(stringResource(R.string.action_cancel).uppercase()) } },
        )
    }
    confirmDelete?.let { e ->
        MDialog(
            onDismissRequest = { confirmDelete = null },
            containerColor = c.card,
            title = { Text(stringResource(R.string.net_delete_q, e.name), fontFamily = Serif, color = c.text) },
            confirmButton = {
                DialogConfirm(onClick = { confirmDelete = null; vm.delete(e) }) {
                    Text(stringResource(R.string.action_delete).uppercase())
                }
            },
            dismissButton = { DialogDismiss(onClick = { confirmDelete = null }) { Text(stringResource(R.string.action_cancel).uppercase()) } },
        )
    }
}

