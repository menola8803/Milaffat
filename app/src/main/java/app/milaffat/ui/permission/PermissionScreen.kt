package app.milaffat.ui.permission

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.milaffat.R
import app.milaffat.ui.components.GoldRingIcon
import app.milaffat.ui.theme.Inter
import app.milaffat.ui.theme.M
import app.milaffat.ui.theme.Serif

fun hasStorageAccess(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED
    }

@Composable
fun PermissionScreen(onGranted: () -> Unit) {
    val c = M.colors
    val ctx = LocalContext.current
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (hasStorageAccess(ctx)) onGranted()
    }
    val legacy = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hasStorageAccess(ctx)) onGranted()
    }
    Column(
        Modifier.fillMaxSize().background(c.background).systemBarsPadding().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        GoldRingIcon(Icons.Outlined.FolderOpen, 84.dp)
        Spacer(Modifier.height(28.dp))
        Text(
            stringResource(R.string.permission_title),
            fontFamily = Serif, fontWeight = FontWeight.Bold, fontSize = 26.sp, color = c.text, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(14.dp))
        Text(
            stringResource(R.string.permission_text),
            fontFamily = Inter, fontSize = 15.sp, color = c.textMuted, textAlign = TextAlign.Center, lineHeight = 22.sp,
        )
        Spacer(Modifier.height(32.dp))
        Box(
            Modifier
                .clip(RoundedCornerShape(28.dp))
                .background(c.surface)
                .border(1.dp, c.gold, RoundedCornerShape(28.dp))
                .clickable {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:" + ctx.packageName),
                        )
                        runCatching { ctx.startActivity(intent) }.onFailure {
                            ctx.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                        }
                    } else {
                        legacy.launch(
                            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        )
                    }
                }
                .padding(horizontal = 32.dp, vertical = 14.dp),
        ) {
            Text(stringResource(R.string.permission_button), fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = c.gold)
        }
    }
}
