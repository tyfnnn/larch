package app.taigaclient.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.taigaclient.feature.Store
import coil3.compose.AsyncImage
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.time.Clock
import kotlin.time.Instant

/** Keeps a shared [Store] alive across recompositions and configuration changes, and closes it with the screen. */
private class StoreHolder<S : Store<*>>(val store: S) : ViewModel() {
    override fun onCleared() = store.close()
}

@Composable
fun <S : Store<*>> rememberStore(key: String, create: () -> S): S {
    val holder: StoreHolder<S> = viewModel(key = key) { StoreHolder(create()) }
    return holder.store
}

@Composable
fun <T : Any> Store<T>.collect(): State<T> = state.collectAsStateWithLifecycle()

/** Shows a store's transient error in the snackbar, then clears it. */
@Composable
fun ErrorSnackbar(error: String?, host: SnackbarHostState, onShown: () -> Unit) {
    LaunchedEffect(error) {
        if (error != null) {
            host.showSnackbar(error)
            onShown()
        }
    }
}

@Composable
fun FullScreenLoading() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

@Composable
fun FullScreenError(message: String, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Outlined.CloudOff, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(message, Modifier.padding(vertical = 16.dp), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
        FilledTonalButton(onClick = onRetry) { Text("Try again") }
    }
}

@Composable
fun EmptyState(title: String, message: String? = null, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        if (message != null) {
            Text(
                message, Modifier.padding(top = 8.dp), textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** A status (or type/priority/severity) as a tinted pill in the colour Taiga assigns it. */
@Composable
fun StatusPill(name: String, colorHex: String?, modifier: Modifier = Modifier) {
    val color = taigaColor(colorHex) ?: MaterialTheme.colorScheme.outline
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = color.copy(alpha = 0.16f),
        contentColor = if (MaterialTheme.colorScheme.surface.luminance() > 0.5f) color.darken() else color,
    ) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(color))
            Text(name, Modifier.padding(start = 5.dp), style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}

private fun Color.darken(): Color = if (luminance() > 0.45f) copy(red = red * 0.55f, green = green * 0.55f, blue = blue * 0.55f) else this

@Composable
fun ColorDot(colorHex: String?, size: Dp = 10.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(taigaColor(colorHex) ?: MaterialTheme.colorScheme.outline))
}

@Composable
fun RefText(ref: Int) {
    Text("#$ref", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
}

/** User photo, or initials on a tinted circle when there is none. */
@Composable
fun Avatar(name: String, photo: String?, size: Dp = 32.dp) {
    if (!photo.isNullOrBlank()) {
        AsyncImage(model = photo, contentDescription = name, modifier = Modifier.size(size).clip(CircleShape))
    } else {
        val initials = name.split(' ', '.', '_', '-').filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }.ifEmpty { "?" }
        Box(
            Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(initials, color = MaterialTheme.colorScheme.onSecondaryContainer, fontSize = (size.value * 0.38f).sp, fontWeight = FontWeight.Medium)
        }
    }
}

/** "3h ago" style relative time for API timestamps; falls back to the raw string. */
fun relativeTime(iso: String?): String {
    if (iso == null) return ""
    val instant = runCatching { Instant.parse(iso) }.getOrNull() ?: return iso
    val seconds = (Clock.System.now() - instant).inWholeSeconds
    return when {
        seconds < 60 -> "just now"
        seconds < 3600 -> "${seconds / 60}m ago"
        seconds < 86_400 -> "${seconds / 3600}h ago"
        seconds < 7 * 86_400 -> "${seconds / 86_400}d ago"
        else -> {
            val date = instant.toLocalDateTime(TimeZone.currentSystemDefault()).date
            java.time.LocalDate.of(date.year, date.month.ordinal + 1, date.day).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
        }
    }
}

/** Formats a `YYYY-MM-DD` date in the user's locale. */
fun shortDate(isoDate: String?): String {
    if (isoDate == null) return ""
    return runCatching { java.time.LocalDate.parse(isoDate).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)) }.getOrDefault(isoDate)
}

fun formatPoints(points: Double?): String = when {
    points == null -> "–"
    points % 1.0 == 0.0 -> points.toLong().toString()
    else -> points.toString()
}
