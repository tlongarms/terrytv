package uk.terry.terrytv.pc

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import uk.terry.terrytv.data.SeriesItem
import uk.terry.terrytv.data.VodItem
import uk.terry.terrytv.data.episodeKey
import uk.terry.terrytv.data.movieKey
import uk.terry.terrytv.ui.AppViewModel
import uk.terry.terrytv.ui.AppViewModel.VodSort
import uk.terry.terrytv.ui.TT
import uk.terry.terrytv.ui.VOD_CONTINUE
import uk.terry.terrytv.ui.VOD_FAVS
import uk.terry.terrytv.ui.VOD_NEW
import uk.terry.terrytv.ui.VOD_SEARCH
import uk.terry.terrytv.ui.VodKind
import uk.terry.terrytv.ui.VodTarget

private class Poster(
    val id: Int, val key: String, val name: String, val image: String?, val meta: String, val fraction: Float?,
    val favourite: Boolean, val watched: Boolean, val isNew: Boolean, val open: () -> Unit, val play: (() -> Unit)?,
)

private fun isRecent(added: Long) = added > 0 && System.currentTimeMillis() / 1000 - added < 7L * 24 * 60 * 60

@Composable
fun VodScreen(app: PcApp, kind: VodKind) {
    val vm = app.vm
    val data by vm.vodData.collectAsState()
    val refreshing by vm.vodRefreshing.collectAsState()
    val resume by vm.resumePoints.collectAsState()
    val categories by vm.vodCategory.collectAsState()
    val queries by vm.vodQuery.collectAsState()
    val favs by vm.vodFavourites.collectAsState()
    val watched by vm.vodWatched.collectAsState()
    val history by vm.vodHistory.collectAsState()
    val hidden by vm.vodHidden.collectAsState()
    val order by vm.vodOrder.collectAsState()
    val cols by vm.posterCols.collectAsState()
    val sort = vm.vodSort.collectAsState().value[kind] ?: VodSort.Added
    val unwatched = vm.unwatchedOnly.collectAsState().value[kind] ?: false
    val films = kind == VodKind.Films
    val what = kind.name.lowercase()

    val rail = remember(kind, data, resume, favs, history, hidden, order) { vm.vodRail(kind, data, resume) }
    if (data == null || rail.isEmpty()) return Message(if (refreshing) "Loading $what…" else "No $what on this server")
    val query = queries[kind].orEmpty()
    val chosen = categories[kind]?.takeIf { s -> s != VOD_SEARCH && rail.any { it.id == s } } ?: rail.firstOrNull { it.id == VOD_CONTINUE }?.id ?: VOD_NEW
    val cat = if (query.isNotBlank()) VOD_SEARCH else chosen

    val posters = remember(kind, data, resume, cat, query, favs, sort, unwatched, watched, history) {
        val byKey = resume.associateBy { it.key }
        if (films) vm.arrange(kind, cat, vm.filmsFor(cat, data, resume, query), { movieKey(it.id) }, VodItem::name, { it.year }, { it.rating }, { it.added }).map { f ->
            val k = movieKey(f.id)
            Poster(f.id, k, f.name, vm.posterUrl(f.poster), listOfNotNull(f.year, f.rating?.let { "★ $it" }).joinToString("  "), byKey[k]?.fraction, k in favs, k in watched, isRecent(f.added),
                { vm.openFilm(f) }, { vm.playFilm(f, fromStart = byKey[k] == null) })
        } else {
            vm.arrange(kind, cat, vm.seriesFor(cat, data, resume, query), { "s:${it.id}" }, SeriesItem::name, { it.year }, { it.rating }, { it.added }).map { s ->
                val k = "s:${s.id}"
                Poster(s.id, k, s.name, vm.posterUrl(s.cover), listOfNotNull(s.year, s.rating?.let { "★ $it" }).joinToString("  "), null, k in favs, k in watched,
                    vm.isNewForFavourite(s) || isRecent(s.added), { vm.openSeries(s) }, null)
            }
        }
    }

    Row(Modifier.fillMaxSize().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        LazyColumn(Modifier.width(210.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(rail.filter { it.id != VOD_SEARCH }, key = { it.id }) { c ->
                RailItem((if (c.id == VOD_FAVS) "★ " else "") + c.name, c.count, c.id == cat) { vm.setVodQuery(kind, ""); vm.selectVodCategory(kind, c.id) }
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextBox(query, { vm.setVodQuery(kind, it) }, "Search $what", Modifier.weight(1f))
                if (cat != VOD_SEARCH && cat != VOD_CONTINUE && cat != VOD_NEW) Btn("Sort: ${sort.label}", { vm.cycleVodSort(kind) })
                Btn("Unwatched only", { vm.toggleUnwatchedOnly(kind) }, active = unwatched)
                Btn("Surprise me", { (posters.filter { !it.watched }.ifEmpty { posters }).randomOrNull()?.open?.invoke() })
            }
            if (posters.isEmpty()) Message(
                when (cat) {
                    VOD_SEARCH -> if (query.trim().length < 2) "Type at least two letters" else "Nothing found for \"$query\""
                    VOD_FAVS -> "No favourites yet. Right-click a poster to add it here."
                    else -> "Nothing here yet"
                },
            ) else Box(Modifier.fillMaxSize()) {
                val state = rememberLazyGridState()
                LaunchedEffect(kind, cat, query) { state.scrollToItem(if (query.isBlank()) posters.indexOfFirst { it.id == vm.vodLastFocused[kind] }.coerceAtLeast(0) else 0) }
                LazyVerticalGrid(
                    GridCells.Fixed(cols), Modifier.fillMaxSize().padding(end = 14.dp), state,
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(posters, key = { it.id }) { p ->
                        PosterTile(vm, p, films) {
                            vm.vodLastFocused[kind] = p.id
                            if (cat == VOD_SEARCH) vm.rememberVodSearch(kind)
                            p.open()
                        }
                    }
                }
                Bar(state)
            }
        }
    }
}

@Composable
private fun PosterTile(vm: AppViewModel, p: Poster, film: Boolean, onClick: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Tile(onClick, onMenu = { menu = true }) {
        Column(Modifier.padding(5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box {
                Picture(p.image, Modifier.fillMaxWidth().aspectRatio(2f / 3f), p.name)
                Row(Modifier.padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (p.isNew) Label("NEW", Color.White, 10.sp, FontWeight.Bold, Modifier.background(TT.Accent).padding(horizontal = 5.dp))
                    if (p.watched) Label("✓", Color.White, 11.sp, FontWeight.Bold, Modifier.background(Color(0xCC070B16)).padding(horizontal = 5.dp))
                    if (p.favourite) Label("★", TT.Star, 11.sp, FontWeight.Bold, Modifier.background(Color(0xCC070B16)).padding(horizontal = 5.dp))
                }
                if (p.fraction != null) Progress(p.fraction, Modifier.align(Alignment.BottomCenter).fillMaxWidth())
            }
            Label(p.name, Color.White, 12.sp, FontWeight.SemiBold)
            Label(p.meta, TT.Dim, 11.sp)
        }
        ActionMenu(menu, { menu = false }, buildList {
            add("Details" to onClick)
            p.play?.let { add((if (p.fraction != null) "Resume" else "Play") to it) }
            add((if (p.favourite) "Remove from favourites" else "Add to favourites") to { vm.toggleVodFavourite(p.key, p.name) })
            if (film) add((if (p.watched) "Mark as not watched" else "Mark as watched") to { vm.setWatched(listOf(p.key), !p.watched, p.name) })
        })
    }
}

@Composable
fun VodDetailScreen(app: PcApp) {
    val target by app.vm.vodTarget.collectAsState()
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        when (val t = target) {
            is VodTarget.Film -> FilmDetail(app.vm, t.item)
            is VodTarget.Show -> SeriesDetail(app.vm, t.item)
            null -> Unit
        }
    }
}

@Composable
private fun Backdrop(url: String?, content: @Composable () -> Unit) = Box(Modifier.fillMaxSize()) {
    if (url != null) AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = 0.35f)
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x99070B16), TT.Bg))))
    Box(Modifier.padding(24.dp)) { content() }
}

