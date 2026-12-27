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
    /** Once a week: look for a new version, download it and install it. */
    val autoUpdate: Boolean = true,
)

class Prefs(context: Context) {
    private val store = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var settings: Settings
        get() = Settings(
            theme = ThemeChoice.entries.find { it.name == store.getString("theme", null) } ?: ThemeChoice.SYSTEM,
            lock = store.getBoolean("lock", false),
            allowDeleteOriginal = store.getBoolean("allowDeleteOriginal", false),
            autoUpdate = store.getBoolean("weeklyUpdateCheck", true),
        )
        set(value) = store.edit {
            putString("theme", value.theme.name)
            putBoolean("lock", value.lock)
            putBoolean("allowDeleteOriginal", value.allowDeleteOriginal)
            putBoolean("weeklyUpdateCheck", value.autoUpdate)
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
            val url = store.getString("updateApk", null) ?: return null
            return Release(version, url, store.getString("updateSha256", null)).takeIf { Updates.compareVersions(version, BuildConfig.VERSION_NAME) > 0 }
        }
        set(value) = store.edit {
            putString("updateVersion", value?.version)
            putString("updateApk", value?.apkUrl)
            putString("updateSha256", value?.sha256)
        }

    /** The version whose news were shown last. Null in a new install and after updating from 1.0.1 or older. */
    var seenVersion: String?
        get() = store.getString("seenVersion", null)
        set(value) = store.edit { putString("seenVersion", value) }
}
