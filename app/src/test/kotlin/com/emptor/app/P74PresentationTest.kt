package com.emptor.app

import com.emptor.app.domain.*
import com.emptor.app.ui.components.*
import com.emptor.app.ui.materials.materialFailures
import com.emptor.app.ui.materials.pageKindLabel
import com.emptor.app.ui.session.modelFieldErrors
import com.emptor.app.ui.session.sessionDisplayTitles
import com.emptor.engine.api.*
import org.junit.Assert.*
import org.junit.Test

class P74PresentationTest {
    @Test fun removeOnlyEditableItemAndPreserveActiveAndForeignBatches() {
        val a=SubmitItem("TEXT",text="a")
        val b=SubmitItem("TEXT",text="b")
        val c=SubmitItem("IMAGE",uri="content://private/c")
        val active=IntakeBatch("active","s",listOf(c),"job")
        val foreign=IntakeBatch("other","t",listOf(a),failed=true)
        val state=PendingMaterials(listOf(a,b),listOf(IntakeBatch("failed","s",listOf(a,c),failed=true),active,foreign))
        val next=state.withoutVisibleItem("s",a)
        assertEquals(listOf(b),next.drafts)
        assertEquals(listOf(c),next.batches.first().items)
        assertEquals(active,next.batches[1])
        assertEquals(foreign,next.batches[2])
        assertEquals(listOf(b,c),next.visible("s"))
    }

    @Test fun longImageSlicesCoverOriginalWithoutGaps() {
        val rows=imageSlices(6101)
        assertEquals(0,rows.first().top)
        assertEquals(6101,rows.last().bottom)
        assertTrue(rows.zipWithNext().all{(a,b)->a.bottom==b.top})
        assertTrue(rows.all{it.bottom-it.top<=1024})
        assertEquals(4,regionSample(8000,2048))
        assertTrue(imageSlices(0).isEmpty())
    }

    @Test fun duplicateTitlesAreStableAndUniqueEvenAtSameTimestamp() {
        val a=SessionInfo("a","交易",1000)
        val b=SessionInfo("b","交易",1000)
        val single=SessionInfo("c","其他",1000)
        val result=sessionDisplayTitles(listOf(b,a,single))
        assertNotEquals(result["a"],result["b"])
        assertEquals(result,sessionDisplayTitles(listOf(a,single,b)))
        assertEquals("其他",result["c"])
    }

    @Test fun changedEndpointRequiresExplicitKeyForProbeAndSave() {
        assertTrue(modelFieldErrors("https://example.com/v1","model","","https://example.com/v1",true).valid)
        assertNotNull(modelFieldErrors("https://example.org/v1","model","","https://example.com/v1",true).key)
        assertNotNull(modelFieldErrors("http://example.com/v1","model","key",null,false).url)
        assertNotNull(modelFieldErrors("https://example.com/v1?token=x","","key",null,false).url)
        assertNotNull(modelFieldErrors("https://example.com/v1","","key",null,false).model)
    }

    @Test fun materialFailuresAreGroupedWithoutClaimingOcrIsMissing() {
        val job=JobStatus("j",JobState.DONE,skipped=listOf(JobSkip("a","图片暂时读不了（这台机器没配 OCR）"),JobSkip("a","图片暂时读不了（这台机器没配 OCR）"),JobSkip("b","原文未核实")),truncated=listOf("a"))
        val issues=materialFailures(job)
        assertEquals(2,issues.size)
        assertEquals(2,issues.getValue("a").size)
        assertTrue(issues.getValue("a").none{it.contains("没配 OCR")})
        assertEquals(listOf("原文未核实"),issues["b"])
        assertEquals("商品页面",pageKindLabel("PRODUCT"))
    }
}
