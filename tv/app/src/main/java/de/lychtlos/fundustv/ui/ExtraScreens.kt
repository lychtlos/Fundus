@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)

package de.lychtlos.fundustv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Button
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import de.lychtlos.fundustv.AppState
import de.lychtlos.fundustv.Shelf
import de.lychtlos.fundustv.data.Availability
import de.lychtlos.fundustv.data.Title
import de.lychtlos.fundustv.data.Tmdb
import de.lychtlos.fundustv.data.providerBase
import de.lychtlos.fundustv.data.providerKeyOf
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/* ---------------- Favoriten ---------------- */

@Composable
fun FavScreen(app: AppState, mem: HomeMemory) {
    val favs = app.fundus.favorites()
    val groups = listOf("serie" to "Serien", "film" to "Filme").mapNotNull { (m, label) ->
        favs.filter { it.m == m }.takeIf { it.isNotEmpty() }?.let { Group(m, label, listOf(Shelf("fav-$m", "Favoriten", it, m))) }
    }
    Browse(app, mem, groups, header = { PageTitle("Favoriten") }, empty = "Noch keine Favoriten. Auf der Detailseite eines Titels „★ Favorit“ wählen.")
}

/* ---------------- gemeinsame Hilfe: Verfügbarkeit vieler Titel (zwischengespeichert) ---------------- */

private suspend fun availabilityOf(list: List<Title>, into: MutableMap<String, Availability?>) = coroutineScope {
    val gate = Semaphore(6)
    val got = java.util.Collections.synchronizedMap(HashMap<String, Availability?>())
    // gesammelt übernehmen: sonst rechnet die Seite nach jedem Titel alles neu
    val pump = launch { while (true) { kotlinx.coroutines.delay(400); synchronized(got) { into.putAll(got) } } }
    list.filter { it.k !in into }.map { t -> async { gate.withPermit { got[t.k] = runCatching { Tmdb.availability(t) }.getOrNull() } } }.awaitAll()
    pump.cancel()
    into.putAll(got)
}

private fun mineKeys(app: AppState) = app.providers.mapNotNull { id -> app.allProviders.firstOrNull { it.id == id } }.map { providerKeyOf(it.name) }.toSet()

/** Gewicht eines Merklisten-Titels: Claudes Reihenfolge (Bestes zuerst) zählt mit */
private fun weight(app: AppState, t: Title): Double {
    val r = app.fundus.order[t.k]?.first ?: 999
    return 1.0 + if (r < 30) (30 - r) / 15.0 else 0.0
}

/* ---------------- Abo-Planer ---------------- */

/**
 * Welcher Dienst lohnt sich als nächstes Monats-Abo? Zählt die Merkliste je Dienst (nur Abo, nicht Leihen/Kaufen),
 * gewichtet nach Claudes Reihenfolge. Je Dienst eine Reihe mit den Titeln.
 */
@Composable
fun PlannerScreen(app: AppState) {
    val mem = remember { HomeMemory() }
    val av = remember { mutableStateMapOf<String, Availability?>() }
    val wl = app.fundus.watchlist()
    LaunchedEffect(wl.size) { availabilityOf(wl, av) }
    val mine = mineKeys(app)
    data class P(val key: String, val name: String, val titles: List<Title>, val score: Double)
    val ranked = run {
        val by = LinkedHashMap<String, Pair<String, MutableList<Title>>>()
        wl.forEach { t ->
            av[t.k]?.flat?.distinctBy { providerKeyOf(it.name) }?.forEach { p ->
                by.getOrPut(providerKeyOf(p.name)) { providerBase(p.name) to mutableListOf() }.second.add(t)
            }
        }
        by.map { (k, v) -> P(k, v.first, v.second, v.second.sumOf { weight(app, it) }) }.sortedByDescending { it.score }
    }
    val best = ranked.firstOrNull { it.key !in mine }
    val loading = av.size < wl.size
    val groups = if (ranked.isEmpty()) emptyList() else listOf(Group(null, null, ranked.map { p ->
        val top = p.titles.count { (app.fundus.order[it.k]?.first ?: 999) < 15 }
        Shelf(
            "pl-${p.key}",
            (if (p.key in mine) "✓ " else "") + p.name + "  ·  ${p.titles.size} Titel" + (if (top > 0) "  ·  $top Top-Tipp" + (if (top == 1) "" else "s") else ""),
            p.titles, null,
            when { p == best -> "Empfehlung für den nächsten Abo-Monat"; p.key in mine -> "abonniert"; else -> null },
        )
    }))
    Browse(app, mem, groups, header = {
        Column(Modifier.padding(start = 8.dp, top = 4.dp, bottom = 8.dp)) {
            PageTitle("Abo-Planer")
            Text(
                when {
                    loading -> "Prüfe ${wl.size} Titel Deiner Merkliste … (${av.size} / ${wl.size})"
                    best != null -> "Nächster Abo-Monat: ${best.name} – ${best.titles.size} Titel Deiner Merkliste, nach Claudes Reihenfolge gewichtet."
                    else -> "Alles Sehenswerte läuft bei Deinen Abos."
                },
                fontSize = 16.sp, color = C.accent, fontWeight = FontWeight.SemiBold,
            )
            Text("Gezählt wird nur, was im Abo enthalten ist (nicht Leihen/Kaufen). ✓ = Du hast den Dienst gerade.", fontSize = 13.sp, color = C.ink2)
        }
    }, empty = if (loading) "Werte aus …" else "Keine Titel Deiner Merkliste bei Streaming-Diensten gefunden.")
}

