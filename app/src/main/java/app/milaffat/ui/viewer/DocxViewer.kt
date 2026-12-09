package app.milaffat.ui.viewer

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.milaffat.R
import app.milaffat.fs.Intents
import app.milaffat.ui.components.ScreenTopBar
import app.milaffat.ui.theme.Inter
import app.milaffat.ui.theme.M
import app.milaffat.ui.theme.Serif
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Visar .docx direkt i appen: rubriker, fet/kursiv, listor, tabeller och bilder. */
@Composable
fun DocxViewerScreen(path: String, onBack: () -> Unit) {
    val c = M.colors
    val ctx = LocalContext.current
    val file = remember(path) { File(path) }
    var doc by remember { mutableStateOf<DocxDocument?>(null) }
    var failed by remember { mutableStateOf(false) }
    var docScale by remember { mutableFloatStateOf(1f) }
    TextZoomProbe.value = docScale
    LaunchedEffect(path) {
        val r = withContext(Dispatchers.IO) { runCatching { DocxParser.parse(file) } }
        r.onSuccess { doc = it }.onFailure { failed = true }
    }
    Column(Modifier.fillMaxSize().background(c.background).systemBarsPadding()) {
        ScreenTopBar(file.name, onBack) {
            IconButton(onClick = { Intents.share(ctx, listOf(file)) }) { Icon(Icons.Outlined.Share, stringResource(R.string.action_share), tint = c.text) }
            IconButton(onClick = { Intents.open(ctx, file, chooser = true) }) { Icon(Icons.AutoMirrored.Outlined.OpenInNew, stringResource(R.string.action_open_with), tint = c.text) }
        }
        val d = doc
        when {
            failed -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(stringResource(R.string.docx_error), color = c.textMuted) }
            d == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = c.gold) }
            else -> Box(
                Modifier
                    .fillMaxSize()
                    .background(c.surface)
                    .testTag("text_zoom")
                    .pinchTextZoom({ docScale }, { docScale = it; TextZoomProbe.value = it }),
            ) {
                ScaledText(docScale) {
                SelectionContainer {
                    LazyColumn(
                        Modifier.fillMaxSize().padding(horizontal = 12.dp),
                        contentPadding = PaddingValues(vertical = 12.dp),
                    ) {
                        item { Spacer(Modifier.height(4.dp)) }
                        items(d.blocks) { b ->
                            Box(Modifier.fillMaxWidth().background(c.card).padding(horizontal = 20.dp, vertical = 3.dp)) {
                                when (b) {
                                    is DocParagraph -> ParagraphView(b)
                                    is DocTable -> TableView(b)
                                    is DocImage -> DocImageView(d.file, b.zipPath)
                                }
                            }
                        }
                    }
                }
                }
            }
        }
    }
}

private fun annotated(p: DocParagraph): AnnotatedString = buildAnnotatedString {
    for (r in p.runs) {
        withStyle(
            SpanStyle(
                fontWeight = if (r.bold) FontWeight.Bold else null,
                fontStyle = if (r.italic) FontStyle.Italic else null,
                textDecoration = if (r.underline) TextDecoration.Underline else null,
            )
        ) { append(r.text) }
    }
}

@Composable
private fun ParagraphView(p: DocParagraph) {
    val c = M.colors
    val text = annotated(p)
    val (size, family, weight) = when (p.heading) {
        -1 -> Triple(28.sp, Serif, FontWeight.Bold)
        1 -> Triple(22.sp, Serif, FontWeight.Bold)
        2 -> Triple(19.sp, Serif, FontWeight.Bold)
        3 -> Triple(17.sp, Inter, FontWeight.SemiBold)
        in 4..6 -> Triple(15.sp, Inter, FontWeight.SemiBold)
        else -> Triple(15.sp, Inter, FontWeight.Normal)
    }
    val top = if (p.heading != 0) 12.dp else 4.dp
    if (p.listLevel != null) {
        Row(Modifier.padding(start = (p.listLevel * 18).dp, top = 2.dp)) {
            Text("•  ", color = c.gold, fontSize = size)
            Text(text, fontFamily = family, fontWeight = weight, fontSize = size, color = c.text, lineHeight = 22.sp)
        }
    } else {
        Text(
            text,
            fontFamily = family, fontWeight = weight, fontSize = size, color = c.text, lineHeight = (size.value * 1.45f).sp,
            textAlign = if (p.center) TextAlign.Center else TextAlign.Start,
            modifier = Modifier.fillMaxWidth().padding(top = top, bottom = 2.dp),
        )
    }
}

@Composable
private fun TableView(t: DocTable) {
    val c = M.colors
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).border(1.dp, c.line)) {
        t.rows.forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                row.forEach { cell ->
                    Column(Modifier.weight(1f).fillMaxHeight().border(0.5.dp, c.line).padding(6.dp)) {
                        cell.forEach { p -> Text(annotated(p), fontFamily = Inter, fontSize = 13.sp, color = c.text) }
                    }
                }
            }
        }
    }
}

@Composable
private fun DocImageView(file: File, zipPath: String) {
    var bmp by remember(zipPath) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(zipPath) {
        bmp = withContext(Dispatchers.IO) {
            DocxParser.readEntry(file, zipPath)?.let { bytes ->
                runCatching {
                    val opts = BitmapFactory.Options().apply { inSampleSize = 1 }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.asImageBitmap()
                }.getOrNull()
            }
        }
    }
    bmp?.let {
        Image(it, null, contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp))
    }
}
