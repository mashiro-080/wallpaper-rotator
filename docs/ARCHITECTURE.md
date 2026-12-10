# 架构说明

给后续维护 / 回档用的速查文档（同步至 **v3.40**）。全部源码位于 `app/src/main/java/com/pad8/wallpaper/`。

## 模块划分

| 文件 | 职责 |
|---|---|
| `VioletApp.kt` | `Application` 入口：`onTrimMemory` 退后台释放图片缓存、全局有界后台线程池 `AppExecutors.bg` |
| `MainActivity.kt` | 入口 Activity，加载主题与启动偏好，`setContent { BiZhiTheme { AppScreen() } }` |
| `Ui.kt` | 启动选择页（Hub）、壁纸轮播与分组管理、设置页（保活/主题/记事独立备份）及全局导航框架 |
| `Data.kt` | 壁纸库（文件 + JSON 索引 + 分组）、全局设置 `Prefs`、启动方式配置 |
| `Engine.kt` | 壁纸裁剪缓存与写入、轮换逻辑、`AlarmManager` + `WorkManager` 错峰调度、开机/时间变更接收器、电源与权限辅助 |
| `Widget.kt` | 两款壁纸桌面小组件（纯净横版 / 竖版 1×2）、`WidgetCore` 位图缓存复用与 Binder 像素上限保护 |
| `IdleSwitchJobService.kt` | 设备空闲（灭屏）时执行的补切换任务 |
| `MemoData.kt` | 待办与备忘录持久化、分类管理、损坏 JSON `.corrupt.*.json` 隔离备份 |
| `MemoUi.kt` | 待办列表、小米笔记风全屏图文备忘录（800dp 平板阅读列 + 附图画廊 + 大图预览） |
| `MemoExport.kt` | 备忘录 1080px 主题高清长图渲染存相册（`MediaStore`）+ 记事独立 `.zip` 完整备份/无损合并导入 |
| `TodoReminder.kt` | 待办定时闹钟调度与提醒通知接收器 |
| `TodoWidget.kt` | `2×2` / `2×4` 待办小组件（含局部壁纸虚化、坐标校准）、桌面勾选与独立空任务栈 `QuickAddTodoActivity` |
| `BillData.kt` | 多账本、账单流水、`PendingBill` 待确认支出暂存池、商户分类记忆、自动入账规则、捕获日志、统计聚合与 JSON 备份 |
| `BillAutoPolicy.kt` | 自动入账回执校验、商户标识与待确认分类建议 |
| `BillCapture.kt` | 通知解析与监听（含 `requestRebind` 自愈）、无障碍支付/转账页尾沿防抖识别与隐私隔离、`BillCaptureDispatcher` 错峰防覆盖重拉、`BillOverlayBanner` 双通道悬浮条、`BillQuickConfirmActivity` 模式 A 确认抽屉 |
| `BillOcr.kt` | 纯离线 Google ML Kit 中文 OCR 引擎（`BillOcrEngine`）+ 零轮询 `ContentObserver` 截屏监听（`BillScreenshotObserver`） |
| `BillUi.kt` | 记账主界面、顶部「待确认支出」卡片、「识图记账」相册批量 OCR、多账本统计图表、记账×备忘录联动生成与常驻 5 权限设置页 |
| `Theme.kt` | 10 种主题强调色、浅色/深色/跟随系统、`ThemeHolder` |
| `DeviceProfile.kt` | 手机 / 平板自适应判定（`smallestScreenWidthDp >= 600`） |
| `Log.kt` | 单线程异步后台队列运行日志，写 `filesDir/app_log.txt`，自动截断 |

## 数据存放

```
filesDir/
  wallpapers/          壁纸副本（<id>.jpg）
  wallpapers.json      壁纸索引
  groups.json          壁纸分组
  memo_images/         备忘录附图与记账联动环形图 PNG
  todos.json           待办清单
  memos.json           图文备忘录
  bill_ledgers.json    多账本配置
  bill_records.json    记账明细、入账确认凭据与本机自动记账规则
  bill_pending.json    「待确认支出」暂存池（捕获第 0 毫秒原子落盘）
  bill_capture_log.json 捕获诊断日志
  app_log.txt          异步运行日志
cacheDir/
  cropped/             裁剪后的 JPEG 壁纸缓存（按方向 + 尺寸命名，供换壁纸与小组件复用）
```

`SharedPreferences` 分模块保存配置：`bizhi_prefs`（壁纸与全局）、`bizhi_memo_prefs`（记事）、`bizhi_bill_prefs`（自动记账）。

