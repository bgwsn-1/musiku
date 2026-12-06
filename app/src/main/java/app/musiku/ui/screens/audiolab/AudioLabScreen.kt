// Musiku Studio Deck Hub: live signal-chain OLED console, interactive parametric EQ bay,
// 2x2 studio module rack (FX, 3D Stage, Mixer, Output/DAC), and compact quality/transition strip.

package app.musiku.ui.screens.audiolab

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import app.musiku.LocalPlayerConnection
import app.musiku.R
import app.musiku.constants.AudioOutputBackend
import app.musiku.constants.AudioQuality
import app.musiku.constants.AudioQualityKey
import app.musiku.constants.CrossmixMode
import app.musiku.constants.CrossmixModeKey
import app.musiku.constants.DefaultTransitionMode
import app.musiku.eq.EqPresets
import app.musiku.eq.EqSettings
import app.musiku.eq.audio.AudioTap
import app.musiku.playback.audio.AudioOutputs
import app.musiku.ui.LocalApp
import app.musiku.ui.component.damageBoundary
import app.musiku.ui.component.pressBounce
import app.musiku.ui.theme.SfPro
import app.musiku.utils.rememberEnumPreference
import app.musiku.viewmodels.AudioLabViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.exp
import kotlin.math.ln

@Composable
fun AudioLabScreen(
    navController: NavController,
    viewModel: AudioLabViewModel = rememberAudioLabViewModel(),
) {
    ListenToAudio()
    val app = LocalApp.current
    val eq by viewModel.eq.collectAsState()
    val presets by viewModel.presets.collectAsState()
    val reverb by viewModel.reverb.collectAsState()
    val loudness by viewModel.loudness.collectAsState()
    val spatial by viewModel.spatial.collectAsState()
    val eightD by viewModel.eightD.collectAsState()
    val playback by viewModel.playback.collectAsState()
    val volume by viewModel.volume.collectAsState()
    val stage by viewModel.stage.collectAsState()
    val mixerState by app.audioLabStore.mixer.state.collectAsState()

    val (quality) = rememberEnumPreference(AudioQualityKey, defaultValue = AudioQuality.AUTO)
    val (mode) = rememberEnumPreference(CrossmixModeKey, defaultValue = DefaultTransitionMode)

    LaunchedEffect(Unit) { viewModel.sources.refresh() }

    val effects = activeEffects(reverb, loudness, spatial, eightD, playback, volume, stage)
    val outputs = LocalPlayerConnection.current?.service?.audioOutputs
    val devices by remember(outputs) { outputs?.devices ?: MutableStateFlow(emptyList()) }.collectAsState()
    val activeBackend by remember(outputs) {
        outputs?.activeBackend ?: MutableStateFlow(AudioOutputBackend.AUDIOTRACK)
    }.collectAsState()

    val usbDac = devices.firstOrNull { it.kind == AudioOutputs.Kind.USB }
    val btActive = devices.any { it.isActive && it.kind == AudioOutputs.Kind.BLUETOOTH }
    val backendTag = when (activeBackend) {
        AudioOutputBackend.AUDIOTRACK -> "AudioTrack"
        AudioOutputBackend.AAUDIO -> "AAudio"
        AudioOutputBackend.OPENSL_ES -> "OpenSL ES"
    }
    val outputShort = when {
        usbDac != null -> "USB DAC"
        btActive -> "$backendTag · BT"
        else -> backendTag
    }
    val sourceShort = when (quality) {
        AudioQuality.LOSSLESS -> "Hi-Res FLAC"
        AudioQuality.HIGH, AudioQuality.AUTO -> "Lossless FLAC"
        AudioQuality.MEDIUM -> "AAC Medium"
        AudioQuality.LOW -> "AAC Low"
    }
    val activeDspCount = (if (eq.enabled) 1 else 0) + effects.size + (if (mixerState.enabled) 1 else 0)
    val dspShort = if (activeDspCount == 0) "Direct / Bypass" else "$activeDspCount Active"

    val presetNames = remember(presets) { presets.associate { it.id to it.name } }
    val eqStatus = equalizerStatus(eq, presetNames)

    AudioLabPage(
        title = LabTitle("Studio", "Deck", secondBadge = backendTag),
        subtitle = if (activeDspCount == 0) "Signal path clean · bypass" else "$activeDspCount processor aktif dalam rantai sinyal",
        onBack = { navController.navigateUp() },
    ) {
        // 1. Live OLED Signal Chain & LED VU Console
        SignalChainConsole(
            source = sourceShort,
            dsp = dspShort,
            dspActive = activeDspCount > 0,
            output = outputShort,
            dacConnected = usbDac != null,
        )

        Spacer(Modifier.height(14.dp))

        // 2. Hero Parametric Equalizer Rack Module
        EqualizerDeckCard(
            title = stringResource(R.string.lab_equalizer),
            status = eqStatus,
            eq = eq,
            onToggle = viewModel::setEnabled,
            onOpen = { navController.navigate("equalizer") },
        )

        Spacer(Modifier.height(14.dp))
        LabSheetTitle("DSP & Output Modules")

        // 3. 2x2 Machined Studio Module Grid
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                RackModuleTile(
                    title = stringResource(R.string.lab_audio_effect),
                    metric = if (effects.isEmpty()) "BYPASS" else "${effects.size} ON",
                    detail = effectsStatus(effects),
                    active = effects.isNotEmpty(),
                    accent = LabColors.Signal,
                    onClick = { navController.navigate("audio_fx") },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                RackModuleTile(
                    title = "3D Stage",
                    metric = if (stage.enabled) "ACTIVE" else "OFF",
                    detail = if (stage.enabled) "${stage.objects.size} sources · HRTF" else "Spatial room simulator",
                    active = stage.enabled,
                    accent = LabColors.Live,
                    onClick = { navController.navigate("audio_stage") },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }

            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                RackModuleTile(
                    title = "Mixer & Liveprog",
                    metric = if (mixerState.enabled) "LIVE" else "OFF",
                    detail = if (mixerState.enabled) "${mixerState.buses.size} buses · EEL2 DSP" else "Modular buses & scripts",
                    active = mixerState.enabled,
                    accent = Color(0xFF38BDF8),
                    onClick = { navController.navigate("audio_mixer") },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                RackModuleTile(
                    title = stringResource(R.string.audiopass_hub_title),
                    metric = backendTag.uppercase(),
                    detail = when {
                        usbDac != null -> usbDac.name.ifBlank { stringResource(R.string.audiopass_kind_usb) }
                        btActive -> stringResource(R.string.audiopass_status_bluetooth)
                        else -> "Sample rate, bit depth & DAC"
                    },
                    active = usbDac != null || activeBackend != AudioOutputBackend.AUDIOTRACK,
                    accent = LabColors.Live,
                    onClick = { navController.navigate("audio_pass") },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        LabSheetTitle("Playback & Stream")

        // 4. Compact 2-Column Utility Strip
        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            UtilityStripCard(
                title = stringResource(R.string.lab_audio_quality),
                value = sourceShort,
                active = quality == AudioQuality.LOSSLESS || quality == AudioQuality.HIGH || quality == AudioQuality.AUTO,
                onClick = { navController.navigate("audio_quality") },
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            val transitionLabel = when (mode) {
                CrossmixMode.OFF -> stringResource(R.string.lab_transition_off)
                CrossmixMode.AUTO_CROSSFADE -> stringResource(R.string.lab_transition_auto)
                CrossmixMode.MANUAL_CROSSFADE -> stringResource(R.string.lab_transition_manual)
                CrossmixMode.CROSSMIX -> stringResource(R.string.lab_transition_crossmix)
            }
            UtilityStripCard(
                title = stringResource(R.string.lab_transition),
                value = transitionLabel,
                active = mode != CrossmixMode.OFF,
                onClick = { navController.navigate("crossmix_settings") },
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }
    }
}

@Composable
private fun SignalChainConsole(
    source: String,
    dsp: String,
    dspActive: Boolean,
    output: String,
    dacConnected: Boolean,
) {
    var meterLevel by remember { mutableFloatStateOf(0f) }
    val follower = remember { LevelFollower() }
    LaunchedEffect(Unit) {
        var lastNs = 0L
        while (true) {
            if (!AudioTap.isLive) {
                if (meterLevel > 0.005f) {
                    meterLevel = (meterLevel * 0.82f).takeIf { it > 0.005f } ?: 0f
                    delay(32L)
                } else {
                    lastNs = 0L
                    delay(200L)
                }
                continue
            }
            withFrameNanos { now ->
                val dt = if (lastNs == 0L) 0.016f else ((now - lastNs) / 1e9f).coerceAtMost(0.05f)
                lastNs = now
                follower.update(dt)
                meterLevel = (follower.level * 2.4f).coerceIn(0f, 1f)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(LabColors.Stage)
            .border(1.dp, LabColors.Edge, RoundedCornerShape(12.dp))
            .padding(14.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(7.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (AudioTap.isLive) LabColors.Live else LabColors.Faint),
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    text = if (AudioTap.isLive) "SIGNAL LIVE" else "STANDBY",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    letterSpacing = 1.sp,
                    color = if (AudioTap.isLive) LabColors.Live else LabColors.Faint,
                )
            }
            Text(
                text = "${AudioTap.sampleRate / 1000.0} kHz",
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                fontSize = 10.sp,
                color = LabColors.Secondary,
            )
        }

        Spacer(Modifier.height(10.dp))

        // 24-segment LED Peak Meter
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(12.dp)
                .damageBoundary(),
        ) {
            val segments = 24
            val gap = 3.dp.toPx()
            val segW = (size.width - gap * (segments - 1)) / segments
            val litCount = (meterLevel * segments).toInt()
            for (i in 0 until segments) {
                val x = i * (segW + gap)
                val lit = i < litCount
                val segColor = when {
                    i >= 20 -> LabColors.Signal
                    i >= 15 -> Color(0xFFFFB703)
                    else -> LabColors.Live
                }
                drawRoundRect(
                    color = if (lit) segColor else LabColors.Edge.copy(alpha = 0.55f),
                    topLeft = Offset(x, 0f),
                    size = Size(segW, size.height),
                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        // 3-Stage Signal Path
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SignalNode(tag = "IN", value = source, lit = true, accent = LabColors.Primary, modifier = Modifier.weight(1f))
            SignalArrow()
            SignalNode(tag = "DSP", value = dsp, lit = dspActive, accent = LabColors.Signal, modifier = Modifier.weight(1f))
            SignalArrow()
            SignalNode(tag = "OUT", value = output, lit = dacConnected, accent = LabColors.Live, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun SignalNode(
    tag: String,
    value: String,
    lit: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(LabColors.Card)
            .border(1.dp, if (lit) accent.copy(alpha = 0.45f) else LabColors.StageLine, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Text(
            text = tag,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 9.sp,
            color = if (lit) accent else LabColors.Faint,
        )
        Text(
            text = value,
            fontFamily = SfPro,
            fontWeight = FontWeight.SemiBold,
            fontSize = 11.sp,
            color = LabColors.Primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SignalArrow() {
    Text(
        text = "›",
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        color = LabColors.Faint,
    )
}

@Composable
private fun EqualizerDeckCard(
    title: String,
    status: String,
    eq: EqSettings,
    onToggle: (Boolean) -> Unit,
    onOpen: () -> Unit,
) {
    val ledColor by animateColorAsState(if (eq.enabled) LabColors.Live else LabColors.Edge, tween(180), label = "eqLed")
    val borderColor by animateColorAsState(
        if (eq.enabled) LabColors.Signal.copy(alpha = 0.55f) else LabColors.Edge,
        tween(180),
        label = "eqBorder",
    )

    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .pressBounce(interaction)
            .clip(RoundedCornerShape(12.dp))
            .background(LabColors.Card)
            .border(1.dp, borderColor, RoundedCornerShape(12.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onOpen)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .width(4.dp)
                    .height(26.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(ledColor),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontFamily = SfPro,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    color = LabColors.Primary,
                )
                Text(
                    text = status,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                    fontSize = 11.sp,
                    color = if (eq.enabled) LabColors.Signal else LabColors.Secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                modifier = Modifier
                    .width(54.dp)
                    .height(28.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (eq.enabled) LabColors.LiveFill else LabColors.Panel)
                    .border(
                        1.dp,
                        if (eq.enabled) LabColors.Live.copy(alpha = 0.65f) else LabColors.Edge,
                        RoundedCornerShape(6.dp),
                    )
                    .clickable { onToggle(!eq.enabled) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (eq.enabled) "ON" else "OFF",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    color = if (eq.enabled) LabColors.Live else LabColors.Secondary,
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        // Recessed real parametric EQ curve preview
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(74.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(LabColors.Stage)
                .border(1.dp, LabColors.StageLine, RoundedCornerShape(8.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val midY = h / 2f

                // Grid lines (-12, 0, +12 dB and octave verticals)
                drawLine(LabColors.StageLine, Offset(0f, midY), Offset(w, midY), 1.dp.toPx())
                drawLine(LabColors.StageLine.copy(alpha = 0.5f), Offset(0f, h * 0.2f), Offset(w, h * 0.2f), 0.75.dp.toPx())
                drawLine(LabColors.StageLine.copy(alpha = 0.5f), Offset(0f, h * 0.8f), Offset(w, h * 0.8f), 0.75.dp.toPx())
                for (i in 1..5) {
                    val gx = w * (i / 6f)
                    drawLine(LabColors.StageLine.copy(alpha = 0.45f), Offset(gx, 0f), Offset(gx, h), 0.75.dp.toPx())
                }

                val minLog = ln(20.0)
                val maxLog = ln(20_000.0)
                val logSpan = maxLog - minLog
                val samples = 48
                val curve = Path()
                val fill = Path()
                val nodes = eq.nodes

                for (i in 0..samples) {
                    val t = i.toFloat() / samples
                    val logF = minLog + t * logSpan
                    var gainDb = 0.0
                    if (eq.enabled) {
                        for (n in nodes) {
                            val d = (logF - ln(n.frequency.coerceIn(20.0, 20_000.0))) * 2.1
                            gainDb += n.gain * exp(-d * d)
                        }
                    }
                    val norm = (gainDb.toFloat() / 12f).coerceIn(-1f, 1f)
                    val x = t * w
                    val y = midY - norm * (h * 0.38f)
                    if (i == 0) {
                        curve.moveTo(x, y)
                        fill.moveTo(x, midY)
                        fill.lineTo(x, y)
                    } else {
                        curve.lineTo(x, y)
                        fill.lineTo(x, y)
                    }
                }
                fill.lineTo(w, midY)
                fill.close()

                val curveColor = if (eq.enabled) LabColors.Signal else LabColors.Faint
                drawPath(
                    path = fill,
                    brush = Brush.verticalGradient(
                        listOf(curveColor.copy(alpha = if (eq.enabled) 0.26f else 0.08f), Color.Transparent),
                    ),
                )
                drawPath(
                    path = curve,
                    color = curveColor,
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
                )

                // Node pips
                if (eq.enabled) {
                    nodes.forEachIndexed { idx, n ->
                        val t = ((ln(n.frequency.coerceIn(20.0, 20_000.0)) - minLog) / logSpan).toFloat()
                        val y = midY - (n.gain.toFloat() / 12f).coerceIn(-1f, 1f) * (h * 0.38f)
                        drawCircle(LabColors.node(idx), radius = 3.dp.toPx(), center = Offset(t * w, y))
                    }
                }
            }
        }
    }
}

@Composable
private fun RackModuleTile(
    title: String,
    metric: String,
    detail: String,
    active: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val border by animateColorAsState(
        if (active) accent.copy(alpha = 0.55f) else LabColors.Edge,
        tween(180),
        label = "tileBorder",
    )
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier = modifier
            .pressBounce(interaction)
            .clip(RoundedCornerShape(10.dp))
            .background(LabColors.Card)
            .border(1.dp, border, RoundedCornerShape(10.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(13.dp)
            .heightIn(min = 104.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                Modifier
                    .size(8.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (active) accent else LabColors.Edge),
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (active) accent.copy(alpha = 0.16f) else LabColors.Panel)
                    .border(1.dp, if (active) accent.copy(alpha = 0.45f) else LabColors.StageLine, RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    text = metric,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 9.sp,
                    color = if (active) accent else LabColors.Faint,
                    maxLines = 1,
                )
            }
        }

        Spacer(Modifier.weight(1f).heightIn(min = 14.dp))

        Text(
            text = title,
            fontFamily = SfPro,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
            color = LabColors.Primary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = detail,
            fontFamily = SfPro,
            fontSize = 11.sp,
            lineHeight = 14.sp,
            color = LabColors.Secondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun UtilityStripCard(
    title: String,
    value: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .pressBounce(interaction)
            .clip(RoundedCornerShape(10.dp))
            .background(LabColors.Card)
            .border(1.dp, LabColors.Edge, RoundedCornerShape(10.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(3.dp)
                .height(24.dp)
                .clip(RoundedCornerShape(1.5.dp))
                .background(if (active) LabColors.Signal else LabColors.Edge),
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                fontFamily = SfPro,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                color = LabColors.Primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                color = if (active) LabColors.Signal else LabColors.Secondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            painter = painterResource(R.drawable.arrow_forward),
            contentDescription = null,
            tint = LabColors.Faint,
            modifier = Modifier.size(14.dp),
        )
    }
}

@Composable
private fun effectsStatus(effects: List<ActiveEffect>): String {
    val names = effects.map { stringResource(effectLabelRes(it.key)) }
    return when {
        names.isEmpty() -> stringResource(R.string.lab_status_all_off)
        names.size <= 2 -> names.joinToString(", ")
        else -> stringResource(R.string.lab_effects_and_more, names.take(2).joinToString(", "), names.size - 2)
    }
}

@Composable
private fun equalizerStatus(eq: EqSettings, userPresets: Map<String, String>): String {
    if (!eq.enabled) return stringResource(R.string.lab_status_off)
    val custom = stringResource(R.string.eqx_custom)
    val curve = eq.presetId?.let { id -> EqPresets.BuiltIn.firstOrNull { it.id == id }?.name ?: userPresets[id] } ?: custom
    val correction = eq.correction?.takeIf { eq.correctionEnabled }?.model
    return if (correction != null) "$curve · $correction" else curve
}
