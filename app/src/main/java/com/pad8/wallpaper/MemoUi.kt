package com.pad8.wallpaper

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.os.Build
import android.util.LruCache
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.core.content.ContextCompat
import java.time.LocalDate
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** 与现有实心导航图标（Home / List / Settings）同体量的实心折角记事本图标 */
val MemoNavIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "MemoNavIcon",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(fill = SolidColor(Color.Black)) {
            // 实心折角纸张外框 + 内部两条镂空横线（even-odd 规则在 Material 矢量中直接用反向路径或简单折角实心）
            moveTo(14f, 2f)
            lineTo(6f, 2f)
            curveTo(4.9f, 2f, 4f, 2.9f, 4f, 4f)
            lineTo(4f, 20f)
            curveTo(4f, 21.1f, 4.9f, 22f, 6f, 22f)
            lineTo(18f, 22f)
            curveTo(19.1f, 22f, 20f, 21.1f, 20f, 20f)
            lineTo(20f, 8f)
            lineTo(14f, 2f)
            close()
            // 镂空横线 1（逆时针）
            moveTo(16f, 14f)
            lineTo(8f, 14f)
            lineTo(8f, 12f)
            lineTo(16f, 12f)
            lineTo(16f, 14f)
            close()
            // 镂空横线 2
            moveTo(13f, 18f)
            lineTo(8f, 18f)
            lineTo(8f, 16f)
            lineTo(13f, 16f)
            lineTo(13f, 18f)
            close()
            // 右上折角亮部
            moveTo(13f, 9f)
            lineTo(13f, 3.5f)
            lineTo(18.5f, 9f)
            lineTo(13f, 9f)
            close()
        }
    }.build()
}

private val PRIO_HIGH = Color(0xFFEF4444)
private val PRIO_MID = Color(0xFFF59E0B)
private val PRIO_LOW = Color(0xFF10B981)

@Composable
private fun memoChipColors() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    labelColor = MaterialTheme.colorScheme.onSurfaceVariant
)

private val memoTimeFmt = ThreadLocal.withInitial { SimpleDateFormat("M月d日 HH:mm", Locale.CHINA) }

private fun formatMemoTime(ms: Long): String {
    if (ms <= 0L) return ""
    return memoTimeFmt.get()?.format(Date(ms)) ?: ""
}

/** 小米笔记风格时间戳，例如「11月28日 晚上10:52」 */
private fun formatMemoEditorTime(ms: Long): String {
    val target = if (ms > 0L) ms else System.currentTimeMillis()
    val cal = Calendar.getInstance().apply { timeInMillis = target }
    val month = cal.get(Calendar.MONTH) + 1
    val day = cal.get(Calendar.DAY_OF_MONTH)
    val hour24 = cal.get(Calendar.HOUR_OF_DAY)
    val minute = cal.get(Calendar.MINUTE)
    val period = when (hour24) {
        in 0..5 -> "凌晨"
        in 6..11 -> "上午"
        12 -> "中午"
        in 13..17 -> "下午"
        else -> "晚上"
    }
    val hour12 = when {
        hour24 == 0 -> 12
        hour24 > 12 -> hour24 - 12
        else -> hour24
    }
    return String.format(Locale.CHINA, "%d月%d日 %s%d:%02d", month, day, period, hour12, minute)
}

private val EditorBackIcon: ImageVector by lazy {
    ImageVector.Builder("EditorBack", 24.dp, 24.dp, 24f, 24f).apply {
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

private val EditorPinFilledIcon: ImageVector by lazy {
    ImageVector.Builder("EditorPinFilled", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(7f, 4f)
            lineTo(17f, 4f)
            lineTo(15.5f, 11f)
            lineTo(18.5f, 14f)
            lineTo(13f, 14f)
            lineTo(13f, 21f)
            lineTo(11f, 21f)
            lineTo(11f, 14f)
            lineTo(5.5f, 14f)
            lineTo(8.5f, 11f)
            close()
        }
    }.build()
}

private val EditorPinOutlineIcon: ImageVector by lazy {
    ImageVector.Builder("EditorPinOutline", 24.dp, 24.dp, 24f, 24f).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.9f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(7.5f, 4.5f)
            lineTo(16.5f, 4.5f)
            lineTo(15f, 11f)
            lineTo(18f, 14f)
            lineTo(6f, 14f)
            lineTo(9f, 11f)
            close()
            moveTo(12f, 14f)
            lineTo(12f, 20.5f)
        }
    }.build()
}

private val EditorPhotoIcon: ImageVector by lazy {
    ImageVector.Builder("EditorPhoto", 24.dp, 24.dp, 24f, 24f).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.9f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(5f, 5f)
            lineTo(19f, 5f)
            quadTo(21f, 5f, 21f, 7f)
            lineTo(21f, 17f)
            quadTo(21f, 19f, 19f, 19f)
            lineTo(5f, 19f)
            quadTo(3f, 19f, 3f, 17f)
            lineTo(3f, 7f)
            quadTo(3f, 5f, 5f, 5f)
            close()
            moveTo(4.5f, 16.5f)
            lineTo(9.5f, 11.5f)
            lineTo(13f, 15f)
            lineTo(15.5f, 12.5f)
            lineTo(19.5f, 16.5f)
        }
        path(fill = SolidColor(Color.Black)) {
            moveTo(8.5f, 8.2f)
            arcTo(1.3f, 1.3f, 0f, true, true, 8.49f, 8.2f)
            close()
        }
    }.build()
}

private val EditorMoreIcon: ImageVector by lazy {
    ImageVector.Builder("EditorMore", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(12f, 5.2f)
            arcTo(1.6f, 1.6f, 0f, true, true, 11.99f, 5.2f)
            close()
            moveTo(12f, 10.4f)
            arcTo(1.6f, 1.6f, 0f, true, true, 11.99f, 10.4f)
            close()
            moveTo(12f, 15.6f)
            arcTo(1.6f, 1.6f, 0f, true, true, 11.99f, 15.6f)
            close()
        }
    }.build()
}

private val EditorChevronDownIcon: ImageVector by lazy {
    ImageVector.Builder("EditorChevronDown", 16.dp, 16.dp, 16f, 16f).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.7f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(4.2f, 6.2f)
            lineTo(8f, 10f)
            lineTo(11.8f, 6.2f)
        }
    }.build()
}

internal object MemoThumbCache {
    val cache = object : LruCache<String, ImageBitmap>(
        (Runtime.getRuntime().maxMemory() / 1024L / 16L).toInt().coerceIn(8 * 1024, 24 * 1024)
    ) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            (value.asAndroidBitmap().byteCount / 1024).coerceAtLeast(1)
    }

    fun evictAll() = cache.evictAll()
}

@Composable
private fun rememberMemoThumb(file: File, maxPx: Int = 420): ImageBitmap? {
    val key = file.path + "|" + file.length() + "|" + maxPx
    MemoThumbCache.cache.get(key)?.let { return it }
    val bmp by produceState<ImageBitmap?>(initialValue = null, key) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.path, bounds)
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxPx) sample *= 2
                BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
                    ?.asImageBitmap()
            }.getOrNull()
        }
    }
    if (bmp != null) MemoThumbCache.cache.put(key, bmp)
    return bmp
}

