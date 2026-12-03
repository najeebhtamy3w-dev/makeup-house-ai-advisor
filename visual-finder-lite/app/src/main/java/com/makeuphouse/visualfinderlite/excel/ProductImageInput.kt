package com.makeuphouse.visualfinderlite.excel

import android.net.Uri

/** A local reference is never an Excel replacement. Only an explicit result can be approved. */
enum class ProductImageInput(val tokenKey: String, private val reference: Boolean) {
    GALLERY_REFERENCE("galleryReferenceToken", true),
    FILE_REFERENCE("fileReferenceToken", true),
    DOWNLOADED_RESULT("downloadedResultToken", false);

    fun receive(store: SessionStore, token: String, uri: Uri) =
        if (reference) store.receiveReference(token, uri) else store.receive(token, uri, "نتيجة منزّلة")
}
