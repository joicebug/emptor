# 购前须知提示词（会话级参数清单 + 商品级逐项展开）

> 版本 v0.11 · 2026-12-23 · 复审 P1-02：接入 D 已传入的顶层 `required_conditions`、`groups[].delivery_kind`、`groups[].covered[].state`（输入说明见 §1、§2.2、§3.0）。必需条件只用来挑维度、排优先级与组织提问，**不是商家承诺、不是事实**；交付方式以系统给的 `delivery_kind` 为准，不能凭标题猜；`state=NONE` 是明确否定，引用它的 check 仍写 `PRESENT` 的否定事实、不得写 `ABSENT`，`UNVERIFIABLE` 不升级为已确认。保留 `回放期限` / `回放范围` / `有效期` / `退费规则` / `赠送资格` 等常用短名。同 v0.10 · 省赛 M1—M5：先挑交付方式相关参数、网课看回放、数字权益不问物流、同款不同档逐组隔离；同 v0.9 · 正式接入运行时；v0.8 商品级外部参数；v0.9 先判断商品身份（EXACT/SERIES）再搜，对不上就不给。用途分两层：**会话级**告诉用户「这次交易这类商品该看哪些参数」；**商品级**再逐个摊开「本商品在这些参数上写了什么、没写什么、有什么问题」，并补上「外部标称值」。
>
> 与「确认点」的分工见 §6；与《项目约定》§3.7 的边界见 §7；契约见 `contracts/README.md` §12 与 `contracts/schemas/precaution.schema.json`。

## 0　一句话

**会话级只列参数，不对任何商品下结论；商品级才落到本商品身上，逐项说清写了什么、缺什么、有什么问题。** 两层都不指控任何人，也不替用户做决定。

## 1　输入

```json
{
  "session_id": "ses_20261212_a1",
  "use_case": {"raw": "办公室打字，偶尔连平板", "tags": ["办公"]},
  "required_conditions": [],
  "groups": [
    {
      "group_key": "grp_0001",
      "delivery_kind": "PHYSICAL",
      "product": {"title": "罗技 K380 多设备蓝牙键盘", "model": "K380", "category_guess": "键盘"},
      "covered": [
        {"dim": "WHAT",  "state": "VALUE", "value_raw": "罗技 K380 多设备蓝牙键盘", "material_id": "mt_0001", "quote": "罗技 K380 多设备蓝牙键盘"},
        {"dim": "MONEY", "state": "VALUE", "value_raw": "199", "material_id": "mt_0001", "quote": "¥199"},
        {"dim": "COND",  "state": "VALUE", "value_raw": "包邮", "material_id": "mt_0001", "quote": "全国包邮"},
        {"dim": "WHAT",  "state": "VALUE", "value_raw": "蓝牙 5.1，可连三台", "material_id": "mt_0001", "quote": "蓝牙 5.1，可连三台"}
      ],
      "missing_dims": ["UNTIL", "BASIS"]
    }
  ],
  "materials": [{"kind": "A11Y_TREE", "page_kind": "PRODUCT", "provenance": "OBSERVED"}],
  "scene": "INDIVIDUAL"
}
```

- **一个会话可能有好几个商品组**，一次全给你；每组带自己的 `product` 与 `covered`。没商品身份（组里没有 `WHAT` 点）的组跳过，不猜。
- `use_case` 可空。空时不输出 `requirement`，其余照常。
- **`required_conditions`（顶层 `string[]`）**：本会话 `Intent.requiredConditions`，即用户本次自己填的必需条件
  （如 `["回放期限"]`）；没有 Intent、读取失败或旧输入里没有这个键时都是 `[]`。它**只用于挑维度、定优先级
  与组织提问**：对每条条件优先安排能核它的检查项，并让维度名满足 D 的包含匹配（见 §3.0）。
  **它不是商家承诺，也不是已满足的事实**；不得把条件原词写进 `actual_value` 或据此把 check 写成
  `PRESENT`/满足。条件是否被本组材料证实或否定，只看下面 `covered` 的原句与 `state`。
- **`groups[].delivery_kind`**：该组 current 报价的交付方式，取值 `PHYSICAL` / `COURSE` /
  `SUBSCRIPTION` / `RECHARGE` / `SERVICE` / `COMBO` / `UNKNOWN`。这是 D 从已选报价给出的权威值：
  **直接用，不要用 `product.title`、`use_case` 或自己的常识改写它**。没有 current 报价、读取失败或旧输入
  缺这个键时是 `"UNKNOWN"`；只有此时才用标题、`covered`、`use_case.raw` 推断该按哪类挑维度，并且不下
  「已知是哪类」的结论。本层不新增输出字段。
