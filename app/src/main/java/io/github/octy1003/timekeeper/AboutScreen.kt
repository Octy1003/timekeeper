package io.github.octy1003.timekeeper

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

internal val AboutMono = FontFamily.Monospace

private enum class ColorTarget { Primary, Secondary }

@Composable
internal fun mutedText(): Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)

/** The About tab is a small menu of pages. 0 = the menu itself. */
private const val PageHome = 0
private const val PageAppearance = 1
private const val PageValues = 2
private const val PageCredits = 3
private const val PageDev = 4

@Composable
fun AboutScreen(modifier: Modifier = Modifier) {
    var page by rememberSaveable { mutableIntStateOf(PageHome) }
    // the server list that is open inside Custom values, or -1
    var listId by rememberSaveable { mutableLongStateOf(-1L) }
    BackHandler(enabled = page != PageHome) {
        if (page == PageValues && listId >= 0L) listId = -1L else page = PageHome
    }
    when (page) {
        PageAppearance -> AppearancePage(modifier, onBack = { page = PageHome })
        PageValues ->
            if (listId >= 0L) ServerListPage(listId, modifier, onBack = { listId = -1L })
            else CustomValuesPage(modifier, onBack = { page = PageHome }, onOpenList = { listId = it })
        PageCredits -> CreditsScreen(modifier, onBack = { page = PageHome })
        PageDev -> DeveloperPage(modifier, onBack = { page = PageHome })
        else -> AboutHome(
            modifier,
            onAppearance = { page = PageAppearance },
            onValues = { page = PageValues },
            onCredits = { page = PageCredits },
            onDev = { page = PageDev },
        )
    }
}

@Composable
private fun AboutHome(modifier: Modifier, onAppearance: () -> Unit, onValues: () -> Unit, onCredits: () -> Unit, onDev: () -> Unit) {
    val context = LocalContext.current
    val version = remember { appVersion(context) }
    // like Android's build number: tap the version 7 times to switch on the developer options
    var taps by remember { mutableIntStateOf(0) }
    var toast by remember { mutableStateOf<Toast?>(null) }
    fun say(text: String) {
        toast?.cancel()
        toast = Toast.makeText(context, text, Toast.LENGTH_SHORT).also { it.show() }
    }
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // name and version side by side (the version at the golden ratio of the name), description right under
        Column {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Timekeeper",
                    fontSize = 30.sp,
                    fontFamily = AboutMono,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.alignByBaseline(),
                )
                Text(
                    "v$version",
                    fontSize = (30f * 0.618f).sp,
                    fontFamily = AboutMono,
                    fontWeight = FontWeight.Bold,
                    color = mutedText(),
                    modifier = Modifier
                        .alignByBaseline()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            if (ViewSettings.devOptions) {
                                say("You are already a developer.")
                            } else {
                                taps++
                                if (taps >= 7) {
                                    ViewSettings.selectDevOptions(true)
                                    say("You are now a developer!")
                                } else if (taps >= 3) {
                                    val left = 7 - taps
                                    say("You are $left ${if (left == 1) "step" else "steps"} away from being a developer.")
                                }
                            }
                        },
                )
            }
            Text(
                "Timezone codes at a glance, and how accurate your device's clock is.",
                fontSize = 14.sp,
                fontFamily = AboutMono,
                color = mutedText(),
            )
        }
        Spacer(Modifier.height(8.dp))
        MenuRow("Appearance", "Colors, background and which parts of the screen to show", onAppearance)
        MenuRow("Custom values", "Your places, and your lists of time servers", onValues)
        MenuRow("Credits and licences", "Who made Timekeeper, and what it is built with", onCredits)
        if (ViewSettings.devOptions) {
            MenuRow("Developer options", "Tools for testing the app", onDev)
        }
    }
}

@Composable
private fun MenuRow(title: String, detail: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 17.sp, fontFamily = AboutMono, fontWeight = FontWeight.Bold)
            Text(detail, fontSize = 12.sp, fontFamily = AboutMono, color = mutedText())
        }
        Text("›", fontSize = 22.sp, fontFamily = AboutMono, color = mutedText())
    }
}

