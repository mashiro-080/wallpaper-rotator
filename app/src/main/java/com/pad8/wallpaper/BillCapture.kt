package com.pad8.wallpaper

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.runtime.key
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 微信 / 支付宝支出文案解析器（仅解析支出，自动过滤收款/红包/退款与内部资金划转） */
object BillTextParser {

    const val PKG_WECHAT = "com.tencent.mm"
    const val PKG_ALIPAY = "com.eg.android.AlipayGphone"

    data class ParsedExpense(
        val channel: String,
        val amountCents: Long,
        val merchant: String
    )

    // 排除收款/红包/退款与“自己转自己”的理财/还款通知（注意不排除宽泛的“提醒”，避免误杀微信/支付宝“交易提醒”）
    private val ignoreKeywords = listOf(
        "收款", "到账", "收到", "入账", "退款", "退回", "红包", "转入余额", "转入零钱",
        "余额宝", "零钱通", "理财通", "基金", "信用卡还款", "花呗还款", "提现", "充值成功",
        "验证", "验证码", "登录", "账单已出", "待付款", "即将到期", "还款提醒", "到期提醒", "缴费提醒"
    )

    // 支出正向关键词
    private val expenseKeywords = listOf(
        "已支付", "支付成功", "付款成功", "支出", "消费", "扣款", "付款", "向", "交易成功", "微信支付凭证"
    )

    private val amountPatterns = listOf(
        Regex("[¥￥]\\s*([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)"),
        Regex("(?:支出|已支付|支付|付款|消费|扣款|金额)[：:为]?\\s*([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)\\s*元?"),
        Regex("([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)\\s*元")
    )

    private val merchantPatterns = listOf(
        Regex("向\\s*([^，,。\\s¥￥0-9][^，,。¥￥]{1,26}?)\\s*(?:付款|支付|转账)"),
        Regex("(?:商户|收款方|商家)[：:]\\s*([^，,。\\n]{1,30})"),
        Regex("在\\s*([^，,。\\s]{1,26}?)\\s*(?:消费|支付|付款)")
    )

    fun parseNotification(pkg: String, title: String, text: String): ParsedExpense? {
        val channel = when (pkg) {
            PKG_WECHAT -> BillRecord.CHANNEL_WECHAT
            PKG_ALIPAY -> BillRecord.CHANNEL_ALIPAY
            else -> return null
        }
        val combined = "$title $text".trim()
        if (combined.isEmpty()) return null

        // 微信只处理与支付相关的通知（避免普通聊天消息里带“¥20”误触发！）
        if (channel == BillRecord.CHANNEL_WECHAT) {
            val isWeChatPay = title.contains("微信支付") || text.contains("微信支付") ||
                text.contains("支付凭证") || text.contains("已支付") || text.contains("付款成功")
            if (!isWeChatPay) return null
        }

        if (ignoreKeywords.any { combined.contains(it) }) return null
        if (expenseKeywords.none { combined.contains(it) }) return null

        val cents = extractAmountCents(combined) ?: return null
        val merchant = extractMerchant(title, text)
        return ParsedExpense(channel = channel, amountCents = cents, merchant = merchant)
    }

    fun extractAmountCents(text: String): Long? {
        for (p in amountPatterns) {
            val m = p.find(text) ?: continue
            val raw = m.groupValues.getOrNull(1) ?: continue
            val cents = BillMoney.parseToCents(raw)
            if (cents != null) return cents
        }
        return null
    }

    fun extractMerchant(title: String, text: String): String {
        val combined = "$title $text"
        for (p in merchantPatterns) {
            val m = p.find(combined) ?: continue
            val cand = MerchantCleaner.clean(m.groupValues.getOrNull(1))
            if (cand.isNotEmpty() && !cand.contains("微信支付") && !cand.contains("支付宝")) {
                return cand
            }
        }
        // 若标题不是泛称，则尝试清洗标题
        val cleanTitle = MerchantCleaner.clean(title)
        if (cleanTitle.isNotEmpty() &&
            !cleanTitle.contains("微信") &&
            !cleanTitle.contains("支付宝") &&
            !cleanTitle.contains("支付助手") &&
            !cleanTitle.contains("交易提醒")
        ) {
            return cleanTitle
        }
        return ""
    }
}

