package com.rt.galeriebrowser

import android.content.Context

/** Paramètres du navigateur (stockés dans SharedPreferences). */
class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private fun bool(key: String, def: Boolean): Boolean = sp.getBoolean(key, def)
    private fun putBool(key: String, v: Boolean) { sp.edit().putBoolean(key, v).apply() }
    private fun int(key: String, def: Int): Int = sp.getInt(key, def)
    private fun putInt(key: String, v: Int) { sp.edit().putInt(key, v).apply() }
    private fun str(key: String, def: String): String = sp.getString(key, def) ?: def
    private fun putStr(key: String, v: String) { sp.edit().putString(key, v).apply() }

    /** « Remplacer la caméra par la galerie » */
    var replaceCamera: Boolean
        get() = bool("replace_camera", true)
        set(v) = putBool("replace_camera", v)

    /** 0 = ACTION_OPEN_DOCUMENT, 1 = ACTION_GET_CONTENT, 2 = sélecteur de photos Android 13+ */
    var pickerMode: Int
        get() = int("picker_mode", 1)
        set(v) = putInt("picker_mode", v)

    var allowLiveCamera: Boolean
        get() = bool("allow_live_camera", true)
        set(v) = putBool("allow_live_camera", v)

    var allowMic: Boolean
        get() = bool("allow_mic", true)
        set(v) = putBool("allow_mic", v)

    var allowLocation: Boolean
        get() = bool("allow_location", true)
        set(v) = putBool("allow_location", v)

    var downloadNotifications: Boolean
        get() = bool("download_notifications", true)
        set(v) = putBool("download_notifications", v)

    var acceptCookies: Boolean
        get() = bool("accept_cookies", true)
        set(v) = putBool("accept_cookies", v)

    var thirdPartyCookies: Boolean
        get() = bool("third_party_cookies", false)
        set(v) = putBool("third_party_cookies", v)

    var safeBrowsing: Boolean
        get() = bool("safe_browsing", true)
        set(v) = putBool("safe_browsing", v)

    var privateByDefault: Boolean
        get() = bool("private_default", false)
        set(v) = putBool("private_default", v)

    var clearPrivateOnClose: Boolean
        get() = bool("clear_private_on_close", false)
        set(v) = putBool("clear_private_on_close", v)

    var javascript: Boolean
        get() = bool("javascript", true)
        set(v) = putBool("javascript", v)

    var restoreTabs: Boolean
        get() = bool("restore_tabs", true)
        set(v) = putBool("restore_tabs", v)

    /** Vide = page d'accueil intégrée (avec favoris). */
    var homepage: String
        get() = str("homepage", "")
        set(v) = putStr("homepage", v)

    var engine: Int
        get() = int("engine", 0)
        set(v) = putInt("engine", v)

    var tabsJson: String
        get() = str("tabs_json", "")
        set(v) = putStr("tabs_json", v)
}
