package io.github.octy1003.timekeeper

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.PowerManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

data class PerfSettings(
    val maxRefresh: Boolean,
    /** shortest time between two Timemaster requests in ms; 0 is unlimited */
    val capMs: Int,
    /** stopwatch redraw in ms; 0 is every frame */
    val dialMs: Int,
    val scrolling: Boolean,
    val millis: Boolean,
    val seconds: Boolean,
)

data class PerfPreset(val name: String, val settings: PerfSettings)

/** The performance presets: which one is in use, and which one takes over while battery saver is on. */
object Performance {
    val builtIn = listOf(
        PerfPreset("Performance", PerfSettings(true, 100, 0, true, true, true)),
        PerfPreset("Balanced", PerfSettings(false, 250, 100, true, true, true)),
        PerfPreset("Battery saver", PerfSettings(false, 1000, 1000, false, false, false)),
    )
    const val CUSTOM = "Custom"

    val saved = mutableStateListOf<PerfPreset>()
    var selected by mutableStateOf("Balanced")
        private set
    /** the preset to use while Android's battery saver is on; empty means don't switch */
    var saverPreset by mutableStateOf("Battery saver")
        private set
    var saverOn by mutableStateOf(false)
        private set
    private var custom by mutableStateOf(builtIn[1].settings)
    private var prefs: SharedPreferences? = null

    private fun find(name: String): PerfSettings? =
        if (name == CUSTOM) custom else (builtIn + saved).firstOrNull { it.name == name }?.settings

    /** The preset in force right now. */
    val activeName: String get() = if (saverOn && find(saverPreset) != null) saverPreset else selected
    val current: PerfSettings get() = find(activeName) ?: builtIn[1].settings
    /** what the switches show and change: the chosen preset, even while battery saver overrides it */
    val chosen: PerfSettings get() = find(selected) ?: builtIn[1].settings

    fun init(context: Context) {
        if (prefs != null) return
        val app = context.applicationContext
        val p = app.getSharedPreferences("timekeeper", Context.MODE_PRIVATE)
        prefs = p
        (p.getString("perfSaved", "") ?: "").lines().forEach { line ->
            val name = line.substringAfter('|', "")
            val settings = decode(line.substringBefore('|'))
            if (name.isNotEmpty() && settings != null) saved.add(PerfPreset(name, settings))
        }
        val oldDial = p.getInt("dialRefreshMs", 100)
        // whoever had changed the stopwatch rate keeps it, as a custom preset
        custom = decode(p.getString("perfCustom", "") ?: "") ?: builtIn[1].settings.copy(dialMs = oldDial)
        selected = p.getString("perfSelected", null) ?: if (oldDial != 100) CUSTOM else "Balanced"
        saverPreset = p.getString("perfSaver", "Battery saver") ?: "Battery saver"
        val power = app.getSystemService(Context.POWER_SERVICE) as PowerManager
        saverOn = power.isPowerSaveMode
        app.registerReceiver(
            object : BroadcastReceiver() {
                override fun onReceive(c: Context?, i: Intent?) {
                    saverOn = power.isPowerSaveMode
                }
            },
            IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
        )
    }

    fun select(name: String) {
        selected = name
        save()
    }

    fun selectSaverPreset(name: String) {
        saverPreset = name
        save()
    }

    /** Any change to a single switch turns the choice into "Custom". */
    fun change(settings: PerfSettings) {
        custom = settings
        selected = CUSTOM
        save()
    }

    fun nameTaken(name: String): Boolean = (builtIn + saved).any { it.name.equals(name, true) } || name.equals(CUSTOM, true)

    fun savePreset(name: String) {
        if (name.isBlank() || nameTaken(name)) return
        saved.add(PerfPreset(name, chosen))
        selected = name
        save()
    }

    fun delete(preset: PerfPreset) {
        if (selected == preset.name) {
            custom = preset.settings
            selected = CUSTOM
        }
        if (saverPreset == preset.name) saverPreset = "Battery saver"
        saved.remove(preset)
        save()
    }

    private fun encode(s: PerfSettings) =
        listOf(if (s.maxRefresh) 1 else 0, s.capMs, s.dialMs, if (s.scrolling) 1 else 0, if (s.millis) 1 else 0, if (s.seconds) 1 else 0)
            .joinToString(",")

    private fun decode(text: String): PerfSettings? {
        val n = text.split(',').mapNotNull { it.toIntOrNull() }
        return if (n.size != 6) null else PerfSettings(n[0] == 1, n[1], n[2], n[3] == 1, n[4] == 1, n[5] == 1)
    }

    private fun save() {
        prefs?.edit()
            ?.putString("perfSaved", saved.joinToString("\n") { "${encode(it.settings)}|${it.name}" })
            ?.putString("perfCustom", encode(custom))
            ?.putString("perfSelected", selected)
            ?.putString("perfSaver", saverPreset)
            ?.apply()
    }
}
