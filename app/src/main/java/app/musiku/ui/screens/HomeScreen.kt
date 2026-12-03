package app.musiku.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.musiku.model.HomeChip
import app.musiku.model.HomeShelf
import app.musiku.model.Track
import app.musiku.player.PlayerController
import app.musiku.ui.LocalApp
import app.musiku.ui.LocalUi
import app.musiku.ui.Routes
import app.musiku.ui.UiState
import app.musiku.ui.components.Artwork
import app.musiku.ui.components.ChipsRow
import app.musiku.ui.components.Eq
import app.musiku.ui.components.EmptyState
import app.musiku.ui.components.LargeTitleList
import app.musiku.ui.components.Load
import app.musiku.ui.components.MusikuLoading
import app.musiku.ui.components.ProfileButton
import app.musiku.ui.components.Tappable
import app.musiku.ui.components.pressable
import app.musiku.ui.components.rememberLoad
import app.musiku.ui.theme.MIcons
import app.musiku.i18n.AppStrings
import app.musiku.i18n.UiStrings
import app.musiku.ui.theme.Tok
import coil.compose.AsyncImage
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

// Convx's Home rhythm (AppPage): a 20dp gutter, every list item 10dp apart, section headers 14dp
// above and 6dp below, 154dp square cards with a 14dp gap.
private val HomeGutter = 20.dp
private val HomeItemSpacing = 10.dp
private val HomeCardWidth = 154.dp
private val HomeCardGap = 14.dp
private val HomeCardShape = RoundedCornerShape(10.dp)

// Convx's Top Picks rail: 242x323 cards with a frosted 81dp footer, on a 16dp gutter and 10dp
// apart, with the header tucked 4dp above the cards instead of the usual 16dp.
private val HeroWidth = 242.dp
private val HeroHeight = 323.dp
private val HeroShape = RoundedCornerShape(20.dp)
private val HeroGutter = 16.dp
private val HeroGap = 10.dp
private val HeroBand = 81.dp

// Song shelves of eight or more draw as four-deep list columns, the way Convx's quick picks do.
private val HomeListArt = 52.dp
private val HomeListPeek = 28.dp
private const val HomeListRows = 4
private const val HomeListMinimum = 8

