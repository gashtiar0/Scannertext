package com.gashtiar.posttest

import android.Manifest
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import java.text.SimpleDateFormat
import java.util.*

/** The one page: write a post, send it, and see the posts that arrived. */
class MainActivity : AppCompatActivity() {
    private lateinit var status: TextView
    private lateinit var list: LinearLayout
    private lateinit var permBox: LinearLayout
    private val gold = Color.parseColor("#E3B95B")

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_RTL
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(22), dp(18), dp(18)) }

        root.addView(TextView(this).apply {
            text = "📨 پۆستی خێرا"; textSize = 26f; setTextColor(gold); typeface = Typeface.DEFAULT_BOLD
        })
        status = TextView(this).apply { textSize = 13f; setTextColor(Color.parseColor("#B8C9C2")); setPadding(0, dp(4), 0, dp(12)) }
        root.addView(status)

        permBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(permBox)

        val title = EditText(this).apply {
            hint = "سەردێڕ (ئارەزوومەندانە)"; setSingleLine(); setTextColor(Color.WHITE); setHintTextColor(Color.GRAY)
            setBackgroundResource(R.drawable.field); setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        val body = EditText(this).apply {
            hint = "پۆستەکەت لێرە بنووسە…"; minLines = 4; gravity = Gravity.TOP or Gravity.START
            setTextColor(Color.WHITE); setHintTextColor(Color.GRAY)
            setBackgroundResource(R.drawable.field); setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        root.addView(title, lp(top = 6)); root.addView(body, lp(top = 8))
        val link = EditText(this).apply {
            hint = "🔗 لینک (ئارەزوومەندانە) — یوتیوب، ماڵپەڕ…"; setSingleLine(); setTextColor(Color.WHITE); setHintTextColor(Color.GRAY)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            setBackgroundResource(R.drawable.field); setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        root.addView(link, lp(top = 8))
        val send = Button(this).apply {
            text = "ناردن بۆ هەمووان  ➤"; textSize = 17f; typeface = Typeface.DEFAULT_BOLD
            setBackgroundColor(gold); setTextColor(Color.parseColor("#0B1F1A"))
        }
        root.addView(send, lp(top = 10, h = dp(54)))
        fun doSend(t: String) {
            send.isEnabled = false; send.text = "دەنێردرێت…"
            Thread {
                val err = try { Posts.send(title.text.toString().trim(), t, fixLink(link.text.toString())); null } catch (e: Exception) { e.message ?: "هەڵە" }
                runOnUiThread {
                    send.isEnabled = true; send.text = "ناردن بۆ هەمووان  ➤"
                    if (err == null) { body.setText(""); title.setText(""); link.setText(""); toast("✓ نێردرا") }
                    else toast("نەنێردرا: $err — ئینتەرنێت بپشکنە")
                }
            }.start()
        }
        send.setOnClickListener {
            val t = body.text.toString().trim()
            if (t.isEmpty() && link.text.isBlank()) { toast("سەرەتا شتێک بنووسە"); return@setOnClickListener }
            val pinBox = EditText(this).apply {
                inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
                hint = "وشەی نهێنی"; setPadding(dp(16), dp(12), dp(16), dp(12))
            }
            android.app.AlertDialog.Builder(this)
                .setTitle("🔒 وشەی نهێنی بنووسە")
                .setView(pinBox)
                .setNegativeButton("پاشگەزبوونەوە", null)
                .setPositiveButton("ناردن") { _, _ ->
                    if (!Posts.checkPin(pinBox.text.toString())) { toast("❌ وشەی نهێنی هەڵەیە — پۆستەکە نەنێردرا"); return@setPositiveButton }
                    doSend(t)
                }
                .show()
        }

        root.addView(TextView(this).apply {
            text = "پۆستە گەیشتووەکان"; textSize = 16f; setTextColor(gold); typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(20), 0, dp(6))
        })
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(list)

        setContentView(ScrollView(this).apply { addView(root) })

        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        if (Posts.enabled(this)) PostService.start(this)
    }

    private var asked = false
    override fun onResume() {
        super.onResume(); refresh()
        // the post can only jump onto the screen with this permission: ask for it right away
        if (!asked && Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
            asked = true
            toast("ڕێگە بدە بە «پیشاندان لەسەر ئەپەکانی تر» تا پۆست یەکسەر پڕ بە شاشە دەربکەوێت")
            try { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) } catch (_: Exception) {}
        }
    }

    private fun refresh() {
        status.text = if (Posts.enabled(this)) "🟢 چالاکە — هەر پۆستێک بنێردرێت یەکسەر لەسەر شاشەی هەموو ئەو مۆبایلانە دەردەکەوێت کە ئەم ئەپەیان تێدایە."
                      else "⚪ ناچالاکە"
        permBox.removeAllViews()
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) {
            permBox.addView(Button(this).apply {
                text = "⚠️ ڕێگە بدە بە «پیشاندان لەسەر ئەپەکانی تر» (پێویستە بۆ ئەوەی پۆست یەکسەر بێتە سەر شاشە)"
                setBackgroundColor(Color.parseColor("#7A2E2E")); setTextColor(Color.WHITE); isAllCaps = false
                setOnClickListener {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                }
            }, lp(bottom = 8))
        }
        list.removeAllViews()
        val posts = Posts.all(this)
        if (posts.isEmpty()) list.addView(TextView(this).apply { text = "هێشتا هیچ پۆستێک نەگەیشتووە."; setTextColor(Color.GRAY) })
        val fmt = SimpleDateFormat("yyyy/MM/dd  HH:mm", Locale.US)
        posts.forEach { p ->
            list.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; setBackgroundResource(R.drawable.card); setPadding(dp(14), dp(12), dp(14), dp(12))
                if (p.title.isNotBlank()) addView(TextView(context).apply { text = p.title; setTextColor(gold); textSize = 16f; typeface = Typeface.DEFAULT_BOLD })
                addView(TextView(context).apply { text = p.text; setTextColor(Color.WHITE); textSize = 15f })
                if (p.link.isNotBlank()) addView(TextView(context).apply {
                    text = if (isVideo(p.link)) "▶ سەیرکردنی ڤیدیۆکە" else "🔗 کردنەوەی لینکەکە"
                    setTextColor(Color.parseColor("#64B5F6")); textSize = 15f; typeface = Typeface.DEFAULT_BOLD; setPadding(0, dp(6), 0, dp(4))
                    setOnClickListener { openLink(context, p.link) }
                })
                addView(TextView(context).apply { text = fmt.format(Date(p.time)); setTextColor(Color.GRAY); textSize = 11f })
                setOnClickListener { startActivity(Intent(context, PostActivity::class.java).putExtra("id", p.id)) }
            }, lp(bottom = 8))
        }
    }

    private fun lp(top: Int = 0, bottom: Int = 0, h: Int = LinearLayout.LayoutParams.WRAP_CONTENT) =
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, h).apply { topMargin = dp(top); bottomMargin = dp(bottom) }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}
