package com.makeuphouse.visualfinderlite

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.provider.MediaStore
import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.makeuphouse.visualfinderlite.excel.CandidateImage
import com.makeuphouse.visualfinderlite.excel.ProductImageInput
import com.makeuphouse.visualfinderlite.excel.SessionStore
import com.makeuphouse.visualfinderlite.excel.XlsxPackage
import com.makeuphouse.visualfinderlite.web.ImageDownloader
import com.makeuphouse.visualfinderlite.web.ImageSniffer
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CandidateImageRuntimeTest {
    private val app=InstrumentationRegistry.getInstrumentation().targetContext
    private fun image(color:Int,encoding:Bitmap.CompressFormat):ByteArray {
        val bitmap=Bitmap.createBitmap(96,64,Bitmap.Config.ARGB_8888)
        try{
            bitmap.eraseColor(color)
            return ByteArrayOutputStream().use{out->assertTrue(bitmap.compress(encoding,100,out));out.toByteArray()}
        }finally{bitmap.recycle()}
    }
    @Test fun galleryAndWebsiteWebpFillTheCorrectRowsAndExportAsJpegOrPng(){
        val workbook=File(app.cacheDir,"candidate-fixture.xlsx")
        val camera=File(app.cacheDir,"camera-reference.jpg")
        val web=File(File(app.filesDir,"excel_downloads").apply{mkdirs()},"candidate-test.image")
        val resolver=app.contentResolver
        val galleryBytes=image(Color.GREEN,Bitmap.CompressFormat.WEBP_LOSSLESS)
        val websiteBytes=image(Color.BLUE,Bitmap.CompressFormat.WEBP_LOSSLESS)
        val gallery=resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,ContentValues().apply{
            put(MediaStore.Images.Media.DISPLAY_NAME,"vfl-gallery-test.webp")
            put(MediaStore.Images.Media.MIME_TYPE,"image/webp")
            put(MediaStore.Images.Media.RELATIVE_PATH,"Pictures/MakeupHouse")
            put(MediaStore.Images.Media.IS_PENDING,1)
        })!!
        try{
            resolver.openOutputStream(gallery)!!.use{it.write(galleryBytes)}
            resolver.update(gallery,ContentValues().apply{put(MediaStore.Images.Media.IS_PENDING,0)},null,null)
            FixtureDocumentsProvider().make(workbook)
            val originalSha=XlsxPackage.sha256(workbook)
            SessionStore(app).use{store->
                val input=store.copySource(Uri.fromFile(workbook))
                val session=XlsxPackage(input).use{store.create(input,"candidate-fixture.xlsx",it.table(0,0),1,4,0,9,true)}
                try{
                    val selected=ProductImageInput.DOWNLOADED_RESULT.receive(store,store.newRequest(session.id,2),gallery)
                    assertEquals(selected.file.path,store.get(session.id,2).candidate)
                    assertNull(store.get(session.id,3).candidate)
                    assertTrue(selected.mime in setOf("image/jpeg","image/png"))
                    val uri="data:image/webp;base64,"+Base64.encodeToString(websiteBytes,Base64.NO_WRAP)
                    val received=ImageDownloader(app,"VFL-runtime-test",web).download(uri,null)
                    assertEquals("image/webp",received.mime)
                    val downloaded=store.receive(store.newRequest(session.id,3),received.uri,"website")
                    assertEquals(downloaded.file.path,store.get(session.id,3).candidate)
                    assertNotEquals(selected.hash,downloaded.hash)
                    camera.writeBytes(image(Color.RED,Bitmap.CompressFormat.JPEG))
                    val reference=store.receiveReference(store.newRequest(session.id,3),Uri.fromFile(camera))
                    val sameRow=store.get(session.id,3)
                    assertEquals(reference.file.path,sameRow.referencePhoto)
                    assertEquals(downloaded.file.path,sameRow.candidate)
                    assertNull(sameRow.original)
                    assertNull(store.get(session.id,2).referencePhoto)
                    val photoOnly=store.receiveReference(store.newRequest(session.id,4),Uri.fromFile(camera))
                    assertEquals(photoOnly.file.path,store.get(session.id,4).referencePhoto)
                    assertNull(store.get(session.id,4).candidate)
                    val galleryRef=ProductImageInput.GALLERY_REFERENCE.receive(store,store.newRequest(session.id,5),gallery)
                    val fileRef=ProductImageInput.FILE_REFERENCE.receive(store,store.newRequest(session.id,6),Uri.fromFile(camera))
                    assertEquals(galleryRef.file.path,store.get(session.id,5).referencePhoto)
                    assertEquals(fileRef.file.path,store.get(session.id,6).referencePhoto)
                    assertTrue(galleryRef.mime in setOf("image/jpeg","image/png"))
                    assertNull(store.get(session.id,5).candidate)
                    assertNull(store.get(session.id,6).candidate)
                    val newRefWithExistingCandidate=ProductImageInput.GALLERY_REFERENCE.receive(store,store.newRequest(session.id,2),gallery)
                    assertEquals(newRefWithExistingCandidate.file.path,store.get(session.id,2).referencePhoto)
                    assertEquals(selected.file.path,store.get(session.id,2).candidate)
                    store.approve(session.id,2);store.approve(session.id,3)
                    XlsxPackage(store.export(session.id)).use{out->
                        val table=out.table(0,0)
                        val images=out.pictures(table.sheet).associateBy{it.row}
                        assertEquals(setOf(2,3),images.keys)
                        val row2=out.read(images.getValue(2).media)
                        val row3=out.read(images.getValue(3).media)
                        assertTrue(ImageSniffer.detect(row2) in setOf(ImageSniffer.PNG,ImageSniffer.JPEG))
                        assertTrue(ImageSniffer.detect(row3) in setOf(ImageSniffer.PNG,ImageSniffer.JPEG))
                        assertArrayEquals(selected.file.readBytes(),row2)
                        assertArrayEquals(downloaded.file.readBytes(),row3)
                        assertEquals(4328,table.products.size)
                    }
                    SessionStore(app).use{reopened->
                        val product=reopened.get(session.id,3)
                        assertEquals(reference.file.path,product.referencePhoto)
                        assertEquals(downloaded.file.path,product.approved)
                    }
                    assertArrayEquals(galleryBytes,resolver.openInputStream(gallery)!!.use{it.readBytes()})
                    assertArrayEquals(websiteBytes,web.readBytes())
                    assertEquals(originalSha,XlsxPackage.sha256(workbook))
                    assertEquals(originalSha,XlsxPackage.sha256(input))
                }finally{store.deleteSession(session.id)}
            }
            android.util.Log.i("VFL_IMAGE_TEST","GALLERY_FILES_CAMERA_ORIGINAL_WEB_RESULT_CANDIDATE_EXCEL_EXPORT_PASS")
        }finally{
            resolver.delete(gallery,null,null)
            workbook.delete();web.delete();camera.delete()
        }
    }
    @Test fun compatiblePhotosAreNotRecompressedAndHtmlIsRejected(){
        val f=File(app.cacheDir,"candidate-byte-check.part")
        try{
            for(format in listOf(Bitmap.CompressFormat.JPEG,Bitmap.CompressFormat.PNG)){
                val original=image(Color.RED,format)
                f.writeBytes(original)
                assertEquals(f,CandidateImage.compatibleCopy(f))
                assertArrayEquals(original,f.readBytes())
            }
            f.writeText("<html>Not an image</html>")
            assertThrows(IllegalArgumentException::class.java){CandidateImage.compatibleCopy(f)}
        }finally{f.delete()}
    }
}