@Composable
internal fun PageHeader(title: String, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
        }
        Text(title, fontSize = 22.sp, fontFamily = AboutMono, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun AppearancePage(modifier: Modifier, onBack: () -> Unit) {
    var picking by remember { mutableStateOf<ColorTarget?>(null) }
    var savingPalette by remember { mutableStateOf(false) }
    val mode = ThemeSettings.mode

    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PageHeader("Appearance", onBack)

        SectionTitle("Colors")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModePill(
                "Material You",
                mode == ThemeMode.MaterialYou,
                MaterialYouAvailable,
                { ThemeSettings.selectMode(ThemeMode.MaterialYou) },
                Modifier.weight(1f),
            )
            ModePill("Mint", mode == ThemeMode.Mint, true, { ThemeSettings.selectMode(ThemeMode.Mint) }, Modifier.weight(1f))
            ModePill("Custom", mode == ThemeMode.Custom, true, { ThemeSettings.selectMode(ThemeMode.Custom) }, Modifier.weight(1f))
        }
        Text(
            when {
                mode == ThemeMode.Mint -> "The look from the mockups."
                mode == ThemeMode.MaterialYou && MaterialYouAvailable -> "Follows your wallpaper colors."
                mode == ThemeMode.MaterialYou -> "Needs Android 12 or newer, so mint is used."
                else -> "Pick your own colors."
            },
            fontSize = 13.sp,
            fontFamily = AboutMono,
            color = mutedText(),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val brightness = ThemeSettings.brightness
            ModePill("System", brightness == Brightness.System, true, { ThemeSettings.selectBrightness(Brightness.System) }, Modifier.weight(1f))
            ModePill("Light", brightness == Brightness.Light, true, { ThemeSettings.selectBrightness(Brightness.Light) }, Modifier.weight(1f))
            ModePill("Dark", brightness == Brightness.Dark, true, { ThemeSettings.selectBrightness(Brightness.Dark) }, Modifier.weight(1f))
        }
        if (mode == ThemeMode.Custom) {
            ColorRow("Primary", "cards, pills, selected tab", ThemeSettings.primary) { picking = ColorTarget.Primary }
            ColorRow("Secondary", "text and icons", ThemeSettings.secondary) { picking = ColorTarget.Secondary }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = { savingPalette = true },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                ) { Text("Save palette", fontFamily = AboutMono) }
                TextButton(
                    onClick = {
                        ThemeSettings.selectPrimary(MintColor)
                        ThemeSettings.selectSecondary(MintColor)
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                ) { Text("Reset to mint", fontFamily = AboutMono) }
            }
            ThemeSettings.palettes.toList().forEach { palette -> PaletteRow(palette) }
        }

        SectionTitle("Background")
        SwitchRow(
            "Pure black / white",
            "On: true black (white in light mode), easiest on OLED screens. Off: soft gray.",
            ThemeSettings.pureBlack,
        ) { ThemeSettings.selectPureBlack(it) }

        SectionTitle("App icon")
        val context = LocalContext.current
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            IconChoice("Dark", R.drawable.icon_preview_dark, !AppIcon.light, Modifier.weight(1f)) {
                AppIcon.select(context, false)
            }
            IconChoice("Light", R.drawable.icon_preview_light, AppIcon.light, Modifier.weight(1f)) {
                AppIcon.select(context, true)
            }
        }
        Text(
            "Your launcher may need a moment to change it, and a shortcut on the home screen can disappear: " +
                "find Timekeeper in the app drawer and add it again.",
            fontSize = 12.sp,
            fontFamily = AboutMono,
            color = mutedText(),
        )

        SectionTitle("Timezones screen")
        SwitchRow("UTC card", "The big UTC block at the top.", ViewSettings.showUtcCard) {
            ViewSettings.selectShowUtcCard(it)
        }
        SwitchRow("World map", "Day and night, with your places. Tap it to cycle the place labels.", ViewSettings.showMap) {
            ViewSettings.selectShowMap(it)
        }

        SectionTitle("Calibrate stopwatch")
        Text(
            "How often the little stopwatch redraws. Faster is smoother, slower saves a little battery.",
            fontSize = 12.sp,
            fontFamily = AboutMono,
            color = mutedText(),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0 to "Frame", 100 to "0.1 s", 500 to "0.5 s", 1000 to "1 s", 5000 to "5 s").forEach { (ms, label) ->
                ModePill(label, ViewSettings.dialRefreshMs == ms, true, { ViewSettings.selectDialRefreshMs(ms) }, Modifier.weight(1f))
            }
        }
    }

    when (picking) {
        ColorTarget.Primary -> ColorPickerDialog(
            title = "Primary color",
            initial = ThemeSettings.primary,
            asFill = true,
            onDismiss = { picking = null },
            onConfirm = { ThemeSettings.selectPrimary(it) },
        )
        ColorTarget.Secondary -> ColorPickerDialog(
            title = "Secondary color",
            initial = ThemeSettings.secondary,
            asFill = false,
            onDismiss = { picking = null },
            onConfirm = { ThemeSettings.selectSecondary(it) },
        )
        null -> Unit
    }
    if (savingPalette) SavePaletteDialog(onDismiss = { savingPalette = false })
}

