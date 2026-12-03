package com.makeuphouse.visualfinderlite.excel

import java.text.Normalizer
import java.util.Locale

/** Search the imported sheet only; exact matches appear before partial matches. */
internal object CatalogSearch {
    enum class Mode(val title:String) {
        ALL("كل الحقول"), NAME("اسم الصنف"), CODE("الكود الداخلي"), BARCODE("الباركود"), GROUP("المجموعة")
    }
    data class Hit<T>(val visible:List<T>,val total:Int)
    private val marks=Regex("[\\p{M}ـ\\p{Cf}]")
    private val separators=Regex("[\\s\\p{Z}]+")
    fun normalize(value:String):String = Normalizer.normalize(value,Normalizer.Form.NFKC)
        .lowercase(Locale.ROOT).replace(marks,"")
        .replace('أ','ا').replace('إ','ا').replace('آ','ا').replace('ٱ','ا').replace('ى','ي').replace('ة','ه')
        .map{ch->Character.digit(ch,10).let{if(it>=0)('0'.code+it).toChar() else ch}}
        .joinToString("").trim().replace(separators," ")

    fun find(rows:List<SessionStore.Product>,input:String,mode:Mode,limit:Int=100):Hit<SessionStore.Product>{
        val needle=normalize(input);if(needle.isEmpty())return Hit(emptyList(),0)
        val words=needle.split(' ')
        val exact=ArrayList<SessionStore.Product>()
        val partial=ArrayList<SessionStore.Product>()
        for(row in rows){
            val candidates=when(mode){
                Mode.ALL -> listOf(row.name,row.altCode,row.code,row.group)
                Mode.NAME -> listOf(row.name)
                Mode.CODE -> listOf(row.altCode)
                Mode.BARCODE -> listOf(row.code)
                Mode.GROUP -> listOf(row.group)
            }.map(::normalize)
            if(needle in candidates)exact.add(row)
            else if(candidates.any{value->words.all{word->value.contains(word)}})partial.add(row)
        }
        return Hit((exact+partial).take(limit),exact.size+partial.size)
    }
}
