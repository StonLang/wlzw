package com.wlzw.toolbox.core.storage

import android.content.Context
import org.json.JSONArray

/**
 * SharedPreferences 轻封装。
 * 所有工具的 key 统一使用 "tool.<toolId>.*" 前缀，避免互相覆盖。
 */
class Prefs(context: Context) {

    private val sp = context.applicationContext.getSharedPreferences("wlzw_prefs", Context.MODE_PRIVATE)

    fun getString(key: String, default: String = ""): String = sp.getString(key, default) ?: default
    fun put(key: String, value: String) {
        sp.edit().putString(key, value).apply()
    }

    fun getInt(key: String, default: Int = 0): Int = sp.getInt(key, default)
    fun put(key: String, value: Int) {
        sp.edit().putInt(key, value).apply()
    }

    fun getLong(key: String, default: Long = 0L): Long = sp.getLong(key, default)
    fun put(key: String, value: Long) {
        sp.edit().putLong(key, value).apply()
    }

    fun getBoolean(key: String, default: Boolean = false): Boolean = sp.getBoolean(key, default)
    fun put(key: String, value: Boolean) {
        sp.edit().putBoolean(key, value).apply()
    }

    fun getJsonArray(key: String): JSONArray? = sp.getString(key, null)?.let {
        runCatching { JSONArray(it) }.getOrNull()
    }

    fun putJsonArray(key: String, array: JSONArray) {
        sp.edit().putString(key, array.toString()).apply()
    }
}