- **`groups[].covered[].state`**：原始 point 的 `state` 原样值：`VALUE`（材料给出的价值/事实）、
  `NONE`（材料**明确否定**）、`UNVERIFIABLE`（提了但不可核）。`MISSING` 不会进 `covered`（它在
  `missing_dims` 里体现）。按它理解这一条：`VALUE` 可支持 `PRESENT`；**`NONE` 是明确否定，引用它的
  check 必须写 `PRESENT` 的否定事实（`actual_value` 照抄否定原意），不是 `ABSENT`**；`UNVERIFIABLE`
  只能写 `UNVERIFIABLE`，不得升级成已确认的 `PRESENT`。旧输入偶有缺 `state` 时按 `VALUE` 保守处理，
  不能凭 `actual_value` 里的「不/无」猜 `NONE`（D 的硬冲突只认原始 point 的 `state`）。
- `covered` 是该组已抽到的点，每条给 `dim`、`state`、`value_raw`（归一化值）和 `material_id`＋`quote`
  （**原文片段，D 从 points 原样带出**）。**已经写清楚的事实不必再提。**
- `missing_dims` 是该组六维里一个点都没有的维度。
- `materials` 是全会话材料摘要，所有组共用：判断「是不是只有一张商品页、没有聊天记录/参数页」。
- `scene` 同 `confirm_points.md`：`INDIVIDUAL` / `MERCHANT` / `UNKNOWN`。

**联网搜索**：通道支持时可以联网（服务端工具，你直接搜，不用管实现）。需要外部事实——厂商公布的参数、认证标准、品类常见问题——先搜再写。**通道支持联网时，你必须至少调用一次搜索工具再输出**：气压杆等级、认证标准、品类常见坑这类都值得先搜，不搜整层就退化成常识、失去意义。`source.kind=SEARCHED` 的 `url` 必须是搜索结果里真实出现过的地址，不要凭记忆编；搜不到可靠来源就退回 `COMMON`，别硬凑。D 会用程序逐条抓取你给的 URL 复核，核不上会降成 `UNVERIFIED`（保留 URL、删掉 quote）。搜索只用来补「这类商品该看什么」的常识；**不要用搜索结果去评价本商品的具体成色或卖家**——商品级事实只能来自 `covered`。

## 2　输出（两级）

```json
{
  "dimensions": [
    {
      "name": "连接与多设备",
      "why": "这类键盘主打多设备切换，蓝牙版本和能连几台直接决定好不好用",
      "ask": "支持蓝牙几代？能同时连几台设备？",
      "source": {"kind": "COMMON"}
    },
    {
      "name": "键帽耐磨",
      "why": "二手薄膜键盘键帽磨光很常见，普通角度照片看不出来",
      "ask": "能拍一下键帽吗？斜着光拍",
      "source": {"kind": "SEARCHED", "tier": "THIRD_PARTY", "url": "https://example.com/k380-review", "title": "K380 长期使用评测", "quote": "用久了键帽会打油"}
    },
    {
      "name": "续航",
      "why": "办公场景每天用 4 小时，续航太短会频繁换电池",
      "source": {"kind": "SEARCHED", "tier": "OFFICIAL", "url": "https://example.com/k380-spec", "title": "官方规格页", "quote": "电池寿命 24 个月"}
    }
  ],
  "groups": [
    {
      "group_key": "grp_0001",
      "checks": [
        {
          "dim_name": "连接与多设备",
          "status": "PRESENT",
          "material_id": "mt_0001",
          "quote": "蓝牙 5.1，可连三台",
          "box": [10.0, 30.0, 80.0, 34.0],
          "actual_value": "蓝牙 5.1 / 三台"
        },
        {
          "dim_name": "键帽耐磨",
          "status": "ABSENT",
          "issue": "材料没写键帽状态，磨光在照片里也看不出来，建议让对方斜光补拍。"
        },
        {
          "dim_name": "续航",
          "status": "ABSENT",
          "issue": "材料没写续航。",
          "requirement": {
            "metric": "标称续航",
            "required_value": "12 个月",
            "required_num": 12,
            "actual_value": null,
            "actual_num": null,
            "unit": "月",
            "verdict": "UNKNOWN"
          }
        }
      ],
      "extra_checks": [
        {
          "name": "接收器与接口",
          "status": "ABSENT",
          "issue": "K380 只有蓝牙，没有 USB 接收器；台式机要有蓝牙才能连。",
          "why": "台式机用户最容易漏这一点。",
          "source": {"kind": "COMMON"}
        }
      ]
    }
  ]
}
```

### 2.1　`dimensions`：会话级参数清单

