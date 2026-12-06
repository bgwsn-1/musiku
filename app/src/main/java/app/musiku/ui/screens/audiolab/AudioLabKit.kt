@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
// shared pieces of every audio lab page (cards, stage, toggle rows, sliders, chips, segments) so the hub, equalizer and audio fx read as one set

package app.musiku.ui.screens.audiolab

import androidx.compose.animation.AnimatedVisibility
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.Role
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.musiku.LocalAppContentObscured
import app.musiku.eq.audio.AudioTap
import app.musiku.ui.component.AppSwitch
import app.musiku.ui.component.DefaultPlayerSeekBarSlider
import app.musiku.ui.component.LocalNavAnimatedContentScope
import app.musiku.ui.component.damageBoundary
import app.musiku.ui.component.reveal
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontFamily
import kotlin.math.roundToInt
import app.musiku.ui.theme.SfPro
import app.musiku.ui.theme.Tok
import kotlinx.coroutines.flow.first
import app.musiku.ui.component.RemoteFocus

object LabColors {
    val Chassis = Color(0xFF090A0D)
    val Card = Color(0xFF13151B)
    val Panel = Color(0xFF0E1015)
    val Stage = Color(0xFF0B0C10)
    val Edge = Color(0xFF262A36)
    val StageLine = Color(0xFF222633)
    val Signal = Color(0xFFFF5A36)
    val SignalFill = Color(0x26FF5A36)
    val Live = Color(0xFF2CE69B)
    val LiveFill = Color(0x1F2CE69B)
    val Row = Color(0xFF191C24)
    val RowSelected = Color(0x28FF5A36)
    val Chip = Color(0xFF191C24)
    val Primary = Color(0xFFF4F5F8)
    val Secondary = Color(0xFF9096A8)
    val Faint = Color(0xFF565C6E)
    val Ink = Color(0xFFC2C6D4)

    /** Equalizer node palette tuned for obsidian studio rack surfaces. */
    val Nodes = listOf(
        Color(0xFFFF5A36), Color(0xFFFF9F1C), Color(0xFFFFD166), Color(0xFF2CE69B),
        Color(0xFF38BDF8), Color(0xFF60A5FA), Color(0xFF818CF8), Color(0xFFC084FC),
        Color(0xFFF472B6), Color(0xFFFB7185),
    )

    fun node(index: Int) = Nodes[index.mod(Nodes.size)]
}

@Composable
fun LabCard(
    modifier: Modifier = Modifier,
    padding: Dp = 14.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(LabColors.Card)
            .border(1.dp, LabColors.Edge, RoundedCornerShape(12.dp))
            .padding(padding),
        content = content,
    )
}

/** recessed dark OLED instrument bay, bounded so animations repaint only themselves */
@Composable
fun LabStage(
    modifier: Modifier = Modifier,
    height: Dp = 132.dp,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(8.dp))
            .background(LabColors.Stage)
            .border(1.dp, LabColors.StageLine, RoundedCornerShape(8.dp))
            .damageBoundary(),
    ) {
        content()
    }
}

