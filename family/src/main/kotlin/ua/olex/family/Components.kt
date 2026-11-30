@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package ua.olex.family

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * The owner's app family (Earbuds, VPN, Music, TV, ...) shares one settings language, taken from
 * Android 17's own Settings: text rows in connected groups, coloured discs only on entries that open
 * a section, the Pixel switch, and choices on a page of their own.
 */

/**
 * The top level of Android Settings marks each entry with a bright disc of a fixed hue and a filled
 * symbol in a deep tone of the same hue (sound pink, connections cyan, storage yellow...). Only the
 * entries that lead somewhere get one; rows inside a page are text only.
 */
enum class Accent(val disc: Long, val ink: Long) {
    SOUND(0xFFFFAFD8, 0xFF5F1145), CONNECTION(0xFF7DD3F7, 0xFF003548), APPS(0xFFA8C7FA, 0xFF0B305F),
    BATTERY(0xFF86D993, 0xFF003916), DISPLAY(0xFFFFB68A, 0xFF552100), STORAGE(0xFFFDC424, 0xFF3F2E00), SYSTEM(0xFFC4C7C5, 0xFF2D3133),
}

@Composable
fun AccentDisc(glyph: Glyph, accent: Accent, size: androidx.compose.ui.unit.Dp = 40.dp) {
    Surface(shape = CircleShape, color = Color(accent.disc), modifier = Modifier.size(size)) {
        Box(contentAlignment = Alignment.Center) { Symbol(glyph, size = size * 0.6f, color = Color(accent.ink), filled = true) }
    }
}

/**
 * An empty page (nothing here yet, a sensor or permission is missing): a cookie shape with a symbol,
 * a title, one line and at most one action, centred. Never a list of reasons.
 */
@Composable
fun EmptyState(glyph: Glyph, title: String, line: String, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null) {
    val cs = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(96.dp).background(Surfaces.control, androidx.compose.material3.MaterialShapes.Cookie9Sided.toShape()), contentAlignment = Alignment.Center) {
            Symbol(glyph, size = 40.dp, color = cs.onSurfaceVariant)
        }
        Text(title, style = MaterialTheme.typography.titleLarge, color = cs.onSurface, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Text(line, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (action != null && onAction != null) {
            val haptics = rememberHaptics()
            androidx.compose.material3.FilledTonalButton(onClick = { haptics.tick(); onAction() }, shapes = androidx.compose.material3.ButtonDefaults.shapes()) { Text(action) }
        }
    }
}

/**
 * Pixel Settings' switch (SettingsLib's expressive MaterialSwitch): the thumb always carries an
 * icon, a check when on and a cross when off; the thumb slides without overshoot and grows while
 * pressed. A null [onCheckedChange] leaves the tap to the row around it.
 */
@Composable
fun PixelSwitch(
    checked: Boolean, modifier: Modifier = Modifier, onCheckedChange: ((Boolean) -> Unit)? = null,
    enabled: Boolean = true, interactionSource: MutableInteractionSource? = null,
) {
    val cs = MaterialTheme.colorScheme
    MaterialTheme(motionScheme = MotionScheme.standard()) {
        Switch(
            checked = checked, onCheckedChange = onCheckedChange, modifier = modifier, enabled = enabled, interactionSource = interactionSource,
            colors = SwitchDefaults.colors(uncheckedThumbColor = cs.outline, uncheckedIconColor = cs.surfaceContainerHighest),
            thumbContent = {
                Symbol(if (checked) Glyph.CHECK else Glyph.CLOSE, size = SwitchDefaults.IconSize,
                    color = if (checked) cs.primary else cs.surfaceContainerHighest, pressed = false)
            },
        )
    }
}

/** A section title over a group: primary colour, titleSmall, 16 dp in from the group's edge. */
@Composable
fun GroupTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
        modifier = modifier.semantics { heading() }.padding(start = 16.dp, top = 20.dp, bottom = 8.dp))
}

/** Where a row sits in its group: the group's outer corners are round, the inner ones tight. */
data class RowPlace(val first: Boolean, val last: Boolean) {
    companion object { val Alone = RowPlace(first = true, last = true) }
}

const val ROW_GAP_DP = 2

/**
 * One row of a settings group, as Android 17 draws it: the group's outer corners round (28 dp), the
 * joins tight (4 dp) with a 2 dp gap. A press is the system ripple and nothing else (the owner's pick:
 * rows never change shape). Text only: a title and at most one grey summary line, never a value on the
 * side; [leading] is only for entries that open a section ([AccentDisc] at the top level, [EntryIcon] one level down).
 */
