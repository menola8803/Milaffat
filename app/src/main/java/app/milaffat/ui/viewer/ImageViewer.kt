package app.milaffat.ui.viewer

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.RotateRight
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.milaffat.R
import app.milaffat.data.Settings
import app.milaffat.fs.FileOps
import app.milaffat.fs.Intents
import app.milaffat.ui.files.DetailsDialog
import app.milaffat.ui.theme.Inter
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Bildvisare: svep mellan bilderna i mappen, nyp för att zooma, rotera, dela. */
@Composable
fun ImageViewerScreen(path: String, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var images by remember { mutableStateOf(listOf(path)) }
    LaunchedEffect(path) {
        images = withContext(Dispatchers.IO) {
            val dir = File(path).parent ?: return@withContext listOf(path)
            FileOps.list(dir, Settings.state.value)
                .filter { !it.isDir && it.extension in Viewers.imageExt }
                .map { it.path }
                .ifEmpty { listOf(path) }
        }
    }
    val start = images.indexOf(path).coerceAtLeast(0)
    key(images) {
        val pager = rememberPagerState(initialPage = start) { images.size }
        var chrome by remember { mutableStateOf(true) }
        val rotations = remember { mutableStateMapOf<Int, Float>() }
        var details by remember { mutableStateOf<String?>(null) }
        val current = images.getOrElse(pager.currentPage) { path }

        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(), beyondViewportPageCount = 1) { page ->
                ZoomableImage(
                    file = File(images[page]),
                    rotation = rotations[page] ?: 0f,
                    onTap = { chrome = !chrome },
                )
            }
            AnimatedVisibility(chrome, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.55f))
                        .statusBarsPadding()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.action_back), tint = Color.White)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(File(current).name, color = Color.White, fontFamily = Inter, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${pager.currentPage + 1} / ${images.size}", color = Color.White.copy(alpha = 0.7f), fontFamily = Inter, fontSize = 12.sp)
                    }
                }
            }
            AnimatedVisibility(chrome, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.55f))
                        .navigationBarsPadding()
                        .padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    ViewerAction(Icons.Outlined.Share, stringResource(R.string.action_share)) { Intents.share(ctx, listOf(File(current))) }
                    ViewerAction(Icons.Outlined.RotateRight, stringResource(R.string.viewer_rotate)) {
                        val p = pager.currentPage
                        rotations[p] = ((rotations[p] ?: 0f) + 90f) % 360f
                    }
                    ViewerAction(Icons.Outlined.Info, stringResource(R.string.action_details)) { details = current }
                    ViewerAction(Icons.AutoMirrored.Outlined.OpenInNew, stringResource(R.string.action_open_with)) {
                        Intents.open(ctx, File(current), chooser = true)
                    }
                }
            }
        }
        details?.let { d -> DetailsDialog(listOf(FileOps.toEntry(File(d)))) { details = null } }
    }
}

@Composable
private fun ViewerAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(onClick = onClick) { Icon(icon, label, tint = Color.White) }
        Text(label, color = Color.White, fontFamily = Inter, fontSize = 11.sp)
    }
}

@Composable
private fun ZoomableImage(file: File, rotation: Float, onTap: () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(file) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = {
                        if (scale > 1f) { scale = 1f; offset = Offset.Zero } else scale = 2.5f
                    },
                )
            }
            .pointerInput(file) {
                // Zooma med två fingrar. Svep med ett finger går vidare till bläddringen om bilden inte är inzoomad.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val zoom = event.calculateZoom()
                        val pan = event.calculatePan()
                        if (event.changes.size > 1 || scale > 1f) {
                            scale = (scale * zoom).coerceIn(1f, 6f)
                            offset = if (scale > 1f) offset + pan else Offset.Zero
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = file,
            contentDescription = file.name,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                    rotationZ = rotation
                },
        )
    }
}
