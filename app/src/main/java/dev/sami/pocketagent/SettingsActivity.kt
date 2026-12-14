package dev.sami.pocketagent

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class SettingsActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var baseUrl: EditText
    private lateinit var apiKey: EditText
    private lateinit var model: EditText
    private lateinit var workspace: EditText
    private lateinit var temp: EditText
    private lateinit var extra: EditText
    private lateinit var approve: CheckBox

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            setBackgroundColor(Color.parseColor("#0E0E12"))
        }
        fun label(t: String) = col.addView(TextView(this).apply {
            text = t; setTextColor(Color.parseColor("#B39DFF")); textSize = 12f; setPadding(0, dp(12), 0, 0)
        })
        fun field(value: String, hint: String, type: Int = InputType.TYPE_CLASS_TEXT) = EditText(this).apply {
            setText(value); this.hint = hint; inputType = type
            setTextColor(Color.WHITE); setHintTextColor(Color.GRAY); typeface = Typeface.MONOSPACE; textSize = 14f
        }.also { col.addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }
        fun button(t: String, onClick: () -> Unit) = col.addView(Button(this).apply { text = t; setOnClickListener { onClick() } })

        label("Base URL (OpenAI-compatible, ends in /v1)")
        baseUrl = field(prefs.baseUrl, "http://100.x.x.x:8000/v1", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        label("API key (stored encrypted; blank if your server has none)")
        apiKey = field(prefs.apiKey, "sk-…", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        label("Model")
        model = field(prefs.model, "e.g. Qwen/Qwen3-Coder-30B-A3B-Instruct")
        button("Fetch models from server") { fetchModels() }
        label("Workspace folder")
        workspace = field(prefs.workspace, "/sdcard/Projects")
        button("Grant storage access (for /sdcard)") {
            requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE), 1)
        }
        label("Temperature")
        temp = field(prefs.temperature.toString(), "0.2", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        label("Extra system prompt (optional)")
        extra = field(prefs.extraPrompt, "house rules for the agent", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE)
        approve = CheckBox(this).apply {
            text = "Ask before running shell commands"; isChecked = prefs.approveBash; setTextColor(Color.WHITE)
        }
        col.addView(approve)
        button("Save") { save(); finish() }

        setContentView(ScrollView(this).apply { addView(col); setBackgroundColor(Color.parseColor("#0E0E12")) })
    }

    private fun save() {
        prefs.baseUrl = baseUrl.text.toString()
        prefs.apiKey = apiKey.text.toString()
        prefs.model = model.text.toString()
        prefs.workspace = workspace.text.toString()
        prefs.temperature = temp.text.toString().toFloatOrNull() ?: 0.2f
        prefs.extraPrompt = extra.text.toString()
        prefs.approveBash = approve.isChecked
    }

    private fun fetchModels() {
        val url = baseUrl.text.toString().trim().trimEnd('/')
        val key = apiKey.text.toString().trim()
        Thread {
            val result = runCatching { Llm(url, key).listModels() }
            runOnUiThread {
                result.onSuccess { list ->
                    if (list.isEmpty()) toast("Server returned no models")
                    else AlertDialog.Builder(this).setTitle("Pick a model")
                        .setItems(list.toTypedArray()) { _, i -> model.setText(list[i]) }.show()
                }.onFailure { toast("Failed: ${it.message}") }
            }
        }.start()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}
