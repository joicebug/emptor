# A 端本机迁移记录（已统一到 emptor）

现在**所有 A 的正式前端代码、本地临时构建、开发脚本和项目 JDK17 均位于 `emptor/` 内**。以前独立的 Android 原型代码已经合入 `app/src/main/kotlin/com/emptor/app/`，不再作为另一套 Android 项目维护。

- Android 包名：`com.emptor.app`
- 源码：`app/src/main/kotlin/com/emptor/app/`
- 数据 API：D 定义的 `engine/src/main/kotlin/com/emptor/engine/api/EngineApi.kt`（A 只读）
- 当前团队 Fixture：`contracts/fixtures/used-camera/`（A 使用复制的图像和内存 Fixture）
- 本机 JDK/Gradle：`.tooling/`（只存本机工具，Git 忽略）
- 临时 A 单独构建：`app/.local-debug/`（Git 忽略，D 初始化四模块后废弃）
- 编译、安装脚本：`app/scripts/`
- A 开发说明与接口检查：`app/docs/README.md`

团队仓库仍保持四块边界：A 只修改 `app/`；不更改 D 的 `engine/`、`contracts/` 和 C/B 的 `collect/`、`prompts/`。当前 A 变更在本地 `feat/a-consolidate-android` 分支，未推送。

执行 `bash app/scripts/check-env.sh` 检查本机配置；`bash app/scripts/install-run-avd.sh` 重新编译并运行模拟器。原始协议和团队模块划分由仓库 `docs/plan/`、`contracts/` 唯一维护，不创建第二份契约。
