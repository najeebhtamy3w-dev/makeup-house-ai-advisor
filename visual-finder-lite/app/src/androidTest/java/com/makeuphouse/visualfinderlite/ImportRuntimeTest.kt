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
 @Test fun importThroughRealSafAndSheetDialogCreatesWorkspace(){
 val app=inst.targetContext;step("OPEN_APP");app.startActivity(Intent(app,ExcelActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
 click("استيراد Excel");step("SAF_PICKER")
 val drawer=device.wait(Until.findObject(By.desc("Show roots")),10000)?:device.findObject(By.desc("Open navigation drawer"))
 if(drawer!=null)drawer.click()else device.findObject(By.res("com.android.documentsui:id/roots_toolbar")).click()
 click("VFL fixtures");click("منتجات_اختبار.xlsx");step("FILE_SELECTED")
 if(device.wait(Until.hasObject(By.text("اختر ورقة المنتجات")),5000)){click("تصدير بلاس");step("SHEET_SELECTED")}
 if(device.wait(Until.hasObject(By.text("تعيين الأعمدة — لا تتغير بيانات المصدر")),10000)){click("استيراد");step("COLUMNS_MAPPED")}
 if(device.wait(Until.hasObject(By.text("أوافق")),5000))click("أوافق")
 val ok=device.wait(Until.hasObject(By.textContains("صف 2")),20000)
 if(!ok){device.dumpWindowHierarchy(java.io.File(app.getExternalFilesDir(null),"import-failure.xml"));device.takeScreenshot(java.io.File(app.getExternalFilesDir(null),"import-failure.png"))}
 assertTrue("Import never reached first product",ok);step("FIRST_PRODUCT_SHOWN")
 }
}
