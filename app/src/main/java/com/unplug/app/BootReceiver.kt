package com.unplug.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * After a reboot or an app update, puts back what Android forgot: the session countdown
 * notification and the alarm that ends the session. (Android restarts the blocker itself,
 * because it's an enabled Accessibility service.)
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        Store.init(context)
        Notifier.createChannels(context)
        if (Store.finalizeIfEnded()) {
            Notifier.cancelOngoing(context)
            return
        }
        val s = Store.state.value
        if (s.sessionActive()) {
            Notifier.showOngoing(context, s.sessionEnd, s.strict)
            Notifier.scheduleEnd(context, s.sessionEnd)
        }
    }
}
