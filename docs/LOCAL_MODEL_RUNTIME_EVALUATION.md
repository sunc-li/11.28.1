# 本地语言模型运行时评估（T017）

更新日期：2026-12-29  
决策策略：质量优先（quality）  
状态：T017 评估完成；T018 运行时与导入/调用代码已写入 main；T019 内存保护与推理计时、T020 联系人会话隔离已实现为代码，尚未取得本轮构建验证结果，也未在目标 Android 真机完成性能验收。

## 1. 当前工程基线

- Kotlin 原生 Android 工程。
- minSdk 26，targetSdk 35，JDK 17。
- 当前离线分析实现仍为规则引擎，不是生成式本地语言模型。
- 当前 app 未配置 NDK/CMake 本地推理构建链。
- 模型必须独立下载/导入，不能打包进 APK；首次启动不得静默下载。
- DeepSeek 保持独立增强通道，默认关闭。

## 2. 运行时比较

| 运行时 | Android 接入情况 | 优势 | 风险/限制 | 本项目判断 |
|---|---|---|---|---|
| LiteRT-LM | 官方 Kotlin API；Android API 24+；支持 CPU/GPU；模型使用独立 .litertlm 文件 | 与 Kotlin/Compose 项目衔接直接；官方维护方向；管理多轮会话、KV cache 和流式生成 | 运行时版本与模型导出版本需匹配；GPU 依赖设备驱动；模型占用可达数 GB | **首选候选** |
| llama.cpp | Android NDK/CMake/JNI；GGUF 模型 | 模型格式广、社区生态成熟、CPU 路径可控 | 需维护 JNI/native 构建、ABI、线程和内存管理；GPU 后端按芯片差异大 | 备选运行时 |
| MLC-LLM | Android SDK；需要 Rust、NDK、CMake、TVM 等构建链 | 可编译模型专用库，部分 GPU 路径性能好 | 工具链复杂、模型需编译打包；对本工程首版接入成本偏高 | 暂不首选 |
| MediaPipe LLM Inference | 曾提供 Android 端侧推理 API | 既有示例较多 | Google 官方文档已标注 maintenance-only，新优化转向 LiteRT-LM | 不作为新项目首选 |

## 3. 模型候选

遵循 LiteRT-LM 官方 Android 接入流程：用户没有指定具体模型文件时，首轮只从官方集成指南推荐的两个起始模型中选择；本项目质量优先，因此先以 Gemma 4 E2B-it 作为目标候选，Qwen3-0.6B 作为低资源对照。模型文件由用户选择并下载，开发流程不代替用户下载数 GB 权重。

### A. Gemma 4 E2B-it（质量优先首选候选）

- 官方 LiteRT-LM 模型仓库：`litert-community/gemma-4-E2B-it-litert-lm`。
- 推荐文件：`gemma-4-E2B-it.litertlm`，约 2.58 GB。
- 模型卡说明：文本解码器权重约 0.79 GB，嵌入参数约 1.12 GB，嵌入采用内存映射；视觉和音频权重按需加载。
- 官方公开 Android 设备数据包含 Galaxy S26 Ultra：CPU 解码约 46.9 token/s、峰值 CPU 内存约 1.7 GB；GPU 解码约 52.1 token/s、内存约 676 MB。以上为模型卡特定设备、特定测试条件结果，不能外推到所有手机。
- 模型文件较大，首次下载需要稳定网络和约 3 GB 以上可用存储空间；加载前必须确认设备内存余量。

### B. Qwen3-0.6B（低资源对照候选）

- 官方 LiteRT-LM Android 指南列为另一个起始模型。
- 模型文件约 0.6 GB，适合低资源对照测试；质量优先策略下不作为首选。
- 仍需使用本项目中文聊天测试集验证关系理解、长上下文和自然回复能力。

### 其他模型

Qwen3-1.7B、Qwen3-4B 等模型有社区转换版本和公开设备数据，但不作为本轮默认下载目标。只有在后续基准测试显示 Gemma 4 E2B-it 不满足本项目需求，并完成模型文件兼容性核对后，才考虑切换或增加候选。

## 4. 初步技术决策

1. 首选运行时：LiteRT-LM Kotlin API。
2. 先做独立 benchmark 分支/模块，不直接替换 LocalAiEngine，也不在本次把大模型依赖塞入主 APK。
3. 质量候选：Gemma 4 E2B-it；低资源对照：Qwen3-0.6B。先在实际设备对比，未完成对比前不宣称模型适配。
4. 模型文件由用户明确选择下载并导入；不静默下载、不打包进 APK。导入到应用私有目录前提示需要额外存储空间。
5. 模型初始化、生成、取消和关闭统一由单线程执行器管理；初始化放后台线程，不能阻塞主线程。
6. 任何模型加载失败、内存不足或 GPU 不兼容时，必须保留可用的本地备用分析，不得卡死或要求强制连接 DeepSeek。
7. 不允许把 MediaPipe maintenance-only API 作为新接入方案。

## 5. 必须执行的设备基准测试

