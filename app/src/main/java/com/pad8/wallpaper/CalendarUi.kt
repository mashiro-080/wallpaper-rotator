package com.pad8.wallpaper

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import androidx.core.content.ContextCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal fun formatCalendarMinute(minute: Int): String =
    String.format(Locale.ROOT, "%02d:%02d", minute / 60, minute % 60)

private val dateTitle = DateTimeFormatter.ofPattern("M 月 d 日 · EEEE", Locale.CHINA)
private val monthAndDay = DateTimeFormatter.ofPattern("M 月 d 日", Locale.CHINA)
private val wholeDate = DateTimeFormatter.ofPattern("yyyy 年 M 月 d 日", Locale.CHINA)
private val weekday = "一二三四五六日"

private data class CalendarLayout(val twoPane: Boolean, val spacious: Boolean, val dayHeight: Dp)

private fun calendarLayout(tablet: Boolean, landscape: Boolean, wide: Boolean, width: Dp, height: Dp): CalendarLayout {
    // 使用导航栏扣除后的实际内容宽度，分屏时两栏放不下就回到单列。
    val twoPane = if (tablet) landscape && width >= 780.dp else wide
    val spacious = twoPane || tablet && width >= 560.dp
    val dayHeight = when {
        // 为标题、日期控制和星期标题留出空间，再按最多六周分配剩余高度。
        tablet && twoPane -> ((height - 240.dp) / 6).coerceIn(48.dp, 72.dp)
        spacious -> 58.dp
        else -> 44.dp
    }
    return CalendarLayout(twoPane, spacious, dayHeight)
}