@Composable
private fun CustomValuesPage(modifier: Modifier, onBack: () -> Unit, onOpenList: (Long) -> Unit) {
    var addingLocation by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<Place?>(null) }
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PageHeader("Custom values", onBack)

        SectionTitle("Places")
        Text(
            "Mark places on the world map. They stay on this phone, and no location permission is used.",
            fontSize = 12.sp,
            fontFamily = AboutMono,
            color = mutedText(),
        )
        LocationStore.places.toList().forEach { place ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(place.name, fontSize = 15.sp, fontFamily = AboutMono, fontWeight = FontWeight.Bold)
                    Text(
                        String.format(Locale.ROOT, "%.2f, %.2f", place.lat, place.lon),
                        fontSize = 12.sp,
                        fontFamily = AboutMono,
                        color = mutedText(),
                    )
                }
                TextButton(
                    onClick = { removing = place },
                    modifier = Modifier.semantics { contentDescription = "Remove ${place.name}" },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                ) { Text("Remove", fontFamily = AboutMono) }
            }
        }
        ModePill("Add location", false, true, { addingLocation = true }, Modifier.fillMaxWidth(), button = true)

        ServerListsSection(onOpenList)

        SectionTitle("Measuring")
        SwitchRow(
            "Allow a 15 s interval",
            "Adds the fastest option to the interval list. It is the minimum the standard allows, so use it for short sessions.",
            Calibrator.allowFast,
        ) { Calibrator.selectAllowFast(it) }
    }
    if (addingLocation) AddLocationDialog(onDismiss = { addingLocation = false })
    removing?.let { place ->
        ConfirmDelete("Remove “${place.name}”?", "Remove", onDismiss = { removing = null }) { LocationStore.remove(place) }
    }
}

@Composable
private fun IconChoice(label: String, drawable: Int, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Image(
            painterResource(drawable),
            contentDescription = "$label icon",
            modifier = Modifier
                .size(84.dp)
                .clip(shape)
                .border(
                    if (selected) 3.dp else 1.dp,
                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    shape,
                ),
        )
        Text(
            label,
            fontSize = 14.sp,
            fontFamily = AboutMono,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.onSurface else mutedText(),
        )
    }
}

