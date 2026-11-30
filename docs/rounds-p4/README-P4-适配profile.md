# P4：版本化的平台适配 profile（随包更新）

按你的选择，**不做远程加载**。平台易变的适配点（端点、查询参数、客户端版本、CDN 主机）
集中到编译进包的 `PlatformProfile`，带版本号；修复 = 改一处 + 发新版。

## 改了什么

- 新增 `PlatformProfile`（抽象基类 + `Douyin` / `Bilibili` / `Xiaohongshu` 三个实现）
- 三个平台类改为持有 profile，端点/参数/UA/CDN 全部从 profile 取，不再散写字面量
- `Platform` 接口新增 `profile()`
- `VideoInfo.profile` 记录结果由哪版适配产出，如 `抖音-web v1`
- `VideoResolver` 在解析失败时把版本号附在错误信息里：`…（B站-web v1）`
- 每个 profile 都有 `current()` 工厂和显式 `version`

## 为什么这样能降低风险

| 场景 | 以前 | 现在 |
|---|---|---|
| 抖音改了 `version_code` | 在 40 行查询串里找 | 改 `QUERY_TAIL` 一处，profile 版本 +1 |
| B 站换 playurl 参数 | 埋在 `parsePart` | 改 `Bilibili.current().playQueryTail` |
| 某平台开始全失败 | 只知道“解析失败” | 错误里直接写明 `（抖音-web v1）`，能对应到是哪版适配 |
| 想同时验证新旧适配 | 做不到 | 构造平台时传入不同 profile（见 `ProfileTest`） |

## 新增测试：`ProfileTest`

- 结果带正确版本号；profile 字符串稳定可读
- 解析失败信息包含版本号
- **自定义 profile 真的改变端点与画质参数**（不是只改标签）
- 平台报告其注入的 profile

## 验证

| 项 | 结果 |
|---|---|
| ProfileTest + Core/Part/Orchestration/Platform/DownloadPlan | 通过 |
| Planner/Transfer/Log/History/Selection/DesktopUiTest | 通过 |
| 真实解析：抖音视频/图集、小红书、B站单P/多P | 行为不变；`profile=` 正确 |
| 安卓 aapt2 → javac(core.jar) → d8 | 通过 |
| core.jar 含 PlatformProfile；桌面/安卓均只依赖 core.jar 编译 | 通过 |
| 原始源码应用全部补丁 → core 构建 + 桌面 + 安卓编译 | 通过 |
| 打包 EXE 启动 | 正常 |

## 边界与不做的事

- **明确不做远程脚本/字节码加载**：没有网络获取可执行逻辑的入口，安全面不变。
- profile 是编译期常量；“快速自愈”仍然需要发版。这是你选定的取舍。
- 安卓依旧只验证到编译/dex，未上真机。

## 后续可选（未开始）

- 若想进一步减少发版成本，可考虑“签名算法单独成版本化组件 + 规则表外置为数据文件（只含字符串，不含代码）”，
  但仍随包分发；这会比 profile 更复杂，收益也有限。
