package com.makeuphouse.visualfinderlite.lens

import android.content.Context
import org.json.JSONArray

/** Private durable return bookmarks; never infer a returned image's row from the current selection. */
object GoogleReturn {
    private fun prefs(c:Context)=c.getSharedPreferences("google_return",Context.MODE_PRIVATE)
    fun tokens(c:Context):List<String> = runCatching{val a=JSONArray(prefs(c).getString("tokens","[]"));(0 until a.length()).map{a.getString(it)}}.getOrDefault(emptyList())
    fun remember(c:Context,token:String){check(prefs(c).edit().putString("tokens",JSONArray((listOf(token)+tokens(c)).distinct().take(20)).toString()).commit())}
    fun forget(c:Context,token:String){prefs(c).edit().putString("tokens",JSONArray(tokens(c).filter{it!=token}).toString()).commit()}
}