/** 记事页状态控制器：供 AppScreen 的 FAB 联动当前子页（待办 / 备忘录） */
class MemoPageActions {
    var onFabClick: () -> Unit = {}
    var openTodoId by mutableStateOf<String?>(null)
    var activeSubTab by mutableStateOf(0) // 0=待办, 1=备忘录
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MemoPage(
    wide: Boolean,
    phone: Boolean,
    actions: MemoPageActions,
    onReturnHub: () -> Unit = {},
    onShowMessage: (String) -> Unit
) {
    val ctx = LocalContext.current.applicationContext
    val repo = remember { MemoRepo.get(ctx) }
    val scope = rememberCoroutineScope()

    var todos by remember { mutableStateOf<List<TodoItem>>(emptyList()) }
    var memos by remember { mutableStateOf<List<MemoNote>>(emptyList()) }
    var categories by remember { mutableStateOf<List<MemoCategory>>(emptyList()) }
    var selectedCategory by remember { mutableStateOf("") } // "" = 全部

    var editingTodo by remember { mutableStateOf<TodoItem?>(null) }
    var showNewTodo by remember { mutableStateOf(false) }
    var editingMemo by remember { mutableStateOf<MemoNote?>(null) }
    var showNewMemo by remember { mutableStateOf(false) }
    var showNewCategory by remember { mutableStateOf(false) }
    var pendingDeleteCat by remember { mutableStateOf<MemoCategory?>(null) }
    var previewImage by remember { mutableStateOf<File?>(null) }

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* 授权结果不影响保存待办 */ }

    fun maybeRequestNotifPerm() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (!granted) notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    suspend fun reloadAll() {
        val (t, m, c) = withContext(Dispatchers.IO) {
            Triple(repo.loadTodos(), repo.loadMemos(), repo.loadCategories())
        }
        todos = t
        memos = m
        categories = c
    }

