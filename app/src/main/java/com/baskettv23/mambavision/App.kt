package com.baskettv23.mambavision

import android.app.Application
import com.baskettv23.mambavision.core.Store

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        com.baskettv23.mambavision.core.License.init(this)
        com.baskettv23.mambavision.data.Collections.init(this)
        // guarda cualquier cierre inesperado para enseñarlo al abrir otra vez
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            com.baskettv23.mambavision.torrent.Crash.save(this, "app", e); prev?.uncaughtException(t, e)
        }
    }
}