@Composable
fun LabToggleRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingDot: Boolean = false,
    highlightKey: String? = null,
) {
    val (hideDescriptions) = app.musiku.utils.rememberPreference(
        app.musiku.constants.HideSettingsDescriptionsKey,
        defaultValue = true,
    )
    val requester = remember { BringIntoViewRequester() }
    val settingsScroll = app.musiku.ui.component.LocalSettingsScroll.current
    val density = LocalDensity.current
    val placement = remember { app.musiku.ui.component.SettingsPlacement() }
    LaunchedEffect(highlightKey) {
        if (highlightKey == null) return@LaunchedEffect
        snapshotFlow { app.musiku.ui.component.SettingsHighlight.pending }.collect { pending ->
            if (pending != highlightKey) return@collect
            app.musiku.ui.component.SettingsHighlight.pending = null
            app.musiku.ui.component.SettingsHighlight.active = highlightKey
            kotlinx.coroutines.delay(320)
            val target = placement.coords
            if (settingsScroll != null && target != null) {
                settingsScroll.reveal(target, density)
            } else {
                requester.bringIntoView()
            }
            kotlinx.coroutines.delay(2400)
            if (app.musiku.ui.component.SettingsHighlight.active == highlightKey) {
                app.musiku.ui.component.SettingsHighlight.active = null
            }
        }
    }
    val isFlashing = highlightKey != null && app.musiku.ui.component.SettingsHighlight.active == highlightKey
    val highlightAlpha by animateFloatAsState(
        targetValue = if (isFlashing) 1f else 0f,
        animationSpec = tween(durationMillis = 450),
        label = "labHighlight",
    )
    val ledColor by animateColorAsState(
        targetValue = when {
            !enabled -> LabColors.Faint.copy(alpha = 0.35f)
            checked -> LabColors.Live
            else -> LabColors.Edge
        },
        animationSpec = tween(180),
        label = "ledColor",
    )
    val pillBg by animateColorAsState(
        targetValue = if (checked && enabled) LabColors.LiveFill else LabColors.Panel,
        animationSpec = tween(180),
        label = "pillBg",
    )
    val pillBorder by animateColorAsState(
        targetValue = if (checked && enabled) LabColors.Live.copy(alpha = 0.65f) else LabColors.Edge,
        animationSpec = tween(180),
        label = "pillBorder",
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (highlightKey != null) Modifier.bringIntoViewRequester(requester).onPlaced { placement.coords = it } else Modifier)
            .clip(RoundedCornerShape(8.dp))
            .drawBehind {
                if (highlightAlpha > 0.01f) {
                    drawRect(color = LabColors.Signal.copy(alpha = 0.22f * highlightAlpha))
                }
            }
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(if (leadingDot) 4.dp else 3.dp)
                .height(22.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(ledColor),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                fontFamily = SfPro,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                color = if (enabled) LabColors.Primary else LabColors.Faint,
            )
            if (subtitle != null && !hideDescriptions) {
                Text(
                    text = subtitle,
                    fontFamily = SfPro,
                    fontSize = 12.sp,
                    lineHeight = 15.sp,
                    color = if (enabled) LabColors.Secondary else LabColors.Faint,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Box(
            modifier = Modifier
                .width(54.dp)
                .height(28.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(pillBg)
                .border(1.dp, pillBorder, RoundedCornerShape(6.dp))
                .clickable(enabled = enabled) { onCheckedChange(!checked) },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (checked) "ON" else "OFF",
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                letterSpacing = 0.6.sp,
                color = when {
                    !enabled -> LabColors.Faint
                    checked -> LabColors.Live
                    else -> LabColors.Secondary
                },
            )
        }
    }
}

/** precision studio fader: calibrated rail, signal fill (unipolar or center-zero), and machined cap */
@Composable
fun LabSlider(
    label: String,
    valueText: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    steps: Int = 0,
) {
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-6f)
    val clamped = value.coerceIn(valueRange.start, valueRange.endInclusive)
    val fraction = ((clamped - valueRange.start) / span).coerceIn(0f, 1f)
    val bipolar = valueRange.start < 0f && valueRange.endInclusive > 0f
    val zeroFraction = if (bipolar) ((0f - valueRange.start) / span).coerceIn(0f, 1f) else 0f

    fun emitFromX(xPx: Float, widthPx: Float) {
        if (!enabled || widthPx <= 1f) return
        val rawFrac = (xPx / widthPx).coerceIn(0f, 1f)
        val snappedFrac = if (steps > 0) {
            val segments = steps + 1
            (rawFrac * segments).roundToInt().toFloat() / segments.toFloat()
        } else {
            rawFrac
        }
        onValueChange((valueRange.start + snappedFrac * span).coerceIn(valueRange.start, valueRange.endInclusive))
    }

    var trackWidthPx by remember { mutableFloatStateOf(1f) }
    val latestOnChange by androidx.compose.runtime.rememberUpdatedState(onValueChange)

    Column(modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                fontFamily = SfPro,
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp,
                color = if (enabled) LabColors.Primary else LabColors.Faint,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(LabColors.Stage)
                    .border(1.dp, LabColors.StageLine, RoundedCornerShape(4.dp))
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            ) {
                Text(
                    text = valueText,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp,
                    color = if (enabled) LabColors.Signal else LabColors.Faint,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .onSizeChanged { trackWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(enabled, valueRange, steps) {
                    if (!enabled) return@pointerInput
                    detectTapGestures { offset ->
                        val rawFrac = (offset.x / trackWidthPx).coerceIn(0f, 1f)
                        val snapped = if (steps > 0) (rawFrac * (steps + 1)).roundToInt().toFloat() / (steps + 1) else rawFrac
                        latestOnChange((valueRange.start + snapped * span).coerceIn(valueRange.start, valueRange.endInclusive))
                    }
                }
                .pointerInput(enabled, valueRange, steps) {
                    if (!enabled) return@pointerInput
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        val rawFrac = (change.position.x / trackWidthPx).coerceIn(0f, 1f)
                        val snapped = if (steps > 0) (rawFrac * (steps + 1)).roundToInt().toFloat() / (steps + 1) else rawFrac
                        latestOnChange((valueRange.start + snapped * span).coerceIn(valueRange.start, valueRange.endInclusive))
                    }
                },
        ) {
            val cy = size.height / 2f
            val capW = 12.dp.toPx()
            val capH = 22.dp.toPx()
            val pad = capW / 2f
            val railW = (size.width - pad * 2f).coerceAtLeast(1f)
            val railH = 5.dp.toPx()

            // Calibrated tick marks under the rail
            val tickCount = if (steps in 1..20) steps + 1 else 10
            for (i in 0..tickCount) {
                val tx = pad + railW * (i.toFloat() / tickCount)
                val major = i == 0 || i == tickCount || (bipolar && i == tickCount / 2)
                drawLine(
                    color = if (major) LabColors.Faint else LabColors.Edge,
                    start = Offset(tx, cy - railH / 2f - 4.dp.toPx()),
                    end = Offset(tx, cy - railH / 2f - (if (major) 8.dp.toPx() else 6.dp.toPx())),
                    strokeWidth = 1.dp.toPx(),
                )
            }

            // Recessed rail slot
            drawRoundRect(
                color = LabColors.Stage,
                topLeft = Offset(pad, cy - railH / 2f),
                size = Size(railW, railH),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
            )

            // Active signal bar
            val thumbX = pad + railW * fraction
            val anchorX = pad + railW * zeroFraction
            val fillLeft = minOf(anchorX, thumbX)
            val fillWidth = (maxOf(anchorX, thumbX) - fillLeft).coerceAtLeast(0f)
            if (fillWidth > 0.5f) {
                drawRoundRect(
                    color = if (enabled) LabColors.Signal else LabColors.Faint,
                    topLeft = Offset(fillLeft, cy - railH / 2f),
                    size = Size(fillWidth, railH),
                    cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                )
            }

            // Machined rectangular fader cap with center index groove
            drawRoundRect(
                color = if (enabled) LabColors.Primary else LabColors.Faint,
                topLeft = Offset(thumbX - capW / 2f, cy - capH / 2f),
                size = Size(capW, capH),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
            )
            drawLine(
                color = LabColors.Chassis,
                start = Offset(thumbX, cy - capH / 2f + 4.dp.toPx()),
                end = Offset(thumbX, cy + capH / 2f - 4.dp.toPx()),
                strokeWidth = 1.5.dp.toPx(),
            )
        }
    }
}

