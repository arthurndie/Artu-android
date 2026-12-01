package com.hfatech.artu

import android.app.Application
import com.hfatech.artu.reminders.Reminders

/** Starts Artu's engine once for the whole app. */
class ArtuApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val engine = Engine.get(this)
        Notifier.channels(this)
        LocaleHelper.apply(engine.settings.str("UI_LANG"))
        Reminders.schedule(this, engine.tasks) // XOS may have killed the app: re-arm the next reminder
        engine.daily()
    }
}
