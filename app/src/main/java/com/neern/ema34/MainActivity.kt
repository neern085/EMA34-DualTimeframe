package com.neern.ema34

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Button
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { Surface(Modifier.fillMaxSize()) { Dashboard() } } }
    }
}

@Composable
private fun Dashboard() {
    var selected by remember { mutableStateOf("NIFTY") }
    Column(
        modifier = Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("EMA34 Dual-Timeframe", style = MaterialTheme.typography.headlineMedium)
        Text("Research dashboard • Manual / paper analysis")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { selected = "NIFTY" }) { Text("NIFTY") }
            Button(onClick = { selected = "SENSEX" }) { Text("SENSEX") }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("$selected • Strategy framework", style = MaterialTheme.typography.titleLarge)
                Text("5m: EMA34 High/Low trend regime + VWAP")
                Text("3m: pullback reclaim / rejection")
                Text("Option 3m: premium close above its EMA34 High and prior high")
                Text("Contract: ATM / 1 ITM • preferred delta 0.45–0.65")
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Risk controls", style = MaterialTheme.typography.titleLarge)
                Text("Initial premium stop: structural, maximum 10 points")
                Text("At +1R: stop to cost • at +1.5R: trail")
                Text("One position at a time • no averaging")
                Text("Daily loss limit: 2R • stop after 2 consecutive losses")
                Text("Square-off: 15:15 IST")
            }
        }
        Spacer(Modifier.height(4.dp))
        Text("No live market feed or broker orders are connected in this starter build.")
        Text("Signals require completed candles and verified historical/live data.")
    }
}