/* ---------------- Heute Abend ---------------- */

private val MOODS = linkedMapOf(
    "Egal" to emptySet(),
    "Spannend" to setOf("Krimi", "Thriller", "Mystery", "Action", "Action & Adventure"),
    "Düster" to setOf("Horror", "Thriller", "Krimi", "Mystery", "Kriegsfilm", "War & Politics"),
    "Lustig" to setOf("Komödie"),
    "Leicht" to setOf("Komödie", "Familie", "Animation", "Liebesfilm", "Romantik"),
    "Episch" to setOf("Fantasy", "Science Fiction", "Sci-Fi & Fantasy", "Abenteuer", "Historie"),
    "Echt" to setOf("Dokumentarfilm", "Dokumentarserie", "Historie", "Drama"),
)

/** Drei Vorschläge für heute Abend: aus der Merkliste, bei Deinen Diensten verfügbar, nach Stimmung, Claudes Reihenfolge */
@Composable
fun TonightScreen(app: AppState) {
    val mem = remember { HomeMemory() }
    val av = remember { mutableStateMapOf<String, Availability?>() }
    var kind by remember { mutableStateOf("alle") }
    var mood by remember { mutableStateOf("Egal") }
    val wl = app.fundus.watchlist()
    LaunchedEffect(wl.size) { availabilityOf(wl, av) }
    val mineIds = app.providers.toSet()
    val mine = mineKeys(app)
    val genres = MOODS[mood].orEmpty()
    val fits = wl.filter { t ->
        (kind == "alle" || t.m == kind) &&
            (genres.isEmpty() || itemGenres(app, t).any { it in genres }) &&
            av[t.k]?.let { a -> (a.flat + a.free).any { it.id in mineIds || providerKeyOf(it.name) in mine } } == true
    }.sortedByDescending { weight(app, it) }
    val groups = if (fits.isEmpty()) emptyList() else listOf(Group(null, null, listOfNotNull(
        Shelf("tn-top", "Deine 3 für heute Abend", fits.take(3), null, "bei Deinen Diensten, Claudes Reihenfolge"),
        fits.drop(3).takeIf { it.isNotEmpty() }?.let { Shelf("tn-more", "Passt auch", it.take(30)) },
    )))
    Browse(app, mem, groups, header = {
        Column(Modifier.padding(start = 8.dp, top = 4.dp, bottom = 8.dp)) {
            PageTitle("Heute Abend")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("alle" to "Egal", "serie" to "Serie", "film" to "Film").forEach { (k, l) ->
                    FChip(selected = kind == k, onClick = { kind = k; mem.fRow = 0 }) { Text(l, fontSize = 14.sp) }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MOODS.keys.forEach { m -> FChip(selected = mood == m, onClick = { mood = m; mem.fRow = 0 }) { Text(m, fontSize = 14.sp) } }
            }
        }
    }, empty = if (av.size < wl.size) "Prüfe, was bei Deinen Diensten läuft … (${av.size} / ${wl.size})" else "Nichts Passendes bei Deinen Diensten. Andere Stimmung wählen?")
}

