package com.pctempmonitor.app.flavor

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pctempmonitor.app.model.TelemetrySnapshot

const val SHOW_REMOTE_URL_FIELD = false

@Composable
fun FlavorSmartHomeSection(snapshot: TelemetrySnapshot?) {
    // Commercial Play Store flavor: strictly local Wi-Fi only, zero smart-home code.
    if (snapshot != null) return
    val ctx = LocalContext.current

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                "Getting Started (Local Wi-Fi)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text("1. Download PcTempAgent.exe from GitHub on your Windows PC.", style = MaterialTheme.typography.bodySmall)
            Text("2. Run PcTempAgent.exe as Administrator to show your QR code.", style = MaterialTheme.typography.bodySmall)
            Text("3. Connect your phone & PC to the same Wi-Fi network, then tap Scan QR.", style = MaterialTheme.typography.bodySmall)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                OutlinedButton(
                    onClick = {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/saieshdevidas/pc-temp-monitor/releases"))
                        ctx.startActivity(intent)
                    }
                ) {
                    Text("Download PC Agent")
                }
            }
        }
    }
}
