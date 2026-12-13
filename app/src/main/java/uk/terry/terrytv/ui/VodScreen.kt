@file:OptIn(ExperimentalTvMaterial3Api::class)

package uk.terry.terrytv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import uk.terry.terrytv.data.Episode
import uk.terry.terrytv.data.SeriesItem
import uk.terry.terrytv.data.VodItem
import uk.terry.terrytv.data.episodeKey
import uk.terry.terrytv.data.movieKey
import androidx.compose.material3.Text as M3Text

/** One poster in a grid: a film or a series, shown the same way. */
private data class Poster(
    val id: Int,
    val name: String,
    val image: String?,
    val year: String?,
    val rating: String?,
    val progress: Float?,
    val favourite: Boolean = false,
    val isNew: Boolean = false,
    val watched: Boolean = false,
)

/** Films or Series: category rail on the left, poster grid on the right (v0.4). */
@Composable
fun VodScreen(vm: AppViewModel, kind: VodKind) {
    val data by vm.vodData.collectAsState()
    val refreshing by vm.vodRefreshing.collectAsState()
    val resume by vm.resumePoints.collectAsState()
    val selectedMap by vm.vodCategory.collectAsState()
    val queryMap by vm.vodQuery.collectAsState()
    val favs by vm.vodFavourites.collectAsState()
    val watchedSet by vm.vodWatched.collectAsState()
    val history by vm.vodHistory.collectAsState()
    val vodHidden by vm.vodHidden.collectAsState()
    val vodOrder by vm.vodOrder.collectAsState()
    val cols by vm.posterCols.collectAsState()

    val rail = remember(kind, data, resume, favs, history, vodHidden, vodOrder) { vm.vodRail(kind, data, resume) }
    val selected = selectedMap[kind]?.takeIf { s -> rail.any { it.id == s } }
        ?: rail.firstOrNull { it.id == VOD_CONTINUE }?.id
        ?: VOD_NEW
    val query = queryMap[kind].orEmpty()

    val sortMap by vm.vodSort.collectAsState()
    val unwatchedMap by vm.unwatchedOnly.collectAsState()
    val sort = sortMap[kind] ?: AppViewModel.VodSort.Added
    val unwatchedOnly = unwatchedMap[kind] ?: false
    val films = remember(kind, data, resume, selected, query, favs, sort, unwatchedOnly, watchedSet, history) {
        if (kind == VodKind.Films) vm.arrange(kind, selected, vm.filmsFor(selected, data, resume, query),
            { movieKey(it.id) }, { it.name }, { it.year }, { it.rating }, { it.added }) else emptyList()
    }
    val shows = remember(kind, data, resume, selected, query, favs, sort, unwatchedOnly, watchedSet, history) {
        if (kind == VodKind.Series) vm.arrange(kind, selected, vm.seriesFor(selected, data, resume, query),
            { "s:${it.id}" }, { it.name }, { it.year }, { it.rating }, { it.added }) else emptyList()
    }
    val posters = remember(films, shows, resume, favs, watchedSet) {
        val byKey = resume.associateBy { it.key }
        if (kind == VodKind.Films) {
            films.map { Poster(it.id, it.name, vm.posterUrl(it.poster), it.year, it.rating, byKey[movieKey(it.id)]?.fraction, favourite = "m:${it.id}" in favs, watched = movieKey(it.id) in watchedSet, isNew = isRecent(it.added)) }
        } else {
            val seriesWithResume = resume.mapNotNull { it.seriesId }.toSet()
            shows.map {
                Poster(
                    it.id, it.name, vm.posterUrl(it.cover), it.year, it.rating,
                    if (it.id in seriesWithResume) -1f else null,
                    favourite = "s:${it.id}" in favs,
                    isNew = vm.isNewForFavourite(it) || isRecent(it.added),
                )
            }
        }
    }

    var quick by remember { mutableStateOf<Poster?>(null) }
    val posterRequesters = remember(kind) { mutableMapOf<Int, FocusRequester>() }
    var jumpTo by remember { mutableStateOf<Int?>(null) }
    var focusBack by remember { mutableIntStateOf(0) }
    val gridState = rememberLazyGridState()
    val targetFocus = remember { FocusRequester() }
    val targetIndex = posters.indexOfFirst { it.id == vm.vodLastFocused[kind] }.coerceAtLeast(0)

    BackHandler { vm.goHome() }

    Column(Modifier.fillMaxSize().background(TT.Bg)) {
        AppHeader(vm, if (kind == VodKind.Films) Tab.Films else Tab.Series)

        if (data == null || rail.isEmpty()) {
            CenterMessage(
                if (refreshing) "Loading ${kind.name.lowercase()}…" else "No ${kind.name.lowercase()} on this server",
                Modifier.weight(1f).fillMaxWidth(),
            )
        } else {
            Row(
                Modifier.weight(1f).fillMaxWidth().padding(start = 28.dp, end = 28.dp, top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                LazyColumn(Modifier.width(156.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    items(rail, key = { it.id }) { cat ->
                        val isSel = cat.id == selected
                        TvTile(
                            onClick = { vm.selectVodCategory(kind, cat.id) },
                            selected = isSel,
                            selectedColor = TT.Accent,
                            radius = 8.dp,
                            modifier = Modifier.fillMaxWidth().onFocusChanged {
                                if (it.isFocused) vm.selectVodCategory(kind, cat.id)
                            },
                        ) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                val icon = when (cat.id) {
                                    VOD_SEARCH -> "⌕ "
                                    VOD_CONTINUE -> "▶ "
                                    VOD_FAVS -> "★ "
                                    VOD_HISTORY -> "⟲ "
                                    else -> ""
                                }
                                Text(
                                    icon + cat.name,
                                    color = if (isSel) Color.White else TT.Soft,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (cat.id != VOD_SEARCH) {
                                    Text("${cat.count}", color = if (isSel) Color.White else TT.Dim, fontSize = 10.sp)
                                }
                            }
                        }
                    }
                }

                Column(Modifier.weight(1f).fillMaxHeight()) {
                    if (selected == VOD_SEARCH) {
                        TvTextField(
                            value = query,
                            onValueChange = { vm.setVodQuery(kind, it) },
                            label = "Search ${kind.name.lowercase()}",
                            placeholder = "Press OK to type a title",
                            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        )
                        // v0.5.3: recent searches, one press to run again.
                        val recentMap by vm.vodSearches.collectAsState()
                        val recent = recentMap[kind.name].orEmpty()
                        if (recent.isNotEmpty() && query.trim().length < 2) {
                            Row(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("Recent", color = TT.Dim, fontSize = 11.sp)
                                recent.forEach { q ->
                                    TvTile(onClick = { vm.setVodQuery(kind, q) }, radius = 999.dp, restColor = TT.Raised, focusedColor = TT.CardFocus) {
                                        Text(q, color = TT.Soft, fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp))
                                    }
                                }
                            }
                        }
                    }
                    // v0.5.3: sort and Unwatched only, for category lists.
                    if (selected != VOD_SEARCH && selected != VOD_CONTINUE) {
                        Row(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (selected != VOD_NEW) {
                                TvTile(onClick = { vm.cycleVodSort(kind) }, radius = 999.dp, restColor = TT.Raised, focusedColor = TT.CardFocus) {
                                    Text("Sort: ${sort.label}", color = TT.Soft, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                                }
                            }
                            // v0.5.4: Surprise me - a random unwatched title from this list.
                            TvTile(onClick = { if (kind == VodKind.Films) vm.surpriseFilm(films) else vm.surpriseSeries(shows) }, radius = 999.dp, restColor = TT.Raised, focusedColor = TT.CardFocus) {
                                Text("🎲 Surprise me", color = TT.Soft, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                            }
                            TvTile(onClick = { vm.toggleUnwatchedOnly(kind) }, selected = unwatchedOnly, selectedColor = TT.Accent, radius = 999.dp, restColor = TT.Raised, focusedColor = TT.CardFocus) {
                                Text(if (unwatchedOnly) "✓ Unwatched only" else "Unwatched only", color = if (unwatchedOnly) Color.White else TT.Soft, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                            }
                        }
                    }
                    if (posters.isEmpty()) {
                        val msg = when (selected) {
                            VOD_SEARCH -> if (query.trim().length < 2) "Type at least two letters" else "Nothing found for \"$query\""
                            VOD_FAVS -> "No favourites yet. Hold OK on a poster to add it here."
                            else -> "Nothing here yet"
                        }
                        CenterMessage(msg, Modifier.fillMaxSize())
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(cols), // v0.5.4: 5, 6 or 7 per row from Settings
                            state = gridState,
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            itemsIndexed(posters, key = { _, p -> p.id }) { i, p ->
                                val req = posterRequesters.getOrPut(p.id) { FocusRequester() }
                                PosterTile(
                                    p = p,
                                    onClick = {
                                        vm.vodLastFocused[kind] = p.id
                                        if (selected == VOD_SEARCH) vm.rememberVodSearch(kind)
                                        if (kind == VodKind.Films) films.getOrNull(i)?.let { vm.openFilm(it) }
                                        else shows.getOrNull(i)?.let { vm.openSeries(it) }
                                    },
                                    // v0.5.4: hold OK for a quick menu (favourite, watched, details).
                                    onLongClick = { vm.vodLastFocused[kind] = p.id; quick = p },
                                    modifier = Modifier
                                        .then(if (i == targetIndex) Modifier.focusRequester(targetFocus) else Modifier)
                                        .focusRequester(req)
                                        .onFocusChanged { if (it.isFocused) vm.vodLastFocused[kind] = p.id }
                                        // v0.5.4: Rewind / Fast-forward jump to the previous / next letter.
                                        .onPreviewKeyEvent { ev ->
                                            val code = ev.nativeKeyEvent.keyCode
                                            if (code != android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD && code != android.view.KeyEvent.KEYCODE_MEDIA_REWIND) return@onPreviewKeyEvent false
                                            if (ev.type == KeyEventType.KeyDown) {
                                                if (sort != AppViewModel.VodSort.Name && selected !in listOf(VOD_SEARCH, VOD_CONTINUE, VOD_NEW, VOD_HISTORY)) {
                                                    vm.cycleVodSortTo(kind, AppViewModel.VodSort.Name)
                                                    vm.showToast("Sorted A to Z - press again to jump by letter")
                                                } else {
                                                    jumpTo = letterJump(posters, i, forward = code == android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD)
                                                }
                                            }
                                            true
                                        },
                                )
                            }
                        }
                    }
                }
            }
        }

        KeyHints("OK" to "Open", "Hold OK" to "More options", "Left" to "Categories", "Back" to "Live TV")
    }

    quick?.let { p ->
        val isFilm = kind == VodKind.Films
        val key = (if (isFilm) "m:" else "s:") + p.id
        val film = if (isFilm) films.firstOrNull { it.id == p.id } else null
        val show = if (!isFilm) shows.firstOrNull { it.id == p.id } else null
        val qFocus = remember { FocusRequester() }
        fun close() {
            quick = null
            focusBack++
        }
        BackHandler { close() }
        Box(Modifier.fillMaxSize().background(Color(0xB3070B16)), contentAlignment = Alignment.Center) {
            Column(Modifier.background(TT.Card, RoundedCornerShape(14.dp)).padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(p.name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                ActionButton("Details", true, {
                    quick = null
                    film?.let { vm.openFilm(it) } ?: show?.let { vm.openSeries(it) }
                }, Modifier.focusRequester(qFocus))
                if (film != null) {
                    val r = resume.firstOrNull { it.key == key }
                    ActionButton(if (r != null) "▶  Resume" else "▶  Play", false, { quick = null; vm.playFilm(film, fromStart = r == null) })
                }
                ActionButton(if (p.favourite) "★  Remove from favourites" else "☆  Add to favourites", false, {
                    vm.toggleVodFavourite(key, p.name)
                    close()
                })
                if (film != null) {
                    ActionButton(if (p.watched) "Mark as not watched" else "✓  Mark as watched", false, {
                        vm.setWatched(listOf(key), !p.watched, p.name)
                        close()
                    })
                }
            }
        }
        LaunchedEffect(p.id) {
            delay(50)
            runCatching { qFocus.requestFocus() }
        }
    }

    LaunchedEffect(jumpTo) {
        val idx = jumpTo ?: return@LaunchedEffect
        posters.getOrNull(idx)?.let { p ->
            runCatching { gridState.scrollToItem(idx) }
            delay(60)
            runCatching { posterRequesters[p.id]?.requestFocus() }
            vm.showToast(firstLetter(p.name).toString())
        }
        jumpTo = null
    }

    // Back from the quick menu: focus returns to the poster.
    LaunchedEffect(focusBack) {
        if (focusBack == 0) return@LaunchedEffect
        delay(50)
        val idx = posters.indexOfFirst { it.id == vm.vodLastFocused[kind] }
        if (idx >= 0) runCatching { gridState.scrollToItem(idx) }
        runCatching { targetFocus.requestFocus() }
    }

    // On opening (and coming back from a film or series): focus the grid, on the last item opened.
    var focusedOnce by remember(kind) { mutableStateOf(false) }
    LaunchedEffect(kind, posters.isNotEmpty()) {
        if (!focusedOnce && posters.isNotEmpty()) {
            focusedOnce = true
            delay(150)
            runCatching { gridState.scrollToItem(targetIndex) }
            delay(50)
            runCatching { targetFocus.requestFocus() }
        }
    }
}

@Composable
private fun PosterTile(p: Poster, onClick: () -> Unit, onLongClick: () -> Unit, modifier: Modifier) {
    TvTile(
        onClick = onClick,
        onLongClick = onLongClick,
        radius = 8.dp,
        restColor = TT.Card,
        focusedColor = TT.CardFocus,
        glow = true,
        modifier = modifier,
    ) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp)).background(TT.Raised)) {
                Text(
                    p.name,
                    color = TT.Soft,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.Center).padding(8.dp),
                )
                if (p.image != null) {
                    AsyncImage(model = p.image, contentDescription = p.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
                if (p.favourite) {
                    Text(
                        "★",
                        color = Color(0xFFFFC940),
                        fontSize = 14.sp,
                        modifier = Modifier.align(Alignment.TopEnd).padding(4.dp)
                            .background(Color(0x99000000), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp),
                    )
                }
                if (p.watched) {
                    Text(
                        "✓",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(5.dp)
                            .background(Color(0xCC1E9B5A), RoundedCornerShape(10.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
                if (p.isNew) {
                    Text(
                        "NEW",
                        color = Color.White,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.align(Alignment.BottomStart).padding(5.dp)
                            .background(TT.Live, RoundedCornerShape(3.dp)).padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
                when {
                    p.progress != null && p.progress > 0f -> ProgressTrack(p.progress, TT.Accent, Modifier.fillMaxWidth().align(Alignment.BottomCenter))
                    p.progress != null -> Text(
                        "WATCHING",
                        color = Color.White,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.align(Alignment.TopStart).padding(5.dp)
                            .background(TT.Accent, RoundedCornerShape(3.dp)).padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
            }
            Column(Modifier.padding(horizontal = 6.dp, vertical = 5.dp)) {
                Text(p.name, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val meta = listOfNotNull(p.year, p.rating?.let { "★ $it" }).joinToString("  ")
                Text(meta.ifEmpty { " " }, color = TT.Dim, fontSize = 9.sp, maxLines = 1)
            }
        }
    }
}

/** Details for a film (Play / Resume) or a series (seasons and episodes). */
@Composable
fun VodDetailScreen(vm: AppViewModel) {
    val target by vm.vodTarget.collectAsState()
    BackHandler { vm.closeVodDetail() }
    when (val t = target) {
        is VodTarget.Film -> FilmDetail(vm, t.item)
        is VodTarget.Show -> SeriesDetailView(vm, t.item)
        null -> CenterMessage("Nothing selected", Modifier.fillMaxSize().background(TT.Bg))
    }
}

@Composable
private fun DetailBackdrop(image: String?) {
    Box(Modifier.fillMaxSize()) {
        if (image != null) {
            AsyncImage(model = image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to TT.Bg, 0.5f to TT.Bg.copy(alpha = 0.9f), 1f to TT.Bg.copy(alpha = 0.35f))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to TT.Bg)))
    }
}

@Composable
private fun PosterImage(url: String?, name: String, w: Int) {
    Box(
        Modifier.size(w.dp, (w * 1.5f).dp).clip(RoundedCornerShape(10.dp)).background(TT.Raised),
        contentAlignment = Alignment.Center,
    ) {
        Text(name, color = TT.Soft, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(8.dp))
        if (url != null) AsyncImage(model = url, contentDescription = name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

@Composable
private fun ActionButton(text: String, primary: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    TvTile(
        onClick = onClick,
        selected = primary,
        selectedColor = Color.White,
        restColor = TT.Raised,
        radius = 8.dp,
        modifier = modifier,
    ) {
        Text(
            text,
            color = if (primary) TT.Bg else TT.Text,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp),
        )
    }
}

private fun mmss(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

@Composable
private fun FilmDetail(vm: AppViewModel, item: VodItem) {
    val detail by vm.movieDetail.collectAsState()
    val resumeList by vm.resumePoints.collectAsState()
    val resume = resumeList.firstOrNull { it.key == movieKey(item.id) }
    val firstFocus = remember { FocusRequester() }

    Box(Modifier.fillMaxSize().background(TT.Bg)) {
        DetailBackdrop(vm.posterUrl(detail?.backdrop) ?: vm.posterUrl(item.poster))
        Row(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 36.dp), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            PosterImage(vm.posterUrl(item.poster), item.name, 200)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(item.name, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val meta = listOfNotNull(item.year, item.rating?.let { "★ $it" }, detail?.duration, detail?.genre).filter { it.isNotBlank() }
                if (meta.isNotEmpty()) Text(meta.joinToString("   ·   "), color = TT.Soft, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    detail?.plot ?: if (detail == null) "Loading details…" else "No description",
                    color = Color(0xFFC6CEDD),
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    maxLines = 6,
                    overflow = TextOverflow.Ellipsis,
                )
                detail?.director?.takeIf { it.isNotBlank() }?.let { Text("Director  $it", color = TT.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                detail?.cast?.takeIf { it.isNotBlank() }?.let { Text("Cast  $it", color = TT.Muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                // v0.7: warn before playing a format this TV can't decode (4K, 10-bit HEVC on older sticks).
                detail?.video?.takeIf { !uk.terry.terrytv.data.Playable.canPlay(it) }?.let { v ->
                    Text("⚠  ${v.label.trim()}: this Fire TV probably can't play this version. A 4K Fire TV would.", color = Color(0xFFFFB454), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (resume != null) {
                        ActionButton("▶  Resume from ${mmss(resume.positionMs)}", true, { vm.playFilm(item, fromStart = false) }, Modifier.focusRequester(firstFocus))
                        ActionButton("Play from start", false, { vm.playFilm(item, fromStart = true) })
                    } else {
                        ActionButton("▶  Play", true, { vm.playFilm(item, fromStart = true) }, Modifier.focusRequester(firstFocus))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val favs by vm.vodFavourites.collectAsState()
                    val isFav = "m:${item.id}" in favs
                    ActionButton(if (isFav) "★  Favourite" else "☆  Add to favourites", false, { vm.toggleVodFavourite("m:${item.id}", item.name) })
                    val watchedSet by vm.vodWatched.collectAsState()
                    val filmWatched = movieKey(item.id) in watchedSet
                    ActionButton(if (filmWatched) "✓  Watched" else "Mark as watched", false, { vm.setWatched(listOf(movieKey(item.id)), !filmWatched, item.name) })
                }
                if (resume != null) ProgressTrack(resume.fraction, TT.Accent, Modifier.width(280.dp))
            }
        }
    }
    LaunchedEffect(item.id) {
        delay(100)
        runCatching { firstFocus.requestFocus() }
    }
}

@Composable
private fun SeriesDetailView(vm: AppViewModel, show: SeriesItem) {
    val detail by vm.seriesDetail.collectAsState()
    val error by vm.detailError.collectAsState()
    val resumeList by vm.resumePoints.collectAsState()
    val byKey = remember(resumeList) { resumeList.associateBy { it.key } }

    val d = detail
    val seasons = d?.seasons?.keys?.toList().orEmpty()
    val start = remember(d) { d?.let { vm.continueEpisode(show, it) } }
    var season by remember(d) { mutableIntStateOf(start?.season ?: seasons.firstOrNull() ?: 1) }
    val episodes = d?.seasons?.get(season).orEmpty()
    val startIndex = episodes.indexOfFirst { it.id == start?.id }.coerceAtLeast(0)
    val listState = rememberLazyListState()
    val epFocus = remember { FocusRequester() }
    var focusedEp by remember { mutableStateOf<Episode?>(null) }
    // v0.5.3: hold OK on an episode for Play from start / Mark watched / Mark season.
    var actionEp by remember { mutableStateOf<Episode?>(null) }
    val watched by vm.vodWatched.collectAsState()
    val epRequesters = remember { mutableMapOf<String, FocusRequester>() }
    var returnTo by remember { mutableStateOf<String?>(null) }
    // v0.5.3: part-watched episode: ask Resume or Start over.
    var resumeAsk by remember { mutableStateOf<Episode?>(null) }

    Box(Modifier.fillMaxSize().background(TT.Bg)) {
        DetailBackdrop(vm.posterUrl(d?.backdrop) ?: vm.posterUrl(show.cover))
        Column(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                PosterImage(vm.posterUrl(show.cover), show.name, 110)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(show.name, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val allEps = d?.seasons?.values?.flatten().orEmpty()
                    val leftEps = allEps.count { episodeKey(it.id) !in watched }
                    val epInfo = if (allEps.isEmpty()) null else "${allEps.size} episodes" + if (leftEps in 1 until allEps.size) "  ·  $leftEps left" else if (leftEps == 0) "  ·  all watched" else ""
                    val meta = listOfNotNull(show.year, show.rating?.let { "★ $it" }, d?.genre, if (seasons.isNotEmpty()) "${seasons.size} season${if (seasons.size == 1) "" else "s"}" else null, epInfo)
                        .filter { it.isNotBlank() }
                    if (meta.isNotEmpty()) Text(meta.joinToString("   ·   "), color = TT.Soft, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val favs by vm.vodFavourites.collectAsState()
                    val isFav = "s:${show.id}" in favs
                    ActionButton(if (isFav) "★  Favourite" else "☆  Add to favourites", false, { vm.toggleVodFavourite("s:${show.id}", show.name) })
                    Text(
                        focusedEp?.plot ?: d?.plot ?: show.plot ?: "",
                        color = Color(0xFFC6CEDD),
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            when {
                d == null && error != null -> CenterMessage(error!!, Modifier.fillMaxWidth().weight(1f))
                d == null -> CenterMessage("Loading episodes…", Modifier.fillMaxWidth().weight(1f))
                seasons.isEmpty() -> CenterMessage("No episodes on the server yet", Modifier.fillMaxWidth().weight(1f))
                else -> {
                    if (seasons.size > 1) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(seasons) { s ->
                                TvTile(
                                    onClick = { season = s },
                                    selected = s == season,
                                    selectedColor = TT.Accent,
                                    radius = 999.dp,
                                    modifier = Modifier.onFocusChanged { if (it.isFocused) season = s },
                                ) {
                                    Text(
                                        "Season $s",
                                        color = if (s == season) Color.White else TT.Soft,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp),
                                    )
                                }
                            }
                        }
                    }
                    LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        itemsIndexed(episodes, key = { _, e -> e.id }) { i, ep ->
                            val r = byKey[episodeKey(ep.id)]
                            TvTile(
                                onClick = { if (r != null) resumeAsk = ep else vm.playEpisode(show, ep, fromStart = true) },
                                onLongClick = { actionEp = ep },
                                radius = 8.dp,
                                restColor = TT.Card.copy(alpha = 0.92f),
                                focusedColor = TT.CardFocus,
                                glow = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(if (i == startIndex) Modifier.focusRequester(epFocus) else Modifier)
                                    .focusRequester(epRequesters.getOrPut(ep.id) { FocusRequester() })
                                    .onFocusChanged { if (it.isFocused) focusedEp = ep },
                            ) {
                                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("E${ep.num}", fontFamily = Mono, color = TT.Soft, fontSize = 12.sp, modifier = Modifier.width(44.dp))
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        val isWatched = episodeKey(ep.id) in watched
                                        Text(ep.title, color = if (isWatched) TT.Soft else Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (r != null) ProgressTrack(r.fraction, TT.Accent, Modifier.fillMaxWidth())
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    val cantPlay = ep.video?.let { !uk.terry.terrytv.data.Playable.canPlay(it) } == true
                                    val right = when {
                                        cantPlay -> "⚠ ${ep.video?.label?.trim()} · won't play here"
                                        r != null -> "Resume ${mmss(r.positionMs)}"
                                        episodeKey(ep.id) in watched -> "✓ Watched"
                                        ep.durationSecs > 0 -> "${ep.durationSecs / 60} min"
                                        else -> ""
                                    }
                                    Text(right, color = if (cantPlay) Color(0xFFFFB454) else if (r != null) TT.Accent else TT.Dim, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
            }
            KeyHints("OK" to "Play / resume", "Hold OK" to "More options", "Back" to "Series")
        }

        actionEp?.let { ep ->
            val panelFocus = remember { FocusRequester() }
            val epKey = episodeKey(ep.id)
            val seasonKeys = d?.seasons?.get(ep.season).orEmpty().map { episodeKey(it.id) }
            val seasonDone = seasonKeys.isNotEmpty() && seasonKeys.all { it in watched }
            fun close() {
                returnTo = ep.id
                actionEp = null
            }
            BackHandler { close() }
            Box(Modifier.fillMaxSize().background(Color(0xB3070B16)), contentAlignment = Alignment.Center) {
                Column(
                    Modifier.background(TT.Card, RoundedCornerShape(14.dp)).padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("S${ep.season} E${ep.num}  ${ep.title}", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    ActionButton("▶  Play from start", true, { actionEp = null; vm.playEpisode(show, ep, fromStart = true) }, Modifier.focusRequester(panelFocus))
                    ActionButton(if (epKey in watched) "Mark as not watched" else "✓  Mark as watched", false, {
                        val w = epKey !in watched
                        vm.setWatched(listOf(epKey), w, "S${ep.season} E${ep.num}")
                        d?.let { vm.syncSeriesWatched(show, it, listOf(epKey), w) }
                        close()
                    })
                    ActionButton(if (seasonDone) "Mark season ${ep.season} as not watched" else "✓  Mark season ${ep.season} as watched", false, {
                        vm.setWatched(seasonKeys, !seasonDone, "season ${ep.season}")
                        d?.let { vm.syncSeriesWatched(show, it, seasonKeys, !seasonDone) }
                        close()
                    })
                }
            }
            LaunchedEffect(ep.id) {
                delay(50)
                runCatching { panelFocus.requestFocus() }
            }
        }
    }

    resumeAsk?.let { ep ->
        val r = byKey[episodeKey(ep.id)]
        val askFocus = remember { FocusRequester() }
        BackHandler { returnTo = ep.id; resumeAsk = null }
        Box(Modifier.fillMaxSize().background(Color(0xB3070B16)), contentAlignment = Alignment.Center) {
            Column(Modifier.background(TT.Card, RoundedCornerShape(14.dp)).padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("S${ep.season} E${ep.num}  ${ep.title}", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ActionButton("▶  Resume from ${mmss(r?.positionMs ?: 0)}", true, { resumeAsk = null; vm.playEpisode(show, ep, fromStart = false) }, Modifier.focusRequester(askFocus))
                    ActionButton("Start over", false, { resumeAsk = null; vm.playEpisode(show, ep, fromStart = true) })
                }
            }
        }
        LaunchedEffect(ep.id) {
            delay(50)
            runCatching { askFocus.requestFocus() }
        }
    }

    // Back from the options panel: focus returns to the episode it was opened on.
    LaunchedEffect(returnTo) {
        val id = returnTo ?: return@LaunchedEffect
        delay(50)
        runCatching { epRequesters[id]?.requestFocus() }
        returnTo = null
    }

    LaunchedEffect(d) {
        if (d != null && episodes.isNotEmpty()) {
            delay(120)
            runCatching { listState.scrollToItem((startIndex - 1).coerceAtLeast(0)) }
            delay(50)
            runCatching { epFocus.requestFocus() }
        }
    }
}

/** Added (or, for series, updated) in the last 7 days: shows a NEW badge (v0.5.4). */
private fun isRecent(addedEpochSeconds: Long): Boolean =
    addedEpochSeconds > 0 && System.currentTimeMillis() / 1000 - addedEpochSeconds < 7L * 24 * 60 * 60

/** First letter for A to Z jumps; "The" is ignored and numbers group under #. */
private fun firstLetter(name: String): Char {
    val c = name.trim().removePrefix("The ").removePrefix("the ").firstOrNull()?.uppercaseChar() ?: '#'
    return if (c in 'A'..'Z') c else '#'
}

/** Index of the first title of the next (or previous) letter from [from]. */
private fun letterJump(posters: List<Poster>, from: Int, forward: Boolean): Int? {
    if (posters.isEmpty()) return null
    val here = firstLetter(posters[from].name)
    return if (forward) {
        (from + 1 until posters.size).firstOrNull { firstLetter(posters[it].name) != here }
    } else {
        // Start of this letter if not already there, else start of the previous letter.
        val startOfThis = (from downTo 0).takeWhile { firstLetter(posters[it].name) == here }.lastOrNull() ?: from
        if (startOfThis < from) startOfThis
        else {
            val prev = (from - 1 downTo 0).firstOrNull() ?: return null
            val letter = firstLetter(posters[prev].name)
            (prev downTo 0).takeWhile { firstLetter(posters[it].name) == letter }.lastOrNull()
        }
    }
}
