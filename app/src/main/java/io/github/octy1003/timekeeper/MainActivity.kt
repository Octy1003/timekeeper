package io.github.octy1003.timekeeper

import android.content.Intent
import androidx.compose.runtime.movableContentOf
import android.os.Bundle
import android.app.Activity
import android.content.ContextWrapper
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt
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
import androidx.compose.runtime.withFrameNanos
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
        RebootLog.init(applicationContext)
        KeepRunning.apply(applicationContext)
        Notify.scheduleAll(applicationContext)
        if (savedInstanceState == null) Notify.takeIntent(intent)
        setContent { ClockTheme { App() } }
    }

    // Measure the clock only while the app is on screen.
    override fun onStart() {
        super.onStart()
        Calibrator.setAppVisible(true)
        Timemaster.setAppVisible(true)
    }

    override fun onStop() {
        Calibrator.setAppVisible(false)
        Timemaster.setAppVisible(false)
        // new readings move the reminders
        Notify.scheduleAll(applicationContext)
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        Notify.takeIntent(intent)
    }
}

private data class Tab(val label: String, val icon: ImageVector)

private val Tabs = listOf(
    Tab("Timezones", Icons.Filled.Public),
    Tab("Calibrate", Icons.Filled.Speed),
    Tab("Timemaster", Icons.Filled.Dns),
    Tab("Drift", Icons.Filled.Timeline),
    Tab("Others", Icons.Filled.Info),
)

@Composable
private fun App() {
    var selected by rememberSaveable { mutableIntStateOf(0) }
    // full screen: no status bar, no tab bar. Back leaves it, and a swipe sideways changes the tab.
    var fullScreen by rememberSaveable { mutableStateOf(false) }
    val window = (LocalContext.current as? android.app.Activity)?.window
    val maxRefresh = Performance.current.maxRefresh
    LaunchedEffect(maxRefresh) {
        val w = window ?: return@LaunchedEffect
        @Suppress("DEPRECATION")
        val display = w.windowManager.defaultDisplay
        val best = display.supportedModes
            .filter { it.physicalWidth == display.mode.physicalWidth && it.physicalHeight == display.mode.physicalHeight }
            .maxByOrNull { it.refreshRate }
        val params = w.attributes
        // 0 lets the system choose again
        params.preferredDisplayModeId = if (maxRefresh) best?.modeId ?: 0 else 0
        w.attributes = params
    }
    val requested = Notify.openDevice
    LaunchedEffect(requested) {
        if (requested >= 0L) {
            DriftStore.open(requested)
            selected = 3
            Notify.openDevice = -1L
        }
    }
    val landscape = isLandscape()
    // Portrait and landscape put the screen in different places. Movable content carries it across with everything
    // it remembers (open dialogs, film mode, a waiting file picker) instead of building a fresh one.
    val screen = remember { movableContentOf { tab: Int, m: Modifier -> Screen(tab, m) } }
    val view = LocalView.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    BackHandler(enabled = fullScreen) { fullScreen = false }
    LaunchedEffect(fullScreen) {
        var ctx = view.context
        while (ctx is ContextWrapper && ctx !is Activity) ctx = ctx.baseContext
        val window = (ctx as? Activity)?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, view)
        if (fullScreen) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
    fun enterFullScreen() {
        if (fullScreen) return
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        fullScreen = true
        Toast.makeText(context, "Full screen. Swipe sideways to change tab, back to leave.", Toast.LENGTH_LONG).show()
    }
    fun go(delta: Int) {
        val next = (selected + delta).coerceIn(0, Tabs.size - 1)
        if (next == selected) return
        selected = next
        Toast.makeText(context, Tabs[next].label, Toast.LENGTH_SHORT).show()
    }
    val swipeFar = with(density) { 96.dp.toPx() }
    Box(Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            // held upright: the bar is at the bottom; sideways it moves to the right (below)
            bottomBar = {
                if (!landscape && !fullScreen) {
                    NavigationBar(Modifier.onLongPressAnywhere { enterFullScreen() }) {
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
            // in full screen a swipe sideways on the content changes the tab (anything that scrolls sideways itself wins)
            val content = if (fullScreen) {
                Modifier.pointerInput(selected) {
                    var total = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { total = 0f },
                        onDragEnd = {
                            if (total <= -swipeFar) go(1) else if (total >= swipeFar) go(-1)
                        },
                        onHorizontalDrag = { _, amount -> total += amount },
                    )
                }
            } else {
                Modifier
            }
            if (landscape) {
                Row(Modifier.fillMaxSize().padding(padding)) {
                    Box(Modifier.weight(1f).fillMaxHeight().then(content)) { screen(selected, Modifier) }
                    if (!fullScreen) {
                        NavigationRail(
                            modifier = Modifier.onLongPressAnywhere { enterFullScreen() },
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
                }
            } else {
                Box(Modifier.fillMaxSize().then(content)) { screen(selected, Modifier.padding(padding)) }
            }
        }
        if (ViewSettings.showFps) {
            FpsPill(Modifier.align(Alignment.TopEnd).windowInsetsPadding(WindowInsets.statusBars).padding(8.dp))
        }
    }
}

/**
 * Sees a long press anywhere on the element without taking part: the buttons under it still get their taps.
 * (Holding a tab button and letting go still selects that tab.)
 */
private fun Modifier.onLongPressAnywhere(onLongPress: () -> Unit): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var released = false
        withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            waitForUpOrCancellation(PointerEventPass.Initial)
            released = true
        }
        if (!released) onLongPress()
    }
}

/** The frames per second the screen is getting, over the last half second. A faint pill, the number only. */
@Composable
private fun FpsPill(modifier: Modifier) {
    var fps by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        var start = 0L
        var frames = 0
        while (true) {
            withFrameNanos { now ->
                if (start == 0L) start = now
                frames++
                val span = now - start
                if (span >= 500_000_000L) {
                    fps = (frames * 1e9 / span).roundToInt()
                    frames = 0
                    start = now
                }
            }
        }
    }
    Box(
        modifier
            .alpha(0.4f)
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.onSurface)
            .padding(horizontal = 10.dp, vertical = 3.dp),
    ) {
        Text(
            fps.toString(),
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.background,
        )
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
