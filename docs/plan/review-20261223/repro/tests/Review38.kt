package com.emptor.engine.group
import com.emptor.engine.view.A11yControlState
import com.emptor.engine.view.A11yTreeParser
import org.junit.Test
import org.junit.Assert.*

class Review38 {
    @Test fun explicitSelectionWins() {
        assertEquals("进阶班", PageFactsExtractor.extract(listOf("基础班，已选", "已选：进阶班")).selected)
    }
    @Test fun rechargeTiersDiffer() {
        val a = PageFactsExtractor.extract(listOf("充值100元，已选"))
        val b = PageFactsExtractor.extract(listOf("充值200元，已选"))
        assertTrue("$a $b",a.conflictsWith(b))
    }
    @Test fun agreementIsNotTier() {
        val raw = """{"root":{"cls":"Frame","vid":"","text":"","desc":"","box":[0,0,100,100],"click":false,"children":[
          {"cls":"android.widget.TextView","vid":"prompt","text":"请选择班型","desc":"","box":[5,16,95,20],"click":false,"children":[]},
          {"cls":"android.widget.RadioButton","vid":"basic","text":"基础班","desc":"not selected","box":[5,25,49,33],"click":true,"children":[]},
          {"cls":"android.widget.CheckBox","vid":"agreement","text":"同意服务协议","desc":"checked","box":[5,55,95,60],"click":true,"children":[]}
        ]},"truncated":false}"""
        assertNull(A11yControlState.selectedLabel(A11yTreeParser.parse(raw)))
    }
}