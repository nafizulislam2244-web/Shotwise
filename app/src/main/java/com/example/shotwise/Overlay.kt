package com.example.shotwise

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Stick-figure guides as line segments on a 100 x 100 grid: x1,y1,x2,y2. */
class Pose(val name: String, val headX: Int, val headY: Int, val lines: List<IntArray>)

private fun pose(name: String, hx: Int, hy: Int, vararg s: String) =
    Pose(name, hx, hy, s.map { seg -> seg.split(",").map { it.toInt() }.toIntArray() })

val POSES = listOf(
    pose("Relaxed", 50, 18, "50,25,52,55", "50,30,40,44", "40,44,42,57", "50,30,62,43", "62,43,56,53", "52,55,46,75", "46,75,44,95", "52,55,58,74", "58,74,64,93"),
    pose("Hand on hip", 50, 18, "50,25,50,55", "50,30,35,42", "35,42,48,52", "50,30,61,46", "61,46,63,60", "50,55,45,95", "50,55,58,76", "58,76,54,95"),
    pose("Walking", 52, 18, "52,25,49,54", "51,30,39,45", "39,45,36,57", "51,30,63,43", "63,43,70,54", "49,54,37,73", "37,73,28,93", "49,54,61,73", "61,73,64,95"),
    pose("Sitting", 45, 30, "45,37,47,65", "46,43,57,56", "57,56,66,62", "46,43,38,57", "38,57,40,68", "47,65,68,66", "68,66,70,90", "47,65,64,73", "64,73,56,93"),
    pose("Arms up", 50, 24, "50,31,50,60", "50,36,35,27", "35,27,30,10", "50,36,65,27", "65,27,70,10", "50,60,40,95", "50,60,60,95"),
    pose("Lean", 60, 20, "58,27,48,55", "56,32,66,46", "66,46,56,52", "56,32,44,46", "44,46,46,59", "48,55,48,95", "48,55,62,76", "62,76,42,93"),
)

class Overlay(context: Context) : View(context) {
    var frame: Box? = null
        set(v) { field = v; invalidate() }
    var pose: Pose? = null
        set(v) { field = v; invalidate() }
    var ready = false
        set(v) { field = v; invalidate() }
    var onDrawn: (Box) -> Unit = {}

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private var downX = 0f
    private var downY = 0f

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        paint.color = Color.argb(90, 255, 255, 255)
        paint.strokeWidth = 2f
        for (i in 1..2) {
            c.drawLine(w * i / 3, 0f, w * i / 3, h, paint)
            c.drawLine(0f, h * i / 3, w, h * i / 3, paint)
        }
        pose?.let { p ->
            val s = min(w, h) / 100f
            val ox = (w - 100 * s) / 2
            val oy = h - 100 * s
            paint.color = Color.argb(170, 255, 255, 255)
            paint.strokeWidth = 10f
            c.drawCircle(ox + p.headX * s, oy + p.headY * s, 7 * s, paint)
            for (l in p.lines) c.drawLine(ox + l[0] * s, oy + l[1] * s, ox + l[2] * s, oy + l[3] * s, paint)
        }
        frame?.let {
            paint.color = if (ready) Color.GREEN else Color.YELLOW
            paint.strokeWidth = 6f
            c.drawRect(it.l, it.t, it.r, it.b, paint)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val x = e.x.coerceIn(0f, width.toFloat())
        val y = e.y.coerceIn(0f, height.toFloat())
        when (e.action) {
            MotionEvent.ACTION_DOWN -> { downX = x; downY = y }
            MotionEvent.ACTION_MOVE -> frame = Box(min(downX, x), min(downY, y), max(downX, x), max(downY, y))
            MotionEvent.ACTION_UP ->
                if (abs(x - downX) > 80 && abs(y - downY) > 80) frame?.let(onDrawn) else frame = null
        }
        return true
    }
}
