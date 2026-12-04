package ke.co.majilink.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ke.co.majilink.ui.theme.MajiPalette
import kotlinx.coroutines.delay

/** A message for the user: an error stays until dismissed, a confirmation fades on its own. */
data class UiMessage(val text: String, val isError: Boolean = true)

@Composable
fun MessageBanner(message: UiMessage?, onDismiss: () -> Unit) {
    LaunchedEffect(message) {
        if (message != null && !message.isError) {
            delay(3_500)
            onDismiss()
        }
    }
    AnimatedVisibility(
        visible = message != null,
        enter = fadeIn(tween(180)) + expandVertically(tween(200)),
        exit = fadeOut(tween(120)) + shrinkVertically(tween(160))
    ) {
        val isError = message?.isError != false
        Surface(
            color = if (isError) MaterialTheme.colorScheme.errorContainer else MajiPalette.Success.copy(alpha = 0.16f),
            contentColor = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface,
            shape = RoundedCornerShape(14.dp),
            border = if (isError) null else BorderStroke(1.dp, MajiPalette.Success.copy(alpha = 0.45f)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp)
        ) {
            Row(
                Modifier.padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    if (isError) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = if (isError) MaterialTheme.colorScheme.onErrorContainer else MajiPalette.Success,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(message?.text.orEmpty(), modifier = Modifier.weight(1f), fontSize = 14.sp)
                IconButton(onClick = onDismiss, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "Dismiss", modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

/** Tinted explanation box: what a status means or what the user should do next. */
@Composable
fun InfoNote(text: String, modifier: Modifier = Modifier, tone: Color = MaterialTheme.colorScheme.primary) {
    Surface(
        color = tone.copy(alpha = 0.12f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, tone.copy(alpha = 0.3f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Rounded.Info, contentDescription = null, tint = tone, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(text, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
fun ConfirmDialog(
    title: String,
    body: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    danger: Boolean = false,
    dismissLabel: String = "Not now"
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            TextButton(onClick = {
                onConfirm()
                onDismiss()
            }) {
                Text(
                    confirmLabel,
                    color = if (danger) MajiPalette.Danger else MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(dismissLabel) } }
    )
}

/**
 * Asks why (cancel, decline). Quick picks cover the usual cases; "Other" opens a
 * text field. The confirm button stays off until there is a reason.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReasonDialog(
    title: String,
    reasons: List<String>,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    body: String? = null
) {
    var picked by remember { mutableStateOf<String?>(null) }
    var other by remember { mutableStateOf("") }
    val reason = if (picked == OTHER) other.trim() else picked.orEmpty()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                body?.let {
                    Text(it, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(10.dp))
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    (reasons + OTHER).forEach { option ->
                        SelectChip(option, selected = picked == option, onClick = { picked = option })
                    }
                }
                if (picked == OTHER) {
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = other,
                        onValueChange = { other = it.take(200) },
                        label = { Text("Reason") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = reason.length >= 3,
                onClick = {
                    onConfirm(reason)
                    onDismiss()
                }
            ) { Text(confirmLabel, color = MajiPalette.Danger, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Keep it") } }
    )
}

private const val OTHER = "Other"

@Composable
fun SelectChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = .45f)
        ),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Text(
            label,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
        )
    }
}

@Composable
fun StarRatingInput(stars: Int, onChange: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        (1..5).forEach { value ->
            IconButton(onClick = { onChange(value) }, modifier = Modifier.size(44.dp)) {
                Icon(
                    if (value <= stars) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                    contentDescription = "$value star${if (value == 1) "" else "s"}",
                    tint = MajiPalette.Warning,
                    modifier = Modifier.size(34.dp)
                )
            }
        }
    }
}

/** Seconds left, ticking locally between server refreshes. Null once it reaches zero. */
@Composable
fun rememberCountdown(seconds: Int?): Int? {
    var left by remember(seconds) { mutableIntStateOf(seconds ?: -1) }
    LaunchedEffect(seconds) {
        while (left > 0) {
            delay(1_000)
            left--
        }
    }
    return if (seconds == null || left <= 0) null else left
}

fun formatCountdown(seconds: Int): String = "%d:%02d".format(seconds / 60, seconds % 60)
