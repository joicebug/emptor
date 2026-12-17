# 联网补充信息的展示改造 · A（2026-12-17）

基线：`origin/2.0版本` @ `8203403`（商品级外部参数 `external`、商品身份 `match` / `matched_title` 都在这条线上）。
分支：`feat/a-external-source-ui-20261217`。只改 `app/`，`contracts/` 与 `engine/` 一行未动。

## 为什么要改

2.0 把「按商品名二次联网搜索」的外部标称接进来之后，`ParameterCheckCard` 每个参数依次渲染：外部标称块 → `ParameterSourceDetails(external.source)` → 用途参考块 → 又一次 `ParameterSourceDetails(dimension.source)`。3–5 个参数就是 6–10 个来源块，同一个规格页被重复贴三四遍，而**网址本身从头到尾没出现过**（按钮文案只有 `title`），用户无法判断这条外部值到底来自哪里。

## 展示口径

1. **摘要先行**：商品页顶部先给 `MetricStrip`（材料已写 / 材料没写 / 外部标称），紧跟的一行只补数量条没说的那一半——「需问卖家 N 项 · 外部标称里 M 条未核验」，不重报「材料没写 N」「外部标称 N」；会话页先给「来源 N 个 · 已核验 V · 未核验 U · 无外部出处 K 项」。
2. **详情折叠**：参数卡折叠态只有参数名 + 出处徽章 + 两行摘要（材料值、外部标称及其型号匹配），展开才出原文、用途参考与出处细节。默认展开「材料没写」与「低于参考要求」的项，其余折叠。用途输入框收进「修改用途与购前参数」按钮，首次无用途仍直接展开；来源核验口径的补充说明收进「这些状态怎么来的」按钮，默认只留一行定义。
3. **按来源归并去重**：会话级维度来源、每条 `external.source`、特有项来源先按网址归一化（scheme＋host 小写、去 fragment 与末尾斜杠）再合并，同一网址只出现一张来源卡。fixture 里三条来源同网址，归并后只剩 1 张卡，覆盖「快门数、视频规格」。
4. **出处网址显式可点**：每条外部标称与每个参数卡都带一行 `ExternalSourceLink`——网址原文可见、整行可点、另有「复制网址」。长网址没有词边界，整段只会被省略号截掉，所以显示串在 `/`、`?`、`&` 后插零宽空格让它折行，**打开与复制仍用原串**（模拟器实测剪贴板里是 `https://www.sony.com.cn/ilce-7m3/specifications` 原样）。不用 `SelectionContainer`：它会吃掉整行的点击，整行可点就废了。整行点击实测发出 `ACTION_VIEW`，模拟器 Chrome 收到 `dat=https://www.bing.com/search?q=…` 原样并渲染出真实页面（为验这条把探针 fixture 临时换成一个可打开的网址，验完已还原）。协议或主机名不合法（如 `intent://`）时**不渲染可点行**，退化为纯文本 + 「按未核验处理」。来源卡在折叠态也必须显示网址；展开才出资料原文片段、抓取时间与覆盖参数。
5. **可信度分两轴，都不许省**：出处是否已核验（`SEARCHED`→已核验 / `UNVERIFIED`→未核验 / 网址不可用→出处网址打不开 / `COMMON`→模型常识·无外部出处）与型号是否对上（`EXACT`→同型号 / `SERIES`→同系列，未确认具体版本）。徽章沿用 `EditPalette` 已有色，不新增色值。
6. **归并不许洗白**：来源卡顶部徽章取该网址所有引用里**最强**的状态，但每个参数 chip 取自己**最弱**的状态——fixture 的快门数那条外部值是 `UNVERIFIED`，即使与官方页同网址，chip 仍写「快门数 · 该条未核验」。来源区顶部一行写明「来源卡是这条网址的整体状态，每条参数以自己的参数行为准」。
7. **折叠卡头部只占一行**：参数名与出处徽章同行，标题 `weight(1f, fill = false)`＋最多两行省略，徽章跟在后面，宽度不够由 `FlowRow` 自己换行，不裁切也不各占一行（徽章单独一行会让每张卡白高一截）。摘要行去掉句末「。」再接「 · 展开／收起」，避免出现「参数。 · 展开」。
8. **同一件事只说一遍**：来源区不再自带 3 格数量条（会话页顶部已经报过来源计数，商品页由「共 N 个来源 · 已核验 V · 未核验 U」一行带过）；摘要里不再重复徽章已经写过的「同系列待确认」；给了现成问法就不再补「可向卖家询问」那句通用提示；外部标称块删掉「出处」这行标签，箭头加网址框本身就说明它是出处。

## 代码落点

