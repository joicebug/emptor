package com.emptor.engine.group

/**
 * 归组的统一入口。
 *
 * 两种实现：
 * - [ProductGrouper]：纯规则（时间相邻 + 页面结构锚点 + 标题），不调模型；
 * - [AiGrouper]：模型看每份材料的摘要直接判定「哪几份是同一个商品」，代码只做合法性校验。
 *
 * `Pipeline` 只认这个接口，顺序由调用方决定（2026-12-03 起挪到 ②③ 之后）。
 */
interface MaterialGrouper {

    /** 重算整场会话的商品归属，并落盘。失败抛 [com.emptor.engine.store.EngineFailure]。 */
    suspend fun reassign(sessionId: String): GroupAssignment
}