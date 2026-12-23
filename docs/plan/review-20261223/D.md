# D｜选档状态修复复审

候选 `d-engine@2d7afdb`。两项已有控件测试通过，新增三个离线反例均失败。请在 D 分支修复并交 C 复测。

| 用例 | 实测 | 期望 |
| --- | --- | --- |
| agreementIsNotTier | 未选班型，勾选协议，得到“同意服务协议” | 无选中档位。排除协议、无关开关等干扰 |
| rechargeTiersDiffer | 充值100元和充值200元都变成“充值” | 保留决定档位的面额，两者能区分 |
| explicitSelectionWins | 先出现“基础班，已选”，再出现“已选：进阶班”，返回基础班 | 按既定优先级采用显式字段，不能依赖遍历顺序 |

检查 [A11yControlState.kt](https://github.com/joicebug/emptor/blob/2d7afdb/engine/src/main/kotlin/com/emptor/engine/view/A11yControlState.kt)、[GroupingFacts.kt](https://github.com/joicebug/emptor/blob/2d7afdb/engine/src/main/kotlin/com/emptor/engine/group/GroupingFacts.kt) 及原树到 View 的转换。补普通文本、无关勾选和多个候选的回归。保留两种布局和清除选择的正例，不按固定节点名、商家或页号特判。

## 复跑

在包含候选代码的工程根目录执行。若 D 分支还没有本目录，先从集成分支取出 [repro](repro) 到纯英文路径，再将下方变量改为该目录。脚本只为这次 Gradle 运行加载额外测试。

~~~powershell
$review = (Resolve-Path 'docs/plan/review-20261223/repro').Path
.\gradlew.bat --offline -I "$review/check.gradle" "-PreviewTestDir=$review/tests" :engine:testDebugUnitTest --rerun --tests "*Review38"
~~~

交回三项结果、原套件结果、修复提交和给 C 的复测说明。P1-04 次卡与充值规则、P1-05 错误分类继续单列。[返回总表](README.md)
