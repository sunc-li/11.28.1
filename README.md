# Grok Social AI 助手

Grok Social 是一款 Android 全局悬浮聊天分析助手。0.5.0 是新增 OCR、麦克风语音和可选 DeepSeek 分析后的开发测试版本。

## 已写入代码的功能

- 用户开启 Android 无障碍服务后，尝试读取当前应用通过 Accessibility API 暴露的文字。
- 可拖动、可关闭的半透明悬浮面板，面板外触摸继续透传到底层应用。
- 本机离线规则分析，提供多角度信号提示和自然、温和、轻松三种回复候选；明确不是大语言模型。
- 用户主动授权 MediaProjection 后，使用 ML Kit 中文识别当前屏幕可见文字（OCR）。
- 用户主动开启麦克风后，进行实时中文语音识别；设备支持时优先使用端侧识别，否则回退系统语音识别服务。
- 用户自备 DeepSeek API Key、加密保存并主动打开云端开关后，才使用 DeepSeek Chat 进行分析；默认关闭，并加入请求节流以降低重复费用风险。

## 尚未实现或不能保证的功能

- Android 内部播放音频的直接捕获与转写尚未接入。
- 电话通话、VOICE_COMMUNICATION、受保护音频或禁止录制的应用声音不能保证捕获。
- 无障碍无法读取未向 Android Accessibility API 开放的文字；OCR 也受安全窗口、画质、遮挡和滚动速度影响。
- 尚未完成微信、QQ、语音社交软件等多应用、多品牌 Android 真机兼容性验证。
- 尚未完成与 Jev/狗头军师的系统化同场景对比测试。

Android 跨应用音频捕获受到系统授权、音频用途和来源应用策略限制，不能承诺“所有声音百分之百识别”。

## 首次权限

1. 无障碍服务：由用户在 Android 设置中开启，用于读取应用开放的可访问文字。
2. 显示在其他应用上层：由用户在系统设置中允许，用于悬浮面板。
3. 屏幕 OCR：使用时通过 Android MediaProjection 系统弹窗逐次授权。
4. 麦克风语音：首次开启时请求 RECORD_AUDIO，前台通知显示监听状态，并提供停止按钮。
5. DeepSeek 云端：默认关闭；用户填写密钥并主动开启才会上传识别文字，可能产生 API 费用。

## 用户手册

安装步骤、权限用途、隐私边界和故障排查见 [USER_MANUAL.md](USER_MANUAL.md)。

## 构建

环境：JDK 17、Android SDK 35。

    gradle --no-daemon :app:assembleDebug

APK 输出：app/build/outputs/apk/debug/app-debug.apk。CI 编译成功只证明代码通过构建，不代表所有设备上的权限、OCR、语音识别和悬浮窗都已完成真机验证。
