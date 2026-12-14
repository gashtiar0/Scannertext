package com.gashtiar.subtrans

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.View
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch

class MainActivity : AppCompatActivity() {

    private lateinit var status: TextView
    private var pendingEnable = false

    private var askedPermissions = false

    private val permissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { askCapture() }

    private fun granted(p: String) =
        ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private val capture =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
            if (r.resultCode == Activity.RESULT_OK && r.data != null) {
                val i = Intent(this, TranslateService::class.java)
                    .putExtra(TranslateService.EXTRA_CODE, r.resultCode)
                    .putExtra(TranslateService.EXTRA_DATA, r.data)
                ContextCompat.startForegroundService(this, i)
                status.postDelayed({ refresh() }, 400)
                Toast.makeText(this, "چالاک کرا ✓ ئێستا ڤیدیۆکەت بکەرەوە و سەبتایتڵ (CC) هەڵبکە", Toast.LENGTH_LONG).show()
                // let the service start while we are still in the foreground (needed for audio on Android 14+)
                status.postDelayed({ moveTaskToBack(true) }, 1200)
            } else {
                Toast.makeText(this, "پێویستە ڕێگە بە خوێندنەوەی شاشە بدەیت", Toast.LENGTH_LONG).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        status = findViewById(R.id.status)

        findViewById<MaterialButton>(R.id.btnEnable).setOnClickListener { onEnable() }
        findViewById<MaterialButton>(R.id.btnDisable).setOnClickListener {
            TranslateService.stop(this)
            status.postDelayed({ refresh() }, 200)
            Toast.makeText(this, "ناچالاک کرا", Toast.LENGTH_SHORT).show()
        }

        val btnFrom = findViewById<MaterialButton>(R.id.btnFrom)
        val btnTo = findViewById<MaterialButton>(R.id.btnTo)
        fun showLangs() {
            btnFrom.text = Languages.find(Prefs.src(this)).ku
            btnTo.text = Languages.find(Prefs.dst(this)).ku
        }
        showLangs()
        btnFrom.setOnClickListener {
            pickLanguage("زمانی سەبتایتڵ هەڵبژێرە", Languages.sources) {
                Prefs.setSrc(this, it.code)
                showLangs()
            }
        }
        btnTo.setOnClickListener {
            pickLanguage("وەرگێڕان بۆ چ زمانێک؟", Languages.targets) {
                Prefs.setDst(this, it.code)
                showLangs()
            }
        }
        findViewById<View>(R.id.btnSwap).setOnClickListener {
            val src = Prefs.src(this)
            val dst = Prefs.dst(this)
            if (src == Lang.AUTO_CODE) {
                Toast.makeText(this, "سەرەتا زمانی سەبتایتڵ دیاری بکە (نەک خۆکار)", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            Prefs.setSrc(this, dst)
            Prefs.setDst(this, src)
            showLangs()
        }

        val sizeLabel = findViewById<TextView>(R.id.sizeLabel)
        val sample = findViewById<TextView>(R.id.sample)
        val sizeBar = findViewById<SeekBar>(R.id.sizeBar)
        fun applySize(v: Int) {
            sizeLabel.text = "قەبارەی نووسینی وەرگێڕان: $v"
            sample.setTextSize(TypedValue.COMPLEX_UNIT_SP, v.toFloat())
        }
        sizeBar.progress = Prefs.textSize(this) - 14
        applySize(Prefs.textSize(this))
        sizeBar.setOnSeekBarChangeListener(simpleListener { p ->
            Prefs.setTextSize(this, p + 14)
            applySize(p + 14)
        })

        findViewById<MaterialButton>(R.id.btnRegion).setOnClickListener {
            if (!TranslateService.running) {
                Toast.makeText(this, "سەرەتا چالاکی بکە، پاشان پەنجە لەسەر دوگمە بازنەییەکە ڕابگرە", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            startService(Intent(this, TranslateService::class.java).setAction(TranslateService.ACTION_EDIT_REGION))
            moveTaskToBack(true)
        }
        findViewById<MaterialSwitch>(R.id.swCaptions).apply {
            isChecked = Prefs.captionsOnly(this@MainActivity)
            setOnCheckedChangeListener { _, v -> Prefs.setCaptionsOnly(this@MainActivity, v) }
        }
        findViewById<MaterialSwitch>(R.id.swListen).apply {
            isChecked = Prefs.listen(this@MainActivity) && Build.VERSION.SDK_INT >= 33
            isEnabled = Build.VERSION.SDK_INT >= 33
            setOnCheckedChangeListener { _, v -> Prefs.setListen(this@MainActivity, v) }
        }

        val apiKey = findViewById<EditText>(R.id.apiKey)
        val keyStatus = findViewById<TextView>(R.id.keyStatus)
        fun showKeyStatus() {
            keyStatus.text = if (Prefs.apiKey(this).isEmpty()) "ئێستا: وەرگێڕی Google"
            else if (Translator.engineOf(Prefs.apiKey(this)) == "gemini") "ئێستا: ✨ Gemini AI (کلیل پاشەکەوت کراوە)"
            else if (Translator.engineOf(Prefs.apiKey(this)) == "groq") "ئێستا: ⚡ Groq AI (کلیل پاشەکەوت کراوە)"
            else "ئێستا: ✨ Claude AI (کلیل پاشەکەوت کراوە)"
        }
        apiKey.setText(Prefs.apiKey(this))
        showKeyStatus()
        findViewById<MaterialButton>(R.id.btnSaveKey).setOnClickListener {
            val k = apiKey.text.toString().replace(Regex("\\s"), "")
            if (k.isNotEmpty() && Translator.engineOf(k) == null) {
                Toast.makeText(this, "کلیلەکە دروست نییە: کلیلی Gemini بە AIza دەست پێدەکات، هی Claude بە sk-ant-", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            Prefs.setApiKey(this, k)
            showKeyStatus()
            if (k.isEmpty()) {
                Toast.makeText(this, "کلیل سڕایەوە، وەرگێڕی Google بەکاردێت", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            keyStatus.text = "خەریکی تاقیکردنەوەی کلیلە..."
            Thread {
                val r = Translator.translateAI(k, "Good morning, my friend. How are you today?", "English", "Kurdish Sorani")
                runOnUiThread {
                    if (r != null && r != Translator.OTHER_LANGUAGE) {
                        keyStatus.text = "✓ کلیل کار دەکات: $r"
                    } else {
                        val err = Translator.lastClaudeError ?: ""
                        val hint = when {
                            err.contains("API_KEY_INVALID") || err.contains("API key not valid") -> "کلیلەکە هەڵەیە یان سڕاوەتەوە. کلیلێکی نوێ دروست بکە."
                            err.contains("HTTP 401") || err.contains("UNAUTHENTICATED") -> "کلیلەکە ڕەتکرایەوە. لە AI Studio کلیلێکی نوێ دروست بکە و دووبارە تاقی بکەرەوە."
                            err.contains("HTTP 403") || err.contains("PERMISSION_DENIED") -> "Gemini API بۆ ئەم پرۆژەیە چالاک نییە."
                            err.contains("HTTP 429") || err.contains("RESOURCE_EXHAUSTED") -> "سنووری بێبەرامبەر تەواو بووە یان زۆر خێرا داواکراوە. کەمێک چاوەڕێ بکە."
                            err.contains("ئینتەرنێت") -> "ئینتەرنێت نییە یان سێرڤەرەکە نەگەیشت."
                            else -> ""
                        }
                        keyStatus.text = "✗ کلیل کار ناکات. $hint\n\nوردەکاری (کۆپی بکە و بینێرە): $err"
                        keyStatus.setTextIsSelectable(true)
                    }
                }
            }.start()
        }
    }

    /** Searchable list dialog for ~130 languages. */
    private fun pickLanguage(title: String, list: List<Lang>, onPick: (Lang) -> Unit) {
        val d = resources.displayMetrics.density
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * d).toInt(), (8 * d).toInt(), (20 * d).toInt(), 0)
        }
        val search = EditText(this).apply {
            hint = "🔍 گەڕان... (کوردی یان English)"
            setSingleLine()
        }
        var shown = list
        val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, shown.map { it.display }.toMutableList())
        val listView = ListView(this).apply { this.adapter = adapter }
        box.addView(search)
        box.addView(listView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (420 * d).toInt()))
        val dialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setView(box)
            .setNegativeButton("داخستن", null)
            .create()
        search.doAfterTextChanged { q ->
            shown = list.filter { it.matches(q?.toString() ?: "") }
            adapter.clear()
            adapter.addAll(shown.map { it.display })
        }
        listView.setOnItemClickListener { _, _, pos, _ ->
            onPick(shown[pos])
            dialog.dismiss()
        }
        dialog.show()
    }

    private fun simpleListener(onChange: (Int) -> Unit) = object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
            if (fromUser) onChange(p)
        }
        override fun onStartTrackingTouch(s: SeekBar?) {}
        override fun onStopTrackingTouch(s: SeekBar?) {}
    }

    private fun showLastCrash() {
        val f = java.io.File(filesDir, "crash.txt")
        if (!f.exists()) return
        val report = runCatching { f.readText() }.getOrDefault("")
        f.delete()
        if (report.isBlank()) return
        val tv = TextView(this).apply {
            text = report
            textSize = 11f
            setTextIsSelectable(true)
            setPadding(40, 20, 40, 20)
        }
        AlertDialog.Builder(this)
            .setTitle("⚠️ ئەپەکە پێشتر داخرا")
            .setMessage("ئەم ڕاپۆرتە کۆپی بکە و بینێرە بۆ چاککردنی کێشەکە:")
            .setView(android.widget.ScrollView(this).apply { addView(tv) })
            .setPositiveButton("کۆپی") { _, _ ->
                val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("crash", report))
                Toast.makeText(this, "کۆپی کرا ✓", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("داخستن", null)
            .show()
    }

    override fun onResume() {
        super.onResume()
        refresh()
        showLastCrash()
        if (pendingEnable) {
            pendingEnable = false
            if (Settings.canDrawOverlays(this)) onEnable()
            else Toast.makeText(this, "پێویستە ڕێگە بدەیت بە نیشاندان لەسەر ئەپەکانی تر", Toast.LENGTH_LONG).show()
        }
    }

    private fun onEnable() {
        if (TranslateService.running) {
            Toast.makeText(this, "پێشتر چالاکە ✓", Toast.LENGTH_SHORT).show()
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "ڕێگە بدە بە «نیشاندان لەسەر ئەپەکانی تر» بۆ وەرگێڕی شاشە", Toast.LENGTH_LONG).show()
            pendingEnable = true
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        val needed = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 33) {
            if (!granted(Manifest.permission.POST_NOTIFICATIONS)) needed += Manifest.permission.POST_NOTIFICATIONS
            if (Prefs.listen(this) && !granted(Manifest.permission.RECORD_AUDIO)) needed += Manifest.permission.RECORD_AUDIO
        }
        if (needed.isNotEmpty() && !askedPermissions) {
            askedPermissions = true
            permissions.launch(needed.toTypedArray())
            return
        }
        askCapture()
    }

    private fun askCapture() {
        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        capture.launch(mpm.createScreenCaptureIntent())
    }

    private fun refresh() {
        if (TranslateService.running) {
            status.text = "● چالاکە"
            status.setTextColor(ContextCompat.getColor(this, R.color.green))
            status.setBackgroundResource(R.drawable.status_on)
        } else {
            status.text = "● ناچالاکە"
            status.setTextColor(ContextCompat.getColor(this, R.color.muted))
            status.setBackgroundResource(R.drawable.status_off)
        }
    }
}
