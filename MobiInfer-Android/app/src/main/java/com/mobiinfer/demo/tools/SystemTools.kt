package com.mobiinfer.demo.tools

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import com.mobiinfer.demo.LocalServerChatClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.util.Locale

/** Four small Android system tools with action dispatch. Opt-in only. */
object SystemTools {
    const val CALENDAR = "calendar_reminder"
    const val CLIPBOARD = "clipboard_share"
    const val APP_CONTROL = "app_control"
    const val DEVICE = "device_control"
    const val IMAGE_SEARCH = "image_search"
    const val DEVICE_STATUS = "device_status"

    fun handlers(
        context: Context,
        onImage: (path: String, query: String) -> Unit = { _, _ -> },
    ): List<ToolHandler> = listOf(
        CalendarReminderTool(context),
        ClipboardShareTool(context),
        AppControlTool(context),
        DeviceControlTool(context),
        ImageSearchTool(context, onImage),
        DeviceStatusTool(context),
    )

    internal fun parse(request: ToolCallRequest): Map<*, *>? =
        runCatching {
            LocalServerChatClient.MinimalJson.parse(request.argumentsJson) as? Map<*, *>
        }.getOrNull()

    internal fun text(args: Map<*, *>?, key: String): String? =
        (args?.get(key) as? String)?.trim()?.takeIf { it.isNotEmpty() }

    internal fun intValue(args: Map<*, *>?, key: String): Int? =
        when (val value = args?.get(key)) {
            is Number -> value.toInt()
            is String -> value.trim().toIntOrNull()
            else -> null
        }

    internal fun longValue(args: Map<*, *>?, key: String): Long? =
        when (val value = args?.get(key)) {
            is Number -> value.toLong()
            is String -> value.trim().toLongOrNull()
            else -> null
        }

    /**
     * Calendar intents need epoch milliseconds. Models sometimes send seconds
     * or a date string; accepting both avoids silent 1970 dates.
     */
    internal fun timeMillis(args: Map<*, *>?, key: String): Long? {
        val raw = args?.get(key) ?: return null
        val numeric = when (raw) {
            is Number -> raw.toLong()
            is String -> raw.trim().toLongOrNull()
            else -> null
        }
        if (numeric != null) {
            return when {
                numeric >= 100_000_000_000L -> numeric
                numeric >= 1_000_000_000L -> numeric * 1000L
                else -> null
            }
        }
        val text = raw as? String ?: return null
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss.SSS",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd'T'HH:mm",
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd HH:mm",
            "yyyy-MM-dd",
        )
        val parser = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", java.util.Locale.US).apply {
            isLenient = false
        }
        for (pattern in patterns) {
            parser.applyPattern(pattern)
            parser.timeZone = if (text.endsWith("Z", ignoreCase = true)) {
                java.util.TimeZone.getTimeZone("UTC")
            } else {
                java.util.TimeZone.getDefault()
            }
            val parsed = runCatching { parser.parse(text) }.getOrNull()
            if (parsed != null) return parsed.time
        }
        return null
    }

    internal fun ok(request: ToolCallRequest, message: String): ToolExecutionResult =
        ToolExecutionResult(request.callId, request.toolName, message, isError = false)

    internal fun fail(request: ToolCallRequest, message: String): ToolExecutionResult =
        ToolExecutionResult(request.callId, request.toolName, message, isError = true)

    internal fun risk(argumentsJson: String): McpToolClassifier.ToolRisk {
        val args = runCatching {
            LocalServerChatClient.MinimalJson.parse(argumentsJson) as? Map<*, *>
        }.getOrNull()
        val tool = (args?.get("action") as? String)?.trim()?.lowercase(Locale.ROOT)
        return if (args?.get("query") != null || tool == "query_events" || tool == "read_clipboard") {
            McpToolClassifier.ToolRisk.READ_ONLY
        } else {
            McpToolClassifier.ToolRisk.MUTATING_OR_SENSITIVE
        }
    }

    internal fun start(context: Context, intent: Intent, request: ToolCallRequest): ToolExecutionResult {
        return try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            ok(request, "已打开系统界面。")
        } catch (e: RuntimeException) {
            fail(request, "无法启动系统界面：${e.javaClass.simpleName}")
        }
    }
}

