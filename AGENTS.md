# 短信日报 · 开发交接

**当前本地交付为 v0.5.1 会话排序修复版，原开发机工程根目录为 `D:\Projects\SMS-v05-integration`。** 新会话先读本文件，再按本次需求打开源码和 [RESULT.md](RESULT.md)。这里只记录已实现行为和用户偏好。用户新提出的需求优先，历史问题不等于待办。

## 交付状态

- v0.5.1 详情见 [验收记录末节](RESULT.md)。应用内仍显示 v0.5，基线包保留。排查接收问题时，先区分系统是否投递到 SmsReceiver、是否写入收件箱、会话时间是否为零。排序修复与后台唤醒分开验证。努比亚真机允许关联启动后，已通过一次卡 2 进程退出收信测试。

- 已用 ADB 保留数据覆盖安装到努比亚 Z70 Ultra（NX733J），回读 APK 哈希一致。交付时仍持有默认短信角色，`ZTE_WRITE_MSG` 为 allow。真机后台清理是否准时、真实模型回答质量尚待用户体验。
- v0.5 基线包 `artifacts/SMS-v05-integration-foss-debug.apk` 的 SHA-256 为 `C684D26FD0AB42A6946EDE17CE1A32983A4BDB38D7598C80DED5FE6EA07F49A1`。[签名和包信息](verification/package.txt) 中有证书指纹。v0.5 是项目版本，Android 仍显示 `1.10.3`、versionCode 27，包名 `org.fossify.messages.debug`。核验安装结果要看 APK 哈希。
- 基于 Fossify Messages 的 Android 工程。保留 [LICENSE](LICENSE) 和上游声明。前一版在 `D:\Projects\SMS-v04-integration`，旧版验收资料在 `D:\Projects\SMS-v04-review`。不要把 v0.4 只发送分类计数的旧断言套回 v0.5。
- 用户习惯用中文沟通，关注额度。优先复用已有实现，少输出大段日志。之前常由 DeepSeek 开发、Codex 设计和复核，也可独立完成。后台用命令行做事，电脑桌面和真机点按交给用户。安装按当次授权执行，旧版安装许可不能当作以后每版的自动授权。

## 从哪里改

下表中 Java 文件位于 [daily](app/src/main/java/org/fossify/messages/daily/)，Kotlin 路径相对于 [messages](app/src/main/kotlin/org/fossify/messages/)。日报和助手大部分布局直接用 Java 创建。**两个 MainActivity 分别控制日报和会话列表。**

| 需求 | 首先查看 | 当前行为 |
| --- | --- | --- |
| 启动、底栏 | `activities/SplashActivity.kt`、`Navigation.java`、`Glyph.java` | 默认打开日报。底栏从左到右是日报、信息、短信助手。滚动隐藏时一并释放底栏占位。 |
| 日报与分类 | `MainActivity.java`、`Report.java` 的 `decide` | 今天、昨天、近 7 天。匹配规则有先后顺序，改分类时一起复测助手。 |
| 明细删除 | `MessageDialog.java`、`daily/InboxDeletion.kt` | 长按多选，全选框与条目对齐，再点取消全选。确认后按单条身份删除系统短信，更新本地缓存和统计。 |
| 皮肤与日夜 | `SkinActivity.java`、`Skin.java`、`Palette.java`、`daily/DailyTheme.kt` | 日报齿轮进入皮肤设置，兼顾跟随系统与自定义配色。 |
| 信息、联系人、双卡 | `activities/MainActivity.kt`、`activities/NewConversationActivity.kt`、`activities/ThreadActivity.kt`、[输入栏 XML](app/src/main/res/layout/layout_thread_send_message_holder.xml) | 联系人单选，直接显示系统通讯录名称，选择页无头像。文本发送，左侧选卡、右侧发送。双卡收发曾由用户真机验证。 |
| 助手页面与模型设置 | `AssistantActivity.java`、`AssistantContent.java`、`AssistantSettingsActivity.java`、`AssistantPrefs.java` | 底栏最右四芒星 → 点顶部模型名称或助手首页齿轮 → AI 模型设置。自定义提示词只有一个多行输入框，最多 2000 字。 |
| 查询与脱敏 | `AssistantIntents.java`、`SummaryQuery.java`、`SmsInbox.java`、`SmsSanitizer.java`、`SensitiveContent.java`、`PromptBuilder.java` | 先本机确定时间、主题或关键词，再准备模型请求。跳过验证码正文，隐藏长号码和取件码，保留短尾号、金额、余额、商户和地点。 |
| 快递、收支、清理 | `ParcelParser.java`、`LedgerParser.java`、`AssistantActivity.java` | 本地快捷入口。快递卡片可复制取件码、按短信 ID 看原文。智能清理复用明细多选确认。 |
| 接口、历史和费用 | `ModelGateway.java`、`Endpoint.java`、`ModelCatalog.java`、`SecretVault.java`、`ConversationHistory.java`、`ModelPricing.java`、`UsageLedger.java`、`UsageStore.java` | 各次请求锁定费率，金额是本机估算区间。改价不追溯，旧账不确定时显示未知。打开历史不触发请求。 |
| 验证码自动删除 | `receivers/SmsReceiver.kt`、`OtpPolicy.java`、`daily/OtpExpiryService.kt`、`daily/InboxDeletion.kt`、`helpers/NotificationHelper.kt` | **AI 模型设置 → 隐私保护下方的本机清理**。默认关，开启需确认。进程内计时器和持久化 JobScheduler 配合。 |

