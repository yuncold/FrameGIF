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
2. 通过 SDK Manager 准备 Android SDK Platform 36 与 Build Tools 35.0.0。Android Studio 通常会生成指向本机 SDK 的 `local.properties`，命令行也可配置 `ANDROID_HOME`。首次构建需要访问 Gradle、Google Maven 与 Maven Central。日常构建使用仓库内的预编译 AAR，无需安装 FFmpeg 或 NDK。
3. 使用工程自带 Gradle Wrapper 8.13。Windows 用 `gradlew.bat` 替换下文的 `./gradlew`。如果解压工具未保留执行位，可先执行 `chmod +x gradlew`。

```sh
./gradlew :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease
./gradlew :app:assembleDebug
```

Release 输出到 `app/build/outputs/apk/release/app-<abi>-release-unsigned.apk`，调试版输出到 `app/build/outputs/apk/debug/app-<abi>-debug.apk`。将 `<abi>` 换成 `arm64-v8a` 或 `x86_64`。测试 XML 在 `app/build/test-results/testReleaseUnitTest/`，HTML 报告在 `app/build/reports/tests/testReleaseUnitTest/`。

项目使用 Groovy Gradle DSL，Kotlin 与 Compose 编译插件 2.2.21，JVM 目标 17，Compose UI 1.9.5、Material 3 1.5.0-alpha08，目标 SDK 36、最低 SDK 29。启用 Material 3 Expressive 实验 API，升级依赖后需检查组件和主题兼容性。使用 `./gradlew :app:dependencies --configuration releaseRuntimeClasspath` 可列出实际依赖树。

## 发布签名

正式版应用 ID 为 `com.yuncold.framegif`。在 Android Studio 中选 Build → Generate Signed App Bundle or APK → APK，选择 `app` 与 `release`，使用你自己保管的签名密钥。保持 v2、v3 签名并妥善保存密钥，避免在仓库、共享文件夹、命令历史中存放私钥或密码。交付的已签名 APK 可直接安装，源码 ZIP 不含发布私钥。自签版本的签名若不同，Android 会拒绝覆盖安装。开发测试版使用独立应用 ID `dev.yuncold.framegif`，安装后与正式版并存。

发布版启用 R8、资源缩减、DEX 和原生库压缩，保留默认资源和中文翻译。安装时由 Android 解压对应架构的原生库。FFmpegKit 的 JNI 入口和回调保留规则在 `app/proguard-rules.pro`，授权资源由 `app/src/main/res/raw/framegif_keep.xml` 保留。

官方发布包在签名前使用 Build Tools 35.0.0 的 Zopfli 无损重压缩。每个 ABI 分开运行一次，输入和输出使用不同文件名。

```sh
zipalign -z -P 16 4 app/build/outputs/apk/release/app-arm64-v8a-release-unsigned.apk aligned-arm64-v8a.apk
```

为对齐后的 APK 签名。签名后不要再次压缩或修改 ZIP 内容。在项目根目录运行以下检查。需准备 Android SDK、JDK 17 和 Python 3.10+。脚本检查版本、ABI、权限、DEX、JNI 名称、许可证和 ELF 对齐。权限校验会拒绝包含 `android.permission.INTERNET` 的包。SDK 通过 `ANDROID_HOME` 指定，默认使用项目内 `.tools/android-sdk`。Java 依次从 `JAVA_HOME`、项目内 `.tools/jdk17` 和 PATH 查找。Windows 可将示例中的 `python3` 换成 `python`。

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
- 图标脚本校验 SVG 与 Android 前景路径并重新生成 PNG。源码 ZIP 入口采用允许清单，核验 Gradle Wrapper、压缩包 CRC 和解压字节一致性。`--check` 在内存检查，去掉该选项会在 `dist/` 生成带内容摘要的 `FrameGIF-<版本>-source-*.zip`，根目录为 `FrameGIF/`。发行私钥、口令、本地 SDK、构建缓存、临时脚本、主机测试输出、日志、APK 均不纳入源码 ZIP。设备测试使用的合成竖拍样片随测试源码提供。