@Composable
internal fun CalendarPage(
    wide: Boolean,
    openRequest: CalendarOpenRequest?,
    onOpenHandled: () -> Unit,
    onReturnHub: () -> Unit,
    onOpenTodo: (String) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val config = LocalConfiguration.current
    val tablet = config.smallestScreenWidthDp >= 600
    val landscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        CalendarPageContent(
            calendarLayout(tablet, landscape, wide, maxWidth, maxHeight),
            openRequest, onOpenHandled, onReturnHub, onOpenTodo, onShowMessage
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun CalendarPageContent(
    layout: CalendarLayout,
    openRequest: CalendarOpenRequest?,
    onOpenHandled: () -> Unit,
    onReturnHub: () -> Unit,
    onOpenTodo: (String) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val app = LocalContext.current.applicationContext
    val prefs = remember { CalendarPrefs(app) }
    val repo = remember { CalendarRepo.get(app) }
    val memo = remember { MemoRepo.get(app) }
    val scope = rememberCoroutineScope()
    var zone by remember { mutableStateOf(ZoneId.systemDefault()) }
    var today by remember { mutableStateOf(LocalDate.now(zone)) }
    DisposableEffect(app) {
        val clock = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                zone = ZoneId.systemDefault()
                today = LocalDate.now(zone)
            }
        }
        val filter = IntentFilter(Intent.ACTION_DATE_CHANGED).apply {
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(app, clock, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { app.unregisterReceiver(clock) }
    }
    var selectedDay by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    val selected = LocalDate.ofEpochDay(selectedDay)
    val month = YearMonth.from(selected)
    var lunar by remember { mutableStateOf(prefs.showLunar) }
    var holidays by remember { mutableStateOf(prefs.showHolidays) }
    var showSpecial by remember { mutableStateOf(prefs.showSpecialActivities) }
    var showTodos by remember { mutableStateOf(prefs.showTodos) }
    var options by remember { mutableStateOf(false) }
    var browseDate by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<CalendarItem?>(null) }
    val editItem = editing
    var editDraft by remember(editItem) { mutableStateOf(editItem) }
    val editorScroll = key(editItem?.id) { rememberScrollState() }
    var saving by remember { mutableStateOf(false) }
    var items by remember { mutableStateOf<List<CalendarItem>?>(null) }
    var todos by remember { mutableStateOf<Map<LocalDate, List<TodoItem>>>(emptyMap()) }
    val revision by repo.revision.collectAsState()
    val memoRevision by memo.revision.collectAsState()
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) onShowMessage("事项已保存，可在系统设置中开启通知")
    }

    fun openNew(date: LocalDate) {
        if (saving) return
        selectedDay = date.toEpochDay()
        editing = newCalendarDraft(date)
    }

    LaunchedEffect(openRequest) {
        openRequest?.let {
            selectedDay = it.day.toEpochDay()
            if (it.add) openNew(it.day) else editing = null
            onOpenHandled()
        }
    }
    LaunchedEffect(revision) {
        items = withContext(Dispatchers.IO) { repo.load() }
    }
    LaunchedEffect(memoRevision, showTodos, today, zone) {
        todos = if (showTodos) withContext(Dispatchers.IO) {
            CalendarOccurrences.todos(memo.loadTodos(), zone)
        } else emptyMap()
    }
    val grid = remember(month) { CalendarDates.monthGrid(month) }
    val occurrences = remember(items, month) {
        CalendarOccurrences.between(items.orEmpty(), grid.first(), grid.last())
    }
    val todaysEvents = remember(occurrences, selected) { occurrences.filter { it.date == selected } }

    fun save(item: CalendarItem) {
        if (saving) return
        saving = true
        scope.launch {
            val saved = withContext(Dispatchers.IO) { repo.save(item) }
            saving = false
            if (saved) {
                if (editing?.date != item.date || editing?.title.isNullOrBlank()) selectedDay = item.date.toEpochDay()
                editing = null
                if (item.reminderExpired(zone)) {
                    onShowMessage("事项已保存，所选提醒时间已过")
                } else if (app.needsCalendarNotificationPermission(item)) {
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            } else onShowMessage("日历事项保存失败，请重试")
        }
    }

    fun delete(item: CalendarItem) {
        if (saving) return
        saving = true
        scope.launch {
            val deleted = withContext(Dispatchers.IO) { repo.delete(item.id) }
            saving = false
            if (deleted) editing = null else onShowMessage("删除失败，请重试")
        }
    }

    fun go(day: LocalDate) {
        if (saving || day.year !in CalendarDates.supportedYears) return
        selectedDay = day.toEpochDay()
        editing = null
    }

    fun moveMonth(offset: Long) = go(selected.plusMonths(offset))

    BackHandler(enabled = layout.twoPane && editItem != null && !saving) { editing = null }
    val maxContentWidth = when {
        layout.twoPane -> 1300.dp
        layout.spacious -> 760.dp
        else -> Dp.Infinity
    }
    Column(Modifier.widthIn(max = maxContentWidth).fillMaxSize().padding(horizontal = if (layout.spacious) 20.dp else 12.dp)) {
        val headerInset = if (layout.spacious) 0.dp else 8.dp
        Row(
            Modifier.fillMaxWidth().padding(horizontal = headerInset).padding(top = if (layout.twoPane) 16.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ModuleHeaderTitle("日历", Modifier.weight(1f))
            ModuleHeaderActions(R.drawable.mascot_calendar, onReturnHub)
        }
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = headerInset).padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterChip(holidays, {
                holidays = !holidays
                prefs.showHolidays = holidays
            }, { Text("节假日") })
            FilterChip(lunar, {
                lunar = !lunar
                prefs.showLunar = lunar
            }, { Text("农历") })
            FilterChip(showSpecial, {
                showSpecial = !showSpecial
                prefs.showSpecialActivities = showSpecial
            }, { Text("特殊活动") })
            Box {
                TextButton(onClick = { options = true }, modifier = Modifier.width(36.dp),
                    contentPadding = PaddingValues(0.dp)) {
                    Text("⋯", Modifier.semantics { contentDescription = "日历选项" })
                }
                DropdownMenu(expanded = options, onDismissRequest = { options = false }) {
                    DropdownMenuItem(text = { Text(if (showTodos) "隐藏到期待办" else "显示到期待办") }, onClick = {
                        showTodos = !showTodos
                        prefs.showTodos = showTodos
                        options = false
                    })
                }
            }
        }
        val monthView: @Composable () -> Unit = {
            CalendarCard {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { browseDate = true }, modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(start = 0.dp, end = 4.dp)) {
                        Text("${month.year} 年 ${month.monthValue} 月", style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    }
                    CalendarArrow("‹", "上个月") { moveMonth(-1) }
                    CalendarArrow("›", "下个月") { moveMonth(1) }
                    TextButton(onClick = { go(today) }) { Text("今天") }
                }
                AnimatedContent(
                    targetState = month,
                    modifier = Modifier.fillMaxWidth().clipToBounds().pointerInput(selectedDay, saving) {
                        if (saving) return@pointerInput
                        val threshold = 42.dp.toPx()
                        var displacement = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { displacement = 0f },
                            onDragEnd = {
                                when {
                                    displacement <= -threshold -> moveMonth(1)
                                    displacement >= threshold -> moveMonth(-1)
                                }
                            },
                            onHorizontalDrag = { _, distance -> displacement += distance }
                        )
                    },
                    transitionSpec = {
                        when (targetState) {
                            initialState.plusMonths(1) -> slideIntoContainer(SlideDirection.Left, tween(200)) togetherWith
                                slideOutOfContainer(SlideDirection.Left, tween(200))
                            initialState.minusMonths(1) -> slideIntoContainer(SlideDirection.Right, tween(200)) togetherWith
                                slideOutOfContainer(SlideDirection.Right, tween(200))
                            else -> EnterTransition.None togetherWith ExitTransition.None
                        }
                    },
                    label = "月历翻页"
                ) { displayedMonth ->
                    val displayedGrid = remember(displayedMonth) { CalendarDates.monthGrid(displayedMonth) }
                    val displayedOccurrences = if (displayedMonth == month) occurrences else remember(items, displayedGrid) {
                        CalendarOccurrences.between(items.orEmpty(), displayedGrid.first(), displayedGrid.last())
                    }
                    val marks = remember(displayedOccurrences, todos) {
                        displayedOccurrences.mapTo(HashSet(todos.keys)) { it.date }
                    }
                    val specialLabels = remember(displayedOccurrences, showSpecial) {
                        CalendarOccurrences.specialLabels(displayedOccurrences, showSpecial)
                    }
                    MonthCells(displayedGrid, selected, displayedMonth, lunar, holidays, marks, layout.spacious,
                        dayHeight = layout.dayHeight, enabled = displayedMonth == month && !saving,
                        specialLabels = specialLabels, onDay = ::go)
                }
                if (holidays && month.year !in 2025..2027) {
                    Text("该年仅显示节日名称", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        val agenda: @Composable () -> Unit = {
            CalendarCard {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(selected.format(dateTitle), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    CalendarArrow("‹", "前一天") { go(selected.minusDays(1)) }
                    CalendarArrow("›", "后一天") { go(selected.plusDays(1)) }
                    FilledTonalButton(onClick = { openNew(selected) }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text("＋ 添加") }
                }
                if (lunar || holidays) {
                    val detail = remember(selected, lunar, holidays) { CalendarDates.labels(selected, lunar, holidays).detail() }
                    if (detail.isNotEmpty()) Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                HorizontalDivider()
                if (todaysEvents.isEmpty()) Text("当天没有日历事项", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                todaysEvents.forEach { occurrence ->
                    val item = occurrence.item
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled = !saving) {
                        editing = item
                    }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(item.minute?.let(::formatCalendarMinute) ?: "全天", Modifier.width(53.dp), color = MaterialTheme.colorScheme.primary)
                        Text(item.title, Modifier.weight(1f), fontWeight = FontWeight.Medium)
                        Text(item.displayKind(showSpecial) + if (item.annual) " · 每年" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (showSpecial && item.isSpecial) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                val due = todos[selected].orEmpty()
                if (due.isNotEmpty()) {
                    HorizontalDivider()
                    Text("到期待办", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary)
                    due.forEach { todo ->
                        Surface(onClick = { onOpenTodo(todo.id) }, shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer) {
                            Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(todo.title, Modifier.weight(1f), color = MaterialTheme.colorScheme.onTertiaryContainer)
                                Text("查看待办 ›", color = MaterialTheme.colorScheme.onTertiaryContainer, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
        val editView: @Composable (CalendarItem) -> Unit = { item ->
            key(item.id) {
                CalendarEditor(item, editDraft ?: item, { editDraft = it }, saving, { editing = null }, ::save, ::delete)
            }
        }
        val stackedScroll = rememberScrollState()
        val monthScroll = rememberScrollState()
        val agendaScroll = rememberScrollState()
        if (layout.twoPane) {
            Row(Modifier.fillMaxSize().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(Modifier.weight(1.55f).verticalScroll(monthScroll)) { monthView() }
                Column(Modifier.weight(1f).verticalScroll(if (editItem != null) editorScroll else agendaScroll)) {
                    if (editItem != null) editView(editItem) else agenda()
                }
            }
        } else {
            Column(Modifier.verticalScroll(stackedScroll).padding(bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                monthView()
                Text("左右滑动切换月份", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                agenda()
            }
            if (editItem != null) {
                val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                ModalBottomSheet(onDismissRequest = { if (!saving) editing = null }, sheetState = sheet) {
                    Column(Modifier.verticalScroll(editorScroll).padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                        editView(editItem)
                    }
                }
            }
        }
    }
    if (browseDate) CalendarDateDialog(selected, false, onDismiss = { browseDate = false }) { day, _ ->
        go(day)
        browseDate = false
    }
}

@Composable
private fun CalendarCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
private fun CalendarArrow(symbol: String, description: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.width(38.dp).semantics { contentDescription = description },
        contentPadding = PaddingValues(0.dp)) { Text(symbol, fontSize = 22.sp) }
}

@Composable
private fun MonthCells(
    days: List<LocalDate>, selected: LocalDate, month: YearMonth,
    showLunar: Boolean, showHolidays: Boolean, marks: Set<LocalDate>,
    spacious: Boolean, lunarPrimary: Boolean = false, dayHeight: Dp = 44.dp, enabled: Boolean = true,
    specialLabels: Map<LocalDate, String> = emptyMap(),
    onDay: (LocalDate) -> Unit
) = Column(Modifier.fillMaxWidth()) {
    val colors = MaterialTheme.colorScheme
    val cellHeight = if (specialLabels.isEmpty()) dayHeight else dayHeight * LocalDensity.current.fontScale.coerceAtLeast(1f)
    Row(Modifier.fillMaxWidth()) {
        weekday.forEach { label ->
            Box(Modifier.weight(1f).height(22.dp), contentAlignment = Alignment.Center) {
                Text(label.toString(), color = colors.onSurfaceVariant, fontSize = if (spacious) 13.sp else 11.sp)
            }
        }
    }
    days.chunked(7).forEach { week ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            week.forEach { day ->
                val labels = remember(day, showLunar, showHolidays, lunarPrimary) {
                    CalendarDates.labels(day, showLunar || lunarPrimary, showHolidays)
                }
                val (lunar, holiday) = labels
                val isSelected = selected == day
                val thisMonth = if (lunarPrimary && lunar != null) {
                    val a = remember(selected) { CalendarDates.lunar(selected) }
                    a.month == lunar.month && a.leap == lunar.leap && a.year == lunar.year
                } else day.month == month.month
                val marker = labels.badge
                val secondary = if (lunarPrimary) "${day.monthValue}/${day.dayOfMonth}" else labels.cellCaption
                val special = specialLabels[day]
                val fill = when {
                    isSelected -> colors.primaryContainer
                    holiday?.rest == true -> colors.errorContainer.copy(alpha = 0.32f)
                    else -> colors.surfaceContainerLow
                }
                val emphasis = when {
                    isSelected -> colors.onPrimaryContainer
                    !thisMonth -> colors.onSurfaceVariant.copy(alpha = 0.55f)
                    holiday?.rest == true -> colors.error
                    else -> colors.onSurface
                }
                Box(Modifier.weight(1f).height(cellHeight)
                    .clip(RoundedCornerShape(8.dp)).background(fill)
                    .clickable(enabled = enabled && day.year in CalendarDates.supportedYears) { onDay(day) }
                    .semantics {
                        contentDescription = listOfNotNull(day.format(wholeDate), secondary,
                            special?.let { "特殊活动 $it" } ?: "有事项".takeIf { day in marks }).joinToString("，")
                    },
                    contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Text(if (lunarPrimary) lunar?.dayLabel().orEmpty() else day.dayOfMonth.toString(),
                            color = emphasis, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1, fontSize = if (lunarPrimary) 12.sp else if (spacious) 17.sp else 14.sp, lineHeight = 18.sp)
                        if (secondary != null) Text(secondary, color = emphasis, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, fontSize = if (spacious) 11.sp else 9.sp,
                            lineHeight = if (spacious) 13.sp else 11.sp)
                        if (special != null) {
                            Text(special, Modifier.fillMaxWidth().padding(horizontal = 1.dp),
                                color = if (isSelected) colors.onPrimaryContainer else colors.primary,
                                fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, fontSize = if (spacious) 11.sp else 9.sp,
                                lineHeight = if (spacious) 13.sp else 11.sp)
                        } else if (day in marks) {
                            Box(Modifier.padding(top = 1.dp).size(4.dp).clip(CircleShape).background(colors.primary))
                        }
                    }
                    if (marker.isNotEmpty()) Text(marker, Modifier.align(Alignment.TopEnd).padding(end = 2.dp),
                        fontSize = if (spacious) 10.sp else 8.sp, color = if (holiday?.work == true) colors.tertiary else colors.error)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CalendarEditor(initial: CalendarItem, draft: CalendarItem, onDraftChange: (CalendarItem) -> Unit,
    saving: Boolean, onClose: () -> Unit, onSave: (CalendarItem) -> Unit,
    onDelete: ((CalendarItem) -> Unit)? = null, showViewDay: Boolean = true) {
    val existing = onDelete != null && initial.title.isNotBlank()
    var datePicker by remember { mutableStateOf(false) }
    var timePicker by remember { mutableStateOf(false) }
    var reminderTime by remember { mutableStateOf(false) }
    var reminderMenu by remember { mutableStateOf(false) }
    var deleteDialog by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val text = MaterialTheme.typography
    val canSave = !saving && draft.title.isNotBlank()
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = colors.surfaceContainerLow
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(16.dp)) {
            val wide = maxWidth >= 390.dp && LocalDensity.current.fontScale <= 1.2f
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (existing) "编辑事项" else "添加事项",
                        Modifier.weight(1f),
                        style = text.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    FilledTonalIconButton(
                        onClick = onClose,
                        enabled = !saving,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Outlined.Close, contentDescription = "关闭")
                    }
                }
                CalendarEditorDateCard(draft, enabled = !saving) { datePicker = true }
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(colors.surfaceContainerHigh).selectableGroup().padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    CalendarKind.entries.forEach { kind ->
                        val selected = draft.kind == kind
                        Box(
                            Modifier.weight(1f).heightIn(min = 40.dp).clip(RoundedCornerShape(9.dp))
                                .background(if (selected) colors.primaryContainer else Color.Transparent)
                                .selectable(selected, enabled = !saving, role = Role.RadioButton) {
                                    if (!selected) onDraftChange(draft.copy(
                                        kind = kind,
                                        minute = null,
                                        annual = kind != CalendarKind.EVENT,
                                        reminder = 540
                                    ))
                                }
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                kind.label, style = text.labelLarge,
                                color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant
                            )
                        }
                    }
                }
                TextField(
                    value = draft.title,
                    onValueChange = { onDraftChange(draft.copy(title = it.take(160))) },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !saving,
                    singleLine = true,
                    label = { Text("标题") },
                    shape = RoundedCornerShape(12.dp),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = colors.surfaceContainerHigh,
                        unfocusedContainerColor = colors.surfaceContainerHigh,
                        disabledContainerColor = colors.surfaceContainerHigh,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        disabledIndicatorColor = Color.Transparent
                    )
                )
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp))
                        .toggleable(
                            value = draft.isSpecial, enabled = !saving, role = Role.Switch,
                            onValueChange = { onDraftChange(draft.copy(isSpecial = it)) }
                        ).padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("设为特殊活动", Modifier.weight(1f), style = text.bodyMedium)
                    Switch(checked = draft.isSpecial, onCheckedChange = null, enabled = !saving)
                }
                val reminder: @Composable () -> Unit = {
                    Box {
                        val label = when {
                            draft.reminder == null -> "不提醒"
                            draft.minute == null -> "当天 ${formatCalendarMinute(draft.reminder)}"
                            draft.reminder == 0 -> "准时"
                            else -> "提前 ${draft.reminder} 分钟"
                        }
                        CalendarEditorValue("通知提醒", label, !saving, icon = {
                            Icon(Icons.Outlined.Notifications, null, Modifier.size(18.dp))
                        }) { reminderMenu = true }
                        DropdownMenu(reminderMenu, { reminderMenu = false }) {
                            DropdownMenuItem(text = { Text("不提醒") }, onClick = {
                                onDraftChange(draft.copy(reminder = null))
                                reminderMenu = false
                            })
                            if (draft.kind == CalendarKind.EVENT && draft.minute != null) {
                                listOf(0, 5, 15, 30, 60, 1440).forEach { minutes ->
                                    DropdownMenuItem(
                                        text = { Text(if (minutes == 0) "准时" else "提前 $minutes 分钟") },
                                        onClick = {
                                            onDraftChange(draft.copy(reminder = minutes))
                                            reminderMenu = false
                                        }
                                    )
                                }
                            } else {
                                DropdownMenuItem(text = { Text("选择提醒时间") }, onClick = {
                                    reminderTime = true
                                    reminderMenu = false
                                })
                            }
                        }
                    }
                }
                val timing: @Composable () -> Unit = {
                    if (draft.kind == CalendarKind.EVENT) {
                        CalendarEditorValue("时间", draft.minute?.let(::formatCalendarMinute) ?: "全天", !saving,
                            icon = { CalendarEditorClock(colors.primary) }) { timePicker = true }
                    } else {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                if (draft.lunar) "每年按农历重复" else "每年按公历重复",
                                Modifier.weight(1f), style = text.bodyMedium
                            )
                            Switch(draft.annual, { onDraftChange(draft.copy(annual = it)) }, enabled = !saving)
                        }
                    }
                }
                if (wide) {
                    Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(0.85f)) { timing() }
                        Box(Modifier.weight(1.15f)) { reminder() }
                    }
                } else {
                    Column {
                        timing()
                        HorizontalDivider(color = colors.outlineVariant)
                        reminder()
                    }
                }
                val save = { onSave(draft.copy(title = draft.title.trim())) }
                if (wide) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (showViewDay) TextButton(onClick = onClose, enabled = !saving) { Text("查看当天事项") }
                        Spacer(Modifier.weight(1f))
                        if (existing) TextButton(onClick = { deleteDialog = true }, enabled = !saving) {
                            Text("删除", color = colors.error)
                        } else if (!showViewDay) {
                            TextButton(onClick = onClose, enabled = !saving) { Text("取消") }
                        }
                        Button(onClick = save, enabled = canSave, shape = RoundedCornerShape(12.dp)) { Text("保存") }
                    }
                } else {
                    if (showViewDay || existing) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            if (showViewDay) TextButton(onClick = onClose, enabled = !saving) { Text("查看当天事项") }
                            Spacer(Modifier.weight(1f))
                            if (existing) TextButton(onClick = { deleteDialog = true }, enabled = !saving) {
                                Text("删除", color = colors.error)
                            }
                        }
                    }
                    Button(
                        onClick = save, enabled = canSave,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) { Text("保存") }
                }
            }
        }
    }
    if (datePicker) CalendarDateDialog(draft.date, draft.lunar, { datePicker = false }) { date, lunar ->
        onDraftChange(draft.copy(date = date, lunar = lunar))
        datePicker = false
    }
    if (timePicker || reminderTime) {
        val state = rememberTimePickerState(initialHour = ((if (timePicker) draft.minute else draft.reminder) ?: 540) / 60,
            initialMinute = ((if (timePicker) draft.minute else draft.reminder) ?: 540) % 60, is24Hour = true)
        AlertDialog(onDismissRequest = { timePicker = false; reminderTime = false },
            title = { Text(if (timePicker) "选择时间" else "选择提醒时间") },
            text = { TimePicker(state) },
            confirmButton = { TextButton(onClick = {
                val minutes = state.hour * 60 + state.minute
                onDraftChange(if (timePicker) draft.copy(minute = minutes,
                    reminder = draft.reminder?.let { if (draft.minute == null) 15 else it })
                else draft.copy(reminder = minutes))
                timePicker = false
                reminderTime = false
            }) { Text("确认") } },
            dismissButton = { TextButton(onClick = {
                if (timePicker) onDraftChange(draft.copy(minute = null,
                    reminder = draft.reminder?.let { if (draft.minute != null) 540 else it }))
                timePicker = false
                reminderTime = false
            }) { Text(if (timePicker) "设为全天" else "取消") } })
    }
    if (deleteDialog) AlertDialog(onDismissRequest = { deleteDialog = false }, title = { Text("删除此事项？") },
        text = { if (initial.annual) Text("删除后，后续年份也会移除这一事项。") },
        confirmButton = { TextButton(onClick = { deleteDialog = false; onDelete?.invoke(initial) }) { Text("删除") } },
        dismissButton = { TextButton(onClick = { deleteDialog = false }) { Text("取消") } })
}

