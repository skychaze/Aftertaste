package com.example.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.tracker.GenreTags
import com.example.ui.components.AppUpdateDialog
import com.example.ui.components.AppUpdateHeaderAction
import com.example.ui.components.Backdrop
import com.example.ui.components.DailyListeningView
import com.example.ui.components.DayJournalSheet
import com.example.ui.components.GenrePieChartCard
import com.example.ui.components.GlassPill
import com.example.ui.components.HistoryHeader
import com.example.ui.components.LocalBackdrop
import com.example.ui.components.LocalScene
import com.example.ui.components.MidnightBanner
import com.example.ui.components.MidnightNavigation
import com.example.ui.components.MiniPlaybackBar
import com.example.ui.components.PermissionBanner
import com.example.ui.components.RecordMark
import com.example.ui.components.TrackDetailsDialog
import com.example.ui.components.YearlyAnalyticsView
import com.example.ui.components.capture
import com.example.ui.components.historyTrackItems
import com.example.ui.components.isPlaceholderTrack
import com.example.ui.components.liquidModalSurface
import com.example.ui.components.rememberScenes
import com.example.ui.components.todayFeedItems
import com.example.ui.theme.WrappedTheme
import com.example.update.AppUpdateManager
import kotlinx.coroutines.launch

@Composable
fun MusicTrackerScreen(
    viewModel: MainViewModel,
    updateManager: AppUpdateManager,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val analytics = viewModel.analyticsState.collectAsStateWithLifecycle()
    val state by remember(analytics) {
        derivedStateOf(structuralEqualityPolicy()) {
            val current = analytics.value
            // Only Today renders the live clocks. Keep metadata and playback actions live on every tab.
            if (current.selectedTab == TrackerTab.DAILY) current
            else current.copy(trackerState = current.trackerState.copy(
                currentSessionSeconds = 0L, trackPositionMs = 0L, todayTotalSeconds = 0L,
            ))
        }
    }
    val updateState by updateManager.state.collectAsStateWithLifecycle()
    var journalDate by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedTrack by remember { mutableStateOf<UniqueTrackItem?>(null) }
    val scrollStates = TrackerTab.entries.map { rememberLazyListState() }
    val tabStateHolder = rememberSaveableStateHolder()
    val likedKeys =
        remember(state.likedTracks) {
            buildSet {
                state.likedTracks.forEach {
                    add(it.trackKey)
                    GenreTags.trackKey(it.artist, it.title)?.let(::add)
                }
            }
        }
    val colors = WrappedTheme.colors
    var showInfoDialog by rememberSaveable { mutableStateOf(false) }
    var showUpdateDialog by rememberSaveable { mutableStateOf(false) }

    val scenes = rememberScenes(state.trackerState)
    val capture = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    val mini = state.selectedTab != TrackerTab.DAILY &&
        state.trackerState.playbackControls.canPlayPause && !state.trackerState.isPlaceholderTrack()
    val activeScroll = scrollStates[state.selectedTab.ordinal]
    val backdrop = remember(capture) { Backdrop(capture, activeScroll) }
    SideEffect { backdrop.scroll = activeScroll }
    LaunchedEffect(state.selectedTab, state.isDarkTheme, mini) { backdrop.invalidate() }
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    CompositionLocalProvider(LocalScene provides scenes, LocalBackdrop provides backdrop) {
        Box(
            modifier
                .fillMaxSize()
                .background(colors.canvasBase)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
        ) {
            Box(Modifier.fillMaxSize().capture(backdrop)) {
                MidnightBanner(
                    tab = state.selectedTab,
                    scroll = activeScroll,
                    inset = top,
                    hasPermissionBanner = !state.trackerState.isNotificationAccessGranted,
                )
                key(state.selectedTab) {
                    LazyColumn(
                        state = activeScroll,
                        modifier = Modifier.fillMaxSize().testTag("page_" + state.selectedTab.name),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = top + if (state.selectedTab == TrackerTab.DAILY) 176.dp else 90.dp,
                            bottom = bottom + if (mini) 166.dp else 94.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (!state.trackerState.isNotificationAccessGranted) {
                            item(key = "permission") {
                                PermissionBanner(
                                    onGrantPermission = { viewModel.openNotificationListenerSettings(context) }
                                )
                            }
                        }

                        if (state.selectedTab == TrackerTab.HISTORY) {
                            item(key = "history_header") {
                                tabStateHolder.SaveableStateProvider(key = TrackerTab.HISTORY.name) {
                                    HistoryHeader(
                                        state,
                                        viewModel::selectHistoryRange,
                                        viewModel::selectHistoryDate,
                                        viewModel::setHistoryQuery,
                                        viewModel::selectHistorySort,
                                        onOpenDay = { journalDate = it },
                                    )
                                }
                            }
                            historyTrackItems(
                                state = state,
                                onTrackSelected = { selectedTrack = it },
                                onLoadMore = viewModel::loadMoreHistory,
                                likedKeysOverride = likedKeys,
                            ) { track, liked ->
                                viewModel.setTrackLiked(track.title, track.artist, track.artworkUrl, liked)
                            }
                        } else {
                            item(key = "tab_content") {
                                tabStateHolder.SaveableStateProvider(key = state.selectedTab.name) {
                                    when (state.selectedTab) {
                                        TrackerTab.DAILY ->
                                            DailyListeningView(
                                                state = state,
                                                showFeed = false,
                                                onSetDailyGoal = viewModel::setDailyGoalMinutes,
                                                onOpenYtMusic = { viewModel.launchYouTubeMusic(context) },
                                                onPlaybackCommand = viewModel::sendPlaybackCommand,
                                                onSeek = viewModel::seekTo,
                                                onTrackLiked = viewModel::setTrackLiked,
                                                onEditTrackGenre = viewModel::setTrackGenre,
                                            )
                                        TrackerTab.HISTORY -> Unit
                                        TrackerTab.INSIGHTS ->
                                            YearlyAnalyticsView(
                                                state,
                                                viewModel::selectYear,
                                                viewModel::seedSampleData,
                                                onOpenDay = { journalDate = it },
                                            )
                                        TrackerTab.GENRES ->
                                            GenrePieChartCard(
                                                genreData = state.genreAnalytics,
                                                existingGenres = state.existingGenres,
                                                selectedGenre = state.selectedGenre,
                                                selectedGenreTracks = state.selectedGenreTracks,
                                                onGenreSelected = viewModel::selectGenre,
                                                onEditTrackGenre = viewModel::setTrackGenre,
                                                onScopeSelected = viewModel::selectGenreScope,
                                                onSeedSampleData = viewModel::seedSampleData,
                                                topTracks = state.tasteTracks,
                                                topArtists = state.tasteArtists,
                                                bounds = state.tasteBounds,
                                                likedTracks = state.likedTracks,
                                                onTrackLiked = { track, liked ->
                                                    viewModel.setTrackLiked(
                                                        track.title,
                                                        track.artist,
                                                        track.artworkUrl,
                                                        liked,
                                                    )
                                                },
                                                onUnlikeTrack = {
                                                    viewModel.setTrackLiked(
                                                        it.title,
                                                        it.artist,
                                                        it.artworkUrl,
                                                        false,
                                                    )
                                                },
                                                wrappedProfile = state.wrappedTasteProfile,
                                                genreBackfill = state.genreBackfill,
                                                onReclassifyUnclassified = viewModel::reclassifyUnclassifiedGenres,
                                            )
                                    }
                                }
                            }
                            if (state.selectedTab == TrackerTab.DAILY) {
                                todayFeedItems(
                                    state.todayTrackFeed,
                                    likedKeys,
                                    { selectedTrack = it },
                                    viewModel::setTrackLiked,
                                )
                            }
                        }
                    }
                }
            }
            GlassPill(
                backdrop,
                Modifier
                    .padding(top = top + 9.dp, start = 12.dp, end = 12.dp)
                    .fillMaxWidth()
                    .height(50.dp),
            ) {
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RecordMark(Modifier.size(22.dp), colors.textPrimary)
                    Text(
                        "AfterTaste",
                        Modifier.weight(1f).padding(start = 6.dp),
                        color = colors.textPrimary,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.sp,
                        maxLines = 1,
                    )
                    IconButton(onClick = viewModel::toggleTheme) {
                        Icon(
                            if (state.isDarkTheme) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                            if (state.isDarkTheme) "Switch to light mode" else "Switch to dark mode",
                            tint = colors.textPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(onClick = { showInfoDialog = true }) {
                        Icon(
                            Icons.AutoMirrored.Outlined.HelpOutline,
                            "App info",
                            tint = colors.textPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    AppUpdateHeaderAction(state = updateState, onClick = { showUpdateDialog = true })
                }
            }
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 12.dp, end = 12.dp, bottom = bottom + 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (mini) GlassPill(backdrop, Modifier.fillMaxWidth()) {
                    MiniPlaybackBar(
                        state.trackerState,
                        viewModel::sendPlaybackCommand,
                        { viewModel.selectTab(TrackerTab.DAILY) },
                    )
                }
                MidnightNavigation(state.selectedTab, backdrop) { tab ->
                    if (tab == state.selectedTab) scope.launch { activeScroll.animateScrollToItem(0) }
                    else viewModel.selectTab(tab)
                }
            }
        }

        journalDate?.let { date ->
            val journal = remember(date, viewModel) { viewModel.journalFor(date) }
            val entries by journal.collectAsStateWithLifecycle(initialValue = null)
            DayJournalSheet(date, entries, { journalDate = null }) { selectedTrack = it }
        }

        selectedTrack?.let {
            TrackDetailsDialog(
                it,
                { selectedTrack = null },
                viewModel::setTrackGenre,
                state.existingGenres,
                sessionDetails = journalDate != null,
                isLiked = GenreTags.trackKey(it.artist, it.title)?.let { key -> key in likedKeys } == true,
                onLikeChanged = { liked -> viewModel.setTrackLiked(it.title, it.artist, it.artworkUrl, liked) },
            )
        }

        if (showInfoDialog) {
            AlertDialog(
                onDismissRequest = { showInfoDialog = false },
                modifier = Modifier.liquidModalSurface(RoundedCornerShape(28.dp)),
                containerColor = Color.Transparent,
                titleContentColor = colors.textPrimary,
                textContentColor = colors.textSecondary,
                title = {
                    Text("How tracking works", color = colors.textPrimary, fontWeight = FontWeight.Bold)
                },
                text = {
                    Text(
                        "AfterTaste records your listening from music notifications and saves your history on this device. Playback controls connect to your music app. Tap a song to edit its estimated genre. Your edit applies to all plays of that song.",
                        color = colors.textSecondary,
                        fontSize = 13.sp,
                    )
                },
                confirmButton = {
                    TextButton(onClick = { showInfoDialog = false }) {
                        Text("Got it", color = colors.primary, fontWeight = FontWeight.Bold)
                    }
                },
            )
        }

        if (showUpdateDialog) {
            AppUpdateDialog(
                manager = updateManager,
                onDismiss = { showUpdateDialog = false },
            )
        }
    }
}
