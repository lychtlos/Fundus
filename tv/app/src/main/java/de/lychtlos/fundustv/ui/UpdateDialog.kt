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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Button
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import de.lychtlos.fundustv.AppState
import de.lychtlos.fundustv.data.Updater
import kotlinx.coroutines.launch

/** Beim Start gefundenes Update: direkt hier installieren, ohne Umweg über die Einstellungen. */
@Composable
fun UpdateDialog(app: AppState) {
    val build = app.update ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    Dialog(onDismissRequest = { if (!busy) app.update = null }) {
        Column(
            Modifier.width(520.dp).background(C.surface, RoundedCornerShape(18.dp)).padding(28.dp),
        ) {
            Text("Update verfügbar", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = C.ink)
            Spacer(Modifier.height(6.dp))
            Text("Build $build ist da (installiert: Build ${Updater.current}).", fontSize = 16.sp, color = C.ink2)
            if (!Updater.mayInstall(ctx)) Text("Einmalig nötig: „Unbekannte Apps installieren“ für Fundus erlauben.", fontSize = 14.sp, color = C.mark)
            state?.let { Spacer(Modifier.height(6.dp)); Text(it, fontSize = 15.sp, color = C.ink) }
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(modifier = Modifier.focusRequester(first), onClick = {
                    if (busy) return@Button
                    if (!Updater.mayInstall(ctx)) { Updater.openInstallPermission(ctx); return@Button }
                    busy = true; state = "Lade …"
                    scope.launch {
                        val err = Updater.install(ctx) { p -> state = "Lade … $p %" }
                        if (err != null) { state = err; busy = false } else state = "Wird installiert – Fundus startet danach neu"
                    }
                }) { Text(if (Updater.mayInstall(ctx)) "Jetzt installieren" else "Erlauben") }
                OutlinedButton(onClick = { if (!busy) app.update = null }) { Text("Später") }
            }
        }
    }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(150); runCatching { first.requestFocus() } }
}
