package com.gashtiar.floatscan

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.widget.Toast

/** Invisible page that asks Android once for permission to read the screen, then hands it to the bubble. */
class ScreenGrantActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        BubbleService.openedAt = System.currentTimeMillis()
        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        try { startActivityForResult(mpm.createScreenCaptureIntent(), 1) } catch (_: Exception) { finish() }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode == RESULT_OK && data != null) {
            startService(Intent(this, BubbleService::class.java).setAction(BubbleService.ACTION_GRANT)
                .putExtra("code", resultCode).putExtra("data", data))
        } else {
            Toast.makeText(this, "بۆ سکانی شاشە دەبێت ڕێگە بدەیت", Toast.LENGTH_LONG).show()
        }
        finish()
        overridePendingTransition(0, 0)
    }
}
