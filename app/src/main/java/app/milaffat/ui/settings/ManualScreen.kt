package app.milaffat.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.milaffat.R
import app.milaffat.ui.components.ScreenTopBar
import app.milaffat.ui.theme.Inter
import app.milaffat.ui.theme.M
import app.milaffat.ui.theme.Serif

/** Manualen: kort hjälp för varje del av appen. */
@Composable
fun ManualScreen(onBack: () -> Unit) {
    val c = M.colors
    val titles = stringArrayResource(R.array.manual_titles)
    val bodies = stringArrayResource(R.array.manual_bodies)
    Column(Modifier.fillMaxSize().background(c.background).systemBarsPadding()) {
        ScreenTopBar(stringResource(R.string.manual_title), onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).testTag("manual"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Spacer(Modifier.height(4.dp))
            titles.forEachIndexed { i, t ->
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.card)
                        .border(1.dp, c.line, RoundedCornerShape(12.dp)).padding(16.dp),
                ) {
                    Text(t, fontFamily = Serif, fontWeight = FontWeight.Bold, fontSize = 19.sp, color = c.text)
                    Spacer(Modifier.height(6.dp))
                    Text(bodies.getOrElse(i) { "" }, fontFamily = Inter, fontSize = 15.sp, lineHeight = 22.sp, color = c.text)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
