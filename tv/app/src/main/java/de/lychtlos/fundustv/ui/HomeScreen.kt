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
import kotlinx.coroutines.launch

/** Zustand einer Seite, der beim Wechsel zur Detailseite erhalten bleibt. */
class HomeMemory {
    val column = LazyListState()
    val rows = HashMap<String, LazyListState>()
    var focusKey: String? = null
    var hero: Title? = null
    var genre by mutableStateOf<String?>(null)
    /** Art-Filter oben: alle | serie | film | doku */
    var kind by mutableStateOf("alle")
    /** Merkliste: Dienst-Filter (Schlüssel, "-" = bei keinem Dienst) und Verfügbarkeit je Titel */
    var prov by mutableStateOf<String?>(null)
    val avail = androidx.compose.runtime.mutableStateMapOf<String, List<de.lychtlos.fundustv.data.Provider>>()
    /** Fokus-Layout: aktive Reihe, markierter Titel je Reihe, Liste der Reihen */
    private var row by mutableStateOf(0)
    private var rowId by mutableStateOf<String?>(null)
    var fRow: Int get() = row; set(v) { row = v; rowId = null }
    fun goRow(i: Int, id: String) { row = i; rowId = id }
    /** aktive Reihe: der Reihe folgen, auch wenn nach dem Aktualisieren andere Reihen davor stehen */
    fun rowIn(n: Int, id: (Int) -> String): Int {
        val want = rowId
        if (want != null && !(row < n && id(row) == want)) for (i in 0 until n) if (id(i) == want) return i
        return row.coerceIn(0, (n - 1).coerceAtLeast(0))
    }
    val fSel = androidx.compose.runtime.mutableStateMapOf<String, Int>()
    val fCol = LazyListState()
}

/** Genres eines Merklisten-Eintrags (TMDB-Serien-Doppelgenres aufgeteilt, wie in der Web-App) */
fun itemGenres(app: AppState, t: Title): List<String> = (app.fundus.items[t.k]?.get("genres") as? List<*>).orEmpty().mapNotNull { it as? String }
    .flatMap { g -> when (g) { "Sci-Fi & Fantasy" -> listOf("Science Fiction", "Fantasy"); "Action & Adventure" -> listOf("Action", "Abenteuer"); "War & Politics" -> listOf("Krieg", "Politik"); else -> listOf(g) } }

fun medColor(m: String) = if (m == "film") C.film else C.serie
fun medLabel(m: String) = if (m == "film") "Film" else "Serie"

/** Dokumentation (TMDB-Genre 99) – eigene Kategorie „Doku“ neben Serien und Filmen */
fun isDoc(t: Title) = 99 in t.gids || t.genres.any { it.startsWith("Dokument") || it == "Documentary" }

/**
 * Reihen nach Art trennen: Dokus aus Serien/Filmen in eine eigene Gruppe „Dokus“ (gleichnamige Reihen zusammengelegt).
 * kind: alle (Serien, Filme, Dokus in dieser Reihenfolge) | serie | film | doku
 */
fun splitKinds(groups: List<Group>, kind: String): List<Group> {
    val docs = mutableListOf<Shelf>()
    val main = groups.map { g ->
        g.copy(shelves = g.shelves.map { s ->
            val d = s.items.filter(::isDoc)
            if (d.isNotEmpty()) docs += s.copy(items = d)
            s.copy(items = s.items.filterNot(::isDoc))
        }.filter { it.items.isNotEmpty() })
    }.filter { it.shelves.isNotEmpty() }
    val docShelves = docs.groupBy { it.label }.map { (_, l) -> l.first().copy(id = "doc-" + l.first().id, items = l.flatMap { it.items }.distinctBy { it.k }, m = null) }
    val doc = if (docShelves.isEmpty()) null else Group("doku", "Dokus", docShelves)
    val ordered = main.sortedBy { when (it.m) { "serie" -> 0; "film" -> 1; else -> 2 } } + listOfNotNull(doc)
    return when (kind) {
        "serie", "film" -> ordered.filter { it.m == kind }
        "doku" -> listOfNotNull(doc)
        else -> ordered
    }
}

/** Gruppe von Reihen mit großer, farbiger Überschrift (Serien / Filme). */
data class Group(val m: String?, val title: String?, val shelves: List<Shelf>)

