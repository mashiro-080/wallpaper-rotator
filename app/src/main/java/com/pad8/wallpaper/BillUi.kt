package com.pad8.wallpaper

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** 与现有实心导航图标（Home / List / MemoNavIcon / Settings）同体量的实心钱包记账图标 */
val BillNavIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "BillNavIcon",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(20f, 6f)
            lineTo(5f, 6f)
            curveTo(3.9f, 6f, 3f, 6.9f, 3f, 8f)
            lineTo(3f, 18f)
            curveTo(3f, 19.1f, 3.9f, 20f, 5f, 20f)
            lineTo(20f, 20f)
            curveTo(21.1f, 20f, 22f, 19.1f, 22f, 18f)
            lineTo(22f, 8f)
            curveTo(22f, 6.9f, 21.1f, 6f, 20f, 6f)
            close()
            // 顶部卡片边沿
            moveTo(18f, 4f)
            lineTo(6f, 4f)
            curveTo(5.2f, 4f, 4.6f, 4.4f, 4.3f, 5f)
            lineTo(19f, 5f)
            curveTo(19f, 4.4f, 18.6f, 4f, 18f, 4f)
            close()
            // 右侧卡扣镂空圆点（逆时针）
            moveTo(17.5f, 14.5f)
            arcTo(1.5f, 1.5f, 0f, true, false, 17.5f, 11.5f)
            arcTo(1.5f, 1.5f, 0f, true, false, 17.5f, 14.5f)
            close()
        }
    }.build()
}

private val BillBackIcon: ImageVector by lazy {
    ImageVector.Builder("BillBack", 24.dp, 24.dp, 24f, 24f).apply {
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

private val BillChevronDown: ImageVector by lazy {
    ImageVector.Builder("BillChevronDown", 16.dp, 16.dp, 16f, 16f).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.7f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(4f, 6f)
            lineTo(8f, 10f)
            lineTo(12f, 6f)
        }
    }.build()
}

/** 供 AppScreen 底部 FAB 联动的记账页动作控制器 */
class BillPageActions {
    var onFabClick: () -> Unit = {}
}

enum class StatsPeriod(val label: String) {
    ALL("全部"),
    WEEK("周"),
    MONTH("月"),
    YEAR("年")
}

private data class SubRemarkStat(
    val remark: String,
    val amountCents: Long,
    val count: Int,
    val ratioOfCategory: Float
)

private data class CategoryStat(
    val categoryName: String,
    val color: Color,
    val amountCents: Long,
    val count: Int,
    val ratioOfTotal: Float,
    val subRemarks: List<SubRemarkStat>,
    val records: List<BillRecord>
)

private data class BarBucket(
    val shortLabel: String,
    val fullLabel: String,
    val amountCents: Long
)

private data class PeriodWindow(
    val label: String,
    val startMs: Long,
    val endMs: Long,
    val daysCount: Int
)

private val billDayKeyFmt = ThreadLocal.withInitial { SimpleDateFormat("yyyy-MM-dd", Locale.US) }
private val billDayTitleFmt = ThreadLocal.withInitial { SimpleDateFormat("M月d日 E", Locale.CHINA) }
private val billTimeFmt = ThreadLocal.withInitial { SimpleDateFormat("HH:mm", Locale.CHINA) }
private val billLogFmt = ThreadLocal.withInitial { SimpleDateFormat("M/d HH:mm:ss", Locale.CHINA) }

@Composable
private fun billChipColors() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    labelColor = MaterialTheme.colorScheme.onSurfaceVariant
)

/** 根据周期与偏移量（0=当前，-1=上一周/月/年）计算起止时间戳与标题 */
private fun computePeriodWindow(period: StatsPeriod, offset: Int, records: List<BillRecord>): PeriodWindow {
    val now = Calendar.getInstance()
    return when (period) {
        StatsPeriod.ALL -> {
            val minTs = records.minOfOrNull { it.timestamp } ?: System.currentTimeMillis()
            val maxTs = maxOf(System.currentTimeMillis(), records.maxOfOrNull { it.timestamp } ?: System.currentTimeMillis())
            val days = (((maxTs - minTs) / 86_400_000L).toInt() + 1).coerceAtLeast(1)
            PeriodWindow("全部记账时间", 0L, Long.MAX_VALUE, days)
        }
        StatsPeriod.WEEK -> {
            val cal = Calendar.getInstance().apply {
                firstDayOfWeek = Calendar.MONDAY
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                val dow = get(Calendar.DAY_OF_WEEK)
                val diffToMon = if (dow == Calendar.SUNDAY) -6 else (Calendar.MONDAY - dow)
                add(Calendar.DAY_OF_YEAR, diffToMon + offset * 7)
            }
            val start = cal.timeInMillis
            val endCal = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 7) }
            val end = endCal.timeInMillis
            val sunCal = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 6) }
            val label = "${cal.get(Calendar.MONTH) + 1}/${cal.get(Calendar.DAY_OF_MONTH)} - " +
                "${sunCal.get(Calendar.MONTH) + 1}/${sunCal.get(Calendar.DAY_OF_MONTH)}"
            val days = if (offset == 0) {
                (((System.currentTimeMillis() - start) / 86_400_000L).toInt() + 1).coerceIn(1, 7)
            } else 7
            PeriodWindow(label, start, end, days)
        }
        StatsPeriod.MONTH -> {
            val cal = Calendar.getInstance().apply {
                set(Calendar.DAY_OF_MONTH, 1)
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                add(Calendar.MONTH, offset)
            }
            val start = cal.timeInMillis
            val maxDays = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
            val endCal = (cal.clone() as Calendar).apply { add(Calendar.MONTH, 1) }
            val end = endCal.timeInMillis
            val label = "${cal.get(Calendar.YEAR)}年${cal.get(Calendar.MONTH) + 1}月"
            val days = if (offset == 0) now.get(Calendar.DAY_OF_MONTH).coerceAtLeast(1) else maxDays
            PeriodWindow(label, start, end, days)
        }
        StatsPeriod.YEAR -> {
            val cal = Calendar.getInstance().apply {
                set(Calendar.MONTH, Calendar.JANUARY)
                set(Calendar.DAY_OF_MONTH, 1)
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                add(Calendar.YEAR, offset)
            }
            val start = cal.timeInMillis
            val endCal = (cal.clone() as Calendar).apply { add(Calendar.YEAR, 1) }
            val end = endCal.timeInMillis
            val label = "${cal.get(Calendar.YEAR)}年"
            val days = if (offset == 0) now.get(Calendar.DAY_OF_YEAR).coerceAtLeast(1) else cal.getActualMaximum(Calendar.DAY_OF_YEAR)
            PeriodWindow(label, start, end, days)
        }
    }
}

/** 按当前时间维度生成柱状图分桶（周=7天，月=每日，年=12个月，全部=按月或按年） */
private fun buildBarBuckets(
    period: StatsPeriod,
    window: PeriodWindow,
    expenses: List<BillRecord>
): List<BarBucket> {
    val cal = Calendar.getInstance()
    return when (period) {
        StatsPeriod.WEEK -> {
            val labels = listOf("一", "二", "三", "四", "五", "六", "日")
            val totals = LongArray(7)
            expenses.forEach { r ->
                val idx = ((r.timestamp - window.startMs) / 86_400_000L).toInt()
                if (idx in 0..6) totals[idx] += r.amountCents
            }
            (0..6).map { i ->
                cal.timeInMillis = window.startMs + i * 86_400_000L
                val full = "${cal.get(Calendar.MONTH) + 1}月${cal.get(Calendar.DAY_OF_MONTH)}日 周${labels[i]}"
                BarBucket(labels[i], full, totals[i])
            }
        }
        StatsPeriod.MONTH -> {
            cal.timeInMillis = window.startMs
            val daysInMonth = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
            val m = cal.get(Calendar.MONTH) + 1
            val totals = LongArray(daysInMonth)
            expenses.forEach { r ->
                cal.timeInMillis = r.timestamp
                val d = cal.get(Calendar.DAY_OF_MONTH) - 1
                if (d in 0 until daysInMonth) totals[d] += r.amountCents
            }
            (0 until daysInMonth).map { i ->
                val day = i + 1
                val tick = if (day == 1 || day % 5 == 0 || day == daysInMonth) "$day" else ""
                BarBucket(tick, "${m}月${day}日", totals[i])
            }
        }
        StatsPeriod.YEAR -> {
            val totals = LongArray(12)
            expenses.forEach { r ->
                cal.timeInMillis = r.timestamp
                val mIdx = cal.get(Calendar.MONTH)
                if (mIdx in 0..11) totals[mIdx] += r.amountCents
            }
            (0..11).map { i ->
                BarBucket("${i + 1}月", "${window.label}${i + 1}月", totals[i])
            }
        }
        StatsPeriod.ALL -> {
            if (expenses.isEmpty()) {
                return listOf(BarBucket("暂无", "暂无支出记录", 0L))
            }
            // 按「yyyy-MM」聚合；若跨度超过 12 个月则按「年份」聚合，确保横轴永远清晰
            val byMonth = LinkedHashMap<String, Long>()
            expenses.sortedBy { it.timestamp }.forEach { r ->
                cal.timeInMillis = r.timestamp
                val key = String.format(Locale.US, "%d-%02d", cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1)
                byMonth[key] = (byMonth[key] ?: 0L) + r.amountCents
            }
            if (byMonth.size <= 12) {
                byMonth.entries.map { (k, v) ->
                    val parts = k.split("-")
                    val short = "${parts[0].takeLast(2)}/${parts[1]}"
                    val full = "${parts[0]}年${parts[1].toInt()}月"
                    BarBucket(short, full, v)
                }
            } else {
                val byYear = LinkedHashMap<Int, Long>()
                expenses.sortedBy { it.timestamp }.forEach { r ->
                    cal.timeInMillis = r.timestamp
                    val y = cal.get(Calendar.YEAR)
                    byYear[y] = (byYear[y] ?: 0L) + r.amountCents
                }
                byYear.entries.map { (y, v) -> BarBucket("${y}年", "${y}年总计", v) }
            }
        }
    }
}

