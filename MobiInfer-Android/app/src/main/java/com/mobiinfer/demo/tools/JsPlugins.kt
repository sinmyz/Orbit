package com.mobiinfer.demo.tools

import android.content.Context
import com.mobiinfer.demo.LocalServerChatClient
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.javascript.Context as RhinoContext
import org.mozilla.javascript.Function

/** A small local JavaScript tool. The script body receives `input` and must return a value. */
data class JsPlugin(
    val id: String,
    val name: String,
    val description: String,
    val code: String,
) {
    val toolName: String get() = "js_plugin_$id"
}

object JsPluginStore {
    private const val PREFS = "agent_tools_js_plugins"
    private const val KEY_JSON = "plugins_json"
    private val ID_PATTERN = Regex("^[a-z0-9_]{1,24}$")

    fun load(context: Context): List<JsPlugin> = parse(
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_JSON, "") ?: ""
    )

    fun raw(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_JSON, "") ?: ""

    fun save(context: Context, json: String): List<JsPlugin> {
        val plugins = parse(json)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_JSON, encode(plugins))
            .apply()
        return plugins
    }

    fun parse(raw: String): List<JsPlugin> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val out = ArrayList<JsPlugin>()
            for (i in 0 until minOf(arr.length(), 10)) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim().lowercase()
                val name = obj.optString("name").trim().ifBlank { id }
                val description = obj.optString("description").trim().ifBlank { "JS plugin $name" }
                val code = obj.optString("code")
                if (!ID_PATTERN.matches(id) || code.isBlank() || code.length > 20000) continue
                out += JsPlugin(id, name, description, code)
            }
            out
        }.getOrDefault(emptyList())
    }

    fun encode(plugins: List<JsPlugin>): String = JSONArray().apply {
        for (plugin in plugins) {
            put(JSONObject().apply {
                put("id", plugin.id)
                put("name", plugin.name)
                put("description", plugin.description)
                put("code", plugin.code)
            })
        }
    }.toString()
}

class JsPluginTool(private val plugin: JsPlugin) : ToolHandler {
    override suspend fun execute(request: ToolCallRequest, context: ToolExecutionContext): ToolExecutionResult {
        val args = runCatching {
            LocalServerChatClient.MinimalJson.parse(request.argumentsJson) as? Map<*, *>
        }.getOrNull()
        val input = (args?.get("input") as? String)?.trim().orEmpty()
        val cx = RhinoContext.enter()
        return try {
            cx.optimizationLevel = -1
            val scope = cx.initSafeStandardObjects()
            scope.put("input", scope, input)
            val wrapped = "(function(input) {\n${plugin.code}\n})"
            val fn = cx.evaluateString(scope, wrapped, plugin.toolName, 1, null)
            val result = (fn as? Function)?.call(cx, scope, scope, arrayOf(input))
            val text = RhinoContext.toString(result).take(6000)
            ToolExecutionResult(
                request.callId,
                plugin.toolName,
                text.ifBlank { "JS 插件没有返回内容。" },
                taintsTurn = true,
            )
        } catch (e: Exception) {
            ToolExecutionResult(
                request.callId,
                plugin.toolName,
                "JS 插件执行失败：${e.javaClass.simpleName}",
                isError = true,
            )
        } finally {
            RhinoContext.exit()
        }
    }
}
