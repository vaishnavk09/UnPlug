package com.unplug.app

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast

/**
 * Watches which app comes to the foreground and covers blocked apps with [BlockActivity].
 * Inside YouTube and Instagram it also looks at the screen layout (view IDs only) to spot
 * Shorts and Reels, and leaves them. It never reads text or anything you type.
 */
class BlockerService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var homePackages: Set<String> = emptySet()
    private var lastBlockedPkg: String? = null
    private var lastBlockedAt = 0L
    private var lastShortCheck = 0L
    private var lastAppCheck = 0L
    private var ejecting = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        Store.init(this)
        homePackages = homePackages(packageManager)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        val pkg = event.packageName?.toString() ?: return
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                if (handleAppBlock(pkg, countAttempt = true)) return
                checkShortForm(pkg)
            }
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                // While you stay inside an app, re-check about once a second so a schedule
                // starting or a short unlock running out takes effect without leaving the app.
                val now = SystemClock.elapsedRealtime()
                if (now - lastAppCheck > 1000) {
                    lastAppCheck = now
                    if (handleAppBlock(pkg, countAttempt = false)) return
                }
                checkShortForm(pkg)
            }
        }
    }

    /** Covers a blocked app with the block screen. Returns true if it did. */
    private fun handleAppBlock(pkg: String, countAttempt: Boolean): Boolean {
        if (pkg == packageName || pkg in homePackages) {
            // Our block screen or the home screen is showing: the next open of a blocked app counts again.
            lastBlockedPkg = null
            return false
        }
        if (pkg == "com.android.systemui") return false
        if (!Store.shouldBlock(pkg)) return false

        // One app launch fires several window events; block it once.
        val now = SystemClock.elapsedRealtime()
        if (pkg == lastBlockedPkg && now - lastBlockedAt < 1500) return true
        lastBlockedPkg = pkg
        lastBlockedAt = now

        if (countAttempt) Store.recordAttempt()
        startActivity(
            Intent(this, BlockActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(BlockActivity.EXTRA_PKG, pkg)
        )
        return true
    }

    private fun checkShortForm(pkg: String) {
        val kind = ShortForm.kindFor(pkg) ?: return
        if (ejecting || !Store.shouldBlockShortForm(kind)) return
        // Content-change events arrive in bursts; checking a few times a second is plenty.
        val now = SystemClock.elapsedRealtime()
        if (now - lastShortCheck < 300) return
        lastShortCheck = now

        val root = rootInActiveWindow ?: return
        if (root.packageName?.toString() != pkg) return
        if (!ShortForm.isShowing(root, pkg, kind)) return
        eject(pkg, kind, root)
    }

    /**
     * Leaves Shorts/Reels: first tap the app's own Home tab, then press Back, and if the player
     * is still showing, go to the home screen.
     */
    private fun eject(pkg: String, kind: ShortFormKind, root: AccessibilityNodeInfo) {
        ejecting = true
        Store.recordAttempt()
        Toast.makeText(
            this,
            if (kind == ShortFormKind.SHORTS) "Unplug blocked YouTube Shorts" else "Unplug blocked Reels",
            Toast.LENGTH_SHORT,
        ).show()

        val homeTab = ShortForm.homeTab(root, pkg, kind)
        val tapped = homeTab?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        Log.i(TAG, "$kind detected in $pkg: home tab found=${homeTab != null}, tapped=$tapped")
        if (!tapped) performGlobalAction(GLOBAL_ACTION_BACK)

        handler.postDelayed({
            if (stillShowing(pkg, kind)) {
                Log.i(TAG, "$kind still showing after step 1, pressing Back")
                performGlobalAction(GLOBAL_ACTION_BACK)
                handler.postDelayed({
                    if (stillShowing(pkg, kind)) {
                        Log.i(TAG, "$kind still showing after Back, going to home screen")
                        performGlobalAction(GLOBAL_ACTION_HOME)
                    } else {
                        Log.i(TAG, "$kind left after Back")
                    }
                    ejecting = false
                }, STEP_DELAY_MS)
            } else {
                Log.i(TAG, "$kind left after step 1")
                ejecting = false
            }
        }, STEP_DELAY_MS)
    }

    private fun stillShowing(pkg: String, kind: ShortFormKind): Boolean {
        val root = rootInActiveWindow ?: return false
        return root.packageName?.toString() == pkg && ShortForm.isShowing(root, pkg, kind)
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private companion object {
        const val TAG = "Unplug"
        const val STEP_DELAY_MS = 1000L
    }
}
