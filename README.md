# Grok Social AI 助手

一个 Kotlin + Jetpack Compose 原生 Android 应用：在用户授权后读取当前聊天界面向 Android 无障碍服务开放的文字，并使用本机大语言模型生成实时沟通建议。

## 产品工作方式

1. 安装并打开应用。
2. 首次使用时下载一次本地 Qwen3 0.6B INT4 模型（约 332 MB）；无需 API Key、AI 服务地址或用户配置模型供应商。
3. 在 Android 系统设置中主动开启屏幕文字辅助权限，并允许显示在其他应用上层。
4. 点击“启动悬浮实时助手”。
5. 打开支持的聊天应用。检测到可访问文字变化后，应用会短暂防抖并在手机本地分析；悬浮卡片显示分析摘要，点击卡片可查看详情。

## 本地 AI 与网络

- 推理运行在设备本机，使用 Google LiteRT-LM Android Kotlin runtime。
- 默认模型：litert-community/Qwen3-0.6B-int4 的 qwen3_0.6b_nothink_q4_block32_ekv1280.litertlm，INT4 量化，约 332 MB，Apache-2.0。
- 模型只在首次使用时从 Hugging Face 下载到应用私有目录；下载完成后推理不需要网络，也不会把聊天文字发送到云端 AI 服务。
- 本地模型会占用较多内存（约 1 GB 级别，因设备而异）。低内存设备可能无法稳定运行。
- 模型下载失败可重试；模型文件只保存在应用私有存储中。

## Android 权限和识别边界

- 无障碍服务默认关闭，必须由用户在 Android 系统设置中主动开启。
- 悬浮窗需要单独授权。
- 只读取目标应用通过 Android Accessibility API 暴露的非输入框文字；密码和可编辑输入框会被排除。
- 部分聊天应用、加密页面、自绘界面或受保护窗口可能不开放聊天文字，因此不能承诺所有应用和页面都能识别。
- 屏幕识别文字和 AI 分析结果只保存在本机。用户可以在应用中清除。
- 目前自动分析以可访问文本变化为触发条件；后续仍需在多种 Android 品牌和聊天应用真机验证误触发、漏识别和耗电情况。

## 工程架构

- core:feature-api：模块化功能注册接口。
- app：Compose UI、无障碍文字读取、悬浮窗和本地模型推理。
- LocalAiEngine：模型首次下载、初始化和本地推理封装。
- ScreenReaderService：监听屏幕文字变化，防抖后调用本地模型。
- OverlayService：在其他应用上层显示实时分析摘要。

## 构建

构建环境：JDK 17、Android SDK 35、Gradle 8.9。

    gradle --no-daemon :app:assembleDebug

APK 输出：app/build/outputs/apk/debug/app-debug.apk。

GitHub Actions 在 push 到 main 或 PR 时自动编译并上传 Debug APK。CI 编译成功不等于完成所有 Android 真机兼容性测试；正式发布还需要签名配置。
