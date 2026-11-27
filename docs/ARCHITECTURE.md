# 架构说明

给后续维护 / 回档用的速查文档。全部代码在 `app/src/main/java/com/pad8/wallpaper/`。

## 模块划分

| 文件 | 职责 |
|---|---|
| `MainActivity.kt` | 入口，读主题、`setContent { BiZhiTheme { AppScreen() } }` |
| `Ui.kt` | 全部 Compose 界面：三个页面（壁纸 / 分组 / 设置）+ 各种弹窗 |
| `Data.kt` | 壁纸库（文件 + JSON 索引 + 分组）、设置项 `Prefs` |
| `Engine.kt` | 裁剪与写入壁纸、轮换逻辑、闹钟/兜底调度、接收器、权限辅助 |
| `Widget.kt` | 两种桌面小组件（带按钮 / 纯净）+ 点击接收器 |
| `Theme.kt` | 10 种强调色、浅色/深色/跟随系统、`ThemeHolder` |
| `DeviceProfile.kt` | 手机 / 平板判定（`smallestScreenWidthDp >= 600`） |
| `IdleSwitchJobService.kt` | 设备空闲（灭屏）时才执行的补切换任务 |
| `Log.kt` | 运行日志，写 `filesDir/app_log.txt`，自动截断 |

## 数据存放

```
filesDir/
  wallpapers/          壁纸副本（<id>.jpg）
  wallpapers.json      [{id, file, addedAt, group}]
  groups.json          [{id, name, createdAt}]
  app_log.txt          运行日志
cacheDir/
  cropped/             裁剪后的 JPEG 缓存（v3L…/v3P…，按方向 + 尺寸命名）
```

`SharedPreferences("bizhi_prefs")` 存所有设置项，键名见 `Prefs`。

## 切换链路

```
AlarmManager(精确闹钟) ─┐
WorkManager(兜底 +60s) ─┼→ Switcher.run(来源)
小组件点击 ────────────┤      ├─ 暂停？→ 直接返回
手动「换一张」/ 点选 ───┘      ├─ 亮屏且开启"仅灭屏切换"？→ 挂空闲任务
                              ├─ 时间闸门（未到点跳过）
                              └─ Rotator.switchToNext()
                                    ├─ 按「轮播范围」选池（全部 / 指定分组）
                                    ├─ WallpaperSetter.apply()（区域解码 → 缓存 JPEG → setStream×2）
                                    └─ Scheduler.afterSwitch()（算下一次 + 排闹钟）
```

## 关键设计决定

- **为什么用 AlarmManager 而不是 WorkManager**：HyperOS 上 WorkManager 的任务在 Doze 里会被无限期推迟，实测锁屏后完全不跑
- **为什么两次 `setStream`**：`FLAG_SYSTEM` 和 `FLAG_LOCK` 是两条独立路径，合并写入不会同时生效
- **为什么缓存裁剪结果**：省掉每次从原图重解码，切换从 1–2 秒降到 0.2–0.5 秒
- **为什么切圆角用位图预处理**：`RemoteViews` 不支持 `clipToOutline`，只能把图切好再给小组件

## 已知限制

- 系统换壁纸时会重建壁纸层，亮屏状态下会有几百毫秒的过渡（平台行为，无 API 可绕过）
- 在系统设置里「强行停止」应用后，所有定时任务失效，直到再次打开 App
- 单色图标层为位图，主题图标取色由系统决定
