package io.github.daisukikaffuchino.hoshimi.read

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

class ReadAloudReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val serviceIntent = Intent(context, ReadAloudService::class.java).setAction(action)
        if (action == ReadAloudService.ACTION_STOP) {
            runCatching { context.startService(serviceIntent) }
        } else {
            runCatching { ContextCompat.startForegroundService(context, serviceIntent) }
        }
    }
}
