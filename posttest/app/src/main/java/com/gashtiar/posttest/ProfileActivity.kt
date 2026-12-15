package com.gashtiar.posttest

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity

/**
 * The owner's page (opened only with the password): write and send posts, and choose the sound
 * that rings on everyone's phone when the post pops up.
 */
class ProfileActivity : AppCompatActivity() {
    private val gold = Color.parseColor("#E3B95B")
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private lateinit var soundGroup: RadioGroup
    private lateinit var fileLabel: TextView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (!intent.getBooleanExtra("ok", false)) { finish(); return }
        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_RTL
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(22), dp(18), dp(24)) }

        root.addView(TextView(this).apply { text = "👤 پرۆفایلی خاوەن"; textSize = 24f; setTextColor(gold); typeface = Typeface.DEFAULT_BOLD })
        root.addView(TextView(this).apply {
            text = "تەنها تۆ دەتوانیت ئێرە ببینیت. لێرەوە پۆست دەنێریت و دەنگەکەی هەڵدەبژێریت."
            textSize = 13f; setTextColor(Color.parseColor("#B8C9C2")); setPadding(0, dp(4), 0, dp(14))
        })

        // ---- name ----
        section(root, "ناوی نێرەر (لە سەردێڕی پۆستەکەدا دەردەکەوێت)")
        val name = field("بۆ نموونە: ئەحمەد").apply { setText(Posts.senderName(this@ProfileActivity)) }
        root.addView(name, lp())

        // ---- sound ----
        section(root, "🔊 دەنگی پۆست (لەسەر مۆبایلی هەمووان لێ دەدرێت)")
        soundGroup = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        Sounds.CHOICES.forEachIndexed { k, (key, label) ->
            soundGroup.addView(RadioButton(this).apply {
                id = 1000 + k; text = label; textSize = 15f; setTextColor(Color.WHITE)
                isChecked = Posts.sound(this@ProfileActivity) == key
                setOnClickListener {
                    if (key == "file" && !Posts.soundFile(this@ProfileActivity).exists()) pickFile()
                    Posts.setSound(this@ProfileActivity, key)
                }
            })
        }
        root.addView(soundGroup, lp())
        fileLabel = TextView(this).apply { textSize = 13f; setTextColor(Color.parseColor("#B8C9C2")) }
        root.addView(fileLabel, lp())
        root.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(smallBtn("🎵 هەڵبژاردنی فایلی دەنگ") { pickFile() }, LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginEnd = dp(8) })
            addView(smallBtn("▶ گوێگرتن") {
                Sounds.play(this@ProfileActivity, Posts.sound(this@ProfileActivity), localFile = Posts.soundFile(this@ProfileActivity).takeIf { it.exists() })
            }, LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginEnd = dp(8) })
            addView(smallBtn("■") { Sounds.stop() }, LinearLayout.LayoutParams(dp(52), dp(46)))
        }, lp(top = 6))
        refreshFile()

        // ---- the post ----
        section(root, "📨 پۆستی نوێ")
        val title = field("سەردێڕ (ئارەزوومەندانە)")
        val body = field("پۆستەکەت لێرە بنووسە…").apply { setSingleLine(false); minLines = 4; gravity = Gravity.TOP or Gravity.START }
        val link = field("🔗 لینک (ئارەزوومەندانە) — یوتیوب، ماڵپەڕ…").apply {
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
        }
        root.addView(title, lp()); root.addView(body, lp(top = 8)); root.addView(link, lp(top = 8))
        val send = Button(this).apply {
            text = "ناردن بۆ هەمووان  ➤"; textSize = 17f; typeface = Typeface.DEFAULT_BOLD
            setBackgroundColor(gold); setTextColor(Color.parseColor("#0B1F1A"))
        }
        root.addView(send, lp(top = 12, h = dp(56)))
        send.setOnClickListener {
            Posts.setSenderName(this, name.text.toString().trim())
            val t = body.text.toString().trim()
            if (t.isEmpty() && link.text.isBlank()) { toast("سەرەتا شتێک بنووسە"); return@setOnClickListener }
            send.isEnabled = false; send.text = "دەنێردرێت…"
            Thread {
                val err = try { Posts.send(this, title.text.toString().trim(), t, fixLink(link.text.toString())); null } catch (e: Exception) { e.message ?: "هەڵە" }
                runOnUiThread {
                    send.isEnabled = true; send.text = "ناردن بۆ هەمووان  ➤"
                    if (err == null) { body.setText(""); title.setText(""); link.setText(""); toast("✓ نێردرا بۆ هەمووان") }
                    else toast("نەنێردرا: $err — ئینتەرنێت بپشکنە")
                }
            }.start()
        }

        root.addView(Button(this).apply {
            text = "🔒 دەرچوون لە پرۆفایل"; isAllCaps = false; setBackgroundResource(R.drawable.card); setTextColor(Color.WHITE)
            setOnClickListener { finish() }
        }, lp(top = 24, h = dp(50)))

        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onPause() { super.onPause(); Sounds.stop() }

    private fun pickFile() {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*"), 7)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        val uri = data?.data
        if (req != 7 || res != Activity.RESULT_OK || uri == null) return
        try {
            var name = "sound.mp3"; var size = 0L
            contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { name = c.getString(it) ?: name }
                    c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 }?.let { size = c.getLong(it) }
                }
            }
            if (size > 14L * 1024 * 1024) { toast("فایلەکە زۆر گەورەیە — دەبێت لە ١٤ مێگابایت کەمتر بێت"); return }
            contentResolver.openInputStream(uri)!!.use { i -> Posts.soundFile(this).outputStream().use { i.copyTo(it) } }
            Posts.setSoundName(this, name)
            Posts.setSound(this, "file")
            soundGroup.check(1000 + Sounds.CHOICES.indexOfFirst { it.first == "file" })
            refreshFile()
            toast("✓ دەنگەکە هەڵبژێردرا")
        } catch (e: Exception) { toast("نەکرایەوە: ${e.message}") }
    }

    private fun refreshFile() {
        val f = Posts.soundFile(this)
        fileLabel.text = if (f.exists()) "فایلی دەنگ: ${Posts.soundName(this)} (${f.length() / 1024} KB)" else "هێشتا فایلی دەنگ هەڵنەبژێردراوە"
    }

    private fun section(root: LinearLayout, t: String) = root.addView(TextView(this).apply {
        text = t; textSize = 15f; setTextColor(gold); typeface = Typeface.DEFAULT_BOLD; setPadding(0, dp(18), 0, dp(6))
    })

    private fun field(h: String) = EditText(this).apply {
        hint = h; setSingleLine(); setTextColor(Color.WHITE); setHintTextColor(Color.GRAY)
        setBackgroundResource(R.drawable.field); setPadding(dp(14), dp(12), dp(14), dp(12))
    }

    private fun smallBtn(t: String, onClick: () -> Unit) = Button(this).apply {
        text = t; isAllCaps = false; textSize = 13f; setBackgroundResource(R.drawable.card); setTextColor(Color.WHITE)
        setOnClickListener { onClick() }
    }

    private fun lp(top: Int = 0, h: Int = LinearLayout.LayoutParams.WRAP_CONTENT) =
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, h).apply { topMargin = dp(top) }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}