/** recessed inner control well for faders and options */
@Composable
fun LabPanel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(LabColors.Panel)
            .border(1.dp, LabColors.StageLine, RoundedCornerShape(8.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        content = content,
    )
}

/** options that fold away while their effect is off */
@Composable
fun LabCollapsible(visible: Boolean, content: @Composable ColumnScope.() -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow)) + fadeIn(tween(220, 60)),
        exit = shrinkVertically(spring(dampingRatio = 1f, stiffness = Spring.StiffnessMedium)) + fadeOut(tween(140)),
    ) {
        Column(Modifier.fillMaxWidth()) { content() }
    }
}

@Composable
fun LabSectionLabel(text: String, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(6.dp)
                .clip(RoundedCornerShape(1.5.dp))
                .background(LabColors.Signal),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            fontFamily = SfPro,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
            letterSpacing = 0.2.sp,
            color = LabColors.Ink,
            modifier = Modifier.weight(1f),
        )
        actions()
    }
}

/** [busy] spins the icon and holds off taps, so a press that waits on the network shows it's working */
@Composable
fun LabTextAction(text: String, iconRes: Int? = null, enabled: Boolean = true, busy: Boolean = false, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled && !busy, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (iconRes != null) {
            // the turn is read in the layer, so spinning never recomposes the row
            val turn = if (busy) rememberInfiniteTransition(label = "busy")
                .animateFloat(0f, 360f, infiniteRepeatable(tween(800, easing = LinearEasing)), label = "turn") else null
            Icon(
                painterResource(iconRes), null, tint = if (enabled) Color.White else LabColors.Faint,
                modifier = Modifier.size(16.dp).graphicsLayer { rotationZ = turn?.value ?: 0f },
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(text, fontFamily = SfPro, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
            color = if (enabled) Color.White else LabColors.Faint)
    }
}

data class LabChip(val key: String, val label: String, val dot: Color? = null)

/** a scrolling row of pills; the picked one is white */
@Composable
fun LabChips(
    chips: List<LabChip>,
    selectedKey: String?,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    onLongPress: ((String) -> Unit)? = null,
    leading: @Composable RowScope.() -> Unit = {},
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        chips.forEach { chip ->
            // keyed, so taking a chip out of the middle doesn't hand its colour to the one after it
            key(chip.key) { LabChipPill(chip, chip.key == selectedKey, onSelect, onLongPress) }
        }
        trailing()
    }
}

