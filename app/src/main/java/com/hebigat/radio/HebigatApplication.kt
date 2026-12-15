package com.hebigat.radio

import android.app.Application
import com.hebigat.radio.di.AppContainer

class HebigatApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
