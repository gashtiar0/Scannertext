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