@Composable
private fun LabChipPill(chip: LabChip, selected: Boolean, onSelect: (String) -> Unit, onLongPress: ((String) -> Unit)?) {
    val bg by animateColorAsState(if (selected) LabColors.SignalFill else LabColors.Chip, tween(160), label = "chipBg")
    val fg by animateColorAsState(if (selected) LabColors.Primary else LabColors.Secondary, tween(160), label = "chipFg")
    val border by animateColorAsState(if (selected) LabColors.Signal else LabColors.Edge, tween(160), label = "chipBorder")
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(6.dp))
            .then(
                if (onLongPress != null) Modifier.combinedClickableCompat(
                    interaction, onClick = { onSelect(chip.key) }, onLongClick = { onLongPress(chip.key) },
                ) else Modifier.clickable(interaction, null) { onSelect(chip.key) }
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val indicatorColor = chip.dot ?: if (selected) LabColors.Signal else null
        if (indicatorColor != null) {
            Box(Modifier.size(6.dp).clip(RoundedCornerShape(2.dp)).background(indicatorColor))
            Spacer(Modifier.width(7.dp))
        }
        Text(chip.label, fontFamily = SfPro, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = fg, maxLines = 1)
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(
    interaction: MutableInteractionSource,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
): Modifier = this.then(
    Modifier.combinedClickable(interactionSource = interaction, indication = RemoteFocus, onClick = onClick, onLongClick = onLongClick)
)

/** machined recessed switch bank with active indicator plate */
@Composable
fun LabSegmented(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 40.dp,
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(8.dp))
            .background(LabColors.Panel)
            .border(1.dp, LabColors.Edge, RoundedCornerShape(8.dp))
            .padding(3.dp),
    ) {
        val segment = maxWidth / options.size.coerceAtLeast(1)
        val offset by animateDpAsState(segment * selectedIndex, spring(dampingRatio = 0.85f, stiffness = 560f), label = "segment")
        Box(
            Modifier
                .offset(x = offset)
                .width(segment)
                .fillMaxHeight()
                .clip(RoundedCornerShape(5.dp))
                .background(LabColors.Row)
                .border(1.dp, LabColors.Signal.copy(alpha = 0.7f), RoundedCornerShape(5.dp)),
        ) {
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 2.dp)
                    .width(20.dp)
                    .height(2.dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(LabColors.Signal),
            )
        }
        Row(Modifier.fillMaxWidth().fillMaxHeight()) {
            options.forEachIndexed { index, label ->
                val color by animateColorAsState(if (index == selectedIndex) LabColors.Primary else LabColors.Secondary, tween(160), label = "segText")
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(5.dp))
                        .clickable(remember { MutableInteractionSource() }, null) { onSelect(index) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, fontFamily = SfPro, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = color,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** machined icon badge */
@Composable
fun LabGlyph(iconRes: Int, modifier: Modifier = Modifier, size: Dp = 32.dp) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(7.dp))
            .background(LabColors.SignalFill)
            .border(1.dp, LabColors.Signal.copy(alpha = 0.45f), RoundedCornerShape(7.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(iconRes), null, tint = LabColors.Signal, modifier = Modifier.size(size * 0.56f))
    }
}

