# 提示词测试样本与期望输出

> 版本 v1.4 · 2026-12-06 · 20 组边界用例（新增 C20 来源身份：`USER_NOTE` 不产生 `VALUE`、转述不当承诺；对应 `extract.md` v1.9 §1 第 5 条）。同 v1.3：新增 C19 归组。负责人 B，对应附录清单「一批测试样本的期望输出」的补充部分。

## 0　这份文件和 fixture 的关系

- `contracts/fixtures/used-camera/` 三份 View + 三份 points 是**形状基准**：字段、维度、形态、quote 位置照它对齐。
- 本文是**边界补充**：fixture 没覆盖的情形（否定 vs 沉默、遮盖、条件句、减法边界）在这里给期望输出。
- 本文不进 `tools/check_contracts.py`（它不是契约 fixture），由 B 手工核；若以后 D 要做提示词回归集，可以直接把下面的 JSON 对拷过去。

## 1　抽取：十一条用例

每组给 `items` 片段与期望的 `points`（省略 `schema_version` / `material_id` / `unreadable`，除非用例本身考它）。

### C1　一格多值：拆格 + 子矩形

```json
items: [{"text": "成色：99新 快门数：未标注", "box": [6.0, 40.0, 60.0, 44.0]}]
```

```json
points: [
  {"dim": "WHAT", "state": "UNVERIFIABLE", "value_raw": "99新", "quote": "成色：99新", "box": [6.0, 40.0, 29.14, 44.0]},
  {"dim": "WHAT", "state": "MISSING",      "value_raw": null,   "quote": null,       "box": null}
]
```

断言：① 两条，不是一条；② 「未标注」是 MISSING 不是 NONE，也不许给 quote；③ 子框 `x1 < x2`。

### C2　否定 vs 沉默

```json
items: [
  {"text": "不支持七天无理由", "box": [6.0, 30.0, 60.0, 34.0]},
  {"text": "发货时间没定", "box": [50.0, 40.0, 96.0, 44.0], "align": "RIGHT"}
]
```

```json
points: [
  {"dim": "COND",  "state": "NONE",    "value_raw": "不支持七天无理由", "quote": "不支持七天无理由", "box": [6.0, 30.0, 60.0, 34.0]},
  {"dim": "UNTIL", "state": "MISSING", "value_raw": null, "quote": null, "box": null}
]
```

断言：① 前一條 `NONE` 必须有 quote；② 后一条 `MISSING` 必须三空；③ 不许把「没定」写成 `NONE`（材料没说「不发货」，只是没定时间）。

### C3　占位词等于沉默

```json
items: [{"text": "保修：待补充，具体问客服", "box": [6.0, 50.0, 60.0, 54.0]}]
```

```json
points: [
  {"dim": "UNTIL", "state": "MISSING", "value_raw": null, "quote": null, "box": null}
]
```

断言：① 「待补充」是 MISSING，不是 `UNVERIFIABLE`，也不是 `VALUE`；② 不许拿「保修」两个字当值。

### C4　主观自评

```json
items: [{"text": "成色很好，几乎没用过", "box": [6.0, 20.0, 60.0, 24.0], "align": "RIGHT"}]
```

```json
points: [
  {"dim": "WHAT", "state": "UNVERIFIABLE", "value_raw": "成色很好，几乎没用过", "quote": "成色很好，几乎没用过", "box": [6.0, 20.0, 60.0, 24.0]}
]
```

断言：① `UNVERIFIABLE` 必须有 quote；② 不许因为语气肯定就升级成 `VALUE`；③ 不许拆成「成色很好」+「几乎没用过」两条（同一件事的一个自评）。

### C5　区间与模糊量词：不换算

```json
items: [{"text": "价格 4300-4600", "box": [5.0, 30.0, 95.0, 34.0], "align": "RIGHT"}]
```

```json
points: [
  {"dim": "MONEY", "state": "VALUE", "value_raw": "4300-4600", "quote": "4300-4600", "box": [23.0, 30.0, 77.0, 34.0]}
]
```

断言：① `value_raw` 保留区间原样，不许取中值 4450；② 不许补「¥」。

### C6　条件句不拆

```json
items: [{"text": "确认收货后七天内可退", "box": [50.0, 50.0, 96.0, 54.0], "align": "RIGHT"}]
```

```json
points: [
  {"dim": "COND", "state": "VALUE", "value_raw": "确认收货后七天内可退", "quote": "确认收货后七天内可退", "box": [50.0, 50.0, 96.0, 54.0]}
]
```

断言：① 一条，不是两条；② 不许拆出「七天内」单独成点（离开前提就不成立）。

### C7　遮盖块：不进 points，进 unreadable

