# 浏览器离线听写

正常运行直接使用仓库里的 `web/voice/`。仅在修改识别器时需要重新编译。网页不需要部署推理服务器。

## 原料和工具

- [whisper.cpp v1.9.6](https://github.com/ggml-org/whisper.cpp/tree/96ec4d9823e9d0211944172da35f9f29134af990)，提交 `96ec4d9823e9d0211944172da35f9f29134af990`，含 ggml。
- [Whisper Tiny 多语 Q5_1](https://huggingface.co/ggerganov/whisper.cpp/blob/5359861c739e955e79d9a303bcbc70fb988958b1/ggml-tiny-q5_1.bin)，32,152,673 字节，SHA-256 为 `818710568da3ca15689e31a743197b520007872ff9576237bda97bd1b469c3d7`。
- Emscripten 4.0.21、CMake 3.22+、Ninja。启用 Emscripten 环境后从仓库根目录构建。源码目录使用绝对路径，Windows 下可用正斜线。

```sh
emcmake cmake -S checks/guest/wasm -B build/guest-voice -G Ninja \
  -DWHISPER_SOURCE=/absolute/path/to/whisper.cpp -DCMAKE_BUILD_TYPE=Release
cmake --build build/guest-voice --target runtime
```

本版使用单线程 CPU、WASM SIMD 和独立 Worker，适用于未开启跨源隔离的静态站点。[CMakeLists.txt](CMakeLists.txt) 在构建目录生成适合短语音的副本，减少单后端调度预留和长提示预分配。源目录及模型权重保持原样。[recognizer.cpp](recognizer.cpp) 限定单句最长 15 秒，采用指定语言、贪心解码和动态音频窗口，不使用上条聊天内容。

## 更新产物

1. 将输出的 `runtime.wasm` 放入 `web/voice/`。本版名为 `whisper-v1.wasm`，1,424,314 字节，SHA-256 为 `a711be646de616395373c081acf5e1de1a64279547c3fa26d7a6d67bb1f548c7`。产物随编译器和工具环境可能变化。
2. 将生成的 `runtime.js` 中引用的 `runtime.wasm` 改为匹配的文件名，保留工具版本和许可位置的文件头，放入同一目录。修改文件时给发生变化的二进制使用新名字，同步 [worker.js](../../../web/voice/worker.js) 的清单、缓存版本和测试。替换上游依赖时核对[许可声明](../../../web/voice/NOTICES.txt)。
3. 运行 `node checks/guest/worker.mjs`，再按[验证记录](../../../docs/TESTS.md)测试浏览器。部署时只发布 `web/` 的内容，包括隐藏的 `.nojekyll`。
