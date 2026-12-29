@file:OptIn(ExperimentalTvMaterial3Api::class)

package de.lychtlos.fundustv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.FilterChip
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import de.lychtlos.fundustv.AppState
import de.lychtlos.fundustv.Shelf
import de.lychtlos.fundustv.data.Title
import de.lychtlos.fundustv.data.Tmdb
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Genre mit den TMDB-IDs für Filme bzw. Serien (null = gibt es dort nicht). */
/** lang: eigene Originalsprache für die Kategorie (Anime = Animation aus Japan) */
data class Genre(val name: String, val movie: Int?, val tv: Int?, val lang: String? = null)

internal val GENRES = listOf(
    Genre("Action", 28, 10759), Genre("Abenteuer", 12, 10759), Genre("Animation", 16, 16), Genre("Komödie", 35, 35),
    Genre("Krimi", 80, 80), Genre("Drama", 18, 18), Genre("Thriller", 53, null), Genre("Mystery", 9648, 9648),
    Genre("Horror", 27, null), Genre("Science-Fiction", 878, 10765), Genre("Fantasy", 14, 10765), Genre("Dokumentation", 99, 99),
    Genre("Familie", 10751, 10751), Genre("Liebe", 10749, null), Genre("Historie", 36, null), Genre("Krieg", 10752, 10768),
    Genre("Western", 37, 37), Genre("Musik", 10402, null), Genre("Reality", null, 10764), Genre("Kinder", null, 10762),
    Genre("Anime", 16, 16, "ja"),
)
/** Zeiträume: (Name, von, bis) */
internal val YEARS = listOf(
    Triple("Alle Jahre", null, null), Triple("Ab 2020", "2020-01-01", null), Triple("2010er", "2010-01-01", "2019-12-31"),
    Triple("2000er", "2000-01-01", "2009-12-31"), Triple("1990er", "1990-01-01", "1999-12-31"), Triple("Älter", null, "1989-12-31"),
)
internal val RATINGS = listOf(0.0 to "Jede Bewertung", 6.0 to "★ ab 6", 7.0 to "★ ab 7", 8.0 to "★ ab 8")
private val SORTS = listOf("popularity" to "Beliebt", "new" to "Neueste", "rating" to "Beste Bewertung")

/** Zustand der Suche, bleibt beim Wechsel zur Detailseite erhalten. */
class SearchMemory {
    var query: String = ""
    var kind by mutableStateOf("alle")          // alle | serie | film | doku
    var genre by mutableStateOf<Genre?>(null)
    var years by mutableIntStateOf(0)
    var rating by mutableStateOf(0.0)
    var sort by mutableStateOf("popularity")
    var mine by mutableStateOf(false)
    var results: List<Title> = emptyList()
    var page = 1
    var lastKey = ""
    /** Reihen, Markierung */
    val home = HomeMemory()
}

/**
 * Suche wie in einem Mediathek-Katalog: ohne Suchbegriff gleich Titel nach Filtern (unabhängig von den eigenen Vorschlägen),
 * mit Suchbegriff die Treffer, ebenfalls gefiltert. Art, Genre, Zeitraum, Bewertung, Sortierung, nur eigene Dienste.
 */