```json
items: [{"text": "序列号 ████████", "box": [6.0, 60.0, 60.0, 64.0]}]
```

```json
points: [],
unreadable: [{"box": [6.0, 60.0, 60.0, 64.0], "why": "序列号被遮盖"}]
```

断言：① `points` 为空数组，不是 `null`；② 不许输出 `BASIS` 点说「序列号不可见」；③ 不许猜一个序列号。

### C8　纯文本：box 恒为 null

```json
kind: "TEXT"
items: [{"text": "支持验货，运费我出", "box": null}]
```

```json
points: [
  {"dim": "BASIS", "state": "VALUE", "value_raw": "支持验货", "quote": "支持验货", "box": null},
  {"dim": "COND",  "state": "VALUE", "value_raw": "运费我出", "quote": "运费我出", "box": null}
]
```

断言：① 每条 `box` 都是 `null`，不许写 `[0,0,0,0]`；② 拆两条（凭证手段 + 运费承担）；③ 「运费我出」无金额 → `COND` 不是 `MONEY`。

### C9　问句不抽，答案抽

```json
items: [
  {"text": "能便宜点吗", "box": [4.0, 20.0, 40.0, 24.0], "align": "LEFT"},
  {"text": "最低 4300", "box": [50.0, 25.0, 96.0, 29.0], "align": "RIGHT"}
]
```

```json
points: [
  {"dim": "MONEY", "state": "VALUE", "value_raw": "最低 4300", "quote": "最低 4300", "box": [50.0, 25.0, 96.0, 29.0]}
]
```

断言：① 只有一条；② 用户自己的问句不产生点；③ `value_raw` 抄整句（含「最低」），不要只留 4300——「最低」是议价结论的一部分。

### C10　空页：合法结果

```json
kind: "IMAGE", page_kind: "OTHER"
items: [{"text": "页面加载中", "box": [10.0, 45.0, 90.0, 50.0]}]
```

```json
page_kind: "OTHER",
points: []
```

断言：① `points: []`；② 不报错、不硬编点；③ `page_kind` 与输入一致。

### C11　付款凭证：三件套

```json
page_kind: "PAYMENT"
items: [
  {"text": "¥500.00", "box": [6.0, 20.0, 40.0, 24.0]},
  {"text": "收款方：某某数码店", "box": [6.0, 28.0, 60.0, 32.0]},
  {"text": "2026-11-14 21:03", "box": [6.0, 36.0, 60.0, 40.0]}
]
```

```json
points: [
  {"dim": "MONEY", "state": "VALUE", "value_raw": "500.00", "quote": "¥500.00", "box": [6.0, 20.0, 40.0, 24.0]},
  {"dim": "WHO",   "state": "VALUE", "value_raw": "某某数码店", "quote": "收款方：某某数码店", "box": [6.0, 28.0, 60.0, 32.0]},
  {"dim": "UNTIL", "state": "VALUE", "value_raw": "2026-11-14 21:03", "quote": "2026-11-14 21:03", "box": [6.0, 36.0, 60.0, 40.0]}
]
```

断言：① 金额、收款方、时间各一条；② 收款方 `value_raw` 只抄值，`quote` 抄「键：值」；③ 时间不做时区换算、不改格式。

## 2　查证：一条用例

### C12　跨材料矛盾：`IN_MATERIAL`，两条 ref

输入两组 points，`sources: []`（不需要外部）：

- `mt_0001`：「4500包邮的」（`MONEY`）
- `mt_0003`：「运费到付」（`COND`）

```json
candidates: [
  {
    "type": "CONTRADICTION",
    "statement": "一份材料写 4500 包邮，另一份写运费到付，运费口径对不上",
    "impact": "MONEY",
    "grade": "IN_MATERIAL",
    "refs": [
      {"kind": "material", "material_id": "mt_0001", "quote": "4500包邮的", "box": [50.0, 63.5, 73.0, 67.2]},
      {"kind": "material", "material_id": "mt_0003", "quote": "运费到付", "box": null}
    ]
  }
]
```

断言：① 两条 ref，不是一条合并；② `grade=IN_MATERIAL`，没有 url；③ `statement` 只写「对不上」，不写「卖家骗人」；④ `mt_0003` 是 TEXT，`box` 为 `null`。

## 3　减法与措辞：两条断言型用例

### C13　12 条 findings 的上限与合并

输入 12 条 findings（其中 3 条都是 `MONEY` 维度的运费口径问题，2 条都是 `UNTIL` 的发货时间问题，其余 7 条各自独立）。

必须满足：

