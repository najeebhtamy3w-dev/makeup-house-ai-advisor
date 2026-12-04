package com.makeuphouse.visualfinderlite.excel

import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Reports are separate value-only workbooks; the source workbook is never rewritten. */
object WorkReport {
    data class Count(val key:String,val title:String,val count:Int)
    fun select(rows:List<SessionStore.Product>,key:String)=rows.filter{p->when(key){
        "DONE"->p.approved!=null
        "ADDED"->p.approved!=null&&p.original==null
        "REPLACED"->p.approved!=null&&p.original!=null
        "DEFERRED"->p.status=="DEFERRED"
        "NOT_FOUND"->p.status=="NOT_FOUND"
        "UNPROCESSED"->p.status=="UNPROCESSED"
        "MISSING"->(p.original==null||p.imageState=="INVALID")&&p.approved==null
        else->true
    }}
    fun counts(rows:List<SessionStore.Product>)=listOf("ALL" to "إجمالي المنتجات","DONE" to "الصور المعتمدة","ADDED" to "الصور المضافة","REPLACED" to "الصور المستبدلة","DEFERRED" to "المنتجات المؤجلة","NOT_FOUND" to "لم أعثر على صورة","UNPROCESSED" to "غير المعالجة","MISSING" to "لا تزال بدون صور").map{Count(it.first,it.second,select(rows,it.first).size)}
    private fun xml(s:String)=buildString{for(c in s){when(c){'&'->append("&amp;");'<'->append("&lt;");'>'->append("&gt;");'"'->append("&quot;");else->if(c=='\t'||c=='\n'||c=='\r'||c.code>=32)append(c)}}}
    fun write(file:File,rows:List<SessionStore.Product>){
        val temp=File(file.parentFile,file.name+".part")
        try{
            FileOutputStream(temp).use{raw->
                ZipOutputStream(raw).use{zip->
                fun entry(name:String,value:String){zip.putNextEntry(ZipEntry(name));zip.write(value.toByteArray(Charsets.UTF_8));zip.closeEntry()}
                entry("[Content_Types].xml","""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/></Types>""")
                entry("_rels/.rels","""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
                entry("xl/workbook.xml","""<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="تقرير المنتجات" sheetId="1" r:id="rId1"/></sheets></workbook>""")
                entry("xl/_rels/workbook.xml.rels","""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/></Relationships>""")
                zip.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
                fun out(s:String){zip.write(s.toByteArray(Charsets.UTF_8))}
                out("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetViews><sheetView workbookViewId="0" rightToLeft="1"/></sheetViews><sheetData>""")
                fun row(index:Int,values:List<String>){out("<row r=\"$index\">");values.forEachIndexed{i,v->out("<c r=\"${XlsxPackage.columnName(i)}$index\" t=\"inlineStr\"><is><t xml:space=\"preserve\">${xml(v)}</t></is></c>")};out("</row>")}
                row(1,listOf("الصف الأصلي","اسم الصنف","الباركود","الكود الداخلي","اسم المجموعة","الحالة","صورة أصلية","صورة معتمدة","مصدر الصورة"))
                rows.forEachIndexed{i,p->
                    if(Thread.currentThread().isInterrupted)throw InterruptedException("تم إلغاء التقرير")
                    val status=when{p.approved!=null->if(p.original==null)"صورة مضافة"else "صورة مستبدلة";p.candidate!=null->"بانتظار الاعتماد";p.status=="DEFERRED"->"مؤجل";p.status=="NOT_FOUND"->"لم أعثر على صورة";else->"غير معالج"}
                    row(i+2,listOf(p.row.toString(),p.name,p.code,p.altCode,p.group,status,if(p.original!=null)"نعم"else "لا",if(p.approved!=null)"نعم"else "لا",p.approvedSource.orEmpty()))
                }
                out("</sheetData></worksheet>");zip.closeEntry();zip.finish();raw.fd.sync()
                }
            }
            check(temp.renameTo(file)){"تعذر حفظ التقرير"}
        }finally{temp.delete()}
    }
}