@Composable
fun FamilyRow(
    place: RowPlace, title: String, summary: String?, modifier: Modifier = Modifier,
    enabled: Boolean = true, danger: Boolean = false, leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null, toggle: Boolean? = null, selected: Boolean? = null,
    interaction: MutableInteractionSource = remember { MutableInteractionSource() },
    /** A long press (for rows that can be selected, such as files). With it the row also reports its [highlighted] state as selected. */
    onLongClick: (() -> Unit)? = null,
    /** The row is part of a selection: it takes the container tone instead of the card tone. */
    highlighted: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    val enter = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val exit = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val outer = UiTokens.outerCorner; val inner = UiTokens.innerCorner
    val shape = RoundedCornerShape(if (place.first) outer else inner, if (place.first) outer else inner, if (place.last) outer else inner, if (place.last) outer else inner)
    val semantics = Modifier.semantics {
        when {
            toggle != null -> { role = Role.Switch; toggleableState = ToggleableState(toggle) }
            selected != null -> { role = Role.RadioButton; this.selected = selected }
            onLongClick != null -> this.selected = highlighted
        }
    }
    val paper by animateColorAsState(if (highlighted) cs.secondaryContainer else Surfaces.card, MaterialTheme.motionScheme.fastEffectsSpec(), label = "Row tone")
    val content: @Composable () -> Unit = {
        Row(Modifier.heightIn(min = UiTokens.rowMinHeight).padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            leading?.invoke()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, color = if (danger) cs.error else if (highlighted) cs.onSecondaryContainer else cs.onSurface)
                if (summary != null) AnimatedContent(summary, label = "Row summary", transitionSpec = { fadeIn(enter) togetherWith fadeOut(exit) }) {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = if (highlighted) cs.onSecondaryContainer else cs.onSurfaceVariant)
                }
            }
            trailing?.invoke()
        }
    }
    if (onClick != null && onLongClick != null) Surface(shape = shape, color = paper, modifier = modifier.fillMaxWidth().then(semantics)) {
        Box(Modifier.combinedClickable(enabled = enabled, interactionSource = interaction, indication = androidx.compose.material3.ripple(), onClick = onClick, onLongClick = onLongClick)) { content() }
    }
    else if (onClick != null) Surface(onClick = onClick, enabled = enabled, shape = shape, color = paper, interactionSource = interaction,
        modifier = modifier.fillMaxWidth().then(semantics), content = content)
    else Surface(shape = shape, color = paper, modifier = modifier.fillMaxWidth().then(semantics), content = content)
}

/** The bare light-grey icon of an entry that opens a sub-page one level below the top: no container, no colour. */
@Composable
fun EntryIcon(glyph: Glyph) { Symbol(glyph, size = 24.dp, color = MaterialTheme.colorScheme.onSurfaceVariant) }

/** A setting's on/off: the whole row toggles, the Pixel switch on its vertical centre shows the state. */
@Composable
fun SwitchRow(place: RowPlace, title: String, summary: String?, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val haptics = rememberHaptics()
    val press = remember { MutableInteractionSource() }
    FamilyRow(place, title, summary, enabled = enabled, toggle = checked, interaction = press,
        trailing = { PixelSwitch(checked, enabled = enabled, interactionSource = press) }) {
        haptics.toggle(!checked); onChange(!checked)
    }
}

/**
 * A choice's own page, as Android Settings opens one (Screen timeout, Dark theme): the options as
 * radio rows in one group; picking one only marks it: the page closes with Back, never by itself.
 */
@Composable
fun ChoicePage(title: String, options: List<String>, selected: Int, onDismiss: () -> Unit, footer: String? = null, onSelect: (Int) -> Unit) {
    val haptics = rememberHaptics()
    val body: @Composable () -> Unit = {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FilledTonalIconButton(onClick = onDismiss, shapes = IconButtonDefaults.shapes(),
                        modifier = Modifier.size(48.dp).semantics { contentDescription = "Back" }) { Symbol(Glyph.ARROW_BACK) }
                    Text(title, style = MaterialTheme.typography.headlineSmall)
                }
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(ROW_GAP_DP.dp)) {
                    options.forEachIndexed { i, label ->
                        FamilyRow(RowPlace(i == 0, i == options.lastIndex), label, null, selected = i == selected,
                            leading = { RadioButton(selected = i == selected, onClick = null) }) {
                            if (i != selected) { haptics.tick(); onSelect(i) }
                        }
                    }
                }
                if (footer != null) Text(footer, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp))
            }
        }
    }
    if (LocalInline.current) body()
    else androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) { body() }
}

