package com.makeuphouse.visualfinderlite

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.makeuphouse.visualfinderlite.excel.SessionStore
import com.makeuphouse.visualfinderlite.excel.XlsxPackage
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ExcelSessionTest {
    private val app=ApplicationProvider.getApplicationContext<Application>()
    private fun workbook():File {
        val f=File(app.cacheDir,"fixture_${System.nanoTime()}.xlsx")
        val ss=XlsxPackage.SS;val rel=XlsxPackage.REL;val r=XlsxPackage.R
        val parts=mapOf(
            "[Content_Types].xml" to """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="xml" ContentType="application/xml"/><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/></Types>""",
            "_rels/.rels" to """<Relationships xmlns="$rel"><Relationship Id="r1" Type="$r/officeDocument" Target="xl/workbook.xml"/></Relationships>""",
            "xl/workbook.xml" to """<workbook xmlns="$ss" xmlns:r="$r"><sheets><sheet name="تصدير بلاس" sheetId="1" r:id="r1"/></sheets></workbook>""",
            "xl/_rels/workbook.xml.rels" to """<Relationships xmlns="$rel"><Relationship Id="r1" Type="$r/worksheet" Target="worksheets/sheet1.xml"/></Relationships>""",
            "xl/worksheets/sheet1.xml" to """<worksheet xmlns="$ss"><sheetData><row r="1"><c r="A1" t="inlineStr"><is><t>اسم الصنف</t></is></c><c r="B1" t="inlineStr"><is><t>الباركود</t></is></c><c r="C1" t="inlineStr"><is><t>تصوير المنتج</t></is></c><c r="D1" t="inlineStr"><is><t>الكود الداخلي</t></is></c></row><row r="2"><c r="A2" t="inlineStr"><is><t>منتج أول</t></is></c><c r="B2" t="inlineStr"><is><t>00123</t></is></c><c r="D2" t="inlineStr"><is><t>SKU-1</t></is></c></row><row r="3"><c r="A3" t="inlineStr"><is><t>منتج ثان</t></is></c><c r="B3" t="inlineStr"><is><t>00123</t></is></c><c r="D3" t="inlineStr"><is><t>SKU-2</t></is></c></row><row r="4"><c r="A4" t="inlineStr"><is><t>منتج 100% خاص</t></is></c></row></sheetData></worksheet>"""
        )
        ZipOutputStream(f.outputStream()).use{z->parts.forEach{(n,v)->z.putNextEntry(ZipEntry(n));z.write(v.toByteArray());z.closeEntry()}};return f
    }
    private fun image():File=File(app.cacheDir,"pic_${System.nanoTime()}.png").also{f->val b=Bitmap.createBitmap(60,80,Bitmap.Config.ARGB_8888);b.eraseColor(0xff0000ff.toInt());f.outputStream().use{b.compress(Bitmap.CompressFormat.PNG,100,it)};b.recycle()}
    private fun create(store:SessionStore):SessionStore.Session {
        val source=store.copySource(Uri.fromFile(workbook()))
        return XlsxPackage(source).use{store.create(source,"synthetic.xlsx",it.table(0,0),0,1,-1,2,false,3)}
    }
    @Test fun delayedCandidateBindsToOriginalRowAndSurvivesReopening(){
        var store=SessionStore(app);val s=create(store);val token=store.newRequest(s.id,2)
        store.position(s.id,3);store.receive(token,Uri.fromFile(image()),"https://example.test/product.png")
        assertNotNull(store.get(s.id,2).candidate);assertNull(store.get(s.id,3).candidate);assertNull(store.get(s.id,2).approved)
        store.close();store=SessionStore(app)
        assertEquals(3,store.session(s.id).current);assertNotNull(store.get(s.id,2).candidate)
        store.approve(s.id,2);assertNotNull(store.get(s.id,2).approved);assertNull(store.get(s.id,2).candidate)
        val out=store.export(s.id);XlsxPackage(out).use{p->assertEquals(1,p.pictures(p.sheets[0]).size);assertEquals("00123",p.table(0,0).products[0].cells[1])}
        assertEquals(s.hash,XlsxPackage.sha256(s.source))
        store.undo(s.id,2);assertNull(store.get(s.id,2).approved)
        XlsxPackage(store.export(s.id)).use{assertTrue(it.pictures(it.sheets[0]).isEmpty())};store.close()
    }
    @Test fun approvalPersistsLocallyAndExplicitExportPreservesSourceAndOtherImages(){
        SessionStore(app).use{store->
            val first=workbook()
            val input=File(app.cacheDir,"photo_source.xlsx")
            val original=image()
            XlsxPackage(first).use{it.export(input,it.table(0,0),2,false,listOf(
                XlsxPackage.Replacement(2,original,"png"),XlsxPackage.Replacement(3,original,"png")))}
            val internal=store.copySource(Uri.fromFile(input))
            val session=XlsxPackage(internal).use{store.create(internal,"photo_source.xlsx",it.table(0,0),0,1,-1,2,false)}
            val replacement=File(app.cacheDir,"replacement.png").apply{
                val bmp=Bitmap.createBitmap(60,80,Bitmap.Config.ARGB_8888)
                bmp.eraseColor(0xffff0000.toInt());outputStream().use{bmp.compress(Bitmap.CompressFormat.PNG,100,it)};bmp.recycle()
            }
            store.receive(store.newRequest(session.id,2),Uri.fromFile(replacement),"تنزيل تجريبي")
            val intent=android.content.Intent(app,ExcelActivity::class.java).putExtra("session",session.id)
            androidx.test.core.app.ActivityScenario.launch<ExcelActivity>(intent).use{scenario->
                fun walk(v:android.view.View):List<android.view.View> =
                    if(v is android.view.ViewGroup)listOf(v)+(0 until v.childCount).flatMap{walk(v.getChildAt(it))} else listOf(v)
                fun await(block:()->Boolean){
                    val end=System.currentTimeMillis()+15000
                    while(true){
                        org.robolectric.shadows.ShadowLooper.idleMainLooper()
                        if(block())return
                        check(System.currentTimeMillis()<end){"Timed out waiting for Excel save flow"}
                        Thread.sleep(40)
                    }
                }
                var clicked=false
                await {
                    scenario.onActivity{a->
                        val views=walk(a.window.decorView)
                        val labels=views.filterIsInstance<android.widget.TextView>().map{it.text.toString()}
                        val save=views.filterIsInstance<android.widget.Button>().firstOrNull{it.text.toString()=="اعتماد وحفظ"}
                        if(save!=null && labels.containsAll(listOf("الصورة الأصلية","الصورة الجديدة"))){
                            save.performClick();clicked=true
                        }
                    }
                    clicked
                }
                scenario.onActivity{
                    org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()
                        .getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
                }
                await { store.get(session.id,2).approved!=null }
                assertFalse(File(store.root,session.id).listFiles().orEmpty().any{it.name.startsWith("export_")&&it.extension=="xlsx"})
                var exportClicked=false
                await {
                    scenario.onActivity{a->
                        val views=walk(a.window.decorView)
                        if(views.filterIsInstance<android.widget.TextView>().any{it.text.toString()=="الصورة المعتمدة"}){
                            views.filterIsInstance<android.widget.Button>().firstOrNull{it.text.toString()=="تصدير Excel"}?.let{it.performClick();exportClicked=true}
                        }
                    }
                    exportClicked
                }
                var output:File?=null
                await {
                    output=File(store.root,session.id).listFiles()?.firstOrNull{it.name.startsWith("export_")&&it.extension=="xlsx"}
                    output!=null
                }
                XlsxPackage(output!!).use{copy->
                    val pictures=copy.pictures(copy.sheets.single()).associateBy{it.row}
                    assertEquals(setOf(2,3),pictures.keys)
                    assertArrayEquals(replacement.readBytes(),copy.read(pictures.getValue(2).media))
                    assertArrayEquals(original.readBytes(),copy.read(pictures.getValue(3).media))
                    assertEquals("00123",copy.table(0,0).products.first().cells[1])
                }
                assertEquals(session.hash,XlsxPackage.sha256(internal))
                assertEquals(session.hash,XlsxPackage.sha256(input))
            }
        }
    }

    @Test fun duplicateBarcodesFiltersAndCandidatesStayIsolatedBetweenSessions(){
        SessionStore(app).use{store->val a=create(store);val b=create(store)
            assertEquals(2,store.duplicateCount(store.get(a.id,2)))
            assertEquals(2,store.list(a.id,"00123").size)
            assertEquals(3,store.list(a.id,"SKU-2").single().row)
            assertEquals(1,store.list(a.id,"100%").size)
            assertEquals(3,store.list(a.id,filter="MISSING").size)
            store.status(a.id,3,"DEFERRED");assertEquals(3,store.list(a.id,filter="DEFERRED").single().row)
            val t=store.newRequest(a.id,2);store.receive(t,Uri.fromFile(image()),"local");store.approve(a.id,2)
            assertEquals(1,store.list(a.id,filter="DONE").size);assertTrue(store.list(b.id,filter="DONE").isEmpty())
        }
    }
    @Test fun corruptOrNonImageNeverBecomesCandidateOrApproved(){
        SessionStore(app).use{store->val s=create(store);val t=store.newRequest(s.id,2);val f=File(app.cacheDir,"not-image.png").apply{writeText("<html>not an image</html>")}
            assertThrows(IllegalArgumentException::class.java){store.receive(t,Uri.fromFile(f),"bad")}
            assertNull(store.get(s.id,2).candidate);assertNull(store.get(s.id,2).approved)
            assertThrows(IllegalStateException::class.java){store.approve(s.id,2)}
            assertEquals(s.id,store.target(t).first)
        }
    }

    @Test fun excelActivityNavigatesAndReturnsToSameRowAfterRecreation(){
        val store=SessionStore(app);val session=create(store)
        val intent=android.content.Intent(app,ExcelActivity::class.java).putExtra("session",session.id)
        androidx.test.core.app.ActivityScenario.launch<ExcelActivity>(intent).use{scenario->
            fun buttons(v:android.view.View):List<android.widget.Button> = when(v){
                is android.widget.Button->listOf(v)
                is android.view.ViewGroup->(0 until v.childCount).flatMap{buttons(v.getChildAt(it))}
                else->emptyList()
            }
            fun waitButton(label:String):android.widget.Button {
                var found:android.widget.Button?=null
                val end=System.currentTimeMillis()+15000
                while(found==null && System.currentTimeMillis()<end){
                    org.robolectric.shadows.ShadowLooper.idleMainLooper()
                    scenario.onActivity{a->found=buttons(a.window.decorView).firstOrNull{it.text.toString()==label}}
                    if(found==null)Thread.sleep(40)
                }
                return found?:error("Button missing: $label")
            }
            waitButton("التالي").performClick()
            val deadline=System.currentTimeMillis()+15000
            while(store.session(session.id).current!=3 && System.currentTimeMillis()<deadline){org.robolectric.shadows.ShadowLooper.idleMainLooper();Thread.sleep(40)}
            assertEquals(3,store.session(session.id).current)
            scenario.recreate();waitButton("Google")
            scenario.onActivity{a->
                val view=a.window.decorView
                val bitmap=Bitmap.createBitmap(view.width.coerceAtLeast(1),view.height.coerceAtLeast(1),Bitmap.Config.ARGB_8888)
                view.draw(android.graphics.Canvas(bitmap))
                val out=File(System.getProperty("vfl.out")?:app.cacheDir.path,"screens/11_excel_workspace.png").apply{parentFile!!.mkdirs()}
                out.outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
            }
            assertEquals(3,store.session(session.id).current)
            // Explicit home button exits only the workspace; durable session remains.
            val tools=waitButton("أدوات الجلسة والخيارات المتقدمة")
            scenario.onActivity { tools.performClick() }
            scenario.onActivity {
                val dialog=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()
                buttons(dialog.window!!.decorView).single{it.text.toString()=="الرئيسية"}.performClick()
            }
            assertEquals(3,store.session(session.id).current)
        };store.close()
    }


    @Test fun sqliteIndexesAndExportsSixThousandRowsWithoutDecodingAllImages(){
        val f=workbook();val parts=linkedMapOf<String,ByteArray>()
        java.util.zip.ZipFile(f).use{z->z.entries().asSequence().forEach{e->parts[e.name]=z.getInputStream(e).use{it.readBytes()}}}
        val ss=XlsxPackage.SS
        val rows=buildString { append("<worksheet xmlns=\"$ss\"><sheetData><row r=\"1\"><c r=\"A1\" t=\"inlineStr\"><is><t>اسم الصنف</t></is></c><c r=\"B1\" t=\"inlineStr\"><is><t>الباركود</t></is></c></row>")
            for(r in 2..6001)append("<row r=\"$r\"><c r=\"A$r\" t=\"inlineStr\"><is><t>Product $r</t></is></c><c r=\"B$r\" t=\"inlineStr\"><is><t>${r.toString().padStart(13,'0')}</t></is></c></row>")
            append("</sheetData></worksheet>") }
        parts["xl/worksheets/sheet1.xml"]=rows.toByteArray()
        ZipOutputStream(f.outputStream()).use{z->parts.forEach{(n,v)->z.putNextEntry(ZipEntry(n));z.write(v);z.closeEntry()}}
        SessionStore(app).use{store->val source=store.copySource(Uri.fromFile(f));val t0=System.nanoTime()
            val s=XlsxPackage(source).use{store.create(source,"6000.xlsx",it.table(0,0),0,1,-1,2,true)}
            val t1=System.nanoTime();assertEquals(6000,store.list(s.id).size)
            assertEquals(6001,store.list(s.id,"0000000006001").single().row)
            val t2=System.nanoTime();store.position(s.id,6001);store.status(s.id,6001,"DEFERRED")
            val output=store.export(s.id);val t3=System.nanoTime()
            XlsxPackage(output).use{assertEquals(6000,it.table(0,0).products.size)}
            assertEquals(s.hash,XlsxPackage.sha256(source))
            val out=File(System.getProperty("vfl.out")?:app.cacheDir.path,"sqlite6000-host.txt").apply{parentFile!!.mkdirs()}
            out.writeText("HOST ROBOLECTRIC, not physical device: import_ms=${(t1-t0)/1000000}; lookup_ms=${(t2-t1)/1000000}; export_ms=${(t3-t2)/1000000}")
        }
    }

    @Test fun androidHarmonyParserAcceptsSafeXmlAndRejectsUtf16Doctype(){
        val factory=Class.forName("org.apache.harmony.xml.parsers.DocumentBuilderFactoryImpl").getDeclaredConstructor().newInstance() as javax.xml.parsers.DocumentBuilderFactory
        val safe="<worksheet xmlns=\"${XlsxPackage.SS}\"><sheetData/></worksheet>"
        assertEquals("worksheet",XlsxPackage.parse(safe.toByteArray(),factory).documentElement.localName)
        val unsafe="<?xml version=\"1.0\" encoding=\"UTF-16\"?><!DOCTYPE x [<!ENTITY bad SYSTEM \"file:///etc/passwd\">]><x>&bad;</x>"
        assertThrows(java.io.IOException::class.java){XlsxPackage.parse(unsafe.toByteArray(Charsets.UTF_16),factory)}
    }

    @Test fun exportDestinationCannotAliasOriginalSafDocument(){
        val a=Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADownload%2Fsource.xlsx")
        val b=Uri.parse("content://com.android.externalstorage.documents/tree/primary%3ADownload/document/primary%3ADownload%2Fsource.xlsx")
        val c=Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADownload%2Fresult.xlsx")
        assertTrue(com.makeuphouse.visualfinderlite.excel.DocumentIdentity.same(a,b))
        assertFalse(com.makeuphouse.visualfinderlite.excel.DocumentIdentity.same(a,c))
    }

    @Test fun queryDoesNotIncludeCommercialValuesAndRecognizesInternalCode(){
        assertTrue(SearchQueries.isRetailBarcode("4006381333931"));assertFalse(SearchQueries.isRetailBarcode("4006381333932"));assertFalse(SearchQueries.isRetailBarcode("A-33"))
        assertEquals(listOf("منتج", "A-33", "منتج A-33"),SearchQueries.variants("منتج","A-33"))
        assertEquals(listOf("00123"),SearchQueries.variants("","00123"))
        assertEquals(listOf("منتج"),SearchQueries.variants("منتج",""))
        assertTrue(SearchQueries.variants("","").isEmpty())
    }
}
