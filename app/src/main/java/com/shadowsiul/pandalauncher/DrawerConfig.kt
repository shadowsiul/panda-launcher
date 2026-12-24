package com.shadowsiul.pandalauncher

import org.json.JSONArray
import org.json.JSONObject

data class Tab(val id: String, val name: String)

/**
 * How the app drawer is organised: its tabs, which app goes in which, and which apps are hidden.
 * Apps are identified by [AppEntry.key]. Every change returns a new copy.
 */
data class DrawerConfig(
    val tabs: List<Tab> = DEFAULT_TABS,
    /** Choices made by hand. An empty string means "in no tab". */
    val assigned: Map<String, String> = emptyMap(),
    val hidden: Set<String> = emptySet(),
) {
    /** The tab an app belongs to: the user's choice, otherwise the category the app declares. */
    fun tabOf(key: String, category: Int): String? {
        val id = assigned[key] ?: AUTOMATIC[category]
        return id?.takeIf { wanted -> tabs.any { it.id == wanted } }
    }

    fun assign(key: String, tab: String?) = copy(assigned = assigned + (key to tab.orEmpty()))

    /** Puts an app in the tab called [name], creating the tab if there isn't one. */
    fun assignToNew(key: String, name: String): DrawerConfig {
        tabs.firstOrNull { it.name.equals(name, ignoreCase = true) }?.let { return assign(key, it.id) }
        var n = 1
        while (tabs.any { it.id == "custom$n" }) n++
        return copy(tabs = tabs + Tab("custom$n", name)).assign(key, "custom$n")
    }

    fun rename(id: String, name: String) = copy(tabs = tabs.map { if (it.id == id) it.copy(name = name) else it })

    /** Removes a tab. Its apps stay in the drawer under All. */
    fun delete(id: String) = copy(
        tabs = tabs.filter { it.id != id },
        assigned = assigned.mapValues { if (it.value == id) "" else it.value },
    )

    fun resetTabs() = copy(tabs = DEFAULT_TABS, assigned = emptyMap())

    fun hide(key: String) = copy(hidden = hidden + key)

    fun encode(): String {
        val t = JSONArray()
        tabs.forEach { t.put(JSONObject().put("id", it.id).put("name", it.name)) }
        val a = JSONObject()
        assigned.forEach { (k, v) -> a.put(k, v) }
        val h = JSONArray()
        hidden.forEach { h.put(it) }
        return JSONObject().put("tabs", t).put("assigned", a).put("hidden", h).toString()
    }

    companion object {
        val DEFAULT_TABS = listOf(
            Tab("games", "Games"), Tab("social", "Social"), Tab("media", "Media"),
            Tab("work", "Productivity"), Tab("travel", "Travel"), Tab("news", "News"),
        )

        /** Android's ApplicationInfo.CATEGORY_* numbers. */
        private val AUTOMATIC = mapOf(
            0 to "games", 1 to "media", 2 to "media", 3 to "media", 4 to "social", 5 to "news", 6 to "travel", 7 to "work",
        )

        fun decode(text: String?): DrawerConfig = try {
            if (text == null) DrawerConfig() else {
                val o = JSONObject(text)
                val t = o.getJSONArray("tabs")
                val a = o.getJSONObject("assigned")
                val h = o.getJSONArray("hidden")
                DrawerConfig(
                    (0 until t.length()).map { t.getJSONObject(it).let { j -> Tab(j.getString("id"), j.getString("name")) } },
                    a.keys().asSequence().map { it.toString() }.associateWith { a.getString(it) },
                    (0 until h.length()).map { h.getString(it) }.toSet(),
                )
            }
        } catch (e: org.json.JSONException) {
            DrawerConfig()
        }
    }
}
