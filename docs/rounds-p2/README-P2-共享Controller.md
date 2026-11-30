# P2：共享选择与文案 + 安卓多P选择

**目标**：把 Windows 与 Android 各自写死的「选哪些 / 状态文案」收敛到一份共享实现，
并借此修掉一个真实功能差异：**安卓端此前无法选择多P视频**。

## 改了什么

### 1. 新增共享模块 `DownloadPlan`（`src/cn/dousave/app/`）

- `selection(selected[], size)`：空选=全部、忽略越界（两端同一规则）
- `single(index, size)`：单选并夹紧到有效范围
- `counter(position, total)`：`X / total`
- `Wording`：`下载图集 / 下载视频 / 下载音频 / 合并音视频 / 解析分P / 已接收 / 已下载 / 类型`

桌面端 `DesktopDownload` 与 `DesktopApp`、Android 端 `DownloadService` 都改为调用它，
两端文案不再各自漂移。

### 2. 安卓端支持多P / 多画质选择

- 把画质 `Spinner` 换成 `ListView`（`CHOICE_MODE_MULTIPLE`），与桌面端多选语义一致
- 未选任何项 = 全部下载；单P时默认勾选唯一项
- 分P占位在下载前按需 `loadBiliPart` 取流
- `DownloadService` 新增 `groups` 入参：逐个下载每组（含音视频合并与校验），
  单条路径抽为 `saveVideo(...)` 共用

### 3. 桌面端

- 状态文案改走 `DownloadPlan.Wording`
- `selection` / `safeName` 统一委托到共享实现

## 验证

| 项 | 结果 |
|---|---|
| 新增 `DownloadPlanTest`（选择+文案 16 项） | 通过 |
| CoreTest / PartTest / OrchestrationTest / PlatformTest | 通过 |
| PlannerTest / TransferTest / LogTest / HistoryTest / SelectionTest | 通过 |
| DesktopUiTest（真实链接） | 通过 |
| 真实端到端：BV17x411w7KC 选 P4/P9 | 只下这两个，文件名与计划一致 |
| 打包后 PlannerTest / UI | 通过；EXE 启动正常 |
| **安卓端：aapt2 → javac → d8** | **通过，生成 classes.dex** |
| **补丁应用到原始源码** | 桌面端编译通过；安卓端 aapt2/javac/d8 通过 |

## 说明与限制

- 本轮验证使用官方 **Android SDK Platform 35 + Build-Tools 35**（从 Google 仓库下载），
  不是模拟器运行：验证了编译、资源链接与 dex 生成，**未在真机/模拟器上点过界面**。
- 未生成签名 APK（需要项目自带的 keystore 与口令）；如需发行包请运行上游 `build.ps1`。
- 安卓多选 UI 的交互（勾选/取消、长列表滚动）仅通过代码与编译验证，建议真机复核一次。

## 下一步（P3）

把共享核心打成独立 `core.jar`，用构建脚本强制两端只依赖它，防止平台判断再次长回 UI 层。
