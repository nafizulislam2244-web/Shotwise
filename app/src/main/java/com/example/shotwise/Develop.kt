package com.example.shotwise

import android.graphics.*
import kotlin.math.*
import kotlin.random.Random

/** CPU "darkroom": applies EditParams to a bitmap. Non-destructive: always run on the original. */
object Develop {

    fun render(src: Bitmap, p: EditParams, specsText: String? = null, dateText: String? = null, maxSide: Int = 0): Bitmap {
        var bmp = prepare(src, p, maxSide)
        val w = bmp.width; val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)

        applyTone(px, p)
        var out = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)

        if (p.glow > 0.01f || p.halation > 0.01f) out = bloom(out, p)
        if (p.motion > 0.01f) out = motionBlur(out, p.motion)
        val c = Canvas(out)
        if (p.lightLeak > 0.01f) drawLeak(c, w, h, p)
        if (p.grain > 0.01f) addGrain(out, p)
        if (p.dust > 0.01f || p.scratches > 0.01f) drawDust(c, w, h, p)
        if (p.vignette > 0.01f) drawVignette(c, w, h, p.vignette)
        if (p.dateStamp && dateText != null) drawDate(c, w, h, dateText)
        return if (p.frame != FrameStyle.NONE) addFrame(out, p.frame, specsText, dateText) else out
    }

    private fun prepare(src: Bitmap, p: EditParams, maxSide: Int): Bitmap {
        var b = src
        val m = Matrix()
        if (p.rotation != 0) m.postRotate(p.rotation.toFloat())
        var x = 0; var y = 0; var w = b.width; var h = b.height
        if (p.cropAspect > 0f) {
            val rot = p.rotation % 180 != 0
            val bw = if (rot) h else w; val bh = if (rot) w else h
            val cur = bw.toFloat() / bh
            // crop in source space
            if (cur > p.cropAspect) { val nw = (bh * p.cropAspect); val tw = if (rot) 0 else 0; if (!rot) { x = ((w - nw) / 2).toInt(); w = nw.toInt() } else { y = ((h - nw) / 2).toInt(); h = nw.toInt() } }
            else { val nh = bw / p.cropAspect; if (!rot) { y = ((h - nh) / 2).toInt(); h = nh.toInt() } else { x = ((w - nh) / 2).toInt(); w = nh.toInt() } }
        }
        val s = if (maxSide > 0) min(1f, maxSide.toFloat() / max(w, h)) else 1f
        if (s < 1f) m.postScale(s, s)
        b = Bitmap.createBitmap(b, x.coerceAtLeast(0), y.coerceAtLeast(0), w.coerceAtMost(b.width - x), h.coerceAtMost(b.height - y), m, true)
        return b.copy(Bitmap.Config.ARGB_8888, true)
    }

    // ---------- tone / color ----------
    private fun applyTone(px: IntArray, p: EditParams) {
        val expMul = 2.0.pow(p.exposure * 1.5).toFloat()
        val con = 1f + p.contrast * 0.9f
        val kelvinR = 1f + p.temperature * 0.22f; val kelvinB = 1f - p.temperature * 0.22f
        val tintG = 1f - p.tint * 0.12f; val tintRB = 1f + p.tint * 0.06f
        val sh = hsvToRgb(p.shadowHue, 1f, 1f); val hi = hsvToRgb(p.highlightHue, 1f, 1f)
        val needHsl = p.hslHue.any { it != 0f } || p.hslSat.any { it != 0f } || p.hslLum.any { it != 0f }
        val lutSize = 256
        val curve = FloatArray(lutSize) { i ->
            var v = i / 255f
            v = v * expMul
            val sw = (1f - v).coerceIn(0f, 1f).pow(2f)
            val hw = v.coerceIn(0f, 1f).pow(2f)
            v += p.shadows * 0.35f * sw * (1f - v) * 2f
            v += p.highlights * 0.35f * hw * v
            v += p.blacks * 0.2f * (1f - v).pow(4f)
            v += p.whites * 0.2f * v.pow(4f)
            v += p.curveShadow * 0.2f * sw * v * 3f + p.curveMid * 0.25f * sin(PI * v.coerceIn(0f, 1f)).toFloat() + p.curveHigh * 0.2f * hw * 2f * (1 - v + 0.2f)
            v = (v - 0.5f) * con + 0.5f
            v = p.fade * 0.18f + v * (1f - p.fade * 0.22f)
            v.coerceIn(0f, 1f)
        }
        val hsv = FloatArray(3)
        for (i in px.indices) {
            val c = px[i]
            var r = (c shr 16 and 255) / 255f; var g = (c shr 8 and 255) / 255f; var b = (c and 255) / 255f
            r *= kelvinR * tintRB; g *= tintG; b *= kelvinB * tintRB
            r = curve[(r.coerceIn(0f, 1f) * 255).toInt()]
            g = curve[(g.coerceIn(0f, 1f) * 255).toInt()]
            b = curve[(b.coerceIn(0f, 1f) * 255).toInt()]
            val lum = 0.2126f * r + 0.7152f * g + 0.0722f * b
            // split toning
            if (p.shadowSat > 0f || p.highlightSat > 0f) {
                val sw = (1f - lum).pow(2f) * p.shadowSat * 0.5f
                val hw = lum.pow(2f) * p.highlightSat * 0.5f
                r += (sh[0] - 0.5f) * sw + (hi[0] - 0.5f) * hw
                g += (sh[1] - 0.5f) * sw + (hi[1] - 0.5f) * hw
                b += (sh[2] - 0.5f) * sw + (hi[2] - 0.5f) * hw
            }
            // saturation + vibrance
            if (p.saturation != 0f || p.vibrance != 0f) {
                val l2 = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val mx = max(r, max(g, b)); val mn = min(r, min(g, b))
                val curSat = if (mx > 0f) (mx - mn) / mx else 0f
                val k = 1f + p.saturation + p.vibrance * (1f - curSat)
                r = l2 + (r - l2) * k; g = l2 + (g - l2) * k; b = l2 + (b - l2) * k
            }
            if (needHsl) {
                Color.RGBToHSV((r.coerceIn(0f, 1f) * 255).toInt(), (g.coerceIn(0f, 1f) * 255).toInt(), (b.coerceIn(0f, 1f) * 255).toInt(), hsv)
                var hueShift = 0f; var satMul = 0f; var lumAdd = 0f
                for (k in 0 until 8) {
                    var d = abs(hsv[0] - HSL_HUES[k]); if (d > 180f) d = 360f - d
                    val wgt = max(0f, 1f - d / 40f) * hsv[1]
                    hueShift += p.hslHue[k] * 30f * wgt; satMul += p.hslSat[k] * wgt; lumAdd += p.hslLum[k] * 0.25f * wgt
                }
                hsv[0] = (hsv[0] + hueShift + 360f) % 360f
                hsv[1] = (hsv[1] * (1f + satMul)).coerceIn(0f, 1f)
                hsv[2] = (hsv[2] + lumAdd).coerceIn(0f, 1f)
                val o = Color.HSVToColor(hsv)
                r = (o shr 16 and 255) / 255f; g = (o shr 8 and 255) / 255f; b = (o and 255) / 255f
            }
            px[i] = (0xFF shl 24) or ((r.coerceIn(0f, 1f) * 255 + 0.5f).toInt() shl 16) or
                    ((g.coerceIn(0f, 1f) * 255 + 0.5f).toInt() shl 8) or (b.coerceIn(0f, 1f) * 255 + 0.5f).toInt()
        }
    }

    private fun hsvToRgb(h: Float, s: Float, v: Float): FloatArray {
        val c = Color.HSVToColor(floatArrayOf((h + 360f) % 360f, s, v))
        return floatArrayOf((c shr 16 and 255) / 255f, (c shr 8 and 255) / 255f, (c and 255) / 255f)
    }

    // ---------- effects ----------
    private fun downscale(b: Bitmap, f: Int) = Bitmap.createScaledBitmap(b, max(1, b.width / f), max(1, b.height / f), true)

    private fun boxBlur(src: Bitmap, radius: Int): Bitmap {
        val w = src.width; val h = src.height
        val a = IntArray(w * h); src.getPixels(a, 0, w, 0, 0, w, h)
        val t = IntArray(w * h)
        repeat(2) {
            blurPass(a, t, w, h, radius, true); blurPass(t, a, w, h, radius, false)
        }
        return Bitmap.createBitmap(a, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun blurPass(i: IntArray, o: IntArray, w: Int, h: Int, r: Int, horiz: Boolean) {
        val n = if (horiz) w else h; val lines = if (horiz) h else w
        val d = 2 * r + 1
        for (l in 0 until lines) {
            var sr = 0; var sg = 0; var sb = 0
            fun idx(k: Int) = if (horiz) l * w + k else k * w + l
            for (k in -r..r) { val c = i[idx(k.coerceIn(0, n - 1))]; sr += c shr 16 and 255; sg += c shr 8 and 255; sb += c and 255 }
            for (k in 0 until n) {
                o[idx(k)] = (0xFF shl 24) or ((sr / d) shl 16) or ((sg / d) shl 8) or (sb / d)
                val add = i[idx((k + r + 1).coerceIn(0, n - 1))]; val rem = i[idx((k - r).coerceIn(0, n - 1))]
                sr += (add shr 16 and 255) - (rem shr 16 and 255)
                sg += (add shr 8 and 255) - (rem shr 8 and 255)
                sb += (add and 255) - (rem and 255)
            }
        }
    }

    private fun bloom(src: Bitmap, p: EditParams): Bitmap {
        val w = src.width; val h = src.height
        val small = downscale(src, 4)
        val sp = IntArray(small.width * small.height); small.getPixels(sp, 0, small.width, 0, 0, small.width, small.height)
        val halat = IntArray(sp.size)
        for (i in sp.indices) {
            val c = sp[i]; val r = c shr 16 and 255; val g = c shr 8 and 255; val b = c and 255
            val l = (0.2126f * r + 0.7152f * g + 0.0722f * b) / 255f
            val t = ((l - 0.6f) / 0.4f).coerceIn(0f, 1f)
            // halation = warm red-orange bleed from highlights
            halat[i] = (0xFF shl 24) or ((r * t).toInt() shl 16) or ((g * t * 0.45f).toInt() shl 8) or (b * t * 0.2f).toInt()
        }
        val hb = boxBlur(Bitmap.createBitmap(halat, small.width, small.height, Bitmap.Config.ARGB_8888), max(2, w / 160))
        val gb = boxBlur(small, max(2, w / 200))
        val hbU = Bitmap.createScaledBitmap(hb, w, h, true); val gbU = Bitmap.createScaledBitmap(gb, w, h, true)
        val out = src.copy(Bitmap.Config.ARGB_8888, true)
        val c = Canvas(out)
        val pt = Paint(Paint.FILTER_BITMAP_FLAG)
        if (p.glow > 0f) { pt.xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN); pt.alpha = (p.glow * 140).toInt(); c.drawBitmap(gbU, 0f, 0f, pt) }
        if (p.halation > 0f) { pt.xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN); pt.alpha = (p.halation * 255).toInt().coerceAtMost(255); c.drawBitmap(hbU, 0f, 0f, pt) }
        return out
    }

    private fun motionBlur(src: Bitmap, amt: Float): Bitmap {
        val out = src.copy(Bitmap.Config.ARGB_8888, true); val c = Canvas(out)
        val pt = Paint(Paint.FILTER_BITMAP_FLAG); val n = 6; val span = src.width * 0.012f * amt * 4f
        pt.alpha = (255 / (n + 1))
        for (i in 1..n) c.drawBitmap(src, (i - n / 2f) * span / n, 0f, pt)
        return out
    }

    private fun drawLeak(c: Canvas, w: Int, h: Int, p: EditParams) {
        val rnd = Random(p.seed)
        val left = rnd.nextBoolean()
        val cx = if (left) 0f else w.toFloat(); val cy = h * (0.2f + rnd.nextFloat() * 0.6f)
        val col = intArrayOf(Color.argb(255, 255, 90, 30), Color.argb(255, 255, 170, 40), Color.argb(255, 240, 60, 120))[rnd.nextInt(3)]
        val sh = RadialGradient(cx, cy, w * 0.75f, intArrayOf(col, Color.argb(0, Color.red(col), Color.green(col), Color.blue(col))), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        val pt = Paint(); pt.shader = sh; pt.xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN); pt.alpha = (p.lightLeak * 200).toInt()
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), pt)
    }

    private fun addGrain(b: Bitmap, p: EditParams) {
        val w = b.width; val h = b.height
        val px = IntArray(w * h); b.getPixels(px, 0, w, 0, 0, w, h)
        val rnd = Random(p.seed); val amt = p.grain * 38f
        // grain size follows resolution so the export matches the preview
        val cell = max(1, max(w, h) / 1200)
        val cols = w / cell + 1
        val noise = FloatArray(cols * (h / cell + 1)) { rnd.nextFloat() - 0.5f }
        for (i in px.indices) {
            val c = px[i]; val r = c shr 16 and 255; val g = c shr 8 and 255; val bl = c and 255
            val l = (r + g + bl) / 765f
            val mid = 1f - abs(l - 0.5f) * 1.2f
            val n = noise[(i / w / cell) * cols + (i % w) / cell] * 2f * amt * mid
            px[i] = (0xFF shl 24) or ((r + n).toInt().coerceIn(0, 255) shl 16) or ((g + n).toInt().coerceIn(0, 255) shl 8) or (bl + n).toInt().coerceIn(0, 255)
        }
        b.setPixels(px, 0, w, 0, 0, w, h)
    }

    private fun drawDust(c: Canvas, w: Int, h: Int, p: EditParams) {
        val rnd = Random(p.seed + 11); val pt = Paint(Paint.ANTI_ALIAS_FLAG)
        val n = (p.dust * 90).toInt()
        repeat(n) {
            pt.color = if (rnd.nextFloat() > 0.3f) Color.argb(rnd.nextInt(90, 200), 255, 255, 255) else Color.argb(rnd.nextInt(60, 140), 0, 0, 0)
            c.drawCircle(rnd.nextFloat() * w, rnd.nextFloat() * h, w * (0.0007f + rnd.nextFloat() * 0.0022f), pt)
        }
        pt.style = Paint.Style.STROKE
        repeat((p.scratches * 7).toInt()) {
            pt.color = Color.argb(rnd.nextInt(70, 170), 255, 255, 255); pt.strokeWidth = max(1f, w * 0.0006f)
            val x = rnd.nextFloat() * w; val len = h * (0.1f + rnd.nextFloat() * 0.6f); val y = rnd.nextFloat() * (h - len)
            val path = Path(); path.moveTo(x, y); path.quadTo(x + rnd.nextFloat() * 8 - 4, y + len / 2, x + rnd.nextFloat() * 6 - 3, y + len)
            c.drawPath(path, pt)
        }
    }

    private fun drawVignette(c: Canvas, w: Int, h: Int, a: Float) {
        val r = hypot(w.toDouble(), h.toDouble()).toFloat() / 2f
        val sh = RadialGradient(w / 2f, h / 2f, r, intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb((a * 200).toInt(), 0, 0, 0)), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = sh })
    }

    private fun drawDate(c: Canvas, w: Int, h: Int, text: String) {
        val pt = Paint(Paint.ANTI_ALIAS_FLAG); pt.typeface = Typeface.MONOSPACE; pt.textSize = min(w, h) * 0.04f
        pt.color = Color.argb(235, 255, 140, 30); pt.setShadowLayer(pt.textSize * 0.4f, 0f, 0f, Color.argb(200, 255, 90, 0))
        val tw = pt.measureText(text); c.drawText(text, w - tw - w * 0.04f, h - h * 0.035f, pt)
    }

    // ---------- frames ----------
    private fun addFrame(b: Bitmap, f: FrameStyle, specs: String?, date: String?): Bitmap {
        val w = b.width; val h = b.height; val m = (min(w, h) * 0.05f).toInt()
        val bottom = when (f) { FrameStyle.SPECS -> (m * 3.2f).toInt(); FrameStyle.PAPER -> (m * 2.4f).toInt(); else -> m }
        val bg: Int = when (f) {
            FrameStyle.PLAIN -> Color.rgb(24, 24, 24); FrameStyle.WHITE -> Color.WHITE
            FrameStyle.PAPER -> Color.rgb(242, 236, 222); FrameStyle.BLACK -> Color.BLACK
            FrameStyle.NEGATIVE -> Color.rgb(28, 20, 14); FrameStyle.SPECS -> Color.WHITE; else -> Color.WHITE
        }
        val side = if (f == FrameStyle.NEGATIVE) (m * 1.7f).toInt() else m
        val out = Bitmap.createBitmap(w + side * 2, h + m + bottom, Bitmap.Config.ARGB_8888)
        val c = Canvas(out); c.drawColor(bg)
        c.drawBitmap(b, side.toFloat(), m.toFloat(), null)
        val pt = Paint(Paint.ANTI_ALIAS_FLAG)
        when (f) {
            FrameStyle.NEGATIVE -> {
                pt.color = Color.rgb(15, 10, 6)
                val holeW = side * 0.45f; val holeH = side * 0.3f; var y = holeH
                while (y < out.height - holeH) { c.drawRoundRect(side * 0.28f, y, side * 0.28f + holeW, y + holeH, 3f, 3f, pt); c.drawRoundRect(out.width - side * 0.28f - holeW, y, out.width - side * 0.28f, y + holeH, 3f, 3f, pt); y += holeH * 2.2f }
                pt.color = Color.rgb(255, 150, 40); pt.typeface = Typeface.MONOSPACE; pt.textSize = m * 0.55f
                c.drawText("SHOTWISE 400   ▶ 12   12A", side.toFloat(), out.height - m * 0.35f, pt)
            }
            FrameStyle.SPECS -> {
                pt.color = Color.rgb(20, 20, 20); pt.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); pt.textSize = m * 0.62f
                c.drawText("SHOTWISE", side.toFloat(), (h + m + m * 1.05f), pt)
                pt.typeface = Typeface.MONOSPACE; pt.textSize = m * 0.5f; pt.color = Color.rgb(90, 90, 90)
                specs?.let { c.drawText(it, side.toFloat(), (h + m + m * 1.95f), pt) }
                date?.let { pt.textAlign = Paint.Align.RIGHT; c.drawText(it, (out.width - side).toFloat(), (h + m + m * 1.05f), pt) }
            }
            FrameStyle.PAPER -> {
                pt.color = Color.argb(18, 80, 60, 30)
                val r = Random(3); repeat(1500) { c.drawCircle(r.nextFloat() * out.width, r.nextFloat() * out.height, 1.2f, pt) }
            }
            else -> {}
        }
        return out
    }
}
