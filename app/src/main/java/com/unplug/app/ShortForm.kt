package com.unplug.app

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

enum class ShortFormKind { SHORTS, REELS }

/**
 * Recognises the full-screen short-video players in YouTube and Instagram from their view IDs.
 * These IDs are not a public API: an app update can rename them, so each player is matched
 * by several IDs and any one of them is enough.
 */
object ShortForm {
    private val youtubePackages = setOf(
        "com.google.android.youtube",
        "app.revanced.android.youtube",
    )
    private const val INSTAGRAM = "com.instagram.android"

    private val shortsIds = listOf(
        "reel_watch_player",
        "reel_recycler",
        "reel_player_page_container",
        "reel_watch_fragment_root",
    )
    private val reelsIds = listOf(
        "clips_viewer_container",
        "clips_viewer_view_pager",
        "root_clips_layout",
    )

    fun kindFor(pkg: String): ShortFormKind? = when (pkg) {
        in youtubePackages -> ShortFormKind.SHORTS
        INSTAGRAM -> ShortFormKind.REELS
        else -> null
    }

    /** True if the short-video player fills a large part of the screen right now. */
    fun isShowing(root: AccessibilityNodeInfo, pkg: String, kind: ShortFormKind): Boolean {
        val ids = if (kind == ShortFormKind.SHORTS) shortsIds else reelsIds
        val bounds = Rect()
        return ids.any { id ->
            root.findAccessibilityNodeInfosByViewId("$pkg:id/$id").any { node ->
                node.isVisibleToUser && run {
                    node.getBoundsInScreen(bounds)
                    bounds.height() > 600 && bounds.width() > 400
                }
            }
        }
    }

    /** The app's own Home tab, so we can send the user to the normal feed instead of closing the app. */
    fun homeTab(root: AccessibilityNodeInfo, pkg: String, kind: ShortFormKind): AccessibilityNodeInfo? =
        when (kind) {
            ShortFormKind.REELS ->
                root.findAccessibilityNodeInfosByViewId("$pkg:id/feed_tab").firstOrNull { it.isVisibleToUser }
            ShortFormKind.SHORTS ->
                root.findAccessibilityNodeInfosByViewId("$pkg:id/pivot_bar").firstOrNull()?.let { bar ->
                    findByDescription(bar, "Home") ?: firstClickable(bar)
                }
        }?.let(::clickableSelfOrParent)

    private fun findByDescription(node: AccessibilityNodeInfo, desc: String): AccessibilityNodeInfo? {
        if (node.contentDescription?.toString().equals(desc, ignoreCase = true)) return node
        for (i in 0 until node.childCount) {
            val found = node.getChild(i)?.let { findByDescription(it, desc) }
            if (found != null) return found
        }
        return null
    }

    private fun firstClickable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            if (child.isClickable) return child
            firstClickable(child)?.let { return it }
        }
        return null
    }

    private fun clickableSelfOrParent(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var n: AccessibilityNodeInfo? = node
        var depth = 0
        while (n != null && depth < 5) {
            if (n.isClickable) return n
            n = n.parent
            depth++
        }
        return null
    }
}
