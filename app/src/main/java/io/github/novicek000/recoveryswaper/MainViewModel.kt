package io.github.novicek000.recoveryswaper

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.novicek000.recoveryswaper.core.BadImage
import io.github.novicek000.recoveryswaper.core.Device
import io.github.novicek000.recoveryswaper.core.Entry
import io.github.novicek000.recoveryswaper.core.FlashFailed
import io.github.novicek000.recoveryswaper.core.FlashStep
import io.github.novicek000.recoveryswaper.core.ImageProblem
import io.github.novicek000.recoveryswaper.core.ImageWarning
import io.github.novicek000.recoveryswaper.core.Library
import io.github.novicek000.recoveryswaper.core.NoSpace
import io.github.novicek000.recoveryswaper.core.Partitions
import io.github.novicek000.recoveryswaper.core.ProcessShell
import io.github.novicek000.recoveryswaper.core.Release
import io.github.novicek000.recoveryswaper.core.Source
import io.github.novicek000.recoveryswaper.core.Swapper
import io.github.novicek000.recoveryswaper.core.Updates
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class Phase { CHECKING, NO_ROOT, NO_PARTITION, BACKING_UP, START_FAILED, READY }

/** Text from resources, so that it follows the language of the screen that shows it. */
data class Message(@StringRes val text: Int, val args: List<Any> = emptyList(), val detail: String? = null)

/** An imported image waiting for its name. */
data class Pending(val candidate: Swapper.Candidate, val suggestedName: String)

data class UiState(
    val phase: Phase = Phase.CHECKING,
    val device: Device? = null,
    val entries: List<Entry> = emptyList(),
    val current: Entry? = null,
    /** The phone holds something else than what was last flashed from here. */
    val replaced: Entry? = null,
    val changed: Boolean = false,
    val offerExport: Boolean = false,
    val pending: Pending? = null,
    @param:StringRes val busy: Int? = null,
    val message: Message? = null,
    val settings: Settings = Settings(),
    val update: Release? = null,
    val checkingUpdate: Boolean = false,
    val locked: Boolean = false,
    /** This is the first start after an update. */
    val whatsNew: Boolean = false,
)

/** Everything the screens can ask for. */
interface Actions {
    fun start()
    fun keepCurrent()
    fun import(uri: Uri)
    fun confirmImport(name: String, note: String)
    fun cancelImport()
    fun flash(entry: Entry)
    fun warnings(entry: Entry): Set<ImageWarning>
    fun export(entry: Entry, uri: Uri)
    fun rename(entry: Entry, name: String, note: String)
    fun delete(entry: Entry)
    fun rebootToRecovery()
    fun dismissExportOffer()
    fun dismissMessage()
    fun changeSettings(change: (Settings) -> Settings)
    fun checkForUpdate()
    fun installUpdate()
    fun dismissWhatsNew()
}

class MainViewModel(app: Application) : AndroidViewModel(app), Actions {
    private val prefs = Prefs(app)
    private val shell = ProcessShell()
    private val partitions = Partitions(shell, File(app.cacheDir, "partitions"))
    private lateinit var swapper: Swapper

    private val mutableState = MutableStateFlow(
        UiState(
            settings = prefs.settings, update = prefs.update, locked = prefs.settings.lock,
            whatsNew = prefs.firstBackupDone && prefs.seenVersion != BuildConfig.VERSION_NAME,
        ),
    )
    val state = mutableState.asStateFlow()

    init {
        // A new install has no news to show.
        if (!prefs.firstBackupDone) prefs.seenVersion = BuildConfig.VERSION_NAME
        start()
    }

