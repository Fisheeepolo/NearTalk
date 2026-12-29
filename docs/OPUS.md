# NearTalk 0.4.2 · Android 中英离线包

下文说明中英翻译资源。要复现发布的 Voice 版，还需同时准备[独立的语音资源](VOICE.md#构建)。

常规版和完整版使用同一套代码。**如果手机首次启动时就需要断网使用简体中文 ↔ 英语，请构建完整版。** 两个版本都带有两份词典、模型清单和 ONNX Runtime，区别在于四个 ONNX 权重文件从哪里取得。

| 版本 | 手机如何准备 OPUS-MT | 删除离线包后 |
| --- | --- | --- |
| 常规版 | 在「语言与离线包」中选择「中英互译」，按需联网下载约 226 MB | 重新下载 |
| 完整版 | 全新安装后首次启动时从 APK 提取并校验，可以断网完成 | 可从 APK 离线恢复 |

两种方式都会在应用私有目录保存约 218 MiB 的六个文件。安装 APK 后建议另留至少 251 MiB 空闲空间。等一台手机显示「已启用」后再扫码连接，即可由它负责两个方向的翻译。仅用这组语言时，可选择「保存」或「仅保存语言」跳过标准包。

**OPUS-MT 只负责简体中文与英语之间的翻译。** 繁体中文及其他语言组合仍走 ML Kit。标准翻译内置英语，其他所需语言包须提前在同一台手机上备齐。中英 OPUS-MT 单条翻译失败时，已准备的标准包也可用于回退。两种引擎都在设备上翻译，蓝牙传输不需要联网。

0.4.2 在英语到简体中文方向先查[短句表](../android/app/src/main/java/app/neartalk/OpusShortReplies.java)，只有整句符合的常用问候和简单答复才使用固定译法。支持大小写、空格和一个句号或感叹号。问句、人名、数字、重复输入和其他内容继续交给模型。原文照常显示。模型生成的部分异常重复结果会被跳过，不能保证所有短句都正确。

## 从源码构建

以下命令都从 NearTalk 仓库根目录运行。准备 JDK 17、Android SDK 36，使用仓库中的 Gradle Wrapper。完整版的[资源脚本](../checks/prepare_opus.py)只需 Python 3.10 或更高版本的标准库。

### 常规版

不传 `-PntOpusAssets`，无需运行 Python 脚本。

```powershell
.\android\gradlew.bat -p android :app:assembleDebug
```

```sh
./android/gradlew -p android :app:assembleDebug
```

### 内置 OPUS-MT 的版本

选一个仓库外的专用目录。macOS 和 Linux 上请选支持硬链接的文件系统，以便在校验完成后安全地创建目标文件。脚本先核验仓库内的词典，再从 Hugging Face 公开 HTTPS 地址下载缺少的权重。下载总量为 226,225,092 字节。**只有脚本成功退出后才能继续构建。**

Windows PowerShell

```powershell
$assets = Join-Path $env:LOCALAPPDATA 'NearTalkBuild\opus-assets-0.4.2'
python checks/prepare_opus.py --out "$assets"
if ($LASTEXITCODE -ne 0) { throw 'OPUS 资源准备失败' }
.\android\gradlew.bat -p android "-PntOpusAssets=$assets" :app:assembleDebug
```

macOS / Linux

```sh
assets="$HOME/NearTalkBuild/opus-assets-0.4.2"
python3 checks/prepare_opus.py --out "$assets" &&
  ./android/gradlew -p android "-PntOpusAssets=$assets" :app:assembleDebug
```

`-PntOpusAssets` 接收 **`--out` 的绝对路径**。传入它下面的 `opus` 子目录会使 APK 内资源路径错误。Gradle 会合并整个资源目录，请保持如下结构。

```text
<out>/
└── opus/
    ├── en-encoder.onnx
    ├── en-decoder.onnx
    ├── zh-encoder.onnx
    └── zh-decoder.onnx
```

两个版本默认都生成 `android/app/build/outputs/apk/debug/app-debug.apk`。要同时保留两份 APK，在下一次构建前另存上一份。可用 `python -m zipfile -l android/app/build/outputs/apk/debug/app-debug.apk` 查看包内文件。两版的 `assets/opus/` 都应含 `manifest.txt`、`en.dict`、`zh.dict`，完整版还应包含上面的四个文件。

## 复用缓存与断网构建

已有本地权重时，可用下面的命令替换下载步骤。`--cache` 指向只读缓存根目录，须与输出目录分开。缺失或校验失败时脚本会报错退出，不会联网补齐。

```powershell
$assets = Join-Path $env:LOCALAPPDATA 'NearTalkBuild\opus-assets-0.4.2'
$cache = Join-Path $env:LOCALAPPDATA 'NearTalkBuild\offline-quality'
python checks/prepare_opus.py --out "$assets" --cache "$cache"
if ($LASTEXITCODE -ne 0) { throw '请检查离线缓存' }
python checks/prepare_opus.py --out "$assets" --verify-only
```

缓存中 `opusen` 对应英译中，`opuszh` 对应中译英。每个目录的 `onnx/` 下都需要 `encoder_model_quantized.onnx` 和 `decoder_model_merged_quantized.onnx`。名称中的 `merged` 和 `quantized` 都要匹配。

- **重复运行**时，脚本按[清单](../android/app/src/main/assets/opus/manifest.txt)逐项检查字节数和 SHA-256，直接复用已通过的文件。新文件先写到临时文件，校验成功才使用正式名称。`--verify-only` 只检查现有输出和仓库词典，全程不写入、不联网。
- **发现冲突**时，脚本保留原文件，拒绝覆盖同名损坏文件，也拒绝夹带无关文件。可换一个空目录，或先自行核对并移走冲突项，再重跑。请勿将模型缓存、词典、清单或 AAR 一并放进输出目录。
- **断网运行 Gradle** 前，构建机需已备好 SDK、Wrapper 对应的 Gradle 发行包、插件和依赖缓存。给上述构建命令加 `--offline`。单独准备四个权重无法补齐构建依赖。

### 可选的本地 AAR

[应用构建配置](../android/app/build.gradle)默认从 Maven Central 获取 [`com.microsoft.onnxruntime:onnxruntime-android:1.31.1`](https://central.sonatype.com/artifact/com.microsoft.onnxruntime/onnxruntime-android/1.31.1)。已有同版本可信 AAR 时，给 `-PntOrtAar` 传文件绝对路径，替换该项 Maven 依赖。该参数与 `-PntOpusAssets` 独立。以下示例沿用上面的变量，假设 AAR 位于缓存根目录。

```powershell
$aar = Join-Path $cache 'onnxruntime-android-1.31.1.aar'
python checks/prepare_opus.py --out "$assets" --verify-only
if ($LASTEXITCODE -ne 0) { throw 'OPUS 资源不完整' }
.\android\gradlew.bat -p android --offline "-PntOrtAar=$aar" "-PntOpusAssets=$assets" :app:assembleDebug
```

## 来源与授权

清单每行依次为文件名、十进制字节数、SHA-256 和来源 URL。词典的来源列为 `-`，表示从仓库随应用打包。权重 URL 固定到下表的提交版本，避免跟随上游默认分支变化。

| 源语言与方向 | Helsinki-NLP 原始模型及其模型卡许可 | Xenova 量化 ONNX 与分词数据 |
| --- | --- | --- |
| `en` 英译中 | [opus-mt-en-zh](https://huggingface.co/Helsinki-NLP/opus-mt-en-zh) · Apache-2.0 | [046f55ae](https://huggingface.co/Xenova/opus-mt-en-zh/tree/046f55aec303cdee3e0318604406d4df20f1e8ea) |
| `zh` 中译英 | [opus-mt-zh-en](https://huggingface.co/Helsinki-NLP/opus-mt-zh-en) · Apache-2.0 或 CC BY 4.0 | [39d480d5](https://huggingface.co/Xenova/opus-mt-zh-en/tree/39d480d52a9ea3065a1f117adfe4dbc55de10e6f) |

- [OPUS-MT](https://aclanthology.org/2020.eamt-1.61/) 由赫尔辛基大学 Helsinki-NLP 等开发。NearTalk 原样使用 Xenova 提供的四个量化文件，均为 ONNX opset 11，编码器为 IR 6，合并解码器为 IR 8。词表和源语言分词分数由 NearTalk 重新封装为二进制词典。
- Microsoft ONNX Runtime Android 1.31.1 使用 MIT 许可。模型署名、变更说明和运行库许可见 [OPUS-NOTICES.txt](../android/app/src/main/assets/OPUS-NOTICES.txt) 与 [licenses 目录](../android/app/src/main/assets/licenses/)。分发时请保留适用的许可文本和第三方声明。
- 标准翻译依赖来自 Google Maven 的 `com.google.mlkit:translate:17.0.3`，语言包由 ML Kit 管理。适用 [ML Kit 服务条款](https://developers.google.com/ml-kit/terms)与[端侧翻译使用指南](https://developers.google.com/ml-kit/language/translation/translation-terms)。

### 可选的词典复核

从表中固定版本分别取 `vocab.json` 和 `source.spm`，放在对应的 `<cache>/opusen/` 和 `<cache>/opuszh/` 下，与 `onnx/` 目录同级。已有完整输出时可运行以下命令。

```powershell
python checks/prepare_opus.py --out "$assets" --cache "$cache" --check-dicts --verify-only
```

脚本按词表 ID 排列 65,001 个词项，按原顺序保留 31,997 个源语言分词及其 ID 和分数。在内存中重建后与两份仓库词典逐字节比较，不改写词典或缓存。此步骤仅适配上述两个版本的 [SentencePiece 数据格式](https://github.com/google/sentencepiece/blob/master/src/sentencepiece_model.proto)，日常构建无需这些额外文件。
