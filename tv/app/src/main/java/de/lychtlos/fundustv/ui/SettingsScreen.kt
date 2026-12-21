@file:OptIn(ExperimentalTvMaterial3Api::class)

package de.lychtlos.fundustv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Button
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.FilterChip
import androidx.tv.material3.Icon
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import de.lychtlos.fundustv.AppState
import de.lychtlos.fundustv.BuildConfig
import de.lychtlos.fundustv.Screen
import de.lychtlos.fundustv.data.Auth
import de.lychtlos.fundustv.data.Launcher
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(app: AppState) {
    val ctx = LocalContext.current
    val first = remember { FocusRequester() }
    val may = LocalMayFocus.current
    @Suppress("UNUSED_VARIABLE") val unused = may
    val mine = app.providers.toSet()
    // eigene Dienste zuerst, dann installierte, dann die wichtigsten übrigen
    // installierte Dienst-Apps einmal im Hintergrund ermitteln (früher bei jedem Vergleich → 2–3 s Verzögerung)
    var installed by remember { androidx.compose.runtime.mutableStateOf(emptySet<Int>()) }
    LaunchedEffect(app.allProviders) {
        installed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { app.allProviders.filter { Launcher.isInstalled(ctx, it) }.map { it.id }.toSet() }
    }
    var showHidden by remember { androidx.compose.runtime.mutableStateOf(false) }
    val hidden = app.hiddenProviders
    // Einstieg nach Klick im Menü: erster Knopf der Seite
    androidx.compose.runtime.DisposableEffect(first) { app.entry = first; onDispose { if (app.entry === first) app.entry = null } }
    val list0 = remember(app.allProviders, mine, installed) {
        // wichtige deutsche Dienste (u. a. Joyn, Mediatheken) immer anbieten, auch wenn TMDB sie weit hinten führt
        val pin = listOf("joyn", "zdf", "ard", "rtl", "wow", "magenta", "arte", "3sat", "paramount", "apple tv", "disney", "netflix", "amazon prime", "mubi", "crunchyroll", "sky")
        // Kanal-Varianten („… Amazon Channel“, „… Apple TV Channel“) und Werbe-/Basis-Tarife weglassen (außer gewählt)
        val variant = Regex("(?i)channel|with ads|\\bbasic\\b|\\bstandard\\b")
        val clean = app.allProviders.filter { it.id in mine || !variant.containsMatchIn(it.name) }
        val sorted = clean.sortedWith(
            compareByDescending<de.lychtlos.fundustv.data.Provider> { it.id in mine }
                .thenByDescending { it.id in installed }
        )
        val pinned = clean.filter { p -> pin.any { p.name.lowercase().startsWith(it) } }
        (sorted.take(60) + pinned).distinctBy { it.id }
    }
    val list = if (showHidden) list0 else list0.filter { it.id !in hidden || it.id in mine }

    LazyColumn(
        Modifier.fillMaxSize().background(C.bg),
        contentPadding = PaddingValues(56.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { Text("Einstellungen", fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, color = C.ink) }

        item { Section("Konto") }
        item {
            val u = app.user
            Column {
                if (u != null) {
                    Text(u.name.ifEmpty { u.email }, color = C.ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    if (u.name.isNotEmpty() && u.email.isNotEmpty()) Text(u.email, color = C.ink2, fontSize = 14.sp)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = { app.refresh(); app.say("Lädt neu") }, modifier = Modifier.focusRequester(first)) { Text("Synchronisieren") }
                        OutlinedButton(onClick = { app.logout() }) { Text("Abmelden") }
                    }
                } else {
                    Text("Nicht verbunden", color = C.ink2, fontSize = 15.sp)
                    Spacer(Modifier.height(10.dp))
                    if (Auth.configured) {
                        Button(onClick = { app.go(Screen.Login) }, modifier = Modifier.focusRequester(first)) { Text("Mit Google anmelden") }
                    } else {
                        Text(
                            "Anmeldung nicht eingerichtet (tv/README.md)",
                            color = C.mark, fontSize = 14.sp,
                        )
                    }
                }
            }
        }

        item { Section("Streamingdienste") }
        item {
            Text("OK = abonniert an/aus · lange drücken = Dienst ausblenden" + if (hidden.isNotEmpty()) " (${hidden.size} ausgeblendet)" else "", color = C.ink2, fontSize = 14.sp)
            Spacer(Modifier.height(8.dp))
            if (list.isEmpty()) Text("Lädt …", color = C.ink2)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                list.forEachIndexed { i, p ->
                    val sel = p.id in mine
                    val check: (@Composable () -> Unit)? = if (sel) {
                        { Icon(Icons.Filled.Check, null, Modifier.size(18.dp)) }
                    } else null
                    FChip(
                        selected = sel,
                        onClick = { app.toggleProvider(p.id) },
                        onLongClick = {
                            app.toggleHidden(p.id)
                            app.say(if (p.id in app.hiddenProviders) "${p.name} ausgeblendet" else "${p.name} wieder eingeblendet")
                        },
                        modifier = if (app.user == null && !Auth.configured && i == 0) Modifier.focusRequester(first) else Modifier,
                        leadingIcon = check,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (p.logo != null) {
                                AsyncImage(p.logo, null, Modifier.size(22.dp).clip(RoundedCornerShape(5.dp)))
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(p.name + (if (p.id in installed) "  · installiert" else "") + (if (p.id in hidden) "  · ausgeblendet" else ""), fontSize = 14.sp)
                        }
                    }
                }
                if (hidden.isNotEmpty()) FChip(selected = showHidden, onClick = { showHidden = !showHidden }) {
                    Text(if (showHidden) "Ausgeblendete verbergen" else "Ausgeblendete zeigen (${hidden.size})", fontSize = 14.sp)
                }
            }
        }

        item { Section("KI-Tipps") }
        item { HitRates(app) }

        item { Section("Darstellung") }
        item {
            Column {
                Text("Größe der Oberfläche", color = C.ink, fontSize = 16.sp)
                Spacer(Modifier.height(8.dp))
                androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
                    listOf(0.75f to "Klein", 0.85f to "Mittel", 0.95f to "Groß", 1f to "Sehr groß").forEach { (v, l) ->
                        FChip(selected = kotlin.math.abs(app.uiScale - v) < 0.01f, onClick = { app.setScale(v) }) { Text(l, fontSize = 15.sp) }
                    }
                }
            }
        }

        item { Section("Update") }
        item {
            val U = de.lychtlos.fundustv.data.Updater
            var latest by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<Int?>(null) }
            var state by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            LaunchedEffect(Unit) { latest = U.latest() }
            Column {
                val l = latest
                Text(
                    "Installiert: Build ${U.current}" + when { l == null -> " · Prüfe …"; l > U.current -> " · Neu: Build $l"; else -> " · aktuell" },
                    color = if (l != null && l > U.current) C.accent else C.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                )
                Text("Installiert die neueste Version direkt aus Fundus. So bleibt der Helfer erlaubt, ohne ADB-Befehl.", color = C.ink2, fontSize = 14.sp)
                if (!U.mayInstall(ctx)) Text("Einmalig nötig: „Unbekannte Apps installieren“ für Fundus erlauben.", color = C.mark, fontSize = 14.sp)
                state?.let { Text(it, color = C.ink2, fontSize = 14.sp) }
                Spacer(Modifier.height(10.dp))
                androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
                    Button(onClick = {
                        if (!U.mayInstall(ctx)) { U.openInstallPermission(ctx); return@Button }
                        state = "Lade …"
                        scope.launch {
                            val err = U.install(ctx) { p -> state = "Lade … $p %" }
                            state = err ?: "Wird installiert – Fundus startet danach neu"
                        }
                    }) { Text(if (l != null && l > U.current) "Update installieren" else "Neueste Version installieren") }
                    if (!U.mayInstall(ctx)) OutlinedButton(onClick = { U.openInstallPermission(ctx) }) { Text("Erlauben") }
                }
            }
        }

        item { Section("Helfer") }
        item {
            val on = remember(app.toast) { de.lychtlos.fundustv.data.Helper.enabled(ctx) }
            Column {
                Text(if (on) "Eingeschaltet" else "Aus", color = if (on) C.accent else C.ink2, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text("Reicht den Titel nach der Profilauswahl nach, sucht ohne direkten Link in der App und trägt die Suche in TiviMate ein.", color = C.ink2, fontSize = 14.sp)
                if (!on) Text("Einschalten: Bedienungshilfen → Fundus-Helfer → An", color = C.ink2, fontSize = 14.sp)
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = { de.lychtlos.fundustv.data.Helper.openSettings(ctx) }) { Text(if (on) "Bedienungshilfen öffnen" else "Helfer einschalten") }
                val log = remember(app.toast) { de.lychtlos.fundustv.data.Helper.log.toList() }
                if (log.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text("Letzte Schritte", color = C.ink2, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    log.take(12).forEach { Text(it, color = C.ink2, fontSize = 12.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace) }
                }
            }
        }

        item { Section("Info") }
        item {
            Text(
                "Fundus TV ${BuildConfig.VERSION_NAME} · Daten: TMDB, JustWatch. This product uses the TMDB API but is not endorsed or certified by TMDB.",
                color = C.ink2, fontSize = 13.sp,
            )
        }
    }
}

@Composable
private fun Section(t: String) {
    Text(t, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = C.accent, modifier = Modifier.padding(top = 14.dp))
}
