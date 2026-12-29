package com.example.shotwise

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** A rectangle in any pixel space. Pure Kotlin, so it can be tested without a phone. */
data class Box(val l: Float, val t: Float, val r: Float, val b: Float) {
    val w get() = r - l
    val h get() = b - t
    val cx get() = (l + r) / 2
    val cy get() = (t + b) / 2
}

data class Advice(val text: String, val zoom: Float, val centered: Boolean, val ready: Boolean)

object Framing {
    /** Frame with the view's shape that puts the subject on a third line. */
    fun suggest(subject: Box?, viewW: Float, viewH: Float): Box {
        if (subject == null) return place(viewW / 2, viewH / 2, 0.8f, viewW, viewH)
        val scale = (max(subject.w / viewW, subject.h / viewH) * 1.6f).coerceIn(0.4f, 0.95f)
        val dx = viewW * scale / 6
        // Subject left of centre goes on the left third, otherwise on the right third.
        val cx = if (subject.cx < viewW / 2) subject.cx + dx else subject.cx - dx
        return place(cx, subject.cy, scale, viewW, viewH)
    }

    private fun place(cx: Float, cy: Float, scale: Float, viewW: Float, viewH: Float): Box {
        val w = viewW * scale
        val h = viewH * scale
        val l = (cx - w / 2).coerceIn(0f, viewW - w)
        val t = (cy - h / 2).coerceIn(0f, viewH - h)
        return Box(l, t, l + w, t + h)
    }

    /** Camera zoom is centred, so the person first centres the frame, then zooms. */
    fun advise(frame: Box, viewW: Float, viewH: Float): Advice {
        val dx = (frame.cx - viewW / 2) / viewW
        val dy = (frame.cy - viewH / 2) / viewH
        val zoom = max(1f, min(viewW / frame.w, viewH / frame.h))
        val centered = abs(dx) < 0.04f && abs(dy) < 0.04f
        val text = when {
            !centered && abs(dx) >= abs(dy) -> if (dx > 0) "Aim right →" else "← Aim left"
            !centered -> if (dy > 0) "Aim down ↓" else "Aim up ↑"
            zoom > 1.08f -> "Tap here to zoom %.1f×".format(zoom)
            else -> "Lined up. Shoot!"
        }
        return Advice(text, zoom, centered, centered && zoom <= 1.08f)
    }
}

/** Follows a patch of a small grayscale image from one preview frame to the next. */
class Tracker(private val width: Int, private val height: Int) {
    private var patch: IntArray? = null
    private val size = 24
    var x = 0
        private set
    var y = 0
        private set

    fun start(gray: IntArray, centreX: Int, centreY: Int) {
        x = (centreX - size / 2).coerceIn(0, width - size)
        y = (centreY - size / 2).coerceIn(0, height - size)
        patch = IntArray(size * size) { gray[(y + it / size) * width + x + it % size] }
    }

    /** Returns false when the patch can no longer be found. */
    fun update(gray: IntArray, radius: Int = 14): Boolean {
        val p = patch ?: return false
        var best = Int.MAX_VALUE
        var bx = x
        var by = y
        for (ny in max(0, y - radius)..min(height - size, y + radius)) {
            for (nx in max(0, x - radius)..min(width - size, x + radius)) {
                var sum = 0
                var i = 0
                while (i < p.size && sum < best) {
                    sum += abs(gray[(ny + i / size) * width + nx + i % size] - p[i])
                    i++
                }
                if (sum < best) { best = sum; bx = nx; by = ny }
            }
        }
        if (best / p.size > 35) return false
        x = bx
        y = by
        return true
    }
}
