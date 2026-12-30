package com.visionmusic.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.core.view.WindowInsetsControllerCompat
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import com.visionmusic.app.ui.theme.ArtworkColorExtractor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.visionmusic.app.data.AppReleaseInfo
import com.visionmusic.app.data.AppUpdater
import com.visionmusic.app.data.BrowsePageDetail
import com.visionmusic.app.data.DownloadStorageMode
import com.visionmusic.app.data.MusicChip
import com.visionmusic.app.data.MusicDownloadManager
import com.visionmusic.app.data.MusicLibraryStore
import com.visionmusic.app.data.UpdateCheckResult
import com.visionmusic.app.data.MusicSearchFilter
import com.visionmusic.app.data.MusicShelf
import com.visionmusic.app.data.MusicShelfItem
import com.visionmusic.app.data.SavedLocalPlaylist
import com.visionmusic.app.data.ShelfItemKind
import com.visionmusic.app.data.ShelfLayout
import com.visionmusic.app.data.YouTubeDeepLink
import com.visionmusic.app.data.YouTubeLinkParser
import com.visionmusic.app.data.YouTubeMusicClient
import com.visionmusic.app.data.YouTubeMusicCookieStore
import com.visionmusic.app.data.isSpeedDialTitle
import com.visionmusic.app.data.withoutRepeatsOf
import com.visionmusic.app.player.MusicPlayerEngine
import com.visionmusic.app.player.MusicPlayerHost
import com.visionmusic.app.ui.components.LocalSheetHazeState
import com.visionmusic.app.ui.components.MorphingMusicNavDock
import com.visionmusic.app.ui.components.MusicContextMenuSheet
import com.visionmusic.app.ui.components.MusicIcons
import com.visionmusic.app.ui.components.ProfileSheet
import com.visionmusic.app.ui.components.SettingsScreen
import com.visionmusic.app.ui.nav.FloatingNavigationItem
import com.visionmusic.app.ui.nav.rememberVisionNavBarScrollState
import com.visionmusic.app.ui.screens.ArtistScreen
import com.visionmusic.app.ui.screens.AutoMixSettingsScreen
import com.visionmusic.app.ui.screens.DownloadsScreen
import com.visionmusic.app.ui.screens.HomeScreen
import com.visionmusic.app.ui.screens.LibraryScreen
import com.visionmusic.app.ui.screens.LocalPlaylist
import com.visionmusic.app.ui.screens.NowPlayingScreen
import com.visionmusic.app.ui.screens.PlayerOptionsSheet
import com.visionmusic.app.ui.screens.PlaylistDetailScreen
import com.visionmusic.app.ui.screens.SearchScreen
import com.visionmusic.app.ui.screens.YouTubeAccountScreen
import com.visionmusic.app.ui.screens.YouTubeMusicLoginScreen
import com.visionmusic.app.ui.theme.VisionMusicTheme
import com.visionmusic.app.ui.theme.VisionThemePreset
import com.visionmusic.app.ui.theme.visionPalette
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

class MainActivity : ComponentActivity() {
    private val pendingDeepLink = mutableStateOf<YouTubeDeepLink?>(null)
    private val pendingOpenNowPlaying = mutableStateOf(false)

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {}

