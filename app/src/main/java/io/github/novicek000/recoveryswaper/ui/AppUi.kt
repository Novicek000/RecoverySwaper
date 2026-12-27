package io.github.novicek000.recoveryswaper.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import io.github.novicek000.recoveryswaper.Actions
import io.github.novicek000.recoveryswaper.Message
import io.github.novicek000.recoveryswaper.Phase
import io.github.novicek000.recoveryswaper.R
import io.github.novicek000.recoveryswaper.UiState
import io.github.novicek000.recoveryswaper.core.Entry
import io.github.novicek000.recoveryswaper.core.Source

private enum class Screen { HOME, SETTINGS, PHONE }

@Composable
fun AppUi(state: UiState, actions: Actions, onUnlock: () -> Unit, onLockChange: (Boolean) -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        when {
            state.locked -> FullScreenState(
                title = stringResource(R.string.locked_title),
                text = null,
                picture = { BigShape(R.drawable.ic_lock) },
            ) {
                Button(onUnlock) {
                    ButtonIcon(R.drawable.ic_fingerprint)
                    Text(stringResource(R.string.unlock))
                }
            }

            state.whatsNew -> WhatsNewScreen(actions::dismissWhatsNew)
            state.phase == Phase.READY -> Ready(state, actions, onLockChange)
            else -> Starting(state, actions)
        }
    }
}

@Composable
private fun Starting(state: UiState, actions: Actions) {
    val waiting = @Composable { ContainedLoadingIndicator(Modifier.size(120.dp)) }
    val tryAgain = @Composable {
        Button(actions::start) {
            ButtonIcon(R.drawable.ic_refresh)
            Text(stringResource(R.string.try_again))
        }
    }
    when (state.phase) {
        Phase.NO_ROOT -> FullScreenState(
            stringResource(R.string.no_root_title), stringResource(R.string.no_root_text),
            { BigShape(R.drawable.ic_lock, warning = true) }, tryAgain,
        )
        Phase.NO_PARTITION -> FullScreenState(
            stringResource(R.string.no_partition_title), stringResource(R.string.no_partition_text),
            { BigShape(R.drawable.ic_phone_android, warning = true) }, tryAgain,
        )
        Phase.START_FAILED -> FullScreenState(
            stringResource(R.string.start_failed_title), state.message?.let { messageText(it, withDetail = true) },
            { BigShape(R.drawable.ic_warning, warning = true) }, tryAgain,
        )
        Phase.BACKING_UP -> FullScreenState(
            stringResource(R.string.backing_up_title), stringResource(R.string.backing_up_text), waiting,
        )
        else -> FullScreenState(
            stringResource(R.string.checking_root), stringResource(R.string.checking_root_hint), waiting,
        )
    }
}

