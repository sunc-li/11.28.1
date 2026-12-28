# Grok Social AI 助手

一个采用 Kotlin + Jetpack Compose 构建的原生 Android 社交沟通辅助应用，采用可扩展模块结构。

## 已实现
- 原生 Android 应用外壳与独立 core:feature-api 功能注册接口。
- AI 对话：支持 xAI Grok 默认地址，以及兼容 OpenAI Chat Completions 的 HTTPS 服务。
- AI 服务配置：用户在应用内填写 endpoint、model、API Key；密钥使用 Android Keystore AES-GCM 加密后保存在本机。
- 本地聊天记录：查看、编辑用户消息、删除单条记录、清空全部记录。
- 社交沟通快捷场景：对话复盘、模拟练习、表达润色、语气解读、社交动态建议、行为模式复盘、成长计划和边界友好的社交策略。
- 照片建议：通过 Android 系统照片选择器选择图片，压缩后作为多模态输入发送给已配置的视觉模型；不会在用户未选择时读取相册。
- 屏幕文字辅助：只有用户在 Android 系统设置中主动启用无障碍服务后才读取非输入框文字；内容只保存在本机，可查看和清除。
- 悬浮助手：用户单独授予悬浮窗权限后显示入口，点击可返回应用。
- GitHub Actions 自动构建 Debug APK 并上传构建产物。

## AI 服务配置
1. 安装 APK 并打开应用。
2. 进入“AI 服务设置”。
3. 默认 xAI endpoint 为 https://api.x.ai/v1/chat/completions，模型默认 grok-3-mini。
4. 填入你自己的 API Key 并保存。
5. 可替换为其他兼容 OpenAI Chat Completions 的 HTTPS endpoint 与模型名称。

API Key 不应写入源码、GitHub 仓库或聊天消息。应用使用 Android Keystore 对本地密钥加密；用户发送对话后，所选聊天内容会传输到配置的 AI 服务以生成回复。网络连接只允许 HTTPS。

## 权限与隐私
- 网络权限仅用于向用户配置的 AI 服务发送请求。
- 无障碍服务默认关闭；用户必须在 Android 系统设置中主动授权。服务过滤可编辑/密码字段，并将可访问文字保存在本机。
- 悬浮窗权限需用户单独授权。
- 聊天记录、屏幕上下文和 API Key 均保存在本机；卸载应用会清除应用私有数据。
- 屏幕文字不会自动附加到 AI 请求，用户需要点击“将屏幕文字加入输入框”后再主动发送。
- 照片只在用户通过照片选择器选择并点击发送后传给 AI 服务；图片在本地缩放压缩后以请求数据发送，不会作为聊天历史文件长期保存。

## 架构与构建
新增功能建议放入独立 Gradle module，并实现 FeatureModule，通过应用层注册表登记。AI 网络适配与 UI 分离，便于以后增加模型供应商、语音、图片和同步模块。

构建环境：JDK 17、Android SDK 35、Gradle 8.9。
```bash
gradle --no-daemon :app:assembleDebug
```
APK 输出：app/build/outputs/apk/debug/app-debug.apk

## 当前验证边界
GitHub Actions 可验证编译与 APK 打包；仍需在真实 Android 设备上验证不同厂商的无障碍服务、悬浮窗权限和实际 AI 服务商账号/额度。Debug APK 不是 Google Play 发布签名版本。