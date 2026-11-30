# 安装与使用（Windows）

## 一、下载

从本仓库的 [Releases](../../releases/latest) 页面下载：

| 文件 | 说明 |
|---|---|
| `FreeHDDownload-1.2.4-windows-x64-p4.zip` | Windows 10/11 x64 便携版（含 Java 运行环境，免安装 Java） |
| `SHA256SUMS.txt` | 校验和，下载后可自行核对 |

> 这是本仓库源码自行构建的版本，**未签名**，首次运行可能提示“未知发布者”或 SmartScreen。
> 请核对 SHA256 后再运行；不需要关闭系统防护。

## 二、安装

### 方式 A：便携运行（最简单）

1. 把 ZIP **完整解压**到任意目录（不要直接在压缩包里双击运行）
2. 进入解压出的 `FreeHDDownload` 文件夹
3. 双击 `FreeHDDownload.exe`

⚠️ 必须保留 `FreeHDDownload.exe` 旁边的 `app` 和 `runtime` 两个文件夹，否则启动失败。

### 方式 B：安装到用户目录（推荐，避免解压目录权限问题）

在解压目录里打开 PowerShell，运行：

```powershell
.\Install-FreeHDDownload.ps1
```

它会复制到 `%LOCALAPPDATA%\Programs\FreeHDDownload` 并在桌面创建快捷方式。

## 三、使用

1. 粘贴抖音 / 小红书 / B站分享链接（或抖音口令），会自动解析
2. **图片多选**：解析后勾选要保存的图片或实况，不选 = 全部保存
3. **B站多P**：多P视频会列出全部分P，可任选其一或若干
4. 选择保存目录 → 点“保存视频”或“保存图片”

文件命名示例：`标题_P4.mp4`（多P）、`标题_P2_3.jpg`（分P的图集）。

## 四、校验文件完整性

PowerShell：

```powershell
Get-FileHash .\FreeHDDownload-1.2.4-windows-x64-p4.zip -Algorithm SHA256
```

应与 Release 页面给出的值一致：
`eb221362f5800a3c56ba331e1c06f4b76e37d1d9056ca500e9b300bb07bf7c2f`

## 五、常见问题

- **打不开 / 一闪而过**：确认 `app`、`runtime` 文件夹与 exe 在同一目录
- **提示无权限写文件**：改用方式 B 安装
- **SmartScreen 拦截**：点“更多信息”→“仍要运行”，或自行核对 SHA256
- **B站只有 360P/480P**：点界面上的“B站登录”，手机扫码登录后可获取账号可用画质
- **下载记录**：`%LOCALAPPDATA%\FreeHDDownload\history.json`；清空记录不会删除已下载文件

## 六、说明

- 本程序仅用于保存你有权保存的公开内容；请遵守平台协议与相关法律
- 不绕过付费、会员、DRM 或私密访问限制
- 本版本基于 [zw0927/Free-High-definition-download](https://github.com/zw0927/Free-High-definition-download)
  修改，保留其 Apache-2.0 许可证与致谢
