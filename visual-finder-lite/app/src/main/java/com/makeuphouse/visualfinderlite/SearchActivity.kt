package com.makeuphouse.visualfinderlite

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import android.view.View
import android.webkit.DownloadListener
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import com.makeuphouse.visualfinderlite.image.ImagePreparer
import com.makeuphouse.visualfinderlite.lens.GoogleLens
import com.makeuphouse.visualfinderlite.web.ImageDownloader
import com.makeuphouse.visualfinderlite.web.ImageSniffer
import com.makeuphouse.visualfinderlite.yandex.YandexContract
import com.makeuphouse.visualfinderlite.yandex.YandexUploader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Shows the ORIGINAL Yandex pages (no redesign) inside a hardened WebView and adds what a bare
 * WebView lacks: saving images (Yandex's ↓ button opens the original image in a new tab, which a
 * WebView would otherwise ignore), long-press "save image", file-chooser auto-attach for the
 * manual fallback, CAPTCHA hint, error page, back/reload/open-in-browser/home.
 */
class SearchActivity : ComponentActivity() {

    private lateinit var web: WebView
    private lateinit var banner: TextView
    private lateinit var errorBox: View
    private lateinit var pageProgress: ProgressBar
    private var downloadingImage = false
    private var touchX=0f
    private var touchY=0f
    private var pendingImage: Uri? = null       // manual mode: image to auto-attach once
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private lateinit var lensPhone: Button
    private var imageSearchRunning = false
    private var preparedSearch: Uri? = null
    private lateinit var ua: String   // read on the main thread only