@Composable
private fun CalendarEditorDateCard(draft: CalendarItem, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val text = MaterialTheme.typography
    val day = draft.date
    val lunar = if (draft.lunar) remember(day) { CalendarDates.lunar(day).label() } else null
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(colors.primaryContainer)
            .clickable(enabled = enabled, onClickLabel = "更改日期", onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(38.dp).clip(RoundedCornerShape(10.dp))
                .background(colors.onPrimaryContainer.copy(alpha = 0.09f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Outlined.DateRange, null, Modifier.size(20.dp), tint = colors.onPrimaryContainer)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("日期 · ${day.year} 年", style = text.labelMedium, color = colors.onPrimaryContainer)
            Text(
                day.format(monthAndDay),
                style = text.titleLarge, fontWeight = FontWeight.SemiBold,
                color = colors.onPrimaryContainer
            )
            if (lunar != null) Text("农历 $lunar", style = text.labelMedium, color = colors.onPrimaryContainer)
        }
        Text("周${weekday[day.dayOfWeek.value - 1]}", style = text.labelLarge, color = colors.onPrimaryContainer)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(17.dp), tint = colors.onPrimaryContainer)
    }
}

@Composable
private fun CalendarEditorValue(title: String, value: String, enabled: Boolean, icon: @Composable () -> Unit, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val text = MaterialTheme.typography
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CompositionLocalProvider(LocalContentColor provides colors.primary) { icon() }
        Text(title, style = text.bodyMedium)
        Text(value, Modifier.weight(1f), color = colors.primary, style = text.bodyMedium, textAlign = androidx.compose.ui.text.style.TextAlign.End)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(16.dp), tint = colors.primary)
    }
}

