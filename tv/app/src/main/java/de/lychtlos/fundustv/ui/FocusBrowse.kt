@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)

package de.lychtlos.fundustv.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import de.lychtlos.fundustv.AppState
import de.lychtlos.fundustv.Screen
import de.lychtlos.fundustv.Shelf
import de.lychtlos.fundustv.data.Availability
import de.lychtlos.fundustv.data.Details
import de.lychtlos.fundustv.data.Title
import de.lychtlos.fundustv.data.Tmdb
import de.lychtlos.fundustv.data.providerBase
import de.lychtlos.fundustv.data.providerKeyOf
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

/** Hintergrund im Fokus-Layout: fast schwarzer Ton der Fundus-Farbe */
val FOCUS_BG = Color(0xFF050B0A)
private val BOX = Color.Black.copy(alpha = 0.62f)

private class FRow(val g: Group, val s: Shelf)

/**
 * Fokus-Layout: eine Reihe aktiv in der Bildmitte, die markierte Karte steht immer an derselben Stelle
 * (Mitte), die Reihe läuft darunter durch. Über und unter der Karte je eine Textbox mit den Infos.
 * Nachbarreihen klein und gedimmt. Steuerung selbst gebaut: hoch/runter = Reihe darüber/darunter,
 * links/rechts = Titel davor/danach, ganz oben geht es zum Filter, ganz links ins Menü.
 */
