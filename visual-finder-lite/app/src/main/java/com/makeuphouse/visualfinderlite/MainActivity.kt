package com.makeuphouse.visualfinderlite

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Bundle
import android.provider.MediaStore
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.makeuphouse.visualfinderlite.lens.GoogleLens
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val vm: MainViewModel by viewModels()

    private lateinit var preview: ImageView
    private lateinit var previewEmpty: TextView
    private lateinit var progress: View
    private lateinit var progressText: TextView
    private lateinit var btnSearch: Button
    private lateinit var btnLens: Button
    private lateinit var btnCapture: Button
    private lateinit var btnGallery: Button
    private lateinit var errorBox: View
    private lateinit var errorText: TextView
    private lateinit var btnManual: Button
    private var shownPath: String? = null

    private val productCameraPermission=registerForActivityResult(ActivityResultContracts.RequestPermission()){ allowed->
        if(allowed)capture() else Toast.makeText(this,"لم يُسمح بتصوير المنتج. يمكنك اختيار صورة من المعرض.",Toast.LENGTH_LONG).show()
    }

    // Retain full-resolution product photography separately from the live scanner.
    private val takePicture = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        vm.onCaptureResult(ok)
    }

    // Android Photo Picker: no storage permission needed.
    private val pickImage = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        vm.onPicked(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        setTheme(R.style.Theme_VisualFinder)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        val root = findViewById<View>(R.id.root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.updatePadding(top = b.top, bottom = b.bottom, left = b.left, right = b.right); insets
        }

        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = confirmExit()
        })
        preview = findViewById(R.id.preview)
        previewEmpty = findViewById(R.id.previewEmpty)
        progress = findViewById(R.id.progress)
        progressText = findViewById(R.id.progressText)
        btnSearch = findViewById(R.id.btnSearch)
        btnLens = findViewById(R.id.btnLens)
        btnCapture = findViewById(R.id.btnCapture)
        btnGallery = findViewById(R.id.btnGallery)
        errorBox = findViewById(R.id.errorBox)
        errorText = findViewById(R.id.errorText)
        btnManual = findViewById(R.id.btnManual)

        val controls = btnGallery.parent as android.view.ViewGroup
        fun extra(label:String,action:()->Unit){controls.addView(Button(this,null,0,R.style.Btn_Outline).apply{text=label;setOnClickListener{action()}})}
        extra("من الملفات"){pickFile.launch(arrayOf("image/*"))}
        extra("البحث بالاسم أو الباركود"){
            val query=android.widget.EditText(this).apply{hint="اسم المنتج أو الباركود";setSingleLine(true)}
            android.app.AlertDialog.Builder(this).setTitle("بحث مستقل").setView(query)
                .setPositiveButton("Google"){_,_->textSearch(query.text.toString(),true)}
                .setNeutralButton("Yandex"){_,_->textSearch(query.text.toString(),false)}.setNegativeButton("إلغاء",null).show()
        }
        extra("العودة إلى الرئيسية"){finish()}

        findViewById<Button>(R.id.btnExit).setOnClickListener { confirmExit() }
        btnCapture.setOnClickListener { capture() }
        btnGallery.setOnClickListener { pick() }
        btnSearch.setOnClickListener { vm.search() }
        btnLens.setOnClickListener { vm.lens() }
        findViewById<Button>(R.id.btnRetry).setOnClickListener { retry() }
        btnManual.setOnClickListener { vm.manualFallback() }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { vm.state.collect(::render) }
                launch { vm.eventFlow.collect(::handle) }
            }
        }
    }

    private val pickFile=registerForActivityResult(ActivityResultContracts.OpenDocument()){uri->vm.onPicked(uri)}
    private fun textSearch(value:String,google:Boolean){
        val query=value.trim()
        if(query.isEmpty()){Toast.makeText(this,R.string.search_query_required,Toast.LENGTH_LONG).show();return}
        if(!com.makeuphouse.visualfinderlite.util.Network.isOnline(this)){Toast.makeText(this,R.string.err_no_internet,Toast.LENGTH_LONG).show();return}
        startActivity(SearchActivity.results(this,if(google)GoogleLens.textImages(query)else "https://yandex.com/images/search?text="+android.net.Uri.encode(query)))
    }
    private fun confirmExit() {
        android.app.AlertDialog.Builder(this).setMessage(R.string.exit_confirm)
            .setPositiveButton(R.string.exit_app) { _, _ -> finish() }
            .setNegativeButton(R.string.exit_cancel, null).show()
    }

    private fun capture() {
        if(androidx.core.content.ContextCompat.checkSelfPermission(this,android.Manifest.permission.CAMERA)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
            productCameraPermission.launch(android.Manifest.permission.CAMERA);return
        }
        val probe = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
        if (probe.resolveActivity(packageManager) == null) { vm.noCamera(); return }
        try { takePicture.launch(vm.newCaptureUri()) } catch (e: ActivityNotFoundException) { vm.onCaptureResult(false); vm.noCamera() }
    }

    private fun pick() {
        pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    private fun retry() {
        val e = vm.state.value.error
        vm.dismissError()
        when (e) {
            MainViewModel.Error.DECODE, MainViewModel.Error.NO_CAMERA, MainViewModel.Error.STORAGE -> Unit
            else -> vm.search()
        }
    }

    private fun render(s: MainViewModel.UiState) {
        val has = s.imagePath != null
        if (s.imagePath != shownPath) {
            shownPath = s.imagePath
            if (has) {
                val opts = BitmapFactory.Options().apply { inSampleSize = 1 }
                preview.setImageBitmap(BitmapFactory.decodeFile(s.imagePath, opts))
            } else preview.setImageDrawable(null)
        }
        preview.visibility = if (has) View.VISIBLE else View.GONE
        previewEmpty.visibility = if (has) View.GONE else View.VISIBLE
        btnSearch.visibility = if (has) View.VISIBLE else View.GONE
        btnLens.visibility = btnSearch.visibility
        btnCapture.setText(if (has) R.string.btn_recapture else R.string.btn_capture)
        btnGallery.setText(if (has) R.string.btn_other_image else R.string.btn_gallery)

        val busy = s.busy != null
        progress.visibility = if (busy) View.VISIBLE else View.GONE
        progressText.setText(if (s.busy == MainViewModel.Busy.UPLOADING) R.string.status_uploading else R.string.status_preparing)
        btnSearch.isEnabled = !busy; btnLens.isEnabled = !busy; btnCapture.isEnabled = !busy; btnGallery.isEnabled = !busy

        errorBox.visibility = if (s.error != null) View.VISIBLE else View.GONE
        s.error?.let {
            errorText.setText(when (it) {
                MainViewModel.Error.NO_INTERNET -> R.string.err_no_internet
                MainViewModel.Error.UPLOAD -> R.string.err_upload
                MainViewModel.Error.TIMEOUT -> R.string.err_timeout
                MainViewModel.Error.DECODE -> R.string.err_decode
                MainViewModel.Error.STORAGE -> R.string.err_storage
                MainViewModel.Error.NO_CAMERA -> R.string.err_no_camera
            })
        }
        btnManual.visibility = if (s.canFallback) View.VISIBLE else View.GONE
        findViewById<Button>(R.id.btnRetry).visibility =
            if (s.error == MainViewModel.Error.DECODE || s.error == MainViewModel.Error.NO_CAMERA) View.GONE else View.VISIBLE
    }

    private fun openLens(image: android.net.Uri) {
        runCatching {
            getSystemService(android.content.ClipboardManager::class.java)
                .setPrimaryClip(android.content.ClipData.newPlainText("lens", GoogleLens.INSTAGRAM_QUERY))
        }
        if (GoogleLens.canShare(this)) {
            try {
                startActivity(GoogleLens.shareIntent(image))
                Toast.makeText(this, R.string.lens_app_hint, Toast.LENGTH_LONG).show()
                return
            } catch (_: ActivityNotFoundException) { /* fall through to the web */ }
        }
        startActivity(SearchActivity.googleImage(this, image, prepared = true))
    }

    private fun handle(e: MainViewModel.Event) {
        when (e) {
            is MainViewModel.Event.OpenYandex -> startActivity(SearchActivity.yandexImage(this, e.imageUri, prepared = true))
            is MainViewModel.Event.OpenManual -> startActivity(SearchActivity.manual(this, e.imageUri))
            is MainViewModel.Event.OpenLens -> openLens(e.imageUri)
            is MainViewModel.Event.Toast -> Toast.makeText(this, e.resId, Toast.LENGTH_SHORT).show()
        }
    }
}