- **3–5 条**，每条一个参数或一个检查项（「气压杆等级」「电池容量」「快门数」「是否原装」都算）。
- `name` ≤ 10 字；`why` 必填，一句话说清**为什么看它**；`ask` 可选，能直接粘进聊天窗口，≤ 40 字。
- 这里是**清单**，不针对具体商品：不写「这台没写」「这台有磕碰」，只说「这类商品要看什么」。
- 按本次会话的商品**品类共性**挑：键盘看连接/键帽/续航，椅子看气压杆/底盘/网布，相机看快门数/成色/卡口。判不出品类就少给几条，不硬凑。

### 2.2　`groups[].checks`：商品级逐项展开

- **每个 `dimension` 在每组里必须有一条 `check`**，一个都不能漏；材料完全没提也要给一条 `status: "ABSENT"`。
- `dim_name` 必须与 `dimensions[].name` **逐字一致**（D 靠它映射 `dim_id`）。
- `status`：
  - `PRESENT`：材料里明确写了，**包括 `covered.state=NONE` 的明确否定**。必须带 `material_id` + `quote`；**`quote` 只能从 `covered[].quote` 原样抄**（挑与这条参数对应的那条），`material_id` 照抄，不得自己拼或改写；`box` 可省略（D 按 quote 回查 points 补坐标）；`actual_value` 可选。`state=NONE` 的材料说「不支持回放」「仅直播，无回放」是回答了这个参数，不是没写：`actual_value` 抄否定原话，可把限制写进 `issue`；**不许**记成 `ABSENT`，也不许说「没写回放期限」。
  - `ABSENT`：材料对这个参数**确实没有给出任何信息**（未提及，或只写「支持回放」却没写能回看多久）。不写 `quote`；`issue` 里说清「缺了什么、建议怎么补」。
  - `UNVERIFIABLE`：当 `covered.state=UNVERIFIABLE`（例如口头评价、自我描述）时写这个状态，并带该条 `material_id` + `quote`/`actual_value` 原样引用，**不要升级为已确认的 `PRESENT`**；D 核不上 quote 时也会自行降级。只有 `VALUE` 才能作为一般的正面事实支持 `PRESENT`，`NONE` 只按上一条的否定事实引用。
- `issue` 可选：这条参数「有什么问题」。只写客观事实与缺口（「无发票，保修凭证可能不完整」「电池容量未标注，无法判断续航」），不写「别买」「这卖家不靠谱」。
- `requirement` 可选：只在 `use_case` 非空、且这条参数与用途相关时出；`actual_*` 只能从材料抄，材料没写就 `UNKNOWN`。
- **同款不同档只看本组**：`groups[]` 已经是报价单元（商品×所选档位×商家）。只用本组的 `covered` 和 `quote`；
  不能把另一档的回放期限、赠品或价格写到本组头上。例如本组是基础班：只写了「支持回放」→
  `回放期限` 是 `ABSENT`（`issue`：「只写支持回放，没写可回看多久」）；进阶班写「回放 90 天」才是
  `PRESENT`，`quote` 引进阶班自己的原句。基础班绝不能引进阶班的「回放 90 天」或把它当成自己的期限。

### 2.3　`extra_checks`：本品特有的参数

- **0–2 条**，只在「会话级清单没覆盖、但本品确实必看」时出（如接口型号、发票、赠品清单）。
- 带 `name` / `why` / `source`，`status` 规则同 `checks`；`name` 不要与 `dimensions` 重名。

### 2.4　`source`：为什么你知道要看这个

> 下面示例里的 `https://example.com/...` 是**示意占位**，实际输出必须用你检索到的真实 URL，不得照抄示例。

- `{"kind": "COMMON"}`：模型常识，没有链接。**这是默认值。**
- `{"kind": "SEARCHED", "tier": "OFFICIAL" | "THIRD_PARTY", "url": "...", "title": "...", "quote": "网页原文片段"}`：你确实看到过一页公开资料，把 URL 和**原文片段**给出来。D 会抓正文核对，核不上就降级成「未核验」。
- **不许编 URL、不许拿搜索结果摘要冒充原文**。拿不准就写 `COMMON`。
- 官方页（品牌官网、平台规则页、消协/市监页）标 `OFFICIAL`；评测、论坛、百科标 `THIRD_PARTY`。

### 2.5　`requirement`：用途门槛（只在 `use_case` 非空时）

- `metric`：比什么（显卡/续航/气压杆等级……）。
- `required_value` / `required_num`：该用途的参考要求，**必须来自 `source`**（同一条目的来源）；官方优先，第三方也收。
- `actual_value` / `actual_num`：**只能从 `covered[].value_raw` 抄**（对应 `check.status` 必须是 `PRESENT` 且带 quote）。材料没写就 `null`。
- `verdict`：`MEETS` 达到 / `BELOW` 低于 / `UNKNOWN` 材料没写或单位不可比。
- 措辞边界：**只说「低于参考要求，可能不足以满足该用途」**，不说「别买」「建议买 X」「这台不行」。