@Composable
fun HomeScreen() {
    val app = LocalApp.current
    val ui = LocalUi.current
    var attempt by remember { mutableIntStateOf(0) }
    val load by rememberLoad(attempt) { app.yt.home() }
    val chips by rememberLoad(attempt) { app.yt.homeChips() }
    val recent by app.library.recent.collectAsState()
    val scope = rememberCoroutineScope()

    var selectedChip by remember { mutableStateOf<HomeChip?>(null) }
    var chipShelves by remember { mutableStateOf<List<HomeShelf>?>(null) }
    var chipLoading by remember { mutableStateOf(false) }
    // The feed is swapped, not recoloured: when a filter's content lands the shelves lift and
    // fade into place together. The value is read at draw time, so shelves that compose later
    // (while scrolling) start at full opacity and never animate again. The first content is left
    // alone: the screen itself is already fading in, and a second animation on top of a page
    // transition is what made switching tabs feel like a stutter.
    val feedAnim = remember { Animatable(1f) }
    var shownFeed by remember { mutableStateOf<String?>(null) }
    val activeChip = selectedChip
    val feedReady = if (activeChip == null) load is Load.Ok else chipShelves != null
    val feedKey = activeChip?.let { it.browseId + "|" + it.params } ?: "all"
    LaunchedEffect(feedKey, feedReady) {
        if (!feedReady) return@LaunchedEffect
        if (shownFeed == null) {
            shownFeed = feedKey
            return@LaunchedEffect
        }
        if (shownFeed == feedKey) return@LaunchedEffect
        shownFeed = feedKey
        feedAnim.snapTo(0f)
        feedAnim.animateTo(
            targetValue = 1f,
            animationSpec = tween(260, easing = FastOutSlowInEasing),
        )
    }
    val feedMotion = Modifier.graphicsLayer {
        alpha = feedAnim.value
        translationY = (1f - feedAnim.value) * 10.dp.toPx()
    }

    // A chip browses its own feed; the synthesised shelves stay in memory so tapping "Semua"
    // or the same chip again returns instantly.
    fun loadChip(chip: HomeChip) {
        selectedChip = chip
        chipShelves = null
        chipLoading = true
        scope.launch {
            val feed = runCatching { app.yt.homeChip(chip) }.getOrDefault(emptyList())
            if (selectedChip == chip) {
                chipShelves = feed
                chipLoading = false
            }
        }
    }

    fun selectChip(chip: HomeChip?) {
        if (chip == null || chip == selectedChip) {
            selectedChip = null
            chipShelves = null
            chipLoading = false
        } else {
            loadChip(chip)
        }
    }

    val str = AppStrings.current
    val playbackPair by remember(app.player) {
        app.player.ui.map { it.current?.videoId to it.playing }.distinctUntilChanged()
    }.collectAsState(initial = null to false)
    val playingTrackId = playbackPair.first
    val isPlaying = playbackPair.second

    val homeShelves = (load as? Load.Ok)?.value
    val preparedHome = remember(homeShelves, recent, app.player, ui) {
        homeShelves?.let { prepareFeed(it, recent, includeHeroAndRecent = true, app.player, ui) }
    }
    val preparedChip = remember(chipShelves, app.player, ui) {
        chipShelves?.let { prepareFeed(it, emptyList(), includeHeroAndRecent = false, app.player, ui) }
    }

    LargeTitleList(
        str.tabHome,
        titleBottom = 4.dp,
        itemSpacing = HomeItemSpacing,
        gutter = HomeGutter,
        // Convx keeps the account avatar at the right end of the bar; here it is the way
        // into Settings.
        actions = { ProfileButton(onClick = { ui.navigate(Routes.Settings) }) },
    ) {
        val chipList = when (val c = chips) {
            is Load.Ok -> c.value
            else -> emptyList()
        }
        if (chipList.isNotEmpty()) {
            item(key = "chips") {
                ChipsRow(
                    chips = listOf<Pair<HomeChip?, String>>(null to str.searchAll) +
                        chipList.map { it to it.title },
                    currentValue = selectedChip,
                    onValueUpdate = { selectChip(it) },
                    gutter = HomeGutter,
                )
            }
        }

        val chip = selectedChip
        when {
            chip != null && chipLoading -> item(key = "chip-loading") {
                Box(
                    Modifier.fillMaxWidth().height(240.dp),
                    contentAlignment = Alignment.Center,
                ) { MusikuLoading() }
            }
            chip != null -> chipFeed(
                preparedChip,
                playingTrackId = playingTrackId,
                isPlaying = isPlaying,
                str = str,
                motion = feedMotion,
                onRetry = { loadChip(chip) },
            )
            else -> when (val l = load) {
                is Load.Loading -> item(key = "loading") {
                    Box(Modifier.fillMaxWidth().fillParentMaxHeight(0.6f), contentAlignment = Alignment.Center) {
                        MusikuLoading()
                    }
                }
                is Load.Err -> item(key = "error") {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        EmptyState(str.homeLoadErrorTitle, str.homeLoadErrorBody)
                        Text(
                            str.tryAgain, color = Tok.Accent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.pressable { attempt++ }.padding(12.dp),
                        )
                    }
                }
                is Load.Ok -> homeFeed(
                    preparedHome,
                    playingTrackId = playingTrackId,
                    isPlaying = isPlaying,
                    str = str,
                    motion = feedMotion,
                )
            }
        }
    }
}

@Immutable
private class HomeEntry(
    val title: String,
    val subtitle: String,
    /** Third line of a Top Picks card: the album, when the feed says which one. */
    val detail: String? = null,
    val img: String?,
    val track: Track?,
    val centered: Boolean = false,
    val onClick: () -> Unit,
    val onLongClick: ((Rect) -> Unit)? = null,
)

private class CoordsHolder {
    var coords: LayoutCoordinates? = null
    fun bounds(): Rect = coords?.takeIf { it.isAttached }?.boundsInWindow() ?: Rect.Zero
}

private val HeroFooterScrim = Brush.verticalGradient(
    0f to Color.Transparent,
    0.35f to Color.Black.copy(alpha = 0.52f),
    1f to Color.Black.copy(alpha = 0.84f),
)

