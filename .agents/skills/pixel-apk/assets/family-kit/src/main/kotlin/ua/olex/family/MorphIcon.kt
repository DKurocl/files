package ua.olex.family

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.launch
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Where one part of an icon stands: a pivot, a shift, a turn, a stretch (also along one axis). */
class PartPose {
    var px = 480f; var py = -480f
    var dx = 0f; var dy = 0f
    var rotation = 0f   // degrees
    var sx = 1f; var sy = 1f
    var axis = 0f       // degrees: sx and sy apply along this axis and across it
    fun reset(cx: Float = 480f, cy: Float = -480f) { px = cx; py = cy; dx = 0f; dy = 0f; rotation = 0f; sx = 1f; sy = 1f; axis = 0f }

    /** The 2x3 affine matrix (a b c d e f) of this pose: x' = a x + c y + e, y' = b x + d y + f. */
    fun matrix(m: FloatArray) {
        val r = rotation * (PI.toFloat() / 180f); val q = axis * (PI.toFloat() / 180f)
        val cr = cos(r); val sr = sin(r); val cq = cos(q); val sq = sin(q)
        val b11 = sx * cq * cq + sy * sq * sq; val b12 = (sx - sy) * cq * sq; val b22 = sx * sq * sq + sy * cq * cq
        val a = cr * b11 - sr * b12; val c = cr * b12 - sr * b22
        val b = sr * b11 + cr * b12; val d = sr * b12 + cr * b22
        m[0] = a; m[1] = b; m[2] = c; m[3] = d
        m[4] = px + dx - (a * px + c * py); m[5] = py + dy - (b * px + d * py)
    }
}

typealias PartFn = (part: Int, t: Float, pose: PartPose) -> Unit

/**
 * An icon that morphs. Its parts are the outline and filled masters of a Material Symbol (the same
 * contours at FILL 0 and FILL 1), so choosing it truly morphs one into the other, while each part
 * also moves in its own way: [on] plays when it is chosen, [off] when it is let go. Poses at the
 * start and the end of a gesture are the rest pose, so a gesture can be cut and replaced mid-way.
 */
class MorphIcon(val name: String, val contours: List<GlyphContour>, val on: PartFn, val off: PartFn, val onMs: Int = 380, val offMs: Int = 300) {
    /** Centre of each part at rest, in glyph units (y down, negative). */
    val centres: List<Pair<Float, Float>> = contours.map { c ->
        var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE; var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        for (i in c.empty.indices step 2) { minX = min(minX, c.empty[i]); maxX = max(maxX, c.empty[i]); minY = min(minY, c.empty[i + 1]); maxY = max(maxY, c.empty[i + 1]) }
        for (i in c.solid.indices step 2) { minX = min(minX, c.solid[i]); maxX = max(maxX, c.solid[i]); minY = min(minY, c.solid[i + 1]); maxY = max(maxY, c.solid[i + 1]) }
        ((minX + maxX) / 2f) to ((minY + maxY) / 2f)
    }

    /** Builds the whole icon for [fill] (0 outline, 1 filled) with each part's matrix from [matrices] (6 floats per part). */
    fun build(fill: Float, matrices: FloatArray, into: Path) {
        into.reset()
        contours.forEachIndexed { index, c ->
            val o = index * 6
            val a = matrices[o]; val b = matrices[o + 1]; val cc = matrices[o + 2]; val d = matrices[o + 3]; val e = matrices[o + 4]; val f = matrices[o + 5]
            fun vx(i: Int) = c.empty[i] + (c.solid[i] - c.empty[i]) * fill
            fun vy(i: Int) = c.empty[i + 1] + (c.solid[i + 1] - c.empty[i + 1]) * fill
            fun x(i: Int) = a * vx(i) + cc * vy(i) + e
            fun y(i: Int) = b * vx(i) + d * vy(i) + f
            var k = 0
            for (op in c.ops) when (op) {
                'M' -> { into.moveTo(x(k), y(k)); k += 2 }
                'L' -> { into.lineTo(x(k), y(k)); k += 2 }
                'Q' -> { into.quadraticTo(x(k), y(k), x(k + 2), y(k + 2)); k += 4 }
                'C' -> { into.cubicTo(x(k), y(k), x(k + 2), y(k + 2), x(k + 4), y(k + 4)); k += 6 }
            }
            into.close()
        }
    }

