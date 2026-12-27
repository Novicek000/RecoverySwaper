package io.github.novicek000.recoveryswaper.ui

import android.content.ClipData
import android.content.Intent
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.core.os.LocaleListCompat
import io.github.novicek000.recoveryswaper.Actions
import io.github.novicek000.recoveryswaper.BuildConfig
import io.github.novicek000.recoveryswaper.R
import io.github.novicek000.recoveryswaper.ThemeChoice
import io.github.novicek000.recoveryswaper.UiState
import io.github.novicek000.recoveryswaper.core.Bootloader
import io.github.novicek000.recoveryswaper.core.REPOSITORY_URL
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    state: UiState,
    actions: Actions,
    onLockChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    onPhone: () -> Unit,
) {
    val context = LocalContext.current
    val settings = state.settings
    Page(stringResource(R.string.settings), onBack) {
        Group(stringResource(R.string.appearance)) {
            Segment(first = true) {
                Choice(
                    stringResource(R.string.theme),
                    listOf(
                        ThemeChoice.SYSTEM to stringResource(R.string.theme_system),
                        ThemeChoice.LIGHT to stringResource(R.string.theme_light),
                        ThemeChoice.DARK to stringResource(R.string.theme_dark),
                    ),
                    settings.theme,
                ) { choice -> actions.changeSettings { it.copy(theme = choice) } }
            }
            Segment(last = true) {
                Choice(
                    stringResource(R.string.language),
                    listOf("" to stringResource(R.string.language_system), "pl" to "Polski", "en" to "English"),
                    AppCompatDelegate.getApplicationLocales().get(0)?.language.orEmpty(),
                ) { AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(it)) }
            }
        }
        Group(stringResource(R.string.security)) {
            Segment(first = true) {
                SwitchLine(R.drawable.ic_fingerprint, R.string.lock_title, R.string.lock_text, settings.lock, onLockChange)
            }
            Segment(last = true) {
                SwitchLine(
                    R.drawable.ic_shield, R.string.allow_delete_title, R.string.allow_delete_text, settings.allowDeleteOriginal,
                ) { on -> actions.changeSettings { it.copy(allowDeleteOriginal = on) } }
            }
        }
        Group(stringResource(R.string.updates)) {
            Segment(first = true) {
                SwitchLine(R.drawable.ic_update, R.string.weekly_title, R.string.weekly_text, settings.weeklyUpdateCheck) { on ->
                    actions.changeSettings { it.copy(weeklyUpdateCheck = on) }
                }
            }
            Segment(last = true) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    val update = state.update
                    Text(
                        if (update == null) stringResource(R.string.version, BuildConfig.VERSION_NAME)
                        else stringResource(R.string.update_available, update.version),
                        Modifier.weight(1f).padding(start = 4.dp, end = 12.dp),
                    )
                    if (update == null) {
                        FilledTonalButton(actions::checkForUpdate, enabled = !state.checkingUpdate, shapes = ButtonDefaults.shapes()) {
                            Text(stringResource(R.string.check_now))
                        }
                    } else {
                        Button({ context.startActivity(Intent(Intent.ACTION_VIEW, update.url.toUri())) }) {
                            Text(stringResource(R.string.open))
                        }
                    }
                }
            }
        }
        Group(stringResource(R.string.about)) {
            LinkLine(R.drawable.ic_phone_android, R.string.phone_info, first = true, onClick = onPhone)
            LinkLine(R.drawable.ic_open_in_new, R.string.source_code, last = true) {
                context.startActivity(Intent(Intent.ACTION_VIEW, REPOSITORY_URL.toUri()))
            }
        }
    }
}

@Composable
fun PhoneScreen(state: UiState, onBack: () -> Unit) {
    val device = state.device ?: return
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var copied by remember { mutableStateOf(false) }
    val lines = listOf(
        stringResource(R.string.info_model) to "${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})",
        stringResource(R.string.info_android) to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        stringResource(R.string.info_partition) to device.targets.joinToString { "${it.name} → ${it.path}" },
        stringResource(R.string.info_size) to sizeText(device.active.size),
        stringResource(R.string.info_slot) to
            (device.activeSlot?.removePrefix("_")?.uppercase() ?: stringResource(R.string.info_no_slots)),
        stringResource(R.string.info_root) to stringResource(R.string.info_root_yes),
        stringResource(R.string.info_bootloader) to stringResource(
            when (device.bootloader) {
                Bootloader.LOCKED -> R.string.bootloader_locked
                Bootloader.UNLOCKED -> R.string.bootloader_unlocked
                Bootloader.UNKNOWN -> R.string.bootloader_unknown
            },
        ),
        "RecoverySwaper" to BuildConfig.VERSION_NAME,
    )
    Page(stringResource(R.string.phone_info), onBack) {
        Text(stringResource(R.string.phone_info_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                lines.forEachIndexed { index, (label, value) ->
                    Segment(first = index == 0, last = index == lines.lastIndex) {
                        Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
                            Text(
                                label, style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(value, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        }
        Button(
            {
                scope.launch {
                    val text = lines.joinToString("\n") { (label, value) -> "$label: $value" }
                    clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("RecoverySwaper", text)))
                    copied = true
                }
            },
            Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) {
            ButtonIcon(if (copied) R.drawable.ic_check else R.drawable.ic_content_copy)
            Text(stringResource(if (copied) R.string.copied else R.string.copy))
        }
    }
}

@Composable
private fun Page(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconButton(onBack) { Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back)) }
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        }
        content()
    }
}

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            title,
            Modifier.padding(start = 4.dp, bottom = 5.dp).semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        content()
    }
}

private fun segment(first: Boolean, last: Boolean): RoundedCornerShape {
    val top = if (first) 28.dp else 8.dp
    val bottom = if (last) 28.dp else 8.dp
    return RoundedCornerShape(top, top, bottom, bottom)
}

@Composable
private fun Segment(first: Boolean = false, last: Boolean = false, content: @Composable () -> Unit) {
    Surface(
        Modifier.fillMaxWidth(), shape = segment(first, last),
        color = MaterialTheme.colorScheme.surfaceContainer, content = content,
    )
}

@Composable
private fun <T> Choice(title: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
            options.forEachIndexed { index, (value, label) ->
                ToggleButton(
                    checked = value == selected,
                    onCheckedChange = { onSelect(value) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics { role = Role.RadioButton },
                    shapes = when (index) {
                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    },
                ) { Text(label, maxLines = 1) }
            }
        }
    }
}

@Composable
private fun SwitchLine(@DrawableRes icon: Int, title: Int, text: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.toggleable(checked, role = Role.Switch, onValueChange = onChange).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(painterResource(icon), null, tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(text), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, null)
    }
}

@Composable
private fun LinkLine(@DrawableRes icon: Int, title: Int, first: Boolean = false, last: Boolean = false, onClick: () -> Unit) {
    Surface(
        onClick, Modifier.fillMaxWidth(), shape = segment(first, last), color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 18.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(painterResource(icon), null, tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
        }
    }
}
