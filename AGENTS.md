# AGENTS.md — 给接手的 AI Agent 的项目说明

> 读这一份就能接管本项目。最后更新 v3.40（2026-12-03）

## 这是什么

**Violet Toolbox**：纯本地、无广告、面向 Android 手机与小米平板 8 自适应的淡紫 16-bit 像素看板娘个人效率工具箱（壁纸轮播 + 记事待办/全屏备忘录 + 自动记账与待确认暂存 + 主题设置）。
个人自用项目，不发布到应用商店，APK 用调试证书签名。

- 仓库：https://github.com/mashiro-080/wallpaper-rotator
- 本地工程：`D:\bizhiruanjian`（Windows）
- 包名：`com.pad8.wallpaper`　应用名：Violet Toolbox

## 环境（重要，别重复踩坑）

| 项 | 情况 |
|---|---|
| 操作系统 | Windows 11，PowerShell 5.1（不是 PS7） |
| 系统 PATH | **没有** java / gradle / adb；工具链全在 `D:\bizhiruanjian\tools\` |
| JDK | `tools\jdk17\jdk17.0.21_0`（Amazon Corretto 17） |
| Android SDK | `tools\android-sdk`（platform 35 / build-tools 35.0.0 / platform-tools） |
| Gradle | `tools\gradle-8.9`，`GRADLE_USER_HOME=tools\gradle-home` |
| GitHub | SSH 走 443：`~/.ssh/config` 已配 `HostName ssh.github.com / Port 443`（22 端口被本机代理拦） |
| Google Maven | 直连不可达，`settings.gradle.kts` 用的是阿里云镜像 |
| curl / schannel | 本机 curl 的 TLS 不可用；需要下载时用 Node 脚本（`tools\get.js` 就是为此写的） |

### 构建命令（唯一可靠的方式）

```powershell
$root = 'D:\bizhiruanjian'
$env:JAVA_HOME = "$root\tools\jdk17\jdk17.0.21_0"
$env:GRADLE_USER_HOME = "$root\tools\gradle-home"
$env:ANDROID_HOME = "$root\tools\android-sdk"
Set-Location $root
& "$root\tools\gradle-8.9\bin\gradle.bat" assembleRelease --console=plain
```

产物：`app\build\outputs\apk\release\app-release.apk`。
或直接用 `build.bat assembleRelease`（内部已设好环境变量）。

### 验证 APK 的固定动作

```powershell
$bt = "$root\tools\android-sdk\build-tools\35.0.0"
& "$bt\aapt2.exe" dump badging "$apk" | Select-String 'versionCode'
& "$bt\apksigner.bat" verify --print-certs "$apk"
```

## 代码结构

全部在 `app/src/main/java/com/pad8/wallpaper/`：

| 文件 | 职责 |
|---|---|
| `MainActivity.kt` | 入口，`ThemeHolder.load()` + `BiZhiTheme { AppScreen() }` |
| `Ui.kt` | 全部 Compose 界面（壁纸/分组/设置三页 + 弹窗 + 导航骨架），约 1800 行，改主界面看这里 |
| `MemoData.kt` | 记事仓库（`MemoRepo`，`AtomicFile` 原子写入 + 内存缓存）、待办/备忘/分类模型、`TodoWidgetPrefs` |
| `MemoUi.kt` | 「记事」页（待办 + 图文备忘录 + 分类标签 + 弹窗）与设置页待办小组件外观设置卡 |
| `TodoReminder.kt` | 待办定时通知提醒（`AlarmManager` + `TodoReminderReceiver`） |
| `TodoWidget.kt` | 桌面待办小组件（2×2 / 4×2 / 2×4）、两段式勾选过渡、局部壁纸联动虚化、`QuickAddTodoActivity` |
| `BillData.kt` | 记账仓库（`BillRepo`、`AtomicFile`、整数分金额、多账本独立副本、入账确认防重、商户清洗/记忆、JSON 备份）、`BillPrefs` |
| `BillCapture.kt` | 微信/支付宝支出通知监听 + 可选无障碍精准识别 + 捕获分发器 + 模式 A 悬浮确认卡片（`BillQuickConfirmActivity`） |
| `BillUi.kt` | 第 5 Tab「记账」流水筛选、版本 1 柔和卡片风 4 档时间统计（环形图 + 动态柱状图 + 大类细化全览/下钻）与设置页记账管理卡 |
| `Data.kt` | 壁纸库（文件+JSON）、分组、`Prefs` 所有设置项 |
| `Engine.kt` | 裁剪/写壁纸、轮换、闹钟调度、接收器、权限辅助 |
| `Widget.kt` | 两种桌面小组件 + 点击接收器 |
| `Theme.kt` | 10 种强调色、浅/深/跟随系统、`ThemeHolder` |
| `DeviceProfile.kt` | 手机/平板判定（`smallestScreenWidthDp >= 600`） |
| `IdleSwitchJobService.kt` | 设备空闲时才执行的补切换 |
| `Log.kt` | 运行日志（`filesDir/app_log.txt`，可复制） |

数据布局见 `docs/ARCHITECTURE.md`。

## 硬性约束（违反会出事）

1. **不要用 PowerShell 的 `Set-Content`/`-replace` 改写含中文的 `.kt` / `.kts` 文件**——PS 5.1 会按 ANSI 读、写成乱码，曾把 `app/build.gradle.kts` 里的 `signingConfig` 行吞成注释，编出未签名包。改代码用读写文件的工具，或用 .NET `File.WriteAllText` + `UTF8Encoding($false)`。
2. `local.properties`（含本机 SDK 路径）、`tools/`（2.6 GB）、`dist/`、`backup/` 都已在 `.gitignore`，不要提交。
3. APK 不进 git，走 GitHub Releases。
4. 提交前必须能 `assembleRelease` 通过，并检查 `apksigner verify` 正常。
5. 不要改包名 `com.pad8.wallpaper`——用户已装多版，改包名会变成两个应用。

## 版本流程

1. `app/build.gradle.kts` 里 `versionCode` +1、`versionName` 升位
2. 在 `CHANGELOG.md` 顶部加该版本条目
3. `git add -A && git commit`，`git tag -a vX.Y -m "..."`
4. `git push && git push --tags`
5. 提醒用户在 Releases 上传当版 APK
6. 重要节点用 `backup\vX.Y\` 留 APK + 源码快照（已有 v2.3 一例）

## 当前已实现

- 壁纸库：相册导入、网格、删除、分组（封面卡片、长按移动）
- 调度：按间隔（5 分～7 天）/ 每天固定时间；AlarmManager 精确闹钟 + WorkManager 兜底
- 范围：全部壁纸 / 指定分组；规则：顺序 / 随机；桌面 + 锁屏
- 手动：换一张、点选任意壁纸（带裁剪预览确认）、桌面小组件两种
- 暂停自动切换（会取消所有排期，手动仍可用）
- 主题：10 色 + 跟随系统/浅色/深色（浅色深色固定石墨色，切回跟随系统恢复该模式颜色）
- 设备自适应：平板横图/手机竖图，可手动覆盖；手机紧凑 UI
- 记事：第 4 Tab「记事」（待办事项：优先级/置顶/定时提醒/自定义分类/勾选沉底动画；备忘录：图文混排/图片大图预览）
- 桌面待办小组件：2×2 / 4×2 / 2×4 三规格，支持半透明磨砂 / 局部壁纸联动虚化（`sourceBounds` 自动校准 + 滑块微调）/ 纯透明、0ms 原位打勾 + 280ms 防抖沉底、独立空任务栈一行速记条
- 应用图标：淡紫雾底 · 16-bit 精致像素风 Q 版看板娘自适应图标（含透明前景、单色主题图标及全套 5 板块像素看板娘）
- 诊断：运行日志、后台保活页、30 秒测试

## 已知问题 / 待办

1. **亮屏切换时会闪黑**：系统重建壁纸层的平台行为。已做的缓解：区域解码把峰值内存从 ~100 MB 降到 ~50 MB；桌面与锁屏两次写入间隔 250 ms。当前默认「到点直接换」，设置里可开「仅屏幕熄灭时切换」。
2. 若用户反馈"黑很久"（数秒），重点怀疑内存压力导致 SystemUI 重启，看日志 `[set] 成功 … 设置=xxxms`。
3. ~~`Scheduler.retryLater()` 死代码~~（v3.7 已删除）。v3.7 起切换走 `Switcher` 内部锁串行执行，兜底任务是唯一任务 `bizhi_backup_switch_unique`（REPLACE），索引/分组用 `AtomicFile` 写入。
4. 未做：裁剪预览的取景微调、手机"滚动壁纸"、LICENSE、CI。

## 与用户协作的方式（照做，别问为什么）

- 改 UI 前**先出预览图**（用户习惯先看图再改代码），预览脚本在 `preview\*.py`，用 Python + Pillow 画
- 每次出包说明：改了什么、怎么验证、已知取舍
- 涉及取舍（准点 vs 无闪屏）要明确摆出来让用户选
- 用户是中文交流，回复用简体中文
- 不要主动重构大规模代码；小步改、每步可编译