@Composable
fun FocusBrowse(app: AppState, mem: HomeMemory, groups: List<Group>, header: @Composable () -> Unit, empty: String) {
    val rows = groups.flatMap { g -> g.shelves.filter { it.items.isNotEmpty() }.map { FRow(g, it) } }
    val ri = mem.fRow.coerceIn(0, (rows.size - 1).coerceAtLeast(0))
    val cur = rows.getOrNull(ri)
    val idx = cur?.let { (mem.fSel[it.s.id] ?: 0).coerceIn(0, it.s.items.lastIndex) } ?: 0
    val t = cur?.s?.items?.getOrNull(idx)
    var showFilter by remember { mutableStateOf(app.stack.size > 1) }
    val ctrl = remember { FocusRequester() }
    var ctrlFocused by remember { mutableStateOf(false) }
    val may = LocalMayFocus.current
    LaunchedEffect(rows.isNotEmpty()) { if (rows.isNotEmpty()) { delay(150); if (may()) runCatching { ctrl.requestFocus() } } }

    // Details + Verfügbarkeit des markierten Titels (kurz warten: schnelles Durchblättern lädt nicht alles)
    var det by remember { mutableStateOf<Details?>(null) }
    var av by remember { mutableStateOf<Availability?>(null) }
    LaunchedEffect(t?.k) {
        det = null; av = null
        if (t == null) return@LaunchedEffect
        mem.hero = t
        delay(200)
        coroutineScope {
            val a = async { runCatching { Tmdb.availability(t) }.getOrNull() }
            det = runCatching { Tmdb.details(t) }.getOrNull()
            av = a.await()
        }
    }
    val mineKeys = remember(app.providers, app.allProviders) {
        app.providers.mapNotNull { id -> app.allProviders.firstOrNull { it.id == id } }.map { providerKeyOf(it.name) }.toSet()
    }

    Column(Modifier.fillMaxSize().background(FOCUS_BG)) {
        // Kopfzeile: Bereich, Filter-Knopf, Position
        Row(Modifier.padding(start = 40.dp, top = 16.dp, end = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            if (app.stack.size == 1) Text(app.tab.label, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = C.ink)
            Spacer(Modifier.width(16.dp))
            FChip(selected = showFilter, onClick = { showFilter = !showFilter }) { Text(if (showFilter) "Filter ▴" else "Filter ▾", fontSize = 14.sp) }
            Spacer(Modifier.width(16.dp))
            if (cur != null) Text(
                listOfNotNull(cur.g.title, cur.s.label).joinToString("  ›  ") + "   ·   ${idx + 1} / ${cur.s.items.size}",
                fontSize = 13.sp, color = C.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        AnimatedVisibility(showFilter, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Box(Modifier.padding(start = 32.dp)) { header() }
        }
        if (rows.isEmpty()) { Message(empty); return@Column }

        val col = mem.fCol
        LaunchedEffect(ri) { runCatching { col.animateScrollToItem(ri) } }
        BoxWithConstraints(
            Modifier.weight(1f).fillMaxWidth()
                .onFocusChanged { ctrlFocused = it.isFocused }
                .focusRequester(ctrl)
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val c = rows.getOrNull(ri) ?: return@onPreviewKeyEvent false
                    val n = c.s.items.size
                    when (e.key) {
                        Key.DirectionRight -> { if (idx < n - 1) mem.fSel[c.s.id] = idx + 1; true }
                        Key.DirectionLeft -> if (idx > 0) { mem.fSel[c.s.id] = idx - 1; true } else false
                        Key.DirectionDown -> { if (ri < rows.size - 1) mem.fRow = ri + 1; true }
                        Key.DirectionUp -> if (ri > 0) { mem.fRow = ri - 1; true } else false
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                            c.s.items.getOrNull(idx)?.let { mem.focusKey = c.s.id + "|" + it.k; app.go(Screen.Detail(it)) }; true
                        }
                        else -> false
                    }
                }
                .focusable(),
        ) {
            val w = maxWidth
            LazyColumn(
                state = col,
                userScrollEnabled = false,
                contentPadding = PaddingValues(top = 40.dp, bottom = 400.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                itemsIndexed(rows, key = { _, r -> r.s.id }) { i, r ->
                    val sel = (mem.fSel[r.s.id] ?: 0).coerceIn(0, r.s.items.lastIndex)
                    val state = mem.rows.getOrPut(r.s.id) { LazyListState() }
                    if (i == ri) ActiveRow(r, sel, state, w, ctrlFocused, det, av, mineKeys)
                    else SmallRow(r, sel, state, w)
                }
            }
        }
    }
}

private val BIG = 132.dp
private val MID = 100.dp
private val SMALL = 74.dp

@Composable
private fun ActiveRow(r: FRow, sel: Int, state: LazyListState, w: Dp, focused: Boolean, det: Details?, av: Availability?, mine: Set<String>) {
    val t = r.s.items[sel]
    LaunchedEffect(sel) { runCatching { state.animateScrollToItem(sel) } }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        // obere Box: Titel groß, darunter Art · Genres · Bewertung · Jahr · Staffeln/Folgen, dann Dienste
        Column(
            Modifier.width(560.dp).height(88.dp).background(BOX, RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)).padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(t.title, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = C.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val genres = det?.genres?.take(2)?.joinToString(", ")?.ifEmpty { null }
            val extent = when {
                det == null -> null
                t.m == "serie" && det.seasons > 0 -> "${det.seasons} Staffel${if (det.seasons == 1) "" else "n"}" + (if (det.episodes > 0) " · ${det.episodes} Folgen" else "")
                else -> det.runtime.ifEmpty { null }
            }
            Text(
                listOfNotNull(medLabel(t.m), genres, t.rating?.let { "★ " + String.format(java.util.Locale.GERMANY, "%.1f", it) }, t.year.ifEmpty { null }, extent).joinToString("  ·  "),
                fontSize = 13.sp, color = C.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            val services = av?.let { a ->
                val l = (a.flat + a.free).groupBy { providerKeyOf(it.name) }.map { (k, g) -> (if (k in mine) "✓ " else "") + providerBase(g.minBy { it.name.length }.name) to (k in mine) }
                    .sortedByDescending { it.second }.map { it.first }
                if (l.isEmpty()) "Bei keinem Dienst im Abo" else l.joinToString("  ·  ")
            } ?: "Dienste werden geladen …"
            Text(services, fontSize = 13.sp, color = C.accent, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        // Reihe: markierte Karte immer in der Mitte, größer, umrandet, heller
        LazyRow(
            state = state,
            userScrollEnabled = false,
            contentPadding = PaddingValues(start = w / 2 - BIG / 2, end = w / 2),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().height(BIG * 1.5f + 8.dp),
        ) {
            itemsIndexed(r.s.items, key = { _, it -> it.k }) { i, it -> FCard(it, i == sel, focused, if (i == sel) BIG else MID) }
        }
        // untere Box: KI-Einordnung bzw. „weil …“, darunter kurze Inhaltsangabe
        Column(
            Modifier.width(560.dp).height(84.dp).background(BOX, RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp)).padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (!t.why.isNullOrEmpty()) Text(
                (if (t.ai) "✦ " else "↳ ") + t.why, fontSize = 14.sp, lineHeight = 18.sp, color = C.accent, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            )
            Text(
                det?.overview ?: "", fontSize = 13.sp, lineHeight = 17.sp, color = C.ink2,
                maxLines = if (t.why.isNullOrEmpty()) 4 else 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(14.dp))
    }
}

@Composable
private fun SmallRow(r: FRow, sel: Int, state: LazyListState, w: Dp) {
    LaunchedEffect(sel) { runCatching { state.scrollToItem(sel) } }
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).graphicsLayer { alpha = 0.38f }, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(listOfNotNull(r.g.title, r.s.label).joinToString("  ›  "), fontSize = 13.sp, color = C.ink2, maxLines = 1)
        Spacer(Modifier.height(4.dp))
        LazyRow(
            state = state,
            userScrollEnabled = false,
            contentPadding = PaddingValues(start = w / 2 - SMALL / 2, end = w / 2),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            itemsIndexed(r.s.items, key = { _, it -> it.k }) { _, it -> FCard(it, false, false, SMALL) }
        }
    }
}

@Composable
private fun FCard(t: Title, sel: Boolean, focused: Boolean, width: Dp) {
    val wd by animateDpAsState(width, tween(220), label = "w")
    val a by animateFloatAsState(if (sel) 1f else 0.55f, tween(220), label = "a")
    val shape = RoundedCornerShape(10.dp)
    Box(
        Modifier.size(wd, wd * 1.5f)
            .graphicsLayer { alpha = a }
            .clip(shape)
            .background(C.surface)
            .then(if (sel) Modifier.border(3.dp, if (focused) C.accent else C.ink2, shape) else Modifier),
    ) {
        if (t.poster != null) AsyncImage(t.poster, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else Text(t.title, fontSize = 12.sp, color = C.ink, modifier = Modifier.padding(8.dp))
    }
}

