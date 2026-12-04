package com.makeuphouse.visualfinderlite.excel

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.BitmapFactory
import android.net.Uri
import com.makeuphouse.visualfinderlite.web.ImageSniffer
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/** All methods are blocking and must be called on IO. Files become durable BEFORE DB references commit. */
class SessionStore(private val context: Context) : SQLiteOpenHelper(context, "vfl_sessions.db", null, 4) {
    val root = File(context.filesDir, "excel_sessions").apply { mkdirs() }
    override fun onConfigure(db:SQLiteDatabase){db.execSQL("PRAGMA synchronous=FULL")}
    private fun syncDirectory(dir:File){
        java.nio.channels.FileChannel.open(dir.toPath(),java.nio.file.StandardOpenOption.READ).use{it.force(true)}
    }
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE sessions(id TEXT PRIMARY KEY,name TEXT NOT NULL,source TEXT NOT NULL,hash TEXT NOT NULL,sheet INTEGER NOT NULL,sheet_name TEXT NOT NULL,header INTEGER NOT NULL,photo INTEGER NOT NULL,added INTEGER NOT NULL,current_row INTEGER NOT NULL DEFAULT 0,created INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE products(session TEXT NOT NULL,row INTEGER NOT NULL,name TEXT NOT NULL,code TEXT NOT NULL,alt_code TEXT NOT NULL DEFAULT '',grp TEXT NOT NULL,original TEXT,reference_photo TEXT,image_state TEXT NOT NULL DEFAULT 'UNKNOWN',status TEXT NOT NULL DEFAULT 'UNPROCESSED',candidate TEXT,candidate_source TEXT,approved TEXT,approved_source TEXT,stamp INTEGER NOT NULL DEFAULT 0,PRIMARY KEY(session,row))")
        db.execSQL("CREATE INDEX product_name ON products(session,name)")
        db.execSQL("CREATE INDEX product_code ON products(session,code)")
        db.execSQL("CREATE INDEX product_alt_code ON products(session,alt_code)")
        db.execSQL("CREATE INDEX product_group ON products(session,grp,row)")
        db.execSQL("CREATE TABLE history(id INTEGER PRIMARY KEY AUTOINCREMENT,session TEXT NOT NULL,row INTEGER NOT NULL,approved TEXT,source TEXT,status TEXT NOT NULL)")
        db.execSQL("CREATE TABLE requests(token TEXT PRIMARY KEY,session TEXT NOT NULL,row INTEGER NOT NULL,created INTEGER NOT NULL)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if(oldVersion<2)db.execSQL("ALTER TABLE products ADD COLUMN image_state TEXT NOT NULL DEFAULT 'UNKNOWN'")
        if(oldVersion<3){db.execSQL("ALTER TABLE products ADD COLUMN alt_code TEXT NOT NULL DEFAULT ''");db.execSQL("CREATE INDEX product_alt_code ON products(session,alt_code)")}
        if(oldVersion<4)db.execSQL("ALTER TABLE products ADD COLUMN reference_photo TEXT")
    }
    data class Session(val id:String,val name:String,val source:File,val hash:String,val sheet:Int,val sheetName:String,val header:Int,val photo:Int,val added:Boolean,val current:Int)
    data class Product(val session:String,val row:Int,val name:String,val code:String,val group:String,val original:String?,val status:String,val candidate:String?,val candidateSource:String?,val approved:String?,val approvedSource:String?,val altCode:String="",val referencePhoto:String?=null,val imageState:String="UNKNOWN")
    data class ImageInfo(val file:File,val width:Int,val height:Int,val mime:String,val hash:String) {
        val extension get() = when(mime) { "image/png"->"png";"image/webp"->"webp";else->"jpg" }
    }
    private fun Cursor.s(name:String):String = getString(getColumnIndexOrThrow(name)).orEmpty()
    private fun Cursor.ns(name:String):String? = getString(getColumnIndexOrThrow(name))
    private fun Cursor.i(name:String) = getInt(getColumnIndexOrThrow(name))
    private fun product(c:Cursor)=Product(c.s("session"),c.i("row"),c.s("name"),c.s("code"),c.s("grp"),c.ns("original"),c.s("status"),c.ns("candidate"),c.ns("candidate_source"),c.ns("approved"),c.ns("approved_source"),c.s("alt_code"),c.ns("reference_photo"),c.s("image_state"))
    private fun session(c:Cursor)=Session(c.s("id"),c.s("name"),File(c.s("source")),c.s("hash"),c.i("sheet"),c.s("sheet_name"),c.i("header"),c.i("photo"),c.i("added")==1,c.i("current_row"))
    fun sessions():List<Session> = readableDatabase.rawQuery("SELECT * FROM sessions ORDER BY created DESC",null).use { c->buildList { while(c.moveToNext())add(session(c)) } }
    fun session(id:String):Session = readableDatabase.rawQuery("SELECT * FROM sessions WHERE id=?",arrayOf(id)).use { check(it.moveToFirst());session(it) }
    fun get(id:String,row:Int):Product = readableDatabase.rawQuery("SELECT * FROM products WHERE session=? AND row=?",arrayOf(id,row.toString())).use { check(it.moveToFirst());product(it) }
    fun copySource(uri:Uri):File {
        val dir=File(root,UUID.randomUUID().toString()).apply { check(mkdirs()) }
        val temp=File(dir,"source.part")
        try {
            context.contentResolver.openInputStream(uri)!!.use { input -> FileOutputStream(temp).use { out ->
                val b=ByteArray(65536);var total=0L
                while(true){if(Thread.currentThread().isInterrupted)error("تم الإلغاء");val n=input.read(b);if(n<0)break;total+=n;require(total<=512L*1024*1024){"حجم الملف يتجاوز الحد الآمن 512MB"};out.write(b,0,n)}
                out.fd.sync()
            } }
            val source=File(dir,"source.xlsx");check(temp.renameTo(source));syncDirectory(dir);return source
        } catch(e:Exception){dir.deleteRecursively();throw e}
    }
    fun create(source:File,name:String,table:XlsxPackage.Table,nameCol:Int,codeCol:Int,groupCol:Int,photoCol:Int,added:Boolean,altCodeCol:Int=-1):Session {
        val id=source.parentFile!!.name
        require(table.products.isNotEmpty()) { "الورقة لا تحتوي على منتجات" }
        val hash=XlsxPackage.sha256(source)
        writableDatabase.beginTransaction()
        try {
            writableDatabase.insertOrThrow("sessions",null,ContentValues().apply {
                put("id",id);put("name",name);put("source",source.absolutePath);put("hash",hash);put("sheet",table.sheet.index);put("sheet_name",table.sheet.name);put("header",table.headerRow);put("photo",photoCol);put("added",if(added)1 else 0);put("current_row",table.products.first().row);put("created",System.currentTimeMillis())
            })
            val stmt=writableDatabase.compileStatement("INSERT INTO products(session,row,name,code,grp,original,alt_code) VALUES(?,?,?,?,?,?,?)")
            stmt.use { for(p in table.products){it.clearBindings();it.bindString(1,id);it.bindLong(2,p.row.toLong());it.bindString(3,p.cells[nameCol].orEmpty());it.bindString(4,p.cells[codeCol].orEmpty());it.bindString(5,p.cells[groupCol].orEmpty());val pic=p.pictures.firstOrNull { image->image.column==photoCol };if(pic==null)it.bindNull(6)else it.bindString(6,pic.media);it.bindString(7,p.cells[altCodeCol].orEmpty());it.executeInsert()} }
            writableDatabase.setTransactionSuccessful()
        }finally{writableDatabase.endTransaction()}
        return session(id)
    }
    fun list(id:String,query:String="",filter:String="ALL",group:String=""):List<Product> {
        val args=mutableListOf(id);val where=StringBuilder("session=?")
        if(query.isNotBlank()){where.append(" AND (name LIKE ? ESCAPE '\\' OR code LIKE ? ESCAPE '\\' OR alt_code LIKE ? ESCAPE '\\')");val escaped=query.replace("\\","\\\\").replace("%","\\%").replace("_","\\_");args.add("%$escaped%");args.add("%$escaped%");args.add("%$escaped%")}
        when(filter){
            "MISSING"->where.append(" AND (original IS NULL OR image_state='INVALID') AND approved IS NULL")
            "UNPROCESSED"->where.append(" AND status='UNPROCESSED'")
            "ADDED"->where.append(" AND approved IS NOT NULL AND original IS NULL")
            "REPLACED"->where.append(" AND approved IS NOT NULL AND original IS NOT NULL")
            "DONE"->where.append(" AND approved IS NOT NULL")
            "DEFERRED"->where.append(" AND status='DEFERRED'")
            "NOT_FOUND"->where.append(" AND status='NOT_FOUND'")
        }
        if(group.isNotEmpty()){where.append(" AND grp=?");args.add(group)}
        return readableDatabase.rawQuery("SELECT * FROM products WHERE $where ORDER BY row",args.toTypedArray()).use { c->buildList{while(c.moveToNext())add(product(c))} }
    }
    fun originalValidity(id:String,row:Int,valid:Boolean){writableDatabase.execSQL("UPDATE products SET image_state=? WHERE session=? AND row=?",arrayOf(if(valid)"VALID" else "INVALID",id,row))}
    fun position(id:String,row:Int){writableDatabase.execSQL("UPDATE sessions SET current_row=? WHERE id=?",arrayOf(row,id))}
    fun status(id:String,row:Int,status:String){require(status in setOf("DEFERRED","NOT_FOUND","UNPROCESSED","PROCESSING"));writableDatabase.execSQL("UPDATE products SET status=? WHERE session=? AND row=? AND approved IS NULL",arrayOf(status,id,row))}
    fun newRequest(id:String,row:Int):String {
        get(id,row)
        val token=UUID.randomUUID().toString()
        writableDatabase.insertOrThrow("requests",null,ContentValues().apply { put("token",token);put("session",id);put("row",row);put("created",System.currentTimeMillis()) })
        return token
    }
    fun target(token:String):Pair<String,Int> = readableDatabase.rawQuery("SELECT session,row FROM requests WHERE token=?",arrayOf(token)).use { check(it.moveToFirst()) { "طلب الصورة غير موجود" };it.s("session") to it.i("row") }
    fun receive(token:String,uri:Uri,source:String):ImageInfo=receivePhoto(token,uri,source,false)
    fun receiveReference(token:String,uri:Uri):ImageInfo=receivePhoto(token,uri,"الكاميرا",true)

    private fun receivePhoto(token:String,uri:Uri,source:String,asReference:Boolean):ImageInfo {
        val target=target(token);val dir=File(root,target.first)
        val temp=File(dir,"${UUID.randomUUID()}.part")
        var compatible=temp
        try {
            context.contentResolver.openInputStream(uri)!!.use { input->FileOutputStream(temp).use { out->val b=ByteArray(65536);var total=0L;while(true){val n=input.read(b);if(n<0)break;total+=n;require(total<=32L*1024*1024){"الصورة تتجاوز 32MB"};out.write(b,0,n)};out.fd.sync()} }
            compatible=CandidateImage.compatibleCopy(temp)
            val info=inspect(compatible)
            val dest=File(dir,"${info.hash}.${info.extension}")
            if(!dest.exists())check(compatible.renameTo(dest))
            syncDirectory(dir)
            writableDatabase.beginTransaction()
            try {
                if(asReference){
                    writableDatabase.execSQL("UPDATE products SET reference_photo=? WHERE session=? AND row=?",arrayOf(dest.absolutePath,target.first,target.second))
                }else{
                    writableDatabase.execSQL("UPDATE products SET candidate=?,candidate_source=?,stamp=? WHERE session=? AND row=?",arrayOf(dest.absolutePath,source,System.currentTimeMillis(),target.first,target.second))
                }
                writableDatabase.delete("requests","token=?",arrayOf(token));writableDatabase.setTransactionSuccessful()
            }finally{writableDatabase.endTransaction()}
            return info.copy(file=dest)
        }finally{if(compatible!=temp)compatible.delete();temp.delete()}
    }
    fun approve(id:String,row:Int){
        writableDatabase.beginTransaction()
        try {
            val p=get(id,row);val image=File(p.candidate?:error("اختر صورة أولًا"));inspect(image)
            writableDatabase.insertOrThrow("history",null,ContentValues().apply { put("session",id);put("row",row);put("approved",p.approved);put("source",p.approvedSource);put("status",p.status) })
            writableDatabase.execSQL("UPDATE products SET approved=candidate,approved_source=candidate_source,candidate=NULL,candidate_source=NULL,status='COMPLETED' WHERE session=? AND row=?",arrayOf(id,row))
            writableDatabase.setTransactionSuccessful()
        }finally{writableDatabase.endTransaction()}
    }
    fun undo(id:String,row:Int){
        writableDatabase.beginTransaction()
        try {
            writableDatabase.rawQuery("SELECT * FROM history WHERE session=? AND row=? ORDER BY id DESC LIMIT 1",arrayOf(id,row.toString())).use { c->
                if(c.moveToFirst()){
                    writableDatabase.execSQL("UPDATE products SET approved=?,approved_source=?,status=? WHERE session=? AND row=?",arrayOf(c.ns("approved"),c.ns("source"),c.s("status"),id,row))
                    writableDatabase.delete("history","id=?",arrayOf(c.s("id")))
                }else writableDatabase.execSQL("UPDATE products SET candidate=NULL,candidate_source=NULL WHERE session=? AND row=?",arrayOf(id,row))
            };writableDatabase.setTransactionSuccessful()
        }finally{writableDatabase.endTransaction()}
    }
    fun original(p:Product):File? {
        val part=p.original?:return null;val s=session(p.session)
        val dest=File(File(root,p.session),"original_${p.row}.${part.substringAfterLast('.')}")
        if(!dest.exists())XlsxPackage(s.source).use { it.extract(part,dest) }
        return dest
    }
    fun export(id:String):File {
        val s=session(id);check(XlsxPackage.sha256(s.source)==s.hash){"تغير الملف المصدر؛ أوقف التصدير"}
        val dir=File(root,id);val stage=File(dir,"export_${UUID.randomUUID()}.part")
        try {
            XlsxPackage(s.source).use { pkg ->
                val table=pkg.table(s.sheet,s.header)
                val replacements=list(id).filter { it.approved!=null }.map { p ->val info=inspect(File(p.approved!!));XlsxPackage.Replacement(p.row,info.file,info.extension) }
                pkg.export(stage,table,s.photo,s.added,replacements)
            }
            check(XlsxPackage.sha256(s.source)==s.hash){"فشل فحص سلامة المصدر"}
            FileOutputStream(stage,true).use { it.fd.sync() }
            val out=File(dir,"export_${System.currentTimeMillis()}.xlsx");check(stage.renameTo(out));syncDirectory(dir);return out
        }finally{stage.delete()}
    }
    fun deleteSession(id:String){
        session(id)
        writableDatabase.beginTransaction()
        try {
            for(table in listOf("requests","history","products"))writableDatabase.delete(table,"session=?",arrayOf(id))
            writableDatabase.delete("sessions","id=?",arrayOf(id));writableDatabase.setTransactionSuccessful()
        }finally{writableDatabase.endTransaction()}
        check(File(root,id).deleteRecursively()){"حُذفت الجلسة من الفهرس لكن تعذر تنظيف بعض الملفات المحلية"}
    }
    fun sessionBytes(id:String):Long=File(root,id).walkTopDown().filter{it.isFile}.sumOf{it.length()}
    fun duplicateCount(p:Product):Int = if(p.code.isBlank())0 else readableDatabase.rawQuery("SELECT COUNT(*) FROM products WHERE session=? AND code=?",arrayOf(p.session,p.code)).use { it.moveToFirst();it.getInt(0) }
    fun imageDuplicates(p:Product):Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM products WHERE session=? AND row<>? AND (approved=? OR candidate=?)",arrayOf(p.session,p.row.toString(),p.candidate.orEmpty(),p.candidate.orEmpty())).use { it.moveToFirst();it.getInt(0) }
    companion object {
        fun inspect(file:File):ImageInfo {
            require(file.length() in 1..32L*1024*1024){"حجم صورة غير آمن"}
            val head=ByteArray(32);val n=file.inputStream().use { it.read(head) }
            require(n>0 && ImageSniffer.detect(head.copyOf(n))!=null){"الملف ليس صورة"}
            val bounds=BitmapFactory.Options().apply { inJustDecodeBounds=true };BitmapFactory.decodeFile(file.path,bounds)
            require(bounds.outWidth>0 && bounds.outHeight>0 && bounds.outWidth<=32768 && bounds.outHeight<=32768 && bounds.outWidth.toLong()*bounds.outHeight<=150_000_000L){"أبعاد الصورة تالفة أو تتجاوز الحد الآمن 150 ميجابكسل"}
            require(bounds.outMimeType in setOf("image/jpeg","image/png")){"صيغة الصورة غير مدعومة للتضمين؛ اختر JPEG أو PNG للحفاظ على توافق Excel"}
            val opts=BitmapFactory.Options().apply{inSampleSize=1};while(maxOf(bounds.outWidth,bounds.outHeight)/opts.inSampleSize>512)opts.inSampleSize*=2
            val bitmap=BitmapFactory.decodeFile(file.path,opts)?:error("تعذر فك ترميز الصورة");bitmap.recycle()
            return ImageInfo(file,bounds.outWidth,bounds.outHeight,bounds.outMimeType,XlsxPackage.sha256(file))
        }
    }
}
