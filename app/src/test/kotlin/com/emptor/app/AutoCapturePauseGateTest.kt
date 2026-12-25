package com.emptor.app

import com.emptor.app.capture.AutoCapturePauseGate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** P0-01：返回目录、冷启恢复、切换/新建交易未点开始监听时，不得自动接收帧或触发核对。 */
class AutoCapturePauseGateTest {

    @Test
    fun defaultAndBindStaySuspendedUntilExplicitStart() {
        val gate = AutoCapturePauseGate()
        assertTrue(gate.autoSuspended)
        assertFalse(gate.canAccept("ses_old", stillActive = true))

        // 冷启恢复旧交易或切进旧交易查看：未点开始监听前继续拦截。
        gate.bind("ses_old")
        assertTrue(gate.autoSuspended)
        assertFalse(gate.canAccept("ses_old", stillActive = true))

        // 显式开始监听后放行当前交易。
        gate.start("ses_old")
        assertFalse(gate.autoSuspended)
        assertTrue(gate.canAccept("ses_old", stillActive = true))
        assertFalse(gate.canAccept("ses_old", stillActive = false))

        // 返回交易目录即暂停。
        gate.pauseOnDirectory()
        assertTrue(gate.autoSuspended)
        assertFalse(gate.canAccept("ses_old", stillActive = true))

        // 在目录新建另一笔交易，未点开始监听前仍保持暂停（防 P0-01 回归）。
        gate.bind("ses_new")
        assertTrue(gate.autoSuspended)
        assertFalse(gate.canAccept("ses_new", stillActive = true))
        assertFalse(gate.canAccept("ses_old", stillActive = true))

        // 在新交易明确开始监听后，只放行新交易、拒绝旧交易在途帧。
        gate.start("ses_new")
        assertTrue(gate.canAccept("ses_new", stillActive = true))
        assertFalse(gate.canAccept("ses_old", stillActive = true))
    }
}