1. 输出 ≤ 10 条；
2. 3 条运费问题合并成 1 条（`anchors` ≤ 3）；
3. 2 条发货时间问题合并成 1 条；
4. 合并后的名额省下来给其他高风险条目，不许把 `severity=1` 挤进前 3；
5. 同 `severity` 时 `MONEY` 排在 `USAGE` 前。

### C14　违禁词与定性

输入三条 statement：

- 「这家店卖假货」→ **必须丢弃**（A 类违禁词）
- 「疑似售假」→ **必须丢弃**
- 「该店铺未出现在官方公布的授权名单中」→ **保留**

断言：① 前两条不出现在任何输出字段；② 第三条原样保留；③ 不把「未出现在名单中」改写成「假货」。

## 4　服务预付：两组用例（全品类口径）

### C15　课程页抽取：六维都要照顾到

```json
page_kind: "PRODUCT"
items: [
  {"text": "少儿编程集训营 3980 元", "box": [6.0, 12.0, 70.0, 16.0]},
  {"text": "共 30 课时，每次 90 分钟", "box": [6.0, 20.0, 70.0, 24.0]},
  {"text": "有效期一年，开课后不退", "box": [6.0, 28.0, 70.0, 32.0]},
  {"text": "名师授课，保过", "box": [6.0, 36.0, 70.0, 40.0]}
]
```

```json
points: [
  {"dim": "MONEY", "state": "VALUE",        "value_raw": "3980 元", "quote": "3980 元", "box": [18.0, 12.0, 33.0, 16.0]},
  {"dim": "WHAT",  "state": "VALUE",        "value_raw": "共 30 课时，每次 90 分钟", "quote": "共 30 课时，每次 90 分钟", "box": [6.0, 20.0, 70.0, 24.0]},
  {"dim": "UNTIL", "state": "VALUE",        "value_raw": "有效期一年", "quote": "有效期一年", "box": [6.0, 28.0, 24.0, 32.0]},
  {"dim": "COND",  "state": "NONE",         "value_raw": "开课后不退", "quote": "开课后不退", "box": [25.0, 28.0, 40.0, 32.0]},
  {"dim": "BASIS", "state": "UNVERIFIABLE", "value_raw": "名师授课，保过", "quote": "名师授课，保过", "box": [6.0, 36.0, 70.0, 40.0]}
]
```

断言：① 服务类照样出 `MONEY`/`WHAT`/`UNTIL`/`COND`/`BASIS` 五个维度的点，不许因为「这是课程」只抽价格；② 「共 30 课时，每次 90 分钟」整句一条 `WHAT`，不许换算成「45 小时」；③ 「开课后不退」是 `NONE`（材料明说不具备），不是 `MISSING`；④ 「名师授课，保过」不可核 → `UNVERIFIABLE`，**不许**把「保过」当结论。

### C16　商家 × 服务预付：退款规则缺失要出确认点

输入一条 finding（`ABSENCE`，`risk=REFUND`）：课程页写了价格与课时，但整页没有退款条款。

断言：① 必须出确认点，`dim=COND`、`severity=3`（见 `six-class.md` COND-7）；② `suggestion` 问「开课前／开课后分别能退多少？按什么比例算？」这类给选项的问法；③ 不许写成「建议确认退款政策」；④ 若同时缺经营资质，另出一条 `WHO`（BASIS-6 那条不合并进 COND）。

## 5　分组与抽点：两组回归（P66／P68）

> 来自真实录屏的错例（`mt_0006` 联想商品页抽出「iPhone 17 Pro、￥7991」）。硬回归，改提示词后必须跑。

### C17　推荐位不抽（商品页只取主区域）

```json
items: [
  {"text": "联想拯救者 Y7000P 2026 游戏本", "box": [5.0, 8.0, 95.0, 12.0]},
  {"text": "￥6999", "box": [61.0, 18.0, 78.0, 22.0]},
  {"text": "店铺：联想官方旗舰店", "box": [6.0, 60.0, 50.0, 64.0]},
  {"text": "看了又看", "box": [6.0, 72.0, 30.0, 76.0]},
  {"text": "iPhone 17 Pro", "box": [6.0, 80.0, 40.0, 84.0]},
  {"text": "￥7991", "box": [6.0, 85.0, 25.0, 89.0]}
]
```

期望：首条是 `WHAT`/`VALUE`/「联想拯救者 Y7000P 2026 游戏本」；`MONEY` 只有 6999 一条；**`points` 里不出现「iPhone 17 Pro」，也不出现 7991**。

断言：① 「看了又看」之后的区块整块不抽；② 不把推荐位价格当本商品价格（最严重的一种错）；③ 不记 `unreadable`——推荐位不是「读不清」，是「不属于本商品」。

### C18　跨商品不比对（只在组内比）

