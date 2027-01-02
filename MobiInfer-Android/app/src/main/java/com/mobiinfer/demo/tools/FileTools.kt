package com.mobiinfer.demo.tools

import android.content.Context
import com.mobiinfer.demo.FileAccessMode
import com.mobiinfer.demo.LocalServerChatClient
import com.mobiinfer.demo.WorkspaceStore
import java.io.File
import java.util.Locale

/** Experimental agent file manager, confined to filesDir/workspace. */
class FileManagerTool(private val context: Context) : ToolHandler {
    companion object {
        const val NAME = "file_manager"
        private const val MAX_READ = 20_000
        private const val MAX_WRITE = 50_000
    }

    override suspend fun execute(request: ToolCallRequest, toolContext: ToolExecutionContext): ToolExecutionResult {
        val args = runCatching {
            LocalServerChatClient.MinimalJson.parse(request.argumentsJson) as? Map<*, *>
        }.getOrNull()
        val action = (args?.get("action") as? String)?.trim()?.lowercase(Locale.ROOT)
            ?: return fail(request, "缺少 action。")
        val root = WorkspaceStore.root(context).apply { mkdirs() }
        val mode = WorkspaceStore.mode(context)
        val path = (args?.get("path") as? String)?.trim().orEmpty().ifBlank { "." }
        val target = resolve(root, path, mode) ?: return fail(
            request,
            if (mode == FileAccessMode.FULL) "路径无效。" else "路径无效或超出 workspace。",
        )
        return try {
            when (action) {
                "list" -> {
                    val dir = if (target.isDirectory) target else target.parentFile
                    if (dir == null || !dir.isDirectory) return fail(request, "目录不存在。")
                    val entries = dir.listFiles()?.sortedBy { it.name }?.take(100) ?: emptyList()
                    val text = entries.joinToString("\n") { f ->
                        val rel = f.relativeTo(root).invariantSeparatorsPath
                        if (f.isDirectory) "[dir] $rel" else "[file] $rel (${f.length()} bytes)"
                    }
                    ok(request, text.ifBlank { "(空目录)" })
                }
                "read" -> {
                    if (!target.isFile) return fail(request, "文件不存在。")
                    val bytes = target.readBytes()
                    if (bytes.size > MAX_READ) return fail(request, "文件超过读取上限。")
                    ok(request, target.readText(Charsets.UTF_8).take(MAX_READ))
                }
                "write", "append" -> {
                    val content = (args?.get("content") as? String).orEmpty()
                    if (content.length > MAX_WRITE) return fail(request, "内容超过写入上限。")
                    if (target.isDirectory) return fail(request, "目标路径是目录。")
                    target.parentFile?.mkdirs()
                    if (action == "append") target.appendText(content) else target.writeText(content)
                    ok(request, "已${if (action == "append") "追加" else "写入"} ${target.relativeTo(root).invariantSeparatorsPath}（${content.length} 字符）。")
                }
                "mkdir" -> {
                    if (!target.mkdirs() && !target.isDirectory) return fail(request, "创建目录失败。")
                    ok(request, "已创建目录 ${target.relativeTo(root).invariantSeparatorsPath}。")
                }
                "delete" -> {
                    if (!target.exists()) return fail(request, "路径不存在。")
                    if (target.isDirectory && target.listFiles()?.isNotEmpty() == true) {
                        return fail(request, "目录非空，拒绝递归删除。")
                    }
                    if (!target.delete()) return fail(request, "删除失败。")
                    ok(request, "已删除 ${target.relativeTo(root).invariantSeparatorsPath}。")
                }
                else -> fail(request, "不支持的 action：$action")
            }
        } catch (e: Exception) {
            fail(request, "文件操作失败：${e.javaClass.simpleName}")
        }
    }

    private fun resolve(root: File, relative: String, mode: FileAccessMode): File? {
        val candidate = runCatching {
            if (mode == FileAccessMode.FULL && relative.startsWith("/")) {
                File(relative).canonicalFile
            } else {
                File(root, relative).canonicalFile
            }
        }.getOrNull() ?: return null
        if (mode == FileAccessMode.FULL) return candidate
        val rootCanonical = runCatching { root.canonicalFile }.getOrNull() ?: return null
        val prefix = rootCanonical.absolutePath + File.separator
        return candidate.takeIf { it.absolutePath == rootCanonical.absolutePath || it.absolutePath.startsWith(prefix) }
    }

    private fun ok(request: ToolCallRequest, content: String) = ToolExecutionResult(
        request.callId, NAME, content, taintsTurnWithLocalData = true,
    )

    private fun fail(request: ToolCallRequest, content: String) = ToolExecutionResult(
        request.callId, NAME, content, isError = true,
    )
}
