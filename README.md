<p align="center">
  <img src="artwork/framegif.png" width="96" height="96" alt="FrameGIF 应用图标">
</p>

<h1 align="center">FrameGIF · 帧影 GIF</h1>

<p align="center">在 Android 上把视频批量转成 GIF。全程离线，无需账号。</p>

<p align="center">
  <strong><a href="https://github.com/yuncold/FrameGIF/releases/download/v1.0.1/FrameGIF-1.0.1-arm64-v8a.apk">下载安卓版 · ARM64</a></strong> &nbsp;·&nbsp;
  <a href="https://github.com/yuncold/FrameGIF/releases/download/v1.0.1/FrameGIF-1.0.1-x86_64.apk">x86_64</a> &nbsp;·&nbsp;
  <a href="https://github.com/yuncold/FrameGIF/releases">全部版本</a> &nbsp;·&nbsp;
  <a href="docs/BUILD.md">构建指南</a> &nbsp;·&nbsp;
  <a href="https://github.com/yuncold/FrameGIF/issues">反馈问题</a>
</p>

## 功能亮点

- **Material Design 3（MD3）**　采用 Material 3 Expressive 组件，深浅主题可跟随系统。Android 12 及以上支持从壁纸动态取色。
- **界面动效**　底栏切页时画面左右滑动，设置页从齿轮按钮展开。切换主题时，新配色从点选的位置向外扩散。
- **本地转换**　视频解码、调色和 GIF 编码都在设备上完成，无需上传素材，应用也不申请联网权限。
- **片段编辑**　拖动进度条或截取手柄时持续预览，松手后精确定位。支持自由裁剪、变速、倒放和往返播放。
- **批量导出**　多段视频可以共用一套画质设置，同时保留各自的截取范围和裁剪框。导出任务可在后台排队执行。
- **按需压缩**　可选「小体积」「均衡」「高清」三档预设，也可指定目标体积，让应用自动调整尺寸、帧率和色数。

## 下载与安装

支持 Android 10 及以上的 64 位设备。**大多数手机和平板请选择 ARM64**，只需安装与设备匹配的一个 APK。

