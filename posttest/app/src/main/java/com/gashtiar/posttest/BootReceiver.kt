package com.gashtiar.posttest

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (Posts.enabled(ctx)) PostService.start(ctx)
    }
}
