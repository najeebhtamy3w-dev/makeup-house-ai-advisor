package com.makeuphouse.visualfinderlite

import com.makeuphouse.visualfinderlite.excel.SessionStore.Product
import com.makeuphouse.visualfinderlite.excel.WorkReport
import com.makeuphouse.visualfinderlite.excel.XlsxPackage
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class WorkReportTest {
    private fun product(row:Int=2)=Product("session",row,"منتج & <مميز>","00123","مجموعة",null,"UNPROCESSED",null,null,null,null)
    @Test fun reportClassifiesApprovedDeferredMissingAndCorruptImages(){
        val rows=listOf(product(),product(3).copy(approved="a"),product(4).copy(original="o",approved="b"),product(5).copy(status="DEFERRED"),product(6).copy(status="NOT_FOUND"),product(7).copy(original="broken",imageState="INVALID"))
        val counts=WorkReport.counts(rows).associate{it.key to it.count}
        assertEquals(6,counts["ALL"]);assertEquals(2,counts["DONE"])
        assertEquals(1,counts["ADDED"]);assertEquals(1,counts["REPLACED"])
        assertEquals(1,counts["DEFERRED"]);assertEquals(1,counts["NOT_FOUND"])
        assertEquals(4,counts["MISSING"])
        assertEquals(listOf(2,5,6,7),WorkReport.select(rows,"MISSING").map{it.row})
    }
    @Test fun reportExportsTextCodesAndEscapedValuesWithoutChangingProducts(){
        val file=File.createTempFile("vfl-report-",".xlsx")
        try{
            val p=product().copy(name="=HYPERLINK(\"https://example.invalid\") & <نص>")
            WorkReport.write(file,listOf(p))
            XlsxPackage(file).use{pkg->
                val row=pkg.table(0,0).products.single()
                assertEquals("00123",row.cells[2]);assertEquals(p.name,row.cells[1])
                val xml=String(pkg.read("xl/worksheets/sheet1.xml"))
                assertFalse(xml.contains("<f>"));assertTrue(xml.contains("inlineStr"))
            }
            assertEquals("00123",p.code)
        }finally{file.delete()}
    }
}