    fun evaluate(fn: PartFn, t: Float, out: FloatArray) {
        val pose = PartPose()
        contours.indices.forEach { i ->
            pose.reset(centres[i].first, centres[i].second)
            if (t > 0f && t < 1f) fn(i, t, pose)
            pose.matrix(scratch); System.arraycopy(scratch, 0, out, i * 6, 6)
        }
    }
    private val scratch = FloatArray(6)
}

private fun rank(i: Int, n: Int) = if (n <= 1) 0f else i.toFloat() / (n - 1)

/** Icons that move by themselves; one hand-made gesture per icon, and a family-wide fallback for the rest. */
object MorphIcons {
    private val cache = HashMap<String, MorphIcon>()

    fun of(name: String): MorphIcon = cache.getOrPut(name) { build(name) }

    private fun data(name: String): List<GlyphContour> = when (name) {
        "home" -> MorphGlyphData.HOME; "search" -> MorphGlyphData.SEARCH; "queue_music" -> MorphGlyphData.QUEUE_MUSIC; "apps" -> MorphGlyphData.APPS
        "menu_book" -> MorphGlyphData.MENU_BOOK; "auto_stories" -> MorphGlyphData.AUTO_STORIES; "folder" -> MorphGlyphData.FOLDER; "settings" -> MorphGlyphData.SETTINGS
        "notifications" -> MorphGlyphData.NOTIFICATIONS; "download" -> MorphGlyphData.DOWNLOAD; "movie" -> MorphGlyphData.MOVIE; "tv" -> MorphGlyphData.TV
        "person" -> MorphGlyphData.PERSON; "explore" -> MorphGlyphData.EXPLORE; "library_music" -> MorphGlyphData.LIBRARY_MUSIC; "storage" -> MorphGlyphData.STORAGE
        "schedule" -> MorphGlyphData.SCHEDULE; "history" -> MorphGlyphData.HISTORY; "computer" -> MorphGlyphData.COMPUTER; "headphones" -> MorphGlyphData.HEADPHONES
        "bolt" -> MorphGlyphData.BOLT; "shield" -> MorphGlyphData.SHIELD; "widgets" -> MorphGlyphData.WIDGETS; "map" -> MorphGlyphData.MAP
        "play_circle" -> MorphGlyphData.PLAY_CIRCLE; "bookmark" -> MorphGlyphData.BOOKMARK; "star" -> MorphGlyphData.STAR; "cloud" -> MorphGlyphData.CLOUD
        "lock" -> MorphGlyphData.LOCK; "battery_full" -> MorphGlyphData.BATTERY_FULL; "sync" -> MorphGlyphData.SYNC; "description" -> MorphGlyphData.DESCRIPTION
        "image" -> MorphGlyphData.IMAGE
        else -> throw IllegalArgumentException("No morph icon named $name")
    }

    /** Every icon that has been drawn, for tests and galleries. */
    val names = listOf("home", "search", "queue_music", "apps", "menu_book", "auto_stories", "folder", "settings", "notifications", "download", "movie", "tv", "person", "explore",
        "library_music", "storage", "schedule", "history", "computer", "headphones", "bolt", "shield", "widgets", "map", "play_circle", "bookmark", "star", "cloud", "lock", "battery_full", "sync", "description", "image")

    private fun build(name: String): MorphIcon {
        val contours = data(name)
        val centres = MorphIcon(name, contours, { _, _, _ -> }, { _, _, _ -> }).centres
        val (on, off) = gestures(name, centres)
        return MorphIcon(name, contours, on, off)
    }

    private fun pair(on: PartFn, off: PartFn): Pair<PartFn, PartFn> = on to off

