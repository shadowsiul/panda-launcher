package com.shadowsiul.pandalauncher

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Saves the home screen as JSON. Writes to a temp file first so a crash can't leave half a layout. */
class LayoutStore(private val file: File) {

    fun load(): HomeLayout? = try {
        if (file.exists()) decode(file.readText()) else null
    } catch (e: Exception) {
        // Keep the unreadable file for inspection and start again instead of crash-looping the home screen.
        file.renameTo(File(file.path + ".bad"))
        null
    }

    fun save(layout: HomeLayout) {
        val tmp = File(file.path + ".tmp")
        tmp.writeText(encode(layout))
        tmp.renameTo(file)
    }

    companion object {
        fun encode(layout: HomeLayout): String {
            val items = JSONArray()
            for (i in layout.items) {
                items.put(
                    JSONObject().put("id", i.id).put("kind", i.kind.name).put("component", i.component)
                        .put("user", i.user).put("page", i.page).put("x", i.x).put("y", i.y)
                        .put("w", i.w).put("h", i.h).put("widgetId", i.widgetId)
                )
            }
            return JSONObject().put("version", 1).put("cols", layout.cols).put("rows", layout.rows)
                .put("items", items).toString()
        }

        fun decode(text: String): HomeLayout {
            val o = JSONObject(text)
            val a = o.getJSONArray("items")
            val items = (0 until a.length()).map {
                val i = a.getJSONObject(it)
                HomeItem(
                    i.getLong("id"), Kind.valueOf(i.getString("kind")), i.getString("component"),
                    i.getLong("user"), i.getInt("page"), i.getInt("x"), i.getInt("y"),
                    i.getInt("w"), i.getInt("h"), i.getInt("widgetId"),
                )
            }
            return HomeLayout(o.getInt("cols"), o.getInt("rows"), items)
        }
    }
}
