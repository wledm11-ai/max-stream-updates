package com.maxstream.tv.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import androidx.tv.material3.*
import coil.compose.AsyncImage
import com.maxstream.tv.core.*

@Composable fun HomeScreen(vm: MainViewModel, onAdd: () -> Unit, onSettings: () -> Unit, onDetail: (MediaEntry) -> Unit,
    livePreview: MediaEntry? = null, onLivePreview: (MediaEntry) -> Unit = {}, onVoiceSearch: () -> Unit = {}) {
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) vm.clearSearch()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val subscriptions by vm.subscriptions.collectAsStateWithLifecycle()
    val profiles by vm.prefs.profiles.collectAsStateWithLifecycle()
    val activeProfileId by vm.prefs.activeProfileId.collectAsStateWithLifecycle()
    val activeProfileName = profiles.find { it.id == activeProfileId }?.name ?: l("أنا", "Me")
    val activeId by vm.activeId.collectAsStateWithLifecycle()
    val section by vm.section.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val categoryCounts by vm.categoryCounts.collectAsStateWithLifecycle()
    val category by vm.category.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val focused by vm.focused.collectAsStateWithLifecycle()
    val featured by vm.featured.collectAsStateWithLifecycle()
    val featuredSeries by vm.featuredSeries.collectAsStateWithLifecycle()
    val trendingNow by vm.trendingNow.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val notice by vm.notice.collectAsStateWithLifecycle()
    val browsePosition by vm.browsePosition.collectAsStateWithLifecycle()
    val restorePending by vm.restorePending.collectAsStateWithLifecycle()
    val homeFocus by vm.homeFocus.collectAsStateWithLifecycle()
    val media = vm.items.collectAsLazyPagingItems()
    val visibleSections = settings.sections.filter { it != "SETTINGS" }.ifEmpty { listOf("LIVE") }
    // Keep the provider's order, including the ViewModel's recent/continue categories.
    val visibleCategories = categories.filter { "${it.kind}:${it.id}" !in settings.hiddenCategories }
    val categoryTitle = visibleCategories.find { it.id == category }?.let { categoryName(it) } ?: l("الكل", "All")
    val activeSubscription = subscriptions.find { it.id == activeId }
    val gridState = rememberLazyGridState()
    val listState = rememberLazyListState()
    var heroIndex by remember { mutableIntStateOf(0) }
    var heroDisplay by remember { mutableStateOf<MediaEntry?>(null) }
    var heroSource by remember { mutableStateOf("MOVIES") }
    var heroAutoPauseToken by remember { mutableIntStateOf(0) }
    var heroAutoPaused by remember { mutableStateOf(false) }
    var playlistOpen by remember { mutableStateOf(false) }
    var profileOpen by remember { mutableStateOf(false) }
    var continueActionEntry by remember { mutableStateOf<MediaEntry?>(null) }
    val homeRequester = remember { FocusRequester() }
    val searchRequester = remember { FocusRequester() }
    val playlistRequester = remember { FocusRequester() }
    val profileRequester = remember { FocusRequester() }
    val firstMovieRequester = remember { FocusRequester() }
    val seriesRequester = remember { FocusRequester() }
    val trendingRequester = remember { FocusRequester() }
    val firstContentRequester = remember { FocusRequester() }
    val firstChannelRequester = remember { FocusRequester() }
    val mainCategoryRequester = remember { FocusRequester() }
    val restoreCardRequester = remember { FocusRequester() }
    LaunchedEffect(featured) {
        heroIndex = 0
        heroSource = "MOVIES"
    }
    LaunchedEffect(heroAutoPauseToken) {
        if (heroAutoPauseToken > 0) {
            heroAutoPaused = true
            kotlinx.coroutines.delay(4_500)
            heroAutoPaused = false
        }
    }
    LaunchedEffect(featured, heroAutoPaused) {
        if (featured.isEmpty() || heroAutoPaused) return@LaunchedEffect
        while (true) {
            kotlinx.coroutines.delay(7_000)
            if (!heroAutoPaused) {
                heroSource = "MOVIES"
                heroIndex = (heroIndex + 1) % featured.size
            }
        }
    }
    LaunchedEffect(heroIndex, featured, heroSource) {
        if (heroSource == "MOVIES") featured.getOrNull(heroIndex)?.let {
            heroDisplay = it
            vm.focus(it)
        }
    }
    val hero = featured.getOrNull(heroIndex)
    val heroEntries = when (heroSource) {
        "SERIES" -> featuredSeries
        "TRENDING" -> trendingNow
        else -> featured
    }
    val heroPosition = heroDisplay?.let { current -> heroEntries.indexOfFirst { it.id == current.id } }
        ?.takeIf { it >= 0 } ?: 0
    val heroTotal = heroEntries.size.coerceAtLeast(1)
    LaunchedEffect(section) { if (section == "HOME") homeRequester.requestFocus() }
    LaunchedEffect(section) {
        if (section == "LIVE" || section == "VOD" || section == "SERIES") {
            kotlinx.coroutines.yield()
            mainCategoryRequester.requestFocus()
        }
    }
    LaunchedEffect(section, category) {
        val restore = browsePosition
        if (restore == null || restore.section != section || restore.category != category) {
            gridState.scrollToItem(0)
        }
        listState.scrollToItem(0)
    }
    LaunchedEffect(section, category, media.itemCount) {
        if (section == "LIVE" && media.itemCount > 0) {
            listState.scrollToItem(0)
            kotlinx.coroutines.delay(80)
            runCatching { firstChannelRequester.requestFocus() }
        }
    }
    LaunchedEffect(section, category, media.itemCount, browsePosition?.index, restorePending) {
        val restore = browsePosition
        if (restorePending && (section == "VOD" || section == "SERIES") && restore != null &&
            restore.section == section && restore.category == category && restore.index >= 0 &&
            media.itemCount > restore.index) {
            gridState.scrollToItem(restore.index)
            kotlinx.coroutines.delay(80)
            val loadedIndex = media.itemSnapshotList.items.indexOfFirst { it?.id == restore.itemId }
            if (loadedIndex >= 0) {
                restoreCardRequester.requestFocus()
                vm.completeBrowseRestore()
            }
        }
    }

    // Keep the focused movie backdrop visible without a full-screen dark veil.
    Box(Modifier.fillMaxSize().background(Color.Transparent)) {
        Column(Modifier.fillMaxSize().padding(start = 122.dp, end = 24.dp, top = 10.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(Modifier.fillMaxWidth().height(64.dp).focusGroup(), verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.weight(1f))
                    TopSearchBox(query, searchRequester, playlistRequester, firstMovieRequester, onVoiceSearch,
                        { value ->
                            if (value.isNotBlank() && section != "SEARCH") vm.section("SEARCH")
                            vm.search(value)
                        })
                    MsButton(l("Playlist", "Playlist"), Modifier.width(102.dp).height(30.dp)
                        .border(1.dp, MaxPurpleSoft.copy(alpha = .55f), RoundedCornerShape(18.dp))
                        .focusRequester(playlistRequester)
                        .focusProperties { canFocus = section == "HOME"; left = searchRequester; right = profileRequester; down = firstMovieRequester },
                        onClick = { playlistOpen = true }, containerColor = MaxNavySurface.copy(alpha = .82f),
                        buttonShape = RoundedCornerShape(16.dp), textSize = 11.sp)
                    Box(Modifier.width(86.dp).height(38.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(0.dp)) {
                            Text(java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date()), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Black)
                            Text(java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale.getDefault()).format(java.util.Date()), color = MaxPurpleSoft, fontSize = 8.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (profileOpen) {
                        Text(profiles.find { it.id == activeProfileId }?.name ?: l("أنا", "Me"),
                            color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    TopProfileButton(canFocus = section == "HOME", requester = profileRequester,
                        onDown = firstMovieRequester) { profileOpen = true }
                    TopSettingsButton(canFocus = section == "HOME", onClick = onSettings)
                }
            }
            if (section == "HOME" && (heroDisplay != null || featured.isNotEmpty())) FeaturedHero(
                heroDisplay ?: hero, heroPosition, heroTotal,
                sourceLabel = when (heroSource) { "SERIES" -> l("أفضل المسلسلات", "TOP SERIES"); "TRENDING" -> l("الرائج الآن", "TRENDING NOW"); else -> l("الأفضل لك", "TOP 10 FOR YOU") },
                onSelect = { onDetail(it) })
            if (section == "HOME") {
                LazyColumn(Modifier.weight(1f).fillMaxWidth().focusGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (featured.isNotEmpty()) item {
                        ShowcaseRow("MOVIES", l("أفضل 10 أفلام", "Top 10 Movies"), featured, homeFocus?.takeIf { it.source == "MOVIES" }?.itemId,
                            { entry -> heroSource = "MOVIES"; heroAutoPauseToken++; heroDisplay = entry; vm.focus(entry); vm.rememberHomeFocus("MOVIES", entry.id) }, onDetail, firstMovieRequester)
                    }
                    if (featuredSeries.isNotEmpty()) item {
                        ShowcaseRow("SERIES", l("أفضل 10 مسلسلات", "Top 10 Series"), featuredSeries, homeFocus?.takeIf { it.source == "SERIES" }?.itemId,
                            { entry -> heroSource = "SERIES"; heroAutoPauseToken++; heroDisplay = entry; vm.focus(entry); vm.rememberHomeFocus("SERIES", entry.id) }, onDetail, seriesRequester)
                    }
                    if (trendingNow.isNotEmpty()) item {
                        ShowcaseRow("TRENDING", l("الرائج الآن", "Trending Now"), trendingNow, homeFocus?.takeIf { it.source == "TRENDING" }?.itemId,
                            { entry -> heroSource = "TRENDING"; heroAutoPauseToken++; heroDisplay = entry; vm.focus(entry); vm.rememberHomeFocus("TRENDING", entry.id) }, onDetail, trendingRequester)
                    }
                }
            }
            if (notice.isNotBlank()) Notice(notice)
            if (busy) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(5.dp).background(LocalAccent.current, RoundedCornerShape(2.dp)))
                Text(l("جارٍ تحديث المكتبة…", "Updating library…"), color = LocalAccent.current, fontSize = 12.sp)
            }
            if (playlistOpen) PlaylistDialog(subscriptions, activeId, vm, onAdd) { playlistOpen = false }
            if (profileOpen) ProfileDialog(profiles, activeProfileId, vm, onSettings) { profileOpen = false }
            continueActionEntry?.let { entry ->
                ContinueActionDialog(entry, activeProfileName,
                    onConfirm = {
                        vm.removeFromContinue(entry)
                        continueActionEntry = null
                        media.refresh()
                    },
                    onClose = { continueActionEntry = null })
            }

            if (section != "HOME") Row(Modifier.weight(1f).fillMaxWidth().focusGroup()
                .padding(end = if (section == "LIVE") 382.dp else 0.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (section !in listOf("SEARCH", "FAVORITES")) LazyColumn(Modifier.width(190.dp).fillMaxHeight().focusGroup()
                    .background(MaxNavySurface, RoundedCornerShape(10.dp))
                    .border(1.dp, Color(0x334A5A7A), RoundedCornerShape(10.dp)),
                    contentPadding = PaddingValues(9.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    item {
                        Column(Modifier.padding(horizontal = 7.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(l("المكتبة", "LIBRARY"), fontSize = 10.sp, letterSpacing = 1.sp, color = MaxElectricCyan)
                            Text(sectionName(section), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    item {
                        MsNavButton(l("الكل", "All"), category == null,
                            Modifier.fillMaxWidth().height(44.dp).focusRequester(mainCategoryRequester), sidebar = true,
                            count = categoryCounts["__ALL__"]) {
                            vm.category(null)
                        }
                    }
                    if (section !in listOf("SEARCH", "FAVORITES")) {
                        items(visibleCategories, key = { "${it.kind}:${it.id}" }) { c ->
                            MsNavButton(categoryName(c), category == c.id, Modifier.fillMaxWidth().height(44.dp), sidebar = true,
                                count = categoryCounts[c.id]) {
                                vm.category(c.id)
                            }
                        }
                    }
                }
                Column((if (section == "LIVE") Modifier.width(390.dp) else Modifier.weight(1f)).fillMaxHeight().focusGroup(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (section in listOf("SEARCH", "FAVORITES")) sectionName(section) else categoryTitle,
                            modifier = Modifier.weight(1f), color = MaxText, fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (section == "VOD" || section == "SERIES") {
                            val sortOptions = listOf("PROVIDER", "ADDED", "ALPHA", "RATING")
                            MsButton(l("ترتيب: ${sortLabel(settings.sortOrder)}", "Sort: ${sortLabel(settings.sortOrder)}"),
                                Modifier.height(34.dp), textSize = 11.sp) {
                                val index = sortOptions.indexOf(settings.sortOrder).coerceAtLeast(0)
                                vm.prefs.updateSettings { it.copy(sortOrder = sortOptions[(index + 1) % sortOptions.size]) }
                            }
                        }
                        Text(if (category == "__CONTINUE__") l("متابعة المشاهدة · $activeProfileName", "Continue watching · $activeProfileName")
                            else if (section == "LIVE") l("اختر قناة للمشاهدة", "Choose a channel")
                            else l("استكشف مكتبتك", "Explore your library"),
                            color = MaxMutedText, fontSize = 11.sp, maxLines = 1)
                    }
                    if (section == "VOD" || section == "SERIES") {
                        LazyVerticalGrid(columns = GridCells.Fixed(when (settings.cardSize) {
                            "SMALL" -> 6
                            "LARGE" -> 4
                            else -> 5
                        }), state = gridState, userScrollEnabled = true,
                            modifier = Modifier.weight(1f).focusGroup(),
                            contentPadding = PaddingValues(8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            // Count-based DSL + indexed access are essential: indexing sends Paging access hints.
                            // Use the stable slot index as the key. A Paging placeholder has no
                            // MediaEntry key yet; switching from an index key to an item key while
                            // it loads makes LazyVerticalGrid relocate the focused card to the top.
                            items(count = media.itemCount, key = { index -> "media-grid-slot-$index" }) { index ->
                                val entry = media[index]
                                // Keep a stable cell while Paging fills a placeholder. If null cells are
                                // removed, later cards move between rows and D-pad focus appears to jump.
                                if (entry != null && entry.id.isNotBlank()) {
                                    MediaGridCard(entry, settings, {
                                        vm.focus(entry)
                                        vm.rememberBrowsePosition(section, category, index, entry.id)
                                    }, Modifier.then(
                                        if (browsePosition?.itemId == entry.id) Modifier.focusRequester(restoreCardRequester) else Modifier
                                    ), onLongClick = if (category == "__CONTINUE__") {
                                        { continueActionEntry = entry }
                                    } else null, continueCard = category == "__CONTINUE__") {
                                        vm.rememberBrowsePosition(section, category, index, entry.id, restoreOnReturn = true)
                                        onDetail(entry)
                                    }
                                } else {
                                    GridPlaceholderCard(settings)
                                }
                            }
                            if (media.loadState.refresh is LoadState.Loading || media.loadState.append is LoadState.Loading) {
                                item(span = { GridItemSpan(maxLineSpan) }) { LoadingLabel() }
                            }
                            if (media.loadState.refresh is LoadState.Error || media.loadState.append is LoadState.Error) {
                                item(span = { GridItemSpan(maxLineSpan) }) { RetryCatalog { media.retry() } }
                            } else if (media.itemCount == 0 && media.loadState.refresh is LoadState.NotLoading && !busy) {
                                item(span = { GridItemSpan(maxLineSpan) }) { EmptyCatalog(section) }
                            }
                        }
                    } else {
                        LazyColumn(state = listState, modifier = Modifier.weight(1f).focusGroup(), contentPadding = PaddingValues(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(media.itemCount,
                                key = media.itemKey { "${it.subscriptionId}:${it.kind}:${it.id}" }) { index ->
                                val entry = media[index]
                                if (entry != null && entry.id.isNotBlank()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    MediaRow(entry, settings, { if (entry.kind != "LIVE") vm.focus(entry) },
                                        Modifier.weight(1f).then(if (section == "LIVE" && index == 0) {
                                            Modifier.focusRequester(firstChannelRequester).onPreviewKeyEvent { event ->
                                                event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp
                                            }
                                        } else Modifier), selectedLive = section == "LIVE" && livePreview?.id == entry.id) {
                                        if (entry.kind == "LIVE") {
                                            if (livePreview?.id == entry.id) vm.play(entry) else onLivePreview(entry)
                                        } else onDetail(entry)
                                    }
                                    if (entry.kind != "LIVE") {
                                        FavoriteButton(entry, onFocus = { vm.focus(entry) }) { vm.favorite(entry) }
                                    }
                                }
                            }
                            if (media.loadState.refresh is LoadState.Loading || media.loadState.append is LoadState.Loading) {
                                item { LoadingLabel() }
                            }
                            if (media.loadState.refresh is LoadState.Error || media.loadState.append is LoadState.Error) {
                                item { RetryCatalog { media.retry() } }
                            } else if (media.itemCount == 0 && media.loadState.refresh is LoadState.NotLoading && !busy) {
                                item { EmptyCatalog(section) }
                            }
                        }
                    }
                }
            }
        }
        CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(Modifier.align(Alignment.TopStart)) {
                HomeSidebar(selected = section, sections = visibleSections, iconAccent = activeIconAccent(settings), onSection = vm::section, onSettings = onSettings,
                    homeRequester = homeRequester, onHomeRight = {
                        // Home's right target exists only on the Home showcase. In a
                        // catalogue section, move to its first category instead; an
                        // unattached FocusRequester here used to crash on TV D-pad Right.
                        runCatching {
                            if (section == "HOME") when (homeFocus?.source) {
                                "SERIES" -> seriesRequester.requestFocus()
                                "TRENDING" -> trendingRequester.requestFocus()
                                else -> firstMovieRequester.requestFocus()
                            } else mainCategoryRequester.requestFocus()
                        }
                    })
            }
        }
    }
}

@Composable private fun ContinueActionDialog(entry: MediaEntry, profileName: String, onConfirm: () -> Unit, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.widthIn(min = 430.dp, max = 620.dp)
            .background(MaxNavySurface.copy(alpha = .97f), RoundedCornerShape(18.dp))
            .border(1.dp, MaxRoyalPurple.copy(alpha = .65f), RoundedCornerShape(18.dp)).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(l("تأكيد الإزالة", "Confirm removal"), color = MaxText, fontSize = 21.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(entry.title, color = Color(0xFFB6C0D4), fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(l("البروفايل: $profileName", "Profile: $profileName"), color = LocalAccent.current, fontSize = 12.sp)
            Text(l("هل تريد إزالة هذا العنصر من متابعة المشاهدة؟", "Remove this title from Continue watching?"),
                color = MaxMutedText, fontSize = 13.sp)
            MsButton(l("تأكيد الإزالة", "Confirm removal"), Modifier.fillMaxWidth(), onClick = onConfirm)
            MsButton(l("إلغاء", "Cancel"), Modifier.fillMaxWidth(), onClick = onClose)
        }
    }
}

@Composable private fun PlaylistDialog(
    subscriptions: List<Subscription>, activeId: String, vm: MainViewModel, onAdd: () -> Unit, onClose: () -> Unit
) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val busy by vm.busy.collectAsStateWithLifecycle()
        Column(Modifier.widthIn(min = 430.dp, max = 720.dp).background(MaxNavySurface.copy(alpha = .96f), RoundedCornerShape(18.dp))
            .border(1.dp, MaxRoyalPurple.copy(alpha = .65f), RoundedCornerShape(18.dp)).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(l("قائمة التشغيل والمزودون", "Playlist & providers"), color = MaxText, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            subscriptions.forEach { subscription ->
                MsButton(
                    (if (subscription.id == activeId) "✓ " else "") + subscription.name,
                    Modifier.fillMaxWidth(),
                    containerColor = if (subscription.id == activeId) MaxRoyalPurple.copy(alpha = .55f) else MaxNavySurface,
                    onClick = { vm.switchSubscription(subscription.id); onClose() }
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MsButton(if (busy) l("جارٍ التحديث…", "Refreshing…") else l("تحديث القائمة", "Refresh playlist"),
                    enabled = !busy && activeId.isNotBlank(), onClick = { vm.refresh() })
                MsButton(l("إضافة مزود", "Add provider"), onClick = { onClose(); onAdd() })
                MsButton(l("إغلاق", "Close"), onClick = onClose)
            }
        }
    }
}

@Composable private fun HomeSidebar(
    selected: String, sections: List<String>, onSection: (String) -> Unit, onSettings: () -> Unit,
    iconAccent: Color, homeRequester: FocusRequester, onHomeRight: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val sidebarWidth by animateDpAsState(if (expanded) 204.dp else 78.dp, tween(180), label = "sidebarWidth")
    val sidebarShape = RoundedCornerShape(topEnd = 18.dp, bottomEnd = 18.dp)
    Column(Modifier.fillMaxHeight().width(sidebarWidth).animateContentSize(tween(180))
        .background(Color(0xEE080D18), sidebarShape)
        .border(1.dp, MaxElectricCyan.copy(alpha = if (expanded) .26f else .16f), sidebarShape)
        .padding(vertical = 14.dp, horizontal = 6.dp), horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(0.dp)) {
            Text("MAX", color = Color(0xFFB9A7E8), fontSize = if (expanded) 20.sp else 16.sp, fontWeight = FontWeight.Black,
                letterSpacing = .5.sp, maxLines = 1)
            Text("STREAM", color = Color(0xFFE7EAF4), fontSize = if (expanded) 11.sp else 9.sp, fontWeight = FontWeight.Bold,
                letterSpacing = .8.sp, maxLines = 1)
        }
        SidebarButton("home", l("الرئيسية", "Home"), selected == "HOME", homeRequester, onHomeRight, iconAccent,
            expanded = expanded, onFocused = { expanded = it }) { onSection("HOME") }
        sections.forEach { kind -> SidebarButton(iconFor(kind), sidebarName(kind), selected == kind, iconAccent = iconAccent,
            expanded = expanded, onFocused = { expanded = it }) { onSection(kind) } }
        SidebarButton("settings", l("الإعدادات", "Settings"), false, iconAccent = iconAccent,
            expanded = expanded, onFocused = { expanded = it }, onClick = onSettings)
    }
}

private val profileSymbols = listOf("M", "★", "TV", "K", "S", "A")
private val profileColors = listOf(MaxRoyalPurple, MaxElectricCyan, MaxPurpleSoft, Color(0xFF3156A8), Color(0xFF2F8C78), Color(0xFF9A5B35))
private fun avatarSymbol(value: String, fallback: String): String = value.substringBefore('|').trim().ifBlank { fallback }
private fun avatarColorIndex(value: String): Int = value.substringAfter('|', "").toIntOrNull()?.coerceIn(0, profileColors.lastIndex) ?: 0
private fun avatarValue(symbol: String, colorIndex: Int) = "${symbol.take(4)}|${colorIndex.coerceIn(0, profileColors.lastIndex)}"

@Composable private fun ProfileAvatar(profile: ViewerProfile, size: androidx.compose.ui.unit.Dp = 42.dp) {
    val fallback = profile.name.trim().firstOrNull()?.uppercase() ?: "؟"
    val symbol = avatarSymbol(profile.avatar, fallback)
    val color = profileColors[avatarColorIndex(profile.avatar)]
    Box(Modifier.size(size).background(color.copy(alpha = .88f), CircleShape), contentAlignment = Alignment.Center) {
        Text(symbol.take(2), color = Color.White, fontSize = (size.value * .36f).sp, fontWeight = FontWeight.Black)
    }
}

@Composable private fun ProfileAvatarPicker(value: String, onChange: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(l("الرمز واللون", "Symbol and color"), color = MaxMutedText, fontSize = 11.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            profileSymbols.forEach { symbol ->
                MsButton(symbol, Modifier.size(width = 42.dp, height = 32.dp), textSize = 12.sp,
                    containerColor = if (avatarSymbol(value, "") == symbol) MaxRoyalPurple.copy(alpha = .8f) else MaxNavy,
                    onClick = { onChange(avatarValue(symbol, avatarColorIndex(value))) })
            }
            profileColors.forEachIndexed { index, color ->
                MsButton(" ", Modifier.size(28.dp), containerColor = color,
                    onClick = { onChange(avatarValue(avatarSymbol(value, "M"), index)) })
            }
        }
    }
}

@Composable private fun ProfileDialog(
    profiles: List<ViewerProfile>, activeProfileId: String, vm: MainViewModel,
    onSettings: () -> Unit, onClose: () -> Unit
) {
    var newName by remember { mutableStateOf("") }
    var newAvatar by remember { mutableStateOf(avatarValue("M", 0)) }
    var editingId by remember { mutableStateOf<String?>(null) }
    var editingName by remember { mutableStateOf("") }
    var editingAvatar by remember { mutableStateOf(avatarValue("M", 0)) }
    var deleteConfirmId by remember { mutableStateOf<String?>(null) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.widthIn(min = 430.dp, max = 700.dp)
            .background(MaxNavySurface.copy(alpha = .97f), RoundedCornerShape(20.dp))
            .border(1.dp, MaxElectricCyan.copy(alpha = .55f), RoundedCornerShape(20.dp)).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(l("من سيشاهد الآن؟", "Who's watching?"), color = MaxText, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text(l("اختر ملف المشاهد أو أضف ملفاً جديداً. المفضلة والمتابعة محفوظتان لكل ملف.", "Choose a viewer profile or add one. Favorites and watch history are kept per profile."), color = MaxMutedText, fontSize = 13.sp)
            profiles.forEach { profile ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    ProfileAvatar(profile)
                    MsButton((if (profile.id == activeProfileId) "✓  " else "") + profile.name,
                        Modifier.weight(1f).height(48.dp),
                        containerColor = if (profile.id == activeProfileId) MaxRoyalPurple.copy(alpha = .62f) else MaxNavy,
                        onClick = { vm.switchProfile(profile.id); onClose() })
                    MsButton(l("تعديل", "Edit"), Modifier.height(42.dp), onClick = {
                        editingId = profile.id
                        editingName = profile.name
                        editingAvatar = profile.avatar.ifBlank { avatarValue(avatarSymbol("", profile.name.trim().firstOrNull()?.uppercase() ?: "M"), 0) }
                    })
                    if (profile.id != "main") {
                        MsButton(l("حذف", "Delete"), Modifier.height(42.dp),
                            containerColor = Color(0xFF7D304A).copy(alpha = .78f), onClick = {
                                deleteConfirmId = profile.id
                            })
                    }
                }
                if (editingId == profile.id) {
                    MsField(l("الاسم الجديد", "New name"), editingName, { editingName = it }, Modifier.fillMaxWidth())
                    ProfileAvatarPicker(editingAvatar) { editingAvatar = it }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MsButton(l("حفظ", "Save"), Modifier.height(42.dp), enabled = editingName.isNotBlank(), onClick = {
                            vm.prefs.renameProfile(profile.id, editingName)
                            vm.prefs.updateProfileAvatar(profile.id, editingAvatar)
                            editingId = null
                        })
                        MsButton(l("إلغاء", "Cancel"), Modifier.height(42.dp), onClick = { editingId = null })
                    }
                }
            }
            MsField(l("اسم البروفايل الجديد", "New profile name"), newName, { newName = it }, Modifier.fillMaxWidth())
            ProfileAvatarPicker(newAvatar) { newAvatar = it }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MsButton(l("إضافة بروفايل", "Add profile"), Modifier.height(42.dp), enabled = newName.isNotBlank(), onClick = { vm.prefs.addProfile(newName, newAvatar); newName = "" })
                MsButton(l("الإعدادات", "Settings"), Modifier.height(42.dp), onClick = { onClose(); onSettings() })
                MsButton(l("إغلاق", "Close"), Modifier.height(42.dp), onClick = onClose)
            }
        }
    }
    deleteConfirmId?.let { id ->
        val profile = profiles.find { it.id == id }
        if (profile != null) Dialog(onDismissRequest = { deleteConfirmId = null }) {
            Column(Modifier.widthIn(min = 360.dp, max = 500.dp)
                .background(MaxNavySurface.copy(alpha = .98f), RoundedCornerShape(18.dp))
                .border(1.dp, Color(0xFFB94A68), RoundedCornerShape(18.dp)).padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(l("حذف البروفايل؟", "Delete profile?"), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(l("سيتم حذف مفضلة وسجل مشاهدة «${profile.name}» نهائياً.", "Favorites and watch history for “${profile.name}” will be deleted."), color = MaxMutedText, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MsButton(l("حذف نهائياً", "Delete permanently"), Modifier.height(42.dp),
                        containerColor = Color(0xFF8C3150), onClick = {
                            vm.prefs.deleteProfile(id)
                            deleteConfirmId = null
                        })
                    MsButton(l("إلغاء", "Cancel"), Modifier.height(42.dp), onClick = { deleteConfirmId = null })
                }
            }
        }
    }
}

@Composable private fun TopProfileButton(canFocus: Boolean, requester: FocusRequester? = null,
    onDown: FocusRequester? = null, onClick: () -> Unit) {
    val shape = CircleShape
    Button(onClick = onClick,
    modifier = Modifier.size(34.dp).shadow(4.dp, shape)
            .then(if (requester == null) Modifier else Modifier.focusRequester(requester))
            .border(1.dp, MaxPurpleSoft.copy(alpha = .55f), shape)
            .focusProperties { this.canFocus = canFocus; if (onDown != null) down = onDown },
        shape = ButtonDefaults.shape(shape, shape, shape, shape, shape),
        colors = ButtonDefaults.colors(containerColor = MaxNavySurface.copy(alpha = .82f), contentColor = Color.White,
            focusedContainerColor = MaxNavySurface.copy(alpha = .92f), focusedContentColor = Color.White),
        contentPadding = PaddingValues(0.dp)) {
        PremiumIcon("profile", Modifier.size(22.dp), Color.White)
    }
}

@Composable private fun TopSearchBox(value: String, requester: FocusRequester? = null,
    onRight: FocusRequester? = null, onDown: FocusRequester? = null,
    onVoiceSearch: () -> Unit = {},
    onValueChange: (String) -> Unit) {
    val keyboard = LocalSoftwareKeyboardController.current
    var focused by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    val micRequester = remember { FocusRequester() }
    val shape = RoundedCornerShape(22.dp)
    Box(Modifier.width(215.dp).height(32.dp).clip(shape)
        .background(MaxNavySurface.copy(alpha = .82f))
        .border(1.dp, if (focused) LocalAccent.current else MaxPurpleSoft.copy(alpha = .55f), shape)
        .focusGroup(), contentAlignment = Alignment.CenterStart) {
        BasicTextField(value, onValueChange, readOnly = !editing, singleLine = true,
            textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
            keyboardOptions = KeyboardOptions.Default,
            modifier = Modifier.fillMaxWidth()
                .then(if (requester == null) Modifier else Modifier.focusRequester(requester))
                .focusProperties {
                    right = micRequester
                    if (onDown != null) down = onDown
                }
                .onFocusChanged {
                focused = it.isFocused
                if (!it.isFocused) { editing = false; keyboard?.hide() }
            }
                .onPreviewKeyEvent { event ->
                    if (focused && event.type == KeyEventType.KeyDown && (event.key == Key.DirectionCenter || event.key == Key.Enter)) {
                        editing = true
                        keyboard?.show(); true
                    } else false
                },
                decorationBox = { inner ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 13.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    PremiumIcon("search", Modifier.size(19.dp), LocalAccent.current)
                    Box(Modifier.weight(1f).padding(end = 30.dp)) {
                        if (value.isBlank()) Text(l("بحث", "Search"), color = MaxMutedText, fontSize = 12.sp)
                        inner()
                    }
                }
            })
        Button(onClick = onVoiceSearch,
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 2.dp).size(27.dp)
                .focusRequester(micRequester)
                .focusProperties {
                    if (onRight != null) right = onRight
                    if (requester != null) left = requester
                    if (onDown != null) down = onDown
                },
            shape = ButtonDefaults.shape(CircleShape, CircleShape, CircleShape, CircleShape, CircleShape),
            colors = ButtonDefaults.colors(containerColor = Color.Transparent, contentColor = LocalAccent.current,
                focusedContainerColor = LocalAccent.current.copy(alpha = .30f), focusedContentColor = Color.White),
            contentPadding = PaddingValues(0.dp)) {
            PremiumIcon("mic", Modifier.size(16.dp), LocalAccent.current)
        }
    }
}

