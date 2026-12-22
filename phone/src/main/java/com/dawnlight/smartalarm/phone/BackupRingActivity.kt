package com.dawnlight.smartalarm.phone

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

class BackupRingActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.padding(32.dp),
                        verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("Wake up", style = MaterialTheme.typography.displayMedium)
                        Text("Backup alarm: your watch alarm was not dismissed.")
                        Button({ send(BackupRingService.ACTION_DISMISS) }, Modifier.fillMaxWidth()) { Text("Dismiss") }
                        OutlinedButton({ send(BackupRingService.ACTION_SNOOZE) }, Modifier.fillMaxWidth()) {
                            Text("Snooze 9 min")
                        }
                    }
                }
            }
        }
    }

    private fun send(action: String) {
        startService(Intent(this, BackupRingService::class.java).setAction(action))
        finish()
    }
}
