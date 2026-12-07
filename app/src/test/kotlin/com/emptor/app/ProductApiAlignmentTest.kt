package com.emptor.app

import com.emptor.app.domain.ActiveSession
import com.emptor.app.fixture.AwaitingEngineApi
import com.emptor.app.ui.*
import com.emptor.app.ui.navigation.AppNavigator
import com.emptor.app.ui.navigation.AppPage
import com.emptor.app.ui.products.*
import com.emptor.app.ui.session.SessionViewModel
import com.emptor.app.ui.session.sessionDirectoryStatus
import com.emptor.engine.api.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.test.resetMain
import org.junit.Assert.*
import org.junit.Test

class ProductApiAlignmentTest {
    @Test fun sessionRowsUseReturnedCountsAndExplicitProcessing() {
        val row = SessionInfo("s","交易",1L,groupCount=2,pendingCount=3)
        assertEquals("2 个商品 · 3 件待确认",sessionDirectoryStatus(row,false))
        assertEquals("核对中…",sessionDirectoryStatus(row,true))
        assertTrue(sessionDirectoryStatus(row.copy(endedAt=2L),true).startsWith("已结束 · "))
    }

    @Test fun productDetailAndComparisonPreserveSourceStack() {
        val nav=AppNavigator()
        nav.openSession("s")
        nav.openComparison("s")
        nav.openProduct("s","g1")
        nav.openPoint("p")
        nav.openEvidence()
        nav.back()
        assertEquals(AppPage.Point("p"),nav.page)
        nav.back()
        assertEquals(AppPage.ProductDetail("s","g1"),nav.page)
        nav.back()
        assertEquals(AppPage.Comparison("s"),nav.page)
        nav.back()
        assertEquals(AppPage.SessionDetail("s"),nav.page)
    }

    @Test fun exactGroupMembershipExcludesDeletedUngroupedAndStaleAnchors() {
        fun row(id:String,key:String?,state:String="PROMOTED") = MaterialInfo(id,"TEXT",null,1L,1,state,groupKey=key)
        val materials=listOf(row("a","g1"),row("b","g2"),row("u",null),row("deleted","g1","DELETED"))
        val scoped=groupMaterials("g1",materials)
        assertEquals(listOf("a"),scoped.map{it.materialId})
        assertEquals(listOf("u"),groupMaterials("UNGROUPED",materials).map{it.materialId})
        fun point(id:String,key:String?,source:String)=ConfirmPoint(id,"s","确认","COND","USAGE",1,"问法","PENDING",listOf(Anchor(source,null,"原文")),groupKey=key)
        val points=listOf(point("p1","g1","a"),point("p2","g2","b"),point("stale","g1","b"),point("cross",null,"a"))
        assertEquals(listOf("p1"),groupPoints("g1",points,scoped).map{it.pointId})
        assertTrue(groupPoints("UNGROUPED",points,materials).isEmpty())
    }

    @Test fun tableUsesDimensionOrderAndDMaterialIdsWithoutInventingPointIds() {
        val table=GroupTable(listOf("b","a"),listOf("商品 B","商品 A"),ComparisonDimension.entries.map {
            GroupTableRow(it.name,listOf(GroupTableCell("原文值","m-b","原文", status = CellStatus.PRESENT, box = listOf(10.0, 20.0, 80.0, 90.0)),GroupTableCell(null,null,null, status = CellStatus.ABSENT)))
        })
        val columns=requireNotNull(comparisonColumns(table))
        assertEquals(listOf("b","a"),columns.map{it.groupKey})
        val cell=columns[0].cells[ComparisonDimension.PRICE]!!
        assertEquals("m-b",cell.materialId)
        assertNull(cell.pointId)
        assertEquals(Anchor("m-b", listOf(10.0, 20.0, 80.0, 90.0), "原文"), comparisonAnchor(cell))
        assertNull(comparisonAnchor(columns[1].cells[ComparisonDimension.PRICE]))
        assertEquals("材料里未见",comparisonText(columns[1].cells[ComparisonDimension.PRICE]))
        assertNull(comparisonColumns(table.copy(rows=table.rows.reversed())))
        assertFalse(canCompareGroups(listOf(GroupDirectoryRow("a","A",1,0),GroupDirectoryRow("b","B",0,0))))
    }

    @OptIn(ExperimentalCoroutinesApi::class, DelicateCoroutinesApi::class, ExperimentalStdlibApi::class)
    @Test fun viewModelCallsBatchApiAndMapsUngroupedToNull() = runBlocking {
        val main=newSingleThreadContext("group-api-main")
        Dispatchers.setMain(main)
        val models=TestViewModels()
        try {
            val active=ActiveSession()
            val rows=listOf(ProductGroup("g1","A",2,1),ProductGroup("UNGROUPED","未归类",1,0))
            val calls=mutableListOf<Triple<String,List<String>,String?>>()
            val saved=CompletableDeferred<Unit>()
            val api=object:EngineApi by AwaitingEngineApi() {
                override fun listSessions()=EngineResult.Ok(listOf(SessionInfo("s","交易",1L),SessionInfo("old","历史",1L,2L)))
                override fun listGroups(sessionId:String)=EngineResult.Ok(rows)
                override fun setMaterialGroup(sessionId:String,materialIds:List<String>,groupKey:String?):EngineResult<List<ProductGroup>> {
                    calls.add(Triple(sessionId,materialIds,groupKey))
                    return EngineResult.Ok(rows)
                }
                override fun getGroupTable(sessionId:String)=EngineResult.Ok(GroupTable(emptyList(),emptyList(),ComparisonDimension.entries.map{GroupTableRow(it.name,emptyList())}))
            }
            val vm=withContext(main){models.track(SessionViewModel(api,active))}
            withTimeout(5000){vm.ui.first{it.history.status==UiStatus.READY}}
            withContext(main){assertTrue(vm.selectSession("s")); vm.refreshGroupData(true)}
            assertEquals(rows,vm.groups.value.value)
            assertEquals(UiStatus.READY,vm.groupTable.value.status)
            withContext(main){vm.changeMaterialGroup("s",listOf("m1","m2","m1"),"UNGROUPED"){saved.complete(Unit)}}
            withTimeout(5000){saved.await()}
            assertEquals(listOf(Triple("s",listOf("m1","m2"),null)),calls)
            withContext(main){assertTrue(vm.selectSession("old"));vm.refreshGroupData();vm.changeMaterialGroup("old",listOf("m1"),"g1"){error("historical write")}}
            assertEquals(1,calls.size)
        } finally { models.close(); Dispatchers.resetMain(); main.close() }
    }
}
