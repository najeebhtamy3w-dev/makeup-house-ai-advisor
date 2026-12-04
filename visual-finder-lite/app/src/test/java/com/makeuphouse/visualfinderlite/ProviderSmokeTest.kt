package com.makeuphouse.visualfinderlite

import com.makeuphouse.visualfinderlite.yandex.YandexContract
import com.makeuphouse.visualfinderlite.yandex.YandexUploader
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** One opt-in real provider request. A rejection is recorded, never reclassified as a pass. */
class ProviderSmokeTest {
    @Test fun liveYandexAcceptsSyntheticJpeg() {
        assumeTrue(System.getProperty("vfl.provider")=="true")
        val image=File(System.getProperty("vfl.images"),"synthetic.jpg")
        val report=File(System.getProperty("vfl.out"),"provider-smoke.txt").apply{parentFile!!.mkdirs()}
        val jar=object:YandexUploader.CookieJar {
            private val cookies=mutableListOf<String>()
            override fun get(url:String)=cookies.joinToString("; ").ifBlank{null}
            override fun put(url:String,setCookie:String){cookies.add(setCookie.substringBefore(';'))}
        }
        try {
            val up=YandexUploader("Mozilla/5.0 (Linux; Android 16) AppleWebKit/537.36 Chrome/140.0 Mobile Safari/537.36",jar).upload(image)
            assertTrue(YandexContract.validId(up.cbirId))
            assertTrue(YandexContract.similarUrl(up).startsWith("https://yandex.com/"))
            report.writeText("PASS: real upload returned a valid cbir_id; no claim about result quality or phone WebView")
        }catch(e:Exception){report.writeText("FAIL/BLOCKED: ${e.javaClass.simpleName}: ${e.message}");throw e}
    }
}
