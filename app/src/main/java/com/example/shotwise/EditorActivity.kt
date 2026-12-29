package com.example.shotwise

import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.random.Random

/** saturation, contrast, red gain, blue gain, lifted blacks */
private class Look(val name: String, val s: Float, val c: Float, val r: Float, val b: Float, val lift: Float)

private val LOOKS = listOf(
    Look("Original", 1f, 1f, 1f, 1f, 0f),
    Look("Amber", 1.05f, 0.95f, 1.1f, 0.88f, 12f),
    Look("Coast", 0.9f, 1.05f, 0.92f, 1.1f, 6f),
    Look("Faded", 0.7f, 0.85f, 1.03f, 0.97f, 28f),
    Look("Punch", 1.3f, 1.18f, 1f, 1f, 0f),
    Look("Silver", 0f, 1.1f, 1f, 1f, 4f),
)

class EditorActivity : ComponentActivity() {
    private lateinit var source: Bitmap
    private lateinit var small: Bitmap
    private lateinit var image: ImageView
    private var look = LOOKS[0]
    private var frame = 0
    private var stamp = false
    private val frames = listOf("No frame", "White", "Black", "Paper")
    private val values = intArrayOf(50, 50, 50, 50, 0, 0) // exposure, contrast, colour, warmth, grain, vignette

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        source = try {
            load(intent.data!!)
        } catch (e: Exception) {
            Toast.makeText(this, "Could not open that photo", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        val k = 1080f / max(source.width, source.height)
        small = if (k < 1) Bitmap.createScaledBitmap(source, (source.width * k).toInt(), (source.height * k).toInt(), true) else source

        image = ImageView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            fitsSystemWindows = true
            addView(image, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        listOf("Exposure", "Contrast", "Colour", "Warmth", "Grain", "Vignette").forEachIndexed { i, name ->
            val line = LinearLayout(this)
            line.addView(TextView(this).apply { text = name; setTextColor(Color.WHITE); setPadding(24, 0, 0, 0) }, LinearLayout.LayoutParams(220, -2))
            line.addView(SeekBar(this).apply {
                max = 100
                progress = values[i]
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar, p: Int, user: Boolean) { values[i] = p; refresh() }
                    override fun onStartTrackingTouch(s: SeekBar) {}
                    override fun onStopTrackingTouch(s: SeekBar) {}
                })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            root.addView(line)
        }
        val looks = LinearLayout(this)
        LOOKS.forEach { l -> looks.addView(button(l.name) { look = l; refresh() }) }
        root.addView(HorizontalScrollView(this).apply { addView(looks) })
        val actions = LinearLayout(this).apply { gravity = Gravity.CENTER }
        actions.addView(button("No frame") { b -> frame = (frame + 1) % frames.size; b.text = frames[frame]; refresh() })
        actions.addView(button("Date off") { b -> stamp = !stamp; b.text = if (stamp) "Date on" else "Date off"; refresh() })
        actions.addView(button("Save") { if (save() != null) Toast.makeText(this, "Saved to Pictures/Shotwise", Toast.LENGTH_SHORT).show() })
        actions.addView(button("Share") {
            val uri = save() ?: return@button
            val send = Intent(Intent.ACTION_SEND).setType("image/jpeg")
                .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(send, "Share photo"))
        })
        root.addView(HorizontalScrollView(this).apply { isFillViewport = true; addView(actions) })
        setContentView(root)
        refresh()
    }

    private fun button(label: String, action: (Button) -> Unit) =
        Button(this).apply { text = label; setOnClickListener { action(this) } }

    private fun load(uri: Uri): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = max(info.size.width, info.size.height)
            if (longest > 4096) {
                val k = 4096f / longest
                decoder.setTargetSize((info.size.width * k).toInt(), (info.size.height * k).toInt())
            }
        }

    private fun refresh() = image.setImageBitmap(render(small))

    private fun render(input: Bitmap): Bitmap {
        val w = input.width
        val h = input.height
        val side = if (frame == 0) 0 else w / 20
        val bottom = if (frame == 3) w / 6 else side
        val out = Bitmap.createBitmap(w + side * 2, h + side + bottom, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(listOf(Color.BLACK, Color.WHITE, Color.BLACK, Color.rgb(240, 233, 218))[frame])

        val exposure = 1f + (values[0] - 50) / 100f
        val contrast = look.c * (1f + (values[1] - 50) / 125f)
        val warmth = (values[3] - 50) / 300f
        val shift = 128f * (1 - contrast) + look.lift
        val matrix = ColorMatrix().apply { setSaturation(look.s * values[2] / 50f) }
        matrix.postConcat(ColorMatrix(floatArrayOf(
            contrast * exposure * (look.r + warmth), 0f, 0f, 0f, shift,
            0f, contrast * exposure, 0f, 0f, shift,
            0f, 0f, contrast * exposure * (look.b - warmth), 0f, shift,
            0f, 0f, 0f, 1f, 0f,
        )))
        c.drawBitmap(input, side.toFloat(), side.toFloat(), Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(matrix) })

        val l = side.toFloat()
        val t = side.toFloat()
        if (values[5] > 0) {
            val edge = Color.argb(values[5] * 2, 0, 0, 0)
            val paint = Paint().apply {
                shader = RadialGradient(l + w / 2f, t + h / 2f, max(w, h) * 0.7f,
                    intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, edge), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
            }
            c.drawRect(l, t, l + w, t + h, paint)
        }
        if (values[4] > 0) {
            val random = Random(7)
            val noise = IntArray(256 * 256) { val v = random.nextInt(256); Color.rgb(v, v, v) }
            val tile = Bitmap.createBitmap(noise, 256, 256, Bitmap.Config.ARGB_8888)
            val paint = Paint().apply {
                shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                alpha = values[4] * 6 / 10
            }
            c.drawRect(l, t, l + w, t + h, paint)
        }
        if (stamp) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(255, 150, 40)
                textSize = w / 24f
                textAlign = Paint.Align.RIGHT
            }
            c.drawText(SimpleDateFormat("yy MM dd", Locale.US).format(Date(takenAt())), l + w - w / 25f, t + h - w / 25f, paint)
        }
        return out
    }

    /** Date the photo was taken, falling back to now. */
    private fun takenAt(): Long = try {
        contentResolver.query(intent.data!!, arrayOf(MediaStore.Images.Media.DATE_TAKEN), null, null, null)?.use {
            if (it.moveToFirst() && it.getLong(0) > 0) it.getLong(0) else null
        } ?: System.currentTimeMillis()
    } catch (e: Exception) {
        System.currentTimeMillis()
    }

    private fun save(): Uri? {
        val details = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "shotwise_${System.currentTimeMillis()}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Shotwise")
        }
        return try {
            val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, details)!!
            contentResolver.openOutputStream(uri)!!.use { render(source).compress(Bitmap.CompressFormat.JPEG, 95, it) }
            uri
        } catch (e: Exception) {
            Toast.makeText(this, "Could not save the photo", Toast.LENGTH_LONG).show()
            null
        }
    }
}
