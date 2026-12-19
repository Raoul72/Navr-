package com.rt.galeriebrowser

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Entry(val title: String, val url: String, val time: Long, val extra: String = "")

/** Favoris, historique et liste des téléchargements. */
class Store(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("data", Context.MODE_PRIVATE)

    private fun read(key: String): MutableList<Entry> {
        val out = mutableListOf<Entry>()
        try {
            val arr = JSONArray(sp.getString(key, "[]"))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(Entry(o.optString("t"), o.optString("u"), o.optLong("d"), o.optString("x")))
            }
        } catch (e: Exception) {
            // données illisibles : on repart d'une liste vide
        }
        return out
    }

    private fun write(key: String, list: List<Entry>) {
        val arr = JSONArray()
        for (e in list) {
            val o = JSONObject()
            o.put("t", e.title)
            o.put("u", e.url)
            o.put("d", e.time)
            o.put("x", e.extra)
            arr.put(o)
        }
        sp.edit().putString(key, arr.toString()).apply()
    }

    // ---- Favoris ----
    fun bookmarks(): List<Entry> = read("bookmarks")

    fun isBookmarked(url: String): Boolean = read("bookmarks").any { it.url == url }

    fun addBookmark(title: String, url: String) {
        val list = read("bookmarks")
        list.removeAll { it.url == url }
        list.add(0, Entry(title.ifBlank { url }, url, System.currentTimeMillis()))
        write("bookmarks", list)
    }

    fun removeBookmark(url: String) {
        val list = read("bookmarks")
        list.removeAll { it.url == url }
        write("bookmarks", list)
    }

    // ---- Historique ----
    fun history(): List<Entry> = read("history")

    fun addHistory(title: String, url: String) {
        val list = read("history")
        list.removeAll { it.url == url }
        list.add(0, Entry(title.ifBlank { url }, url, System.currentTimeMillis()))
        while (list.size > 500) list.removeAt(list.size - 1)
        write("history", list)
    }

    fun removeHistory(url: String) {
        val list = read("history")
        list.removeAll { it.url == url }
        write("history", list)
    }

    fun clearHistory() = sp.edit().remove("history").apply()

    // ---- Téléchargements ----
    fun downloads(): List<Entry> = read("downloads")

    /** extra = "dm:<id>" (DownloadManager) ou "uri:<content uri>". */
    fun addDownload(name: String, url: String, extra: String) {
        val list = read("downloads")
        list.add(0, Entry(name, url, System.currentTimeMillis(), extra))
        while (list.size > 200) list.removeAt(list.size - 1)
        write("downloads", list)
    }

    fun removeDownload(extra: String) {
        val list = read("downloads")
        list.removeAll { it.extra == extra }
        write("downloads", list)
    }

    fun clearDownloads() = sp.edit().remove("downloads").apply()

    fun clearBookmarks() = sp.edit().remove("bookmarks").apply()
}