@Composable
private fun SwitchRow(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, fontFamily = AboutMono, fontWeight = FontWeight.Bold)
            Text(detail, fontSize = 12.sp, fontFamily = AboutMono, color = mutedText())
        }
        Spacer(Modifier.width(12.dp))
        // the whole row toggles (above), so the switch itself only shows the state
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun PaletteRow(palette: SavedPalette) {
    val outline = MaterialTheme.colorScheme.outline
    var deleting by remember { mutableStateOf(false) }
    if (deleting) {
        ConfirmDelete("Delete “${palette.name}”?", "Delete", onDismiss = { deleting = false }) { ThemeSettings.deletePalette(palette) }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable { ThemeSettings.applyPalette(palette) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(palette.primary).border(1.dp, outline, CircleShape))
        Spacer(Modifier.width(6.dp))
        Box(Modifier.size(28.dp).clip(CircleShape).background(palette.secondary).border(1.dp, outline, CircleShape))
        Spacer(Modifier.width(12.dp))
        Text(palette.name, fontSize = 14.sp, fontFamily = AboutMono, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        TextButton(
            onClick = { deleting = true },
            modifier = Modifier.semantics { contentDescription = "Delete ${palette.name}" },
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
        ) { Text("Delete", fontFamily = AboutMono, fontSize = 12.sp) }
    }
}

@Composable
private fun SavePaletteDialog(onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    fun exists(n: String) = ThemeSettings.palettes.any { it.name.equals(n, ignoreCase = true) }
    val typed = name.trim()
    val taken = typed.isNotEmpty() && exists(typed)
    // with no name it is "My palette", "My palette 2"... whichever is free
    val saveAs = typed.ifEmpty { generateSequence(1) { it + 1 }.map { if (it == 1) "My palette" else "My palette $it" }.first { !exists(it) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = { Text("Save palette") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Saves the current primary (#${hexOf(ThemeSettings.primary)}) and secondary (#${hexOf(ThemeSettings.secondary)}) colors.",
                    fontSize = 13.sp,
                    color = mutedText(),
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(24) },
                    label = { Text("Name") },
                    singleLine = true,
                    isError = taken,
                    supportingText = if (taken) ({ Text("A palette with this name exists.") }) else null,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !taken,
                onClick = {
                    ThemeSettings.savePalette(saveAs)
                    onDismiss()
                },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
            ) { Text("Cancel") }
        },
    )
}

/** Asks before something that can't be undone. */
@Composable
private fun ConfirmDelete(title: String, action: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = { Text(title) },
        text = { Text("This can't be undone.") },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onConfirm()
            }) { Text(action, color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** A section title: just space and text, no lines. */
@Composable
internal fun SectionTitle(text: String) {
    Text(
        text,
        fontSize = 18.sp,
        fontFamily = AboutMono,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 18.dp),
    )
}

@Composable
internal fun ModePill(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
    /** a plain button (like "Add location") instead of one choice out of several */
    button: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(50)
    Box(
        modifier
            .clip(shape)
            .then(if (selected) Modifier.background(colors.primary) else Modifier.border(1.dp, colors.outline, shape))
            // for screen readers: a choice says whether it is the chosen one, a button says it is a button
            .then(
                if (button) Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
                else Modifier.selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick),
            )
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 13.sp,
            fontFamily = AboutMono,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            color = when {
                selected -> colors.onPrimary
                enabled -> colors.onSurface
                else -> colors.onSurface.copy(alpha = 0.35f)
            },
        )
    }
}

@Composable
private fun ColorRow(title: String, subtitle: String, color: Color, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(color)
                .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, fontFamily = AboutMono, fontWeight = FontWeight.Bold)
            Text(subtitle, fontSize = 12.sp, fontFamily = AboutMono, color = mutedText())
        }
        Text("#${hexOf(color)}", fontSize = 14.sp, fontFamily = AboutMono, color = mutedText())
    }
}

private fun appVersion(context: Context): String = try {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
} catch (e: Exception) {
    "?"
}

/** Tools for testing. Switched on by tapping the version number 7 times. */
@Composable
private fun DeveloperPage(modifier: Modifier, onBack: () -> Unit) {
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PageHeader("Developer options", onBack)
        SwitchRow(
            "Show FPS",
            "A faint pill in the top corner with the frames per second the screen is getting. It keeps the screen redrawing, so it costs a little battery.",
            ViewSettings.showFps,
            { ViewSettings.selectShowFps(it) },
        )
        ModePill(
            "Hide developer options",
            false,
            true,
            {
                ViewSettings.selectDevOptions(false)
                onBack()
            },
            Modifier.fillMaxWidth(),
            button = true,
        )
    }
}
