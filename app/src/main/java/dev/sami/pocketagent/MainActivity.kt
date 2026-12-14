package dev.sami.pocketagent

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.PowerManager
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.util.concurrent.CountDownLatch

class MainActivity : Activity(), AgentUi {
    private lateinit var prefs: Prefs
    private lateinit var agent: Agent
    private lateinit var logView: TextView
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var sendBtn: Button
    private lateinit var modelLabel: TextView
    private val log = SpannableStringBuilder()
    @Volatile private var busy = false

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        val bin = File(filesDir, "bin").apply { mkdirs() }
        agent = Agent(prefs, File(filesDir, "session.json"), bin)
        setContentView(buildUi())
        log(Kind.INFO, "Pocket Agent. Type a task, or start with ! to run a shell command.")
        if (agent.messages.length() > 0) log(Kind.INFO, "Resumed session (${agent.messages.length()} messages). Tap New to clear.")
    }

    override fun onResume() {
        super.onResume()
        modelLabel.text = prefs.model.ifBlank { "no model — open Settings" }
    }

    private fun buildUi(): View {
        val bg = Color.parseColor("#0E0E12")
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }

        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        modelLabel = TextView(this).apply {
            setTextColor(Color.parseColor("#B39DFF")); textSize = 13f; typeface = Typeface.MONOSPACE
            maxLines = 1
        }
        bar.addView(modelLabel, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        bar.addView(smallButton("New") { confirmNew() })
        bar.addView(smallButton("Settings") { startActivity(Intent(this, SettingsActivity::class.java)) })
        root.addView(bar)

        logView = TextView(this).apply {
            setTextColor(Color.parseColor("#E6E6E6")); textSize = 13f; typeface = Typeface.MONOSPACE
            setTextIsSelectable(true); setPadding(dp(4), dp(8), dp(4), dp(8))
        }
        scroll = ScrollView(this).apply { addView(logView) }
        root.addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM }
        input = EditText(this).apply {
            hint = "Ask the agent…  (!cmd = shell)"
            setTextColor(Color.WHITE); setHintTextColor(Color.GRAY); typeface = Typeface.MONOSPACE
            textSize = 14f; maxLines = 6
            imeOptions = EditorInfo.IME_ACTION_SEND
            setOnEditorActionListener { _, id, ev ->
                if (id == EditorInfo.IME_ACTION_SEND || ev?.keyCode == KeyEvent.KEYCODE_ENTER) { onSend(); true } else false
            }
        }
        row.addView(input, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        sendBtn = Button(this).apply { text = "Send"; setOnClickListener { onSend() } }
        row.addView(sendBtn)
        root.addView(row)
        return root
    }

    private fun smallButton(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label; textSize = 12f; setOnClickListener { onClick() }
    }

    private fun confirmNew() {
        if (busy) return
        AlertDialog.Builder(this).setMessage("Start a new session? Current conversation is cleared.")
            .setPositiveButton("New") { _, _ -> agent.reset(); log.clear(); logView.text = ""; log(Kind.INFO, "New session.") }
            .setNegativeButton("Cancel", null).show()
    }

    private fun onSend() {
        if (busy) { agent.cancelled = true; log(Kind.INFO, "stopping…"); return }
        val text = input.text.toString().trim()
        if (text.isEmpty()) return
        input.setText("")
        setBusy(true)

        val wl = (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "pocketagent:run").apply { acquire(60 * 60 * 1000L) }

        Thread {
            try {
                if (text.startsWith("!")) {
                    val cmd = text.drop(1).trim()
                    log(Kind.TOOL_CALL, "$ $cmd")
                    val tools = Tools(File(prefs.workspace), File(filesDir, "bin"))
                    log(Kind.TOOL_RESULT, tools.bash(cmd), clipDisplay = false)
                } else {
                    log(Kind.USER, text)
                    agent.run(text, this)
                }
            } catch (e: Exception) {
                log(Kind.ERROR, e.toString())
            } finally {
                if (wl.isHeld) wl.release()
                runOnUiThread { setBusy(false) }
            }
        }.start()
    }

    private fun setBusy(b: Boolean) {
        busy = b
        sendBtn.text = if (b) "Stop" else "Send"
    }

    override fun log(kind: Kind, text: String) = log(kind, text, true)

    private fun log(kind: Kind, text: String, clipDisplay: Boolean) {
        val (prefix, color) = when (kind) {
            Kind.USER -> "› " to "#7FDBFF"
            Kind.ASSISTANT -> "" to "#F2F2F2"
            Kind.TOOL_CALL -> "⚙ " to "#FFD166"
            Kind.TOOL_RESULT -> "" to "#8A8A99"
            Kind.INFO -> "· " to "#B39DFF"
            Kind.ERROR -> "✗ " to "#FF6B6B"
        }
        val shown = if (clipDisplay && kind == Kind.TOOL_RESULT && text.length > 1500)
            text.take(1200) + "\n… (${text.length - 1200} more chars sent to model)" else text
        runOnUiThread {
            val start = log.length
            log.append(prefix).append(shown).append("\n\n")
            log.setSpan(ForegroundColorSpan(Color.parseColor(color)), start, log.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (log.length > 300_000) log.delete(0, log.length - 200_000)
            logView.text = log
            scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        }
    }

    override fun approve(command: String): Boolean {
        val latch = CountDownLatch(1)
        var ok = false
        runOnUiThread {
            AlertDialog.Builder(this)
                .setTitle("Run command?")
                .setMessage(command)
                .setCancelable(false)
                .setPositiveButton("Run") { _, _ -> ok = true; latch.countDown() }
                .setNegativeButton("Deny") { _, _ -> latch.countDown() }
                .show()
        }
        latch.await()
        return ok
    }
}
