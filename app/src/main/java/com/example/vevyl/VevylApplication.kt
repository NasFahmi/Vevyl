package com.example.vevyl

import android.app.Application
import com.example.vevyl.di.AppContainer
import com.example.vevyl.di.DefaultAppContainer

class VevylApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = DefaultAppContainer(this)
    }
}
