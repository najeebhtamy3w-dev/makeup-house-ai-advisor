package com.makeuphouse.visualfinderlite

import com.makeuphouse.visualfinderlite.excel.CatalogSearch
import com.makeuphouse.visualfinderlite.excel.SessionStore
import com.makeuphouse.visualfinderlite.excel.XlsxPackage
import org.junit.Assert.*
import org.junit.Test

class CatalogSearchTest {
    private fun product(row:Int,name:String,barcode:String="",code:String="",group:String="")=
        SessionStore.Product("fixture",row,name,barcode,group,null,"UNPROCESSED",null,null,null,null,code)
    private val rows=listOf(
        product(2,"كريم مرطّب","0001234","SKU-A","البشرة"),
        product(3,"كريم","00123","SKU-2","عناية الشعر"),
        product(4,"إضاءة العيون","000010","SKU-3","المكياج")
    )
    @Test fun exactNameRanksBeforePartialsAndMultiwordWorks(){
        assertEquals(listOf(3,2),CatalogSearch.find(rows,"كريم",CatalogSearch.Mode.NAME).visible.map{it.row})
        assertEquals(2,CatalogSearch.find(rows,"مرطب كريم",CatalogSearch.Mode.NAME).visible.single().row)
        assertEquals(4,CatalogSearch.find(rows,"اضاءة عيون",CatalogSearch.Mode.NAME).visible.single().row)
    }
    @Test fun codesAndGroupsHaveIndependentModes(){
        assertTrue(CatalogSearch.find(rows,"SKU-A",CatalogSearch.Mode.BARCODE).visible.isEmpty())
        assertEquals(2,CatalogSearch.find(rows,"sku-a",CatalogSearch.Mode.CODE).visible.single().row)
        assertEquals(3,CatalogSearch.find(rows,"00123",CatalogSearch.Mode.BARCODE).visible.first().row)
        assertEquals(2,CatalogSearch.find(rows,"٠٠٠١٢٣٤",CatalogSearch.Mode.BARCODE).visible.single().row)
        assertEquals(3,CatalogSearch.find(rows,"الشعر",CatalogSearch.Mode.GROUP).visible.single().row)
    }
    @Test fun blankIsNotACatalogDumpAndInternalHeaderRecognized(){
        assertEquals(0,CatalogSearch.find(rows,"  ",CatalogSearch.Mode.ALL).total)
        assertTrue(XlsxPackage.isInternalCode("الكود الداخلي"))
        assertTrue(XlsxPackage.isInternalCode("SKU"))
        assertFalse(XlsxPackage.isInternalCode("الباركود"))
    }
}
