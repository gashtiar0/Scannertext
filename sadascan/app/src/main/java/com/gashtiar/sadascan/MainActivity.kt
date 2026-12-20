package com.gashtiar.sadascan

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var status: TextView
    private var waitingOverlay = false

    private val perms = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        startBubble()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val d = { v: Int -> Ui.dp(this, v) }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(d(22), d(36), d(22), d(28))
        }
        fun gap(h: Int) = col.addView(android.view.View(this), LinearLayout.LayoutParams(1, d(h)))
        val full = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)

        col.addView(TextView(this).apply {
            text = "سکانی سادە"
            textSize = 30f
            setTextColor(Ui.TEXT)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        col.addView(TextView(this).apply {
            text = "نووسین و بارکۆد و QR سکان دەکات. دوو دوگمە لەسەر شاشە دەردەکەون:"
            textSize = 16f
            setTextColor(Ui.MUTED)
        })
        gap(14)
        col.addView(TextView(this).apply {
            text = "⚡  دوگمەی سەوز: سکانی خۆکار. هەر شتێک بێتە بەردەم کامێرا، خۆی سکانی دەکات.\n\n◉  دوگمەی سپی: سکانی دەستی. تا دوگمەی سکان دانەگریت، هیچ سکان ناکات."
            textSize = 16f
            setTextColor(Ui.TEXT)
            background = Ui.round(Ui.CARD, 16, this@MainActivity)
            setPadding(d(16), d(16), d(16), d(16))
        }, full)
        gap(20)
        status = TextView(this).apply { textSize = 15f; gravity = Gravity.CENTER }
        col.addView(status, full)
        gap(12)
        col.addView(Ui.button(this, "▶  دەستپێکردن", Ui.GREEN).apply { setOnClickListener { onStartClick() } }, full)
        gap(10)
        col.addView(Ui.button(this, "■  وەستاندن", Ui.CARD, Ui.TEXT).apply {
            setOnClickListener {
                stopService(Intent(this@MainActivity, BubbleService::class.java))
                status.postDelayed({ refresh() }, 200)
            }
        }, full)
        gap(24)
        col.addView(TextView(this).apply {
            text = "یان ڕاستەوخۆ لێرەوە بیکەرەوە:"
            textSize = 14f
            setTextColor(Ui.MUTED)
        })
        gap(8)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(Ui.button(this, "⚡ خۆکار", Ui.CARD, Ui.GREEN).apply {
            setOnClickListener { ScanActivity.open(this@MainActivity, true) }
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = d(8) })
        row.addView(Ui.button(this, "◉ دەستی", Ui.CARD, Ui.TEXT).apply {
            setOnClickListener { ScanActivity.open(this@MainActivity, false) }
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        col.addView(row, full)
        gap(18)
        col.addView(TextView(this).apply {
            text = "ئەگەر کرتە لە دوگمەکان دەکەیت و هیچ ناکرێتەوە (زۆرجار لە Xiaomi و Oppo): لە ڕێکخستنی ئەپەکە ڕێگە بدە بە «کردنەوەی پەنجەرە لە پاشبنەما»."
            textSize = 13f
            setTextColor(Ui.MUTED)
            setOnClickListener { openAppSettings() }
        })
        File(filesDir, "crash.txt").takeIf { it.exists() }?.let { f ->
            gap(12)
            col.addView(TextView(this).apply {
                text = "⚠ هەڵەی پێشوو (کۆپی بکە و بینێرە):\n" + f.readText()
                textSize = 11f
                setTextColor(Ui.RED)
                setTextIsSelectable(true)
            })
            f.delete()
        }
        setContentView(ScrollView(this).apply { addView(col) })
    }

    override fun onResume() {
        super.onResume()
        if (waitingOverlay && Settings.canDrawOverlays(this)) {
            waitingOverlay = false
            askPermsThenStart()
        }
        refresh()
    }

    private fun refresh() {
        val on = BubbleService.running
        status.text = if (on) "● چالاکە. دوگمەکان لەسەر شاشەن" else "○ ناچالاکە"
        status.setTextColor(if (on) Ui.GREEN else Ui.MUTED)
    }

    private fun onStartClick() {
        if (!Settings.canDrawOverlays(this)) {
            waitingOverlay = true
            Toast.makeText(this, "ڕێگە بدە «سکانی سادە» لەسەر ئەپەکانی تر دەربکەوێت", Toast.LENGTH_LONG).show()
            runCatching {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }.onFailure { openAppSettings() }
            return
        }
        askPermsThenStart()
    }

    private fun askPermsThenStart() {
        val list = mutableListOf(Manifest.permission.CAMERA)
        if (Build.VERSION.SDK_INT >= 33) list += Manifest.permission.POST_NOTIFICATIONS
        perms.launch(list.toTypedArray())
    }

    private fun startBubble() {
        runCatching {
            androidx.core.content.ContextCompat.startForegroundService(this, Intent(this, BubbleService::class.java))
        }.onFailure { Toast.makeText(this, "نەکرایەوە: ${it.message}", Toast.LENGTH_LONG).show() }
        status.postDelayed({ refresh() }, 300)
        Toast.makeText(this, "دوگمەکان لەسەر شاشە دەرکەوتن ✓", Toast.LENGTH_SHORT).show()
        moveTaskToBack(true)
    }

    private fun openAppSettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
    }
}