@Composable
private fun FilmDetail(vm: AppViewModel, item: VodItem) {
    val detail by vm.movieDetail.collectAsState()
    val key = movieKey(item.id)
    val resume = vm.resumePoints.collectAsState().value.firstOrNull { it.key == key }
    val fav = key in vm.vodFavourites.collectAsState().value
    val watched = key in vm.vodWatched.collectAsState().value
    Backdrop(vm.posterUrl(detail?.backdrop)) {
        Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            Picture(vm.posterUrl(item.poster), Modifier.width(260.dp).aspectRatio(2f / 3f), item.name)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Btn("◄  Films", { vm.closeVodDetail() })
                Label(item.name, Color.White, 30.sp, FontWeight.Bold, lines = 2)
                Label(listOfNotNull(item.year, item.rating?.let { "★ $it" }, detail?.duration, detail?.genre, detail?.video?.label?.trim()).filter { it.isNotBlank() }.joinToString("   ·   "), TT.Soft)
                Label(if (detail == null) "Loading details…" else detail?.plot ?: "No description", TT.Soft, 14.sp, lines = 10)
                detail?.director?.takeIf { it.isNotBlank() }?.let { Label("Director  $it", TT.Muted) }
                detail?.cast?.takeIf { it.isNotBlank() }?.let { Label("Cast  $it", TT.Muted, lines = 3) }
                if (resume != null) Progress(resume.fraction, Modifier.width(320.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (resume != null) Btn("►  Resume from ${clockTime(resume.positionMs)}", { vm.playFilm(item, false) }, primary = true)
                    Btn(if (resume != null) "Play from start" else "►  Play", { vm.playFilm(item, true) }, primary = resume == null)
                    Btn(if (fav) "★  Favourite" else "☆  Add to favourites", { vm.toggleVodFavourite(key, item.name) })
                    Btn(if (watched) "✓  Watched" else "Mark as watched", { vm.setWatched(listOf(key), !watched, item.name) })
                }
            }
        }
    }
}

