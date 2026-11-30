package ua.olex.files

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import ua.olex.family.Glyph
import ua.olex.family.Surfaces
import ua.olex.family.Symbol
import ua.olex.family.rememberHaptics

/** What can be done with the selected items: five actions with a symbol and a word each, at the bottom. */
@Composable
fun SelectionBar(canShare: Boolean, onCopy: () -> Unit, onMove: () -> Unit, onTrash: () -> Unit, onShare: () -> Unit, onMore: () -> Unit) {
    Surface(color = Surfaces.card, shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) {
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 8.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            BarAction(Glyph.CONTENT_COPY, "Copy", true, onCopy)
            BarAction(Glyph.DRIVE_FILE_MOVE, "Move", true, onMove)
            BarAction(Glyph.DELETE, "Trash", true, onTrash)
            BarAction(Glyph.SHARE, "Share", canShare, onShare)
            BarAction(Glyph.MORE_HORIZ, "More", true, onMore)
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.BarAction(glyph: Glyph, label: String, enabled: Boolean, onClick: () -> Unit) {
    val haptics = rememberHaptics()
    Column(Modifier.weight(1f).heightIn(min = 64.dp).clickable(enabled = enabled, role = Role.Button) { haptics.tick(); onClick() }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Symbol(glyph, size = 24.dp, color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f))
        Text(label, style = MaterialTheme.typography.labelMedium, color = if (enabled) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f))
    }
}