## 转码库与重新链接

日常开发直接使用 [预编译 AAR](../app/libs/framegif-ffmpegkit-8.1.9.aar)。它保留 FFmpegKit Min 8.1.9 的 Java 类、JNI 接口、架构检测和许可文件，并包含 FrameGIF 编译的七个 FFmpeg 8.1.4 共享库。两种架构共用一份 AAR。文件依赖不读取 Maven POM，因此在 Gradle 里显式引入相同版本的 smart-exception-java 0.2.1。

[原生库构建脚本](../tools/ffmpeg/build.sh) 保留应用允许的输入容器、视频解码器和解析器。输出只需要 GIF 和生成调色板用的 PNG。命令行工具会按视频旋转信息自动插入滤镜，必须保留 transpose、hflip、vflip 和 rotate。Android 负责打开素材，FFmpeg 只访问本地路径。脚本补充了 FFmpegKit 初始化所需的文件回调注册接口。每个库独立动态链接，开启 LTO、安全的相同代码折叠和 Android 重定位压缩，按 16 KiB 内存页对齐。C 代码不额外生成栈展开表，分析原生崩溃时可移除脚本中的两个 no-unwind 相关选项重新构建。

### 重建或替换

1. 在 Actions 手动运行 [FFmpeg libraries](../.github/workflows/ffmpeg.yml)，下载两个构件，分别解压至 `build/native/jni/arm64-v8a/` 与 `build/native/jni/x86_64/`。目录内应直接包含七个 .so、配置头文件和校验清单。也可在有 Android NDK r27c、GNU Make、NASM、C 编译器和 Python 3 的 Linux x86_64 环境执行下面的原生库构建命令。脚本会核对源码 SHA-256，需使用新的输出目录。

```sh
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/27.2.12479018"
curl -fLO https://ffmpeg.org/releases/ffmpeg-8.1.4.tar.xz
for abi in arm64-v8a x86_64; do
  bash tools/ffmpeg/build.sh ffmpeg-8.1.4.tar.xz build/native "$abi"
done
```

2. 从 [Maven Central](https://repo.maven.apache.org/maven2/dev/ffmpegkit-maintained/ffmpeg-kit-min/8.1.9/) 获取 `ffmpeg-kit-min-8.1.9.aar`，在 Windows 或其他开发机运行[打包脚本](../tools/ffmpeg/package_aar.py)。脚本检查上游文件的 SHA-256，不会覆盖已有输出。

```sh
python3 tools/ffmpeg/package_aar.py ffmpeg-kit-min-8.1.9.aar build/native/jni build/rebuilt.aar
```

3. 在 `app/build.gradle` 将文件依赖指向重建的 AAR，或改用原始 Maven 依赖 `dev.ffmpegkit-maintained:ffmpeg-kit-min:8.1.9`，然后按上文构建并使用自己的证书签名。发布自定义构件时同步维护许可、库清单和 `qa/source_zip.py` 的二进制校验值。原版 Maven 构件还依赖 libc++_shared.so。更多信息见[组件声明](ffmpeg/NOTICE.txt)。

### 验证原生转码

[Android native smoke test](../.github/workflows/native-smoke.yml) 在测试分支修改 AAR 或设备测试时运行，也可手动触发。在 Android 15 的 x86_64 模拟器上安装调试包和测试包，执行 FFprobe、竖拍 H.264 转往返 GIF、GIF 倒放再编辑、两遍调色板转换、带 AAC 音轨的 HEVC 视频、VP9 WebM 和透明 GIF 转换。合成素材只进入测试包，均不含用户数据。竖拍视频、WebM 和透明 GIF 来自 `qa/check_media.py`，HEVC 测试片使用 FFmpeg 的 testsrc2 与 anullsrc 合成。需要在本地复核时，可在独立测试设备上安装同一构建产生的调试包与测试包后执行以下命令。调试包和正式包的签名不同。

```sh
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
adb shell am instrument -w -r com.yuncold.framegif.test/com.yuncold.framegif.qa.NativeSmoke
```

成功时输出 `FrameGIF native smoke passed`。