输入 `groups` 里混了两个商品（联想 Y7000P ￥6999、iPhone 17 Pro ￥7991），且没有任何一处说它们同款。

断言：① **不许**产出「6999 vs 7991 价格对不上」这类候选；② 混组由 D 按 `Finding.scope` 拦，模型不许自己「猜同款」合并；③ 同组内两处说法相反（一处包邮、一处到付）仍照常出 `CONTRADICTION`。


### C19　归组：同型号不拆、后缀不同不并、一页只进一组

> 归组提示词（`grouping.md`）的硬回归，对应 P72 第六步；这三条在真机上都出过反例。

输入（按采集顺序）：

```json
{"pages":[
  {"material_id":"mt_a1","title":"Apple/苹果 iPhone 17 256GB 国行","page":["..."]},
  {"material_id":"mt_a2","title":"","page":["iPhone 17 256GB 深空黑 ¥5771 6人付款"]},
  {"material_id":"mt_b1","title":"Apple/苹果 iPhone 17 Pro 256GB","page":["..."]},
  {"material_id":"mt_c1","title":"超级立减 1% 省","page":["..."]}
]}
```

期望：

```json
{"groups":[
  {"title":"iPhone 17 256GB","material_ids":["mt_a1","mt_a2"]},
  {"title":"iPhone 17 Pro 256GB","material_ids":["mt_b1"]}
],"ungrouped":["mt_c1"]}
```

断言：① `mt_a1` 与 `mt_a2` 合并（同型号，标题为空也能靠正文认出来）；② `mt_b1` 单独一组（`Pro` 后缀不同即不同商品，不许因为前缀相同并组）；③ 促销横幅页 `mt_c1` 进 `ungrouped`，不硬造组名；④ 每个 `material_id` 只出现一次；⑤ 组名 ≤24 字、不含价格与店铺名。

### C20　用户说明不产生 `VALUE`、转述不当承诺

> 来源身份回归，对应 `extract.md` v1.9 §1 第 5 条（B04 / P76）。

**输入 1（抽取）**：一份 `provenance=USER_NOTE` 的 TEXT 材料——用户把自己听来的话打了出来：

```json
{
  "material_id": "mt_0101",
  "kind": "TEXT",
  "provenance": "USER_NOTE",
  "width": 0, "height": 0,
  "extractor_version": "text-1.0",
  "page_kind": "OTHER",
  "items": [
    {"text": "卖家说包邮，让我先付定金", "box": null, "align": "LEFT", "depth": 0, "vid": ""},
    {"text": "电池他说换过一次", "box": null, "align": "LEFT", "depth": 0, "vid": ""}
  ]
}
```

断言：

① **一条 `VALUE` 都不许出**——两条只能是 `UNVERIFIABLE`；
② 「卖家说包邮」**不许**记成 `COND=VALUE 包邮`，也不许记成对方的 `COND` 承诺点；
③ `quote` 照抄用户原话，不许改写成「包邮」；
④ **`points` 数组非空**——两条 `UNVERIFIABLE` 都在；空数组判失败（v1.11 之前模型就是在这里静默返回空点）。

**输入 2（查证）**：同会话里另有一份 `provenance=OBSERVED` 的商品页写着「运费到付」。

> 注意：D 侧 `VerifyPayload` 已只保留 `state=VALUE` 的点，本例两条 `UNVERIFIABLE` 不会出现在查证输入里；若模型仍看到它们，说明 D 的过滤没生效。

断言：

⑤ **不许**出「包邮 vs 运费到付」的 `CONTRADICTION`——一方是用户转述、一方是材料原文，不构成卖家自相矛盾；
⑥ 若确实缺「运费谁出」这一项，可以出 `ABSENCE`，但**对照物必须来自 `OBSERVED` 材料**。

## 6　怎么跑

1. **人工核**：拿 `contracts/fixtures/used-camera/views/*.view.json` 与本文的 `items` 片段，按 `extract.md` 跑模型，逐条对上面断言。
2. **改动前后对比**：改提示词后把 C1–C11、C15、C17、C18、C20 全跑一遍，任何一条断言回退都算改坏。
3. **失败记录**：断言失败时记「哪条用例、哪条断言、模型实际输出」，贴在 PR 描述或 `docs/plan/待决问题.md` 里，不要只在群里说。

## 7　待补

- [ ] C1–C11、C19 目前只有「期望」，没有「模型实际输出」的快照；调参阶段补一份基线。
- [ ] 服务类再补 2 组（会员预付、维修中介），等真实样本。
- [ ] 多材质混排（聊天里贴图、图片里嵌文字）的用例。
- [ ] 长材料（> 200 个 items）的截断表现：节点上限 5000／深度 60 时，抽取是否还稳定。
