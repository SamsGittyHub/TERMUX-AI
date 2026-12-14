package dev.sami.pocketagent

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class Kind { USER, ASSISTANT, TOOL_CALL, TOOL_RESULT, INFO, ERROR }

interface AgentUi {
    fun log(kind: Kind, text: String)
    /** Blocks the worker thread until the user answers. */
    fun approve(command: String): Boolean
}

/** The agent loop: send messages -> run any tool calls -> repeat until the model answers in text. */
class Agent(private val prefs: Prefs, private val sessionFile: File, private val binDir: File) {
    var messages = JSONArray()
        private set
    @Volatile var cancelled = false

    init {
        messages = runCatching { JSONArray(sessionFile.readText()) }.getOrDefault(JSONArray())
    }

    fun reset() {
        messages = JSONArray()
        sessionFile.delete()
    }

    private fun systemPrompt(root: File): String {
        val agentsMd = File(root, "AGENTS.md").takeIf { it.isFile }?.readText()?.take(8000)
        return buildString {
            append("You are a coding agent on an Android phone. Workspace: ${root.absolutePath}. ")
            append("Shell is Android sh with toybox (ls, cat, grep, sed, find, etc.). ")
            append("Use tools to inspect and change files; prefer `edit` for small changes. ")
            append("Be brief. When done, reply with a short summary.")
            if (prefs.extraPrompt.isNotBlank()) append("\n\n").append(prefs.extraPrompt)
            if (agentsMd != null) append("\n\n# AGENTS.md\n").append(agentsMd)
        }
    }

    fun run(userText: String, ui: AgentUi) {
        cancelled = false
        val root = File(prefs.workspace).apply { mkdirs() }
        val tools = Tools(root, binDir)
        val llm = Llm(prefs.baseUrl, prefs.apiKey)
        if (prefs.model.isBlank()) { ui.log(Kind.ERROR, "No model set. Open Settings."); return }

        messages.put(JSONObject().put("role", "user").put("content", userText))

        for (step in 1..MAX_STEPS) {
            if (cancelled) { ui.log(Kind.INFO, "stopped"); break }
            val req = JSONArray().put(JSONObject().put("role", "system").put("content", systemPrompt(root)))
            for (i in 0 until messages.length()) req.put(messages.get(i))

            val msg = try {
                llm.chat(prefs.model, req, Tools.SCHEMA, prefs.temperature)
            } catch (e: Exception) {
                ui.log(Kind.ERROR, e.message ?: e.toString()); break
            }

            val content = msg.optString("content", "").takeIf { it != "null" } ?: ""
            val calls = msg.optJSONArray("tool_calls")
            val clean = JSONObject().put("role", "assistant").put("content", content)
            if (calls != null && calls.length() > 0) clean.put("tool_calls", calls)
            messages.put(clean)
            if (content.isNotBlank()) ui.log(Kind.ASSISTANT, content.trim())

            if (calls == null || calls.length() == 0) break

            for (i in 0 until calls.length()) {
                val call = calls.getJSONObject(i)
                val fn = call.getJSONObject("function")
                val name = fn.getString("name")
                val args = runCatching { JSONObject(fn.optString("arguments", "{}")) }.getOrDefault(JSONObject())
                ui.log(Kind.TOOL_CALL, describe(name, args))

                val result = if (cancelled) "error: cancelled by user"
                else if (name == "bash" && prefs.approveBash && !ui.approve(args.optString("command")))
                    "error: user denied this command"
                else tools.run(name, args)

                ui.log(Kind.TOOL_RESULT, result)
                messages.put(JSONObject()
                    .put("role", "tool")
                    .put("tool_call_id", call.optString("id", "call_$i"))
                    .put("content", result))
            }
            if (step == MAX_STEPS) ui.log(Kind.INFO, "step limit reached")
        }
        runCatching { sessionFile.writeText(messages.toString()) }
    }

    private fun describe(name: String, a: JSONObject) = when (name) {
        "bash" -> "$ ${a.optString("command")}"
        "edit" -> "edit ${a.optString("path")}"
        "write" -> "write ${a.optString("path")} (${a.optString("content").length} chars)"
        "read" -> "read ${a.optString("path")}"
        else -> "$name $a"
    }

    companion object { const val MAX_STEPS = 50 }
}
