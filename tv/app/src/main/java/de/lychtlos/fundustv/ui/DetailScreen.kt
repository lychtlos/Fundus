@file:OptIn(ExperimentalTvMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package de.lychtlos.fundustv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.lerp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import de.lychtlos.fundustv.AppState
import de.lychtlos.fundustv.Screen
import de.lychtlos.fundustv.data.Availability
import de.lychtlos.fundustv.data.Details
import de.lychtlos.fundustv.data.Launcher
import de.lychtlos.fundustv.data.Provider
import de.lychtlos.fundustv.data.Title
import de.lychtlos.fundustv.data.Tmdb
import kotlinx.coroutines.launch

/** Detailseite; im Fokus-Layout alles etwa 18 % kleiner (Schrift, Abstände, Darsteller) */
@Composable
fun DetailScreen(app: AppState, start: Title) {
    if (!app.focusLayout) { DetailBody(app, start); return }
    val dens = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(dens.density * 0.82f, dens.fontScale),
    ) { DetailBody(app, start) }
}

@Composable
private fun DetailBody(app: AppState, start: Title) {
    val fm = app.focusLayout
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var d by remember(start.k) { mutableStateOf<Details?>(null) }
    var av by remember(start.k) { mutableStateOf<Availability?>(null) }
    var similar by remember(start.k) { mutableStateOf<List<Title>>(emptyList()) }
    var err by remember(start.k) { mutableStateOf<String?>(null) }
    val firstBtn = remember(start.k) { FocusRequester() }
    var tint by remember(start.k) { mutableStateOf<Color?>(null) }
    var full by remember(start.k) { mutableStateOf(false) }
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    val toTop: (androidx.compose.ui.focus.FocusState) -> Unit = { f -> if (f.hasFocus && list.firstVisibleItemIndex + list.firstVisibleItemScrollOffset > 0) scope.launch { list.animateScrollToItem(0) } }

    LaunchedEffect(start.k) {
        launch { d = runCatching { Tmdb.details(start) }.onFailure { err = it.message }.getOrNull() }
        launch { av = runCatching { Tmdb.availability(start) }.getOrDefault(Availability()) }
        launch { similar = runCatching { Tmdb.recommendations(start) }.getOrDefault(emptyList()) }
        // Hintergrundfarbe aus dem Cover, wie in der Web-App
        launch { tint = start.poster?.let { coverColor(ctx, it) } }
    }

    val t = d?.title ?: start
    val mine = app.providers.toSet()
    // Abo-Dienste zuerst die eigenen, dann übrige Abo-/Gratis-Angebote
    val watchable: List<Provider> = av?.let { a ->
        (a.flat.filter { it.id in mine } + a.free.filter { it.id in mine } + a.flat.filter { it.id !in mine } + a.free.filter { it.id !in mine })
            .distinctBy { it.id }
    } ?: emptyList()

    // erster Knopf, sobald er da ist (Listen bauen Einträge erst beim Messen: kurz wiederholen)
    LaunchedEffect(av) {
        if (av != null) repeat(8) {
            if (runCatching { firstBtn.requestFocus() }.isSuccess) return@LaunchedEffect
            kotlinx.coroutines.delay(60)
        }
    }

    val glow by animateColorAsState(tint ?: C.bg, tween(600), label = "tint")
    Box(Modifier.fillMaxSize().background(if (fm) FOCUS_BG else C.bg).let { if (fm) it else it.background(Brush.verticalGradient(listOf(lerp(C.bg, glow, 0.38f), C.bg))) }) {
        val backdrop = t.backdrop
        if (fm && backdrop != null) {
            // Fokus-Layout: Bild abgedunkelt und unscharf im Hintergrund
            AsyncImage(
                model = backdrop, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().blur(28.dp).graphicsLayer { alpha = 0.32f },
            )
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(FOCUS_BG.copy(alpha = 0.3f), FOCUS_BG.copy(alpha = 0.85f)))))
        } else if (backdrop != null) {
            AsyncImage(
                model = backdrop, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth(0.75f).fillMaxSize().align(Alignment.TopEnd),
            )
            val base = lerp(C.bg, glow, 0.30f)
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(base, base.copy(alpha = 0.85f), Color.Transparent), endX = 1300f)))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, C.bg), startY = 500f)))
        }

        // Google TV scrollt fokussierte Elemente standardmäßig weit nach oben (Handlung wäre abgeschnitten) – hier nur so weit wie nötig
        val metaLine = listOfNotNull(
            t.year.ifEmpty { null },
            d?.runtime?.ifEmpty { null },
            d?.genres?.take(3)?.joinToString(", ")?.ifEmpty { null },
            t.rating?.let { "★ " + String.format(java.util.Locale.GERMANY, "%.1f", it) + " (TMDB)" },
        ).joinToString("  ·  ")
        Column(Modifier.fillMaxSize()) {
        if (fm) Column(
            Modifier.padding(start = 56.dp, top = 28.dp, end = 56.dp).width(900.dp)
                .background(Color.Black.copy(alpha = 0.62f), RoundedCornerShape(16.dp))
                .padding(horizontal = 22.dp, vertical = 14.dp),
        ) {
            Text(if (t.m == "film") "FILM" else "SERIE", fontSize = 13.sp, letterSpacing = 2.sp, color = if (t.m == "film") C.film else C.serie, fontWeight = FontWeight.Bold)
            Text(t.title, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, color = C.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(metaLine, fontSize = 16.sp, color = C.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // Release-Radar: neue Folge/Staffel bzw. Kino-/Digitalstart, sofort aus den Detaildaten
            d?.radar?.forEach { Text("✦ $it", fontSize = 16.sp, color = C.accent, fontWeight = FontWeight.SemiBold, maxLines = 1) }
        }
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides de.lychtlos.fundustv.ui.MinimalScroll) {
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(start = 56.dp, top = if (fm) 16.dp else 48.dp, bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item {
                // Text auf dunkler, leicht transparenter Fläche
                Column(
                    Modifier.stopUp().width(780.dp)
                        .background(Color.Black.copy(alpha = 0.58f), RoundedCornerShape(18.dp))
                        .padding(horizontal = 22.dp, vertical = 18.dp),
                ) {
                    if (!fm) {
                        Text(if (t.m == "film") "FILM" else "SERIE", fontSize = 13.sp, letterSpacing = 2.sp, color = if (t.m == "film") C.film else C.serie, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text(t.title, fontSize = 40.sp, fontWeight = FontWeight.ExtraBold, color = C.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(8.dp))
                        Text(metaLine, fontSize = 16.sp, color = C.ink2)
                    }
                    val status = app.fundus.status(t.k)
                    (listOfNotNull(statusLabel(status), if (app.fundus.followed(t.k)) "Verfolgt" else null).joinToString(" · ").ifEmpty { null })?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(it, fontSize = 14.sp, color = C.mark, fontWeight = FontWeight.SemiBold)
                    }
                    if (start.why != null) {
                        Spacer(Modifier.height(12.dp))
                        Text((if (start.ai) "✦ " else "↳ ") + start.why, fontSize = 17.sp, color = C.accent)
                    }
                    if (!d?.tagline.isNullOrEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        Text(d!!.tagline, fontSize = 17.sp, color = C.ink, fontWeight = FontWeight.SemiBold)
                    }
                    // Infozeile: FSK, Status, Staffeln/Folgen, Regie bzw. Idee, Sender, nächste Folge
                    val dd = d
                    if (dd != null) {
                        val info = listOfNotNull(
                            dd.cert.ifEmpty { null }?.let { "FSK $it" },
                            dd.status.ifEmpty { null },
                            if (t.m == "serie" && dd.episodes > 0) "${dd.seasons} Staffel${if (dd.seasons == 1) "" else "n"}, ${dd.episodes} Folgen" else null,
                            dd.makers.takeIf { it.isNotEmpty() }?.let { dd.makersLabel + ": " + it.joinToString(", ") },
                            dd.networks.takeIf { it.isNotEmpty() }?.joinToString(", "),
                        ).joinToString("  ·  ")
                        if (info.isNotEmpty()) { Spacer(Modifier.height(6.dp)); Text(info, fontSize = 14.sp, color = C.ink2, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                        if (!fm && dd.nextEpisode.isNotEmpty()) { Spacer(Modifier.height(4.dp)); Text("Nächste Folge: " + dd.nextEpisode, fontSize = 14.sp, color = C.accent, fontWeight = FontWeight.SemiBold) }
                    }
                    Spacer(Modifier.height(10.dp))
                    // Handlung: fokussierbar (damit man zurück nach oben kommt), OK zeigt den ganzen Text
                    androidx.tv.material3.Surface(
                        onClick = { full = !full },
                        modifier = Modifier.fillMaxWidth().onFocusChanged(toTop),
                        shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
                        colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(containerColor = Color.Transparent, focusedContainerColor = C.surface2.copy(alpha = 0.85f), contentColor = C.ink, focusedContentColor = C.ink),
                        scale = androidx.tv.material3.ClickableSurfaceDefaults.scale(focusedScale = 1f),
                    ) {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                            Text(d?.overview?.ifEmpty { "Keine Beschreibung." } ?: err ?: "", fontSize = 16.sp, color = C.ink, maxLines = if (full) 40 else 5, overflow = TextOverflow.Ellipsis, lineHeight = 23.sp)
                            if ((d?.overview?.length ?: 0) > 320) Text(if (full) "Weniger" else "Ganzen Text lesen (OK)", fontSize = 13.sp, color = C.ink2, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
            }

            // Ansehen-Knöpfe
            item {
                Column(Modifier.onFocusChanged(toTop)) {
                    Text(
                        when {
                            av == null -> "Verfügbarkeit …"
                            watchable.isEmpty() -> "In keinem Abo"
                            else -> "Ansehen bei"
                        },
                        fontSize = 15.sp, color = C.ink2, modifier = Modifier.padding(bottom = 10.dp),
                    )
                    LazyRow(Modifier.offset(x = (-8).dp), horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(start = 8.dp, end = 56.dp, top = 4.dp, bottom = 4.dp)) {
                        items(watchable, key = { it.id }) { p ->
                            val own = p.id in mine
                            val installed = remember(p.id) { Launcher.isInstalled(ctx, p) }
                            val mod = if (p == watchable.first()) Modifier.focusRequester(firstBtn) else Modifier
                            val content: @Composable () -> Unit = {
                                if (p.logo != null) {
                                    AsyncImage(p.logo, null, Modifier.size(28.dp).clip(RoundedCornerShape(6.dp)))
                                    Spacer(Modifier.width(10.dp))
                                }
                                Text(p.name + if (!installed) " · nicht installiert" else "", fontSize = 15.sp)
                            }
                            val onClick: () -> Unit = {
                                scope.launch { app.markPlayed(t); Launcher.open(ctx, p, t)?.let { app.say(it) } }
                            }
                            if (own) Button(onClick = onClick, modifier = mod) { content() }
                            else OutlinedButton(onClick = onClick, modifier = mod) { content() }
                        }
                    }
                    if (Launcher.tivimateInstalled(ctx)) {
                        OutlinedButton(
                            onClick = { app.markPlayed(t); Launcher.tivimate(ctx, t)?.let { app.say(it) } },
                            modifier = Modifier.padding(top = 10.dp).let { if (av != null && watchable.isEmpty()) it.focusRequester(firstBtn) else it },
                        ) { Text("In TiviMate suchen", fontSize = 15.sp) }
                    }
                    val rent = av?.rent.orEmpty().filter { r -> watchable.none { it.id == r.id } }
                    if (rent.isNotEmpty()) {
                        Text(
                            "Leihen/Kaufen: " + rent.take(5).joinToString(", ") { it.name },
                            fontSize = 14.sp, color = C.ink2, modifier = Modifier.padding(top = 10.dp),
                        )
                    }
                }
            }

            // Fundus-Aktionen
            item {
                val status = app.fundus.status(t.k)
                val watch = status == "watch"
                val fol = app.fundus.followed(t.k)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (t.m == "serie") ActionButton(if (fol) Icons.Filled.PlayCircle else Icons.Outlined.PlayCircle, if (fol) "Verfolgt" else "Verfolgen", fol) { app.toggleFol(t) }
                    val fav = app.fundus.fav(t.k)
                    ActionButton(if (fav) Icons.Filled.Star else Icons.Filled.StarBorder, if (fav) "Favorit" else "Favorit", fav) { app.toggleFav(t) }
                    ActionButton(
                        if (watch) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder, if (watch) "Gemerkt" else "Merken", watch,
                        if (av != null && watchable.isEmpty() && !Launcher.tivimateInstalled(ctx)) Modifier.focusRequester(firstBtn) else Modifier,
                    ) {
                        app.setStatus(t, if (watch) null else "watch")
                    }
                    ActionButton(Icons.Filled.ThumbUp, "Gefällt mir", status == "like") { app.setStatus(t, if (status == "like") null else "like") }
                    ActionButton(Icons.Filled.Favorite, "Liebling", status == "love") { app.setStatus(t, if (status == "love") null else "love") }
                    ActionButton(Icons.Filled.ThumbDown, "Gefällt nicht", status == "dislike") { app.setStatus(t, if (status == "dislike") null else "dislike") }
                    ActionButton(Icons.Filled.VisibilityOff, "Kein Interesse", status == "hide") { app.setStatus(t, if (status == "hide") null else "hide") }
                }
            }

            // Staffeln und Folgen
            val sl = d?.seasonList.orEmpty()
            if (t.m == "serie" && t.id > 0 && sl.isNotEmpty()) {
                item { Episodes(t, sl, d?.lastSeason ?: 1, d?.cert.orEmpty(), app) }
            }

            // Trailer
            val trailers = d?.trailers.orEmpty()
            if (trailers.isNotEmpty()) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        trailers.forEach { (name, key) ->
                            OutlinedButton(onClick = { app.trailer = de.lychtlos.fundustv.ui.Trailer(key, t.title) }) {
                                Icon(Icons.Filled.PlayCircle, null, Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(if (trailers.size == 1) "Trailer" else name.take(28), fontSize = 15.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }

            // Besetzung
            val people = d?.people.orEmpty()
            if (people.isNotEmpty()) {
                item {
                    Column(if (similar.isEmpty()) Modifier.stopDown() else Modifier) {
                        Text("Besetzung", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = C.ink, modifier = Modifier.padding(top = 8.dp, bottom = 6.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(end = 56.dp, top = 8.dp, bottom = 8.dp)) {
                            items(people, key = { it.name + it.role }) { p -> PersonCard(p) { if (p.id > 0) app.go(Screen.Person(p.id, p.name, p.photo)) } }
                        }
                    }
                }
            }

            if (similar.isNotEmpty()) {
                item {
                    Column(Modifier.stopDown()) {
                        Text("Ähnlich", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = C.ink, modifier = Modifier.padding(top = 12.dp, bottom = 10.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(start = 6.dp, end = 56.dp, top = 12.dp, bottom = 16.dp)) {
                            items(similar, key = { it.k }) { s ->
                                PosterCard(s, onClick = { app.go(Screen.Detail(s)) }, width = 130.dp)
                            }
                        }
                    }
                }
            }
        }
        }
        }
    }
}


/** Trailer in der YouTube-App des Fernsehers öffnen. */
private fun openTrailer(ctx: android.content.Context, key: String): String? {
    val u = android.net.Uri.parse("https://www.youtube.com/watch?v=$key")
    for (pkg in listOf("com.google.android.youtube.tv", "com.google.android.youtube", null)) {
        val i = android.content.Intent(android.content.Intent.ACTION_VIEW, u).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        if (pkg != null) i.setPackage(pkg)
        if (runCatching { ctx.startActivity(i) }.isSuccess) return null
    }
    return "YouTube ist nicht installiert"
}

@Composable
private fun PersonCard(p: de.lychtlos.fundustv.data.Person, onClick: () -> Unit) {
    androidx.tv.material3.Surface(
        onClick = onClick,
        modifier = Modifier.width(120.dp),
        shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(containerColor = Color.Transparent, focusedContainerColor = C.surface2, contentColor = C.ink, focusedContentColor = C.ink),
    ) {
        Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(88.dp).clip(androidx.compose.foundation.shape.CircleShape).background(C.surface2), contentAlignment = Alignment.Center) {
                if (p.photo != null) AsyncImage(p.photo, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                else Text(p.name.split(" ").mapNotNull { it.firstOrNull()?.toString() }.take(2).joinToString(""), fontSize = 22.sp, color = C.ink2, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(6.dp))
            Text(p.name, fontSize = 13.sp, color = C.ink, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            if (p.role.isNotEmpty()) Text(p.role, fontSize = 12.sp, color = C.ink2, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}

private fun statusLabel(s: String?) = when (s) {
    "watch" -> "Gemerkt"
    "like" -> "Gefällt Dir"
    "love" -> "♥ Liebling"
    "dislike" -> "Gefällt nicht"
    "hide" -> "Ausgeblendet"
    else -> null
}

/** Mittlere, kräftige Farbe des Covers (für den Hintergrund der Detailseite). */
private suspend fun coverColor(ctx: android.content.Context, url: String): Color? = runCatching {
    val req = coil.request.ImageRequest.Builder(ctx).data(url).size(36, 54).allowHardware(false).build()
    val bmp = (coil.Coil.imageLoader(ctx).execute(req).drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap ?: return null
    var r = 0L; var g = 0L; var b = 0L; var n = 0L
    for (x in 0 until bmp.width) for (y in 0 until bmp.height) {
        val p = bmp.getPixel(x, y)
        val pr = (p shr 16) and 255; val pg = (p shr 8) and 255; val pb = p and 255
        val mx = maxOf(pr, pg, pb); val mn = minOf(pr, pg, pb)
        val w = 1 + (mx - mn) / 16        // farbige Pixel zählen mehr als graue
        r += pr * w; g += pg * w; b += pb * w; n += w
    }
    if (n == 0L) null else Color((r / n).toInt(), (g / n).toInt(), (b / n).toInt())
}.getOrNull()

@Composable
private fun ActionButton(icon: ImageVector, label: String, active: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    // kurzes „Pop“ beim Aktivieren, wie das Herz in der Web-App
    val pop = remember { Animatable(1f) }
    var was by remember { mutableStateOf(active) }
    LaunchedEffect(active) {
        if (active && !was) { pop.snapTo(1.4f); pop.animateTo(1f, spring(dampingRatio = 0.35f, stiffness = 500f)) }
        was = active
    }
    OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        colors = if (active) ButtonDefaults.colors(containerColor = C.accent.copy(alpha = 0.25f), contentColor = C.accent) else ButtonDefaults.colors(),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value })
        Spacer(Modifier.width(8.dp))
        Text(label, fontSize = 15.sp)
    }
}

@Composable
private fun Episodes(t: Title, seasons: List<Pair<Int, Int>>, last: Int, cert: String, app: de.lychtlos.fundustv.AppState) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val tivi = remember { Launcher.tivimateInstalled(ctx) }
    var sn by remember(t.k) { mutableStateOf(seasons.firstOrNull { it.first == last }?.first ?: seasons.first().first) }
    var eps by remember(t.k, sn) { mutableStateOf<List<de.lychtlos.fundustv.data.Episode>?>(null) }
    LaunchedEffect(t.k, sn) { eps = try { Tmdb.season(t.id, sn) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyList() } }
    val today = java.time.LocalDate.now().toString()
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp, bottom = 6.dp)) {
            Text("Staffeln & Folgen", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = C.ink)
            if (cert.isNotEmpty()) Text("   FSK $cert", fontSize = 14.sp, color = C.ink2)
            if (tivi) Text("   OK: Folge in TiviMate · lange drücken: ganzer Text", fontSize = 13.sp, color = C.ink2)
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(start = 6.dp, end = 56.dp, top = 6.dp, bottom = 6.dp)) {
            items(seasons, key = { it.first }) { (n, c) ->
                FChip(selected = sn == n, onClick = { sn = n }) { Text((if (n == 0) "Specials" else "Staffel $n") + "  $c", fontSize = 14.sp) }
            }
        }
        val L = eps
        when {
            L == null -> Text("Lädt …", color = C.ink2, fontSize = 14.sp, modifier = Modifier.padding(6.dp))
            L.isEmpty() -> Text("Keine Folgen gefunden.", color = C.ink2, fontSize = 14.sp, modifier = Modifier.padding(6.dp))
            else -> LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(start = 6.dp, end = 56.dp, top = 10.dp, bottom = 16.dp)) {
                items(L, key = { "${it.s}-${it.e}" }) { e ->
                    EpisodeCard(e, e.date.isNotEmpty() && e.date > today, onPlay = if (tivi) ({
                        app.markPlayed(t); Launcher.tivimate(ctx, t, de.lychtlos.fundustv.data.Helper.Ep(e.s, e.e, e.name))?.let { app.say(it) }
                    }) else null)
                }
            }
        }
    }
}

@Composable
private fun EpisodeCard(e: de.lychtlos.fundustv.data.Episode, future: Boolean, onPlay: (() -> Unit)?) {
    var open by remember { mutableStateOf(false) }
    androidx.tv.material3.Surface(
        onClick = { if (onPlay != null && !future) onPlay() else open = !open },
        onLongClick = { open = !open },
        modifier = Modifier.width(300.dp).graphicsLayer { alpha = if (future) 0.6f else 1f },
        shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
        colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(containerColor = C.surface, focusedContainerColor = C.surface2, contentColor = C.ink, focusedContentColor = C.ink),
        scale = androidx.tv.material3.ClickableSurfaceDefaults.scale(focusedScale = 1.04f),
    ) {
        Column {
            Box(Modifier.fillMaxWidth().height(169.dp).background(C.surface2)) {
                if (e.still != null) AsyncImage(e.still, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                else Text("${e.e}", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = C.ink2, modifier = Modifier.align(Alignment.Center))
            }
            Column(Modifier.padding(12.dp)) {
                Text("${e.e}. ${e.name}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val dt = e.date.split("-").let { if (it.size == 3) it[2] + "." + it[1] + "." + it[0] else "" }
                Text(listOfNotNull(
                    e.runtime.takeIf { it > 0 }?.let { "$it Min." },
                    e.rating?.let { "★ " + String.format(java.util.Locale.GERMANY, "%.1f", it) },
                    dt.ifEmpty { null }?.let { if (future) "ab $it" else it },
                ).joinToString(" · "), fontSize = 12.sp, color = C.ink2)
                if (e.overview.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(e.overview + if (e.english) " (englisch)" else "", fontSize = 13.sp, lineHeight = 18.sp, maxLines = if (open) 14 else 4, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** oberster Bereich der Seite: Pfeil hoch ins Leere abfangen (harte Grenze oben) */
private fun Modifier.stopUp(): Modifier = this.then(Modifier.onPreviewKeyEvent { e ->
    e.key == androidx.compose.ui.input.key.Key.DirectionUp
})

/** letzte Reihe der Seite: Pfeil runter ins Leere abfangen (sonst rutscht der Fokus ins Unsichtbare) */
private fun Modifier.stopDown(): Modifier = this.then(Modifier.onPreviewKeyEvent { e ->
    e.key == androidx.compose.ui.input.key.Key.DirectionDown
})