    private val chooser = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        fileCallback?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(r.resultCode, r.data))
        fileCallback = null
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_search)
        val root = findViewById<View>(R.id.root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            v.updatePadding(top = b.top, bottom = b.bottom, left = b.left, right = b.right); insets
        }
        web = findViewById(R.id.web)
        banner = findViewById(R.id.banner)
        errorBox = findViewById(R.id.errorBox)
        pageProgress = findViewById(R.id.pageProgress)
        lensPhone = findViewById(R.id.btnLensPhone)
        val mode = intent.getStringExtra(EXTRA_MODE)
        if (mode == MODE_GOOGLE) {
            lensPhone.visibility = View.VISIBLE
            lensPhone.setOnClickListener { googlePhoneFallback() }
        }

        web.settings.apply {
            javaScriptEnabled = true          // required by Yandex Images
            domStorageEnabled = true
            allowFileAccess = false           // security: no file:// access
            allowContentAccess = false
            setSupportMultipleWindows(true)   // to catch target=_blank (Yandex "download" button)
            javaScriptCanOpenWindowsAutomatically = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            safeBrowsingEnabled = true
            builtInZoomControls = true; displayZoomControls = false
        }
        if (mode == MODE_GOOGLE) web.settings.userAgentString = GoogleLens.desktopUserAgent(web.settings.userAgentString)
        ua = web.settings.userAgentString
        // No addJavascriptInterface: no JS bridge at all.
        web.webViewClient = Client()
        web.webChromeClient = Chrome()
        web.setDownloadListener(Downloads())
        web.setOnTouchListener{_,event->if(event.actionMasked==android.view.MotionEvent.ACTION_DOWN){touchX=event.x;touchY=event.y};false}
        web.setOnLongClickListener { onLongPress() }

        findViewById<Button>(R.id.navBack).setOnClickListener { goBack() }
        findViewById<Button>(R.id.navReload).setOnClickListener { reload() }
        findViewById<Button>(R.id.btnErrorRetry).setOnClickListener { reload() }
        findViewById<Button>(R.id.navBrowser).setOnClickListener { openExternal(web.url ?: startUrl()) }
        findViewById<Button>(R.id.navHome).setOnClickListener {
            startActivity(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            finish()
        }
        if (intent.hasExtra("excelToken")) {
            val toolbar = findViewById<Button>(R.id.navHome).parent as android.view.ViewGroup
            toolbar.addView(Button(this).apply { text = "المنتج"; setOnClickListener { finish() } })
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = goBack()
        })

        if (mode == MODE_YANDEX || mode == MODE_GOOGLE) {
            preparedSearch = savedInstanceState?.getString(KEY_PREPARED)?.let { Uri.parse(it) }
            pendingImage = if (savedInstanceState?.getBoolean(KEY_CONSUMED) == true) null else preparedSearch
            if (preparedSearch != null && web.restoreState(savedInstanceState!!) != null) {
                if (mode == MODE_GOOGLE) showBanner(getString(R.string.google_lens_upload_hint))
                else showBanner(getString(R.string.hint_results))
            } else {
                beginImageSearch(mode)
            }
            return
        }
        if (mode == MODE_MANUAL) {
            pendingImage = if (savedInstanceState?.getBoolean(KEY_CONSUMED) == true) null
                else IntentCompat.getParcelableExtra(intent, EXTRA_IMAGE, Uri::class.java)
            showBanner(intent.getStringExtra(EXTRA_HINT) ?: getString(R.string.hint_manual))
        } else showBanner(getString(R.string.hint_results))

        if (savedInstanceState == null || web.restoreState(savedInstanceState) == null) web.loadUrl(startUrl())
    }

    private fun beginImageSearch(mode: String) {
        val image = IntentCompat.getParcelableExtra(intent, EXTRA_IMAGE, Uri::class.java) ?: return
        val isYandex = mode == MODE_YANDEX
        val alreadyPrepared = intent.getBooleanExtra(EXTRA_PREPARED, false)
        val started = SystemClock.elapsedRealtime()
        imageSearchRunning = true
        lensPhone.isEnabled = false
        findViewById<Button>(R.id.navBrowser).isEnabled = false
        pageProgress.visibility = View.VISIBLE
        pageProgress.isIndeterminate = true
        showBanner(getString(if (isYandex) R.string.yandex_searching else R.string.status_preparing))
        // Post after the browser is attached. No upload or bitmap work runs on the UI thread.
        web.post {
            if (isDestroyed || isFinishing) return@post
            Log.i("VFL_SEARCH", "${mode}_BROWSER_VISIBLE_MS=${SystemClock.elapsedRealtime() - started}")
            lifecycleScope.launch {
                try {
                    val file = withContext(Dispatchers.IO) { prepareSearchCopy(image, alreadyPrepared) }
                    preparedSearch = FileProvider.getUriForFile(this@SearchActivity, "$packageName.files", file)
                    if (isYandex) {
                        val result = withContext(Dispatchers.IO) {
                            runCatching { YandexContract.similarUrl(YandexUploader(ua).upload(file)) }
                        }
                        Log.i("VFL_SEARCH", "YANDEX_UPLOAD_MS=${SystemClock.elapsedRealtime() - started}")
                        result.onSuccess {
                            showBanner(getString(R.string.hint_results))
                            web.loadUrl(it)
                        }.onFailure {
                            pendingImage = preparedSearch
                            showBanner(getString(R.string.yandex_manual_after_error))
                            web.loadUrl(startUrl())
                        }
                    } else {
                        pendingImage = preparedSearch
                        showBanner(getString(R.string.google_lens_upload_hint))
                        web.loadUrl(startUrl())
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    showBanner(getString(R.string.search_image_prepare_error))
                } finally {
                    imageSearchRunning = false
                    pageProgress.isIndeterminate = false
                    lensPhone.isEnabled = preparedSearch != null
                    findViewById<Button>(R.id.navBrowser).isEnabled = true
                }
            }
        }
    }

    private fun prepareSearchCopy(image: Uri, alreadyPrepared: Boolean): File {
        val dir = File(cacheDir, "vf_web_search").apply { mkdirs() }
        val now = System.currentTimeMillis()
        dir.listFiles()?.filter { now - it.lastModified() > 24 * 60 * 60 * 1000L }?.forEach { it.delete() }
        val out = File.createTempFile("search_", ".jpg", dir)
        try {
            if (!alreadyPrepared) ImagePreparer.prepare(contentResolver, image, out).recycle()
            else contentResolver.openInputStream(image)?.use { input ->
                out.outputStream().use { input.copyTo(it) }
            } ?: throw IOException("missing image")
            if (out.length() == 0L) throw IOException("empty image")
            return out
        } catch (e: Exception) {
            out.delete()
            File(out.parentFile, out.name + ".part").delete()
            throw e
        }
    }

    private fun googlePhoneFallback() {
        val image = preparedSearch ?: return
        AlertDialog.Builder(this).setTitle(R.string.google_lens_phone).setMessage(R.string.google_lens_phone_hint)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.google_lens_phone_open) { _, _ ->
                lifecycleScope.launch {
                    lensPhone.isEnabled = false
                    try {
                        withContext(Dispatchers.IO) { saveLensCopy(image) }
                        Toast.makeText(this@SearchActivity, R.string.google_lens_phone_saved, Toast.LENGTH_LONG).show()
                        val chrome = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/"))
                            .addCategory(Intent.CATEGORY_BROWSABLE).setPackage("com.android.chrome")
                        try { startActivity(chrome) }
                        catch (_: ActivityNotFoundException) { openExternal("https://www.google.com/") }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        Toast.makeText(this@SearchActivity, R.string.err_storage, Toast.LENGTH_LONG).show()
                    } finally { lensPhone.isEnabled = true }
                }
            }.show()
    }

    private fun saveLensCopy(image: Uri) {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "VFL-Lens-${System.currentTimeMillis()}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Visual Finder Lite")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val dest = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("cannot create gallery image")
        try {
            contentResolver.openInputStream(image)?.use { input ->
                contentResolver.openOutputStream(dest)?.use { input.copyTo(it) } ?: throw IOException("cannot write image")
            } ?: throw IOException("missing image")
            val ready = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            if (contentResolver.update(dest, ready, null, null) <= 0) throw IOException("cannot publish image")
        } catch (e: Exception) {
            contentResolver.delete(dest, null, null)
            throw e
        }
    }

    private fun startUrl(): String = intent.getStringExtra(EXTRA_URL) ?: YandexContract.HOME_URL

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
        outState.putBoolean(KEY_CONSUMED, pendingImage == null)
        if (!imageSearchRunning) outState.putString(KEY_PREPARED, preparedSearch?.toString())
    }

    override fun onDestroy() {
        fileCallback?.onReceiveValue(null); fileCallback = null
        (web.parent as? android.view.ViewGroup)?.removeView(web)
        web.destroy()
        super.onDestroy()
    }

    private fun goBack() { if (web.canGoBack()) web.goBack() else finish() }
    private fun reload() {
        if (imageSearchRunning) return
        errorBox.visibility = View.GONE
        if (intent.getStringExtra(EXTRA_MODE) == MODE_GOOGLE) pendingImage = preparedSearch
        if (web.url == null) {
            val mode = intent.getStringExtra(EXTRA_MODE)
            if (mode == MODE_YANDEX || mode == MODE_GOOGLE) beginImageSearch(mode) else web.loadUrl(startUrl())
        } else web.reload()
    }

    private fun showBanner(text: String, onClick: (() -> Unit)? = null) {
        banner.text = text; banner.visibility = View.VISIBLE
        banner.setOnClickListener { if (onClick != null) onClick() else banner.visibility = View.GONE }
    }

    private fun openExternal(url: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)) }
        catch (e: ActivityNotFoundException) { Toast.makeText(this, R.string.dl_unsupported, Toast.LENGTH_SHORT).show() }
    }

    // ---------- Saving images ----------

    private fun onLongPress(): Boolean {
        val hit=web.hitTestResult
        if(com.makeuphouse.visualfinderlite.lens.GoogleImageChoice.isGooglePage(web.url.orEmpty())){
            val x=(touchX/web.width.coerceAtLeast(1)).coerceIn(0f,1f)
            val y=(touchY/web.height.coerceAtLeast(1)).coerceIn(0f,1f)
            web.evaluateJavascript(com.makeuphouse.visualfinderlite.lens.GoogleImageChoice.contextScript(x,y)){raw->
                runCatching{
                    val encoded=org.json.JSONTokener(raw).nextValue() as? String?:return@runCatching
                    val data=org.json.JSONObject(encoded)
                    val links=mutableListOf(data.optString("src"),hit.extra.orEmpty())
                    val list=data.optJSONArray("links")
                    if(list!=null)for(i in 0 until list.length())links.add(list.optString(i))
                    val original=com.makeuphouse.visualfinderlite.lens.GoogleImageChoice.original(links)
                    if(original!=null)download(original)
                    else {
                        val preview=data.optString("src").takeIf{it.startsWith("https://")||it.startsWith("data:image/")}
                        AlertDialog.Builder(this).setTitle("الصورة الأصلية غير متاحة من هذه النتيجة")
                            .setMessage("افتح معاينة النتيجة ثم اضغط مطوّلًا على الصورة الكبيرة، أو شارك الصورة من تطبيق Google إلى الباحث البصري. المعاينة الحالية قد تكون مصغّرة.")
                            .setPositiveButton("إغلاق",null)
                            .apply{if(preview!=null)setNeutralButton("استخدام المعاينة الحالية"){_,_->download(preview)}}.show()
                    }
                }.onFailure{Toast.makeText(this,"تعذر تحديد الصورة؛ افتح معاينتها ثم أعد المحاولة",Toast.LENGTH_LONG).show()}
            }
            return true
        }
        when(hit.type){
            WebView.HitTestResult.IMAGE_TYPE -> download(hit.extra?:return false)
            WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                // An image tile can link to a page. Prefer the rendered image's src, not that page.
                var handled=false
                fun use(url:String?){
                    if(!handled&&!isFinishing&&!isDestroyed){
                        handled=true
                        url?.let(::download)
                    }
                }
                val callback=Handler(Looper.getMainLooper()){message->
                    val src=message.data.getString("src")?.takeIf{
                        it.startsWith("https://",true)||it.startsWith("http://",true)||it.startsWith("data:image/",true)
                    }
                    use(src?:hit.extra)
                    true
                }
                web.requestFocusNodeHref(callback.obtainMessage())
                callback.postDelayed({use(hit.extra)},900L)
            }
            else -> return false
        }
        return true
    }

    /** A link Yandex opens in a new tab: original image ("download" ↓ / "open image") or a source site. */
    private fun onNewWindow(url: String) {
        lifecycleScope.launch {
            val isImage = ImageSniffer.urlLooksLikeImage(url) || withContext(Dispatchers.IO) { headIsImage(url) }
            if (isImage && intent.hasExtra("excelToken")) {
                download(url)
            } else if (isImage) {
                AlertDialog.Builder(this@SearchActivity)
                    .setTitle(R.string.dl_title).setMessage(R.string.dl_message)
                    .setPositiveButton(R.string.dl_save) { _, _ -> download(url) }
                    .setNeutralButton(R.string.dl_open_page) { _, _ -> web.loadUrl(url) }
                    .setNegativeButton(R.string.dl_cancel, null).show()
            } else if (url.startsWith("https://") || url.startsWith("http://")) {
                web.loadUrl(url)
            } else handleSpecialScheme(url)
        }
    }

    private fun headIsImage(url: String): Boolean = runCatching {
        if (!url.startsWith("http")) return false
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "HEAD"; c.connectTimeout = 6000; c.readTimeout = 6000
            c.setRequestProperty("User-Agent", ua)
            c.contentType.orEmpty().startsWith("image/")
        } finally { c.disconnect() }
    }.getOrDefault(false)

    private fun download(url: String) {
        if (downloadingImage) return
        if (intent.hasExtra("excelToken")) {
            AlertDialog.Builder(this).setTitle("الصورة المختارة")
                .setMessage("قارن الصورة مع صورة الصنف أولًا، ثم احفظها داخل نسخة Excel.")
                .setPositiveButton("استخدام للصنف") { _, _ -> performDownload(url, true) }
                .setNeutralButton("المعرض فقط") { _, _ -> performDownload(url, false) }
                .setNegativeButton("إلغاء", null).show()
        } else performDownload(url, false)
    }

    private fun performDownload(url: String, forProduct: Boolean) {
        if (downloadingImage) return
        downloadingImage = true
        Toast.makeText(this, R.string.dl_in_progress, Toast.LENGTH_SHORT).show()
        val referer = web.url
        lifecycleScope.launch {
            val temporary = if (forProduct) java.io.File(java.io.File(filesDir, "excel_downloads").apply { mkdirs() }, "${java.util.UUID.randomUUID()}.image") else null
            val r = withContext(Dispatchers.IO) { runCatching {
                val saved = ImageDownloader(applicationContext, ua, temporary).download(url, referer)
                if (forProduct) {
                    com.makeuphouse.visualfinderlite.excel.SessionStore(applicationContext).use { store ->
                        // Token is immutable and survives activity recreation; selected row is never consulted.
                        store.receive(intent.getStringExtra("excelToken")!!, saved.uri, url)
                    }
                }
                saved
            } }
            temporary?.delete()
            downloadingImage = false
            r.onSuccess { saved ->
                if (forProduct) { Toast.makeText(this@SearchActivity, "أُضيفت للمقارنة. اضغط اعتماد وحفظ بعد التأكد.", Toast.LENGTH_LONG).show(); setResult(RESULT_OK); finish(); return@onSuccess }
                Toast.makeText(this@SearchActivity, R.string.dl_done, Toast.LENGTH_LONG).show()
                showBanner(getString(R.string.dl_done) + "  •  " + getString(R.string.dl_view) + " ›") {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(saved.uri, saved.mime)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                    } catch (_: ActivityNotFoundException) { }
                }
            }.onFailure { e ->
                val msg = when (e) {
                    is ImageDownloader.Failure.NotImage -> R.string.dl_not_image
                    is ImageDownloader.Failure.Storage -> R.string.err_storage
                    is ImageDownloader.Failure.Unsupported -> R.string.dl_unsupported
                    else -> R.string.dl_failed
                }
                val dialog = AlertDialog.Builder(this@SearchActivity)
                if (forProduct) dialog.setMessage("تعذّر تنزيل هذه الصورة. اضغط مطوّلًا على الصورة المعروضة ثم اختر «استخدام للصنف». وإذا سبق تنزيلها، ارجع للصنف واختر «من المعرض أسفل الصورة الجديدة».")
                    .setNeutralButton("العودة للصنف"){_,_->finish()}
                else dialog.setMessage(msg)
                dialog.setPositiveButton(android.R.string.ok, null).show()
            }
        }
    }

    private inner class Downloads : DownloadListener {
        override fun onDownloadStart(url: String, userAgent: String?, cd: String?, mime: String?, length: Long) {
            if (mime?.startsWith("image/") == true || ImageSniffer.urlLooksLikeImage(url) || url.startsWith("data:image")) download(url)
            else if (url.startsWith("blob:")) Toast.makeText(this@SearchActivity, R.string.dl_unsupported, Toast.LENGTH_LONG).show()
            else openExternal(url)
        }
    }

    // ---------- Navigation ----------

    private fun handleSpecialScheme(url: String): Boolean {
        try {
            val i = if (url.startsWith("intent:")) Intent.parseUri(url, Intent.URI_INTENT_SCHEME) else Intent(Intent.ACTION_VIEW, Uri.parse(url))
            // Hardening: never let a web page target a specific/internal component.
            i.addCategory(Intent.CATEGORY_BROWSABLE); i.component = null; i.selector = null
            startActivity(i)
        } catch (e: Exception) {
            if (url.startsWith("intent:")) runCatching { Intent.parseUri(url, Intent.URI_INTENT_SCHEME).getStringExtra("browser_fallback_url") }
                .getOrNull()?.takeIf { it.startsWith("https://") }?.let { web.loadUrl(it) }
        }
        return true
    }

    private inner class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url.toString()
            return when (request.url.scheme?.lowercase()) {
                "https", "http" -> false
                "about", "data", "blob", "javascript" -> false
                else -> handleSpecialScheme(url)
            }
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            errorBox.visibility = View.GONE
            if (YandexContract.isCaptchaUrl(url)) showBanner(getString(R.string.captcha_hint))
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) errorBox.visibility = View.VISIBLE
        }
        // onReceivedSslError intentionally NOT overridden: the default cancels the load (no SSL bypass).
    }

    private inner class Chrome : WebChromeClient() {
        override fun onProgressChanged(view: WebView, p: Int) {
            if (imageSearchRunning && view.url == null) return
            pageProgress.progress = p
            pageProgress.visibility = if (p >= 100) View.INVISIBLE else View.VISIBLE
        }

        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            if (!isUserGesture) return false // block pop-ups not started by the user
            // Short-lived WebView that only captures the target URL, then is discarded.
            val catcher = WebView(this@SearchActivity)
            catcher.webViewClient = object : WebViewClient() {
                private var done = false
                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean = capture(v, r.url.toString())
                override fun onPageStarted(v: WebView, url: String?, f: Bitmap?) { if (url != null && url != "about:blank") capture(v, url) }
                private fun capture(v: WebView, url: String): Boolean {
                    if (!done) { done = true; onNewWindow(url); v.post { v.stopLoading(); v.destroy() } }
                    return true
                }
            }
            (resultMsg.obj as WebView.WebViewTransport).webView = catcher
            resultMsg.sendToTarget()
            return true
        }

        override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
            fileCallback?.onReceiveValue(null)
            val auto = pendingImage
            val mode = intent.getStringExtra(EXTRA_MODE)
            val pageHost = view.url?.let { Uri.parse(it).host }
            val expectedPage = when (mode) {
                MODE_GOOGLE -> pageHost in setOf("images.google.com", "www.google.com", "lens.google.com") &&
                    params.acceptTypes.any { it.startsWith("image/", ignoreCase = true) }
                MODE_YANDEX, MODE_MANUAL -> YandexContract.isYandexHost(pageHost)
                else -> false
            }
            if (auto != null && expectedPage) { // attach only to the intended provider's file chooser
                pendingImage = null
                callback.onReceiveValue(arrayOf(auto))
                return true
            }
            fileCallback = callback
            return try { chooser.launch(params.createIntent()); true }
            catch (e: ActivityNotFoundException) { fileCallback = null; callback.onReceiveValue(null); true }
        }
    }

    companion object {
        private const val EXTRA_MODE = "mode"
        private const val EXTRA_URL = "url"
        private const val EXTRA_IMAGE = "image"
        private const val MODE_RESULTS = "results"
        private const val MODE_MANUAL = "manual"
        private const val MODE_GOOGLE = "google"
        private const val MODE_YANDEX = "yandex"
        private const val EXTRA_PREPARED = "prepared"
        private const val KEY_PREPARED = "preparedUri"
        private const val KEY_CONSUMED = "consumed"
        private const val EXTRA_HINT = "hint"

        fun results(c: Context, url: String) = Intent(c, SearchActivity::class.java)
            .putExtra(EXTRA_MODE, MODE_RESULTS).putExtra(EXTRA_URL, url)

        fun yandexImage(c: Context, image: Uri, prepared: Boolean = false) =
            imageSearch(c, MODE_YANDEX, YandexContract.HOME_URL, image, prepared)

        fun googleImage(c: Context, image: Uri, prepared: Boolean = false) =
            imageSearch(c, MODE_GOOGLE, GoogleLens.WEB_URL, image, prepared)

        private fun imageSearch(c: Context, mode: String, url: String, image: Uri, prepared: Boolean) =
            Intent(c, SearchActivity::class.java).putExtra(EXTRA_MODE, mode).putExtra(EXTRA_URL, url)
                .putExtra(EXTRA_IMAGE, image).putExtra(EXTRA_PREPARED, prepared)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

        /** Opens [url] and auto-attaches [image] the first time the page asks for a file. */
        fun manual(c: Context, image: Uri, url: String = YandexContract.HOME_URL, hint: String? = null) =
            Intent(c, SearchActivity::class.java)
            .putExtra(EXTRA_MODE, MODE_MANUAL).putExtra(EXTRA_IMAGE, image).putExtra(EXTRA_URL, url)
            .apply { if (hint != null) putExtra(EXTRA_HINT, hint) }
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
