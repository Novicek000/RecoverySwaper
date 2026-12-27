package io.github.novicek000.recoveryswaper.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.novicek000.recoveryswaper.Actions
import io.github.novicek000.recoveryswaper.R
import io.github.novicek000.recoveryswaper.UiState
import io.github.novicek000.recoveryswaper.core.Bootloader
import io.github.novicek000.recoveryswaper.core.Entry
import io.github.novicek000.recoveryswaper.core.ImageWarning
import io.github.novicek000.recoveryswaper.core.RecoveryLocation
import io.github.novicek000.recoveryswaper.core.Source

/** What the user is being asked about on the home screen. */
private sealed interface Ask {
    data class Menu(val entry: Entry) : Ask
    data class Flash(val entry: Entry) : Ask
    data class Edit(val entry: Entry) : Ask
    data class Delete(val entry: Entry) : Ask
    data object Reboot : Ask
}

@Composable
fun HomeScreen(state: UiState, actions: Actions, onExport: (Entry) -> Unit, onSettings: () -> Unit) {
    var ask by remember { mutableStateOf<Ask?>(null) }
    val flashable = state.device?.location?.flashable == true
    val originals = state.entries.filter { it.source == Source.ORIGINAL }
    val others = state.entries.filter { it.source != Source.ORIGINAL && it.id != state.current?.id }
    val showEmpty = flashable && state.entries.all { it.source == Source.ORIGINAL }
    val showSection = showEmpty || others.isNotEmpty()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) actions.import(uri)
    }

    val insets = WindowInsets.safeDrawing.asPaddingValues()
    val direction = LocalLayoutDirection.current
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = insets.calculateStartPadding(direction) + 16.dp,
            end = insets.calculateEndPadding(direction) + 16.dp,
            top = insets.calculateTopPadding() + 16.dp,
            bottom = insets.calculateBottomPadding() + 16.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        item("bar") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.home_title),
                    Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.headlineLarge,
                )
                IconButton(onSettings, shapes = IconButtonDefaults.shapes(), modifier = Modifier.size(56.dp)) {
                    Icon(painterResource(R.drawable.ic_settings), stringResource(R.string.settings))
                }
                if (flashable) {
                    FilledIconButton(
                        { picker.launch(arrayOf("*/*")) },
                        shapes = IconButtonDefaults.shapes(shape = RoundedCornerShape(20.dp)),
                        modifier = Modifier.size(56.dp),
                    ) {
                        Icon(painterResource(R.drawable.ic_add), stringResource(R.string.add_image), Modifier.size(28.dp))
                    }
                }
            }
            Spacer(Modifier.height(13.dp))
        }

        item("notices") { Notices(state, actions, onFlash = { ask = Ask.Flash(it) }) }

        item("current") {
            CurrentCard(state, onReboot = { ask = Ask.Reboot }, onMore = { ask = Ask.Menu(it) })
            Spacer(Modifier.height(16.dp))
        }

        if (showSection) {
            item("title") {
                Text(
                    stringResource(R.string.my_recoveries),
                    Modifier.padding(start = 4.dp, bottom = 5.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (showEmpty) {
            item("empty") {
                Surface(
                    Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.empty_title), style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(R.string.empty_text),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        itemsIndexed(others, key = { _, entry -> entry.id }) { index, entry ->
            EntryRow(
                entry,
                first = index == 0,
                last = index == others.lastIndex,
                flashable = flashable,
                onFlash = { ask = Ask.Flash(entry) },
                onMore = { ask = Ask.Menu(entry) },
                modifier = Modifier.animateItem(),
            )
        }

        itemsIndexed(originals, key = { _, entry -> entry.id }) { index, entry ->
            if (index == 0 && showSection) Spacer(Modifier.height(16.dp))
            OriginalCard(
                entry,
                canRestore = flashable && entry.id != state.current?.id,
                onRestore = { ask = Ask.Flash(entry) },
                onExport = { onExport(entry) },
                onMore = { ask = Ask.Menu(entry) },
            )
        }
    }

    val close = { ask = null }
    when (val question = ask) {
        is Ask.Menu -> EntryMenu(
            question.entry,
            canFlash = flashable && question.entry.id != state.current?.id,
            canDelete = question.entry.source != Source.ORIGINAL || state.settings.allowDeleteOriginal,
            onDismiss = close,
            onFlash = { ask = Ask.Flash(question.entry) },
            onExport = { close(); onExport(question.entry) },
            onEdit = { ask = Ask.Edit(question.entry) },
            onDelete = { ask = Ask.Delete(question.entry) },
        )
        is Ask.Flash -> FlashDialog(question.entry, state, actions, close)
        is Ask.Edit -> NameDialog(
            stringResource(R.string.edit_title), question.entry.title(), question.entry.note,
            onSave = { name, note -> close(); actions.rename(question.entry, name, note) },
            onDismiss = close,
        )
        is Ask.Delete -> ConfirmDialog(
            R.drawable.ic_delete, stringResource(R.string.delete_title, question.entry.title()), R.string.delete,
            onConfirm = { actions.delete(question.entry) }, onDismiss = close, dangerous = true,
        ) {
            val original = question.entry.source == Source.ORIGINAL
            Text(stringResource(if (original) R.string.delete_original_text else R.string.delete_text))
        }
        Ask.Reboot -> ConfirmDialog(
            R.drawable.ic_restart_alt, stringResource(R.string.reboot_title), R.string.restart,
            onConfirm = actions::rebootToRecovery, onDismiss = close,
        ) { Text(stringResource(R.string.reboot_text)) }
        null -> Unit
    }
}

@Composable
private fun Notices(state: UiState, actions: Actions, onFlash: (Entry) -> Unit) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        state.update?.let { update ->
            Notice(R.drawable.ic_update, stringResource(R.string.update_available, update.version), null, warning = false) {
                Button({ context.startActivity(Intent(Intent.ACTION_VIEW, update.url.toUri())) }) {
                    Text(stringResource(R.string.open))
                }
            }
        }
        if (state.device?.location?.flashable == false) {
            Notice(R.drawable.ic_warning, stringResource(R.string.boot_only_title), stringResource(R.string.boot_only_text), warning = true)
        } else if (state.device?.bootloader == Bootloader.LOCKED) {
            Notice(
                R.drawable.ic_lock, stringResource(R.string.locked_bootloader_title),
                stringResource(R.string.locked_bootloader_text), warning = true,
            )
        }
        if (state.changed && state.device?.location?.flashable == true) {
            Notice(R.drawable.ic_swap_vert, stringResource(R.string.changed_title), stringResource(R.string.changed_text), warning = false) {
                TextButton(
                    actions::keepCurrent,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onTertiaryContainer),
                ) { Text(stringResource(R.string.keep_current)) }
                state.replaced?.let { entry ->
                    Button({ onFlash(entry) }) { Text(stringResource(R.string.flash_again)) }
                }
            }
        }
        // Keeps the gap below only when there is something above it.
        if (state.update != null || state.changed || state.device?.location?.flashable == false ||
            state.device?.bootloader == Bootloader.LOCKED
        ) {
            Spacer(Modifier.height(5.dp))
        }
    }
}

@Composable
private fun CurrentCard(state: UiState, onReboot: () -> Unit, onMore: (Entry) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val entry = state.current
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(36.dp), color = scheme.primary, contentColor = scheme.onPrimary) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                if (entry != null) EntryBadge(entry, 84.dp, container = scheme.onPrimary, content = scheme.primary)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(R.string.on_phone), style = MaterialTheme.typography.labelLarge)
                    Text(
                        entry?.title() ?: stringResource(R.string.unknown_recovery),
                        style = if ((entry?.name?.length ?: 99) in 1..10) {
                            MaterialTheme.typography.headlineLarge
                        } else {
                            MaterialTheme.typography.headlineSmall
                        },
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        entry?.let { subtitle(it) } ?: stringResource(R.string.unknown_recovery_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onReboot,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.weight(1f).height(56.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = scheme.onPrimary, contentColor = scheme.primary),
                ) {
                    ButtonIcon(R.drawable.ic_restart_alt)
                    Text(stringResource(R.string.start_recovery))
                }
                if (entry != null) {
                    FilledIconButton(
                        { onMore(entry) },
                        shapes = IconButtonDefaults.shapes(shape = RoundedCornerShape(18.dp)),
                        modifier = Modifier.size(56.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = scheme.primaryContainer,
                            contentColor = scheme.onPrimaryContainer,
                        ),
                    ) {
                        Icon(painterResource(R.drawable.ic_more_vert), stringResource(R.string.more, entry.title()))
                    }
                }
            }
        }
    }
}