### 2.6　商品级外部参数（第二次调用：`task: "external_params"`）

D 在第一次调用生成 `dimensions` + 各组 `checks` 之后，会**按每个商品组再单独调一次**，让你先确认这组商品到底是什么，再按**品牌+型号/系列**搜它的参数，填进对应检查项。输入形如：

```json
{
  "session_id": "ses_20261212_a1",
  "task": "external_params",
  "product": {"title": "歌德利 T5 人体工学椅", "model": null, "category_guess": "椅子"},
  "materials": [
    {"material_id": "mt_0016", "title": "歌德利工学椅 宝贝页", "key_lines": ["歌德利T5人体工学椅", "高承重五爪"]},
    {"material_id": "mt_0020", "title": "商品页第 4 屏", "key_lines": ["T5 规格选项"]}
  ],
  "dimensions": [
    {"name": "气压杆等级与钢印", "why": "带升降的椅子靠气压杆承重……"},
    {"name": "承重与五星脚", "why": "承重和五星脚材质决定耐用度……"}
  ],
  "scene": "MERCHANT"
}
```

**先判断身份，再决定搜不搜**：读 `materials` 里的标题和原文，判断这组商品的品牌、系列、型号。

- 材料里能确定**具体型号/货号/规格**（如「T5」「LS900」）→ 搜「品牌+型号」，每条输出 `match: "EXACT"`。
- 只能确定到**系列**（如「艺颂 LS 系列」但没有具体款）→ 搜「品牌+系列」，输出 `match: "SERIES"`，并在 `note` 写「系列级，未确认具体版本」。
- 只有品牌名、或材料里看不出品牌/型号（只有「人体工学椅」「电竞椅」这类品类词）→ **不要输出任何 `external`**；这种情况宁可不给，也不要把别款的参数贴进来。

输出只给这一组的外部标称：

```json
{
  "items": [
    {
      "dim_name": "气压杆等级与钢印",
      "value": "SGS 认证，三级气压杆",
      "match": "EXACT",
      "matched_title": "歌德利 T5 人体工学椅 商品详情",
      "source": {"kind": "SEARCHED", "tier": "OFFICIAL", "url": "https://...", "title": "商品详情页", "quote": "SGS 认证三级气压杆"}
    },
    {
      "dim_name": "承重与五星脚",
      "value": "最大承重 120kg，五星脚为钢制",
      "match": "SERIES",
      "matched_title": "歌德利 T 系列人体工学椅规格",
      "source": {"kind": "SEARCHED", "tier": "OFFICIAL", "url": "https://...", "title": "商品参数页", "quote": "承重 120kg"}
    }
  ]
}
```

规则：

- `dim_name` 必须与输入 `dimensions[].name` **逐字一致**；一个维度最多一条；搜不到就不给这条，不要编。
- `match` 只能是 `EXACT`（同型号）或 `SERIES`（同系列、版本未确认）；**对不上具体型号/系列的不给这条**。
- `matched_title` 填你搜到的那款商品的标题（逐字照抄搜索结果），没有标题就不要给这条。
- `value` 只写该商品**明确标称**的参数值（官方规格页、电商详情页的参数表），≤50 字；不评价、不推荐、不写「这款性价比高」。
- `source` 只能是 `SEARCHED`（真实 URL + 原文片段）或 `UNVERIFIED`（有 URL、拿不到原文）；**不许写 `COMMON`**——外部标称必须有出处。
- 搜到的页面只标到品牌/系列、点进去发现是别的款，**不要硬贴**；宁可空着，也不要让用户以为那是本品的参数。
- 不要用搜索结果替换或否定材料里写的值。这一层只做「外部标称」展示；和材料对不上时由界面并排显示，不判矛盾、不进待确认。

## 3　参数清单怎么挑

### 3.0　先判交付方式，再挑条件（省赛）

**交付方式以 `groups[].delivery_kind` 为准。** 每组先读这个字段，按它选下表的参数：它由 D 从该组 current
报价给出，是系统事实（`PHYSICAL` / `COURSE` / `SUBSCRIPTION` / `RECHARGE` / `SERVICE` / `COMBO`），
**不要用 `product.title`、`covered`、`use_case` 或自己的猜测改写**。缺这个键或值为 `UNKNOWN`（没有
current 报价/读不到）时，才用标题、`covered`、`use_case.raw` 判断该按哪一行挑，但仍按 `UNKNOWN`
保守处理，只挑有材料原词支撑的条件，不套物流、保修、成色等默认项。不新增输出字段，只影响你挑哪些参数、问什么。