## 核心链路

### 1. 壁纸切换链路

```
AlarmManager(精确闹钟) ──────┐
WorkManager(兜底 +15min/60s) ┼→ Switcher.run(来源)
小组件点击 ──────────────────┤      ├─ 暂停？→ 直接返回
手动「换一张」/ 点选 ────────┘      ├─ 亮屏且开启"仅灭屏切换"？→ 挂空闲任务
                                    ├─ 时间闸门（未到点跳过）
                                    └─ Rotator.switchToNext()
                                          ├─ 按「轮播范围」选池（全部 / 指定分组）
                                          ├─ WallpaperSetter.apply()（区域解码 → 缓存 JPEG → setStream×2）
                                          └─ Scheduler.afterSwitch()（算下一次 + 去重排闹钟）
```

### 2. 自动记账捕获与极速直弹链路

```
BillNotificationListener（微信系统支付通知 + 120s 折叠指纹防重 / 支付宝 / 可选银行短信）──┐
BillAccessibilityService（120ms 首帧 + 3次重试 + FLAG_SECURE 守候 + 960px 预热内存 OCR）┼→ BillDeduplicator（5s 跨通道 + 12h 转账时间指纹）
BillScreenshotObserver / 相册「识图记账」（纯离线 ML Kit 中文 OCR，380ms 极速响应）     ──┘       │
                                                                                                   ▼
                                                                                  0ms 原子写入 bill_pending.json
                                                                                                   │
                                                  在线无障碍上下文直拉（无障碍/OCR 0ms、通知 180ms、无进场动画）
                                                                                                   ▼
                                                                           BillQuickConfirmActivity（独立任务栈，复用主界面入账逻辑）
                                                                            ├─ 稳定前台 >= 350ms → 取消兜底，入账即自动撤销通知
                                                                            ├─ 未交互 < 1.8s 被支付结果页/小程序覆盖 → 220ms 自动重拉
                                                                            └─ 650ms 仍被拦截 → BillOverlayBanner 双通道悬浮条 + 单槽位通知
```

`BillRepo` 在同一次原子写入中保存正式流水、待确认条目的 ID 及用户勾选的商家规则，再清理暂存池。若清理失败，重启后仍可用流水文件中的 ID 避免重复入账。仓库可读取旧版数组格式的流水，JSON 备份保存流水的自动记账标记，本机入账规则保存在流水仓库。

设置默认使用手动记账。自动模式在暂存之后检查近期已付款的回执、金额和稳定凭据，再匹配固定默认账本、商户及渠道；匹配支出分类规则时直接写入流水。其余捕获继续走悬浮确认流程，超时留在暂存池。

## 关键设计决定

- **为什么用 AlarmManager 而不是单靠 WorkManager**：HyperOS 上 WorkManager 在 Doze 下会被延迟；有精确闹钟权限时将 WorkManager 兜底延至 15 分钟并由成功切换覆盖，兼顾准点与低功耗。
- **为什么移除 `BillQuickConfirmActivity` 的 `noHistory="true"` 并加入错峰 + 早退自救**：「我扫商户」扣款时支付通知比微信关闭密码窗、跳转支付结果页/商户小程序更快到达，直接 0ms 拉起且带 `noHistory` 会被后发结果页覆盖后由系统瞬间销毁。错峰落稳 + 350ms 稳定回执 + 1.8 秒早退自动重拉 + 系统级双通道悬浮条彻底消除主扫漏弹。
- **为什么仅保留 `arm64-v8a`**：内置离线中文 OCR 原生库按 ABI 分开打包，移除 32 位 `armeabi-v7a` 可立减约 6.5 MB 且完全覆盖现代 Android 手机与平板。
- **为什么两次 `setStream`**：`FLAG_SYSTEM` 和 `FLAG_LOCK` 是两条独立路径，合并写入不会同时生效。
- **为什么切圆角与小组件限像素**：`RemoteViews` 不支持 `clipToOutline`，且大图易触发 Binder `TransactionTooLargeException`，`WidgetCore` 统一做 220k 像素上限保护并复用缓存位图。

## 已知限制

- 系统换壁纸时会重建壁纸层，亮屏状态下会有几百毫秒过渡（平台行为，无 API 可绕过）。
- 在系统设置里「强行停止」应用后，所有后台监听与定时任务会暂停，直到再次手动打开 App。
- 微信好友转账极少数机型若未授予无障碍服务，可在转账完成页直接截屏触发「截屏自动 OCR」或在记账页点「识图记账」补录。
