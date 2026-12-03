@file:OptIn(ExperimentalTvMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package de.lychtlos.fundustv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.FilterChip
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import de.lychtlos.fundustv.AppState
import de.lychtlos.fundustv.Screen
import de.lychtlos.fundustv.Shelf
import de.lychtlos.fundustv.data.Details
import de.lychtlos.fundustv.data.Title
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.withPermit
import de.lychtlos.fundustv.data.Tmdb
import kotlinx.coroutines.delay

/** Zustand einer Seite, der beim Wechsel zur Detailseite erhalten bleibt. */
class HomeMemory {
    val column = LazyListState()
    val rows = HashMap<String, LazyListState>()
    var focusKey: String? = null
    var hero: Title? = null
    var genre by mutableStateOf<String?>(null)
    /** Merkliste: Dienst-Filter (Schlüssel, "-" = bei keinem Dienst) und Verfügbarkeit je Titel */
    var prov by mutableStateOf<String?>(null)
    val avail = androidx.compose.runtime.mutableStateMapOf<String, List<de.lychtlos.fundustv.data.Provider>>()
    /** Fokus-Layout: aktive Reihe, markierter Titel je Reihe, Liste der Reihen */
    var fRow by mutableStateOf(0)
    val fSel = androidx.compose.runtime.mutableStateMapOf<String, Int>()
    val fCol = LazyListState()
}

/** Genres eines Merklisten-Eintrags (TMDB-Serien-Doppelgenres aufgeteilt, wie in der Web-App) */
fun itemGenres(app: AppState, t: Title): List<String> = (app.fundus.items[t.k]?.get("genres") as? List<*>).orEmpty().mapNotNull { it as? String }
    .flatMap { g -> when (g) { "Sci-Fi & Fantasy" -> listOf("Science Fiction", "Fantasy"); "Action & Adventure" -> listOf("Action", "Abenteuer"); "War & Politics" -> listOf("Krieg", "Politik"); else -> listOf(g) } }

fun medColor(m: String) = if (m == "film") C.film else C.serie
fun medLabel(m: String) = if (m == "film") "Film" else "Serie"

/** Gruppe von Reihen mit großer, farbiger Überschrift (Serien / Filme). */
data class Group(val m: String?, val title: String?, val shelves: List<Shelf>)

/** Startseite: Bereichswahl wie im Menü der Smartphone-App, Serien und Filme klar getrennt. */
@Composable
fun DiscoverScreen(app: AppState, mem: HomeMemory) {
    val groups = when (app.med) {
        "alle" -> listOf("serie", "film").map { m ->
            // pro Bereich die wichtigsten Reihen
            val s = app.shelves.filter { it.m == m }
            Group(m, if (m == "serie") "Serien" else "Filme", (s.filter { !it.id.startsWith("cat-") }.take(3) + s.filter { it.id.startsWith("cat-") }.take(1)))
        }
        else -> listOf(Group(app.med, null, app.shelves.filter { it.m == app.med }))
    }.filter { it.shelves.isNotEmpty() }

    Browse(
        app = app, mem = mem, groups = groups,
        header = {
            Row(Modifier.padding(start = 8.dp, top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf("alle" to "Alles", "serie" to "Serien", "film" to "Filme").forEach { (id, l) ->
                    FChip(selected = app.med == id, onClick = { app.med = id; mem.focusKey = null }) {
                        Text(l, fontSize = 15.sp)
                    }
                }
            }
        },
        empty = when {
            app.loading -> "Lädt …"
            app.error != null -> app.error!!
            else -> "Nichts gefunden. Dienste in den Einstellungen wählen."
        },
    )
}

/** Merkliste: Serien und Filme getrennt, Reihenfolge von Claude. */
@Composable
fun WatchScreen(app: AppState, mem: HomeMemory) {
    val wl0 = app.fundus.watchlist()
    // Verfügbarkeit (Abo + kostenlos) aller gemerkten Titel im Hintergrund laden, max. 6 gleichzeitig
    androidx.compose.runtime.LaunchedEffect(wl0.map { it.k }) {
        val todo = wl0.filter { it.k !in mem.avail }
        kotlinx.coroutines.coroutineScope {
            val gate = kotlinx.coroutines.sync.Semaphore(6)
            todo.map { t ->
                async {
                    gate.withPermit {
                        runCatching { de.lychtlos.fundustv.data.Tmdb.availability(t) }.getOrNull()?.let { a ->
                            mem.avail[t.k] = (a.flat + a.free).distinctBy { de.lychtlos.fundustv.data.providerKeyOf(it.name) }
                        }
                    }
                }
            }.awaitAll()
        }
    }
    val pKey = { p: de.lychtlos.fundustv.data.Provider -> de.lychtlos.fundustv.data.providerKeyOf(p.name) }
    val mineKeys = app.providers.mapNotNull { id -> app.allProviders.firstOrNull { it.id == id } }.map(pKey).toSet()
    // Dienste mit Anzahl: (Schlüssel, Name, Anzahl), häufigste zuerst
    val pCounts = wl0.flatMap { t -> mem.avail[t.k].orEmpty().map { pKey(it) to de.lychtlos.fundustv.data.providerBase(it.name) } }
        .groupBy { it.first }.map { (k, l) -> Triple(k, l.minBy { it.second.length }.second, l.size) }
        .sortedWith(compareByDescending<Triple<String, String, Int>> { it.third }.thenBy { it.second })
    val noneN = wl0.count { mem.avail[it.k]?.isEmpty() == true }
    if (mem.prov != null && mem.prov != "-" && pCounts.none { it.first == mem.prov }) mem.prov = null
    val pOk = { t: Title -> when (val p = mem.prov) { null -> true; "-" -> mem.avail[t.k]?.isEmpty() == true; else -> mem.avail[t.k].orEmpty().any { pKey(it) == p } } }
    val counts = wl0.flatMap { itemGenres(app, it).distinct() }.groupingBy { it }.eachCount().entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
    if (mem.genre != null && counts.none { it.key == mem.genre }) mem.genre = null
    val wl = (mem.genre?.let { g -> wl0.filter { g in itemGenres(app, it) } } ?: wl0).filter(pOk)
    val hasOrder = app.fundus.order.isNotEmpty()
    val groups = listOf("serie", "film").map { m ->
        Group(m, if (m == "serie") "Serien" else "Filme", listOfNotNull(
            wl.filter { it.m == m }.takeIf { it.isNotEmpty() }?.let { Shelf("wl-$m", "Gemerkt", it, m, if (hasOrder) "Reihenfolge von Claude: Bestes zuerst" else null) },
        ))
    }.filter { it.shelves.isNotEmpty() }
    Browse(
        app = app, mem = mem, groups = groups,
        header = {
            Column {
                PageTitle("Merkliste")
                if (counts.size > 1) androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(start = 8.dp, top = 8.dp, end = 48.dp)) {
                    item { FChip(selected = mem.genre == null, onClick = { mem.genre = null; mem.focusKey = null }) { Text("Alle Genres", fontSize = 14.sp) } }
                    items(counts.size) { i -> val (g, n) = counts[i]; FChip(selected = mem.genre == g, onClick = { mem.genre = g; mem.focusKey = null }) { Text("$g  $n", fontSize = 14.sp) } }
                }
                // Dienste: wo liegen wie viele gemerkte Titel? ✓ = abonniert
                if (pCounts.isNotEmpty() || noneN > 0) androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(start = 8.dp, top = 8.dp, end = 48.dp)) {
                    item { FChip(selected = mem.prov == null, onClick = { mem.prov = null; mem.focusKey = null }) { Text("Alle Dienste", fontSize = 14.sp) } }
                    items(pCounts.size) { i ->
                        val (k, name, n) = pCounts[i]
                        FChip(selected = mem.prov == k, onClick = { mem.prov = k; mem.focusKey = null }) { Text((if (k in mineKeys) "✓ " else "") + "$name  $n", fontSize = 14.sp) }
                    }
                    if (noneN > 0) item { FChip(selected = mem.prov == "-", onClick = { mem.prov = "-"; mem.focusKey = null }) { Text("Bei keinem Dienst  $noneN", fontSize = 14.sp) } }
                    if (mem.avail.size < wl0.size) item { Text("lädt …", fontSize = 13.sp, color = C.ink2, modifier = Modifier.padding(start = 6.dp, top = 10.dp)) }
                }
            }
        },
        empty = if (app.user == null) "Erst mit Fundus verbinden" else "Die Merkliste ist leer.",
    )
}

