# 购前须知提示词（会话级参数清单 + 商品级逐项展开）

> 版本 v0.6 · 2026-12-13 · 正式接入运行时。用途分两层：**会话级**告诉用户「这次交易这类商品该看哪些参数」；**商品级**再逐个摊开「本商品在这些参数上写了什么、没写什么、有什么问题」。
>
> 与「确认点」的分工见 §6；与《项目约定》§3.7 的边界见 §7；契约见 `contracts/README.md` §12 与 `contracts/schemas/precaution.schema.json`。

## 0　一句话

**会话级只列参数，不对任何商品下结论；商品级才落到本商品身上，逐项说清写了什么、缺什么、有什么问题。** 两层都不指控任何人，也不替用户做决定。

## 1　输入

```json
{
  "session_id": "ses_20261212_a1",
  "use_case": {"raw": "办公室打字，偶尔连平板", "tags": ["办公"]},
  "groups": [
    {
      "group_key": "grp_0001",
      "product": {"title": "罗技 K380 多设备蓝牙键盘", "model": "K380", "category_guess": "键盘"},
      "covered": [
        {"dim": "WHAT",  "value_raw": "罗技 K380 多设备蓝牙键盘", "material_id": "mt_0001", "quote": "罗技 K380 多设备蓝牙键盘"},
        {"dim": "MONEY", "value_raw": "199", "material_id": "mt_0001", "quote": "¥199"},
        {"dim": "COND",  "value_raw": "包邮", "material_id": "mt_0001", "quote": "全国包邮"},
        {"dim": "WHAT",  "value_raw": "蓝牙 5.1，可连三台", "material_id": "mt_0001", "quote": "蓝牙 5.1，可连三台"}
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
- `covered` 是该组已抽到的点，每条给 `dim`、`value_raw`（归一化值）和 `material_id`＋`quote`（**原文片段，D 从 points 原样带出**）。**已经写清楚的事实不必再提。**
- `missing_dims` 是该组六维里一个点都没有的维度。
- `materials` 是全会话材料摘要，所有组共用：判断「是不是只有一张商品页、没有聊天记录/参数页」。
- `scene` 同 `confirm_points.md`：`INDIVIDUAL` / `MERCHANT` / `UNKNOWN`。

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
  - `PRESENT`：材料里明确写了。必须带 `material_id` + `quote`；**`quote` 只能从 `covered[].quote` 原样抄**（挑与这条参数对应的那条），`material_id` 照抄，不得自己拼或改写；`box` 可省略（D 按 quote 回查 points 补坐标）；`actual_value` 可选。
  - `ABSENT`：材料里没写。不写 `quote`；`issue` 里说清「缺了什么、建议怎么补」。
  - `UNVERIFIABLE`：**一般不用你写**，D 核不上 quote 时会自己降级；你只在确实引用了但明显读不出时用。
- `issue` 可选：这条参数「有什么问题」。只写客观事实与缺口（「无发票，保修凭证可能不完整」「电池容量未标注，无法判断续航」），不写「别买」「这卖家不靠谱」。
- `requirement` 可选：只在 `use_case` 非空、且这条参数与用途相关时出；`actual_*` 只能从材料抄，材料没写就 `UNKNOWN`。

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

## 3　参数清单怎么挑

### 3.1　从「买前必须核」里挑

| 品类 | 候选参数 |
|---|---|
| 键盘 | 连接方式（蓝牙/有线/2.4G）、轴体或手感、配列、多设备切换、续航、键帽状态 |
| 相机 | 快门数、成色与磕碰、镜头卡口、原包装与配件、视频规格 |
| 手机 | 电池健康度、网络锁/激活锁、保修剩余、是否官换、屏幕成色 |
| 电脑 | 显卡型号与显存、CPU 型号、内存/硬盘容量与可扩展、屏幕规格、电池健康 |
| 椅子 | 气压杆等级（SGS/BIFMA/TÜV）、底盘材质、网布/海绵、扶手调节、承重 |
| 课程／服务 | 有效期、缺课能不能补、退费怎么算、老师资质 |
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

1. **输入**：`CompareService.buildPayload()` 现在只传 `findings` + `profile` + `scene`（`CompareService.kt:119`），**没有商品身份**。需要加：
   - `groups[]`：每组的 `group_key`、`product`（组内首条 `WHAT` 点的 `value_raw`，`extract.md` §5.1 保证有，整理成 `{title, model?, category_guess?}`）、`covered`（组内已有点，每条 `dim`/`value_raw`/`material_id`/`quote`，`quote` 必须是原文片段）、`missing_dims`；
   - `materials`：全会话材料摘要（`kind` / `page_kind` / `provenance`）；
   - `use_case`：会话级用途（没填传 null）。
2. **调用**：新增一次模型调用，`PromptRepository` 加 `insight()`；模型可带服务端联网工具（DeepSeek `web_tools`），也可以只出 `COMMON` 候选。
3. **映射与核验**：B 只给 `dim_name`；D 发 `dim_id` 并把 `checks` 的 `dim_name` 映射过去；**校验每组 `checks` 覆盖全部 `dimensions`**，漏项丢弃该组。对每条 `SEARCHED` 来源调 `POST /v1/tools/fetch` 抓正文，严格子串核 `source.quote`；核不上 → `UNVERIFIED`。对 `check.quote` 核该材料 `View.items[].text`；核不上 → `UNVERIFIABLE`。
4. **落盘**：`reports/precautions/<session_id>.json`（一个会话一份，含会话级清单与各组展开），形状符合 `precaution.schema.json`；不进 `findings`、不计入未确认。
5. **接口**：`EngineApi.listPrecautions(sessionId, groupKey?)`、`setUseCase(sessionId, raw, tags?)`；A 在会话页单开「这类商品该看什么」卡，商品页在「逐项核对」后单开「本品还缺的参数」小节。
6. **失败**：搜索/抓取失败不阻塞主流程；只出 `COMMON` 条目并标「模型常识」；某组判不出就给空检查、不硬凑。

## 10　自检

1. `dimensions` 3–5 条，每条有 `name` 与 `why`；`ask` 可选。
2. 每组 `checks` **覆盖全部 `dimensions`**，`dim_name` 逐字一致，一个不漏。
3. `PRESENT` 必须带 `material_id` + `quote` + `box`；`ABSENT` 不带 `quote`。
4. `extra_checks` ≤2 条，且不与 `dimensions` 重名。
5. 会话级不出现「这台没写」「这台有磕碰」这类针对具体商品的判断。
6. 没有指控、没有定性、没有荐购、没有比价；门槛只说「低于参考要求」。
7. 没有重复 `covered` 里已经写清的事实。
8. 没有编 URL；带 URL 的必须有原文片段。

## 11　版本与待办

- **v0.1**（2026-12-06）：初版，只出「追问点」（问卖家的话）。
- **v0.2**（2026-12-06）：扩成「购前须知」——三类（关键指标/常见坑/交易风险），每条必须带 `why` 与 `how`。
- **v0.3**（2026-12-06）：补条数分配、`how` 与 `ask` 分工、信息极少时的规则。
- **v0.4**（2026-12-06）：加第四类 `MISSING_INPUT`（材料缺口）。
- **v0.5**（2026-12-12）：正式接入，平铺 `items` + `source`/`coverage`/`REQUIREMENT`。
- **v0.6**（2026-12-13）：改为**两级结构**——会话级 `dimensions`（参数清单）＋ 每组 `checks` 逐项展开（写了什么 / 没写什么 / 有什么问题）＋ `extra_checks`；四类合并为「检查项」，`MISSING_INPUT` 落到 `ABSENT` 的 `issue`。
- 待办：真实样本跑一轮，看是否真的「比用户自己想得全」；若只会说「注意质量」，说明品类知识不够，该补 few-shot 而不是加规则。
