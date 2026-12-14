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

class MainActivity : AppCompatActivity() {

    private lateinit var status: TextView
    private var pendingEnable = false

    private val notifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { askCapture() }

    private val capture =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
            if (r.resultCode == Activity.RESULT_OK && r.data != null) {
                val i = Intent(this, TranslateService::class.java)
                    .putExtra(TranslateService.EXTRA_CODE, r.resultCode)
                    .putExtra(TranslateService.EXTRA_DATA, r.data)
                ContextCompat.startForegroundService(this, i)
                status.postDelayed({ refresh() }, 400)
                Toast.makeText(this, "چالاک کرا ✓ ئێستا ڤیدیۆکەت بکەرەوە و سەبتایتڵ (CC) هەڵبکە", Toast.LENGTH_LONG).show()
                moveTaskToBack(true)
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

        val regionLabel = findViewById<TextView>(R.id.regionLabel)
        val regionBar = findViewById<SeekBar>(R.id.regionBar)
        fun applyRegion(v: Int) {
            regionLabel.text = if (v >= 100) "ناوچەی خوێندنەوە: هەموو شاشە"
            else "ناوچەی خوێندنەوە: $v٪ ی خوارەوەی شاشە"
        }
        regionBar.progress = Prefs.region(this) - 20
        applyRegion(Prefs.region(this))
        regionBar.setOnSeekBarChangeListener(simpleListener { p ->
            Prefs.setRegion(this, p + 20)
            applyRegion(p + 20)
        })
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

    override fun onResume() {
        super.onResume()
        refresh()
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
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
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