@Composable private fun SidebarButton(icon: String, label: String, selected: Boolean,
    requester: FocusRequester? = null, onRight: (() -> Unit)? = null, iconAccent: Color = MaxElectricCyan,
    expanded: Boolean = false, onFocused: (Boolean) -> Unit = {}, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    val iconName = icon
    val keyModifier = if (onRight != null) Modifier.onKeyEvent {
        if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionRight) { onRight(); true } else false
    } else Modifier
    Box(Modifier.fillMaxWidth().height(50.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.matchParentSize().padding(horizontal = 4.dp, vertical = 4.dp).offset(y = 3.dp)
            .background(Color(0x66000000), shape))
        Button(onClick = onClick,
            modifier = keyModifier
                .then(if (requester == null) Modifier else Modifier.focusRequester(requester))
                .fillMaxWidth().height(46.dp).shadow(if (focused) 7.dp else 3.dp, shape)
                .onFocusChanged { focused = it.hasFocus; onFocused(it.hasFocus) }
                .maxNeonBorder(focused, 2.dp, 12.dp),
            shape = ButtonDefaults.shape(shape, shape, shape, shape, shape),
            colors = ButtonDefaults.colors(
                containerColor = if (selected) MaxRoyalPurple.copy(alpha = .72f) else Color(0x66121C35), contentColor = MaxText,
                focusedContainerColor = MaxRoyalPurple.copy(alpha = .98f), focusedContentColor = Color.White),
            contentPadding = PaddingValues(0.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                PremiumIcon(iconName, Modifier.size(25.dp), if (selected) iconAccent else Color(0xFFB8B9C8))
                if (expanded) Text(label, color = if (selected) Color.White else Color(0xFFD0D2DE), fontSize = 14.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable private fun TopSettingsButton(canFocus: Boolean, onClick: () -> Unit) {
    val shape = CircleShape
    Button(onClick = onClick,
        modifier = Modifier.size(34.dp).shadow(4.dp, shape)
            .focusProperties { this.canFocus = canFocus },
        shape = ButtonDefaults.shape(shape, shape, shape, shape, shape),
        colors = ButtonDefaults.colors(containerColor = MaxNavySurface.copy(alpha = .72f), contentColor = Color.White,
            focusedContainerColor = LocalAccent.current, focusedContentColor = Color.White),
        contentPadding = PaddingValues(0.dp)) {
        PremiumIcon("settings", Modifier.size(22.dp), Color.White)
    }
}

@Composable private fun SectionTilesRow(sections: List<String>, selected: String, iconAccent: Color, onSection: (String) -> Unit,
    firstRequester: FocusRequester? = null) {
    LazyRow(Modifier.fillMaxWidth().focusGroup(), contentPadding = PaddingValues(horizontal = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        items(sections.filter { it in listOf("LIVE", "VOD", "SERIES", "FAVORITES") }, key = { it }) { kind ->
            SectionTile(kind, selected == kind, iconAccent,
                requester = if (kind == sections.firstOrNull { it in listOf("LIVE", "VOD", "SERIES", "FAVORITES") }) firstRequester else null) { onSection(kind) }
        }
    }
}

@Composable private fun SectionTile(kind: String, selected: Boolean, iconAccent: Color, requester: FocusRequester? = null, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.width(142.dp).height(52.dp)
        .then(if (requester == null) Modifier else Modifier.focusRequester(requester))
        .maxNeonBorder(selected, 2.dp, 9.dp),
        shape = ButtonDefaults.shape(RoundedCornerShape(9.dp), RoundedCornerShape(9.dp), RoundedCornerShape(9.dp), RoundedCornerShape(9.dp), RoundedCornerShape(9.dp)),
        scale = ButtonDefaults.scale(1f, 1.035f, 1f, 1f, 1f),
        colors = ButtonDefaults.colors(containerColor = if (selected) MaxRoyalPurple.copy(alpha = .72f) else Color(0x88141F3A), contentColor = MaxText,
            focusedContainerColor = MaxRoyalPurple, focusedContentColor = Color.White),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PremiumIcon(iconFor(kind), Modifier.size(22.dp), iconAccent)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(sidebarName(kind), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(when (kind) { "LIVE" -> l("القنوات", "Channels"); "VOD" -> l("الأفلام", "Movies"); "SERIES" -> l("الحلقات", "Shows"); else -> l("اختياراتك", "Your picks") },
                    fontSize = 9.sp, color = Color.White.copy(alpha = .78f), maxLines = 1)
            }
        }
    }
}

@Composable private fun shortLabel(label: String): String = when (label) {
    l("البث المباشر", "Live TV") -> l("مباشر", "Live")
    l("المسلسلات", "Series") -> l("مسلسلات", "Series")
    l("المفضلة", "Favorites") -> l("مفضلة", "Favorites")
    l("الإعدادات", "Settings") -> l("إعدادات", "Settings")
    else -> label
}

private fun iconFor(kind: String): String = when (kind) {
    "LIVE" -> "live"; "VOD" -> "movie"; "SERIES" -> "series"; "FAVORITES" -> "favorite"; "SEARCH" -> "search"; else -> "settings"
}

private fun sortLabel(value: String): String = when (value) {
    "ADDED" -> "الأحدث"
    "ALPHA" -> "أبجدي"
    "RATING" -> "التقييم"
    else -> "المزود"
}

@Composable private fun sidebarName(kind: String): String = when (kind) {
    "LIVE" -> l("مباشر", "Live")
    "VOD" -> l("أفلام", "Movies")
    "SERIES" -> l("مسلسلات", "Series")
    "FAVORITES" -> l("مفضلة", "Favorites")
    "SEARCH" -> l("بحث", "Search")
    else -> l("إعدادات", "Settings")
}

@Composable private fun ShowcaseRow(
    source: String, title: String, entries: List<MediaEntry>, restoreId: String?, onFocus: (MediaEntry) -> Unit, onDetail: (MediaEntry) -> Unit,
    initialRequester: FocusRequester? = null
) {
    LaunchedEffect(source, restoreId, entries) {
        if (restoreId != null && entries.any { it.id == restoreId }) {
            kotlinx.coroutines.delay(120)
            runCatching { initialRequester?.requestFocus() }
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp))
        LazyRow(Modifier.fillMaxWidth().focusGroup(), contentPadding = PaddingValues(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(entries, key = { it.id }) { entry ->
                val requester = when {
                    restoreId != null && entry.id == restoreId -> initialRequester
                    restoreId == null && entry == entries.firstOrNull() -> initialRequester
                    else -> null
                }
                ShowcaseCard(entry, onFocus, requester) { onDetail(entry) }
            }
        }
    }
}

@Composable private fun ShowcaseCard(entry: MediaEntry, onFocus: (MediaEntry) -> Unit,
    initialRequester: FocusRequester? = null, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(9.dp)
    Button(onClick = onClick,
        modifier = Modifier.width(132.dp).height(160.dp)
            .then(if (initialRequester == null) Modifier else Modifier.focusRequester(initialRequester))
            .onFocusChanged {
            focused = it.hasFocus
            if (it.hasFocus) onFocus(entry)
        }.border(if (focused) 2.dp else 1.dp,
            if (focused) MaxElectricCyan else Color(0x334A5A7A), shape)
            .maxNeonBorder(focused, 2.dp, 9.dp),
        shape = ButtonDefaults.shape(shape, shape, shape, shape, shape),
        scale = ButtonDefaults.scale(1f, 1.04f, 1f, 1f, 1f),
        colors = ButtonDefaults.colors(containerColor = MaxNavySurface, contentColor = MaxText,
            focusedContainerColor = MaxRoyalPurple.copy(alpha = .22f), focusedContentColor = Color.White),
        contentPadding = PaddingValues(6.dp)) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            AsyncImage(entry.poster.ifBlank { null }, entry.title, Modifier.fillMaxWidth().height(112.dp),
                contentScale = ContentScale.Crop)
            Text(entry.title, fontSize = 12.sp, lineHeight = 15.sp, maxLines = 2,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
            if (entry.rating > 0) Text("★ %.1f".format(entry.rating), color = Color(0xFFF6D58F), fontSize = 10.sp)
        }
    }
}

@Composable private fun FeaturedHero(entry: MediaEntry?, index: Int, total: Int, sourceLabel: String,
    onSelect: (MediaEntry) -> Unit) {
    if (entry == null) return
    Box(Modifier.fillMaxWidth().height(292.dp)) {
        // The full-screen backdrop is rendered once by MainActivity from the focused hero item.
        // Keeping the hero surface transparent prevents a second, duplicated poster image.
        Crossfade(entry, animationSpec = tween(450), label = "heroContent") { item ->
            Column(Modifier.align(Alignment.CenterStart).widthIn(max = 590.dp).padding(horizontal = 28.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(sourceLabel, color = LocalAccent.current, fontSize = 11.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.Bold)
                Text(item.title, color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(item.year.takeIf(String::isNotBlank), item.genre.takeIf(String::isNotBlank),
                    if (item.rating > 0) "★ %.1f".format(item.rating) else null).joinToString("  ·  "), color = Color(0xFFE8D89D), fontSize = 13.sp)
                Text(item.overview.ifBlank { l("اكتشف تفاصيل هذا العمل الآن.", "Discover this title now.") }, color = Color(0xFFE1E7F1),
                    fontSize = 14.sp, lineHeight = 20.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                val moreShape = RoundedCornerShape(16.dp)
                Button(onClick = { onSelect(item) },
                    modifier = Modifier.wrapContentWidth().height(42.dp).defaultMinSize(minWidth = 142.dp)
                        .border(1.dp, MaxPurpleSoft.copy(alpha = .75f), moreShape),
                    shape = ButtonDefaults.shape(moreShape, moreShape, moreShape, moreShape, moreShape),
                    colors = ButtonDefaults.colors(
                        containerColor = MaxNavySurface.copy(alpha = .88f), contentColor = Color.White,
                        focusedContainerColor = LocalAccent.current, focusedContentColor = Color.White
                    ),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp)) {
                    Text(l("تشغيل / التفاصيل", "Play / Details"), fontSize = 14.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Row(Modifier.align(Alignment.BottomEnd).padding(16.dp), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${(index + 1).coerceAtMost(total)}/$total", color = Color.White.copy(alpha = .85f), fontSize = 10.sp, fontWeight = FontWeight.Bold)
            repeat(total) { dot -> Box(Modifier.size(if (dot == index) 18.dp else 6.dp, 6.dp)
                .background(if (dot == index) LocalAccent.current else Color.White.copy(alpha = .75f), RoundedCornerShape(4.dp))) }
        }
    }
}

@Composable private fun categoryName(category: Category): String = when (category.id) {
    "__RECENT__" -> if (category.kind == "LIVE") l("شوهدت مؤخراً", "Recently watched") else l("المضافة حديثاً", "Recently added")
    "__CONTINUE__" -> l("متابعة المشاهدة", "Continue watching")
    "__FAVORITES__" -> l("المفضلة", "Favorites")
    else -> category.name
}

@Composable private fun Hero(entry: MediaEntry?) {
    Row(Modifier.fillMaxWidth().height(108.dp).padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(entry?.title ?: l("اكتشف ما تريد مشاهدته", "Discover your next watch"), color = Color.White,
                fontSize = 23.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            val meta = entry?.let { item ->
                listOfNotNull(item.year.takeIf(String::isNotBlank), item.genre.takeIf(String::isNotBlank),
                    if (item.rating > 0) "★ %.1f %s".format(item.rating, item.ratingSource) else null)
                    .joinToString("  ·  ").ifBlank { sectionName(item.kind) }
            } ?: l("أفلام ومسلسلات من اشتراكك", "Movies and series from your subscription")
            Text(meta, color = LocalAccent.current, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(entry?.overview?.ifBlank { l("لا يتوفر وصف لهذا العنصر.", "No description is available.") }
                ?: l("انتقل بين العناصر لعرض التفاصيل، ثم اضغط لفتحها.", "Browse to preview details, then select to open."),
                maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, lineHeight = 16.sp, color = Color(0xFFB6C0D4))
        }
        Artwork(entry?.poster.orEmpty(), entry?.title.orEmpty(), Modifier.width(65.dp).fillMaxHeight(), live = false)
    }
}

@Composable private fun Artwork(url: String, title: String, modifier: Modifier, live: Boolean) {
    Box(modifier.clip(RoundedCornerShape(6.dp)).background(Brush.linearGradient(listOf(
        Color(0xFF25304A), Color(0xFF171C2D)))), contentAlignment = Alignment.Center) {
        Text(title.firstOrNull()?.toString() ?: "M", color = Color(0xFF7585AB),
            fontSize = if (live) 19.sp else 27.sp, fontWeight = FontWeight.Medium)
        AsyncImage(url.ifBlank { null }, title.ifBlank { null }, contentScale = if (live) ContentScale.Fit else ContentScale.Crop,
            modifier = Modifier.fillMaxSize().then(if (live) Modifier.padding(3.dp) else Modifier))
    }
}

@Composable private fun MediaRow(entry: MediaEntry, settings: AppSettings, onFocus: () -> Unit,
    modifier: Modifier = Modifier, selectedLive: Boolean = false, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val live = entry.kind == "LIVE"
    val height = if (live) 64.dp else when (settings.cardSize) { "SMALL" -> 84.dp; "LARGE" -> 132.dp; else -> 108.dp }
    val imageHeight = height - if (live) 12.dp else 16.dp
    val imageWidth = if (live) 40.dp else if (settings.cardShape == "PORTRAIT") imageHeight * .66f else imageHeight * 1.6f
    val shape = RoundedCornerShape(8.dp)
    Button(onClick = onClick,
        modifier = modifier.fillMaxWidth().height(height).onFocusChanged {
            focused = it.hasFocus
            if (it.hasFocus) onFocus()
        }.border(if (focused || selectedLive) 2.dp else 1.dp,
            when { focused -> LocalAccent.current; selectedLive -> MaxRoyalPurple; else -> Color(0xFF2B354A) }, shape)
            .maxNeonBorder(focused, 2.dp, 8.dp),
        shape = ButtonDefaults.shape(shape, shape, shape, shape, shape),
        scale = ButtonDefaults.scale(1f, 1.018f, 1f, 1f, 1f),
        colors = ButtonDefaults.colors(containerColor = if (selectedLive) MaxRoyalPurple.copy(alpha = .22f) else Color(0xED151E2D), contentColor = Color(0xFFE7EDF8),
            focusedContainerColor = LocalAccent.current.copy(alpha = .17f), focusedContentColor = Color.White),
        contentPadding = PaddingValues(8.dp)) {
        Artwork(entry.poster, entry.title, Modifier.width(imageWidth).height(imageHeight), live)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(entry.title, fontSize = if (live) 13.sp else 17.sp, lineHeight = if (live) 17.sp else 21.sp,
                fontWeight = if (live) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = if (live) 2 else 1, overflow = TextOverflow.Ellipsis)
            if (!live) {
                val meta = listOf(entry.year, entry.genre).filter(String::isNotBlank).joinToString(" · ")
                if (meta.isNotBlank()) Text(meta, color = Color(0xFF9EACC3), fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (entry.rating > 0) Text("★ %.1f %s".format(entry.rating, entry.ratingSource),
                    color = LocalAccent.current, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (live) Text("LIVE", modifier = Modifier.padding(start = 8.dp), color = LocalAccent.current,
            fontSize = 9.sp, letterSpacing = .7.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable private fun FavoriteButton(entry: MediaEntry, onFocus: () -> Unit, onClick: () -> Unit) {
    val description = if (entry.favorite) l("إزالة من المفضلة", "Remove from favorites") else l("إضافة إلى المفضلة", "Add to favorites")
    MsButton(if (entry.favorite) "♥" else "♡", Modifier.width(46.dp).height(46.dp)
        .semantics { contentDescription = description }
        .onFocusChanged { if (it.hasFocus) onFocus() }, onClick = onClick)
}

@Composable private fun GridPlaceholderCard(settings: AppSettings) {
    val shape = RoundedCornerShape(9.dp)
    // Match MediaGridCard's measured height so a Paging placeholder never causes
    // the following cards to reflow while the next page is being loaded.
    BoxWithConstraints(Modifier.fillMaxWidth().padding(6.dp)) {
        val artworkHeight = if (settings.cardShape == "PORTRAIT") {
            (maxWidth * 1.28f).coerceIn(112.dp, 205.dp)
        } else {
            (maxWidth * .68f).coerceIn(70.dp, 128.dp)
        }
        Column(Modifier.fillMaxWidth().height(artworkHeight + 58.dp)
            .background(MaxNavySurface.copy(alpha = .22f), shape)
            .padding(6.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Box(Modifier.fillMaxWidth().height(artworkHeight).background(Color.White.copy(alpha = .035f), shape))
            Box(Modifier.fillMaxWidth(.78f).height(10.dp).background(Color.White.copy(alpha = .045f), RoundedCornerShape(4.dp)))
            Box(Modifier.fillMaxWidth(.52f).height(8.dp).background(Color.White.copy(alpha = .035f), RoundedCornerShape(4.dp)))
        }
    }
}

@Composable private fun MediaGridCard(entry: MediaEntry, settings: AppSettings, onFocus: () -> Unit,
    modifier: Modifier = Modifier, onLongClick: (() -> Unit)? = null, continueCard: Boolean = false,
    onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    var longPressTriggered by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(9.dp)
    Box(Modifier.fillMaxWidth()) {
    Button(onClick = onClick,
        modifier = modifier.fillMaxWidth().onPreviewKeyEvent { event ->
            if (onLongClick == null || (event.key != Key.DirectionCenter && event.key != Key.Enter)) return@onPreviewKeyEvent false
            when (event.type) {
                KeyEventType.KeyDown -> {
                    if (event.nativeKeyEvent.repeatCount > 0 && !longPressTriggered) {
                        longPressTriggered = true
                        onLongClick()
                    }
                    longPressTriggered
                }
                KeyEventType.KeyUp -> {
                    val consumed = longPressTriggered
                    longPressTriggered = false
                    consumed
                }
                else -> false
            }
        }.onFocusChanged {
            focused = it.hasFocus
            if (it.hasFocus) onFocus()
        }.border(if (focused) if (continueCard) 3.dp else 2.dp else 1.dp,
            if (focused) if (continueCard) Color.White else MaxElectricCyan else Color(0x334A5A7A), shape)
            .maxNeonBorder(focused, if (continueCard) 3.dp else 2.dp, 9.dp),
        shape = ButtonDefaults.shape(shape, shape, shape, shape, shape),
        scale = ButtonDefaults.scale(1f, 1.025f, 1f, 1f, 1f),
        colors = ButtonDefaults.colors(containerColor = MaxNavySurface, contentColor = MaxText,
            focusedContainerColor = MaxRoyalPurple.copy(alpha = .22f), focusedContentColor = Color.White),
        contentPadding = PaddingValues(6.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // Size artwork from the actual cell width; never reserve a fixed horizontal image width.
            val artworkHeight = if (settings.cardShape == "PORTRAIT") {
                (maxWidth * 1.28f).coerceIn(112.dp, 205.dp)
            } else {
                (maxWidth * .68f).coerceIn(70.dp, 128.dp)
            }
            Column(Modifier.fillMaxWidth()) {
                Box(Modifier.fillMaxWidth().height(artworkHeight)) {
                    Artwork(entry.poster, entry.title, Modifier.fillMaxSize(), live = false)
                    if (entry.rating > 0) Text("★ %.1f".format(entry.rating), color = Color(0xFFF6D58F),
                        fontSize = 10.sp, lineHeight = 12.sp,
                        modifier = Modifier.align(Alignment.BottomStart).padding(5.dp)
                            .background(Color(0xE0101622), RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 3.dp))
                    if (entry.favorite) Text("♥", color = LocalAccent.current, fontSize = 12.sp,
                        modifier = Modifier.align(Alignment.TopEnd).padding(5.dp)
                            .background(Color(0xE0101622), RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 2.dp))
                }
                Spacer(Modifier.height(7.dp))
                Text(entry.title, modifier = Modifier.fillMaxWidth().height(34.dp), fontSize = 13.sp,
                    lineHeight = 17.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(3.dp))
                Text(listOf(entry.year, entry.genre).filter(String::isNotBlank).joinToString(" · ")
                    .ifBlank { sectionName(entry.kind) }, modifier = Modifier.fillMaxWidth(),
                    color = Color(0xFF9AA9C2), fontSize = 10.sp, lineHeight = 14.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    if (continueCard && focused && onLongClick != null) {
        MsButton("×", Modifier.align(Alignment.TopEnd).size(30.dp), textSize = 18.sp,
            containerColor = Color(0xCC7D304A), onClick = onLongClick)
    }
    }
}

@Composable private fun LoadingLabel() {
    Text(l("تحميل…", "Loading…"), color = LocalAccent.current, fontSize = 12.sp, modifier = Modifier.padding(12.dp))
}

@Composable private fun RetryCatalog(onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(l("تعذر تحميل المحتوى", "Unable to load content"), color = Color(0xFFB9C3D5), fontSize = 13.sp)
        MsButton(l("إعادة المحاولة", "Retry"), onClick = onClick)
    }
}

@Composable private fun EmptyCatalog(section: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(if (section == "FAVORITES") l("المفضلة فارغة", "No favorites yet") else l("لا توجد نتائج", "No results"),
            color = Color(0xFFE5EBF6), fontSize = 17.sp, fontWeight = FontWeight.Medium)
        Text(when (section) {
            "FAVORITES" -> l("استخدم زر القلب بجانب العنصر لإضافته هنا.", "Use the heart beside an item to save it here.")
            "SEARCH" -> l("جرّب البحث بعنوان آخر.", "Try a different title.")
            else -> l("اختر تصنيفاً آخر أو حدّث الاشتراك.", "Choose another category or refresh your subscription.")
        }, color = Color(0xFF96A5BE), fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
