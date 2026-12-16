package ru.expertds.player

import android.content.Context

/** Настройки приложения: адрес сервера, PIN, автозапуск. */
class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("expertds", Context.MODE_PRIVATE)

    var serverUrl: String
        get() = sp.getString("server", "") ?: ""
        set(v) { sp.edit().putString("server", v).apply() }

    var pin: String
        get() = sp.getString("pin", "") ?: ""
        set(v) { sp.edit().putString("pin", v).apply() }

    var autostart: Boolean
        get() = sp.getBoolean("autostart", true)
        set(v) { sp.edit().putBoolean("autostart", v).apply() }
}