/** Builds a group of rows that know their place in it, for groups whose rows are decided at runtime. */
@Composable
fun FamilyGroup(title: String?, rows: List<@Composable (RowPlace) -> Unit>, modifier: Modifier = Modifier) {
    if (rows.isEmpty()) return
    Column(modifier.fillMaxWidth()) {
        if (title != null) GroupTitle(title)
        Column(verticalArrangement = Arrangement.spacedBy(ROW_GAP_DP.dp)) {
            rows.forEachIndexed { i, row -> row(RowPlace(i == 0, i == rows.lastIndex)) }
        }
    }
}

/**
 * The one top bar of every page in every owner app: left-aligned 28 sp Google Sans Flex Medium title,
 * a round tonal back button (none on a root page), actions in the same tonal circles and an optional
 * [overflow] that may be bare. Same height, sizes and tones everywhere; it never changes size while
 * the page scrolls. System Back works through Predictive Back (the page's own BackHandler).
 */
@Composable
fun FamilyTopBar(title: String, onBack: (() -> Unit)?, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}, overflow: (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(horizontal = UiTokens.pageGutter).heightIn(min = 64.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (onBack != null) HeaderAction(Glyph.ARROW_BACK, "Back", onBack)
        Text(title, style = MaterialTheme.typography.headlineSmall.copy(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.Medium), modifier = Modifier.weight(1f),
            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = actions)
        if (overflow != null) androidx.compose.material3.IconButton(onClick = overflow, modifier = Modifier.size(48.dp).semantics { contentDescription = "More options" }) { Symbol(Glyph.MORE_VERT) }
    }
}