@Composable
fun PageTitle(t: String, sub: String? = null) {
    Column(Modifier.padding(start = 8.dp, top = 26.dp)) {
        Text(t, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, color = C.ink)
        if (sub != null) Text(sub, fontSize = 15.sp, color = C.ink2)
    }
}

/** Gemeinsames Gerüst: Kopf, Infobereich des fokussierten Titels, Reihen nach Bereichen. */
@Composable
fun Browse(app: AppState, mem: HomeMemory, groups: List<Group>, header: @Composable () -> Unit, empty: String) {
    if (app.focusLayout) { FocusBrowse(app, mem, groups, header, empty); return }
    // Fokus-Infos in eigenem Zustand: ein Fokuswechsel zeichnet nur Infobereich und Hintergrund neu, nicht die Reihen
    val hs = remember { HeroState(mem.hero) }
    val firstFocus = remember { FocusRequester() }
    val all = groups.flatMap { it.shelves }
    HeroLoader(hs)
    val restore = mem.focusKey?.takeIf { fk -> all.any { s -> s.items.any { s.id + "|" + it.k == fk } } }
    val may = LocalMayFocus.current
    LaunchedEffect(all.isNotEmpty(), restore, groups.firstOrNull()?.shelves?.firstOrNull()?.id) {
        if (all.isNotEmpty() && restore == null && may()) { delay(120); runCatching { firstFocus.requestFocus() } }
    }

    Box(Modifier.fillMaxSize()) {
        HeroBackdrop(hs)
        Column(Modifier.fillMaxSize().padding(start = 40.dp)) {
            header()
            HeroInfo(hs)
            if (all.isEmpty()) Message(empty)
            else androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides RowsScroll) { LazyColumn(
                state = mem.column,
                contentPadding = PaddingValues(top = 6.dp, bottom = 60.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                groups.forEach { g ->
                    if (g.title != null && g.m != null) item(key = "h-" + g.m) { GroupHeader(g.title, medColor(g.m)) }
                    g.shelves.forEachIndexed { si, s ->
                        item(key = s.id) {
                            ShelfRow(
                                shelf = s,
                                state = mem.rows.getOrPut(s.id) { LazyListState() },
                                onOpen = { t -> mem.focusKey = s.id + "|" + t.k; app.go(Screen.Detail(t)) },
                                onFocused = { t ->
                                    hs.pending = t; mem.hero = t
                                    // Wo bin ich? Bereich › Reihe x von y › Titel i von n
                                    val i = s.items.indexOfFirst { it.k == t.k } + 1
                                    hs.where = listOfNotNull(g.title, if (g.shelves.size > 1) "Reihe ${si + 1} von ${g.shelves.size}" else null, s.label).joinToString("  ›  ") + "   ·   $i / ${s.items.size}"
                                },
                                restoreKey = restore,
                                firstFocus = if (s == all.first()) firstFocus else null,
                            )
                        }
                    }
                }
            } }
        }
    }
}

