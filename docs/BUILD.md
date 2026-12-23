# 构建与签名

## 目录结构

| 目录 | 内容 |
| --- | --- |
| `app/src/main/` | [界面](../app/src/main/java/com/yuncold/framegif/ui/FrameGifApp.kt)、[编辑器](../app/src/main/java/com/yuncold/framegif/editor/EditorScreen.kt)、[转码引擎](../app/src/main/java/com/yuncold/framegif/engine/GifEngine.kt)和[任务队列](../app/src/main/java/com/yuncold/framegif/queue/ConversionQueue.kt) |
| `app/src/test/` | 动图时间轴、预览定位、导出参数、视频信息缓存、批量编辑和动效的 JVM 单元测试 |
| `qa/` | [合成视频与 GIF 转换测试](../qa/check_media.py)、[安装包检查](../qa/check_apk.py)和[源码打包](../qa/source_zip.py) |
| `artwork/` | [图标源文件](../artwork/framegif.svg)、预览和生成脚本 |
| `docs/` | 构建指南、[验收报告](ACCEPTANCE.md)和第三方组件声明 |
| `.github/workflows/` | [自动检查](../.github/workflows/ci.yml)和[标签发布](../.github/workflows/release.yml) |

## 普通开发环境

1. 克隆项目或解压源码 ZIP，在 Android Studio 中打开项目根目录，目录应直接包含 `settings.gradle` 和 `gradlew`。选择兼容 Android Gradle Plugin 8.11.1 的 Android Studio，将 Gradle JDK 指向 JDK 17。
2. 通过 SDK Manager 准备 Android SDK Platform 36 与 Build Tools 35.0.0。Android Studio 通常会生成指向本机 SDK 的 `local.properties`，命令行也可配置 `ANDROID_HOME`。首次构建需要访问 Gradle、Google Maven 与 Maven Central。项目不依赖系统安装的 FFmpeg 或 NDK。
3. 使用工程自带 Gradle Wrapper 8.13。Windows 用 `gradlew.bat` 替换下文的 `./gradlew`。如果解压工具未保留执行位，可先执行 `chmod +x gradlew`。

```sh
./gradlew :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease
./gradlew :app:assembleDebug
```

Release 输出到 `app/build/outputs/apk/release/app-<abi>-release-unsigned.apk`，调试版输出到 `app/build/outputs/apk/debug/app-<abi>-debug.apk`。将 `<abi>` 换成 `arm64-v8a` 或 `x86_64`。测试 XML 在 `app/build/test-results/testReleaseUnitTest/`，HTML 报告在 `app/build/reports/tests/testReleaseUnitTest/`。

项目使用 Groovy Gradle DSL，Kotlin 与 Compose 编译插件 2.2.21，JVM 目标 17，Compose UI 1.9.5、Material 3 1.5.0-alpha08，目标 SDK 36、最低 SDK 29。启用 Material 3 Expressive 实验 API，升级依赖后需检查组件和主题兼容性。使用 `./gradlew :app:dependencies --configuration releaseRuntimeClasspath` 可列出实际依赖树。

## 发布签名

正式版应用 ID 为 `com.yuncold.framegif`。在 Android Studio 中选 Build → Generate Signed App Bundle or APK → APK，选择 `app` 与 `release`，使用你自己保管的签名密钥。保持 v2、v3 签名并妥善保存密钥，避免在仓库、共享文件夹、命令历史中存放私钥或密码。交付的已签名 APK 可直接安装，源码 ZIP 不含发布私钥。自签版本的签名若不同，Android 会拒绝覆盖安装。开发测试版使用独立应用 ID `dev.yuncold.framegif`，安装后与正式版并存。

发布版启用 R8、资源缩减、DEX 和原生库压缩。安装时由 Android 解压对应架构的原生库。FFmpegKit 的 JNI 入口和回调保留规则在 `app/proguard-rules.pro`，授权资源由 `app/src/main/res/raw/framegif_keep.xml` 保留。

