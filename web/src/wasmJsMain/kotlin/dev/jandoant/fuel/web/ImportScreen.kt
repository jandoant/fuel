package dev.jandoant.fuel.web

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Uploads the phone's JSON backup to the server, so the web has the history before the phone can sync. */
@Composable
fun ImportScreen(state: AppState) {
    val scope = rememberCoroutineScope()
    var parsed by remember { mutableStateOf<BackupImport.Result?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    Card {
        T("Import your phone's backup", size = 17, weight = FontWeight.Bold)
        T(
            "Pick the newest daily backup file from Fuel on your phone (the backup folder you chose in Settings, or Settings → Export). " +
                "Your foods, recipes and plan go to the server and show up here. Nothing is deleted, and anything newer on the server stays.",
            size = 14, color = C.Muted, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button("Choose backup file", {
                message = null
                pickTextFile({ text ->
                    parsed = try { BackupImport.parse(text, state.deviceId) } catch (e: IllegalArgumentException) { message = e.message; null }
                }) { message = "Couldn't read the file: $it" }
            }, enabled = !busy)
        }
        parsed?.let { p ->
            T("Found in the backup:", size = 14, weight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
            p.counts.forEach { (tbl, n) -> T("$n ${BackupImport.labels[tbl] ?: tbl}", size = 13, color = C.Muted) }
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(if (busy) "Uploading…" else "Upload ${p.rows.size} rows", {
                    busy = true
                    scope.launch {
                        message = try {
                            state.import(p.rows) { done, total -> message = "Uploaded $done of $total…" }
                            parsed = null
                            "Done. Your data is on the server."
                        } catch (e: Throwable) {
                            "Upload stopped: ${e.message}. Try again; rows already uploaded are kept."
                        }
                        busy = false
                    }
                }, primary = true, enabled = !busy)
            }
        }
        message?.let { T(it, size = 13, weight = FontWeight.SemiBold, color = C.AccentText, modifier = Modifier.padding(top = 10.dp)) }
    }
}

/** Empties the server before the phone's first sync (decision #58). Needs the word typed, no browser dialog. */
@Composable
fun ResetCard(state: AppState) {
    val scope = rememberCoroutineScope()
    var typed by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    Card {
        T("Delete all server data", size = 17, weight = FontWeight.Bold)
        T(
            "Removes every food, recipe and plan entry from the server and from this browser. Use it right before your phone's " +
                "first sync, so the phone's data becomes the truth. Your phone keeps everything it has. This can't be undone.",
            size = 14, color = C.Muted, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
        )
        Field(typed, { typed = it }, "Type DELETE to confirm")
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(if (busy) "Deleting…" else "Delete all server data", {
                busy = true
                scope.launch {
                    message = try {
                        state.resetServer()
                        typed = ""
                        "Done. The server is empty. Reload Fuel in any other open tab or browser."
                    } catch (e: Throwable) {
                        "Nothing was deleted: ${e.message}"
                    }
                    busy = false
                }
            }, enabled = typed.trim() == "DELETE" && !busy)
        }
        message?.let { T(it, size = 13, weight = FontWeight.SemiBold, color = C.Warning, modifier = Modifier.padding(top = 10.dp)) }
    }
}
