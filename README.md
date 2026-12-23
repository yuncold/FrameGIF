<p align="center">
  <img src="artwork/framegif.png" width="96" height="96" alt="FrameGIF 应用图标">
</p>

<h1 align="center">FrameGIF · 帧影 GIF</h1>

<p align="center">在 Android 上把视频做成 GIF，或重新剪辑已有的动图。无广告，无需账号，素材留在本机。</p>

<p align="center">
  <a href="https://github.com/yuncold/FrameGIF/releases/latest"><img alt="最新版本" src="https://img.shields.io/github/v/release/yuncold/FrameGIF?style=flat-square&amp;color=5865a5"></a>
  <a href="https://github.com/yuncold/FrameGIF/actions/workflows/ci.yml"><img alt="Android CI" src="https://github.com/yuncold/FrameGIF/actions/workflows/ci.yml/badge.svg?branch=main"></a>
  <img alt="Android 10 及以上" src="https://img.shields.io/badge/Android-10%2B-278259?style=flat-square">
  <a href="LICENSE"><img alt="GPL-3.0-only" src="https://img.shields.io/badge/license-GPL--3.0--only-645596?style=flat-square"></a>
</p>

<p align="center">
  <strong><a href="https://github.com/yuncold/FrameGIF/releases/latest">下载最新版</a></strong> ·
  <a href="docs/USAGE.md">使用指南</a> ·
  <a href="docs/BUILD.md">构建指南</a> ·
  <a href="https://github.com/yuncold/FrameGIF/issues">反馈问题</a>
</p>

<p align="center">
  <img src="docs/screenshots/home.webp" width="30%" alt="创作首页">
  <img src="docs/screenshots/trim.webp" width="30%" alt="预览原片和截取片段">
  <img src="docs/screenshots/queue.webp" width="30%" alt="转换队列">
</p>

<details>
<summary>查看更多实机截图</summary>

<p align="center">
  <img src="docs/screenshots/playback.webp" width="30%" alt="播放方向、倍速与循环次数" valign="top">
  <img src="docs/screenshots/quality.webp" width="30%" alt="画质、调色与目标体积" valign="top">
  <img src="docs/screenshots/works.webp" width="30%" alt="我的作品" valign="top">
</p>

</details>

## 特性

- **GIF 二次编辑**　从文件选择器导入动图，或在作品预览里点「再次编辑」。视频和 GIF 可以一起编辑，导出会生成新文件。
- **截取与裁剪**　拖动进度条预览原片，点起止时间精确到毫秒。可自由裁剪，也可锁定比例并指定输出尺寸。
- **播放效果**　支持正放、倒放和往返，速度可调至 0.1–8 倍，循环次数由你决定。
- **画质与体积**　提供小体积、均衡、高清三档预设。可按目标体积自动压缩，也可手动调整帧率、色数、调色板和抖动算法。
- **批量制作**　多份素材可以共用一套输出参数，各自保留截取范围与构图。队列支持后台转换、取消和重试。
- **Material Design 3（MD3）**　使用 Jetpack Compose 和 Material 3 Expressive，支持深浅主题、动态取色和跟随系统的过渡动效。
- **本地处理**　导入、预览、编辑和导出都可以离线完成。作品保存在系统相册，原文件保持不变。
- **原位展开动效**　作品磁贴会扩张为详情页，设置中的 FrameGIF 入口会展开为居中关于浮窗；关闭或返回时沿原路径缩回。

## 下载

适用于 Android 10 及以上的 64 位设备。**大多数手机和平板请选择 ARM64**，只安装与你的设备匹配的一份 APK。

| 设备 | 架构 | 安装包 |
| --- | --- | --- |
| Android 手机、平板和 ARM 模拟器 | `arm64-v8a` | [下载 ARM64 版](https://github.com/yuncold/FrameGIF/releases/download/v1.0.4/FrameGIF-1.0.4-arm64-v8a.apk) |
| x86_64 安卓模拟器和兼容设备 | `x86_64` | [下载 x86_64 版](https://github.com/yuncold/FrameGIF/releases/download/v1.0.4/FrameGIF-1.0.4-x86_64.apk) |

正式签名包由本仓库的 [GitHub Releases](https://github.com/yuncold/FrameGIF/releases) 发布。已有用户可直接覆盖安装。各版本的发布说明和 SHA-256 校验值见对应发布页。

## 快速上手

1. 在「创作」中选择视频或 GIF，可多选。在「截取」中拖动两个手柄，点播放键预览选段。
2. 在「画面」里裁剪、设置宽度，按需调整「播放」和「画质」。第一次可以试试 **3–5 秒、宽 480 像素、12 帧/秒**。
3. 点「导出 GIF」，在「队列」中查看进度。成品保存在 `Pictures/FrameGIF/`，也可以在「作品」中分享。

想让动图更小，建议先缩短片段或降低宽度，再设定目标体积。更多参数和批量同步方法见[使用指南](docs/USAGE.md)。

## 版本信息与离线使用

当前正式版为 **1.0.4**，应用 ID 为 `com.yuncold.framegif`，支持 Android 10 及以上。旧版正式包可直接覆盖更新，应用数据与已导出的作品保持不变。用于体验动画的 `dev.yuncold.framegif` 本地版与正式版相互独立。

「设置」底部的 FrameGIF 入口会从原位置展开为居中浮窗。点击关闭、浮窗外空白或系统返回，都会沿原路径缩回。作品磁贴也会从原位置展开为详情页。应用完全离线，不进行版本检查、不声明网络权限。项目地址交给系统浏览器或设备上关联的应用打开。

## 从源码构建

准备 JDK 17、Android SDK Platform 36 和 Build Tools 35.0.0。项目自带 Gradle 8.13 Wrapper。

```sh
git clone https://github.com/yuncold/FrameGIF.git
cd FrameGIF
./gradlew :app:testReleaseUnitTest :app:assembleDebug
```

Windows 下将 `./gradlew` 换成 `.\gradlew.bat`。也可以在 Android Studio 中打开项目并运行 `app`。

[构建与签名](docs/BUILD.md) · [验收报告](docs/ACCEPTANCE.md) · [GitHub Actions](https://github.com/yuncold/FrameGIF/actions)

## 参与项目

欢迎通过 [Issues](https://github.com/yuncold/FrameGIF/issues) 反馈问题或提出建议。报告预览或导出异常时，请附上设备型号、Android 版本、素材格式和复现步骤。提交 PR 前请运行单元测试和 Lint。

## 许可证

Copyright © 2026 yuncold

FrameGIF 采用 [GNU General Public License v3.0 only](LICENSE)（`GPL-3.0-only`）。应用内可在「设置 → 开源许可 → FrameGIF 项目」查看许可全文。

本项目使用 Kotlin、Jetpack Compose、Material 3 和 [FFmpegKit Min](https://repo.maven.apache.org/maven2/dev/ffmpegkit-maintained/ffmpeg-kit-min/8.1.9/)。第三方组件保留各自的许可，详见[组件声明与重新链接说明](docs/ffmpeg/NOTICE.txt)、[LGPL v3](docs/ffmpeg/LGPL-3.0.txt) 和 [BSD 三条款](docs/ffmpeg/BSD-3-Clause.txt)。