@Composable
private fun GroupHeader(title: String, color: Color) {
    Row(Modifier.padding(start = 8.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(6.dp).height(30.dp).clip(RoundedCornerShape(3.dp)).background(color))
        Spacer(Modifier.width(14.dp))
        Text(title, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, color = color)
    }
}

/** Zustand des Infobereichs (fokussierter Titel, nachgeladene Details). */
class HeroState(start: Title?) {
    var pending by mutableStateOf(start)
    var title by mutableStateOf(start)
    var details by mutableStateOf<Details?>(null)
    var where by mutableStateOf("")
    var backdrop by mutableStateOf(start?.backdrop)
}

/** Übernimmt den Fokus erst nach kurzer Ruhe (schnelles Durchscrollen lädt nicht jedes Bild), dann Details. */
@Composable
private fun HeroLoader(hs: HeroState) {
    val p = hs.pending
    LaunchedEffect(p?.k) {
        if (p == null) return@LaunchedEffect
        delay(140)
        hs.title = p; hs.details = null
        p.backdrop?.let { hs.backdrop = it }
        delay(260)
        val d = runCatching { Tmdb.details(p) }.getOrNull()
        if (hs.title?.k == p.k) { hs.details = d; d?.title?.backdrop?.let { hs.backdrop = it } }
    }
}