先构建 Release，在项目根目录运行以下检查。需准备 Android SDK、JDK 17 和 Python 3.10+。脚本检查版本、ABI、权限、DEX、JNI 名称、许可证和 ELF 对齐。权限校验会拒绝包含 `android.permission.INTERNET` 的包。SDK 通过 `ANDROID_HOME` 指定，默认使用项目内 `.tools/android-sdk`。Java 依次从 `JAVA_HOME`、项目内 `.tools/jdk17` 和 PATH 查找。Windows 可将示例中的 `python3` 换成 `python`。

签名模式还会检查 v2 与 v3，可用 `--certificate` 指定预期证书 SHA-256。执行示例前请替换 `<version>` 和 APK 路径，开发测试版需指定 `--application-id dev.yuncold.framegif`。

```sh
python3 qa/check_apk.py --unsigned --abi arm64-v8a
python3 qa/check_apk.py --unsigned --abi x86_64
python3 qa/check_apk.py --abi arm64-v8a --tag 'v<version>' 'dist/FrameGIF-<version>-arm64-v8a.apk'
python3 qa/check_apk.py --abi x86_64 --tag 'v<version>' 'dist/FrameGIF-<version>-x86_64.apk'
python3 qa/check_apk.py --application-id dev.yuncold.framegif --abi arm64-v8a 'dist/FrameGIF-<version>-arm64-v8a.apk'
python3 qa/check_apk.py --application-id dev.yuncold.framegif --abi x86_64 'dist/FrameGIF-<version>-x86_64.apk'
```

## GitHub Actions

- [Android CI](../.github/workflows/ci.yml) 在分支推送和 PR 时运行，也支持手动触发。校验 Wrapper 和源码包后运行单元测试、Lint 与 Release 构建，逐个检查两个 ABI。报告和未签名 APK 作为 Actions 构件保留 7 天。
- [Release](../.github/workflows/release.yml) 在推送 `v主版本.次版本.修订号` 标签时复用上述检查，并核对标签与 APK 版本。通过后创建草稿。只有创建草稿的任务有仓库写权限，不执行项目构建脚本。
- 在本地为两个 APK 签名，用上面的命令检查后再把签名包上传到草稿并发布。不要把未签名构件当作安装包，也不要将密钥、口令或签名配置提交到仓库。

## 媒体验证与复用工具

```sh
python3 qa/check_media.py
python3 artwork/render_icon.py
python3 qa/source_zip.py --check
python3 qa/source_zip.py
```

- 媒体测试用 Python 3.10+、JDK 17、Kotlin 2.x 命令行编译器，以及支持 `libx264`、`libvpx-vp9`、FFV1、MPEG-4、MJPEG、GIF、PNG 和 lavfi 的 FFmpeg 7 或 8。可通过 `JAVA`、`KOTLINC`、`FFMPEG` 分别指定可执行文件路径。只读当前工程生产代码，在 `.cache/qa/media-*/` 生成独立的合成素材、实测动图和 `results.json`。主机测试不连接手机。
- 图标脚本校验 SVG 与 Android 前景路径并重新生成 PNG。源码 ZIP 入口采用允许清单，核验 Gradle Wrapper、压缩包 CRC 和解压字节一致性。`--check` 在内存检查，去掉该选项会在 `dist/` 生成带内容摘要的 `FrameGIF-<版本>-source-*.zip`，根目录为 `FrameGIF/`。发行私钥、口令、本地 SDK、构建缓存、控制脚本、测试媒体、日志、APK 均不纳入源码 ZIP。

## 替换 FFmpeg

项目使用 `dev.ffmpegkit-maintained:ffmpeg-kit-min:8.1.9`。替换时，按[授权说明](ffmpeg/NOTICE.txt)准备兼容的构件，在 `app/build.gradle` 中更换依赖并保留授权声明，重新构建、签名与验证。仅删除依赖链中的共享库会使加载失败。