    private fun gestures(name: String, c: List<Pair<Float, Float>>): Pair<PartFn, PartFn> = when (name) {
        "home" -> pair(home(), { _, t, p -> p.px = 480f; p.py = -120f; p.dy = 16f * bump(t, 0f, 1f); p.sy = 1f - 0.05f * bump(t, 0f, 1f) })
        "search" -> pair(search(), { _, t, p -> p.px = 380f; p.py = -580f; p.axis = 45f; p.sx = 1f + 0.12f * bump(t, 0f, 0.7f); p.sy = 1f - 0.07f * bump(t, 0f, 0.7f) })
        "queue_music" -> pair(queue(c), { i, t, p ->
            if (i == 0) { p.px = 700f; p.py = -170f; p.dy = -22f * bump(t, 0f, 0.7f) }
            else { val s = (3 - i) * 0.07f; p.dx = 46f * bump(t, s, s + 0.5f) }
        })
        "apps" -> pair(apps(c), { i, t, p -> val dx = c[i].first - 480f; val dy = c[i].second + 480f; val k = bump(t, 0f, 0.75f)
            p.px = c[i].first; p.py = c[i].second; p.dx = dx * 0.28f * k; p.dy = dy * 0.28f * k; p.sx = 1f - 0.18f * k; p.sy = p.sx })
        "menu_book", "auto_stories" -> pair(book(c), { i, t, p -> p.px = 480f; p.py = -490f
            if (i >= 4) p.dx = 50f * bump(t, 0.05f * (i - 4), 0.05f * (i - 4) + 0.6f) else if (i == 0) p.sx = 1f - 0.25f * bump(t, 0f, 0.8f) })
        "folder" -> pair(folder(), { _, t, p -> p.px = 480f; p.py = -160f; p.sy = 1f + 0.06f * bump(t, 0f, 1f); p.sx = 1f - 0.03f * bump(t, 0f, 1f) })
        "settings" -> pair({ _, t, p -> p.px = 480f; p.py = -480f; p.rotation = 45f * springIn(seg(t, 0f, 0.85f)); val s = 1f + 0.08f * bump(t, 0f, 0.5f); p.sx = s; p.sy = s },
            { _, t, p -> p.px = 480f; p.py = -480f; p.rotation = -18f * bump(t, 0f, 1f) })
        "notifications" -> pair(bell(c), { i, t, p -> p.px = 480f; p.py = -880f; p.rotation = (if (i == 2) -9f else 9f) * wobble(seg(t, if (i == 2) 0.06f else 0f, 1f), 1f) * 1.6f })
        "download" -> pair(download(), { i, t, p -> if (i == 0) { p.dy = -34f * bump(t, 0f, 0.6f) } })
        "movie", "tv" -> pair({ _, t, p -> p.px = 120f; p.py = -200f; p.rotation = -8f * bump(t, 0f, 0.3f) + 4f * wobble(seg(t, 0.3f, 1f), 1.2f) * 1.6f },
            { _, t, p -> p.px = 120f; p.py = -200f; p.rotation = 3f * bump(t, 0f, 1f) })
        "person" -> pair(person(), { i, t, p -> if (i == 0 || i == 3) p.dy = 20f * bump(t, 0f, 1f) })
        "explore" -> pair({ i, t, p -> p.px = 480f; p.py = -480f; if (i <= 1) p.rotation = 150f * springIn(seg(t, 0f, 0.9f)) },
            { i, t, p -> p.px = 480f; p.py = -480f; if (i <= 1) p.rotation = -40f * bump(t, 0f, 1f) })
        else -> pair(scatter(c, 1f), scatter(c, 0.45f))
    }

    private fun home(): PartFn = { _, t, p ->
        p.px = 480f; p.py = -120f
        val crouch = anticipate.transform(seg(t, 0f, 0.16f)) * (1f - seg(t, 0.16f, 0.26f))
        val air = bump(t, 0.16f, 0.58f); val land = wobble(seg(t, 0.56f, 1f), 1.2f)
        p.dy = -70f * air; p.sy = 1f - 0.14f * crouch + 0.08f * air - 0.1f * land; p.sx = 1f + 0.08f * crouch - 0.04f * air + 0.07f * land
    }