/** A page: the top bar, then content on the page tone; pass [bottomBar] for the navigation bar and [floatingActionButton] only if the page has one main action. */
@Composable
fun PageScaffold(
    title: String, onBack: (() -> Unit)?, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}, overflow: (() -> Unit)? = null,
    bottomBar: @Composable () -> Unit = {}, floatingActionButton: @Composable () -> Unit = {}, fab: FabState? = null,
    /** False for a page whose content scrolls by itself (a lazy list): the page then gives it the room left and does not scroll. */
    scroll: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (onBack != null) androidx.activity.compose.BackHandler(onBack = onBack)
    androidx.compose.material3.Scaffold(modifier = modifier, containerColor = Surfaces.page, bottomBar = bottomBar, floatingActionButton = floatingActionButton) { insets ->
        Column(Modifier.padding(insets).fillMaxSize()) {
            FamilyTopBar(title, onBack, Modifier.statusBarsPadding().padding(top = 4.dp), actions, overflow)
            Column(Modifier.weight(1f).let { if (fab != null) it.fabScroll(fab) else it }.let { if (scroll) it.verticalScroll(rememberScrollState()) else it }
                .padding(horizontal = UiTokens.pageGutter, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
        }
    }
}

/** A top bar action: its own tonal circle, 48 dp, that rounds toward a square while pressed. */
@Composable
fun HeaderAction(glyph: Glyph, description: String, onClick: () -> Unit, filled: Boolean = false) {
    val haptics = rememberHaptics()
    FilledTonalIconButton(onClick = { haptics.tick(); onClick() }, shapes = IconButtonDefaults.shapes(),
        modifier = Modifier.size(48.dp).semantics { contentDescription = description }) { Symbol(glyph, filled = filled) }
}

/** A number whose digits roll when they change, each on its own, on the fast spatial spring. */
@Composable
fun RollingNumber(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = Color.Unspecified, spacing: Float = -0.02f, tabular: Boolean = false) {
    val spatial = MaterialTheme.motionScheme.fastSpatialSpec<IntOffset>()
    val effects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val still = LocalPowerSave.current
    val base = style.copy(letterSpacing = (spacing * (if (style.fontSize.isSp) style.fontSize.value else 16f)).sp, fontFeatureSettings = if (tabular) "tnum" else null, color = if (color != Color.Unspecified) color else style.color)
    Row(modifier.semantics(mergeDescendants = true) { contentDescription = text }) {
        text.forEachIndexed { i, ch ->
            key(text.length - i) {
                AnimatedContent(ch, label = "Digit", transitionSpec = {
                    val up = targetState > initialState
                    if (still || !initialState.isDigit() || !targetState.isDigit()) fadeIn(effects) togetherWith fadeOut(effects)
                    else (slideInVertically(spatial) { h -> if (up) h else -h } + fadeIn(effects)) togetherWith
                        (slideOutVertically(spatial) { h -> if (up) -h else h } + fadeOut(effects)) using SizeTransform(clip = true)
                }) { c -> Text(c.toString(), style = base, maxLines = 1, softWrap = false) }
            }
        }
    }
}

/**
 * A choice chip (a mood, a filter): a pill at rest that squares its corners when chosen and more
 * under the finger, tonal colours that cross-fade, and an optional [MotionGlyph] that plays its own
 * gesture as the chip is chosen.
 */
@Composable
fun FamilyChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, glyph: Glyph? = null, motion: MotionGlyph? = null) {
    val cs = MaterialTheme.colorScheme
    val still = LocalPowerSave.current
    val haptics = rememberHaptics()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val spec = MaterialTheme.motionScheme.fastSpatialSpec<Dp>()
    val corner by animateDpAsState(when { pressed && selected -> 8.dp; pressed -> 12.dp; selected -> 14.dp; else -> 20.dp }, if (still) snap() else spec, label = "Chip corner")
    val paper by animateColorAsState(if (selected) cs.primary else cs.surfaceContainerHighest, if (still) snap() else MaterialTheme.motionScheme.fastEffectsSpec(), label = "Chip surface")
    val ink by animateColorAsState(if (selected) cs.onPrimary else cs.onSurfaceVariant, if (still) snap() else MaterialTheme.motionScheme.fastEffectsSpec(), label = "Chip ink")
    Surface(selected = selected, onClick = { if (!selected) { haptics.tick(); onClick() } }, shape = RoundedCornerShape(corner), color = paper, contentColor = ink,
        interactionSource = interaction, modifier = modifier.minimumInteractiveComponentSize()) {
        Row(Modifier.padding(start = if (glyph != null || motion != null) 12.dp else 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (motion != null) MotionSymbol(motion, selected, size = 20.dp, color = ink, pressed = pressed)
            else if (glyph != null) Symbol(glyph, size = 20.dp, color = ink, filled = selected, pressed = pressed)
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

/** Android's main switch: the one on/off a whole page depends on, a tall pill in the primary container above the other settings. */
@Composable
fun MainSwitchBar(title: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val haptics = rememberHaptics()
    val press = remember { MutableInteractionSource() }
    Surface(
        onClick = { haptics.toggle(!checked); onChange(!checked) },
        enabled = enabled, shape = RoundedCornerShape(36.dp), color = cs.primaryContainer, contentColor = cs.onPrimaryContainer, interactionSource = press,
        modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp).semantics { role = Role.Switch; toggleableState = ToggleableState(checked) },
    ) {
        Row(Modifier.padding(start = 28.dp, end = 20.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp), modifier = Modifier.weight(1f))
            PixelSwitch(checked, enabled = enabled, interactionSource = press)
        }
    }
}


/**
 * A card or tile under the finger: it dips in fast and comes back with one soft, small overshoot
 * (the owner found a harder rebound abrupt). Read in the draw phase; no recomposition while pressed.
 */
@Composable
fun Modifier.cardPress(depth: Float = 0.96f): Modifier {
    if (LocalPowerSave.current) return this
    var down by remember { mutableStateOf(false) }
    val scale by androidx.compose.animation.core.animateFloatAsState(if (down) depth else 1f,
        if (down) androidx.compose.animation.core.spring(dampingRatio = 0.9f, stiffness = 1400f) else androidx.compose.animation.core.spring(dampingRatio = 0.66f, stiffness = 380f), label = "card press")
    return this.pointerInput(Unit) {
        awaitEachGesture { awaitFirstDown(requireUnconsumed = false); down = true; try { waitForUpOrCancellation() } finally { down = false } }
    }.graphicsLayer { scaleX = scale; scaleY = scale }
}


/** 2 to 4 short options for the mode of the content being viewed (Today, Week, Month) as one connected button group; the chosen one fills and rounds fully. */
@Composable
fun ConnectedChoice(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val haptics = rememberHaptics()
    Row(modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(androidx.compose.material3.ButtonGroupDefaults.ConnectedSpaceBetween)) {
        options.forEachIndexed { i, text ->
            androidx.compose.material3.ToggleButton(checked = i == selected, onCheckedChange = { if (i != selected) { haptics.tick(); onSelect(i) } },
                shapes = when (i) {
                    0 -> androidx.compose.material3.ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> androidx.compose.material3.ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> androidx.compose.material3.ButtonGroupDefaults.connectedMiddleButtonShapes()
                }, modifier = Modifier.weight(1f).semantics { role = Role.RadioButton }) { Text(text, maxLines = 1) }
        }
    }
}
