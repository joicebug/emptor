# Emptor v1.6 A 端 UI 重构交接（2026-11-30）

> 历史阶段记录，不作为当前流程规范。现行流程以[多商品分组与横向对照](../../docs/plan/多商品分组与横向对照_功能流程_20261130.md)及 [接口契约](../../contracts/README.md) 为准；商品组三接口的最新接线见 [A 端接口对齐记录](A_GROUP_API_ALIGNMENT_20261130.md)。


分支：feat/a-ui-v16-20261130；基线 main 25eca8f。仅修改 app/，不修改 C/D 或合同，不推送。

## Skill 顺序
1. mobile-ux-optimizer：两 Tab、交易目录、返回栈、交易内材料与采集。
2. simplify-android-ux：撤掉全局抽屉和第三 Tab；会话内任务分段；新建交易名称可选。
3. redesign-existing-android-ui：保留原 Liquid Glass、品牌标识及主题，重构交易目录和我的页面。
4. distill：移除旧多商品提醒，减少重复文案；历史未分组确认点仅供查看。
5. visual-ui-enhancement：中文日期分组、视觉层级、材料归档按时间/交易查看。
6. mobile-usability：48dp 触控目标、Tab 选中语义、返回栈、拖动状态和分享入口复验。

## 已落地
真实会话列表、新建交易、交易详情兼容态、交易内原有材料/连续采集入口、我的/材料归档及原文预览。材料归档不改变活动交易，已删除材料不展示。ProductDirectoryScreens 提供纯展示的商品目录、商品详情和对照入口逻辑，不挂入生产路由；不能将历史数据猜测为商品组。

## 验证
最终 :app:testDebugUnitTest :app:assembleDebug :app:lintDebug 全通过；52 个单元测试，零失败、零跳过；check_contracts.py 501 项通过；check_feature_boundaries.py 和 git diff --check 通过。Pixel 7 模拟器安装成功，核对首页、我的、空材料归档、交易详情、材料入口及逐级返回实测通过；最终版本重装并确认首页双 Tab 与中文日期分组。截图位于 app/.local-debug/ui-v16-audit/。未执行真实多组业务联调、全量真实设备/TalkBack 认证。

## 外部阻塞
当前 main / origin/d-engine 没有 listGroups、setMaterialGroup、getGroupTable，以及 v1.6 组级字段、商品定向材料提交和单次采集所需的真实契约。商品目录与详情 UI 组件已准备，但生产页只展示真实会话兼容态，不造商品数据或数量。归档删除、导出和清空也没有公开契约。我的数据隐私页解释真实处理范围；设置仅允许关闭现有自动采集，不在我的页面擅自启动交易采集。待 C/D 发布真实 API 后接入、补齐管理能力，并对多商品对照、组级确认点、材料归属和单次采集进行端到端验证。Goal 保留 blocked，不标记全部完成。
