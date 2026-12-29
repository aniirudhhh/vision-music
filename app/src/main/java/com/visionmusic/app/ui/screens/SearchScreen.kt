package com.visionmusic.app.ui.screens

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.visionmusic.app.data.MusicLibraryStore
import com.visionmusic.app.data.MusicSearchFilter
import com.visionmusic.app.data.MusicShelfItem
import com.visionmusic.app.data.ShelfItemKind
import com.visionmusic.app.data.SongItem
import com.visionmusic.app.data.YouTubeMusicClient
import com.visionmusic.app.data.cleanArtistLabel
import com.visionmusic.app.ui.components.MusicIcons
import com.visionmusic.app.ui.components.SearchResultsSkeleton
import com.visionmusic.app.ui.theme.RobotoCondensed
import com.visionmusic.app.ui.theme.VisionRadius
import com.visionmusic.app.ui.theme.visionPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SearchScreen(
    bottomPadding: Dp,
    onPlaySong: (SongItem, List<SongItem>) -> Unit,
    onOpenItem: (MusicShelfItem) -> Unit,
    onItemMenu: ((MusicShelfItem) -> Unit)? = null,
    focusRequestNonce: Int = 0,
    modifier: Modifier = Modifier,
) {
    val palette = MaterialTheme.visionPalette
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    var lastHandledFocusNonce by remember { mutableStateOf(focusRequestNonce) }
    val view = LocalView.current

    LaunchedEffect(focusRequestNonce) {
        if (focusRequestNonce <= lastHandledFocusNonce) return@LaunchedEffect
        lastHandledFocusNonce = focusRequestNonce
        runCatching {
            focusRequester.requestFocus()
            keyboardController?.show()
        }
    }
    var query by remember { mutableStateOf("") }
    var submittedQuery by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(MusicSearchFilter.ALL) }
    var results by remember { mutableStateOf<List<MusicShelfItem>>(emptyList()) }
    var continuationToken by remember { mutableStateOf<String?>(null) }
    var isLoading by remember { mutableStateOf(false) }
    var isLoadingMore by remember { mutableStateOf(false) }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var recentSearches by remember { mutableStateOf(MusicLibraryStore.loadRecentSearches()) }
    val resultsListState = remember(submittedQuery, filter) { LazyListState() }

    fun submitQuery(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return
        query = trimmed
        submittedQuery = trimmed
        suggestions = emptyList()
        val updated = (listOf(trimmed) + recentSearches.filterNot { it.equals(trimmed, ignoreCase = true) }).take(10)
        recentSearches = updated
        MusicLibraryStore.saveRecentSearches(updated)
        focusManager.clearFocus()
    }

    val voiceSearchLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
            if (!spoken.isNullOrEmpty()) {
                submitQuery(spoken)
            }
        }
    }

    fun launchVoiceSearch() {
        focusManager.clearFocus()
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Say a song, artist, or video")
        }
        try {
            voiceSearchLauncher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "Voice search is not available on this device", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(query, submittedQuery) {
        val trimmed = query.trim()
        if (trimmed.isEmpty() || trimmed == submittedQuery) {
            suggestions = emptyList()
            return@LaunchedEffect
        }
        delay(220L)
        suggestions = YouTubeMusicClient.fetchSearchSuggestions(trimmed)
    }

    LaunchedEffect(submittedQuery, filter) {
        if (submittedQuery.isBlank()) {
            results = emptyList()
            continuationToken = null
            isLoading = false
            isLoadingMore = false
            return@LaunchedEffect
        }
        val reqQuery = submittedQuery
        val reqFilter = filter
        isLoading = true
        isLoadingMore = false
        continuationToken = null
        val page = try {
            YouTubeMusicClient.searchPage(reqQuery, reqFilter)
        } catch (_: kotlinx.coroutines.CancellationException) {
            return@LaunchedEffect
        } catch (_: Throwable) {
            YouTubeMusicClient.SearchPage(emptyList(), null)
        }
        if (submittedQuery == reqQuery && filter == reqFilter) {
            results = page.items.distinctBy { "${it.kind}_${it.id}" }
            continuationToken = page.continuation
            isLoading = false
        }
    }

    // Infinite lazy loading: fetch next continuation page as user nears bottom
    LaunchedEffect(resultsListState, submittedQuery, filter, continuationToken) {
        val token = continuationToken ?: return@LaunchedEffect
        val reqQuery = submittedQuery
        val reqFilter = filter
        if (reqQuery.isBlank() || isLoading) return@LaunchedEffect

        snapshotFlow {
            val info = resultsListState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            val total = info.totalItemsCount
            total > 0 && lastVisible >= total - 5
        }
            .distinctUntilChanged()
            .filter { it }
            .collect {
                if (isLoadingMore || continuationToken != token) return@collect
                if (submittedQuery != reqQuery || filter != reqFilter) return@collect
                isLoadingMore = true
                val nextPage = try {
                    YouTubeMusicClient.searchContinuation(token, reqFilter)
                } catch (_: kotlinx.coroutines.CancellationException) {
                    return@collect
                } catch (_: Throwable) {
                    YouTubeMusicClient.SearchPage(emptyList(), null)
                }
                if (submittedQuery == reqQuery && filter == reqFilter) {
                    val existingKeys = results.mapTo(HashSet()) { "${it.kind}_${it.id}" }
                    val fresh = nextPage.items.filter { existingKeys.add("${it.kind}_${it.id}") }
                    if (fresh.isNotEmpty()) {
                        results = results + fresh
                    }
                    continuationToken = if (fresh.isNotEmpty()) nextPage.continuation else null
                    isLoadingMore = false
                }
            }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .statusBarsPadding(),
    ) {
        Text(
            text = "Search",
            style = MaterialTheme.typography.displayLarge.copy(fontFamily = RobotoCondensed, fontSize = 32.sp),
            color = palette.textPrimary,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 12.dp),
        )

        // Search input box + circular voice search button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(RoundedCornerShape(VisionRadius.full))
                    .background(palette.surfaceCard)
                    .border(0.75.dp, palette.borderDefault, RoundedCornerShape(VisionRadius.full))
                    .clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null,
                    ) {
                        runCatching {
                            focusRequester.requestFocus()
                            keyboardController?.show()
                        }
                    }
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(MusicIcons.Search, null, tint = palette.textMuted, modifier = Modifier.size(18.dp))
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text(
                            text = "Songs, albums, artists",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textMuted,
                            maxLines = 1,
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = palette.textPrimary),
                        cursorBrush = SolidColor(palette.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = { submitQuery(query) },
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester),
                    )
                }
                if (query.isNotEmpty()) {
                    Icon(
                        imageVector = MusicIcons.Close,
                        contentDescription = "Clear",
                        tint = palette.textMuted,
                        modifier = Modifier
                            .size(18.dp)
                            .clickable {
                                query = ""
                                submittedQuery = ""
                                focusManager.clearFocus()
                            },
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(palette.surfaceCard)
                    .border(0.75.dp, palette.borderDefault, CircleShape)
                    .clickable { launchVoiceSearch() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = MusicIcons.Mic,
                    contentDescription = "Voice search",
                    tint = palette.textPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        if (submittedQuery.isNotBlank()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(MusicSearchFilter.entries) { f ->
                    val selected = f == filter
                    Box(
                        modifier = Modifier
                            .height(32.dp)
                            .clip(CircleShape)
                            .background(if (selected) palette.accent else palette.surfaceCard)
                            .border(0.75.dp, if (selected) palette.accent else palette.borderSubtle, CircleShape)
                            .clickable { filter = f }
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = f.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) palette.onAccent else palette.textPrimary,
                        )
                    }
                }
            }
        } else {
            Spacer(Modifier.height(12.dp))
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                query.isNotBlank() && query.trim() != submittedQuery && suggestions.isNotEmpty() -> {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottomPadding),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        items(suggestions, key = { "sug_$it" }) { suggestion ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(VisionRadius.md))
                                    .clickable { submitQuery(suggestion) }
                                    .padding(horizontal = 6.dp, vertical = 13.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    imageVector = MusicIcons.Search,
                                    contentDescription = null,
                                    tint = palette.textMuted,
                                    modifier = Modifier.size(17.dp),
                                )
                                Text(
                                    text = suggestion,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(
                                    imageVector = MusicIcons.ChevronRight,
                                    contentDescription = null,
                                    tint = palette.textMuted.copy(alpha = 0.6f),
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }

                isLoading -> {
                    SearchResultsSkeleton(modifier = Modifier.fillMaxSize())
                }

                submittedQuery.isBlank() && recentSearches.isNotEmpty() -> {
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottomPadding),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        item(key = "recent_header") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "Recent searches",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = palette.textMuted,
                                )
                                Text(
                                    text = "Clear",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = palette.accent,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(VisionRadius.sm))
                                        .clickable {
                                            recentSearches = emptyList()
                                            MusicLibraryStore.saveRecentSearches(emptyList())
                                        }
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                        items(recentSearches, key = { "rec_$it" }) { recent ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(VisionRadius.md))
                                    .clickable { submitQuery(recent) }
                                    .padding(horizontal = 6.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(
                                    imageVector = MusicIcons.Search,
                                    contentDescription = null,
                                    tint = palette.textMuted,
                                    modifier = Modifier.size(17.dp),
                                )
                                Text(
                                    text = recent,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .clickable {
                                            val updated = recentSearches.filterNot { it == recent }
                                            recentSearches = updated
                                            MusicLibraryStore.saveRecentSearches(updated)
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = MusicIcons.Close,
                                        contentDescription = "Remove",
                                        tint = palette.textMuted,
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                submittedQuery.isBlank() -> {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(MusicIcons.Music, null, tint = palette.textMuted, modifier = Modifier.size(32.dp))
                        Text(
                            text = "Search songs, albums, or artists",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textMuted,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                results.isEmpty() -> {
                    Text(
                        text = "No results found",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textMuted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.align(Alignment.Center).padding(horizontal = 32.dp),
                    )
                }

                else -> {
                    LazyColumn(
                        state = resultsListState,
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottomPadding),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(results, key = { "${it.kind}_${it.id}" }) { item ->
                            val isArtist = item.kind == ShelfItemKind.ARTIST
                            val isWide = !isArtist && YouTubeMusicClient.isWideThumbnail(item.artworkUrl, item.isVideo)
                            val shownSubtitle = if (item.kind == ShelfItemKind.SONG) {
                                cleanArtistLabel(item.subtitle)
                            } else {
                                item.subtitle
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(VisionRadius.md))
                                    .combinedClickable(
                                        onClick = {
                                            focusManager.clearFocus()
                                            if (item.kind == ShelfItemKind.SONG) {
                                                val songQueue = results.filter { it.kind == ShelfItemKind.SONG }.map { it.toSong() }
                                                onPlaySong(item.toSong(), songQueue)
                                            } else {
                                                onOpenItem(item)
                                            }
                                        },
                                        onLongClick = {
                                            if (onItemMenu != null) {
                                                runCatching { view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
                                                focusManager.clearFocus()
                                                onItemMenu(item)
                                            }
                                        },
                                    )
                                    .padding(vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                AsyncImage(
                                    model = item.artworkUrl,
                                    contentDescription = item.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(width = if (isWide) 84.dp else 52.dp, height = 52.dp)
                                        .clip(if (isArtist) CircleShape else RoundedCornerShape(VisionRadius.md))
                                        .background(palette.surfaceCard),
                                )
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = palette.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = shownSubtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.textMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (onItemMenu != null) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .clickable {
                                                focusManager.clearFocus()
                                                onItemMenu(item)
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = MusicIcons.MoreVertical,
                                            contentDescription = "Options",
                                            tint = palette.textMuted,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }

                        if (isLoadingMore) {
                            item(key = "search_loading_more") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 18.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(22.dp),
                                        strokeWidth = 2.dp,
                                        color = palette.accent,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
