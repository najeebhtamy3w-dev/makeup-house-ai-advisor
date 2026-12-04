package com.makeuphouse.visualfinderlite
import android.content.Intent
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
@RunWith(AndroidJUnit4::class)
class ImportRuntimeTest {
 private val inst=InstrumentationRegistry.getInstrumentation()
 private val device=UiDevice.getInstance(inst)
 private fun step(s:String){Log.i("VFL_IMPORT_TEST",s)}
 private fun click(s:String){assertTrue("Missing: $s",device.wait(Until.hasObject(By.text(java.util.regex.Pattern.compile(java.util.regex.Pattern.quote(s),java.util.regex.Pattern.CASE_INSENSITIVE or java.util.regex.Pattern.UNICODE_CASE))),20000));device.findObject(By.text(java.util.regex.Pattern.compile(java.util.regex.Pattern.quote(s),java.util.regex.Pattern.CASE_INSENSITIVE or java.util.regex.Pattern.UNICODE_CASE))).click();device.waitForIdle()}
 @org.junit.After fun captureState(){
 val app=inst.targetContext;device.dumpWindowHierarchy(java.io.File(app.getExternalFilesDir(null),"runtime-state.xml"));device.takeScreenshot(java.io.File(app.getExternalFilesDir(null),"runtime-state.png"))
 }
 @Test fun importThroughRealSafAutoSelectsSingleSheetAndRestoresSession(){
 val app=inst.targetContext
 val fixture=java.io.File(app.cacheDir,"runtime-input.xlsx");FixtureDocumentsProvider().make(fixture)
 val values=android.content.ContentValues().apply{put(android.provider.MediaStore.Downloads.DISPLAY_NAME,"منتجات_اختبار.xlsx");put(android.provider.MediaStore.Downloads.MIME_TYPE,"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");put(android.provider.MediaStore.Downloads.RELATIVE_PATH,"Download");put(android.provider.MediaStore.Downloads.IS_PENDING,1)}
 val download=app.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,values)!!
 app.contentResolver.openOutputStream(download)!!.use{out->fixture.inputStream().use{it.copyTo(out)}}
 app.contentResolver.update(download,android.content.ContentValues().apply{put(android.provider.MediaStore.Downloads.IS_PENDING,0)},null,null)
 step("OPEN_APP");app.startActivity(Intent(app,ExcelActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
 click("استيراد Excel");step("SAF_PICKER")
 if(!device.wait(Until.hasObject(By.text("منتجات_اختبار.xlsx")),4000)){
 val drawer=device.wait(Until.findObject(By.desc("Show roots")),10000)?:device.findObject(By.desc("Open navigation drawer"))
 drawer!!.click();device.waitForIdle()
 val root=device.wait(Until.findObject(By.res("com.android.documentsui:id/roots_list")),5000)
 val label=root?.findObject(By.text("Downloads"))?:device.findObjects(By.text("Downloads")).last()
 (label.parent?:label).click();device.waitForIdle()
 }
 click("منتجات_اختبار.xlsx");step("FILE_SELECTED")
 assertFalse("A recognized one-sheet workbook must not prompt for sheet selection",device.wait(Until.hasObject(By.text("اختر ورقة المنتجات")),2500))
 if(device.wait(Until.hasObject(By.text("تعيين الأعمدة — لا تتغير بيانات المصدر")),120000)){click("استيراد");step("COLUMNS_MAPPED")}
 if(device.wait(Until.hasObject(By.text("أوافق")),5000))click("أوافق")
 val imported=device.wait(Until.hasObject(By.textContains("إجمالي 4328")),30000)
 assertTrue("The session must contain all 4,328 products",imported);step("SESSION_VISIBLE=$imported")
 if(imported&&!device.hasObject(By.textContains("صف 2")))runCatching{UiScrollable(UiSelector().scrollable(true)).scrollIntoView(UiSelector().textContains("صف 2"))}
 val ok=device.wait(Until.hasObject(By.textContains("صف 2")),20000)
 if(!ok){device.dumpWindowHierarchy(java.io.File(app.getExternalFilesDir(null),"import-failure.xml"));device.takeScreenshot(java.io.File(app.getExternalFilesDir(null),"import-failure.png"))}
 assertTrue("Import never reached first product",ok);step("FIRST_PRODUCT_SHOWN")
 device.pressBack()
 assertTrue("Saved session was not listed",device.wait(Until.hasObject(By.textContains("تصدير بلاس • صف")),20000))
 device.findObject(By.textContains("تصدير بلاس • صف")).click()
 assertTrue("Saved session did not reopen",device.wait(Until.hasObject(By.textContains("إجمالي 4328")),20000))
 step("SAVED_SESSION_REOPENED")
 click("بحث عن منتج في Excel")
 val searchInput=device.wait(Until.findObject(By.clazz("android.widget.EditText")),12000)
 assertNotNull("Excel search must have its own text field",searchInput)
 searchInput!!.text="منتج تجريبي 3"
 click("بحث")
 val match=device.wait(Until.findObject(By.textStartsWith("منتج تجريبي 3 • صف 3")),18000)
 assertNotNull("Name-only Excel search must offer the matching row",match)
 match!!.click()
 assertTrue("Name search did not open the selected row",device.wait(Until.hasObject(By.text("منتج تجريبي 3")),20000))
 step("EXCEL_NAME_SEARCH_OPENED_ROW")
 click("ماسح الباركود")
 val scannerOrResult=By.text(java.util.regex.Pattern.compile("قراءة الباركود|منتج تجريبي 4"))
 assertTrue("The scan button did not launch the in-app live scanner or resolve the barcode",
     device.wait(Until.hasObject(scannerOrResult),12000))
 step("LIVE_SCANNER_OPENED_OR_RESOLVED")
 assertTrue("Live camera stream never routed EAN-13 to the matching Excel row",
     device.wait(Until.hasObject(By.text("منتج تجريبي 4")),55000))
 step("LIVE_CAMERA_EAN13_OPENED_MATCHING_ROW")
 }
}