@Composable
private fun SeriesDetail(vm: AppViewModel, show: SeriesItem) {
    val detail by vm.seriesDetail.collectAsState()
    val error by vm.detailError.collectAsState()
    val resume = vm.resumePoints.collectAsState().value.associateBy { it.key }
    val watched by vm.vodWatched.collectAsState()
    val fav = "s:${show.id}" in vm.vodFavourites.collectAsState().value
    val d = detail
    val start = remember(d) { d?.let { vm.continueEpisode(show, it) } }
    var season by remember(d) { mutableStateOf(start?.season ?: d?.seasons?.keys?.firstOrNull() ?: 1) }
    Backdrop(vm.posterUrl(d?.backdrop)) {
        Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            Column(Modifier.width(220.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Btn("◄  Series", { vm.closeVodDetail() })
                Picture(vm.posterUrl(show.cover), Modifier.fillMaxWidth().aspectRatio(2f / 3f), show.name)
                Btn(if (fav) "★  Favourite" else "☆  Add to favourites", { vm.toggleVodFavourite("s:${show.id}", show.name) })
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Label(show.name, Color.White, 28.sp, FontWeight.Bold)
                Label(listOfNotNull(show.year, show.rating?.let { "★ $it" }, d?.genre).filter { it.isNotBlank() }.joinToString("   ·   "), TT.Soft)
                Label(d?.plot ?: show.plot ?: "", TT.Soft, 13.sp, lines = 4)
                if (d == null) return@Column Message(error ?: "Loading episodes…")
                if (d.seasons.isEmpty()) return@Column Message("No episodes on the server yet")
                if (start != null) {
                    val r = resume[episodeKey(start.id)]
                    Btn("►  " + (if (r != null) "Resume" else "Play") + " S${start.season} E${start.num}" + (r?.let { " from ${clockTime(it.positionMs)}" } ?: ""), { vm.playEpisode(show, start, fromStart = r == null) }, primary = true)
                }
                val episodes = d.seasons[season].orEmpty()
                val keys = episodes.map { episodeKey(it.id) }
                val seasonDone = keys.isNotEmpty() && keys.all { it in watched }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        Btn("Season $season  ▾", { menu = true })
                        ActionMenu(menu, { menu = false }, d.seasons.keys.map { s -> "Season $s  (${d.seasons[s]!!.size})" to { season = s } })
                    }
                    Btn(if (seasonDone) "✓  Season watched" else "Mark season as watched", {
                        vm.setWatched(keys, !seasonDone, "season $season")
                        vm.syncSeriesWatched(show, d, keys, !seasonDone)
                    })
                }
                Box(Modifier.fillMaxSize()) {
                    val state = rememberLazyListState()
                    LaunchedEffect(d, season) { state.scrollToItem((episodes.indexOfFirst { it.id == start?.id } - 1).coerceAtLeast(0)) }
                    LazyColumn(Modifier.fillMaxSize().padding(end = 12.dp), state, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(episodes, key = { it.id }) { ep ->
                            val k = episodeKey(ep.id)
                            val r = resume[k]
                            val done = k in watched
                            var menu by remember { mutableStateOf(false) }
                            Tile({ vm.playEpisode(show, ep, fromStart = r == null) }, Modifier.fillMaxWidth(), color = TT.Card.copy(alpha = 0.9f), onMenu = { menu = true }) {
                                Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Label("E${ep.num}", TT.Dim, 13.sp, modifier = Modifier.width(48.dp))
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Label(ep.title, if (done) TT.Soft else Color.White, 14.sp, FontWeight.SemiBold)
                                        ep.plot?.let { Label(it, TT.Dim, 12.sp, lines = 2) }
                                        if (r != null) Progress(r.fraction, Modifier.fillMaxWidth())
                                    }
                                    Spacer(Modifier.width(16.dp))
                                    Label(if (r != null) "Resume ${clockTime(r.positionMs)}" else if (done) "✓ Watched" else if (ep.durationSecs > 0) "${ep.durationSecs / 60} min" else "", if (r != null) TT.Accent else TT.Dim, 12.sp)
                                }
                                ActionMenu(menu, { menu = false }, listOf(
                                    "Play from start" to { vm.playEpisode(show, ep, fromStart = true) },
                                    (if (done) "Mark as not watched" else "Mark as watched") to {
                                        vm.setWatched(listOf(k), !done, "S${ep.season} E${ep.num}")
                                        vm.syncSeriesWatched(show, d, listOf(k), !done)
                                    },
                                ))
                            }
                        }
                    }
                    Bar(state)
                }
            }
        }
    }
}
