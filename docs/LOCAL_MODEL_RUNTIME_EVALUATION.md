# 本地语言模型运行时评估（T017）

更新日期：2026-12-29  
决策策略：质量优先（quality）  
状态：方案评估完成；尚未接入运行时，也未在目标 Android 真机完成性能验收。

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

### A. Qwen3-4B mixed INT4（质量优先候选）

- LiteRT-LM 格式，模型文件约 2.17 GiB，标注上下文 4096。
- 社区实测在 Galaxy S26 / Snapdragon 8 Elite Gen 5 / LiteRT-LM 0.19.0 GPU OpenCL 上，解码约 19.5 token/s。
- 其他机型的峰值内存和速度差异较大；不能把旗舰机结果外推到普通中端机。
- 8GB 手机不默认保证可运行；需先做峰值内存、温升、连续对话和后台切换测试。

### B. Qwen3-1.7B INT8 / INT4（低内存基线）

- INT8 文件约 1.67 GiB；INT4 文件约 932 MiB；标注上下文 4096。
- 社区公开的 Pixel 8a GPU 测试中，INT8 解码约 14.8 token/s，INT4 约 19.5 token/s；对应测试条件和量化方式不同。
- 社区随机抽取的 100 道 MMLU 样本中，INT8 得分 72，INT4 得分 64；样本规模有限，不能当作完整模型质量排名。
- 作为普通手机上的对照基线，INT8 优先于 INT4；最终仍需用本项目中文社交场景测试集验证。

## 4. 初步技术决策

1. 首选运行时：LiteRT-LM Kotlin API。
2. 先做独立 benchmark 分支/模块，不直接替换 LocalAiEngine，也不在本次把大模型依赖塞入主 APK。
3. 质量候选：Qwen3-4B mixed INT4；内存基线：Qwen3-1.7B INT8。两者先在实际设备对比，未完成对比前不锁定最终模型。
4. 模型文件由用户明确选择下载；展示文件大小、所需存储、模型来源、网络流量提示和删除入口。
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

## 7. 参考资料

- LiteRT / LiteRT-LM 官方概览：https://developers.google.com/edge/litert
- LiteRT-LM Android Kotlin 集成示例：https://github.com/google-ai-edge/litert-samples/tree/main/skills/android/litert-lm
- LiteRT-LM Qwen3-1.7B 模型卡与设备实测：https://huggingface.co/litert-community/Qwen3-1.7B
- LiteRT-LM Qwen3-4B 模型卡与设备实测：https://huggingface.co/litert-community/Qwen3-4B
- MLC-LLM Android 构建要求：https://llm.mlc.ai/docs/deploy/android
- llama.cpp Android 构建说明：https://github.com/ggml-org/llama.cpp/blob/master/docs/build.md