/** Startseite: Bereichswahl wie im Menü der Smartphone-App, Serien und Filme klar getrennt. */
@Composable
fun DiscoverScreen(app: AppState, mem: HomeMemory) {
    val groups = remember(app.shelves, mem.kind) { when (mem.kind) {
        "alle" -> listOf("serie", "film").map { m ->
            // pro Bereich die wichtigsten Reihen
            val s = app.shelves.filter { it.m == m }
            Group(m, if (m == "serie") "Serien" else "Filme", (s.filter { !it.id.startsWith("cat-") }.take(3) + s.filter { it.id.startsWith("cat-") }.take(1)))
        }
        "doku" -> listOf("serie", "film").map { m -> Group(m, null, app.shelves.filter { it.m == m }) }
        else -> listOf(Group(mem.kind, null, app.shelves.filter { it.m == mem.kind }))
    }.filter { it.shelves.isNotEmpty() } }

    Browse(
        app = app, mem = mem, groups = groups,
        actions = { FChip(selected = false, onClick = { app.go(de.lychtlos.fundustv.Screen.Tonight) }) { Text("☾ Heute Abend", fontSize = 14.sp) } },
        header = null,
        kinds = true,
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
    var checked by remember { mutableStateOf(false) }
    // Verfügbarkeit (Abo + kostenlos) aller gemerkten Titel im Hintergrund laden, max. 6 gleichzeitig
    androidx.compose.runtime.LaunchedEffect(wl0.map { it.k }) {
        val todo = wl0.filter { it.k !in mem.avail }
        // gesammelt übernehmen: sonst baute sich die Seite für jeden einzelnen Titel neu auf
        val got = java.util.concurrent.ConcurrentHashMap<String, List<de.lychtlos.fundustv.data.Provider>>()
        checked = todo.isEmpty()
        if (todo.isNotEmpty()) try { kotlinx.coroutines.coroutineScope {
            val pump = launch { while (true) { delay(700); if (got.isNotEmpty()) mem.avail.putAll(got) } }
            val gate = kotlinx.coroutines.sync.Semaphore(6)
            todo.map { t ->
                async {
                    gate.withPermit {
                        runCatching { de.lychtlos.fundustv.data.Tmdb.availability(t) }.getOrNull()?.let { a ->
                            got[t.k] = (a.flat + a.free).distinctBy { de.lychtlos.fundustv.data.providerKeyOf(it.name) }
                        }
                    }
                }
            }.awaitAll()
            pump.cancel()
        } } finally { mem.avail.putAll(got) }
        checked = true
    }
    val pKey = { p: de.lychtlos.fundustv.data.Provider -> de.lychtlos.fundustv.data.providerKeyOf(p.name) }
    val mineKeys = app.providers.mapNotNull { id -> app.allProviders.firstOrNull { it.id == id } }.map(pKey).toSet()
    // Dienste mit Anzahl: (Schlüssel, Name, Anzahl), häufigste zuerst
    val pCounts = wl0.flatMap { t -> mem.avail[t.k].orEmpty().map { pKey(it) to de.lychtlos.fundustv.data.providerBase(it.name) } }
        .groupBy { it.first }.map { (k, l) -> Triple(k, l.minBy { it.second.length }.second, l.size) }
        .sortedWith(compareByDescending<Triple<String, String, Int>> { it.third }.thenBy { it.second })
    val noneN = wl0.count { mem.avail[it.k]?.isEmpty() == true }
    if (mem.prov != null && mem.prov != "-" && mem.prov != "*" && pCounts.none { it.first == mem.prov }) mem.prov = null
    val mineN = wl0.count { t -> mem.avail[t.k].orEmpty().any { pKey(it) in mineKeys } }
    val pOk = { t: Title -> when (val p = mem.prov) { null -> true; "*" -> mem.avail[t.k].orEmpty().any { pKey(it) in mineKeys }; "-" -> mem.avail[t.k]?.isEmpty() == true; else -> mem.avail[t.k].orEmpty().any { pKey(it) == p } } }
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
        kinds = true,
        actions = { FChip(selected = false, onClick = { app.go(de.lychtlos.fundustv.Screen.Planner) }) { Text("Abo-Planer", fontSize = 14.sp) } },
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
                    if (mineKeys.isNotEmpty()) item { FChip(selected = mem.prov == "*", onClick = { mem.prov = "*"; mem.focusKey = null }) { Text("Nur meine Dienste  $mineN", fontSize = 14.sp) } }
                    items(pCounts.size) { i ->
                        val (k, name, n) = pCounts[i]
                        FChip(selected = mem.prov == k, onClick = { mem.prov = k; mem.focusKey = null }) { Text((if (k in mineKeys) "✓ " else "") + "$name  $n", fontSize = 14.sp) }
                    }
                    if (noneN > 0) item { FChip(selected = mem.prov == "-", onClick = { mem.prov = "-"; mem.focusKey = null }) { Text("Bei keinem Dienst  $noneN", fontSize = 14.sp) } }
                    if (!checked) item { Text("lädt …", fontSize = 13.sp, color = C.ink2, modifier = Modifier.padding(start = 6.dp, top = 10.dp)) }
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
/** Reihen-Ansicht (Fokus-Layout wie bei Netflix) */
@Composable
fun Browse(
    app: AppState, mem: HomeMemory, groups: List<Group>, header: (@Composable () -> Unit)?, empty: String, actions: (@Composable () -> Unit)? = null, kinds: Boolean = false,
    onOpen: (Title) -> Unit = { app.go(Screen.Detail(it)) },
) = FocusBrowse(app, mem, groups, header, empty, actions, kinds, onOpen = onOpen)
