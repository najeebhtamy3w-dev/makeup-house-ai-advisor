package com.makeuphouse.visualfinderlite

import android.app.AlertDialog
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.content.res.ColorStateList
import android.view.Gravity
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.View
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.content.ContextCompat
import android.content.pm.PackageManager
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.zxing.BarcodeFormat
import com.google.zxing.Result
import com.makeuphouse.visualfinderlite.excel.CatalogSearch
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import com.makeuphouse.visualfinderlite.excel.ProductImageInput
import com.makeuphouse.visualfinderlite.excel.SessionStore
import com.makeuphouse.visualfinderlite.excel.XlsxPackage
import com.makeuphouse.visualfinderlite.lens.GoogleLens
import com.makeuphouse.visualfinderlite.util.Network
import kotlinx.coroutines.*
import java.io.File
import java.io.FileOutputStream

/** Excel is an extension of the original activities. SearchActivity and provider adapters are reused. */
class ExcelActivity : ComponentActivity() {
    private lateinit var store:SessionStore
    private lateinit var body:LinearLayout
    private lateinit var scroll:ScrollView
    private lateinit var quick:LinearLayout
    private lateinit var catalogBar:LinearLayout
    private val prefs by lazy { getSharedPreferences("excel_ui",MODE_PRIVATE) }
    private var sid:String?=null
    private var row=0
    private var query=""
    private var filter="ALL"
    private var group=""
    private var generation=0
    private var busy=false
    private var operation:Job?=null
    private val importFile=registerForActivityResult(ActivityResultContracts.OpenDocument()){ uri->if(uri!=null)import(uri) }
    private val pickGalleryReference=registerForActivityResult(ActivityResultContracts.PickVisualMedia()){ uri->
        receivePickedImage(uri, ProductImageInput.GALLERY_REFERENCE)
    }
    private val pickFileReference=registerForActivityResult(ActivityResultContracts.OpenDocument()){ uri->
        receivePickedImage(uri, ProductImageInput.FILE_REFERENCE)
    }
    private val pickDownloaded=registerForActivityResult(ActivityResultContracts.PickVisualMedia()){ uri->
        receivePickedImage(uri, ProductImageInput.DOWNLOADED_RESULT)
    }
    private val searchResult=registerForActivityResult(ActivityResultContracts.StartActivityForResult()){ result->
        if(result.resultCode==RESULT_OK)showProduct()
    }
    private fun receivePickedImage(uri:Uri?, input:ProductImageInput){
        val token=prefs.getString(input.tokenKey,null)
        prefs.edit().remove(input.tokenKey).apply()
        if(uri!=null && token!=null)work("إحضار الصورة للمقارنة"){
            withContext(Dispatchers.IO){input.receive(store,token,uri)}
            showProduct()
        }
    }
    private fun chooseImage(p:SessionStore.Product,input:ProductImageInput)=work("تجهيز اختيار الصورة"){
        val token=withContext(Dispatchers.IO){store.newRequest(p.session,p.row)}
        prefs.edit().putString(input.tokenKey,token).commit()
        when(input){
            ProductImageInput.GALLERY_REFERENCE -> pickGalleryReference.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            ProductImageInput.FILE_REFERENCE -> pickFileReference.launch(arrayOf("image/*"))
            ProductImageInput.DOWNLOADED_RESULT -> pickDownloaded.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
    }
    private val scanner=registerForActivityResult(ActivityResultContracts.StartActivityForResult()){ result->
        if(result.resultCode==RESULT_OK){
            val data=result.data
            val raw=data?.getStringExtra(BarcodeScanActivity.EXTRA_BARCODE)?.trim().orEmpty()
            if(raw.isNotEmpty()){
                val format=data?.getIntExtra(BarcodeScanActivity.EXTRA_FORMAT,Barcode.FORMAT_UNKNOWN)?:Barcode.FORMAT_UNKNOWN
                work("مطابقة الباركود في ملف Excel"){resolveBarcode(raw,format)}
            }
        }
    }
    private val productCameraPermission=registerForActivityResult(ActivityResultContracts.RequestPermission()){ allowed->
        if(allowed)captureProduct() else message("لم يُسمح بتصوير المنتج. يمكنك اختيار صورته من المعرض أو الملفات.")
    }
    private val camera=registerForActivityResult(ActivityResultContracts.TakePicture()){ ok->
        val path=prefs.getString("cameraPath",null);val token=prefs.getString("cameraToken",null)
        prefs.edit().remove("cameraPath").remove("cameraToken").remove("scan").apply()
        if(ok&&path!=null&&token!=null)work("حفظ لقطة الكاميرا كمرجع للصورة الأصلية"){
            val file=File(path)
            try{withContext(Dispatchers.IO){store.receiveReference(token,uri(file))};showProduct()}
            finally{file.delete()}
        }else path?.let{File(it).delete()}
    }
    private val saveFile=registerForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")){ dest->
        val path=prefs.getString("exportPath",null)
        if(dest!=null && path!=null)work("كتابة الملف المتحقق منه"){
            withContext(Dispatchers.IO){
                val sourceUri=prefs.getString("sourceUri_${File(path).parentFile!!.name}",null)?.let(Uri::parse)
                require(sourceUri==null || !com.makeuphouse.visualfinderlite.excel.DocumentIdentity.same(sourceUri,dest)){"لا يمكن الكتابة فوق الملف الأصلي؛ اختر اسمًا أو موقعًا آخر"}
                contentResolver.openOutputStream(dest,"wt")!!.use { out->File(path).inputStream().use{it.copyTo(out)} }
                // Verify SAF delivered bytes, not just the staging file.
                val checkFile=File(cacheDir,"verify_${System.nanoTime()}.xlsx")
                try{contentResolver.openInputStream(dest)!!.use { input->checkFile.outputStream().use{input.copyTo(it)} };check(XlsxPackage.sha256(checkFile)==XlsxPackage.sha256(File(path))){"فشل التحقق من نسخة التصدير"}}finally{checkFile.delete()}
            }
            prefs.edit().remove("exportPath").apply();message("اكتمل التصدير والتحقق من نسخة الملف");showProduct()
        }
    }
    override fun onCreate(state:Bundle?){
        super.onCreate(state);store=SessionStore(applicationContext)
        scroll=ScrollView(this@ExcelActivity);body=LinearLayout(this@ExcelActivity).apply{orientation=LinearLayout.VERTICAL;layoutDirection=View.LAYOUT_DIRECTION_RTL;setPadding(dp(16),dp(12),dp(16),dp(18))};scroll.addView(body)
        quick=LinearLayout(this@ExcelActivity).apply{orientation=LinearLayout.HORIZONTAL;layoutDirection=View.LAYOUT_DIRECTION_RTL}
        catalogBar=LinearLayout(this@ExcelActivity).apply{
            orientation=LinearLayout.HORIZONTAL;layoutDirection=View.LAYOUT_DIRECTION_RTL;visibility=View.GONE
            setBackgroundColor(tint(R.color.white));setPadding(dp(10),dp(5),dp(10),dp(5))
        }
        listOf("بحث عن منتج في Excel" to { showCatalogSearch() },"ماسح الباركود" to { scanner.launch(Intent(this,BarcodeScanActivity::class.java)) }).forEach{(title,run)->
            catalogBar.addView(actionView(title,false,run),LinearLayout.LayoutParams(0,-2,if(title.startsWith("بحث"))1.4f else 1f).apply{setMargins(dp(2),0,dp(2),0)})
        }
        val root=LinearLayout(this@ExcelActivity).apply{orientation=LinearLayout.VERTICAL;setBackgroundColor(tint(R.color.ivory));addView(catalogBar,LinearLayout.LayoutParams(-1,-2));addView(scroll,LinearLayout.LayoutParams(-1,0,1f));addView(quick,LinearLayout.LayoutParams(-1,-2))};setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root){v,i->val b=i.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime());v.updatePadding(top=b.top,bottom=b.bottom,left=b.left,right=b.right);i}
        sid=state?.getString("sid")?:intent.getStringExtra("session")
        row=state?.getInt("row")?:0;query=state?.getString("query").orEmpty();filter=state?.getString("filter")?:"ALL";group=state?.getString("group").orEmpty()
        onBackPressedDispatcher.addCallback(this@ExcelActivity,object:OnBackPressedCallback(true){override fun handleOnBackPressed(){if(busy){message("انتظر اكتمال العملية أو استخدم إلغاء") }else if(sid!=null){sid=null;showSessions()}else finish()}})
        if(intent.getBooleanExtra("import",false) && state==null){showSessions();importFile.launch(arrayOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))}
        else if(sid!=null){showProduct();if(intent.getBooleanExtra("reports",false))showReports()} else showSessions()
    }
    override fun onDestroy(){
        lifecycleScope.coroutineContext[Job]?.invokeOnCompletion{store.close()}
        super.onDestroy()
    }
    override fun onResume(){super.onResume();if(::body.isInitialized && sid!=null && !busy)showProduct()}
    override fun onSaveInstanceState(out:Bundle){super.onSaveInstanceState(out);out.putString("sid",sid);out.putInt("row",row);out.putString("query",query);out.putString("filter",filter);out.putString("group",group)}
    private fun dp(value:Int)=(value*resources.displayMetrics.density+0.5f).toInt()
    private fun tint(res:Int)=getColor(res)
    private fun rounded(fill:Int,stroke:Int=0)=GradientDrawable().apply{
        setColor(tint(fill));cornerRadius=dp(14).toFloat();if(stroke!=0)setStroke(dp(1),tint(stroke))
    }
    private fun label(s:String,size:Float=14f,strong:Boolean=false)=TextView(this@ExcelActivity).apply{
        text=s;textSize=size;setTextColor(tint(if(strong)R.color.burgundy_dark else R.color.charcoal));if(strong)setTypeface(typeface,Typeface.BOLD)
    }
    private fun text(s:String)=label(s).also{it.setPadding(dp(2),dp(4),dp(2),dp(4));body.addView(it)}
    private fun section(s:String){body.addView(label(s,17f,true).apply{setPadding(dp(2),dp(16),dp(2),dp(7))})}
    private fun actionView(label:String,primary:Boolean=false,handler:()->Unit)=Button(this@ExcelActivity).apply{
        text=label;isAllCaps=false;textSize=14f;minHeight=dp(48);setPadding(dp(5),0,dp(5),0)
        setTextColor(ColorStateList.valueOf(tint(if(primary)R.color.white else R.color.burgundy_dark)))
        background=android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(tint(R.color.gold_soft)),
            rounded(if(primary)R.color.burgundy else R.color.ivory_dark,if(primary)0 else R.color.gold_soft),null)
        setOnClickListener{if(!busy)handler()}
    }
    private fun button(label:String,primary:Boolean=false,action:()->Unit){
        body.addView(actionView(label,primary,action),LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(5)})
    }
    private fun buttons(vararg actions:Pair<String,()->Unit>){
        val bar=LinearLayout(this@ExcelActivity).apply{orientation=LinearLayout.HORIZONTAL;layoutDirection=View.LAYOUT_DIRECTION_RTL}
        actions.forEach{(title,run)->bar.addView(actionView(title,handler=run),LinearLayout.LayoutParams(0,-2,1f).apply{setMargins(dp(2),dp(4),dp(2),dp(4))})}
        body.addView(bar)
    }
    private fun message(s:String){Toast.makeText(this@ExcelActivity,s,Toast.LENGTH_LONG).show()}
    private fun error(e:Throwable){if(e is CancellationException)return;AlertDialog.Builder(this@ExcelActivity).setTitle("تعذر إكمال العملية").setMessage(e.message?:e.javaClass.simpleName).setPositiveButton("حسنًا",null).show()}
    private fun work(label:String,action:suspend ()->Unit){
        if(busy)return
        busy=true
        val indicator=ProgressBar(this@ExcelActivity);body.addView(indicator)
        val labelView=text(label)
        val cancel=Button(this@ExcelActivity).apply{text="إلغاء العملية";setOnClickListener{operation?.cancel()}}
        body.addView(cancel)
        operation=lifecycleScope.launch{
            try{action()}catch(e:Exception){error(e)}finally{busy=false;operation=null;body.removeView(indicator);body.removeView(labelView);body.removeView(cancel)}
        }
    }
    private fun showSessions(){
        val ticket=++generation
        lifecycleScope.launch{try{
            val sessions=withContext(Dispatchers.IO){store.sessions()};if(ticket!=generation)return@launch
            catalogBar.visibility=View.GONE;quick.removeAllViews();body.removeAllViews();section("جلسات Excel");text("باحث الصور • ميك أب هاوس")
            button("العودة إلى الرئيسية"){finish()}
            button("استيراد Excel",primary=true){importFile.launch(arrayOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))}
            if(sessions.isEmpty())text("لا توجد جلسات محفوظة")
            sessions.forEach{s->
                button("${s.name} — ${s.sheetName} • صف ${s.current}"){sid=s.id;row=s.current;query="";filter="ALL";group="";prefs.edit().putString("lastSession",s.id).apply();showProduct()}
                button("إدارة جلسة ${s.name}"){work("قراءة مساحة الجلسة"){
                    val size=withContext(Dispatchers.IO){store.sessionBytes(s.id)}
                    AlertDialog.Builder(this@ExcelActivity).setTitle(s.name).setMessage("مساحة التخزين: ${size/1024/1024} MB. الحذف يمس النسخة الداخلية والتقدم فقط؛ الملف المستورد خارج التطبيق لا يتغير.")
                        .setPositiveButton("إغلاق",null).setNegativeButton("حذف الجلسة"){_,_->
                            AlertDialog.Builder(this@ExcelActivity).setMessage("تأكيد حذف الجلسة وصورها وتقدمها نهائيًا؟ صدّر العمل أولًا إن احتجت الاحتفاظ به.")
                                .setPositiveButton("حذف"){_,_->work("حذف الجلسة المحددة"){withContext(Dispatchers.IO){store.deleteSession(s.id)};showSessions()}}
                                .setNegativeButton("إلغاء",null).show()
                        }.show()
                }}
            }
        }catch(e:Exception){error(e)}}
    }
    private fun import(uri:Uri){work("جارٍ قراءة ملف Excel وفحص ورقة المنتجات"){
        val (name,source,sheets)=withContext(Dispatchers.IO){
            val name=contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use{if(it.moveToFirst())it.getString(0)else null}?: "products.xlsx"
            val source=runInterruptible{store.copySource(uri)}
            val sheets=XlsxPackage(source).use{it.sheets.toList()}
            Triple(name,source,sheets)
        }
        prefs.edit().putString("sourceUri_${source.parentFile!!.name}",uri.toString()).apply()
        if(sheets.size==1){
            val table=readTable(source,sheets.single().index)
            val nameCol=table.headers.entries.singleOrNull{XlsxPackage.isName(it.value)}?.key
            val codeCol=table.headers.entries.singleOrNull{XlsxPackage.isCode(it.value)&&!XlsxPackage.isInternalCode(it.value)}?.key
            val altCol=table.headers.entries.singleOrNull{XlsxPackage.isInternalCode(it.value)}?.key
            val photoCol=table.headers.entries.singleOrNull{XlsxPackage.isPhoto(it.value)}?.key
            val groupCol=table.headers.entries.singleOrNull{isGroupHeader(it.value)}?.key
            if(table.products.isNotEmpty() && nameCol!=null && (codeCol!=null || altCol!=null) && photoCol!=null){
                saveImportedSession(source,name,table,nameCol,codeCol?:-1,groupCol?:-1,photoCol,false,altCol?:-1)
            }else mapColumns(source,name,table)
        }else{
            AlertDialog.Builder(this@ExcelActivity).setTitle("اختر ورقة المنتجات")
                .setItems(sheets.map{it.name}.toTypedArray()){_,i->work("جارٍ قراءة أعمدة ورقة المنتجات"){
                    mapColumns(source,name,readTable(source,sheets[i].index))
                }}.setNegativeButton("إلغاء"){_,_->source.parentFile?.deleteRecursively()}.show()
        }
    }}
    private fun isGroupHeader(header:String)=XlsxPackage.normalize(header).let{it.contains("مجموعه")||it=="groupname"||it=="category"}
    private suspend fun readTable(source:File,index:Int)=withContext(Dispatchers.IO){
        runInterruptible{XlsxPackage(source).use{it.table(index,0)}}
    }
    private suspend fun saveImportedSession(source:File,name:String,table:XlsxPackage.Table,nameCol:Int,codeCol:Int,groupCol:Int,photoCol:Int,added:Boolean,altCol:Int){
        val session=withContext(Dispatchers.IO){
            val selectedPhoto=if(added){
                val maxCell=table.products.maxOfOrNull{it.cells.keys.maxOrNull()?:0}?:0
                val maxPicture=table.products.maxOfOrNull{it.pictures.maxOfOrNull{p->p.column}?:0}?:0
                maxOf(table.headers.keys.maxOrNull()?:0,maxCell,maxPicture)+1
            }else photoCol
            store.create(source,name,table,nameCol,codeCol,groupCol,selectedPhoto,added,altCol)
        }
        sid=session.id;row=session.current;query="";filter="ALL";group=""
        prefs.edit().putString("lastSession",session.id).apply()
        showProduct()
    }
    private fun mapColumns(source:File,name:String,table:XlsxPackage.Table){
        val layout=LinearLayout(this@ExcelActivity).apply{orientation=LinearLayout.VERTICAL;setPadding(20,8,20,8)}
        val keys=table.headers.keys.sorted();val labels=arrayOf("غير موجود")+keys.map{ "${XlsxPackage.columnName(it)} — ${table.headers[it]}" }
        fun field(label:String,predicate:(String)->Boolean):Spinner{
            layout.addView(TextView(this@ExcelActivity).apply{text=label});return Spinner(this@ExcelActivity).also{s->s.adapter=ArrayAdapter(this@ExcelActivity,android.R.layout.simple_spinner_dropdown_item,labels);s.setSelection((keys.indexOfFirst{predicate(table.headers[it].orEmpty())}+1).coerceAtLeast(0));layout.addView(s)}
        }
        val n=field("اسم الصنف",XlsxPackage::isName);val c=field("الباركود"){XlsxPackage.isCode(it)&&!XlsxPackage.isInternalCode(it)}
        val alt=field("الكود الداخلي (إن وجد)",XlsxPackage::isInternalCode)
        val g=field("المجموعة",::isGroupHeader)
        val p=field("تصوير المنتج",XlsxPackage::isPhoto)
        val header=EditText(this@ExcelActivity).apply{hint="رقم صف العناوين";inputType=2;setText(table.headerRow.toString())};layout.addView(header)
        fun col(s:Spinner)=keys.getOrNull(s.selectedItemPosition-1)?:-1
        val dialog=AlertDialog.Builder(this@ExcelActivity).setTitle("تعيين الأعمدة — لا تتغير بيانات المصدر").setView(ScrollView(this@ExcelActivity).apply{addView(layout)}).setPositiveButton("استيراد",null).setNegativeButton("إلغاء",null).create()
        dialog.setOnShowListener{dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener{
            val h=header.text.toString().toIntOrNull()?:return@setOnClickListener
            if(h!=table.headerRow){dialog.dismiss();work("قراءة صف العناوين"){val next=withContext(Dispatchers.IO){XlsxPackage(source).use{it.table(table.sheet.index,h)}};mapColumns(source,name,next)};return@setOnClickListener}
            if(col(n)<0 && col(c)<0 && col(alt)<0){message("عيّن اسم الصنف أو الباركود أو الكود الداخلي");return@setOnClickListener}
            fun complete(added:Boolean){
                val nameCol=col(n);val codeCol=col(c);val groupCol=col(g);val photoCol=col(p);val altCol=col(alt)
                dialog.dismiss();work("جارٍ فهرسة المنتجات والصور وإنشاء الجلسة"){
                    saveImportedSession(source,name,table,nameCol,codeCol,groupCol,photoCol,added,altCol)
                }
            }
            if(col(p)<0)AlertDialog.Builder(this@ExcelActivity).setMessage("لا يوجد عمود صور معيّن. هل توافق على إضافة عمود تصوير المنتج عند التصدير؟").setPositiveButton("أوافق"){_,_->complete(true)}.setNegativeButton("إلغاء",null).show() else complete(false)
        }};dialog.show()
    }
    private fun showProduct(){
        val id=sid?:return;val ticket=++generation
        lifecycleScope.launch{try{
            val snapshot=withContext(Dispatchers.IO){
                val s=store.session(id);val all=store.list(id);val visible=if(query.isBlank()&&filter=="ALL"&&group.isEmpty())all else store.list(id,query,filter,group)
                val current=visible.firstOrNull{it.row==(if(row>0)row else s.current)}?:visible.firstOrNull()
                if(current!=null)store.position(id,current.row)
                val original=current?.let{runCatching{store.original(it)?.also{f->SessionStore.inspect(f)}}.getOrNull()}
                if(current?.original!=null)store.originalValidity(id,current.row,original!=null)
                val cameraReference=current?.referencePhoto?.let(::File)?.takeIf{it.isFile&&it.length()>0}
                Triple(Triple(s,all,visible),current,cameraReference?:original)
            }
            if(ticket!=generation || sid!=id)return@launch
            val (s,all,visible)=snapshot.first;val p=snapshot.second;val original=snapshot.third
            catalogBar.visibility=View.VISIBLE;quick.removeAllViews();body.removeAllViews()
            quick.setPadding(dp(8),dp(7),dp(8),dp(7));quick.setBackgroundColor(tint(R.color.white))
            val summary=text("${s.sheetName} • إجمالي ${all.size}")
            summary.setTextColor(tint(R.color.charcoal_soft))
            val pendingExport=prefs.getString("exportPath",null)?.let(::File)?.takeIf{it.exists()&&it.parentFile?.name==id}
            if(p==null){
                text("لا توجد منتجات مطابقة")
                buttons("إلغاء التصفية" to {query="";filter="ALL";group="";showProduct()}, "جلسات العمل" to {sid=null;showSessions()})
                button("تصدير نسخة Excel",primary=true){export()}
                sessionTools(s,all);return@launch
            }
            row=p.row
            if(prefs.getString("lastSession",null)!=id)prefs.edit().putString("lastSession",id).commit()
            body.addView(label(p.name.ifBlank{"اسم غير متاح"},21f,true))
            text("صف ${p.row} • ${visible.indexOfFirst{it.row==p.row}+1}/${visible.size} • ${status(p)}")
            if(p.code.isNotBlank())text("الباركود: ${p.code}")
            if(p.altCode.isNotBlank())text("الكود الداخلي: ${p.altCode}")
            val pair=LinearLayout(this@ExcelActivity).apply{orientation=LinearLayout.HORIZONTAL;layoutDirection=View.LAYOUT_DIRECTION_RTL}
            body.addView(pair)
            val originalBox=imagePanel(pair,"الصورة الأصلية",original)
            val inputs=LinearLayout(this@ExcelActivity).apply{orientation=LinearLayout.HORIZONTAL;layoutDirection=View.LAYOUT_DIRECTION_RTL}
            originalBox.addView(inputs)
            listOf("تصوير" to {requestProductPhoto()},"المعرض" to {chooseImage(p,ProductImageInput.GALLERY_REFERENCE)},"الملفات" to {chooseImage(p,ProductImageInput.FILE_REFERENCE)}).forEach{(title,run)->
                inputs.addView(actionView(title,handler=run).apply{textSize=12f;minimumWidth=0;minWidth=0},LinearLayout.LayoutParams(0,-2,1f))
            }
            val selected=p.candidate?:p.approved
            val candidateBox=imagePanel(pair,if(p.approved!=null&&p.candidate==null)"الصورة المعتمدة" else "الصورة الجديدة",selected?.let(::File))
            candidateBox.addView(actionView("من المعرض"){chooseImage(p,ProductImageInput.DOWNLOADED_RESULT)}.apply{
                setCompoundDrawablesRelativeWithIntrinsicBounds(android.R.drawable.ic_menu_gallery,0,0,0)
                contentDescription="من المعرض إلى الصورة الجديدة"
            })
            if(p.referencePhoto!=null&&original?.absolutePath==p.referencePhoto)text("الصورة الأصلية المعروضة: مرجع محلي للمقارنة. ملف Excel الأصلي لا يتغير.")
            if(original==null&&p.original!=null)text("تعذرت معاينة الأصلية؛ تبقى محفوظة في المصدر.")
            if(pendingExport!=null)button("استكمال حفظ نسخة Excel"){launchExportPicker()}
            fun quickButton(title:String,primary:Boolean=false,run:()->Unit){
                quick.addView(actionView(title,primary,run),LinearLayout.LayoutParams(0,-2,if(primary)1.6f else 1f).apply{setMargins(dp(2),0,dp(2),0)})
            }
            quickButton("السابق"){move(visible,-1)}
            quickButton("اعتماد وحفظ",true){if(p.candidate!=null)approve() else message("اختر صورة جديدة أولًا؛ الصور المعتمدة محفوظة بالفعل") }
            quickButton("التالي"){move(visible,1)}
            scroll.post{if(ticket==generation)scroll.scrollTo(0,0)}
            val q=EditText(this@ExcelActivity).apply{hint="اسم المنتج أو الباركود — قابل للتعديل";setSingleLine(true);setText(prefs.getString("query_${id}_${p.row}",SearchQueries.variants(p.name,p.code.ifBlank{p.altCode}).firstOrNull().orEmpty()))}
            q.addTextChangedListener(object:android.text.TextWatcher {
                override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int)=Unit
                override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){prefs.edit().putString("query_${id}_${p.row}",s.toString()).apply()}
                override fun afterTextChanged(s:android.text.Editable?)=Unit
            })
            val modes=listOf("الصورة الأصلية","الصورة الجديدة","الاسم والكود")
            val mode=Spinner(this@ExcelActivity).apply{
                contentDescription="طريقة البحث عن صورة"
                adapter=ArrayAdapter(this@ExcelActivity,android.R.layout.simple_spinner_dropdown_item,modes)
                setSelection(if(original!=null)0 else 2)
            };body.addView(mode);body.addView(q)
            q.visibility=if(original==null)View.VISIBLE else View.GONE
            mode.onItemSelectedListener=object:AdapterView.OnItemSelectedListener{
                override fun onNothingSelected(parent:AdapterView<*>?)=Unit
                override fun onItemSelected(parent:AdapterView<*>?,view:View?,position:Int,itemId:Long){q.visibility=if(position==2)View.VISIBLE else View.GONE}
            }
            fun runSearch(google:Boolean){
                val image=when(mode.selectedItemPosition){0->original;1->selected?.let(::File);else->null}
                if(mode.selectedItemPosition!=2 && image==null){message("لا توجد صورة في المربع المحدد؛ اختر الاسم والكود أو أضف صورة");return}
                if(image!=null){if(google)searchGoogleImage(p,image)else search(p,com.makeuphouse.visualfinderlite.yandex.YandexContract.HOME_URL,image)}
                else{
                    val value=q.text.toString().trim()
                    if(value.isEmpty()){message(getString(R.string.search_query_required));return}
                    search(p,if(google)GoogleLens.textImages(value)else "https://yandex.com/images/search?text="+Uri.encode(value),null)
                }
            }
            buttons("Google" to {runSearch(true)},"Yandex" to {runSearch(false)})
            buttons("تأجيل الصنف" to {work("حفظ التأجيل"){withContext(Dispatchers.IO){store.status(id,p.row,"DEFERRED")};move(visible,1)}},
                "لم أعثر على صورة" to {work("حفظ الحالة"){withContext(Dispatchers.IO){store.status(id,p.row,"NOT_FOUND")};move(visible,1)}})
            buttons("التقارير" to {showReports()},"تصدير Excel" to {export()})
            button("أدوات الجلسة والخيارات المتقدمة"){
                val tools=LinearLayout(this@ExcelActivity).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(12),dp(8),dp(12),dp(8))}
                val dialog=AlertDialog.Builder(this@ExcelActivity).setTitle("أدوات الجلسة").setView(ScrollView(this@ExcelActivity).apply{addView(tools)}).setNegativeButton("إغلاق",null).create()
                fun tool(title:String,action:()->Unit){tools.addView(actionView(title){dialog.dismiss();action()})}
                tool("حفظ والانتقال إلى التالي"){if(p.candidate!=null)approve{move(visible,1)}else message("اختر صورة جديدة أولًا")}
                if(p.approved!=null||p.candidate!=null)tool("التراجع عن آخر صورة"){work("استعادة الصورة السابقة"){withContext(Dispatchers.IO){store.undo(id,p.row)};showProduct()}}
                tool("تعديل استعلام البحث"){mode.setSelection(2);q.requestFocus()}
                tool("استراتيجية الاستعلام"){
                    val suggestions=(SearchQueries.variants(p.name,p.code)+SearchQueries.variants(p.name,p.altCode)).distinct()
                    AlertDialog.Builder(this@ExcelActivity).setItems(suggestions.toTypedArray()){_,i->q.setText(suggestions[i])}.show()
                }
                tool("Google Lens في المتصفح (بديل)"){val image=original?:selected?.let(::File);if(image!=null)search(p,GoogleLens.WEB_URL,image)else message("اختر صورة أولًا")}
                tool(getString(R.string.open_result_link)){promptResultLink(p)}
                tool("تصفية المنتجات"){filters(all.map{it.group}.distinct())}
                tool("انتقال إلى صف"){
                    val field=EditText(this@ExcelActivity).apply{inputType=2}
                    AlertDialog.Builder(this@ExcelActivity).setTitle("رقم الصف الأصلي").setView(field).setPositiveButton("انتقال"){_,_->
                        val target=field.text.toString().toIntOrNull()
                        if(all.any{it.row==target}){row=target!!;query="";filter="ALL";group="";showProduct()}else message("رقم الصف غير موجود")
                    }.setNegativeButton("إلغاء",null).show()
                }
                tool("جلسات العمل"){sid=null;showSessions()}
                tool("الرئيسية"){finish()}
                dialog.show()
            }
            val completed=all.count{it.approved!=null}
            summary.text="${s.sheetName} • إجمالي ${all.size} • مكتمل $completed • ${if(all.isEmpty())0 else completed*100/all.size}% • محفوظ تلقائيًا"
        }catch(e:Exception){error(e)}}
    }
    private fun sessionTools(s:SessionStore.Session,all:List<SessionStore.Product>){
        buttons("تصفية المنتجات" to {filters(all.map{it.group}.distinct())},"انتقال إلى صف" to {
            val input=EditText(this@ExcelActivity).apply{inputType=2}
            AlertDialog.Builder(this@ExcelActivity).setTitle("رقم الصف الأصلي").setView(input).setPositiveButton("انتقال"){_,_->
                val number=input.text.toString().toIntOrNull()
                if(number!=null&&all.any{it.row==number}){row=number;query="";filter="ALL";group="";showProduct()}else message("رقم الصف غير موجود")
            }.setNegativeButton("إلغاء",null).show()
        })
        buttons("تفاصيل الملف" to {
            AlertDialog.Builder(this@ExcelActivity).setTitle("تفاصيل جلسة Excel")
                .setMessage("${s.name}\n${s.sheetName} • إجمالي ${all.size}\nصور أصلية ${all.count{it.original!=null}} • صور معتمدة ${all.count{it.approved!=null}}").setPositiveButton("إغلاق",null).show()
        },"جلسات العمل" to {sid=null;showSessions()})
        button("الرئيسية"){finish()}
    }
    private fun imagePanel(parent:LinearLayout,title:String,file:File?):LinearLayout{
        val box=LinearLayout(this@ExcelActivity).apply{
            orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER_HORIZONTAL
            background=rounded(R.color.white,R.color.gold_soft);setPadding(dp(8),dp(8),dp(8),dp(8))
            layoutParams=LinearLayout.LayoutParams(0,-2,1f).apply{setMargins(dp(3),dp(6),dp(3),dp(6))}
        };parent.addView(box)
        box.addView(label(title,14f,true))
        val view=ImageView(this@ExcelActivity).apply{layoutParams=LinearLayout.LayoutParams(-1,dp(148));scaleType=ImageView.ScaleType.FIT_CENTER;contentDescription=title}
        if(file!=null)box.addView(view)
        if(file==null){box.addView(label("لا توجد صورة").apply{gravity=Gravity.CENTER;layoutParams=LinearLayout.LayoutParams(-1,dp(148))});return box}
        lifecycleScope.launch{val bitmap=withContext(Dispatchers.IO){decode(file,800)};if(view.isAttachedToWindow)view.setImageBitmap(bitmap)else bitmap?.recycle()}
        val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true};BitmapFactory.decodeFile(file.path,bounds)
        box.addView(label("${bounds.outWidth} × ${bounds.outHeight} • ${file.length()/1024} KB",11f))
        view.setOnClickListener{val zoom=ImageView(this@ExcelActivity).apply{adjustViewBounds=true};lifecycleScope.launch{zoom.setImageBitmap(withContext(Dispatchers.IO){decode(file,2048)})};AlertDialog.Builder(this@ExcelActivity).setTitle(title).setView(zoom).setPositiveButton("إغلاق",null).show()}
        return box
    }
    private fun decode(f:File,size:Int):android.graphics.Bitmap? = runCatching {
        android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(f)){decoder,info,_->
            val factor=(size.toDouble()/maxOf(info.size.width,info.size.height)).coerceAtMost(1.0)
            decoder.setTargetSize((info.size.width*factor).toInt().coerceAtLeast(1),(info.size.height*factor).toInt().coerceAtLeast(1))
            decoder.allocator=android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }.getOrNull()

    private fun move(list:List<SessionStore.Product>,delta:Int){val index=list.indexOfFirst{it.row==row};val next=list.getOrNull(index+delta);if(next!=null){row=next.row;showProduct()}else{message("نهاية القائمة الحالية");showProduct()}}
    private fun approve(after:(()->Unit)?=null){
        val id=sid?:return;val target=row
        AlertDialog.Builder(this@ExcelActivity).setTitle("اعتماد الصورة")
            .setMessage("هل طابقت المنتج والحجم والإصدار؟ تُحفظ الصورة داخل الجلسة، والتصدير إلى نسخة Excel عند الطلب.")
            .setPositiveButton("اعتماد وحفظ"){_,_->work("حفظ الصورة المعتمدة"){
                withContext(Dispatchers.IO){store.approve(id,target)}
                prefs.edit().remove("exportPath").commit()
                message("تم الحفظ داخل الجلسة")
                if(after!=null)after()else showProduct()
            }}.setNegativeButton("إلغاء",null).show()
    }
    private val saveReport=registerForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")){dest->
        val path=prefs.getString("reportPath",null)
        if(dest!=null&&path!=null)work("حفظ تقرير مستقل"){
            withContext(Dispatchers.IO){
                val source=sid?.let{prefs.getString("sourceUri_$it",null)}?.let(Uri::parse)
                require(source==null||!com.makeuphouse.visualfinderlite.excel.DocumentIdentity.same(source,dest)){"اختر ملفًا جديدًا؛ لا يمكن استبدال المصدر"}
                val file=File(path)
                contentResolver.openOutputStream(dest,"wt")!!.use{out->file.inputStream().use{it.copyTo(out)}}
                val checkFile=File(cacheDir,"report_check.xlsx")
                try{contentResolver.openInputStream(dest)!!.use{input->checkFile.outputStream().use{input.copyTo(it)}};check(XlsxPackage.sha256(checkFile)==XlsxPackage.sha256(file))}finally{checkFile.delete()}
            }
            prefs.edit().remove("reportPath").apply();message("تم حفظ التقرير المستقل والتحقق منه")
        }
    }
    private fun showReports(){
        val id=sid?:return
        work("حساب إحصائيات الجلسة"){
            val all=withContext(Dispatchers.IO){store.list(id)}
            val stats=com.makeuphouse.visualfinderlite.excel.WorkReport.counts(all)
            val titles=stats.map{ "${it.title}: ${it.count}" }.toTypedArray()
            AlertDialog.Builder(this@ExcelActivity).setTitle("التقارير • ${all.size} منتج • ${if(all.isEmpty())0 else all.count{it.approved!=null}*100/all.size}% مكتمل")
                .setItems(titles){_,i->
                    val entry=stats[i];val rows=with(com.makeuphouse.visualfinderlite.excel.WorkReport){select(all,entry.key)}
                    AlertDialog.Builder(this@ExcelActivity).setTitle(entry.title)
                        .setItems(arrayOf("مراجعة المنتجات","تصدير تقرير Excel مستقل")){_,action->
                            if(action==0){filter=entry.key;query="";group="";row=0;showProduct()}
                            else work("إنشاء تقرير مستقل"){
                                val file=withContext(Dispatchers.IO){runInterruptible{File(store.root,"$id/report.xlsx").also{com.makeuphouse.visualfinderlite.excel.WorkReport.write(it,rows)}}}
                                prefs.edit().putString("reportPath",file.path).commit();saveReport.launch("تقرير_${entry.title}_${System.currentTimeMillis()}.xlsx")
                            }
                        }.setNegativeButton("إغلاق",null).show()
                }.setNegativeButton("إغلاق",null).show()
        }
    }
    private fun filters(groups:List<String>){val names=arrayOf("الكل","بدون صور","غير معالج","منجز","مؤجل","لم يعثر على صورة");val codes=arrayOf("ALL","MISSING","UNPROCESSED","DONE","DEFERRED","NOT_FOUND");AlertDialog.Builder(this@ExcelActivity).setTitle("حالة المنتجات").setItems(names){_,i->filter=codes[i];AlertDialog.Builder(this@ExcelActivity).setTitle("المجموعة").setItems((listOf("كل المجموعات")+groups).toTypedArray()){_,j->group=if(j==0)"" else groups[j-1];showProduct()}.show()}.show()}
    private fun searchGoogleImage(p:SessionStore.Product,image:File){
        if(!GoogleLens.canShare(this)){search(p,GoogleLens.WEB_URL,image);return}
        if(!Network.isOnline(this)){message("لا يوجد اتصال؛ العمل المحلي والتصدير متاحان");return}
        work("تجهيز صورة البحث لـ Google Lens"){
            val prepared=withContext(Dispatchers.IO){
                val dir=File(cacheDir,"vf_web_search").apply{mkdirs()}
                val cutoff=System.currentTimeMillis()-24*60*60*1000L
                dir.listFiles()?.filter{it.lastModified()<cutoff}?.forEach{it.delete()}
                val out=File.createTempFile("lens_",".jpg",dir)
                try {
                    com.makeuphouse.visualfinderlite.image.ImagePreparer.prepare(contentResolver,uri(image),out).recycle()
                    out
                } catch (e:Exception) {
                    out.delete()
                    File(dir,out.name+".part").delete()
                    throw e
                }
            }
            try {
                val token=withContext(Dispatchers.IO){store.newRequest(p.session,p.row)}
                com.makeuphouse.visualfinderlite.lens.GoogleReturn.remember(this@ExcelActivity,token)
                startActivity(GoogleLens.shareIntent(uri(prepared)))
                message(getString(R.string.google_result_instructions))
            } catch (_: android.content.ActivityNotFoundException) {
                val token=withContext(Dispatchers.IO){store.newRequest(p.session,p.row)}
                searchResult.launch(SearchActivity.googleImage(this@ExcelActivity,uri(prepared),prepared=true)
                    .putExtra("excelToken",token).putExtra("excelSession",p.session))
            }
        }
    }

    private fun promptResultLink(p:SessionStore.Product){
        val field=EditText(this).apply {
            hint="https://…"
            inputType=android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine(true)
        }
        val dialog=AlertDialog.Builder(this).setTitle(R.string.open_result_link)
            .setMessage(R.string.result_link_instructions).setView(field)
            .setPositiveButton(R.string.open_result_link_action,null).setNegativeButton(android.R.string.cancel,null).create()
        dialog.setOnShowListener {
            dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val url=GoogleLens.resultPage(field.text.toString())
                if(url==null){field.error=getString(R.string.result_link_invalid);return@setOnClickListener}
                dialog.dismiss()
                search(p,url,null)
            }
        }
        dialog.show()
    }

    private fun search(p:SessionStore.Product,url:String,image:File?){
        if(!Network.isOnline(this@ExcelActivity)){message("لا يوجد اتصال؛ العمل المحلي والتصدير متاحان");return}
        work("تجهيز طلب مرتبط بالصف ${p.row}"){
            val token=withContext(Dispatchers.IO){store.newRequest(p.session,p.row)}
            if(com.makeuphouse.visualfinderlite.lens.GoogleImageChoice.isGooglePage(url))com.makeuphouse.visualfinderlite.lens.GoogleReturn.remember(this@ExcelActivity,token)
            val i=when {
                image==null -> SearchActivity.results(this@ExcelActivity,url)
                url==GoogleLens.WEB_URL -> SearchActivity.googleImage(this@ExcelActivity,uri(image))
                else -> SearchActivity.yandexImage(this@ExcelActivity,uri(image))
            }
            searchResult.launch(i.putExtra("excelToken",token).putExtra("excelSession",p.session))
        }
    }
    private fun requestProductPhoto(){
        if(ContextCompat.checkSelfPermission(this,android.Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED)captureProduct()
        else productCameraPermission.launch(android.Manifest.permission.CAMERA)
    }
    private fun captureProduct(){val id=sid?:return;val target=row;work("تجهيز الكاميرا"){
        val token=withContext(Dispatchers.IO){store.newRequest(id,target)}
        val path=File(store.root,"$id/capture_${System.nanoTime()}.jpg")
        prefs.edit().putString("cameraPath",path.path).putString("cameraToken",token).commit()
        camera.launch(uri(path))
    }}
    private fun openCatalogProduct(id:String,product:SessionStore.Product){
        if(sid!=id)return
        row=product.row;query="";filter="ALL";group="";showProduct()
    }
    private fun catalogRow(p:SessionStore.Product)=buildString {
        append(p.name.ifBlank{"صنف بلا اسم"}).append(" • صف ").append(p.row)
        if(p.code.isNotBlank())append("\nباركود: ").append(p.code)
        if(p.altCode.isNotBlank())append("   كود: ").append(p.altCode)
    }
    private fun showCatalogSearch(lastText:String="",lastMode:CatalogSearch.Mode=CatalogSearch.Mode.ALL){
        val id=sid?:return
        val modes=CatalogSearch.Mode.entries
        val box=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;layoutDirection=View.LAYOUT_DIRECTION_RTL;setPadding(dp(20),dp(8),dp(20),dp(8))}
        box.addView(label("البحث في جميع أصناف الجلسة، دون إنترنت."))
        val mode=Spinner(this).apply{
            contentDescription="طريقة البحث في Excel"
            adapter=ArrayAdapter(this@ExcelActivity,android.R.layout.simple_spinner_dropdown_item,modes.map{it.title})
            setSelection(lastMode.ordinal)
        };box.addView(mode)
        val input=EditText(this).apply{hint="اسم الصنف أو جزء منه، كود أو باركود";setSingleLine(true);setText(lastText);imeOptions=android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH}
        box.addView(input)
        val dialog=AlertDialog.Builder(this).setTitle("بحث عن منتج في Excel").setView(box)
            .setPositiveButton("بحث",null).setNegativeButton("إلغاء",null).create()
        fun submit(){
            val searchText=input.text.toString()
            if(CatalogSearch.normalize(searchText).isBlank()){input.error="اكتب ما تريد البحث عنه";return}
            val selected=modes[mode.selectedItemPosition.coerceAtLeast(0)]
            dialog.dismiss()
            work("البحث في ملف Excel"){
                val hits=withContext(Dispatchers.IO){CatalogSearch.find(store.list(id),searchText,selected)}
                if(sid!=id)return@work
                when(hits.total){
                    0->AlertDialog.Builder(this@ExcelActivity).setTitle("لا توجد نتائج في Excel")
                        .setMessage("جرّب كلمة من الاسم أو غيّر طريقة البحث.")
                        .setPositiveButton("تعديل البحث"){_,_->showCatalogSearch(searchText,selected)}.setNegativeButton("إغلاق",null).show()
                    else->AlertDialog.Builder(this@ExcelActivity)
                        .setTitle(if(hits.total>hits.visible.size)"أول ${hits.visible.size} من ${hits.total} نتيجة" else "نتائج Excel (${hits.total})")
                        .setItems(hits.visible.map(::catalogRow).toTypedArray()){_,i->openCatalogProduct(id,hits.visible[i])}
                        .setNeutralButton("تعديل البحث"){_,_->showCatalogSearch(searchText,selected)}
                        .setNegativeButton("إغلاق",null).show()
                }
            }
        }
        dialog.setOnShowListener{
            dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener{submit()}
        }
        input.setOnEditorActionListener{_,action,_->
            if(action==android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH){submit();true}else false
        }
        dialog.show()
    }
    private suspend fun resolveBarcode(value:String,mlFormat:Int){
        val id=sid?:return
        val format=when(mlFormat){
            Barcode.FORMAT_EAN_13->BarcodeFormat.EAN_13
            Barcode.FORMAT_EAN_8->BarcodeFormat.EAN_8
            Barcode.FORMAT_UPC_A->BarcodeFormat.UPC_A
            Barcode.FORMAT_UPC_E->BarcodeFormat.UPC_E
            else->BarcodeFormat.CODE_128
        }
        val result=Result(value,null,null,format)
        val matches=withContext(Dispatchers.IO){
            val rows=store.list(id)
            val code=CatalogSearch.normalize(value)
            val exact=rows.filter{CatalogSearch.normalize(it.code)==code||CatalogSearch.normalize(it.altCode)==code}
            exact.ifEmpty{rows.filter{BarcodeReader.matchesCode(result,it.code)||BarcodeReader.matchesCode(result,it.altCode)}}
        }
        if(sid!=id)return
        when(matches.size){
            0->AlertDialog.Builder(this@ExcelActivity).setTitle("تمت قراءة الباركود")
                .setMessage("$value\nالباركود غير موجود في ملف Excel الحالي.")
                .setPositiveButton("بحث في Excel"){_,_->showCatalogSearch(value,CatalogSearch.Mode.ALL)}
                .setNegativeButton("إغلاق",null).show()
            1->openCatalogProduct(id,matches.single())
            else->AlertDialog.Builder(this@ExcelActivity).setTitle("الباركود موجود في عدة صفوف")
                .setItems(matches.map(::catalogRow).toTypedArray()){_,i->openCatalogProduct(id,matches[i])}
                .setNegativeButton("إلغاء",null).show()
        }
    }
    private fun export(){val id=sid?:return;work("تجهيز التصدير وفحص الخلايا والصور والمصدر"){prepareExport(id)}}
    private suspend fun prepareExport(id:String){
        val out=withContext(Dispatchers.IO){runInterruptible{store.export(id)}}
        prefs.edit().putString("exportPath",out.path).commit()
        launchExportPicker()
    }
    private fun launchExportPicker(){saveFile.launch("منتجات_صور_محسنة_${System.currentTimeMillis()}.xlsx")}
    private fun uri(file:File)=FileProvider.getUriForFile(this@ExcelActivity,"$packageName.files",file)
    private fun status(p:SessionStore.Product)=when{p.candidate!=null->"بانتظار الاعتماد";p.approved!=null->if(p.original==null)"صورة مضافة — مكتمل"else "صورة مستبدلة — مكتمل";p.status=="DEFERRED"->"مؤجل";p.status=="NOT_FOUND"->"لم يعثر على صورة";p.original!=null->"غير معالج — يحتوي على صورة أصلية";p.referencePhoto!=null->"مرجع الكاميرا محفوظ";else->"غير معالج — بدون صورة"}
}
