# 2026-12-25 真机整改 · B 组交回（1225）

- **依据**：[12 月 25 日真机问题清单与四组整改任务](../../docs/plan/device-review-20261225.md)（B 分工：P1-04、P1-07 主责；P0-02、P1-02、P1-05、P1-06、P1-08 配合；只做 B）
- **基线**：`v3.0@5bbe9ff`（2026-12-25 最新；PR #41 已合入）
- **分支**：`feat/b-device-review-20261225`（[PR #43](https://github.com/joicebug/emptor/pull/43) → `v3.0`，不直推）
- **B 提示词修复提交**：`f54594c664285cbc6abfd89f41d1ef80d536806c`（本交回记录提交 `1779853`；后续仅文字/历史标注 `7c3d91b`）
- **改动的提示词版本**：`extract.md` v2.2 → **v2.3**；`insight.md` v0.12 → **v0.13**；`prompts/tests/cases.md` v1.7 → **v1.8**（新增 C33—C37）；`prompts/README.md`、`team/B-提示词/README.md` 的版本表与交回说明同步。其余 runtime prompt 文件本轮未改。
- **仅改 `prompts/` 与 `team/B-提示词/README.md`**；未改 `app/`、`collect/`、`engine/`、`contracts/`、`tools/`、schema、输出字段/枚举、文件名或加载路径。
- **验证边界**：**静态修改与契约校验完成，真实模型/设备未实跑**。本机无 `local.properties` 与模型 API 环境变量；按分工清单封板后凭据恢复再与 C 统一在线验证。本文件「实际」只写可复现的代码/提示词事实，不伪造模型输出或设备复测。

## 0. 交回摘要（按 12-25 清单格式）

```text
1225-P0-02｜B（配合；D/A 主责）｜B 侧静态完成，待联调｜feat/b-device-review-20261225@f54594c
复现条件：J2 View「*84546 政府补贴价」，点文件/界面称「¥845.46 政府补贴价」；J3「*34546 政府补贴价】¥949」被配 845.46；J4「¥121212政府补贴价¥1554」被配 1212.12；原图支持金额但引文不在当次 View。
预期：quote 是单条 items[].text 严格子串（仅去空白/全半角统一），不得补小数点/改写数字/换框/把改写字符串叫原文；无清晰片段时不猜、提示重新截图/确认；清晰「券后价」只按原文类型引用，不能改标补贴价。
修复前：extract v2.2 只有泛泛「quote 逐字」，无价格小数缺失反例、无禁止补点和同屏多价格类型/条件规则。
修复后：extract v2.3 §6.1.1 增 P0-02 反例表与宁缺勿造规则；§7.1.1 保留同屏价格类型/条件；cases v1.8 C33。
已运行：python tools/check_contracts.py OK（1070 项）；JSON 示例可解析；无模型/设备运行。
未验：真实模型输出、D 的校验/落盘（quote 计数、拒绝补点）、A 的原文展示与同源定位（需 D/A 主责实测）。
```

```text
1225-P1-04｜B（主责）｜B 侧静态完成，待联调｜feat/b-device-review-20261225@f54594c
复现条件：T 首轮作业的三条 extra（罗技售后服务、运费与发货、雷蛇质保与售后）缺 source；D 的 PrecautionValidator 报 source 缺失。
预期：每条 dimensions[] 与 extra_checks[] 都带合法 source（COMMON 或真实 SEARCHED，含 tier/url/quote；UNVERIFIED 需 url）；无法支持的 extra 整条省略，不能省 source 键或编来源；不跨报价借来源。
修复前：insight v0.12 §2.3 只说「带 name/why/source」，未写 source 必填、缺 source 整条会被 validator 挡；§2.1 未明确 dimensions 也必带 source。
修复后：insight v0.13 §2.1/§2.3/§2.4/§4/§10 明确来源必填与三分类（有来源/无来源/跨报价）；cases v1.8 C34。
已运行：契约检查 OK；JSON 可解析；无模型/设备运行。
未验：真实模型三条 extra 能否不再缺 source、D validator 拦截/原因统计、A 展示。D 需保留校验并交统计。
```

```text
1225-P1-07｜B（主责）｜B 侧静态完成，待联调｜feat/b-device-review-20261225@f54594c
复现条件：J2 图与 OCR 有 HERO2、44,000 DPI，购前提示却称型号和最高 DPI 均未写。
预期：复合问题拆开判定；一个维度一个可独立判断参数；写 ABSENT 前逐条核 covered；有原文的传感器型号/最高DPI 分别 PRESENT 并引原句；IPS/加速度等无依据保持未见；缺字/型号不确定待核（UNVERIFIABLE）；不能说「均未写」。
修复前：insight v0.12 无常驻的复合维度拆分规则、无「先核 covered 再判 ABSENT」；§3.1 无鼠标/外设行；extract v2.2 无鼠标传感器参数逐项 WHAT 指引。
修复后：insight v0.13 §2.1/§2.2/§3.1/§4/§10 增拆分、先核 covered、缺字待核、传感器参数表；extract v2.3 §3.3 增鼠标传感器 WHAT 逐项/原样保留数值；cases v1.8 C35、C37。
已运行：契约检查 OK；JSON 示例可解析；无模型/设备运行；无 J2 的实际 points.json，不能定论是 extract 漏点还是 insight 误判。
未验：真实模型 J2 输出；D 的 View→points→Precaution 输入范围、引文和同款绑定；A 展示原文/未见/外部标称。
```

```text
1225-P1-05｜B（配合；A 主责，D 配合）｜B 侧静态完成，待联调｜feat/b-device-review-20261225@f54594c
复现条件：J2 同屏有政府补贴价 845.46、原价 949、以旧换新预估 732.46、PLUS 立减 8.64，对照只显示两款数字。
预期：对照与商品页同步呈现有依据的价格类型、适用条件及出处；不默认享受补贴、不重复减免、不取最低数字；条件无法确认明确提示。
修复前：extract v2.2 §7.1.1 把「预计换新价/回收价」一刀切不抽，且只抽售价/到手价/券后价；insight 无价格类型/资格维度规则。
修复后：extract v2.3 §7.1.1 对政府补贴价/原价/券后价/以旧换新预估/PLUS 立减分别带类型词与条件；不以预估价/立减为裸售价、不算应付；insight v0.13 §3.0.2 增 `价格类型`/`补贴资格`/`优惠条件` 维度与缺资格待问；cases v1.8 C36。
已运行：契约检查 OK；JSON 示例可解析；无模型/设备运行。
未验：A/D 的界面呈现、条件/资格文案、实际应付计算与规则层拒错；真实模型。
```

**配合但未改提示词的条目**：P1-02（未归类原因）是 D 主责，B 无需改提示词；现有的「无目标/多商品榜单进 ungrouped、未选档不猜」仍有效。P1-06（选色）是 A/D 主责，B 维持 `extract.md`「明示已选才抽当前档位/规格、无选中不猜」与 `grouping.md` 同款不同档拆组规则；如 D 的 `ImageSelectionDetector` 新增选中态字段，另行联调。P1-08（「看不清」混合原因）是 A 主责，B 侧只确保 `unreadable`/`UNVERIFIABLE` 与实际原因写法不混。

## 1. 改动说明（提示词版本、变更点与受影响范围）

| 文件 | 版本 | 变更点 | 受影响范围 |
|---|---|---|---|
| `prompts/extract.md` | v2.2 → **v2.3** | 新增 **§6.1.1** 价格/数字引文忠实：不补小数点、不改数字、不换框，`*84546 政府补贴价` 等反例表，异常只进 `unreadable` 不猜金额；**§7.1.1** 改为同屏价格类型/优惠条件带原类型保留（补贴价/原价/券后价/以旧换新预估/PLUS 立减/分期/赠品价值分口径），不默认享受/不取最低/不算应付；**§3.3** 加鼠标传感器参数逐项 `WHAT`（`HERO2`、`44,000 DPI`、IPS、加速度原样）；§9 加自检 25–31 | 抽取字段/四态/批量结构不变；D 若把新带类型价格当应付/去重，需按下文联调事项核；C 合成样例按原文 |
| `prompts/insight.md` | v0.12 → **v0.13** | §2.1 每条 `dimensions[]` 必带合法 `source`、一个维度一个参数；§2.2 先核 `covered` 再判 `ABSENT`、复合参数逐子项判、已出现 `HERO2`/`44,000 DPI` 必须 `PRESENT`、缺字/不确定 `UNVERIFIABLE`、无依据 IPS/加速度保持未见；§2.3 **每个 `extra_checks[]` 都必须带 `source`，无法支持整条省略，不能省键/编 URL**；§2.4 必填范围/UNVERIFIED；§3.1 鼠标/外设候选 + 传感器参数卡拆分；§3.0.2 价格类型/优惠条件；§4 加 15–18、§10 加 22–28、§5 反例补 3 行 | Precaution 输出 schema、status 枚举、字段名不变；D/A 会看到更多带类型的价格文本与 `source` 合法对象；真实模型仍待跑 |
| `prompts/tests/cases.md` | v1.7 → **v1.8** | 新增 §5.3 **C33—C37**：P0-02 价格引文拒绝补点/改写；P1-04 source 必填/无来源/跨报价；P1-07 复合参数拆开+先核 covered / OCR 缺字变体；P1-05 四类价格/优惠条件；P1-07 抽取侧传感器 WHAT 逐项；全部静态期望 | 非契约 fixture，不进 `check_contracts.py`；人工回放用 |
| `prompts/README.md` | — | 顶部 12-25 口径、版本表和交回入口 | 非运行时 |
| `team/B-提示词/README.md` | — | 记录 12-25 B 主责/配合项与分支 | 非运行时 |

**没有改**：`grouping.md` v1.5、`verify.md` v1.12、`confirm_points.md` v1.9、`rules/six-class.md` v1.6、`phrasing/sendable.md` v1.5（以上仍沿用 12-24 版本；如后续需报价类型问法，由 A 的既有「价格口径」提示覆盖，未额外改话术）。

## 2. 输入字段核查：模型实际收到什么、从未收到什么

核查对象：`engine/src/main/kotlin/com/emptor/engine/precaution/PrecautionService.kt` 的 `buildPayload`、`externalPayload`/`externalMaterials`；`SessionExtractionService.kt` 的 `entryOf`/`payloadOf`（`v3.0@5bbe9ff`，2026-12-25 只读核对，不修改）。

### 2.1 `insight` 第一次调用（全会话）的实际字段

| 字段 | 实际来源/形状 | 对 B 的影响 |
|---|---|---|
| `session_id` | 会话号 | 普通 |
| `scene` | `INDIVIDUAL` / `MERCHANT` / `UNKNOWN` | 普通 |
| `use_case` | `{raw, tags}` 或 `null` | 只作用途语境，不是必需条件 |
| `required_conditions` | `Intent.requiredConditions` 字符串数组；读不到为 `[]` | 选维度/排序/提问，不是事实 |
| `groups[].group_key` / `delivery_kind` | 组号；该组 current `Offer.deliveryKind` 或 `UNKNOWN` | 权威交付方式 |
| `groups[].product.title` | 组标题/材料标题兜底或 `"商品"` | 可作商品身份线索 |
| **`groups[].product.model`、`category_guess`** | **代码硬编码 `JSONObject.NULL`**；模型收不到具体值 | 不能把 `model:null` 当作「材料没写型号」；P1-07 的型号/DPI 只能从 `covered` 判断 |
| `groups[].covered[]` | `{dim, state, value_raw, material_id, quote}`；只来自原始 points 中 `dim ∈ 六维`、`state != MISSING`、`quote` 非空者 | **模型能看到的就是这些抽好的点**，不是整张图片/整段 View |
| `groups[].missing_dims` | 全组没有任何 covered 点的维度列表 | 不能反推某子参数缺失 |
| `materials[]` | **只有 `kind` / `page_kind` / `provenance`** 的摘要；没有 `material_id`、标题、正文、`key_lines`、坐标、原图 | 模型不能自行翻整页 OCR/原图；若关键数字未被 extract 抽成 point，提示层看不到 |
| **未传** | `covered[].box`/坐标、`covered[].provenance`（逐点）、`Intent` 的完整内容（只传 required_conditions）、`Offer` 全文、价格类型显式字段、材料原图/OCR 全文、`session_title`、`sources` 列表 | 这些模型未收到；要用必须 D 更新输入（跨组接口，先契约/沟通） |

**P1-07 关键事实**：`PrecautionService.buildPayload` 只把原始 points 的 `value_raw`/`quote` 放进 `covered`；若 extract 产出了 `WHAT` 的 `HERO2` 与 `44,000 DPI`，它们会出现在 `covered` 中；若 extract 没产出，`insight` 根本收不到。清单未附 J2 的实际 `points.json` / Precaution 请求原文，因此**无法静态判定实际故障落在 extract 还是 insight**，需 D 用同会话的 `points.json` 和 payload 核对。B 两端均已修提示词（extract v2.3 §3.3 + insight v0.13 §2.2/§3.1）。

### 2.2 `extract` 收到什么

`SessionExtractionService.payloadOf` 顶层 `session_id` + `materials[]`；每项有 `material_id`、`page_kind`、`provenance`、`truncated`（以及有图时 `image_index`）和完整 `view`（`items[].text`/`box`/`align`/`depth`/`vid` 等，见 `ViewDoc.toJson`）；原图由 `extractPointsWithImages` 单独随请求带上（压缩后）。因此 **extract 能看到 View.items 文字与随附图**；但 `quote` 只能取自 `items[].text`，不能取图上看到的未 OCR 内容。P0-02 的 OCR 错字（小数点缺失）无法由 extract 改正，只能照录/不猜/让用户重截。

### 2.3 `external_params` 第二次调用的实际字段

`session_id`、`task:"external_params"`、`scene`、`product{title,model,category_guess}`、`materials[{material_id,title,key_lines}]`（最多 6 份材料，每份取已抽 points 的 quote 去重最多 8 行；无原图）、`dimensions[{name,why}]`、`use_case`。**未传** `required_conditions`、`delivery_kind`、`covered[].state`、`checks`、完整 View/原图。本层是外部标称（`external`）通路；缺 `source`/`match`/`matched_title` 的条目会被 D 丢弃；未改其输出结构。

### 2.4 校验器看到的缺 source 行为（P1-04 根因之一）

- `PrecautionService.parseModelOutput` 对 `extra_checks` 的 `source = c.optJSONObject("source")?.let { parseSource(it) }`：模型省略 `source` 时得到 `null`，不像 `dimensions` 那样默认 `RawSource.COMMON`。
- `PrecautionValidator.validateExtraCheck` 调 `validateSource(where, e.source)`：**`s == null` → 记错误「source 缺失」**；`SEARCHED` 缺 tier/url/quote 或 `UNVERIFIED` 缺 url 也会报错。D 校验器标准不降低。
- 所以仅靠「extras 通常带 source」不可靠：v0.13 已写死“每条 extra `source` 必填、无法支持就整条省略”。D 需要继续拦截并对缺 source/被丢的 extra 计数（是否计数由 D 保留）。

## 3. 已运行的静态验证与结果

- `python tools/check_contracts.py` → **`OK: 契约与 fixture 自洽（1070 项检查）`**（基线从 1006 增至 1070，脚本未改）。
- `git diff --check` 通过；本轮 commit 共 5 个文件，+236/−13（包括版本表与 B 任务 README；不含本交回文件）。
- `prompts/tests/cases.md` §5.3 的 3 个 JSON 输入块全部可被标准 JSON 解析；所有新增期望 `quote`（`传感器：HERO2`、`最高 DPI：44,000 DPI`、`券后价¥845.46`、`原价 949`、`满300减60` 等）均在合成文本/对应 `items[].text` 中；C33 的禁止样例 `¥845.46 政府补贴价` **不在**输入 `items` 中（因此不能作为 quote）。C37 只合成 J2 公开文字中的 `HERO2`/`44,000 DPI`，不把 IPS/加速度写成已有依据。
- 六维条件计数未动（仍 38 条）；未改 schema；未改任何 runtime 提示文件名/路径。
- **未运行**：真实模型 C33—C37/C1—C32 的输出（无模型凭据）；Android/Gradle/ADB/真机复测；D 的 validator/Precaution/getDecision 重跑；A 的界面复验；盲测/准确率。**不得把上述静态结果计为模型或设备通过。**

## 4. 失败修订记录（静态走查，不是模型实跑日志）

| # | 问题 | 证据 | 修订 |
|---|---|---|---|
| F-1225-1 | P1-04：`extra_checks` 缺 `source`；提示词只说「带 name/why/source」，没写明缺 source 的 hard fail 与省略策略 | `PrecautionValidator.validateSource`：`source 缺失`；`PrecautionService.parseModelOutput` extras 的 source 为 null 不兜底 COMMON；清单 T 三条 extra 缺 source | `insight.md` v0.13 §2.1/2.3/2.4/4/10：每个 dimensions & extra 必带 `source`，无来源就整条省略；C34 三类输入。 |
| F-1225-2 | P1-07：复合维度/没先核 `covered` 把 `HERO2`、`44,000 DPI` 说成未写；无鼠标传感器候选项 | 清单 J2；v0.12 §2.1 仅说 3–5 个参数，无拆分规则；§3.1 候选表无鼠标/外设；D `buildPayload` product.model/category_guess 恒空只给 covered | `insight.md` v0.13 §2.2/3.1：拆开、先核 covered、有原文必须 PRESENT、缺字待核、无依据保持未见；`extract.md` v2.3 §3.3 抽 `WHAT` 传感器参数；C35/C37。 |
| F-1225-3 | P0-02：价格数字被补小数点/改写/配错引文；旧提示词没有价格反例 | 清单 J2/J3/J4：View `*84546 政府补贴价` 等 vs 点/界面 `¥845.46 政府补贴价`；v2.2 §6.1 只有泛化禁止 | `extract.md` v2.3 §6.1.1 反例表/宁缺勿造/不换框；C33。D/A 需从生成链追首次不一致（非 B 可改）。 |
| F-1225-4 | P1-05：同屏补贴价/原价/以旧换新预估/PLUS 立减只显示两款数字；旧规则把预估价/换新价一刀切不抽 | 清单 J2 四价；v2.2 §7.1.1「营销价不许抽成 MONEY」列表；v0.12 无价格类型/资格维度 | `extract.md` v2.3 §7.1.1 改为带类型保留/不默认/不取最低，条件有则保留；`insight.md` v0.13 §3.0.2 价格类型/补贴资格/优惠条件；C36。 |
| F-1225-5 | P1-07 原因链未定：若 extract 没抽 HERO2/44,000 DPI，insight 的 `covered` 无从看到；模型从未收到 `product.model`、`category_guess` 具体值、materials 全文 | `PrecautionService.buildPayload` 代码；实际 J2 points 未附 | B 两端提示词已改；D 需回放 J2 的 View→points→covered，确认是否 extract 漏点/OCR 仅给部分文字或 D 输入遗漏；见 §5。 |
| F-1225-6 | P1-05 后续展示风险：现有 `CrossGroupTable` PRICE 列的 excluded 里有「券」「赠」等，带类型 `券后价¥845.46` 可能被当作优惠/排除而不显示 | `CrossGroupTable.kt` PRICE excluded 列表（2026-12-25 只读核对） | **B 未改 D 代码**；提醒 D/A 评估：若希望展示带类型价格，需要按 A/D 既有规则/契约处理，B 只保留原文类型与条件。 |

## 5. 给 D / A 的联调建议（不在 B 修改范围）

1. **P1-04**：D 保留 `PrecautionValidator` 的 source 硬校验与缺失统计，不放宽 schema；A 展示的「来源」区分 `COMMON` 常识与真实 `SEARCHED`，不把常识说成外部证明。`source`（为什么看）与 `checks` 的 `material_id+quote`（材料写了）保持两层。
2. **P1-07**：请 D 回放 J2：核对原始 View.items → points.json（`HERO2`、`44,000 DPI` 是否被抽为 WHAT VALUE、quote 是否逐字存在）→ `buildPayload.covered` 是否带到提示层。若 View 有而 extract 无，先查 extract 提示词/模型；若 extract 有而 insight 没引用，查 v0.13 提示词生效与响应；若 `product.model`/`category_guess` 恒 null 是唯一来源，考虑是否填值（需契约/输入变更，不由 B 改引擎）。A 按原文/未见/未核验外部标称分开展示。
3. **P0-02**：D/A 追踪「View 原文 `*84546 政府补贴价` → points（quote/value_raw）→ 恢复/落盘 → A 展示」的首次改写处；严格子串/数值一致性校验必须拦截 `¥845.46 政府补贴价` 这类 View 中不存在的 quote；无清晰片段时就只提示重新截图/确认，不自动补小数。B 已给反例，未改校验器。
4. **P1-05**：D/A 需让对照/商品页展示每个价格类型的原文依据与适用条件（补贴资格、PLUS 会员、以旧换新、满减门槛等），未写条件标待核，不能默认享受或只显示最低数字；`845.46` 的使用以证明材料为准，不得由清单文本自动推导。若 `CrossGroupTable` 对「券」「赠」「补贴」的排除规则与带类型价格展示冲突，需 A/D 明确口径（B 只出提示词）。
5. **P1-05 数据后果**：v2.3 可能让同屏多种带类型 `MONEY` 点进入 `points`（例如「政府补贴价 845.46」「原价 949」「以旧换新预估 732.46」「PLUS 立减 8.64」）；这些值不是应付价。现有 `JourneyService` 有促销语境过滤（`补贴/满/减/预估…`），`CrossGroupTable` 也有部分排除，请 D 核对是否会把新型价格值当普通价格/单位价；如需结构性区分需走契约流程，B 本轮不改 schema。
6. **真实模型/设备复验**：封板后凭据恢复，用统一版本做 C33—C37 在线回放：保存请求版本、输入哈希、原始响应全文、耗时、错误类别（模型成功/规则回退/超时/鉴权/余额/格式）；设备用 J2—J4 合成脱敏页面回放 P0-02/P1-05/P1-07；本文件的「静态」不得替代。

## 6. 未跑清单与交接

- [ ] 真实模型运行 C33—C37（本机无模型凭据/`local.properties`）；保存原始响应全文与逐条断言结果。
- [ ] P1-04 有/无来源/跨报价三类实际模型输出与 D 的 validator 统计；`extra_checks[].source` 缺失数应降为 0。
- [ ] P1-07 J2 原输入回放（实际 `View.items`→`points`→`covered`→Precaution 输出），确认 `HERO2`/`44,000 DPI` 原文可追溯；OCR 缺字变体按 `UNVERIFIABLE`。
- [ ] P0-02 J2/J3/J4 回放：D 校验/落盘和 A 展示均无伪引文；否定/异常片段拒绝并计数。
- [ ] P1-05 J2 四价格/条件显示，不默认补贴、不取最低、不重复减免；条件不明提示待核。
- [ ] 设备/ADB/三入口/盲测/准确率；本轮 B 只做静态，不代替 A/C/D 主责项。

**下一位**：复审（先看 B 提示词增量）；D 提供上表 J2 实际输入/points 以便定位 extract/insight 责任；A 做界面呈现；C 在模型凭据恢复后统一在线验证。**状态：待联调（B 侧静态完成）**，不宣称复验通过。
