package de.lychtlos.fundustv.ui

import android.annotation.SuppressLint
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.tv.material3.Text
import de.lychtlos.fundustv.AppState
import kotlinx.coroutines.delay

/** Trailer, der in Fundus läuft: „Zurück“ führt immer zur Detailseite zurück. */
class Trailer(val key: String, val title: String)

private fun html(key: String) = """
<!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
<style>html,body{margin:0;height:100%;background:#000;overflow:hidden}#p{position:fixed;inset:0;width:100%;height:100%}</style></head>
<body><div id="p"></div>
<script src="https://www.youtube.com/iframe_api"></script>
<script>
var P,ok=false;
function onYouTubeIframeAPIReady(){
  P=new YT.Player('p',{width:'100%',height:'100%',videoId:'$key',
    playerVars:{autoplay:1,controls:0,rel:0,modestbranding:1,playsinline:1,fs:0,iv_load_policy:3,hl:'de',cc_lang_pref:'de'},
    events:{
      onReady:function(e){e.target.playVideo();},
      onStateChange:function(e){if(e.data===1){ok=true;Fundus.state('play')}else if(e.data===2)Fundus.state('pause');else if(e.data===0)Fundus.state('end');},
      onError:function(e){Fundus.failed(String(e.data))}
    }});
}
function toggle(){if(!P)return;if(P.getPlayerState()===1)P.pauseVideo();else P.playVideo();}
function seek(s){if(!P)return;P.seekTo(Math.max(0,P.getCurrentTime()+s),true);}
</script></body></html>
"""

/** Vollbild-Player über allem: OK = Pause/Weiter, ◀/▶ = 10 s, Zurück = schließen. Darf der Trailer nicht eingebettet werden → YouTube-App. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun TrailerPlayer(app: AppState) {
    val tr = app.trailer ?: return
    val ctx = LocalContext.current
    var web by remember { mutableStateOf<WebView?>(null) }
    var state by remember(tr.key) { mutableStateOf("load") }
    var hint by remember(tr.key) { mutableStateOf(true) }
    val focus = remember { FocusRequester() }
    fun close() { web?.let { it.loadUrl("about:blank"); it.destroy() }; web = null; app.trailer = null }

    BackHandler { close() }
    LaunchedEffect(tr.key) { delay(100); runCatching { focus.requestFocus() } }
    LaunchedEffect(state) { if (state == "play") { delay(3500); hint = false } else hint = true }
    // lädt nach 12 s immer noch nichts: YouTube-App als Ersatz
    LaunchedEffect(tr.key) { delay(12000); if (state == "load") { close(); openTrailerApp(ctx, tr.key)?.let { app.say(it) } } }
    DisposableEffect(tr.key) { onDispose { web?.let { it.loadUrl("about:blank"); it.destroy() }; web = null } }

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .focusRequester(focus)
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent e.key in setOf(Key.DirectionCenter, Key.Enter, Key.DirectionLeft, Key.DirectionRight, Key.MediaPlayPause, Key.DirectionUp, Key.DirectionDown)
                when (e.key) {
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.MediaPlayPause -> { web?.evaluateJavascript("toggle()", null); true }
                    Key.DirectionLeft, Key.MediaRewind -> { web?.evaluateJavascript("seek(-10)", null); hint = true; true }
                    Key.DirectionRight, Key.MediaFastForward -> { web?.evaluateJavascript("seek(10)", null); hint = true; true }
                    Key.DirectionUp, Key.DirectionDown -> { hint = !hint; true }
                    else -> false
                }
            }
            .focusable(),
    ) {
        AndroidView(
            factory = { c ->
                WebView(c).apply {
                    isFocusable = false; isFocusableInTouchMode = false
                    setBackgroundColor(android.graphics.Color.BLACK)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    webChromeClient = WebChromeClient()
                    webViewClient = WebViewClient()
                    val main = android.os.Handler(android.os.Looper.getMainLooper())
                    addJavascriptInterface(object {
                        @JavascriptInterface fun state(s: String) { main.post { state = s; if (s == "end") close() } }
                        @JavascriptInterface fun failed(code: String) {
                            main.post {
                                close()
                                // 101/150/152/153: Einbetten nicht erlaubt → wie bisher in der YouTube-App
                                openTrailerApp(ctx, tr.key)?.let { app.say(it) }
                            }
                        }
                    }, "Fundus")
                    loadDataWithBaseURL("https://lychtlos.github.io/", html(tr.key), "text/html", "utf-8", null)
                    web = this
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        if (hint) Text(
            when (state) { "load" -> "Trailer lädt …"; "pause" -> "⏸  ${tr.title} · OK = weiter · ◀ ▶ = 10 s · Zurück = schließen"; else -> "${tr.title} · OK = Pause · ◀ ▶ = 10 s · Zurück = schließen" },
            color = Color.White, fontSize = 15.sp,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 28.dp)
                .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(10.dp)).padding(horizontal = 18.dp, vertical = 10.dp),
        )
    }
}

/** Ersatz: Trailer in der YouTube-App öffnen */
fun openTrailerApp(ctx: android.content.Context, key: String): String? {
    val u = android.net.Uri.parse("https://www.youtube.com/watch?v=$key")
    for (pkg in listOf("com.google.android.youtube.tv", "com.google.android.youtube", null)) {
        val i = android.content.Intent(android.content.Intent.ACTION_VIEW, u).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        if (pkg != null) i.setPackage(pkg)
        if (runCatching { ctx.startActivity(i) }.isSuccess) return null
    }
    return "YouTube ist nicht installiert"
}
