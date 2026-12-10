package com.pad8.wallpaper

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

class QuickAddCalendarActivity : ComponentActivity() {
    private val model by viewModels<QuickAddCalendarModel>()
    private var day by mutableStateOf<LocalDate?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        day = CalendarLinks.parseQuickAdd(intent)
        if (day == null) {
            finishAndRemoveTask()
            return
        }
        ThemeHolder.load(applicationContext)
        setContent {
            BiZhiTheme(ThemeHolder.accentKey, ThemeHolder.appearance) {
                day?.let { selected -> key(selected) { QuickAddEditor(selected) } }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val selected = CalendarLinks.parseQuickAdd(intent) ?: return
        if (model.saving || model.saved != null) return
        if (day != selected) model.clearError()
        setIntent(intent)
        day = selected
    }

    @Composable
    private fun QuickAddEditor(selected: LocalDate) {
        val focus = LocalFocusManager.current
        val configuration = LocalConfiguration.current
        var draft by rememberSaveable(stateSaver = calendarDraftSaver) { mutableStateOf(newCalendarDraft(selected)) }
        var requestingPermission by rememberSaveable { mutableStateOf(false) }
        val saving = model.saving || model.saved != null
        val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) showMessage("事项已保存，可在系统设置中开启通知")
            finishAndRemoveTask()
        }

        LaunchedEffect(model.saved) {
            val item = model.saved ?: return@LaunchedEffect
            when {
                item.reminderExpired() -> {
                    showMessage("事项已保存，所选提醒时间已过")
                    finishAndRemoveTask()
                }
                needsCalendarNotificationPermission(item) -> {
                    if (!requestingPermission) {
                        requestingPermission = true
                        permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
                else -> {
                    showMessage("日历事项已添加")
                    finishAndRemoveTask()
                }
            }
        }

        BackHandler(enabled = saving) {}
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            if (!saving) {
                Box(Modifier.matchParentSize().clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClickLabel = "关闭事项编辑",
                    onClick = ::finishAndRemoveTask
                ))
            }
            BoxWithConstraints(
                Modifier.fillMaxSize().imePadding().safeDrawingPadding().padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                val center = configuration.smallestScreenWidthDp >= 600 &&
                    configuration.orientation == Configuration.ORIENTATION_LANDSCAPE && maxWidth >= 480.dp
                Column(
                    Modifier.align(if (center) Alignment.Center else Alignment.BottomCenter)
                        .widthIn(max = if (center) 464.dp else 540.dp).fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp)).verticalScroll(rememberScrollState())
                ) {
                    CalendarEditor(
                        initial = draft,
                        draft = draft,
                        onDraftChange = { draft = it; model.clearError() },
                        saving = saving,
                        onClose = ::finishAndRemoveTask,
                        onSave = { item ->
                            focus.clearFocus()
                            model.save(applicationContext, item)
                        },
                        showViewDay = false
                    )
                    if (model.failed) {
                        Surface(color = MaterialTheme.colorScheme.errorContainer) {
                            Text(
                                "日历事项保存失败，请重试",
                                Modifier.fillMaxWidth().padding(12.dp),
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }
        }
    }

    private fun showMessage(message: String) =
        Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
}

internal class QuickAddCalendarModel : ViewModel() {
    var saving by mutableStateOf(false)
        private set
    var saved by mutableStateOf<CalendarItem?>(null)
        private set
    var failed by mutableStateOf(false)
        private set

    fun save(app: Context, item: CalendarItem) {
        if (saving || saved != null) return
        saving = true
        failed = false
        viewModelScope.launch {
            val success = withContext(Dispatchers.IO) { CalendarRepo.get(app).save(item) }
            if (success) saved = item else failed = true
            saving = false
        }
    }

    fun clearError() {
        failed = false
    }
}

private val calendarDraftSaver = listSaver<CalendarItem, Any>(
    save = { item ->
        listOf(item.id, item.title, item.kind.name, item.date.toEpochDay(), item.lunar, item.annual,
            item.minute ?: -1, item.reminder ?: -1, item.isSpecial)
    },
    restore = { fields ->
        CalendarItem(
            fields[0] as String, fields[1] as String, CalendarKind.valueOf(fields[2] as String),
            LocalDate.ofEpochDay(fields[3] as Long), fields[4] as Boolean, fields[5] as Boolean,
            (fields[6] as Int).takeIf { it >= 0 }, (fields[7] as Int).takeIf { it >= 0 },
            fields.getOrNull(8) == true
        )
    }
)