@Immutable
private class PreparedShelf(
    val key: String,
    val title: String,
    val isSongList: Boolean,
    val entries: List<HomeEntry>,
    val onPlayAll: (() -> Unit)?,
)

@Immutable
private class PreparedFeed(
    val heroTitle: String?,
    val heroEntries: List<HomeEntry>,
    val recentEntries: List<HomeEntry>,
    val shelves: List<PreparedShelf>,
)

private fun prepareFeed(
    shelves: List<HomeShelf>,
    recent: List<Track>,
    includeHeroAndRecent: Boolean,
    player: PlayerController,
    ui: UiState,
): PreparedFeed {
    val heroShelf = if (includeHeroAndRecent) shelves.firstOrNull { it.hero } else null
    val heroFromRecent = includeHeroAndRecent && heroShelf == null
    val heroEntries = when {
        !includeHeroAndRecent -> emptyList()
        heroShelf != null -> heroShelf.toEntries(player, ui)
        else -> recentEntries(recent.take(12), player, ui)
    }
    val recentList = if (includeHeroAndRecent && !heroFromRecent && recent.size >= 2) {
        recentEntries(recent.take(12), player, ui)
    } else {
        emptyList()
    }
    val mapped = ArrayList<PreparedShelf>(shelves.size)
    shelves.forEachIndexed { index, shelf ->
        if (includeHeroAndRecent && shelf.hero) return@forEachIndexed
        val isSong = shelf.isSongShelf()
        val queue = if (isSong) shelf.items.mapNotNull { it.toTrack() } else emptyList()
        mapped.add(
            PreparedShelf(
                key = if (includeHeroAndRecent) "shelf-$index" else "chip-shelf-$index",
                title = shelf.title,
                isSongList = isSong,
                entries = shelf.toEntries(player, ui),
                onPlayAll = queue.takeIf { it.isNotEmpty() }?.let { tracks -> { player.playTracks(tracks) } },
            ),
        )
    }
    return PreparedFeed(
        heroTitle = heroShelf?.title?.ifBlank { null },
        heroEntries = heroEntries,
        recentEntries = recentList,
        shelves = mapped,
    )
}

private fun HomeShelf.toEntries(app: PlayerController, ui: UiState): List<HomeEntry> {
    val queue = items.mapNotNull { it.toTrack() }
    return items.map { item ->
        val track = item.toTrack()
        HomeEntry(
            title = item.title,
            subtitle = item.artist.orEmpty(),
            detail = item.album,
            img = item.thumbs,
            track = track,
            centered = item.isArtist,
            onClick = {
                when {
                    item.isArtist && item.browseId != null -> ui.navigate(Routes.artist(item.browseId))
                    item.isAlbum && item.browseId != null -> ui.navigate(Routes.album(item.browseId))
                    track != null -> app.playOne(track, queue)
                }
            },
            onLongClick = track?.let { t -> { rect: Rect -> ui.openMenu(t, anchor = rect) } },
        )
    }
}

private fun recentEntries(tracks: List<Track>, app: PlayerController, ui: UiState): List<HomeEntry> =
    tracks.map { t ->
        HomeEntry(
            title = t.title,
            subtitle = t.artist.orEmpty(),
            detail = t.album,
            img = t.thumbs,
            track = t,
            onClick = { app.playOne(t, tracks) },
            onLongClick = { rect -> ui.openMenu(t, anchor = rect) },
        )
    }

/** Convx draws song shelves of eight or more as list columns, everything else as cards. */
private fun HomeShelf.isSongShelf(): Boolean {
    val songs = items.count { it.videoId != null }
    return songs >= HomeListMinimum && songs * 2 >= items.size
}

