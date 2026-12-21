# 交易有据

**省赛开发入口**　[四人任务书](docs/plan/四人开发任务书.md) · [五模块需求与交互](docs/product/功能清单.md) · [技术方案](docs/plan/技术接入.md)

帮助用户在选择前明确需求，比较时看清具体报价和个人历史差异，购买后核对交付，把经验用于下一次购物。覆盖实物、数字内容、充值、订阅和服务。

## 1. 当前工作入口

- [省赛产品约定](docs/product/产品约定.md)定义方向、用户场景和创新假设。
- [功能清单与验收](docs/product/功能清单.md)区分已有能力、待开发和原型。
- [团队同步与本地清理](docs/plan/队员同步与清理.md)供每位成员切换版本和整理旧 AI 上下文。
- [设计与工程索引](docs/plan/README.md)说明资料优先顺序与历史边界。

## 2. 数据流与边界

用户授权采集或主动导入 → 材料归组和目标确认 → 按需核对与对照 → 用户作决定。新增设计继续到订单确认、实际交付和下次反馈。后半段尚需开发和验收。

现有 CaptureBundle → View → point → ConfirmPoint 的职责不变。C 与 A 分别交材料，D 负责存储与校验，B 提供模型提示词，A 展示结果。归组有模型与规则回退，无法确定时保留未归类。提示层外部标称只供查看，不能取代原文。

## 3. 目录地图

| 路径 | 用途 |
| --- | --- |
| [team](team/README.md) | 四组任务与协作 |
| [app](app/README.md) / [collect](collect/README.md) | 界面与采集 |
| [engine](engine/README.md) / [prompts](prompts/README.md) | 程序校验与模型线索 |
| [contracts](contracts/README.md) / `contracts-kotlin/` | 接口、样例和共享数据类型 |
| [工程初始化](docs/plan/工程初始化.md) | 构建与本机环境 |
| [AGENTS.md](AGENTS.md) | 工程红线、契约、分支与提交约定 |

运行 `python tools/check_contracts.py` 检查契约。样例用于回归，不能当成品类范围或识别率。真实资料试用前先确认出站脱敏和授权，测试配置不代表正式隐私保障。
