package com.gashtiar.wergeran

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private val io = Executors.newSingleThreadExecutor()
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var src = "auto"
    private var dst = "ckb"
    private var lastOutput = ""
    private var jobId = 0

    private lateinit var input: EditText
    private lateinit var output: TextView
    private lateinit var detected: TextView
    private lateinit var outCard: View
    private lateinit var errorView: TextView
    private lateinit var progress: ProgressBar
    private lateinit var srcBtn: TextView
    private lateinit var dstBtn: TextView
    private lateinit var count: TextView

    private val prefs by lazy { getSharedPreferences("wergeran", Context.MODE_PRIVATE) }

    private val speech = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            val said = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!said.isNullOrBlank()) {
                val cur = input.text.toString()
                input.setText(if (cur.isBlank()) said else "$cur $said")
                input.setSelection(input.text.length)
                translate()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        input = findViewById(R.id.input)
        output = findViewById(R.id.output)
        detected = findViewById(R.id.detected)
        outCard = findViewById(R.id.outCard)
        errorView = findViewById(R.id.error)
        progress = findViewById(R.id.progress)
        srcBtn = findViewById(R.id.srcLang)
        dstBtn = findViewById(R.id.dstLang)
        count = findViewById(R.id.count)

        src = prefs.getString("src", "auto") ?: "auto"
        dst = prefs.getString("dst", "ckb") ?: "ckb"
        refreshLangs()

        srcBtn.setOnClickListener { pickLang(true) }
        dstBtn.setOnClickListener { pickLang(false) }
        findViewById<ImageButton>(R.id.swap).setOnClickListener { swap() }
        findViewById<View>(R.id.go).setOnClickListener { translate() }
        findViewById<ImageButton>(R.id.clear).setOnClickListener {
            input.setText(""); outCard.visibility = View.GONE; errorView.visibility = View.GONE
        }
        findViewById<ImageButton>(R.id.paste).setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val t = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
            if (t.isNullOrBlank()) toast("هیچ شتێک کۆپی نەکراوە") else { input.setText(t); translate() }
        }
        findViewById<ImageButton>(R.id.mic).setOnClickListener { listen() }
        findViewById<ImageButton>(R.id.copy).setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("translation", lastOutput))
            toast("کۆپی کرا")
        }
        findViewById<ImageButton>(R.id.speak).setOnClickListener { speak() }
        findViewById<ImageButton>(R.id.share).setOnClickListener {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"; putExtra(Intent.EXTRA_TEXT, lastOutput)
            }, "ناردن"))
        }
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { count.text = if (s.isNullOrEmpty()) "" else "${s.length}" }
        })

        tts = TextToSpeech(this) { ttsReady = it == TextToSpeech.SUCCESS }
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        val t = when (i?.action) {
            Intent.ACTION_SEND -> i.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_PROCESS_TEXT -> i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            else -> null
        }
        if (!t.isNullOrBlank()) { input.setText(t); translate() }
    }

    private fun refreshLangs() {
        srcBtn.text = Langs.byCode(src)?.name ?: src
        dstBtn.text = Langs.byCode(dst)?.name ?: dst
        prefs.edit().putString("src", src).putString("dst", dst).apply()
    }

    private fun swap() {
        if (src == "auto") { toast("سەرەتا زمانی دەقەکە هەڵبژێرە"); return }
        val s = src; src = dst; dst = s
        if (lastOutput.isNotBlank() && outCard.visibility == View.VISIBLE) input.setText(lastOutput)
        refreshLangs()
        if (input.text.isNotBlank()) translate()
    }

    private fun pickLang(isSource: Boolean) {
        val list = if (isSource) listOf(Langs.AUTO) + Langs.ALL else Langs.ALL
        val pad = (16 * resources.displayMetrics.density).toInt()
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad / 2, pad, 0) }
        val search = EditText(this).apply { hint = "گەڕان… (Search)"; setSingleLine() }
        val lv = ListView(this)
        var shown = list
        val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, shown.map { it.name }.toMutableList())
        lv.adapter = adapter
        box.addView(search)
        box.addView(lv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (420 * resources.displayMetrics.density).toInt()))

        val dlg = AlertDialog.Builder(this)
            .setTitle(if (isSource) "زمانی دەقەکە" else "وەرگێڕان بۆ")
            .setView(box)
            .setNegativeButton("داخستن", null)
            .create()

        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val q = s.toString().trim().lowercase(Locale.ROOT)
                shown = if (q.isEmpty()) list else list.filter { it.name.lowercase(Locale.ROOT).contains(q) || it.code.lowercase(Locale.ROOT) == q }
                adapter.clear(); adapter.addAll(shown.map { it.name }); adapter.notifyDataSetChanged()
            }
        })
        lv.setOnItemClickListener { _, _, pos, _ ->
            val l = shown[pos]
            if (isSource) src = l.code else dst = l.code
            refreshLangs()
            dlg.dismiss()
            if (input.text.isNotBlank()) translate()
        }
        dlg.show()
    }

    private fun translate() {
        val text = input.text.toString()
        if (text.isBlank()) { toast("دەقێک بنووسە"); return }
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(input.windowToken, 0)
        errorView.visibility = View.GONE
        progress.visibility = View.VISIBLE
        val id = ++jobId
        val from = src; val to = dst
        io.execute {
            try {
                val r = Translator.translate(text, from, to)
                runOnUiThread {
                    if (id != jobId) return@runOnUiThread
                    progress.visibility = View.GONE
                    lastOutput = r.text
                    output.text = r.text
                    output.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
                    detected.text = if (from == "auto" && r.detected != null)
                        "زمانی ناسراو: " + (Langs.byCode(r.detected)?.name ?: r.detected) + "  →  " + (Langs.byCode(to)?.name ?: to)
                    else (Langs.byCode(to)?.name ?: to)
                    outCard.visibility = View.VISIBLE
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (id != jobId) return@runOnUiThread
                    progress.visibility = View.GONE
                    errorView.text = "وەرگێڕان سەرکەوتوو نەبوو. ئینتەرنێتەکەت بپشکنە و دووبارە هەوڵ بدەرەوە."
                    errorView.visibility = View.VISIBLE
                }
            }
        }
    }

    private fun listen() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            if (src != "auto") putExtra(RecognizerIntent.EXTRA_LANGUAGE, Langs.localeTag(src))
            putExtra(RecognizerIntent.EXTRA_PROMPT, "قسە بکە…")
        }
        try { speech.launch(i) } catch (e: ActivityNotFoundException) { toast("ناسینەوەی دەنگ لەم مۆبایلەدا نییە") }
    }

    private fun speak() {
        val t = tts
        if (t == null || !ttsReady || lastOutput.isBlank()) { toast("خوێندنەوەی دەنگ ئامادە نییە"); return }
        val res = t.setLanguage(Locale.forLanguageTag(Langs.localeTag(dst)))
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            toast("دەنگ بۆ ئەم زمانە لە مۆبایلەکەتدا نییە")
            return
        }
        t.speak(lastOutput, TextToSpeech.QUEUE_FLUSH, null, "out")
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    override fun onDestroy() {
        tts?.shutdown()
        io.shutdownNow()
        super.onDestroy()
    }
}
