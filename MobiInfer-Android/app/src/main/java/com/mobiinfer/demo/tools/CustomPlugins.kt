package com.mobiinfer.demo.tools

import android.content.Context
import com.mobiinfer.demo.LocalServerChatClient
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class CustomPlugin(
    val id: String,
    val name: String,
    val description: String,
    val urlTemplate: String,
    val method: String = "GET",
) {
    val toolName: String get() = "plugin_$id"
}

/** Stores user-defined HTTP tools as a small JSON array in private prefs. */
object CustomPluginStore {
    private const val PREFS = "agent_tools_custom_plugins"
    private const val KEY_JSON = "plugins_json"
    private val ID_PATTERN = Regex("^[a-z0-9_]{1,24}$")

    fun load(context: Context): List<CustomPlugin> = parse(
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_JSON, "") ?: ""
    )

    fun raw(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_JSON, "") ?: ""

    fun save(context: Context, json: String): List<CustomPlugin> {
        val plugins = parse(json)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_JSON, encode(plugins))
            .apply()
        return plugins
    }

    fun parse(raw: String): List<CustomPlugin> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            val out = ArrayList<CustomPlugin>()
            for (i in 0 until minOf(array.length(), 10)) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim().lowercase()
                val name = obj.optString("name").trim().ifBlank { id }
                val description = obj.optString("description").trim().ifBlank { "Custom plugin $name" }
                val url = obj.optString("url").trim()
                val method = obj.optString("method", "GET").trim().uppercase()
                if (!ID_PATTERN.matches(id) || url.startsWith("https://").not()) continue
                if (method != "GET" && method != "POST") continue
                out += CustomPlugin(id, name, description, url, method)
            }
            out
        }.getOrDefault(emptyList())
    }

    fun encode(plugins: List<CustomPlugin>): String = JSONArray().apply {
        for (plugin in plugins) {
            put(JSONObject().apply {
                put("id", plugin.id)
                put("name", plugin.name)
                put("description", plugin.description)
                put("url", plugin.urlTemplate)
                put("method", plugin.method)
            })
        }
    }.toString()
}

/** Executes a user-defined HTTP tool; only HTTPS endpoints are accepted. */
class CustomPluginTool(private val plugin: CustomPlugin) : ToolHandler {
    override suspend fun execute(request: ToolCallRequest, context: ToolExecutionContext): ToolExecutionResult {
        val args = runCatching {
            LocalServerChatClient.MinimalJson.parse(request.argumentsJson) as? Map<*, *>
        }.getOrNull()
        val query = (args?.get("query") as? String)?.trim().orEmpty()
        val encoded = URLEncoder.encode(query, "UTF-8")
        val target = plugin.urlTemplate.replace("{query}", encoded)
        val connection = (URL(target).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 20000
            requestMethod = plugin.method
            setRequestProperty("User-Agent", "Orbit/0.4.0 (Android; custom plugin)")
        }
        return try {
            if (plugin.method == "POST") {
                connection.doOutput = true
                connection.outputStream.use { it.write(query.toByteArray(Charsets.UTF_8)) }
            }
            val code = connection.responseCode
            val body = (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty().take(6000)
            if (code !in 200..299) {
                ToolExecutionResult(request.callId, plugin.toolName, "插件返回 HTTP $code", isError = true)
            } else {
                ToolExecutionResult(
                    request.callId,
                    plugin.toolName,
                    body.ifBlank { "插件无返回内容。" },
                    taintsTurn = true,
                )
            }
        } catch (e: Exception) {
            ToolExecutionResult(request.callId, plugin.toolName, "插件调用失败：${e.javaClass.simpleName}", isError = true)
        } finally {
            connection.disconnect()
        }
    }
}