/** 主入口：导航 Tab「记账」（流水、待确认暂存、本地 OCR 识图、统计图表与备忘录联动） */
@Composable
fun BillPage(
    wide: Boolean,
    phone: Boolean,
    actions: BillPageActions,
    onReturnHub: () -> Unit = {},
    onShowMessage: (String) -> Unit
) {
    val ctx = LocalContext.current.applicationContext
    val repo = remember { BillRepo.get(ctx) }
    val prefs = remember { BillPrefs(ctx) }
    val scope = rememberCoroutineScope()

    var ledgers by remember { mutableStateOf<List<BillLedger>>(emptyList()) }
    var categories by remember { mutableStateOf<List<BillCategory>>(emptyList()) }
    var records by remember { mutableStateOf<List<BillRecord>>(emptyList()) }
    var pendingBills by remember { mutableStateOf<List<PendingBill>>(emptyList()) }
    var activeLedgerId by remember { mutableStateOf(prefs.activeLedgerId) }
    var activeTab by remember { mutableStateOf(0) } // 手机端 0=明细, 1=统计

    var showLedgerMenu by remember { mutableStateOf(false) }
    var showNewLedger by remember { mutableStateOf(false) }
    var renamingLedger by remember { mutableStateOf<BillLedger?>(null) }
    var deletingLedger by remember { mutableStateOf<BillLedger?>(null) }

    var showNewBill by remember { mutableStateOf(false) }
    var editingBill by remember { mutableStateOf<BillRecord?>(null) }
    var confirmingPending by remember { mutableStateOf<PendingBill?>(null) }
    var showClearPendingConfirm by remember { mutableStateOf(false) }
    var ocrBusy by remember { mutableStateOf(false) }
    var detailCategory by remember { mutableStateOf<CategoryStat?>(null) }
    var showExportMemo by remember { mutableStateOf(false) }
    var openedGeneratedMemo by remember { mutableStateOf<MemoNote?>(null) }

    // 选图批量本地离线 OCR 记账（免权限，支持单张直开确认窗 / 多张批量入「待确认支出」）
    val ocrPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(10)
    ) { uris ->
        if (uris.isNotEmpty() && !ocrBusy) {
            ocrBusy = true
            scope.launch {
                val created = withContext(Dispatchers.IO) {
                    val out = ArrayList<PendingBill>()
                    uris.forEach { uri ->
                        val parsed = BillOcrEngine.recognizeUriSync(ctx, uri)
                        if (parsed != null) {
                            val item = repo.addPendingBill(
                                channel = parsed.channel,
                                amountCents = parsed.amountCents,
                                merchant = parsed.merchant,
                                rawText = parsed.rawSnippet,
                                timestamp = System.currentTimeMillis(),
                                sourceTag = parsed.sourceTag
                            )
                            out.add(item)
                        }
                    }
                    out
                }
                ocrBusy = false
                when {
                    created.isEmpty() -> onShowMessage("未找到已支付的支出，请选择付款回执或银行 App 的交易明细详情")
                    created.size == 1 -> {
                        confirmingPending = created.first()
                        onShowMessage("已识别：${created.first().merchant.ifBlank { "支出" }} ${BillMoney.format(created.first().amountCents)}")
                    }
                    else -> onShowMessage("已批量识别 ${created.size} 笔支出，已加入顶部「待确认支出」")
                }
            }
        }
    }

    // 实时监听权限状态
    var notifEnabled by remember { mutableStateOf(BillPermissionHelper.isNotificationListenerEnabled(ctx)) }
    var autoCaptureOn by remember { mutableStateOf(prefs.autoCaptureEnabled) }
    var listenBankOn by remember { mutableStateOf(prefs.listenBankSms) }
    var showIncomeInStats by remember { mutableStateOf(prefs.showIncomeInStats) }

    suspend fun reloadAll() {
        val (l, c, r, p) = withContext(Dispatchers.IO) {
            listOf(repo.loadLedgers(), repo.loadCategories(), repo.loadRecords(), repo.loadPendingBills())
        }
        @Suppress("UNCHECKED_CAST")
        ledgers = l as List<BillLedger>
        @Suppress("UNCHECKED_CAST")
        categories = c as List<BillCategory>
        @Suppress("UNCHECKED_CAST")
        records = r as List<BillRecord>
        @Suppress("UNCHECKED_CAST")
        pendingBills = p as List<PendingBill>
        if (ledgers.none { it.id == activeLedgerId } && ledgers.isNotEmpty()) {
            activeLedgerId = ledgers.first().id
            prefs.activeLedgerId = activeLedgerId
        }
        notifEnabled = BillPermissionHelper.isNotificationListenerEnabled(ctx)
        autoCaptureOn = prefs.autoCaptureEnabled
        listenBankOn = prefs.listenBankSms
        showIncomeInStats = prefs.showIncomeInStats
    }

    val rev by repo.revision.collectAsState()
    LaunchedEffect(rev) { reloadAll() }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, ev ->
            if (ev == Lifecycle.Event.ON_RESUME) {
                scope.launch { reloadAll() }
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    actions.onFabClick = { showNewBill = true }

    val activeLedger = remember(ledgers, activeLedgerId) {
        ledgers.firstOrNull { it.id == activeLedgerId } ?: ledgers.firstOrNull()
    }
    val ledgerRecords = remember(records, activeLedgerId) {
        records.filter { it.ledgerId == activeLedgerId }
    }
    val catColorMap = remember(categories) {
        categories.associate { it.name to Color(it.colorHex) }
    }

    // 筛选状态（流水页）
    var searchQuery by remember { mutableStateOf("") }
    var channelFilter by remember { mutableStateOf("all") } // all / wechat / alipay / manual
    var categoryFilter by remember { mutableStateOf("") }

    // 统计状态（版本 1：4 档时间 + 历史翻页）
    var statsPeriod by remember { mutableStateOf(StatsPeriod.MONTH) }
    var periodOffset by remember { mutableStateOf(0) }

    val fontScale = LocalDensity.current.fontScale
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(if (wide) 14.dp else 10.dp))
            val ledgerControls: @Composable (Modifier) -> Unit = { modifier ->
                Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f, fill = false).widthIn(max = (112 * fontScale).dp)) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { showLedgerMenu = true }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = activeLedger?.name ?: "日常账本",
                                    modifier = Modifier.weight(1f, fill = false),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Icon(
                                    imageVector = BillChevronDown,
                                    contentDescription = "切换账本",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                        }
                        DropdownMenu(
                            expanded = showLedgerMenu,
                            onDismissRequest = { showLedgerMenu = false }
                        ) {
                            ledgers.forEach { lb ->
                                DropdownMenuItem(
                                    text = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = lb.name,
                                                fontWeight = if (lb.id == activeLedgerId) FontWeight.SemiBold else FontWeight.Normal,
                                                color = if (lb.id == activeLedgerId) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.onSurface
                                            )
                                            if (lb.id == prefs.defaultLedgerId) {
                                                Spacer(Modifier.width(6.dp))
                                                Text("默认", fontSize = 10.sp, color = MaterialTheme.colorScheme.primary)
                                            }
                                        }
                                    },
                                    onClick = {
                                        activeLedgerId = lb.id
                                        prefs.activeLedgerId = lb.id
                                        categoryFilter = ""
                                        showLedgerMenu = false
                                    }
                                )
                            }
                            HorizontalDivider()
                            DropdownMenuItem(
                                text = { Text("+ 新建账本", color = MaterialTheme.colorScheme.primary) },
                                onClick = {
                                    showLedgerMenu = false
                                    showNewLedger = true
                                }
                            )
                            if (activeLedger != null) {
                                DropdownMenuItem(
                                    text = { Text("重命名「${activeLedger.name}」") },
                                    onClick = {
                                        showLedgerMenu = false
                                        renamingLedger = activeLedger
                                    }
                                )
                                if (ledgers.size > 1) {
                                    DropdownMenuItem(
                                        text = { Text("删除当前账本", color = MaterialTheme.colorScheme.error) },
                                        onClick = {
                                            showLedgerMenu = false
                                            deletingLedger = activeLedger
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // 手机端：明细 | 统计 分段切换
                    if (!wide) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Row(Modifier.padding(3.dp)) {
                                listOf("明细", "统计").forEachIndexed { idx, label ->
                                    val sel = activeTab == idx
                                    Surface(
                                        color = if (sel) MaterialTheme.colorScheme.surface else Color.Transparent,
                                        shape = RoundedCornerShape(13.dp),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(13.dp))
                                            .clickable { activeTab = idx }
                                    ) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (sel) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            BoxWithConstraints(Modifier.fillMaxWidth()) {
                // 账本和明细／统计始终相邻，空间不足时一起移到标题下方。
                val titleWidth = 56 * fontScale
                val ledgerWidth = 56 * fontScale + 30
                val tabsWidth = if (wide) 0f else 48 * fontScale + 44
                val controlsInline = maxWidth >= (titleWidth + ledgerWidth + tabsWidth + 98).dp
                Column {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        ModuleHeaderTitle("记账", if (controlsInline) Modifier else Modifier.weight(1f))
                        if (controlsInline) ledgerControls(Modifier.weight(1f))
                        ModuleHeaderActions(R.drawable.mascot_bill_header, onReturnHub)
                    }
                    if (!controlsInline) ledgerControls(Modifier.fillMaxWidth().padding(top = 4.dp))
                }
            }

            Spacer(Modifier.height(6.dp))

            // 自动监听实时状态胶囊（绿点=自动监听中 / 橙点=未授权点此开启 / 灰点=已暂停）
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val liveActive = autoCaptureOn && notifEnabled
                val statusColor = when {
                    liveActive -> Color(0xFF16A34A)
                    !autoCaptureOn -> MaterialTheme.colorScheme.outline
                    else -> Color(0xFFD97706)
                }
                val statusText = when {
                    liveActive && listenBankOn -> "自动监听中 · 微信/支付宝/银行短信"
                    liveActive -> "自动监听中 · 微信/支付宝/免密扣费"
                    !autoCaptureOn -> "自动记账已暂停（设置中可开启）"
                    else -> "未授通知权限 · 点此开启自动记账"
                }
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            if (!notifEnabled) {
                                BillPermissionHelper.openNotificationListenerSettings(ctx)
                            } else {
                                onShowMessage(if (liveActive) "微信/支付宝支出通知监听运行正常" else "可在设置 → 记账设置中开启")
                            }
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(statusColor)
                        )
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = !ocrBusy) {
                            ocrPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                ) {
                    Text(
                        text = if (ocrBusy) "识图中…" else "识图记账",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { showExportMemo = true }
                ) {
                    Text(
                        text = "生成备忘录",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        val dismissPending: (PendingBill) -> Unit = { target ->
            scope.launch {
                val removed = withContext(Dispatchers.IO) { repo.removePendingBill(target.id) }
                onShowMessage(if (removed) "已忽略该条待确认支出" else "待确认支出保存失败，请重试")
            }
        }

        // 主体区域：平板横屏双栏（左明细筛选 · 右版本1实时统计），手机切明细/统计
        if (wide) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                BillTimelinePane(
                    modifier = Modifier
                        .weight(0.46f)
                        .fillMaxHeight(),
                    records = ledgerRecords,
                    pendingBills = pendingBills,
                    categories = categories,
                    catColorMap = catColorMap,
                    searchQuery = searchQuery,
                    onSearchChange = { searchQuery = it },
                    channelFilter = channelFilter,
                    onChannelChange = { channelFilter = it },
                    categoryFilter = categoryFilter,
                    onCategoryFilterChange = { categoryFilter = it },
                    onEdit = { editingBill = it },
                    onConfirmPending = { confirmingPending = it },
                    onDismissPending = dismissPending,
                    onClearAllPending = { showClearPendingConfirm = true }
                )
                BillStatsPane(
                    modifier = Modifier
                        .weight(0.54f)
                        .fillMaxHeight(),
                    records = ledgerRecords,
                    catColorMap = catColorMap,
                    period = statsPeriod,
                    periodOffset = periodOffset,
                    showIncome = showIncomeInStats,
                    wide = true,
                    onPeriodChange = {
                        statsPeriod = it
                        periodOffset = 0
                    },
                    onOffsetChange = { periodOffset = it },
                    onOpenCategoryDetail = { detailCategory = it }
                )
            }
        } else if (activeTab == 0) {
            BillTimelinePane(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                records = ledgerRecords,
                pendingBills = pendingBills,
                categories = categories,
                catColorMap = catColorMap,
                searchQuery = searchQuery,
                onSearchChange = { searchQuery = it },
                channelFilter = channelFilter,
                onChannelChange = { channelFilter = it },
                categoryFilter = categoryFilter,
                onCategoryFilterChange = { categoryFilter = it },
                onEdit = { editingBill = it },
                onConfirmPending = { confirmingPending = it },
                onDismissPending = dismissPending,
                onClearAllPending = { showClearPendingConfirm = true }
            )
        } else {
            BillStatsPane(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                records = ledgerRecords,
                catColorMap = catColorMap,
                period = statsPeriod,
                periodOffset = periodOffset,
                showIncome = showIncomeInStats,
                wide = false,
                onPeriodChange = {
                    statsPeriod = it
                    periodOffset = 0
                },
                onOffsetChange = { periodOffset = it },
                onOpenCategoryDetail = { detailCategory = it }
            )
        }
    }

    // ---------- 弹窗 ----------

    if (showNewBill || editingBill != null || confirmingPending != null) {
        val pendingTarget = confirmingPending
        var saving by remember { mutableStateOf(false) }
        BillRecordEditorDialog(
            initial = editingBill,
            initialPending = pendingTarget,
            repo = repo,
            prefs = prefs,
            ledgers = ledgers,
            activeLedgerId = activeLedgerId,
            saving = saving,
            onDismiss = {
                if (!saving) {
                    showNewBill = false
                    editingBill = null
                    confirmingPending = null
                }
            },
            onSaveNew = { ledgerIds, type, cents, cat, remark, channel, savePreset, authorizeMerchant ->
                saving = true
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        repo.addRecordsToLedgers(
                            ledgerIds = ledgerIds,
                            type = type,
                            amountCents = cents,
                            categoryName = cat,
                            remark = remark,
                            merchant = pendingTarget?.merchant.orEmpty(),
                            channel = channel,
                            timestamp = pendingTarget?.timestamp ?: System.currentTimeMillis(),
                            saveCustomAsPreset = savePreset,
                            rememberMerchant = pendingTarget != null && pendingTarget.merchant.isNotBlank(),
                            pendingId = pendingTarget?.id,
                            authorizeMerchant = authorizeMerchant
                        )
                    }
                    saving = false
                    if (result != BillSaveResult.WRITE_FAILED) {
                        showNewBill = false
                        confirmingPending = null
                    }
                    onShowMessage(
                        when {
                            result == BillSaveResult.WRITE_FAILED -> "账单保存失败，请重试"
                            result == BillSaveResult.ALREADY_RESOLVED -> "该笔支出已处理，已自动防重"
                            pendingTarget != null && ledgerIds.size > 1 -> "已确认并分别记入 ${ledgerIds.size} 个账本"
                            pendingTarget != null -> "已确认记入账单"
                            ledgerIds.size > 1 -> "已分别记入 ${ledgerIds.size} 个账本"
                            else -> "已记入账单"
                        }
                    )
                }
            },
            onSaveEdit = { updated, savePreset ->
                saving = true
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        repo.updateRecord(updated, saveCustomAsPreset = savePreset)
                    }
                    saving = false
                    if (result != BillSaveResult.WRITE_FAILED) editingBill = null
                    onShowMessage(when (result) {
                        BillSaveResult.SAVED -> "已更新账单，统计已同步"
                        BillSaveResult.ALREADY_RESOLVED -> "该账单已移除"
                        BillSaveResult.WRITE_FAILED -> "账单保存失败，请重试"
                    })
                }
            },
            onDelete = editingBill?.let { target ->
                {
                    saving = true
                    scope.launch {
                        val removed = withContext(Dispatchers.IO) { repo.deleteRecord(target.id) }
                        saving = false
                        if (removed) editingBill = null
                        onShowMessage(if (removed) "已删除该条账单" else "账单删除失败，请重试")
                    }
                }
            }
        )
    }

    if (showClearPendingConfirm) {
        AlertDialog(
            onDismissRequest = { showClearPendingConfirm = false },
            title = { Text("忽略全部待确认支出？") },
            text = { Text("清空当前 ${pendingBills.size} 笔暂存支出，不会影响已入账的正式账单。") },
            confirmButton = {
                TextButton(onClick = {
                    showClearPendingConfirm = false
                    scope.launch {
                        val cleared = withContext(Dispatchers.IO) { repo.clearPendingBills() }
                        onShowMessage(if (cleared) "已清空待确认支出" else "清空待确认支出失败，请重试")
                    }
                }) { Text("全部忽略", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showClearPendingConfirm = false }) { Text("取消") }
            }
        )
    }

    detailCategory?.let { catStat ->
        // 若后台修改了账单，同步用最新数据重算当前大类细化视图
        val window = computePeriodWindow(statsPeriod, periodOffset, ledgerRecords)
        val freshInPeriod = ledgerRecords.filter {
            it.type == BillRecord.TYPE_EXPENSE && it.timestamp >= window.startMs && it.timestamp < window.endMs
        }
        val freshTotal = freshInPeriod.sumOf { it.amountCents }.coerceAtLeast(1L)
        val freshCatRecs = freshInPeriod.filter { it.categoryName == catStat.categoryName }
        val freshStat = if (freshCatRecs.isEmpty()) null else buildSingleCategoryStat(
            catStat.categoryName,
            catColorMap[catStat.categoryName] ?: catStat.color,
            freshCatRecs,
            freshTotal
        )
        if (freshStat == null) {
            detailCategory = null
        } else {
            BillCategoryDetailDialog(
                stat = freshStat,
                periodLabel = window.label,
                onDismiss = { detailCategory = null },
                onEditBill = { editingBill = it }
            )
        }
    }

    if (showNewLedger) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewLedger = false },
            title = { Text("新建账本") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text("账本名称（如：旅行账本 / 装修）") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = name.isNotBlank(),
                    onClick = {
                        val n = name.trim()
                        showNewLedger = false
                        scope.launch {
                            val created = withContext(Dispatchers.IO) { repo.createLedger(n) }
                            if (created == null) {
                                onShowMessage("账本创建失败，请重试")
                                return@launch
                            }
                            activeLedgerId = created.id
                            prefs.activeLedgerId = created.id
                            onShowMessage("已创建账本「${created.name}」")
                        }
                    }
                ) { Text("创建") }
            },
            dismissButton = { TextButton(onClick = { showNewLedger = false }) { Text("取消") } }
        )
    }

    renamingLedger?.let { lb ->
        var name by remember(lb.id) { mutableStateOf(lb.name) }
        AlertDialog(
            onDismissRequest = { renamingLedger = null },
            title = { Text("重命名账本") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text("账本名称") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = name.isNotBlank(),
                    onClick = {
                        val n = name.trim()
                        renamingLedger = null
                        scope.launch {
                            if (!withContext(Dispatchers.IO) { repo.renameLedger(lb.id, n) }) onShowMessage("账本改名失败，请重试")
                        }
                    }
                ) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { renamingLedger = null }) { Text("取消") } }
        )
    }

    deletingLedger?.let { lb ->
        AlertDialog(
            onDismissRequest = { deletingLedger = null },
            title = { Text("删除账本「${lb.name}」？") },
            text = { Text("该账本内的所有账单记录也会一并删除（不影响其他账本的独立副本）。") },
            confirmButton = {
                TextButton(onClick = {
                    deletingLedger = null
                    scope.launch {
                        val deleted = withContext(Dispatchers.IO) { repo.deleteLedger(lb.id) }
                        onShowMessage(if (deleted) "已删除账本「${lb.name}」" else "账本删除失败，请检查后重试")
                    }
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deletingLedger = null }) { Text("取消") } }
        )
    }

    if (showExportMemo) {
        BillExportToMemoDialog(
            ledgers = ledgers,
            initialLedgerId = activeLedgerId,
            records = records,
            catColorMap = catColorMap,
            onDismiss = { showExportMemo = false },
            onSaveFailure = onShowMessage,
            onGenerated = { note, openNow ->
                showExportMemo = false
                if (openNow) {
                    openedGeneratedMemo = note
                } else {
                    onShowMessage("已生成备忘录「${note.title}」，可在「记事 → 备忘录」查看")
                }
            }
        )
    }

    openedGeneratedMemo?.let { genNote ->
        val memoRepo = remember { MemoRepo.get(ctx) }
        val memoCats = remember { memoRepo.loadCategories() }
        MemoEditorDialog(
            initial = genNote,
            wide = wide,
            repo = memoRepo,
            categories = memoCats,
            defaultCategoryId = genNote.categoryId,
            onDismiss = { openedGeneratedMemo = null },
            onExportMessage = onShowMessage
        )
    }
}

