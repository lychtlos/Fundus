package de.lychtlos.fundustv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.togetherWith
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.tv.material3.Text
import de.lychtlos.fundustv.data.Auth
import de.lychtlos.fundustv.ui.C
import de.lychtlos.fundustv.ui.DetailScreen
import de.lychtlos.fundustv.ui.FundusTheme
import de.lychtlos.fundustv.ui.LoginScreen
import de.lychtlos.fundustv.ui.Splash
import de.lychtlos.fundustv.ui.MainScreen
import de.lychtlos.fundustv.ui.Memories
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collectLatest

private val DPAD = setOf(android.view.KeyEvent.KEYCODE_DPAD_UP, android.view.KeyEvent.KEYCODE_DPAD_DOWN, android.view.KeyEvent.KEYCODE_DPAD_LEFT, android.view.KeyEvent.KEYCODE_DPAD_RIGHT, android.view.KeyEvent.KEYCODE_DPAD_CENTER)

class MainActivity : ComponentActivity() {
    private lateinit var app: AppState

    /**
     * Notanker: geht eine Pfeiltaste ins Leere (Fokus verloren, z. B. nachdem eine Seite neu geladen hat),
     * Fokus auf die sichtbare Seite zurückholen statt „nichts geht mehr“.
     */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        // Pfeil links lange halten (≥ 0,6 s): Menü öffnen, egal wo man ist
        if (event.keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT && event.action == android.view.KeyEvent.ACTION_DOWN &&
            event.repeatCount > 0 && event.eventTime - event.downTime >= 600 && ::app.isInitialized
        ) {
            if (!app.railFocused) app.openRail?.invoke()
            return true
        }
        val handled = super.dispatchKeyEvent(event)
        if (BuildConfig.TEST && event.action == android.view.KeyEvent.ACTION_UP && ::app.isInitialized) window.decorView.postDelayed({ logFocus() }, 450)
        if (!handled && event.action == android.view.KeyEvent.ACTION_DOWN && event.keyCode in DPAD && ::app.isInitialized && !app.railFocused) {
            app.recoverFocus?.invoke()
            return true
        }
        return handled
    }

    /** Test: Pfeil links 1,2 s gehalten, mit Wiederholungen wie von der Fernbedienung */
    private fun holdLeft() = lifecycleScope.launch {
        val k = android.view.KeyEvent.KEYCODE_DPAD_LEFT
        val t0 = android.os.SystemClock.uptimeMillis()
        var r = 0
        while (android.os.SystemClock.uptimeMillis() - t0 < 1200) {
            dispatchKeyEvent(android.view.KeyEvent(t0, android.os.SystemClock.uptimeMillis(), android.view.KeyEvent.ACTION_DOWN, k, r))
            delay(if (r++ == 0) 400 else 50)
        }
        dispatchKeyEvent(android.view.KeyEvent(t0, android.os.SystemClock.uptimeMillis(), android.view.KeyEvent.ACTION_UP, k, 0))
    }

    /** Zustand für die automatischen Tests (nur Debug-Build), siehe tv/test/run.py */
    private var logN = 0
    private fun logFocus() {
        val o = org.json.JSONObject().put("n", ++logN).put("ready", app.ready).put("loading", app.loading).put("tab", app.tab.name).put("screen", app.screen.javaClass.simpleName).put("depth", app.stack.size)
            .put("rail", app.railFocused).put("base", app.baseHas).put("over", app.overHas).put("ctrl", app.ctrlHas).put("info", app.infoOk).put("marked", app.marked)
            .put("dialog", app.reasonAsk != null || app.rateAsk != null || app.update != null || app.trailer != null)
        android.util.Log.i("FundusTest", o.toString())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Auth.init(applicationContext)
        if (BuildConfig.TEST && intent.getBooleanExtra("demo", false)) de.lychtlos.fundustv.data.Demo.on = true
        de.lychtlos.fundustv.data.Fundus.dir = filesDir
        de.lychtlos.fundustv.data.Tmdb.dir = java.io.File(cacheDir, "tmdb")
        // Bilder: großzügiger RAM-Speicher (30 %) und 300 MB auf dem Gerät, weich einblenden
        coil.Coil.setImageLoader(
            coil.ImageLoader.Builder(applicationContext)
                .crossfade(220)
                .memoryCache { coil.memory.MemoryCache.Builder(applicationContext).maxSizePercent(0.20).build() }
                .diskCache { coil.disk.DiskCache.Builder().directory(cacheDir.resolve("img")).maxSizeBytes(300L * 1024 * 1024).build() }
                .respectCacheHeaders(false)
                .build()
        )
        app = AppState(applicationContext)
        val mems = Memories()
        // nach Neustart durch das System: letzte Seite wiederherstellen, ohne Startbildschirm
        val restored = app.restoreLast()

        // auf neue Version hinweisen: beim Start und, weil Fundus im Speicher bleibt, höchstens alle 12 Stunden erneut
        lifecycleScope.launch {
            delay(6000)
            launch(kotlinx.coroutines.Dispatchers.IO) { de.lychtlos.fundustv.data.Tmdb.trim() }
            var last = 0L
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (System.currentTimeMillis() - last < 12 * 3600_000L) return@repeatOnLifecycle
            last = System.currentTimeMillis()
            val l = de.lychtlos.fundustv.data.Updater.latest()
            if (l != null && l > de.lychtlos.fundustv.data.Updater.current && !de.lychtlos.fundustv.data.Demo.on) app.update = l
            }
        }

        // solange die App sichtbar ist: alle 90 s prüfen, ob sich das Fundus-Konto geändert hat
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (isActive) {
                    delay(90_000)
                    app.checkRemote()
                }
            }
        }

        // Startbildschirm-Reihen (Google TV / Projectivy) nachziehen, wenn sich Favoriten, Tipps oder Merkliste ändern
        lifecycleScope.launch {
            androidx.compose.runtime.snapshotFlow { app.fundus }.collectLatest { f ->
                delay(4000)
                // Konto noch nicht da (Start ohne Netz): Reihen nicht leeren
                if (app.user != null && !app.accountReady) return@collectLatest
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    de.lychtlos.fundustv.data.HomeChannels.sync(applicationContext, f.favorites(), f.tips, f.watchlist())
                }
            }
        }
        handleLink(intent)

        setContent {
            val base = androidx.compose.ui.platform.LocalDensity.current
            // Handy: TV-Ansicht nachbilden – Bildschirmbreite = 960 dp wie am Fernseher (1080p bei Dichte 2)
            val phone = remember { de.lychtlos.fundustv.ui.isPhone(this@MainActivity) }
            val widthPx = androidx.compose.ui.platform.LocalConfiguration.current.let { it.screenWidthDp * base.density }
            val dens = if (phone) widthPx / 960f else base.density * app.uiScale
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(dens, if (phone) 1f else base.fontScale)) {
            FundusTheme {
                BackHandler(enabled = app.stack.size > 1) { app.back() }
                // Zurück auf einer Unterseite des Menüs führt zu „Entdecken“
                BackHandler(enabled = app.stack.size == 1 && app.tab != de.lychtlos.fundustv.Tab.Discover) { app.open(de.lychtlos.fundustv.Tab.Discover) }
                Box(Modifier.fillMaxSize()) { // Grundfarbe kommt vom Fenster (Theme)
                    // Seitenwechsel: neue Seite gleitet leicht herein und blendet ein, die alte bleibt darunter stehen
                    // (kein Durchscheinen des dunklen Hintergrunds). Vorwärts von rechts, zurück von links.
                    de.lychtlos.fundustv.ui.Shell(app, mems)
                    de.lychtlos.fundustv.ui.UpdateDialog(app)
                    de.lychtlos.fundustv.ui.RateDialog(app)
                    de.lychtlos.fundustv.ui.ReasonDialog(app)
                    de.lychtlos.fundustv.ui.TrailerPlayer(app)
                    var splash by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(true) } // Startanimation bei jedem Kaltstart (auch wenn die letzte Seite wiederhergestellt wird)
                    if (splash) Splash(ready = app.ready) { splash = false }
                    val msg = app.toast
                    LaunchedEffect(msg) { if (msg != null) { delay(3500); app.toast = null } }
                    AnimatedVisibility(
                        visible = msg != null, enter = fadeIn(), exit = fadeOut(),
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 36.dp),
                    ) {
                        Text(
                            msg ?: "",
                            color = C.ink, fontSize = 16.sp,
                            modifier = Modifier
                                .background(C.surface2, RoundedCornerShape(10.dp))
                                .padding(horizontal = 22.dp, vertical = 12.dp),
                        )
                    }
                    if (phone) de.lychtlos.fundustv.ui.PhoneRemote(Modifier.align(Alignment.BottomEnd).padding(10.dp))
                }
            }
            }
        }
        }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLink(intent)
    }

    /** Karte auf dem Startbildschirm: fundus://title/serie/1234 öffnet den Titel, fundus://tab/fav den Bereich */
    private fun handleLink(i: android.content.Intent?) {
        val u = i?.data ?: return
        if (u.scheme != "fundus") return
        lifecycleScope.launch {
            while (!app.ready) delay(100)
            when (u.host) {
                "title" -> {
                    val m = u.pathSegments.getOrNull(0) ?: return@launch
                    val id = u.pathSegments.getOrNull(1)?.toIntOrNull() ?: return@launch
                    val t = app.fundus.items["$m:$id"]?.let { de.lychtlos.fundustv.data.FundusData.itemToTitle(it) }
                        ?: de.lychtlos.fundustv.data.Tmdb.byId(m, id) ?: return@launch
                    app.toTab(app.tab)
                    app.go(Screen.Detail(t))
                }
                "test" -> if (BuildConfig.TEST) { if (u.lastPathSegment == "hold") { holdLeft(); return@launch } else app.reasonAsk = app.fundus.watchlist().firstOrNull() }
                "planner" -> { app.toTab(app.tab); app.go(Screen.Planner) }
                "tonight" -> { app.toTab(app.tab); app.go(Screen.Tonight) }
                "tab" -> app.toTab(when (u.pathSegments.getOrNull(0) ?: u.lastPathSegment) {
                    "fav" -> de.lychtlos.fundustv.Tab.Favs
                    "watch" -> de.lychtlos.fundustv.Tab.Watch
                    "search" -> de.lychtlos.fundustv.Tab.Search
                    "news" -> de.lychtlos.fundustv.Tab.News
                    "follow" -> de.lychtlos.fundustv.Tab.Follow
                    "settings" -> de.lychtlos.fundustv.Tab.Settings
                    else -> de.lychtlos.fundustv.Tab.Discover
                })
            }
            // Fokus auf die geöffnete Seite, auch wenn er vorher im Menü stand
            app.afterNav?.invoke()
        }
    }

    override fun onStop() {
        super.onStop()
        app.trailer = null // sonst liefe der Ton des Trailers nach „Home“ weiter
        app.saveLast()
    }

    override fun onResume() {
        super.onResume()
        KeepAlive.start(this)
        de.lychtlos.fundustv.data.Launcher.forgetApps()
        de.lychtlos.fundustv.data.Helper.note?.let { app.say(it); de.lychtlos.fundustv.data.Helper.note = null }
        app.checkRate()
        // erster Start oder lange Pause: alles neu laden; sonst nur prüfen, ob sich das Konto geändert hat
        if (System.currentTimeMillis() - app.lastFull > 30 * 60 * 1000L) app.refresh()
        else app.checkRemote()
    }
}