/** 权限检测与快捷跳转辅助（适配小米澎湃 OS） */
object BillPermissionHelper {

    fun isNotificationListenerEnabled(ctx: Context): Boolean {
        val flat = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners") ?: return false
        val target = ComponentName(ctx, BillNotificationListener::class.java).flattenToString()
        val shortTarget = "${ctx.packageName}/${BillNotificationListener::class.java.name}"
        return flat.contains(target) || flat.contains(shortTarget) || flat.contains(ctx.packageName)
    }

    fun canDrawOverlays(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) Settings.canDrawOverlays(ctx) else true

    fun isAccessibilityEnabled(ctx: Context): Boolean {
        val enabled = Settings.Secure.getInt(ctx.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0)
        if (enabled != 1) return false
        val services = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?: return false
        return services.contains("${ctx.packageName}/${BillAccessibilityService::class.java.name}") ||
            services.contains("${ctx.packageName}/.BillAccessibilityService")
    }

    fun openNotificationListenerSettings(ctx: Context) {
        runCatching {
            ctx.startActivity(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    fun openOverlaySettings(ctx: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            runCatching {
                ctx.startActivity(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }

    fun openAccessibilitySettings(ctx: Context) {
        runCatching {
            ctx.startActivity(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    /** 打开小米应用权限页（方便勾选「后台弹出界面」） */
    fun openMiuiPermissionEditor(ctx: Context) {
        val miui = Intent("miui.intent.action.APP_PERM_EDITOR").apply {
            putExtra("extra_pkgname", ctx.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { ctx.startActivity(miui) }.isFailure) {
            PowerHelper.openAppDetails(ctx)
        }
    }
}

/** 捕获分发器：模式 A 优先直接拉起独立确认浮窗，未授悬浮窗或被系统拦截时自动降级为高优先级顶部通知 */
object BillCaptureDispatcher {

    private const val CHANNEL_ID = "bizhi_bill_capture"
    const val EXTRA_CHANNEL = "bill_channel"
    const val EXTRA_AMOUNT_CENTS = "bill_amount_cents"
    const val EXTRA_MERCHANT = "bill_merchant"
    const val EXTRA_IS_SIM = "bill_is_sim"

    fun buildConfirmIntent(
        ctx: Context,
        channel: String,
        amountCents: Long,
        merchant: String,
        isSim: Boolean = false
    ): Intent = Intent(ctx, BillQuickConfirmActivity::class.java)
        .putExtra(EXTRA_CHANNEL, channel)
        .putExtra(EXTRA_AMOUNT_CENTS, amountCents)
        .putExtra(EXTRA_MERCHANT, merchant)
        .putExtra(EXTRA_IS_SIM, isSim)
        .addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TASK or
                Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
        )

    fun dispatch(
        ctx: Context,
        source: String,
        channel: String,
        amountCents: Long,
        merchant: String,
        rawText: String,
        forcePopup: Boolean = false
    ) {
        val app = ctx.applicationContext
        val repo = BillRepo.get(app)
        if (!forcePopup && !BillDeduplicator.shouldAccept(channel, amountCents)) {
            repo.appendCaptureLog(
                BillCaptureLogEntry(
                    System.currentTimeMillis(), source, channel, rawText.take(120),
                    amountCents, merchant, "10秒内重复，已防重跳过"
                )
            )
            return
        }

        val intent = buildConfirmIntent(app, channel, amountCents, merchant, isSim = forcePopup)
        var launched = false
        if (forcePopup || BillPermissionHelper.canDrawOverlays(app)) {
            launched = runCatching {
                app.startActivity(intent)
                true
            }.getOrDefault(false)
        }

        if (launched) {
            repo.appendCaptureLog(
                BillCaptureLogEntry(
                    System.currentTimeMillis(), source, channel, rawText.take(120),
                    amountCents, merchant, "已弹出模式A确认浮窗"
                )
            )
        } else {
            postFallbackNotification(app, channel, amountCents, merchant, intent)
            repo.appendCaptureLog(
                BillCaptureLogEntry(
                    System.currentTimeMillis(), source, channel, rawText.take(120),
                    amountCents, merchant, "未授悬浮窗/后台弹窗，已降级顶部通知"
                )
            )
        }
    }

    private fun postFallbackNotification(
        ctx: Context,
        channel: String,
        amountCents: Long,
        merchant: String,
        intent: Intent
    ) {
        try {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val ch = NotificationChannel(
                    CHANNEL_ID,
                    "自动记账确认",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "微信/支付宝支付后弹出记账确认"
                }
                nm.createNotificationChannel(ch)
            }
            val reqCode = ((System.currentTimeMillis() / 1000L) and 0x7FFF).toInt() + 41000
            val pi = PendingIntent.getActivity(
                ctx,
                reqCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(ctx, CHANNEL_ID)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(ctx)
            }
            val chLabel = BillMoney.channelLabel(channel)
            val body = buildString {
                append("$chLabel 支出 ${BillMoney.format(amountCents)}")
                if (merchant.isNotBlank()) append(" · $merchant")
                append("（点击确认分类与账本）")
            }
            val n = builder
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("记一笔 · 待确认支出")
                .setContentText(body)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()
            nm.notify(reqCode, n)
        } catch (t: Throwable) {
            AppLog.d(ctx, "bill", "发送降级通知失败", t)
        }
    }
}

/** 主力捕获服务：监听微信与支付宝支付通知 */
class BillNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        if (pkg != BillTextParser.PKG_WECHAT && pkg != BillTextParser.PKG_ALIPAY) return
        val app = applicationContext
        if (!BillPrefs(app).autoCaptureEnabled) return

        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val text = bigText.ifBlank { extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty() }
        val raw = "$title | $text".trim()

        val parsed = BillTextParser.parseNotification(pkg, title, text)
        if (parsed == null) {
            // 仅在包含金额数字或支付字样时记录跳过日志，避免普通微信聊天刷满日志
            if (raw.contains("支付") || raw.contains("付款") || raw.contains("支出") || raw.contains("¥") || raw.contains("￥")) {
                BillRepo.get(app).appendCaptureLog(
                    BillCaptureLogEntry(
                        System.currentTimeMillis(), "通知",
                        if (pkg == BillTextParser.PKG_WECHAT) BillRecord.CHANNEL_WECHAT else BillRecord.CHANNEL_ALIPAY,
                        raw.take(120), 0L, "", "已忽略（非支出/划转/不匹配）"
                    )
                )
            }
            return
        }

        BillCaptureDispatcher.dispatch(
            ctx = app,
            source = "通知",
            channel = parsed.channel,
            amountCents = parsed.amountCents,
            merchant = parsed.merchant,
            rawText = raw
        )
    }
}

/** 可选增强服务：无障碍读取微信/支付宝「支付成功」页面补全完整商户名与金额 */
class BillAccessibilityService : AccessibilityService() {

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg != BillTextParser.PKG_WECHAT && pkg != BillTextParser.PKG_ALIPAY) return
        val app = applicationContext
        val prefs = BillPrefs(app)
        if (!prefs.autoCaptureEnabled || !prefs.a11yEnabled) return

        val root = rootInActiveWindow ?: return
        try {
            val texts = ArrayList<String>(32)
            collectTexts(root, texts, 0)
            if (texts.isEmpty()) return
            val hasPaySuccess = texts.any {
                it.contains("支付成功") || it.contains("付款成功") || it.contains("交易成功")
            }
            if (!hasPaySuccess) return
            // 排除收款/退款页
            if (texts.any { it.contains("收款成功") || it.contains("退款成功") || it.contains("转入成功") || it.contains("还款成功") }) {
                return
            }

            val joined = texts.joinToString(" ")
            val cents = BillTextParser.extractAmountCents(joined) ?: return
            // 从页面节点里挑选最像商户名的短文本（过滤支付结果页固定 UI 噪声词）
            val uiNoise = setOf(
                "微信", "支付宝", "微信支付", "付款方式", "支付方式", "支付详情",
                "订单信息", "商品", "交易单号", "全部", "查看账单", "收款方备注", "账单详情"
            )
            val merchant = texts.firstOrNull { line ->
                line.length in 2..28 &&
                    line !in uiNoise &&
                    !line.contains("支付成功") &&
                    !line.contains("付款成功") &&
                    !line.contains("交易成功") &&
                    !line.contains("付款方式") &&
                    !line.contains("支付方式") &&
                    !line.contains("完成") &&
                    !line.contains("零钱") &&
                    !line.contains("银行") &&
                    !line.contains("优惠") &&
                    !line.contains("¥") &&
                    !line.contains("￥") &&
                    !line.all { ch -> ch.isDigit() || ch == '.' || ch == ':' || ch == '-' || ch == ' ' }
            }?.let { MerchantCleaner.clean(it) }.orEmpty()

            val channel = if (pkg == BillTextParser.PKG_WECHAT) BillRecord.CHANNEL_WECHAT else BillRecord.CHANNEL_ALIPAY
            BillCaptureDispatcher.dispatch(
                ctx = app,
                source = "无障碍",
                channel = channel,
                amountCents = cents,
                merchant = merchant,
                rawText = joined.take(120)
            )
        } finally {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                @Suppress("DEPRECATION")
                runCatching { root.recycle() }
            }
        }
    }

    private fun collectTexts(node: AccessibilityNodeInfo?, out: MutableList<String>, depth: Int) {
        if (node == null || depth > 14 || out.size >= 40) return
        node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { out.add(it) }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            try {
                collectTexts(child, out, depth + 1)
            } finally {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    @Suppress("DEPRECATION")
                    runCatching { child.recycle() }
                }
            }
        }
    }

