package com.emptor.app

import com.emptor.app.domain.*
import com.emptor.app.fixture.AwaitingEngineApi
import com.emptor.app.ui.UiStatus
import com.emptor.app.ui.materials.MaterialsViewModel
import com.emptor.app.ui.materials.validLineBox
import com.emptor.engine.api.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

class IntakeReceiptTest {
    private val text=SubmitItem("TEXT",text="exact saved")
    private val missing=SubmitItem("TEXT",text="missing")
    private val image=SubmitItem("IMAGE",uri="content://private/saved")
    private val unknownImage=SubmitItem("IMAGE",uri="content://private/unknown")

    private fun api()=object:EngineApi by AwaitingEngineApi(){
        override fun getMaterials(sessionId:String):EngineResult<List<MaterialInfo>> = EngineResult.Ok(
            if(sessionId=="s") listOf(
                MaterialInfo("t","TEXT",null,1L,1,"STAGING"),
                MaterialInfo("i","IMAGE",null,2L,2,"PROMOTED"),
                MaterialInfo("deleted","TEXT",null,3L,3,"DELETED")
            ) else emptyList()
        )
        override fun getMaterialText(materialId:String):EngineResult<String> =
            EngineResult.Ok(if(materialId=="deleted") "missing" else "exact saved")
        override fun getAnchorImage(materialId:String,box:List<Double>?):EngineResult<AnchorImage> = EngineResult.Ok(AnchorImage("/public-result/original",null))
        override fun listJobs(sessionId:String)=EngineResult.Ok(listOf(JobStatus("job",JobState.FAILED,error="E_SCHEMA_INVALID")))
        override fun getAnalysisStatus(sessionId:String)=EngineResult.Ok(AnalysisStatus(AnalysisPhase.INCOMPLETE,2,1,JobStatus("job",JobState.FAILED)))
    }

    @Test fun exactTextAndImageOnlyWithoutDeletedOrForeign() {
        val inputs=listOf(text,missing,image,unknownImage)
        val compare:(String,String)->Boolean={uri,path->uri==image.uri && path=="/public-result/original"}
        assertEquals(setOf(text,image),confirmedSavedInputs(api(),"s",inputs,compare))
        assertTrue(confirmedSavedInputs(api(),"other",inputs,compare).isEmpty())
        assertTrue(confirmedSavedInputs(AwaitingEngineApi(),"s",inputs,compare).isEmpty())
    }

    @OptIn(ExperimentalCoroutinesApi::class, DelicateCoroutinesApi::class, ExperimentalStdlibApi::class)
    @Test fun restartReconcilesPartialFailedBatchWithoutLosingUnsavedOrForeign() = runBlocking {
        val main=newSingleThreadContext("receipt-main")
        Dispatchers.setMain(main)
        val models=TestViewModels()
        val store=MemoryPendingMaterialStore()
        val foreign=IntakeBatch("foreign","other",listOf(text),"other-job",failed=true)
        val batch=IntakeBatch("batch","s",listOf(text,missing,image,unknownImage),"job",failed=true)
        store.save(PendingMaterials(batches=listOf(batch,foreign)))
        val released=mutableListOf<String>()
        try {
            val vm=withContext(main){models.track(MaterialsViewModel(api(),ActiveSession("s"),FeatureEvents(),
                pendingStore=store,sameImage={uri,_->uri==image.uri}, releaseImages={released.addAll(it)}))}
            val state=withTimeout(8000){vm.ui.first{it.taskRecoveryVerified && it.intakeReady && it.pendingShare==listOf(missing,unknownImage)}}
            assertTrue(state.uncertainSubmission)
            assertEquals(listOf(missing,unknownImage),store.load().batches.first().items)
            assertEquals(foreign,store.load().batches.last())
            assertEquals(listOf(image.uri),released)
        } finally { models.close(); Dispatchers.resetMain(); main.close() }
    }

    @Test fun addedCountRequiresCompletedLocalBatchAndCountsDuplicateItems() {
        val done=JobStatus("job",JobState.DONE,duplicates=listOf("m","m"))
        assertEquals(0,receiptAddedCount(done,2))
        assertEquals("本次新增 0 份 · 已存在 2 份",submissionReceiptText(done,receiptAddedCount(done,2)))
        assertNull(receiptAddedCount(done,null))
        assertNull(receiptAddedCount(done,1))
        assertNull(receiptAddedCount(done.copy(state=JobState.FAILED),2))
        assertNull(submissionReceiptText(done.copy(state=JobState.FAILED),0))
    }

    @Test fun onlyValidatedPercentBoxesAreClickable() {
        assertTrue(validLineBox(listOf(5.0,10.0,95.0,12.0)))
        assertFalse(validLineBox(null))
        assertFalse(validLineBox(listOf(10.0,10.0,9.0,11.0)))
        assertFalse(validLineBox(listOf(0.0,0.0,Double.NaN,100.0)))
        assertFalse(validLineBox(listOf(0.0,0.0,101.0,100.0)))
    }
}
