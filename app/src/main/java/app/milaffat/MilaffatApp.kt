package app.milaffat

import android.app.Application
import app.milaffat.data.Settings

class MilaffatApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Settings.init(this)
        app.milaffat.net.ConnStore.init(this)
        app.milaffat.backup.BackupStore.init(this)
    }
}