    val rev by repo.revision.collectAsState()
    LaunchedEffect(rev) {
        reloadAll()
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    var today by remember { mutableStateOf(LocalDate.now()) }
    val calendarRepo = remember(ctx) { CalendarRepo.get(ctx) }
    val calendarRevision by calendarRepo.revision.collectAsState()
    val completionRevision by CalendarTodos.revision.collectAsState()
    var todayCalendar by remember(today) { mutableStateOf<List<CalendarTodo>>(emptyList()) }
    LaunchedEffect(today, calendarRevision, completionRevision) {
        todayCalendar = withContext(Dispatchers.IO) { CalendarTodos.load(ctx, today) }
    }
    DisposableEffect(lifecycleOwner, ctx) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                today = LocalDate.now()
                scope.launch { reloadAll() }
            }
        }
        val clock = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                today = LocalDate.now()
            }
        }
        ContextCompat.registerReceiver(ctx, clock, IntentFilter(Intent.ACTION_DATE_CHANGED).apply {
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            ctx.unregisterReceiver(clock)
        }
    }

    LaunchedEffect(actions.openTodoId) {
        val id = actions.openTodoId ?: return@LaunchedEffect
        actions.activeSubTab = 0
        selectedCategory = ""
        val item = withContext(Dispatchers.IO) { repo.loadTodos().firstOrNull { it.id == id } }
        if (item == null) onShowMessage("该待办已删除") else editingTodo = item
        actions.openTodoId = null
    }

    // 绑定外部 FAB 点击
    actions.onFabClick = {
        if (actions.activeSubTab == 0) showNewTodo = true else showNewMemo = true
    }

    val categoryNames = remember(categories) {
        categories.associate { it.id to it.name }
    }
    val visibleTodos = remember(todos, selectedCategory) {
        if (selectedCategory.isEmpty()) todos else todos.filter { it.categoryId == selectedCategory }
    }
    val visibleMemos = remember(memos, selectedCategory) {
        if (selectedCategory.isEmpty()) memos else memos.filter { it.categoryId == selectedCategory }
    }
    val undoneTodos = remember(visibleTodos) { visibleTodos.filterNot { it.done } }
    val doneTodos = remember(visibleTodos) { visibleTodos.filter { it.done } }
    val nextDue = remember(undoneTodos) {
        val now = System.currentTimeMillis()
        undoneTodos.map { it.dueAt }.filter { it > now }.minOrNull() ?: 0L
    }

    fun toggleTodo(item: TodoItem) {
        scope.launch {
            withContext(Dispatchers.IO) {
                repo.toggleTodo(item.id)
                TodoWidgetCore.scheduleFastRefresh(ctx)
            }
        }
    }

    fun toggleCalendarTodo(item: CalendarTodo) {
        scope.launch {
            val saved = withContext(Dispatchers.IO) { CalendarTodos.toggle(ctx, item.key) }
            if (saved) TodoWidgetCore.scheduleFastRefresh(ctx)
            else onShowMessage("今日行程已变化或保存失败，请重试")
        }
    }

    fun clearDoneTodos() {
        scope.launch {
            val n = withContext(Dispatchers.IO) {
                val removed = repo.clearCompletedTodos()
                TodoWidgetCore.scheduleFastRefresh(ctx)
                removed
            }
            if (n > 0) onShowMessage("已清理 $n 条已完成待办")
        }
    }

    Column(Modifier.fillMaxSize()) {
        // 顶部标题与状态卡（严格沿用 WallpapersPage 节奏，去掉小组件按钮）
        Column(Modifier.padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(if (wide) 16.dp else 10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ModuleHeaderTitle("记事", Modifier.weight(1f))
                ModuleHeaderActions(R.drawable.mascot_memo_header, onReturnHub)
            }
            Text(
                text = "待办同步桌面小组件 · 全屏图文备忘与长图导出",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(14.dp))

            // 同款 primaryContainer 淡色摘要卡（完全跟随总主题色切换）
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = if (phone) 14.dp else 16.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = when {
                            undoneTodos.isNotEmpty() -> "今日待办 · ${undoneTodos.size} 项未完成"
                            doneTodos.isNotEmpty() -> "全部待办已完成"
                            else -> "还没有待办事项"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        text = buildString {
                            append("已完成 ${doneTodos.size} 项")
                            if (nextDue > 0L) append(" · 下次提醒 ${formatMemoTime(nextDue)}")
                            else if (memos.isNotEmpty()) append(" · 备忘录 ${memos.size} 条")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            // 标签栏：默认只留「待办」「备忘录」+ 自建分类 + 仅含「+」的 AssistChip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = actions.activeSubTab == 0 && selectedCategory.isEmpty(),
                    onClick = {
                        actions.activeSubTab = 0
                        selectedCategory = ""
                    },
                    label = { Text("待办 ${todos.size}") },
                    colors = memoChipColors()
                )
                FilterChip(
                    selected = actions.activeSubTab == 1 && selectedCategory.isEmpty(),
                    onClick = {
                        actions.activeSubTab = 1
                        selectedCategory = ""
                    },
                    label = { Text("备忘录 ${memos.size}") },
                    colors = memoChipColors()
                )
                categories.forEach { cat ->
                    val sel = selectedCategory == cat.id
                    // 使用单一 Surface + combinedClickable，避免 FilterChip 内部点击吞掉长按删除手势
                    Surface(
                        color = if (sel) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .height(32.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .combinedClickable(
                                onClick = { selectedCategory = if (sel) "" else cat.id },
                                onLongClick = { pendingDeleteCat = cat }
                            )
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = cat.name,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (sel) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                AssistChip(
                    onClick = { showNewCategory = true },
                    label = { Text("+", fontWeight = FontWeight.SemiBold) }
                )
            }
            Spacer(Modifier.height(10.dp))
        }

        // 主体区域：平板横屏双栏（待办时左待办右置顶备忘；备忘时网格），竖屏与手机单栏
        if (wide && actions.activeSubTab == 0) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                TodoListContainer(
                    modifier = Modifier
                        .weight(0.57f)
                        .fillMaxHeight(),
                    today = today,
                    todayCalendar = todayCalendar,
                    onToggleCalendar = ::toggleCalendarTodo,
                    undone = undoneTodos,
                    done = doneTodos,
                    categoryNames = categoryNames,
                    onToggle = ::toggleTodo,
                    onEdit = { editingTodo = it },
                    onClearDone = ::clearDoneTodos
                )
                // 右栏：置顶与最近备忘速览
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier
                        .weight(0.43f)
                        .fillMaxHeight()
                        .padding(bottom = 16.dp)
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "置顶备忘录",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { showNewMemo = true }) {
                                Text("写备忘")
                            }
                        }
                        if (visibleMemos.isEmpty()) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    "暂无备忘录",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                contentPadding = PaddingValues(bottom = 76.dp)
                            ) {
                                items(visibleMemos, key = { it.id }) { note ->
                                    MemoCard(
                                        note = note,
                                        repo = repo,
                                        categoryName = categoryNames[note.categoryId],
                                        onClick = { editingMemo = note },
                                        onImageClick = { previewImage = it }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else if (actions.activeSubTab == 0) {
            TodoListContainer(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                today = today,
                todayCalendar = todayCalendar,
                onToggleCalendar = ::toggleCalendarTodo,
                undone = undoneTodos,
                done = doneTodos,
                categoryNames = categoryNames,
                onToggle = ::toggleTodo,
                onEdit = { editingTodo = it },
                onClearDone = ::clearDoneTodos
            )
        } else {
            // 备忘录子页（横屏 3 列 / 竖屏 2 列 / 手机 1 列）
            if (visibleMemos.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("还没有备忘录", style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "点右下角按钮写一条文字或图文备忘",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                val cols = when {
                    wide -> 3
                    phone -> 1
                    else -> 2
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(cols),
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 96.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(visibleMemos, key = { it.id }) { note ->
                        MemoCard(
                            note = note,
                            repo = repo,
                            categoryName = categoryNames[note.categoryId],
                            onClick = { editingMemo = note },
                            onImageClick = { previewImage = it }
                        )
                    }
                }
            }
        }
    }

    // ---------- 弹窗 ----------

    if (showNewTodo || editingTodo != null) {
        var saving by remember { mutableStateOf(false) }
        TodoEditorDialog(
            initial = editingTodo,
            categories = categories,
            defaultCategoryId = selectedCategory,
            onDismiss = {
                if (saving) return@TodoEditorDialog
                showNewTodo = false
                editingTodo = null
            },
            onSave = { title, priority, pinned, catId, dueAt ->
                if (saving) return@TodoEditorDialog
                saving = true
                val old = editingTodo
                scope.launch {
                    val saved = withContext(Dispatchers.IO) {
                        if (old == null) {
                            repo.addTodo(title, priority, pinned, catId, dueAt) != null
                        } else {
                            val u = old.copy(
                                title = title.trim(),
                                priority = priority,
                                pinned = pinned,
                                categoryId = catId,
                                dueAt = dueAt
                            )
                            repo.updateTodo(u)
                        }
                    }
                    saving = false
                    if (saved) {
                        showNewTodo = false
                        editingTodo = null
                        TodoWidgetCore.scheduleFastRefresh(ctx)
                        if (dueAt > 0L) maybeRequestNotifPerm()
                    } else {
                        onShowMessage("待办保存失败，请重试")
                    }
                }
            },
            onDelete = editingTodo?.takeUnless { saving }?.let { target ->
                {
                    if (!saving) {
                        saving = true
                        scope.launch {
                            val deleted = withContext(Dispatchers.IO) { repo.deleteTodo(target.id) }
                            saving = false
                            if (deleted) {
                                editingTodo = null
                                TodoWidgetCore.scheduleFastRefresh(ctx)
                            } else {
                                onShowMessage("待办删除失败，请重试")
                            }
                        }
                    }
                }
            }
        )
    }

    if (showNewMemo || editingMemo != null) {
        MemoEditorDialog(
            initial = editingMemo,
            wide = wide,
            repo = repo,
            categories = categories,
            defaultCategoryId = selectedCategory,
            onDismiss = {
                showNewMemo = false
                editingMemo = null
            },
            onExportMessage = onShowMessage
        )
    }

    if (showNewCategory) {
        var catName by remember { mutableStateOf("") }
        var saving by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!saving) showNewCategory = false },
            title = { Text("新建分类") },
            text = {
                OutlinedTextField(
                    value = catName,
                    onValueChange = { catName = it },
                    enabled = !saving,
                    singleLine = true,
                    label = { Text("分类名称") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = catName.isNotBlank() && !saving,
                    onClick = {
                        if (saving) return@TextButton
                        val name = catName.trim()
                        saving = true
                        scope.launch {
                            val created = withContext(Dispatchers.IO) { repo.createCategory(name) }
                            saving = false
                            if (created != null) showNewCategory = false else onShowMessage("分类保存失败，请重试")
                        }
                    }
                ) { Text("添加") }
            },
            dismissButton = {
                TextButton(onClick = { showNewCategory = false }, enabled = !saving) { Text("取消") }
            }
        )
    }

    pendingDeleteCat?.let { cat ->
        AlertDialog(
            onDismissRequest = { pendingDeleteCat = null },
            title = { Text("删除分类「${cat.name}」？") },
            text = { Text("不会删除里面的待办和备忘录，只会取消分类标记。") },
            confirmButton = {
                TextButton(onClick = {
                    pendingDeleteCat = null
                    scope.launch {
                        val deleted = withContext(Dispatchers.IO) {
                            val ok = repo.deleteCategory(cat.id)
                            TodoWidgetCore.scheduleRefresh(ctx)
                            ok
                        }
                        if (!deleted) onShowMessage("分类未完全删除，请重试")
                        else if (selectedCategory == cat.id) selectedCategory = ""
                    }
                }) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteCat = null }) { Text("取消") }
            }
        )
    }

    previewImage?.let { file ->
        val full = rememberMemoThumb(file, 1400)
        Dialog(
            onDismissRequest = { previewImage = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.85f))
                    .clickable { previewImage = null },
                contentAlignment = Alignment.Center
            ) {
                if (full != null) {
                    Image(
                        bitmap = full,
                        contentDescription = null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp)
                            .clip(RoundedCornerShape(16.dp)),
                        contentScale = ContentScale.Fit
                    )
                }
            }
        }
    }
}

