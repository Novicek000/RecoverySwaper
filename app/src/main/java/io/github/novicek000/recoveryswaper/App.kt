package io.github.novicek000.recoveryswaper

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        UpdateWorker.schedule(this, Prefs(this).settings.weeklyUpdateCheck)
    }
}
