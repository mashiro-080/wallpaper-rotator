package com.pad8.wallpaper

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import java.util.UUID

internal fun formatCalendarMinute(minute: Int): String =
    String.format(Locale.ROOT, "%02d:%02d", minute / 60, minute % 60)

private val dateTitle = DateTimeFormatter.ofPattern("M 月 d 日 · EEEE", Locale.CHINA)
private val wholeDate = DateTimeFormatter.ofPattern("yyyy 年 M 月 d 日", Locale.CHINA)
private val weekday = "一二三四五六日"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CalendarPage(
    wide: Boolean,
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
    var showTodos by remember { mutableStateOf(prefs.showTodos) }
    var options by remember { mutableStateOf(false) }
    var browseDate by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<CalendarItem?>(null) }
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
        editing = CalendarItem(UUID.randomUUID().toString(), "", CalendarKind.EVENT, date, false, false, null, 540)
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
    val occurrences = remember(items, month, selected) {
        CalendarOccurrences.between(items.orEmpty(), grid.first(), maxOf(grid.last(), selected.plusDays(31)))
    }
    val todaysEvents = remember(occurrences, selected) { occurrences.filter { it.date == selected } }
    val marks = remember(occurrences, todos) { occurrences.mapTo(HashSet(todos.keys)) { it.date } }
    val next = occurrences.firstOrNull { it.date > selected }
    val nextTodo = todos.entries.filter { it.key > selected }.minByOrNull { it.key }
    val upcomingTodo = nextTodo?.takeIf { next == null || it.key < next.date }

    fun save(item: CalendarItem) {
        if (saving) return
        saving = true
        scope.launch {
            val saved = withContext(Dispatchers.IO) { repo.save(item) }
            saving = false
            if (saved) {
                if (editing?.date != item.date || editing?.title.isNullOrBlank()) selectedDay = item.date.toEpochDay()
                editing = null
                val notify = item.reminder != null
                if (notify && !item.annual && item.reminderAt(item.date, zone)?.let { it <= System.currentTimeMillis() } == true) {
                    onShowMessage("事项已保存，所选提醒时间已过")
                } else if (notify && Build.VERSION.SDK_INT >= 33 &&
                    app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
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
        if (!saving && day.year in CalendarDates.supportedYears) selectedDay = day.toEpochDay()
    }

    BackHandler(enabled = wide && editing != null && !saving) { editing = null }
    Column(Modifier.fillMaxSize().padding(horizontal = if (wide) 20.dp else 12.dp)) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
        ) {
            Row(Modifier.padding(start = 6.dp, end = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                CalendarArrow("‹", "返回首页", onReturnHub)
                Text("日历", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                    maxLines = 1, fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer)
                FilterChip(holidays, {
                    holidays = !holidays
                    prefs.showHolidays = holidays
                    CalendarWidgets.refreshSoon(app)
                }, { Text("节假日") })
                Spacer(Modifier.width(5.dp))
                FilterChip(lunar, {
                    lunar = !lunar
                    prefs.showLunar = lunar
                    CalendarWidgets.refreshSoon(app)
                }, { Text("农历") })
                Box {
                    TextButton(onClick = { options = true }, modifier = Modifier.width(35.dp), contentPadding = PaddingValues(0.dp)) { Text("⋯", Modifier.semantics { contentDescription = "日历选项" }) }
                    DropdownMenu(expanded = options, onDismissRequest = { options = false }) {
                        DropdownMenuItem(text = { Text(if (showTodos) "隐藏到期待办" else "显示到期待办") }, onClick = {
                            showTodos = !showTodos
                            prefs.showTodos = showTodos
                            options = false
                            CalendarWidgets.refreshSoon(app)
                        })
                    }
                }
                Image(painterResource(R.drawable.mascot_calendar), "月相历书看板娘", Modifier.size(44.dp))
            }
        }
        val monthView: @Composable () -> Unit = {
            CalendarCard {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { browseDate = true }, modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(start = 0.dp, end = 4.dp)) {
                        Text("${month.year} 年 ${month.monthValue} 月", style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    }
                    CalendarArrow("‹", "上个月") { go(selected.minusMonths(1)) }
                    CalendarArrow("›", "下个月") { go(selected.plusMonths(1)) }
                    TextButton(onClick = { go(today) }) { Text("今天") }
                }
                MonthCells(grid, selected, month, lunar, holidays, marks, wide, onDay = ::openNew)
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
                    val lunarDay = CalendarDates.lunar(selected)
                    val holiday = if (holidays) CalendarHolidays.on(selected, lunarDay) else null
                    val badges = listOfNotNull(
                        lunarDay.label().takeIf { lunar },
                        holiday?.name,
                        "调休上班".takeIf { holiday?.work == true },
                        "休息".takeIf { holiday?.rest == true }
                    )
                    if (badges.isNotEmpty()) Text(badges.joinToString(" · "), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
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
                        Text(item.kind.label + if (item.annual) " · 每年" else "", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                if (wide && (next != null || upcomingTodo != null)) {
                    HorizontalDivider()
                    Text("下一项", style = MaterialTheme.typography.labelLarge)
                    if (upcomingTodo != null) {
                        TextButton(onClick = { go(upcomingTodo.key) }) { Text("${upcomingTodo.key.format(dateTitle)} · ${upcomingTodo.value.first().title}") }
                    } else if (next != null) {
                        TextButton(onClick = { go(next.date) }) { Text("${next.date.format(dateTitle)} · ${next.item.title}") }
                    }
                }
            }
        }
        val editView: @Composable (CalendarItem) -> Unit = { item ->
            key(item.id) {
                CalendarEditor(item, saving, { editing = null }, ::save, ::delete)
            }
        }
        if (wide) {
            Row(Modifier.fillMaxSize().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(Modifier.weight(1.55f).verticalScroll(rememberScrollState())) { monthView() }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    editing?.let { editView(it) } ?: agenda()
                }
            }
        } else {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                monthView()
                Text("点日期快速添加", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                agenda()
            }
            editing?.let { item ->
                val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                ModalBottomSheet(onDismissRequest = { if (!saving) editing = null }, sheetState = sheet) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(bottom = 12.dp)) {
                        editView(item)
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
    wide: Boolean, lunarPrimary: Boolean = false, onDay: (LocalDate) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth()) {
        weekday.forEach { label ->
            Box(Modifier.weight(1f).height(22.dp), contentAlignment = Alignment.Center) {
                Text(label.toString(), color = colors.onSurfaceVariant, fontSize = 11.sp)
            }
        }
    }
    days.chunked(7).forEach { week ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            week.forEach { day ->
                val lunar = if (showLunar || showHolidays || lunarPrimary) remember(day) { CalendarDates.lunar(day) } else null
                val holiday = if (showHolidays && lunar != null) remember(day) { CalendarHolidays.on(day, lunar) } else null
                val isSelected = selected == day
                val thisMonth = if (lunarPrimary && lunar != null) {
                    val a = remember(selected) { CalendarDates.lunar(selected) }
                    a.month == lunar.month && a.leap == lunar.leap && a.year == lunar.year
                } else day.month == month.month
                val marker = when {
                    holiday?.work == true -> "班"
                    holiday?.rest == true -> "休"
                    else -> ""
                }
                val secondary = when {
                    lunarPrimary -> "${day.monthValue}/${day.dayOfMonth}"
                    holiday?.name != null -> holiday.name
                    showLunar && lunar != null -> if (lunar.day == 1) lunar.monthLabel() else lunar.dayLabel()
                    else -> null
                }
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
                Box(Modifier.weight(1f).height(if (wide) 58.dp else 44.dp)
                    .clip(RoundedCornerShape(8.dp)).background(fill)
                    .clickable(enabled = day.year in CalendarDates.supportedYears) { onDay(day) }
                    .semantics { contentDescription = day.format(wholeDate) + (secondary?.let { " $it" } ?: "") + if (day in marks) " 有事项" else "" },
                    contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Text(if (lunarPrimary) lunar?.dayLabel().orEmpty() else day.dayOfMonth.toString(),
                            color = emphasis, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1, fontSize = if (lunarPrimary) 12.sp else if (wide) 17.sp else 14.sp, lineHeight = 18.sp)
                        if (secondary != null) Text(secondary, color = emphasis, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, fontSize = 9.sp, lineHeight = 11.sp)
                        if (day in marks) Box(Modifier.padding(top = 1.dp).size(4.dp).clip(CircleShape).background(colors.primary))
                    }
                    if (marker.isNotEmpty()) Text(marker, Modifier.align(Alignment.TopEnd).padding(end = 2.dp),
                        fontSize = 8.sp, color = if (holiday?.work == true) colors.tertiary else colors.error)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CalendarEditor(initial: CalendarItem, saving: Boolean, onClose: () -> Unit,
    onSave: (CalendarItem) -> Unit, onDelete: (CalendarItem) -> Unit) {
    val existing = initial.title.isNotBlank()
    var draft by remember { mutableStateOf(initial) }
    var datePicker by remember { mutableStateOf(false) }
    var timePicker by remember { mutableStateOf(false) }
    var reminderTime by remember { mutableStateOf(false) }
    var reminderMenu by remember { mutableStateOf(false) }
    var deleteDialog by remember { mutableStateOf(false) }
    CalendarCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(if (existing) "编辑事项" else "添加事项", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = onClose, enabled = !saving) { Text("关闭") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CalendarKind.entries.forEach { kind ->
                FilterChip(draft.kind == kind, {
                    if (draft.kind != kind) draft = draft.copy(kind = kind, minute = null, annual = kind != CalendarKind.EVENT,
                        reminder = 540)
                }, { Text(kind.label) }, enabled = !saving)
            }
        }
        OutlinedTextField(draft.title, { draft = draft.copy(title = it.take(160)) },
            Modifier.fillMaxWidth(), enabled = !saving, singleLine = true, label = { Text("标题") })
        val dateLabel = if (draft.lunar) "农历 ${CalendarDates.lunar(draft.date).label()} · ${draft.date.format(wholeDate)}"
            else draft.date.format(wholeDate)
        EditorRow("日期", dateLabel, !saving) { datePicker = true }
        if (draft.kind == CalendarKind.EVENT) {
            EditorRow("时间", draft.minute?.let(::formatCalendarMinute) ?: "全天", !saving) { timePicker = true }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(if (draft.lunar) "每年按农历重复" else "每年按公历重复")
                Switch(checked = draft.annual, onCheckedChange = { draft = draft.copy(annual = it) }, enabled = !saving)
            }
        }
        Box {
            val label = when {
                draft.reminder == null -> "不提醒"
                draft.minute == null -> "当天 ${formatCalendarMinute(draft.reminder!!)}"
                draft.reminder == 0 -> "准时"
                else -> "提前 ${draft.reminder} 分钟"
            }
            EditorRow("通知提醒", label, !saving) { reminderMenu = true }
            DropdownMenu(reminderMenu, { reminderMenu = false }) {
                DropdownMenuItem(text = { Text("不提醒") }, onClick = {
                    draft = draft.copy(reminder = null)
                    reminderMenu = false
                })
                if (draft.kind == CalendarKind.EVENT && draft.minute != null) {
                    listOf(0, 5, 15, 30, 60, 1440).forEach { minutes ->
                        DropdownMenuItem(text = { Text(if (minutes == 0) "准时" else "提前 $minutes 分钟") }, onClick = {
                            draft = draft.copy(reminder = minutes)
                            reminderMenu = false
                        })
                    }
                } else {
                    DropdownMenuItem(text = { Text("选择提醒时间") },
                        onClick = {
                            reminderTime = true
                            reminderMenu = false
                        })
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onClose, enabled = !saving) { Text("查看当天事项") }
            Spacer(Modifier.weight(1f))
            if (existing) TextButton(onClick = { deleteDialog = true }, enabled = !saving) { Text("删除", color = MaterialTheme.colorScheme.error) }
            Button(onClick = { onSave(draft.copy(title = draft.title.trim())) }, enabled = !saving && draft.title.isNotBlank()) { Text("保存") }
        }
    }
    if (datePicker) CalendarDateDialog(draft.date, draft.lunar, { datePicker = false }) { date, lunar ->
        draft = draft.copy(date = date, lunar = lunar)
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
                draft = if (timePicker) draft.copy(minute = minutes,
                    reminder = draft.reminder?.let { if (draft.minute == null) 15 else it })
                else draft.copy(reminder = minutes)
                timePicker = false
                reminderTime = false
            }) { Text("确认") } },
            dismissButton = { TextButton(onClick = {
                if (timePicker) draft = draft.copy(minute = null,
                    reminder = draft.reminder?.let { if (draft.minute != null) 540 else it })
                timePicker = false
                reminderTime = false
            }) { Text(if (timePicker) "设为全天" else "取消") } })
    }
    if (deleteDialog) AlertDialog(onDismissRequest = { deleteDialog = false }, title = { Text("删除此事项？") },
        text = { if (initial.annual) Text("删除后，后续年份也会移除这一事项。") },
        confirmButton = { TextButton(onClick = { deleteDialog = false; onDelete(initial) }) { Text("删除") } },
        dismissButton = { TextButton(onClick = { deleteDialog = false }) { Text("取消") } })
}

@Composable
private fun EditorRow(title: String, value: String, enabled: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.width(76.dp), style = MaterialTheme.typography.labelLarge)
        Text(value, Modifier.weight(1f), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
        Text("›", color = MaterialTheme.colorScheme.primary)
    }
    HorizontalDivider()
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
