package com.example.theremin.platform

import android.app.Application
import com.pico.spatial.ui.foundation.dsl.launch
import com.example.theremin.mainApp

class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        launch(::mainApp)
    }
}