    override fun start() {
        mutableState.update { it.copy(phase = Phase.CHECKING, message = null) }
        viewModelScope.launch {
            try {
                if (!shell.hasRoot()) return@launch setPhase(Phase.NO_ROOT)
                val device = partitions.detect() ?: return@launch setPhase(Phase.NO_PARTITION)
                mutableState.update { it.copy(device = device) }
                locked {
                    val files = getApplication<Application>().filesDir
                    if (!::swapper.isInitialized) {
                        swapper = Swapper(partitions, Library(File(files, "recoveries")), files::getUsableSpace)
                    }
                    if (!prefs.firstBackupDone) {
                        setPhase(Phase.BACKING_UP)
                        prefs.installedId = swapper.backUpOriginals(device).id
                        prefs.firstBackupDone = true
                        mutableState.update { it.copy(offerExport = true) }
                    }
                    lookAtPhone(device)
                }
                setPhase(Phase.READY)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                mutableState.update { it.copy(phase = Phase.START_FAILED, message = describe(e)) }
            }
        }
    }

    private suspend fun lookAtPhone(device: Device) {
        val installed = prefs.installedId
        val current = swapper.identify(device.active, installed)
        mutableState.update {
            it.copy(
                entries = swapper.library.entries,
                current = current,
                changed = current == null || current.id != installed,
                replaced = swapper.library.entries.find { entry -> entry.id == installed && entry.id != current?.id },
            )
        }
    }

    /** Accepts what is on the phone now and keeps a copy of it. */
    override fun keepCurrent() = work(R.string.busy_saving) { device ->
        prefs.installedId = swapper.saveCurrent(device).getValue(device.active).id
        lookAtPhone(device)
    }

    override fun import(uri: Uri) = work(R.string.busy_importing) { device ->
        val resolver = getApplication<Application>().contentResolver
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
        val input = resolver.openInputStream(uri) ?: throw IOException("cannot open file")
        val candidate = input.use { swapper.receive(it, device) }
        mutableState.update { it.copy(pending = Pending(candidate, name.orEmpty().substringBeforeLast('.').take(60))) }
    }

    override fun confirmImport(name: String, note: String) {
        val pending = state.value.pending ?: return
        mutableState.update { it.copy(pending = null) }
        work(R.string.busy_importing) {
            swapper.library.add(pending.candidate.file, pending.candidate.sha256, Source.IMPORTED, name, note)
            refreshEntries()
        }
    }

    override fun cancelImport() {
        state.value.pending?.candidate?.file?.delete()
        mutableState.update { it.copy(pending = null) }
    }

    override fun flash(entry: Entry) = work(R.string.step_checking) { device ->
        try {
            swapper.flash(entry, device) { step ->
                val text = when (step) {
                    FlashStep.CHECKING -> R.string.step_checking
                    FlashStep.SAVING_CURRENT -> R.string.step_saving
                    FlashStep.WRITING -> R.string.step_writing
                }
                mutableState.update { it.copy(busy = text) }
            }
            prefs.installedId = swapper.identify(device.active, entry.id)?.id
            show(Message(R.string.flash_done))
        } finally {
            // A failure to look must not hide why flashing failed.
            try {
                lookAtPhone(device)
            } catch (_: IOException) {
            }
        }
    }

    override fun warnings(entry: Entry): Set<ImageWarning> = swapper.warnings(entry)

    override fun export(entry: Entry, uri: Uri) = work(R.string.busy_exporting) {
        val output = getApplication<Application>().contentResolver.openOutputStream(uri, "wt")
            ?: throw IOException("cannot open file")
        output.use { out -> swapper.library.file(entry).inputStream().use { it.copyTo(out) } }
        mutableState.update { it.copy(offerExport = false) }
        show(Message(R.string.export_done))
    }

    override fun rename(entry: Entry, name: String, note: String) = work(null) {
        swapper.library.rename(entry.id, name, note)
        refreshEntries()
    }

    override fun delete(entry: Entry) = work(null) {
        if (entry.source == Source.ORIGINAL && !state.value.settings.allowDeleteOriginal) return@work
        swapper.library.remove(entry.id)
        refreshEntries()
        show(Message(R.string.deleted))
    }

    override fun rebootToRecovery() = work(null) {
        shell.run("sync; /system/bin/svc power reboot recovery || /system/bin/reboot recovery")
    }

