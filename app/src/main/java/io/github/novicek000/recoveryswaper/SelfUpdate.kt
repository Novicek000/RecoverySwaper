package io.github.novicek000.recoveryswaper

import android.content.Context
import android.os.Process
import android.os.SystemClock
import androidx.core.content.pm.PackageInfoCompat
import io.github.novicek000.recoveryswaper.core.Release
import io.github.novicek000.recoveryswaper.core.Shell
import io.github.novicek000.recoveryswaper.core.Updates
import io.github.novicek000.recoveryswaper.core.shellQuoted
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

/** Held by every job that touches recoveries or replaces the app, because installing an update kills the process. */
val jobLock = Mutex()

/** Tells whether replacing the app now would pull it away from someone. */
object AppUse {
    private const val GRACE_MS = 10 * 60_000L

    @Volatile private var visible = false
    @Volatile private var hiddenAt: Long? = null

    /** Someone who just left may be choosing a file for the app, so they still count for a while. */
    val inUse get() = visible || hiddenAt?.let { SystemClock.elapsedRealtime() - it < GRACE_MS } == true

    fun shown() {
        visible = true
    }

    fun hidden() {
        visible = false
        hiddenAt = SystemClock.elapsedRealtime()
    }
}

/** Downloads a release and installs it over this app as root. The caller holds [jobLock]. */
class SelfUpdate(private val context: Context, private val shell: Shell) {

    /** On success Android ends this process, usually before this returns. Throws [IOException] on failure. */
    suspend fun install(release: Release, reopen: Boolean) {
        val apk = File(context.cacheDir, "update.apk")
        try {
            withContext(Dispatchers.IO) {
                Updates.download(release, apk)
                check(apk)
            }
            val result = shell.run(installScript(apk.path, context.packageName, Process.myUid() / 100_000, reopen))
            if ("Success" !in result.text) throw IOException(result.text.ifEmpty { "pm install gave no answer" })
        } finally {
            apk.delete()
        }
    }

    /** Android itself refuses an APK signed with another key. */
    private fun check(apk: File) {
        val info = context.packageManager.getPackageArchiveInfo(apk.path, 0) ?: throw IOException("not an APK")
        if (info.packageName != context.packageName) throw IOException("wrong app: ${info.packageName}")
        if (PackageInfoCompat.getLongVersionCode(info) <= BuildConfig.VERSION_CODE) throw IOException("not newer")
    }

    companion object {
        private const val STAGED = "/data/local/tmp/recoveryswaper-update.apk"

        /**
         * Runs in its own session and outside the app's process group, so that it can reopen the app
         * after Android has killed it. The package manager cannot read files in the app's own folder.
         */
        fun installScript(apk: String, app: String, user: Int, reopen: Boolean): String {
            val open = if (reopen) "am start --user $user -n $app/${MainActivity::class.java.name} >/dev/null 2>&1" else ":"
            val script = """
                for group in /sys/fs/cgroup /acct /dev/memcg/apps; do
                    [ -e ${'$'}group/cgroup.procs ] && echo ${'$'}${'$'} > ${'$'}group/cgroup.procs
                done 2>/dev/null
                cp ${apk.shellQuoted()} $STAGED && chmod 644 $STAGED || exit 1
                out=${'$'}(pm install -r --user $user $STAGED 2>&1)
                rm -f $STAGED
                case "${'$'}out" in *Success*) $open ;; esac
                echo "${'$'}out"
            """.trimIndent()
            // setsid may fork and return at once; cat waits until the script itself is done.
            return "setsid sh -c ${script.shellQuoted()} | cat"
        }
    }
}