| v1.0.1 安装包 | 适用设备 | 下载大小 |
| --- | --- | ---: |
| [arm64-v8a](https://github.com/yuncold/FrameGIF/releases/download/v1.0.1/FrameGIF-1.0.1-arm64-v8a.apk) | 64 位 ARM 手机、平板和模拟器 | 9.84 MB |
| [x86_64](https://github.com/yuncold/FrameGIF/releases/download/v1.0.1/FrameGIF-1.0.1-x86_64.apk) | x86_64 安卓模拟器及兼容设备 | 10.26 MB |

在设备上打开 APK，按系统提示安装。正在使用官方 v1.0.0 的用户可直接覆盖安装。也可前往[最新发布页](https://github.com/yuncold/FrameGIF/releases/latest)查看所有附件。

<details>
<summary>查看应用 ID 和 SHA-256 校验值</summary>

- 应用 ID 为 `com.yuncold.framegif`，版本号为 `1.0.1`，版本代码为 `2`。
- arm64-v8a　`afd778bfc74546fa8bd81c25e1773a79748d5c2bad04fd3bd397b1447ff2b456`
- x86_64　`8764d8c36fb8bae4f5dc5a1d893f9c960cdb78de42b066483a57eecf6a2ca176`

</details>

## 实机界面

| 创作 | 转换队列 | 我的作品 |
| :---: | :---: | :---: |
| ![创作首页与视频选择入口](docs/screenshots/home.webp) | ![转换队列](docs/screenshots/queue.webp) | ![我的作品](docs/screenshots/works.webp) |

| 截取片段 | 播放设置 | 画质与压缩 |
| :---: | :---: | :---: |
| ![原片预览、进度条与截取范围](docs/screenshots/trim.webp) | ![帧率、速度、方向与循环次数](docs/screenshots/playback.webp) | ![目标体积、色数与调色板](docs/screenshots/quality.webp) |

## 快速制作

1. **选视频**　在「创作」中点「选择视频」，可以一次选多段。可选择 MP4、MKV、MOV、WebM、AVI 等格式的视频。能否转换还取决于视频编码和文件完整性。
2. **截取和裁剪**　在「截取」中拖动时间范围，或点开始、结束时间精确输入。在「画面」中先选比例，再拖动裁剪框，设置输出尺寸。
3. **设置播放效果**　在「播放」中选择正放、倒放或往返，调整倍速和循环次数。第一次可以试试 **3–5 秒、宽 480 像素、12 帧/秒**。
4. **导出和分享**　点「导出 GIF」，在「队列」查看进度、取消或重试。成品保存在手机相册的 `Pictures/FrameGIF/`，也可以在「作品」中预览和分享。

**批量制作时**，先调好一段视频，再点「同步到全部」。默认同步输出尺寸、播放和画质参数。若要沿用同一构图，可勾选「同步裁剪位置和画面比例」。勾选「按时长比例同步截取区间」后，应用会按每段视频的时长换算起止位置。

## 参数怎么选

在「画质 → 压缩优化」中选择预设。切换预设会保留已设定的分辨率和目标体积。

| 预设 | 帧率 | 色数 | 适合的画面 |
| --- | ---: | ---: | --- |
| 小体积 | 8 帧/秒 | 64 | 背景固定、只有局部变化的录屏 |
| 均衡 | 12 帧/秒 | 128 | 日常短片、聊天动图 |
| 高清 | 20 帧/秒 | 256 | 动作较快或色彩丰富的片段 |

如果文件太大，先缩短片段或调低宽度。也可以在「画质 → 目标体积」中设置每张 GIF 的大小。应用最多尝试 4 次，必要时降低尺寸、帧率或色数。若仍然超出目标，会保留最小的结果并提示。

<details>
<summary>自定义尺寸、播放和调色参数</summary>

| 需要 | 调整方法 |
| --- | --- |
| 保持原比例 | 宽、高支持 2–4096 像素。留空或输入 0 自动计算，两个都为 0 时保留裁剪后尺寸。两边都填可能拉伸。 |
| 调整构图 | 支持原始、1:1、16:9、9:16、4:3、自定义比例和自由裁剪。切换比例会重设选区。 |
| 调整动感 | 1–60 帧/秒，0.1–8 倍速，正放、倒放或往返。往返含两端帧，时长约为单向的两倍。 |
| 指定循环 | 0 为无限循环，1–65536 为总播放次数。GIF 以 0.01 秒计时，部分查看器会限制极短的帧间隔或忽略循环次数。 |
| 控制颜色 | 4–256 色，全局、差异区域或逐帧调色板。可关闭抖动，或选择 Bayer、Floyd–Steinberg、Sierra Lite。纯色录屏可试关闭，渐变画面可试误差扩散。 |
| 控制体积 | 每张可设为 0.001–4096 MB，1 MB 按 1,048,576 字节计算。实际文件大小还受画面运动、噪声和细节影响。 |

GIF 不含声音。倒放和往返需要缓存帧，片段过长时请缩短片段或降低分辨率、帧率。

</details>

<details>
<summary>预览、外观与动效</summary>

编辑时可以静音预览原片和选区。系统播放器无法解码时，可尝试使用 FFmpeg 提取静帧。倍速、倒放和调色效果以导出的 GIF 为准。

在「设置 → 外观」中选择浅色、深色或跟随系统，在支持的设备上还可以开启或关闭「动态取色」。动效时长跟随系统动画设置。

</details>

## 文件和权限

- **视频留在本机**。应用只读取你通过系统文件选择器授权的素材，不申请联网、相机、麦克风或广泛存储权限。分享时由你选择接收应用。
- **原视频保持不变**。如果授权无法保留，或无法直接跳转到指定位置读取，应用可能会在私有目录保存副本。失败或取消的任务可能保留素材供重试，移除任务和未使用的素材可释放这部分空间。
- **作品记录和相册文件分开管理**。移除「作品」中的记录不会删除相册中的 GIF。
- 应用通过前台服务、通知和唤醒锁支持**后台转换**。即使关闭通知，仍可在「队列」查看进度。如果系统省电策略或后台时限中断任务，重新打开应用后可在队列中重试。

## 从源码构建

项目使用 Kotlin、Jetpack Compose 和 Material 3 Expressive。准备 **JDK 17、Android SDK Platform 36、Build Tools 35.0.0**。仓库自带 Gradle 8.13 Wrapper，无需另装 Gradle、FFmpeg 或 NDK。首次构建需要联网下载依赖。

```sh
git clone https://github.com/yuncold/FrameGIF.git
cd FrameGIF
```

用 Android Studio 打开包含 `settings.gradle` 的项目根目录，等待同步完成后运行 `app`。也可以在配置好 Android SDK 的终端中运行单元测试并生成调试版 APK。

**macOS / Linux**

```sh
./gradlew :app:testReleaseUnitTest :app:assembleDebug
```

**Windows PowerShell**

```powershell
.\gradlew.bat :app:testReleaseUnitTest :app:assembleDebug
```

调试版按架构输出到 `app/build/outputs/apk/debug/`。发布版开启 R8、资源缩减及 DEX 和原生库压缩，需自行签名。详见[构建与签名指南](docs/BUILD.md)。

[GitHub Actions](https://github.com/yuncold/FrameGIF/actions) 在推送和提交 PR 时运行单元测试、Lint 和双架构构建检查。推送版本标签后，检查通过才会生成发布草稿。

<details>
<summary>项目结构与验证入口</summary>

| 目录 | 内容 |
| --- | --- |
| `app/src/main/` | [界面](app/src/main/java/com/yuncold/framegif/ui/FrameGifApp.kt)、[编辑器](app/src/main/java/com/yuncold/framegif/editor/EditorScreen.kt)、[转码引擎](app/src/main/java/com/yuncold/framegif/engine/GifEngine.kt)和[任务队列](app/src/main/java/com/yuncold/framegif/queue/ConversionQueue.kt) |
| `app/src/test/` | 预览定位、导出参数、视频信息缓存、批量编辑和动效的 JVM 单元测试 |
| `qa/` | [合成视频转换测试](qa/check_media.py)、[安装包检查](qa/check_apk.py)和[源码打包](qa/source_zip.py) |
| `artwork/` | [图标源文件](artwork/framegif.svg)、预览和生成脚本 |
| `docs/` | 构建指南、[验收报告](docs/ACCEPTANCE.md)和第三方组件声明 |
| `.github/workflows/` | [自动检查](.github/workflows/ci.yml)和[标签发布](.github/workflows/release.yml) |

</details>

<details>
<summary>转码策略与桌面测速数据</summary>

对使用全局或差异区域调色板的片段，应用在内存允许时只解码和缩放一次。正放时预算最多为 96 MiB，同时不超过 JVM 最大堆的四分之一和系统低内存阈值以上可用内存的十六分之一。倒放、往返、低内存机型和无法读取内存余量时保留 36 MiB 上限。系统报告内存紧张时关闭整段帧缓存。预算只估算等待调色板的像素帧，超出预算时分两遍处理。逐帧模式仍然边生成调色板边编码。解码最多使用 4 个线程，大于 210 万像素的源视频保持 2 个解码线程。

应用在内存中缓存最近 32 个视频的信息，供导入、备用预览和导出复用。每次仍需打开文件并校验来源、设备、文件编号、大小、修改和状态变更时间。文件变化或无法核验时重新探测。小体积预设在共用解码、输出不超过 1,048,576 像素时只对变化区域重新映射颜色。此项仅用于差异区域调色板配合 Bayer 或关闭抖动。

### 按可用内存复用视频帧

在 Windows 上用 FFmpeg 8.1.3、8 个逻辑处理器的 JVM 配置、512 MiB 最大堆和模拟的 2 GiB 可用余量，对比优化前后生成的转码命令。素材为 1920×1080、30 帧/秒的 H.264 合成片。每组预热后交替执行 5 轮，取中位数。下表各组新旧 GIF 逐字节相同。耗时包含主机进程启动，不含文件探测和相册保存。

| 片段与输出 | 优化前 | 优化后 | 耗时减少 |
| --- | ---: | ---: | ---: |
| 5 秒，默认 480×270 | 0.740 秒 | 0.699 秒 | 5.6% |
| 10 秒，默认 480×270 | 1.358 秒 | 1.014 秒 | 25.3% |
| 12 秒，默认 480×270 | 1.635 秒 | 1.185 秒 | 27.5% |
| 12 秒，小体积 480×270 | 1.156 秒 | 0.769 秒 | 33.5% |
| 3 秒，720×405 | 0.920 秒 | 0.759 秒 | 17.6% |
| 5 秒，局部运动录屏模拟，小体积 | 0.268 秒 | 0.235 秒 | 12.1% |

### 合并短片调色与编码

在 Windows 上使用 FFmpeg N-128352-gec887b13a8，将同一份 1920×1080、30 帧/秒的 H.264 合成片按默认设置导出为 480×270、12 帧/秒的 GIF。每组先预热一次，再交替执行新旧版命令各 5 次。下表为包含 FFmpeg 进程启动的转码耗时中位数，不含导入、探测和相册保存。三组结果的文件哈希均与各自原版一致。

| 片段 | 优化前 | 优化后 | 耗时减少 |
| --- | ---: | ---: | ---: |
| 3 秒 | 0.710 秒 | 0.445 秒 | 37.2% |
| 5 秒 | 0.998 秒 | 0.632 秒 | 36.7% |
| 12 秒 | 1.756 秒 | 1.381 秒 | 21.3% |

</details>

## 反馈问题

遇到导入失败、导出异常或播放效果不符合预期时，请在 [GitHub Issues](https://github.com/yuncold/FrameGIF/issues) 中提供设备型号、Android 版本、素材格式、导出参数和复现步骤。如需提供样片，请先去掉个人信息。

## 许可证与第三方组件

项目许可证见 [GNU GPL v3](LICENSE)。

本应用动态链接 [FFmpegKit Min 8.1.9](https://repo.maven.apache.org/maven2/dev/ffmpegkit-maintained/ffmpeg-kit-min/8.1.9/) 和 FFmpeg，按 LGPL v3 提供对应声明、替换与重新链接说明。

smart-exception 0.2.1 使用 BSD 三条款。详见[随包说明](docs/ffmpeg/NOTICE.txt)、[LGPL v3](docs/ffmpeg/LGPL-3.0.txt)、[GPL v3](docs/ffmpeg/GPL-3.0.txt) 和 [BSD 三条款](docs/ffmpeg/BSD-3-Clause.txt)。

Kotlin、kotlinx.coroutines、AndroidX、Compose、Material 3 等采用 Apache License 2.0。JUnit 4 仅用于测试。主机合成样片使用的独立 FFmpeg 工具不随应用或源码 ZIP 分发。
