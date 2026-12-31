package com.example.scannix

import android.app.Application
import com.example.scannix.core.di.AppContainer

class ScannixApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
