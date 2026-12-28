# Grok Social AI 助手

Grok Social 是一款 Android 悬浮聊天分析助手的开发项目。当前 0.4.0 是调试版本，不应视为完整功能版本。

## 当前实现

- 用户开启 Android 无障碍服务后，尝试读取当前应用通过 Accessibility API 暴露的文字。
- 对读取到的文字执行本机关键词/规则分析，给出有限的语气提示和回复模板；这不是大语言模型。
- 用户允许“显示在其他应用上层”后，显示可拖动、可关闭的半透明悬浮面板，自动刷新分析摘要。
- 面板以外区域应可继续操作底层聊天应用。

## 当前未实现

- 麦克风语音转写。
- 其他应用内部播放音频捕获与转写。
- MediaProjection 屏幕捕获和字幕 OCR。
- DeepSeek/ChatGPT 等云端大模型接入。
- 所有应用、所有音频和电话通话内容的完整识别。
- 多品牌 Android 真机兼容性验证。

Android 对跨应用音频捕获有严格限制：MediaProjection 和 AudioPlaybackCapture 仍受系统授权、音频用途和来源应用策略约束；通话/语音通信流及受保护内容可能不可捕获。不能承诺“所有声音百分之百识别”。

## 权限

当前版本必须由用户手动开启：
1. Android 无障碍服务：读取目标应用开放给 Accessibility API 的文字。
2. 显示在其他应用上层：显示悬浮分析面板。

麦克风和 MediaProjection 屏幕捕获当前尚未实现，因此 0.4.0 不应要求用户开启这两类权限。后续加入语音/字幕识别时再通过 Android 系统授权流程申请。

## 用户手册

详细安装步骤、权限用途、识别边界和故障排查见 [USER_MANUAL.md](USER_MANUAL.md)。

## 构建

环境：JDK 17、Android SDK 35。

    gradle --no-daemon :app:assembleDebug

APK 输出：app/build/outputs/apk/debug/app-debug.apk。GitHub Actions 编译成功只证明代码通过构建，不代表设备上所有权限、悬浮窗和识别链路已完成真机测试。
