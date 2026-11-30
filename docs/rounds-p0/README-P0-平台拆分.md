# P0：平台插件化（Platform 拆分）

**目标**：把 830 行、三个平台逻辑交织的 `VideoResolver` 拆成「调度器 + 三个平台实现」，
每个平台可独立测试、独立修改；不改变任何对外的解析结果。

## 改动前 → 改动后

| | 改前 | 改后 |
|---|---|---|
| 平台逻辑 | 全在 `VideoResolver`（830 行） | `DouyinPlatform` / `XiaohongshuPlatform` / `BilibiliPlatform` |
| 调度 | `if (platform.equals("抖音")) … else if …` | `Platforms.all()` + `Platform.matches(url)` |
| 每调用的状态 | 字段散落 | `ResolveContext{Transport, biliCookie}` 显式传入 |
| 新增平台 | 改巨型类 + 改 if 链 | 新增一个实现类 + 注册 |
| 平台测试 | 只能测静态解析 | 可用假 Transport 驱动整个平台 |

## 新增文件

- `Platform.java` — 接口：`matches / resolve / loadPart`
- `ResolveContext.java` — 传输层 + B 站 Cookie
- `Platforms.java` — 默认注册表（抖音 → 小红书 → B站）
- `DouyinPlatform.java` — 含口令转换、访客注册、a_bogus 签名、分享页兜底
- `XiaohongshuPlatform.java` — 原图/原片/实况源
- `BilibiliPlatform.java` — 多P懒加载 + 按需取流

## 兼容性（关键）

所有既有调用点**零改动**继续工作：

- `new VideoResolver(cookie).resolve(link)`（Android + 桌面）
- `VideoResolver.parseBili / parseXhs / xhsImageSources / parseCommandResponse / objectAfter`
- `VideoResolver.loadBiliPart(...)`（实例与静态两种）
- `VideoResolver.applyBiliParts(...)`
- `ShareLink.extract / parseInput` 原签名保留

`VideoResolver` 现在只是调度器 + 这些兼容静态方法（委托给平台实现），不再含平台业务。

## 新增测试：`PlatformTest`

- 注入自定义平台列表，证明调度用的是注册表而非硬编码 if 链
- 非 URL 输入仍被拒绝
- 域名仿冒（`douyin.com.attacker.example`）不被任何平台认领
- 畸形 URL 不匹配任何平台
- 旧静态方法确实委托到平台实现

## 验证

| 项 | 结果 |
|---|---|
| CoreTest / PartTest / OrchestrationTest / PlatformTest | 全部通过 |
| TransferTest / LogTest / HistoryTest / SelectionTest | 全部通过 |
| DesktopUiTest（真实链接） | 通过 |
| 真实解析：抖音视频 / 抖音图集 / 小红书 / B站单P / B站多P | 结果与拆分前一致 |
| 真实端到端：BV17x411w7KC 选 P4/P9 | 只下这两个分P |
| **补丁应用到原始源码后编译** | **通过** |
| 打包 EXE 启动 | 正常 |

## 已知取舍

- `VideoResolver` 仍保留若干静态兼容方法（如 `parseBili`）。它们只是委托，不含逻辑；
  后续可以把测试和 Android UI 改为直接调用平台类，然后删除这些壳。
- 口令转换服务仍在 `DouyinPlatform.resolveCommand` 内直接 `new HttpClientTransport()`，
  这一点沿用了原实现，下一轮可以改为走 `ResolveContext`。

## 下一步（P1）

拆出 `DownloadPlanner`：把“选哪些 / 怎么命名 / 多P怎么分文件”从 `DesktopDownload` 里独立出来，
让下载计划可以 dry-run 离线验证。
