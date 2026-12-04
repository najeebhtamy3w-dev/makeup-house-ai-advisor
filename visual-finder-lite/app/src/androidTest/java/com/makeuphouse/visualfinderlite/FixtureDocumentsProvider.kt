package com.makeuphouse.visualfinderlite
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
class FixtureDocumentsProvider:DocumentsProvider(){
 override fun onCreate()=true
 override fun queryRoots(p:Array<out String>?)=MatrixCursor(p?:arrayOf(Root.COLUMN_ROOT_ID,Root.COLUMN_DOCUMENT_ID,Root.COLUMN_TITLE,Root.COLUMN_FLAGS,Root.COLUMN_MIME_TYPES)).apply{newRow().add(Root.COLUMN_ROOT_ID,"root").add(Root.COLUMN_DOCUMENT_ID,"root").add(Root.COLUMN_TITLE,"VFL fixtures").add(Root.COLUMN_FLAGS,Root.FLAG_LOCAL_ONLY or Root.FLAG_SUPPORTS_CREATE).add(Root.COLUMN_MIME_TYPES,"*/*")}
 private fun docs(p:Array<out String>?)=MatrixCursor(p?:arrayOf(Document.COLUMN_DOCUMENT_ID,Document.COLUMN_DISPLAY_NAME,Document.COLUMN_MIME_TYPE,Document.COLUMN_FLAGS,Document.COLUMN_SIZE))
 private fun add(c:MatrixCursor,id:String){c.newRow().add(Document.COLUMN_DOCUMENT_ID,id).add(Document.COLUMN_DISPLAY_NAME,if(id=="root")"VFL fixtures" else id).add(Document.COLUMN_MIME_TYPE,getDocumentType(id)).add(Document.COLUMN_FLAGS,if(id=="root")Document.FLAG_DIR_SUPPORTS_CREATE else Document.FLAG_SUPPORTS_WRITE).add(Document.COLUMN_SIZE,if(id=="root")0 else file(id).length())}
 override fun queryDocument(id:String,p:Array<out String>?)=docs(p).also{add(it,id)}
 override fun queryChildDocuments(id:String,p:Array<out String>?,sort:String?)=docs(p).also{add(it,"منتجات_اختبار.xlsx")}
 override fun getDocumentType(id:String)=if(id=="root")Document.MIME_TYPE_DIR else "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
 override fun openDocument(id:String,mode:String,signal:CancellationSignal?)=ParcelFileDescriptor.open(file(id),ParcelFileDescriptor.parseMode(mode))
 override fun createDocument(parent:String,mime:String,name:String)=name.also{File(context!!.filesDir,it).createNewFile()}
 private fun file(id:String)=File(context!!.filesDir,id).also{f->if(!f.exists()&&id=="منتجات_اختبار.xlsx")make(f)}
 fun make(f:File){
 val ss="http://schemas.openxmlformats.org/spreadsheetml/2006/main";val r="http://schemas.openxmlformats.org/officeDocument/2006/relationships";val rel="http://schemas.openxmlformats.org/package/2006/relationships"
 fun cell(ref:String,v:String)="<c r=\"$ref\" t=\"inlineStr\"><is><t>$v</t></is></c>"
 val sheet=buildString{append("<worksheet xmlns=\"$ss\"><sheetData><row r=\"1\">");listOf("اسم المجموعة","اسم الصنف","الوحدة","العبوة","الباركود","الكمية","التكلفة","إجمالي التكلفة","تاريخ الانتهاء").forEachIndexed{i,v->append(cell("${('A'.code+i).toChar()}1",v))};append("</row>");for(n in 2..4329){append("<row r=\"$n\">");append(cell("A$n","مجموعة اختبار"));append(cell("B$n","منتج تجريبي $n"));append(cell("C$n","حبة"));append(cell("D$n","1"));append(cell("E$n",if(n==4)"4006381333931" else "0000123456789"));append("<c r=\"F$n\"><v>1</v></c><c r=\"G$n\"><v>9.99</v></c><c r=\"H$n\"><f>F$n*G$n</f><v>9.99</v></c>");append(cell("I$n","2030-01-01"));append("</row>")};append("</sheetData></worksheet>")}
 val parts=mapOf("[Content_Types].xml" to "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"><Default Extension=\"xml\" ContentType=\"application/xml\"/><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/></Types>","xl/workbook.xml" to "<workbook xmlns=\"$ss\" xmlns:r=\"$r\"><sheets><sheet name=\"تصدير بلاس\" sheetId=\"1\" r:id=\"r1\"/></sheets></workbook>","xl/_rels/workbook.xml.rels" to "<Relationships xmlns=\"$rel\"><Relationship Id=\"r1\" Type=\"$r/worksheet\" Target=\"worksheets/sheet1.xml\"/></Relationships>","xl/worksheets/sheet1.xml" to sheet)
 ZipOutputStream(f.outputStream()).use{z->parts.forEach{(n,v)->z.putNextEntry(ZipEntry(n));z.write(v.toByteArray());z.closeEntry()}}
 }
}
