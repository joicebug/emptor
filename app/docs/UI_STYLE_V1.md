# Emptor A · UI 主题 v0.4（纸墨与松绿 · 暖米纸面＋松绿渐变 Hero＋Liquid Glass Dock）

> 2026-11-11 第一版；2026-11-12 按用户反馈「界面太乱，要高级 ins 感，适当丰富色彩」升级为 v0.4。
> **此文件只约束 A 的视觉和导航**；不会改 `EngineApi` 或队员 B/C/D 的数据协议。未来品牌字体、插画和动效可按设计要求迭代。

## 全局视觉 Token

| 属性 | 当前值 | Kotlin 来源 |
|---|---|---|
| 页面背景 | 暖米纸面 `#F7F5F0` | `ui/theme/EmptorTheme.kt` · `Mono.Paper` |
| 主文案 | 暖墨色 `#201D19` | `Mono.Black` |
| 主色 / 主按钮 / 选中态 | 深松绿 `#20503F` | `Mono.Pine` |
| Hero 渐变 | `#2A5A48 → #122E26` | `Mono.HeroTop / HeroBottom` |
| 深色区域辅助文字 | 薄荷绿 `#C7DBD0` | `Mono.Mint` |
| 次要文字 | 暖灰 `#8C857A` | `Mono.Muted` |
| 细描边 | 米色边 `#EAE5DC` | `Mono.Border` |
| 次要表面 | 浅米 `#F2EFE8` | `Mono.Subtle` |
| 语义点缀 | 陶土 `#BE5B41` / 琥珀 `#A87B2A` / 石板蓝 `#4E6E92` / 梅紫 `#77599E` | `Mono.Clay / Amber / Slate / Plum` |
| 标准卡片圆角 | 24dp（白卡＋柔和墨色投影 `PaperCard`） | `ui/components/MonoComponents.kt` |
| 控件圆角 | 15dp | `ui/components/MonoComponents.kt` |

- Material 3 采用明确的浅色暖调 `ColorScheme`，不使用动态取色；避免 Android 系统壁纸改变主题。
- 状态栏背景是纸面色，图标使用深色；不侵入挖孔和系统手势区。
- **色彩只承担展示语义**：severity 3→陶土、2→琥珀、1→石板蓝；risk MONEY→琥珀、REFUND→陶土、PRIVACY→梅紫、USAGE→石板蓝（`EmptorTheme.kt` 的 `severityColor/riskColor/riskLabel/dimLabel`）。数值、顺序、文案仍全部来自 D，前端不重排、不加权、不改写。
- 去乱三原则：英文等宽装饰标签（`POINT / 01`、`CURRENT SESSION`、`MATERIALS / 02`、`SOURCE 0n`）全部撤下，改为中文小徽章＋彩色圆点；分隔线基本移除，卡片改白底＋柔和投影分组；灰脚注只保留必要一条。
- 当前不引入外部字体、插画或第三方导航框架。图标由 Compose Canvas 绘制。

## 信息架构与常驻 Dock

```text
                    顶部品牌栏（白底）
                            │
                  ┌─────────┴─────────┐
                  │         │         │
                决策       材料       会话
                  │         │         │
             首页 Fixture  选图入口   当前会话
                  │         粘贴入口   读屏预留
             确认点详情     分享说明   新建会话预留
                  │                    开发期样例切换
             原文高亮
                  │
           底部 Dock 三按钮常驻
```

