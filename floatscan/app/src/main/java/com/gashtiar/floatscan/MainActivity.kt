package com.gashtiar.floatscan

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton

class MainActivity : AppCompatActivity() {

    private lateinit var status: TextView
    private var pendingEnable = false

    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            // Camera can also be granted later from the scanner itself.
            enableNow()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        status = findViewById(R.id.status)
        findViewById<MaterialButton>(R.id.btnEnable).setOnClickListener { onEnable() }
        findViewById<MaterialButton>(R.id.btnDisable).setOnClickListener {
            BubbleService.stop(this)
            status.postDelayed({ refresh() }, 150)
            Toast.makeText(this, "ناچالاک کرا", Toast.LENGTH_SHORT).show()
        }
        addHelpButton()
        showLastCrash()
    }

    /** Xiaomi / Oppo / Vivo / realme block opening pages from a floating bubble until this is allowed. */
    private fun addHelpButton() {
        val enable = findViewById<MaterialButton>(R.id.btnEnable)
        val parent = enable.parent as? android.view.ViewGroup ?: return
        val b = MaterialButton(this).apply {
            text = "🔓 ڕێگەدان بە کردنەوە لە پاشبنەما"
            isAllCaps = false
            setOnClickListener { openPermissionScreen() }
        }
        parent.addView(b, parent.indexOfChild(findViewById(R.id.btnDisable)) + 1)
        parent.addView(TextView(this).apply {
            text = "ئەگەر کرتە لە بڵقەکە دەکەیت و هیچ ناکرێتەوە، ئەم دوگمەیە دابگرە و لە «ڕێگەپێدانەکانی تر» ئەمانە چالاک بکە: «پیشاندانی پەنجەرە لە کاتی کارکردن لە پاشبنەما» و «پیشاندان لەسەر ئەپەکانی تر»."
            textSize = 13f; setPadding(8, 12, 8, 12)
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.muted))
        }, parent.indexOfChild(b) + 1)
    }

    private fun openPermissionScreen() {
        val tries = listOf(
            Intent("miui.intent.action.APP_PERM_EDITOR").putExtra("extra_pkgname", packageName),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
        )
        for (i in tries) { try { startActivity(i); return } catch (_: Exception) {} }
    }

    private fun showLastCrash() {
        val f = java.io.File(filesDir, "crash.txt")
        if (!f.exists()) return
        val t = f.readText(); f.delete()
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("هەڵەیەک ڕوویدا")
            .setMessage("ئەم نووسینە کۆپی بکە و بۆمی بنێرە:\n\n" + t.take(1500))
            .setPositiveButton("کۆپی") { _, _ ->
                (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                    .setPrimaryClip(android.content.ClipData.newPlainText("crash", t))
            }
            .setNegativeButton("داخستن", null).show()
    }

    override fun onResume() {
        super.onResume()
        refresh()
        if (pendingEnable) {
            pendingEnable = false
            if (canOverlay()) onEnable()
            else Toast.makeText(this, "پێویستە ڕێگە بدەیت بە نیشاندان لەسەر ئەپەکانی تر", Toast.LENGTH_LONG).show()
        }
    }

    private fun canOverlay() = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this)

    private fun onEnable() {
        if (!canOverlay()) {
            Toast.makeText(this, "ڕێگە بدە بە «نیشاندان لەسەر ئەپەکانی تر» بۆ سکانی خێرا", Toast.LENGTH_LONG).show()
            pendingEnable = true
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
            return
        }
        val needed = mutableListOf<String>()
        if (!granted(Manifest.permission.CAMERA)) needed += Manifest.permission.CAMERA
        if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) {
            needed += Manifest.permission.POST_NOTIFICATIONS
        }
        if (needed.isNotEmpty()) {
            permLauncher.launch(needed.toTypedArray())
            return
        }
        enableNow()
    }

    private fun granted(p: String) =
        ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    private fun enableNow() {
        if (!BubbleService.running) BubbleService.start(this)
        status.postDelayed({ refresh() }, 200)
        Toast.makeText(this, "چالاک کرا ✓ ئێستا لە بەرنامەکە بچۆ دەرەوە", Toast.LENGTH_LONG).show()
    }

    private fun refresh() {
        if (BubbleService.running) {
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