private class CalendarReminderTool(private val context: Context) : ToolHandler {
    override suspend fun execute(request: ToolCallRequest, toolContext: ToolExecutionContext): ToolExecutionResult {
        val args = SystemTools.parse(request)
        val action = SystemTools.text(args, "action") ?: return SystemTools.fail(request, "缺少 action。")
        return when (action.lowercase(Locale.ROOT)) {
            "set_alarm", "set_reminder" -> {
                val hour = SystemTools.intValue(args, "hour")
                val minute = SystemTools.intValue(args, "minute")
                if (hour == null || minute == null || hour !in 0..23 || minute !in 0..59) {
                    return SystemTools.fail(request, "需要有效的 hour(0-23) 和 minute(0-59)。")
                }
                val label = SystemTools.text(args, "label") ?: SystemTools.text(args, "title") ?: "Orbit"
                val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                    putExtra(AlarmClock.EXTRA_HOUR, hour)
                    putExtra(AlarmClock.EXTRA_MINUTES, minute)
                    putExtra(AlarmClock.EXTRA_MESSAGE, label)
                    putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                }
                SystemTools.start(context, intent, request)
            }
            "create_event" -> {
                val title = SystemTools.text(args, "title") ?: "Orbit"
                if (args?.containsKey("begin") == true && SystemTools.timeMillis(args, "begin") == null) {
                    return SystemTools.fail(request, "begin 时间无法解析；请使用 epoch 毫秒或 ISO 日期（如 2027-01-03T09:00）。")
                }
                if (args?.containsKey("end") == true && SystemTools.timeMillis(args, "end") == null) {
                    return SystemTools.fail(request, "end 时间无法解析；请使用 epoch 毫秒或 ISO 日期。")
                }
                val explicitBegin = SystemTools.timeMillis(args, "begin")
                val explicitEnd = SystemTools.timeMillis(args, "end")
                val begin = explicitBegin ?: (System.currentTimeMillis() + 60L * 60 * 1000)
                val end = explicitEnd?.takeIf { it > begin } ?: (begin + 60L * 60 * 1000)
                val intent = Intent(Intent.ACTION_INSERT).apply {
                    data = CalendarContract.Events.CONTENT_URI
                    putExtra(CalendarContract.Events.TITLE, title)
                    putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
                    putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end)
                    putExtra(CalendarContract.Events.EVENT_TIMEZONE, java.util.TimeZone.getDefault().id)
                    SystemTools.text(args, "description")?.let { putExtra(CalendarContract.Events.DESCRIPTION, it) }
                    SystemTools.text(args, "location")?.let { putExtra(CalendarContract.Events.EVENT_LOCATION, it) }
                }
                SystemTools.start(context, intent, request)
            }
            "query_events" -> {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    return SystemTools.fail(request, "未授予日历读取权限。")
                }
                withContext(Dispatchers.IO) {
                    val now = System.currentTimeMillis()
                    val end = now + 7L * 24 * 60 * 60 * 1000
                    val projection = arrayOf(
                        CalendarContract.Events.TITLE,
                        CalendarContract.Events.DTSTART,
                        CalendarContract.Events.DTEND,
                        CalendarContract.Events.EVENT_LOCATION,
                    )
                    val selection = "${CalendarContract.Events.DTSTART} >= ? AND ${CalendarContract.Events.DTSTART} <= ?"
                    val out = StringBuilder()
                    val error = runCatching {
                        context.contentResolver.query(
                            CalendarContract.Events.CONTENT_URI,
                            projection,
                            selection,
                            arrayOf(now.toString(), end.toString()),
                            "${CalendarContract.Events.DTSTART} ASC",
                        )?.use { cursor ->
                            var count = 0
                            while (cursor.moveToNext() && count < 20) {
                                val title = cursor.getString(0) ?: "(无标题)"
                                val start = cursor.getLong(1)
                                val location = cursor.getString(3).orEmpty()
                                out.append("- ").append(title).append(" @ ").append(start)
                                if (location.isNotBlank()) out.append(" · ").append(location)
                                out.append('\n')
                                count++
                            }
                        }
                    }.exceptionOrNull()
                    if (error != null) {
                        SystemTools.fail(request, "查询日历失败：${error.javaClass.simpleName}")
                    } else {
                        SystemTools.ok(request, out.toString().ifBlank { "未来 7 天没有日程。" })
                    }
                }
            }
            else -> SystemTools.fail(request, "不支持的 action：$action")
        }
    }
}

