package com.baskettv23.mambavision

import android.app.Application
import com.baskettv23.mambavision.core.Store

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
    }
}