@Composable
private fun TodoListContainer(
    modifier: Modifier,
    today: LocalDate,
    todayCalendar: List<CalendarTodo>,
    onToggleCalendar: (CalendarTodo) -> Unit,
    undone: List<TodoItem>,
    done: List<TodoItem>,
    categoryNames: Map<String, String>,
    onToggle: (TodoItem) -> Unit,
    onEdit: (TodoItem) -> Unit,
    onClearDone: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(22.dp),
        modifier = modifier.padding(bottom = 16.dp)
    ) {
        if (todayCalendar.isEmpty() && undone.isEmpty() && done.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("还没有待办事项", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "点右下角添加一条，也可以在桌面小组件直接速记",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 90.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (todayCalendar.isNotEmpty()) {
                    item(key = "today_calendar_heading") {
                        Text(
                            CalendarTodos.heading(today),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    items(todayCalendar, key = { "calendar:${it.key}" }) { item ->
                        TodoRowCard(
                            item = item.asRow(),
                            categoryName = item.subtitle,
                            onToggle = { onToggleCalendar(item) },
                            onClick = null
                        )
                    }
                }
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "待办清单（未完成 ${undone.size}）",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        if (done.isNotEmpty()) {
                            Text(
                                text = "清理已完成",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onClearDone() }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
                items(undone, key = { it.id }) { item ->
                    TodoRowCard(
                        item = item,
                        categoryName = categoryNames[item.categoryId],
                        onToggle = { onToggle(item) },
                        onClick = { onEdit(item) },
                        modifier = Modifier.animateItem()
                    )
                }
                if (done.isNotEmpty()) {
                    item(key = "__done_header__") {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "已完成 · 自动沉底（${done.size}）",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.animateItem()
                        )
                    }
                    items(done, key = { it.id }) { item ->
                        TodoRowCard(
                            item = item,
                            categoryName = categoryNames[item.categoryId],
                            onToggle = { onToggle(item) },
                            onClick = { onEdit(item) },
                            modifier = Modifier.animateItem()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TodoRowCard(
    item: TodoItem,
    categoryName: String?,
    onToggle: () -> Unit,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val prioColor = when (item.priority) {
        3 -> PRIO_HIGH
        2 -> PRIO_MID
        1 -> PRIO_LOW
        else -> MaterialTheme.colorScheme.outline
    }
    Surface(
        color = if (item.done) MaterialTheme.colorScheme.surfaceContainerLow
        else MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 左侧小方框：点击直接打勾/取消并沉底
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(if (item.done) MaterialTheme.colorScheme.primary else Color.Transparent)
                    .border(
                        width = if (item.done) 0.dp else 2.dp,
                        color = if (item.done) Color.Transparent else prioColor,
                        shape = RoundedCornerShape(7.dp)
                    )
                    .clickable { onToggle() },
                contentAlignment = Alignment.Center
            ) {
                if (item.done) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = "已完成",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (item.done) FontWeight.Normal else FontWeight.Medium,
                        color = if (item.done) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                        else MaterialTheme.colorScheme.onSurface,
                        textDecoration = if (item.done) TextDecoration.LineThrough else TextDecoration.None,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (item.pinned && !item.done) {
                        Spacer(Modifier.width(6.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = "置顶",
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
                val meta = buildList {
                    when (item.priority) {
                        3 -> add("高优先级")
                        2 -> add("中优先级")
                        1 -> add("低优先级")
                    }
                    if (!categoryName.isNullOrEmpty()) add(categoryName)
                    if (item.dueAt > 0L && !item.done) add("${formatMemoTime(item.dueAt)} 提醒")
                }.joinToString(" · ")
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (item.done) 0.55f else 0.85f)
                    )
                }
            }
        }
    }
}

@Composable
private fun MemoCard(
    note: MemoNote,
    repo: MemoRepo,
    categoryName: String?,
    onClick: () -> Unit,
    onImageClick: (File) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable { onClick() }
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (note.pinned) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = "置顶",
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    text = note.title.ifBlank { "无标题备忘" },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
            if (note.content.isNotBlank()) {
                Text(
                    text = note.content,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (note.images.isNotEmpty()) {
                val firstImg = note.images.first()
                if (note.images.size == 1 && firstImg.startsWith("bill_chart_")) {
                    val f = remember(firstImg) { repo.imageFile(firstImg) }
                    val thumb = rememberMemoThumb(f, 720)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(136.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .clickable { onImageClick(f) }
                    ) {
                        if (thumb != null) {
                            Image(
                                bitmap = thumb,
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Fit
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        note.images.take(4).forEach { fn ->
                            val f = remember(fn) { repo.imageFile(fn) }
                            val thumb = rememberMemoThumb(f, 360)
                            Box(
                                modifier = Modifier
                                    .size(width = 92.dp, height = 68.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .clickable { onImageClick(f) }
                            ) {
                                if (thumb != null) {
                                    Image(
                                        bitmap = thumb,
                                        contentDescription = null,
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Crop
                                    )
                                }
                            }
                        }
                    }
                }
            }
            val foot = buildList {
                if (!categoryName.isNullOrEmpty()) add(categoryName)
                if (note.updatedAt > 0L) add(formatMemoTime(note.updatedAt))
            }.joinToString(" · ")
            if (foot.isNotEmpty()) {
                Text(
                    text = foot,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TodoEditorDialog(
    initial: TodoItem?,
    categories: List<MemoCategory>,
    defaultCategoryId: String,
    onDismiss: () -> Unit,
    onSave: (title: String, priority: Int, pinned: Boolean, catId: String, dueAt: Long) -> Unit,
    onDelete: (() -> Unit)?
) {
    var title by remember { mutableStateOf(initial?.title ?: "") }
    var priority by remember { mutableStateOf(initial?.priority ?: 0) }
    var pinned by remember { mutableStateOf(initial?.pinned ?: false) }
    var catId by remember { mutableStateOf(initial?.categoryId ?: defaultCategoryId) }
    var dueAt by remember { mutableStateOf(initial?.dueAt ?: 0L) }
    var showTimePick by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "新建待办" else "编辑待办") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("待办内容") },
                    singleLine = false,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("优先级", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0 to "无", 1 to "低", 2 to "中", 3 to "高").forEach { (p, label) ->
                        FilterChip(
                            selected = priority == p,
                            onClick = { priority = p },
                            label = { Text(label) },
                            colors = memoChipColors()
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("置顶显示", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Switch(checked = pinned, onCheckedChange = { pinned = it })
                }
                if (categories.isNotEmpty()) {
                    Text("分类", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = catId.isEmpty(),
                            onClick = { catId = "" },
                            label = { Text("未分类") },
                            colors = memoChipColors()
                        )
                        categories.forEach { c ->
                            FilterChip(
                                selected = catId == c.id,
                                onClick = { catId = c.id },
                                label = { Text(c.name) },
                                colors = memoChipColors()
                            )
                        }
                    }
                }
                Text(
                    text = if (dueAt > 0L) "提醒时间：${formatMemoTime(dueAt)}" else "提醒时间：未设置",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AssistChip(onClick = { dueAt = 0L }, label = { Text("不提醒") })
                    AssistChip(
                        onClick = { dueAt = System.currentTimeMillis() + 3_600_000L },
                        label = { Text("1小时后") }
                    )
                    AssistChip(
                        onClick = {
                            val cal = Calendar.getInstance().apply {
                                set(Calendar.HOUR_OF_DAY, 20); set(Calendar.MINUTE, 0)
                                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                                if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
                            }
                            dueAt = cal.timeInMillis
                        },
                        label = { Text("今晚20:00") }
                    )
                    AssistChip(
                        onClick = { showTimePick = true },
                        label = { Text("选时间") }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = title.isNotBlank(),
                onClick = { onSave(title.trim(), priority, pinned, catId, dueAt) }
            ) { Text("保存") }
        },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Text("删除", color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        }
    )

    if (showTimePick) {
        val cal = remember { Calendar.getInstance().apply { if (dueAt > 0L) timeInMillis = dueAt } }
        val tpState = rememberTimePickerState(
            initialHour = cal.get(Calendar.HOUR_OF_DAY),
            initialMinute = cal.get(Calendar.MINUTE),
            is24Hour = true
        )
        Dialog(
            onDismissRequest = { showTimePick = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.padding(24.dp)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("选择提醒时间", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(12.dp))
                    TimePicker(state = tpState)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { showTimePick = false }) { Text("取消") }
                        TextButton(onClick = {
                            val target = Calendar.getInstance().apply {
                                set(Calendar.HOUR_OF_DAY, tpState.hour)
                                set(Calendar.MINUTE, tpState.minute)
                                set(Calendar.SECOND, 0)
                                set(Calendar.MILLISECOND, 0)
                                if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
                            }
                            dueAt = target.timeInMillis
                            showTimePick = false
                        }) { Text("确定") }
                    }
                }
            }
        }
    }
}

/**
 * 参考小米原生笔记的全屏备忘录编辑器：
 * - 整页铺满无边框大标题 + 正文自由画布，正文可视空间最大化
 * - 顶部精简栏：左侧返回（自动保存），右侧置顶 / 插图 / 更多（删除）/ 保存
 * - 副行一体化显示时间、实时字数与可点选分类胶囊，不占用多余纵向空间
 * - 平板横屏自动居中 800dp 舒适阅读列，手机全宽展开
 */
@Composable
internal fun MemoEditorDialog(
    initial: MemoNote?,
    wide: Boolean,
    repo: MemoRepo,
    categories: List<MemoCategory>,
    defaultCategoryId: String,
    onDismiss: () -> Unit,
    onExportMessage: (String) -> Unit = {}
) {
    val ctx = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var titleField by remember { mutableStateOf(TextFieldValue(initial?.title.orEmpty())) }
    var contentField by remember { mutableStateOf(TextFieldValue(initial?.content.orEmpty())) }
    var detailsField by remember { mutableStateOf(TextFieldValue(initial?.extraContent.orEmpty())) }
    val title = titleField.text
    val content = contentField.text
    val extraContent = detailsField.text
    var pinned by remember { mutableStateOf(initial?.pinned ?: false) }
    var catId by remember { mutableStateOf(initial?.categoryId ?: defaultCategoryId) }
    var images by remember { mutableStateOf(initial?.images ?: emptyList()) }
    var addedInSession by remember { mutableStateOf<List<String>>(emptyList()) }
    var showCatMenu by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var previewFile by remember { mutableStateOf<File?>(null) }
    var closed by remember { mutableStateOf(false) }
    var importingImages by remember { mutableStateOf(false) }
    var exportingImg by remember { mutableStateOf(false) }
    var editorBannerMsg by remember { mutableStateOf<String?>(null) }
    // 记账导出的明细正文清空后仍然可以继续输入。
    val hasDetails = initial?.extraContent?.isNotEmpty() == true || extraContent.isNotEmpty()

    val expBgArgb = MaterialTheme.colorScheme.background.toArgb()
    val expCardArgb = MaterialTheme.colorScheme.surface.toArgb()
    val expBorderArgb = MaterialTheme.colorScheme.outlineVariant.toArgb()
    val expTitleArgb = MaterialTheme.colorScheme.onSurface.toArgb()
    val expBodyArgb = MaterialTheme.colorScheme.onSurface.toArgb()
    val expSubArgb = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()
    val expPriArgb = MaterialTheme.colorScheme.primary.toArgb()
    val expChipBgArgb = MaterialTheme.colorScheme.primaryContainer.toArgb()

    val openedAt = remember(initial?.id) { initial?.updatedAt?.takeIf { it > 0L } ?: System.currentTimeMillis() }
    val charCount = remember(content, extraContent) {
        content.count { !it.isWhitespace() } + extraContent.count { !it.isWhitespace() }
    }
    val currentCatName = remember(categories, catId) {
        if (catId.isEmpty()) null else categories.firstOrNull { it.id == catId }?.name
    }

    fun finishEdit(cleanup: List<String> = emptyList(), persist: () -> Boolean) {
        if (closed || importingImages) return
        closed = true
        scope.launch {
            val committed = withContext(Dispatchers.IO) {
                val success = persist()
                if (success) cleanup.forEach(repo::deleteImageFile)
                success
            }
            if (committed) {
                onDismiss()
            } else {
                closed = false
                editorBannerMsg = "备忘录写入失败，请重试"
            }
        }
    }

    fun discardAndClose() = finishEdit(cleanup = addedInSession) {
        initial?.let { repo.deleteMemo(it.id) } ?: true
    }

    /** 返回或点保存时统一处理改动，写入成功后再关闭。 */
    fun saveAndClose() {
        if (closed || importingImages) return
        val trimmedTitle = title.trim()
        val trimmedContent = content.trim()
        val trimmedExtra = extraContent.trim()
        val hasContent = trimmedTitle.isNotEmpty() || trimmedContent.isNotEmpty() || trimmedExtra.isNotEmpty() || images.isNotEmpty()
        val changed = if (initial == null) {
            hasContent
        } else {
            trimmedTitle != initial.title ||
                trimmedContent != initial.content ||
                trimmedExtra != initial.extraContent ||
                pinned != initial.pinned ||
                catId != initial.categoryId ||
                images != initial.images
        }

        when {
            !hasContent -> discardAndClose()
            !changed -> onDismiss()
            else -> {
                val note = MemoNote(
                    id = initial?.id ?: "",
                    title = trimmedTitle,
                    content = trimmedContent,
                    extraContent = trimmedExtra,
                    pinned = pinned,
                    categoryId = catId,
                    images = images
                )
                finishEdit { repo.upsertMemo(note) != null }
            }
        }
    }

    val imgPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(6)
    ) { uris ->
        if (uris.isNotEmpty() && !closed && !importingImages) {
            importingImages = true
            scope.launch {
                val added = withContext(Dispatchers.IO) { uris.mapNotNull { repo.importImage(it) } }
                images = images + added
                addedInSession = addedInSession + added
                importingImages = false
            }
        }
    }

    Dialog(
        onDismissRequest = ::saveAndClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val editorScroll = rememberScrollState()
        val viewport = remember(editorScroll) { MemoEditorViewport(editorScroll) }
        val density = LocalDensity.current
        val keyboardVisible = WindowInsets.ime.getBottom(density) > 0
        val tailPadding = with(density) { (viewport.height.toDp() / 2).coerceAtLeast(72.dp) }
        Surface(
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxSize()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                // 顶部极简栏（小米原生笔记风格）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = if (wide) 16.dp else 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .clickable { saveAndClose() }
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = EditorBackIcon,
                            contentDescription = "返回并自动保存",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(22.dp)
                        )
                        if (wide) {
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "全部备忘录",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(Modifier.weight(1f))

                    // 置顶开关
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(
                                if (pinned) MaterialTheme.colorScheme.primaryContainer
                                else Color.Transparent
                            )
                            .clickable { pinned = !pinned },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (pinned) EditorPinFilledIcon else EditorPinOutlineIcon,
                            contentDescription = if (pinned) "取消置顶" else "置顶备忘",
                            tint = if (pinned) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Spacer(Modifier.width(4.dp))

                    // 插入图片
                    IconButton(onClick = {
                        imgPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }) {
                        Icon(
                            imageVector = EditorPhotoIcon,
                            contentDescription = "插入图片",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(21.dp)
                        )
                    }

                    // 更多菜单（分类 / 删除）
                    Box {
                        IconButton(onClick = { showMoreMenu = true }) {
                            Icon(
                                imageVector = EditorMoreIcon,
                                contentDescription = "更多",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                        DropdownMenu(
                            expanded = showMoreMenu,
                            onDismissRequest = { showMoreMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(if (exportingImg) "正在导出高清长图…" else "导出高清长图（存相册）") },
                                enabled = !exportingImg && (title.isNotBlank() || content.isNotBlank() || extraContent.isNotBlank() || images.isNotEmpty()),
                                onClick = {
                                    showMoreMenu = false
                                    exportingImg = true
                                    val draft = MemoNote(
                                        id = initial?.id ?: "",
                                        title = title.trim(),
                                        content = content.trim(),
                                        extraContent = extraContent.trim(),
                                        pinned = pinned,
                                        categoryId = catId,
                                        images = images,
                                        updatedAt = openedAt
                                    )
                                    val catName = currentCatName
                                    val timeStr = formatMemoEditorTime(openedAt)
                                    scope.launch {
                                        val res = withContext(Dispatchers.IO) {
                                            MemoLongImageExporter.exportToGallery(
                                                ctx = ctx,
                                                note = draft,
                                                repo = repo,
                                                categoryName = catName,
                                                timeLabel = timeStr,
                                                bgArgb = expBgArgb,
                                                cardArgb = expCardArgb,
                                                borderArgb = expBorderArgb,
                                                titleArgb = expTitleArgb,
                                                bodyArgb = expBodyArgb,
                                                subArgb = expSubArgb,
                                                primaryArgb = expPriArgb,
                                                chipBgArgb = expChipBgArgb
                                            )
                                        }
                                        exportingImg = false
                                        editorBannerMsg = res.second
                                        onExportMessage(res.second)
                                    }
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(if (pinned) "取消置顶" else "置顶备忘") },
                                onClick = {
                                    pinned = !pinned
                                    showMoreMenu = false
                                }
                            )
                            if (categories.isNotEmpty()) {
                                DropdownMenuItem(
                                    text = { Text("切换分类") },
                                    onClick = {
                                        showMoreMenu = false
                                        showCatMenu = true
                                    }
                                )
                            }
                            if (initial != null) {
                                DropdownMenuItem(
                                    text = { Text("删除备忘录", color = MaterialTheme.colorScheme.error) },
                                    onClick = {
                                        showMoreMenu = false
                                        showDeleteConfirm = true
                                    }
                                )
                            }
                        }
                    }

                    Spacer(Modifier.width(4.dp))

                    // 保存按钮（手机圆形 ✓ / 平板胶囊「保存」）
                    if (wide) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(18.dp))
                                .clickable { saveAndClose() }
                        ) {
                            Text(
                                text = "保存",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                                .clickable { saveAndClose() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = "保存",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }

                // 导出长图等即时反馈轻提示条（弹窗全屏状态下也能第一时间看见）
                editorBannerMsg?.let { msg ->
                    LaunchedEffect(msg) {
                        kotlinx.coroutines.delay(3200L)
                        editorBannerMsg = null
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = if (wide) 36.dp else 18.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { editorBannerMsg = null }
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }

                MemoEditorScrollColumn(viewport, Modifier.weight(1f)) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = if (wide) 800.dp else Dp.Infinity)
                            .fillMaxWidth()
                            .padding(
                                start = if (wide) 36.dp else 22.dp,
                                end = if (wide) 36.dp else 22.dp,
                                top = if (wide) 14.dp else 8.dp,
                                bottom = tailPadding
                            )
                    ) {
                        // 无边框大号标题
                        MemoCaretField(
                            value = titleField,
                            onValueChange = { titleField = it.copy(text = it.text.replace('\n', ' ')) },
                            viewport = viewport,
                            keyboardVisible = keyboardVisible,
                            textStyle = TextStyle(
                                fontSize = if (wide) 28.sp else 24.sp,
                                lineHeight = if (wide) 36.sp else 32.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            ),
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = {
                                Text(
                                    text = "标题",
                                    fontSize = if (wide) 28.sp else 24.sp,
                                    lineHeight = if (wide) 36.sp else 32.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                                )
                            }
                        )

                        Spacer(Modifier.height(10.dp))

                        // 副行：时间 | 字数 + 可点选分类胶囊 + 置顶标记
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "${formatMemoEditorTime(openedAt)}  |  ${charCount}字",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                            )
                            if (categories.isNotEmpty()) {
                                Box {
                                    Surface(
                                        color = if (currentCatName != null) MaterialTheme.colorScheme.primaryContainer
                                        else MaterialTheme.colorScheme.surfaceContainerHigh,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable { showCatMenu = true }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Text(
                                                text = currentCatName ?: "未分类",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (currentCatName != null) MaterialTheme.colorScheme.onPrimaryContainer
                                                else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Icon(
                                                imageVector = EditorChevronDownIcon,
                                                contentDescription = null,
                                                tint = if (currentCatName != null) MaterialTheme.colorScheme.onPrimaryContainer
                                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(12.dp)
                                            )
                                        }
                                    }
                                    DropdownMenu(
                                        expanded = showCatMenu,
                                        onDismissRequest = { showCatMenu = false }
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("未分类") },
                                            onClick = {
                                                catId = ""
                                                showCatMenu = false
                                            }
                                        )
                                        categories.forEach { c ->
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        text = c.name,
                                                        fontWeight = if (c.id == catId) FontWeight.SemiBold else FontWeight.Normal,
                                                        color = if (c.id == catId) MaterialTheme.colorScheme.primary
                                                        else MaterialTheme.colorScheme.onSurface
                                                    )
                                                },
                                                onClick = {
                                                    catId = c.id
                                                    showCatMenu = false
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                            if (pinned && wide) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text(
                                        text = "已置顶",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(18.dp))

                        // 无边框全幅正文输入区（有下方图表与明细时自适应内容高度，纯文字时给足 460dp 点击区）
                        MemoCaretField(
                            value = contentField,
                            onValueChange = { contentField = it },
                            viewport = viewport,
                            keyboardVisible = keyboardVisible,
                            textStyle = TextStyle(
                                fontSize = if (wide) 17.sp else 16.sp,
                                lineHeight = if (wide) 29.sp else 27.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(
                                    minHeight = when {
                                        hasDetails -> 80.dp
                                        images.isEmpty() -> 460.dp
                                        else -> 220.dp
                                    }
                                ),
                            placeholder = {
                                Text(
                                    text = "开始书写...",
                                    fontSize = if (wide) 17.sp else 16.sp,
                                    lineHeight = if (wide) 29.sp else 27.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.42f)
                                )
                            }
                        )

                        // 附图区：统计环形图整宽清晰呈现，普通照片横向画廊展示
                        if (images.isNotEmpty()) {
                            Spacer(Modifier.height(16.dp))
                            val chartImgs = images.filter { it.startsWith("bill_chart_") }
                            val photoImgs = images.filterNot { it.startsWith("bill_chart_") }

                            chartImgs.forEach { fn ->
                                val f = remember(fn) { repo.imageFile(fn) }
                                val thumb = rememberMemoThumb(f, 1280)
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 12.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                        .clickable { previewFile = f }
                                ) {
                                    if (thumb != null) {
                                        Image(
                                            bitmap = thumb,
                                            contentDescription = "支出占比环形图",
                                            modifier = Modifier.fillMaxWidth(),
                                            contentScale = ContentScale.FillWidth
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(8.dp)
                                            .size(24.dp)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.5f))
                                            .clickable {
                                                images = images - fn
                                                if (fn in addedInSession) {
                                                    addedInSession = addedInSession - fn
                                                    scope.launch(Dispatchers.IO) { repo.deleteImageFile(fn) }
                                                }
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Filled.Close,
                                            contentDescription = "移除图表",
                                            tint = Color.White,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                }
                            }

                            if (photoImgs.isNotEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    photoImgs.forEach { fn ->
                                        val f = remember(fn) { repo.imageFile(fn) }
                                        val thumb = rememberMemoThumb(f, 520)
                                        Box(
                                            modifier = Modifier
                                                .size(
                                                    width = if (wide) 200.dp else 156.dp,
                                                    height = if (wide) 136.dp else 112.dp
                                                )
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                                .clickable { previewFile = f }
                                        ) {
                                            if (thumb != null) {
                                                Image(
                                                    bitmap = thumb,
                                                    contentDescription = null,
                                                    modifier = Modifier.fillMaxSize(),
                                                    contentScale = ContentScale.Crop
                                                )
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(6.dp)
                                                    .size(22.dp)
                                                    .clip(CircleShape)
                                                    .background(Color.Black.copy(alpha = 0.55f))
                                                    .clickable {
                                                        images = images - fn
                                                        if (fn in addedInSession) {
                                                            addedInSession = addedInSession - fn
                                                            scope.launch(Dispatchers.IO) { repo.deleteImageFile(fn) }
                                                        }
                                                    },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    Icons.Filled.Close,
                                                    contentDescription = "移除图片",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(13.dp)
                                                )
                                            }
                                        }
                                    }
                                    // 便捷补加图片卡片
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .size(
                                                width = if (wide) 136.dp else 104.dp,
                                                height = if (wide) 136.dp else 112.dp
                                            )
                                            .border(
                                                width = 1.dp,
                                                color = MaterialTheme.colorScheme.outlineVariant,
                                                shape = RoundedCornerShape(14.dp)
                                            )
                                            .clip(RoundedCornerShape(14.dp))
                                            .clickable {
                                                imgPicker.launch(
                                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                                )
                                            }
                                    ) {
                                        Column(
                                            modifier = Modifier.fillMaxSize(),
                                            verticalArrangement = Arrangement.Center,
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            Text(
                                                text = "+",
                                                fontSize = 26.sp,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            Text(
                                                text = "添加图片",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // 环形图下方的大类明细正文（记账生成备忘录专属结构，同样支持自由编辑）
                        if (hasDetails) {
                            Spacer(Modifier.height(14.dp))
                            MemoCaretField(
                                value = detailsField,
                                onValueChange = { detailsField = it },
                                viewport = viewport,
                                keyboardVisible = keyboardVisible,
                                textStyle = TextStyle(
                                    fontSize = if (wide) 16.sp else 15.sp,
                                    lineHeight = if (wide) 27.sp else 25.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 160.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    if (showDeleteConfirm && initial != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("删除这条备忘录？") },
            text = { Text("删除后内容与附图都会一并移除，无法恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    discardAndClose()
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("取消") }
            }
        )
    }

    previewFile?.let { file ->
        val full = rememberMemoThumb(file, 1400)
        Dialog(
            onDismissRequest = { previewFile = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.88f))
                    .clickable { previewFile = null },
                contentAlignment = Alignment.Center
            ) {
                if (full != null) {
                    Image(
                        bitmap = full,
                        contentDescription = null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp)
                            .clip(RoundedCornerShape(16.dp)),
                        contentScale = ContentScale.Fit
                    )
                }
            }
        }
    }
}

private class MemoEditorViewport(val scroll: ScrollState) {
    var height by mutableStateOf(0)
    var coordinates by mutableStateOf<LayoutCoordinates?>(null)
}

@OptIn(ExperimentalFoundationApi::class)
private object MemoCaretBringIntoViewSpec : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MemoEditorScrollColumn(
    viewport: MemoEditorViewport,
    modifier: Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    // 正文可能比视口长很多，避让由光标矩形驱动，避免将整块输入区拉到底。
    CompositionLocalProvider(LocalBringIntoViewSpec provides MemoCaretBringIntoViewSpec) {
        Column(
            modifier = modifier.fillMaxWidth()
                .onSizeChanged { viewport.height = it.height }
                .onGloballyPositioned { viewport.coordinates = it }
                .verticalScroll(viewport.scroll),
            horizontalAlignment = Alignment.CenterHorizontally,
            content = content
        )
    }
}

@Composable
private fun MemoCaretField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    viewport: MemoEditorViewport,
    keyboardVisible: Boolean,
    textStyle: TextStyle,
    modifier: Modifier = Modifier,
    placeholder: (@Composable () -> Unit)? = null
) {
    var focused by remember { mutableStateOf(false) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var field by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val editor = viewport.coordinates
    val visibleHeight = viewport.height
    val gap = with(LocalDensity.current) { 12.dp.roundToPx() }

    LaunchedEffect(value, focused, keyboardVisible, layout, field, editor, visibleHeight, gap) {
        if (!focused || !keyboardVisible) return@LaunchedEffect
        val textLayout = layout ?: return@LaunchedEffect
        if (textLayout.layoutInput.text.text != value.text) return@LaunchedEffect
        val fieldCoordinates = field ?: return@LaunchedEffect
        val viewportCoordinates = editor ?: return@LaunchedEffect
        withFrameNanos { }
        if (!fieldCoordinates.isAttached || !viewportCoordinates.isAttached) return@LaunchedEffect
        val fieldTop = viewportCoordinates.localPositionOf(fieldCoordinates, Offset.Zero).y
        val caretBottom = fieldTop + textLayout.getCursorRect(value.selection.end).bottom
        val scroll = viewport.scroll
        val position = scroll.value
        val target = memoCaretScrollTarget(position, scroll.maxValue, caretBottom, visibleHeight, gap)
        if (target > position) scroll.scrollTo(target)
    }

    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        textStyle = textStyle,
        onTextLayout = { layout = it },
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        modifier = modifier.onFocusChanged { focused = it.isFocused },
        decorationBox = { inner ->
            Box(Modifier.fillMaxWidth().onGloballyPositioned { field = it }) {
                if (value.text.isEmpty()) placeholder?.invoke()
                inner()
            }
        }
    )
}

internal fun memoCaretScrollTarget(scroll: Int, maxScroll: Int, caretBottom: Float, height: Int, gap: Int): Int {
    if (height <= 0 || maxScroll <= scroll || !caretBottom.isFinite()) return scroll
    val visibleBottom = height - gap.coerceIn(0, height / 3)
    val hidden = kotlin.math.ceil((caretBottom - visibleBottom).coerceAtLeast(0f)).toInt()
    return scroll + hidden.coerceAtMost(maxScroll - scroll)
}

/** 放在「设置」页里的待办桌面小组件外观设置卡（不打扰记事页主视觉） */
@Composable
fun TodoWidgetSettingsCard() {
    val ctx = LocalContext.current.applicationContext
    val wPrefs = remember { TodoWidgetPrefs(ctx) }
    val repo = remember { MemoRepo.get(ctx) }

    var bgMode by remember { mutableStateOf(wPrefs.bgMode) }
    var opacity by remember { mutableStateOf(wPrefs.opacity) }
    var textTheme by remember { mutableStateOf(wPrefs.textTheme) }
    var hideCompleted by remember { mutableStateOf(wPrefs.hideCompleted) }
    var catId by remember { mutableStateOf(wPrefs.categoryId) }
    var blurPosX by remember { mutableStateOf(wPrefs.blurPosX) }
    var blurPosY by remember { mutableStateOf(wPrefs.blurPosY) }
    var categories by remember { mutableStateOf<List<MemoCategory>>(emptyList()) }
    val rev by repo.revision.collectAsState()

    LaunchedEffect(rev) {
        categories = withContext(Dispatchers.IO) { repo.loadCategories() }
        catId = wPrefs.categoryId
        blurPosX = wPrefs.blurPosX
        blurPosY = wPrefs.blurPosY
    }

    fun applyChange() {
        TodoWidgetCore.scheduleRefresh(ctx)
    }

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
                text = "待办桌面小组件",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = "长按桌面 → 小组件 → Violet Toolbox，选择 03–04 待办组件。点方框完成待办，点 + 速记。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    "frosted" to "半透明磨砂",
                    "wallpaper_blur" to "壁纸联动虚化",
                    "transparent" to "纯透明"
                ).forEach { (key, label) ->
                    FilterChip(
                        selected = bgMode == key,
                        onClick = {
                            bgMode = key
                            wPrefs.bgMode = key
                            applyChange()
                        },
                        label = { Text(label) },
                        colors = memoChipColors()
                    )
                }
            }
            Column {
                Text(
                    text = "背景浓度：$opacity%",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Slider(
                    value = opacity.toFloat(),
                    onValueChange = { opacity = it.toInt() },
                    onValueChangeFinished = {
                        wPrefs.opacity = opacity
                        if (CalendarPrefs(ctx).widgetBackground == CalendarWidgetBackground.FROSTED) CalendarWidgets.refreshSoon(ctx)
                        applyChange()
                    },
                    valueRange = 0f..85f
                )
            }
            if (bgMode == "wallpaper_blur") {
                Text(
                    text = "覆盖区域对齐：点一次小组件右上角 + 会自动读取桌面位置；若移动了位置，可再点一次 + 或拖动下方滑块微调。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Column {
                    Text(
                        text = "水平位置（左 → 右）：$blurPosX%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Slider(
                        value = blurPosX.toFloat(),
                        onValueChange = { blurPosX = it.toInt() },
                        onValueChangeFinished = {
                            wPrefs.clearAutoWidgetRects()
                            wPrefs.blurPosX = blurPosX
                            applyChange()
                        },
                        valueRange = 0f..100f
                    )
                    Text(
                        text = "垂直位置（上 → 下）：$blurPosY%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Slider(
                        value = blurPosY.toFloat(),
                        onValueChange = { blurPosY = it.toInt() },
                        onValueChangeFinished = {
                            wPrefs.clearAutoWidgetRects()
                            wPrefs.blurPosY = blurPosY
                            applyChange()
                        },
                        valueRange = 0f..100f
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("light" to "浅色白字", "dark" to "深色黑字").forEach { (key, label) ->
                    FilterChip(
                        selected = textTheme == key,
                        onClick = {
                            textTheme = key
                            wPrefs.textTheme = key
                            if (CalendarPrefs(ctx).widgetBackground == CalendarWidgetBackground.FROSTED) CalendarWidgets.refreshSoon(ctx)
                            applyChange()
                        },
                        label = { Text(label) },
                        colors = memoChipColors()
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("桌面隐藏已完成项", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        if (hideCompleted) "勾选后从桌面隐藏（App 里仍保留）" else "勾选后划删除线并自动移到底部",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = hideCompleted,
                    onCheckedChange = {
                        hideCompleted = it
                        wPrefs.hideCompleted = it
                        applyChange()
                    }
                )
            }
            if (categories.isNotEmpty()) {
                Text("桌面显示分类", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = catId.isEmpty(),
                        onClick = {
                            catId = ""
                            wPrefs.categoryId = ""
                            applyChange()
                        },
                        label = { Text("全部") },
                        colors = memoChipColors()
                    )
                    categories.forEach { c ->
                        FilterChip(
                            selected = catId == c.id,
                            onClick = {
                                catId = c.id
                                wPrefs.categoryId = c.id
                                applyChange()
                            },
                            label = { Text(c.name) },
                            colors = memoChipColors()
                        )
                    }
                }
            }
        }
    }
}

/** 放在「设置」页里的记事独立 .zip 备份卡（含待办 + 备忘录 + 全部附图，与记账备份严格分离） */
@Composable
fun MemoBackupSettingsCard(onShowMessage: (String) -> Unit) {
    val ctx = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }

    val exportZipLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null && !busy) {
            busy = true
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    runCatching {
                        MemoBackupManager.exportZip(ctx) { ctx.contentResolver.openOutputStream(uri) }
                    }.getOrElse { false to "导出失败：${it.message}" }
                }
                busy = false
                onShowMessage(res.second)
            }
        }
    }

    val importZipLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null && !busy) {
            busy = true
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    runCatching {
                        ctx.contentResolver.openInputStream(uri)?.use { input ->
                            MemoBackupManager.importZip(ctx, input)
                        } ?: (false to "无法读取所选备份包")
                    }.getOrElse { false to "导入失败：${it.message}" }
                }
                busy = false
                onShowMessage(res.second)
            }
        }
    }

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
                text = "记事数据独立备份（待办 + 备忘含附图）",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = "打包导出为独立 .zip（与记账 JSON 备份分开存放），方便手机与小米平板 8 离线互传；导入时按 ID 无损合并。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    enabled = !busy,
                    onClick = { exportZipLauncher.launch("violet_toolbox_memo_backup.zip") },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (busy) "处理中…" else "导出记事 (.zip)")
                }
                OutlinedButton(
                    enabled = !busy,
                    onClick = { importZipLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("导入记事 (.zip)")
                }
            }
        }
    }
}
