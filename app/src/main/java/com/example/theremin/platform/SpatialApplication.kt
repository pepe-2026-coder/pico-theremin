package com.example.theremin.platform

import android.app.Application
import com.example.theremin.content.PlayPlacement
import com.example.theremin.mainApp
import com.pico.spatial.ui.foundation.dsl.launch

class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // 演奏小桌的摆放要记住,下次直接摆回来;SharedPreferences 需要 Context
        PlayPlacement.install(this)
        launch(::mainApp)
    }
}