/** dims a section while what it belongs to is off, without removing it */
fun Modifier.dimmedWhen(off: Boolean, alpha: Float): Modifier = graphicsLayer { this.alpha = if (off) alpha else 1f }

@Composable
fun animatedDim(off: Boolean): Float =
    animateFloatAsState(if (off) 0.45f else 1f, tween(220), label = "dim").value

/** whether pictures should move: not while the player covers the app, the page is opening or closing, or it is scrolled out of view */
@Composable
fun rememberPicturesHeld(onScreen: State<Boolean>): State<Boolean> {
    val obscured = LocalAppContentObscured.current
    val navTransition = LocalNavAnimatedContentScope.current?.transition
    return remember(obscured, navTransition, onScreen) {
        derivedStateOf {
            !onScreen.value || obscured.value || (navTransition != null &&
                (navTransition.currentState != EnterExitState.Visible || navTransition.targetState != EnterExitState.Visible))
        }
    }
}

/** seconds, advancing every frame while the picture is free to move, or checking back a few times a second when moving says no */
@Composable
fun rememberLabTime(held: State<Boolean>, moving: () -> Boolean = { true }): State<Float> {
    val time = remember { mutableFloatStateOf(0f) }
    val currentMoving by androidx.compose.runtime.rememberUpdatedState(moving)
    LaunchedEffect(held) {
        var last = 0L
        while (true) {
            if (held.value) {
                snapshotFlow { held.value }.first { !it }
                last = 0L
            }
            if (!currentMoving()) {
                kotlinx.coroutines.delay(250)
                last = 0L
                continue
            }
            withFrameNanos { now ->
                if (last != 0L) time.floatValue += ((now - last) / 1e9f).coerceAtMost(0.05f)
                last = now
            }
        }
    }
    return time
}

/** true while any part of this is inside the window; written only when it flips */
@Composable
fun Modifier.trackOnScreen(state: MutableState<Boolean>): Modifier {
    val view = LocalView.current
    return onGloballyPositioned { coords ->
        val bounds = coords.boundsInWindow()
        val visible = bounds.height > 0f && bounds.bottom > 0f && bounds.top < view.height
        if (visible != state.value) state.value = visible
    }
}

/** asks the audio tap to fill while this page shows a live picture */
@Composable
fun ListenToAudio() {
    DisposableEffect(Unit) {
        AudioTap.listen()
        onDispose { AudioTap.stopListening() }
    }
}

/** a smoothed music level 0..1 for pictures to breathe with, updated from the frame clock */
class LevelFollower {
    private val scratch = FloatArray(1024)
    var level = 0f
        private set
    var punch = 0f
        private set
    private var slow = 0f

    /** call once per frame with the seconds since the last one */
    fun update(dt: Float) {
        val now = AudioTap.level(scratch)
        level += (now - level) * (if (now > level) 0.5f else 0.12f)
        slow += (now - slow) * 0.03f
        // how far above its own recent average it is: a kick or a downbeat
        val p = ((now - slow * 1.25f) * 6f).coerceIn(0f, 1f)
        punch = if (p > punch) p else (punch - dt * 3f).coerceAtLeast(0f)
    }
}

@Composable
fun rememberOnScreen(): MutableState<Boolean> = remember { mutableStateOf(true) }