private fun LazyListScope.homeFeed(
    feed: PreparedFeed?,
    playingTrackId: String?,
    isPlaying: Boolean,
    str: UiStrings,
    motion: Modifier,
) {
    if (feed == null) return
    if (feed.heroEntries.isNotEmpty()) {
        item(key = "hero") {
            Box(motion) {
                HomeHeroRail(
                    title = feed.heroTitle ?: str.topPicks,
                    entries = feed.heroEntries,
                )
            }
        }
    }

    if (feed.recentEntries.isNotEmpty()) {
        item(key = "recent") {
            Box(motion) {
                HomeCardRow(
                    title = str.listenAgain,
                    entries = feed.recentEntries,
                    chevron = true,
                    playingTrackId = playingTrackId,
                    isPlaying = isPlaying,
                )
            }
        }
    }

    feed.shelves.forEach { shelf ->
        homeShelf(shelf, playingTrackId, isPlaying, str, motion)
    }

    item(key = "footer") {
        Box(motion) {
            Text(
                str.homeFooter,
                color = Tok.Label3, fontSize = 13.sp, lineHeight = 18.sp,
                modifier = Modifier.padding(horizontal = HomeGutter, vertical = 8.dp),
            )
        }
    }
}

private fun LazyListScope.chipFeed(
    feed: PreparedFeed?,
    playingTrackId: String?,
    isPlaying: Boolean,
    str: UiStrings,
    motion: Modifier,
    onRetry: () -> Unit,
) {
    if (feed == null || feed.shelves.isEmpty()) {
        item(key = "chip-empty") {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                EmptyState(str.filterLoadErrorTitle, str.filterLoadErrorBody)
                Text(
                    str.tryAgain, color = Tok.Accent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.pressable { onRetry() }.padding(12.dp),
                )
            }
        }
        return
    }
    feed.shelves.forEach { shelf ->
        homeShelf(shelf, playingTrackId, isPlaying, str, motion)
    }
}

/** Song shelves of eight or more become list columns; everything else draws as cards. */
private fun LazyListScope.homeShelf(
    shelf: PreparedShelf,
    playingTrackId: String?,
    isPlaying: Boolean,
    str: UiStrings,
    motion: Modifier = Modifier,
) {
    if (shelf.isSongList) {
        item(key = shelf.key) {
            Box(motion) {
                HomeListColumns(
                    title = shelf.title.ifBlank { str.quickPicks },
                    entries = shelf.entries,
                    onPlayAll = shelf.onPlayAll,
                )
            }
        }
    } else {
        item(key = shelf.key) {
            Box(motion) {
                HomeCardRow(
                    title = shelf.title.ifBlank { str.forYou },
                    entries = shelf.entries,
                    chevron = true,
                    playingTrackId = playingTrackId,
                    isPlaying = isPlaying,
                )
            }
        }
    }
}

/* ---------------------------------------------------------------- hero rail -- */

/**
 * Convx's Top Picks rail (`figmaRail(hero = true)`): one 22/28 bold header 4dp above a row of
 * tall cards. The header owns the 16dp gutter, cards keep their size and peek off the edge.
 */
@Composable
private fun HomeHeroRail(title: String, entries: List<HomeEntry>) {
    if (entries.isEmpty()) return
    val rowState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .pressable {
                    scope.launch {
                        val target = (rowState.firstVisibleItemIndex + 1).coerceAtMost(entries.lastIndex)
                        rowState.animateScrollToItem(target)
                    }
                }
                .padding(start = HeroGutter, end = HeroGutter, bottom = 4.dp),
        ) {
            Text(
                title, color = Tok.Label1, fontSize = 22.sp, lineHeight = 28.sp,
                fontWeight = FontWeight.Bold, letterSpacing = (-0.22).sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Chevron()
        }
        LazyRow(
            state = rowState,
            contentPadding = PaddingValues(horizontal = HeroGutter),
            horizontalArrangement = Arrangement.spacedBy(HeroGap),
        ) {
            itemsIndexed(entries, key = { i, e -> "hero-$i-${e.title}" }) { _, entry ->
                HomeHeroCard(entry)
            }
        }
    }
}

/**
 * `FigmaTopPickCard`: a 242x323 cover, 20dp corners, a 20dp drop shadow, and the artwork
 * re-blurred into an 81dp footer so centred white text always has something to sit on.
 */