- Dock `DECISIONS/MATERIALS/SESSION` 是 **前端本地导航**，不是 D 协议里的新状态值。
- 用户从详情/原文切换到“材料”或“会话”时退出子页面；重新选择“决策”返回首页。
- Android 系统返回：详情→首页、原文→详情；在材料/会话页返回决策首页。
- **Dock 底层深松绿 `#143128`（v0.4，原纯黑）**，外轮廓是悬浮的圆角长条。上层是一枚独立的透明椭球形光学镜片，不使用整片灰色渐变：中心仅以约 4.5%～16% 白色叠层保持透底，外围按不同方向设置双层 Fresnel 亮边、左上局部径向镜面光斑、弯曲高光和右下暗部反光，模拟透镜厚度；未选中项显示半透明薄荷文字和图标。
- 支持两种交互：**点击任一选项**直接弹性滑至该栏，触下镜片轻压缩后回弹；**按住 Dock 左右拖动**，镜片实时跟随指尖，纵向微压、横向拉伸，表面光斑随手指位置移动、领先方向的曲面反光产生偏移，松手自动吸附到距离最近的栏目（含越界夹紧）。经过栏目时图标与文字有约 5.5% 的轻微透镜放大，避免过度扭曲。滑块位置不作为业务状态，仅是 A 的界面导航。
- Dock 的外壳高度由 **70dp 缩至 56dp**，滑块可触摸高度 **48dp**，上下边距从 7/10dp 缩至 3/4dp（底部额外保留 Android 手势导航安全区）；不因变窄而牺牲基本触摸目标。
- 默认矩形触摸涟漪已关闭，以玻璃滑块作为反馈；仍保留 `Role.Tab` / `selectable` 可访问语义。滑动位置由图形层负责，`drawWithCache` 缓存静态镜片绘制，手势期间只绘制局部动态反射，不使用实时高斯模糊，也不持续运行动画。
- **光学能力边界**：本版是跨 API29～36 的 Compose 光学模拟，不是 Apple 原生 Liquid Glass，暂不对底层画面做逐像素真实折射。因为轨道为均匀纯黑背景，真实折射也缺乏可见纹理；重点通过镜片 Fresnel 边缘、动态光照、轻微字形放大和物理反馈体现材质。若后续明确需要真实实时折射，可在 API33+ 另加 AGSL 高级路径并保留 API29 降级，但必须经过帧率验收。
- 页面纵向内容可滚动，Dock 不随页面滚动。布局适配 Pixel 7 / Android 15 的状态栏和底部手势区域。

## 当前三个主模块（均已接入）

1. **决策**（`ui/HomeScreen.kt`）：`getSessionSummary` 四态、松绿渐变数量英雄卡（右上角柔光光晕）、D 返回顺序下的白卡确认点列表（序号圆点＋severity/risk 彩色徽章＋左侧绿色引用的问法）、显示/复制可发送问法；`>10` 项时默认前三条并支持展开。
2. **材料**（`entry/MaterialInputSection.kt`）：松绿渐变选图卡、白卡粘贴入口、浅米分享说明卡；选择/粘贴/分享最后只调用 `EngineApi.submitMaterials(sessionId, uris)`。未接 D 时显示真实错误（陶土色徽章），不生成模拟 jobId。
3. **会话**（`ui/SessionControls.kt`）：松绿渐变当前会话卡、默认关闭的读屏控制位、用户新建会话入口、开发期 READY/EMPTY/ERROR 样例切换（选中项松绿浅底）；正式会话和读屏接口尚未由 D/C 提供，按钮禁用。

### 两个子页面

- **确认点详情**（`ui/PointDetailScreen.kt`）：松绿渐变建议话术卡＋白色“复制这句话”主按钮、最多 3 条出处（编号圆点区分文字/截图材料）；完全显示 D 提供的 `ConfirmPoint`。
- **原文高亮**（`ui/HighlightBox.kt`）：松绿渐变原文引用卡、原图截图、松绿圆角百分比圈注框（14% 透明填充＋2.5dp 描边）；TEXT 无坐标时只显示 quote，不伪造高亮位置。

## 不越界的规则

- `LOADING/EMPTY/ERROR/READY` 是唯一的数据状态；Dock Tab 是纯前端导航枚举。
- A 不排序风险、不生成交易结论、不读 D 的数据库、不调用模型；只消费 D 的 `EngineApi` 四函数。
- 不实现 D/C 尚未交付的新建会话、读屏开关或结果查询接口，避免与已冻结签名冲突。
- `contracts/` 与 `engine/` 保持只读，UI 变化仅修改 `app/`。
- FIXTURE 明确标记 DEMO，绝不将内存样例说成真实校验结果。

