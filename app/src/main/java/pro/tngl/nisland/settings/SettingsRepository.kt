package pro.tngl.nisland.settings

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import pro.tngl.nisland.domain.EventKind

private val Context.store by preferencesDataStore("glyph_island")

val glyphThemes = listOf("Nothing Original", "Glyph Matrix", "Pure Black", "Red Edition", "Terminal")

data class IslandSettings(
    val enabled: Boolean = false,
    val onboarded: Boolean = false,
    val light: Boolean = false,
    val automatic: Boolean = true,
    val privateText: Boolean = true,
    val theme: Int = 0,
    val accent: Int = 0,
    val equalizer: Int = 0,
    val indicator: Int = 0,
    val x: Int = 0,
    val y: Int = 10,
    val width: Int = 116,
    val height: Int = 36,
    val radius: Int = 16,
    val padding: Int = 9,
    val scale: Int = 100,
    val speed: Int = 100,
    val haptics: Int = 65,
    val duration: Int = 5,
    val allow: String = "",
    val block: String = "",
    val disabled: Set<EventKind> = emptySet()
) {
    fun accepts(pkg: String): Boolean {
        fun packages(value: String) = value.split(Regex("[,\\s]+")).filter(String::isNotBlank)
        val allowed = packages(allow)
        return pkg !in packages(block) && (allowed.isEmpty() || pkg in allowed)
    }
}

class SettingsRepository(context: Context) {
    private val store = context.applicationContext.store
    val settings = store.data.catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map(::decode)

    private fun decode(p: Preferences): IslandSettings {
        fun b(key: String, default: Boolean = false) = p[booleanPreferencesKey(key)] ?: default
        fun n(key: String, default: Int) = p[intPreferencesKey(key)] ?: default
        return IslandSettings(
            b("enabled"), b("onboarded"), b("light"), b("automatic", true), b("privacy", true),
            n("theme", 0), n("accent", 0), n("equalizer", 0), n("indicator", 0),
            n("x", 0), n("y", 10), n("width", 116), n("height", 36), n("radius", 16),
            n("padding", 9), n("scale", 100), n("speed", 100), n("haptics", 65), n("duration", 5),
            p[stringPreferencesKey("allow")].orEmpty(), p[stringPreferencesKey("block")].orEmpty(),
            EventKind.entries.filter { b("disabled_" + it.name) }.toSet()
        )
    }

    suspend fun flag(key: String, value: Boolean) { store.edit { it[booleanPreferencesKey(key)] = value } }
    suspend fun number(key: String, value: Int) { store.edit { it[intPreferencesKey(key)] = value } }
    suspend fun text(key: String, value: String) { store.edit { it[stringPreferencesKey(key)] = value } }
}
