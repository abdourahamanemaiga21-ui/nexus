package com.nexus.assistant.android

import android.content.Context
import com.nexus.assistant.core.local.KeyValueStore

/**
 * Persistance Android du nouveau Nexus : SharedPreferences (fichier "nexus"),
 * même mécanique que l'ancien MainActivity (mémoires / onboarding).
 */
class PrefsKeyValueStore(context: Context) : KeyValueStore {

    private val prefs = context.applicationContext.getSharedPreferences("nexus", Context.MODE_PRIVATE)

    override fun read(key: String): String? = prefs.getString(key, null)

    override fun write(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }
}
