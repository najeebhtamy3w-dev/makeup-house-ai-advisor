package com.makeuphouse.visualfinderlite.lens

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri

/** Public Google Images UI and an optional Android share target. */
object GoogleLens {
    const val GOOGLE_APP = "com.google.android.googlequicksearchbox"
    const val WEB_URL = "https://images.google.com/"
    const val INSTAGRAM_QUERY = "instagram"

    fun textImages(query: String): String = Uri.parse("https://www.google.com/search").buildUpon()
        .appendQueryParameter("udm", "2").appendQueryParameter("q", query).build().toString()

    /** Open only a user-selected HTTPS result in the in-app browser. Never consume a result automatically. */
    fun resultPage(value: String): String? = runCatching {
        val url = java.net.URI(value.trim())
        if (!url.scheme.equals("https", ignoreCase = true) || url.host.isNullOrBlank() ||
            url.rawUserInfo != null || url.port !in setOf(-1, 443)) null else url.toASCIIString()
    }.getOrNull()

    // Android WebView's mobile variant often hides the documented image-upload control.
    // Preserve the actual Chromium major version while asking for the desktop interface.
    fun desktopUserAgent(webViewUserAgent: String): String {
        val chromium = Regex("Chrome/([0-9]+)").find(webViewUserAgent)?.groupValues?.get(1) ?: "131"
        return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chromium.0.0.0 Safari/537.36"
    }

    fun canShare(c: Context): Boolean =
        Intent(Intent.ACTION_SEND).setType("image/jpeg").setPackage(GOOGLE_APP)
            .resolveActivity(c.packageManager) != null

    fun shareIntent(image: Uri): Intent = Intent(Intent.ACTION_SEND)
        .setType("image/jpeg")
        .putExtra(Intent.EXTRA_STREAM, image)
        .setPackage(GOOGLE_APP)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        .apply { clipData = ClipData.newRawUri("product", image) }
}