// ------------------------------------------------------------------ 明细时间轴 + 多维筛选

@Composable
private fun BillTimelinePane(
    modifier: Modifier,
    records: List<BillRecord>,
    pendingBills: List<PendingBill>,
    categories: List<BillCategory>,
    catColorMap: Map<String, Color>,
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    channelFilter: String,
    onChannelChange: (String) -> Unit,
    categoryFilter: String,
    onCategoryFilterChange: (String) -> Unit,
    onEdit: (BillRecord) -> Unit,
    onConfirmPending: (PendingBill) -> Unit,
    onDismissPending: (PendingBill) -> Unit,
    onClearAllPending: () -> Unit
) {
    var showCatDrop by remember { mutableStateOf(false) }
    var expandAllPending by remember { mutableStateOf(false) }

    val filtered = remember(records, searchQuery, channelFilter, categoryFilter) {
        val q = searchQuery.trim().lowercase(Locale.CHINA)
        records.filter { r ->
            val okCh = channelFilter == "all" || r.channel == channelFilter
            val okCat = categoryFilter.isEmpty() || r.categoryName == categoryFilter
            val okQ = q.isEmpty() ||
                r.remark.lowercase(Locale.CHINA).contains(q) ||
                r.merchant.lowercase(Locale.CHINA).contains(q) ||
                r.categoryName.lowercase(Locale.CHINA).contains(q)
            okCh && okCat && okQ
        }
    }

    val groupedByDay = remember(filtered) {
        val map = LinkedHashMap<String, MutableList<BillRecord>>()
        filtered.forEach { r ->
            val key = billDayKeyFmt.get()?.format(Date(r.timestamp)) ?: "unknown"
            map.getOrPut(key) { ArrayList() }.add(r)
        }
        map.entries.map { (_, dayRecs) ->
            val title = billDayTitleFmt.get()?.format(Date(dayRecs.first().timestamp)) ?: ""
            val expSum = dayRecs.filter { it.type == BillRecord.TYPE_EXPENSE }.sumOf { it.amountCents }
            val incSum = dayRecs.filter { it.type == BillRecord.TYPE_INCOME }.sumOf { it.amountCents }
            Triple(title, expSum to incSum, dayRecs)
        }
    }

    val allUsedCats = remember(records, categories) {
        (categories.map { it.name } + records.map { it.categoryName }).distinct()
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // 待确认支出暂存卡（仅在有暂存条目时展示，0 条自动隐藏）
        if (pendingBills.isNotEmpty()) {
            BillPendingExpensesCard(
                pendingBills = pendingBills,
                expanded = expandAllPending,
                onToggleExpand = { expandAllPending = !expandAllPending },
                onConfirm = onConfirmPending,
                onDismiss = onDismissPending,
                onClearAll = onClearAllPending
            )
        }

        // 搜索框
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchChange,
            singleLine = true,
            placeholder = { Text("搜索备注、商户或分类（如：奶茶）", style = MaterialTheme.typography.bodySmall) },
            trailingIcon = if (searchQuery.isNotEmpty()) {
                {
                    IconButton(onClick = { onSearchChange("") }) {
                        Icon(Icons.Filled.Close, contentDescription = "清除", modifier = Modifier.size(16.dp))
                    }
                }
            } else null,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        )

        // 多维筛选条：渠道 + 分类
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf(
                "all" to "全部",
                BillRecord.CHANNEL_WECHAT to "微信",
                BillRecord.CHANNEL_ALIPAY to "支付宝",
                BillRecord.CHANNEL_BANK to "银行/短信",
                BillRecord.CHANNEL_MANUAL to "手动"
            ).forEach { (key, label) ->
                FilterChip(
                    selected = channelFilter == key,
                    onClick = { onChannelChange(key) },
                    label = { Text(label) },
                    colors = billChipColors()
                )
            }
            Box {
                FilterChip(
                    selected = categoryFilter.isNotEmpty(),
                    onClick = { showCatDrop = true },
                    label = { Text(if (categoryFilter.isEmpty()) "全部分类 ▾" else "$categoryFilter ▾") },
                    colors = billChipColors()
                )
                DropdownMenu(expanded = showCatDrop, onDismissRequest = { showCatDrop = false }) {
                    DropdownMenuItem(
                        text = { Text("全部分类") },
                        onClick = {
                            onCategoryFilterChange("")
                            showCatDrop = false
                        }
                    )
                    allUsedCats.forEach { name ->
                        DropdownMenuItem(
                            text = { Text(name) },
                            onClick = {
                                onCategoryFilterChange(name)
                                showCatDrop = false
                            }
                        )
                    }
                }
            }
        }

        // 按日分组时间轴
        if (groupedByDay.isEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(bottom = 16.dp)
            ) {
                Box(Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("还没有账单记录", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "点右下角「+ 记一笔」、顶部「识图记账」，或开启自动监听在微信/支付宝付款与转账后自动记录",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                groupedByDay.forEach { (dayTitle, sums, dayItems) ->
                    item(key = "day_$dayTitle") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp, start = 4.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = dayTitle,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            val sumText = buildString {
                                if (sums.first > 0L) append("支 ${BillMoney.format(sums.first)}")
                                if (sums.second > 0L) {
                                    if (isNotEmpty()) append("  ·  ")
                                    append("收 ${BillMoney.format(sums.second)}")
                                }
                            }
                            Text(
                                text = sumText,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    items(dayItems, key = { it.id }) { rec ->
                        val catColor = catColorMap[rec.categoryName] ?: Color(BillRepo.COLOR_PALETTE[0])
                        BillRecordRow(record = rec, catColor = catColor, onClick = { onEdit(rec) })
                    }
                }
            }
        }
    }
}

