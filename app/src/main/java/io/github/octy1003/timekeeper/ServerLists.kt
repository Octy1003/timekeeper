package io.github.octy1003.timekeeper

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** A named list of time servers. The hosts are in the order they were added (newest first). */
class ServerList(val id: Long, name: String, hosts: List<String>) {
    var name by mutableStateOf(name)
    val hosts = mutableStateListOf<String>().apply { addAll(hosts) }
}

class ServerImportResult(val lists: Int, val newServers: Int, val ignored: Int)

/**
 * The named lists of time servers. **Favorites** always exists: it is what the Calibrate picker shows, and every
 * server you add by hand lands there. Timemaster asks the servers of the lists it has switched on ([activeIds])
 * and the servers ticked one by one in its own editor.
 *
 * The servers themselves live in [Timemaster.servers] (one pool, with what we learned about each). A server that
 * is on no list is removed from the pool, so the lists and the pool never disagree.
 */
object ServerLists {
    const val FAVORITES_ID = 1L
    private const val MAX_LISTS = 50
    private const val MAX_HOSTS = 2000
    const val MAX_NAME = 40

    val lists = mutableStateListOf<ServerList>()

    /** the lists Timemaster has switched on */
    val activeIds = mutableStateListOf<Long>()

    /** every server on a switched-on list (read this in composables so they follow changes) */
    var activeHosts by mutableStateOf<Set<String>>(emptySet())
        private set

    private var nextId = 2L
    private var prefs: SharedPreferences? = null

