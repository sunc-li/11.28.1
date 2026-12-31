# Persistent test signing（仅安全配置后生效）
此前 GitHub 临时 runner 各自生成 debug 签名，旧 APK 无法覆盖安装。现 CI 支持使用项目所有者安全保管的固定 PKCS#12 签名密钥与证书 SHA-256，构建后强制核对签名。需在 GitHub 仓库 Settings → Secrets and variables → Actions 一次配置以下秘密（不在聊天或代码中填写）：GROK_SIGNING_KEYSTORE_B64、GROK_SIGNING_STORE_PASSWORD、GROK_SIGNING_KEY_ALIAS、GROK_SIGNING_KEY_PASSWORD、GROK_SIGNING_CERT_SHA256。所有字段均无时明确使用临时 debug 签名；部分字段缺失或指纹不符则 CI 失败。构建密钥只临时写入 runner 并清理，不上传到 APK artifact 或提交代码。

注意：如果原版签名密钥不可恢复，首次换成长期密钥安装需清理旧安装（先备份资料），之后同包名和签名、递增版本号才能保留数据自动覆盖。固定密钥尚未配置，不能把支持流程当成已经解决签名。
