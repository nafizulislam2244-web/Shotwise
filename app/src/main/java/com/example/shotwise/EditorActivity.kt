package com.example.shotwise

import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max

private class Slider(
    val name: String, val min: Float, val max: Float,
    val get: (EditParams) -> Float, val set: (EditParams, Float) -> EditParams,
)

private fun List<Float>.with(i: Int, v: Float) = toMutableList().also { it[i] = v }

private val GROUPS: List<Pair<String, List<Slider>>> = listOf(
    "Light" to listOf(
        Slider("Exposure", -1f, 1f, { it.exposure }, { p, v -> p.copy(exposure = v) }),
        Slider("Contrast", -1f, 1f, { it.contrast }, { p, v -> p.copy(contrast = v) }),
        Slider("Highlights", -1f, 1f, { it.highlights }, { p, v -> p.copy(highlights = v) }),
        Slider("Shadows", -1f, 1f, { it.shadows }, { p, v -> p.copy(shadows = v) }),
        Slider("Whites", -1f, 1f, { it.whites }, { p, v -> p.copy(whites = v) }),
        Slider("Blacks", -1f, 1f, { it.blacks }, { p, v -> p.copy(blacks = v) }),
        Slider("Fade", 0f, 1f, { it.fade }, { p, v -> p.copy(fade = v) }),
        Slider("Temp", -1f, 1f, { it.temperature }, { p, v -> p.copy(temperature = v) }),
        Slider("Tint", -1f, 1f, { it.tint }, { p, v -> p.copy(tint = v) }),
    ),
    "Colour" to listOf(
        Slider("Saturation", -1f, 1f, { it.saturation }, { p, v -> p.copy(saturation = v) }),
        Slider("Vibrance", -1f, 1f, { it.vibrance }, { p, v -> p.copy(vibrance = v) }),
        Slider("Shadow hue", 0f, 360f, { it.shadowHue }, { p, v -> p.copy(shadowHue = v) }),
        Slider("Shadow tint", 0f, 1f, { it.shadowSat }, { p, v -> p.copy(shadowSat = v) }),
        Slider("High. hue", 0f, 360f, { it.highlightHue }, { p, v -> p.copy(highlightHue = v) }),
        Slider("High. tint", 0f, 1f, { it.highlightSat }, { p, v -> p.copy(highlightSat = v) }),
        Slider("Curve low", -1f, 1f, { it.curveShadow }, { p, v -> p.copy(curveShadow = v) }),
        Slider("Curve mid", -1f, 1f, { it.curveMid }, { p, v -> p.copy(curveMid = v) }),
        Slider("Curve high", -1f, 1f, { it.curveHigh }, { p, v -> p.copy(curveHigh = v) }),
    ),
    "HSL" to HSL_BANDS.indices.flatMap { i ->
        val band = HSL_BANDS[i]
        listOf(
            Slider("$band hue", -1f, 1f, { it.hslHue[i] }, { p, v -> p.copy(hslHue = p.hslHue.with(i, v)) }),
            Slider("$band sat", -1f, 1f, { it.hslSat[i] }, { p, v -> p.copy(hslSat = p.hslSat.with(i, v)) }),
            Slider("$band light", -1f, 1f, { it.hslLum[i] }, { p, v -> p.copy(hslLum = p.hslLum.with(i, v)) }),
        )
    },
    "Effects" to listOf(
        Slider("Grain", 0f, 1f, { it.grain }, { p, v -> p.copy(grain = v) }),
        Slider("Halation", 0f, 1f, { it.halation }, { p, v -> p.copy(halation = v) }),
        Slider("Glow", 0f, 1f, { it.glow }, { p, v -> p.copy(glow = v) }),
        Slider("Light leak", 0f, 1f, { it.lightLeak }, { p, v -> p.copy(lightLeak = v) }),
        Slider("Scratches", 0f, 1f, { it.scratches }, { p, v -> p.copy(scratches = v) }),
        Slider("Dust", 0f, 1f, { it.dust }, { p, v -> p.copy(dust = v) }),
        Slider("Motion", 0f, 1f, { it.motion }, { p, v -> p.copy(motion = v) }),
        Slider("Vignette", 0f, 1f, { it.vignette }, { p, v -> p.copy(vignette = v) }),
    ),
)

