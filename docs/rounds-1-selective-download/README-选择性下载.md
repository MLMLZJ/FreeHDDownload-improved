# Free HD Download 1.2.4 — 选择性下载改动

在 1.2.4 原版基础上增加：解析后可勾选只保存「某几张图片」或「某几个视频」。

## 使用
1. 粘贴链接，自动解析。
2. 在「选择图片（不选则全部保存）」列表里按住 Ctrl 点选 / Shift 连选；不选 = 全部保存。
3. 视频下拉框：单P视频仍是画质选项；B站多P视频会列出 `P1 · 1080P`、`P2 · 720P`……，选择要下载的那一个分P。
4. 点「保存视频」或「保存图片」。

## 行为变化
- 图集：只请求被勾选的条目，状态栏显示 `正在下载图集 2 / 3`；失败提示带序号（多P时为 `P2 第 3 项图片：…`）。
- B站多P：一次解析会逐个分P调用 playurl，合并成一个按 P 排序的列表；单个分P不可用不会影响其他分P。
- 文件命名：单P/普通视频不变；多P保存为 `标题_P4.mp4`，多P图集为 `标题_P2_3.jpg`，保证不同分P的同号图片不互相覆盖。
- 单P视频若不选任何图片项，仍走原来的「封面」逻辑，命名与之前一致。

## 兼容性
- 原 `DesktopDownload.save/saveDetailed` 签名保留（`saveDetailed` 的 null 选择 = 全部），Android 端和旧测试无需修改。
- 新增 `saveVideos` / `saveImages` / `DesktopApp.selection` 供界面使用。

## 验证
- `CoreTest` 全部通过（含真实抖音/B站/小红书解析回归）。
- 新增离线测试：`tests/PartTest.java`（多P合并、排序、分组标签）、`desktop/tests/SelectionTest.java`（只处理选中项、错误提示）。
- 真实网络端到端：B站 10 分P 视频 `BV17x411w7KC` 只保存 P4、P9（均含 video+audio 轨）；抖音图集只保存第 1、3、5 项。
- 截图为改动后实际渲染的界面。

## 构建
与上游 `desktop/build.ps1` 相同流程：
```
javac -encoding UTF-8 --release 17 -cp <deps> -d build\classes <共享8类 + desktop\src>
jar --create --file app\free-hd-download.jar --main-class cn.dousave.desktop.DesktopApp -C build\classes . -C <repo> assets
jlink --add-modules java.desktop,java.prefs,java.logging,jdk.crypto.ec,jdk.charsets --strip-debug --no-header-files --no-man-pages --compress=2 --output runtime
jpackage --type app-image --name FreeHDDownload --app-version 1.2.4 --vendor "Free HD Download contributors" --input <input> --main-jar free-hd-download.jar --main-class cn.dousave.desktop.DesktopApp --runtime-image runtime --dest <out> --java-options -Dfile.encoding=UTF-8
```
主程序 jar（`app/free-hd-download.jar`）SHA256：`8E28B46F3775C7A8EE44B2C3E1C87AD7657AD5DAB6802FA6F3D24A020B780427`

## 注意
- 未签名构建，和原版一样可能触发 SmartScreen。
- 只适用于 Windows 桌面端；Android 端 UI 未改动（共享类保持兼容）。