@Composable
private fun subtitle(entry: Entry): String =
    if (entry.note.isBlank()) sizeText(entry.size) else "${sizeText(entry.size)} · ${entry.note}"

@Composable
private fun EntryRow(
    entry: Entry,
    first: Boolean,
    last: Boolean,
    flashable: Boolean,
    onFlash: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val top = if (first) 28.dp else 8.dp
    val bottom = if (last) 28.dp else 8.dp
    val shape = RoundedCornerShape(top, top, bottom, bottom)
    Surface(modifier.fillMaxWidth(), shape = shape, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            Modifier
                .clip(shape)
                .combinedClickable(onClick = onMore, onLongClick = onMore)
                .padding(start = 14.dp, top = 14.dp, bottom = 14.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EntryBadge(entry, 48.dp)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(entry.title(), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    subtitle(entry),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (flashable) {
                Button(
                    onFlash,
                    shapes = ButtonDefaults.shapes(),
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    modifier = Modifier.height(48.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                ) {
                    // With large text the name needs the room more than the icon does.
                    if (LocalDensity.current.fontScale <= 1.15f) ButtonIcon(R.drawable.ic_bolt)
                    Text(stringResource(R.string.flash))
                }
            }
            IconButton(onMore) {
                Icon(painterResource(R.drawable.ic_more_vert), stringResource(R.string.more, entry.title()))
            }
        }
    }
}

@Composable
private fun OriginalCard(entry: Entry, canRestore: Boolean, onRestore: () -> Unit, onExport: () -> Unit, onMore: () -> Unit) {
    val shape = RoundedCornerShape(28.dp)
    Surface(Modifier.fillMaxWidth(), shape = shape, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(
            Modifier
                .clip(shape)
                .combinedClickable(onClick = onMore, onLongClick = onMore)
                .padding(start = 18.dp, top = 14.dp, bottom = 14.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(painterResource(R.drawable.ic_shield), null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f).padding(start = 6.dp)) {
                Text(
                    if (entry.name.isBlank() && entry.slot == null) stringResource(R.string.original_backup) else entry.title(),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    stringResource(R.string.backed_up_on, entry.addedOn()),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (canRestore) {
                FilledTonalButton(onRestore, shapes = ButtonDefaults.shapes(), modifier = Modifier.height(48.dp)) {
                    Text(stringResource(R.string.restore))
                }
                IconButton(onExport) {
                    Icon(painterResource(R.drawable.ic_ios_share), stringResource(R.string.export))
                }
            } else {
                OutlinedButton(onExport, shapes = ButtonDefaults.shapes(), modifier = Modifier.height(48.dp)) {
                    ButtonIcon(R.drawable.ic_ios_share)
                    Text(stringResource(R.string.export))
                }
            }
        }
    }
}

@Composable
private fun EntryMenu(
    entry: Entry,
    canFlash: Boolean,
    canDelete: Boolean,
    onDismiss: () -> Unit,
    onFlash: () -> Unit,
    onExport: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    ModalBottomSheet(onDismiss) {
        Column(
            Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                Modifier.padding(start = 4.dp, bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                EntryBadge(entry, 56.dp)
                Column {
                    Text(entry.title(), style = MaterialTheme.typography.titleLarge)
                    Text(subtitle(entry), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            val rows = buildList {
                if (canFlash) {
                    val label = if (entry.source == Source.ORIGINAL) R.string.restore else R.string.flash
                    add(MenuRow(R.drawable.ic_bolt, label, onFlash))
                }
                add(MenuRow(R.drawable.ic_ios_share, R.string.export, onExport))
                add(MenuRow(R.drawable.ic_edit, R.string.edit_title, onEdit))
                if (canDelete) add(MenuRow(R.drawable.ic_delete, R.string.delete, onDelete))
            }
            rows.forEachIndexed { index, row ->
                val top = if (index == 0) 24.dp else 6.dp
                val bottom = if (index == rows.lastIndex) 24.dp else 6.dp
                val color = if (row.label == R.string.delete) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                Surface(
                    row.onClick, Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(top, top, bottom, bottom),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = color,
                ) {
                    Row(Modifier.padding(horizontal = 20.dp, vertical = 18.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Icon(painterResource(row.icon), null)
                        Text(stringResource(row.label), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}

private class MenuRow(@param:DrawableRes val icon: Int, val label: Int, val onClick: () -> Unit)

@Composable
private fun FlashDialog(entry: Entry, state: UiState, actions: Actions, onDismiss: () -> Unit) {
    val original = entry.source == Source.ORIGINAL
    val warnings = remember(entry.id) { actions.warnings(entry) }
    ConfirmDialog(
        R.drawable.ic_bolt,
        if (original) stringResource(R.string.restore_title) else stringResource(R.string.flash_title, entry.title()),
        if (original) R.string.restore else R.string.flash,
        onConfirm = { actions.flash(entry) },
        onDismiss = onDismiss,
    ) {
        Text(stringResource(R.string.flash_text, state.device?.targets.orEmpty().joinToString { it.name }))
        val alerts = buildList {
            if (state.device?.location == RecoveryLocation.VENDOR_BOOT && !original) add(R.string.flash_vendor_boot)
            if (state.device?.bootloader == Bootloader.LOCKED) add(R.string.locked_bootloader_text)
            if (ImageWarning.OTHER_HEADER_VERSION in warnings) add(R.string.warn_header)
            if (ImageWarning.MAYBE_NOT_RECOVERY in warnings) add(R.string.warn_not_recovery)
        }
        alerts.forEach {
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.errorContainer) {
                Text(stringResource(it), Modifier.padding(16.dp))
            }
        }
    }
}