@Composable
private fun HomeHeroCard(entry: HomeEntry) {
    val coords = remember { CoordsHolder() }
    Tappable(
        onClick = entry.onClick,
        onLongClick = entry.onLongClick?.let { f -> { f(coords.bounds()) } },
        pressScale = 0.97f,
        description = "${entry.title} — ${entry.subtitle}",
        modifier = Modifier
            .width(HeroWidth)
            .onGloballyPositioned { coords.coords = it },
    ) {
        Box(
            Modifier
                .width(HeroWidth)
                .height(HeroHeight)
                .shadow(
                    elevation = 8.dp,
                    shape = HeroShape,
                    ambientColor = Color.Black.copy(alpha = 0.14f),
                    spotColor = Color.Black.copy(alpha = 0.14f),
                )
                .clip(HeroShape)
                .background(Tok.Fill1),
        ) {
            Artwork(entry.img, Modifier.fillMaxSize(), contentDescription = null)
            HeroFooter(entry)
        }
    }
}

@Composable
private fun BoxScope.HeroFooter(entry: HomeEntry) {
    Box(
        Modifier
            .align(Alignment.BottomStart)
            .fillMaxWidth()
            .height(HeroBand)
            .background(HeroFooterScrim),
    ) {

        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                entry.title, color = Color.White, fontSize = 15.sp, lineHeight = 20.sp,
                fontWeight = FontWeight.SemiBold, letterSpacing = (-0.23).sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            )
            if (entry.subtitle.isNotBlank()) {
                Text(
                    entry.subtitle, color = Color.White, fontSize = 13.sp, lineHeight = 18.sp,
                    letterSpacing = (-0.08).sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                )
            }
            entry.detail?.takeIf { it.isNotBlank() }?.let { detail ->
                Text(
                    detail, color = Color.White, fontSize = 13.sp, lineHeight = 18.sp,
                    letterSpacing = (-0.08).sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/* ------------------------------------------------------------ section header -- */

/** Convx's `NavigationTitle` chevron: a heavy 9x15 stroke level with the title's cap height. */
@Composable
private fun Chevron() {
    val chevronColor = Tok.Label2
    Canvas(Modifier.padding(start = 6.dp, top = 1.dp).size(width = 9.dp, height = 15.dp)) {
        val stroke = 2.6.dp.toPx()
        val inset = stroke / 2
        drawPath(
            Path().apply {
                moveTo(inset, inset)
                lineTo(size.width - inset, size.height / 2)
                lineTo(inset, size.height - inset)
            },
            color = chevronColor,
            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

/**
 * Section header on Convx's rhythm: 14dp above, 6dp below (plus the list's 10dp item
 * spacing), 22sp bold. A chevron marks a section that can page forward; song shelves
 * carry "Putar semua" instead, the way Convx's quick picks do.
 */
@Composable
private fun HomeSectionHeader(
    title: String,
    onChevron: (() -> Unit)? = null,
    onPlayAll: (() -> Unit)? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onChevron != null) Modifier.pressable(onClick = onChevron) else Modifier)
            .padding(start = HomeGutter, end = HomeGutter, top = 14.dp, bottom = 6.dp),
    ) {
        // Convx keeps the chevron tucked against the title, not at the row's right edge.
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(
                title, color = Tok.Label1, fontSize = 22.sp, lineHeight = 28.sp,
                fontWeight = FontWeight.Bold, letterSpacing = (-0.22).sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (onChevron != null) Chevron()
        }
        if (onPlayAll != null) {
            val str = AppStrings.current
            Text(
                str.playAll, color = Tok.Label2, fontSize = 15.sp, lineHeight = 20.sp,
                maxLines = 1, modifier = Modifier.pressable(onClick = onPlayAll),
            )
        }
    }
}

/* ----------------------------------------------------------------- card row -- */

@Composable
private fun HomeCardRow(
    title: String,
    entries: List<HomeEntry>,
    chevron: Boolean,
    playingTrackId: String?,
    isPlaying: Boolean,
) {
    if (entries.isEmpty()) return
    val rowState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxWidth()) {
        HomeSectionHeader(
            title,
            onChevron = if (chevron) {
                {
                    scope.launch {
                        val target = (rowState.firstVisibleItemIndex + 3).coerceAtMost(entries.lastIndex)
                        rowState.animateScrollToItem(target)
                    }
                }
            } else null,
        )
        Spacer(Modifier.height(10.dp))
        LazyRow(
            state = rowState,
            contentPadding = PaddingValues(horizontal = HomeGutter),
            horizontalArrangement = Arrangement.spacedBy(HomeCardGap),
        ) {
            itemsIndexed(entries, key = { i, e -> "$i-${e.title}" }) { _, entry ->
                val isCurrent = entry.track != null && playingTrackId == entry.track.videoId
                HomeShelfCard(
                    entry,
                    isCurrent = isCurrent,
                    isPlaying = isCurrent && isPlaying,
                )
            }
        }
    }
}

@Composable
private fun HomeShelfCard(entry: HomeEntry, isCurrent: Boolean, isPlaying: Boolean) {
    val coords = remember { CoordsHolder() }
    Tappable(
        onClick = entry.onClick,
        onLongClick = entry.onLongClick?.let { f -> { f(coords.bounds()) } },
        pressScale = 0.97f,
        description = entry.title,
        modifier = Modifier
            .width(HomeCardWidth)
            .onGloballyPositioned { coords.coords = it },
    ) {
        Column {
            Box(
                Modifier
                    .size(HomeCardWidth)
                    .clip(HomeCardShape)
                    .background(Tok.Fill1)
                    .border(0.25.dp, Color.Black.copy(alpha = 0.1f), HomeCardShape),
            ) {
                Artwork(entry.img, Modifier.fillMaxSize(), contentDescription = null)
                if (isCurrent) {
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
                        if (isPlaying) Eq(true) else Icon(MIcons.Play, null, tint = Color.White, modifier = Modifier.size(26.dp))
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                entry.title, color = Tok.Label1, fontSize = 15.sp, lineHeight = 20.sp,
                fontWeight = FontWeight.Normal, letterSpacing = (-0.23).sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                textAlign = if (entry.centered) TextAlign.Center else TextAlign.Start,
                modifier = Modifier.fillMaxWidth(),
            )
            if (entry.subtitle.isNotBlank()) {
                Text(
                    entry.subtitle, color = Tok.Label2, fontSize = 15.sp, lineHeight = 20.sp,
                    letterSpacing = (-0.23).sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    textAlign = if (entry.centered) TextAlign.Center else TextAlign.Start,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/* ------------------------------------------------------------ list columns -- */

@Composable
private fun HomeListColumns(
    title: String,
    entries: List<HomeEntry>,
    onPlayAll: (() -> Unit)?,
) {
    if (entries.isEmpty()) return
    val rows = remember(entries) { entries.chunked(HomeListRows) }
    val listState = rememberLazyListState()

    Column(Modifier.fillMaxWidth()) {
        HomeSectionHeader(title, onPlayAll = onPlayAll)
        Spacer(Modifier.height(10.dp))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // Same arithmetic as Convx: the next column's 14dp gap plus 14dp of itself
            // show past the right edge, and a column is a full page minus gutter/peek.
            val columnWidth = maxWidth - HomeGutter - HomeListPeek
            LazyRow(
                state = listState,
                flingBehavior = rememberSnapFlingBehavior(listState),
                contentPadding = PaddingValues(horizontal = HomeGutter),
                horizontalArrangement = Arrangement.spacedBy(HomeCardGap),
            ) {
                itemsIndexed(rows, key = { i, _ -> i }) { _, column ->
                    Column(Modifier.width(columnWidth)) {
                        column.forEach { entry -> HomeListRow(entry) }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeListRow(entry: HomeEntry) {
    val coords = remember { CoordsHolder() }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { coords.coords = it }
            .pressable(
                onClick = entry.onClick,
                onLongClick = entry.onLongClick?.let { f -> { f(coords.bounds()) } },
                pressScale = 0.985f,
            )
            .padding(vertical = 5.dp),
    ) {
        Box(Modifier.size(HomeListArt).clip(RoundedCornerShape(8.dp)).background(Tok.Fill1)) {
            Artwork(entry.img, Modifier.fillMaxSize(), contentDescription = null)
            Box(Modifier.fillMaxSize().border(0.25.dp, Color.Black.copy(alpha = 0.1f), RoundedCornerShape(8.dp)))
        }
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(
                entry.title, color = Tok.Label1, fontSize = 15.sp, lineHeight = 20.sp,
                letterSpacing = (-0.23).sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (entry.subtitle.isNotBlank()) {
                Text(
                    entry.subtitle, color = Tok.Label2, fontSize = 13.sp, lineHeight = 18.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
