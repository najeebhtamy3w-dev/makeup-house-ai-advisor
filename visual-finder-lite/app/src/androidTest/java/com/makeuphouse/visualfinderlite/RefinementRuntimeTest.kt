package com.makeuphouse.visualfinderlite

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import com.makeuphouse.visualfinderlite.excel.SessionStore
import com.makeuphouse.visualfinderlite.excel.WorkReport
import com.makeuphouse.visualfinderlite.excel.XlsxPackage
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RefinementRuntimeTest {
    private val app=InstrumentationRegistry.getInstrumentation().targetContext
    private val device=UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private fun click(text:String){
        if(!device.wait(Until.hasObject(By.text(text)),1000))UiScrollable(UiSelector().scrollable(true)).scrollIntoView(UiSelector().text(text))
        val view=device.wait(Until.findObject(By.text(text)),12000)
        assertNotNull("Missing $text",view);view!!.click()
        device.waitForIdle()
    }
    @Test fun homePrioritizesExcelAndStandaloneKeepsImageTools(){
        app.startActivity(Intent(app,HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        assertTrue(device.wait(Until.hasObject(By.text("استيراد ملف Excel")),12000))
        assertFalse(device.hasObject(By.res(app.packageName,"previewFrame")))
        click("البحث المستقل عن صور المنتجات")
        assertTrue(device.wait(Until.hasObject(By.res(app.packageName,"previewFrame")),12000))
        click("العودة إلى الرئيسية")
        assertTrue(device.wait(Until.hasObject(By.text("استيراد ملف Excel")),12000))
        device.takeScreenshot(File(app.getExternalFilesDir(null),"refinement-home.png"))
        click("خروج");click(app.getString(R.string.exit_cancel))
        assertTrue(device.wait(Until.hasObject(By.text("استيراد ملف Excel")),5000))
        click("خروج")
        val confirm=device.wait(Until.findObject(By.res("android","button1")),5000)
        assertNotNull(confirm);confirm!!.click()
        assertTrue(device.wait(Until.gone(By.text("استيراد ملف Excel")),5000))
    }
    @Test fun workspaceRolesApprovalReportsAndRecovery(){
        val fixture=File(app.cacheDir,"refinement-fixture.xlsx");FixtureDocumentsProvider().make(fixture)
        val image=File(app.cacheDir,"refinement-candidate.png")
        val bmp=Bitmap.createBitmap(100,120,Bitmap.Config.ARGB_8888);bmp.eraseColor(android.graphics.Color.MAGENTA)
        image.outputStream().use{bmp.compress(Bitmap.CompressFormat.PNG,100,it)};bmp.recycle()
        val session=SessionStore(app).use{store->
            val source=store.copySource(Uri.fromFile(fixture))
            val s=XlsxPackage(source).use{store.create(source,"refinement-fixture.xlsx",it.table(0,0),1,4,0,9,true)}
            store.receiveReference(store.newRequest(s.id,2),Uri.fromFile(image))
            store.receive(store.newRequest(s.id,2),Uri.fromFile(image),"synthetic runtime test")
            s
        }
        try{
            app.startActivity(Intent(app,ExcelActivity::class.java).putExtra("session",session.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            assertTrue(device.wait(Until.hasObject(By.text("الصورة الأصلية")),15000))
            assertEquals("An opened report/session must become the resume target",session.id,app.getSharedPreferences("excel_ui",android.content.Context.MODE_PRIVATE).getString("lastSession",null))
            val original=device.findObject(By.text("الصورة الأصلية")).visibleBounds
            val candidate=device.findObject(By.text("الصورة الجديدة")).visibleBounds
            assertTrue("Original must be physically right",original.centerX()>candidate.centerX())
            device.takeScreenshot(File(app.getExternalFilesDir(null),"refinement-image-panels.png"))
            assertTrue(device.hasObject(By.text("المعرض")));assertTrue(device.hasObject(By.text("الملفات")))
            val prev=device.findObject(By.text("السابق")).visibleBounds
            val next=device.findObject(By.text("التالي")).visibleBounds
            assertTrue("Previous is right of Next",prev.centerX()>next.centerX())
            click("اعتماد وحفظ");click("اعتماد وحفظ")
            assertTrue(device.wait(Until.hasObject(By.text("الصورة المعتمدة")),15000))
            // Approval must persist without opening a document picker or rewriting XLSX.
            assertFalse(device.hasObject(By.text("حفظ في")))
            SessionStore(app).use{store->
                val saved=store.get(session.id,2);assertNotNull(saved.approved);assertNull(saved.candidate)
                assertFalse(File(store.root,session.id).listFiles().orEmpty().any{it.name.startsWith("export_")&&it.extension=="xlsx"})
                assertEquals(session.hash,XlsxPackage.sha256(session.source))
                val reports=WorkReport.counts(store.list(session.id));assertEquals(1,reports.single{it.key=="ADDED"}.count)
                val report=File(app.cacheDir,"runtime-report.xlsx");WorkReport.write(report,listOf(saved))
                XlsxPackage(report).use{assertEquals(1,it.table(0,0).products.size)}
            }
            click("التالي")
            assertTrue(device.wait(Until.hasObject(By.text("منتج تجريبي 3")),15000))
            click("السابق")
            assertTrue(device.wait(Until.hasObject(By.text("الصورة المعتمدة")),15000))
            device.pressBack() // Workspace -> sessions.
            assertTrue(device.wait(Until.hasObject(By.text("جلسات Excel")),10000))
            device.pressBack() // Close the Activity before opening a fresh task.
            assertTrue(device.wait(Until.gone(By.text("جلسات Excel")),10000))
            app.startActivity(Intent(app,ExcelActivity::class.java).putExtra("session",session.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            assertTrue(device.wait(Until.hasObject(By.text("الصورة المعتمدة")),15000))
            click("التقارير")
            assertTrue(device.wait(Until.hasObject(By.text("الصور المضافة: 1")),10000))
            device.pressBack()
            val target=File(app.getExternalFilesDir(null),"refinement-workspace.png")
            device.takeScreenshot(target)
        }finally{SessionStore(app).use{it.deleteSession(session.id)};image.delete();fixture.delete()}
    }
}
