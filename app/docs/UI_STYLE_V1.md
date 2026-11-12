# Emptor A · UI 主题 v0.4.3（纸墨与松绿 · 纯白页面＋松绿渐变 Hero＋Liquid Glass Dock）

> 2026-11-11 第一版；2026-11-12 按用户反馈「界面太乱，要高级 ins 感，适当丰富色彩」升级为 v0.4。
> **此文件只约束 A 的视觉和导航**；不会改 `EngineApi` 或队员 B/C/D 的数据协议。未来品牌字体、插画和动效可按设计要求迭代。

## 全局视觉 Token

| 属性 | 当前值 | Kotlin 来源 |
|---|---|---|
| 页面背景 | **纯白 `#FFFFFF`**（用户指定，v0.4.3）；卡片层次全部由描边＋投影承担 | `ui/theme/EmptorTheme.kt` · `Mono.Paper` |
| 主文案 | 暖墨色 `#201D19` | `Mono.Black` |
| 主色 / 主按钮 / 选中态 | 深松绿 `#20503F` | `Mono.Pine` |
| Hero 渐变 | `#2A5A48 → #122E26` | `Mono.HeroTop / HeroBottom` |
| 深色区域辅助文字 | 薄荷绿 `#C7DBD0` | `Mono.Mint` |
| 次要文字 | 暖灰 `#8C857A` | `Mono.Muted` |
| 细描边 | 浅米灰边 `#E9E7E1` | `Mono.Border` |
| 次要表面 | 极浅米灰 `#F3F1EC` | `Mono.Subtle` |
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
- **Dock 是「真·背景模糊」的液态玻璃（v0.4.1 重做）**，不再是「不透明底 + 渐变假装玻璃」。链路分三步：① 内容树把 Dock 身后那一屏真实像素录进 `GraphicsLayer`（`Modifier.captureBackdrop`）；② Dock 把该切片按 root 坐标平移对齐后重绘进自己的离屏图层，并挂 `RenderEffect.createBlurEffect` 高斯模糊（`Modifier.liquidGlassPane`）；③ Dock 在玻璃之上再画磨砂罩色、玻璃边缘与选中按钮。**因此页面滚动、切页时透过玻璃看到的画面会跟着真实变化**，不是静态贴图。外壳与按钮都是圆角矩形（v0.4.2，用户指定），不是两端全圆的胶囊。
- 视觉分层（自下而上）：真实模糊背景 → 暖白磨砂罩色（`Mono.White` 34%→48% 叠一丝松绿）+ 顶部扫光 + 外描边 + 内圈厚度 → 选中项的**纯白圆角矩形按钮**（纯色：暖墨偏移投影 → 纯白实体，不加描边不加渐变，用户指定「纯白、不要别的颜色」）→ 图标与文字。选中项图标文字用暖墨 `#201D19`（黑白纸墨，不用彩色），未选中项 `Mono.BlackSoft` 62%。
- 支持两种交互：**点击任一选项**直接弹性滑至该栏，触下按钮轻压缩后回弹；**按住 Dock 左右拖动**，按钮实时跟随指尖，拖动方向拉长 9%、纵向压扁 5%（围绕自身中心缩放），松手自动吸附到距离最近的栏目（含越界夹紧）。**选中项是纯白圆角矩形按钮（用户指定，v0.4.2）**：只有白色实体 + 暖墨偏移投影（画在磨砂罩色之上、按钮之下——罩色会稀释投影，画在罩色下等于没画），按钮不加描边不加渐变、不用任何彩色；按钮内图标文字用暖墨实色。**选中时图标本身换形**：未选中是细线描边款，选中换成实心填充款（房子实心+白门抠空 / 卡片实心+白加号 / 实心头像），形状+深浅双重区分状态。经过栏目时图标与文字有约 6% 的轻微透镜放大。按钮位置不作为业务状态，仅是 A 的界面导航。
- Dock 外壳高度 **58dp**，左右内缩 18dp，上下边距 3/4dp（底部额外保留 Android 手势导航安全区），不因变窄而牺牲基本触摸目标。
- 默认矩形触摸涟漪已关闭，以玻璃镜片作为反馈；仍保留 `Role.Tab` / `selectable` 可访问语义。**拖动手势必须挂在 tab 的父 `Row` 上，不能另起一个铺满 Dock 的兄弟手势层**——兄弟层是最上层命中节点，会把轻点整个吞掉（实测三个 tab 全部点不动）。
- **版本分层（minSdk 29）**：API 31+ 走上述真实模糊；API < 31 没有 `RenderEffect`，玻璃片退化为纯磨砂罩色，不崩、不丢交互。
- **为什么不做 AGSL 边缘折射（试过，已撤）**：`RenderEffect.createRuntimeShaderEffect(shader, "backdrop")` 的 `backdrop` 输入拿不到本节点里用 `drawLayer()` 画出的嵌套图层——实测该输入的 alpha 恒接近 0，玻璃采样到透明像素，整条 Dock 变成近黑暗块（`mix(black, #143128, .42)` 正好等于实测值）。模糊路径不受此影响，能正确读到背景切片，故折射感改由绘制层的高光与边缘表达。
- 页面纵向内容可滚动，Dock 不随页面滚动；内容一直铺到屏幕底部、从 Dock 下面穿过，玻璃才有东西可折射。布局适配 Pixel 7 / Android 15 的状态栏和底部手势区域。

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
- 液态 Dock 点击切换采用 spring 弹性过渡，手指拖动时直接跟手，松开后 spring 吸附到最近栏目；玻璃高光使用 `drawWithCache`，位移/形变使用 `graphicsLayer`；背景模糊由 `RenderEffect` 交给 GPU 一次完成，不是逐帧 AGSL 折射。
- **背景录制节流与边界回弹（v0.4.3，2026-11-12）**：内容树每帧录一次全屏 `GraphicsLayer` 是 Dock 最大开销，不加控制时惯性滚动和**边界回弹动画**会因此一卡一卡。现规则：① `captureBackdrop` 内做 **80ms 最小录制间隔**节流（玻璃只有 58dp 高且压着高斯模糊，肉眼看不出切片晚了 80ms）；② 静止判定不用「每帧 cancel+launch delay 协程」（回弹期几十次/秒的协程分配本身就是卡顿源），改为**一个常驻轮询**（24ms 比对最后一次滚动时间戳），静止 **320ms**（盖过 200–400ms 的回弹动画）才恢复录制。修复后回弹段实测帧间隔 p50=p90=p99=max=16ms；停下后玻璃恢复实时跟随（同点最大差 192）。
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