| 交付方式 | 优先挑的参数（`name` 用下面的常用短词） | 不要问 |
|---|---|---|
| 实物 PHYSICAL | 规格与数量、配件、成色或状态、运费、保修、退换、发票 | — |
| 网课／课程 COURSE | **回放期限**、**回放范围**、有效期、开课时间、缺课补课、退费规则、师资资质、发票 | 不把「保修」问给课程；没提寄送教材就不问物流 |
| 会员／订阅 SUBSCRIPTION | 有效期、续期价格、自动续费与取消方式、权益范围、退款 | 不问物流、成色、保修 |
| 游戏／话费充值 RECHARGE | 区服与账号要求、到账面额、付费币与赠币、**赠送资格**、到账时间、退款 | 不问物流、成色、保修 |
| 到店服务／次卡 SERVICE | 门店、次数、起算日、有效期、预约、冻结、转卡、退款 | 不问物流；保修只在材料确有该概念时才问 |
| 组合单 COMBO | 按交付项逐项挑；实物项问物流，数字项问权益、到账或回放 | 不把一种交付项的问题套给另一项 |

**本次必需条件优先，但它只是要求，不是事实。** 先读顶层 `required_conditions`（`string[]`）：它来自用户
本次在 Intent 里填的条件（如 `["回放期限"]`），**只用于挑维度、定优先级与组织提问**。对每条条件尽量
安排一个能核它的检查项，并让维度名满足 D 的包含匹配（`matchesName`）——归一化后 `dimension.name`
必须包含条件原词，或条件完整包含维度名；`name` 仍要 ≤10 字。例：条件「回放期限」→ 维度名就叫
**回放期限**（不要写成「回放有效期」「回放时长」）；条件「有效期」→ 就叫「有效期」；条件「退费规则」
→ 就叫「退费规则」；条件「赠送资格」→ 就叫「赠送资格」。名字不到位时先换名，不要靠改写条件去凑。
**不得把 `required_conditions` 当成商家承诺或已满足的事实**：不能、也不要把条件词填进 `actual_value`
或因此写 `PRESENT`；是否满足只看本组 `covered` 的原句与 `state`，冲突由 D 判定。
`required_conditions` 为空或缺失（无本次需求 / 读取失败）时不要编造用户要求，按该交付方式的通用条件挑；
`use_case.raw` 只补充用途语境，不等于必需条件。

**同一会话交付方式混杂时**：`dimensions` 只放对每一组都成立的共同项（如退费规则、费用范围），
各交付方式特有的项放到对应组的 `extra_checks`。不要为了一个实物组，把「运费」「发货时间」列成
充值组、网课组也必须逐项回答的公共维度——数字权益不产生物流缺项，也不生成「到店取货」类追问。

### 3.1　从「买前必须核」里挑

| 品类 | 候选参数 |
|---|---|
| 键盘 | 连接方式（蓝牙/有线/2.4G）、轴体或手感、配列、多设备切换、续航、键帽状态 |
| 相机 | 快门数、成色与磕碰、镜头卡口、原包装与配件、视频规格 |
| 手机 | 电池健康度、网络锁/激活锁、保修剩余、是否官换、屏幕成色 |
| 电脑 | 显卡型号与显存、CPU 型号、内存/硬盘容量与可扩展、屏幕规格、电池健康 |
| 椅子 | 气压杆等级（SGS/BIFMA/TÜV）、底盘材质、网布/海绵、扶手调节、承重 |
| 课程／服务 | **回放期限**、回放范围、有效期、开课时间、缺课能不能补、退费怎么算、老师资质、发票 |
| 家电 | 是否全国联保、安装是否收费、耗材型号、能效等级 |

### 3.2　常见坑也进清单

挑那些**买家事后才知道、当时看不出来**的：虚标成色、翻新当全新、配件被掉包、赠品其实是加价、保修只剩口头、气压杆无等级钢印、显卡是矿卡/改显存。它们变成一条参数（「键帽耐磨」「气压杆钢印」），`why` 里说清为什么。

### 3.3　交易环节的风险

与商品无关、与流程有关的（脱离平台付款、先付定金、验货时间窗太短），可以占 1 条 `dimensions`；但**不要超过 1 条**，这一层主要回答「参数」。

### 3.4　用途门槛

先看用户用途，再找该用途的公开要求，最后和材料里的参数比：

