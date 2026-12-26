package io.github.octy1003.timekeeper

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.util.Locale

/** A spot on the map. Latitude -90..90 (north is positive), longitude -180..180 (east is positive). */
data class Place(val name: String, val lat: Double, val lon: Double)

/**
 * The places the user added, shown on the map. They live only on this phone, and nothing here
 * uses the location sensor or any permission: the user taps the map or types the coordinates.
 */
object LocationStore {
    val places = mutableStateListOf<Place>()

    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences("timekeeper", Context.MODE_PRIVATE)
        prefs = p
        places.clear()
        // never saved: start with Budapest. An empty string means the user removed everything.
        val saved = p.getString("places", null)
        if (saved == null) places.add(Place("Budapest", 47.50, 19.04))
        (saved ?: "").split('\n').forEach { line ->
            val parts = line.split('\t')
            if (parts.size == 3) {
                val lat = parts[1].toDoubleOrNull()
                val lon = parts[2].toDoubleOrNull()
                if (lat != null && lon != null) places.add(Place(parts[0], lat, lon))
            }
        }
    }

    fun add(place: Place) {
        places.add(place)
        save()
    }

    fun remove(place: Place) {
        places.remove(place)
        save()
    }

    private fun save() {
        val text = places.joinToString("\n") { "${it.name}\t${it.lat}\t${it.lon}" }
        prefs?.edit()?.putString("places", text)?.apply()
    }
}

/** A finger moving over the map in the add-place dialog moves the dot this much of the way: slowly, to place it precisely. */
private const val DOT_DRAG_SPEED = 0.1

private fun coordinate(text: String, limit: Double): Double? =
    text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it >= -limit && it <= limit }

/** Tap the map or type coordinates to add a place. */
@Composable
fun AddLocationDialog(onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var latText by remember { mutableStateOf("") }
    // the dot's exact place while it is being dragged; the fields only show it rounded to 0.01, which would swallow
    // the smallest finger movements at this speed. Ignored as soon as the fields say something else (typed or tapped).
    var dragged by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var lonText by remember { mutableStateOf("") }
    val lat = coordinate(latText, 90.0)
    val lon = coordinate(lonText, 180.0)
    val valid = lat != null && lon != null
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = { Text("Add location") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Tap the map, or type the coordinates.", fontSize = 13.sp, color = dim)
                DayNightMap(
                    now = TimeSource.now(),
                    places = if (valid) listOf(Place(name, lat!!, lon!!)) else emptyList(),
                    placeDisplay = PlaceDisplay.Dots,
                    corner = 12.dp,
                    onTap = { tapLat, tapLon ->
                        latText = String.format(Locale.ROOT, "%.2f", tapLat)
                        lonText = String.format(Locale.ROOT, "%.2f", tapLon)
                    },
                    // Once there is a dot, a swipe anywhere on the map nudges it at a fraction of the finger's speed,
                    // so the finger can stay away from the spot. Without a dot the map doesn't take swipes, so the dialog scrolls.
                    onDrag = if (!valid) null else { dLat, dLon ->
                        // read from the fields now, not from what the last recomposition saw, so quick events don't get lost
                        val typedLat = coordinate(latText, 90.0)
                        val typedLon = coordinate(lonText, 180.0)
                        if (typedLat != null && typedLon != null) {
                            val exact = dragged?.takeIf {
                                String.format(Locale.ROOT, "%.2f", it.first) == latText && String.format(Locale.ROOT, "%.2f", it.second) == lonText
                            }
                            val newLat = ((exact?.first ?: typedLat) + dLat * DOT_DRAG_SPEED).coerceIn(-90.0, 90.0)
                            val newLon = ((exact?.second ?: typedLon) + dLon * DOT_DRAG_SPEED).coerceIn(-180.0, 180.0)
                            dragged = newLat to newLon
                            latText = String.format(Locale.ROOT, "%.2f", newLat)
                            lonText = String.format(Locale.ROOT, "%.2f", newLon)
                        }
                    },
                )
                OutlinedTextField(
                    value = name,
                    // tab and line break separate the saved fields, so they can't be part of a name
                    onValueChange = { name = it.map { c -> if (c == '\t' || c == '\n' || c == '\r') ' ' else c }.joinToString("").take(24) },
                    label = { Text("Name (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = latText,
                        onValueChange = { latText = it.take(9) },
                        label = { Text("Latitude") },
                        singleLine = true,
                        isError = latText.isNotBlank() && lat == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = lonText,
                        onValueChange = { lonText = it.take(10) },
                        label = { Text("Longitude") },
                        singleLine = true,
                        isError = lonText.isNotBlank() && lon == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                }
                Text("North and east are positive: Berlin is 52.52, 13.40.", fontSize = 12.sp, color = dim)
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                onClick = {
                    val label = name.trim().ifEmpty {
                        String.format(Locale.ROOT, "%.1f, %.1f", lat, lon)
                    }
                    LocationStore.add(Place(label, lat!!, lon!!))
                    onDismiss()
                },
            ) { Text("Add") }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
            ) { Text("Cancel") }
        },
    )
}
