# C 组 12 月 24 日离线交回

从 5a7a503 建分支，快进至 e3cf50a 后开发。仅改 collect。下列命令从仓库根目录执行，使用 JDK 17、Android SDK 35 和已缓存依赖的 Gradle 8.9。回放默认调用 wrapper，可设置 EMPTOR_GRADLE 指向本机 Gradle 可执行文件。

~~~powershell
./gradlew.bat :collect:testDebugUnitTest
python -m unittest discover -s collect/evaluation -p "test_*.py" -v
python tools/check_contracts.py
python collect/evaluation/replay.py
~~~

## C1 采集边界

断开时读取本服务的系统开关。开关关闭或读取失败不自动恢复，仍开启且有读屏意向才等待重连。Android 开关不能证明用户曾点击拒绝，只有明确观察到拒绝才能标为 DECLINED。系统弹窗操作留到设备验收。API 29 两个入口共用版本判断。已有节点树截断透传、超限清理测试，另补 20 MiB 等值、UTF-8 超限和敏感预览。

## C2 合成开发材料

[401—416](inputs/) 每页有原树 JSON、分享 TXT、模拟页面 PNG；只传所需入口的文件。[期望](expectations.tsv) 独立保管。401—403 顺序比价，404—405 配对核对，406—408 分别为期限齐全、无起算日、无期限。409—413 是操作起点，需在设备上执行拒绝、断网、重复保存、退出和删除重启。414 为订阅，415—416 为组合单。树和分享文字逐行比对，不从 PNG 推断 OCR 成绩。

## C3 离线回放

通过仓库已有 Gradle 初始化脚本临时挂载测试源码到 engine 测试集，产品模块不新增依赖。使用 [12 月 23 日定向留档](../results/20261223-c-review/candidate-2d7afdb/index.tsv) 重建各入口会话，截图复用已有 OCR View。另跑 D 的 V3OcrNoiseTest 和 V3PassRechargeTest，后者用 D 自带的报价与规则数据。所有测试通过仅说明回归断言成立。

每组按首次出现顺序映射 A、B，未归类为 -。数组依次是命中数、分母。读屏 01 仅计归组。分享 08 三次原文相同、截图 10 为定位材料，均不计分。分享 09 在本次串行回放去重，仍须在设备复验并发入库。明确已选才计选档，分享只看明写的选项，截图按原图计，清除态不计已选。

| 入口 | 首次归组 | 首次选档 | 具体观察 |
| --- | --- | --- | --- |
| 读屏 | 3/3 | 4/4 | 01 为 ABBB，07、08 均为 AB- |
| 分享 | 1/2 | 3/3 | 07 的 032 仍进了进阶组，实际 ABB；09 为 AB |
| 截图 | 0/2 | 0/4 | 030 标题已恢复，034、035 错字提示可判待选。但 OCR 缺选中态，两组均为 ---，原图预期 AB- |
| 合计 | 4/7 | 7/11 | 仅限开发回放，不外推到盲测 |

使用 --facts 新文件.tsv 导出首次结果。用 --corrections 更正.tsv 单独传入实际纠正记录，列为 id、group、selected、note（制表符分隔）。沿用首次组号，未归类写 -，清空选档留空，必须写依据。未提交更正时纠正后为 null。上述两处偏差交 D 复核，不在采集层推断档位。

## C4 盲测准备

~~~powershell
python collect/evaluation/blind.py create ../blind-new
# 原文、来源与开发集模板清单填齐后执行
python collect/evaluation/blind.py audit ../blind-new
~~~

1. 仅在仓库外新建。private/allocation.tsv 按六类各 20 加无目标 30 分配随机编号。填商家、模板和独立来源说明，无商家可写“无商家”。补录 private/development.tsv 的开发集商家及模板，包括补充样例。按编号在 pages 放脱敏 UTF-8 原文。审核会拒绝缺页、空白、重复哈希和登记重叠，生成 hashes.tsv。模板相似性与答案泄漏仍需人工核查。
2. 按 [B 组口径](../../../prompts/tests/盲测双人标注口径_20261224.md)，B、C 只各自取 pages 和本人的 labels.tsv，不查看配额和对方答案。标完填 done，无目标的三个标签留空。用 disputes.tsv 记录分歧，未解决交 D，冻结独立版本的标准答案并记录哈希。变更另记 changes.tsv。按 [计分说明](../README.md) 运行。
3. experience.tsv 为 12 人各两轮，普通浏览和助手辅助各先行 6 人，X/Y 为两套等难度任务。记录应核数、遗漏数、秒数、求助数、选择理由和三项特定结果。表格为空，尚未开展体验或盲测。

真机与统一集成版复测留待功能封板后集中执行。含模拟器、三入口、Review38、横向组名、分享 09、录屏、重启、在线模型 C21—C32、盲测与体验对照。
