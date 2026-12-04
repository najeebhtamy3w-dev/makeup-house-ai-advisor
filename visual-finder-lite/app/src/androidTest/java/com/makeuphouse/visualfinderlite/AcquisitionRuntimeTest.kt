package com.makeuphouse.visualfinderlite

import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import com.makeuphouse.visualfinderlite.excel.SessionStore
import com.makeuphouse.visualfinderlite.excel.XlsxPackage
import com.makeuphouse.visualfinderlite.lens.GoogleReturn
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.regex.Pattern

@RunWith(AndroidJUnit4::class)
class AcquisitionRuntimeTest {
 private val inst=InstrumentationRegistry.getInstrumentation()
 private val app=inst.targetContext
 private val device=UiDevice.getInstance(inst)
 private fun session():SessionStore.Session=SessionStore(app).use{store->
  val fixture=File(app.cacheDir,"acquisition.xlsx");FixtureDocumentsProvider().make(fixture)
  val source=store.copySource(Uri.fromFile(fixture));fixture.delete()
  XlsxPackage(source).use{store.create(source,"acquisition.xlsx",it.table(0,0),1,4,0,9,true)}
 }
 private fun await(condition:()->Boolean){val until=System.currentTimeMillis()+20000;while(!condition()&&System.currentTimeMillis()<until)Thread.sleep(100);assertTrue(condition())}
 private fun cleanup(id:String){
  app.startActivity(Intent(app,HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
  device.waitForIdle()
  SessionStore(app).use{it.deleteSession(id)}
 }
 private fun image():Uri{
  val uri=app.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,ContentValues().apply{put(MediaStore.Images.Media.DISPLAY_NAME,"VFL-acquisition.png");put(MediaStore.Images.Media.MIME_TYPE,"image/png");put(MediaStore.Images.Media.IS_PENDING,1)})!!
  val bitmap=Bitmap.createBitmap(144,96,Bitmap.Config.ARGB_8888);bitmap.eraseColor(android.graphics.Color.CYAN)
  app.contentResolver.openOutputStream(uri)!!.use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)};bitmap.recycle()
  app.contentResolver.update(uri,ContentValues().apply{put(MediaStore.Images.Media.IS_PENDING,0)},null,null);return uri
 }
 @Test fun newPanelOpensRealPhotoPickerAndKeepsOriginalAndApprovalSeparate(){
  val s=session();val photo=image()
  try{
   app.startActivity(Intent(app,ExcelActivity::class.java).putExtra("session",s.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
   val button=device.wait(Until.findObject(By.desc("من المعرض إلى الصورة الجديدة")),15000);assertNotNull(button);button!!.click()
   assertTrue("Photo Picker must open",device.wait(Until.gone(By.pkg(app.packageName).depth(0)),10000))
   assertFalse("Must not use DocumentsUI",device.currentPackageName.contains("documentsui"))
   val tile=device.wait(Until.findObject(By.res(Pattern.compile(".*:id/(icon_thumbnail|thumbnail)"))),15000)
   if(tile==null){device.dumpWindowHierarchy(File(app.getExternalFilesDir(null),"picker-failure.xml"));device.takeScreenshot(File(app.getExternalFilesDir(null),"picker-failure.png"))}
   assertNotNull("Real picker image tile",tile);tile!!.click()
   await{SessionStore(app).use{it.get(s.id,2).candidate!=null}}
   SessionStore(app).use{store->val p=store.get(s.id,2);assertNull(p.referencePhoto);assertNull(p.original);assertNull(p.approved);assertNull(store.get(s.id,3).candidate)}
  }finally{app.contentResolver.delete(photo,null,null);cleanup(s.id)}
 }
 @Test fun sharedImageUsesExplicitSearchRowEvenAfterCurrentRowChanges(){
  val s=session();val photo=image()
  try{
   val token=SessionStore(app).use{it.position(s.id,3);it.newRequest(s.id,2)}
   GoogleReturn.remember(app,token)
   app.startActivity(Intent(app,GoogleResultActivity::class.java).setAction(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM,photo).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
   val target=device.wait(Until.findObject(By.text("منتج تجريبي 2 • صف 2")),15000);assertNotNull(target);target!!.click()
   await{SessionStore(app).use{it.get(s.id,2).candidate!=null}}
   SessionStore(app).use{val p=it.get(s.id,2);assertNull(p.approved);assertNull(p.referencePhoto);assertNull(it.get(s.id,3).candidate);assertEquals(2,it.session(s.id).current)}
  }finally{app.contentResolver.delete(photo,null,null);cleanup(s.id)}
 }
 @Test fun selectedGooglePreviewDownloadsOriginalViaSharedDownloader(){
  val s=session()
  val token=SessionStore(app).use{it.newRequest(s.id,2)}
  val intent=SearchActivity.results(app,"https://www.google.com/search?udm=2&q=synthetic").putExtra("excelToken",token).putExtra("excelSession",s.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
  val activity=inst.startActivitySync(intent) as SearchActivity
  try{
   inst.runOnMainSync{
    val web=activity.findViewById<android.webkit.WebView>(R.id.web)
    web.loadDataWithBaseURL("https://www.google.com/","""<html><meta name="viewport" content="width=device-width"><body style="margin:0"><a href="https://www.google.com/imgres?imgurl=https%3A%2F%2Fwww.gstatic.com%2Fwebp%2Fgallery%2F1.png"><img alt="preview" width="200" height="180" src="data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAIAAACQd1PeAAAADElEQVR4nGP4//8/AAX+Av4N70a4AAAAAElFTkSuQmCC"></a></body></html>""","text/html","UTF-8","https://www.google.com/search?udm=2&q=controlled-fixture")
   }
   val ready=java.util.concurrent.atomic.AtomicBoolean(false)
   await{
    inst.runOnMainSync{activity.findViewById<android.webkit.WebView>(R.id.web).evaluateJavascript("document.images.length === 1 && document.readyState === 'complete'"){ready.set(it=="true")}}
    ready.get()
   }
   val bounds=IntArray(4)
   inst.runOnMainSync{
    val web=activity.findViewById<android.webkit.WebView>(R.id.web)
    assertTrue("Controlled fixture must exercise Google's branch, url=${web.url}",com.makeuphouse.visualfinderlite.lens.GoogleImageChoice.isGooglePage(web.url.orEmpty()))
    val location=IntArray(2);web.getLocationOnScreen(location)
    bounds[0]=location[0];bounds[1]=location[1];bounds[2]=web.width;bounds[3]=web.height
   }
   assertTrue("Search WebView must be laid out",bounds[2]>0&&bounds[3]>0)
   device.takeScreenshot(File(app.getExternalFilesDir(null),"google-context-fixture.png"))
   device.swipe(bounds[0]+70,bounds[1]+80,bounds[0]+70,bounds[1]+80,150)
   val use=device.wait(Until.findObject(By.text("استخدام للصنف")),10000);assertNotNull("Contextual original image action",use);use!!.click()
   await{SessionStore(app).use{it.get(s.id,2).candidate!=null}}
   SessionStore(app).use{store->val p=store.get(s.id,2);val info=SessionStore.inspect(File(p.candidate!!));assertTrue("Must retrieve full image rather than 1px preview",info.width>100&&info.height>100);assertNull(p.approved);assertNull(store.get(s.id,3).candidate)}
  }catch(e:Throwable){
   device.dumpWindowHierarchy(File(app.getExternalFilesDir(null),"google-acquisition-failure.xml"))
   device.takeScreenshot(File(app.getExternalFilesDir(null),"google-acquisition-failure.png"));throw e
  }finally{inst.runOnMainSync{if(!activity.isFinishing)activity.finish()};cleanup(s.id)}
 }
}
