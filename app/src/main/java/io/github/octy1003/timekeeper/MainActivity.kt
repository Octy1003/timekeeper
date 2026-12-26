package io.github.octy1003.timekeeper

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        ThemeSettings.init(applicationContext)
        ZoneStore.init(applicationContext)
        LocationStore.init(applicationContext)
        ClockZone.init(applicationContext)
        ViewSettings.init(applicationContext)
        AppIcon.init(applicationContext)
        Calibrator.init(applicationContext)
        Timemaster.init(applicationContext)
        DriftStore.init(applicationContext)
        setContent { ClockTheme { App() } }
    }

    // Measure the clock only while the app is on screen.
    override fun onStart() {
        super.onStart()
        Calibrator.start()
        Timemaster.setAppVisible(true)
    }

    override fun onStop() {
        Calibrator.stop()
        Timemaster.setAppVisible(false)
        super.onStop()
    }
}

private data class Tab(val label: String, val icon: ImageVector)

private val Tabs = listOf(
    Tab("Timezones", Icons.Filled.Public),
    Tab("Calibrate", Icons.Filled.Speed),
    Tab("Timemaster", Icons.Filled.Dns),
    Tab("Drift", Icons.Filled.Timeline),
    Tab("About", Icons.Filled.Info),
)

@Composable
private fun App() {
    var selected by rememberSaveable { mutableIntStateOf(0) }
    val landscape = isLandscape()
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        // held upright: the bar is at the bottom; sideways it moves to the right (below)
        bottomBar = {
            if (!landscape) {
                NavigationBar {
                    Tabs.forEachIndexed { i, tab ->
                        NavigationBarItem(
                            selected = selected == i,
                            onClick = { selected = i },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        if (landscape) {
            Row(Modifier.fillMaxSize().padding(padding)) {
                Box(Modifier.weight(1f).fillMaxHeight()) { Screen(selected, Modifier) }
                NavigationRail(
                    containerColor = MaterialTheme.colorScheme.background,
                    windowInsets = WindowInsets(0, 0, 0, 0), // the Scaffold already keeps clear of the system bars
                ) {
                    Spacer(Modifier.weight(1f))
                    Tabs.forEachIndexed { i, tab ->
                        NavigationRailItem(
                            selected = selected == i,
                            onClick = { selected = i },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(tab.label) },
                        )
                    }
                    Spacer(Modifier.weight(1f))
                }
            }
        } else {
            Screen(selected, Modifier.padding(padding))
        }
    }
}

@Composable
private fun Screen(selected: Int, modifier: Modifier) {
    when (selected) {
        0 -> TimezonesScreen(modifier)
        1 -> CalibrateScreen(modifier)
        2 -> TimemasterScreen(modifier)
        3 -> DriftScreen(modifier)
        else -> AboutScreen(modifier)
    }
}
