# 听瀑 · Tingpu Live Wallpaper

专为 **OPPO Find X8 Ultra**（1440 × 3168，5∶11）打造的水墨剑客动态景深壁纸。支持倾斜/转屏实时视差、无缝循环播放、桌面翻页联动，以及**应用内通过 GitHub Releases 一键检查与覆盖更新**。

- **最新版本下载**：前往 [Releases 页面](https://github.com/dumike/tingpu-wallpaper/releases/latest) 下载 `Tingpu.apk`（动态壁纸安装包）、`01_FindX8Ultra_景深循环_6s.mp4`（相册直用视频）或 `听瀑-FindX8Ultra.zip`（完整成品与工程包）。
- **完整中文说明**：查看 [听瀑-使用与制作指南.md](听瀑-使用与制作指南.md)。

## 效果与实测

- **四层窗口视差**　顶部与左侧淡墨远山、左瀑和左下远谷细瀑固定。小亭与右上高崖、主瀑一起移动，大阁楼带着右松和右下小瀑移动，剑客与前景黑崖最快。[实测数据](制作文件/视差实测.json)中，三层分别单侧横移 **1.60%**、**3.25%**、**4.85%** 屏宽，纵移 **0.80%**、**1.50%**、**2.25%** 屏高。查看[小亭与主瀑](制作文件/孤峰遮挡自检.jpg)和[山楼与右下小瀑](制作文件/中景遮挡自检.jpg)的极限遮挡对照。
- **全姿态传感器响应**：优先使用 `TYPE_GAME_ROTATION_VECTOR`，竖握手机左右转屏（yaw）、滚转（roll）与俯仰（pitch）均有明显响应，静置数秒自动回中防死锁；预览页支持 **0–100% 强度调节**与**拖动试看**。
- **应用内 GitHub 更新**：固定本地签名发布；内置 `Updater` 检查 `dumike/tingpu-wallpaper` 最新 Release，下载后校验 **HTTPS 来源 + SHA-256 摘要 + 包名与签名证书一致性**，通过私有只读 `UpdateProvider` 拉起系统安装器无缝覆盖升级。

| 01 景深视频四向极限 | APK 竖直转屏与自动回中 |
|---|---|
| ![01 四向自检](制作文件/01_四向自检.jpg) | ![APK 转屏自检](制作文件/APK_转屏自检.jpg) |

## 安装与后续更新

1. 从 [Latest Release](https://github.com/dumike/tingpu-wallpaper/releases/latest) 下载 `Tingpu.apk` 传到手机安装（若此前装过非固定签名的早期测试包，需先切换系统壁纸并卸载旧版）。
2. 打开「听瀑」，可先拖动画面或转动手机调节满意的视差强度，再点「预览并设置壁纸」。
3. **后续更新**：点击应用右上角 `v2.4.0 · 检查更新`（打开时也会静默检测，有新版本自动高亮提示），点击「下载并安装」即可原地覆盖更新，无需卸载重装。

## 权限说明

- `android.permission.INTERNET`：仅用于访问 GitHub Releases 检查和下载更新包。
- `android.permission.REQUEST_INSTALL_PACKAGES`：仅用于在你确认更新后拉起系统安装器安装已验签的新版 APK。
- 不申请相册、存储、定位、麦克风、通讯录或无障碍等任何多余权限。

## 开发者构建与发版

- **本地编译 APK**（需 JDK 17、Android SDK Platform 36、Build Tools 35.0.0 与已生成的 `成品/02_FindX8Ultra_定机位循环_3s.mp4`）：
  ```powershell
  & ".\制作文件\Android\build.ps1" -Sdk "C:\dev\android-sdk"
  ```
  脚本默认读取本机仓库外的持久化签名密钥（`~/.tingpu-release/tingpu-release.p12`），绝不将私钥入库；其他环境若无该密钥会自动退回一次性测试签名。
- **一键发布新版本到 GitHub Release**：
  ```powershell
  & ".\制作文件\Android\release.ps1" -Version "2.2.0" -VersionCode 4 -Notes "更新说明"
  ```
