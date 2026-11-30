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

class MainActivity : ComponentActivity() {
    private lateinit var app: AppState

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Auth.init(applicationContext)
        // Bilder weich einblenden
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

        // beim Start: auf neue Version hinweisen
        lifecycleScope.launch {
            delay(6000)
            val l = de.lychtlos.fundustv.data.Updater.latest()
            if (l != null && l > de.lychtlos.fundustv.data.Updater.current) app.say("Update verfügbar (Build $l): Einstellungen → Update")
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

        setContent {
            val base = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(base.density * app.uiScale, base.fontScale)) {
            FundusTheme {
                BackHandler(enabled = app.stack.size > 1) { app.back() }
                // Zurück auf einer Unterseite des Menüs führt zu „Entdecken“
                BackHandler(enabled = app.stack.size == 1 && app.tab != de.lychtlos.fundustv.Tab.Discover) { app.open(de.lychtlos.fundustv.Tab.Discover) }
                Box(Modifier.fillMaxSize().background(C.bg)) {
                    // Seitenwechsel: neue Seite gleitet leicht herein und blendet ein, die alte bleibt darunter stehen
                    // (kein Durchscheinen des dunklen Hintergrunds). Vorwärts von rechts, zurück von links.
                    de.lychtlos.fundustv.ui.Shell(app, rail = app.screen != Screen.Login) {
                    androidx.compose.animation.AnimatedContent(
                        targetState = app.screen to app.stack.size,
                        transitionSpec = {
                            val fwd = targetState.second >= initialState.second
                            val ease = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f)
                            (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(280, easing = ease)) +
                                androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.tween(320, easing = ease)) { w -> if (fwd) w / 14 else -w / 14 } +
                                androidx.compose.animation.scaleIn(androidx.compose.animation.core.tween(320, easing = ease), initialScale = if (fwd) 0.985f else 1.01f))
                                .togetherWith(androidx.compose.animation.ExitTransition.KeepUntilTransitionsFinished)
                                .apply { targetContentZIndex = targetState.second.toFloat() + if (fwd) 1f else 0f }
                        },
                        contentKey = { (s, d) -> when (s) { is Screen.Detail -> "d" + s.title.k + d; is Screen.Provider -> "pv" + s.id + d; is Screen.Person -> "p" + s.id + d; else -> s.toString() } },
                        label = "screen",
                    ) { (s, d) ->
                        Box(Modifier.fillMaxSize().background(C.bg)) {
                            when (s) {
                                Screen.Main -> MainScreen(app, mems)
                                Screen.Login -> LoginScreen(app)
                                is Screen.Detail -> androidx.compose.runtime.key(s.title.k, d) { DetailScreen(app, s.title) }
                                is Screen.Provider -> androidx.compose.runtime.key("pv" + s.id, d) { de.lychtlos.fundustv.ui.ProviderScreen(app, s) }
                                is Screen.Person -> androidx.compose.runtime.key("p" + s.id, d) { de.lychtlos.fundustv.ui.PersonScreen(app, s) }
                            }
                        }
                    }
                    }
                    var splash by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(!restored) }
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
                }
            }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        app.saveLast()
    }

    override fun onResume() {
        super.onResume()
        KeepAlive.start(this)
        de.lychtlos.fundustv.data.Helper.note?.let { app.say(it); de.lychtlos.fundustv.data.Helper.note = null }
        // erster Start oder lange Pause: alles neu laden; sonst nur prüfen, ob sich das Konto geändert hat
        if (System.currentTimeMillis() - app.lastFull > 30 * 60 * 1000L) app.refresh()
        else app.checkRemote()
    }
}
