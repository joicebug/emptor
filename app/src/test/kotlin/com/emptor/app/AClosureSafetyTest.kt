package com.emptor.app

import com.emptor.app.ui.components.boundedImageZoom
import com.emptor.app.ui.materials.historicalJobHeadline
import com.emptor.engine.api.JobState
import org.junit.Assert.*
import org.junit.Test

class AClosureSafetyTest {
    @Test fun pinchZoomClampsAndRejectsInvalidFactors() {
        assertEquals(4f,boundedImageZoom(3f,2f),0f)
        assertEquals(1f,boundedImageZoom(1.5f,.1f),0f)
        assertEquals(2f,boundedImageZoom(2f,Float.NaN),0f)
        assertEquals(2f,boundedImageZoom(2f,0f),0f)
        assertEquals(3f,boundedImageZoom(2f,1.5f),0f)
    }
    @Test fun historicalCompletionDoesNotAssertCurrentAnalysisComplete() {
        assertEquals("历史任务已结束",historicalJobHeadline(JobState.DONE))
        assertEquals("历史任务失败",historicalJobHeadline(JobState.FAILED))
        assertEquals("历史任务状态未知",historicalJobHeadline(null))
    }
}