@Composable
fun dpToPx(dp: Dp): Float = with(LocalDensity.current) { dp.toPx() }

/** a discord style select: the choice on the left and a chevron on the right, and opening it unrolls the list right under it as one box with the picked row lit and checked; the first option is the "none" one and reads muted */
@Composable
fun LabSelect(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier,
    mutedIndex: Int = 0,
    maxListHeight: Dp = 264.dp,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val chevron by animateFloatAsState(if (open) 180f else 0f, spring(dampingRatio = 0.8f, stiffness = 420f), label = "chevron")
    val edge by animateColorAsState(if (open) LabSelectEdgeOpen else LabSelectEdge, tween(180), label = "selectEdge")
    val listScroll = rememberScrollState()
    val rowHeight = with(LocalDensity.current) { LabSelectRowHeight.roundToPx() }
    val bringIntoView = remember { BringIntoViewRequester() }

    // back closes the list before it leaves the page
    BackHandler(enabled = open) { open = false }
    LaunchedEffect(open) {
        if (!open) return@LaunchedEffect
        // open with the picked row in sight, then make room for the list once it has unrolled
        listScroll.scrollTo(((selectedIndex - 2) * rowHeight).coerceAtLeast(0))
        kotlinx.coroutines.delay(LabSelectUnrollMs.toLong())
        bringIntoView.bringIntoView()
    }

    Column(
        modifier
            .fillMaxWidth()
            .bringIntoViewRequester(bringIntoView)
            .clip(LabSelectShape)
            .background(LabSelectColor)
            .border(1.dp, edge, LabSelectShape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .clickable { open = !open }
                .padding(start = 16.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = options.getOrNull(selectedIndex).orEmpty(),
                fontFamily = SfPro,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                color = if (selectedIndex == mutedIndex) LabColors.Secondary else LabColors.Primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(
                painter = painterResource(app.musiku.R.drawable.expand_more),
                contentDescription = contentDescription,
                tint = if (open) Color.White else LabColors.Secondary,
                modifier = Modifier.size(22.dp).graphicsLayer { rotationZ = chevron },
            )
        }
        AnimatedVisibility(
            visible = open,
            enter = expandVertically(tween(LabSelectUnrollMs, easing = FastOutSlowInEasing), expandFrom = Alignment.Top) + fadeIn(tween(160, 40)),
            exit = shrinkVertically(tween(200, easing = FastOutSlowInEasing), shrinkTowards = Alignment.Top) + fadeOut(tween(120)),
        ) {
            Column {
                Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(1.dp).background(LabSelectEdge))
                Column(
                    Modifier
                        .heightIn(max = maxListHeight)
                        .verticalScroll(listScroll)
                        .padding(6.dp),
                ) {
                    options.forEachIndexed { index, label ->
                        LabSelectRow(
                            label = label,
                            picked = index == selectedIndex,
                            onClick = {
                                onSelect(index)
                                open = false
                            },
                        )
                    }
                }
            }
        }
    }
}

// one option in the open list: the picked one sits on a lighter row with a filled check at its end
@Composable
private fun LabSelectRow(label: String, picked: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(LabSelectRowHeight)
            .clip(RoundedCornerShape(10.dp))
            .background(if (picked) LabColors.Row else Color.Transparent)
            .selectable(selected = picked, role = Role.RadioButton, onClick = onClick)
            .padding(start = 10.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            fontFamily = SfPro,
            fontWeight = if (picked) FontWeight.SemiBold else FontWeight.Medium,
            fontSize = 15.sp,
            color = if (picked) LabColors.Primary else LabColors.Secondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (picked) {
            Box(Modifier.size(20.dp).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
                Icon(painterResource(app.musiku.R.drawable.check), contentDescription = null, tint = Color.Black, modifier = Modifier.size(14.dp))
            }
        }
    }
}

private const val LabSelectUnrollMs = 240
private val LabSelectRowHeight = 44.dp
private val LabSelectShape = RoundedCornerShape(16.dp)
private val LabSelectColor = Color(0xFF141416)
private val LabSelectEdge = Color(0xFF2A2A2F)
private val LabSelectEdgeOpen = Color(0xFF3C3C42)