private class ClipboardShareTool(private val context: Context) : ToolHandler {
    override suspend fun execute(request: ToolCallRequest, toolContext: ToolExecutionContext): ToolExecutionResult {
        val args = SystemTools.parse(request)
        val action = SystemTools.text(args, "action") ?: return SystemTools.fail(request, "缺少 action。")
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        return when (action.lowercase(Locale.ROOT)) {
            "read_clipboard" -> {
                val text = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }
                    ?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                SystemTools.ok(request, text.take(4000).ifBlank { "剪贴板为空。" })
            }
            "write_clipboard" -> {
                val text = SystemTools.text(args, "text") ?: return SystemTools.fail(request, "缺少 text。")
                clipboard?.setPrimaryClip(ClipData.newPlainText("Orbit", text))
                SystemTools.ok(request, "已写入剪贴板。")
            }
            "share_text" -> {
                val text = SystemTools.text(args, "text") ?: return SystemTools.fail(request, "缺少 text。")
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, text)
                }
                withContext(Dispatchers.Main) {
                    runCatching { context.startActivity(Intent.createChooser(send, "分享")) }
                }.onFailure { return SystemTools.fail(request, "无法打开分享面板。") }
                SystemTools.ok(request, "已打开分享面板。")
            }
            else -> SystemTools.fail(request, "不支持的 action：$action")
        }
    }
}

private class AppControlTool(private val context: Context) : ToolHandler {
    override suspend fun execute(request: ToolCallRequest, toolContext: ToolExecutionContext): ToolExecutionResult {
        val args = SystemTools.parse(request)
        val action = SystemTools.text(args, "action") ?: return SystemTools.fail(request, "缺少 action。")
        return when (action.lowercase(Locale.ROOT)) {
            "open_app" -> {
                val target = SystemTools.text(args, "app") ?: SystemTools.text(args, "package") ?: SystemTools.text(args, "target")
                    ?: return SystemTools.fail(request, "缺少 app 或 package。")
                val pm = context.packageManager
                var intent = pm.getLaunchIntentForPackage(target)
                if (intent == null) {
                    val launchable = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    val choices = pm.queryIntentActivities(launchable, 0)
                    val match = choices.firstOrNull {
                        it.loadLabel(pm).toString().equals(target, ignoreCase = true) ||
                            it.activityInfo.packageName.equals(target, ignoreCase = true)
                    }
                    intent = match?.activityInfo?.packageName?.let(pm::getLaunchIntentForPackage)
                }
                if (intent == null) return SystemTools.fail(request, "找不到应用：$target")
                withContext(Dispatchers.Main) {
                    runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }.onFailure { return SystemTools.fail(request, "无法打开应用。") }
                SystemTools.ok(request, "已打开 $target。")
            }
            "open_url" -> {
                val url = SystemTools.text(args, "url") ?: return SystemTools.fail(request, "缺少 url。")
                val uri = runCatching { Uri.parse(url) }.getOrNull()
                if (uri == null || uri.scheme?.lowercase(Locale.ROOT) !in setOf("http", "https")) {
                    return SystemTools.fail(request, "只支持 http/https URL。")
                }
                SystemTools.start(context, Intent(Intent.ACTION_VIEW, uri), request)
            }
            "media_control" -> {
                val op = (SystemTools.text(args, "media_action") ?: "toggle").lowercase(Locale.ROOT)
                val code = when (op) {
                    "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
                    "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
                    "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
                    "previous", "prev" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                    "stop" -> KeyEvent.KEYCODE_MEDIA_STOP
                    "toggle", "play_pause" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                    else -> return SystemTools.fail(request, "不支持的 media_action：$op")
                }
                val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                    ?: return SystemTools.fail(request, "AudioManager 不可用。")
                audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
                audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
                SystemTools.ok(request, "已发送媒体控制：$op")
            }
            "set_volume" -> {
                val percent = SystemTools.intValue(args, "volume")
                    ?: return SystemTools.fail(request, "需要 volume(0-100)。")
                val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                    ?: return SystemTools.fail(request, "AudioManager 不可用。")
                val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                val target = (percent.coerceIn(0, 100) * max / 100)
                runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0) }
                    .onFailure { return SystemTools.fail(request, "无法设置音量。") }
                SystemTools.ok(request, "音乐音量已设为 ${percent.coerceIn(0, 100)}%。")
            }
            else -> SystemTools.fail(request, "不支持的 action：$action")
        }
    }
}

private object TorchState {
    @Volatile
    var on: Boolean = false
}

