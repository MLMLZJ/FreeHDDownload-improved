# P1：拆出 DownloadPlanner（下载计划可离线验证）

**目标**：把「选哪些条目 / 文件怎么命名 / 多P怎么分文件 / 哪些条目需要先取流」
从 `DesktopDownload`（执行器）里独立出来，变成一个纯逻辑、无 I/O 的计划器。
这样下载计划可以 **dry-run**，不需要真的联网下载。

## 改动前 → 改动后

| | 改前 | 改后 |
|---|---|---|
| 选取规则 | 散在 `saveDetailed` 的循环里 | `DownloadPlanner.selection(...)` |
| 命名规则 | 内联在循环里拼接 | `DownloadPlanner.gallery / videos` |
| 安全文件名 | `DesktopDownload.safeName` | `DownloadPlanner.safeName`（旧方法委托） |
| 能否预知文件列表 | 不能 | 能：`planner.gallery/videos` 直接给出 `Item{index,label,name,needsLoad}` |
| 测试 | 只能真实下载后看结果 | `PlannerTest` 24 项，纯内存 |

## 新增

- `DownloadPlanner.java`：
  - `selection(int[] selected, int size)` — 空选 = 全部；越界忽略
  - `gallery(info, indexes)` — 产出 `Item`，命名 `标题_序号` / `标题_序号_motion` / `标题_P2_3`
  - `videos(info, indexes)` — 命名 `标题` / `标题_P4`，并标记 `needsLoad`
  - `safeName(...)` — Windows 保留名、非法字符、尾随点、长度截断

`DesktopDownload` 现在只负责：准备目录 → 按计划逐一传输 → 合并 → 校验 → 落盘 → 记录。
`DesktopApp.selection` 与 `DesktopDownload.safeName` 都改为委托，行为不变。

## 新增测试：`PlannerTest`（24 项）

- 选取：空选全部、单选、越界回退、有效+越界混合
- 图集命名：`Gallery_1`、`Gallery_2_motion`、分组 `Series_P2_3_motion`
- 视频命名：`Clip`（单P）、`Series_P4`（多P）、`needsLoad` 标记
- 文件名安全：`CON → _CON`、非法字符替换、空白回落、尾随点、超长截断

## 验证

| 项 | 结果 |
|---|---|
| PlannerTest + 其余全部测试（Core/Part/Orchestration/Platform/Transfer/Log/History/Selection） | 通过 |
| DesktopUiTest | 通过 |
| 真实端到端：BV17x411w7KC 选 P4/P9 | 只下这两个分P |
| **实际产出文件名 vs 计划预测** | 一致：`…_P4.mp4`、`…_P9.mp4`；图集 `_1/_2/_3.webp` |
| 打包后 PlannerTest / DesktopUiTest | 通过 |
| 补丁应用到原始源码后编译 | 通过 |
| 打包 EXE 启动 | 正常 |

## 下一步（P2）

抽出共享 Controller，让 Windows 与 Android 复用同一套「输入→解析→选择→下载」交互逻辑，
UI 只做状态渲染。目前两端各写各的，行为已经出现差异（安卓未实现多P选择）。