@Composable
private fun BillPendingExpensesCard(
    pendingBills: List<PendingBill>,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onConfirm: (PendingBill) -> Unit,
    onDismiss: (PendingBill) -> Unit,
    onClearAll: () -> Unit
) {
    val shown = if (expanded || pendingBills.size <= 3) pendingBills else pendingBills.take(3)
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.26f),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.2.dp,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.42f),
                shape = RoundedCornerShape(20.dp)
            )
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "待确认支出",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(6.dp))
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = "${pendingBills.size} 笔",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
                Spacer(Modifier.weight(1f))
                Text(
                    text = "全部忽略",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onClearAll() }
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
            Text(
                text = "浮窗漏记、关闭或超时暂存 · 补记仍保留原始扣费时间",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            shown.forEach { item ->
                val dotColor = when (item.channel) {
                    BillRecord.CHANNEL_WECHAT -> Color(0xFF07C160)
                    BillRecord.CHANNEL_ALIPAY -> Color(0xFF1677FF)
                    BillRecord.CHANNEL_BANK -> Color(0xFFE07B24)
                    else -> MaterialTheme.colorScheme.primary
                }
                val timeStr = remember(item.timestamp) {
                    val todayKey = billDayKeyFmt.get()?.format(Date()).orEmpty()
                    val itemKey = billDayKeyFmt.get()?.format(Date(item.timestamp)).orEmpty()
                    if (todayKey == itemKey) billTimeFmt.get()?.format(Date(item.timestamp)).orEmpty()
                    else billDetailTimeFmt.get()?.format(Date(item.timestamp)).orEmpty()
                }
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onConfirm(item) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(dotColor)
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                text = item.merchant.ifBlank { "待确认支出" },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${BillMoney.channelLabel(item.channel)} · $timeStr · ${item.sourceTag}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = "-${BillMoney.format(item.amountCents)}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onConfirm(item) }
                        ) {
                            Text(
                                text = "去记账",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .clickable { onDismiss(item) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "忽略此条",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }
            }

            if (pendingBills.size > 3) {
                Text(
                    text = if (expanded) "收起其余待确认支出" else "展开查看其余 ${pendingBills.size - 3} 笔待确认支出",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onToggleExpand() }
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun BillRecordRow(record: BillRecord, catColor: Color, onClick: () -> Unit) {
    val isIncome = record.type == BillRecord.TYPE_INCOME
    val chColor = when (record.channel) {
        BillRecord.CHANNEL_WECHAT -> Color(0xFF07C160)
        BillRecord.CHANNEL_ALIPAY -> Color(0xFF1677FF)
        BillRecord.CHANNEL_BANK -> Color(0xFFE07B24)
        else -> MaterialTheme.colorScheme.primary
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(catColor.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = record.categoryName.take(1).ifEmpty { "账" },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = catColor
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (record.remark.isNotBlank()) "${record.categoryName} · ${record.remark}" else record.categoryName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(chColor))
                    Text(
                        text = "${BillMoney.channelLabel(record.channel)} · ${billTimeFmt.get()?.format(Date(record.timestamp)).orEmpty()}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (record.autoBooked) {
                    Text("自动记账", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }
            Text(
                text = (if (isIncome) "+" else "-") + BillMoney.format(record.amountCents),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (isIncome) Color(0xFF169C62) else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

// ------------------------------------------------------------------ 版本 1 统计界面（柔和主题卡片风）

private fun buildSingleCategoryStat(
    catName: String,
    color: Color,
    recs: List<BillRecord>,
    grandTotalCents: Long
): CategoryStat {
    val catTotal = recs.sumOf { it.amountCents }
    // 纯按完整备注原文聚合（已 trim；空备注统一归入「未填备注」）
    val byRemark = LinkedHashMap<String, MutableList<BillRecord>>()
    recs.forEach { r ->
        val key = r.remark.trim().ifEmpty { "未填备注" }
        byRemark.getOrPut(key) { ArrayList() }.add(r)
    }
    val subList = byRemark.entries
        .map { (rk, list) ->
            val sum = list.sumOf { it.amountCents }
            SubRemarkStat(
                remark = rk,
                amountCents = sum,
                count = list.size,
                ratioOfCategory = if (catTotal > 0L) sum.toFloat() / catTotal.toFloat() else 0f
            )
        }
        .sortedByDescending { it.amountCents }
    return CategoryStat(
        categoryName = catName,
        color = color,
        amountCents = catTotal,
        count = recs.size,
        ratioOfTotal = if (grandTotalCents > 0L) catTotal.toFloat() / grandTotalCents.toFloat() else 0f,
        subRemarks = subList,
        records = recs.sortedByDescending { it.timestamp }
    )
}

@Composable
private fun BillStatsPane(
    modifier: Modifier,
    records: List<BillRecord>,
    catColorMap: Map<String, Color>,
    period: StatsPeriod,
    periodOffset: Int,
    showIncome: Boolean,
    wide: Boolean,
    onPeriodChange: (StatsPeriod) -> Unit,
    onOffsetChange: (Int) -> Unit,
    onOpenCategoryDetail: (CategoryStat) -> Unit
) {
    val window = remember(period, periodOffset, records) {
        computePeriodWindow(period, periodOffset, records)
    }
    val periodRecords = remember(records, window) {
        records.filter { it.timestamp >= window.startMs && it.timestamp < window.endMs }
    }
    val expenseRecords = remember(periodRecords) {
        periodRecords.filter { it.type == BillRecord.TYPE_EXPENSE }
    }
    val totalExpense = remember(expenseRecords) { expenseRecords.sumOf { it.amountCents } }
    val totalIncome = remember(periodRecords) {
        periodRecords.filter { it.type == BillRecord.TYPE_INCOME }.sumOf { it.amountCents }
    }
    val balance = totalIncome - totalExpense
    val dailyAvg = if (window.daysCount > 0) totalExpense / window.daysCount else 0L

    val categoryStats = remember(expenseRecords, catColorMap, totalExpense) {
        val grouped = LinkedHashMap<String, MutableList<BillRecord>>()
        expenseRecords.forEach { r -> grouped.getOrPut(r.categoryName) { ArrayList() }.add(r) }
        grouped.entries.mapIndexed { idx, (name, list) ->
            val col = catColorMap[name] ?: Color(BillRepo.COLOR_PALETTE[idx % BillRepo.COLOR_PALETTE.size])
            buildSingleCategoryStat(name, col, list, totalExpense)
        }.sortedByDescending { it.amountCents }
    }

    val barBuckets = remember(period, window, expenseRecords) {
        buildBarBuckets(period, window, expenseRecords)
    }

    // 柱状图选中索引：默认高亮开销最高的那一根，点击任意柱子切换悬浮金额气泡
    var selectedBarIdx by remember(period, periodOffset, barBuckets) {
        val maxIdx = barBuckets.indices.maxByOrNull { barBuckets[it].amountCents } ?: 0
        mutableStateOf(maxIdx)
    }
    // 「其余 N 项合计」支持点击原地展开查看
    var expandedRestCats by remember(period, periodOffset) { mutableStateOf<Set<String>>(emptySet()) }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. 4 档时间切换：全部 / 周 / 月 / 年 + 左右历史翻页
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(Modifier.padding(4.dp)) {
                        StatsPeriod.entries.forEach { p ->
                            val sel = period == p
                            Surface(
                                color = if (sel) MaterialTheme.colorScheme.primary else Color.Transparent,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onPeriodChange(p) }
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 7.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = p.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (sel) MaterialTheme.colorScheme.onPrimary
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
                if (period != StatsPeriod.ALL) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = { onOffsetChange(periodOffset - 1) }) {
                            Text("‹ 上一${period.label}")
                        }
                        Text(
                            text = window.label,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp)
                        )
                        TextButton(
                            enabled = periodOffset < 0,
                            onClick = { onOffsetChange((periodOffset + 1).coerceAtMost(0)) }
                        ) {
                            Text("下一${period.label} ›")
                        }
                    }
                }
            }
        }

        // 2. 版本 1 柔和 primaryContainer 总览卡（完全随全局主题色切换）
        item {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "${window.label} · 总支出",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                        )
                        Text(
                            text = BillMoney.format(totalExpense),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        if (showIncome) {
                            Text(
                                text = "收入 ${BillMoney.formatCompact(totalIncome)} · 结余 ${if (balance >= 0) "+" else ""}${BillMoney.formatCompact(balance)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                            )
                        }
                        Text(
                            text = "日均消费 ${BillMoney.format(dailyAvg)} · 共 ${expenseRecords.size} 笔",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
                        )
                    }
                }
            }
        }

        // 3. 大类支出环形图卡片（环心总金额 + 右侧每类占比 % 与具体金额 ¥，点击进专项细化）
        item {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "大类支出环形图",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "点大类查看专项细化",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (categoryStats.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(120.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "当前时间段暂无支出数据",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            DonutChartView(
                                slices = categoryStats.map { it.ratioOfTotal to it.color },
                                centerTitle = "总支出",
                                centerValue = BillMoney.formatCompact(totalExpense),
                                centerSub = "共${categoryStats.size}大类",
                                sizeDp = if (wide) 146 else 132
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                categoryStats.forEach { stat ->
                                    val pct = String.format(Locale.US, "%.1f%%", stat.ratioOfTotal * 100f)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { onOpenCategoryDetail(stat) }
                                            .padding(horizontal = 4.dp, vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            Modifier
                                                .size(9.dp)
                                                .clip(CircleShape)
                                                .background(stat.color)
                                        )
                                        Spacer(Modifier.width(7.dp))
                                        Text(
                                            text = stat.categoryName,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = "$pct  ${BillMoney.format(stat.amountCents)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. 随时间维度动态变化的总开销柱状图（点击柱子显示悬浮金额气泡 + 均线）
        item {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val chartTitle = when (period) {
                        StatsPeriod.ALL -> "全部时间总开销柱状图"
                        StatsPeriod.WEEK -> "本周每日总开销柱状图"
                        StatsPeriod.MONTH -> "本月每日总开销柱状图"
                        StatsPeriod.YEAR -> "${window.label}各月总开销柱状图"
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = chartTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        val active = barBuckets.getOrNull(selectedBarIdx)
                        if (active != null) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    text = "${active.fullLabel}  ${BillMoney.format(active.amountCents)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                    SpendingBarChart(
                        buckets = barBuckets,
                        selectedIdx = selectedBarIdx,
                        onSelect = { selectedBarIdx = it }
                    )
                }
            }
        }

        // 5. 大类统计下方：所有大类的具体细化全览（每类展示 Top 4 + 可点击展开的「其余 N 项合计」）
        if (categoryStats.isNotEmpty()) {
            item {
                Text(
                    text = "所有大类的具体细化（点大类进完整详单）",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 4.dp, start = 4.dp)
                )
            }
            items(categoryStats, key = { "allsub_${it.categoryName}" }) { stat ->
                val expanded = stat.categoryName in expandedRestCats
                val visibleSubs = if (expanded || stat.subRemarks.size <= 4) {
                    stat.subRemarks
                } else {
                    stat.subRemarks.take(4)
                }
                val restSubs = if (!expanded && stat.subRemarks.size > 4) stat.subRemarks.drop(4) else emptyList()
                val pctStr = String.format(Locale.US, "%.1f%%", stat.ratioOfTotal * 100f)

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // 大类卡片头（点击打开专属大类细化页）
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onOpenCategoryDetail(stat) }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(stat.color.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = stat.categoryName.take(1),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = stat.color
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = "${stat.categoryName}  ·  $pctStr",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "共 ${stat.count} 笔 · ${stat.subRemarks.size} 项细化",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = BillMoney.format(stat.amountCents),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = stat.color
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("›", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                        // 细化项列表（显示该细化项占本大类的 % + 具体金额 ¥ + 细进度条）
                        visibleSubs.forEach { sub ->
                            val subPct = String.format(Locale.US, "%.1f%%", sub.ratioOfCategory * 100f)
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = sub.remark,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "${sub.count}笔  $subPct  ${BillMoney.format(sub.amountCents)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(5.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(sub.ratioOfCategory.coerceIn(0.03f, 1f))
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(3.dp))
                                            .background(stat.color.copy(alpha = 0.85f))
                                    )
                                }
                            }
                        }

                        // 「其余 N 项合计」可点击展开/收起查看！
                        if (restSubs.isNotEmpty()) {
                            val restSum = restSubs.sumOf { it.amountCents }
                            val restPct = if (stat.amountCents > 0L) {
                                String.format(Locale.US, "%.1f%%", restSum * 100f / stat.amountCents.toFloat())
                            } else "0.0%"
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { expandedRestCats = expandedRestCats + stat.categoryName }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "其余 ${restSubs.size} 项合计（点此展开查看）",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "$restPct  ${BillMoney.format(restSum)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        } else if (expanded && stat.subRemarks.size > 4) {
                            Text(
                                text = "收起其余细化项",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { expandedRestCats = expandedRestCats - stat.categoryName }
                                    .padding(vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 矢量环形图（环心展示总金额与副标题） */
@Composable
private fun DonutChartView(
    slices: List<Pair<Float, Color>>,
    centerTitle: String,
    centerValue: String,
    centerSub: String,
    sizeDp: Int
) {
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
    Box(
        modifier = Modifier.size(sizeDp.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = (size.minDimension * 0.16f).coerceIn(18f, 36f)
            val pad = strokePx / 2f + 2f
            val arcSize = Size(size.width - pad * 2f, size.height - pad * 2f)
            val topLeft = Offset(pad, pad)
            if (slices.isEmpty()) {
                drawArc(
                    color = trackColor,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx)
                )
            } else {
                val rawSweeps = slices.map { (ratio, _) -> (ratio * 360f).coerceAtLeast(1.5f) }
                val totalSweep = rawSweeps.sum().coerceAtLeast(360f)
                val scale = 360f / totalSweep
                val gap = if (slices.size > 1) 1.6f else 0f
                var startAngle = -90f
                slices.forEachIndexed { idx, (_, col) ->
                    val sweep = rawSweeps[idx] * scale
                    drawArc(
                        color = col,
                        startAngle = startAngle,
                        sweepAngle = (sweep - gap).coerceAtLeast(0.8f),
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Butt)
                    )
                    startAngle += sweep
                }
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = centerTitle,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = centerValue,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
            Text(
                text = centerSub,
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

/** 交互式时间开销柱状图（带均值虚线，点击任意柱子高亮并更新金额气泡） */
@Composable
private fun SpendingBarChart(
    buckets: List<BarBucket>,
    selectedIdx: Int,
    onSelect: (Int) -> Unit
) {
    if (buckets.isEmpty()) return
    val maxVal = buckets.maxOf { it.amountCents }.coerceAtLeast(1L)
    val nonZeroAvg = buckets.map { it.amountCents }.average()
    val avgRatio = (nonZeroAvg / maxVal.toDouble()).toFloat().coerceIn(0f, 1f)
    val primary = MaterialTheme.colorScheme.primary
    val primarySoft = MaterialTheme.colorScheme.primaryContainer
    val gridCol = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)

    Column(Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(132.dp)
        ) {
            // 背景参考线 + 均值虚线
            Canvas(modifier = Modifier.fillMaxSize().padding(bottom = 22.dp, top = 8.dp)) {
                drawLine(gridCol, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.5f)
                drawLine(gridCol, Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), strokeWidth = 1f)
                if (avgRatio > 0.02f) {
                    val y = size.height * (1f - avgRatio)
                    drawLine(
                        color = primary.copy(alpha = 0.55f),
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 2f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                    )
                }
            }

            // 可点击柱子行
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(if (buckets.size > 16) 2.dp else 6.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                buckets.forEachIndexed { idx, bucket ->
                    val sel = idx == selectedIdx
                    val frac = if (bucket.amountCents <= 0L) 0.03f
                    else (bucket.amountCents.toFloat() / maxVal.toFloat()).coerceIn(0.06f, 1f)

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clickable { onSelect(idx) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                            contentAlignment = Alignment.BottomCenter
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(if (buckets.size > 16) 0.85f else 0.58f)
                                    .fillMaxHeight(frac)
                                    .clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp))
                                    .background(
                                        when {
                                            sel -> primary
                                            bucket.amountCents == 0L -> gridCol
                                            else -> primarySoft
                                        }
                                    )
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Box(Modifier.height(18.dp), contentAlignment = Alignment.Center) {
                            if (bucket.shortLabel.isNotEmpty()) {
                                Text(
                                    text = bucket.shortLabel,
                                    fontSize = 10.sp,
                                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                                    color = if (sel) primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ 点击大类 -> 全屏细化详情页

@Composable
private fun BillCategoryDetailDialog(
    stat: CategoryStat,
    periodLabel: String,
    onDismiss: () -> Unit,
    onEditBill: (BillRecord) -> Unit
) {
    val subPalette = remember {
        BillRepo.COLOR_PALETTE.map { Color(it) }
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier.fillMaxSize()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(BillBackIcon, contentDescription = "返回", modifier = Modifier.size(22.dp))
                    }
                    Text(
                        text = "${stat.categoryName} · 具体细化统计",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = periodLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // 细化环形图总览
                    item {
                        val grandPct = String.format(Locale.US, "%.1f%%", stat.ratioOfTotal * 100f)
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(22.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = "${stat.categoryName}总计 ${BillMoney.format(stat.amountCents)}（占总支出 $grandPct · 共 ${stat.count} 笔）",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    DonutChartView(
                                        slices = stat.subRemarks.mapIndexed { idx, s ->
                                            s.ratioOfCategory to subPalette[idx % subPalette.size]
                                        },
                                        centerTitle = "${stat.categoryName}合计",
                                        centerValue = BillMoney.formatCompact(stat.amountCents),
                                        centerSub = "${stat.subRemarks.size}项细化",
                                        sizeDp = 134
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        stat.subRemarks.take(5).forEachIndexed { idx, s ->
                                            val col = subPalette[idx % subPalette.size]
                                            val pct = String.format(Locale.US, "%.1f%%", s.ratioOfCategory * 100f)
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Box(Modifier.size(8.dp).clip(CircleShape).background(col))
                                                Spacer(Modifier.width(6.dp))
                                                Text(
                                                    text = s.remark,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                Text(
                                                    text = "$pct ${BillMoney.formatCompact(s.amountCents)}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 完整细化备注排行（每项占比 + 具体金额 + 进度条）
                    item {
                        Text(
                            text = "全部细化项占比与金额（按备注原文聚合）",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    items(stat.subRemarks.indices.toList(), key = { "sub_$it" }) { idx ->
                        val s = stat.subRemarks[idx]
                        val col = subPalette[idx % subPalette.size]
                        val pct = String.format(Locale.US, "%.1f%%", s.ratioOfCategory * 100f)
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(10.dp).clip(CircleShape).background(col))
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = s.remark,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "${s.count}笔 · $pct",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = BillMoney.format(s.amountCents),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(s.ratioOfCategory.coerceIn(0.03f, 1f))
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(3.dp))
                                            .background(col)
                                    )
                                }
                            }
                        }
                    }

                    // 对应账单明细（点任意一条可修改/删除）
                    item {
                        Text(
                            text = "该大类账单明细（点击可编辑或删除）",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                    items(stat.records, key = { it.id }) { rec ->
                        BillRecordRow(record = rec, catColor = stat.color, onClick = { onEditBill(rec) })
                    }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ 新建 / 修改单条账单弹窗

@Composable
private fun BillRecordEditorDialog(
    initial: BillRecord?,
    initialPending: PendingBill? = null,
    repo: BillRepo,
    prefs: BillPrefs,
    ledgers: List<BillLedger>,
    activeLedgerId: String,
    saving: Boolean,
    onDismiss: () -> Unit,
    onSaveNew: (
        ledgerIds: Set<String>,
        type: String,
        amountCents: Long,
        categoryName: String,
        remark: String,
        channel: String,
        saveCustomAsPreset: Boolean,
        authorizeMerchant: Boolean
    ) -> Unit,
    onSaveEdit: (updated: BillRecord, saveCustomAsPreset: Boolean) -> Unit,
    onDelete: (() -> Unit)?
) {
    var type by remember { mutableStateOf(initial?.type ?: BillRecord.TYPE_EXPENSE) }
    var amountText by remember {
        mutableStateOf(
            when {
                initial != null -> String.format(Locale.US, "%.2f", initial.amountCents / 100.0)
                initialPending != null -> String.format(Locale.US, "%.2f", initialPending.amountCents / 100.0)
                else -> ""
            }
        )
    }
    val cats = remember(type) { repo.sortedCategories(isIncome = type == BillRecord.TYPE_INCOME, sortByFreq = prefs.sortByFrequency) }
    val recalledPendingCat = remember(initialPending, activeLedgerId, type) {
        if (initialPending != null && type == BillRecord.TYPE_EXPENSE) {
            repo.suggestCategory(initialPending, activeLedgerId)
        } else null
    }
    var selectedCat by remember(type) {
        mutableStateOf(
            when {
                initial != null && initial.type == type -> initial.categoryName
                recalledPendingCat != null -> recalledPendingCat
                else -> cats.firstOrNull()?.name ?: if (type == BillRecord.TYPE_INCOME) "工资" else "餐饮"
            }
        )
    }
    var customMode by remember(type) { mutableStateOf(false) }
    var customCat by remember(type) { mutableStateOf("") }
    var saveAsPreset by remember { mutableStateOf(prefs.defaultSaveCustomPreset) }
    var remark by remember { mutableStateOf(initial?.remark ?: initialPending?.merchant ?: "") }
    var channel by remember { mutableStateOf(initial?.channel ?: initialPending?.channel ?: BillRecord.CHANNEL_MANUAL) }
    var selectedLedgers by remember {
        mutableStateOf(setOf(initial?.ledgerId ?: activeLedgerId))
    }
    val canAuthorize = remember { prefs.autoBookEnabled } && type == BillRecord.TYPE_EXPENSE &&
        initialPending != null && initialPending.merchantKey.isNotBlank() && channel == initialPending.channel &&
        selectedLedgers.size == 1 && !customMode && cats.any { it.name == selectedCat }
    var authorizeMerchant by remember(selectedLedgers, selectedCat, channel, customMode, type) { mutableStateOf(false) }

    val topRemarks = remember(selectedCat) { repo.topRemarksForCategory(selectedCat, limit = 5) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when {
                    initial?.autoBooked == true -> "账单详情 · 自动记账"
                    initial != null -> "修改账单详情"
                    initialPending != null -> "确认待记支出"
                    else -> "记一笔"
                }
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 500.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // 支出 / 收入切换
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(BillRecord.TYPE_EXPENSE to "支出", BillRecord.TYPE_INCOME to "收入").forEach { (k, lb) ->
                        FilterChip(
                            selected = type == k,
                            onClick = { type = k },
                            label = { Text(lb) },
                            colors = billChipColors()
                        )
                    }
                }

                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    singleLine = true,
                    label = { Text("金额（元）") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )

                // 支付渠道
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        BillRecord.CHANNEL_WECHAT to "微信",
                        BillRecord.CHANNEL_ALIPAY to "支付宝",
                        BillRecord.CHANNEL_BANK to "银行/短信",
                        BillRecord.CHANNEL_MANUAL to "手动/其他"
                    ).forEach { (k, lb) ->
                        FilterChip(
                            selected = channel == k,
                            onClick = { channel = k },
                            label = { Text(lb) },
                            colors = billChipColors()
                        )
                    }
                }

                // 支付种类（按频率排序 + 「+ 自填」自定义输入窗）
                Text("支付种类", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!customMode) {
                    val tiles = cats.map { it.name } + "+ 自填"
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        tiles.chunked(4).forEach { row ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                row.forEach { name ->
                                    val isAdd = name == "+ 自填"
                                    val sel = !isAdd && selectedCat == name
                                    Surface(
                                        color = if (sel) MaterialTheme.colorScheme.primaryContainer
                                        else MaterialTheme.colorScheme.surfaceContainerHigh,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .then(
                                                if (sel || isAdd) Modifier.border(
                                                    1.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp)
                                                ) else Modifier
                                            )
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable {
                                                if (isAdd) customMode = true else selectedCat = name
                                            }
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = name,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = if (sel || isAdd) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                } else {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("自定义种类", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                                TextButton(onClick = { customMode = false }) { Text("选已有") }
                            }
                            OutlinedTextField(
                                value = customCat,
                                onValueChange = { customCat = it },
                                singleLine = true,
                                label = { Text("输入支付种类名") },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.clickable { saveAsPreset = !saveAsPreset }
                            ) {
                                Checkbox(checked = saveAsPreset, onCheckedChange = { saveAsPreset = it })
                                Text("存为常用预览种类（同步到设置）", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }

                // 细化备注 + 历史 Top 5 快捷词
                OutlinedTextField(
                    value = remark,
                    onValueChange = { remark = it },
                    singleLine = true,
                    label = { Text("细化备注（方便大类下精确统计）") },
                    modifier = Modifier.fillMaxWidth()
                )
                if (topRemarks.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        topRemarks.forEach { hint ->
                            FilterChip(
                                selected = remark.trim() == hint,
                                onClick = { remark = hint },
                                label = { Text(hint) },
                                colors = billChipColors()
                            )
                        }
                    }
                }

                if (canAuthorize) {
                    BillAutoRuleChoice(selectedCat, initialPending.merchantKey, authorizeMerchant) { authorizeMerchant = it }
                }

                // 新建时支持多账本勾选（每个账本独立存一份副本）
                if (initial == null && ledgers.size > 1) {
                    Text(
                        text = "归属账本（可多选，每本独立存副本）",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ledgers.forEach { lb ->
                            val sel = lb.id in selectedLedgers
                            FilterChip(
                                selected = sel,
                                onClick = {
                                    selectedLedgers = if (sel) {
                                        if (selectedLedgers.size > 1) selectedLedgers - lb.id else selectedLedgers
                                    } else {
                                        selectedLedgers + lb.id
                                    }
                                },
                                label = { Text(lb.name) },
                                colors = billChipColors()
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            val cents = BillMoney.parseToCents(amountText)
            val finalCat = if (customMode) customCat.trim() else selectedCat
            TextButton(
                enabled = !saving && cents != null && finalCat.isNotEmpty(),
                onClick = {
                    val c = cents ?: return@TextButton
                    val savePresetFlag = customMode && saveAsPreset && customCat.isNotBlank()
                    if (initial == null) {
                        onSaveNew(selectedLedgers, type, c, finalCat, remark.trim(), channel, savePresetFlag, canAuthorize && authorizeMerchant)
                    } else {
                        onSaveEdit(
                            initial.copy(
                                type = type,
                                amountCents = c,
                                categoryName = finalCat,
                                remark = remark.trim(),
                                channel = channel
                            ),
                            savePresetFlag
                        )
                    }
                }
            ) { Text("保存") }
        },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = onDelete, enabled = !saving) {
                        Text("删除", color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        }
    )
}

@Composable
internal fun BillAutoRuleChoice(category: String, merchant: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .toggleable(value = checked, onValueChange = onCheckedChange)
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.padding(horizontal = 10.dp))
        Column(Modifier.weight(1f)) {
            Text("以后自动记为「$category」", style = MaterialTheme.typography.bodySmall)
            Text("「$merchant」 · 所选账本与支付渠道", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ------------------------------------------------------------------ 设置页：自动记账与支付种类管理卡

@Composable
fun BillSettingsCard(onShowMessage: (String) -> Unit) {
    val ctx = LocalContext.current.applicationContext
    val repo = remember { BillRepo.get(ctx) }
    val prefs = remember { BillPrefs(ctx) }
    val scope = rememberCoroutineScope()

    var autoCapture by remember { mutableStateOf(prefs.autoCaptureEnabled) }
    var listenWechat by remember { mutableStateOf(prefs.listenWechat) }
    var listenAlipay by remember { mutableStateOf(prefs.listenAlipay) }
    var listenBankSms by remember { mutableStateOf(prefs.listenBankSms) }
    var autoBook by remember { mutableStateOf(prefs.autoBookEnabled) }
    var overlayBannerFallback by remember { mutableStateOf(prefs.overlayBannerFallback) }
    var screenshotOcr by remember { mutableStateOf(prefs.screenshotOcrEnabled) }
    var a11yOcrAssist by remember { mutableStateOf(prefs.a11yOcrAssist) }
    var mediaPermOk by remember { mutableStateOf(BillScreenshotObserver.hasMediaReadPermission(ctx)) }
    var a11yEnabled by remember { mutableStateOf(prefs.a11yEnabled) }

    val mediaPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        mediaPermOk = granted || BillScreenshotObserver.hasMediaReadPermission(ctx)
        if (BillScreenshotObserver.syncRegistration(ctx)) {
            onShowMessage("已开启截屏自动本地 OCR 识图记账")
        } else if (!mediaPermOk) {
            onShowMessage("未授照片读取权限，仍可在记账页点「识图记账」手动选图")
        }
    }
    var sortByFreq by remember { mutableStateOf(prefs.sortByFrequency) }
    var defaultSavePreset by remember { mutableStateOf(prefs.defaultSaveCustomPreset) }
    var autoConfirmSec by remember { mutableStateOf(prefs.autoConfirmSeconds) }
    var resetLedger by remember { mutableStateOf(prefs.resetLedgerAfterConfirm) }
    var showIncome by remember { mutableStateOf(prefs.showIncomeInStats) }
    var defaultLedgerId by remember { mutableStateOf(prefs.defaultLedgerId) }

    var ledgers by remember { mutableStateOf<List<BillLedger>>(emptyList()) }
    var categories by remember { mutableStateOf<List<BillCategory>>(emptyList()) }
    var captureLogs by remember { mutableStateOf<List<BillCaptureLogEntry>>(emptyList()) }

    var notifOk by remember { mutableStateOf(BillPermissionHelper.isNotificationListenerEnabled(ctx)) }
    var overlayOk by remember { mutableStateOf(BillPermissionHelper.canDrawOverlays(ctx)) }
    var a11yOk by remember { mutableStateOf(BillPermissionHelper.isAccessibilityEnabled(ctx)) }
    var a11yAlive by remember { mutableStateOf(BillAccessibilityService.isServiceAlive) }
    var a11yShotOk by remember {
        mutableStateOf(Build.VERSION.SDK_INT < Build.VERSION_CODES.R || BillAccessibilityService.hasScreenshotCapability)
    }

    var showCatManager by remember { mutableStateOf(false) }
    var showLogDialog by remember { mutableStateOf(false) }
    var showAutoRules by remember { mutableStateOf(false) }
    var autoRules by remember { mutableStateOf<List<BillAutoRule>>(emptyList()) }

    val rev by repo.revision.collectAsState()
    LaunchedEffect(rev, showAutoRules) {
        val (l, c, rules) = withContext(Dispatchers.IO) {
            Triple(repo.loadLedgers(), repo.loadCategories(), if (showAutoRules) repo.loadAutoRules() else emptyList())
        }
        ledgers = l
        categories = c
        autoRules = rules
        captureLogs = repo.getCaptureLogs()
        defaultLedgerId = prefs.defaultLedgerId
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, ev ->
            if (ev == Lifecycle.Event.ON_RESUME) {
                notifOk = BillPermissionHelper.isNotificationListenerEnabled(ctx)
                overlayOk = BillPermissionHelper.canDrawOverlays(ctx)
                a11yOk = BillPermissionHelper.isAccessibilityEnabled(ctx)
                a11yAlive = BillAccessibilityService.isServiceAlive
                a11yShotOk = Build.VERSION.SDK_INT < Build.VERSION_CODES.R || BillAccessibilityService.hasScreenshotCapability
                mediaPermOk = BillScreenshotObserver.hasMediaReadPermission(ctx)
                BillScreenshotObserver.syncRegistration(ctx)
                captureLogs = repo.getCaptureLogs()
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    // SAF 导出 / 导入 JSON 备份（方便手机 <-> 小米平板 8 离线迁移）
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        val json = repo.exportBackupJson()
                        requireNotNull(ctx.contentResolver.openOutputStream(uri)).use { it.write(json.toByteArray(Charsets.UTF_8)) }
                        true
                    }.getOrDefault(false)
                }
                onShowMessage(if (ok) "账单备份已导出" else "导出失败")
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    runCatching {
                        val text = ctx.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                            ?: return@runCatching false to "无法读取文件"
                        repo.importBackupJson(text)
                    }.getOrElse { false to "读取备份失败" }
                }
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
                text = "自动记账与支付种类",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = "通知监听 + 无障碍转账识别 + 纯离线本地 OCR 识图 + 待确认防漏暂存；模式 A 浮窗与澎湃 OS 悬浮条双兜底。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // 权限一键检测与常驻跳转（已开启也始终保留，方便随时重开或复查）
            BillPermRow(
                title = "通知使用权（付款/自动扣费）",
                ok = notifOk,
                onClick = { BillPermissionHelper.openNotificationListenerSettings(ctx) }
            )
            BillPermRow(
                title = "悬浮窗权限（浮窗与悬浮条）",
                ok = overlayOk,
                onClick = { BillPermissionHelper.openOverlaySettings(ctx) }
            )
            BillPermRow(
                title = "无障碍服务（微信/支付宝转账必开）",
                ok = a11yOk && a11yAlive,
                statusText = when {
                    !a11yOk -> "去授权 ›"
                    !a11yAlive -> "已断连·请重开 ›"
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.R -> "运行中（页面文字识别）"
                    !a11yShotOk -> "运行中（仅页面文字识别）"
                    else -> "运行中（支持识图）"
                },
                onClick = { BillPermissionHelper.openAccessibilitySettings(ctx) }
            )
            BillPermRow(
                title = "截屏读取权限（截屏自动 OCR）",
                ok = mediaPermOk,
                onClick = {
                    mediaPermLauncher.launch(BillScreenshotObserver.mediaReadPermission)
                }
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { BillPermissionHelper.openMiuiPermissionEditor(ctx) }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("小米「后台弹出界面」权限", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "小米/澎湃 OS 建议同时允许「后台弹出界面」，防止后台拦浮窗",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text("去设置 ›", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }

            HorizontalDivider()

            Text("记账方式", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(false to "手动记账", true to "自动记账").forEach { (enabled, label) ->
                    FilterChip(
                        selected = autoBook == enabled,
                        onClick = {
                            prefs.autoBookEnabled = enabled
                            autoBook = enabled
                        },
                        label = { Text(label) },
                        colors = billChipColors()
                    )
                }
            }
            Text(
                if (autoBook) "符合规则的付款记入固定默认账本，新商家先待确认。"
                else "识别成功后由你确认入账。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TextButton(onClick = { showAutoRules = true }) { Text("管理自动记账规则") }

            // 监听渠道、本地 OCR 与无障碍增强
            BillSwitchRow("自动识别支付", "通过已开启的通知、页面或截屏识别付款", autoCapture) {
                autoCapture = it
                prefs.autoCaptureEnabled = it
                BillScreenshotObserver.syncRegistration(ctx)
            }
            if (autoCapture) {
                BillSwitchRow("监听微信（含服务通知与免密扣费）", "默认开启 · 支持折叠消息逐行解析", listenWechat) {
                    listenWechat = it; prefs.listenWechat = it
                }
                BillSwitchRow("监听支付宝（含自动扣款与免密支付）", "默认开启 · 自动识别续费与代扣", listenAlipay) {
                    listenAlipay = it; prefs.listenAlipay = it
                }
                BillSwitchRow("监听短信 / 银行卡 / 云闪付 / 小米钱包", "可选开关（默认关闭）· 覆盖银行卡自动代扣", listenBankSms) {
                    listenBankSms = it; prefs.listenBankSms = it
                }
                BillSwitchRow("澎湃 OS 悬浮提示条兜底", "大抽屉被拦截或被支付页/小程序覆盖时自动重拉并弹系统悬浮条", overlayBannerFallback) {
                    overlayBannerFallback = it; prefs.overlayBannerFallback = it
                }
                BillSwitchRow(
                    "截屏自动本地 OCR 识图记账（推荐）",
                    if (mediaPermOk) "在微信转账/支付页截屏即纯离线识图入待确认池，绝不读聊天记录"
                    else "开启后需授一次照片权限监听截屏（记账页「识图记账」免权限随时可用）",
                    screenshotOcr
                ) { on ->
                    screenshotOcr = on
                    prefs.screenshotOcrEnabled = on
                    mediaPermOk = BillScreenshotObserver.hasMediaReadPermission(ctx)
                    BillScreenshotObserver.syncRegistration(ctx)
                    if (on && !mediaPermOk) mediaPermLauncher.launch(BillScreenshotObserver.mediaReadPermission)
                }
                BillSwitchRow(
                    "无障碍页面识别",
                    if (a11yOk) "识别微信、支付宝和淘宝结账后的支付回执" else "开启后需授予系统无障碍服务权限",
                    a11yEnabled
                ) {
                    a11yEnabled = it
                    prefs.a11yEnabled = it
                    if (it && !a11yOk) BillPermissionHelper.openAccessibilitySettings(ctx)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && a11yEnabled && (listenWechat || listenAlipay)) {
                    BillSwitchRow("无障碍内存 OCR 补全支付页", "支付结果页没有可读文字时，在内存中识图", a11yOcrAssist) {
                        a11yOcrAssist = it
                        prefs.a11yOcrAssist = it
                    }
                }
            }

            Text("悬浮窗暂存倒计时", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(0 to "不自动收起", 5 to "5 秒", 8 to "8 秒", 12 to "12 秒").forEach { (sec, label) ->
                    FilterChip(
                        selected = autoConfirmSec == sec,
                        onClick = { autoConfirmSec = sec; prefs.autoConfirmSeconds = sec },
                        label = { Text(label) },
                        colors = billChipColors()
                    )
                }
            }
            // 偏好开关
            BillSwitchRow("按使用频率自动排序支付种类", "越常用的种类自动排在确认框最前面", sortByFreq) {
                sortByFreq = it; prefs.sortByFrequency = it
            }
            BillSwitchRow("自填种类默认勾选「存为预设」", "关闭时自填种类默认仅本次生效", defaultSavePreset) {
                defaultSavePreset = it; prefs.defaultSaveCustomPreset = it
            }
            BillSwitchRow("每次付款弹窗自动复位为默认账本", "防止上笔多选了旅行账本导致下笔日常消费串账", resetLedger) {
                resetLedger = it; prefs.resetLedgerAfterConfirm = it
            }
            BillSwitchRow("统计栏显示收入与结余", "关闭时统计页专注展示纯支出数据", showIncome) {
                showIncome = it; prefs.showIncomeInStats = it
            }

            // 固定默认账本选择
            if (ledgers.isNotEmpty()) {
                Text("固定默认账本", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ledgers.forEach { lb ->
                        FilterChip(
                            selected = defaultLedgerId == lb.id,
                            onClick = { defaultLedgerId = lb.id; prefs.defaultLedgerId = lb.id },
                            label = { Text(lb.name) },
                            colors = billChipColors()
                        )
                    }
                }
            }

            HorizontalDivider()

            // 管理支付种类 + 模拟测试（普通付款 / 自动扣费）+ 诊断日志 + 备份
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { showCatManager = true },
                    modifier = Modifier.weight(1f)
                ) { Text("管理支付种类") }
                OutlinedButton(
                    onClick = {
                        val parsed = BillTextParser.parseNotification(
                            pkg = BillTextParser.PKG_WECHAT,
                            title = "服务通知",
                            text = "扣费凭证：腾讯视频VIP自动续费，扣费金额25.00元"
                        )
                        BillCaptureDispatcher.dispatch(
                            ctx = ctx,
                            source = "模拟",
                            channel = parsed?.channel ?: BillRecord.CHANNEL_WECHAT,
                            amountCents = parsed?.amountCents ?: 2500L,
                            merchant = parsed?.merchant?.ifBlank { "腾讯视频VIP" } ?: "腾讯视频VIP",
                            rawText = "模拟自动扣费：服务通知 | 扣费凭证：腾讯视频VIP自动续费，扣费金额25.00元",
                            sourceTag = parsed?.sourceTag ?: "自动扣费",
                            forcePopup = true
                        )
                    },
                    modifier = Modifier.weight(1f)
                ) { Text("模拟自动扣费") }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TextButton(onClick = { showLogDialog = true }) {
                    Text("捕获日志(${captureLogs.size})")
                }
                TextButton(onClick = { exportLauncher.launch("violet_toolbox_bills_backup.json") }) {
                    Text("导出账单备份")
                }
                TextButton(onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }) {
                    Text("导入账单备份")
                }
            }
        }
    }

    if (showAutoRules) {
        AlertDialog(
            onDismissRequest = { showAutoRules = false },
            title = { Text("自动记账规则") },
            text = {
                if (autoRules.isEmpty()) {
                    Text("确认付款时勾选「以后自动记为」即可添加规则。")
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 400.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(autoRules) { rule ->
                            val ledger = ledgers.firstOrNull { it.id == rule.ledgerId }
                            val category = categories.firstOrNull { it.id == rule.categoryId }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(rule.merchant, style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        listOfNotNull(ledger?.name, BillMoney.channelLabel(rule.channel), category?.name).joinToString(" · "),
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                TextButton(onClick = {
                                    scope.launch {
                                        val ok = withContext(Dispatchers.IO) { repo.removeAutoRule(rule) }
                                        if (!ok) onShowMessage("规则删除失败，请重试")
                                    }
                                }) { Text("移除") }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showAutoRules = false }) { Text("完成") } }
        )
    }

    if (showCatManager) {
        BillCategoryManagerDialog(
            repo = repo,
            categories = categories,
            sortByFreq = sortByFreq,
            onShowMessage = onShowMessage,
            onDismiss = { showCatManager = false }
        )
    }

    if (showLogDialog) {
        val clipboard = LocalClipboardManager.current
        val logText = remember(captureLogs) {
            if (captureLogs.isEmpty()) "暂无捕获记录。点击「模拟自动扣费」或在微信/支付宝付款、转账、截屏后再查看。"
            else captureLogs.joinToString("\n\n") { e ->
                val t = billLogFmt.get()?.format(Date(e.timestamp)).orEmpty()
                val amt = if (e.amountCents > 0L) BillMoney.format(e.amountCents) else "-"
                "[$t] ${e.source}/${BillMoney.channelLabel(e.channel)} · $amt · ${e.merchant.ifBlank { "无商户" }}\n结果：${e.outcome}\n原文：${e.rawText}"
            }
        }
        AlertDialog(
            onDismissRequest = { showLogDialog = false },
            title = { Text("最近 30 条捕获诊断日志") },
            text = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp, max = 400.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .padding(10.dp)
                ) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        Text(
                            text = logText,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 16.sp
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showLogDialog = false }) { Text("关闭") } },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        clipboard.setText(AnnotatedString(logText))
                        onShowMessage("已复制捕获日志")
                    }) { Text("复制") }
                    TextButton(onClick = { repo.clearCaptureLogs() }) { Text("清空") }
                }
            }
        )
    }
}

@Composable
private fun BillPermRow(
    title: String,
    ok: Boolean,
    statusText: String? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(
            text = statusText ?: if (ok) "已开启" else "去授权 ›",
            style = MaterialTheme.typography.labelMedium,
            color = if (ok) Color(0xFF16A34A) else MaterialTheme.colorScheme.error
        )
    }
}

@Composable
private fun BillSwitchRow(title: String, sub: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** 设置页 -> 支付种类自由增删改管理器（展示使用次数与频率排名） */
@Composable
private fun BillCategoryManagerDialog(
    repo: BillRepo,
    categories: List<BillCategory>,
    sortByFreq: Boolean,
    onShowMessage: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var manageIncome by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var editingCat by remember { mutableStateOf<BillCategory?>(null) }

    val list = remember(categories, manageIncome, sortByFreq) {
        val filtered = categories.filter { it.isIncome == manageIncome }
        if (sortByFreq) filtered.sortedWith(compareByDescending<BillCategory> { it.useCount }.thenBy { it.createdAt })
        else filtered.sortedBy { it.createdAt }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("支付种类管理") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !manageIncome,
                        onClick = { manageIncome = false },
                        label = { Text("支出种类") },
                        colors = billChipColors()
                    )
                    FilterChip(
                        selected = manageIncome,
                        onClick = { manageIncome = true },
                        label = { Text("收入种类") },
                        colors = billChipColors()
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        enabled = !adding,
                        singleLine = true,
                        placeholder = { Text("新增种类名") },
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        enabled = newName.isNotBlank() && !adding,
                        onClick = {
                            if (adding) return@Button
                            val n = newName.trim()
                            val income = manageIncome
                            adding = true
                            scope.launch {
                                val added = withContext(Dispatchers.IO) { repo.addCategory(n, isIncome = income) }
                                adding = false
                                if (added != null) newName = "" else onShowMessage("种类保存失败，请重试")
                            }
                        }
                    ) { Text("添加") }
                }
                Column(
                    modifier = Modifier
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    list.forEachIndexed { idx, cat ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .clickable { editingCat = cat }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(Color(cat.colorHex).copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        cat.name.take(1),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(cat.colorHex)
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(cat.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    Text(
                                        "使用 ${cat.useCount} 次 · 第 ${idx + 1} 位",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                TextButton(onClick = {
                                    scope.launch {
                                        if (!withContext(Dispatchers.IO) { repo.deleteCategory(cat.id) }) {
                                            onShowMessage("种类删除失败，请重试")
                                        }
                                    }
                                }) {
                                    Text("删除", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("完成") } }
    )

    editingCat?.let { cat ->
        var rn by remember(cat.id) { mutableStateOf(cat.name) }
        val dupName = remember(rn, list, cat.id) {
            val t = rn.trim()
            t.isNotEmpty() && list.any { it.id != cat.id && it.name == t }
        }
        AlertDialog(
            onDismissRequest = { editingCat = null },
            title = { Text("重命名支付种类") },
            text = {
                OutlinedTextField(
                    value = rn,
                    onValueChange = { rn = it },
                    singleLine = true,
                    isError = dupName,
                    supportingText = if (dupName) { { Text("已存在同名种类") } } else null,
                    label = { Text("新名称") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = rn.isNotBlank() && !dupName,
                    onClick = {
                        val n = rn.trim()
                        editingCat = null
                        scope.launch {
                            if (!withContext(Dispatchers.IO) { repo.renameCategory(cat.id, n) }) {
                                onShowMessage("种类改名失败，请检查运行日志")
                            }
                        }
                    }
                ) { Text("保存") }
            },
            dismissButton = { TextButton(onClick = { editingCat = null }) { Text("取消") } }
        )
    }
}

// ------------------------------------------------------------------ 记账 × 备忘录联动：生成支出占比备忘录

private val billDateShortFmt = ThreadLocal.withInitial { SimpleDateFormat("yyyy-MM-dd", Locale.US) }
private val billDetailTimeFmt = ThreadLocal.withInitial { SimpleDateFormat("M/d HH:mm", Locale.CHINA) }

private fun startOfDayMs(year: Int, monthZeroBased: Int, day: Int): Long =
    Calendar.getInstance().apply {
        set(Calendar.YEAR, year)
        set(Calendar.MONTH, monthZeroBased)
        set(Calendar.DAY_OF_MONTH, day)
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

private fun endOfDayMs(startDayMs: Long): Long = startDayMs + 86_400_000L

@Composable
private fun BillExportToMemoDialog(
    ledgers: List<BillLedger>,
    initialLedgerId: String,
    records: List<BillRecord>,
    catColorMap: Map<String, Color>,
    onDismiss: () -> Unit,
    onSaveFailure: (String) -> Unit,
    onGenerated: (note: MemoNote, openNow: Boolean) -> Unit
) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    val memoRepo = remember { MemoRepo.get(app) }
    val memoCats = remember { memoRepo.loadCategories() }
    val scope = rememberCoroutineScope()

    var selectedLedgerId by remember { mutableStateOf(initialLedgerId) }
    // 0=全部, 1=本周, 2=本月, 3=本年, 4=自定义
    var rangeMode by remember { mutableStateOf(2) }
    val nowCal = remember { Calendar.getInstance() }
    var customStartMs by remember {
        mutableStateOf(
            startOfDayMs(nowCal.get(Calendar.YEAR), nowCal.get(Calendar.MONTH), 1)
        )
    }
    var customEndStartMs by remember {
        mutableStateOf(
            startOfDayMs(nowCal.get(Calendar.YEAR), nowCal.get(Calendar.MONTH), nowCal.get(Calendar.DAY_OF_MONTH))
        )
    }

    val selectedLedger = remember(ledgers, selectedLedgerId) {
        ledgers.firstOrNull { it.id == selectedLedgerId } ?: ledgers.firstOrNull()
    }
    val ledgerAllRecords = remember(records, selectedLedgerId) {
        records.filter { it.ledgerId == selectedLedgerId }
    }

    val rangeWindow = remember(rangeMode, customStartMs, customEndStartMs, ledgerAllRecords) {
        when (rangeMode) {
            0 -> computePeriodWindow(StatsPeriod.ALL, 0, ledgerAllRecords)
            1 -> computePeriodWindow(StatsPeriod.WEEK, 0, ledgerAllRecords)
            2 -> computePeriodWindow(StatsPeriod.MONTH, 0, ledgerAllRecords)
            3 -> computePeriodWindow(StatsPeriod.YEAR, 0, ledgerAllRecords)
            else -> {
                val s = minOf(customStartMs, customEndStartMs)
                val eStart = maxOf(customStartMs, customEndStartMs)
                val e = endOfDayMs(eStart)
                val label = "${billDateShortFmt.get()?.format(Date(s)).orEmpty()} ～ ${billDateShortFmt.get()?.format(Date(eStart)).orEmpty()}"
                val days = (((e - s) / 86_400_000L).toInt()).coerceAtLeast(1)
                PeriodWindow(label, s, e, days)
            }
        }
    }

    val expenses = remember(ledgerAllRecords, rangeWindow) {
        ledgerAllRecords
            .filter { it.type == BillRecord.TYPE_EXPENSE && it.timestamp >= rangeWindow.startMs && it.timestamp < rangeWindow.endMs }
            .sortedByDescending { it.timestamp }
    }
    val totalExpense = remember(expenses) { expenses.sumOf { it.amountCents } }

    val categoryStats = remember(expenses, catColorMap, totalExpense) {
        val grouped = LinkedHashMap<String, MutableList<BillRecord>>()
        expenses.forEach { r -> grouped.getOrPut(r.categoryName) { ArrayList() }.add(r) }
        grouped.entries.mapIndexed { idx, (name, list) ->
            val col = catColorMap[name] ?: Color(BillRepo.COLOR_PALETTE[idx % BillRepo.COLOR_PALETTE.size])
            buildSingleCategoryStat(name, col, list, totalExpense)
        }.sortedByDescending { it.amountCents }
    }

    val defaultTitle = remember(selectedLedger?.name, rangeWindow.label) {
        "${selectedLedger?.name ?: "日常账本"} · ${rangeWindow.label}支出占比"
    }
    var titleText by remember(defaultTitle) { mutableStateOf(defaultTitle) }
    var targetMemoCatId by remember { mutableStateOf("") }
    var openAfterCreate by remember { mutableStateOf(true) }
    var generating by remember { mutableStateOf(false) }

    // 采集当前主题色供原生 Canvas 绘制环形图 PNG，确保与用户设置的浅/深主题配色一致
    val surfaceArgb = MaterialTheme.colorScheme.surfaceContainerLow.toArgb()
    val borderArgb = MaterialTheme.colorScheme.outlineVariant.toArgb()
    val titleArgb = MaterialTheme.colorScheme.onSurface.toArgb()
    val subArgb = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()
    val primaryArgb = MaterialTheme.colorScheme.primary.toArgb()

    fun openDatePicker(initialMs: Long, onPicked: (Long) -> Unit) {
        val cal = Calendar.getInstance().apply { timeInMillis = initialMs }
        android.app.DatePickerDialog(
            ctx,
            { _, y, m, d -> onPicked(startOfDayMs(y, m, d)) },
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    AlertDialog(
        onDismissRequest = { if (!generating) onDismiss() },
        title = { Text("生成支出占比备忘录") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "结构：上方支出占比数据 → 中间高清环形图 → 下方各大类明细",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // ① 选择账本
                Text("选择账本", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ledgers.forEach { lb ->
                        FilterChip(
                            selected = selectedLedgerId == lb.id,
                            onClick = { selectedLedgerId = lb.id },
                            label = { Text(lb.name) },
                            colors = billChipColors()
                        )
                    }
                }

                // ② 选择时间段
                Text("选择时间段", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(0 to "全部", 1 to "本周", 2 to "本月", 3 to "本年", 4 to "自定义").forEach { (idx, label) ->
                        FilterChip(
                            selected = rangeMode == idx,
                            onClick = { rangeMode = idx },
                            label = { Text(label) },
                            colors = billChipColors()
                        )
                    }
                }

                if (rangeMode == 4) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(
                            onClick = { openDatePicker(customStartMs) { customStartMs = it } },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(billDateShortFmt.get()?.format(Date(customStartMs)).orEmpty(), fontSize = 12.sp)
                        }
                        Text("至", style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(
                            onClick = { openDatePicker(customEndStartMs) { customEndStartMs = it } },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(billDateShortFmt.get()?.format(Date(customEndStartMs)).orEmpty(), fontSize = 12.sp)
                        }
                    }
                }

                // ③ 标题
                OutlinedTextField(
                    value = titleText,
                    onValueChange = { titleText = it },
                    singleLine = true,
                    label = { Text("备忘录标题") },
                    modifier = Modifier.fillMaxWidth()
                )

                // ④ 可选归入备忘录分类
                if (memoCats.isNotEmpty()) {
                    Text("归入备忘录分类", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = targetMemoCatId.isEmpty(),
                            onClick = { targetMemoCatId = "" },
                            label = { Text("未分类") },
                            colors = billChipColors()
                        )
                        memoCats.forEach { c ->
                            FilterChip(
                                selected = targetMemoCatId == c.id,
                                onClick = { targetMemoCatId = c.id },
                                label = { Text(c.name) },
                                colors = billChipColors()
                            )
                        }
                    }
                }

                // ⑤ 实时预览将生成的环形图与汇总
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (categoryStats.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "所选账本和时间段内暂无支出记录",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            DonutChartView(
                                slices = categoryStats.map { it.ratioOfTotal to it.color },
                                centerTitle = "总支出",
                                centerValue = BillMoney.formatCompact(totalExpense),
                                centerSub = "${categoryStats.size}大类",
                                sizeDp = 104
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "共 ${expenses.size} 笔支出",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                categoryStats.take(4).forEach { st ->
                                    val pct = String.format(Locale.US, "%.1f%%", st.ratioOfTotal * 100f)
                                    Text(
                                        text = "${st.categoryName}：$pct · ${BillMoney.formatCompact(st.amountCents)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (categoryStats.size > 4) {
                                    Text(
                                        text = "等共 ${categoryStats.size} 个大类及全部明细",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { openAfterCreate = !openAfterCreate }
                ) {
                    Checkbox(checked = openAfterCreate, onCheckedChange = { openAfterCreate = it })
                    Text("生成后立即打开查看备忘录", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = categoryStats.isNotEmpty() && titleText.isNotBlank() && !generating,
                onClick = {
                    generating = true
                    val ledgerName = selectedLedger?.name ?: "日常账本"
                    val periodLabel = rangeWindow.label
                    val finalTitle = titleText.trim()
                    val catId = targetMemoCatId
                    val openNow = openAfterCreate
                    scope.launch {
                        val savedNote = withContext(Dispatchers.IO) {
                            // 1. 生成高清环形图 PNG 并存入备忘录图片目录
                            val bmp = renderBillDonutBitmap(
                                ledgerName = ledgerName,
                                periodLabel = periodLabel,
                                totalExpense = totalExpense,
                                stats = categoryStats,
                                surfaceArgb = surfaceArgb,
                                borderArgb = borderArgb,
                                titleArgb = titleArgb,
                                subArgb = subArgb,
                                primaryArgb = primaryArgb
                            )
                            val imgName = try {
                                memoRepo.saveChartPng(bmp)
                            } finally {
                                bmp.recycle()
                            }

                            // 2. 上方正文：仅包含支出总览与各大类花销占比数据
                            val topContent = buildString {
                                appendLine("账本：$ledgerName")
                                appendLine("时间：$periodLabel")
                                appendLine("总支出：${BillMoney.format(totalExpense)}（共 ${expenses.size} 笔）")
                                appendLine()
                                appendLine("支出花销占比：")
                                categoryStats.forEachIndexed { idx, st ->
                                    val pct = String.format(Locale.US, "%.1f%%", st.ratioOfTotal * 100f)
                                    appendLine("${idx + 1}. ${st.categoryName}：$pct · ${BillMoney.format(st.amountCents)}（${st.count} 笔）")
                                }
                            }.trimEnd()

                            // 3. 环形图下方正文：各大类的细化汇总与逐笔明细
                            val bottomDetails = buildString {
                                appendLine("各大类支出明细：")
                                categoryStats.forEach { st ->
                                    val pct = String.format(Locale.US, "%.1f%%", st.ratioOfTotal * 100f)
                                    appendLine()
                                    appendLine("【${st.categoryName}】$pct · ${BillMoney.format(st.amountCents)}（共 ${st.count} 笔）")
                                    if (st.subRemarks.isNotEmpty()) {
                                        val subSummary = st.subRemarks.joinToString(" · ") { sub ->
                                            val sp = String.format(Locale.US, "%.1f%%", sub.ratioOfCategory * 100f)
                                            "${sub.remark} $sp ${BillMoney.formatCompact(sub.amountCents)}"
                                        }
                                        appendLine("细化占比：$subSummary")
                                    }
                                    st.records.forEach { r ->
                                        val t = billDetailTimeFmt.get()?.format(Date(r.timestamp)).orEmpty()
                                        val desc = r.remark.ifBlank { "未填备注" }
                                        val ch = BillMoney.channelLabel(r.channel)
                                        appendLine("· $t  $desc（$ch）  -${BillMoney.format(r.amountCents)}")
                                    }
                                }
                            }.trimEnd()

                            val note = memoRepo.upsertMemo(
                                MemoNote(
                                    id = "",
                                    title = finalTitle,
                                    content = topContent,
                                    extraContent = bottomDetails,
                                    pinned = false,
                                    categoryId = catId,
                                    images = listOfNotNull(imgName),
                                    updatedAt = System.currentTimeMillis()
                                )
                            )
                            if (note == null && imgName != null) memoRepo.deleteImageFile(imgName)
                            note
                        }
                        generating = false
                        if (savedNote != null) onGenerated(savedNote, openNow)
                        else onSaveFailure("备忘录写入失败，请重试")
                    }
                }
            ) { Text(if (generating) "生成中..." else "一键生成") }
        },
        dismissButton = {
            TextButton(enabled = !generating, onClick = onDismiss) { Text("取消") }
        }
    )
}

/** 原生 Canvas 绘制高清大类支出环形图 PNG（1200×680，完美适配浅色/深色主题配色） */
private fun renderBillDonutBitmap(
    ledgerName: String,
    periodLabel: String,
    totalExpense: Long,
    stats: List<CategoryStat>,
    surfaceArgb: Int,
    borderArgb: Int,
    titleArgb: Int,
    subArgb: Int,
    primaryArgb: Int
): android.graphics.Bitmap {
    val w = 1200
    val h = 680
    val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)

    val bgPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = surfaceArgb
        style = android.graphics.Paint.Style.FILL
    }
    canvas.drawRoundRect(android.graphics.RectF(0f, 0f, w.toFloat(), h.toFloat()), 36f, 36f, bgPaint)

    val borderPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = borderArgb
        style = android.graphics.Paint.Style.STROKE
        strokeWidth = 3f
    }
    canvas.drawRoundRect(android.graphics.RectF(2f, 2f, w - 2f, h - 2f), 36f, 36f, borderPaint)

    // 顶部标题与时间段
    val headPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = titleArgb
        textSize = 36f
        isFakeBoldText = true
    }
    canvas.drawText("$ledgerName · 支出占比环形图", 48f, 76f, headPaint)

    val subPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = subArgb
        textSize = 26f
    }
    val periodW = subPaint.measureText(periodLabel)
    canvas.drawText(periodLabel, w - 48f - periodW, 74f, subPaint)

    // 左侧大号环形图
    val ringCx = 278f
    val ringCy = 382f
    val ringR = 186f
    val ringStroke = 72f
    val arcRect = android.graphics.RectF(ringCx - ringR, ringCy - ringR, ringCx + ringR, ringCy + ringR)
    val arcPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE
        strokeWidth = ringStroke
        strokeCap = android.graphics.Paint.Cap.BUTT
    }

    val rawSweeps = stats.map { (it.ratioOfTotal * 360f).coerceAtLeast(2f) }
    val totalSweep = rawSweeps.sum().coerceAtLeast(360f)
    val scale = 360f / totalSweep
    val gap = if (stats.size > 1) 1.8f else 0f
    var startAngle = -90f
    stats.forEachIndexed { idx, st ->
        val sweep = rawSweeps[idx] * scale
        arcPaint.color = st.color.toArgb()
        canvas.drawArc(arcRect, startAngle, (sweep - gap).coerceAtLeast(0.8f), false, arcPaint)
        startAngle += sweep
    }

    // 环心总金额
    val centerSub = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = subArgb
        textSize = 26f
        textAlign = android.graphics.Paint.Align.CENTER
    }
    val centerAmt = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = titleArgb
        textSize = 44f
        isFakeBoldText = true
        textAlign = android.graphics.Paint.Align.CENTER
    }
    val centerPri = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = primaryArgb
        textSize = 24f
        textAlign = android.graphics.Paint.Align.CENTER
    }
    canvas.drawText("总支出", ringCx, ringCy - 36f, centerSub)
    canvas.drawText(BillMoney.formatCompact(totalExpense), ringCx, ringCy + 18f, centerAmt)
    canvas.drawText("共 ${stats.size} 大类", ringCx, ringCy + 58f, centerPri)

    // 右侧图例：颜色圆点 + 名称 + 占比 % + 具体金额 ¥（最多展示前 8 项，超出合并显示）
    val legLeft = 560f
    val legRight = w - 48f
    val shown = if (stats.size <= 8) stats else stats.take(7)
    val rest = if (stats.size > 8) stats.drop(7) else emptyList()
    val totalRows = shown.size + (if (rest.isNotEmpty()) 1 else 0)
    val rowStep = (460f / totalRows.coerceAtLeast(1)).coerceIn(48f, 68f)
    val startY = ringCy - ((totalRows - 1) * rowStep) / 2f

    val dotPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    val namePaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = titleArgb
        textSize = 30f
        isFakeBoldText = true
    }
    val valPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = subArgb
        textSize = 28f
        textAlign = android.graphics.Paint.Align.RIGHT
    }

    shown.forEachIndexed { idx, st ->
        val y = startY + idx * rowStep
        dotPaint.color = st.color.toArgb()
        canvas.drawCircle(legLeft + 12f, y - 10f, 12f, dotPaint)
        canvas.drawText(st.categoryName, legLeft + 40f, y, namePaint)
        val pct = String.format(Locale.US, "%.1f%%", st.ratioOfTotal * 100f)
        canvas.drawText("$pct   ${BillMoney.format(st.amountCents)}", legRight, y, valPaint)
    }

    if (rest.isNotEmpty()) {
        val y = startY + shown.size * rowStep
        val restSum = rest.sumOf { it.amountCents }
        val restPct = if (totalExpense > 0L) String.format(Locale.US, "%.1f%%", restSum * 100f / totalExpense.toFloat()) else "0.0%"
        dotPaint.color = subArgb
        canvas.drawCircle(legLeft + 12f, y - 10f, 12f, dotPaint)
        canvas.drawText("其余 ${rest.size} 类", legLeft + 40f, y, namePaint)
        canvas.drawText("$restPct   ${BillMoney.format(restSum)}", legRight, y, valPaint)
    }

    return bmp
}