private class DeviceControlTool(private val context: Context) : ToolHandler {
    override suspend fun execute(request: ToolCallRequest, toolContext: ToolExecutionContext): ToolExecutionResult {
        val args = SystemTools.parse(request)
        val action = SystemTools.text(args, "action") ?: return SystemTools.fail(request, "缺少 action。")
        return when (action.lowercase(Locale.ROOT)) {
            "toggle_flashlight" -> {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    return SystemTools.fail(request, "未授予相机权限，无法控制手电筒。")
                }
                val manager = context.getSystemService(CameraManager::class.java)
                    ?: return SystemTools.fail(request, "CameraManager 不可用。")
                val id = manager.cameraIdList.firstOrNull { cameraId ->
                    val chars = manager.getCameraCharacteristics(cameraId)
                    chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK &&
                        chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                } ?: return SystemTools.fail(request, "没有找到后置闪光灯。")
                val result = runCatching {
                    val next = !TorchState.on
                    manager.setTorchMode(id, next)
                    TorchState.on = next
                    next
                }
                val enabled = result.getOrNull()
                    ?: return SystemTools.fail(request, "手电筒控制失败。")
                SystemTools.ok(request, if (enabled) "手电筒已开启。" else "手电筒已关闭。")
            }
            "take_note" -> {
                val text = SystemTools.text(args, "text") ?: return SystemTools.fail(request, "缺少 text。")
                val note = Intent("android.intent.action.CREATE_NOTE").apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, text)
                    putExtra(Intent.EXTRA_SUBJECT, SystemTools.text(args, "title") ?: "Orbit 笔记")
                }
                if (note.resolveActivity(context.packageManager) != null) {
                    SystemTools.start(context, note, request)
                } else {
                    SystemTools.start(
                        context,
                        Intent.createChooser(
                            Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text),
                            "保存笔记",
                        ),
                        request,
                    )
                }
            }
            else -> SystemTools.fail(request, "不支持的 action：$action")
        }
    }
}


private class ImageSearchTool(
    private val context: Context,
    private val onImage: (String, String) -> Unit,
) : ToolHandler {
    override suspend fun execute(request: ToolCallRequest, toolContext: ToolExecutionContext): ToolExecutionResult {
        val args = SystemTools.parse(request)
        val query = SystemTools.text(args, "query")
            ?: return SystemTools.fail(request, "缺少 query。")
        val count = (SystemTools.intValue(args, "count") ?: 1).coerceIn(1, 2)
        return withContext(Dispatchers.IO) {
            val urls = runCatching { searchImages(query, count) }.getOrElse {
                return@withContext SystemTools.fail(request, "图片搜索失败：${it.javaClass.simpleName}")
            }
            if (urls.isEmpty()) return@withContext SystemTools.fail(request, "没有找到图片。")
            val dir = java.io.File(context.filesDir, "searched-images").apply { mkdirs() }
            val downloads = coroutineScope {
                urls.mapIndexed { index, url ->
                    async(Dispatchers.IO) {
                        runCatching { download(url, dir, index) }.getOrNull()
                    }
                }.awaitAll()
            }
            var sent = 0
            val errors = ArrayList<String>()
            for (download in downloads) {
                if (download != null) {
                    onImage(download.absolutePath, query)
                    sent++
                } else {
                    errors += "download"
                }
            }
            if (sent == 0) {
                SystemTools.fail(request, "图片下载失败。")
            } else {
                ToolExecutionResult(
                    callId = request.callId,
                    toolName = SystemTools.IMAGE_SEARCH,
                    content = "已向用户发送 $sent 张图片（$query）。" +
                        if (errors.isEmpty()) "" else " 有 ${errors.size} 张下载失败。",
                    taintsTurn = true,
                )
            }
        }
    }

    private fun searchImages(query: String, count: Int): List<String> {
        val encoded = java.net.URLEncoder.encode(query, "UTF-8")
        val bing = runCatching {
            val html = httpGet(java.net.URL(
                "https://www.bing.com/images/search?q=$encoded&form=HDRSC2&first=1"
            )) ?: return@runCatching emptyList()
            val pattern = Regex("murl(?:&quot;|\")\\s*:\\s*(?:&quot;|\")([^\"&]+)")
            pattern.findAll(html).map { it.groupValues[1].replace("&amp;", "&") }
                .filter { it.startsWith("http") }
                .take(count)
                .toList()
        }.getOrDefault(emptyList())
        if (bing.isNotEmpty()) return bing
        return searchWikimedia(encoded, count)
    }

    private fun searchWikimedia(encoded: String, count: Int): List<String> {
        val url = java.net.URL(
            "https://commons.wikimedia.org/w/api.php?action=query&generator=search" +
                "&gsrsearch=filetype:bitmap%20$encoded&gsrnamespace=6&gsrlimit=$count" +
                "&prop=imageinfo&iiprop=url&iiurlwidth=1024&format=json"
        )
        val text = httpGet(url) ?: return emptyList()
        val root = org.json.JSONObject(text)
        val queryObj = root.optJSONObject("query") ?: return emptyList()
        val pages = queryObj.optJSONObject("pages") ?: return emptyList()
        val keys = pages.keys()
        val out = ArrayList<String>()
        while (keys.hasNext()) {
            val page = pages.optJSONObject(keys.next()) ?: continue
            val info = page.optJSONArray("imageinfo")?.optJSONObject(0) ?: continue
            val imageUrl = info.optString("thumburl").ifBlank { info.optString("url") }
            if (imageUrl.startsWith("http")) out += imageUrl
        }
        return out.take(count)
    }

    private fun httpGet(url: java.net.URL): String? {
        val connection = (url.openConnection() as java.net.HttpURLConnection).apply {
            connectTimeout = 5000
            readTimeout = 12000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14)")
        }
        return try {
            if (connection.responseCode !in 200..299) return null
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun download(url: String, dir: java.io.File, index: Int): java.io.File {
        val connection = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
            connectTimeout = 5000
            readTimeout = 8000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "Orbit/0.3.1 (Android; image search)")
        }
        try {
            if (connection.responseCode !in 200..299) throw java.io.IOException("HTTP ${connection.responseCode}")
            val type = connection.contentType.orEmpty().lowercase()
            val ext = when {
                type.contains("png") -> "png"
                type.contains("webp") -> "webp"
                else -> "jpg"
            }
            val out = java.io.File(dir, "search_${System.currentTimeMillis()}_$index.$ext")
            connection.inputStream.use { input ->
                out.outputStream().use { output -> input.copyTo(output) }
            }
            if (out.length() <= 0L) throw java.io.IOException("Empty image")
            return out
        } finally {
            connection.disconnect()
        }
    }
}


