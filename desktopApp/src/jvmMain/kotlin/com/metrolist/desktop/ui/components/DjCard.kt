package com.metrolist.desktop.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.metrolist.desktop.state.playback.DesktopDj
import com.metrolist.desktop.state.playback.DjSet

@Composable
fun DjCard() {
    Card(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("DJ", style = MaterialTheme.typography.titleLarge)
            Text(DesktopDj.message)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DjSet.entries.forEach { set -> Button(onClick = { DesktopDj.start(set) }) { Text(set.label) } }
                TextButton(onClick = { DesktopDj.maleVoice = !DesktopDj.maleVoice }) {
                    Text(if (DesktopDj.maleVoice) "Male voice" else "Female voice")
                }
                if (DesktopDj.active) TextButton(onClick = { DesktopDj.stop() }) { Text("Stop DJ") }
            }
        }
    }
}
