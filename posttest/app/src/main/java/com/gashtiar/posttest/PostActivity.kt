package com.gashtiar.posttest

import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.*
import androidx.appcompat.app.AppCompatActivity

/** Full-screen page that pops up by itself the moment a post arrives (also over the lock screen). */
class PostActivity : AppCompatActivity() {
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        @Suppress("DEPRECATION")
        window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        render()
    }

    override fun onDestroy() { Sounds.stop(); super.onDestroy() }

    override fun onNewIntent(intent: android.content.Intent) { super.onNewIntent(intent); setIntent(intent); render() }

    private fun render() {
        val id = intent.getStringExtra("id")
        val p = Posts.all(this).firstOrNull { it.id == id } ?: Posts.all(this).firstOrNull()
        if (p == null) { finish(); return }
        // sound only when the post has just arrived, not when it is opened again from the list
        if (intent.getBooleanExtra("fresh", false)) { intent.removeExtra("fresh"); Sounds.play(this, p.sound, p.soundUrl) }
        val gold = Color.parseColor("#E3B95B")
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundResource(R.drawable.card); setPadding(dp(22), dp(24), dp(22), dp(20))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            addView(TextView(context).apply { text = "📨"; textSize = 40f; gravity = Gravity.CENTER })
            addView(TextView(context).apply {
                text = p.title.ifBlank { "پۆستی نوێ" }; textSize = 22f; setTextColor(gold); typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER; setPadding(0, dp(6), 0, dp(12))
            })
            addView(ScrollView(context).apply {
                addView(TextView(context).apply { text = p.text; textSize = 19f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; setLineSpacing(0f, 1.35f) })
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            if (p.link.isNotBlank()) addView(Button(context).apply {
                text = if (isVideo(p.link)) "▶  سەیرکردنی ڤیدیۆکە" else "🔗  کردنەوەی لینکەکە"
                textSize = 18f; typeface = Typeface.DEFAULT_BOLD; isAllCaps = false
                setBackgroundColor(Color.parseColor("#1E88E5")); setTextColor(Color.WHITE)
                setOnClickListener { openLink(context, p.link); finish() }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(56)).apply { topMargin = dp(16) })
            addView(Button(context).apply {
                text = "✓ تێگەیشتم"; textSize = 18f; typeface = Typeface.DEFAULT_BOLD; setBackgroundColor(gold); setTextColor(Color.parseColor("#0B1F1A"))
                setOnClickListener { finish() }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(54)).apply { topMargin = dp(16) })
        }
        val frame = FrameLayout(this).apply {
            setPadding(dp(14), dp(36), dp(14), dp(24))
            addView(card, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
        setContentView(frame)
    }
}
