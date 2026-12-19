# 构建与签名

## 普通开发环境

1. 解压源码 ZIP，在 Android Studio 中打开内层 `FrameGIF` 目录，目录应直接包含 `settings.gradle` 和 `gradlew`。选择兼容 Android Gradle Plugin 8.11.1 的 Android Studio，将 Gradle JDK 指向 JDK 17。
2. 通过 SDK Manager 准备 Android SDK Platform 36 与 Build Tools 35.0.0。Android Studio 通常会生成指向本机 SDK 的 `local.properties`，命令行也可配置 `ANDROID_HOME`。首次构建需要访问 Gradle、Google Maven 与 Maven Central。项目不依赖系统安装的 FFmpeg 或 NDK。
3. 使用工程自带 Gradle Wrapper 8.13。Windows 用 `gradlew.bat` 替换下文的 `./gradlew`。如果解压工具未保留执行位，可先执行 `chmod +x gradlew`。

```sh
./gradlew :app:testReleaseUnitTest :app:assembleRelease
./gradlew :app:assembleDebug
```

Release 未签名产物位于 `app/build/outputs/apk/release/app-release-unsigned.apk`。调试版在 `app/build/outputs/apk/debug/app-debug.apk`。测试 XML 在 `app/build/test-results/testReleaseUnitTest/`，HTML 报告在 `app/build/reports/tests/testReleaseUnitTest/`。

项目使用 Groovy Gradle DSL，Kotlin 与 Compose 编译插件 2.2.21，JVM 目标 17，Compose UI 1.9.5、Material 3 1.5.0-alpha08，目标 SDK 36、最低 SDK 29。启用 Material 3 Expressive 实验 API，升级依赖后需检查组件和主题兼容性。使用 `./gradlew :app:dependencies --configuration releaseRuntimeClasspath` 可列出实际依赖树。

## 发布签名

在 Android Studio 中选 Build → Generate Signed App Bundle or APK → APK，选择 `app` 与 `release`，使用你自己保管的签名密钥。保持 v2、v3 签名并妥善保存密钥，避免在仓库、共享文件夹、命令历史中存放私钥或密码。交付的已签名 APK 可直接安装，源码 ZIP 不含发布私钥。自签版本的签名若不同，Android 会拒绝覆盖安装。开发时可用独立应用 ID，避免影响原有应用数据。

可通过 Android SDK 的 Build Tools 验证签名和对齐。将命令中的 `app-signed.apk` 替换成实际成品。

```sh
apksigner verify --verbose --print-certs app-signed.apk
apksigner verify --min-sdk-version 24 --verbose --print-certs app-signed.apk
zipalign -c -P 16 4 app-signed.apk
python3 qa/check_apk.py app-signed.apk
```

最后一项需先构建 Release，并配置 `ANDROID_HOME`、JDK 17 和 Python 3.10+。脚本检查 `com.yuncold.framegif` 1.0.0 的清单、签名、权限、版权资源、原生库 ABI、APK ZIP 与 ELF 对齐。自定义包名、版本、权限或支持架构的分支应同步调整检查项。

默认验签以应用声明的最低 API 29 为起点，验证器可直接使用 v3。额外指定 `--min-sdk-version 24` 可同时核对 v2 和 v3 签名。这个参数只调整验证器的检查范围，应用安装仍需 Android 10 或更高版本。

## 媒体验证与复用工具

```sh
python3 qa/check_media.py
python3 artwork/render_icon.py
python3 qa/source_zip.py --check
python3 qa/source_zip.py
```

- 媒体测试用 Python 3.10+、JDK 17、Kotlin 2.x 命令行编译器，以及支持 `libx264`、`libvpx-vp9`、FFV1、MPEG-4、MJPEG、GIF、PNG 和 lavfi 的 FFmpeg 7 或 8。可通过 `JAVA`、`KOTLINC`、`FFMPEG` 分别指定可执行文件路径。只读当前工程生产代码，在 `.cache/qa/media-*/` 生成独立的合成素材、实测动图和 `results.json`。主机测试不连接手机。
- 图标脚本校验 SVG 与 Android 前景路径并重新生成 PNG。源码 ZIP 入口采用允许清单，核验 Gradle Wrapper、压缩包 CRC 和解压字节一致性。`--check` 在内存检查，去掉该选项会在 `dist/` 生成带内容摘要的 `FrameGIF-1.0.0-source-*.zip`，根目录为 `FrameGIF/`。发行私钥、口令、本地 SDK、构建缓存、控制脚本、测试媒体、日志、APK 均不纳入源码 ZIP。

