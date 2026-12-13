package com.vani.app.executor

import kotlin.math.max

/**
 * F20: page-zoom detection (pure Kotlin).
 *
 * A web page that ended up zoomed in (a stray pinch, a double-tap) makes every position wrong. Before a browser step acts,
 * [look] reads three signs from the tree and [zoomed] decides:
 *  1. a sideways scroll over most of the screen that a mobile page normally does not have,
 *  2. several text elements that run past the screen edge,
 *  3. the text is much taller than what was seen on that site when it was last in its normal state ([Baselines]).
 * Without a remembered normal size only signs 1 and 2 together count, so a page is never "reset" on a guess.
 */
object PageZoom {
    /** Text this much taller than the site's normal counts as zoomed. */
    const val RATIO_ZOOMED = 1.3
    const val MAX_TRIES = 3
    private const val MIN_TEXT_NODES = 5

    data class Look(val sideScroll: Boolean, val overflowing: Int, val textHeight: Double?) {
        /** No sign of zoom at all: safe to remember [textHeight] as the site's normal size. */
        val calm: Boolean get() = !sideScroll && overflowing < 3
    }

    fun look(root: UiNode, w: Int, h: Int): Look {
        val all = root.walk().toList()
        val side = all.any { it.visible && it.scrollable && (it.canScrollLeft || it.canScrollRight) && (it.bounds.r - it.bounds.l) >= w * 0.7 }
        val texts = all.filter { n ->
            n.visible && n.children.isEmpty() && !n.isVolatile() && !n.password && !n.text.isNullOrBlank() &&
                n.bounds.t >= 0 && n.bounds.b <= h && (n.bounds.b - n.bounds.t) in 12..400
        }
        val over = texts.count { it.bounds.r > w * 1.02 || it.bounds.l < -w * 0.02 }
        val heights = texts.map { (it.bounds.b - it.bounds.t).toDouble() }.sorted()
        val med = if (heights.size >= MIN_TEXT_NODES) heights[heights.size / 2] else null
        return Look(side, over, med)
    }

    fun zoomed(look: Look, normal: Double?): Boolean {
        if (normal != null && look.textHeight != null && look.textHeight > normal * RATIO_ZOOMED) return true
        return normal == null && look.sideScroll && look.overflowing >= 3
    }

    /** How much smaller the content has to get to be normal again (below 1). A fixed 0.6 when the normal size is not known. */
    fun scaleBack(look: Look, normal: Double?): Double =
        if (normal != null && look.textHeight != null && look.textHeight > 0) (normal / look.textHeight).coerceIn(0.125, 0.87) else 0.6

    /** The normal text size per site, in memory only (it is a hint, losing it costs nothing). */
    class Baselines {
        private val map = HashMap<String, Double>()
        fun get(site: String): Double? = map[site]
        fun remember(site: String, look: Look) { if (look.calm && look.textHeight != null) map[site] = look.textHeight }
    }

    /** Package plus the host in the address bar when there is one. */
    fun siteKey(pkg: String?, root: UiNode): String {
        val bar = root.walk().firstOrNull { Guards.AddressBar.matches(it) && !it.text.isNullOrBlank() }?.text.orEmpty()
        val host = bar.substringAfter("://").substringBefore('/').substringBefore('?').lowercase()
        return "${pkg.orEmpty()}|$host"
    }

    /**
     * A spot with nothing clickable or labelled under it, where a double-tap cannot press anything: the centre-most
     * point of a coarse grid. Null when every spot is covered.
     */
    fun emptyPoint(root: UiNode, w: Int, h: Int): Pair<Int, Int>? {
        val busy = root.walk().filter { n ->
            n.visible && (n.clickable || (n.children.isEmpty() && (n.editable || n.longClickable || !n.text.isNullOrBlank() || !n.contentDesc.isNullOrBlank())))
        }.map { it.bounds }.toList()
        val cells = ArrayList<Pair<Int, Int>>()
        for (i in 0..24) for (fx in listOf(0.5, 0.3, 0.7, 0.15, 0.85)) cells += (w * fx).toInt() to (h * (0.15 + 0.7 * i / 24.0)).toInt()
        cells.sortBy { (x, y) -> Math.hypot((x - w / 2.0), (y - h / 2.0)) }
        val pad = max(8, w / 40)
        return cells.firstOrNull { (x, y) -> busy.none { x >= it.l - pad && x <= it.r + pad && y >= it.t - pad && y <= it.b + pad && it.area < w.toLong() * h * 0.5 } }
    }
}
