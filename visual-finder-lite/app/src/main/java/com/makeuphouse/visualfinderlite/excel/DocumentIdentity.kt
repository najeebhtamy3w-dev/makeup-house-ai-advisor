package com.makeuphouse.visualfinderlite.excel

import android.net.Uri
import android.provider.DocumentsContract

/** SAF tree and single-document URIs may name the same source. Never overwrite that source. */
object DocumentIdentity {
    fun same(a:Uri,b:Uri):Boolean {
        if(a==b)return true
        if(a.scheme!=b.scheme || a.authority!=b.authority)return false
        val first=runCatching{DocumentsContract.getDocumentId(a)}.getOrNull()
        val second=runCatching{DocumentsContract.getDocumentId(b)}.getOrNull()
        return first!=null && second!=null && first==second
    }
}