## 本次 Linux ARM64 构建环境记录

在手机 Ubuntu 环境中使用 Bash 与 Python 3.12，所有解压后的工具及依赖均位于项目内。以下目录用于复核本次构建，标准桌面工程只需前述 SDK、JDK 与 Wrapper。便携工具及公共缓存不包含在源码 ZIP 中。

| 工具 | 归档来源或相对位置 | 本项目运行位置 |
| --- | --- | --- |
| Amazon Corretto 17.0.21.1.2 | 官方 ARM64 Linux 归档 `.tools/archives/amazon-corretto-17-aarch64-linux-jdk.tar.gz` | `.tools/jdk17/bin/java` |
| Gradle 8.13 | `../tool/gradle-8.13-bin.zip` | `.tools/gradle-8.13/bin/gradle` |
| Android 平台 36 r2 | `../tool/platform-36_r02.zip` | `.tools/android-sdk/platforms/android-36` |
| Build Tools 35.0.0 | `../tool/build-tools_r35_linux.zip` | `.tools/android-sdk/build-tools/35.0.0`，使用其中的 `lib/apksigner.jar` |
| ARM64 AAPT2、zipalign 35.0.2 | `../tool/35.0.2-android-sdk-tools-static-aarch64.zip` | `.tools/native/build-tools` |
| 合成验证 FFmpeg 7.0.2-static | `../tool/imageio_ffmpeg-0.6.0-py3-none-manylinux2014_aarch64.whl.zip` | `.cache/qa/ffmpeg` |
| ShareX FFmpeg、FFprobe n8.1.3-9-g29e619e767 | `../tool/ffmpeg-8.1-linux-arm64.zip` | `.tools/engine81/ffmpeg`、`.tools/engine81/ffprobe` |

开发时 `JAVA_HOME` 指向 `.tools/jdk17`，`ANDROID_HOME` 指向 `.tools/android-sdk`，`GRADLE_USER_HOME` 指向 `.cache/gradle`。Linux ARM64 环境通过 `-Pandroid.aapt2FromMavenOverride=<本机 ARM64 aapt2 绝对路径>` 指定适用的工具。主机测试可复用 Gradle 8.13 内置 Kotlin 2.0.21 直接编译纯 JVM 的模型和命令生成器，应用本身使用工程指定的 Kotlin 版本。

[ARM64 适配工具](https://github.com/lzhiyong/android-sdk-tools/releases/tag/35.0.2)由社区构建，归档实测 SHA-256 为 `db1cea2c4454d5f9c5a802646b2d1cf560b4ee7badbe23e51ab8e1881bb50fc2`，该值仅用于比对本次下载。Gradle 分发包与 Wrapper 可对照[官方校验值](https://gradle.org/release-checksums/#8.13)。

[ShareX 工具 ZIP](https://github.com/ShareX/FFmpeg/releases/tag/v8.1-linux) 的 SHA-256 为 `ce6c78473bf729c6054ba5b540ea9ca2f854c4ddc46bf1b1fad4264291c3b09d`。可通过 `FFMPEG="$PWD/.tools/engine81/ffmpeg" python3 qa/check_media.py` 指定该版本。

[PyPI 元数据](https://pypi.org/pypi/imageio-ffmpeg/0.6.0/json)中 Linux ARM64 Wheel 为原始 ZIP 格式，SHA-256 为 `1d47bebd83d2c5fc770720d211855f208af8a596c82d17730aa51e815cdee6dc`。应用使用 Maven 依赖 `dev.ffmpegkit-maintained:ffmpeg-kit-min:8.1.9`，AAR 的 SHA-256 为 `bfbdb3fcc53c0583e08624ab1560309d936745fe63e965715017a764aaabdc6f`。替换 FFmpeg 动态库时，按[授权说明](ffmpeg/NOTICE.txt)中的来源准备接口兼容的构件，在 `app/build.gradle` 更换依赖并保留声明，重新构建、签名与验证。