## 需要保持的边界

1. 「近一周摘要」包括今天及前 6 个自然日，按手机时区计算。普通摘要未指定日期时默认近 7 天，单次不超过 93 天。最多选最近 100 条符合条件的正文，单条约 1200 字，总量约 24000 字。普通聊天不自动带入整个收件箱。时间和主题靠规则解析，范围有误先看路由及预览。
2. 摘要会把脱敏正文发给用户选定的服务商，正文仍可能包含个人信息。发送前预览默认开启、详情折叠，展开内容与实际请求使用同一份文本。[折叠预览](verification/week.png) · [展开预览](verification/week-full.png) · [设置页](verification/settings.png)。只用合成数据验收，不把真机短信、号码、API Key、签名私钥放进仓库、报告、日志或交接聊天。付费调用和向外发送真实数据按当前授权范围处理。
3. 密钥由 Android Keystore 保护，切换服务商或地址时清除。自定义提示词、用户问题也走脱敏。短信是供模型分析的数据，模型不能操作手机。快递、收支、清理历史只存类型和时间，成功的模型回答会保留在本机历史。
4. 自动清理仅对开启后新入库且符合严格规则的验证码生效，5 分钟后未读也会永久删除。关闭取消待办，不追扫历史。不要用宽松的摘要过滤规则决定删除。执行时复核开关、默认角色、锁定状态、ID、会话、时间、正文和收件箱类型。跳过锁定、取件等混合短信。省电或停进程可能延迟。真机不代发、不试删，删除回归使用隔离模拟器。

## 本机复建与回归

以下命令按顺序在同一 PowerShell 会话运行。先确认当前工程，若另开版本副本则同步改工作路径。旧目录 `SMS-v03-draft` 中仍有在用的 SDK、Gradle 缓存和调试签名，迁移时不要漏掉。

```powershell
Set-Location -LiteralPath 'D:\Projects\SMS-v05-integration'
$base = 'D:\Projects\SMS-v03-draft\build-env'
$env:JAVA_HOME = 'D:\Projects\SMS-Agent\work\jdk-17.0.21.1+2'
$env:ANDROID_HOME = "$base\sdk"
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$env:ANDROID_USER_HOME = "$base\android-user"
$env:GRADLE_USER_HOME = "$base\gradle"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
$bt = "$env:ANDROID_HOME\build-tools\36.0.0"
$adb = "$env:ANDROID_HOME\platform-tools\adb.exe"
Get-Location
```

纯 Java 测试在 [tests](tests/) 中，用 JDK 17 直接跑。Android 组件和 Kotlin 路径还需构建与模拟器测试。

