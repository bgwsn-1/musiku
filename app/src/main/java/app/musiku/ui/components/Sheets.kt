package app.musiku.ui.components

import app.musiku.data.StreamResolver.StreamQuality
import app.musiku.ui.LocalApp
import app.musiku.ui.theme.MIcons
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.musiku.model.Track
import app.musiku.ui.LocalApp
import app.musiku.ui.LocalUi
import app.musiku.ui.Routes
import app.musiku.ui.theme.Tok
import app.musiku.ui.theme.glassDialogColor
import app.musiku.ui.theme.glassEdges

@Composable
private fun SheetRow(icon: ImageVector, label: String, onClick: () -> Unit, danger: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).pressable { onClick() }.padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(icon, null, tint = if (danger) Tok.Accent else Tok.Label2, modifier = Modifier.size(24.dp))
        Text(label, color = if (danger) Tok.Accent else Tok.Label1, fontSize = 17.sp)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToPlaylistSheet(track: Track, onDismiss: () -> Unit) {
    val app = LocalApp.current
    val playlists by app.library.playlists.collectAsState()
    var creating by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Tok.Surface,
        contentColor = Tok.Label1,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .glassEdges(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .navigationBarsPadding()
                .padding(bottom = 12.dp),
        ) {
            Text("Tambah ke playlist", color = Tok.Label1, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            SheetRow(MIcons.Plus, "Playlist baru", { creating = true })
            playlists.forEach { pl ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 60.dp)
                        .pressable {
                            val ok = app.library.addToPlaylist(pl.id, track)
                            app.player.say(if (ok) "Ditambahkan ke ${pl.name}" else "Sudah ada di ${pl.name}")
                            onDismiss()
                        }
                        .padding(horizontal = 20.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Artwork(pl.tracks.firstOrNull()?.thumbs, Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(Tok.Fill1))
                    Column(Modifier.weight(1f)) {
                        Text(pl.name, color = Tok.Label1, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${pl.tracks.size} lagu", color = Tok.Label2, fontSize = 13.sp)
                    }
                }
            }
        }
    }
    if (creating) {
        TextPromptDialog(
            title = "Playlist baru",
            confirm = "Buat",
            onDismiss = { creating = false },
            onConfirm = { name ->
                val pl = app.library.createPlaylist(name, track)
                app.player.say("Ditambahkan ke ${pl.name}")
                creating = false
                onDismiss()
            },
        )
    }
}

@Composable
fun TextPromptDialog(
    title: String,
    confirm: String,
    initial: String = "",
    placeholder: String = "Nama playlist",
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    val shape = RoundedCornerShape(26.dp)
    AlertDialog(
        onDismissRequest = onDismiss,
        // web Dialog: `glass glass-lg rounded-t-[28px] md:rounded-[26px]` — same glass fill, no blur
        // (dialogs are their own window). The scrim and edges come from the shared glass fallback.
        containerColor = glassDialogColor(),
        shape = shape,
        title = { Text(title, color = Tok.Label1, fontWeight = FontWeight.Bold) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                placeholder = { Text(placeholder, color = Tok.Label3) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onConfirm(text) }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Tok.Label1, unfocusedTextColor = Tok.Label1,
                    focusedBorderColor = Tok.Accent, unfocusedBorderColor = Tok.Hairline, cursorColor = Tok.Accent,
                ),
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(text) }) { Text(confirm, color = Tok.Accent, fontWeight = FontWeight.SemiBold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Batal", color = Tok.Label2) } },
    )
}