private class DeviceStatusTool(private val context: Context) : ToolHandler {
    override suspend fun execute(request: ToolCallRequest, toolContext: ToolExecutionContext): ToolExecutionResult {
        val args = SystemTools.parse(request)
        val action = SystemTools.text(args, "action") ?: "summary"
        val lines = ArrayList<String>()
        when (action.lowercase(Locale.ROOT)) {
            "battery", "summary" -> {
                val battery = context.getSystemService(Context.BATTERY_SERVICE) as? android.os.BatteryManager
                val pct = battery?.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
                if (pct >= 0) lines += "电量 $pct%"
                lines += "充电状态：${if (battery?.isCharging == true) "充电中" else "未充电"}"
            }
            "network", "summary" -> {
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
                val network = cm?.activeNetwork
                val caps = network?.let { cm.getNetworkCapabilities(it) }
                val type = when {
                    caps?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true -> "Wi-Fi"
                    caps?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "蜂窝网络"
                    caps?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) == true -> "以太网"
                    caps?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) == true -> "VPN"
                    else -> "无网络"
                }
                lines += "网络：$type"
            }
            "storage", "summary" -> {
                val stat = android.os.StatFs(context.filesDir.absolutePath)
                val total = stat.totalBytes / (1024L * 1024 * 1024)
                val free = stat.availableBytes / (1024L * 1024 * 1024)
                lines += "应用存储：可用 ${free}GB / 总计 ${total}GB"
            }
            "memory", "summary" -> {
                val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
                val info = android.app.ActivityManager.MemoryInfo()
                am?.getMemoryInfo(info)
                val total = info.totalMem / (1024L * 1024 * 1024)
                val avail = info.availMem / (1024L * 1024 * 1024)
                lines += "内存：可用 ${avail}GB / 总计 ${total}GB"
            }
            "time", "summary" -> {
                val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss zzz", Locale.getDefault())
                lines += "当前时间：${fmt.format(java.util.Date())}"
            }
            "volume", "summary" -> {
                val audio = context.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
                if (audio != null) {
                    val now = audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
                    val max = audio.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
                    lines += "媒体音量：$now / $max"
                }
            }
            else -> return SystemTools.fail(request, "不支持的 action：$action")
        }
        return SystemTools.ok(request, lines.joinToString("\n"))
    }
}
