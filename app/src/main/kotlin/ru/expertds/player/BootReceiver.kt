package ru.expertds.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Запускает плеер после включения панели и после обновления приложения. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!Prefs(context).autostart) return
        val launch = Intent(context, PlayerActivity::class.java)
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        context.startActivity(launch)
    }
}
