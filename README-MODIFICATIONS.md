# 本仓库相对上游的改动

本仓库是 [zw0927/Free-High-definition-download](https://github.com/zw0927/Free-High-definition-download)
的**派生版本**，在上游 1.2.4 源码基础上做了两阶段工作：

1. **功能**：图集 / B站分P 的选择下载
2. **架构**：平台插件化、下载计划、共享 UI 逻辑、core.jar 边界、版本化适配 profile

原作者、许可证与第三方声明均完整保留（`LICENSE`、`NOTICE`、`THIRD_PARTY_NOTICES.txt`）。
本仓库未声称对上游拥有著作权；所有改动仅供学习与交流。

---

## 一、功能改动：选择性下载

- 解析后可用列表**多选**要保存的图片 / 实况，不选 = 全部
- B站多P链接解析出全部分P，可任选其一或若干下载
- 文件命名：`标题_P4.mp4`、`标题_P2_3.jpg`，不同分P同号图片不互相覆盖

## 二、架构改动（五个阶段）

| 阶段 | 内容 | 文档 |
|---|---|---|
| P0 | 平台插件化：`VideoResolver` 拆成 `Platform` + 抖音/小红书/B站 三个实现 | `docs/rounds-p0/` |
| P1 | 下载计划：`DownloadPlanner` 把选择与命名从执行器中分离，可离线验证 | `docs/rounds-p1/` |
| P2 | 共享选择/文案 `DownloadPlan`；**安卓端补上多P选择** | `docs/rounds-p2/` |
| P3 | 共享核心打成 `core.jar`，编译器强制边界（UI 无法引用 Android 类） | `docs/rounds-p3/` |
| P4 | 版本化平台适配 `PlatformProfile`，失败信息带版本号，**随包更新** | `docs/rounds-p4/` |

每条都附有 `patches/`（可 `-p1` 应用）与测试源码。

## 三、目录说明

```
src/            共享核心 + Android 端
desktop/        Windows UI
core/           共享核心的独立构建脚本（产出 core.jar）
tests/          离线测试
docs/rounds-*/  每轮改动的 README、补丁与截图
release/        自构建的 Windows 便携包（见下）
```

## 四、构建

与上游一致：

```powershell
# Windows（会先构建 core.jar，再编译 UI）
.\desktop\build.ps1        # 需要先运行 desktop\setup.ps1 下载 JDK
# Android
.\build.ps1
```

依赖从 Maven Central 下载，`desktop/build.ps1` 会校验每个 jar 的 SHA1。

## 五、release/ 中的二进制

`release/FreeHDDownload-1.2.4-windows-x64-p4.zip` 是**本仓库源码自行构建**的 Windows 便携包，
未签名，可能触发 SmartScreen。它不包含上游作者的任何二进制文件。

## 六、已知限制

- Android 端改动只验证到编译、资源链接与 dex 生成，**未在真机/模拟器运行**。
- 未生成签名 APK（需要自行配置 keystore）。
- 平台接口随时可能变更；`PlatformProfile` 的版本号用于定位失效的适配。
