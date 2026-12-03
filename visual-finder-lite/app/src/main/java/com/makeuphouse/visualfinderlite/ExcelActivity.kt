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
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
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
    private val pick=registerForActivityResult(ActivityResultContracts.PickVisualMedia()){ uri->receivePickedImage(uri,"المعرض") }
    private val pickDownloaded=registerForActivityResult(ActivityResultContracts.OpenDocument()){ uri->receivePickedImage(uri,"الملفات والتنزيلات") }
    private val searchResult=registerForActivityResult(ActivityResultContracts.StartActivityForResult()){ result->
        if(result.resultCode==RESULT_OK)showProduct()
    }
    private fun receivePickedImage(uri:Uri?,source:String){
        val token=prefs.getString("pickerToken",null)
        prefs.edit().remove("pickerToken").apply()
        if(uri!=null && token!=null)work("إحضار الصورة للمقارنة"){
            withContext(Dispatchers.IO){store.receive(token,uri,source)}
            showProduct()
        }
    }
    private fun chooseImage(p:SessionStore.Product,fromFiles:Boolean)=work("تجهيز اختيار الصورة"){
        val token=withContext(Dispatchers.IO){store.newRequest(p.session,p.row)}
        prefs.edit().putString("pickerToken",token).commit()
        if(fromFiles)pickDownloaded.launch(arrayOf("image/*"))
        else pick.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    private val camera=registerForActivityResult(ActivityResultContracts.TakePicture()){ ok->
        val path=prefs.getString("cameraPath",null);val token=prefs.getString("cameraToken",null);val scan=prefs.getBoolean("scan",false)
        prefs.edit().remove("cameraPath").remove("cameraToken").remove("scan").apply()
        if(ok && path!=null)work(if(scan)"قراءة الباركود" else "حفظ الصورة المرشحة"){
            val file=File(path)
            try {
                if(scan)resolveBarcode(file)
                else if(token!=null){withContext(Dispatchers.IO){store.receive(token,uri(file),"الكاميرا")};showProduct()}
            }finally{file.delete()}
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
        val root=LinearLayout(this@ExcelActivity).apply{orientation=LinearLayout.VERTICAL;setBackgroundColor(tint(R.color.ivory));addView(scroll,LinearLayout.LayoutParams(-1,0,1f));addView(quick,LinearLayout.LayoutParams(-1,-2))};setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root){v,i->val b=i.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime());v.updatePadding(top=b.top,bottom=b.bottom,left=b.left,right=b.right);i}
        sid=state?.getString("sid")?:intent.getStringExtra("session")
        row=state?.getInt("row")?:0;query=state?.getString("query").orEmpty();filter=state?.getString("filter")?:"ALL";group=state?.getString("group").orEmpty()
        onBackPressedDispatcher.addCallback(this@ExcelActivity,object:OnBackPressedCallback(true){override fun handleOnBackPressed(){if(busy){message("انتظر اكتمال العملية أو استخدم إلغاء") }else if(sid!=null){sid=null;showSessions()}else finish()}})
        if(intent.getBooleanExtra("import",false) && state==null){showSessions();importFile.launch(arrayOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))}
        else if(sid!=null)showProduct() else showSessions()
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
            quick.removeAllViews();body.removeAllViews();section("جلسات Excel");text("باحث الصور • ميك أب هاوس")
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
            val codeCol=table.headers.entries.singleOrNull{XlsxPackage.isCode(it.value)}?.key
            val photoCol=table.headers.entries.singleOrNull{XlsxPackage.isPhoto(it.value)}?.key
            val groupCol=table.headers.entries.singleOrNull{isGroupHeader(it.value)}?.key
            if(table.products.isNotEmpty() && nameCol!=null && codeCol!=null && photoCol!=null){
                saveImportedSession(source,name,table,nameCol,codeCol,groupCol?:-1,photoCol,false,-1)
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
        val n=field("اسم الصنف",XlsxPackage::isName);val c=field("الكود / الباركود",XlsxPackage::isCode)
        val alt=field("كود إضافي إن وجد عمود مستقل (اختياري)"){false}
        val g=field("المجموعة",::isGroupHeader)
        val p=field("تصوير المنتج",XlsxPackage::isPhoto)
        val header=EditText(this@ExcelActivity).apply{hint="رقم صف العناوين";inputType=2;setText(table.headerRow.toString())};layout.addView(header)
        fun col(s:Spinner)=keys.getOrNull(s.selectedItemPosition-1)?:-1
        val dialog=AlertDialog.Builder(this@ExcelActivity).setTitle("تعيين الأعمدة — لا تتغير بيانات المصدر").setView(ScrollView(this@ExcelActivity).apply{addView(layout)}).setPositiveButton("استيراد",null).setNegativeButton("إلغاء",null).create()
        dialog.setOnShowListener{dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener{
            val h=header.text.toString().toIntOrNull()?:return@setOnClickListener
            if(h!=table.headerRow){dialog.dismiss();work("قراءة صف العناوين"){val next=withContext(Dispatchers.IO){XlsxPackage(source).use{it.table(table.sheet.index,h)}};mapColumns(source,name,next)};return@setOnClickListener}
            if(col(n)<0 && col(c)<0){message("عيّن اسم الصنف أو الباركود على الأقل");return@setOnClickListener}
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
                val s=store.session(id);val all=store.list(id);val visible=store.list(id,query,filter,group)
                val current=visible.firstOrNull{it.row==(if(row>0)row else s.current)}?:visible.firstOrNull()
                if(current!=null)store.position(id,current.row)
                val original=current?.let{runCatching{store.original(it)?.also{f->SessionStore.inspect(f)}}.getOrNull()}
                if(current?.original!=null)store.originalValidity(id,current.row,original!=null)
                Triple(Triple(s,all,visible),current,original)
            }
            if(ticket!=generation || sid!=id)return@launch
            val (s,all,visible)=snapshot.first;val p=snapshot.second;val original=snapshot.third
            quick.removeAllViews();body.removeAllViews()
            quick.setPadding(dp(8),dp(7),dp(8),dp(7));quick.setBackgroundColor(tint(R.color.white))
            section("صور المنتجات")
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
            body.addView(label(p.name.ifBlank{"اسم غير متاح"},21f,true))
            text("صف ${p.row} • ${visible.indexOfFirst{it.row==p.row}+1}/${visible.size} • ${status(p)}")
            if(p.code.isNotBlank())text("الباركود: ${p.code}")
            val pair=LinearLayout(this@ExcelActivity).apply{orientation=LinearLayout.HORIZONTAL;layoutDirection=View.LAYOUT_DIRECTION_RTL}
            body.addView(pair)
            imagePanel(pair,"الصورة الأصلية",original)
            val selected=p.candidate?:p.approved
            imagePanel(pair,if(p.approved!=null&&p.candidate==null)"الصورة المعتمدة" else "الصورة الجديدة",selected?.let(::File))
            if(p.candidate!=null)text("قارن الصورتين، ثم اضغط «حفظ Excel» لاعتماد الجديدة.")
            else if(p.approved!=null)text("الصورة معتمدة في الجلسة. «حفظ Excel» يكتب نسخة جديدة من الملف.")
            if(original==null&&p.original!=null)text("تعذرت معاينة الأصلية؛ تبقى محفوظة في المصدر.")
            buttons("من المعرض" to {chooseImage(p,false)}, "من الملفات" to {chooseImage(p,true)}, "تصوير" to {capture(false)})
            button("مسح الباركود بالكاميرا"){capture(true)}
            if(pendingExport!=null)button("استكمال حفظ نسخة Excel"){launchExportPicker()}
            fun quickButton(title:String,primary:Boolean=false,run:()->Unit){
                quick.addView(actionView(title,primary,run),LinearLayout.LayoutParams(0,-2,if(primary)1.6f else 1f).apply{setMargins(dp(2),0,dp(2),0)})
            }
            quickButton("السابق"){move(visible,-1)}
            quickButton("حفظ Excel",true){if(p.candidate!=null)approve() else export()}
            quickButton("التالي"){move(visible,1)}
            scroll.post{if(ticket==generation)scroll.scrollTo(0,0)}
            section("البحث عن صورة")
            val q=EditText(this@ExcelActivity).apply{hint="استعلام البحث — لا يغيّر بيانات Excel";setText(prefs.getString("query_${id}_${p.row}",SearchQueries.variants(p.name,p.code.ifBlank{p.altCode}).firstOrNull().orEmpty()))};body.addView(q)
            q.addTextChangedListener(object:android.text.TextWatcher {
                override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int)=Unit
                override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){prefs.edit().putString("query_${id}_${p.row}",s.toString()).apply()}
                override fun afterTextChanged(s:android.text.Editable?)=Unit
            })
            button("استراتيجية الاستعلام"){val suggestions=(SearchQueries.variants(p.name,p.code)+SearchQueries.variants(p.name,p.altCode)).distinct();AlertDialog.Builder(this@ExcelActivity).setTitle("اختر استعلامًا أو أضف الحجم / العلامة يدويًا").setItems(suggestions.toTypedArray()){_,i->q.setText(suggestions[i])}.show()}
            button("Google Images — بحث نصي"){search(p,"https://www.google.com/search?tbm=isch&q="+Uri.encode(q.text.toString()),null)}
            button("Yandex Images — بحث نصي"){search(p,"https://yandex.com/images/search?text="+Uri.encode(q.text.toString()),null)}
            if(original!=null){button("Google Lens — الصورة الأصلية"){search(p,GoogleLens.WEB_URL,original)};button("Yandex — بحث عكسي بالصورة الأصلية"){search(p,com.makeuphouse.visualfinderlite.yandex.YandexContract.HOME_URL,original)}}
            val workingImage=selected?.let(::File)?:original
            if(workingImage!=null){
                if(selected!=null){
                    button("Google Lens — بالصورة الجديدة"){search(p,GoogleLens.WEB_URL,workingImage)}
                    button("Yandex — بالصورة الجديدة"){search(p,com.makeuphouse.visualfinderlite.yandex.YandexContract.HOME_URL,workingImage)}
                }
                if(GoogleLens.isGoogleAppInstalled(this@ExcelActivity))button("Google Lens — تطبيق Google"){work("تجهيز نسخة البحث لتطبيق Google"){
                    if(!Network.isOnline(this@ExcelActivity)){message("لا يوجد اتصال بالإنترنت");return@work}
                    val prepared=withContext(Dispatchers.IO){File(File(store.root,id),"lens_${java.util.UUID.randomUUID()}.jpg").also{out->com.makeuphouse.visualfinderlite.image.ImagePreparer.prepare(contentResolver,uri(workingImage),out).recycle()}}
                    startActivity(GoogleLens.shareIntent(uri(prepared)));message("بعد البحث عد واختر الصورة المنزلة من المعرض لهذا الصنف")
                }}
            }
            section("أدوات الجلسة")
            if(p.approved!=null||p.candidate!=null)button("التراجع عن آخر صورة"){work("استعادة الصورة السابقة"){withContext(Dispatchers.IO){store.undo(id,p.row)};showProduct()}}
            buttons("تأجيل الصنف" to {work("حفظ التأجيل"){withContext(Dispatchers.IO){store.status(id,p.row,"DEFERRED")};move(visible,1)}},
                "لم أعثر على صورة" to {work("حفظ الحالة"){withContext(Dispatchers.IO){store.status(id,p.row,"NOT_FOUND")};move(visible,1)}})
            sessionTools(s,all)
        }catch(e:Exception){error(e)}}
    }
    private fun sessionTools(s:SessionStore.Session,all:List<SessionStore.Product>){
        val search=EditText(this@ExcelActivity).apply{hint="اسم الصنف أو الباركود";setText(query);maxLines=1}
        body.addView(search)
        buttons("بحث محلي" to {query=search.text.toString();showProduct()},"مسح الباركود بالكاميرا" to {capture(true)})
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
    private fun imagePanel(parent:LinearLayout,title:String,file:File?){
        val box=LinearLayout(this@ExcelActivity).apply{
            orientation=LinearLayout.VERTICAL;gravity=Gravity.CENTER_HORIZONTAL
            background=rounded(R.color.white,R.color.gold_soft);setPadding(dp(8),dp(8),dp(8),dp(8))
            layoutParams=LinearLayout.LayoutParams(0,-2,1f).apply{setMargins(dp(3),dp(6),dp(3),dp(6))}
        };parent.addView(box)
        box.addView(label(title,14f,true))
        val view=ImageView(this@ExcelActivity).apply{layoutParams=LinearLayout.LayoutParams(-1,dp(148));scaleType=ImageView.ScaleType.FIT_CENTER;contentDescription=title}
        if(file!=null)box.addView(view)
        if(file==null){box.addView(label("لا توجد صورة").apply{gravity=Gravity.CENTER;layoutParams=LinearLayout.LayoutParams(-1,dp(148))});return}
        lifecycleScope.launch{val bitmap=withContext(Dispatchers.IO){decode(file,800)};if(view.parent!=null)view.setImageBitmap(bitmap)}
        view.setOnClickListener{val zoom=ImageView(this@ExcelActivity).apply{adjustViewBounds=true};lifecycleScope.launch{zoom.setImageBitmap(withContext(Dispatchers.IO){decode(file,2048)})};AlertDialog.Builder(this@ExcelActivity).setTitle(title).setView(zoom).setPositiveButton("إغلاق",null).show()}
    }
    private fun decode(f:File,size:Int):android.graphics.Bitmap? = runCatching {
        android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(f)){decoder,info,_->
            val factor=(size.toDouble()/maxOf(info.size.width,info.size.height)).coerceAtMost(1.0)
            decoder.setTargetSize((info.size.width*factor).toInt().coerceAtLeast(1),(info.size.height*factor).toInt().coerceAtLeast(1))
            decoder.allocator=android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }.getOrNull()

    private fun move(list:List<SessionStore.Product>,delta:Int){val index=list.indexOfFirst{it.row==row};val next=list.getOrNull(index+delta);if(next!=null){row=next.row;showProduct()}else{message("نهاية القائمة الحالية");showProduct()}}
    private fun approve(){
        val id=sid?:return;val target=row
        AlertDialog.Builder(this@ExcelActivity).setTitle("حفظ الصورة في Excel")
            .setMessage("هل طابقت المنتج والحجم والإصدار؟ سنكتب نسخة Excel جديدة، ولن نعدّل الأصل.")
            .setPositiveButton("اعتماد وحفظ"){_,_->work("اعتماد الصورة وتجهيز نسخة Excel"){
                withContext(Dispatchers.IO){store.approve(id,target)}
                prefs.edit().remove("exportPath").commit()
                showProduct()
                prepareExport(id)
            }}.setNegativeButton("إلغاء",null).show()
    }
    private fun filters(groups:List<String>){val names=arrayOf("الكل","بدون صور","غير معالج","منجز","مؤجل","لم يعثر على صورة");val codes=arrayOf("ALL","MISSING","UNPROCESSED","DONE","DEFERRED","NOT_FOUND");AlertDialog.Builder(this@ExcelActivity).setTitle("حالة المنتجات").setItems(names){_,i->filter=codes[i];AlertDialog.Builder(this@ExcelActivity).setTitle("المجموعة").setItems((listOf("كل المجموعات")+groups).toTypedArray()){_,j->group=if(j==0)"" else groups[j-1];showProduct()}.show()}.show()}
    private fun search(p:SessionStore.Product,url:String,image:File?){
        if(!Network.isOnline(this@ExcelActivity)){message("لا يوجد اتصال؛ العمل المحلي والتصدير متاحان");return}
        work("تجهيز طلب مرتبط بالصف ${p.row}"){
            val token=withContext(Dispatchers.IO){store.newRequest(p.session,p.row)}
            val prepared=if(image==null)null else withContext(Dispatchers.IO){
                File(File(store.root,p.session),"search_${java.util.UUID.randomUUID()}.jpg").also{out->
                    com.makeuphouse.visualfinderlite.image.ImagePreparer.prepare(contentResolver,uri(image),out).recycle()
                }
            }
            val i=when {
                prepared==null -> SearchActivity.results(this@ExcelActivity,url)
                url==com.makeuphouse.visualfinderlite.yandex.YandexContract.HOME_URL -> {
                    val ua=android.webkit.WebSettings.getDefaultUserAgent(this@ExcelActivity)
                    val result=withContext(Dispatchers.IO){runCatching{com.makeuphouse.visualfinderlite.yandex.YandexContract.similarUrl(com.makeuphouse.visualfinderlite.yandex.YandexUploader(ua).upload(prepared))}}
                    result.fold({SearchActivity.results(this@ExcelActivity,it)}, {SearchActivity.manual(this@ExcelActivity,uri(prepared),url,"تعذر الرفع التلقائي؛ أرفق الصورة عبر صفحة Yandex")})
                }
                else -> SearchActivity.manual(this@ExcelActivity,uri(prepared),url,"ابحث بالصورة واختر صورة مرشحة أو عد لاختيار الصورة المنزلة من المعرض")
            }
            searchResult.launch(i.putExtra("excelToken",token).putExtra("excelSession",p.session))
        }
    }
    private fun capture(scan:Boolean){val id=sid?:return;val target=row;work("تجهيز الكاميرا"){
        val token=if(scan)null else withContext(Dispatchers.IO){store.newRequest(id,target)}
        val path=File(store.root,"$id/capture_${System.nanoTime()}.jpg")
        prefs.edit().putString("cameraPath",path.path).putString("cameraToken",token).putBoolean("scan",scan).commit()
        camera.launch(uri(path))
    }}
    private suspend fun resolveBarcode(file:File){
        val id=sid?:return
        val (code,matches)=withContext(Dispatchers.IO){
            val bitmap=decode(file,3000)?:error("تعذرت قراءة لقطة الكاميرا.")
            val result=try{BarcodeReader.decode(bitmap)}finally{bitmap.recycle()}
                ?:error("لم يُقرأ الباركود. قرّب الكاميرا وثبّتها حتى يظهر الباركود بوضوح، ثم أعد التصوير.")
            val rows=store.list(id)
            val exact=rows.filter{it.code.trim()==result.text.trim()||it.altCode.trim()==result.text.trim()}
            val matches=exact.ifEmpty{rows.filter{BarcodeReader.matchesCode(result,it.code)||BarcodeReader.matchesCode(result,it.altCode)}}
            result.text to matches
        }
        fun open(product:SessionStore.Product){
            if(sid!=id)return
            row=product.row;query="";filter="ALL";group="";showProduct()
        }
        when(matches.size){
            0->AlertDialog.Builder(this@ExcelActivity).setTitle("تمت قراءة الباركود")
                .setMessage("$code\nهذا الباركود غير موجود في جلسة Excel الحالية.")
                .setPositiveButton("حسنًا",null).show()
            1->open(matches.single())
            else->AlertDialog.Builder(this@ExcelActivity).setTitle("الباركود موجود في عدة صفوف")
                .setItems(matches.map{"صف ${it.row} • ${it.name}"}.toTypedArray()){_,i->open(matches[i])}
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
    private fun status(p:SessionStore.Product)=when{p.candidate!=null->"بانتظار الاعتماد";p.approved!=null->if(p.original==null)"صورة مضافة — مكتمل"else "صورة مستبدلة — مكتمل";p.status=="DEFERRED"->"مؤجل";p.status=="NOT_FOUND"->"لم يعثر على صورة";p.original!=null->"غير معالج — يحتوي على صورة أصلية";else->"غير معالج — بدون صورة"}
}
