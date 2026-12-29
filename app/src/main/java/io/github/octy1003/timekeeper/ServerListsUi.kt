package io.github.octy1003.timekeeper

import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What the screens need to move server lists in and out of files (Android's own file picker, no permission). */
internal class ServerFiles(
    val exportAll: () -> Unit,
    val exportList: (ServerList) -> Unit,
    val importFile: () -> Unit,
)

private fun fileSafe(name: String): String {
    val clean = name.filter { it.isLetterOrDigit() || it == ' ' || it == '-' || it == '_' }.trim().replace(' ', '-')
    return clean.ifEmpty { "servers" }
}

@Composable
internal fun rememberServerFiles(): ServerFiles {
    val context = LocalContext.current
    var pending by remember { mutableStateOf("") }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = pending
        pending = ""
        if (text.isEmpty()) {
            // the app was closed behind the file picker: say so instead of reporting an empty file as saved
            Toast.makeText(context, "Nothing was saved. Please export again.", Toast.LENGTH_LONG).show()
            return@rememberLauncherForActivityResult
        }
        val ok = try {
            context.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter()?.use { it.write(text) } != null
        } catch (e: Exception) {
            false
        }
        Toast.makeText(context, if (ok) "Saved." else "Could not save the file.", Toast.LENGTH_LONG).show()
    }
    val opener = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val message = try {
            var name = "Imported list"
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val shown = c.getString(0)?.substringBeforeLast('.')?.trim().orEmpty()
                    if (shown.isNotEmpty()) name = shown.take(ServerLists.MAX_NAME)
                }
            }
            val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
            val r = ServerLists.importText(text, name)
            val lists = if (r.lists == 1) "1 list" else "${r.lists} lists"
            val servers = if (r.newServers == 1) "1 new server" else "${r.newServers} new servers"
            "Imported $lists, $servers" + if (r.ignored > 0) ", ignored ${r.ignored} lines." else "."
        } catch (e: Exception) {
            "That is not a list of time servers."
        }
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }
    val day = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
    return ServerFiles(
        exportAll = {
            pending = stampJson(context, ServerLists.exportText())
            saver.launch("Timekeeper-servers-$day.json")
        },
        exportList = { list ->
            pending = stampJson(context, ServerLists.exportText(setOf(list.id)))
            saver.launch("Timekeeper-servers-${fileSafe(list.name)}-$day.json")
        },
        importFile = { opener.launch(arrayOf("*/*")) },
    )
}

/** The "Time servers" part of Custom values: the lists, a new list, import and export. */
@Composable
internal fun ServerListsSection(onOpen: (Long) -> Unit) {
    val files = rememberServerFiles()
    var naming by remember { mutableStateOf(false) }
    SectionTitle("Time servers")
    Text(
        "Keep several lists of NTP servers. Favorites is what the Calibrate tab offers; Timemaster asks the lists you switch on in its own server editor. " +
            "A server you add by hand goes to Favorites.",
        fontSize = 12.sp,
        fontFamily = AboutMono,
        color = mutedText(),
    )
    ServerLists.lists.toList().forEach { list ->
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable { onOpen(list.id) }
                .padding(vertical = 6.dp, horizontal = 4.dp),
        ) {
            Text(list.name, fontSize = 15.sp, fontFamily = AboutMono, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val count = if (list.hosts.size == 1) "1 server" else "${list.hosts.size} servers"
            Text(
                if (ServerLists.isActive(list.id)) "$count · asked by Timemaster" else count,
                fontSize = 12.sp,
                fontFamily = AboutMono,
                color = mutedText(),
            )
        }
    }
    ModePill("New list", false, true, { naming = true }, Modifier.fillMaxWidth(), button = true)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ModePill("Import", false, true, { files.importFile() }, Modifier.weight(1f), button = true)
        ModePill("Export all", false, true, { files.exportAll() }, Modifier.weight(1f), button = true)
    }
    if (naming) {
        NameDialog("New list", "", null, onDismiss = { naming = false }) { name ->
            val made = ServerLists.create(name)
            naming = false
            if (made != null) onOpen(made.id)
        }
    }
}

