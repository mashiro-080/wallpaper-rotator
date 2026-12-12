package com.pad8.wallpaper

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val TEST_INTERVALS = listOf(5, 10, 15, 30)
private val DAILY_INTERVALS = listOf(360, 720, 1440, 2880, 4320, 10080)

// ------------------------------------------------------------------ 入口
@Composable
internal fun AppScreen(calendarOpen: CalendarOpenRequest? = null, onCalendarOpenHandled: () -> Unit = {}) {
    val ctx = LocalContext.current.applicationContext
    val repo = remember { WallpaperRepo.get(ctx) }
    val prefs = remember { Prefs(ctx) }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val widthDp = LocalConfiguration.current.screenWidthDp
    // 断点保持 v2.3 的 900dp，平板上横屏走 Rail、竖屏保持底部导航（和之前一致）
    val wide = widthDp >= 900
    val phone = widthDp < 600          // 手机：底部导航 + 2 列 + 紧凑布局

    var showHub by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(prefs.launchMode == "hub") }
    var page by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(
            when (prefs.launchMode) {
                "last" -> prefs.lastVisitedPage
                "fixed" -> prefs.launchFixedPage
                else -> 0
            }
        )
    }
    var showGroups by remember { mutableStateOf(false) }
    var launchMode by remember { mutableStateOf(prefs.launchMode) }
    var launchFixedPage by remember { mutableStateOf(prefs.launchFixedPage) }
    val memoActions = remember { MemoPageActions() }
    val billActions = remember { BillPageActions() }

    val current = AppModule.fromId(page)
    fun selectModule(target: AppModule) {
        if (target == AppModule.WALLPAPER || showHub) showGroups = false
        page = target.id
        if (prefs.lastVisitedPage != target.id) prefs.lastVisitedPage = target.id
        showHub = false
    }

    LaunchedEffect(calendarOpen) {
        if (calendarOpen != null) {
            selectModule(AppModule.CALENDAR)
        }
    }

    BackHandler(enabled = !showHub) {
        if (current == AppModule.WALLPAPER && showGroups) {
            showGroups = false
        } else {
            showHub = true
        }
    }

    var list by remember { mutableStateOf<List<WallpaperItem>>(emptyList()) }
    var groups by remember { mutableStateOf<List<WallpaperGroup>>(emptyList()) }
    var currentFile by remember { mutableStateOf<String?>(null) }
    var nextAt by remember { mutableStateOf(0L) }
    var mode by remember { mutableStateOf("seq") }
    var intervalMinutes by remember { mutableStateOf(1440) }
    var scheduleMode by remember { mutableStateOf("interval") }
    var dailyMinute by remember { mutableStateOf(420) }
    var lockEnabled by remember { mutableStateOf(true) }
    var scopeMode by remember { mutableStateOf("all") }
    var scopeGroupId by remember { mutableStateOf<String?>(null) }
    var aspectOverride by remember { mutableStateOf("auto") }
    var autoSwitch by remember { mutableStateOf(true) }
    var onlyWhenScreenOff by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }

    var selectedGroup by remember { mutableStateOf<String?>(null) }
    var showKeepAlive by remember { mutableStateOf(false) }
    var showLog by remember { mutableStateOf(false) }
    var logText by remember { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf<WallpaperItem?>(null) }
    var pendingSwitch by remember { mutableStateOf<WallpaperItem?>(null) }
    var moveTarget by remember { mutableStateOf<WallpaperItem?>(null) }
    var showTimePicker by remember { mutableStateOf(false) }

    var ignoringBattery by remember { mutableStateOf(PowerHelper.isIgnoringBatteryOptimizations(ctx)) }
    var hasExactAlarm by remember { mutableStateOf(PowerHelper.hasExactAlarmPermission(ctx)) }

    fun refresh() {
        currentFile = prefs.currentFile
        nextAt = prefs.nextAt
        mode = prefs.mode
        intervalMinutes = prefs.intervalMinutes
        scheduleMode = prefs.scheduleMode
        dailyMinute = prefs.dailyMinute
        lockEnabled = prefs.lockEnabled
        scopeMode = prefs.scopeMode
        scopeGroupId = prefs.scopeGroupId
        aspectOverride = prefs.aspectOverride
        autoSwitch = prefs.autoSwitch
        onlyWhenScreenOff = prefs.onlyWhenScreenOff
    }

    /** 壁纸库在 IO 线程读，状态回到主线程再赋值（避免后台线程直接写 Compose 状态） */
    val reloadVersion = remember { java.util.concurrent.atomic.AtomicLong() }
    var libraryLoaded by remember { mutableStateOf(false) }
    suspend fun reload() {
        val version = reloadVersion.incrementAndGet()
        val (l, g) = withContext(Dispatchers.IO) { synchronized(repo) { repo.load() to repo.loadGroups() } }
        if (version != reloadVersion.get()) return
        libraryLoaded = true
        list = l
        groups = g
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                ignoringBattery = PowerHelper.isIgnoringBatteryOptimizations(ctx)
                hasExactAlarm = PowerHelper.hasExactAlarmPermission(ctx)
                refresh()
                // 首次进入时注册观察者也会收到 ON_RESUME，所以启动时的 ensure 只在这里做一次。
                // 放到 IO 线程：里面有闹钟/WorkManager/日志文件操作，可能还会「补跑」一次切换；
                // 补跑后下次时间、当前壁纸都变了，所以完成后再刷新一遍界面。
                scope.launch {
                    withContext(Dispatchers.IO) { Scheduler.ensure(ctx) }
                    refresh()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        AppLog.d(ctx, "app", "打开 App")
        refresh()
        WidgetCore.scheduleRefresh(ctx)
    }

    val needsLibrary = !showHub && (current == AppModule.WALLPAPER || current == AppModule.SETTINGS)
    LaunchedEffect(needsLibrary) {
        if (needsLibrary && !libraryLoaded) reload()
    }

    val logMutex = remember { kotlinx.coroutines.sync.Mutex() }
    fun updateLog(clear: Boolean = false) {
        showLog = true
        scope.launch {
            logMutex.lock()
            try {
                logText = withContext(Dispatchers.IO) {
                    if (clear) {
                        AppLog.clear(ctx)
                        AppLog.d(ctx, "app", "日志已清空")
                    }
                    AppLog.read(ctx)
                }
            } finally {
                logMutex.unlock()
            }
        }
    }

    // 改了设置就立刻生效，不再有「保存」按钮
    fun applyScheduleChange() {
        Scheduler.reschedule(ctx)
        refresh()
        WidgetCore.scheduleRefresh(ctx)
    }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(40)
    ) { uris ->
        if (uris.isNotEmpty()) {
            val targetGroup = selectedGroup ?: ""
            scope.launch {
                busy = true
                val added = withContext(Dispatchers.IO) { repo.addFromUris(uris, targetGroup) }
                reload()
                refresh()
                busy = false
                val groupName = groups.firstOrNull { it.id == targetGroup }?.name
                AppLog.d(ctx, "import", "导入 $added 张到「${groupName ?: "全部"}」，当前共 ${list.size} 张")
                snackbar.showSnackbar(
                    when {
                        added <= 0 -> "没有导入成功，请重试"
                        groupName != null -> "已添加 $added 张到「$groupName」"
                        else -> "已添加 $added 张壁纸"
                    }
                )
            }
        }
    }

    fun switchNow() {
        if (busy) return
        scope.launch {
            busy = true
            val result = withContext(Dispatchers.IO) { Switcher.run(ctx, "手动", force = true) }
            refresh()
            busy = false
            snackbar.showSnackbar(result.second)
        }
    }

    val visible = remember(list, selectedGroup) {
        selectedGroup?.let { id -> list.filter { it.groupId == id } } ?: list
    }
    val currentWallpaperFile = currentFile?.let { File(File(ctx.filesDir, "wallpapers"), it) }
    val scheduleLabel = if (scheduleMode == "daily") "每天 " + clockText(dailyMinute)
    else "每 " + intervalLabel(intervalMinutes)
    val scopeLabel = remember(scopeMode, scopeGroupId, list, groups) {
        val group = groups.firstOrNull { it.id == scopeGroupId }
        when {
            scopeMode != "group" -> "全部壁纸 · ${list.size} 张"
            group == null -> "全部壁纸 · 分组已删除"
            else -> "分组「${group.name}」· ${list.count { it.groupId == group.id }} 张"
        }
    }

    if (showHub) {
        LaunchHubScreen(
            wide = wide,
            phone = phone,
            onSelectModule = ::selectModule
        )
        return
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (!wide) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    AppModule.ordered.forEach { item ->
                        NavigationBarItem(
                            selected = current == item,
                            onClick = { selectModule(item) },
                            icon = { Icon(item.icon, contentDescription = item.title) },
                            label = { Text(item.title) },
                            colors = androidx.compose.material3.NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    }
                }
            }
        },
        floatingActionButton = {
            if (current == AppModule.WALLPAPER && !showGroups) {
                ExtendedFloatingActionButton(
                    onClick = {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = {
                        Text(
                            if (selectedGroup != null) {
                                "添加到「${groups.firstOrNull { it.id == selectedGroup }?.name ?: ""}」"
                            } else "添加壁纸"
                        )
                    }
                )
            } else if (current == AppModule.MEMO) {
                ExtendedFloatingActionButton(
                    onClick = { memoActions.onFabClick() },
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = {
                        Text(if (memoActions.activeSubTab == 0) "新建待办" else "新建备忘")
                    }
                )
            } else if (current == AppModule.BILL) {
                ExtendedFloatingActionButton(
                    onClick = { billActions.onFabClick() },
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text("记一笔") }
                )
            }
        }
    ) { innerPadding ->
        Row(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
        ) {
            if (wide) {
                NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    Spacer(Modifier.height(12.dp))
                    AppModule.ordered.forEach { item ->
                        NavigationRailItem(
                            selected = current == item,
                            onClick = { selectModule(item) },
                            icon = { Icon(item.icon, contentDescription = item.title) },
                            label = { Text(item.title) },
                            colors = androidx.compose.material3.NavigationRailItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    }
                }
            }
            Box(Modifier.weight(1f)) {
                when (current) {
                    AppModule.WALLPAPER -> if (showGroups) {
                        val grouped = remember(list) { list.groupBy { it.groupId } }
                        GroupsPage(
                            wide = wide,
                            phone = phone,
                            groups = groups,
                            allCount = list.size,
                            ungroupedCount = grouped[""].orEmpty().size,
                            coverOf = { gid -> grouped[gid]?.firstOrNull() },
                            countOf = { gid -> grouped[gid].orEmpty().size },
                            onBack = { showGroups = false },
                            onCreate = { name ->
                                scope.launch {
                                    val created = withContext(Dispatchers.IO) { repo.createGroup(name) }
                                    if (created == null) {
                                        snackbar.showSnackbar("分组保存失败，请重试")
                                        return@launch
                                    }
                                    reload()
                                    AppLog.d(ctx, "group", "创建分组「$name」")
                                }
                            },
                            onDelete = { g ->
                                scope.launch {
                                    val deleted = withContext(Dispatchers.IO) { repo.deleteGroup(g.id) }
                                    reload()
                                    if (!deleted) {
                                        snackbar.showSnackbar("分组删除未完成，请重试")
                                        return@launch
                                    }
                                    if (selectedGroup == g.id) selectedGroup = null
                                    refresh()
                                    AppLog.d(ctx, "group", "删除分组「${g.name}」")
                                }
                            },
                            onOpen = { g ->
                                selectedGroup = g.id
                                showGroups = false
                            }
                        )
                    } else {
                        WallpapersPage(
                            wide = wide,
                            phone = phone,
                            currentFile = currentWallpaperFile,
                            nextAt = nextAt,
                            mode = mode,
                            scheduleLabel = scheduleLabel,
                            scopeLabel = scopeLabel,
                            busy = busy,
                            list = visible,
                            total = list.size,
                            groups = groups,
                            selectedGroup = selectedGroup,
                            hasPermissionWarning = !ignoringBattery || !hasExactAlarm,
                            onSwitch = { switchNow() },
                            autoEnabled = autoSwitch,
                            onResumeAuto = {
                                Scheduler.setAuto(ctx, true)
                                refresh()
                            },
                            onSelectGroup = { selectedGroup = it },
                            onOpenGroups = { showGroups = true },
                            onOpenKeepAlive = { showKeepAlive = true },
                            onReturnHub = { showHub = true },
                            onDelete = { pendingDelete = it },
                            onLongPress = { moveTarget = it },
                            onTap = { pendingSwitch = it }
                        )
                    }
                    AppModule.MEMO -> MemoPage(
                        wide = wide,
                        phone = phone,
                        actions = memoActions,
                        onReturnHub = { showHub = true },
                        onShowMessage = { msg -> scope.launch { snackbar.showSnackbar(msg) } }
                    )
                    AppModule.BILL -> BillPage(
                        wide = wide,
                        phone = phone,
                        actions = billActions,
                        onReturnHub = { showHub = true },
                        onShowMessage = { msg -> scope.launch { snackbar.showSnackbar(msg) } }
                    )
                    AppModule.CALENDAR -> CalendarPage(
                        wide = wide,
                        openRequest = calendarOpen,
                        onOpenHandled = onCalendarOpenHandled,
                        onReturnHub = { showHub = true },
                        onOpenTodo = { id ->
                            memoActions.openTodoId = id
                            memoActions.activeSubTab = 0
                            selectModule(AppModule.MEMO)
                        },
                        onShowMessage = { msg -> scope.launch { snackbar.showSnackbar(msg) } }
                    )
                    AppModule.SETTINGS -> SettingsPage(
                        wide = wide,
                        phone = phone,
                        accentKey = ThemeHolder.accentKey,
                        appearance = ThemeHolder.appearance,
                        launchMode = launchMode,
                        launchFixedPage = launchFixedPage,
                        onLaunchMode = { m ->
                            launchMode = m
                            prefs.launchMode = m
                        },
                        onLaunchFixedPage = { idx ->
                            launchFixedPage = idx
                            prefs.launchFixedPage = idx
                        },
                        onReturnHub = { showHub = true },
                        onAccent = { ThemeHolder.setAccent(ctx, it) },
                        onAppearance = { key -> ThemeHolder.setAppearance(ctx, key) },
                        intervalMinutes = intervalMinutes,
                        mode = mode,
                        lock = lockEnabled,
                        scheduleMode = scheduleMode,
                        dailyMinute = dailyMinute,
                        scopeMode = scopeMode,
                        scopeGroupId = scopeGroupId,
                        groups = groups,
                        ignoringBattery = ignoringBattery,
                        hasExactAlarm = hasExactAlarm,
                        onInterval = {
                            prefs.intervalMinutes = it
                            applyScheduleChange()
                        },
                        onMode = {
                            prefs.mode = it
                            refresh()
                        },
                        onLock = {
                            prefs.lockEnabled = it
                            refresh()
                        },
                        onScheduleMode = {
                            prefs.scheduleMode = it
                            applyScheduleChange()
                        },
                        onDailyMinute = {
                            prefs.dailyMinute = it
                            applyScheduleChange()
                        },
                        onPickTime = { showTimePicker = true },
                        autoSwitch = autoSwitch,
                        onAutoSwitch = { enabled ->
                            Scheduler.setAuto(ctx, enabled)
                            refresh()
                        },
                        onlyWhenScreenOff = onlyWhenScreenOff,
                        onOnlyWhenScreenOff = { enabled ->
                            prefs.onlyWhenScreenOff = enabled
                            refresh()
                            AppLog.d(ctx, "settings", "仅灭屏切换=$enabled")
                        },
                        aspectOverride = aspectOverride,
                        onAspect = { key ->
                            prefs.aspectOverride = key
                            refresh()
                            AppLog.d(ctx, "settings", "壁纸比例改为 $key")
                        },
                        onScopeMode = { m ->
                            prefs.scopeMode = m
                            if (m == "group" && prefs.scopeGroupId == null) {
                                prefs.scopeGroupId = groups.firstOrNull()?.id
                            }
                            refresh()
                        },
                        onScopeGroup = {
                            prefs.scopeGroupId = it
                            refresh()
                        },
                        onKeepAlive = { showKeepAlive = true },
                        onLog = { updateLog() },
                        onShowMessage = { msg -> scope.launch { snackbar.showSnackbar(msg) } }
                    )
                }

                // 切换壁纸时的轻量遮罩，点了立刻有反馈
                if (busy) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.22f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Spacer(Modifier.width(12.dp))
                                Text("正在设置壁纸…", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showTimePicker) {
        TimePickDialog(
            initialMinute = dailyMinute,
            onDismiss = { showTimePicker = false },
            onConfirm = {
                prefs.dailyMinute = it
                showTimePicker = false
                applyScheduleChange()
            }
        )
    }

    if (showKeepAlive) {
        KeepAliveDialog(
            ignoringBattery = ignoringBattery,
            hasExactAlarm = hasExactAlarm,
            nextAt = nextAt,
            lastSwitchAt = prefs.lastSwitchAt,
            lastSource = prefs.lastSource,
            onDismiss = { showKeepAlive = false },
            onRequestBattery = { PowerHelper.requestIgnoreBattery(ctx) },
            onRequestExact = { PowerHelper.requestExactAlarm(ctx) },
            onOpenAutoStart = {
                val opened = PowerHelper.openAutoStartSettings(ctx)
                if (!opened) PowerHelper.openAppDetails(ctx)
            },
            onOpenLog = {
                showKeepAlive = false
                updateLog()
            },
            onTest = {
                Scheduler.testIn(ctx, 30)
                refresh()
                showKeepAlive = false
                scope.launch { snackbar.showSnackbar("30 秒后自动切换，请锁屏等着看") }
            }
        )
    }

    if (showLog) {
        LogDialog(
            text = logText,
            onDismiss = { showLog = false },
            onRefresh = { updateLog() },
            onClear = { updateLog(clear = true) }
        )
    }

    moveTarget?.let { target ->
        MoveGroupDialog(
            item = target,
            groups = groups,
            onDismiss = { moveTarget = null },
            onPick = { gid ->
                moveTarget = null
                scope.launch {
                    val moved = withContext(Dispatchers.IO) { repo.moveToGroup(target.id, gid) }
                    reload()
                    if (!moved) {
                        snackbar.showSnackbar("壁纸分组更新失败，请重试")
                        return@launch
                    }
                    val name = groups.firstOrNull { it.id == gid }?.name ?: "未分组"
                    AppLog.d(ctx, "group", "把 ${target.fileName} 移到「$name」")
                    snackbar.showSnackbar("已移到「$name」")
                }
            }
        )
    }

    pendingSwitch?.let { target ->
        val targetFile = remember(target.id) { File(File(ctx.filesDir, "wallpapers"), target.fileName) }
        val preview = rememberThumb(targetFile, 900)
        // 弹窗一出现就在后台把裁剪结果准备好，点确认时几乎瞬间生效
        LaunchedEffect(target.id) {
            withContext(Dispatchers.IO) { WallpaperSetter.warmUp(ctx, targetFile) }
        }
        AlertDialog(
            onDismissRequest = { pendingSwitch = null },
            title = { Text("换成这张壁纸？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (preview != null) {
                        Image(
                            bitmap = preview,
                            contentDescription = null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(if (phone) 4f / 3f else 1.5f)
                                .clip(RoundedCornerShape(14.dp)),
                            contentScale = ContentScale.Crop
                        )
                    }
                    Text(
                        text = if (lockEnabled) "会同时设置桌面和锁屏，并重新计算下次切换时间"
                        else "只设置桌面，并重新计算下次切换时间",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingSwitch = null
                    scope.launch {
                        busy = true
                        val result = withContext(Dispatchers.IO) { Switcher.applyItem(ctx, target) }
                        refresh()
                        busy = false
                        snackbar.showSnackbar(result.second)
                    }
                }) { Text("设为壁纸") }
            },
            dismissButton = {
                TextButton(onClick = { pendingSwitch = null }) { Text("取消") }
            }
        )
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除这张壁纸？") },
            text = { Text("只会从本软件里移除，不会动你相册里的原图。") },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    scope.launch {
                        val removed = withContext(Dispatchers.IO) {
                            val saved = repo.remove(target)
                            if (saved && prefs.currentFile == target.fileName) {
                                prefs.currentFile = null
                                WidgetCore.scheduleRefresh(ctx)
                                TodoWidgetCore.onWallpaperChanged(ctx)
                            }
                            saved
                        }
                        if (!removed) {
                            snackbar.showSnackbar("壁纸删除失败，请重试")
                            return@launch
                        }
                        reload()
                        refresh()
                        AppLog.d(ctx, "library", "删除 ${target.fileName}，剩余 ${list.size} 张")
                    }
                }) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            }
        )
    }
}