    private fun captureDeepLink(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(com.visionmusic.app.widget.MusicWidgetUpdater.EXTRA_OPEN_NOW_PLAYING, false)) {
            pendingOpenNowPlaying.value = true
            intent.removeExtra(com.visionmusic.app.widget.MusicWidgetUpdater.EXTRA_OPEN_NOW_PLAYING)
        }
        val parsed = when (intent.action) {
            Intent.ACTION_VIEW -> YouTubeLinkParser.parseUri(intent.data)
            Intent.ACTION_SEND -> {
                val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
                    ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
                YouTubeLinkParser.parseFromText(sharedText)
            }
            else -> null
        }
        if (parsed != null) {
            pendingDeepLink.value = parsed
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureDeepLink(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        captureDeepLink(intent)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        setContent {
            MusicLibraryStore.init(applicationContext)
            MusicPlayerEngine.getOrCreatePlayer(applicationContext)
            val themePreset = VisionThemePreset.fromId(MusicPlayerEngine.themePreset)
            VisionMusicTheme(preset = themePreset) {
                VisionMusicRoot(
                    pendingDeepLink = pendingDeepLink.value,
                    onConsumeDeepLink = { pendingDeepLink.value = null },
                    pendingOpenNowPlaying = pendingOpenNowPlaying.value,
                    onConsumeOpenNowPlaying = { pendingOpenNowPlaying.value = false },
                )
            }
        }
    }
}

@Composable
private fun VisionMusicRoot(
    pendingDeepLink: YouTubeDeepLink? = null,
    onConsumeDeepLink: () -> Unit = {},
    pendingOpenNowPlaying: Boolean = false,
    onConsumeOpenNowPlaying: () -> Unit = {},
) {
    val context = LocalContext.current
    val palette = MaterialTheme.visionPalette
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    val playerHost = remember { MusicPlayerHost(context.applicationContext, scope) }
    DisposableEffect(playerHost) { onDispose { playerHost.dispose() } }

    LaunchedEffect(playerHost.currentSong?.id, playerHost.isPlaying) {
        if (playerHost.currentSong == null) return@LaunchedEffect
        playerHost.refreshProgress()
        while (playerHost.isPlaying) {
            delay(250L)
            playerHost.refreshProgress()
        }
    }

    var activeTab by remember { mutableIntStateOf(0) } // 0=Home, 1=Search, 2=Library
    var searchFocusTrigger by remember { mutableIntStateOf(0) }
    var showNowPlaying by remember { mutableStateOf(false) }
    var dismissedPlayerByDrag by remember { mutableStateOf(false) }
    var showProfileSheet by remember { mutableStateOf(false) }
    var showSettingsScreen by remember { mutableStateOf(false) }
    var showAutoMixSettings by remember { mutableStateOf(false) }
    var showPlaybackOptionsSheet by remember { mutableStateOf(false) }
    var showAccountScreen by remember { mutableStateOf(false) }
    var showYtLogin by remember { mutableStateOf(false) }
    val isNowPlayingDark = showNowPlaying && playerHost.currentSong != null
    val useDarkSystemIcons = palette.isLight && !isNowPlayingDark && !showYtLogin
    SideEffect {
        val window = (view.context as? android.app.Activity)?.window ?: return@SideEffect
        val controller = WindowInsetsControllerCompat(window, view)
        controller.isAppearanceLightStatusBars = useDarkSystemIcons
        controller.isAppearanceLightNavigationBars = useDarkSystemIcons
    }
    LaunchedEffect(view, showNowPlaying, playerHost.isPlaying, playerHost.currentSong?.id) {
        if (!showNowPlaying || !playerHost.isPlaying || playerHost.currentSong == null) {
            view.keepScreenOn = false
            (view.context as? android.app.Activity)?.window?.clearFlags(
                android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            )
        }
    }
    var availableUpdate by remember { mutableStateOf<AppReleaseInfo?>(null) }
    var updateDownloadProgress by remember { mutableStateOf<Float?>(null) }
    var updateDownloadError by remember { mutableStateOf<String?>(null) }
    var isRefreshingProfile by remember { mutableStateOf(false) }
    val ytConnected by YouTubeMusicCookieStore.isConnected.collectAsState()
    val ytProfile by YouTubeMusicCookieStore.accountProfile.collectAsState()
    val ytAccountName = ytProfile?.name
    val downloadedTracks by MusicDownloadManager.completed.collectAsState()
    val activeDownloadsMap by MusicDownloadManager.active.collectAsState()
    val activeDownloads = remember(activeDownloadsMap) { activeDownloadsMap.values.toList() }
    var localPlaylists by remember {
        MusicLibraryStore.init(context.applicationContext)
        mutableStateOf(
            MusicLibraryStore.loadPlaylists().map { saved ->
                LocalPlaylist(id = saved.id, name = saved.name, tracks = saved.tracks)
            },
        )
    }
    LaunchedEffect(localPlaylists) {
        MusicLibraryStore.savePlaylists(
            localPlaylists.map { pl ->
                SavedLocalPlaylist(id = pl.id, name = pl.name, tracks = pl.tracks)
            },
        )
    }

    // Signed-in YouTube Music Liked songs (`VLLM`) + saved playlists (`FEmusic_liked_playlists`)
    var ytLikedSongs by remember { mutableStateOf<List<com.visionmusic.app.data.SongItem>>(emptyList()) }
    var ytSavedPlaylists by remember { mutableStateOf<List<MusicShelfItem>>(emptyList()) }
    var ytLikedContinuation by remember { mutableStateOf<String?>(null) }
    var ytLikedTotalCount by remember { mutableStateOf<Int?>(null) }
    var ytLikedArt by remember { mutableStateOf("") }
    var ytLikedLoading by remember { mutableStateOf(false) }
    var ytLikedLoadingMore by remember { mutableStateOf(false) }

    DisposableEffect(playerHost) {
        playerHost.setOnRemoteLikeChanged { videoId, song, nowLiked ->
            if (!YouTubeMusicCookieStore.isConnected.value) return@setOnRemoteLikeChanged
            if (nowLiked) {
                if (song != null && ytLikedSongs.none { it.id == videoId }) {
                    ytLikedSongs = listOf(song) + ytLikedSongs
                    ytLikedTotalCount = (ytLikedTotalCount ?: (ytLikedSongs.size - 1)) + 1
                }
            } else {
                val existed = ytLikedSongs.any { it.id == videoId }
                ytLikedSongs = ytLikedSongs.filterNot { it.id == videoId }
                if (existed) {
                    ytLikedTotalCount = ((ytLikedTotalCount ?: 1) - 1).coerceAtLeast(0)
                }
            }
        }
        onDispose { playerHost.setOnRemoteLikeChanged(null) }
    }
    var activeLocalPlaylist by remember { mutableStateOf<LocalPlaylist?>(null) }
    var renameTargetPlaylist by remember { mutableStateOf<LocalPlaylist?>(null) }
    var renamePlaylistText by remember { mutableStateOf("") }
    var deleteTargetPlaylist by remember { mutableStateOf<LocalPlaylist?>(null) }
    var activeLibrarySection by remember { mutableStateOf<String?>(null) } // "liked" | "history" | "downloads"

    // ---- Sheets & detail screen state ----
    var menuItem by remember { mutableStateOf<MusicShelfItem?>(null) }
    var menuFromPlaylistId by remember { mutableStateOf<String?>(null) }
    var detailTarget by remember { mutableStateOf<MusicShelfItem?>(null) }
    var detailData by remember { mutableStateOf<BrowsePageDetail?>(null) }
    var detailLoading by remember { mutableStateOf(false) }

    val hazeState = remember { HazeState() }
    val navBarScrollState = rememberVisionNavBarScrollState()
    val homeListState = rememberLazyListState()

    fun selectTab(index: Int) {
        if (index == 0 && activeTab == 0) {
            scope.launch { homeListState.animateScrollToItem(0) }
        }
        // Smart one-handed Search:
        // 1st tap opens Search cleanly; re-tapping Search while already on Search opens the keyboard.
        if (index == 1 && activeTab == 1 && detailTarget == null && activeLocalPlaylist == null && activeLibrarySection == null) {
            searchFocusTrigger += 1
        }
        detailTarget = null
        detailData = null
        activeLocalPlaylist = null
        activeLibrarySection = null
        activeTab = index
        navBarScrollState.expand()
    }

    // ---- Main Home state (BitChord architecture) ----
    var pinnedSpeedDial by remember { mutableStateOf(MusicLibraryStore.loadPinnedSpeedDialItems()) }
    val pinnedSpeedDialIds = remember(pinnedSpeedDial) { pinnedSpeedDial.mapTo(HashSet()) { it.id } }
    var ytSpeedDialPool by remember { mutableStateOf<List<MusicShelfItem>>(emptyList()) }
    var homeChips by remember { mutableStateOf<List<MusicChip>>(emptyList()) }
    var homeShelves by remember { mutableStateOf<List<MusicShelf>>(emptyList()) }
    var homeContinuation by remember { mutableStateOf<String?>(null) }
    var isLoadingHome by remember { mutableStateOf(true) }
    var isRefreshingHome by remember { mutableStateOf(false) }
    var homeLoadingMore by remember { mutableStateOf(false) }
    var homeError by remember { mutableStateOf<String?>(null) }
    val homeSeenTitles = remember { HashSet<String>() }

    // ---- Selected chip feed state ----
    var selectedChip by remember { mutableStateOf<MusicChip?>(null) }
    var chipShelves by remember { mutableStateOf<List<MusicShelf>>(emptyList()) }
    var chipContinuation by remember { mutableStateOf<String?>(null) }
    var isLoadingChip by remember { mutableStateOf(false) }
    var chipLoadingMore by remember { mutableStateOf(false) }
    var chipError by remember { mutableStateOf<String?>(null) }
    val chipSeenTitles = remember { HashSet<String>() }
    var chipJob by remember { mutableStateOf<Job?>(null) }

    fun openDetail(item: MusicShelfItem) {
        val bid = item.browseId ?: item.id
        detailTarget = item
        detailData = null
        detailLoading = true
        navBarScrollState.expand()
        scope.launch {
            val loaded = YouTubeMusicClient.fetchBrowsePage(
                browseId = bid,
                fallbackTitle = item.title,
                fallbackSubtitle = item.subtitle,
                fallbackArt = item.artworkUrl,
            )
            if (detailTarget?.id == item.id) {
                detailData = loaded
                detailLoading = false
            }
        }
    }

    /** Smart Go-to-Artist: uses inline `UC...` ID instantly when present, else searches artist cleanly. */
    fun openArtistFor(rawArtistText: String, artistBrowseId: String? = null) {
        val primaryName = YouTubeMusicClient.extractPrimaryArtistName(rawArtistText).ifBlank { rawArtistText.trim() }
        if (primaryName.isBlank() && artistBrowseId.isNullOrBlank()) return
        dismissedPlayerByDrag = false
        showNowPlaying = false
        navBarScrollState.expand()
        if (!artistBrowseId.isNullOrBlank() && artistBrowseId.startsWith("UC")) {
            openDetail(
                MusicShelfItem(
                    id = artistBrowseId,
                    title = primaryName,
                    subtitle = "Artist",
                    kind = ShelfItemKind.ARTIST,
                    browseId = artistBrowseId,
                ),
            )
            return
        }
        val placeholderId = "pending_artist_${primaryName.lowercase(Locale.ROOT)}"
        detailTarget = MusicShelfItem(
            id = placeholderId,
            title = primaryName,
            subtitle = "Artist",
            kind = ShelfItemKind.ARTIST,
            browseId = placeholderId,
        )
        detailData = null
        detailLoading = true
        scope.launch {
            val found = YouTubeMusicClient.findArtistItem(rawArtistText)
            if (detailTarget?.id != placeholderId) return@launch
            if (found != null) {
                val bid = found.browseId ?: found.id
                // Keep `id = placeholderId` so AnimatedContent stays on the SAME screen
                // instead of triggering a second slide-in transition when real data lands!
                val resolvedTarget = found.copy(id = placeholderId, browseId = bid)
                detailTarget = resolvedTarget
                val loaded = YouTubeMusicClient.fetchBrowsePage(
                    browseId = bid,
                    fallbackTitle = found.title,
                    fallbackSubtitle = found.subtitle,
                    fallbackArt = found.artworkUrl,
                )
                if (detailTarget?.id == placeholderId) {
                    detailData = loaded
                    detailLoading = false
                }
            } else {
                detailLoading = false
            }
        }
    }

    fun promoteSpeedDial(raw: List<MusicShelf>, updateYtPool: Boolean = false): List<MusicShelf> {
        if (raw.isEmpty()) return raw
        val existingIdx = raw.indexOfFirst { isSpeedDialTitle(it.title) && it.items.isNotEmpty() }
        val leadSource = if (existingIdx >= 0) raw[existingIdx] else raw.first()
        val remaining = if (existingIdx >= 0) raw.filterIndexed { i, _ -> i != existingIdx } else raw.drop(1)
        if (existingIdx < 0 && leadSource.items.size < 6) return raw

        val ytBase = if (updateYtPool || ytSpeedDialPool.isEmpty()) {
            leadSource.items.also { ytSpeedDialPool = it }
        } else {
            ytSpeedDialPool
        }

        // 1. User-pinned Speed Dial items ALWAYS come first in your exact order.
        // 2. Remaining slots fill strictly from YouTube Music's Speed Dial / Quick Picks pool.
        val seenIds = HashSet<String>()
        val collected = mutableListOf<MusicShelfItem>()
        pinnedSpeedDial.forEach { pinned ->
            if (seenIds.add(pinned.id)) {
                collected.add(pinned)
            }
        }
        ytBase.forEach { if (seenIds.add(it.id)) collected.add(it) }
        if (collected.size < 27) {
            for (shelf in remaining) {
                for (item in shelf.items) {
                    if (collected.size >= 27) break
                    if (seenIds.add(item.id)) collected.add(item)
                }
                if (collected.size >= 27) break
            }
        }
        val lead = leadSource.copy(
            title = "Speed dial",
            layout = ShelfLayout.SPEED_DIAL,
            items = collected.take(27),
        )
        return listOf(lead) + remaining
    }

    fun loadHome(refreshing: Boolean = false) {
        scope.launch {
            if (refreshing) isRefreshingHome = true else if (homeShelves.isEmpty()) isLoadingHome = true
            homeError = null

            val homePage = YouTubeMusicClient.fetchHomePage()
            if (homePage != null) {
                if (homePage.chips.isNotEmpty()) {
                    homeChips = homePage.chips
                } else if (homeChips.isEmpty()) {
                    homeChips = YouTubeMusicClient.defaultChips
                }
                homeContinuation = homePage.continuation
                val freshSeen = HashSet<String>()
                val dedupedCore = homePage.shelves
                    .withoutRepeatsOf(emptyList())
                    .filter { freshSeen.add(it.title.lowercase(Locale.ROOT)) }
                if (dedupedCore.isNotEmpty() || !refreshing) {
                    homeSeenTitles.clear()
                    homeSeenTitles.addAll(freshSeen)
                    homeShelves = promoteSpeedDial(dedupedCore, updateYtPool = true)
                }
            } else if (homeShelves.isEmpty()) {
                homeError = "Couldn't load music"
            }

            isLoadingHome = false

            // Load BitChord's supplementary feeds (`FEmusic_new_releases`, `FEmusic_explore`) in parallel
            val supplements = YouTubeMusicClient.HOME_SUPPLEMENT_BROWSE_IDS.map { id ->
                async { YouTubeMusicClient.fetchHomeSupplement(id) }
            }
            for (deferred in supplements) {
                val extra = deferred.await()
                if (extra.isEmpty()) continue
                val added = extra
                    .withoutRepeatsOf(homeShelves)
                    .filter { homeSeenTitles.add(it.title.lowercase(Locale.ROOT)) }
                if (added.isNotEmpty()) {
                    homeShelves = promoteSpeedDial(homeShelves + added)
                }
            }
            isRefreshingHome = false
        }
    }

    fun loadMoreHome() {
        val token = homeContinuation ?: return
        if (homeLoadingMore) return
        homeLoadingMore = true
        scope.launch {
            val next = YouTubeMusicClient.fetchHomeContinuation(token)
            if (next != null) {
                val added = next.shelves
                    .withoutRepeatsOf(homeShelves)
                    .filter { homeSeenTitles.add(it.title.lowercase(Locale.ROOT)) }
                // Stop paging if continuation looped back with nothing new (matches BitChord).
                homeContinuation = next.continuation.takeIf { added.isNotEmpty() }
                if (added.isNotEmpty()) {
                    homeShelves = homeShelves + added
                }
            } else {
                homeContinuation = null
            }
            homeLoadingMore = false
        }
    }

    fun selectHomeChip(chip: MusicChip?, keepShown: Boolean = false) {
        chipJob?.cancel()
        if (chip == null) {
            selectedChip = null
            chipShelves = emptyList()
            chipContinuation = null
            chipSeenTitles.clear()
            chipError = null
            isLoadingChip = false
            chipLoadingMore = false
            scope.launch { homeListState.scrollToItem(0) }
            return
        }
        selectedChip = chip
        if (!keepShown) {
            chipShelves = emptyList()
            chipContinuation = null
            chipSeenTitles.clear()
            chipError = null
            isLoadingChip = true
            chipLoadingMore = false
            scope.launch { homeListState.scrollToItem(0) }
        } else {
            isRefreshingHome = true
        }
        chipJob = scope.launch {
            val params = chip.params
            if (!params.isNullOrBlank()) {
                val page = YouTubeMusicClient.fetchHomePage(params)
                if (selectedChip?.id != chip.id) return@launch
                if (page != null) {
                    chipSeenTitles.clear()
                    val deduped = page.shelves
                        .withoutRepeatsOf(emptyList())
                        .filter { chipSeenTitles.add(it.title.lowercase(Locale.ROOT)) }
                    chipContinuation = page.continuation.takeIf { deduped.isNotEmpty() }
                    if (deduped.isNotEmpty() || !keepShown) chipShelves = deduped
                    chipError = null
                } else if (!keepShown || chipShelves.isEmpty()) {
                    chipError = "Couldn't load ${chip.title}"
                }
            } else {
                // Fallback for chips without native params (e.g. offline fallback chips or custom moods)
                val q = chip.query.ifBlank { chip.title }
                val songs = YouTubeMusicClient.search(q, MusicSearchFilter.SONGS)
                    .filter { it.kind == ShelfItemKind.SONG }
                val playlists = YouTubeMusicClient.search(q, MusicSearchFilter.PLAYLISTS)
                if (selectedChip?.id != chip.id) return@launch
                chipShelves = buildList {
                    if (songs.isNotEmpty()) {
                        add(MusicShelf("chip_songs_${chip.id}", "${chip.title} picks", layout = ShelfLayout.TRACK_LIST, items = songs.take(16)))
                    }
                    if (playlists.isNotEmpty()) {
                        add(MusicShelf("chip_pl_${chip.id}", "${chip.title} playlists", layout = ShelfLayout.CARDS, items = playlists.take(12)))
                    }
                }
                chipContinuation = null
            }
            isLoadingChip = false
            isRefreshingHome = false
        }
    }

    fun loadMoreHomeChip() {
        val chip = selectedChip ?: return
        val token = chipContinuation ?: return
        if (chipLoadingMore) return
        chipLoadingMore = true
        chipJob = scope.launch {
            try {
                val next = YouTubeMusicClient.fetchHomeContinuation(token)
                if (selectedChip?.id != chip.id) return@launch
                if (next != null) {
                    val added = next.shelves
                        .withoutRepeatsOf(chipShelves)
                        .filter { chipSeenTitles.add(it.title.lowercase(Locale.ROOT)) }
                    chipContinuation = next.continuation.takeIf { added.isNotEmpty() }
                    if (added.isNotEmpty()) chipShelves = chipShelves + added
                } else {
                    chipContinuation = null
                }
            } finally {
                if (selectedChip?.id == chip.id) chipLoadingMore = false
            }
        }
    }

    fun clearYtLiked() {
        ytLikedSongs = emptyList()
        ytSavedPlaylists = emptyList()
        ytLikedContinuation = null
        ytLikedTotalCount = null
        ytLikedArt = ""
        ytLikedLoading = false
        ytLikedLoadingMore = false
        playerHost.setRemoteLikedIds(emptySet())
    }

    fun loadYtLikedFirstPage() {
        if (!YouTubeMusicCookieStore.isConnected.value) {
            clearYtLiked()
            return
        }
        scope.launch {
            ytLikedLoading = ytLikedSongs.isEmpty()
            val page = YouTubeMusicClient.fetchLikedMusicPage(continuation = null)
            if (page != null) {
                ytLikedSongs = page.tracks
                ytLikedContinuation = page.continuation
                ytLikedTotalCount = page.totalCount ?: page.tracks.size
                if (page.artworkUrl.isNotBlank()) ytLikedArt = page.artworkUrl
                playerHost.setRemoteLikedIds(page.tracks.map { it.id }.toSet())
            }
            ytLikedLoading = false
        }
        scope.launch {
            ytSavedPlaylists = YouTubeMusicClient.fetchSavedPlaylists()
        }
    }

    fun loadMoreYtLiked() {
        val token = ytLikedContinuation ?: return
        if (ytLikedLoadingMore || !YouTubeMusicCookieStore.isConnected.value) return
        ytLikedLoadingMore = true
        scope.launch {
            try {
                val page = YouTubeMusicClient.fetchLikedMusicPage(continuation = token)
                if (page != null) {
                    val existing = ytLikedSongs.map { it.id }.toSet()
                    val added = page.tracks.filterNot { it.id in existing }
                    ytLikedContinuation = page.continuation.takeIf { added.isNotEmpty() }
                    if (added.isNotEmpty()) {
                        ytLikedSongs = ytLikedSongs + added
                        playerHost.setRemoteLikedIds(ytLikedSongs.map { it.id }.toSet())
                    }
                } else {
                    ytLikedContinuation = null
                }
            } finally {
                ytLikedLoadingMore = false
            }
        }
    }

    LaunchedEffect(Unit) {
        loadHome()
        launch {
            val check = AppUpdater.checkForUpdate()
            if (check is UpdateCheckResult.Available) {
                availableUpdate = check.release
            }
        }
        if (YouTubeMusicCookieStore.isConnected.value) {
            launch {
                YouTubeMusicClient.fetchAccountProfile()?.let {
                    YouTubeMusicCookieStore.setAccountProfile(it)
                }
            }
            loadYtLikedFirstPage()
        }
    }

    // Wake-up recovery: evict stale Doze sockets and auto-retry Home if it failed while sleeping.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                YouTubeMusicClient.evictIdleConnections()
                if (homeShelves.isEmpty() && homeError != null && !isLoadingHome) {
                    loadHome()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Proactively prefetch fullscreen 1200px artwork & blurred backdrop whenever the active track changes.
    LaunchedEffect(playerHost.currentSong?.id, playerHost.currentSong?.artworkUrl) {
        val art = playerHost.currentSong?.artworkUrl?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        val heroUrl = YouTubeMusicClient.upscaleHeroArt(art, isArtist = false)
        val appCtx = context.applicationContext
        val loader = SingletonImageLoader.get(appCtx)
        loader.enqueue(ImageRequest.Builder(appCtx).data(art).build())
        if (heroUrl.isNotBlank() && heroUrl != art) {
            loader.enqueue(ImageRequest.Builder(appCtx).data(heroUrl).build())
        }
        ArtworkColorExtractor.loadBlurredBackdrop(appCtx, heroUrl)
    }

    var deepLinkJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(pendingOpenNowPlaying) {
        if (!pendingOpenNowPlaying) return@LaunchedEffect
        onConsumeOpenNowPlaying()
        if (playerHost.currentSong != null) {
            showSettingsScreen = false
            showAutoMixSettings = false
            showPlaybackOptionsSheet = false
            showAccountScreen = false
            showYtLogin = false
            showProfileSheet = false
            menuItem = null
            menuFromPlaylistId = null
            dismissedPlayerByDrag = false
            showNowPlaying = true
        }
    }

    LaunchedEffect(pendingDeepLink) {
        val link = pendingDeepLink ?: return@LaunchedEffect
        // Consume immediately, then run async work on `scope` (NOT inside LaunchedEffect)
        // so clearing `pendingDeepLink` never cancels metadata fetching or playback!
        onConsumeDeepLink()
        deepLinkJob?.cancel()
        showSettingsScreen = false
        showAutoMixSettings = false
        showPlaybackOptionsSheet = false
        showAccountScreen = false
        showYtLogin = false
        showProfileSheet = false
        menuItem = null
        menuFromPlaylistId = null
        when (link) {
            is YouTubeDeepLink.Song -> {
                deepLinkJob = scope.launch {
                    val meta = YouTubeMusicClient.fetchSongMetadata(link.videoId)
                        ?: com.visionmusic.app.data.SongItem(
                            id = link.videoId,
                            title = "Shared track",
                            artist = "YouTube Music",
                            isVideo = true,
                        )
                    playerHost.playRadio(meta)
                    dismissedPlayerByDrag = false
                    showNowPlaying = true
                }
            }
            is YouTubeDeepLink.Playlist -> {
                showNowPlaying = false
                openDetail(
                    MusicShelfItem(
                        id = link.browseId,
                        title = "Playlist",
                        subtitle = "YouTube Music",
                        kind = ShelfItemKind.PLAYLIST,
                        browseId = link.browseId,
                    ),
                )
            }
            is YouTubeDeepLink.Album -> {
                showNowPlaying = false
                openDetail(
                    MusicShelfItem(
                        id = link.browseId,
                        title = "Album",
                        subtitle = "YouTube Music",
                        kind = ShelfItemKind.ALBUM,
                        browseId = link.browseId,
                    ),
                )
            }
            is YouTubeDeepLink.Artist -> {
                showNowPlaying = false
                openDetail(
                    MusicShelfItem(
                        id = link.browseId,
                        title = "Artist",
                        subtitle = "Artist",
                        kind = ShelfItemKind.ARTIST,
                        browseId = link.browseId,
                    ),
                )
            }
        }
    }

    val bottomContentPadding = if (playerHost.currentSong != null) 160.dp else 98.dp
    val activeShelves = if (selectedChip != null) chipShelves else homeShelves
    val activeLoading = if (selectedChip != null) isLoadingChip else isLoadingHome
    val activeLoadingMore = if (selectedChip != null) chipLoadingMore else homeLoadingMore
    val activeError = if (selectedChip != null) chipError else homeError

    val screenEasing = remember { CubicBezierEasing(0.32f, 0.72f, 0f, 1f) }
    // Single HazeState for the floating glass navbar and modal sheets behind main tabs/detail screens.
    // While NowPlayingScreen is open, pass null so sheets don't flash blurred Home pixels over album art.
    CompositionLocalProvider(LocalSheetHazeState provides (if (showNowPlaying) null else hazeState)) {
    Box(modifier = Modifier.fillMaxSize().background(palette.background)) {
        // Content layer blurred by the liquid-glass FloatingNavigationBar and tracked for scroll collapse
        Box(
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(navBarScrollState.nestedScrollConnection)
                .hazeSource(state = hazeState),
        ) {
            AnimatedContent(
                targetState = activeTab,
                transitionSpec = {
                    val forward = targetState >= initialState
                    val enter = slideInHorizontally(tween(260, easing = screenEasing)) { w ->
                        if (forward) w / 16 else -w / 16
                    } + fadeIn(tween(220))
                    val exit = slideOutHorizontally(tween(220, easing = screenEasing)) { w ->
                        if (forward) -w / 16 else w / 16
                    } + fadeOut(tween(170))
                    enter togetherWith exit
                },
                label = "tab_transition",
            ) { tab ->
                when (tab) {
                    0 -> HomeScreen(
                        shelves = activeShelves,
                        chips = homeChips,
                        selectedChip = selectedChip,
                        listState = homeListState,
                        isLoading = activeLoading,
                        isRefreshing = isRefreshingHome,
                        loadingMore = activeLoadingMore,
                        errorMessage = activeError,
                        currentSong = playerHost.currentSong,
                        isPlaying = playerHost.isPlaying,
                        pinnedIds = pinnedSpeedDialIds,
                        bottomPadding = bottomContentPadding,
                        onChipSelect = { selectHomeChip(it) },
                        onMoodClick = { mood ->
                            // Prefer matching real native FEmusic_home chip when available!
                            val matchedChip = homeChips.firstOrNull {
                                it.title.equals(mood.title, ignoreCase = true)
                            } ?: MusicChip(mood.id, mood.title, mood.query)
                            selectHomeChip(matchedChip)
                        },
                        onItemClick = { item, _ ->
                            if (item.kind == ShelfItemKind.SONG) {
                                playerHost.playRadio(item.toSong())
                            } else {
                                openDetail(item)
                            }
                        },
                        onItemMenu = { item, _ -> menuItem = item },
                        onLoadMore = if (selectedChip != null) ::loadMoreHomeChip else ::loadMoreHome,
                        onRefresh = {
                            if (selectedChip != null) {
                                selectHomeChip(selectedChip, keepShown = true)
                            } else {
                                loadHome(refreshing = true)
                            }
                        },
                        onRetry = {
                            if (selectedChip != null) selectHomeChip(selectedChip) else loadHome()
                        },
                        onSettingsClick = { showProfileSheet = true },
                        accountAvatarUrl = if (ytConnected) ytProfile?.avatarUrl else null,
                        showAmbientGlow = playerHost.showHomeGlow,
                    )

                    1 -> SearchScreen(
                        bottomPadding = bottomContentPadding,
                        focusRequestNonce = searchFocusTrigger,
                        onPlaySong = { song, q -> playerHost.playSong(song, q) },
                        onOpenItem = { item -> openDetail(item) },
                        onItemMenu = { item ->
                            menuFromPlaylistId = null
                            menuItem = item
                        },
                    )

                    2 -> LibraryScreen(
                        likedSongs = playerHost.likedSongs,
                        recentHistory = playerHost.recentHistory,
                        playlists = localPlaylists,
                        currentSong = playerHost.currentSong,
                        isPlaying = playerHost.isPlaying,
                        bottomPadding = bottomContentPadding,
                        onPlaySong = { song, q -> playerHost.playSong(song, q) },
                        onOpenLiked = {
                            activeLibrarySection = "liked"
                            navBarScrollState.expand()
                        },
                        onOpenHistory = {
                            activeLibrarySection = "history"
                            navBarScrollState.expand()
                        },
                        onOpenDownloads = {
                            activeLibrarySection = "downloads"
                            navBarScrollState.expand()
                        },
                        onOpenPlaylist = { pl ->
                            activeLocalPlaylist = pl
                            navBarScrollState.expand()
                        },
                        onCreatePlaylist = { name ->
                            localPlaylists = localPlaylists + LocalPlaylist(
                                id = "pl_${System.currentTimeMillis()}",
                                name = name,
                            )
                        },
                        onEditPlaylist = { pl ->
                            renamePlaylistText = pl.name
                            renameTargetPlaylist = pl
                        },
                        onDeletePlaylist = { pl ->
                            deleteTargetPlaylist = pl
                        },
                        onOpenProfile = { showProfileSheet = true },
                        ytSavedPlaylists = if (ytConnected) ytSavedPlaylists else emptyList(),
                        onOpenRemotePlaylist = { item -> openDetail(item) },
                        likedCountOverride = if (ytConnected) {
                            ytLikedTotalCount ?: ytLikedSongs.size.takeIf { it > 0 }
                        } else null,
                        downloadedCount = downloadedTracks.size,
                        activeDownloadCount = activeDownloads.count { it.error == null },
                        accountAvatarUrl = if (ytConnected) ytProfile?.avatarUrl else null,
                    )
                }
            }

            // Dedicated cinematic Playlist / Album / Artist / Liked / History / Downloads screen
            val remoteDetail = detailTarget
            val localDetail = activeLocalPlaylist?.let { pl ->
                localPlaylists.firstOrNull { it.id == pl.id } ?: pl
            }
            val detailRoute: Any? = remoteDetail ?: localDetail ?: activeLibrarySection
            AnimatedContent(
                targetState = detailRoute,
                contentKey = { route ->
                    when (route) {
                        is MusicShelfItem -> "remote_${route.id}"
                        is LocalPlaylist -> "local_${route.id}"
                        is String -> "section_$route"
                        else -> "none"
                    }
                },
                transitionSpec = {
                    val entering = targetState != null
                    if (entering) {
                        (slideInHorizontally(tween(320, easing = screenEasing)) { it / 4 } + fadeIn(tween(240))) togetherWith
                            fadeOut(tween(180))
                    } else {
                        fadeIn(tween(180)) togetherWith
                            (slideOutHorizontally(tween(280, easing = screenEasing)) { it / 4 } + fadeOut(tween(200)))
                    }.using(sizeTransform = null)
                },
                label = "detail_transition",
            ) { route ->
                when (route) {
                    is MusicShelfItem -> {
                        val matchData = detailData?.takeIf { it.browseId == (route.browseId ?: route.id) }
                        val isArtistRoute = route.kind == ShelfItemKind.ARTIST ||
                            (route.browseId ?: route.id).startsWith("UC")
                        if (isArtistRoute) {
                            ArtistScreen(
                                artistName = route.title,
                                artworkUrl = route.artworkUrl,
                                detail = matchData,
                                isLoading = detailLoading && matchData == null,
                                currentSong = playerHost.currentSong,
                                isPlaying = playerHost.isPlaying,
                                bottomPadding = bottomContentPadding,
                                onBack = {
                                    detailTarget = null
                                    detailData = null
                                },
                                onPlayTrack = { track, all ->
                                    playerHost.playSong(track, all, isAlbum = route.kind == ShelfItemKind.ALBUM)
                                },
                                onShuffleAll = { all ->
                                    val shuffled = all.shuffled()
                                    if (shuffled.isNotEmpty()) playerHost.playSong(shuffled.first(), shuffled, isAlbum = false)
                                },
                                onStartArtistRadio = { seed -> playerHost.playRadio(seed) },
                                onOpenItem = { child ->
                                    if (child.kind == ShelfItemKind.SONG) {
                                        playerHost.playRadio(child.toSong())
                                    } else {
                                        openDetail(child)
                                    }
                                },
                                onTrackMenu = { trackItem ->
                                    menuFromPlaylistId = null
                                    menuItem = trackItem
                                },
                                onShare = {
                                    val bid = route.browseId ?: route.id
                                    val shareIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(android.content.Intent.EXTRA_TEXT, "${route.title}\nhttps://music.youtube.com/channel/$bid")
                                    }
                                    runCatching {
                                        context.startActivity(android.content.Intent.createChooser(shareIntent, "Share"))
                                    }
                                },
                                onRetry = { openDetail(route) },
                            )
                        } else {
                            PlaylistDetailScreen(
                                title = matchData?.title?.takeIf { it.isNotBlank() } ?: route.title,
                                subtitle = matchData?.subtitle?.takeIf { it.isNotBlank() } ?: route.subtitle,
                                artworkUrl = matchData?.artworkUrl?.takeIf { it.isNotBlank() } ?: route.artworkUrl,
                                tracks = matchData?.tracks.orEmpty(),
                                isLoading = detailLoading && matchData == null,
                                currentSong = playerHost.currentSong,
                                isPlaying = playerHost.isPlaying,
                                bottomPadding = bottomContentPadding,
                                onBack = {
                                    detailTarget = null
                                    detailData = null
                                },
                                onPlayTrack = { track, all ->
                                    playerHost.playSong(track, all, isAlbum = route.kind == ShelfItemKind.ALBUM)
                                },
                                onShuffleAll = { all ->
                                    val shuffled = all.shuffled()
                                    if (shuffled.isNotEmpty()) playerHost.playSong(shuffled.first(), shuffled, isAlbum = false)
                                },
                                onTrackMenu = { trackItem ->
                                    menuFromPlaylistId = null
                                    menuItem = trackItem
                                },
                                onShare = {
                                    val bid = route.browseId ?: route.id
                                    val shareIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(android.content.Intent.EXTRA_TEXT, "${route.title}\nhttps://music.youtube.com/browse/$bid")
                                    }
                                    runCatching {
                                        context.startActivity(android.content.Intent.createChooser(shareIntent, "Share"))
                                    }
                                },
                                onRetry = { openDetail(route) },
                                playlistKey = route.browseId ?: route.id,
                                // Only reverse user-owned saved playlists (YouTube stores them oldest-first),
                                // NOT curated/chart playlists from Home or Search.
                                defaultReversed = ytSavedPlaylists.any {
                                    (it.browseId ?: it.id) == (route.browseId ?: route.id)
                                },
                                showSortToggle = route.kind == ShelfItemKind.PLAYLIST,
                            )
                        }
                    }

                    is LocalPlaylist -> {
                        val livePl = localPlaylists.firstOrNull { it.id == route.id } ?: route
                        PlaylistDetailScreen(
                            title = livePl.name,
                            subtitle = "Playlist",
                            artworkUrl = livePl.tracks.firstOrNull()?.artworkUrl.orEmpty(),
                            tracks = livePl.tracks,
                            isLoading = false,
                            currentSong = playerHost.currentSong,
                            isPlaying = playerHost.isPlaying,
                            bottomPadding = bottomContentPadding,
                            onBack = { activeLocalPlaylist = null },
                            onPlayTrack = { track, all -> playerHost.playSong(track, all) },
                            onShuffleAll = { all ->
                                val shuffled = all.shuffled()
                                if (shuffled.isNotEmpty()) playerHost.playSong(shuffled.first(), shuffled)
                            },
                            onTrackMenu = { trackItem ->
                                menuFromPlaylistId = livePl.id
                                menuItem = trackItem
                            },
                            onShare = {
                                val shareIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(android.content.Intent.EXTRA_TEXT, "${livePl.name} (${livePl.tracks.size} tracks)")
                                }
                                runCatching {
                                    context.startActivity(android.content.Intent.createChooser(shareIntent, "Share"))
                                }
                            },
                            onRetry = {},
                            emptyTitle = "Playlist is empty",
                            emptySubtitle = "Open any song's menu and choose Add to playlist.",
                            showRetry = false,
                            showSortToggle = true,
                            playlistKey = livePl.id,
                            onEditPlaylist = {
                                renamePlaylistText = livePl.name
                                renameTargetPlaylist = livePl
                            },
                            onDeletePlaylist = {
                                deleteTargetPlaylist = livePl
                            },
                        )
                    }

                    "liked" -> {
                        val mergedLiked = remember(playerHost.likedSongs, ytLikedSongs, ytConnected) {
                            if (ytConnected) {
                                (playerHost.likedSongs + ytLikedSongs).distinctBy { it.id }
                            } else {
                                playerHost.likedSongs
                            }
                        }
                        val likedTotal = if (ytConnected) {
                            maxOf(ytLikedTotalCount ?: 0, mergedLiked.size).takeIf { it > 0 }
                        } else null
                        PlaylistDetailScreen(
                            title = "Liked songs",
                            subtitle = if (ytConnected) "YouTube Music" else "Your favourites",
                            artworkUrl = ytLikedArt.ifBlank { mergedLiked.firstOrNull()?.artworkUrl.orEmpty() },
                            tracks = mergedLiked,
                            isLoading = ytConnected && ytLikedLoading && mergedLiked.isEmpty(),
                            currentSong = playerHost.currentSong,
                            isPlaying = playerHost.isPlaying,
                            bottomPadding = bottomContentPadding,
                            onBack = { activeLibrarySection = null },
                            onPlayTrack = { track, all -> playerHost.playSong(track, all) },
                            onShuffleAll = { all ->
                                val shuffled = all.shuffled()
                                if (shuffled.isNotEmpty()) playerHost.playSong(shuffled.first(), shuffled)
                            },
                            onTrackMenu = { trackItem ->
                                menuFromPlaylistId = null
                                menuItem = trackItem
                            },
                            onShare = {
                                val count = likedTotal ?: mergedLiked.size
                                val shareIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(android.content.Intent.EXTRA_TEXT, "Liked songs ($count songs)")
                                }
                                runCatching {
                                    context.startActivity(android.content.Intent.createChooser(shareIntent, "Share"))
                                }
                            },
                            onRetry = { loadYtLikedFirstPage() },
                            heroIcon = MusicIcons.Heart,
                            heroGradient = listOf(Color(0xFF7F1D3A), Color(0xFF1F0A12), Color(0xFF0A0A0D)),
                            emptyTitle = "No liked songs yet",
                            emptySubtitle = "Tap the heart on any song to save it here.",
                            showRetry = ytConnected,
                            totalCountOverride = likedTotal,
                            loadingMore = ytLikedLoadingMore,
                            onLoadMore = if (ytConnected && ytLikedContinuation != null) ::loadMoreYtLiked else null,
                            showSortToggle = true,
                            playlistKey = "liked_songs",
                        )
                    }

                    "history" -> {
                        PlaylistDetailScreen(
                            title = "Recently played",
                            subtitle = "Your listening history",
                            artworkUrl = playerHost.recentHistory.firstOrNull()?.artworkUrl.orEmpty(),
                            tracks = playerHost.recentHistory,
                            isLoading = false,
                            currentSong = playerHost.currentSong,
                            isPlaying = playerHost.isPlaying,
                            bottomPadding = bottomContentPadding,
                            onBack = { activeLibrarySection = null },
                            onPlayTrack = { track, all -> playerHost.playSong(track, all) },
                            onShuffleAll = { all ->
                                val shuffled = all.shuffled()
                                if (shuffled.isNotEmpty()) playerHost.playSong(shuffled.first(), shuffled)
                            },
                            onTrackMenu = { trackItem ->
                                menuFromPlaylistId = null
                                menuItem = trackItem
                            },
                            onShare = {
                                val shareIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(android.content.Intent.EXTRA_TEXT, "Recently played (${playerHost.recentHistory.size} tracks)")
                                }
                                runCatching {
                                    context.startActivity(android.content.Intent.createChooser(shareIntent, "Share"))
                                }
                            },
                            onRetry = {},
                            heroIcon = MusicIcons.Radio,
                            heroGradient = listOf(Color(0xFF1E3A8A), Color(0xFF0F172A), Color(0xFF0A0A0D)),
                            emptyTitle = "Nothing played yet",
                            emptySubtitle = "Songs you play will show up here automatically.",
                            showRetry = false,
                        )
                    }

                    "downloads" -> {
                        DownloadsScreen(
                            completed = downloadedTracks,
                            active = activeDownloads,
                            storageMode = DownloadStorageMode.fromId(playerHost.downloadStorageMode),
                            currentSong = playerHost.currentSong,
                            isPlaying = playerHost.isPlaying,
                            bottomPadding = bottomContentPadding,
                            onBack = { activeLibrarySection = null },
                            onOpenSettings = { showSettingsScreen = true },
                            onPlaySong = { track, all -> playerHost.playSong(track, all) },
                            onShuffleAll = { shuffled ->
                                if (shuffled.isNotEmpty()) playerHost.playSong(shuffled.first(), shuffled)
                            },
                        )
                    }
                }
            }
        }

        // Coordinated liquid-glass dock: always mounted beneath the fullscreen player so it is
        // already in place with zero lag the moment you swipe down or tap Close.
        if (!showSettingsScreen && !showAutoMixSettings && !showAccountScreen && !showYtLogin) MorphingMusicNavDock(
            items = listOf(
                FloatingNavigationItem(
                    label = "Home",
                    icon = MusicIcons.Home,
                    selected = activeTab == 0,
                    onClick = { selectTab(0) },
                ),
                FloatingNavigationItem(
                    label = "Search",
                    icon = MusicIcons.Search,
                    selected = activeTab == 1,
                    onClick = { selectTab(1) },
                ),
                FloatingNavigationItem(
                    label = "Library",
                    icon = MusicIcons.Library,
                    selected = activeTab == 2,
                    onClick = { selectTab(2) },
                ),
            ),
            scrollState = navBarScrollState,
            hazeState = hazeState,
            accentColor = palette.accent,
            song = playerHost.currentSong,
            showMiniPlayer = true,
            isPlaying = playerHost.isPlaying,
            isLoading = playerHost.isLoading,
            positionMsProvider = { playerHost.positionMs },
            durationMs = playerHost.durationMs,
            onTogglePlay = { playerHost.togglePlayback() },
            onNext = { playerHost.skipNext() },
            onOpenNowPlaying = { showNowPlaying = true },
            showVisualizer = playerHost.showMiniPlayerVisualizer,
            visualizerStyle = com.visionmusic.app.player.automix.MiniPlayerVisualizerStyle.fromId(
                playerHost.miniPlayerVisualizerStyle,
            ),
            interactive = !showNowPlaying,
            modifier = Modifier.align(Alignment.BottomCenter),
        )

        // Full-screen Now Playing screen — snappy open/close revealing the already-ready miniplayer
        val playerEnterEasing = remember { CubicBezierEasing(0.22f, 1f, 0.36f, 1f) }
        val playerExitEasing = remember { CubicBezierEasing(0.32f, 0f, 0.67f, 0f) }
        AnimatedVisibility(
            visible = showNowPlaying && playerHost.currentSong != null,
            enter = slideInVertically(tween(260, easing = playerEnterEasing)) { it },
            exit = if (dismissedPlayerByDrag) {
                ExitTransition.None
            } else {
                slideOutVertically(tween(210, easing = playerExitEasing)) { it }
            },
        ) {
            NowPlayingScreen(
                host = playerHost,
                onClose = {
                    dismissedPlayerByDrag = false
                    showNowPlaying = false
                },
                onDragDismiss = {
                    dismissedPlayerByDrag = true
                    showNowPlaying = false
                },
                onOpenSongMenu = { current ->
                    menuFromPlaylistId = null
                    menuItem = MusicShelfItem(
                        id = current.id,
                        title = current.title,
                        subtitle = current.artist,
                        artworkUrl = current.artworkUrl,
                        kind = ShelfItemKind.SONG,
                        durationSec = current.durationSec,
                        isVideo = current.isVideo,
                        artistBrowseId = current.artistBrowseId,
                    )
                },
                onArtistClick = { current ->
                    openArtistFor(current.artist, current.artistBrowseId)
                },
                onSaveQueueAsPlaylist = { tracks ->
                    val name = "Queue · ${tracks.firstOrNull()?.title?.take(18) ?: "Mix"}"
                    localPlaylists = localPlaylists + LocalPlaylist(
                        id = "pl_${System.currentTimeMillis()}",
                        name = name,
                        tracks = tracks.distinctBy { it.id },
                    )
                },
            )
        }

        // Separate Profile bottom sheet (frosted glass)
        if (showProfileSheet) {
            ProfileSheet(
                likedCount = playerHost.likedSongs.size,
                historyCount = playerHost.recentHistory.size,
                playlistCount = localPlaylists.size,
                ytConnected = ytConnected,
                ytAccountName = ytAccountName,
                ytAvatarUrl = ytProfile?.avatarUrl,
                ytHandle = ytProfile?.handle,
                onManageYouTubeAccount = { showAccountScreen = true },
                onDismiss = { showProfileSheet = false },
                onOpenLibrary = { selectTab(2) },
                onOpenSettings = { showSettingsScreen = true },
            )
        }

        // Dedicated full-screen Settings screen (push/pop matching PlaylistDetailScreen)
        AnimatedVisibility(
            visible = showSettingsScreen,
            enter = slideInHorizontally(tween(320, easing = screenEasing)) { it / 4 } + fadeIn(tween(240)),
            exit = slideOutHorizontally(tween(280, easing = screenEasing)) { it / 4 } + fadeOut(tween(200)),
        ) {
            SettingsScreen(
                host = playerHost,
                ytConnected = ytConnected,
                ytAccountName = ytAccountName,
                onOpenAccountScreen = { showAccountScreen = true },
                onOpenAutoMixSettings = { showAutoMixSettings = true },
                onUpdateAvailable = { release ->
                    updateDownloadError = null
                    updateDownloadProgress = null
                    availableUpdate = release
                },
                onRegionChanged = {
                    homeShelves = emptyList()
                    homeChips = emptyList()
                    selectedChip = null
                    chipShelves = emptyList()
                    chipContinuation = null
                    homeContinuation = null
                    homeSeenTitles.clear()
                    loadHome(refreshing = false)
                },
                onBack = { showSettingsScreen = false },
            )
        }

        // Dedicated full-screen AutoMix & Transitions customization screen
        AnimatedVisibility(
            visible = showAutoMixSettings,
            enter = slideInHorizontally(tween(320, easing = screenEasing)) { it / 4 } + fadeIn(tween(240)),
            exit = slideOutHorizontally(tween(280, easing = screenEasing)) { it / 4 } + fadeOut(tween(200)),
        ) {
            AutoMixSettingsScreen(
                host = playerHost,
                onBack = { showAutoMixSettings = false },
            )
        }

        // Dedicated full-screen YouTube Music account management screen
        AnimatedVisibility(
            visible = showAccountScreen,
            enter = slideInHorizontally(tween(320, easing = screenEasing)) { it / 4 } + fadeIn(tween(240)),
            exit = slideOutHorizontally(tween(280, easing = screenEasing)) { it / 4 } + fadeOut(tween(200)),
        ) {
            YouTubeAccountScreen(
                connected = ytConnected,
                profile = ytProfile,
                likedCount = if (ytConnected) ytLikedTotalCount ?: ytLikedSongs.size.takeIf { it > 0 } else null,
                syncHistoryEnabled = playerHost.syncHistoryToYouTube,
                isRefreshingProfile = isRefreshingProfile,
                onBack = { showAccountScreen = false },
                onConnectOrSwitch = { showYtLogin = true },
                onDisconnect = {
                    YouTubeMusicCookieStore.clearSession()
                    clearYtLiked()
                    homeShelves = emptyList()
                    homeChips = emptyList()
                    selectedChip = null
                    loadHome(refreshing = false)
                },
                onRefreshProfile = {
                    scope.launch {
                        isRefreshingProfile = true
                        YouTubeMusicClient.fetchAccountProfile()?.let {
                            YouTubeMusicCookieStore.setAccountProfile(it)
                        }
                        loadYtLikedFirstPage()
                        homeShelves = emptyList()
                        homeChips = emptyList()
                        selectedChip = null
                        loadHome(refreshing = false)
                        isRefreshingProfile = false
                    }
                },
                onToggleSyncHistory = { playerHost.syncHistoryToYouTube = it },
            )
        }

        // Optional secure WebView Google / YouTube Music login overlay
        AnimatedVisibility(
            visible = showYtLogin,
            enter = slideInVertically(tween(320, easing = screenEasing)) { it / 3 } + fadeIn(tween(220)),
            exit = slideOutVertically(tween(260, easing = screenEasing)) { it / 3 } + fadeOut(tween(180)),
        ) {
            YouTubeMusicLoginScreen(
                onConnected = {
                    showYtLogin = false
                    homeShelves = emptyList()
                    homeChips = emptyList()
                    selectedChip = null
                    loadHome(refreshing = false)
                    loadYtLikedFirstPage()
                    scope.launch {
                        YouTubeMusicClient.fetchAccountProfile()?.let {
                            YouTubeMusicCookieStore.setAccountProfile(it)
                        }
                    }
                },
                onClose = { showYtLogin = false },
            )
        }

        // Context-aware in-window frosted-glass menu sheet (instant open/close, zero tap swallowing!)
        var lastMenuItem by remember { mutableStateOf<MusicShelfItem?>(null) }
        if (menuItem != null) lastMenuItem = menuItem
        lastMenuItem?.let { item ->
            val song = item.toSong()
            val isCurrent = playerHost.currentSong?.id == song.id
            val queueIdx = playerHost.queue.indexOfFirst { it.id == song.id }
            val plIdForRemove = menuFromPlaylistId
            MusicContextMenuSheet(
                visible = menuItem != null,
                item = item,
                isLiked = playerHost.isLiked(song.id),
                isCurrentTrack = isCurrent,
                isPinnedToSpeedDial = item.id in pinnedSpeedDialIds,
                isInQueue = queueIdx >= 0,
                isDownloaded = downloadedTracks.any { it.song.id == song.id },
                isDownloading = activeDownloadsMap[song.id]?.let { it.error == null } == true,
                playlists = localPlaylists,
                onDismiss = {
                    menuItem = null
                    menuFromPlaylistId = null
                },
                onPlayNow = {
                    if (item.kind == ShelfItemKind.SONG) {
                        playerHost.playRadio(song)
                    } else {
                        openDetail(item)
                    }
                },
                onPlayNext = { playerHost.playNext(song) },
                onAddToQueue = { playerHost.addToQueue(song) },
                onStartRadio = { playerHost.playRadio(song) },
                onToggleLike = { playerHost.toggleLike(song.id, song) },
                onTogglePinSpeedDial = {
                    val updated = if (item.id in pinnedSpeedDialIds) {
                        pinnedSpeedDial.filterNot { it.id == item.id }
                    } else {
                        (pinnedSpeedDial + item).distinctBy { it.id }.take(26)
                    }
                    pinnedSpeedDial = updated
                    MusicLibraryStore.savePinnedSpeedDialItems(updated)
                    if (homeShelves.isNotEmpty()) {
                        homeShelves = promoteSpeedDial(homeShelves)
                    }
                },
                onDownloadAction = if (item.kind == ShelfItemKind.SONG) {
                    {
                        when {
                            activeDownloadsMap[song.id]?.let { it.error == null } == true ->
                                MusicDownloadManager.cancel(song.id)
                            downloadedTracks.any { it.song.id == song.id } ->
                                MusicDownloadManager.delete(song.id)
                            else -> MusicDownloadManager.enqueue(song, isAuto = false)
                        }
                    }
                } else null,
                onAddToPlaylist = { plId ->
                    localPlaylists = localPlaylists.map { pl ->
                        if (pl.id == plId && pl.tracks.none { it.id == song.id }) {
                            pl.copy(tracks = listOf(song) + pl.tracks)
                        } else pl
                    }
                },
                onCreatePlaylistAndAdd = { name ->
                    localPlaylists = localPlaylists + LocalPlaylist(
                        id = "pl_${System.currentTimeMillis()}",
                        name = name,
                        tracks = listOf(song),
                    )
                },
                onRemoveFromPlaylist = if (plIdForRemove != null) {
                    {
                        localPlaylists = localPlaylists.map { pl ->
                            if (pl.id == plIdForRemove) pl.copy(tracks = pl.tracks.filterNot { it.id == song.id })
                            else pl
                        }
                    }
                } else null,
                onRemoveFromQueue = if (queueIdx >= 0 && !isCurrent) {
                    { playerHost.removeFromQueue(queueIdx) }
                } else null,
                onPlaybackOptions = if (isCurrent) {
                    { showPlaybackOptionsSheet = true }
                } else null,
                playbackOptionsSummary = if (isCurrent) {
                    val speedTxt = "${playerHost.playbackSpeed.toString().trimEnd('0').trimEnd('.')}×"
                    buildList {
                        add(speedTxt)
                        if (playerHost.sleepTimerActive) add(playerHost.sleepTimerSummary())
                        add("${playerHost.videoQualityMaxHeight}p")
                    }.joinToString(" · ")
                } else null,
                onGoToArtist = if (item.kind == ShelfItemKind.SONG && item.subtitle.isNotBlank()) {
                    { openArtistFor(item.subtitle, item.artistBrowseId) }
                } else null,
                onShare = {
                    val url = if (item.kind == ShelfItemKind.SONG) {
                        "https://music.youtube.com/watch?v=${item.id}"
                    } else {
                        val bid = item.browseId ?: item.id
                        "https://music.youtube.com/browse/$bid"
                    }
                    val shareIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(android.content.Intent.EXTRA_TEXT, "${item.title}\n$url")
                    }
                    runCatching {
                        context.startActivity(android.content.Intent.createChooser(shareIntent, "Share"))
                    }
                },
                onShuffleAll = if (item.kind != ShelfItemKind.SONG) {
                    {
                        val bid = item.browseId ?: item.id
                        scope.launch {
                            val page = YouTubeMusicClient.fetchBrowsePage(bid, item.title, item.subtitle, item.artworkUrl)
                            val shuffled = page?.tracks.orEmpty().shuffled()
                            if (shuffled.isNotEmpty()) playerHost.playSong(shuffled.first(), shuffled)
                        }
                    }
                } else null,
                onOpenDetail = if (item.kind != ShelfItemKind.SONG) {
                    { openDetail(item) }
                } else null,
            )
        }
        if (showPlaybackOptionsSheet) {
            PlayerOptionsSheet(
                playbackSpeed = playerHost.playbackSpeed,
                sleepSummary = playerHost.sleepTimerSummary(),
                sleepActive = playerHost.sleepTimerActive,
                videoQualityMaxHeight = playerHost.videoQualityMaxHeight,
                onSpeedSelected = { playerHost.playbackSpeed = it },
                onSleepSelected = { minutes ->
                    when (minutes) {
                        0 -> playerHost.cancelSleepTimer()
                        -1 -> playerHost.setSleepTimerEndOfTrack()
                        else -> playerHost.setSleepTimerMinutes(minutes)
                    }
                },
                onVideoQualitySelected = { playerHost.videoQualityMaxHeight = it },
                onDismiss = { showPlaybackOptionsSheet = false },
            )
        }

        // Rename local playlist dialog
        renameTargetPlaylist?.let { target ->
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { renameTargetPlaylist = null },
                containerColor = palette.surfaceElevated,
                title = { androidx.compose.material3.Text("Rename playlist", color = palette.textPrimary) },
                text = {
                    androidx.compose.material3.OutlinedTextField(
                        value = renamePlaylistText,
                        onValueChange = { renamePlaylistText = it },
                        placeholder = { androidx.compose.material3.Text("Playlist name", color = palette.textMuted) },
                        singleLine = true,
                        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                            focusedTextColor = palette.textPrimary,
                            unfocusedTextColor = palette.textPrimary,
                            focusedBorderColor = palette.accent,
                            unfocusedBorderColor = palette.borderDefault,
                        ),
                    )
                },
                confirmButton = {
                    androidx.compose.material3.TextButton(
                        onClick = {
                            val trimmed = renamePlaylistText.trim()
                            if (trimmed.isNotEmpty()) {
                                localPlaylists = localPlaylists.map { pl ->
                                    if (pl.id == target.id) pl.copy(name = trimmed) else pl
                                }
                                if (activeLocalPlaylist?.id == target.id) {
                                    activeLocalPlaylist = activeLocalPlaylist?.copy(name = trimmed)
                                }
                            }
                            renameTargetPlaylist = null
                        },
                    ) {
                        androidx.compose.material3.Text("Save", color = palette.accent)
                    }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(onClick = { renameTargetPlaylist = null }) {
                        androidx.compose.material3.Text("Cancel", color = palette.textMuted)
                    }
                },
            )
        }

        // Delete local playlist confirmation dialog
        deleteTargetPlaylist?.let { target ->
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { deleteTargetPlaylist = null },
                containerColor = palette.surfaceElevated,
                title = { androidx.compose.material3.Text("Delete playlist?", color = palette.textPrimary) },
                text = {
                    androidx.compose.material3.Text(
                        "\"${target.name}\" will be removed from your library.",
                        color = palette.textSecondary,
                    )
                },
                confirmButton = {
                    androidx.compose.material3.TextButton(
                        onClick = {
                            localPlaylists = localPlaylists.filterNot { it.id == target.id }
                            if (activeLocalPlaylist?.id == target.id) {
                                activeLocalPlaylist = null
                            }
                            deleteTargetPlaylist = null
                        },
                    ) {
                        androidx.compose.material3.Text("Delete", color = palette.danger)
                    }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(onClick = { deleteTargetPlaylist = null }) {
                        androidx.compose.material3.Text("Cancel", color = palette.textMuted)
                    }
                },
            )
        }

        // In-app GitHub Releases update sheet
        availableUpdate?.let { release ->
            val downloading = updateDownloadProgress != null
            val sizeMb = if (release.apkSizeBytes > 0L) {
                " · ${"%.1f".format(release.apkSizeBytes / (1024f * 1024f))} MB"
            } else ""
            com.visionmusic.app.ui.components.VisionGlassSheet(
                onDismissRequest = { if (!downloading) availableUpdate = null },
            ) {
                androidx.compose.foundation.layout.Column(
                    modifier = Modifier.fillMaxWidth()
                        .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
                ) {
                    androidx.compose.material3.Text(
                        text = "Update available",
                        style = MaterialTheme.typography.titleLarge,
                        color = palette.textPrimary,
                    )
                    androidx.compose.material3.Text(
                        text = "${release.tagName}$sizeMb",
                        style = MaterialTheme.typography.labelLarge,
                        color = palette.accent,
                    )
                    if (release.notes.isNotBlank()) {
                        androidx.compose.material3.Text(
                            text = release.notes.take(400),
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary,
                        )
                    }
                    updateDownloadError?.let { err ->
                        androidx.compose.material3.Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.danger,
                        )
                    }
                    if (downloading) {
                        androidx.compose.material3.LinearProgressIndicator(
                            progress = { updateDownloadProgress ?: 0f },
                            color = palette.accent,
                            trackColor = palette.surfaceElevated,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    androidx.compose.foundation.layout.Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
                    ) {
                        androidx.compose.material3.TextButton(
                            onClick = { availableUpdate = null },
                            enabled = !downloading,
                            modifier = Modifier.weight(1f),
                        ) {
                            androidx.compose.material3.Text("Later", color = palette.textMuted)
                        }
                        androidx.compose.material3.Button(
                            onClick = {
                                updateDownloadError = null
                                updateDownloadProgress = 0f
                                scope.launch {
                                    val err = AppUpdater.downloadAndInstall(
                                        context = context,
                                        release = release,
                                        onProgress = { p -> updateDownloadProgress = p },
                                    )
                                    updateDownloadProgress = null
                                    if (err != null) {
                                        updateDownloadError = err
                                    } else {
                                        availableUpdate = null
                                    }
                                }
                            },
                            enabled = !downloading,
                            colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                                containerColor = palette.accent,
                                contentColor = palette.onAccent,
                            ),
                            modifier = Modifier.weight(1.4f),
                        ) {
                            androidx.compose.material3.Text(if (downloading) "Downloading…" else "Update now")
                        }
                    }
                }
            }
        }
    }
    }
}
