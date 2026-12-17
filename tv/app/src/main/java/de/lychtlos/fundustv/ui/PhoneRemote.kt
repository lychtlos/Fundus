package de.lychtlos.fundustv.ui

import android.app.Activity
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Läuft die TV-App auf einem Handy (kein Android TV)? Dann TV-Ansicht nachbilden + Fernbedienung einblenden. */
fun isPhone(ctx: android.content.Context) = !ctx.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)

/**
 * Fernbedienung zum Antippen (nur auf dem Handy): sendet dieselben Tasten wie die echte Fernbedienung.
 * Gedrückt halten wiederholt die Taste (wie am TV, z. B. links halten öffnet das Menü).
 */
@Composable
fun PhoneRemote(modifier: Modifier = Modifier) {
    val act = LocalContext.current as? Activity ?: return
    var shown by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()

    @Composable
    fun Key(label: String, code: Int, size: Int = 40) {
        Box(
            Modifier.padding(3.dp).size(size.dp).background(Color.White.copy(alpha = 0.16f), CircleShape)
                .pointerInput(code) {
                    awaitEachGesture {
                        awaitFirstDown()
                        val down = SystemClock.uptimeMillis()
                        act.dispatchKeyEvent(KeyEvent(down, down, KeyEvent.ACTION_DOWN, code, 0))
                        var rep = 0
                        val job: Job = scope.launch {
                            delay(400)
                            while (true) { rep++; val t = SystemClock.uptimeMillis(); act.dispatchKeyEvent(KeyEvent(down, t, KeyEvent.ACTION_DOWN, code, rep)); delay(90) }
                        }
                        waitForUpOrCancellation()
                        job.cancel()
                        val t = SystemClock.uptimeMillis()
                        act.dispatchKeyEvent(KeyEvent(down, t, KeyEvent.ACTION_UP, code, 0))
                    }
                },
            contentAlignment = Alignment.Center,
        ) { Text(label, fontSize = 16.sp, color = Color.White) }
    }

    Column(
        modifier.background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(16.dp)).padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(width = 60.dp, height = 18.dp).pointerInput(Unit) { awaitEachGesture { awaitFirstDown(); waitForUpOrCancellation(); shown = !shown } }, contentAlignment = Alignment.Center) {
            Text(if (shown) "▾ Fernb." else "▴ Fernb.", fontSize = 10.sp, color = Color.White.copy(alpha = 0.7f))
        }
        if (!shown) return@Column
        Key("▲", KeyEvent.KEYCODE_DPAD_UP)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Key("◀", KeyEvent.KEYCODE_DPAD_LEFT)
            Key("OK", KeyEvent.KEYCODE_DPAD_CENTER, 46)
            Key("▶", KeyEvent.KEYCODE_DPAD_RIGHT)
        }
        Key("▼", KeyEvent.KEYCODE_DPAD_DOWN)
        Spacer(Modifier.size(2.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { Key("↩", KeyEvent.KEYCODE_BACK, 34) }
    }
}