private val CalendarNavIcon = ImageVector.Builder("Calendar", 24.dp, 24.dp, 24f, 24f).apply {
    path(fill = SolidColor(Color.Black), pathFillType = androidx.compose.ui.graphics.PathFillType.EvenOdd) {
        moveTo(7f, 2f); horizontalLineTo(9f); verticalLineTo(5f); horizontalLineTo(15f); verticalLineTo(2f)
        horizontalLineTo(17f); verticalLineTo(5f); horizontalLineTo(21f); verticalLineTo(22f)
        horizontalLineTo(3f); verticalLineTo(5f); horizontalLineTo(7f); close()
        moveTo(5f, 10f); horizontalLineTo(19f); verticalLineTo(20f); horizontalLineTo(5f); close()
        moveTo(11f, 13f); horizontalLineTo(14f); verticalLineTo(16f); horizontalLineTo(11f); close()
    }
}.build()

private val AppModule.icon: ImageVector
    get() = when (this) {
        AppModule.WALLPAPER -> Icons.Filled.Home
        AppModule.MEMO -> MemoNavIcon
        AppModule.BILL -> BillNavIcon
        AppModule.CALENDAR -> CalendarNavIcon
        AppModule.SETTINGS -> Icons.Filled.Settings
    }

private val GroupBackIcon: ImageVector by lazy {
    ImageVector.Builder("GroupBack", 24.dp, 24.dp, 24f, 24f).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2.1f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(19f, 12f)
            lineTo(5f, 12f)
            moveTo(11f, 6f)
            lineTo(5f, 12f)
            lineTo(11f, 18f)
        }
    }.build()
}

