package app.milaffat.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.milaffat.BuildConfig
import app.milaffat.R
import app.milaffat.ui.components.GoldRingIcon
import app.milaffat.ui.components.ScreenTopBar
import app.milaffat.ui.components.SettingDivider
import app.milaffat.ui.theme.Amiri
import app.milaffat.ui.theme.Inter
import app.milaffat.ui.theme.M
import app.milaffat.ui.theme.Serif

const val SOURCE_URL = "https://github.com/menola8803/Milaffat"

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val c = M.colors
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().background(c.background).systemBarsPadding()) {
        ScreenTopBar(stringResource(R.string.about_title), onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(24.dp))
            Image(
                painterResource(R.drawable.about_icon),
                null,
                modifier = Modifier.size(96.dp).clip(RoundedCornerShape(22.dp)),
            )
            Spacer(Modifier.height(16.dp))
            Text("Milaffat", fontFamily = Serif, fontSize = 34.sp, color = c.text)
            Text(
                stringResource(R.string.about_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
                fontFamily = Inter, fontSize = 14.sp, color = c.textMuted,
            )
            Spacer(Modifier.height(12.dp))
            Box(Modifier.width(46.dp).height(1.dp).background(c.gold))
            Spacer(Modifier.height(20.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.card)
                    .border(1.dp, c.line, RoundedCornerShape(12.dp))
                    .padding(horizontal = 16.dp),
            ) {
                AboutRow(Icons.Outlined.Code, stringResource(R.string.about_developer), "Shakoor", developer = true)
                SettingDivider()
                AboutRow(Icons.Outlined.Description, stringResource(R.string.about_license), stringResource(R.string.about_license_sub))
                SettingDivider()
                AboutRow(Icons.AutoMirrored.Outlined.Send, stringResource(R.string.about_source), stringResource(R.string.about_source_sub)) {
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SOURCE_URL))) }
                }
            }
            Spacer(Modifier.height(40.dp))
            Text(stringResource(R.string.about_footer), fontFamily = Inter, fontSize = 13.sp, color = c.textMuted)
            Text(stringResource(R.string.about_made), fontFamily = Amiri, fontSize = 20.sp, color = c.gold)
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun AboutRow(icon: ImageVector, title: String, subtitle: String, developer: Boolean = false, onClick: (() -> Unit)? = null) {
    val c = M.colors
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GoldRingIcon(icon, 42.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            if (developer) {
                Text(title, fontFamily = Inter, fontSize = 13.sp, color = c.textMuted)
                Text(subtitle, fontFamily = Serif, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = c.text)
            } else {
                Text(title, fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 16.sp, color = c.text)
                Text(subtitle, fontFamily = Inter, fontSize = 13.sp, color = c.textMuted)
            }
        }
        if (onClick != null) Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = c.textMuted)
    }
}
