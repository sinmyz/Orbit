package com.mobiinfer.demo.tools

import android.content.Context
import org.json.JSONArray

/** Imports one JSON file containing both HTTP and local JS plugins. */
object PluginBundleStore {
    const val MAX_FILE_CHARS = 128_000

    fun import(context: Context, text: String): Int {
        require(text.length <= MAX_FILE_CHARS) { "插件文件过大" }
        val root = JSONArray(text.trim())
        val httpArray = JSONArray()
        val jsArray = JSONArray()
        for (i in 0 until root.length()) {
            val obj = root.optJSONObject(i) ?: continue
            if (obj.has("code")) jsArray.put(obj) else httpArray.put(obj)
        }
        val http = CustomPluginStore.parse(httpArray.toString())
        val js = JsPluginStore.parse(jsArray.toString())
        if (httpArray.length() > 0 && http.isEmpty()) throw IllegalArgumentException("HTTP 插件格式无效")
        if (jsArray.length() > 0 && js.isEmpty()) throw IllegalArgumentException("JS 插件格式无效")
        CustomPluginStore.save(context, CustomPluginStore.encode(http))
        JsPluginStore.save(context, JsPluginStore.encode(js))
        return http.size + js.size
    }
}