private val HubHomeIcon: ImageVector by lazy {
    ImageVector.Builder("HubHome", 24.dp, 24.dp, 24f, 24f).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2.0f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(4f, 11f)
            lineTo(12f, 4f)
            lineTo(20f, 11f)
            moveTo(6.5f, 10.5f)
            lineTo(6.5f, 19f)
            lineTo(17.5f, 19f)
            lineTo(17.5f, 10.5f)
        }
    }.build()
}

@Composable
internal fun ModuleHeaderTitle(title: String, modifier: Modifier = Modifier) {
    Text(title, modifier, style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun ModuleHeaderActions(@DrawableRes mascot: Int, onReturnHub: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(mascot), contentDescription = null, modifier = Modifier.size(40.dp))
        HubReturnButton(onClick = onReturnHub)
    }
}

@Composable
private fun HubReturnButton(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = HubHomeIcon,
            contentDescription = "返回起始页",
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp)
        )
    }
}

// ------------------------------------------------------------------ 极简纯净起始选择页（5 板块同画风看板娘）

@Composable
private fun LaunchHubScreen(
    wide: Boolean,
    phone: Boolean,
    onSelectModule: (AppModule) -> Unit
) {
    val dark = isSystemInDarkTheme().let { sys ->
        when (ThemeHolder.appearance) {
            "dark" -> true
            "light" -> false
            else -> sys
        }
    }
    var timeTick by remember { mutableStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                timeTick += 1
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val greeting = remember(timeTick) {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        when (h) {
            in 5..10 -> "早上好"
            in 11..13 -> "中午好"
            in 14..17 -> "下午好"
            else -> "晚上好"
        }
    }
    val dateFooter = remember(timeTick) {
        SimpleDateFormat("M月d日 · EEEE", Locale.CHINA).format(Date())
    }
    val entries = AppModule.ordered
    val topGlow = MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (dark) 0.28f else 0.42f)
    val bgColor = MaterialTheme.colorScheme.background

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0f to topGlow,
                    0.38f to bgColor,
                    1f to bgColor
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = if (wide) 36.dp else 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // 顶部居中看板娘（全局迎宾）与问候语
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(top = if (wide) 20.dp else 28.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(if (wide) 124.dp else 104.dp)
                        .clip(RoundedCornerShape(if (wide) 34.dp else 28.dp))
                        .border(
                            width = 2.dp,
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                            shape = RoundedCornerShape(if (wide) 34.dp else 28.dp)
                        )
                ) {
                    Image(
                        painter = painterResource(R.drawable.mascot_global),
                        contentDescription = "全局看板娘",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    text = greeting,
                    style = if (wide) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "选择今天想进入的工具",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(if (wide) 28.dp else 24.dp))

            // 平板横屏一排展示，手机两列展示，末行保留相同的卡片宽度。
            if (wide) {
                Row(
                    modifier = Modifier
                        .widthIn(max = 960.dp)
                        .fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    entries.forEach { e ->
                        LaunchHubCard(
                            entry = e,
                            dark = dark,
                            tall = true,
                            modifier = Modifier.weight(1f),
                            onClick = { onSelectModule(e) }
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .widthIn(max = 440.dp)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    entries.chunked(2).forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            row.forEach { e ->
                                LaunchHubCard(
                                    entry = e,
                                    dark = dark,
                                    tall = false,
                                    modifier = Modifier.weight(1f),
                                    onClick = { onSelectModule(e) }
                                )
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }

            Spacer(Modifier.height(24.dp))

            Text(
                text = dateFooter,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                modifier = Modifier.padding(bottom = 8.dp)
            )
        }
    }
}

@Composable
private fun LaunchHubCard(
    entry: AppModule,
    dark: Boolean,
    tall: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val cardColor = when {
        entry == AppModule.CALENDAR -> MaterialTheme.colorScheme.primaryContainer
        dark -> MaterialTheme.colorScheme.surfaceContainer
        else -> Color(entry.lightTint)
    }
    val borderColor = if (dark) MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.85f)
    Surface(
        color = cardColor,
        shape = RoundedCornerShape(24.dp),
        tonalElevation = if (dark) 2.dp else 0.dp,
        modifier = modifier
            .height(if (tall) 224.dp else 184.dp)
            .border(1.2.dp, borderColor, RoundedCornerShape(24.dp))
            .clip(RoundedCornerShape(24.dp))
            .clickable { onClick() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = if (tall) 18.dp else 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(if (tall) 114.dp else 94.dp)
                    .clip(RoundedCornerShape(if (tall) 26.dp else 22.dp))
                    .border(
                        1.5.dp,
                        Color.White.copy(alpha = if (dark) 0.18f else 0.9f),
                        RoundedCornerShape(if (tall) 26.dp else 22.dp)
                    )
            ) {
                Image(
                    painter = painterResource(entry.drawableRes),
                    contentDescription = entry.title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            }
            Spacer(Modifier.height(if (tall) 14.dp else 10.dp))
            Text(
                text = entry.title,
                style = if (tall) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = entry.subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// ------------------------------------------------------------------ 壁纸页
@Composable
private fun WallpapersPage(
    wide: Boolean,
    phone: Boolean,
    currentFile: File?,
    nextAt: Long,
    mode: String,
    scheduleLabel: String,
    scopeLabel: String,
    busy: Boolean,
    list: List<WallpaperItem>,
    total: Int,
    groups: List<WallpaperGroup>,
    selectedGroup: String?,
    hasPermissionWarning: Boolean,
    onSwitch: () -> Unit,
    autoEnabled: Boolean,
    onResumeAuto: () -> Unit,
    onSelectGroup: (String?) -> Unit,
    onOpenGroups: () -> Unit,
    onOpenKeepAlive: () -> Unit,
    onReturnHub: () -> Unit,
    onDelete: (WallpaperItem) -> Unit,
    onLongPress: (WallpaperItem) -> Unit,
    onTap: (WallpaperItem) -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(if (wide) 16.dp else 10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ModuleHeaderTitle("壁纸轮播", Modifier.weight(1f))
                ModuleHeaderActions(R.drawable.mascot_wallpaper_header, onReturnHub)
            }
            Text(
                text = (if (mode == "rand") "随机" else "顺序") + "切换 · " + scheduleLabel + " · 桌面 + 锁屏",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(14.dp))
            if (hasPermissionWarning) {
                PermissionBanner(onOpen = onOpenKeepAlive)
                Spacer(Modifier.height(10.dp))
            }
            StatusCard(
                currentFile = currentFile,
                nextAt = nextAt,
                scopeLabel = scopeLabel,
                busy = busy,
                compact = phone,
                autoEnabled = autoEnabled,
                onResume = onResumeAuto,
                onSwitch = onSwitch
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = selectedGroup == null,
                    onClick = { onSelectGroup(null) },
                    label = { Text("全部 $total") },
                    colors = chipColors()
                )
                groups.forEach { g ->
                    FilterChip(
                        selected = selectedGroup == g.id,
                        onClick = { onSelectGroup(g.id) },
                        label = { Text(g.name) },
                        colors = chipColors()
                    )
                }
                AssistChip(
                    onClick = onOpenGroups,
                    label = { Text(if (groups.isEmpty()) "新建分组" else "管理分组") }
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = if (list.isEmpty()) "" else "共 ${list.size} 张 · 点一下换成这张 · 长按移动分组 · 点 × 删除",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (list.isEmpty()) {
            EmptyState(
                groupName = groups.firstOrNull { it.id == selectedGroup }?.name,
                modifier = Modifier.weight(1f)
            )
        } else {
            LazyVerticalGrid(
                columns = if (wide) GridCells.Fixed(4) else GridCells.Fixed(2),
                modifier = Modifier
                    .weight(1f)
                    .padding(top = 8.dp),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 96.dp),
                horizontalArrangement = Arrangement.spacedBy(if (wide) 14.dp else 12.dp),
                verticalArrangement = Arrangement.spacedBy(if (wide) 14.dp else 12.dp)
            ) {
                itemsIndexed(list, key = { _, item -> item.id }) { _, item ->
                    WallpaperTile(
                        item = item,
                        phone = phone,
                        isCurrent = item.fileName == currentFile?.name,
                        onDelete = onDelete,
                        onLongPress = onLongPress,
                        onTap = onTap
                    )
                }
            }
        }
    }
}

@Composable
private fun chipColors() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    labelColor = MaterialTheme.colorScheme.onSurfaceVariant
)

@Composable
private fun PermissionBanner(onOpen: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "锁屏后可能不会自动换",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "还差后台保活权限",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
            TextButton(onClick = onOpen) { Text("去设置") }
        }
    }
}

@Composable
private fun StatusCard(
    currentFile: File?,
    nextAt: Long,
    scopeLabel: String,
    busy: Boolean,
    compact: Boolean = false,
    autoEnabled: Boolean = true,
    onResume: () -> Unit = {},
    onSwitch: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(if (compact) 56.dp else 72.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                val thumb = if (currentFile != null) rememberThumb(currentFile, 280) else null
                if (thumb != null) {
                    Image(
                        bitmap = thumb,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("未设置", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = when {
                        !autoEnabled -> "自动切换已暂停"
                        nextAt > 0 -> "下次切换 · ${whenText(nextAt)}"
                        else -> "还没有安排切换"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Text(
                    text = if (!autoEnabled) "手动换壁纸仍然可用"
                    else scopeLabel + (if (nextAt > 0) " · " + remainText(nextAt) else ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f)
                )
                if (!autoEnabled) {
                    Text(
                        text = "开启自动切换",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onResume() }
                            .padding(vertical = 2.dp)
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Button(onClick = onSwitch, enabled = !busy) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Text("换一张")
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun WallpaperTile(
    item: WallpaperItem,
    phone: Boolean,
    isCurrent: Boolean,
    onDelete: (WallpaperItem) -> Unit,
    onLongPress: (WallpaperItem) -> Unit,
    onTap: (WallpaperItem) -> Unit
) {
    val ctx = LocalContext.current
    val file = remember(item.id) { File(File(ctx.filesDir, "wallpapers"), item.fileName) }
    val thumb = rememberThumb(file, 520)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(if (phone) 4f / 3f else 1.5f)
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .combinedClickable(onClick = { onTap(item) }, onLongClick = { onLongPress(item) })
    ) {
        if (thumb != null) {
            Image(
                bitmap = thumb,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
        if (isCurrent) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.primary)
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text("当前", color = MaterialTheme.colorScheme.onPrimary, fontSize = 11.sp)
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(6.dp)
                .size(26.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.45f))
                .clickable { onDelete(item) },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = "删除",
                tint = Color.White,
                modifier = Modifier.size(15.dp)
            )
        }
        if (isCurrent) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(18.dp))
            )
        }
    }
}

@Composable
private fun EmptyState(groupName: String?, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = if (groupName != null) "「$groupName」还没有壁纸" else "还没有壁纸",
            style = MaterialTheme.typography.titleLarge
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = if (groupName != null) "点右下角按钮，新加的图会直接放进这个分组。"
            else "点右下角按钮从相册挑几张图，软件会按设定自动帮你换。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

// ------------------------------------------------------------------ 分组页
@Composable
private fun GroupsPage(
    wide: Boolean,
    phone: Boolean,
    groups: List<WallpaperGroup>,
    allCount: Int,
    ungroupedCount: Int,
    coverOf: (String) -> WallpaperItem?,
    countOf: (String) -> Int,
    onBack: () -> Unit,
    onCreate: (String) -> Unit,
    onDelete: (WallpaperGroup) -> Unit,
    onOpen: (WallpaperGroup) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf<WallpaperGroup?>(null) }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(if (wide) 16.dp else 10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable { onBack() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = GroupBackIcon,
                        contentDescription = "返回壁纸",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(19.dp)
                    )
                }
                Text(
                    text = "分组",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Text(
                text = "${groups.size} 个分组 · 未分组 $ungroupedCount 张 · 点封面进入该组",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text("新分组名称") },
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(12.dp))
                Button(
                    enabled = name.isNotBlank(),
                    onClick = {
                        onCreate(name)
                        name = ""
                    }
                ) { Text("添加") }
            }
            Spacer(Modifier.height(14.dp))
        }

        if (groups.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text("还没有分组", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "在上面输入名字建一个，比如「风景」「人物」；之后可以把壁纸长按移动到组里。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        } else {
            LazyVerticalGrid(
                columns = if (wide) GridCells.Fixed(4) else GridCells.Fixed(2),
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 100.dp),
                horizontalArrangement = Arrangement.spacedBy(if (wide) 14.dp else 12.dp),
                verticalArrangement = Arrangement.spacedBy(if (wide) 14.dp else 12.dp)
            ) {
                items(groups, key = { it.id }) { g ->
                    GroupCoverCard(
                        phone = phone,
                        name = g.name,
                        count = countOf(g.id),
                        cover = coverOf(g.id),
                        onClick = { onOpen(g) },
                        onDelete = { pendingDelete = g }
                    )
                }
            }
        }
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除分组「${target.name}」？") },
            text = { Text("只是取消分类，组里的 ${countOf(target.id)} 张壁纸不会丢，会变成「未分组」。") },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    onDelete(target)
                }) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            }
        )
    }
}