## 流畅性专项优化（2026-11-11）

- 根因：Mac M4 Pro 上的 Pixel 7 AVD 原先以 `-gpu swiftshader` 启动，导致 CPU 软件 GPU 绘制。现在已把 `~/.android/avd/TaskA_Pixel_7_API35.avd/config.ini` 永久设为 `hw.gpu.enabled = yes`、`hw.gpu.mode = host`；未加 `-gpu` 参数重启验证 Android GLES 识别 **Apple M4 Pro**。
- 虚拟设备资源由原先 **4 vCPU / 2 GB** 调整为 **6 vCPU / 4 GB**（此 Mac 为 14 逻辑核心、24 GB 内存）；已重启确认 Android 报告 6 核约 4GB。GPU 仍由 Apple M4 Pro 加速，显示保持 Pixel 7 原生 1080 × 2400 / 420 dpi。曾短暂试验 720 × 1600，但并未改善滑动，因此已经恢复原生分辨率。
- 可用 `bash app/scripts/start-fast-avd.sh` 启动模拟器，脚本也显式指定 `-gpu host`。已有模拟器运行时不会重复启动。AVD 配置有修改前的备份保存在 Git 忽略的 `emptor/.tooling/`。
- 液态 Dock 点击切换采用 spring 弹性过渡，手指拖动时直接跟手，松开后 spring 吸附到最近栏目；渐变高光使用 `drawWithCache`，位移/形变使用 `graphicsLayer`，无无限重绘或运行时实时模糊。
- `DecisionViewModel` 忽略重复选择已激活的根页面；材料提交放到 `Dispatchers.IO`，避免 D 的未来实现阻塞主线程。
- `HomeScreen` 复用 `LazyListState`，切换 Dock 后保留滚动位置，下一会话重置到顶部；列表按下标渲染，避免反复 `indexOf`。
- `HighlightBox` 在 IO 线程降采样解码图片，使用 16MB LRU 缓存预览；缓存 key 包含图片修改时间/长度以避免路径复用后显示旧内容。
- 帧数据来自模拟器 `dumpsys gfxinfo`：软件 GPU 下 Dock 中位帧 300ms、超时 100%；硬件 GPU 后 Dock 中位帧 17–18ms、不同热机样本超时约 0.38%–5.73%。
- **持续滑动实测**（6 次往返，调试版）：Emptor 决策首页在 4 核 / 2GB 时 48.57% 超时，中位 53ms；6 核 / 4GB 后 2.43% 超时，中位 17ms。Android 自带设置页由 38.00% 降至 0.35%，说明瓶颈主要在 AVD CPU/内存资源，而不只是 Compose。
- **说明**：这是模拟器上的不同阶段、合成 ADB 输入和有限样本，包含冷热启动、系统调度等影响；不能视为严格的 A/B 基准，也不能承诺所有 Android 真机都达到相同帧率。
- **v0.3 复测说明**：更换光学镜片后，Mac 曾出现明显的后台系统负载（`corespotlightd`、`duetexpertd` 与 `WindowServer` 同时活跃）。该时段 Emptor 热机切换超时帧约 55%，Android 系统设置页滚动也约 43%，不能据此把卡顿全部归因于镜片；需在系统负载正常时再次作可比较的帧测试。为降低成本，v0.3 只用小面积 `drawWithCache`、`graphicsLayer` 和短时 spring，不执行逐像素 RenderEffect/AGSL 实时折射。

## 本机测试

```bash
cd "/Users/hans/Desktop/软件创新大赛/emptor"
source app/scripts/android-env.sh
./.tooling/gradle-8.13/bin/gradle -p app/.local-debug \
  :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
bash app/scripts/install-run-avd.sh
python3 tools/check_contracts.py
```

模拟器实测：三栏切换、详情、截图高亮、底部 Dock、四态 Fixture 切换。调试版仍走 `app/.local-debug`，D 的正式四模块 Gradle 项目未初始化。