class EditorActivity : ComponentActivity() {
    private lateinit var source: Bitmap
    private lateinit var image: ImageView
    private lateinit var panel: LinearLayout
    private var params = EditParams()
    private var group = 0
    private var busy = false
    private var taken = 0L
    private val worker = Executors.newSingleThreadExecutor()
    private val latest = AtomicInteger()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        source = try {
            load(intent.data!!)
        } catch (e: Exception) {
            Toast.makeText(this, "Could not open that photo", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        taken = takenAt()
        savedInstanceState?.getString("params")?.let { params = EditParams.fromJson(it) }

        image = ImageView(this)
        panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val looks = row(FILM_LOOKS.map { look ->
            button(look.name) {
                // keep the chosen frame and date stamp when switching looks
                params = look.params.copy(frame = params.frame, dateStamp = params.dateStamp)
                showPanel(); refresh()
            }
        })
        val tabs = row(GROUPS.mapIndexed { i, g -> button(g.first) { group = i; showPanel() } })
        val actions = row(listOf(
            button("Frame: ${params.frame.label}") { b ->
                params = params.copy(frame = FrameStyle.values()[(params.frame.ordinal + 1) % FrameStyle.values().size])
                b.text = "Frame: ${params.frame.label}"; refresh()
            },
            button("Date") { params = params.copy(dateStamp = !params.dateStamp); refresh() },
            button("Save") { export(share = false) },
            button("Share") { export(share = true) },
        ))

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            addView(image, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(ScrollView(this@EditorActivity).apply { addView(panel) },
                LinearLayout.LayoutParams(-1, (resources.displayMetrics.heightPixels * 0.22f).toInt()))
            addView(tabs); addView(looks); addView(actions)
        }
        setContentView(root)
        root.padForSystemBars()
        showPanel()
        refresh()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("params", params.toJson())
    }

    override fun onDestroy() { worker.shutdown(); super.onDestroy() }

    private fun button(label: String, action: (Button) -> Unit) =
        Button(this).apply { text = label; setOnClickListener { action(this) } }

    private fun row(views: List<View>): View {
        val line = LinearLayout(this).apply { gravity = Gravity.CENTER }
        views.forEach { line.addView(it) }
        return HorizontalScrollView(this).apply { isFillViewport = true; addView(line) }
    }

    private fun showPanel() {
        panel.removeAllViews()
        GROUPS[group].second.forEach { slider ->
            val line = LinearLayout(this)
            line.addView(TextView(this).apply { text = slider.name; setTextColor(Color.WHITE); setPadding(24, 8, 0, 8) },
                LinearLayout.LayoutParams((110 * resources.displayMetrics.density).toInt(), -2))
            line.addView(SeekBar(this).apply {
                max = 200
                progress = ((slider.get(params) - slider.min) / (slider.max - slider.min) * 200).toInt()
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar, p: Int, user: Boolean) {
                        if (!user) return
                        params = slider.set(params, slider.min + (slider.max - slider.min) * p / 200f)
                        refresh()
                    }
                    override fun onStartTrackingTouch(s: SeekBar) {}
                    override fun onStopTrackingTouch(s: SeekBar) {}
                })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            panel.addView(line)
        }
    }

    private fun load(uri: Uri): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = max(info.size.width, info.size.height)
            if (longest > 3072) {
                val k = 3072f / longest
                decoder.setTargetSize((info.size.width * k).toInt(), (info.size.height * k).toInt())
            }
        }

    private fun render(p: EditParams, maxSide: Int): Bitmap {
        val date = SimpleDateFormat("yy MM dd", Locale.US).format(Date(taken))
        return Develop.render(source, p, "${source.width} x ${source.height}", date, maxSide)
    }

    /** Renders off the main thread and skips any preview that a newer change has replaced. */
    private fun refresh() {
        val ticket = latest.incrementAndGet()
        val p = params
        worker.execute {
            if (ticket != latest.get()) return@execute
            val out = render(p, 900)
            runOnUiThread { if (ticket == latest.get()) image.setImageBitmap(out) }
        }
    }

    private fun export(share: Boolean) {
        if (busy) return
        busy = true
        val p = params
        Toast.makeText(this, "Developing…", Toast.LENGTH_SHORT).show()
        worker.execute {
            val uri = save(p)
            runOnUiThread {
                busy = false
                if (uri == null) {
                    Toast.makeText(this, "Could not save the photo", Toast.LENGTH_LONG).show()
                } else if (share) {
                    val send = Intent(Intent.ACTION_SEND).setType("image/jpeg")
                        .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    startActivity(Intent.createChooser(send, "Share photo"))
                } else {
                    Toast.makeText(this, "Saved to Pictures/Shotwise", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    /** Date the photo was taken, falling back to now. */
    private fun takenAt(): Long = try {
        contentResolver.query(intent.data!!, arrayOf(MediaStore.Images.Media.DATE_TAKEN), null, null, null)?.use {
            if (it.moveToFirst() && it.getLong(0) > 0) it.getLong(0) else null
        } ?: System.currentTimeMillis()
    } catch (e: Exception) {
        System.currentTimeMillis()
    }

    private fun save(p: EditParams): Uri? {
        val details = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "shotwise_${System.currentTimeMillis()}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Shotwise")
        }
        return try {
            val out = render(p, 0)
            val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, details)!!
            contentResolver.openOutputStream(uri)!!.use { out.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            uri
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }
}
