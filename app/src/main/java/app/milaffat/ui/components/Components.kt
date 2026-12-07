package app.milaffat.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.milaffat.R
import app.milaffat.ui.theme.Inter
import app.milaffat.ui.theme.LabelCaps
import app.milaffat.ui.theme.M
import app.milaffat.ui.theme.Serif

/** Rund knapp i beige med tunn kant, som i designen. */
@Composable
fun CircleButton(
    icon: ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    gold: Boolean = false,
    onClick: () -> Unit,
) {
    val c = M.colors
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(if (gold) c.surface else c.card)
            .border(1.dp, if (gold) c.gold else c.line, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription, tint = if (gold) c.gold else c.text, modifier = Modifier.size(size * 0.5f))
    }
}

/** Gul ikon i en rund ram med guldkant. */
@Composable
fun GoldRingIcon(icon: ImageVector, size: Dp = 44.dp, modifier: Modifier = Modifier) {
    val c = M.colors
    Box(
        modifier.size(size).border(1.5.dp, c.gold, CircleShape),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = c.gold, modifier = Modifier.size(size * 0.48f)) }
}

@Composable
fun ScreenTopBar(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    actions: @Composable () -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            CircleButton(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.action_back), onClick = onBack)
            Spacer(Modifier.width(14.dp))
        } else {
            Spacer(Modifier.width(6.dp))
        }
        Text(
            title,
            fontFamily = Serif,
            fontWeight = FontWeight.Bold,
            fontSize = 26.sp,
            color = M.colors.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            actions()
        }
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), style = LabelCaps, color = M.colors.gold, modifier = modifier)
}

@Composable
fun SettingsCard(title: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val c = M.colors
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(c.card)
            .border(1.dp, c.line, RoundedCornerShape(12.dp))
            .padding(horizontal = 18.dp, vertical = 16.dp),
    ) {
        SectionLabel(title)
        Spacer(Modifier.height(6.dp))
        content()
    }
}

@Composable
fun SettingDivider() = HorizontalDivider(color = M.colors.line, thickness = 1.dp)

/** Stor av/på-knapp: beige med guldlinje överst när den är på. */
@Composable
fun ToggleTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    modifier: Modifier = Modifier,
    onToggle: () -> Unit,
) {
    val c = M.colors
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier
            .clip(shape)
            .background(if (checked) c.surface else c.card)
            .border(1.dp, c.line, shape)
            .drawBehind {
                if (checked) drawRect(c.gold, size = size.copy(height = 3.dp.toPx()))
            }
            .clickable(onClick = onToggle)
            .padding(14.dp),
    ) {
        Box(
            Modifier.size(40.dp).border(1.5.dp, if (checked) c.gold else c.textMuted.copy(alpha = .5f), CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = if (checked) c.gold else c.textMuted, modifier = Modifier.size(20.dp)) }
        Spacer(Modifier.height(10.dp))
        Text(title, fontFamily = Serif, fontSize = 17.sp, color = c.text, maxLines = 2)
        Text(subtitle, fontFamily = Inter, fontSize = 13.sp, color = c.textMuted, maxLines = 2)
    }
}

@Composable
fun SwitchRow(title: String, subtitle: String? = null, checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = M.colors
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 16.sp, color = c.text)
            if (subtitle != null) Text(subtitle, fontFamily = Inter, fontSize = 13.sp, color = c.textMuted)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = c.gold,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = c.surface,
                uncheckedBorderColor = c.line,
            ),
        )
    }
}

/** Val med flera alternativ som rullista. */
@Composable
fun <T> DropdownRow(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    val c = M.colors
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 16.sp, color = c.text, modifier = Modifier.weight(1f))
        Box {
            Row(
                Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .border(1.dp, c.line, RoundedCornerShape(6.dp))
                    .background(c.card)
                    .clickable { open = true }
                    .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(options.firstOrNull { it.first == selected }?.second ?: "", fontFamily = Inter, fontSize = 15.sp, color = c.text)
                Icon(Icons.Filled.ArrowDropDown, null, tint = c.gold)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { (value, label) ->
                    DropdownMenuItem(
                        text = { Text(label, fontFamily = Inter, color = if (value == selected) c.gold else c.text) },
                        onClick = { open = false; onSelect(value) },
                    )
                }
            }
        }
    }
}

/** Liten färgad etikett för filtyp (JPG, PDF ...). */
@Composable
fun FileBadge(extension: String, size: Dp = 22.dp) {
    val label = extension.take(4).uppercase().ifEmpty { "•" }
    Box(
        Modifier.size(size).clip(RoundedCornerShape(4.dp)).background(badgeColor(extension)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = Color.White,
            fontFamily = Inter,
            fontWeight = FontWeight.SemiBold,
            fontSize = (size.value * 0.30f).sp,
            maxLines = 1,
            textAlign = TextAlign.Center,
        )
    }
}

fun badgeColor(ext: String): Color = when (ext) {
    "jpg", "jpeg", "png", "gif", "webp", "heic", "bmp", "svg" -> Color(0xFF3D7CC9)
    "mp4", "mkv", "avi", "mov", "webm", "3gp" -> Color(0xFFC2416A)
    "mp3", "flac", "ogg", "wav", "m4a", "aac", "opus" -> Color(0xFFD9822B)
    "pdf" -> Color(0xFFD64B3E)
    "zip", "7z", "rar", "tar", "gz", "xz", "bz2" -> Color(0xFF7A55C7)
    "apk", "apks", "xapk" -> Color(0xFF2FAE6B)
    "doc", "docx", "odt", "rtf" -> Color(0xFF2F6FD6)
    "xls", "xlsx", "ods", "csv" -> Color(0xFF23915A)
    "ppt", "pptx", "odp" -> Color(0xFFD8662B)
    "txt", "md", "json", "xml", "yaml", "yml", "ini", "conf", "log" -> Color(0xFF6B7585)
    else -> Color(0xFF8A93A3)
}

/** Mappikon: guldfärgad rundad ruta som i trädvyn. */
@Composable
fun FolderGlyph(size: Dp = 22.dp, color: Color = Color(0xFFCAA24F)) {
    Box(
        Modifier.size(width = size, height = size * 0.82f).drawBehind {
            val tabW = this.size.width * 0.42f
            val tabH = this.size.height * 0.18f
            val r = androidx.compose.ui.geometry.CornerRadius(3.dp.toPx())
            drawRoundRect(color, topLeft = Offset(0f, 0f), size = androidx.compose.ui.geometry.Size(tabW, tabH * 2), cornerRadius = r)
            drawRoundRect(color, topLeft = Offset(0f, tabH), size = androidx.compose.ui.geometry.Size(this.size.width, this.size.height - tabH), cornerRadius = r)
        },
    )
}