    override fun onInterrupt() {}
}

/**
 * 模式 A 独立悬浮确认卡片（版本 1 · 极速单屏抽屉）：
 * - 独立空任务栈，不拉起主 App、不进后台最近任务；
 * - 完全遵循 BiZhiTheme 主题色与深浅模式；
 * - 默认 8 秒倒计时自动按预选分类入账（用户一旦操作即暂停倒计时）；
 * - 按使用频率排序大类（前 7 高频 + 末格「+ 自填」原地展开自定义窗口与存为预设开关）；
 * - 细化备注框预填清洗后商户名 + 该大类历史最高频 5 个备注快捷胶囊；
 * - 支持单选/多选账本，按设置决定每次是否自动复位回固定默认账本。
 */
class BillQuickConfirmActivity : ComponentActivity() {
    private data class ConfirmPayload(
        val requestId: Long,
        val channel: String,
        val amountCents: Long,
        val merchant: String,
        val isSim: Boolean
    )

    private var seq = 0L
    private val payloadState = mutableStateOf<ConfirmPayload?>(null)

    private fun parsePayload(src: Intent?): ConfirmPayload {
        seq += 1L
        return ConfirmPayload(
            requestId = seq,
            channel = src?.getStringExtra(BillCaptureDispatcher.EXTRA_CHANNEL) ?: BillRecord.CHANNEL_WECHAT,
            amountCents = src?.getLongExtra(BillCaptureDispatcher.EXTRA_AMOUNT_CENTS, 2850L) ?: 2850L,
            merchant = src?.getStringExtra(BillCaptureDispatcher.EXTRA_MERCHANT).orEmpty(),
            isSim = src?.getBooleanExtra(BillCaptureDispatcher.EXTRA_IS_SIM, false) ?: false
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeHolder.load(applicationContext)
        payloadState.value = parsePayload(intent)

        setContent {
            BiZhiTheme(ThemeHolder.accentKey, ThemeHolder.appearance) {
                val p = payloadState.value
                if (p != null) {
                    key(p.requestId) {
                        BillQuickConfirmContent(
                            channel = p.channel,
                            initialAmountCents = p.amountCents,
                            rawMerchant = p.merchant,
                            isSim = p.isSim,
                            onDone = { finishAndRemoveTask() }
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        ThemeHolder.load(applicationContext)
        payloadState.value = parsePayload(intent)
    }
}

@Composable
private fun BillQuickConfirmContent(
    channel: String,
    initialAmountCents: Long,
    rawMerchant: String,
    isSim: Boolean,
    onDone: () -> Unit
) {
    BackHandler { onDone() }
    val ctx = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val repo = remember { BillRepo.get(ctx) }
    val prefs = remember { BillPrefs(ctx) }
    val scope = rememberCoroutineScope()

    val cleanedMerchant = remember(rawMerchant) { MerchantCleaner.clean(rawMerchant) }
    val ledgers = remember { repo.loadLedgers() }
    val allCats = remember { repo.sortedCategories(isIncome = false, sortByFreq = prefs.sortByFrequency) }
    val recalledCat = remember(cleanedMerchant) { repo.recallCategoryForMerchant(cleanedMerchant) }

    val initialSelectedCat = remember(recalledCat, allCats) {
        recalledCat ?: allCats.firstOrNull()?.name ?: "餐饮"
    }

    var amountText by remember {
        mutableStateOf(String.format(java.util.Locale.US, "%.2f", initialAmountCents / 100.0))
    }
    var selectedCat by remember { mutableStateOf(initialSelectedCat) }
    var remark by remember { mutableStateOf(cleanedMerchant) }
    var customMode by remember { mutableStateOf(false) }
    var customCatInput by remember { mutableStateOf("") }
    var saveAsPreset by remember { mutableStateOf(prefs.defaultSaveCustomPreset) }
    var rememberMerchant by remember { mutableStateOf(true) }
    var showAllCats by remember { mutableStateOf(false) }

    // 根据「复位默认账本」开关初始化勾选的账本
    val initialLedgerSet = remember {
        val validIds = ledgers.map { it.id }.toSet()
        if (prefs.resetLedgerAfterConfirm) {
            val def = prefs.defaultLedgerId.takeIf { it in validIds } ?: ledgers.first().id
            setOf(def)
        } else {
            prefs.lastSelectedLedgerIds.filter { it in validIds }.toSet().ifEmpty { setOf(ledgers.first().id) }
        }
    }
    var selectedLedgers by remember { mutableStateOf(initialLedgerSet) }

    val totalSeconds = remember { prefs.autoConfirmSeconds }
    var remainSec by remember { mutableStateOf(totalSeconds) }
    var paused by remember { mutableStateOf(totalSeconds <= 0) }
    var submitted by remember { mutableStateOf(false) }

    val topRemarks = remember(selectedCat) {
        repo.topRemarksForCategory(selectedCat, limit = 5)
    }

    fun confirmAndSave() {
        if (submitted) return
        val cents = BillMoney.parseToCents(amountText) ?: initialAmountCents
        val finalCat = if (customMode) {
            customCatInput.trim().ifEmpty { selectedCat }
        } else {
            selectedCat
        }
        submitted = true
        scope.launch {
            withContext(Dispatchers.IO) {
                if (!prefs.resetLedgerAfterConfirm) {
                    prefs.lastSelectedLedgerIds = selectedLedgers
                }
                repo.addRecordsToLedgers(
                    ledgerIds = selectedLedgers,
                    type = BillRecord.TYPE_EXPENSE,
                    amountCents = cents,
                    categoryName = finalCat,
                    remark = remark.trim(),
                    merchant = cleanedMerchant,
                    channel = channel,
                    saveCustomAsPreset = customMode && saveAsPreset && customCatInput.isNotBlank(),
                    rememberMerchant = rememberMerchant
                )
            }
            onDone()
        }
    }

    // 倒计时自动兜底（点击任何输入项或自填模式时立即暂停）
    LaunchedEffect(paused, totalSeconds) {
        if (paused || totalSeconds <= 0) return@LaunchedEffect
        while (remainSec > 0 && !paused && !submitted) {
            delay(1000L)
            if (!paused && !submitted) {
                remainSec -= 1
            }
        }
        if (remainSec <= 0 && !paused && !submitted) {
            confirmAndSave()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.42f))
            .navigationBarsPadding()
            .imePadding()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                // 点击空白不丢账：若未暂停则直接暂停，避免误触退出
                paused = true
            },
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp, bottomStart = 22.dp, bottomEnd = 22.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp,
            modifier = Modifier
                .padding(horizontal = 10.dp, vertical = 10.dp)
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {}
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // 顶部倒计时进度条
                if (totalSeconds > 0 && !paused) {
                    LinearProgressIndicator(
                        progress = { (remainSec.toFloat() / totalSeconds.toFloat()).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                }

                // 顶部标签行：支付渠道 + 商户记忆提示 + 倒计时状态
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val isWechat = channel == BillRecord.CHANNEL_WECHAT
                    Surface(
                        color = if (isWechat) Color(0xFFE6F9EE) else Color(0xFFE8F2FF),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = if (isWechat) "微信支付" else "支付宝",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isWechat) Color(0xFF07C160) else Color(0xFF1677FF),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                        )
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = when {
                                isSim -> "模拟测试 · $selectedCat"
                                recalledCat != null -> "记忆预选：$recalledCat"
                                else -> "高频预选：$selectedCat"
                            },
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = when {
                            totalSeconds <= 0 -> "手动确认"
                            paused -> "已暂停自动记入"
                            else -> "${remainSec}s 后自动记入"
                        },
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                // 金额 + 商户展示与修改
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "- ¥",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        OutlinedTextField(
                            value = amountText,
                            onValueChange = {
                                paused = true
                                amountText = it
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.width(126.dp),
                            textStyle = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = cleanedMerchant.ifBlank { "未识别到商户名" },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "确认后自动按习惯记账",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (!customMode) {
                    // 步骤 1：按使用频率自动排序的大分类（前 7 高频 + 末格「+ 自填」）
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (prefs.sortByFrequency) "支付种类（按使用频率排前）" else "支付种类",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        if (allCats.size > 7) {
                            Text(
                                text = if (showAllCats) "收起" else "展开全部(${allCats.size})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        paused = true
                                        showAllCats = !showAllCats
                                    }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }

                    val shownCats = if (showAllCats) allCats else allCats.take(7)
                    val tiles = shownCats.map { it.name to it.useCount } + ("+ 自填" to -1)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        tiles.chunked(4).forEach { rowTiles ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowTiles.forEach { (name, count) ->
                                    val isAdd = count == -1
                                    val isSel = !isAdd && selectedCat == name
                                    Surface(
                                        color = when {
                                            isSel -> MaterialTheme.colorScheme.primaryContainer
                                            isAdd -> MaterialTheme.colorScheme.surfaceContainerLowest
                                            else -> MaterialTheme.colorScheme.surfaceContainerHigh
                                        },
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(54.dp)
                                            .then(
                                                if (isSel || isAdd) Modifier.border(
                                                    width = if (isSel) 1.6.dp else 1.dp,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    shape = RoundedCornerShape(14.dp)
                                                ) else Modifier
                                            )
                                            .clip(RoundedCornerShape(14.dp))
                                            .clickable {
                                                paused = true
                                                if (isAdd) {
                                                    customMode = true
                                                } else {
                                                    selectedCat = name
                                                }
                                            }
                                    ) {
                                        Column(
                                            modifier = Modifier.fillMaxSize(),
                                            verticalArrangement = Arrangement.Center,
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            Text(
                                                text = name,
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = if (isSel || isAdd) FontWeight.SemiBold else FontWeight.Normal,
                                                color = if (isSel || isAdd) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = if (isAdd) "新种类" else "${count}次",
                                                fontSize = 10.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                                repeat(4 - rowTiles.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                } else {
                    // 步骤 2：点「+ 自填」原地展开自定义输入窗口 + 存为预设开关
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.4.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(16.dp))
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "输入自定义支付种类",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = { customMode = false }) {
                                    Text("返回大类")
                                }
                            }
                            OutlinedTextField(
                                value = customCatInput,
                                onValueChange = {
                                    paused = true
                                    customCatInput = it
                                },
                                singleLine = true,
                                label = { Text("例如：宠物用品 / 健身 / 咖啡") },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { saveAsPreset = !saveAsPreset }
                            ) {
                                Checkbox(checked = saveAsPreset, onCheckedChange = { saveAsPreset = it })
                                Column {
                                    Text("存为常用预览种类（同步到设置）", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                    Text(
                                        if (saveAsPreset) "会加入预设种类库并参与使用频率排序" else "仅本笔使用，不增加预设项",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                // 细化备注框 + 该大类历史最高频 5 个备注快捷胶囊
                OutlinedTextField(
                    value = remark,
                    onValueChange = {
                        paused = true
                        remark = it
                    },
                    singleLine = true,
                    label = { Text("细化备注（用于大类下细分统计）") },
                    modifier = Modifier.fillMaxWidth()
                )
                if (topRemarks.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        topRemarks.forEach { hint ->
                            val sel = remark.trim() == hint
                            Surface(
                                color = if (sel) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        paused = true
                                        remark = hint
                                    }
                            ) {
                                Text(
                                    text = hint,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (sel) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }

                // 商户记忆勾选（仅当识别到商户名时显示）
                if (cleanedMerchant.isNotEmpty()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                paused = true
                                rememberMerchant = !rememberMerchant
                            }
                    ) {
                        Checkbox(checked = rememberMerchant, onCheckedChange = {
                            paused = true
                            rememberMerchant = it
                        })
                        Text(
                            text = "记住「$cleanedMerchant」，下次自动预选该分类",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // 多账本选择（单选/多选，每本独立存副本）
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "归属账本（可多选，每本独立存副本）",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ledgers.forEach { ledger ->
                            val sel = ledger.id in selectedLedgers
                            Surface(
                                color = if (sel) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .then(
                                        if (sel) Modifier.border(
                                            1.3.dp,
                                            MaterialTheme.colorScheme.primary,
                                            RoundedCornerShape(14.dp)
                                        ) else Modifier
                                    )
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable {
                                        paused = true
                                        selectedLedgers = if (sel) {
                                            if (selectedLedgers.size > 1) selectedLedgers - ledger.id else selectedLedgers
                                        } else {
                                            selectedLedgers + ledger.id
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (sel) {
                                        androidx.compose.material3.Icon(
                                            imageVector = Icons.Filled.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                    Text(
                                        text = ledger.name,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (sel) MaterialTheme.colorScheme.onPrimaryContainer
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                // 底部按钮：忽略 / 确认记账
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            submitted = true
                            onDone()
                        },
                        modifier = Modifier.weight(0.36f)
                    ) {
                        Text("忽略")
                    }
                    Button(
                        onClick = { confirmAndSave() },
                        enabled = !submitted && (!customMode || customCatInput.isNotBlank()),
                        modifier = Modifier.weight(0.64f)
                    ) {
                        Text(if (customMode) "使用并记账" else "确认记账")
                    }
                }
            }
        }
    }
}