    override fun dismissExportOffer(): Unit = mutableState.update { it.copy(offerExport = false) }

    override fun dismissMessage(): Unit = mutableState.update { it.copy(message = null) }

    override fun changeSettings(change: (Settings) -> Settings) {
        val before = state.value.settings
        val after = change(before)
        prefs.settings = after
        mutableState.update { it.copy(settings = after) }
        if (before.autoUpdate != after.autoUpdate) {
            UpdateWorker.schedule(getApplication(), after.autoUpdate)
        }
    }

    override fun checkForUpdate() {
        if (state.value.checkingUpdate) return
        mutableState.update { it.copy(checkingUpdate = true) }
        viewModelScope.launch {
            try {
                val release = withContext(Dispatchers.IO) { Updates.check(BuildConfig.VERSION_NAME) }
                prefs.update = release
                mutableState.update { it.copy(update = release) }
                if (release == null) show(Message(R.string.up_to_date)) else if (state.value.settings.autoUpdate) installUpdate()
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                show(Message(R.string.update_check_failed))
            } finally {
                mutableState.update { it.copy(checkingUpdate = false) }
            }
        }
    }

    override fun installUpdate() {
        val release = state.value.update ?: return
        work(R.string.busy_updating) {
            try {
                SelfUpdate(getApplication(), shell).install(release, reopen = true)
            } catch (e: IOException) {
                show(Message(R.string.update_failed, detail = e.message.orEmpty()))
            }
        }
    }

    override fun dismissWhatsNew() {
        prefs.seenVersion = BuildConfig.VERSION_NAME
        mutableState.update { it.copy(whatsNew = false) }
    }

    fun lock() = mutableState.update { it.copy(locked = true) }

    fun tellNoScreenLock() = show(Message(R.string.no_screen_lock))

    fun unlock() = mutableState.update { it.copy(locked = false) }

    private fun show(message: Message) = mutableState.update { it.copy(message = message) }

    private fun setPhase(phase: Phase) = mutableState.update { it.copy(phase = phase) }

    private fun refreshEntries() = mutableState.update { old ->
        val entries = swapper.library.entries
        old.copy(
            entries = entries,
            current = entries.find { it.id == old.current?.id },
            replaced = entries.find { it.id == old.replaced?.id },
        )
    }

    /** Keeps the background update from replacing the app in the middle of [job]. */
    private suspend fun locked(job: suspend () -> Unit) = withContext(Dispatchers.IO) { jobLock.withLock { job() } }

    /** Runs one job at a time and turns failures into messages. */
    private fun work(@StringRes label: Int?, job: suspend (Device) -> Unit) {
        val device = state.value.device ?: return
        if (state.value.busy != null) return
        mutableState.update { it.copy(busy = label, message = null) }
        viewModelScope.launch {
            try {
                locked { job(device) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                show(describe(e))
            } finally {
                mutableState.update { it.copy(busy = null) }
            }
        }
    }

    private fun describe(e: Exception): Message = when (e) {
        is BadImage -> Message(
            when (e.problem) {
                ImageProblem.NOT_AN_IMAGE -> R.string.problem_not_an_image
                ImageProblem.NEEDS_VENDOR_BOOT -> R.string.problem_needs_vendor_boot
                ImageProblem.NEEDS_RECOVERY -> R.string.problem_needs_recovery
                ImageProblem.NOT_SELF_CONTAINED -> R.string.problem_not_self_contained
                ImageProblem.TRUNCATED -> R.string.problem_truncated
                ImageProblem.TOO_BIG -> R.string.problem_too_big
                ImageProblem.DUPLICATE -> R.string.problem_duplicate
            },
        )
        is NoSpace -> Message(R.string.no_space, listOf(e.missingBytes / (1 shl 20) + 1))
        is FlashFailed -> Message(
            if (e.restored) R.string.flash_failed_restored else R.string.flash_failed_not_restored,
            detail = e.message,
        )
        else -> Message(R.string.something_failed, detail = e.message)
    }
}