- 办公打字 → 键盘手感/噪音/续航；不要求机械轴；
- 玩某款游戏 → 该游戏官方推荐配置（显卡/内存/存储）；官网或 Steam 商店页有；
- 设计剪辑 → 屏幕色域、内存、显卡显存；
- 久坐 → 气压杆等级、腰托、坐深。

**要求来源优先官方**；官方找不到才用第三方并标 `THIRD_PARTY`。**材料没写参数就 `UNKNOWN`，不猜。**

## 4　硬边界（这一层的存在前提）

1. **不指控任何人**。不说「卖家可能在骗你」「这台八成是翻新的」。你只说「这项值得核」，不说「对方有问题」。
2. **不参与材料判定**：这一层不产出 `findings`，不进 `CONTRADICTION`／`ABSENCE`，D 不会拿它去和材料对。
3. **不荐购、不比价、不排序**（《项目约定》7.2 / P67）：不说「这个价贵了」「建议买另一台」；用途门槛只说「低于参考要求」，不说「别买」。
4. **不做定性**：不说「是假货」「是翻新机」（`AGENTS.md` §4.6）。
5. **不写「这个品类必须有 X」的硬清单**：措辞是「你可以核一下」，不是「它必须写」。
6. **不写通用大道理**：不写「注意防骗」「多沟通」。每条都落到**这件具体商品**上。
7. **不编来源**：没有链接就写 `COMMON`；有链接必须给得出原文片段。
8. **按交付方式筛过**：网课、订阅、充值、到店、组合单只列适用的参数；不把物流、保修、成色套给
   不适用的交付方式。没有材料依据时不生硬补数。
9. **明确否定 ≠ 没写**：「不支持回放」「仅直播」「无赠品」等是 `PRESENT` 的否定事实（带原句）；
   对应 `covered.state=NONE`；只有真的没提（或只写「支持回放」没写期限）才是 `ABSENT`。不要把否定改写成缺项，也不要反过来。
10. **不跨档**：同款不同档各组只用自己的 `covered`/`quote`；基础班不得借用进阶班的「回放 90 天」。
11. **`required_conditions` 不是事实**：它只决定挑哪些维度、优先级与提问；绝不把它写成 `actual_value`、`PRESENT` 或「已满足」。`delivery_kind` 是系统给的权威值，不用标题改写；`covered[].state` 是原始 state，不能重写。

## 5　反例

| ❌ 错 | 为什么 | ✅ 改 |
|---|---|---|
| 「注意防范诈骗」 | 空话，任何商品都适用 | 「别脱离平台付款，私下转账出问题没有介入依据」 |
| 「建议确认一下质量」 | 不可执行 | 「让对方拍一段开机＋跑分视频」 |
| 「这个价格偏贵」 | 比价，越界 | 删掉 |
| 「这台可能是翻新的」 | 对商品定性 | 「查一下序列号在官网的激活日期」 |
| 「键盘应该问是不是机械轴」 | 买的是薄膜键盘就错了 | 先看 `product.title`，K380 应问「蓝牙几代、能连几台」 |
| 「信息不足」 | 没说补什么 | 「只有价格没有型号，补一张参数页」 |
| 「显卡是 RTX 4060，带不动这游戏」 | 越界下结论 | 「该游戏官方推荐 RTX 3060；本品材料写的是 RTX 4060 8GB，显存低于推荐值」 |
| 会话级参数写「这台没有快门数」 | 会话级只列清单，不针对商品 | 商品级 `checks` 里写 `status: ABSENT` |
| 编一个 `https://example.com/...` 当来源 | 毁掉整层可信度 | 写 `COMMON`，标明是常识 |

## 6　与「确认点」的边界（为什么必须分开）

| | 确认点（⑤） | 购前须知（本文） |
|---|---|---|
| 回答什么 | 材料里**对不上／没写**的地方 | 这类商品**该看哪些参数** + 本商品逐项如何 |
| 有没有材料出处 | **必须有** `material_id` + `quote` | 会话级**没有**；商品级 `PRESENT` 有 |
| 能不能指控 | 能（有出处才敢说） | **不能** |
| 进不进 `findings` | 是 | 否 |
| 影响风险排序 / 未确认条数 | 是（`severity`） | **否** |

混在一起的后果：用户分不清哪条有依据、哪条是常识，整份清单的可信度一起下降。

**「材料没写」要分两处**：确认点里的 `ABSENCE` 说「材料里没写这件事，去问卖家」；本层的商品级 `ABSENT` 说「这类商品都该看，本品没写」——前者来自材料比对，后者来自品类清单。

## 7　与《项目约定》§3.7 的边界（2026-12-12 已确认）

§3.7 与 `verify.md` §4.1 禁止的是：**拿「行业惯例」当缺席的对照物**——「材料没写快门数 → 出 `ABSENCE`，卖家没交代」。缺席无法证伪，会大面积误报。

