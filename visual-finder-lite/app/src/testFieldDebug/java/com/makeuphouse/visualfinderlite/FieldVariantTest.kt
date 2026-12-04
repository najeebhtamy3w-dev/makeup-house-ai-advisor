package com.makeuphouse.visualfinderlite

import android.app.Application
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
class FieldVariantTest {
    @Test fun isolatedIdentityAndProviderUseFieldPackage(){
        val app=ApplicationProvider.getApplicationContext<Application>()
        assertEquals("com.makeuphouse.visualfinderlite.v2debug",BuildConfig.APPLICATION_ID)
        assertEquals(BuildConfig.APPLICATION_ID,app.packageName)
        assertTrue(BuildConfig.DEBUG)
        assertTrue(BuildConfig.SOURCE_COMMIT.matches(Regex("[0-9a-f]{40}")))
        val image=File(app.filesDir,"excel_sessions/contract/photo.png").apply{parentFile!!.mkdirs();writeBytes(byteArrayOf(1))}
        val uri=FileProvider.getUriForFile(app,"${app.packageName}.files",image)
        assertEquals("${BuildConfig.APPLICATION_ID}.files",uri.authority)
        assertTrue(app.filesDir.path.contains(BuildConfig.APPLICATION_ID))
    }
}
