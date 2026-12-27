package io.github.novicek000.recoveryswaper

import android.content.Context
import androidx.core.content.edit
import io.github.novicek000.recoveryswaper.core.Release
import io.github.novicek000.recoveryswaper.core.Updates

enum class ThemeChoice { SYSTEM, LIGHT, DARK }

data class Settings(
    val theme: ThemeChoice = ThemeChoice.SYSTEM,
    val lock: Boolean = false,
    val allowDeleteOriginal: Boolean = false,
    val weeklyUpdateCheck: Boolean = true,
)

class Prefs(context: Context) {
    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var settings: Settings
        get() = Settings(
            theme = ThemeChoice.entries.find { it.name == store.getString("theme", null) } ?: ThemeChoice.SYSTEM,
            lock = store.getBoolean("lock", false),
            allowDeleteOriginal = store.getBoolean("allowDeleteOriginal", false),
            weeklyUpdateCheck = store.getBoolean("weeklyUpdateCheck", true),
        )
        set(value) = store.edit {
            putString("theme", value.theme.name)
            putBoolean("lock", value.lock)
            putBoolean("allowDeleteOriginal", value.allowDeleteOriginal)
            putBoolean("weeklyUpdateCheck", value.weeklyUpdateCheck)
        }

    /** The library entry that was last known to be on the phone. */
    var installedId: String?
        get() = store.getString("installedId", null)
        set(value) = store.edit { putString("installedId", value) }

    /** Set once the first backup exists, so that a deleted original is not made again from another recovery. */
    var firstBackupDone: Boolean
        get() = store.getBoolean("firstBackupDone", false)
        set(value) = store.edit { putBoolean("firstBackupDone", value) }

    /** A newer release found earlier, unless it has been installed since. */
    var update: Release?
        get() {
            val version = store.getString("updateVersion", null) ?: return null
            val url = store.getString("updateUrl", null) ?: return null
            return Release(version, url).takeIf { Updates.compareVersions(version, BuildConfig.VERSION_NAME) > 0 }
        }
        set(value) = store.edit {
            putString("updateVersion", value?.version)
            putString("updateUrl", value?.url)
        }
}