/** 分组封面卡：组里第一张壁纸当封面 + 底部渐变 + 组名/张数 */
@Composable
private fun GroupCoverCard(
    name: String,
    phone: Boolean,
    count: Int,
    cover: WallpaperItem?,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    val ctx = LocalContext.current
    val file = remember(cover?.id) {
        cover?.let { File(File(ctx.filesDir, "wallpapers"), it.fileName) }
    }
    val thumb = if (file != null) rememberThumb(file, 520) else null

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(if (phone) 4f / 3f else 1.5f)
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable { onClick() }
    ) {
        if (thumb != null) {
            Image(
                bitmap = thumb,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.4f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.72f)
                        )
                    )
            )
        } else {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    "空分组",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 14.dp, end = 14.dp, bottom = 12.dp)
        ) {
            Text(
                text = name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (thumb != null) Color.White else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "$count 张",
                style = MaterialTheme.typography.bodySmall,
                color = if (thumb != null) Color.White.copy(alpha = 0.85f)
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(6.dp)
                .size(26.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.45f))
                .clickable { onDelete() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = "删除分组",
                tint = Color.White,
                modifier = Modifier.size(15.dp)
            )
        }
    }
}

// ------------------------------------------------------------------ 设置页
@Composable
private fun SettingsPage(
    wide: Boolean,
    phone: Boolean,
    accentKey: String,
    appearance: String,
    launchMode: String,
    launchFixedPage: Int,
    onLaunchMode: (String) -> Unit,
    onLaunchFixedPage: (Int) -> Unit,
    onReturnHub: () -> Unit,
    autoSwitch: Boolean,
    onAutoSwitch: (Boolean) -> Unit,
    intervalMinutes: Int,
    mode: String,
    lock: Boolean,
    onlyWhenScreenOff: Boolean,
    onOnlyWhenScreenOff: (Boolean) -> Unit,
    scheduleMode: String,
    dailyMinute: Int,
    scopeMode: String,
    scopeGroupId: String?,
    groups: List<WallpaperGroup>,
    ignoringBattery: Boolean,
    hasExactAlarm: Boolean,
    onAccent: (String) -> Unit,
    onAppearance: (String) -> Unit,
    onInterval: (Int) -> Unit,
    onMode: (String) -> Unit,
    onLock: (Boolean) -> Unit,
    onScheduleMode: (String) -> Unit,
    onDailyMinute: (Int) -> Unit,
    onPickTime: () -> Unit,
    aspectOverride: String,
    onAspect: (String) -> Unit,
    onScopeMode: (String) -> Unit,
    onScopeGroup: (String) -> Unit,
    onKeepAlive: () -> Unit,
    onLog: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ModuleHeaderTitle("设置", Modifier.weight(1f))
            ModuleHeaderActions(R.drawable.mascot_settings_header, onReturnHub)
        }
        Spacer(Modifier.height(16.dp))

        SectionCard(title = "启动方式") {
            Text(
                text = "自定义每次打开 App 时默认显示的界面",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    "hub" to "显示起始页",
                    "last" to "记住上次模块",
                    "fixed" to "固定直达"
                ).forEach { (k, lb) ->
                    FilterChip(
                        selected = launchMode == k,
                        onClick = { onLaunchMode(k) },
                        label = { Text(lb) },
                        colors = chipColors()
                    )
                }
            }
            if (launchMode == "fixed") {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AppModule.ordered.forEach { item ->
                        FilterChip(
                            selected = launchFixedPage == item.id,
                            onClick = { onLaunchFixedPage(item.id) },
                            label = { Text(item.title) },
                            colors = chipColors()
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        SectionCard(title = "自动切换") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("自动更换壁纸", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        text = if (autoSwitch) "按下面的规则自动切换" else "已暂停，只保留手动切换",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = autoSwitch, onCheckedChange = onAutoSwitch)
            }
            Text(
                text = "关掉后不再排闹钟，也不会在后台被唤醒；想恢复随时打开即可。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(Modifier.height(12.dp))
        SectionCard(title = "主题") {
            if (appearance == "auto") {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    ACCENTS.forEach { a ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            val selected = a.key == accentKey
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(a.seed)
                                    .border(
                                        width = if (selected) 3.dp else 0.dp,
                                        color = if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                        shape = CircleShape
                                    )
                                    .clickable { onAccent(a.key) },
                                contentAlignment = Alignment.Center
                            ) {
                                if (selected) {
                                    Text(
                                        "✓",
                                        color = if (a.seed.red * 0.299f + a.seed.green * 0.587f + a.seed.blue * 0.114f > 0.55f)
                                            Color(0xFF1B1B1F) else Color.White,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = a.name,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                APPEARANCES.forEach { (key, label) ->
                    FilterChip(
                        selected = appearance == key,
                        onClick = { onAppearance(key) },
                        label = { Text(label) },
                        colors = chipColors()
                    )
                }
            }
            Text(
                text = if (appearance == "auto") {
                    "跟随系统时会记住这里选择的强调色。"
                } else {
                    "浅色和深色使用石墨色。切回跟随系统会恢复之前的强调色。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(Modifier.height(12.dp))
        SectionCard(title = "壁纸比例") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    "auto" to "自动",
                    "tablet" to "平板横图",
                    "phone" to "手机竖图"
                ).forEach { (key, label) ->
                    FilterChip(
                        selected = aspectOverride == key,
                        onClick = { onAspect(key) },
                        label = { Text(label) },
                        colors = chipColors()
                    )
                }
            }
            Text(
                text = "自动判断：屏幕最短边 ≥ 600dp 用横图（平板），否则竖图（手机）。判断错时手动选一个即可。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(Modifier.height(12.dp))
        SectionCard(title = "轮播范围") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = scopeMode != "group",
                    onClick = { onScopeMode("all") },
                    label = { Text("全部壁纸") },
                    colors = chipColors()
                )
                FilterChip(
                    selected = scopeMode == "group",
                    onClick = { onScopeMode("group") },
                    label = { Text("指定分组") },
                    colors = chipColors()
                )
            }
            if (scopeMode == "group") {
                if (groups.isEmpty()) {
                    Text(
                        "还没有分组，先去「分组」页建一个",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                } else {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        groups.forEach { g ->
                            FilterChip(
                                selected = scopeGroupId == g.id,
                                onClick = { onScopeGroup(g.id) },
                                label = { Text(g.name) },
                                colors = chipColors()
                            )
                        }
                    }
                    Text(
                        "只在这一组里轮换；组空了会自动回退到全部",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        SectionCard(title = "切换方式") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = scheduleMode == "interval",
                    onClick = { onScheduleMode("interval") },
                    label = { Text("按间隔") },
                    colors = chipColors()
                )
                FilterChip(
                    selected = scheduleMode == "daily",
                    onClick = { onScheduleMode("daily") },
                    label = { Text("每天定时") },
                    colors = chipColors()
                )
            }
            if (scheduleMode == "interval") {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TEST_INTERVALS.forEach { m ->
                        FilterChip(
                            selected = intervalMinutes == m,
                            onClick = { onInterval(m) },
                            label = { Text("$m 分") },
                            colors = chipColors()
                        )
                    }
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DAILY_INTERVALS.forEach { m ->
                        FilterChip(
                            selected = intervalMinutes == m,
                            onClick = { onInterval(m) },
                            label = { Text(chipLabel(m)) },
                            colors = chipColors()
                        )
                    }
                }
                if (intervalMinutes < 60) {
                    Text(
                        "短间隔只用于验证，验证完记得改回 24 小时",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("每天切换时间", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "到点那一刻换一张",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        clockText(dailyMinute),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = onPickTime) { Text("修改") }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        SectionCard(title = "切换规则") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = mode == "seq",
                    onClick = { onMode("seq") },
                    label = { Text("顺序") },
                    colors = chipColors()
                )
                FilterChip(
                    selected = mode == "rand",
                    onClick = { onMode("rand") },
                    label = { Text("随机") },
                    colors = chipColors()
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("锁屏一起换", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "关闭后只换桌面壁纸",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = lock, onCheckedChange = onLock)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("仅屏幕熄灭时切换", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        if (onlyWhenScreenOff) "到点先跳过，等你锁屏后再换"
                        else "到点立刻换（可能短暂闪一下）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = onlyWhenScreenOff, onCheckedChange = onOnlyWhenScreenOff)
            }
        }

        Spacer(Modifier.height(12.dp))
        SectionCard(title = "后台与诊断") {
            SettingRow(
                title = "后台保活",
                subtitle = when {
                    !ignoringBattery && !hasExactAlarm -> "电池优化、精确闹钟都未开启"
                    !ignoringBattery -> "电池优化未开启"
                    !hasExactAlarm -> "精确闹钟未开启"
                    else -> "都开好了"
                },
                ok = ignoringBattery && hasExactAlarm,
                onClick = onKeepAlive
            )
            SettingRow(
                title = "运行日志",
                subtitle = "查看闹钟、切换、小组件的执行记录",
                ok = null,
                onClick = onLog
            )
        }

        Spacer(Modifier.height(12.dp))
        TodoWidgetSettingsCard()

        Spacer(Modifier.height(12.dp))
        CalendarWidgetSettingsCard()

        Spacer(Modifier.height(12.dp))
        LanSettings()

        Spacer(Modifier.height(12.dp))
        MemoBackupSettingsCard(onShowMessage = onShowMessage)

        Spacer(Modifier.height(12.dp))
        BillSettingsCard(onShowMessage = onShowMessage)

        Spacer(Modifier.height(12.dp))
        Text(
            text = "长按桌面空白处 → 小组件 → Violet Toolbox。壁纸 01–02，待办 03–04，日历 05–08。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(100.dp))
    }
}

@Composable
internal fun SectionCard(title: String, content: @Composable () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            content()
        }
    }
}

@Composable
private fun CalendarCaptionColors(label: String, initial: String, save: (String) -> Unit) {
    var selected by remember(initial) { mutableStateOf(initial) }
    Text(label, style = MaterialTheme.typography.bodyMedium)
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        val theme = Accent("", "主题", MaterialTheme.colorScheme.primary)
        (listOf(theme) + ACCENTS).forEach { choice ->
            Column(
                Modifier.width(44.dp).clickable {
                    selected = choice.key
                    save(choice.key)
                }.padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(Modifier.size(28.dp).background(choice.seed, CircleShape), contentAlignment = Alignment.Center) {
                    if (selected == choice.key) Text("✓", color = if (choice.seed.green > 0.6f) Color.Black else Color.White)
                }
                Text(choice.name, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun CalendarWidgetSettingsCard() {
    val ctx = LocalContext.current.applicationContext
    val prefs = remember(ctx) { CalendarPrefs(ctx) }
    var background by remember(prefs) { mutableStateOf(prefs.widgetBackground) }
    var tapAction by remember(prefs) { mutableStateOf(prefs.widgetTapAction) }
    SectionCard("日历小组件") {
        Text(
            "所有日历组件共用背景。磨砂底色和浓度与待办小组件同步。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CalendarWidgetBackground.entries.forEach { style ->
                FilterChip(
                    selected = background == style,
                    onClick = {
                        if (style != background) {
                            prefs.widgetBackground = style
                            background = style
                            CalendarWidgets.refreshSoon(ctx)
                        }
                    },
                    label = { Text(style.label) },
                    colors = chipColors()
                )
            }
        }
        HorizontalDivider()
        Text("月历 A / B · 日期下方文字", style = MaterialTheme.typography.titleSmall)
        CalendarCaptionColors(CalendarKind.SPECIAL_EVENT.label, prefs.specialEventColor) { prefs.specialEventColor = it }
        CalendarCaptionColors(CalendarKind.SPECIAL_DATE.label, prefs.specialDateColor) { prefs.specialDateColor = it }
        Text("日期、农历和休班角标跟随主题。", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider()
        Text("点击日期时", style = MaterialTheme.typography.bodyMedium)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CalendarWidgetTapAction.entries.forEach { action ->
                FilterChip(
                    selected = tapAction == action,
                    onClick = {
                        if (action != tapAction) {
                            prefs.widgetTapAction = action
                            tapAction = action
                            CalendarWidgets.refreshSoon(ctx)
                        }
                    },
                    label = { Text(action.label) },
                    colors = chipColors()
                )
            }
        }
        Text(
            if (tapAction == CalendarWidgetTapAction.QUICK_ADD) "直接在桌面打开所选日期的事项编辑窗口。"
            else "打开应用并跳转到所选日期。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SettingRow(
    title: String,
    subtitle: String,
    ok: Boolean?,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = when (ok) {
                    true -> Color(0xFF2E7D32)
                    false -> MaterialTheme.colorScheme.error
                    null -> MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
        Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ------------------------------------------------------------------ 弹窗
@Composable
private fun KeepAliveDialog(
    ignoringBattery: Boolean,
    hasExactAlarm: Boolean,
    nextAt: Long,
    lastSwitchAt: Long,
    lastSource: String?,
    onDismiss: () -> Unit,
    onRequestBattery: () -> Unit,
    onRequestExact: () -> Unit,
    onOpenAutoStart: () -> Unit,
    onOpenLog: () -> Unit,
    onTest: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("后台保活") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "小米的后台管理会把定时任务压掉。三项都开上，锁屏、划掉后台也能准点切换。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                KeepAliveRow(
                    "忽略电池优化", "省电策略改为「无限制」",
                    if (ignoringBattery) "已开启" else "未开启", ignoringBattery,
                    if (ignoringBattery) "已完成" else "去开启", onRequestBattery
                )
                KeepAliveRow(
                    "精确闹钟", "「闹钟和提醒」权限",
                    if (hasExactAlarm) "已开启" else "未开启", hasExactAlarm,
                    if (hasExactAlarm) "已完成" else "去开启", onRequestExact
                )
                KeepAliveRow("自启动", "小米系统里允许本应用自启动", "需手动确认", null, "去设置", onOpenAutoStart)
                HorizontalDivider()
                Text(
                    "上次切换：" + if (lastSwitchAt > 0) timeText(lastSwitchAt) + "（" + (lastSource ?: "未知") + "）" else "还没有记录",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "下次切换：" + if (nextAt > 0) whenText(nextAt) else "未安排",
                    style = MaterialTheme.typography.bodySmall
                )
                Row {
                    TextButton(onClick = onTest) { Text("30 秒后测试") }
                    TextButton(onClick = onOpenLog) { Text("查看日志") }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}

@Composable
private fun KeepAliveRow(
    title: String,
    desc: String,
    state: String,
    ok: Boolean?,
    actionText: String,
    onAction: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.width(6.dp))
                Text(
                    state,
                    fontSize = 12.sp,
                    color = when (ok) {
                        true -> Color(0xFF2E7D32)
                        false -> MaterialTheme.colorScheme.error
                        null -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
            Text(
                desc,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        TextButton(onClick = onAction) { Text(actionText) }
    }
}

@Composable
private fun LogDialog(
    text: String,
    onDismiss: () -> Unit,
    onRefresh: () -> Unit,
    onClear: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("运行日志") },
        text = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 200.dp, max = 420.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(10.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = text.ifBlank { "还没有日志。切换几次再来看。" },
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        lineHeight = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
        dismissButton = {
            Row {
                TextButton(onClick = { clipboard.setText(AnnotatedString(text)) }) { Text("复制") }
                TextButton(onClick = onRefresh) { Text("刷新") }
                TextButton(onClick = onClear) { Text("清空") }
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimePickDialog(
    initialMinute: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    val state = rememberTimePickerState(
        initialHour = initialMinute / 60,
        initialMinute = initialMinute % 60,
        is24Hour = true
    )
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.padding(24.dp)
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("每天几点切换", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(12.dp))
                TimePicker(state = state)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                    TextButton(onClick = { onConfirm(state.hour * 60 + state.minute) }) { Text("确定") }
                }
            }
        }
    }
}

@Composable
private fun MoveGroupDialog(
    item: WallpaperItem,
    groups: List<WallpaperGroup>,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("移动分组") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    "未分组",
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onPick("") }
                        .padding(horizontal = 10.dp, vertical = 12.dp)
                )
                groups.forEach { g ->
                    Text(
                        text = g.name + if (g.id == item.groupId) "（当前）" else "",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onPick(g.id) }
                            .padding(horizontal = 10.dp, vertical = 12.dp)
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

// ------------------------------------------------------------------ 小工具
/** 缩略图缓存按字节计：最多占应用可用内存的 1/8，避免张数一多把内存吃满 */
internal object ThumbCache {
    val cache = object : LruCache<String, ImageBitmap>(
        (Runtime.getRuntime().maxMemory() / 1024L / 8L).toInt().coerceIn(16 * 1024, 64 * 1024)
    ) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            (value.asAndroidBitmap().byteCount / 1024).coerceAtLeast(1)
    }

    fun evictAll() = cache.evictAll()
}

@Composable
private fun rememberThumb(file: File, px: Int = 480): ImageBitmap? {
    val key = file.path + "|" + file.length() + "|" + px
    ThumbCache.cache.get(key)?.let { return it }
    val loaded by produceState<ImageBitmap?>(initialValue = null, key) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.path, bounds)
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= px) sample *= 2
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeFile(file.path, opts)?.asImageBitmap()
            }.getOrNull()
        }
    }
    if (loaded != null) ThumbCache.cache.put(key, loaded)
    return loaded
}

private fun clockText(minuteOfDay: Int): String =
    String.format(Locale.CHINA, "%02d:%02d", minuteOfDay / 60, minuteOfDay % 60)

private fun chipLabel(minutes: Int): String = when (minutes) {
    360 -> "6 小时"
    720 -> "12 小时"
    1440 -> "24 小时"
    2880 -> "2 天"
    4320 -> "3 天"
    10080 -> "7 天"
    else -> if (minutes < 60) "$minutes 分" else "${minutes / 60} 小时"
}

private fun intervalLabel(minutes: Int): String = when {
    minutes < 60 -> "$minutes 分钟"
    minutes == 1440 -> "24 小时"
    minutes == 2880 -> "48 小时"
    minutes == 4320 -> "3 天"
    minutes == 10080 -> "7 天"
    minutes % 60 == 0 -> "${minutes / 60} 小时"
    else -> "$minutes 分钟"
}

private fun whenText(nextAt: Long): String =
    SimpleDateFormat("M月d日 HH:mm", Locale.CHINA).format(Date(nextAt))

private fun timeText(at: Long): String =
    SimpleDateFormat("M月d日 HH:mm", Locale.CHINA).format(Date(at))

private fun remainText(nextAt: Long): String {
    val diff = nextAt - System.currentTimeMillis()
    if (diff <= 0L) return "马上切换"
    val h = diff / 3_600_000L
    val m = (diff % 3_600_000L) / 60_000L
    return when {
        h >= 48 -> "还剩 ${h / 24} 天"
        h >= 1 -> "还剩 $h 小时"
        else -> "还剩 ${m.coerceAtLeast(1)} 分钟"
    }
}
