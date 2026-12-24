package app.milaffat.ui.settings

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.milaffat.R
import app.milaffat.data.RowHeight
import app.milaffat.data.Settings
import app.milaffat.data.SortBy
import app.milaffat.data.ThemeMode
import app.milaffat.ui.components.*
import app.milaffat.ui.theme.Inter
import app.milaffat.ui.theme.M

@Composable
fun SettingsScreen(onBack: () -> Unit, onAbout: () -> Unit, onManual: () -> Unit = {}, onOpenWith: () -> Unit = {}) {
    val c = M.colors
    val s by Settings.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().background(c.background).systemBarsPadding()) {
        ScreenTopBar(stringResource(R.string.settings_title), onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val tiles = listOf(
                Triple(Icons.Outlined.Visibility, R.string.action_show_hidden to R.string.settings_hidden_sub, s.showHidden) to { Settings.update { it.copy(showHidden = !it.showHidden) } },
                Triple(Icons.Outlined.Folder, R.string.folders_first to R.string.settings_folders_first_sub, s.foldersFirst) to { Settings.update { it.copy(foldersFirst = !it.foldersFirst) } },
                Triple(Icons.Outlined.Schedule, R.string.settings_remember to R.string.settings_remember_sub, s.rememberLocation) to { Settings.update { it.copy(rememberLocation = !it.rememberLocation) } },
                Triple(Icons.AutoMirrored.Outlined.ArrowBack, R.string.settings_back_twice to R.string.settings_back_twice_sub, s.backTwice) to { Settings.update { it.copy(backTwice = !it.backTwice) } },
                Triple(Icons.Outlined.Vibration, R.string.settings_vibrate to R.string.settings_vibrate_sub, s.vibrate) to { Settings.update { it.copy(vibrate = !it.vibrate) } },
                Triple(Icons.Outlined.ViewColumn, R.string.settings_dual to R.string.settings_dual_sub, s.dualPane) to { Settings.update { it.copy(dualPane = !it.dualPane) } },
            )
            tiles.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.height(IntrinsicSize.Max)) {
                    pair.forEach { (info, toggle) ->
                        val (icon, texts, checked) = info
                        ToggleTile(
                            icon = icon,
                            title = stringResource(texts.first),
                            subtitle = stringResource(texts.second),
                            checked = checked,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            onToggle = toggle,
                        )
                    }
                }
            }

            SettingsCard(stringResource(R.string.settings_appearance)) {
                DropdownRow(
                    stringResource(R.string.settings_dark),
                    listOf(
                        ThemeMode.AUTO to stringResource(R.string.theme_auto),
                        ThemeMode.DARK to stringResource(R.string.theme_on),
                        ThemeMode.LIGHT to stringResource(R.string.theme_off),
                    ),
                    s.themeMode,
                ) { v -> Settings.update { it.copy(themeMode = v) } }
                SettingDivider()
                val currentLang = remember { AppCompatDelegate.getApplicationLocales().toLanguageTags().substringBefore('-') }
                DropdownRow(
                    stringResource(R.string.settings_language),
                    listOf(
                        "" to stringResource(R.string.lang_system),
                        "sv" to "Svenska",
                        "en" to "English",
                        "ar" to "العربية",
                    ),
                    currentLang,
                ) { tag ->
                    AppCompatDelegate.setApplicationLocales(
                        if (tag.isEmpty()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag)
                    )
                }
                SettingDivider()
                DropdownRow(
                    stringResource(R.string.settings_row_height),
                    listOf(
                        RowHeight.COMPACT to stringResource(R.string.row_compact),
                        RowHeight.MEDIUM to stringResource(R.string.row_medium),
                        RowHeight.LARGE to stringResource(R.string.row_large),
                    ),
                    s.rowHeight,
                ) { v -> Settings.update { it.copy(rowHeight = v) } }
            }

            SettingsCard(stringResource(R.string.settings_cloud)) {
                SwitchRow(
                    stringResource(R.string.settings_gdrive), stringResource(R.string.settings_gdrive_sub), checked = s.googleDrive,
                ) { v -> Settings.update { it.copy(googleDrive = v) } }
            }

            SettingsCard(stringResource(R.string.settings_sorting)) {
                DropdownRow(
                    stringResource(R.string.sort_by),
                    listOf(
                        SortBy.NAME to stringResource(R.string.sort_name),
                        SortBy.EXTENSION to stringResource(R.string.sort_ext),
                        SortBy.SIZE to stringResource(R.string.sort_size),
                        SortBy.DATE to stringResource(R.string.sort_date),
                    ),
                    s.sortBy,
                ) { v -> Settings.update { it.copy(sortBy = v) } }
                SettingDivider()
                SwitchRow(stringResource(R.string.sort_reverse), checked = s.sortReverse) { v -> Settings.update { it.copy(sortReverse = v) } }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.card)
                    .border(1.dp, c.line, RoundedCornerShape(12.dp))
                    .clickable(onClick = onOpenWith)
                    .padding(16.dp)
                    .testTag("settings_open_with"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GoldRingIcon(Icons.AutoMirrored.Outlined.OpenInNew, 40.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.ow_title), fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 16.sp, color = c.text)
                    Text(stringResource(R.string.ow_settings_sub), fontFamily = Inter, fontSize = 13.sp, color = c.textMuted)
                }
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = c.textMuted)
            }
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.card)
                    .border(1.dp, c.line, RoundedCornerShape(12.dp))
                    .clickable(onClick = onManual)
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GoldRingIcon(Icons.AutoMirrored.Outlined.MenuBook, 40.dp)
                Spacer(Modifier.width(14.dp))
                Text(stringResource(R.string.manual_title), fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 16.sp, color = c.text, modifier = Modifier.weight(1f))
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = c.textMuted)
            }
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.card)
                    .border(1.dp, c.line, RoundedCornerShape(12.dp))
                    .clickable(onClick = onAbout)
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GoldRingIcon(Icons.Outlined.Info, 40.dp)
                Spacer(Modifier.width(14.dp))
                Text(stringResource(R.string.about_title), fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 16.sp, color = c.text, modifier = Modifier.weight(1f))
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = c.textMuted)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