- 设备记录：SoC、RAM、Android 版本、GPU、可用存储、运行时版本、模型文件 SHA-256。
- 性能：冷启动加载时间、首 token 延迟、prefill/decode token/s、峰值 RSS、连续 10 轮会话耗时。
- 稳定性：连续生成 20 分钟、前后台切换、来电/键盘切换、低电量/温控降频、内存压力。
- 质量：使用项目统一的至少 20 组中文聊天样本，覆盖拒绝、冷淡、主动、玩笑、邀约、误解、长上下文、消息归属未知；记录建议可用率和事实/推测区分。
- 离线：飞行模式下完整加载、分析和多轮对话。
- 隐私：关闭 DeepSeek 后，抓包/日志确认没有模型云请求或聊天内容外发。

## 6. 接入门槛

在真实 Android 设备测试前，不宣称“支持普通中端机”。建议质量验收目标（待基准测试验证）：

- 可用设备上本地模型连续 20 轮不崩溃；
- 首次加载后首 token 延迟和生成速度达到可接受交互水平；
- 峰值内存留有足够系统余量，不触发 LMK 或明显卡顿；
- 项目中文聊天测试集达到至少 80% 可用建议；
- 事实、推测、未知不混淆；
- 飞行模式可用，DeepSeek 关闭时无云端请求。

## 7. T018 运行时接入记录（代码已写入，尚未构建验收）

- 新增 `LocalModelRuntime.kt`，使用专用单线程执行器和互斥锁串行化 Engine、Conversation 的初始化、生成和释放。
- 初始化通过后台协程执行；默认 CPU 后端，保留 GPU 后端入口；创建 Conversation 时设置简体中文军师系统指令。
- 使用 LiteRT-LM Kotlin Flow 流式接口接收生成内容；取消生成时保留协程取消语义。
- 释放顺序固定为 Conversation 在先、Engine 在后；初始化失败不把未初始化成功的 Engine 标记为可用。
- 首页增加用户主动选择 `.litertlm` 文件的导入入口，复制到应用私有目录并通过临时文件替换，导入后尝试加载；没有自动下载或上传模型。
- `LocalAiEngine.analyze` 在本地大模型已就绪时优先调用 LiteRT-LM，并将当前联系人档案和聊天上下文作为提示；模型未加载或生成失败时继续走现有离线规则分析。
- 当前默认导入后使用 CPU 后端。GPU 兼容性、模型文件完整性/格式兼容、实际内存占用和生成质量仍需设备测试。
- **验证边界：**以上为源码实现状态，不等于 Gradle 构建通过、APK 已安装或真机推理通过。本记录不把尚未取得的 CI 结果标为成功。

## 8. T019/T020 性能保护与上下文隔离记录（代码实现，待构建/设备验证）

- T019：模型加载前读取 Android `ActivityManager.MemoryInfo`。系统处于 low-memory 或可用内存低于 1.5 GiB 时阻止加载，提示用户释放内存；总内存低于 6 GiB 或可用内存低于约 2.2 GiB 时显示风险提示而不是声称设备兼容。
- T019：记录模型加载耗时、首次输出片段延迟、生成总耗时和输出片段数；这些是端侧实际运行指标，不以公开设备基准替代用户手机测试。
- T020：每个联系人使用独立 Conversation；切换联系人时先关闭旧会话再创建新会话，防止不同联系人的历史对话互相污染。
- T020：单联系人会话最多保留 8 次生成；达到上限后重建会话，并由当前聊天快照提供最近上下文，限制历史无限增长。
- 无法可靠识别联系人时，每次生成使用一次性会话键，不将未知聊天持久并入其他联系人会话。
- 当前上下文仍以每次读取到的聊天快照为主，尚未做精细增量消息压缩；后续以实际聊天页面和长会话测试优化。

## 9. 构建工具兼容性修复

- 初次接入 LiteRT-LM 0.21.0 时，旧 D8 在 dex 阶段报错：`Unsupported class file major version 69`，因此该次构建失败。
- 将 Android Gradle Plugin 升级到 9.1.1、Gradle 升级到 9.3.1，并迁移 Android 模块使用 AGP 内置 Kotlin，目标是使用新版 D8/R8 处理依赖字节码。
- 此次工具链升级仍需以更新后的 GitHub Actions 构建结果为准；若出现 AGP DSL 或插件兼容错误，继续按构建日志修复。

## 10. 参考资料

- LiteRT / LiteRT-LM 官方概览：https://developers.google.com/edge/litert
- LiteRT-LM Android Kotlin 集成示例：https://github.com/google-ai-edge/litert-samples/tree/main/skills/android/litert-lm
- LiteRT-LM Gemma 4 E2B-it 模型卡与设备实测：https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm
- LiteRT-LM Qwen3-0.6B 起始模型：https://huggingface.co/litert-community/Qwen3-0.6B
- MLC-LLM Android 构建要求：https://llm.mlc.ai/docs/deploy/android
- llama.cpp Android 构建说明：https://github.com/ggml-org/llama.cpp/blob/master/docs/build.md
