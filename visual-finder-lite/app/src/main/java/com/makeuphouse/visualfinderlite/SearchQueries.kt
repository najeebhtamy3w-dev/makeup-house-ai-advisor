package com.makeuphouse.visualfinderlite

/** Query preparation never writes product identity back to the workbook. No network on row change. */
object SearchQueries {
    fun isRetailBarcode(code:String):Boolean {
        if(code.length !in setOf(8,12,13,14)||code.any{!it.isDigit()})return false
        val body=code.dropLast(1).reversed();val sum=body.mapIndexed{i,c->c.digitToInt()*(if(i%2==0)3 else 1)}.sum()
        return (10-sum%10)%10==code.last().digitToInt()
    }
    fun variants(name:String,code:String):List<String> {
        val clean=name.replace(Regex("\\s+")," ").trim()
        return buildList {
            if(isRetailBarcode(code)&&clean.isNotBlank())add("$clean $code")
            if(clean.isNotBlank())add(clean)
            if(code.isNotBlank())add(code)
            if(!isRetailBarcode(code)&&clean.isNotBlank()&&code.isNotBlank())add("$clean $code")
        }.distinct()
    }
}
