package app.milaffat.ui.viewer

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.milaffat.R
import app.milaffat.fs.Intents
import app.milaffat.ui.components.ScreenTopBar
import app.milaffat.ui.theme.LabelCaps
import app.milaffat.ui.theme.M
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** Benvit sidfärg (#FAF6EC), behaglig att läsa i både ljust och mörkt tema. */
internal val PDF_PAGE_ARGB: Int = 0xFFFAF6EC.toInt()

private class PdfDoc(file: File) : AutoCloseable {
    private val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    private val renderer = PdfRenderer(fd)
    private val lock = Mutex()
    val pageCount = renderer.pageCount

    suspend fun aspect(index: Int): Float = lock.withLock {
        renderer.openPage(index).use { it.height.toFloat() / it.width }
    }

    suspend fun render(index: Int, widthPx: Int): Bitmap = lock.withLock {
        renderer.openPage(index).use { page ->
            val w = widthPx.coerceIn(200, 2400)
            val h = (w * page.height.toFloat() / page.width).toInt().coerceAtLeast(1)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bmp.eraseColor(PDF_PAGE_ARGB)
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bmp
        }
    }

    override fun close() {
        runCatching { renderer.close() }
        runCatching { fd.close() }
    }
}

/** PDF-läsare med Androids PdfRenderer: rulla mellan sidor, nyp för att zooma, nattläge. */
@Composable
fun PdfViewerScreen(path: String, onBack: () -> Unit) {
    val c = M.colors
    val ctx = LocalContext.current
    val file = remember(path) { File(path) }
    var doc by remember { mutableStateOf<PdfDoc?>(null) }
    var error by remember { mutableStateOf<Int?>(null) }
    var night by remember { mutableStateOf(false) } // benvita sidor som standard, även i mörkt tema

    DisposableEffect(path) {
        try {
            doc = PdfDoc(file)
        } catch (e: SecurityException) {
            error = R.string.pdf_password
        } catch (e: Exception) {
            error = R.string.pdf_error
        }
        onDispose { doc?.close() }
    }

    Column(Modifier.fillMaxSize().background(c.background).systemBarsPadding()) {
        ScreenTopBar(file.name, onBack) {
            IconButton(onClick = { night = !night }) { Icon(Icons.Outlined.DarkMode, stringResource(R.string.viewer_night), tint = if (night) c.gold else c.text) }
            IconButton(onClick = { Intents.share(ctx, listOf(file)) }) { Icon(Icons.Outlined.Share, stringResource(R.string.action_share), tint = c.text) }
            IconButton(onClick = { Intents.open(ctx, file, chooser = true) }) { Icon(Icons.AutoMirrored.Outlined.OpenInNew, stringResource(R.string.action_open_with), tint = c.text) }
        }
        val d = doc
        when {
            error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(error!!), color = c.textMuted)
            }
            d == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = c.gold)
            }
            else -> {
                val listState = rememberLazyListState()
                var scale by remember { mutableFloatStateOf(1f) }
                var offsetX by remember { mutableFloatStateOf(0f) }
                val tState = rememberTransformableState { zoom, pan, _ ->
                    scale = (scale * zoom).coerceIn(1f, 4f)
                    offsetX = if (scale > 1f) offsetX + pan.x else 0f
                }
                Box(Modifier.fillMaxSize().background(if (night) Color(0xFF0B1422) else c.surface)) {
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val widthPx = with(LocalDensity.current) { (maxWidth - 24.dp).toPx().toInt() }
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .transformable(tState, lockRotationOnZoomPan = true, canPan = { scale > 1f })
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                    translationX = offsetX
                                },
                        ) {
                            items(d.pageCount) { i -> PdfPage(d, i, widthPx, night) }
                        }
                    }
                    Text(
                        stringResource(R.string.viewer_page, listState.firstVisibleItemIndex + 1, d.pageCount).uppercase(),
                        style = LabelCaps,
                        color = c.gold,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 12.dp)
                            .background(c.card.copy(alpha = 0.9f))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

private val invert = ColorMatrix(
    floatArrayOf(
        -1f, 0f, 0f, 0f, 255f,
        0f, -1f, 0f, 0f, 255f,
        0f, 0f, -1f, 0f, 255f,
        0f, 0f, 0f, 1f, 0f,
    )
)

@Composable
private fun PdfPage(doc: PdfDoc, index: Int, widthPx: Int, night: Boolean) {
    var bmp by remember(index, widthPx) { mutableStateOf<Bitmap?>(null) }
    var aspect by remember(index) { mutableFloatStateOf(1.414f) }
    LaunchedEffect(index, widthPx) {
        withContext(Dispatchers.IO) {
            runCatching {
                aspect = doc.aspect(index)
                bmp = doc.render(index, widthPx)
            }
        }
    }
    Box(Modifier.fillMaxWidth().aspectRatio(1f / aspect).background(Color(PDF_PAGE_ARGB)).testTag("pdf_page_$index")) {
        bmp?.let {
            Image(
                it.asImageBitmap(),
                null,
                contentScale = ContentScale.FillWidth,
                colorFilter = if (night) ColorFilter.colorMatrix(invert) else null,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