@Composable
fun InfoDialog(track: Track, onDismiss: () -> Unit) {
    val musikuApp = LocalApp.current
    val qualities by musikuApp.streams.qualities.collectAsState()
    val notes by musikuApp.streams.notes.collectAsState()
    val playerUi by musikuApp.player.ui.collectAsState()
    val activeOutput by musikuApp.audioOutputs.activeOutputInfo.collectAsState()
    val outputDevices by musikuApp.audioOutputs.devices.collectAsState()
    val passStatus by musikuApp.audioPass.status.collectAsState()
    val resolvedQ = qualities[track.videoId] ?: StreamQuality.NONE
    val detectedQ = if (playerUi.current?.videoId == track.videoId) playerUi.audioQuality else StreamQuality.NONE
    val effectiveQ = when {
        detectedQ == StreamQuality.HI_RES_LOSSLESS || resolvedQ == StreamQuality.HI_RES_LOSSLESS -> StreamQuality.HI_RES_LOSSLESS
        detectedQ == StreamQuality.LOSSLESS || resolvedQ == StreamQuality.LOSSLESS -> StreamQuality.LOSSLESS
        detectedQ == StreamQuality.LOSSY || resolvedQ == StreamQuality.LOSSY -> StreamQuality.LOSSY
        else -> StreamQuality.NONE
    }
    val str = app.musiku.i18n.AppStrings.current
    val audioSourceLabel = when (effectiveQ) {
        StreamQuality.HI_RES_LOSSLESS -> "Apple Music · Hi-Res Lossless (FLAC)"
        StreamQuality.LOSSLESS -> "Apple Music · Lossless (FLAC)"
        StreamQuality.LOSSY -> "YouTube Music (AAC / Opus)"
        StreamQuality.NONE -> str.notPlayedYet
    }
    val bitrateLabel = if (playerUi.current?.videoId == track.videoId && playerUi.audioBitrateKbps > 0) {
        "${playerUi.audioBitrateKbps} kbps"
    } else null
    val audioOutputLabel = when (val ps = passStatus) {
        is app.musiku.playback.audio.pass.AudioPass.Status.Playing -> {
            val khz = formatKhz(ps.sampleRate)
            "Audio Pass (${ps.mode.name}) · ${ps.device} · $khz · ${ps.bits}-bit"
        }
        else -> {
            val backendName = when (activeOutput.backend) {
                app.musiku.constants.AudioOutputBackend.AUDIOTRACK -> "AudioTrack (Default)"
                app.musiku.constants.AudioOutputBackend.AAUDIO -> "AAudio"
                app.musiku.constants.AudioOutputBackend.OPENSL_ES -> "OpenSL ES"
            }
            val activeDev = outputDevices.firstOrNull { it.isActive }
            val devLabel = activeDev?.let {
                it.name.ifBlank {
                    when (it.kind) {
                        app.musiku.playback.audio.AudioOutputs.Kind.PHONE -> "Speaker"
                        app.musiku.playback.audio.AudioOutputs.Kind.WIRED -> "Wired / Jack"
                        app.musiku.playback.audio.AudioOutputs.Kind.USB -> "USB DAC"
                        app.musiku.playback.audio.AudioOutputs.Kind.BLUETOOTH -> "Bluetooth"
                        app.musiku.playback.audio.AudioOutputs.Kind.HDMI -> "HDMI"
                    }
                }
            }
            val specParts = buildList {
                add(backendName)
                if (devLabel != null) add(devLabel)
                if (activeOutput.sampleRate > 0) add(formatKhz(activeOutput.sampleRate))
                if (activeOutput.bits > 0) {
                    add(if (activeOutput.isFloat) "${activeOutput.bits}-bit float" else "${activeOutput.bits}-bit")
                }
                activeOutput.latencyMs?.let { add("~${it} ms") }
            }
            specParts.joinToString(" · ")
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = glassDialogColor(),
        shape = RoundedCornerShape(26.dp),
        title = { Text(str.songInfoTitle, color = Tok.Label1, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    str.infoSongTitle to track.title,
                    str.infoArtist to track.artist,
                    str.infoAlbum to track.album,
                    str.infoDuration to track.duration,
                    str.infoAudioSource to audioSourceLabel,
                    "Bitrate" to bitrateLabel,
                    str.infoAudioOutput to audioOutputLabel,
                    str.infoLosslessDetail to notes[track.videoId],
                    "ID" to track.videoId,
                )
                    .filter { !it.second.isNullOrBlank() }
                    .forEach { (k, v) ->
                        Column {
                            Text(k, color = Tok.Label3, fontSize = 12.sp)
                            Text(v!!, color = Tok.Label1, fontSize = 16.sp)
                        }
                    }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(str.close, color = Tok.Accent) } },
    )
}

private fun formatKhz(hz: Int): String =
    if (hz % 1000 == 0) "${hz / 1000} kHz" else "${hz / 1000.0} kHz"