- `ui/components/ExternalSourceUi.kt`（新增）：`ExternalSourceLink`（含内部协议校验）、`VerificationBadge`、`copyToClipboard`。
- `ui/products/PrecautionPresentation.kt`：纯函数层 `normalizeSourceUrl` / `sourceHost` / `verificationOf` / `hasExternalSource` / `externalSources` / `productSources` / `externalSourceBadge` / `paramRefLabel` / `sourceSummary` / `productVerdictSummary` / `externalMatchLabel` / `formatFetchedAt`。`sourceLabel` 改名 `sourceBadge` 并改口径。归并结果 `ExternalSource(key, verification, tier, url, title, quotes, fetchedAt, params: List<ParamRef>)`。
- `ui/products/PrecautionSections.kt`：`SessionParameterList` / `ProductParameterList` / `CollapsibleParameterCard` / `SourceReference` / `ExternalSourceList` / `SourceDetailCard` / `rememberOpenSources`。两个对外函数签名未变，`ProductDirectoryScreens.kt` 与 Debug Preview 无需改。`PrecautionBody` 增加 `showUseCase`，会话页不再重复打印用途。
- `ui/components/UnverifiedLeadsSection.kt`：原来 `CalmMeta("网页来源：…")` 的纯文本换成同一个可点组件。
- 不联网、不重抓、不重排 D 的数据、不新增契约字段；`fetchedAt` 只是把 `Instant` 串渲染成本地 `yyyy-MM-dd HH:mm`，解析不了原样显示。

## 请 D 侧确认的事

1. **A 只能判断网址协议与是否可打开，判断不了内容真伪**。D 若能给「抓取时是否取到该 URL 的正文」或复核时间戳，`已核验 / 未核验` 的口径就能收紧；现在 `SEARCHED` + `quote` 是 A 显示「已核验 · 官方资料」的唯一依据。
2. `SEARCHED` / `UNVERIFIED` 的 `url` 必须是**原样可打开**的 http(s) 绝对地址。若某条只有站内 ID 或搜索词，请标 `UNVERIFIED` 或不带 url，A 会显示成「出处网址打不开」而不是假链接。
3. `COMMON` 不应带 url；带了也仍按「模型常识 · 无外部出处」处理。
4. `matched_title` 与 `match` 建议附判定依据（同一页面的型号串还是标题相似）。目前 `SERIES` 在界面上只能提示「同系列，未确认具体版本」，用户看不到依据。
5. **契约 fixture 里的出处网址现在是死链**：`contracts/fixtures/used-camera/precaution.json` 的 `https://www.sony.com.cn/ilce-7m3/specifications` 实测 404（2026-12-17 `curl -L`）。A 端只判断协议与主机名，判不出 404，界面上它会显示成一条「已核验 · 官方资料」的可点链接，点开却是 404。契约 fixture 归 D 改，换成真实可打开的规格页；否则照 fixture 眼过界面的人会把「已核验」理解成「打得开」。

## 验证

`bash gradlew :app:testDebugUnitTest :app:assembleDebug :app:lintDebug` → BUILD SUCCESSFUL；`PrecautionPresentationTest` 17 项全过（新增 9 项：同网址归并、VERIFIED 压 UNVERIFIED、同参数取最弱核验、COMMON 不进外部列表、`intent://` 不生成链接与假按钮、排序、fixture 商品级归并、本地时间格式、偏差摘要含未核验条数）。
`python3 app/scripts/check_feature_boundaries.py` → PASS；`python3 tools/check_contracts.py` → OK（964 项）；`git diff --check` 干净；lint 报告对四个改动文件 0 命中。

**渲染已眼过**（Pixel 7 / API 35 模拟器，1080×2400，debug fixture）：会话级与商品级两态、折叠与展开、徽章同行与 `FlowRow` 换行、长标题两行省略、长网址折行都逐张截图核过；点「复制网址」出「已复制网址」Toast，剪贴板是原串；点折叠卡整行能展开、箭头转向正确。验收期用的临时探针 Activity 与 manifest 声明截完即删，未进仓库。

**第二轮收密度**（同机同 fixture 复拍）：商品页顶部一行从「1 项材料没写、需问卖家 · 外部标称 2 条 · 其中 1 条未核验」缩成「需问卖家 1 项 · 外部标称里 1 条未核验」；视频规格卡摘要从「材料没写 · 外部标称：4K 30p（同系列待确认） · 收起」缩成「材料没写 · 外部标称：4K 30p · 收起」；联网补充信息少一格数量条、少两行解释，多出「这些状态怎么来的」按钮，点开与收起实测正常。`PrecautionPresentationTest` 的摘要断言按新文案改，17 项仍全过。

**未覆盖**：真机（非模拟器）字号与深色模式；来源卡展开态按序号保存，来源数量刷新后会跟随到新序号，不会跟着内容搬家。