    /** [pool] is Timemaster's list as it was loaded: on the first start it becomes Favorites. */
    fun init(context: Context, pool: List<String>) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences("timekeeper", Context.MODE_PRIVATE)
        prefs = p
        val saved = p.getString("serverLists", null)
        if (saved != null && load(saved)) {
            // a list can't hold servers the pool has lost, and the pool can't hold servers no list knows
            val known = HashSet<String>()
            lists.forEach { known.addAll(it.hosts) }
            val missing = pool.filter { it !in known }
            if (missing.isNotEmpty()) favorites().hosts.addAll(missing)
        } else {
            lists.clear()
            lists.add(ServerList(FAVORITES_ID, "Favorites", pool))
            activeIds.clear()
            nextId = 2L
        }
        refreshActive()
        save()
    }

    fun favorites(): ServerList = lists.first { it.id == FAVORITES_ID }

    fun byId(id: Long): ServerList? = lists.firstOrNull { it.id == id }

    fun listsOf(host: String): List<ServerList> = lists.filter { host in it.hosts }

    fun isActive(id: Long): Boolean = id in activeIds

    /** True when a switched-on list has this server. */
    fun viaList(host: String): Boolean = host in activeHosts

    /** The names of the lists a server is on, for a line of text. */
    fun listNames(host: String): String = listsOf(host).joinToString(", ") { it.name }

    // ---- changing lists -----------------------------------------------------------------------------

    /** Null when the name is fine, else what is wrong with it. [except] is the list being renamed. */
    fun nameProblem(raw: String, except: Long? = null): String? {
        val name = raw.trim()
        return when {
            name.isEmpty() -> "Give the list a name"
            name.length > MAX_NAME -> "At most $MAX_NAME characters"
            lists.any { it.id != except && it.name.equals(name, ignoreCase = true) } -> "A list with this name exists"
            else -> null
        }
    }

    fun create(raw: String): ServerList? {
        if (nameProblem(raw) != null || lists.size >= MAX_LISTS) return null
        val list = ServerList(nextId++, raw.trim(), emptyList())
        lists.add(list)
        save()
        return list
    }

    fun rename(id: Long, raw: String): Boolean {
        val list = byId(id) ?: return false
        if (id == FAVORITES_ID || nameProblem(raw, id) != null) return false
        list.name = raw.trim()
        save()
        return true
    }

    fun delete(id: Long) {
        if (id == FAVORITES_ID) return
        val list = byId(id) ?: return
        lists.remove(list)
        activeIds.remove(id)
        pruneOrphans(list.hosts.toList())
        refreshActive()
        save()
        Timemaster.listsChanged()
    }

    /** Puts a server on top of Favorites (a server you added by hand). Does nothing if it is there already. */
    fun addToFavorites(host: String) {
        val fav = favorites()
        if (host in fav.hosts) return
        fav.hosts.add(0, host)
        refreshActive()
        save()
    }

    /** Takes servers off every list (the pool already dropped them). */
    fun forget(hosts: Collection<String>) {
        val gone = hosts.toSet()
        if (gone.isEmpty()) return
        lists.forEach { l -> l.hosts.removeAll(gone) }
        refreshActive()
        save()
    }

    /**
     * Adds servers (already checked) to a list, new ones to the pool as not-ticked, so they are not asked until you
     * choose them in Timemaster. Returns how many were not on the list before.
     */
    fun addHosts(id: Long, hosts: List<String>): Int {
        val list = byId(id) ?: return 0
        val new = hosts.distinct().filter { it !in list.hosts }.take((MAX_HOSTS - list.hosts.size).coerceAtLeast(0))
        Timemaster.addUnticked(new)
        list.hosts.addAll(0, new)
        val added = new.size
        if (added > 0) {
            refreshActive()
            save()
            Timemaster.listsChanged()
        }
        return added
    }

    /**
     * Sets which lists a server is on. With no list left the server is gone altogether.
     */
    fun setMembership(host: String, ids: Set<Long>) {
        for (l in lists) {
            val on = l.id in ids
            val has = host in l.hosts
            if (on && !has) l.hosts.add(0, host)
            if (!on && has) l.hosts.remove(host)
        }
        pruneOrphans(listOf(host))
        refreshActive()
        save()
        Timemaster.listsChanged()
    }

    /** Switches lists on for Timemaster, all at once (the editor applies its copy here). */
    fun setActiveIds(ids: Collection<Long>) {
        val next = ids.filter { id -> lists.any { it.id == id } }.distinct()
        activeIds.clear()
        activeIds.addAll(next)
        refreshActive()
        save()
        Timemaster.listsChanged()
    }

    /** Favorites back to the default servers. What was only in Favorites and isn't a default is removed. */
    fun resetFavorites() {
        val defaults = Timemaster.defaultHosts()
        val fav = favorites()
        val old = fav.hosts.toList()
        // each new one goes on top, so backwards keeps their order
        defaults.asReversed().forEach { Timemaster.ensureServer(it, enabled = true, favorite = false) }
        fav.hosts.clear()
        fav.hosts.addAll(defaults)
        pruneOrphans(old.filter { it !in defaults })
        refreshActive()
        save()
        Timemaster.listsChanged()
    }

    /** Takes every server off Favorites; the ones that are on no other list are removed altogether. */
    fun clearList(id: Long) {
        val list = byId(id) ?: return
        val old = list.hosts.toList()
        list.hosts.clear()
        pruneOrphans(old)
        refreshActive()
        save()
        Timemaster.listsChanged()
    }

    private fun pruneOrphans(hosts: List<String>) {
        val orphans = hosts.filter { h -> lists.none { h in it.hosts } }
        if (orphans.isNotEmpty()) Timemaster.dropServers(orphans)
    }

    private fun refreshActive() {
        val set = HashSet<String>()
        for (l in lists) if (l.id in activeIds) set.addAll(l.hosts)
        activeHosts = set
    }

    // ---- files ---------------------------------------------------------------------------------------

    /** Readable JSON of the lists with these ids (all of them when [ids] is null). */
    fun exportText(ids: Set<Long>? = null): String {
        val arr = JSONArray()
        for (l in lists) {
            if (ids != null && l.id !in ids) continue
            arr.put(JSONObject().put("name", l.name).put("hosts", JSONArray(l.hosts.toList())))
        }
        return JSONObject().put("app", "timekeeper-servers").put("version", 1).put("lists", arr).toString(2)
    }

    /**
     * Adds the lists of a file. A list whose name is already here (any case) gets the new servers added to it, so
     * importing the same file twice changes nothing. Plain text (one host per line) becomes one list called
     * [textName]. New servers are not ticked in Timemaster. Throws when the text is neither.
     */
    fun importText(text: String, textName: String): ServerImportResult {
        if (text.length > 2_000_000) throw IllegalArgumentException("too big")
        val incoming = ArrayList<Pair<String, List<String>>>()
        var ignored = 0
        val trimmed = text.trimStart()
        if (trimmed.startsWith("{")) {
            val root = JSONObject(trimmed)
            if (root.optString("app") != "timekeeper-servers") throw IllegalArgumentException("not ours")
            val arr = root.getJSONArray("lists")
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val hosts = ArrayList<String>()
                val h = o.optJSONArray("hosts") ?: JSONArray()
                for (k in 0 until h.length()) {
                    val host = h.optString(k, "").trim().lowercase(Locale.ROOT)
                    if (Timemaster.isValidHost(host)) { if (host !in hosts) hosts.add(host) } else ignored++
                }
                incoming.add(o.optString("name", "").trim().take(MAX_NAME) to hosts)
            }
        } else {
            val (words, rejected) = Timemaster.parseHosts(text, emptySet())
            // a file line needs a dot or a colon: a single plain word is more likely a wrong file than a server
            val hosts = words.filter { '.' in it || ':' in it }
            val bad = rejected + (words.size - hosts.size)
            if (hosts.isEmpty()) throw IllegalArgumentException("no servers")
            ignored += bad
            incoming.add(textName to hosts)
        }
        var touched = 0
        var added = 0
        val before = HashSet<String>().also { s -> lists.forEach { s.addAll(it.hosts) } }
        for ((rawName, hosts) in incoming) {
            val name = rawName.ifEmpty { textName }
            val existing = lists.firstOrNull { it.name.equals(name, ignoreCase = true) }
            val target = existing ?: create(name) ?: continue
            addHosts(target.id, hosts)
            touched++
        }
        val after = HashSet<String>().also { s -> lists.forEach { s.addAll(it.hosts) } }
        added = (after - before).size
        return ServerImportResult(touched, added, ignored)
    }

    // ---- saving --------------------------------------------------------------------------------------

    private fun save() {
        val arr = JSONArray()
        for (l in lists) {
            arr.put(JSONObject().put("id", l.id).put("name", l.name).put("hosts", JSONArray(l.hosts.toList())))
        }
        val root = JSONObject().put("next", nextId).put("lists", arr).put("active", JSONArray(activeIds.toList()))
        prefs?.edit()?.putString("serverLists", root.toString())?.apply()
    }

    private fun load(text: String): Boolean = try {
        val root = JSONObject(text)
        val arr = root.getJSONArray("lists")
        val loaded = ArrayList<ServerList>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val hosts = ArrayList<String>()
            val h = o.getJSONArray("hosts")
            for (k in 0 until h.length()) {
                val host = h.getString(k)
                if (Timemaster.isValidHost(host) && host !in hosts) hosts.add(host)
            }
            loaded.add(ServerList(o.getLong("id"), o.getString("name"), hosts))
        }
        if (loaded.none { it.id == FAVORITES_ID }) {
            loaded.add(0, ServerList(FAVORITES_ID, "Favorites", emptyList()))
        }
        lists.clear()
        lists.addAll(loaded)
        activeIds.clear()
        val act = root.optJSONArray("active") ?: JSONArray()
        for (i in 0 until act.length()) {
            val id = act.getLong(i)
            if (loaded.any { it.id == id }) activeIds.add(id)
        }
        nextId = maxOf(root.optLong("next", 2L), (loaded.maxOfOrNull { it.id } ?: 1L) + 1)
        true
    } catch (e: Exception) {
        false
    }
}
