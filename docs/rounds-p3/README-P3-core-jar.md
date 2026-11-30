# P3：共享核心打成独立 core.jar（构建层面的边界强制）

**目标**：把 17 个共享类打成 `core.jar`，让 **编译器本身** 阻止平台逻辑和 Android 代码
再次长回 UI 层。这是防止架构腐化的约束，不是一次性重构。

## 边界如何被强制

| 目标 | 编译时能看到什么 | 后果 |
|---|---|---|
| 共享核心（`core/build.ps1`） | 只有 `json.jar` | 核心一旦 `import android.*` / `javax.swing.*` 立刻编译失败 |
| Windows 桌面 | `core.jar` + 第三方 jar，**不含核心源码** | 无法把平台分支写进 UI，也无法引用 Android 类 |
| Android | `core.jar` + `android.jar` + 5 个安卓专属类 | 只能通过核心的公开 API 工作 |

实测：在桌面端代码里加 `import android.widget.ListView;` → 编译报错（已复现）。

## 结构

```
src/cn/dousave/app/     共享核心 17 类  ──► core/build.ps1 ──► build/core/core.jar
  (ShareLink, VideoInfo, HttpClient, ..., DownloadPlan)
src/cn/dousave/app/     安卓专属 5 类（MainActivity, DownloadService, GalleryItem, MediaMux, BiliLoginActivity）
desktop/src/            Windows UI（编译时只依赖 core.jar）
```

打包后的 `app/` 目录同时包含 `core.jar` 与 `free-hd-download.jar`（后者只含 `cn/dousave/desktop`），
`FreeHDDownload.cfg` 自动把 `core.jar` 加入 classpath。

## 验证

| 项 | 结果 |
|---|---|
| `core/build.ps1` 真实运行 → core.jar | 通过 |
| 桌面端只对 core.jar 编译 | 通过；产物只有 `cn/dousave/desktop` |
| 边界守护：UI 引入 `android.*` | **编译失败（符合预期）** |
| 安卓：aapt2 → javac（core.jar + 安卓专属）→ d8 | 通过，生成 classes.dex |
| `tests/run.ps1` 改为先建 core.jar 再编译测试 | 运行通过，CoreTest 全绿 |
| 打包后的 `app/`：free-hd-download.jar 含 0 个核心类、core.jar 含 37 个 | 正确拆分 |
| 拆分后 PlannerTest / DesktopUiTest | 通过 |
| 打包 EXE 启动 | 正常 |
| 原始源码应用全部补丁 → core 构建 + 桌面编译 + 安卓 aapt2/javac/d8 | 均通过 |

## 已知限制

- 安卓依旧只验证到编译与 dex，未在真机/模拟器运行。
- `core/build.ps1` 依赖 `.tools/desktop/lib/json.jar`（由 `desktop/build.ps1` 首次下载）。
- 桌面端的 `DownloadPlanner` / `HistoryStore` 保留在 `desktop/`，因为它们依赖桌面文件名规则；
  若将来 Android 也要复用，再把它们迁入核心。

## 下一步（P4，架构建议的最后一层）

把平台适配做成可独立更新的单元（签名算法、平台端点、解析规则带版本号），
降低“平台改接口即整体失效”的风险。这一步涉及运行时加载策略，改动面较大，需要先确定
分发方式（随包更新 / 远程配置）再动手。
