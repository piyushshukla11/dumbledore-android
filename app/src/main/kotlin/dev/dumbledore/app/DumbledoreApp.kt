package dev.dumbledore.app

import android.app.Application

class DumbledoreApp : Application() {
    override fun onCreate() {
        super.onCreate()
        createReminderChannel(this)
        if (ConnectionStore(this).load() != null) scheduleReminderChecks(this)
    }
}