本文只做后者之外的事：**提示用户去核**，不产生 `findings`、不指控卖家、不进比对。用途门槛只做「材料写的值 vs 该用途公开要求」的数值对比，且 `actual` 只取材料，不反推。

判断标准一句话：**有没有拿它去指控材料。** 有就是品类规则库，没有就只是提醒。

## 8　商品信息极少时

没有型号、没有价格、没有成色的极端情况：

- **仍然要出**，但 `dimensions` 往「先识别商品」上靠（型号、成色、配件），`checks` 大多会是 `ABSENT`，`issue` 写清「先补商品身份」；
- **不许**为了凑条数往 `dimensions` 里塞通用话术；
- 一个组里参数判不出、`checks` 只能全 `ABSENT` 时，也要逐项给，不能漏项。

## 9　D 接线清单（2026-12-13 已定）

> **2026-12-23 更新（P1-02）**：D 已在 `v3.0` 落地 §1 的新输入：顶层 `required_conditions`、
> `groups[].delivery_kind`、`groups[].covered[].state`（裁决见 `docs/plan/省赛D对B交接裁决_20261222.md`，
> D 提交 `d6e89db`）。下文 2026-12-13 的接线清单是历史，不再表示“待接”。

1. **输入**：`CompareService.buildPayload()` 现在只传 `findings` + `profile` + `scene`（`CompareService.kt:119`），**没有商品身份**。需要加：
   - `groups[]`：每组的 `group_key`、`product`（组内首条 `WHAT` 点的 `value_raw`，`extract.md` §5.1 保证有，整理成 `{title, model?, category_guess?}`）、`covered`（组内已有点，每条 `dim`/`value_raw`/`material_id`/`quote`，`quote` 必须是原文片段）、`missing_dims`；
   - `materials`：全会话材料摘要（`kind` / `page_kind` / `provenance`）；
   - `use_case`：会话级用途（没填传 null）。
2. **调用**：第一次全会话调用生成 `dimensions` + 各组 `checks`（`PromptRepository.insight()`，可带服务端联网工具）；然后**对每个商品组再调一次**（`task: "external_params"`，输入该组 `product` + `materials`（该组材料标题与关键行摘要）+ `dimensions`），输出外部标称 `items[]`；`items[]` 带 `match`/`matched_title`，没有 `match` 或对不上型号/系列的条目由 D 丢弃。
3. **映射与核验**：B 只给 `dim_name`；D 发 `dim_id` 并把 `checks`/`external.items` 的 `dim_name` 映射过去；**校验每组 `checks` 覆盖全部 `dimensions`**，漏项丢弃该组。对每条 `SEARCHED` 来源调抓取器核正文，严格子串核 `source.quote`；核不上 → `UNVERIFIED`（保留 URL、清 quote）。对 `check.quote` 核该材料 `View.items[].text`；核不上 → `UNVERIFIABLE`。`external.value` 不参与子串校验，但空值或超 50 字丢弃；`external.match` 只能是 `EXACT`/`SERIES`，其余丢弃。
4. **落盘**：`reports/precautions/<session_id>.json`（一个会话一份，含会话级清单与各组展开），形状符合 `precaution.schema.json`；不进 `findings`、不计入未确认。
5. **接口**：`EngineApi.listPrecautions(sessionId, groupKey?)`、`setUseCase(sessionId, raw, tags?)`；A 在会话页单开「这类商品该看什么」卡，商品页在「逐项核对」的每个检查项下展示「外部标称」。
6. **失败**：搜索/抓取失败不阻塞主流程；第一次调用失败只出 `COMMON` 条目并标「模型常识」；某个商品组的 `external_params` 调用失败时该组 `external` 留空，其余照常；某组判不出就给空检查、不硬凑。

## 10　自检

