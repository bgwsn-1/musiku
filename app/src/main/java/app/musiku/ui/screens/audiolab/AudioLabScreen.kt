// Apple Music & iOS Settings styled Audio Lab hub: clean inset-grouped cards, live output summary,
// collapsible parametric EQ card, and native iOS squircle rows for every DSP & output module.

package app.musiku.ui.screens.audiolab

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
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
import app.musiku.ui.components.pressable
import app.musiku.ui.theme.MIcons
import app.musiku.ui.theme.SfPro
import app.musiku.ui.theme.Tok
import app.musiku.utils.rememberEnumPreference
import app.musiku.viewmodels.AudioLabViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sin

private val AppleCardShape = RoundedCornerShape(26.dp)
private val AppleTileShape = RoundedCornerShape(7.dp)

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
    val outputHeadline = when {
        usbDac != null -> usbDac.name.ifBlank { stringResource(R.string.audiopass_kind_usb) }
        btActive -> stringResource(R.string.audiopass_status_bluetooth)
        else -> "Speaker Perangkat"
    }
    val sourceShort = when (quality) {
        AudioQuality.LOSSLESS -> "Hi-Res FLAC"
        AudioQuality.HIGH, AudioQuality.AUTO -> "Lossless"
        AudioQuality.MEDIUM -> "AAC Medium"
        AudioQuality.LOW -> "AAC Low"
    }
    val isLossless = quality == AudioQuality.LOSSLESS || quality == AudioQuality.HIGH || quality == AudioQuality.AUTO
    val activeDspCount = (if (eq.enabled) 1 else 0) + effects.size + (if (mixerState.enabled) 1 else 0)

    val presetNames = remember(presets) { presets.associate { it.id to it.name } }
    val eqStatus = equalizerStatus(eq, presetNames)

    val transitionLabel = when (mode) {
        CrossmixMode.OFF -> stringResource(R.string.lab_transition_off)
        CrossmixMode.AUTO_CROSSFADE -> stringResource(R.string.lab_transition_auto)
        CrossmixMode.MANUAL_CROSSFADE -> stringResource(R.string.lab_transition_manual)
        CrossmixMode.CROSSMIX -> stringResource(R.string.lab_transition_crossmix)
    }

    AudioLabPage(
        title = LabTitle("Audio", "Lab"),
        subtitle = if (activeDspCount == 0) {
            "Jalur audio bersih · tanpa efek aktif"
        } else {
            "$activeDspCount pemrosesan suara aktif"
        },
        onBack = { navController.navigateUp() },
    ) {
        // 1. Live Audio Output & Format Card (Apple Music style)
        LiveOutputCard(
            outputName = outputHeadline,
            backend = backendTag,
            qualityLabel = sourceShort,
            isLossless = isLossless,
            activeDspCount = activeDspCount,
            onClick = { navController.navigate("audio_pass") },
        )

        Spacer(Modifier.height(22.dp))

        // 2. Featured Equalizer Card (Inset-Grouped with iOS Switch & collapsible spline curve)
        EqualizerAppleCard(
            title = stringResource(R.string.lab_equalizer),
            status = eqStatus,
            eq = eq,
            onToggle = viewModel::setEnabled,
            onOpen = { navController.navigate("equalizer") },
        )

        Spacer(Modifier.height(22.dp))

        // 3. Group: Pemrosesan Suara
        AppleInsetGroup(label = "PEMROSESAN SUARA") {
            AppleSettingsRow(
                iconRes = R.drawable.tune,
                tint = LabColors.SysPurple,
                title = stringResource(R.string.lab_audio_effect),
                subtitle = effectsStatus(effects),
                trailing = if (effects.isEmpty()) "Mati" else "${effects.size} Aktif",
                onClick = { navController.navigate("audio_fx") },
            )
            AppleInsetDivider()
            AppleSettingsRow(
                iconRes = R.drawable.headset_applemusic,
                tint = LabColors.SysIndigo,
                title = "3D Stage",
                subtitle = if (stage.enabled) "${stage.objects.size} sumber · HRTF" else "Simulasi ruang spasial",
                trailing = if (stage.enabled) "Aktif" else "Mati",
                onClick = { navController.navigate("audio_stage") },
            )
            AppleInsetDivider()
            AppleSettingsRow(
                iconVector = MIcons.Music,
                tint = LabColors.SysBlue,
                title = "Mixer & Liveprog",
                subtitle = if (mixerState.enabled) "${mixerState.buses.size} bus · EEL2 DSP" else "Bus modular & skrip DSP",
                trailing = if (mixerState.enabled) "Aktif" else "Mati",
                onClick = { navController.navigate("audio_mixer") },
            )
        }

        Spacer(Modifier.height(22.dp))

        // 4. Group: Kualitas & Output
        AppleInsetGroup(label = "KUALITAS & OUTPUT") {
            AppleSettingsRow(
                iconVector = MIcons.Disc,
                tint = LabColors.SysOrange,
                title = stringResource(R.string.lab_audio_quality),
                trailing = sourceShort,
                onClick = { navController.navigate("audio_quality") },
            )
            AppleInsetDivider()
            AppleSettingsRow(
                iconRes = R.drawable.speaker_wave3,
                tint = LabColors.SysTeal,
                title = stringResource(R.string.audiopass_hub_title),
                subtitle = when {
                    usbDac != null -> usbDac.name.ifBlank { stringResource(R.string.audiopass_kind_usb) }
                    btActive -> stringResource(R.string.audiopass_status_bluetooth)
                    else -> "Sample rate, bit depth & DAC"
                },
                trailing = backendTag,
                onClick = { navController.navigate("audio_pass") },
            )
            AppleInsetDivider()
            AppleSettingsRow(
                iconVector = MIcons.Crossfade,
                tint = LabColors.SysGreen,
                title = stringResource(R.string.lab_transition),
                trailing = transitionLabel,
                onClick = { navController.navigate("crossmix_settings") },
            )
        }

        Spacer(Modifier.height(12.dp))
        Text(
            text = "Semua efek, equalizer, dan pengaturan output berjalan langsung di mesin audio lokal.",
            fontFamily = SfPro,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            color = Tok.Label3,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
}

@Composable
private fun LiveOutputCard(
    outputName: String,
    backend: String,
    qualityLabel: String,
    isLossless: Boolean,
    activeDspCount: Int,
    onClick: () -> Unit,
) {
    var level by remember { mutableFloatStateOf(0f) }
    var phase by remember { mutableFloatStateOf(0f) }
    val follower = remember { LevelFollower() }
    LaunchedEffect(Unit) {
        var lastNs = 0L
        while (true) {
            if (!AudioTap.isLive) {
                if (level > 0.005f) {
                    level = (level * 0.84f).takeIf { it > 0.005f } ?: 0f
                    delay(32L)
                } else {
                    lastNs = 0L
                    delay(220L)
                }
                continue
            }
            withFrameNanos { now ->
                val dt = if (lastNs == 0L) 0.016f else ((now - lastNs) / 1e9f).coerceAtMost(0.05f)
                lastNs = now
                phase += dt * 7f
                follower.update(dt)
                level = (follower.level * 2.2f).coerceIn(0f, 1f)
            }
        }
    }

    val live = AudioTap.isLive
    val sampleRateKhz = remember(AudioTap.sampleRate) {
        val khz = AudioTap.sampleRate / 1000.0
        if (khz % 1.0 == 0.0) "${khz.toInt()} kHz" else String.format("%.1f kHz", khz)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .pressable(onClick = onClick, pressScale = 0.99f)
            .clip(AppleCardShape)
            .background(Tok.Surface)
            .padding(18.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Apple Music 3-bar live equalizer tile
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(if (live) Tok.AccentFill else Tok.Fill1),
                contentAlignment = Alignment.Center,
            ) {
                AppleEqBars(
                    live = live,
                    level = level,
                    phase = phase,
                    color = if (live) Tok.Accent else Tok.Label3,
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = if (live) "Sedang Memutar" else "Output Audio",
                    fontFamily = SfPro,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (live) Tok.Accent else Tok.Label3,
                )
                Text(
                    text = outputName,
                    fontFamily = SfPro,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Tok.Label1,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(10.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (isLossless) Tok.AccentFill else Tok.Fill1)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                Text(
                    text = qualityLabel,
                    fontFamily = SfPro,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isLossless) Tok.Accent else Tok.Label2,
                    maxLines = 1,
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        Box(Modifier.fillMaxWidth().height(0.33.dp).background(Tok.Hairline))
        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            SummaryMetric(label = "Mesin", value = backend, modifier = Modifier.weight(1f))
            SummaryMetric(label = "Sample Rate", value = sampleRateKhz, modifier = Modifier.weight(1f))
            SummaryMetric(
                label = "DSP",
                value = if (activeDspCount == 0) "Bypass" else "$activeDspCount Aktif",
                highlighted = activeDspCount > 0,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun AppleEqBars(live: Boolean, level: Float, phase: Float, color: Color) {
    Canvas(modifier = Modifier.size(18.dp).damageBoundary()) {
        val barCount = 3
        val gap = 2.5.dp.toPx()
        val barW = (size.width - gap * (barCount - 1)) / barCount
        val phases = floatArrayOf(0f, 1.8f, 3.3f)
        val idleHeights = floatArrayOf(0.42f, 0.78f, 0.56f)
        for (i in 0 until barCount) {
            val hFrac = if (live) {
                val wave = 0.5f + 0.5f * sin(phase + phases[i])
                (0.24f + (0.28f + 0.48f * level) * wave).coerceIn(0.2f, 1f)
            } else {
                idleHeights[i]
            }
            val barH = size.height * hFrac
            val x = i * (barW + gap)
            drawRoundRect(
                color = color,
                topLeft = Offset(x, size.height - barH),
                size = Size(barW, barH),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f),
            )
        }
    }
}

@Composable
private fun SummaryMetric(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            fontFamily = SfPro,
            fontSize = 11.sp,
            color = Tok.Label3,
            maxLines = 1,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            fontFamily = SfPro,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (highlighted) Tok.Accent else Tok.Label1,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun EqualizerAppleCard(
    title: String,
    status: String,
    eq: EqSettings,
    onToggle: (Boolean) -> Unit,
    onOpen: () -> Unit,
) {
    val accent = Tok.Accent
    val hairline = Tok.Hairline
    val curveAlpha by animateFloatAsState(if (eq.enabled) 1f else 0.35f, tween(220), label = "eqCurveAlpha")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .pressable(onClick = onOpen, pressScale = 0.99f)
            .clip(AppleCardShape)
            .background(Tok.Surface),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 60.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppleGlyphTile(iconRes = R.drawable.equalizer, tint = LabColors.SysPink)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontFamily = SfPro,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Medium,
                    color = Tok.Label1,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = status,
                    fontFamily = SfPro,
                    fontSize = 13.sp,
                    color = if (eq.enabled) Tok.Accent else Tok.Label3,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(12.dp))
            Switch(
                checked = eq.enabled,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = LabColors.SysGreen,
                    checkedBorderColor = Color.Transparent,
                    uncheckedThumbColor = Color.White,
                    uncheckedTrackColor = Tok.Fill2,
                    uncheckedBorderColor = Color.Transparent,
                ),
            )
        }

        LabCollapsible(visible = eq.enabled) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(66.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Tok.Fill1)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        val w = size.width
                        val h = size.height
                        val midY = h / 2f

                        drawLine(
                            color = hairline,
                            start = Offset(0f, midY),
                            end = Offset(w, midY),
                            strokeWidth = 0.75.dp.toPx(),
                        )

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
                            for (n in nodes) {
                                val d = (logF - ln(n.frequency.coerceIn(20.0, 20_000.0))) * 2.1
                                gainDb += n.gain * exp(-d * d)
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

                        drawPath(
                            path = fill,
                            brush = Brush.verticalGradient(
                                listOf(accent.copy(alpha = 0.22f * curveAlpha), Color.Transparent),
                            ),
                        )
                        drawPath(
                            path = curve,
                            color = accent.copy(alpha = curveAlpha),
                            style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round),
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Atur kurva & AutoEQ",
                        fontFamily = SfPro,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = Tok.Accent,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = MIcons.ChevronRight,
                        contentDescription = null,
                        tint = Tok.Accent.copy(alpha = 0.85f),
                        modifier = Modifier.size(13.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun AppleInsetGroup(
    label: String?,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        if (label != null) {
            Text(
                text = label,
                fontFamily = SfPro,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.4.sp,
                color = Tok.Label3,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(AppleCardShape)
                .background(Tok.Surface),
            content = content,
        )
    }
}

@Composable
private fun AppleInsetDivider() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = 58.dp)
            .height(0.33.dp)
            .background(Tok.Hairline),
    )
}

@Composable
private fun AppleGlyphTile(
    tint: Color,
    iconRes: Int? = null,
    iconVector: ImageVector? = null,
) {
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(AppleTileShape)
            .background(tint),
        contentAlignment = Alignment.Center,
    ) {
        when {
            iconRes != null -> Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(17.dp),
            )
            iconVector != null -> Icon(
                imageVector = iconVector,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(17.dp),
            )
        }
    }
}

@Composable
private fun AppleSettingsRow(
    tint: Color,
    title: String,
    iconRes: Int? = null,
    iconVector: ImageVector? = null,
    subtitle: String? = null,
    trailing: String? = null,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .pressable(onClick = onClick, pressScale = 0.99f)
            .defaultMinSize(minHeight = 54.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        AppleGlyphTile(tint = tint, iconRes = iconRes, iconVector = iconVector)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                fontFamily = SfPro,
                fontSize = 17.sp,
                lineHeight = 22.sp,
                color = Tok.Label1,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    fontFamily = SfPro,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    color = Tok.Label3,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = trailing,
                fontFamily = SfPro,
                fontSize = 15.sp,
                color = Tok.Label3,
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(8.dp))
        Icon(
            imageVector = MIcons.ChevronRight,
            contentDescription = null,
            tint = Tok.Label3.copy(alpha = 0.7f),
            modifier = Modifier.size(13.dp),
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
