package com.browserpro.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class PrefsManager(context: Context) {

    private val prefs = context.getSharedPreferences("browser_pro_prefs", Context.MODE_PRIVATE)

    fun addBookmark(title: String, url: String) {
        val arr = getBookmarksRaw()
        val obj = JSONObject()
        obj.put("title", title)
        obj.put("url", url)
        arr.put(obj)
        prefs.edit().putString(KEY_BOOKMARKS, arr.toString()).apply()
    }

    fun getBookmarks(): List<Pair<String, String>> {
        val arr = getBookmarksRaw()
        val list = mutableListOf<Pair<String, String>>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            list.add(Pair(o.optString("title", "Bookmark"), o.optString("url", "")))
        }
        return list
    }

    private fun getBookmarksRaw(): JSONArray {
        val s = prefs.getString(KEY_BOOKMARKS, "[]") ?: "[]"
        return JSONArray(s)
    }

    fun addHistory(title: String, url: String) {
        if (url.isBlank()) return
        val arr = getHistoryRaw()
        val obj = JSONObject()
        obj.put("title", title)
        obj.put("url", url)
        obj.put("time", System.currentTimeMillis())
        arr.put(obj)
        while (arr.length() > 300) arr.remove(0)
        prefs.edit().putString(KEY_HISTORY, arr.toString()).apply()
    }

    fun getHistory(): List<Pair<String, String>> {
        val arr = getHistoryRaw()
        val list = mutableListOf<Pair<String, String>>()
        for (i in arr.length() - 1 downTo 0) {
            val o = arr.getJSONObject(i)
            list.add(Pair(o.optString("title", "Tanpa judul"), o.optString("url", "")))
        }
        return list
    }

    fun clearHistory() {
        prefs.edit().putString(KEY_HISTORY, "[]").apply()
    }

    private fun getHistoryRaw(): JSONArray {
        val s = prefs.getString(KEY_HISTORY, "[]") ?: "[]"
        return JSONArray(s)
    }

    fun setSearchEngine(engine: String) {
        prefs.edit().putString(KEY_SEARCH_ENGINE, engine).apply()
    }

    fun getSearchEngine(): String = prefs.getString(KEY_SEARCH_ENGINE, "google") ?: "google"

    companion object {
        private const val KEY_BOOKMARKS = "bookmarks"
        private const val KEY_HISTORY = "history"
        private const val KEY_SEARCH_ENGINE = "search_engine"
    }
}
