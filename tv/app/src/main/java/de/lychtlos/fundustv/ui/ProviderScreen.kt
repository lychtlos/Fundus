@file:OptIn(ExperimentalTvMaterial3Api::class)

package de.lychtlos.fundustv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.FilterChip
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import de.lychtlos.fundustv.AppState
import de.lychtlos.fundustv.Screen
import de.lychtlos.fundustv.Shelf
import de.lychtlos.fundustv.data.Provider
import de.lychtlos.fundustv.data.Title
import de.lychtlos.fundustv.data.Tmdb
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Kleine Logo-Kacheln der eigenen Dienste (Startseite). Klick öffnet den Katalog des Dienstes. */
@Composable
fun ProviderTiles(app: AppState) {
    val mine = app.providers.mapNotNull { id -> app.allProviders.firstOrNull { it.id == id } }
    if (mine.isEmpty()) return
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(start = 8.dp, end = 48.dp, top = 6.dp, bottom = 6.dp)) {
        items(mine, key = { it.id }) { p ->
            Surface(
                onClick = { app.go(Screen.Provider(p.id, p.name, p.logo)) },
                modifier = Modifier.size(56.dp),
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
                colors = ClickableSurfaceDefaults.colors(containerColor = C.surface, focusedContainerColor = C.surface2),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.12f),
            ) {
                if (p.logo != null) AsyncImage(p.logo, p.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)))
                else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(p.name.take(2), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = C.ink) }
            }
        }
    }
}

/**
 * Katalog eines Dienstes: Serien oder Filme (getrennt), oben „Aktuell beliebt“, dann „Für Dich“, dann je Genre.
 * Filter: Zeitraum und Bewertung. Bekannte Titel und eigene Regeln werden ausgeblendet.
 */
