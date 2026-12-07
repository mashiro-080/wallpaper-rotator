package com.pad8.wallpaper

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class CountdownConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        setResult(RESULT_CANCELED, result)
        val app = applicationContext
        val provider = AppWidgetManager.getInstance(app).getAppWidgetInfo(id)?.provider
        if (provider != ComponentName(app, CalendarCountdownProvider::class.java)) {
            finish()
            return
        }

        ThemeHolder.load(app)
        enableEdgeToEdge()
        val prefs = CountdownPrefs(app)
        val initial = prefs.load(id)
        setContent {
            BiZhiTheme(ThemeHolder.accentKey, ThemeHolder.appearance) {
                CountdownConfigScreen(initial, onCancel = ::finish) { config ->
                    val stored = withContext(Dispatchers.IO) {
                        if (AppWidgetManager.getInstance(app).getAppWidgetInfo(id)?.provider != provider) return@withContext false
                        if (!prefs.save(id, config)) return@withContext false
                        runCatching { CalendarWidgets.refresh(app) }
                            .onFailure { AppLog.d(app, "calendar", "倒计时组件刷新失败", it); CalendarWidgets.refreshSoon(app) }
                        true
                    }
                    if (stored) {
                        setResult(RESULT_OK, result)
                        finish()
                    }
                    stored
                }
            }
        }
    }
}

private val targetFormat = DateTimeFormatter.ofPattern("yyyy 年 M 月 d 日")

@Composable
private fun CountdownConfigScreen(
    initial: CountdownConfig?,
    onCancel: () -> Unit,
    onSave: suspend (CountdownConfig) -> Boolean
) {
    val ctx = LocalContext.current.applicationContext
    val repo = remember(ctx) { CalendarRepo.get(ctx) }
    val scope = rememberCoroutineScope()
    val today = remember { LocalDate.now() }
    val revision by repo.revision.collectAsState()
    var events by remember { mutableStateOf<List<CalendarItem>>(emptyList()) }
    var custom by rememberSaveable { mutableStateOf(initial?.eventId == null) }
    var title by rememberSaveable { mutableStateOf(initial?.takeIf { it.eventId == null }?.title.orEmpty()) }
    var epochDay by rememberSaveable { mutableLongStateOf((initial?.date ?: today).toEpochDay()) }
    var backgroundName by rememberSaveable { mutableStateOf((initial?.background ?: CountdownBackground.GRADIENT).name) }
    var targetEvent by rememberSaveable { mutableStateOf(initial?.eventId) }
    var datePicker by remember { mutableStateOf(false) }
    var eventPicker by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var errored by remember { mutableStateOf(false) }

    LaunchedEffect(revision) {
        events = withContext(Dispatchers.IO) {
            repo.load().orEmpty().sortedBy { item ->
                if (item.annual) CalendarOccurrences.nextOnOrAfter(item, today) ?: item.date else item.date
            }
        }
    }
    val day = LocalDate.ofEpochDay(epochDay)
    val background = CountdownBackground.valueOf(backgroundName)
    val selected = remember(events, targetEvent) { events.firstOrNull { it.id == targetEvent } }
    val target = if (custom) CountdownConfig(null, title.trim(), day, background) else selected?.let {
        CountdownConfig(it.id, it.title, it.date, background)
    }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 480.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("倒计时小组件", style = MaterialTheme.typography.headlineSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(custom, { custom = true }, { Text("自定义日期") }, enabled = !saving)
                    FilterChip(!custom, { custom = false }, { Text("日历事项") }, enabled = !saving)
                }
                if (custom) {
                    OutlinedTextField(title, { title = it.take(80) }, modifier = Modifier.fillMaxWidth(),
                        label = { Text("日程名称") }, enabled = !saving, singleLine = true)
                    OutlinedButton(onClick = { datePicker = true }, enabled = !saving) { Text(day.format(targetFormat)) }
                } else {
                    OutlinedButton(onClick = { eventPicker = true }, enabled = !saving) {
                        Text(selected?.title ?: "选择日历事项", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (selected != null) {
                        val eventDate = if (selected.annual) CalendarOccurrences.nextOnOrAfter(selected, today) ?: selected.date else selected.date
                        Text(eventDate.format(targetFormat), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                HorizontalDivider()
                Text("背景", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CountdownBackground.entries.forEach { style ->
                        FilterChip(style == background, { backgroundName = style.name }, { Text(style.label) }, enabled = !saving)
                    }
                }
                Text("添加后，点小组件上的日期可更改目标和背景。", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (errored) Text("小组件设置保存失败，请重试", color = MaterialTheme.colorScheme.error)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onCancel, enabled = !saving) { Text("取消") }
                    Button(enabled = !saving && target != null && target.title.isNotBlank(), onClick = {
                        val value = target ?: return@Button
                        saving = true
                        errored = false
                        scope.launch {
                            errored = !onSave(value)
                            saving = false
                        }
                    }) { Text("保存") }
                }
            }
        }
    }

    if (datePicker) CalendarDateDialog(day, false, { datePicker = false }) { date, _ ->
        epochDay = date.toEpochDay()
        datePicker = false
    }
    if (eventPicker) AlertDialog(
        onDismissRequest = { eventPicker = false },
        title = { Text("选择日历事项") },
        text = {
            if (events.isEmpty()) Text("还没有日历事项，可以先使用自定义日期。")
            else LazyColumn(Modifier.heightIn(max = 360.dp)) {
                items(events, key = { it.id }) { item ->
                    val date = if (item.annual) CalendarOccurrences.nextOnOrAfter(item, today) ?: item.date else item.date
                    Column(Modifier.fillMaxWidth().clickable {
                        targetEvent = item.id
                        eventPicker = false
                    }.padding(vertical = 10.dp)) {
                        Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${item.kind.label} · ${date.format(targetFormat)}", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { eventPicker = false }) { Text("关闭") } }
    )
}