@Composable
private fun CalendarEditorClock(color: Color) {
    Canvas(Modifier.size(18.dp)) {
        val stroke = 1.5.dp.toPx()
        drawCircle(color, radius = size.minDimension / 2 - stroke, style = Stroke(stroke))
        drawLine(color, Offset(center.x, size.height * 0.25f), center, stroke, StrokeCap.Round)
        drawLine(color, center, Offset(size.width * 0.7f, size.height * 0.63f), stroke, StrokeCap.Round)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CalendarDateDialog(initial: LocalDate, initialLunar: Boolean, onDismiss: () -> Unit, onPick: (LocalDate, Boolean) -> Unit) {
    var date by remember { mutableStateOf(initial) }
    var lunar by remember { mutableStateOf(initialLunar) }
    var quickYear by remember { mutableStateOf(false) }
    val month = YearMonth.from(date)
    val lunarStart = if (lunar) remember(date) { CalendarDates.lunarMonthStart(date) } else date
    val days = remember(month, lunar, lunarStart.takeIf { lunar }) {
        if (!lunar) CalendarDates.monthGrid(month) else {
            val first = CalendarDates.weekStart(lunarStart)
            val last = CalendarDates.nextLunarMonth(lunarStart).minusDays(1)
            val count = ((last.toEpochDay() - first.toEpochDay()) / 7 + 1).toInt() * 7
            List(count) { first.plusDays(it.toLong()) }
        }
    }
    fun move(delta: Int) {
        val next = if (!lunar) date.plusMonths(delta.toLong())
        else if (delta < 0) CalendarDates.lunarMonthStart(lunarStart.minusDays(1))
        else CalendarDates.nextLunarMonth(lunarStart)
        if (next.year in CalendarDates.supportedYears) date = next
    }
    if (quickYear) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = date.toEpochDay() * 86_400_000L, yearRange = CalendarDates.supportedYears
        )
        DatePickerDialog(onDismissRequest = { quickYear = false }, confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { date = LocalDate.ofEpochDay(Math.floorDiv(it, 86_400_000L)) }
                quickYear = false
            }) { Text("确认") }
        }, dismissButton = { TextButton(onClick = { quickYear = false }) { Text("返回") } }) { DatePicker(state) }
        return
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("选择日期") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!lunar, { lunar = false }, { Text("公历") })
                FilterChip(lunar, { lunar = true }, { Text("农历") })
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { quickYear = true }, modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(0.dp)) {
                    val label = if (lunar) "农历 ${CalendarDates.lunar(date).monthLabel()} · ${date.year}"
                    else "${date.year} 年 ${date.monthValue} 月"
                    Text(label, maxLines = 1)
                }
                CalendarArrow("‹", "上个月") { move(-1) }
                CalendarArrow("›", "下个月") { move(1) }
            }
            MonthCells(days, date, month, false, false, emptySet(), false, lunarPrimary = lunar) { date = it }
            Text(date.format(wholeDate) + if (lunar) " · 农历${CalendarDates.lunar(date).label()}" else "",
                Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall)
        }
    }, confirmButton = { TextButton(onClick = { onPick(date, lunar) }) { Text("确认") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}
