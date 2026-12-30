package com.wlzw.toolbox

import android.app.Application
import android.content.Context
import com.wlzw.toolbox.core.AppContainer

class WlzwApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    companion object {
        fun container(context: Context): AppContainer =
            (context.applicationContext as WlzwApp).container
    }
}
