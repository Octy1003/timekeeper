package io.github.octy1003.timekeeper

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** How saved places appear on the Timezones map. Tapping the map cycles through these. */
enum class PlaceDisplay { Hidden, Dots, Names }

/** Which parts of the Timezones screen are shown. Saved on the phone. */
object ViewSettings {
    var showMap by mutableStateOf(true)
        private set
    var showUtcCard by mutableStateOf(true)
        private set
    /** How often the stopwatches redraw, in ms. 0 means every frame. Part of the performance preset. */
    val dialRefreshMs: Int get() = Performance.current.dialMs
    /** Appearance: static text instead of scrolling text, whatever the performance preset says. */
    var staticText by mutableStateOf(false)
        private set
    /** True when long text may scroll. */
    val scrolling: Boolean get() = !staticText && Performance.current.scrolling
    /** While paused, the Calibrate screen shows the time since the last sync instead of the word "Paused". */
    var pausedShowsAge by mutableStateOf(false)
        private set
    /** The Developer options entry in About, switched on by tapping the version 7 times. */
    var devOptions by mutableStateOf(false)
        private set
    /** A small pill with the number of frames per second, over everything. */
    var showFps by mutableStateOf(false)
        private set
    private var placeIndex by mutableIntStateOf(PlaceDisplay.Dots.ordinal)

    val placeDisplay: PlaceDisplay get() = PlaceDisplay.entries[placeIndex.coerceIn(0, PlaceDisplay.entries.size - 1)]

    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences("timekeeper", Context.MODE_PRIVATE)
        prefs = p
        showMap = p.getBoolean("showMap", true)
        showUtcCard = p.getBoolean("showUtcCard", true)
        placeIndex = p.getInt("placeDisplay", PlaceDisplay.Dots.ordinal)
        staticText = p.getBoolean("staticText", false)
        Performance.init(context)
        pausedShowsAge = p.getBoolean("pausedShowsAge", false)
        devOptions = p.getBoolean("devOptions", false)
        showFps = p.getBoolean("showFps", false)
    }

    fun selectDevOptions(value: Boolean) {
        devOptions = value
        prefs?.edit()?.putBoolean("devOptions", value)?.apply()
        if (!value) selectShowFps(false)
    }

    fun selectShowFps(value: Boolean) {
        showFps = value
        prefs?.edit()?.putBoolean("showFps", value)?.apply()
    }

    fun selectShowMap(value: Boolean) {
        showMap = value
        prefs?.edit()?.putBoolean("showMap", value)?.apply()
    }

    fun selectShowUtcCard(value: Boolean) {
        showUtcCard = value
        prefs?.edit()?.putBoolean("showUtcCard", value)?.apply()
    }

    fun selectPausedShowsAge(value: Boolean) {
        pausedShowsAge = value
        prefs?.edit()?.putBoolean("pausedShowsAge", value)?.apply()
    }

    fun selectStaticText(value: Boolean) {
        staticText = value
        prefs?.edit()?.putBoolean("staticText", value)?.apply()
    }

    /** Hidden -> Dots -> Names -> Hidden... */
    fun cyclePlaceDisplay() {
        placeIndex = (placeIndex + 1) % PlaceDisplay.entries.size
        prefs?.edit()?.putInt("placeDisplay", placeIndex)?.apply()
    }
}