@Composable
private fun Ready(state: UiState, actions: Actions, onLockChange: (Boolean) -> Unit) {
    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
    val snackbar = remember { SnackbarHostState() }
    val export = rememberExporter(state, actions)

    BackHandler(screen != Screen.HOME) {
        screen = if (screen == Screen.PHONE) Screen.SETTINGS else Screen.HOME
    }
    AskForNotifications(enabled = state.settings.autoUpdate && !state.offerExport)

    Box(Modifier.fillMaxSize()) {
        AnimatedContent(screen, label = "screen") { shown ->
            when (shown) {
                Screen.HOME -> HomeScreen(state, actions, onExport = export, onSettings = { screen = Screen.SETTINGS })
                Screen.SETTINGS -> SettingsScreen(
                    state, actions, onLockChange,
                    onBack = { screen = Screen.HOME },
                    onPhone = { screen = Screen.PHONE },
                )
                Screen.PHONE -> PhoneScreen(state, onBack = { screen = Screen.SETTINGS })
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).systemBarsPadding())
    }

    state.message?.let { message ->
        if (message.detail != null) {
            AlertDialog(
                onDismissRequest = actions::dismissMessage,
                icon = { Icon(painterResource(R.drawable.ic_warning), null) },
                title = { Text(stringResource(R.string.something_failed)) },
                text = { Text(messageText(message, withDetail = true)) },
                confirmButton = { TextButton(actions::dismissMessage) { Text(stringResource(R.string.ok)) } },
            )
        } else {
            val text = messageText(message)
            LaunchedEffect(message) {
                snackbar.showSnackbar(text)
                actions.dismissMessage()
            }
        }
    }

    state.pending?.let { pending ->
        NameDialog(
            title = stringResource(R.string.name_title),
            initialName = pending.suggestedName,
            initialNote = "",
            onSave = actions::confirmImport,
            onDismiss = actions::cancelImport,
        )
    }

    if (state.offerExport && state.busy == null) {
        val original = state.entries.firstOrNull { it.source == Source.ORIGINAL }
        AlertDialog(
            onDismissRequest = {},
            icon = { Icon(painterResource(R.drawable.ic_shield), null) },
            title = { Text(stringResource(R.string.export_offer_title), textAlign = TextAlign.Center) },
            text = { Text(stringResource(R.string.export_offer_text)) },
            confirmButton = {
                Button({ original?.let(export) }) {
                    ButtonIcon(R.drawable.ic_ios_share)
                    Text(stringResource(R.string.export))
                }
            },
            dismissButton = { TextButton(actions::dismissExportOffer) { Text(stringResource(R.string.later)) } },
        )
    }

    state.busy?.let { busy ->
        Dialog({}, DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)) {
            Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Column(
                    Modifier.fillMaxWidth().padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    ContainedLoadingIndicator(Modifier.size(96.dp))
                    Text(stringResource(busy), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                    if (busy == R.string.step_writing) {
                        Text(stringResource(R.string.busy_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (busy == R.string.busy_updating) {
                        Text(
                            stringResource(R.string.busy_updating_hint), textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun messageText(message: Message, withDetail: Boolean = false): String {
    val text = stringResource(message.text, *message.args.toTypedArray())
    return if (withDetail && !message.detail.isNullOrBlank()) "$text\n\n${message.detail}" else text
}

/** Opens the system's "save as" screen for an entry. */
@Composable
private fun rememberExporter(state: UiState, actions: Actions): (Entry) -> Unit {
    var exportedId by rememberSaveable { mutableStateOf<String?>(null) }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        val entry = state.entries.find { it.id == exportedId }
        if (uri != null && entry != null) actions.export(entry, uri)
    }
    val titles = state.entries.associate { it.id to it.title() }
    return { entry ->
        exportedId = entry.id
        val name = titles[entry.id].orEmpty().replace(Regex("[^\\p{L}\\p{N}._ -]"), "").trim().replace(' ', '_')
        launcher.launch("${name.ifEmpty { "recovery" }}.img")
    }
}

@Composable
private fun AskForNotifications(enabled: Boolean) {
    if (Build.VERSION.SDK_INT < 33) return
    val context = LocalContext.current
    var asked by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(enabled) {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (enabled && !asked && !granted) {
            asked = true
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

@Composable
fun NameDialog(
    title: String,
    initialName: String,
    initialNote: String,
    onSave: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(initialName) }
    var note by rememberSaveable { mutableStateOf(initialNote) }
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    name, { name = it.take(60) },
                    label = { Text(stringResource(R.string.name)) },
                    singleLine = true,
                    shape = MaterialTheme.shapes.large,
                )
                OutlinedTextField(
                    note, { note = it.take(200) },
                    label = { Text(stringResource(R.string.note)) },
                    maxLines = 3,
                    shape = MaterialTheme.shapes.large,
                )
            }
        },
        confirmButton = {
            Button({ onSave(name.trim(), note.trim()) }, enabled = name.isNotBlank(), shapes = ButtonDefaults.shapes()) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
