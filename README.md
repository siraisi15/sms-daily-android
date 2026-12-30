# 短信日报

基于 [Fossify Messages](https://github.com/FossifyOrg/Messages) 的 Android 短信应用，当前项目版本为 v0.5。支持双卡文本收发、短信分类日报、批量删除和可选的 AI 摘要。

- **日报** 按日期和类别查看明细。长按短信进入多选，可全选或取消全选。确认删除会移除系统短信。
- **信息** 直接使用通讯录显示名，输入框左侧可切换 SIM 卡。
- **短信助手** 快递、收支及清理候选在本机处理。点顶部模型名进入设置，可以配置接口、密钥、自定义提示词和预算。用量费用为本机估算。
- **验证码清理** 在「短信助手 → AI 模型设置 → 本机清理」开启。默认关闭。启用后，新收到且符合规则的验证码短信将在约 5 分钟后永久删除，未读短信也会删除。后台限制可能导致延迟。

## 数据与隐私

摘要会把选中的脱敏正文发送给所选模型服务商，正文仍可能包含商户、金额、地点等个人信息。默认开启发送前预览，发送前可展开完整请求核对。请在设备上配置自己的密钥。

## 构建

使用 JDK 17 和 Android SDK 36，配置 ANDROID_HOME 或本地 local.properties。在项目根目录运行以下命令，首次构建需下载依赖。

```powershell
.\gradlew.bat :app:assembleFossDebug
```

Linux 或 macOS 使用 `./gradlew :app:assembleFossDebug`。调试包输出到 `app/build/outputs/apk/foss/debug/`，包名为 `org.fossify.messages.debug`。本仓库不含签名私钥和 APK。在其他环境生成的调试签名可能与原设备安装版本不同。

## 开发与验收

[开发交接](AGENTS.md) 包含模块索引、原开发机的环境示例和测试命令。[v0.5 验收记录](RESULT.md) 包含合成数据测试结果及已知限制。请只在隔离模拟器上执行短信写入和删除测试。

本项目沿用上游 [GNU GPL v3 许可证](LICENSE)。
