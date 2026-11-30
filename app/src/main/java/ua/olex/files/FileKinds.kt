package ua.olex.files

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ua.olex.family.Accent
import ua.olex.family.Glyph
import ua.olex.family.Symbol
import ua.olex.files.model.Categories
import ua.olex.files.model.Category
import ua.olex.files.model.FileEntry
import ua.olex.files.model.Paths

data class Kind(val glyph: Glyph, val accent: Accent)

/** The symbol and tint of a file or folder, from its type. */
fun kindOf(e: FileEntry): Kind = if (e.isDirectory) Kind(Glyph.FOLDER, Accent.APPS) else when (Categories.of(e.name)) {
    Category.Images -> Kind(Glyph.IMAGE, Accent.CONNECTION)
    Category.Video -> Kind(Glyph.MOVIE, Accent.DISPLAY)
    Category.Audio -> Kind(Glyph.MUSIC_NOTE, Accent.SOUND)
    Category.Documents -> Kind(if (Paths.extension(e.name) == "pdf") Glyph.PICTURE_AS_PDF else Glyph.DESCRIPTION, Accent.STORAGE)
    Category.Apks -> Kind(Glyph.ANDROID, Accent.BATTERY)
    Category.Archives -> Kind(Glyph.FOLDER_ZIP, Accent.SYSTEM)
    Category.Other -> Kind(Glyph.DESCRIPTION, Accent.SYSTEM)
}

/** A rounded square tinted for the type, with the thumbnail over it once it is ready (only for rows on screen, since the row asks for it). */
@Composable
fun FileIcon(entry: FileEntry, thumbnails: Thumbnails?, modifier: Modifier = Modifier, size: Dp = 48.dp) {
    val kind = kindOf(entry)
    val px = with(LocalDensity.current) { size.roundToPx() }
    val thumbnail by produceState<ImageBitmap?>(null, entry.path, entry.modified, entry.size, px) {
        value = if (thumbnails != null && !entry.isDirectory) thumbnails.load(entry, px)?.asImageBitmap() else null
    }
    Box(modifier.size(size).clip(RoundedCornerShape(12.dp)).background(Color(kind.accent.disc)), contentAlignment = Alignment.Center) {
        val shown = thumbnail
        if (shown != null) Image(shown, null, Modifier.size(size), contentScale = ContentScale.Crop)
        else Symbol(kind.glyph, size = size * 0.55f, color = Color(kind.accent.ink), filled = true)
    }
}
