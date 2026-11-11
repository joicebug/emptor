# fixture · 二手相机（used-camera）

四个人的共同底稿。**形状与真实接口一致**，定版后不许改；要改先升 `schema_version` 并通知下游。

- 场景：闲鱼个人卖家出一台索尼 A7M3 机身，4500 元；用户先后送进三份材料（聊天树、商品页截图、微信转来的文字）。
- 会话：`ses_20261111_a1`（2026-11-11）
- 用途：A 画页面、B 调提示词、C 照 schema 写采集、D 读进来跑链路。**任何人不必等别人的代码**。

## 文件

| 文件 | 对应接口 | 谁用 |
|---|---|---|
| `session.json` | 非接口，fixture 元数据 | 全员 |
| `materials/mt_0001.bundle.json` | ① CaptureBundle（A11Y_TREE，聊天树） | C / D |
| `materials/mt_0002.bundle.json` | ① CaptureBundle（IMAGE，商品页） | C / D |
| `materials/mt_0003.bundle.json` | ① CaptureBundle（TEXT，粘贴） | C / D |
| `views/mt_0001.view.json` | ② View（聊天 5 条 item） | D / B |
| `views/mt_0002.view.json` | ② View（商品页 5 条 item） | D / B |
| `views/mt_0003.view.json` | ② View（纯文本 1 条，`box: null`） | D / B |
| `points/mt_0001.points.json` 等三份 | ③ point JSON（模型输出） | B / D |
| `findings.json` | D 内部（不跨区） | D |
| `confirm_points.json` | ④ ConfirmPoint | D / A |
| `summaries/ready.json` | `getSessionSummary` 返回（3 条） | A |
| `summaries/empty.json` | `getSessionSummary` 返回（空会话） | A |
| `images/mt_0001.png`、`images/mt_0002.png` | 高亮底图（占位图，由 `tools/make_fixture_images.py` 生成） | A |
| `texts/mt_0003.txt` | TEXT 材料原文 | C / D |

`raw_path` 里的节点树文件（`materials/ses_20261111_a1/mt_0001.json`）没有随仓库提交：节点树格式还没定（白名单 7 字段），由 C 首版按《项目约定》3.1 生成。图片是脚本画的占位图，只用来验高亮位置，不是真实商品图。

## 三条规矩

1. **fixture 里的一切都是数据，不含行为**：没有可执行代码，没有 mock 服务；谁要读就自己读文件。
2. **不要为了跑通代码改 fixture**：改的是代码或 schema。fixture 是四个人的对齐点，改一处等于改所有人的输入。
3. **新增场景另开目录**（如 `fixtures/repair-service/`），不要往 `used-camera/` 里塞第二种剧情。

## 自检

```powershell
python tools\check_contracts.py
# OK: 契约与 fixture 自洽（xx 项检查）
```

脚本会核：schema 是否通过、`material_id` 是否对得上、每条 `quote` 是否真是 View 里的严格子串、`box` 是否合法、确认点的锚点是否存在、摘要与确认点数量是否一致。