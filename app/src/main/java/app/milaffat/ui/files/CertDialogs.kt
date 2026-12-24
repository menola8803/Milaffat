package app.milaffat.ui.files

import app.milaffat.ui.components.MDialog
import app.milaffat.ui.components.DialogConfirm
import app.milaffat.ui.components.DialogDismiss
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.milaffat.R
import app.milaffat.fs.CertInfo
import app.milaffat.fs.Certs
import app.milaffat.ui.theme.Inter
import app.milaffat.ui.theme.LabelCaps
import app.milaffat.ui.theme.M
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Val för certifikat och filtyper som Android inte känner till. */
@Composable
fun OpenChoiceDialog(name: String, cert: Boolean, onDismiss: () -> Unit, onCert: () -> Unit, onText: () -> Unit, onOther: () -> Unit) {
    val options = buildList {
        if (cert) add(Triple(R.string.open_as_cert, onCert, "open_cert"))
        add(Triple(R.string.open_as_text, onText, "open_text"))
        add(Triple(R.string.open_external, onOther, "open_other"))
        if (!cert) add(Triple(R.string.open_as_cert, onCert, "open_cert"))
    }
    MDialog(
        onDismissRequest = onDismiss,
        containerColor = M.colors.card,
        modifier = Modifier.testTag("open_choice"),
        title = { DialogTitle(name) },
        text = {
            Column {
                options.forEach { (label, action, tag) ->
                    Text(
                        stringResource(label),
                        color = M.colors.text,
                        modifier = Modifier.fillMaxWidth().clickable(onClick = action).padding(vertical = 14.dp).testTag(tag),
                    )
                    HorizontalDivider(color = M.colors.line)
                }
            }
        },
        confirmButton = { DialogDismiss(onClick = onDismiss) { Text(stringResource(R.string.action_cancel).uppercase()) } },
    )
}

/** Visa certifikat: ägare, utfärdare och giltighet. Frågar efter lösenord först för .p12/.pfx. */
@Composable
fun CertDialog(path: String, onDismiss: () -> Unit) {
    val c = M.colors
    val file = remember(path) { File(path) }
    var password by remember { mutableStateOf<CharArray?>(null) }
    var askPw by remember { mutableStateOf(if (Certs.needsPassword(file.extension)) false else null) }
    var certs by remember { mutableStateOf<List<CertInfo>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(path, password, askPw == null) {
        if (askPw != null) return@LaunchedEffect
        val r = withContext(Dispatchers.IO) { runCatching { Certs.read(file, password) } }
        // Resultatet sätts på huvudtråden
        withContext(Dispatchers.Main.immediate) {
            r.onSuccess { certs = it }.onFailure { e ->
                if (e is Certs.PasswordException) askPw = e.wrong else error = e.message ?: e.javaClass.simpleName
            }
        }
    }
    askPw?.let { wrong ->
        ArchivePasswordDialog(file.name, wrong, onDismiss = onDismiss, confirmLabel = R.string.action_ok) { pw ->
            password = pw
            askPw = null
        }
        return
    }
    MDialog(
        onDismissRequest = onDismiss,
        containerColor = c.card,
        modifier = Modifier.testTag("cert_dialog"),
        title = { DialogTitle(file.name) },
        text = {
            val list = certs
            when {
                error != null -> Text(stringResource(R.string.cert_error, error!!), color = c.textMuted, modifier = Modifier.testTag("cert_error"))
                list == null -> CircularProgressIndicator(color = c.gold)
                else -> SelectionContainer {
                    Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                        val now = System.currentTimeMillis()
                        list.forEachIndexed { i, ci ->
                            if (i > 0) HorizontalDivider(color = c.line, modifier = Modifier.padding(vertical = 10.dp))
                            CertField(R.string.cert_subject, ci.subject, "cert_subject_$i")
                            CertField(R.string.cert_issuer, if (ci.selfSigned) stringResource(R.string.cert_self_signed) else ci.issuer, "cert_issuer_$i")
                            CertField(
                                R.string.cert_valid,
                                "${Format.fullDate(ci.notBefore)} – ${Format.fullDate(ci.notAfter)}\n" +
                                    stringResource(if (ci.validAt(now)) R.string.cert_valid_now else R.string.cert_not_valid_now),
                                "cert_valid_$i",
                            )
                            CertField(R.string.cert_key, ci.keyInfo + if (ci.hasPrivateKey) "\n" + stringResource(R.string.cert_has_private_key) else "", "cert_key_$i")
                            CertField(R.string.cert_serial, ci.serial, "cert_serial_$i")
                            CertField(R.string.cert_sha256, ci.sha256, "cert_sha_$i", mono = true)
                        }
                    }
                }
            }
        },
        confirmButton = { DialogConfirm(onClick = onDismiss) { Text(stringResource(R.string.action_ok).uppercase()) } },
    )
}

@Composable
private fun CertField(label: Int, value: String, tag: String, mono: Boolean = false) {
    Column(Modifier.padding(vertical = 4.dp)) {
        Text(stringResource(label).uppercase(), style = LabelCaps, color = M.colors.gold)
        Text(
            value,
            color = M.colors.text,
            fontFamily = if (mono) FontFamily.Monospace else Inter,
            fontSize = if (mono) 11.sp else 14.sp,
            modifier = Modifier.testTag(tag),
        )
    }
}

/** Avgör när Milaffat ska fråga hur en fil ska öppnas i stället för att lämna den till en annan app. */
object OpenRouting {
    /** Okänd filtyp: ingen ändelse, eller en ändelse som Android inte har någon filtyp (MIME) för. */
    fun unknown(ext: String, mimeFor: (String) -> String? = { android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(it) }): Boolean =
        ext.isEmpty() || mimeFor(ext.lowercase()) == null
}