    /** The lens is squeezed along its handle's diagonal, then springs open past its size and settles. */
    private fun search(): PartFn = { _, t, p ->
        p.px = 380f; p.py = -580f; p.axis = 45f
        p.sx = 1f - 0.24f * bump(t, 0f, 0.42f) + 0.09f * wobble(seg(t, 0.4f, 1f), 1.3f) * 1.6f
        p.sy = 1f + 0.12f * bump(t, 0f, 0.42f) - 0.04f * wobble(seg(t, 0.4f, 1f), 1.3f) * 1.6f
    }

    private fun queue(c: List<Pair<Float, Float>>): PartFn = { i, t, p ->
        if (i == 0) {
            p.px = 700f; p.py = -170f
            val air = bump(t, 0.28f, 0.7f); p.dy = -80f * air; p.rotation = -14f * air + 8f * wobble(seg(t, 0.68f, 1f), 1f)
            val land = wobble(seg(t, 0.68f, 1f), 1f); p.sy = 1f - 0.12f * land; p.sx = 1f + 0.08f * land
        } else {
            val start = (3 - i) * 0.08f; val s = springIn(seg(t, start, start + 0.55f))
            p.px = 120f; p.py = c[i].second; p.dx = -150f * (1f - s); p.sx = 0.35f + 0.65f * s
        }
    }

    /** Nine dots close in on the middle, merge into one block, and spread out again with a bounce. */
    private fun apps(c: List<Pair<Float, Float>>): PartFn = { i, t, p ->
        val delay = 0.04f * rank(i, c.size)
        val close = seg(t, delay, 0.38f + delay); val closeE = close * close * (3f - 2f * close)
        val open = springIn(seg(t, 0.4f + delay, 1f))
        val k = if (t < 0.4f + delay) 1f - closeE else open
        p.px = c[i].first; p.py = c[i].second
        p.dx = (480f - c[i].first) * (1f - k); p.dy = (-480f - c[i].second) * (1f - k)
        val grow = 1f + 1.2f * (1f - k).coerceIn(0f, 1f); p.sx = grow; p.sy = grow
    }

    /** The left page folds into the spine and a new one opens; the lines on the right slide in one by one. */
    private fun book(c: List<Pair<Float, Float>>): PartFn = { i, t, p ->
        p.px = 480f; p.py = -490f
        when {
            i == 0 || i == 3 -> { p.sx = 1f - 0.97f * bump(t, 0.05f, 0.5f) + 0.06f * wobble(seg(t, 0.5f, 1f), 1f) }
            i >= 4 -> { val s = springIn(seg(t, 0.25f + 0.07f * (i - 4), 0.85f)); p.px = 560f; p.py = c[i].second; p.dx = 90f * (1f - s); p.sx = 0.25f + 0.75f * s }
            i == 2 -> p.sy = 1f + 0.04f * bump(t, 0f, 0.6f)
            else -> p.sx = 1f - 0.05f * bump(t, 0.1f, 0.6f)
        }
    }

    private fun folder(): PartFn = { _, t, p ->
        p.px = 480f; p.py = -160f
        val press = bump(t, 0f, 0.32f); val spring = wobble(seg(t, 0.3f, 1f), 1.2f) * 1.6f
        p.sy = 1f - 0.14f * press + 0.07f * spring; p.sx = 1f + 0.05f * press - 0.03f * spring; p.rotation = -4f * press
    }

    private fun bell(c: List<Pair<Float, Float>>): PartFn = { i, t, p ->
        p.px = 480f; p.py = -880f
        p.rotation = (if (i == 2) -1f else 1f) * 20f * wobble(seg(t, if (i == 2) 0.08f else 0f, 1f), 2.2f) * 1.6f
    }

    private fun download(): PartFn = { i, t, p ->
        if (i == 0) { p.dy = 72f * bump(t, 0f, 0.38f) - 22f * wobble(seg(t, 0.36f, 1f), 1f) }
        else { p.px = 480f; p.py = -160f; p.sy = 1f - 0.28f * bump(t, 0.18f, 0.55f) + 0.06f * wobble(seg(t, 0.5f, 1f), 1f) }
    }