@Composable
fun SearchScreen(app: AppState, mem: SearchMemory) {
    var q by remember { mutableStateOf(mem.query) }
    var results by remember { mutableStateOf(mem.results) }
    var busy by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(true) }
    var focused by remember { mutableStateOf(false) }
    val kb0 = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    var loading by remember { mutableStateOf(false) }
    val field = remember { FocusRequester() }
    // Pfeiltasten gehen nur über das Feld hinweg; erst OK öffnet Eingabe und Tastatur (sonst fing die Tastatur die Pfeile ab)
    val input = remember { FocusRequester() }
    var editing by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf(false) }
    LaunchedEffect(editing) { if (editing) { delay(30); runCatching { input.requestFocus() }; kb0?.show() } }
    val fm = LocalFocusManager.current
    val prov = app.providers
    val free = app.fundus.includeFree

    suspend fun load(page: Int): List<Title> = coroutineScope {
        val y = YEARS[mem.years]
        val types = when (mem.kind) { "film" -> listOf("movie"); "serie" -> listOf("tv"); else -> listOf("tv", "movie") }
        if (q.trim().length >= 2) {
            // Suchbegriff: Treffer, dann Filter anwenden
            val gids = mem.genre?.let { g -> listOfNotNull(g.movie, g.tv) }.orEmpty()
            Tmdb.search(q.trim(), page).filter { t ->
                (mem.kind == "alle" || (mem.kind == "doku" && isDoc(t)) || (t.m == mem.kind && !isDoc(t))) &&
                    (gids.isEmpty() || t.gids.any { it in gids }) &&
                    (mem.rating <= 0 || (t.rating ?: 0.0) >= mem.rating) &&
                    (y.second == null || t.year >= y.second!!.take(4)) && (y.third == null || (t.year.isNotEmpty() && t.year <= y.third!!.take(4)))
            }
        } else {
            val lists = types.map { type ->
                async {
                    val g = mem.genre?.let { if (type == "movie") it.movie else it.tv }
                    if (mem.genre != null && g == null) return@async emptyList<Title>()
                    val dateKey = if (type == "movie") "primary_release_date" else "first_air_date"
                    val sort = when (mem.sort) { "new" -> "$dateKey.desc"; "rating" -> "vote_average.desc"; else -> "popularity.desc" }
                    val minVotes = when (mem.sort) { "rating" -> if (type == "movie") 400 else 150; else -> if (type == "movie") 80 else 30 }
                    val extra = mutableMapOf<String, String?>("page" to page.toString())
                    // Doku: nur Genre 99; Serien/Filme: Dokus ausschließen (eigene Kategorie)
                    extra["with_genres"] = listOfNotNull(g?.toString(), if (mem.kind == "doku") "99" else null).joinToString(",").ifEmpty { null }
                    if (mem.kind == "serie" || mem.kind == "film") extra["without_genres"] = "99"
                    mem.genre?.lang?.let { extra["with_original_language"] = it }
                    y.second?.let { extra["$dateKey.gte"] = it }
                    (y.third ?: if (mem.sort == "new") java.time.LocalDate.now().toString() else null)?.let { extra["$dateKey.lte"] = it }
                    if (mem.rating > 0) extra["vote_average.gte"] = mem.rating.toString()
                    runCatching { Tmdb.discover(type, if (mem.mine) prov else emptyList(), free, sort = sort, minVotes = minVotes, extra = extra) }.getOrDefault(emptyList())
                }
            }.map { it.await() }
            // Alle: erst Serien, dann Filme, dann Dokus
            if (mem.kind == "alle") lists.flatten().sortedBy { if (isDoc(it)) 2 else if (it.m == "serie") 0 else 1 } else lists.flatten()
        }
    }

    val key = listOf(q.trim(), mem.kind, mem.genre?.name, mem.years, mem.rating, mem.sort, mem.mine).joinToString("|")
    LaunchedEffect(key) {
        mem.query = q
        if (q.isNotEmpty() && q.trim().length < 2) return@LaunchedEffect
        if (results.isNotEmpty() && key == mem.lastKey) return@LaunchedEffect
        delay(if (q.isNotEmpty()) 450 else 150)
        busy = true
        val r = try { load(1).also { busy = false } } catch (e: kotlinx.coroutines.CancellationException) { busy = false; throw e } catch (e: Exception) { emptyList() }
        results = r.distinctBy { it.k }; mem.results = results; mem.page = 1; more = r.size >= 10
        mem.lastKey = key
        busy = false
        mem.home.fRow = 0; mem.home.fSel.clear()
    }
    // Sprachsuche: Mikrofon der Fernbedienung über die Spracherkennung des Systems
    val voice = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { q = it }
    }
    val ctxV = androidx.compose.ui.platform.LocalContext.current
    val head = when {
        q.trim().length >= 2 -> "Treffer"
        else -> listOfNotNull(mem.genre?.name, YEARS[mem.years].first.takeIf { mem.years > 0 }, RATINGS.first { it.first == mem.rating }.second.takeIf { mem.rating > 0 }, SORTS.first { it.first == mem.sort }.second).joinToString(" · ")
    }
    val groups = remember(results, head) {
        listOf(
            Triple("serie", "Serien", results.filter { it.m == "serie" && !isDoc(it) }),
            Triple("film", "Filme", results.filter { it.m == "film" && !isDoc(it) }),
            Triple("doku", "Dokus", results.filter(::isDoc)),
        ).filter { it.third.isNotEmpty() }.map { (id, title, l) -> Group(id, title, listOf(Shelf("s-$id", head, l, null, null))) }
    }
    fun loadMore() {
        if (loading || busy || !more || results.isEmpty()) return
        loading = true
        val forKey = key
        app.scope.launch {
            val add = runCatching { load(mem.page + 1) }.getOrDefault(emptyList())
            if (mem.lastKey == forKey) { mem.page += 1; results = (results + add).distinctBy { it.k }; mem.results = results; more = add.size >= 10 }
            loading = false
        }
    }
    FocusBrowse(
        app, mem.home, groups,
        startAt = if (mem.results.isEmpty() && q.isEmpty()) field else null,
        onNearEnd = { loadMore() },
        empty = if (busy || mem.lastKey != key) "Suche …" else "Nichts gefunden. Filter lockern.",
        actions = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                listOf("alle" to "Alle", "serie" to "Serien", "film" to "Filme", "doku" to "Doku").forEach { (k, l) ->
                    FChip(selected = mem.kind == k, onClick = { mem.kind = k }) { Text(l, fontSize = 14.sp) }
                    Box(Modifier.width(8.dp))
                }
                Box(Modifier.width(8.dp))
                ChipToggle("Nur meine Dienste", mem.mine) { mem.mine = !mem.mine }
            }
        },
        top = {
            Row(Modifier.padding(start = 40.dp, end = 40.dp, top = 10.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.width(520.dp)
                        .onFocusChanged { focused = it.hasFocus }
                        .focusRequester(field)
                        .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { editing = true }
                        .border(2.dp, if (focused) Color.White else C.line, RoundedCornerShape(10.dp))
                        .background(C.surface, RoundedCornerShape(10.dp))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    if (q.isEmpty()) Text(if (focused && !editing) "OK drücken und tippen …" else "Titel suchen …", color = C.ink2, fontSize = 18.sp)
                    BasicTextField(
                        value = q, onValueChange = { q = it }, singleLine = true,
                        textStyle = TextStyle(color = C.ink, fontSize = 18.sp), cursorBrush = SolidColor(C.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { kb0?.hide(); fm.moveFocus(FocusDirection.Down) }),
                        modifier = Modifier.fillMaxWidth().focusRequester(input).focusProperties { canFocus = editing }
                            .onFocusChanged { if (it.isFocused) typed = true else if (typed) { typed = false; editing = false } }
                            // hoch/runter immer aus dem Feld heraus (das Textfeld verschluckt die Pfeile sonst)
                            .onPreviewKeyEvent { e ->
                                if (e.type != KeyEventType.KeyDown) false else when (e.key) {
                                    Key.DirectionDown -> fm.moveFocus(FocusDirection.Down)
                                    Key.DirectionUp -> fm.moveFocus(FocusDirection.Up)
                                    else -> false
                                }
                            },
                    )
                }
                Box(Modifier.width(12.dp))
                FChip(selected = false, onClick = {
                    val i = android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                        .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "de-DE")
                        .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Titel sagen …")
                    runCatching { voice.launch(i) }.onFailure { android.widget.Toast.makeText(ctxV, "Spracheingabe auf diesem Gerät nicht verfügbar", android.widget.Toast.LENGTH_SHORT).show() }
                }) { Text("🎤 Sprechen", fontSize = 14.sp) }
            }
        },
        header = {
            Column(Modifier.padding(start = 8.dp, top = 4.dp)) {
                ChipRow(listOf<Pair<Genre?, String>>(null to "Alle Genres") + GENRES.filter { g -> when (mem.kind) { "film" -> g.movie != null; "serie" -> g.tv != null; else -> true } }.map { it to it.name }, mem.genre, { mem.genre = it })
                ChipRow(YEARS.mapIndexed { i, y -> i to y.first } + RATINGS.map { (it.first + 100).toInt() to it.second } + SORTS.mapIndexed { i, s -> (200 + i) to s.second },
                    null, { v -> when { v < 100 -> mem.years = v; v < 200 -> mem.rating = RATINGS.first { it.first.toInt() + 100 == v }.first; else -> mem.sort = SORTS[v - 200].first } },
                    selected = { v -> when { v < 100 -> mem.years == v; v < 200 -> (mem.rating.toInt() + 100) == v; else -> SORTS[v - 200].first == mem.sort } },
                    gapAfter = setOf(YEARS.lastIndex, 100 + RATINGS.last().first.toInt()))
            }
        },
    )
}

/** Reihe aus Auswahl-Chips (eine Auswahl aktiv), optional mit Zusatz am Ende. */
@Composable
private fun <T> ChipRow(
    options: List<Pair<T, String>>,
    current: T?,
    onPick: (T) -> Unit,
    selected: ((T) -> Boolean)? = null,
    gapAfter: Set<T> = emptySet(),
    extra: (@Composable () -> Unit)? = null,
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
        items(options, key = { it.second }) { (v, label) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                FChip(selected = selected?.invoke(v) ?: (v == current), onClick = { onPick(v) }) { Text(label, fontSize = 14.sp) }
                if (v in gapAfter) Box(Modifier.width(18.dp))
            }
        }
        if (extra != null) item { Row { Box(Modifier.width(18.dp)); extra() } }
    }
}

@Composable
private fun ChipToggle(label: String, on: Boolean, onClick: () -> Unit) {
    FChip(selected = on, onClick = onClick) { Text(label, fontSize = 14.sp) }
}
