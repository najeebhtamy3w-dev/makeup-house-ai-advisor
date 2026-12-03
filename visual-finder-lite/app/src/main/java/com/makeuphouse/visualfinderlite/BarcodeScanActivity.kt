package com.makeuphouse.visualfinderlite

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.TorchState
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.zxing.BarcodeFormat
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.min

/** Dedicated, offline scanner. An image is never captured, saved, or uploaded. */
class BarcodeScanActivity : ComponentActivity() {
    private lateinit var viewfinder: PreviewView
    private lateinit var title: TextView
    private lateinit var hint: TextView
    private lateinit var torch: Button
    private lateinit var recovery: Button
    private val ended = AtomicBoolean(false)
    private var opening = false
    private var provider: ProcessCameraProvider? = null
    private var preview: Preview? = null
    private var analysis: ImageAnalysis? = null
    private var camera: Camera? = null
    private var scanner: BarcodeScanner? = null
    private var executor: ExecutorService? = null

    private val permissionRequest = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) startPreview() else showPermissionHelp()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setResult(RESULT_CANCELED)
        createUi()
        if (hasCameraPermission()) startPreview()
        else if (savedInstanceState == null) permissionRequest.launch(Manifest.permission.CAMERA)
        else showPermissionHelp()
    }

    override fun onResume() {
        super.onResume()
        // Allows a denied user to grant CAMERA in Android settings and return to this screen.
        if (::viewfinder.isInitialized && hasCameraPermission() && recovery.visibility == View.VISIBLE) startPreview()
    }

    private fun hasCameraPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun dp(value: Float): Int = (value * resources.displayMetrics.density + .5f).toInt()

    private fun rounded(fill: Int, radius: Float): GradientDrawable = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radius).toFloat()
    }

    private fun createUi() {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        viewfinder = PreviewView(this).apply {
            scaleType = PreviewView.ScaleType.FIT_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            contentDescription = "معاينة الكاميرا"
            // CameraX maps the touch into sensor coordinates even after rotation/scale.
            setOnTouchListener { view, e ->
                if (e.actionMasked == MotionEvent.ACTION_UP) {
                    focus(e.x, e.y)
                    view.performClick()
                }
                true
            }
        }
        root.addView(viewfinder, FrameLayout.LayoutParams(-1, -1))
        root.addView(Guide(), FrameLayout.LayoutParams(-1, -1))

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
            background = rounded(0xe6271220.toInt(), 15f)
        }
        title = TextView(this).apply {
            text = "قراءة الباركود"
            setTextColor(Color.WHITE)
            textSize = 19f
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER_VERTICAL
        }
        val close = actionButton("إغلاق") { finish() }
        bar.addView(title, LinearLayout.LayoutParams(0, -1, 1f))
        bar.addView(close)
        val barParams = FrameLayout.LayoutParams(-1, -2, Gravity.TOP).apply {
            leftMargin = dp(14f)
            rightMargin = dp(14f)
            topMargin = dp(10f)
        }
        root.addView(bar, barParams)

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
            background = rounded(0xe6271220.toInt(), 19f)
        }
        hint = TextView(this).apply {
            text = "جارٍ تشغيل الكاميرا..."
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            textSize = 16f
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        bottom.addView(hint, LinearLayout.LayoutParams(-1, -2))
        torch = actionButton("تشغيل الضوء") { toggleTorch() }.apply { visibility = View.GONE }
        recovery = actionButton("إعدادات الكاميرا") { requestFromHelp() }.apply { visibility = View.GONE }
        bottom.addView(torch)
        bottom.addView(recovery)
        val bottomParams = FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
            leftMargin = dp(18f)
            rightMargin = dp(18f)
            bottomMargin = dp(15f)
        }
        root.addView(bottom, bottomParams)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            barParams.topMargin = safe.top + dp(10f)
            bottomParams.bottomMargin = safe.bottom + dp(15f)
            bar.layoutParams = barParams
            bottom.layoutParams = bottomParams
            insets
        }
        setContentView(root)
    }

    private fun actionButton(label: String, action: () -> Unit): Button = Button(this).apply {
        text = label
        isAllCaps = false
        setTextColor(0xffffe6a9.toInt())
        minHeight = dp(48f)
        minimumHeight = dp(48f)
        setPadding(dp(12f), dp(4f), dp(12f), dp(4f))
        setBackgroundColor(Color.TRANSPARENT)
        setOnClickListener { action() }
    }

    private fun showPermissionHelp() {
        hint.text = "اسمح باستخدام الكاميرا لقراءة الباركود."
        recovery.text = if (shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) "السماح بالكاميرا" else "فتح إعدادات التطبيق"
        recovery.visibility = View.VISIBLE
    }

    private fun requestFromHelp() {
        if (shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
            permissionRequest.launch(Manifest.permission.CAMERA)
        } else {
            val settings = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
            if (settings.resolveActivity(packageManager) != null) startActivity(settings)
            else permissionRequest.launch(Manifest.permission.CAMERA)
        }
    }

    private fun startPreview() {
        if (opening || provider != null || ended.get() || isFinishing) return
        opening = true
        recovery.visibility = View.GONE
        hint.text = "جارٍ تشغيل الكاميرا..."
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            if (!ended.get() && !isFinishing) {
                try {
                    val available = future.get()
                    val lens = when {
                        available.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> CameraSelector.DEFAULT_BACK_CAMERA
                        available.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> CameraSelector.DEFAULT_FRONT_CAMERA
                        else -> null
                    }
                    if (lens == null) {
                        hint.text = "لا توجد كاميرا متاحة على هذا الجهاز."
                    } else {
                        bindCamera(available, lens)
                    }
                } catch (_: SecurityException) {
                    releaseCamera()
                    showPermissionHelp()
                } catch (_: Exception) {
                    releaseCamera()
                    hint.text = "تعذّر تشغيل الكاميرا. أغلق التطبيقات التي تستخدمها ثم أعد فتح القارئ."
                } finally {
                    opening = false
                }
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun bindCamera(available: ProcessCameraProvider, selector: CameraSelector) {
        provider = available
        val livePreview = Preview.Builder().build().also {
            preview = it
            it.setSurfaceProvider(viewfinder.surfaceProvider)
        }
        val imageAnalysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(
                ResolutionStrategy(android.util.Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
            ).build())
            .build().also { analysis = it }
        val decoder = BarcodeScanning.getClient(BarcodeScannerOptions.Builder().setBarcodeFormats(
            Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E,
            Barcode.FORMAT_CODE_128, Barcode.FORMAT_CODE_39, Barcode.FORMAT_CODE_93,
            Barcode.FORMAT_ITF, Barcode.FORMAT_CODABAR, Barcode.FORMAT_QR_CODE, Barcode.FORMAT_DATA_MATRIX
        ).build()).also { scanner = it }
        val worker = Executors.newSingleThreadExecutor().also { executor = it }
        imageAnalysis.setAnalyzer(worker) { analyze(it, decoder) }
        val bound = available.bindToLifecycle(this, selector, livePreview, imageAnalysis).also { camera = it }
        torch.visibility = if (bound.cameraInfo.hasFlashUnit()) View.VISIBLE else View.GONE
        bound.cameraInfo.torchState.observe(this) { state ->
            torch.text = if (state == TorchState.ON) "إطفاء الضوء" else "تشغيل الضوء"
        }
        hint.text = "وجّه الباركود داخل الإطار. لا تحتاج إلى التقاط صورة."
    }

    private fun focus(x: Float, y: Float) {
        val bound = camera ?: return
        val point = viewfinder.meteringPointFactory.createPoint(x, y)
        val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
            .setAutoCancelDuration(3, TimeUnit.SECONDS)
            .build()
        if (bound.cameraInfo.isFocusMeteringSupported(action)) bound.cameraControl.startFocusAndMetering(action)
    }

    private fun toggleTorch() {
        val bound = camera ?: return
        if (bound.cameraInfo.hasFlashUnit()) bound.cameraControl.enableTorch(bound.cameraInfo.torchState.value != TorchState.ON)
    }

    private var lastFrame = 0L // Accessed only on the single analysis worker.
    private var analysisFrames = 0

    private fun readLuma(frame:ImageProxy):com.google.zxing.Result? {
        val plane=frame.planes.firstOrNull()?:return null
        val width=frame.width; val height=frame.height
        val buffer=plane.buffer.duplicate()
        val start=buffer.position()
        val last=start+(height-1)*plane.rowStride+(width-1)*plane.pixelStride
        if(last>=buffer.limit())return null
        val pixels=ByteArray(width*height)
        for(y in 0 until height){
            val begin=start+y*plane.rowStride
            if(plane.pixelStride==1){
                buffer.position(begin)
                buffer.get(pixels,y*width,width)
            }else for(x in 0 until width)pixels[y*width+x]=buffer.get(begin+x*plane.pixelStride)
        }
        return BarcodeReader.decodeLuma(pixels,width,height)
    }

    private fun complete(value:String,format:Int){
        runOnUiThread {
            if(!isFinishing&&ended.compareAndSet(false,true)){
                setResult(RESULT_OK,Intent().putExtra(EXTRA_BARCODE,value).putExtra(EXTRA_FORMAT,format))
                finish()
            }
        }
    }

    private fun mlFormat(format:BarcodeFormat):Int=when(format){
        BarcodeFormat.EAN_13->Barcode.FORMAT_EAN_13
        BarcodeFormat.EAN_8->Barcode.FORMAT_EAN_8
        BarcodeFormat.UPC_A->Barcode.FORMAT_UPC_A
        BarcodeFormat.UPC_E->Barcode.FORMAT_UPC_E
        BarcodeFormat.CODE_128->Barcode.FORMAT_CODE_128
        BarcodeFormat.CODE_39->Barcode.FORMAT_CODE_39
        BarcodeFormat.CODE_93->Barcode.FORMAT_CODE_93
        BarcodeFormat.ITF->Barcode.FORMAT_ITF
        BarcodeFormat.CODABAR->Barcode.FORMAT_CODABAR
        BarcodeFormat.QR_CODE->Barcode.FORMAT_QR_CODE
        BarcodeFormat.DATA_MATRIX->Barcode.FORMAT_DATA_MATRIX
        else->Barcode.FORMAT_UNKNOWN
    }
    @OptIn(ExperimentalGetImage::class)
    private fun analyze(frame: ImageProxy, decoder: BarcodeScanner) {
        val now = SystemClock.elapsedRealtime()
        if (ended.get() || now - lastFrame < 75L) {
            frame.close()
            return
        }
        lastFrame = now
        // Give the bundled model the common fast path; use fewer luminance-only passes as a second decoder.
        if(++analysisFrames % 5==0){
            val alternate=runCatching{readLuma(frame)}.getOrNull()
            if(alternate!=null&&!alternate.text.isNullOrBlank()){
                frame.close()
                complete(alternate.text,mlFormat(alternate.barcodeFormat))
                return
            }
        }
        val media = frame.image ?: run { frame.close(); return }
        val rotation = frame.imageInfo.rotationDegrees
        val width = if (rotation == 90 || rotation == 270) frame.height else frame.width
        val height = if (rotation == 90 || rotation == 270) frame.width else frame.height
        try {
            val image = InputImage.fromMediaImage(media, rotation)
            decoder.process(image).addOnCompleteListener { done ->
                try {
                    if (done.isSuccessful && !ended.get() && !isFinishing) {
                        val candidates=done.result.filter{!it.rawValue.isNullOrBlank()}
                        val hit=candidates.singleOrNull()?:candidates.mapNotNull{barcode->
                            val box=barcode.boundingBox?:return@mapNotNull null
                            val dx=abs(box.exactCenterX()/width-.5f)
                            val dy=abs(box.exactCenterY()/height-.5f)
                            if(dx>.40f||dy>.23f)null else barcode to (dx*dx+dy*dy)
                        }.minByOrNull{it.second}?.first
                        hit?.rawValue?.let{complete(it,hit.format)}
                    }
                } finally {
                    frame.close()
                }
            }
        } catch (_: Exception) {
            frame.close()
        }
    }

    private fun releaseCamera() {
        val input = analysis
        val live = preview
        input?.clearAnalyzer()
        if (input != null && live != null) provider?.unbind(live, input)
        analysis = null
        preview = null
        provider = null
        camera = null
        scanner?.close()
        scanner = null
        executor?.shutdown()
        executor = null
    }

    override fun onDestroy() {
        ended.set(true)
        releaseCamera()
        super.onDestroy()
    }

    private inner class Guide : View(this@BarcodeScanActivity) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
        override fun onDraw(canvas: Canvas) {
            val span = min(width * .85f, dp(540f).toFloat())
            val tall = min(height * .34f, dp(240f).toFloat())
            val box = RectF((width - span) / 2, (height - tall) / 2, (width + span) / 2, (height + tall) / 2)
            paint.color = 0x92000000.toInt()
            paint.style = Paint.Style.FILL
            canvas.drawRect(0f, 0f, width.toFloat(), box.top, paint)
            canvas.drawRect(0f, box.bottom, width.toFloat(), height.toFloat(), paint)
            canvas.drawRect(0f, box.top, box.left, box.bottom, paint)
            canvas.drawRect(box.right, box.top, width.toFloat(), box.bottom, paint)
            paint.style = Paint.Style.STROKE
            paint.color = 0xffffe6a9.toInt()
            paint.strokeWidth = dp(2f).toFloat()
            canvas.drawRoundRect(box, dp(12f).toFloat(), dp(12f).toFloat(), paint)
            paint.color = 0xffe4c271.toInt()
            paint.strokeWidth = dp(1f).toFloat()
            canvas.drawLine(box.left + dp(10f), box.centerY(), box.right - dp(10f), box.centerY(), paint)
        }
    }

    companion object {
        const val EXTRA_BARCODE = "com.makeuphouse.visualfinderlite.BARCODE_VALUE"
        const val EXTRA_FORMAT = "com.makeuphouse.visualfinderlite.BARCODE_FORMAT"
    }
}