/** One list: its servers (tap one to choose its lists), and what you can do with the list. */
@Composable
internal fun ServerListPage(id: Long, modifier: Modifier, onBack: () -> Unit) {
    val list = ServerLists.byId(id)
    LaunchedEffect(list == null) { if (list == null) onBack() }
    if (list == null) return
    val files = rememberServerFiles()
    val context = LocalContext.current
    var member by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var resetting by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PageHeader(list.name, onBack)
        Text(
            (if (id == ServerLists.FAVORITES_ID) "Favorites is always here. The Calibrate tab offers these servers, and servers you add by hand land here. " else "") +
                "Tap a server to choose which lists it is on. A server that is on no list is removed.",
            fontSize = 12.sp,
            fontFamily = AboutMono,
            color = mutedText(),
        )
        // the actions come first, so a long list doesn't push them off the screen
        ModePill("Add servers", false, true, { adding = true }, Modifier.fillMaxWidth(), button = true)
        ModePill("Export this list", false, true, { files.exportList(list) }, Modifier.fillMaxWidth(), button = true)
        if (id == ServerLists.FAVORITES_ID) {
            ModePill("Reset to the default servers", false, true, { resetting = true }, Modifier.fillMaxWidth(), button = true)
            ModePill("Remove all servers", false, list.hosts.isNotEmpty(), { clearing = true }, Modifier.fillMaxWidth(), button = true)
        } else {
            ModePill("Rename", false, true, { renaming = true }, Modifier.fillMaxWidth(), button = true)
            ModePill("Delete list", false, true, { deleting = true }, Modifier.fillMaxWidth(), button = true)
        }
        Text(
            if (list.hosts.size == 1) "1 server" else "${list.hosts.size} servers",
            fontSize = 13.sp,
            fontFamily = AboutMono,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 8.dp),
        )
        if (list.hosts.isEmpty()) {
            Text("No servers yet.", fontSize = 14.sp, fontFamily = AboutMono, color = mutedText())
        }
        list.hosts.toList().forEach { host ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { member = host }
                    .padding(vertical = 6.dp, horizontal = 4.dp),
            ) {
                Text(host, fontSize = 14.sp, fontFamily = AboutMono, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val others = ServerLists.listsOf(host).filter { it.id != id }.joinToString(", ") { it.name }
                val line = listOfNotNull(serverNote(host), if (others.isEmpty()) null else "also on $others").joinToString(" · ")
                if (line.isNotEmpty()) Text(line, fontSize = 12.sp, fontFamily = AboutMono, color = mutedText(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    member?.let { host -> MembershipDialog(host) { member = null } }
    if (adding) {
        AddServersDialog(list, onDismiss = { adding = false }) { added, ignored ->
            adding = false
            val msg = if (ignored == 0) "Added $added." else "Added $added, ignored $ignored."
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }
    if (renaming) {
        NameDialog("Rename list", list.name, id, onDismiss = { renaming = false }) { name ->
            ServerLists.rename(id, name)
            renaming = false
        }
    }
    if (resetting) {
        ConfirmDialog(
            title = "Reset Favorites?",
            text = "Favorites goes back to the default servers. Servers you added are taken off it, and removed altogether when they are on no other list. Servers on other lists stay.",
            action = "Reset",
            onDismiss = { resetting = false },
        ) {
            resetting = false
            ServerLists.resetFavorites()
        }
    }
    if (clearing) {
        ConfirmDialog(
            title = "Remove all servers?",
            text = "Every server is taken off Favorites, and removed altogether when it is on no other list. The Calibrate tab will have no servers to pick from until you add some.",
            action = "Remove all",
            onDismiss = { clearing = false },
        ) {
            clearing = false
            ServerLists.clearList(id)
        }
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurface,
            title = { Text("Delete “${list.name}”?") },
            text = { Text("The servers that are only on this list are removed. Servers on other lists stay.") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = false
                    ServerLists.delete(id)
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } },
        )
    }
}

/** A name for a list: 1 to 40 characters, not used by another list. */
@Composable
private fun NameDialog(title: String, initial: String, except: Long?, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    val problem = ServerLists.nameProblem(name, except)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Name") },
                singleLine = true,
                isError = problem != null && name.isNotEmpty(),
                supportingText = { Text(if (name.isNotEmpty()) problem ?: "" else "", fontSize = 11.sp) },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = { TextButton(enabled = problem == null, onClick = { onSave(name) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Which lists a server is on. Taking it off every list removes it altogether. */
@Composable
private fun MembershipDialog(host: String, onDismiss: () -> Unit) {
    val ticked = remember(host) { mutableStateListOf<Long>().apply { addAll(ServerLists.listsOf(host).map { it.id }) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = { Text(host, fontFamily = AboutMono, fontSize = 16.sp) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("This server is on these lists:", fontSize = 12.sp, color = mutedText())
                ServerLists.lists.forEach { l ->
                    val on = l.id in ticked
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .toggleable(value = on, role = Role.Checkbox) { checked ->
                                if (checked) ticked.add(l.id) else ticked.remove(l.id)
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = on, onCheckedChange = null, colors = CheckboxDefaults.colors(uncheckedColor = mutedText()))
                        Spacer(Modifier.width(12.dp))
                        Text(l.name, fontFamily = AboutMono, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (ticked.isEmpty()) {
                    Text("On no list: the server is removed.", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                ServerLists.setMembership(host, ticked.toSet())
                onDismiss()
            }) { Text(if (ticked.isEmpty()) "Remove" else "Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Paste servers (one per line) onto a list. New ones are not asked by Timemaster until you choose them there. */
@Composable
private fun AddServersDialog(list: ServerList, onDismiss: () -> Unit, onDone: (added: Int, ignored: Int) -> Unit) {
    var text by remember { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = { Text("Add to ${list.name}") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = {
                    text = it
                    invalid = false
                },
                label = { Text("Servers") },
                maxLines = 6,
                isError = invalid,
                supportingText = {
                    Text(
                        if (invalid) "Nothing to add: not host names, or already on this list" else "One per line. Lines starting with # are ignored.",
                        fontSize = 11.sp,
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(enabled = text.isNotBlank(), onClick = {
                val (hosts, ignored) = Timemaster.parseHosts(text, list.hosts.toSet())
                if (hosts.isEmpty()) {
                    invalid = true
                } else {
                    val added = ServerLists.addHosts(list.id, hosts)
                    onDone(added, ignored + (hosts.size - added))
                }
            }) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Asks before something that can't be undone. */
@Composable
private fun ConfirmDialog(title: String, text: String, action: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(action, color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
