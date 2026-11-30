# Free HD Download — 第三轮：验证驱动的修复

本轮不是加功能，而是**用测试把上一轮没覆盖到的地方兜住**，并修掉测试暴露出的真实 bug。

## 本轮发现并修复的真实 bug

**1. 多P链接在解析时会自动请求 P1（懒加载被破坏）**
`DefaultComboBoxModel` 添加第一个元素时会触发一次 ActionEvent 并选中 index 0（已用最小复现确认）。
上一轮的监听器因此每次解析多P都会偷偷拉一次 P1 的 playurl——正好抵消了懒加载的收益。
→ 新增 `fillingQuality` 标志，填充期间忽略选择事件。

**2. 「选中分P后解析画质」从不生效**
上一轮的守卫条件写成 `variant.needsLoad()`（此时必然为 true），导致加载结果被自己丢弃：
下拉框永远停留在「P4 · 标题 · 待解析」，状态栏卡在「正在解析P4…」。
→ 改为 `!variant.needsLoad()`（仅当已被别处填充时才丢弃），并加了 stale-request 序号。
**保存路径不受此 bug 影响**，只影响保存前的画质预览。

> 两个 bug 都是先写出复现、再修、再回归验证，不是靠“看代码觉得对”。

## 架构层面的三处改进

**3. `VideoResolver` 可注入传输层，编排逻辑首次拥有离线测试**
新增 `VideoResolver.Transport` 接口 + `HttpClientTransport` 生产实现。
`OrchestrationTest` 用假 transport 断言：
- 解析多P时 **playurl 请求数 = 0**、view 请求数 = 1
- 加载某个分P时 **恰好 1 次请求**，且 cid 正确
- 非分P变体、越界 `?p=9` 在发请求前就被拒绝
- 单P链接仍保留原有的“解析时即取流”行为

**4. 重试对用户可见**
`MediaTransfer.Listener` 新增默认 `retry(...)` 钩子；状态栏显示
`网络波动，0.7 秒后重试（1/3）：…`，不再是“卡住不动”。

**5. 结构化下载日志**
每次尝试写一行 JSONL 到 `%LOCALAPPDATA%\FreeHDDownload\downloads.jsonl`：
`{"t":"…","event":"saved|failed-transient|failed-permanent|cancelled","part":"P4","detail":"…"}`
日志失败永远不会影响下载（吞掉异常）。

## 测试清单（全部通过）

| 测试 | 覆盖 |
|---|---|
| CoreTest | 原有全部解析回归 |
| PartTest | 多P合并/排序/分组 |
| **OrchestrationTest（新）** | 请求次数、按需加载、越界拒绝、单P行为 |
| TransferTest | 重试+退避回调、Range 续传、416、多源切换、取消 |
| **LogTest（新）** | JSONL 写入、事件类型、未配置时跳过 |
| HistoryTest | 去重、上限、重开、损坏文件 |
| SelectionTest | 只处理选中项 |
| DesktopUiTest | 真实链接解析、清空重置 |

> 另修复构建脚本缺口：`desktop/build.ps1` 与 `tests/run.ps1` 的源文件清单补齐新类
> `HttpClientTransport`（否则按脚本编译会报“找不到符号”）。两份清单均已单独编译验证通过。

真实网络端到端：BV17x411w7KC 选 P4/P9 → 只下载这两个分P（含音视频轨）；
多P交互实测：解析后 P1 仍为 `needsLoad=true`，手动选 P4 后才拉取并显示真实画质。

## 仍未做（持续改进）

- 错误文案仍是字符串，未做多层异常体系（`TransferException` 已覆盖传输层）
- `DesktopApp` 仍是较大的 GUI 类（已抽出 `HistoryStore`）
- 无 UI 级 e2e 自动化（目前用截图 + 反射断言）

## 交付物

- `FreeHDDownload-1.2.4-windows-x64-optimized.zip`（解压即用）
- `patches/`：9 个补丁（6 修改 + 3 新增），`-p1` 应用；`patches/tests/` 为新增测试源码
- 主 jar SHA256：`8523F04146EB47391D80D6A1C847335586DF76730DFACA6C26C9BD8943173956`