@Composable
fun ProviderScreen(app: AppState, p: Screen.Provider) {
    var kind by remember(p.id) { mutableStateOf("serie") }
    var years by remember(p.id) { mutableIntStateOf(0) }
    var rating by remember(p.id) { mutableStateOf(0.0) }
    val key = "$kind|$years|$rating"
    val mem = remember(p.id, key) { HomeMemory() }
    var shelves by remember(p.id, key) { mutableStateOf<List<Shelf>?>(null) }

    LaunchedEffect(p.id, key) {
        shelves = null
        val type = if (kind == "film") "movie" else "tv"
        val dateKey = if (type == "movie") "primary_release_date" else "first_air_date"
        val y = YEARS[years]
        val base = mutableMapOf<String, String?>()
        y.second?.let { base["$dateKey.gte"] = it }
        y.third?.let { base["$dateKey.lte"] = it }
        if (rating > 0) base["vote_average.gte"] = rating.toString()
        val free = app.fundus.includeFree
        val known = app.fundus.items.keys
        val ok = { t: Title -> t.k !in known && app.fundus.passes(t) }
        val prov = listOf(p.id)
        suspend fun disc(sort: String = "popularity.desc", minVotes: Int = if (type == "movie") 60 else 25, extra: Map<String, String?> = emptyMap()) =
            runCatching { Tmdb.discover(type, prov, free, sort = sort, minVotes = minVotes, extra = base + extra) }.getOrDefault(emptyList()).filter(ok)

        val out = mutableListOf<Shelf>()
        // 1. aktuell beliebt: JustWatch-Trend für diesen Dienst in Deutschland (TMDB-Popularität ist weltweit
        //    und hebt alte Dauerbrenner wie „Friends“ nach oben); nur wenn JustWatch nicht antwortet, TMDB
        val yFrom = y.second?.take(4) ?: ""; val yTo = y.third?.take(4) ?: "9999"
        val jw = runCatching { Tmdb.jwPopular(p.id, kind) }.getOrDefault(emptyList())
        val pop = if (jw.isNotEmpty()) coroutineScope {
            val gate = Semaphore(6)
            jw.map { id -> async { gate.withPermit { Tmdb.byId(kind, id) } } }.awaitAll().filterNotNull()
                .filter { ok(it) && Tmdb.langOk(it) && it.year >= yFrom && it.year <= yTo && (rating <= 0 || (it.rating ?: 0.0) >= rating) }
        } else emptyList()
        if (pop.isNotEmpty()) out += Shelf("pv-pop", "Aktuell beliebt", pop, kind, "bei ${p.name} · JustWatch-Trend")
        else disc().takeIf { it.isNotEmpty() }?.let { out += Shelf("pv-pop", "Aktuell beliebt", it, kind, "bei ${p.name} · TMDB (JustWatch nicht verfügbar)") }
        shelves = out.toList()

        // 2. für Dich: KI-Tipps, die hier verfügbar sind, dann Lieblingsgenres
        val tips = coroutineScope {
            val gate = Semaphore(4)
            app.fundus.tips.filter { it.m == kind && ok(it) }.map { t ->
                async { gate.withPermit { runCatching { Tmdb.availability(t) }.getOrNull()?.let { a -> if ((a.flat + a.free).any { it.id == p.id }) t else null } } }
            }.awaitAll().filterNotNull()
        }
        val gCount = HashMap<Int, Int>()
        app.fundus.items.values.filter { it["m"] == kind && it["status"] in setOf("like", "love", "watch") }
            .forEach { o -> (o["gids"] as? List<*>)?.mapNotNull { (it as? Number)?.toInt() }?.forEach { g -> gCount[g] = (gCount[g] ?: 0) + if (o["status"] == "love") 2 else 1 } }
        val topG = gCount.entries.sortedByDescending { it.value }.take(3).map { it.key }
        val gNames = topG.mapNotNull { id -> GENRES.firstOrNull { (if (type == "movie") it.movie else it.tv) == id }?.name }
        val byGenre = if (topG.isEmpty()) emptyList() else disc(sort = "vote_average.desc", minVotes = if (type == "movie") 300 else 100, extra = mapOf("with_genres" to topG.joinToString("|")))
            .map { it.copy(why = "Passt zu Deinen Genres: " + gNames.joinToString(", ")) }
        val forYou = (tips + byGenre).distinctBy { it.k }
        if (forYou.isNotEmpty()) out += Shelf("pv-you", "Für Dich", forYou, kind, if (tips.isNotEmpty()) "✦ KI-Tipps zuerst, dann Deine Genres" else "nach Deinen Lieblingsgenres")
        shelves = out.toList()

        // 3. je Genre
        val genres = GENRES.mapNotNull { g -> (if (type == "movie") g.movie else g.tv)?.let { Triple(g.name, it, g.lang) } }.distinctBy { "${it.second}|${it.third}" }
        val rows = coroutineScope {
            val gate = Semaphore(6)
            genres.map { (name, id, lang) -> async { gate.withPermit { name to disc(extra = mapOf("with_genres" to id.toString()) + (lang?.let { mapOf("with_original_language" to it) } ?: emptyMap())) } } }.awaitAll()
        }
        rows.filter { it.second.size >= 4 }.forEach { (name, l) -> out += Shelf("pv-g-$name", name, l, kind, null) }
        shelves = out.toList()
    }

    Box(Modifier.fillMaxSize().background(C.bg)) {
        Browse(
            app = app, mem = mem,
            groups = listOf(Group(kind, null, shelves.orEmpty())).filter { it.shelves.isNotEmpty() },
            header = {
                Column(Modifier.padding(start = 8.dp, top = 14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (p.logo != null) AsyncImage(p.logo, null, contentScale = ContentScale.Crop, modifier = Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)))
                        Spacer(Modifier.width(12.dp))
                        Text(p.name, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = C.ink)
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(top = 8.dp, end = 48.dp)) {
                        items(listOf("serie" to "Serien", "film" to "Filme")) { (v, l) -> FChip(selected = kind == v, onClick = { kind = v }) { Text(l, fontSize = 14.sp) } }
                        item { Spacer(Modifier.width(14.dp)) }
                        items(YEARS.indices.toList()) { i -> FChip(selected = years == i, onClick = { years = i }) { Text(YEARS[i].first, fontSize = 14.sp) } }
                        item { Spacer(Modifier.width(14.dp)) }
                        items(RATINGS) { (v, l) -> FChip(selected = rating == v, onClick = { rating = v }) { Text(l, fontSize = 14.sp) } }
                    }
                }
            },
            empty = if (shelves == null) "Lädt …" else "Nichts gefunden. Filter lockern.",
        )
    }
}
