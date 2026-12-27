package io.github.novicek000.recoveryswaper.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.novicek000.recoveryswaper.R
import io.github.novicek000.recoveryswaper.core.Entry
import io.github.novicek000.recoveryswaper.core.Source
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@Composable
fun Entry.title(): String = when {
    name.isNotBlank() -> name
    source == Source.ORIGINAL && slot != null ->
        stringResource(R.string.original_name_slot, slot.removePrefix("_").uppercase(Locale.ROOT))
    source == Source.ORIGINAL -> stringResource(R.string.original_name)
    else -> stringResource(R.string.saved_name, addedOn())
}

fun Entry.addedOn(): String = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(addedAt))

@Composable
fun sizeText(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return stringResource(R.string.size_mb, if (mb >= 10) "%.0f".format(mb) else "%.1f".format(mb))
}

@Composable
fun ButtonIcon(@DrawableRes icon: Int) {
    Icon(painterResource(icon), null, Modifier.size(ButtonDefaults.IconSize))
    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
}

/** The round mark of a recovery; its shape and colours stay the same for the same image. */
@Composable
fun EntryBadge(entry: Entry, size: Dp, container: Color? = null, content: Color? = null) {
    val seed = entry.sha256.take(6).toIntOrNull(16) ?: 0
    val shapes = listOf(
        MaterialShapes.Cookie9Sided, MaterialShapes.Cookie6Sided, MaterialShapes.Clover4Leaf,
        MaterialShapes.Sunny, MaterialShapes.Cookie4Sided, MaterialShapes.Clover8Leaf,
    )
    val scheme = MaterialTheme.colorScheme
    val colors = listOf(
        scheme.tertiaryContainer to scheme.onTertiaryContainer,
        scheme.secondaryContainer to scheme.onSecondaryContainer,
        scheme.primaryContainer to scheme.onPrimaryContainer,
    )
    val (back, front) = colors[seed / shapes.size % colors.size]
    Box(
        Modifier.size(size).clip(shapes[seed % shapes.size].toShape()).background(container ?: back),
        contentAlignment = Alignment.Center,
    ) {
        val color = content ?: front
        if (entry.source == Source.ORIGINAL) {
            Icon(painterResource(R.drawable.ic_shield), null, Modifier.size(size * 0.45f), tint = color)
        } else {
            val letter = entry.name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?"
            Text(
                letter,
                color = color,
                fontWeight = FontWeight.ExtraBold,
                style = if (size > 60.dp) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.titleLarge,
            )
        }
    }
}

/** A coloured notice with up to two actions. */
@Composable
fun Notice(
    @DrawableRes icon: Int,
    title: String,
    text: String?,
    warning: Boolean,
    modifier: Modifier = Modifier,
    actions: (@Composable () -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = if (warning) scheme.errorContainer else scheme.tertiaryContainer,
        contentColor = if (warning) scheme.onErrorContainer else scheme.onTertiaryContainer,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Icon(painterResource(icon), null)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    if (text != null) Text(text, style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (actions != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) { actions() }
            }
        }
    }
}

/** A whole-screen state: a picture, a title, a line of text and what to do next. */
@Composable
fun FullScreenState(title: String, text: String?, picture: @Composable () -> Unit, actions: @Composable () -> Unit = {}) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        picture()
        Spacer(Modifier.size(8.dp))
        Text(title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        if (text != null) {
            Text(
                text,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        actions()
    }
}

@Composable
fun BigShape(@DrawableRes icon: Int, warning: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier.size(168.dp).clip(MaterialShapes.Cookie9Sided.toShape())
            .background(if (warning) scheme.errorContainer else scheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(icon), null, Modifier.size(72.dp),
            tint = if (warning) scheme.onErrorContainer else scheme.onPrimaryContainer,
        )
    }
}

@Composable
fun ConfirmDialog(
    @DrawableRes icon: Int,
    title: String,
    @StringRes confirm: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dangerous: Boolean = false,
    content: @Composable () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(icon), null) },
        title = { Text(title, textAlign = TextAlign.Center) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
        },
        confirmButton = {
            TextButton(
                onClick = { onDismiss(); onConfirm() },
                colors = if (dangerous) {
                    ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                } else {
                    ButtonDefaults.textButtonColors()
                },
            ) { Text(stringResource(confirm)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
