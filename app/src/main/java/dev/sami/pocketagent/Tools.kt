package dev.sami.pocketagent

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/** The whole toolset: read, write, edit, bash. Bash covers everything else. */
class Tools(private val root: File, private val binDir: File) {

    fun resolve(path: String): File {
        val f = File(path)
        return if (f.isAbsolute) f else File(root, path)
    }

    fun run(name: String, args: JSONObject): String = try {
        when (name) {
            "read" -> read(args.getString("path"), args.optInt("offset", 1), args.optInt("limit", 400))
            "write" -> write(args.getString("path"), args.getString("content"))
            "edit" -> edit(args.getString("path"), args.getString("old"), args.getString("new"))
            "bash" -> bash(args.getString("command"), args.optInt("timeout", 120))
            else -> "error: unknown tool $name"
        }
    } catch (e: Exception) {
        "error: ${e.message}"
    }

    private fun read(path: String, offset: Int, limit: Int): String {
        val f = resolve(path)
        if (!f.exists()) return "error: not found: $path"
        if (f.isDirectory) return f.list()?.sorted()?.joinToString("\n") ?: ""
        val lines = f.readLines()
        val start = (offset - 1).coerceAtLeast(0)
        val end = (start + limit).coerceAtMost(lines.size)
        val body = (start until end).joinToString("\n") { "${it + 1}\t${lines[it]}" }
        val more = if (end < lines.size) "\n... (${lines.size - end} more lines, use offset=${end + 1})" else ""
        return clip(body + more)
    }

    private fun write(path: String, content: String): String {
        val f = resolve(path)
        f.parentFile?.mkdirs()
        f.writeText(content)
        return "wrote ${content.length} chars to $path"
    }

    private fun edit(path: String, old: String, new: String): String {
        val f = resolve(path)
        if (!f.exists()) return "error: not found: $path"
        val text = f.readText()
        val count = text.split(old).size - 1
        if (count == 0) return "error: `old` text not found in $path"
        if (count > 1) return "error: `old` matches $count times; include more context to make it unique"
        f.writeText(text.replace(old, new))
        return "edited $path"
    }

    fun bash(command: String, timeoutSec: Int = 120): String {
        root.mkdirs()
        val pb = ProcessBuilder("/system/bin/sh", "-c", command)
            .directory(root)
            .redirectErrorStream(true)
        pb.environment().apply {
            put("HOME", root.absolutePath)
            put("PATH", "${binDir.absolutePath}:/system/bin:/system/xbin")
            put("TERM", "dumb")
        }
        val p = pb.start()
        val out = StringBuilder()
        val reader = Thread {
            p.inputStream.bufferedReader().use { r ->
                val buf = CharArray(4096)
                while (true) {
                    val n = r.read(buf); if (n < 0) break
                    synchronized(out) { if (out.length < 200_000) out.append(buf, 0, n) }
                }
            }
        }.apply { start() }
        val done = p.waitFor(timeoutSec.toLong(), TimeUnit.SECONDS)
        if (!done) p.destroyForcibly()
        reader.join(2000)
        val code = if (done) p.exitValue() else -1
        val text = synchronized(out) { out.toString() }
        return clip(text.ifEmpty { "(no output)" }) + if (done) "\n[exit $code]" else "\n[timed out after ${timeoutSec}s]"
    }

    private fun clip(s: String, max: Int = 16_000): String =
        if (s.length <= max) s else s.take(max / 2) + "\n...[${s.length - max} chars cut]...\n" + s.takeLast(max / 2)

    companion object {
        private fun fn(name: String, desc: String, props: JSONObject, required: List<String>) = JSONObject()
            .put("type", "function")
            .put("function", JSONObject()
                .put("name", name)
                .put("description", desc)
                .put("parameters", JSONObject()
                    .put("type", "object")
                    .put("properties", props)
                    .put("required", JSONArray(required))))

        private fun p(type: String, desc: String) = JSONObject().put("type", type).put("description", desc)

        val SCHEMA: JSONArray = JSONArray()
            .put(fn("read", "Read a file (numbered lines) or list a directory.",
                JSONObject().put("path", p("string", "file or dir path"))
                    .put("offset", p("integer", "first line, 1-based"))
                    .put("limit", p("integer", "max lines")), listOf("path")))
            .put(fn("write", "Create or overwrite a file.",
                JSONObject().put("path", p("string", "file path"))
                    .put("content", p("string", "full file content")), listOf("path", "content")))
            .put(fn("edit", "Replace one exact, unique occurrence of `old` with `new` in a file.",
                JSONObject().put("path", p("string", "file path"))
                    .put("old", p("string", "exact text to replace"))
                    .put("new", p("string", "replacement")), listOf("path", "old", "new")))
            .put(fn("bash", "Run a shell command in the workspace (Android sh + toybox).",
                JSONObject().put("command", p("string", "command"))
                    .put("timeout", p("integer", "seconds, default 120")), listOf("command")))
    }
}
