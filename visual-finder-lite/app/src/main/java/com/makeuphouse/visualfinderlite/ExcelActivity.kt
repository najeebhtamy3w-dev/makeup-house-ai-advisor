package com.makeuphouse.visualfinderlite

import android.app.AlertDialog
import android.content.Intent
import android.graphics.BitmapFactory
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
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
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
    private val pick=registerForActivityResult(ActivityResultContracts.PickVisualMedia()){ uri->
        val token=prefs.getString("pickerToken",null);prefs.edit().remove("pickerToken").apply()
        if(uri!=null && token!=null)work("حفظ الصورة المرشحة"){withContext(Dispatchers.IO){store.receive(token,uri,"Photo Picker")};showProduct()}
    }
    private val camera=registerForActivityResult(ActivityResultContracts.TakePicture()){ ok->
        val path=prefs.getString("cameraPath",null);val token=prefs.getString("cameraToken",null);val scan=prefs.getBoolean("scan",false)
        prefs.edit().remove("cameraPath").remove("cameraToken").remove("scan").apply()
        if(ok && path!=null)work(if(scan)"قراءة الباركود" else "حفظ الصورة المرشحة"){
            if(scan){query=withContext(Dispatchers.IO){scanBarcode(File(path))};showProduct()}
            else if(token!=null){withContext(Dispatchers.IO){store.receive(token,uri(File(path)),"Camera")};showProduct()}
            File(path).delete()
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
        scroll=ScrollView(this@ExcelActivity);body=LinearLayout(this@ExcelActivity).apply{orientation=LinearLayout.VERTICAL;layoutDirection=View.LAYOUT_DIRECTION_RTL;setPadding(24,16,24,24)};scroll.addView(body)
        quick=LinearLayout(this@ExcelActivity).apply{orientation=LinearLayout.HORIZONTAL;layoutDirection=View.LAYOUT_DIRECTION_RTL}
        val root=LinearLayout(this@ExcelActivity).apply{orientation=LinearLayout.VERTICAL;addView(scroll,LinearLayout.LayoutParams(-1,0,1f));addView(quick,LinearLayout.LayoutParams(-1,-2))};setContentView(root)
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
    private fun text(s:String)=TextView(this@ExcelActivity).also{it.text=s;it.textSize=16f;it.setPadding(4,8,4,8);body.addView(it)}
    private fun button(label:String,action:()->Unit){body.addView(Button(this@ExcelActivity).apply{text=label;setOnClickListener{if(!busy)action()}})}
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
            quick.removeAllViews();body.removeAllViews();text("MAKEUP HOUSE\nVISUAL FINDER LITE V2.0\nجلسات Excel")
            button("العودة إلى الرئيسية"){finish()}
            button("استيراد Excel"){importFile.launch(arrayOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))}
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
            quick.removeAllViews();body.removeAllViews();text("${s.name}\n${s.sheetName} • إجمالي ${all.size}")
            val done=all.count{it.approved!=null};text("معتمد $done • ${if(all.isEmpty())0 else done*100/all.size}% • مؤجل ${all.count{it.status=="DEFERRED"}}\nصور أصلية ${all.count{it.original!=null}} • بدون صور ${all.count{it.original==null}} • أضيفت ${all.count{it.approved!=null&&it.original==null}} • استبدلت ${all.count{it.approved!=null&&it.original!=null}} • غير معالج ${all.count{it.status=="UNPROCESSED"}}\nالحفظ التلقائي: محفوظ محليًا")
            val pendingExport=prefs.getString("exportPath",null)?.let(::File)?.takeIf{it.exists()&&it.parentFile?.name==id}
            if(pendingExport!=null)button("استكمال نسخ التصدير السابق"){saveFile.launch("منتجات_صور_محسنة_${System.currentTimeMillis()}.xlsx")}
            button("الرئيسية"){finish()};button("جلسات العمل"){sid=null;showSessions()}
            val search=EditText(this@ExcelActivity).apply{hint="بحث محلي بالاسم أو الكود / الباركود";setText(query)};body.addView(search)
            button("بحث محلي"){query=search.text.toString();showProduct()};button("مسح الباركود بالكاميرا"){capture(true)}
            button("التصفية والمجموعة"){filters(all.map{it.group}.distinct())}
            button("انتقال إلى رقم صف"){val input=EditText(this@ExcelActivity).apply{inputType=2};AlertDialog.Builder(this@ExcelActivity).setTitle("رقم الصف الأصلي").setView(input).setPositiveButton("انتقال"){_,_->val r=input.text.toString().toIntOrNull();if(visible.any{it.row==r}){row=r!!;showProduct()}else message("الصف غير موجود ضمن التصفية الحالية")}.setNegativeButton("إلغاء",null).show()}
            if(p==null){text("لا توجد منتجات مطابقة للتصفية");button("تصدير Excel"){export()};return@launch}
            row=p.row
            quick.removeAllViews()
            fun quickButton(label:String,enabled:Boolean=true,action:()->Unit){quick.addView(Button(this@ExcelActivity).apply{text=label;textSize=12f;isEnabled=enabled;minimumHeight=(48*resources.displayMetrics.density).toInt();setOnClickListener{if(!busy)action()}},LinearLayout.LayoutParams(0,-2,1f))}
            quickButton("السابق"){move(visible,-1)}
            quickButton("حفظ ثم التالي",p.candidate!=null){approve(true)}
            quickButton("التالي"){move(visible,1)}
            quickButton("الرئيسية"){finish()}
            val duplicates=withContext(Dispatchers.IO){store.duplicateCount(p)}
            text("${p.name.ifBlank{"اسم غير متاح"}}\nالباركود / الكود: ${p.code}\nالكود الإضافي: ${p.altCode}\nالمجموعة: ${p.group}\nصف ${p.row} • ${visible.indexOfFirst{it.row==p.row}+1}/${visible.size}\n${status(p)}${if(duplicates>1)"\nتنبيه: كود مكرر في $duplicates صفوف؛ الربط برقم الصف" else ""}")
            val pair=LinearLayout(this@ExcelActivity).apply{orientation=LinearLayout.HORIZONTAL};body.addView(pair)
            imagePanel(pair,"الصورة الأصلية",original)
            val selected=p.candidate?:p.approved
            imagePanel(pair,if(p.candidate!=null)"مرشحة — بانتظار الاعتماد" else "الصورة المعتمدة",selected?.let(::File))
            if(original==null)text(if(p.original!=null)"الصورة الأصلية تالفة أو غير مدعومة؛ البحث النصي جاهز" else "لا توجد صورة لهذا الصنف؛ البحث النصي جاهز")
            if(selected!=null){val info=withContext(Dispatchers.IO){runCatching{SessionStore.inspect(File(selected))}.getOrNull()};if(info!=null)text("${info.width}×${info.height} • ${"%.2f".format(info.width.toLong()*info.height/1_000_000.0)} MP • ${info.file.length()/1024} KB\nالمصدر: ${p.candidateSource?:p.approvedSource.orEmpty()}")}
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
            button("اختيار صورة بديلة من المعرض / الصور المنزلة"){work("تجهيز اختيار صورة"){val token=withContext(Dispatchers.IO){store.newRequest(id,p.row)};prefs.edit().putString("pickerToken",token).commit();pick.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))}}
            button("تصوير المنتج"){capture(false)}
            if(p.candidate!=null){button("اعتماد الصورة وحفظها"){approve(false)};button("حفظ والانتقال إلى التالي"){approve(true)}}
            button("التراجع عن آخر اعتماد / إضافة"){work("استعادة الصورة السابقة"){withContext(Dispatchers.IO){store.undo(id,p.row)};showProduct()}}
            button("السابق"){move(visible,-1)};button("التالي"){move(visible,1)}
            button("تخطي الصنف — مؤجل"){work("حفظ التأجيل"){withContext(Dispatchers.IO){store.status(id,p.row,"DEFERRED")};move(visible,1)}}
            button("لم أعثر على صورة"){work("حفظ الحالة"){withContext(Dispatchers.IO){store.status(id,p.row,"NOT_FOUND")};move(visible,1)}}
            button("تصدير Excel — جزئي أو مكتمل"){export()}
            text("اعتماد الموظف إلزامي: تحقق من العلامة والاسم والحجم واللون والإصدار والعبوة والملصق. ظهور الصورة لا يمنح حق استخدامها تجاريًا. لا تُرسل التكاليف أو الكميات إلى البحث.")
        }catch(e:Exception){error(e)}}
    }
    private fun imagePanel(parent:LinearLayout,label:String,file:File?){
        val box=LinearLayout(this@ExcelActivity).apply{orientation=LinearLayout.VERTICAL;layoutParams=LinearLayout.LayoutParams(0,-2,1f)};parent.addView(box)
        box.addView(TextView(this@ExcelActivity).apply{text=label})
        val view=ImageView(this@ExcelActivity).apply{layoutParams=LinearLayout.LayoutParams(-1,420);scaleType=ImageView.ScaleType.FIT_CENTER;contentDescription=label};box.addView(view)
        if(file==null){box.addView(TextView(this@ExcelActivity).apply{text="لا توجد صورة"});return}
        lifecycleScope.launch{val bitmap=withContext(Dispatchers.IO){decode(file,800)};if(view.parent!=null)view.setImageBitmap(bitmap)}
        view.setOnClickListener{val zoom=ImageView(this@ExcelActivity).apply{adjustViewBounds=true};lifecycleScope.launch{zoom.setImageBitmap(withContext(Dispatchers.IO){decode(file,2048)})};AlertDialog.Builder(this@ExcelActivity).setTitle(label).setView(zoom).setPositiveButton("إغلاق",null).show()}
    }
    private fun decode(f:File,size:Int):android.graphics.Bitmap? = runCatching {
        android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(f)){decoder,info,_->
            val factor=(size.toDouble()/maxOf(info.size.width,info.size.height)).coerceAtMost(1.0)
            decoder.setTargetSize((info.size.width*factor).toInt().coerceAtLeast(1),(info.size.height*factor).toInt().coerceAtLeast(1))
            decoder.allocator=android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }.getOrNull()

    private fun move(list:List<SessionStore.Product>,delta:Int){val index=list.indexOfFirst{it.row==row};val next=list.getOrNull(index+delta);if(next!=null){row=next.row;showProduct()}else{message("نهاية القائمة الحالية");showProduct()}}
    private fun approve(next:Boolean){val id=sid?:return;val target=row;work("التحقق والحفظ الدائم"){
        val duplicates=withContext(Dispatchers.IO){store.imageDuplicates(store.get(id,target))}
        fun save(){work("اعتماد الصورة"){withContext(Dispatchers.IO){store.approve(id,target)};if(next){val list=withContext(Dispatchers.IO){store.list(id,query,filter,group)};val following=list.firstOrNull{it.row>target};if(following!=null)row=following.row};showProduct()}}
        AlertDialog.Builder(this@ExcelActivity).setMessage("هل تحققت من تطابق المنتج والحجم والإصدار؟${if(duplicates>0)"\nهذه الصورة مستخدمة في $duplicates منتجات أخرى" else ""}").setPositiveButton("اعتماد وحفظ"){_,_->save()}.setNegativeButton("إلغاء",null).show()
    }}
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
            startActivity(i.putExtra("excelToken",token).putExtra("excelSession",p.session))
        }
    }
    private fun capture(scan:Boolean){val id=sid?:return;val target=row;work("تجهيز الكاميرا"){
        val token=if(scan)null else withContext(Dispatchers.IO){store.newRequest(id,target)}
        val path=File(store.root,"$id/capture_${System.nanoTime()}.jpg")
        prefs.edit().putString("cameraPath",path.path).putString("cameraToken",token).putBoolean("scan",scan).commit()
        camera.launch(uri(path))
    }}
    private fun scanBarcode(f:File):String{val bitmap=decode(f,2400)?:error("تعذر قراءة الصورة");try{val pixels=IntArray(bitmap.width*bitmap.height);bitmap.getPixels(pixels,0,bitmap.width,0,0,bitmap.width,bitmap.height);val source=RGBLuminanceSource(bitmap.width,bitmap.height,pixels);return MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(source)),mapOf(DecodeHintType.TRY_HARDER to true)).text}finally{bitmap.recycle()}}
    private fun export(){val id=sid?:return;work("تجهيز التصدير وفحص الخلايا والصور والمصدر"){
        val out=withContext(Dispatchers.IO){runInterruptible{store.export(id)}}
        prefs.edit().putString("exportPath",out.path).commit();saveFile.launch("منتجات_صور_محسنة_${System.currentTimeMillis()}.xlsx")
    }}
    private fun uri(file:File)=FileProvider.getUriForFile(this@ExcelActivity,"$packageName.files",file)
    private fun status(p:SessionStore.Product)=when{p.candidate!=null->"بانتظار الاعتماد";p.approved!=null->if(p.original==null)"صورة مضافة — مكتمل"else "صورة مستبدلة — مكتمل";p.status=="DEFERRED"->"مؤجل";p.status=="NOT_FOUND"->"لم يعثر على صورة";p.original!=null->"غير معالج — يحتوي على صورة أصلية";else->"غير معالج — بدون صورة"}
}
