package ua.olex.files

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import ua.olex.family.Surfaces
import ua.olex.family.UiTokens
import ua.olex.files.ops.OpState
import ua.olex.files.ops.Operation
import ua.olex.files.ops.Progress

/** Every operation of this run: a flat progress bar, speed and time left while it works, the result when it is over. */
@Composable
fun OperationsCard(operations: List<Operation>, onDismiss: (Operation) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { for (op in operations) OperationRow(op, onDismiss) }
}

@Composable
private fun OperationRow(op: Operation, onDismiss: (Operation) -> Unit) {
    val p by op.progress.collectAsState()
    OperationRowContent(op.title, p, op.paused, onPause = { op.pause() }, onResume = { op.resume() }, onCancel = { op.cancel() }, onDismiss = { onDismiss(op) })
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun OperationRowContent(title: String, p: Progress, paused: Boolean, onPause: () -> Unit, onResume: () -> Unit, onCancel: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    Surface(shape = RoundedCornerShape(UiTokens.outerCorner), color = Surfaces.card) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            if (!p.finished) {
                LinearProgressIndicator(progress = { p.fraction }, Modifier.fillMaxWidth(), drawStopIndicator = {})
                val speed = if (p.bytesPerSecond > 0) Formatter.formatShortFileSize(context, p.bytesPerSecond) + "/s" else null
                val line = if (p.state == OpState.Paused) "Paused" else listOfNotNull("${(p.fraction * 100).toInt()}%", speed, p.etaSeconds?.let(::etaText)).joinToString(" · ")
                Text(line, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (p.current.isNotEmpty()) Text(p.current, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = if (paused) onResume else onPause, modifier = Modifier.heightIn(min = 48.dp), shapes = ButtonDefaults.shapes()) { Text(if (paused) "Resume" else "Pause") }
                    OutlinedButton(onClick = onCancel, modifier = Modifier.heightIn(min = 48.dp), shapes = ButtonDefaults.shapes()) { Text("Cancel") }
                }
            } else {
                val text = when {
                    p.state == OpState.Cancelled -> "Cancelled. ${p.filesDone} of ${p.filesTotal} done."
                    p.problems.isNotEmpty() -> "${p.problems.size} could not be done: ${p.problems.first().message}"
                    else -> "Done. ${p.filesDone} item${if (p.filesDone == 1) "" else "s"}."
                }
                Text(text, style = MaterialTheme.typography.bodyMedium, color = if (p.problems.isNotEmpty() || p.state == OpState.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp), shapes = ButtonDefaults.shapes()) { Text("Dismiss") }
            }
        }
    }
}