@Composable
private fun HeroBackdrop(hs: HeroState) {
    val url = hs.backdrop ?: return
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // altes Bild bleibt stehen, bis das neue geladen ist (kein schwarzes Aufblitzen)
    var prev by remember { mutableStateOf<String?>(null) }
    val req = remember(url) {
        coil.request.ImageRequest.Builder(ctx).data(url).crossfade(260).placeholderMemoryCacheKey(prev).build()
    }
    LaunchedEffect(url) { prev = url }
    // ruhiger Hintergrund: nur rechts oben, gedimmt, weich in den Hintergrund auslaufend
    Box(Modifier.fillMaxWidth().height(360.dp)) {
        AsyncImage(
            model = req, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth(0.58f).height(360.dp).align(Alignment.TopEnd).graphicsLayer { alpha = 0.5f },
        )
        Box(Modifier.fillMaxWidth(0.58f).height(360.dp).align(Alignment.TopEnd).background(Brush.horizontalGradient(listOf(C.bg, C.bg.copy(alpha = 0.6f), Color.Transparent), endX = 700f)))
        Box(Modifier.fillMaxWidth().height(360.dp).background(Brush.verticalGradient(listOf(C.bg.copy(alpha = 0.75f), Color.Transparent, Color.Transparent, C.bg))))
    }
}

@Composable
private fun HeroInfo(hs: HeroState) = Hero(hs.title, hs.details, hs.where)

/** Infobereich oben: zeigt zum fokussierten Titel, warum er vorgeschlagen wird. */
@Composable
private fun Hero(t: Title?, d: Details?, where: String = "") {
    // Text auf dunkler, leicht transparenter Fläche: gut lesbar auf jedem Hintergrundbild
    Box(Modifier.fillMaxWidth().height(178.dp).padding(start = 8.dp, top = 6.dp, end = 48.dp, bottom = 4.dp)) {
    if (t == null) return@Box
    Column(
        Modifier.width(760.dp)
            .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.58f), androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
            .padding(horizontal = 18.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(medLabel(t.m).uppercase(), fontSize = 13.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Bold, color = medColor(t.m))
            if (where.isNotEmpty()) Text("     " + where, fontSize = 13.sp, color = C.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(
            t.title, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = C.ink,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(4.dp))
        val meta = listOfNotNull(
            t.year.ifEmpty { null },
            d?.runtime?.ifEmpty { null },
            d?.genres?.take(3)?.joinToString(", ")?.ifEmpty { null },
            t.rating?.let { "★ " + String.format(java.util.Locale.GERMANY, "%.1f", it) },
        ).joinToString("  ·  ")
        Text(meta, fontSize = 15.sp, color = C.ink2)
        Spacer(Modifier.height(8.dp))
        if (!t.why.isNullOrEmpty()) {
            Text((if (t.ai) "✦ " else "↳ ") + t.why, fontSize = 15.sp, lineHeight = 20.sp, color = C.accent, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(6.dp))
        }
        Text(
            d?.overview ?: "", fontSize = 14.sp, lineHeight = 19.sp, color = C.ink2, maxLines = if (!t.why.isNullOrEmpty()) 1 else 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
    }
}