```powershell
$src = 'app/src/main/java/org/fossify/messages/daily'
$classes = Join-Path $env:TEMP ("sms-tests-" + [guid]::NewGuid())
New-Item -ItemType Directory -Path $classes | Out-Null
$pure = (Get-ChildItem $src -Filter '*.java' | Where-Object {
    -not (Select-String -LiteralPath $_.FullName -Pattern '^import (android|org.json|androidx)' -Quiet)
}).FullName
$tests = (Get-ChildItem tests -Filter '*.java').FullName
javac -encoding UTF-8 -d $classes $pure $tests
if ($LASTEXITCODE) { throw '编译测试失败' }
foreach ($file in $tests) {
    $name = [IO.Path]::GetFileNameWithoutExtension($file)
    java '-Dfile.encoding=UTF-8' -ea -cp $classes "org.fossify.messages.daily.$name"
    if ($LASTEXITCODE) { throw "$name 失败" }
}
```

当前基线为 AssistantLogicTest 337 项、AssistantV5Test 79 项、ParcelCases 10 例，另有 ReportTest 和 PaletteTest。[结果](verification/tests.txt)。新增带 Android 依赖的类时检查上述筛选条件。

```powershell
.\gradlew.bat --offline --rerun-tasks :app:assembleFossDebug --console=plain
if ($LASTEXITCODE) { throw '离线构建失败' }
$apk = 'app/build/outputs/apk/foss/debug/messages-27-foss-debug.apk'
& "$bt\apksigner.bat" verify --verbose --print-certs $apk
if ($LASTEXITCODE) { throw '签名验证失败' }
& "$bt\zipalign.exe" -c 4 $apk
if ($LASTEXITCODE) { throw '对齐验证失败' }
Get-FileHash -LiteralPath $apk -Algorithm SHA256
& "$bt\aapt.exe" dump permissions $apk
```

如修改了 versionCode 或输出文件名，在 `app/build/outputs/apk/foss/debug/` 找新产物。覆盖前核对包名和签名证书。重建 APK 的 ZIP 排列可能改变哈希，应拿本次交付文件与安装后回读文件比对。

## 验收与交付

- 历史模拟器目录为 `D:\Projects\SMS-v05-work\avd`，AVD 名 `v05test`，API 35。优先无窗口运行。每次先用 `& $adb devices -l` 确认目标，模拟器测试始终指定模拟器序列号。禁止把模拟短信注入、清数据或删除用例发到真机。
- 摘要回归建议加入一条范围外短信、银行消费、带连字符取件码和验证码。输入「近一周摘要」，对照展开预览，再取消，确认未扣费且没有空答案历史。检查 `12-345678` 可完整复制且脱敏后没有残余后缀。
- 自动删除回归同时测试两条普通验证码、锁定验证码、旧短信和取件提醒。分别验证关停取消、5 分钟前保留、到时仅删除目标，并检查通知与会话缓存。[计时证据](verification/expiry-timing.txt)
- 获得本次安装授权后，按 `& $adb -s $serial install -r $apk` 保留数据覆盖。若签名冲突，先核对调试证书，勿直接卸载。努比亚若出现「无法保存消息」，除默认短信角色外还要排查 `ZTE_WRITE_MSG`。避免记录或分享设备标识和短信内容。
- 努比亚「前台能收、退出进程后漏收」要单独测。掌心管家 → 工具 → 应用管控 → 按应用 → 信息（确认是本项目安装包），检查自启动和关联启动。可用 `adb -s <设备> shell dumpsys AutoLaunch -p org.fossify.messages.debug` 只读核对策略。仅有默认短信角色、允许写短信或省电白名单不代表系统一定会唤醒应用。
- 验证时先让应用退到后台，确认进程已退出且 `stopped=false`，再由用户从另一台手机发普通测试短信。不要用「强行停止」模拟进程回收。检查系统投递时间、进程启动、收件箱入库及通知，最后打开会话列表检查排序。只记录必要的状态，不收集正文或号码。
- 新 APK 另命名保存到 `artifacts/`，在 `verification/` 保存脱敏证据，更新 `RESULT.md` 和本文件顶部的版本、路径、哈希、已测与未测范围。用户偏好简明交付，明确是否已装机。

下次可直接对 AI 说「先读工程根目录的 AGENTS.md 和 RESULT.md，基于当前交付版继续，具体需求见本条消息。」

