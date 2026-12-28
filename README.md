# Grok Social AI 助手

一个采用 Kotlin + Jetpack Compose 构建的原生 Android 社交沟通辅助应用。

## 当前基础版本
- 模块化功能注册接口（`core:feature-api`），便于持续增加独立功能。
- Compose 主界面与本地聊天记录查看、清空。
- 用户主动开启 Android 无障碍服务后，读取当前窗口可访问的非输入框文字；过滤密码/可编辑字段，不上传服务器。
- 用户授权悬浮窗权限后显示悬浮助手入口。
- GitHub Actions 自动构建 Debug APK 并保存为构建产物。

## 架构扩展
新增功能建议采用独立 Gradle module，并实现 `FeatureModule`；通过应用层注册表登记。网络 AI、语音、同步等能力应作为独立适配层，避免与 UI 和本地数据耦合。

## 构建
需要 JDK 17、Android SDK 35 和 Gradle 8.9：
```bash
gradle --no-daemon :app:assembleDebug
```
APK 输出：`app/build/outputs/apk/debug/app-debug.apk`

## 隐私与安全
- 屏幕文字读取不是默认开启；必须由用户在 Android 系统无障碍设置中主动授权。
- 屏幕文字仅保存在本地应用偏好设置中，不自动上传。
- 不读取密码/可编辑输入框。
- 悬浮窗需要用户单独授予系统权限。
- 当前对话回复为本地占位提示，尚未连接真实 AI API；接入服务前需要明确配置提供商与密钥管理方案。
