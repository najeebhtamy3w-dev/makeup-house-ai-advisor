package com.makeuphouse.visualfinderlite.lens

import java.net.URI
import java.net.URLDecoder

/** Resolve only the image the user selected. Never scrape unrelated results or send workbook data. */
object GoogleImageChoice {
    fun isGooglePage(value:String)=runCatching{val h=URI(value).host.orEmpty().lowercase();h=="google.com"||h.endsWith(".google.com")}.getOrDefault(false)
    private fun safe(value:String):String?=runCatching{URI(value).let{if(it.scheme=="https"&&it.host!=null&&it.rawUserInfo==null&&it.port in setOf(-1,443))it.toASCIIString()else null}}.getOrNull()
    fun original(links:List<String>):String? {
        // Google's imgres links contain an explicit original image URL; prefer it over the rendered thumbnail.
        for(link in links){
            if(!isGooglePage(link))continue
            val query=runCatching{URI(link).rawQuery}.getOrNull().orEmpty()
            for(pair in query.split('&')){
                val key=pair.substringBefore('=')
                if(key in setOf("imgurl","mediaurl")){
                    val decoded=runCatching{URLDecoder.decode(pair.substringAfter('=',""),"UTF-8")}.getOrNull()
                    decoded?.let(::safe)?.let{return it}
                }
            }
        }
        return links.firstOrNull()?.let(::safe)?.takeIf{
            val host=URI(it).host.lowercase()
            !isGooglePage(it)&&!host.endsWith("gstatic.com")&&!host.endsWith("googleusercontent.com")
        }
    }
    fun contextScript(x:Float,y:Float):String = """(function(){
        var node=document.elementFromPoint(window.innerWidth*$x,window.innerHeight*$y);
        var img=node && (node.tagName==='IMG'?node:node.querySelector('img'));
        var links=[];
        for(var n=node,i=0;n&&i<8;n=n.parentElement,i++){
            if(n.tagName==='A'&&n.href)links.push(n.href);
            ['data-iurl','data-ou'].forEach(function(k){var v=n.getAttribute(k);if(v)links.push(v);});
        }
        return JSON.stringify({src:img?(img.currentSrc||img.src):'',links:links});
    })()""".trimIndent()
}
