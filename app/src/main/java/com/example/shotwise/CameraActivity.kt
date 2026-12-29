package com.example.shotwise

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import java.io.File

class CameraActivity : ComponentActivity() {
    private lateinit var preview: PreviewView
    private lateinit var overlay: Overlay
    private lateinit var stage: FrameLayout
    private lateinit var hint: TextView
    private var camera: Camera? = null
    private var capture: ImageCapture? = null
    private var front = false
    private var flash = false
    private var ratio = 0
    private var poseIndex = -1
    private var exposure = 0
    private var advice: Advice? = null
    private var tracker: Tracker? = null
    private var offsetX = 0f
    private var offsetY = 0f
    private val ratios = listOf("3:4" to 3f / 4, "4:5" to 4f / 5, "1:1" to 1f, "9:16" to 9f / 16)
    private val handler = Handler(Looper.getMainLooper())
    private val trackW = 90
    private var trackH = 120

    private val askCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) {
            bind()
        } else {
            hint.text = "Camera permission is needed to take photos."
        }
    }
    private val pick = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) {
        if (it != null) edit(it)
    }

    private val track = object : Runnable {
        override fun run() {
            step()
            handler.postDelayed(this, 150)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        preview = PreviewView(this).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE }
        overlay = Overlay(this).apply { onDrawn = { setTarget(it) } }
        stage = FrameLayout(this).apply { addView(preview); addView(overlay) }
        hint = TextView(this).apply {
            textSize = 18f
            setLines(2) // fixed height, so a longer hint never resizes the preview
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(16, 24, 16, 24)
            setOnClickListener { applyZoom() }
        }
        val tools = row(
            button("Auto frame") { autoFrame() },
            button("Clear") { clear(); camera?.cameraControl?.setZoomRatio(1f) },
            button("Pose") { b ->
                poseIndex = if (poseIndex == POSES.lastIndex) -1 else poseIndex + 1
                overlay.pose = POSES.getOrNull(poseIndex)
                b.text = overlay.pose?.name ?: "Pose"
            },
            button("3:4") { b -> ratio = (ratio + 1) % ratios.size; b.text = ratios[ratio].first; layoutStage() },
            button("Flash off") { b ->
                flash = !flash
                b.text = if (flash) "Flash on" else "Flash off"
                capture?.flashMode = if (flash) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
            },
            button("EV −") { expose(-1) },
            button("EV +") { expose(1) },
        )
        val shutter = row(
            button("Import") { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            button("● SHOOT") { shoot() },
            button("Flip") { front = !front; bind() },
        )
        val holder = FrameLayout(this).apply { addView(stage) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            fitsSystemWindows = true
            addView(hint)
            addView(holder, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(tools)
            addView(shutter)
        }
        setContentView(root)
        holder.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (r - l != or - ol || b - t != ob - ot) holder.post { layoutStage() }
        }
    }

    override fun onResume() { super.onResume(); handler.post(track) }
    override fun onPause() { handler.removeCallbacks(track); super.onPause() }

    private fun button(label: String, action: (Button) -> Unit) =
        Button(this).apply { text = label; setOnClickListener { action(this) } }

    private fun row(vararg views: View): View {
        val line = LinearLayout(this).apply { gravity = Gravity.CENTER }
        views.forEach { line.addView(it) }
        return HorizontalScrollView(this).apply { isFillViewport = true; addView(line) }
    }

    /** Sizes the preview to the chosen shape, so what you see is what gets saved. */
    private fun layoutStage() {
        val holder = stage.parent as View
        if (holder.width == 0) return
        val r = ratios[ratio].second
        var w = holder.width
        var h = (w / r).toInt()
        if (h > holder.height) { h = holder.height; w = (h * r).toInt() }
        stage.layoutParams = FrameLayout.LayoutParams(w, h, Gravity.CENTER)
        trackH = (trackW / r).toInt()
        clear()
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) stage.post { bind() }
        else askCamera.launch(Manifest.permission.CAMERA)
    }

    private fun bind() {
        clear()
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get()
            val viewPort = preview.viewPort ?: return@addListener
            val view = Preview.Builder().build().also { it.setSurfaceProvider(preview.surfaceProvider) }
            val shot = ImageCapture.Builder()
                .setFlashMode(if (flash) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF)
                .build()
            val selector = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            val group = UseCaseGroup.Builder().setViewPort(viewPort).addUseCase(view).addUseCase(shot).build()
            try {
                provider.unbindAll()
                camera = provider.bindToLifecycle(this, selector, group)
                capture = shot
                exposure = 0
            } catch (e: Exception) {
                hint.text = "Could not open that camera."
            }
        }, mainExecutor)
    }

    private fun expose(step: Int) {
        val cam = camera ?: return
        val range = cam.cameraInfo.exposureState.exposureCompensationRange
        exposure = (exposure + step).coerceIn(range.lower, range.upper)
        cam.cameraControl.setExposureCompensationIndex(exposure)
    }

    private fun clear() {
        tracker = null
        advice = null
        overlay.frame = null
        overlay.ready = false
        hint.text = "Tap Auto frame, or drag to draw your shot"
    }

    private fun autoFrame() {
        val bitmap = preview.bitmap ?: return
        val detector = ObjectDetection.getClient(
            ObjectDetectorOptions.Builder().setDetectorMode(ObjectDetectorOptions.SINGLE_IMAGE_MODE).build()
        )
        hint.text = "Scanning…"
        detector.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { found ->
                val main = found.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }?.boundingBox
                val subject = main?.let { Box(it.left.toFloat(), it.top.toFloat(), it.right.toFloat(), it.bottom.toFloat()) }
                setTarget(Framing.suggest(subject, bitmap.width.toFloat(), bitmap.height.toFloat()))
            }
            .addOnFailureListener { hint.text = "Scan failed. Draw a frame instead." }
            .addOnCompleteListener { detector.close() }
    }

    private fun gray(): IntArray? {
        val full = preview.bitmap ?: return null
        val small = Bitmap.createScaledBitmap(full, trackW, trackH, true)
        val px = IntArray(trackW * trackH)
        small.getPixels(px, 0, trackW, 0, 0, trackW, trackH)
        return IntArray(px.size) { (Color.red(px[it]) * 3 + Color.green(px[it]) * 6 + Color.blue(px[it])) / 10 }
    }

    private fun setTarget(box: Box) {
        overlay.frame = box
        val g = gray() ?: return
        val t = Tracker(trackW, trackH)
        t.start(g, (box.cx / overlay.width * trackW).toInt(), (box.cy / overlay.height * trackH).toInt())
        offsetX = box.cx - (t.x + 12) * overlay.width / trackW.toFloat()
        offsetY = box.cy - (t.y + 12) * overlay.height / trackH.toFloat()
        tracker = t
        show(box)
    }

    private fun step() {
        val t = tracker ?: return
        val old = overlay.frame ?: return
        val g = gray() ?: return
        if (!t.update(g)) { clear(); hint.text = "Lost the subject. Frame it again."; return }
        val cx = (t.x + 12) * overlay.width / trackW.toFloat() + offsetX
        val cy = (t.y + 12) * overlay.height / trackH.toFloat() + offsetY
        val box = Box(cx - old.w / 2, cy - old.h / 2, cx + old.w / 2, cy + old.h / 2)
        overlay.frame = box
        show(box)
    }

    private fun show(box: Box) {
        val a = Framing.advise(box, overlay.width.toFloat(), overlay.height.toFloat())
        advice = a
        overlay.ready = a.ready
        hint.text = a.text
    }

    private fun applyZoom() {
        val a = advice ?: return
        val cam = camera ?: return
        if (!a.centered || a.ready) return
        val state = cam.cameraInfo.zoomState.value ?: return
        cam.cameraControl.setZoomRatio((state.zoomRatio * a.zoom).coerceAtMost(state.maxZoomRatio))
        clear()
        hint.text = "Zoomed. Shoot when ready."
    }

    private fun shoot() {
        val shot = capture ?: return
        shot.takePicture(mainExecutor, object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                try {
                    val raw = image.toBitmap()
                    val m = Matrix().apply {
                        postRotate(image.imageInfo.rotationDegrees.toFloat())
                        if (front) postScale(-1f, 1f)
                    }
                    val c = image.cropRect
                    val out = Bitmap.createBitmap(raw, c.left, c.top, c.width(), c.height(), m, true)
                    val file = File(cacheDir, "shot.jpg")
                    file.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 97, it) }
                    edit(Uri.fromFile(file))
                } finally {
                    image.close()
                }
            }

            override fun onError(e: ImageCaptureException) {
                Toast.makeText(this@CameraActivity, "Capture failed", Toast.LENGTH_SHORT).show()
            }
        })
    }

    private fun edit(uri: Uri) = startActivity(Intent(this, EditorActivity::class.java).setData(uri))
}
