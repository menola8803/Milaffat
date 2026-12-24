package app.milaffat

import android.app.Application
import app.milaffat.data.Settings
import kotlinx.coroutines.launch

class MilaffatApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Settings.init(this)
        app.milaffat.fs.OpenWith.init(this)
        app.milaffat.net.ConnStore.init(this)
        app.milaffat.net.DriveAuth.init(this)
        app.milaffat.backup.BackupStore.init(this)
        app.milaffat.update.UpdateCenter.appContext = this
        // Widgetarna visar WiFi-serverns läge och första servern
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)
        scope.launch { app.milaffat.wifi.WifiServer.state.collect { app.milaffat.widget.Widgets.refresh(this@MilaffatApp) } }
        scope.launch { app.milaffat.net.ConnStore.conns.collect { app.milaffat.widget.Widgets.refresh(this@MilaffatApp) } }
    }
}
