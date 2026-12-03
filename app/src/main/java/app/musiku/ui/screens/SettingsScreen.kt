package app.musiku.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.res.painterResource
import app.musiku.R
import app.musiku.data.ProviderHealth
import app.musiku.i18n.AppLanguage
import app.musiku.i18n.AppStrings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.musiku.data.Library
import app.musiku.data.UpdateSource
import app.musiku.data.openInBrowser
import app.musiku.ui.LocalApp
import app.musiku.ui.LocalUi
import app.musiku.ui.components.BackButton
import app.musiku.ui.components.pressable
import app.musiku.ui.theme.MIcons
import app.musiku.ui.theme.Tok

/**
 * Convx's root Settings page: iOS inset-grouped cards on the grouped background, one coloured
 * glyph tile per row, a footnote label above each group, and the version pinned at the bottom.
 */
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onPlayerDesign: () -> Unit = {},
    onEqualizer: () -> Unit = {},
    onSpotifyAccount: () -> Unit = {},
) {
    val app = LocalApp.current
    val ui = LocalUi.current
    val ctx = LocalContext.current
    val crossfade by app.library.crossfade.collectAsState()
    val cfSec by app.library.cfSec.collectAsState()
    val autoplay by app.library.autoplay.collectAsState()
    val historyEnabled by app.library.historyEnabled.collectAsState()
    val lowDevice by app.library.lowDevice.collectAsState()
    val look by app.library.playerLook.collectAsState()
    val canvasEnabled by app.library.canvasEnabled.collectAsState()
    val eqEnabled by app.library.eqEnabled.collectAsState()
    val eqPreset by app.library.eqPreset.collectAsState()
    val spotifyUser by app.spotifyAuth.user.collectAsState()
    val artistVideoEnabled by app.library.artistVideoEnabled.collectAsState()
    val canvasStatus by app.canvas.status.collectAsState()
    val providerHealthState by app.providerHealth.state.collectAsState()
    var license by remember { mutableStateOf(false) }
    var showProviderHealth by remember { mutableStateOf(false) }
    val context = ctx
    val str = AppStrings.current
    var currentLang by remember { mutableStateOf(AppLanguage.getSaved(context)) }
    var showLanguagePicker by remember { mutableStateOf(false) }

    val versionName = remember(ctx) {
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }
            .getOrNull().orEmpty()
    }

    Box(Modifier.fillMaxSize().background(Tok.Window)) {
        LazyColumn(
            modifier = Modifier.navigationBarsPadding(),
            contentPadding = PaddingValues(bottom = 40.dp),
        ) {
            item(key = "title") {
                Text(
                    str.settingsTitle,
                    color = Tok.Label1,
                    fontSize = 34.sp,
                    lineHeight = 41.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.6).sp,
                    modifier = Modifier
                        .statusBarsPadding()
                        .padding(start = 20.dp, end = 20.dp, top = 52.dp, bottom = 14.dp),
                )
            }

            item(key = "playback") {
                SettingsGroup(str.accountSection) {
                    SettingsChoiceRow(
                        icon = MIcons.Link,
                        tint = SysGreen,
                        title = "Akun Spotify",
                        value = spotifyUser?.name ?: "Belum masuk",
                        onClick = onSpotifyAccount,
                    )
                }
                Spacer(Modifier.height(22.dp))
                SettingsGroup(str.playbackSection) {
                    SettingsToggleRow(
                        icon = MIcons.Repeat,
                        tint = SysOrange,
                        title = "Lanjut otomatis",
                        subtitle = "Setelah antrean habis, lanjut ke lagu yang mirip",
                        checked = autoplay,
                        onCheckedChange = { app.library.setAutoplay(it) },
                    )
                    SettingsDivider()
                    SettingsToggleRow(
                        icon = MIcons.Crossfade,
                        tint = SysPink,
                        title = "Crossfade",
                        subtitle = "Lagu berikutnya masuk dengan fade, bukan potong",
                        checked = crossfade,
                        onCheckedChange = { app.library.setCrossfade(it) },
                    )
                    if (crossfade) {
                        SettingsDivider()
                        SettingsRow(
                            icon = MIcons.Volume,
                            tint = SysPurple,
                            title = "Durasi crossfade",
                            subtitle = "Ketuk untuk ganti",
                            trailing = "$cfSec detik",
                            chevron = false,
                            onClick = { app.library.setCfSec(nextCfSec(cfSec)) },
                        )
                    }
                    SettingsDivider()
                    SettingsChoiceRow(
                        icon = MIcons.Crossfade,
                        tint = SysBlue,
                        title = "AudioLab & Equalizer",
                        value = if (eqEnabled) eqPreset else "Buka",
                        onClick = onEqualizer,
                    )
                    SettingsDivider()
                    SettingsToggleRow(
                        icon = MIcons.Disc,
                        tint = SysPink,
                        title = "Sampul animasi",
                        subtitle = if (lowDevice) {
                            "Mati selama mode perangkat rendah aktif"
                        } else {
                            "Putar video sampul animasi (Apple Music & Spotify Canvas) di layar pemutar"
                        },
                        checked = canvasEnabled && !lowDevice,
                        onCheckedChange = { app.library.setCanvasEnabled(it) },
                        enabled = !lowDevice,
                    )
                }
            }

            item(key = "appearance") {
                Spacer(Modifier.height(28.dp))
                SettingsGroup(str.appearanceSection) {
                    SettingsChoiceRow(
                        icon = MIcons.Disc,
                        tint = SysPink,
                        title = str.playerDesign,
                        value = look.label,
                        onClick = onPlayerDesign,
                    )
                    SettingsDivider()
                    SettingsChoiceRow(
                        icon = MIcons.Lyrics,
                        tint = SysBlue,
                        title = str.language,
                        value = currentLang.nativeName,
                        onClick = { showLanguagePicker = true },
                    )
                    SettingsDivider()
                    SettingsToggleRow(
                        icon = MIcons.Settings,
                        tint = SysOrange,
                        title = str.lowDeviceMode,
                        subtitle = str.lowDeviceSubtitle,
                        checked = lowDevice,
                        onCheckedChange = { app.library.setLowDevice(it) },
                    )
                    SettingsDivider()
                    SettingsToggleRow(
                        icon = MIcons.Video,
                        tint = SysIndigo,
                        title = str.artistVideo,
                        subtitle = str.artistVideoSubtitle,
                        checked = artistVideoEnabled && !lowDevice,
                        onCheckedChange = { app.library.setArtistVideoEnabled(it) },
                        enabled = !lowDevice,
                    )
                }
            }

            item(key = "history") {
                Spacer(Modifier.height(28.dp))
                SettingsGroup(str.historySection) {
                    SettingsToggleRow(
                        icon = MIcons.List,
                        tint = SysTeal,
                        title = str.saveHistory,
                        subtitle = str.saveHistorySubtitle,
                        checked = historyEnabled,
                        onCheckedChange = { app.library.setHistoryEnabled(it) },
                    )
                }
            }

            item(key = "about") {
                Spacer(Modifier.height(28.dp))
                SettingsGroup("Tentang") {
                    SettingsRow(
                        icon = MIcons.Info,
                        tint = SysGray,
                        title = "Versi",
                        trailing = versionName.ifBlank { "—" },
                        chevron = false,
                    )
                    SettingsDivider()
                    SettingsRow(
                        icon = MIcons.Link,
                        tint = SysGreen,
                        title = "Provider Health",
                        subtitle = if (providerHealthState.checkedAtMs != null) {
                            "${providerHealthState.onlineCount}/${providerHealthState.totalCount} sumber aktif"
                        } else {
                            "Cek ping & status sumber metadata, lirik & audio"
                        },
                        onClick = { showProviderHealth = true },
                    )
                    SettingsDivider()
                    SettingsRow(
                        icon = MIcons.Download,
                        tint = SysBlue,
                        title = "Cek pembaruan",
                        subtitle = "Tanya GitHub Releases sekarang",
                        onClick = { ui.checkUpdate() },
                    )
                    SettingsDivider()
                    SettingsRow(
                        icon = MIcons.Link,
                        tint = SysTeal,
                        title = "Repositori",
                        subtitle = "github.com/${UpdateSource.Repo}",
                        onClick = { openInBrowser(ctx, "https://github.com/${UpdateSource.Repo}") },
                    )
                    SettingsDivider()
                    SettingsRow(
                        icon = MIcons.Music,
                        tint = SysIndigo,
                        title = "Lisensi",
                        onClick = { license = true },
                    )
                }
            }

            item(key = "footer") {
                Text(
                    "Musiku $versionName — favorit, playlist dan riwayat tersimpan di perangkat ini.",
                    color = Tok.Label3,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp),
                )
            }
        }
        BackButton(onBack)

        AnimatedVisibility(
            visible = showProviderHealth,
            enter = slideInHorizontally(initialOffsetX = { it / 3 }) + fadeIn(),
            exit = slideOutHorizontally(targetOffsetX = { it / 3 }) + fadeOut(),
        ) {
            ProviderHealthPage(
                state = providerHealthState,
                onRefresh = { app.providerHealth.refreshAll() },
                onBack = { showProviderHealth = false },
            )
        }
    }

    if (license) {
        AlertDialog(
            onDismissRequest = { license = false },
            containerColor = Tok.Surface,
            shape = RoundedCornerShape(26.dp),
            title = { Text("Lisensi", color = Tok.Label1, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Musiku — GPL-3.0.", color = Tok.Label2, fontSize = 14.sp, lineHeight = 19.sp)
                    Text(
                            "(GPL-3.0) dan Flamingo milik Yos-X. " +
                            "Metadata dari YouTube Music, stream lewat NewPipeExtractor.",
                        color = Tok.Label2, fontSize = 14.sp, lineHeight = 19.sp,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { license = false }) {
                    Text(str.close, color = Tok.Accent, fontWeight = FontWeight.SemiBold)
                }
            },
        )
    }

    if (showLanguagePicker) {
        AlertDialog(
            onDismissRequest = { showLanguagePicker = false },
            containerColor = Tok.Surface,
            shape = RoundedCornerShape(26.dp),
            title = { Text(str.language, color = Tok.Label1, fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    AppLanguage.entries.forEach { lang ->
                        val selected = lang == currentLang
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (selected) Tok.AccentFill else Color.Transparent)
                                .clickable {
                                    showLanguagePicker = false
                                    if (lang != currentLang) {
                                        currentLang = lang
                                        AppLanguage.save(context, lang)
                                        (context as? android.app.Activity)?.recreate()
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    lang.nativeName,
                                    color = if (selected) Tok.Accent else Tok.Label1,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    lang.englishName,
                                    color = Tok.Label3,
                                    fontSize = 12.sp,
                                )
                            }
                            if (selected) {
                                Icon(
                                    painter = painterResource(R.drawable.check),
                                    contentDescription = null,
                                    tint = Tok.Accent,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLanguagePicker = false }) {
                    Text(str.close, color = Tok.Accent, fontWeight = FontWeight.SemiBold)
                }
            },
        )
    }
}

private fun nextCfSec(cur: Int): Int {
    val presets = Library.CF_PRESETS
    val index = presets.indexOf(cur).let { if (it >= 0) it else 0 }
    return presets[(index + 1) % presets.size]
}

@Composable
private fun ProviderHealthPage(
    state: ProviderHealth.State,
    onRefresh: suspend () -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        if (state.checkedAtMs == null && !state.checking) onRefresh()
    }

    Box(Modifier.fillMaxSize().background(Tok.Window)) {
        LazyColumn(
            modifier = Modifier.navigationBarsPadding(),
            contentPadding = PaddingValues(bottom = 40.dp),
        ) {
            item(key = "ph_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(start = 20.dp, end = 16.dp, top = 60.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Provider Health",
                            color = Tok.Label1,
                            fontSize = 32.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.5).sp,
                        )
                        Text(
                            if (state.checking) {
                                "Mengukur ping sumber..."
                            } else if (state.checkedAtMs != null) {
                                "${state.onlineCount} dari ${state.totalCount} sumber aktif"
                            } else {
                                "Menunggu pengecekan"
                            },
                            color = Tok.Label3,
                            fontSize = 13.sp,
                        )
                    }
                    TextButton(
                        enabled = !state.checking,
                        onClick = { scope.launch { onRefresh() } },
                    ) {
                        if (state.checking) {
                            CircularProgressIndicator(
                                color = Tok.Accent,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp),
                            )
                        } else {
                            Text(
                                "Tes Ulang",
                                color = Tok.Accent,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }

            ProviderHealth.Category.entries.forEach { category ->
                val items = state.items.filter { it.category == category }
                if (items.isNotEmpty()) {
                    item(key = "ph_cat_${category.name}") {
                        Spacer(Modifier.height(22.dp))
                        SettingsGroup(category.title) {
                            items.forEachIndexed { index, item ->
                                if (index > 0) SettingsDivider()
                                ProviderHealthRow(item)
                            }
                        }
                    }
                }
            }
        }
        BackButton(onBack)
    }
}

@Composable
private fun ProviderHealthRow(item: ProviderHealth.ProviderStatus) {
    val dotColor = when (item.status) {
        ProviderHealth.Status.ONLINE -> SysGreen
        ProviderHealth.Status.SLOW -> SysOrange
        ProviderHealth.Status.DOWN -> SysRed
        ProviderHealth.Status.PENDING -> SysGray
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 52.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                item.name,
                color = Tok.Label1,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                item.subtitle,
                color = Tok.Label3,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            item.detail,
            color = dotColor,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