    private fun person(): PartFn = { i, t, p ->
        val s = springIn(seg(t, 0f, 0.7f))
        when (i) {
            0, 3 -> { p.dy = 60f * (1f - s); p.px = c0(i); p.py = -640f; p.sx = 0.82f + 0.18f * s; p.sy = p.sx }
            else -> { p.dy = 80f * (1f - s) }
        }
    }
    private fun c0(i: Int) = 480f

    /** Fallback for icons without a hand-made gesture: every part steps out from the middle, staggered, and returns. */
    private fun scatter(c: List<Pair<Float, Float>>, amount: Float): PartFn = { i, t, p ->
        val d = 0.08f * rank(i, c.size)
        val k = bump(t, d, d + 0.7f)
        val vx = c[i].first - 480f; val vy = c[i].second + 480f
        val len = kotlin.math.sqrt(vx * vx + vy * vy).coerceAtLeast(1f)
        p.px = c[i].first; p.py = c[i].second
        p.dx = vx / len * 46f * amount * k; p.dy = vy / len * 46f * amount * k
        p.rotation = (if (i % 2 == 0) 1f else -1f) * 7f * amount * k; val s = 1f + 0.10f * amount * k; p.sx = s; p.sy = s
    }
}

/**
 * An icon that morphs between outline and filled and plays its own gesture when it is chosen or let
 * go. Interruptible: a gesture cut short hands its current pose to the next one, which eases out of
 * it instead of jumping. Nothing animates at rest, and in Battery Saver it only changes fill, at once.
 */
@Composable
fun MorphSymbol(icon: MorphIcon, active: Boolean, modifier: Modifier = Modifier, size: Dp = 24.dp, color: Color = LocalContentColor.current) {
    val still = LocalPowerSave.current
    val n = icon.contours.size
    val fill = remember { Animatable(if (active) 1f else 0f) }
    val time = remember { Animatable(1f) }
    val phaseOn = remember { mutableStateOf(active) }
    val seen = remember { mutableStateOf(active) }
    val from = remember { FloatArray(n * 6).also { identity(it) } }
    val handing = remember { mutableStateOf(false) }
    LaunchedEffect(active, still) {
        if (active == seen.value && !still) return@LaunchedEffect
        if (still) { fill.snapTo(if (active) 1f else 0f); time.snapTo(1f); seen.value = active; phaseOn.value = active; return@LaunchedEffect }
        // Freeze where the running gesture is, so the next one starts from there.
        icon.evaluate(if (phaseOn.value) icon.on else icon.off, time.value, from)
        handing.value = time.value < 1f
        seen.value = active; phaseOn.value = active
        time.snapTo(0f)
        val gesture = kotlinx.coroutines.CoroutineScope(kotlin.coroutines.coroutineContext)
        val job = gesture.launch { fill.animateTo(if (active) 1f else 0f, spring(dampingRatio = 0.72f, stiffness = 280f)) }
        time.animateTo(1f, tween(if (active) icon.onMs else icon.offMs, easing = LinearEasing))
        handing.value = false
        job.join()
    }
    val path = remember { Path() }
    val now = remember { FloatArray(n * 6) }
    val paint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    Canvas(modifier.size(size)) {
        val t = time.value
        icon.evaluate(if (phaseOn.value) icon.on else icon.off, t, now)
        if (handing.value) {
            val w = seg(t, 0f, 0.2f).let { it * it * (3f - 2f * it) }
            for (i in now.indices) now[i] = from[i] + (now[i] - from[i]) * w
        }
        icon.build(fill.value.coerceIn(0f, 1f), now, path)
        paint.color = color.toArgb()
        val native = drawContext.canvas.nativeCanvas
        native.save(); native.scale(this.size.minDimension / 960f, this.size.minDimension / 960f); native.translate(0f, 960f)
        native.drawPath(path.asAndroidPath(), paint); native.restore()
    }
}

private fun identity(m: FloatArray) { for (i in 0 until m.size / 6) { m[i * 6] = 1f; m[i * 6 + 1] = 0f; m[i * 6 + 2] = 0f; m[i * 6 + 3] = 1f; m[i * 6 + 4] = 0f; m[i * 6 + 5] = 0f } }
