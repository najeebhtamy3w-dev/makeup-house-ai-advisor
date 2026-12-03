package com.makeuphouse.visualfinderlite

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.makeuphouse.visualfinderlite.image.ImageStore
import com.makeuphouse.visualfinderlite.lens.GoogleLens
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SearchHandoffRuntimeTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext

    @Test fun homeExitCanBeCancelledAndConfirmed() {
        val activity = instrumentation.startActivitySync(Intent(app, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val device = UiDevice.getInstance(instrumentation)
        try {
            val exit = By.res(app.packageName, "btnExit")
            assertTrue(device.wait(Until.hasObject(exit), 5000))
            device.findObject(exit).click()
            val cancel = By.text(app.getString(R.string.exit_cancel))
            assertTrue(device.wait(Until.hasObject(cancel), 5000))
            device.findObject(cancel).click()
            assertTrue("Cancel dialog must dismiss", device.wait(Until.gone(cancel), 5000))
            assertFalse(activity.isFinishing)
            val homeExit = device.wait(Until.findObject(exit), 5000)
            assertNotNull("Home button must return after closing the dialog", homeExit)
            homeExit!!.click()
            val confirm = device.wait(Until.findObject(By.res("android", "button1")), 5000)
            assertNotNull("Dialog must show its positive button", confirm)
            confirm!!.click()
            assertTrue(device.wait(Until.gone(exit), 5000))
            assertTrue(activity.isFinishing || activity.isDestroyed)
            Log.i("VFL_SEARCH_TEST", "HOME_EXIT_CANCEL_AND_CONFIRM_PASS")
        } finally {
            if (!activity.isFinishing) instrumentation.runOnMainSync { activity.finish() }
        }
    }

    @Test fun browserIsPresentedWithoutWaitingForYandex() {
        val store = ImageStore(app)
        val file = store.newPreparedFile()
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        try {
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            val start = SystemClock.elapsedRealtime()
            val activity = instrumentation.startActivitySync(SearchActivity.yandexImage(app, store.uriFor(file), prepared = true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as SearchActivity
            try {
                val elapsed = SystemClock.elapsedRealtime() - start
                instrumentation.runOnMainSync {
                    assertTrue(activity.findViewById<TextView>(R.id.banner).text.isNotEmpty())
                    assertNotNull(activity.findViewById<android.webkit.WebView>(R.id.web))
                }
                assertTrue("Browser Activity must resume promptly: ${elapsed}ms", elapsed < 8000)
                Log.i("VFL_SEARCH_TEST", "YANDEX_BROWSER_RESUMED_MS=$elapsed")
            } finally {
                instrumentation.runOnMainSync { activity.finish() }
            }
        } finally {
            bitmap.recycle()
            file.delete()
        }
    }

    @Test fun googleImageSearchUsesDedicatedRoutes() {
        val query = "كريم CeraVe 50+ & 100%"
        val textUrl = Uri.parse(GoogleLens.textImages(query))
        assertEquals("www.google.com", textUrl.host)
        assertEquals("2", textUrl.getQueryParameter("udm"))
        assertEquals(query, textUrl.getQueryParameter("q"))
        assertTrue(GoogleLens.desktopUserAgent("some Android Chrome/125.0.22 Mobile").contains("Chrome/125.0.0.0"))
        assertTrue(GoogleLens.WEB_URL.startsWith("https://images.google.com/"))
        val photo = Uri.parse("content://com.example.files/search.jpg")
        val share = GoogleLens.shareIntent(photo)
        assertEquals(Intent.ACTION_SEND, share.action)
        assertEquals(GoogleLens.GOOGLE_APP, share.`package`)
        assertEquals(photo, share.clipData!!.getItemAt(0).uri)
        assertTrue((share.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)
        assertEquals("https://example.com/item?a=1", GoogleLens.resultPage(" https://example.com/item?a=1 "))
        for (bad in listOf("file:///etc/hosts", "javascript:alert(1)", "https://user@host.test", "http://host.test")) {
            assertNull(bad, GoogleLens.resultPage(bad))
        }
        Log.i("VFL_SEARCH_TEST", "GOOGLE_NATIVE_PHOTO_SHARE_AND_HTTPS_RESULT_LINK_PASS")
    }
}
