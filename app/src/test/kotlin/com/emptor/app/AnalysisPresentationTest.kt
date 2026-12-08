package com.emptor.app

import com.emptor.app.ui.*
import com.emptor.app.ui.dialogue.DialogueIntake
import com.emptor.app.ui.dialogue.DialogueReview
import com.emptor.app.ui.dialogue.dialogueStatus
import com.emptor.app.ui.products.*
import com.emptor.engine.api.*
import org.junit.Assert.*
import org.junit.Test

class AnalysisPresentationTest {
    @Test fun modelRequiredWinsOverDoneWithSkips() {
        val job = JobStatus("j", JobState.DONE, skipped=listOf(JobSkip("m","未配置模型")))
        val analysis = DataState(UiStatus.READY, AnalysisStatus(AnalysisPhase.MODEL_REQUIRED,1,1,job))
        assertEquals("材料已保存，等待模型配置", analysisHeadline(analysis,DataState(UiStatus.READY,job)))
        assertEquals(analysisHeadline(analysis), dialogueStatus(DialogueIntake(analysis=analysis),DialogueReview(analysis,DataState(UiStatus.EMPTY))))
    }

    @Test fun fiveSurfacesShareHeadlineForAllPhasesAndJobs() {
        for (phase in AnalysisPhase.entries) for (state in JobState.entries) {
            val job=JobStatus("j",state)
            val analysis=DataState(UiStatus.READY,AnalysisStatus(phase,2,1,job))
            val jobData=DataState(UiStatus.READY,job)
            val expected=analysisHeadline(phase,job)
            // TaskRecovery and material list pass the live job; overview and product use the analysis snapshot.
            assertEquals("task",expected,analysisHeadline(analysis,jobData))
            assertEquals("material",expected,analysisHeadline(analysis,jobData))
            assertEquals("overview",expected,analysisHeadline(analysis))
            assertEquals("product",expected,analysisHeadline(analysis.value?.phase,analysis.value?.latestJob))
            assertEquals("dialogue",expected,dialogueStatus(DialogueIntake(analysis=analysis,job=jobData),DialogueReview(analysis,DataState(UiStatus.EMPTY))))
        }
    }

    @Test fun jobDoneWithoutAnalysisDoesNotClaimCompletion() {
        assertEquals("任务已结束，核对状态待确认",analysisHeadline(null,JobStatus("j",JobState.DONE)))
        assertEquals("本轮核对不完整",analysisHeadline(AnalysisPhase.INCOMPLETE,JobStatus("j",JobState.DONE)))
        assertEquals("核对状态读取失败",analysisHeadline(DataState(UiStatus.ERROR),DataState(UiStatus.READY,JobStatus("j",JobState.DONE))))
        assertEquals("已保存",savedMaterialLabel("STAGING"))
        assertEquals("已保存",savedMaterialLabel("PROMOTED"))
    }

    @Test fun modelRoundSeparatesCoverageAndFailureCategories() {
        val job = JobStatus("j", JobState.DONE,
            skipped = listOf(JobSkip("m1", "缺图"), JobSkip("m1", "未分析")),
            truncated = listOf("m1", "m2", "m2"),
            duplicates = listOf("m3", "m3"),
            notices = listOf("丢弃候选"))
        assertEquals(listOf("本轮模型覆盖：暂未提供送达材料数", "未分析（跳过）：1 份",
            "可能截断：2 份"), modelRoundLines(job))
        assertEquals("本轮模型覆盖：2 份材料", modelRoundLines(job, listOf("m1", "m2", "m2")).first())
        assertEquals("本轮模型覆盖：0 份材料", modelRoundLines(job, emptyList()).first())
        assertEquals("本轮核对结束", analysisHeadline(AnalysisPhase.COMPLETE,
            JobStatus("j", JobState.DONE, duplicates = listOf("m1"))))
    }

    @Test fun incompleteRoundDoesNotInventFinalCounts() {
        assertTrue(modelRoundLines(null).isEmpty())
        assertEquals(listOf("本轮模型覆盖：核对中，送达材料数待报告"),
            modelRoundLines(JobStatus("j", JobState.RUNNING)))
    }

    @Test fun zeroValueCategoriesAreOmitted() {
        assertEquals(listOf("本轮模型覆盖：暂未提供送达材料数"),
            modelRoundLines(JobStatus("j", JobState.DONE)))
        assertEquals(listOf("本轮模型覆盖：暂未提供送达材料数", "未分析（跳过）：1 份"),
            modelRoundLines(JobStatus("j", JobState.DONE, skipped = listOf(JobSkip("m1", "缺图")))))
    }

    @Test fun currentRoundOnlyMatchesAnalysisSnapshot() {
        val round = JobStatus("j2", JobState.DONE)
        val analysis = DataState(UiStatus.READY, AnalysisStatus(AnalysisPhase.COMPLETE, 1, 1, round))
        assertEquals(round, currentRoundJob(analysis, round))
        assertNull(currentRoundJob(analysis, JobStatus("j1", JobState.DONE)))
        assertNull(currentRoundJob(DataState(UiStatus.EMPTY), round))
        assertNull(currentRoundJob(analysis, null))
    }

    @Test fun tableNeverConfusesUnknownWithAbsent() {
        val pending=ComparisonCell(null, materialId="stale", status=CellStatus.UNANALYZED)
        assertEquals("未分析",comparisonText(pending))
        assertFalse(comparisonClickable(pending))
        assertEquals("材料里未见",comparisonText(ComparisonCell(null,status=CellStatus.ABSENT)))
        assertTrue(comparisonClickable(ComparisonCell(null,status=CellStatus.ABSENT)))
        assertTrue(comparisonClickable(ComparisonCell("原文",materialId="m",quote="原文",status=CellStatus.PRESENT)))
        assertFalse(comparisonClickable(ComparisonCell(null,status=CellStatus.PRESENT)))
    }
}
