package dev.dumbledore.app

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dev.dumbledore.core.Connection
import kotlinx.serialization.json.Json

private fun securePrefs(context: Context, name: String): SharedPreferences {
    val key = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
    return EncryptedSharedPreferences.create(
        context,
        name,
        key,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )
}

/** The pairing token and the pinned certificate fingerprint, encrypted with a key held by the Android Keystore. */
class ConnectionStore(context: Context) {
    private val prefs = securePrefs(context.applicationContext, "connection")

    fun load(): Connection? =
        prefs.getString(KEY, null)?.let {
            runCatching { Json.decodeFromString(Connection.serializer(), it) }.getOrNull()
        }

    fun save(connection: Connection) {
        prefs.edit().putString(KEY, Json.encodeToString(Connection.serializer(), connection)).apply()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    private companion object {
        const val KEY = "connection"
    }
}

/** Ids that already produced a notification, so each one rings once. */
class NotifiedStore(context: Context, name: String = "notified") {
    private val prefs = context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)

    /** Returns true the first time an id is seen. */
    fun firstTime(id: Int): Boolean {
        val seen = prefs.getStringSet(KEY, emptySet()) ?: emptySet()
        if (id.toString() in seen) return false
        // Keep the list short: reminders are few and ids only grow.
        val kept = (seen + id.toString()).sortedBy { it.toInt() }.takeLast(200).toSet()
        prefs.edit().putStringSet(KEY, kept).apply()
        return true
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    private companion object {
        const val KEY = "ids"
    }
}