/* ---------------- Schnell bewerten ---------------- */

/** Nach dem Zurückkommen aus einer Streaming-App: kurz fragen, wie es war */
@Composable
fun RateDialog(app: AppState) {
    val t = app.rateAsk ?: return
    val first = remember { androidx.compose.ui.focus.FocusRequester() }
    Dialog(onDismissRequest = { app.rateAsk = null }) {
        Column(Modifier.width(620.dp).background(C.surface, RoundedCornerShape(18.dp)).padding(28.dp)) {
            Text("Wie war „${t.title}“?", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = C.ink)
            Spacer(Modifier.height(6.dp))
            Text("Deine Bewertung verbessert Claudes Tipps.", fontSize = 15.sp, color = C.ink2)
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(modifier = Modifier.focusRequester(first), onClick = { app.rateAsk = null }) { Text("Schaue noch") }
                Button(onClick = { app.setStatus(t, "love"); app.rateAsk = null }) { Text("❤ Liebling") }
                Button(onClick = { app.setStatus(t, "like"); app.rateAsk = null }) { Text("👍 Gut") }
                Button(onClick = { app.setStatus(t, "dislike"); app.rateAsk = null }) { Text("👎 Nicht meins") }
            }
        }
    }
    LaunchedEffect(t.k) { kotlinx.coroutines.delay(150); runCatching { first.requestFocus() } }
}

/* ---------------- Grund bei „Gefällt nicht“ / „Kein Interesse“ ---------------- */

/** dieselben Gründe wie in der Web-App (NR in index.html) */
val REASONS = listOf("Kenne ich schon", "Zu brutal", "Zu langsam", "Nicht mein Genre", "Zu bekannt", "Thema reizt nicht")

@Composable
fun ReasonDialog(app: AppState) {
    val t = app.reasonAsk ?: return
    val first = remember { androidx.compose.ui.focus.FocusRequester() }
    Dialog(onDismissRequest = { app.reasonAsk = null }, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.width(560.dp).background(C.surface, RoundedCornerShape(18.dp)).padding(28.dp)) {
            Text("Warum nicht?", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = C.ink)
            Spacer(Modifier.height(6.dp))
            Text("„${t.title}“ · Claude lernt daraus für die nächsten Tipps.", fontSize = 15.sp, color = C.ink2)
            Spacer(Modifier.height(20.dp))
            REASONS.chunked(3).forEachIndexed { r, row ->
                Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEachIndexed { i, x ->
                        FChip(selected = false, modifier = if (r == 0 && i == 0) Modifier.focusRequester(first) else Modifier, onClick = { app.setReason(t, x); app.reasonAsk = null }) { Text(x, fontSize = 15.sp) }
                    }
                }
            }
            OutlinedButton(onClick = { app.reasonAsk = null }) { Text("Ohne Grund") }
        }
    }
    LaunchedEffect(t.k) { kotlinx.coroutines.delay(150); runCatching { first.requestFocus() } }
}

/* ---------------- Trefferquote der KI-Tipps ---------------- */

@Composable
fun HitRates(app: AppState) {
    val (all, by) = remember(app.fundus) { app.fundus.hitRates() }
    Column {
        if (all.total == 0) { Text("Noch keine bewerteten Tipps.", fontSize = 15.sp, color = C.ink2); return@Column }
        Text("${all.pct} % Treffer", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = C.accent)
        Text("${all.good} von ${all.total} bewerteten Tipps gemerkt oder gut bewertet (alle Bereiche)", fontSize = 14.sp, color = C.ink2)
        by.take(8).forEach { h ->
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(h.label, fontSize = 14.sp, color = C.ink, maxLines = 1, modifier = Modifier.width(190.dp))
                androidx.compose.foundation.layout.Box(Modifier.width(240.dp).height(8.dp).background(C.surface2, RoundedCornerShape(4.dp))) {
                    if (h.pct > 0) androidx.compose.foundation.layout.Box(Modifier.width((240 * h.pct / 100f).dp).height(8.dp).background(C.accent, RoundedCornerShape(4.dp)))
                }
                Text("  ${h.pct} %  ·  ${h.good}/${h.total}", fontSize = 13.sp, color = C.ink2)
            }
        }
    }
}