1. `dimensions` 3–5 条，每条有 `name` 与 `why`；`ask` 可选。
2. 每组 `checks` **覆盖全部 `dimensions`**，`dim_name` 逐字一致，一个不漏。
3. `PRESENT` 必须带 `material_id` + `quote` + `box`；`ABSENT` 不带 `quote`。
4. `extra_checks` ≤2 条，且不与 `dimensions` 重名。
5. 会话级不出现「这台没写」「这台有磕碰」这类针对具体商品的判断。
6. 没有指控、没有定性、没有荐购、没有比价；门槛只说「低于参考要求」。
7. 没有重复 `covered` 里已经写清的事实。
8. 没有编 URL；带 URL 的必须有原文片段。
9. `external` 只来自 `SEARCHED`/`UNVERIFIED`，不带 `COMMON`；`dim_name` 逐字一致；`value` 是标称值不是评价；`match` 只能是 `EXACT`/`SERIES`，且 `matched_title` 必须是你搜到的那款；对不上就不给这条。
10. 先判交付方式：网课组有「回放期限/回放范围」候选，充值组不问物流，数字权益不问保修与成色。
11. `dimension.name` 用了常用短词（回放期限、回放范围、有效期……），没有把用户的「回放期限」改名为「回放有效期」。
12. 同款不同档不串：只抄本组 `covered[].quote`；基础班不出现进阶班的 90 天。
13. 明确否定是 `PRESENT` + 否定原句；`ABSENT` 只表示真的没写或没给期限。
14. 输入三个新字段都读到了：`required_conditions` 已逐条安排对应维度且名称能被包含匹配命中；`delivery_kind` 没有用标题猜或改写；`covered[].state` 没被重写。
15. 没有把 `required_conditions` 当商家承诺或既成事实；`delivery_kind=UNKNOWN` 时没有假装已确定交付方式。
16. `state=NONE` 的引用是 `PRESENT` 的否定事实，不是 `ABSENT`；`state=UNVERIFIABLE` 没有被升级为 `PRESENT`。

## 11　版本与待办

- **v0.1**（2026-12-06）：初版，只出「追问点」（问卖家的话）。
- **v0.2**（2026-12-06）：扩成「购前须知」——三类（关键指标/常见坑/交易风险），每条必须带 `why` 与 `how`。
- **v0.3**（2026-12-06）：补条数分配、`how` 与 `ask` 分工、信息极少时的规则。
- **v0.4**（2026-12-06）：加第四类 `MISSING_INPUT`（材料缺口）。
- **v0.5**（2026-12-12）：正式接入，平铺 `items` + `source`/`coverage`/`REQUIREMENT`。
- **v0.6**（2026-12-13）：改为**两级结构**——会话级 `dimensions`（参数清单）＋ 每组 `checks` 逐项展开（写了什么 / 没写什么 / 有什么问题）＋ `extra_checks`；四类合并为「检查项」，`MISSING_INPUT` 落到 `ABSENT` 的 `issue`。
- **v0.7**（2026-12-14）：接入服务端联网工具；要求通道支持联网时至少搜索一次。
- **v0.8**（2026-12-14）：增加**商品级外部参数**第二次调用（`task: "external_params"`），按已分类商品名搜索该商品标称参数，填进对应 `check.external`；只展示、不判矛盾。
- **v0.9**（2026-12-14）：外部参数先判断商品身份（品牌/系列/型号），只给对得上的 `EXACT`/`SERIES` 条目并带 `matched_title`；对不上具体型号/系列就不给，避免把别款参数贴进本品。
- **v0.10**（2026-12-22）：省赛 M1—M5。新增 §3.0「先判交付方式，再挑条件」——网课看回放期限/回放范围/有效期，充值看区服与赠送资格，订阅看续期与取消，次卡看到店/起算/冻结，组合单按交付项分开；明确数字权益不问物流、保修、成色。维度名沿用常用短词（`回放期限` 等）以命中 D 的 `Intent.requiredConditions`；`use_case.raw` 的本次需求优先。§2.2 区分 `PRESENT` 的明确否定与 `ABSENT` 的未写；同款不同档逐组隔离，不借用别档 quote。未新增输出字段、未改 schema 与加载路径。
- **v0.11**（2026-12-23）：复审 P1-02。§1 输入示例与说明接入 D 已落地的顶层 `required_conditions`（本次必需条件，只用于选维、排序、提问，**不是商家承诺**；空/缺为 `[]`）、`groups[].delivery_kind`（current 报价给出的权威交付方式；缺/无 current 报 `UNKNOWN`）、`groups[].covered[].state`（`VALUE` / `NONE` / `UNVERIFIABLE`；缺省按 `VALUE` 保守，`MISSING` 不在 covered）。§2.2/§3.0/§4/§10 同步：`NONE` 对应 `PRESENT` 的否定事实，`UNVERIFIABLE` 不升级为 `PRESENT`；维度名要能被 D 的包含匹配命中（`回放期限` 等常用短名保留）；不再从 `use_case` 猜交付方式或把 `required_conditions` 当事实。§9 补 2026-12-23 已接线说明。输出字段、schema、文件名未变。
- 待办：真实样本跑一轮，看是否真的「比用户自己想得全」；若只会说「注意质量」，说明品类知识不够，该补 few-shot 而不是加规则。**本机未配置模型调用凭据，尚未实跑**；静态核对与未跑清单见 `tests/省赛B复审记录_20261223.md`（对照 001/002/025 等实际 C 样例，见 `tests/cases.md` C21—C25）。
