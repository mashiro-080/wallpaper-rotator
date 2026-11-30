package com.pad8.wallpaper

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.text.TextUtils
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.TextView
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicReference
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

/** 微信 / 支付宝 / 可选短信与银行卡支出文案解析器（全面支持免密/自动扣费/折叠通知） */
object BillTextParser {

    const val PKG_WECHAT = "com.tencent.mm"
    const val PKG_ALIPAY = "com.eg.android.AlipayGphone"

    private val bankSmsPackages = setOf(
        "com.android.mms",
        "com.miui.mms",
        "com.google.android.apps.messaging",
        "com.unionpay",
        "com.mipay.wallet",
        "com.xiaomi.wallet",
        "com.icbc",
        "com.chinamworld.main",
        "com.cmbchina.pb",
        "com.abchina.ebank",
        "com.bankcomm.Bankcomm",
        "com.chinamworld.bocmbci",
        "com.pingan.paces.ccms",
        "com.psbc.mbank",
        "com.cebbank.mobile.cemb",
        "com.cib.cibmb",
        "com.ecitic.bank.mobile",
        "com.spdbccc.app",
        "com.hxb.mobile.client"
    )

    data class ParsedExpense(
        val channel: String,
        val amountCents: Long,
        val merchant: String,
        val sourceTag: String
    )

    fun resolveChannel(pkg: String, prefs: BillPrefs): String? {
        if (pkg == PKG_WECHAT) return if (prefs.listenWechat) BillRecord.CHANNEL_WECHAT else null
        if (pkg == PKG_ALIPAY) return if (prefs.listenAlipay) BillRecord.CHANNEL_ALIPAY else null
        if (!prefs.listenBankSms) return null
        val lower = pkg.lowercase()
        val matched = pkg in bankSmsPackages ||
            lower.contains("mms") || lower.contains("sms") ||
            lower.contains("unionpay") || lower.contains("mipay") ||
            (lower.contains("bank") && !lower.contains("wallpaper"))
        return if (matched) BillRecord.CHANNEL_BANK else null
    }

    // 排除收款/红包/退款、别人转给你、以及“自己转自己”的理财/还款通知（不排除宽泛的“提醒”，避免误杀交易提醒/扣费提醒）
    private val ignoreKeywords = listOf(
        "收款", "到账", "收到", "入账", "收入", "转入", "退款", "退回", "退还", "红包", "转入余额", "转入零钱",
        "向你转账", "待你确认", "请确认收款", "收到转账", "已收钱", "已收款", "收钱",
        "余额宝", "零钱通", "理财通", "基金", "信用卡还款", "花呗还款", "提现", "充值成功",
        "验证", "验证码", "动态码", "登录", "账单已出", "待付款", "即将到期", "还款提醒", "到期提醒", "缴费提醒",
        "余额查询", "扣费失败", "支付失败", "扣款失败", "余额不足"
    )

    // 支出正向关键词（全面覆盖普通付款 + 微信/支付宝转账 + 免密/自动扣费/续费 + 银行代扣）
    private val expenseKeywords = listOf(
        "已支付", "支付成功", "付款成功", "已转账", "转账成功", "转出", "转给", "转账给",
        "支出", "消费", "扣款", "扣费", "扣除", "代扣",
        "自动续费", "续费", "免密", "实付", "扣费凭证", "扣费成功", "消费金额", "已扣",
        "快捷支付", "付款", "向", "交易成功", "微信支付凭证", "支出人民币", "消费人民币"
    )

    private val bankStrictKeywords = listOf(
        "消费", "支出", "扣款", "扣费", "扣除", "代扣", "支付", "快捷支付", "自动续费", "实付",
        "转出", "转账", "消费人民币", "支出人民币"
    )

    private val amountPatterns = listOf(
        Regex("[¥￥]\\s*([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)"),
        Regex("(?:扣费金额|消费金额|交易金额|支出金额|实付金额|付款金额|转账金额|扣费|扣除|代扣|续费|实付|支出|已支付|支付|付款|消费|扣款|已转账|转账|转出|转给|金额|人民币|RMB)[：:为]?\\s*([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)\\s*元?"),
        Regex("([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)\\s*元")
    )

    private val merchantPatterns = listOf(
        Regex("(?:扣费项目|扣费服务|扣费商品|服务名称|商品名称|商户名称|商户|收款方|收款人|商家)[：:]\\s*([^，,。\\n]{1,30})"),
        Regex("待([^，,。\\s]{1,20}?)确认收款"),
        Regex("转给\\s*([^，,。\\s¥￥0-9]{1,20})"),
        Regex("向\\s*([^，,。\\s¥￥0-9][^，,。¥￥]{1,26}?)\\s*(?:付款|支付|转账|扣费)"),
        Regex("在\\s*([^，,。\\s]{1,26}?)\\s*(?:消费|支付|付款|扣费)"),
        Regex("([^，,。\\s¥￥0-9:：]{2,18}?(?:VIP|会员|自动续费|免密支付|云服务|出行))"),
        Regex("【([^】]{2,20})】")
    )

    fun parseNotification(
        pkg: String,
        title: String,
        text: String,
        lines: List<String> = emptyList(),
        subText: String = "",
        ticker: String = "",
        prefs: BillPrefs? = null
    ): ParsedExpense? {
        val channel = if (prefs != null) {
            resolveChannel(pkg, prefs) ?: return null
        } else {
            when (pkg) {
                PKG_WECHAT -> BillRecord.CHANNEL_WECHAT
                PKG_ALIPAY -> BillRecord.CHANNEL_ALIPAY
                else -> BillRecord.CHANNEL_BANK
            }
        }

        // 优先逐行扫描折叠通知（微信 InboxStyle 多条消息合并成“2条新消息”时，最新一条在 lines 末尾）
        if (lines.isNotEmpty()) {
            for (line in lines.asReversed()) {
                val res = parseSingleText(channel, title, line)
                if (res != null) return res
            }
        }
        // 主正文
        parseSingleText(channel, title, text)?.let { return it }
        // 副文本 / ticker 兜底
        if (subText.isNotBlank()) parseSingleText(channel, title, "$text $subText")?.let { return it }
        if (ticker.isNotBlank()) parseSingleText(channel, title, ticker)?.let { return it }
        return null
    }

    private fun parseSingleText(channel: String, title: String, body: String): ParsedExpense? {
        val combined = "$title $body".trim()
        if (combined.isEmpty()) return null

        // 微信通道：只处理与支付/转账/扣费/服务通知相关文案，避免普通好友聊天里提“¥20”误触发
        if (channel == BillRecord.CHANNEL_WECHAT) {
            val isWeChatPay = title.contains("微信支付") || body.contains("微信支付") ||
                title.contains("服务通知") || body.contains("服务通知") ||
                body.contains("支付凭证") || body.contains("扣费凭证") ||
                body.contains("自动扣费") || body.contains("免密") ||
                body.contains("自动续费") || body.contains("扣费成功") ||
                body.contains("已扣费") || body.contains("已支付") ||
                body.contains("付款成功") || body.contains("代扣") ||
                body.contains("已转账") || body.contains("转账成功") ||
                body.contains("已转出")
            if (!isWeChatPay) return null
        }

        if (ignoreKeywords.any { combined.contains(it) }) return null
        if (channel == BillRecord.CHANNEL_BANK) {
            if (bankStrictKeywords.none { combined.contains(it) }) return null
        } else {
            if (expenseKeywords.none { combined.contains(it) }) return null
        }

        val cents = extractAmountCents(combined) ?: return null
        val merchant = extractMerchant(title, body)
        val sourceTag = when {
            combined.contains("转账") || combined.contains("转出") || combined.contains("转给") -> "转账"
            combined.contains("自动续费") || combined.contains("自动扣费") || combined.contains("代扣") || combined.contains("扣费凭证") -> "自动扣费"
            combined.contains("免密") -> "免密支付"
            channel == BillRecord.CHANNEL_BANK -> "银行/短信"
            else -> "支付捕获"
        }
        return ParsedExpense(channel = channel, amountCents = cents, merchant = merchant, sourceTag = sourceTag)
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
            if (cand.isNotEmpty() && !cand.contains("微信支付") && !cand.contains("支付宝") && !cand.contains("服务通知")) {
                return cand
            }
        }
        val cleanTitle = MerchantCleaner.clean(title)
        if (cleanTitle.isNotEmpty() &&
            !cleanTitle.contains("微信") &&
            !cleanTitle.contains("支付宝") &&
            !cleanTitle.contains("服务通知") &&
            !cleanTitle.contains("支付助手") &&
            !cleanTitle.contains("交易提醒") &&
            !cleanTitle.contains("扣费") &&
            !cleanTitle.contains("短信") &&
            !cleanTitle.contains("信息")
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

/**
 * 系统级悬浮提示条（优先 TYPE_APPLICATION_OVERLAY，自动回退无障碍 TYPE_ACCESSIBILITY_OVERLAY）：
 * 专治小米澎湃 OS / Android 14+ 后台静默拦截 startActivity：
 * 只要授了悬浮窗或开启了无障碍即 100% 必弹；点「去记账」由用户主动触摸触发，系统 100% 放行打开完整分类抽屉。
 */
object BillOverlayBanner {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var currentView: View? = null
    private var currentWm: WindowManager? = null
    private var autoHideRunnable: Runnable? = null
    private var a11yServiceRef: WeakReference<AccessibilityService>? = null

    fun attachAccessibilityService(service: AccessibilityService?) {
        a11yServiceRef = if (service != null) WeakReference(service) else null
    }

    fun canShowOverlay(ctx: Context): Boolean =
        BillPermissionHelper.canDrawOverlays(ctx) || a11yServiceRef?.get() != null

    fun dismiss() {
        mainHandler.post {
            autoHideRunnable?.let { mainHandler.removeCallbacks(it) }
            autoHideRunnable = null
            val v = currentView
            val wm = currentWm
            currentView = null
            currentWm = null
            if (v != null && wm != null) {
                runCatching { wm.removeViewImmediate(v) }
            }
        }
    }

    fun show(ctx: Context, pending: PendingBill, confirmIntent: Intent) {
        val app = ctx.applicationContext
        val a11ySvc = a11yServiceRef?.get()
        val hasAppOverlay = BillPermissionHelper.canDrawOverlays(app)
        if (!hasAppOverlay && a11ySvc == null) return

        mainHandler.post {
            dismissSync()
            // 优先使用 TYPE_APPLICATION_OVERLAY，若挂载失败或未授悬浮窗则无缝降级为无障碍专属 TYPE_ACCESSIBILITY_OVERLAY
            val primaryType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }
            val shown = (hasAppOverlay && tryAttachOverlay(app, app, primaryType, pending, confirmIntent)) ||
                (a11ySvc != null && tryAttachOverlay(app, a11ySvc, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, pending, confirmIntent))
            if (!shown) {
                AppLog.d(app, "bill_overlay", "悬浮提示条挂载失败（hasAppOverlay=$hasAppOverlay, hasA11y=${a11ySvc != null}）")
            }
        }
    }

    private fun tryAttachOverlay(
        app: Context,
        hostCtx: Context,
        winType: Int,
        pending: PendingBill,
        confirmIntent: Intent
    ): Boolean {
        return try {
            val wm = hostCtx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return false
            val density = app.resources.displayMetrics.density
            fun dp(v: Int): Int = (v * density + 0.5f).toInt()

            val root = LinearLayout(hostCtx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(12), dp(16), dp(12))
                background = GradientDrawable().apply {
                    setColor(0xFFFCFAFF.toInt())
                    cornerRadius = dp(20).toFloat()
                    setStroke(dp(1), 0xFFB89FEB.toInt())
                }
                elevation = dp(8).toFloat()
            }

            // 顶行：渠道标签 + 暂存提示
            val topRow = LinearLayout(hostCtx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val chBgColor = when (pending.channel) {
                BillRecord.CHANNEL_WECHAT -> 0xFFE6F9EE.toInt()
                BillRecord.CHANNEL_ALIPAY -> 0xFFE8F2FF.toInt()
                else -> 0xFFFFF1E6.toInt()
            }
            val chFgColor = when (pending.channel) {
                BillRecord.CHANNEL_WECHAT -> 0xFF07C160.toInt()
                BillRecord.CHANNEL_ALIPAY -> 0xFF1677FF.toInt()
                else -> 0xFFE07B24.toInt()
            }
            val badge = TextView(hostCtx).apply {
                text = "${BillMoney.channelLabel(pending.channel)} · ${pending.sourceTag}"
                setTextColor(chFgColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTypeface(null, Typeface.BOLD)
                setPadding(dp(8), dp(3), dp(8), dp(3))
                background = GradientDrawable().apply {
                    setColor(chBgColor)
                    cornerRadius = dp(10).toFloat()
                }
            }
            val subHint = TextView(hostCtx).apply {
                text = "  已暂存至记账主界面"
                setTextColor(0xFF666078.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            }
            topRow.addView(badge)
            topRow.addView(subHint)
            root.addView(topRow)

            // 底行：商户 + 金额 + 稍后记 / 去记账
            val botRow = LinearLayout(hostCtx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8), 0, 0)
            }
            val titleTv = TextView(hostCtx).apply {
                val m = pending.merchant.ifBlank { "待确认支出" }
                text = "$m  -${BillMoney.format(pending.amountCents)}"
                setTextColor(0xFF1E1B29.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
                setTypeface(null, Typeface.BOLD)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val laterBtn = TextView(hostCtx).apply {
                text = "稍后记"
                setTextColor(0xFF666078.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(dp(12), dp(6), dp(12), dp(6))
                background = GradientDrawable().apply {
                    setColor(0xFFECE6F6.toInt())
                    cornerRadius = dp(14).toFloat()
                }
                setOnClickListener { dismiss() }
            }
            val spacer = View(hostCtx).apply {
                layoutParams = LinearLayout.LayoutParams(dp(8), dp(1))
            }
            val goBtn = TextView(hostCtx).apply {
                text = "去记账"
                setTextColor(0xFFFFFFFF.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTypeface(null, Typeface.BOLD)
                setPadding(dp(14), dp(6), dp(14), dp(6))
                background = GradientDrawable().apply {
                    setColor(0xFF6D4CC4.toInt())
                    cornerRadius = dp(14).toFloat()
                }
                setOnClickListener {
                    dismiss()
                    runCatching { app.startActivity(confirmIntent) }
                }
            }
            botRow.addView(titleTv)
            botRow.addView(laterBtn)
            botRow.addView(spacer)
            botRow.addView(goBtn)
            root.addView(botRow)

            val maxW = (app.resources.displayMetrics.widthPixels - dp(24)).coerceAtMost(dp(460))
            val lp = WindowManager.LayoutParams(
                maxW,
                WindowManager.LayoutParams.WRAP_CONTENT,
                winType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = dp(48)
            }
            wm.addView(root, lp)
            currentView = root
            currentWm = wm

            val hide = Runnable { dismissSync() }
            autoHideRunnable = hide
            mainHandler.postDelayed(hide, 8_000L)
            true
        } catch (t: Throwable) {
            AppLog.d(app, "bill_overlay", "悬浮条挂载异常(winType=$winType)", t)
            false
        }
    }

    private fun dismissSync() {
        autoHideRunnable?.let { mainHandler.removeCallbacks(it) }
        autoHideRunnable = null
        val v = currentView
        val wm = currentWm
        currentView = null
        currentWm = null
        if (v != null && wm != null) {
            runCatching { wm.removeViewImmediate(v) }
        }
    }
}

/** 捕获分发器：捕获瞬间先原子暂存，主线程错峰拉起模式 A 抽屉，支持防覆盖自动重拉 + 系统级悬浮条/通知兜底 */
object BillCaptureDispatcher {

    private const val CHANNEL_ID = "bizhi_bill_capture"
    private const val NOTIF_SETTLE_DELAY_MS = 550L
    private const val A11Y_SETTLE_DELAY_MS = 220L
    private const val OCR_SETTLE_DELAY_MS = 150L
    private const val FALLBACK_WATCHDOG_MS = 950L
    private const val BURY_RETRY_DELAY_MS = 450L

    const val EXTRA_PENDING_ID = "bill_pending_id"
    const val EXTRA_CHANNEL = "bill_channel"
    const val EXTRA_AMOUNT_CENTS = "bill_amount_cents"
    const val EXTRA_MERCHANT = "bill_merchant"
    const val EXTRA_TIMESTAMP = "bill_timestamp"
    const val EXTRA_SOURCE_TAG = "bill_source_tag"
    const val EXTRA_IS_SIM = "bill_is_sim"

    private data class ActiveDispatch(
        val pending: PendingBill,
        val intent: Intent,
        val source: String,
        val rawText: String,
        val forcePopup: Boolean,
        var retryCount: Int = 0
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val shownPendingId = AtomicReference<String?>(null)
    private var activeDispatch: ActiveDispatch? = null
    private var pendingLaunchRunnable: Runnable? = null
    private var pendingFallbackRunnable: Runnable? = null

    /** 仅在确认卡片已稳定停留在前台（>=350ms）后调用，避免闪现 50ms 被支付结果页盖掉就误取消兜底 */
    fun markConfirmShown(pendingId: String?) {
        mainHandler.post {
            if (!pendingId.isNullOrEmpty()) {
                shownPendingId.set(pendingId)
            }
            if (activeDispatch?.pending?.id == pendingId) {
                pendingFallbackRunnable?.let { mainHandler.removeCallbacks(it) }
                pendingFallbackRunnable = null
            }
            BillOverlayBanner.dismiss()
        }
    }

    /**
     * 主扫支付专项自救：确认卡片弹出不足 1.8 秒即被微信/支付宝的支付结果页或商户小程序强行覆盖时触发。
     * 先等待 450ms 让对方页面完全站稳后自动重拉一次；若仍被覆盖或拦截，则立即弹出系统级悬浮提示条 + 通知。
     */
    fun onConfirmBuriedEarly(ctx: Context, pendingId: String?) {
        if (pendingId.isNullOrEmpty()) return
        val app = ctx.applicationContext
        mainHandler.post {
            val active = activeDispatch ?: return@post
            if (active.pending.id != pendingId || active.forcePopup) return@post

            pendingLaunchRunnable?.let { mainHandler.removeCallbacks(it) }
            pendingLaunchRunnable = null
            pendingFallbackRunnable?.let { mainHandler.removeCallbacks(it) }
            pendingFallbackRunnable = null

            val prefs = BillPrefs(app)
            if (active.retryCount < 1 && BillPermissionHelper.canDrawOverlays(app)) {
                active.retryCount += 1
                if (shownPendingId.get() == pendingId) {
                    shownPendingId.set(null)
                }
                BillRepo.get(app).appendCaptureLog(
                    BillCaptureLogEntry(
                        System.currentTimeMillis(),
                        active.source,
                        active.pending.channel,
                        active.rawText.take(120),
                        active.pending.amountCents,
                        active.pending.merchant,
                        "浮窗被支付结果页/小程序覆盖，0.45秒后自动重拉"
                    )
                )
                scheduleLaunchOnMain(app, active, prefs, BURY_RETRY_DELAY_MS, isRetry = true)
            } else {
                triggerOverlayAndNotificationFallback(
                    app = app,
                    active = active,
                    prefs = prefs,
                    logMsg = "浮窗二次拉起仍被覆盖，已弹系统悬浮条/通知并暂存主界面"
                )
            }
        }
    }

    fun buildConfirmIntent(
        ctx: Context,
        pendingId: String,
        channel: String,
        amountCents: Long,
        merchant: String,
        timestamp: Long = System.currentTimeMillis(),
        sourceTag: String = "自动捕获",
        isSim: Boolean = false
    ): Intent = Intent(ctx, BillQuickConfirmActivity::class.java)
        .putExtra(EXTRA_PENDING_ID, pendingId)
        .putExtra(EXTRA_CHANNEL, channel)
        .putExtra(EXTRA_AMOUNT_CENTS, amountCents)
        .putExtra(EXTRA_MERCHANT, merchant)
        .putExtra(EXTRA_TIMESTAMP, timestamp)
        .putExtra(EXTRA_SOURCE_TAG, sourceTag)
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
        sourceTag: String = "支付捕获",
        forcePopup: Boolean = false
    ) {
        val app = ctx.applicationContext
        val repo = BillRepo.get(app)
        val prefs = BillPrefs(app)
        if (!forcePopup && !BillDeduplicator.shouldAccept(channel, amountCents)) {
            repo.appendCaptureLog(
                BillCaptureLogEntry(
                    System.currentTimeMillis(), source, channel, rawText.take(120),
                    amountCents, merchant, "10秒内重复，已防重跳过"
                )
            )
            return
        }

        // 第 0 毫秒先写入「待确认支出」暂存池，确保任何拦截/关闭/超时都绝不丢账
        val now = System.currentTimeMillis()
        val pending = repo.addPendingBill(
            channel = channel,
            amountCents = amountCents,
            merchant = merchant,
            rawText = rawText,
            timestamp = now,
            sourceTag = sourceTag,
            allowDuplicate = forcePopup
        )

        val intent = buildConfirmIntent(
            ctx = app,
            pendingId = pending.id,
            channel = pending.channel,
            amountCents = pending.amountCents,
            merchant = pending.merchant,
            timestamp = pending.timestamp,
            sourceTag = pending.sourceTag,
            isSim = forcePopup
        )

        val active = ActiveDispatch(
            pending = pending,
            intent = intent,
            source = source,
            rawText = rawText,
            forcePopup = forcePopup
        )

        // 主扫付款时通知常先于微信关闭密码窗、跳转支付成功页/商户小程序 100~450ms 到达；
        // 在主线程错峰 550ms 后拉起，让微信先完成页面切换，避免确认抽屉被瞬间覆盖或被安全窗拦截
        val delayMs = when {
            forcePopup -> 0L
            source == "通知" -> NOTIF_SETTLE_DELAY_MS
            source == "无障碍" || source == "无障碍OCR" -> A11Y_SETTLE_DELAY_MS
            else -> OCR_SETTLE_DELAY_MS
        }

        mainHandler.post {
            pendingLaunchRunnable?.let { mainHandler.removeCallbacks(it) }
            pendingLaunchRunnable = null
            pendingFallbackRunnable?.let { mainHandler.removeCallbacks(it) }
            pendingFallbackRunnable = null
            activeDispatch = active
            shownPendingId.set(null)

            if (forcePopup || BillPermissionHelper.canDrawOverlays(app)) {
                scheduleLaunchOnMain(app, active, prefs, delayMs, isRetry = false)
            } else {
                triggerOverlayAndNotificationFallback(
                    app = app,
                    active = active,
                    prefs = prefs,
                    logMsg = "未授悬浮窗，已发悬浮条/顶部通知并暂存主界面"
                )
            }
        }
    }

    private fun scheduleLaunchOnMain(
        app: Context,
        active: ActiveDispatch,
        prefs: BillPrefs,
        delayMs: Long,
        isRetry: Boolean
    ) {
        val launchTask = Runnable {
            pendingLaunchRunnable = null
            if (activeDispatch?.pending?.id != active.pending.id) return@Runnable

            val attempted = runCatching {
                app.startActivity(active.intent)
                true
            }.getOrElse { t ->
                AppLog.d(app, "bill", "拉起模式A浮窗异常", t)
                false
            }

            if (attempted) {
                if (!isRetry) {
                    BillRepo.get(app).appendCaptureLog(
                        BillCaptureLogEntry(
                            System.currentTimeMillis(),
                            active.source,
                            active.pending.channel,
                            active.rawText.take(120),
                            active.pending.amountCents,
                            active.pending.merchant,
                            "已暂存并拉起模式A浮窗（${active.pending.sourceTag}）"
                        )
                    )
                }
                if (!active.forcePopup) {
                    armFallbackWatchdogOnMain(app, active, prefs)
                }
            } else {
                triggerOverlayAndNotificationFallback(
                    app = app,
                    active = active,
                    prefs = prefs,
                    logMsg = "模式A浮窗拉起失败，已弹系统悬浮条/通知并暂存主界面"
                )
            }
        }
        pendingLaunchRunnable = launchTask
        if (delayMs <= 0L) {
            launchTask.run()
        } else {
            mainHandler.postDelayed(launchTask, delayMs)
        }
    }

    private fun armFallbackWatchdogOnMain(
        app: Context,
        active: ActiveDispatch,
        prefs: BillPrefs
    ) {
        pendingFallbackRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable {
            pendingFallbackRunnable = null
            if (activeDispatch?.pending?.id != active.pending.id) return@Runnable
            if (shownPendingId.get() != active.pending.id) {
                triggerOverlayAndNotificationFallback(
                    app = app,
                    active = active,
                    prefs = prefs,
                    logMsg = "大抽屉被后台拦截或未站稳前台，已弹系统悬浮条/通知并暂存主界面"
                )
            }
        }
        pendingFallbackRunnable = r
        mainHandler.postDelayed(r, FALLBACK_WATCHDOG_MS)
    }

    private fun triggerOverlayAndNotificationFallback(
        app: Context,
        active: ActiveDispatch,
        prefs: BillPrefs,
        logMsg: String
    ) {
        if (prefs.overlayBannerFallback && BillOverlayBanner.canShowOverlay(app)) {
            BillOverlayBanner.show(app, active.pending, active.intent)
        }
        postFallbackNotification(app, active.pending, active.intent)
        BillRepo.get(app).appendCaptureLog(
            BillCaptureLogEntry(
                System.currentTimeMillis(),
                active.source,
                active.pending.channel,
                active.rawText.take(120),
                active.pending.amountCents,
                active.pending.merchant,
                logMsg
            )
        )
    }

    private fun postFallbackNotification(
        ctx: Context,
        pending: PendingBill,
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
                    description = "微信/支付宝/自动扣费捕获后弹出记账确认"
                }
                nm.createNotificationChannel(ch)
            }
            val reqCode = ((pending.timestamp / 1000L) and 0x7FFF).toInt() + 41000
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
            val chLabel = BillMoney.channelLabel(pending.channel)
            val body = buildString {
                append("$chLabel${pending.sourceTag} ${BillMoney.format(pending.amountCents)}")
                if (pending.merchant.isNotBlank()) append(" · ${pending.merchant}")
                append("（已暂存，点击立即分类）")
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

/** 主力捕获服务：监听微信、支付宝与可选银行/短信支出通知（支持折叠消息逐行读取 + 掉线自愈重连） */
class BillNotificationListener : NotificationListenerService() {

    private val cachedPrefs by lazy { BillPrefs(applicationContext) }

    override fun onListenerConnected() {
        super.onListenerConnected()
        runCatching { BillScreenshotObserver.ensureRegistered(applicationContext) }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        // Android 7+ 官方自愈重连，降低小米澎湃 OS 长期后台后通知监听假死概率
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            runCatching {
                requestRebind(ComponentName(this, BillNotificationListener::class.java))
            }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName ?: return
        val app = applicationContext
        val prefs = cachedPrefs
        if (!prefs.autoCaptureEnabled) return

        val resolvedChannel = BillTextParser.resolveChannel(pkg, prefs) ?: return

        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val normalText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val text = bigText.ifBlank { normalText }
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
        val ticker = sbn.notification?.tickerText?.toString().orEmpty()
        val textLines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.mapNotNull { it?.toString()?.trim()?.takeIf { s -> s.isNotEmpty() } }
            .orEmpty()

        // 严格隐私隔离：微信通道仅允许「微信支付 / 服务通知」等支付系统通知进入解析与日志，绝不读取或记录好友/群聊消息！
        if (pkg == BillTextParser.PKG_WECHAT) {
            val isSystemPaySender = title.contains("微信支付") ||
                title.contains("服务通知") ||
                subText.contains("微信支付") ||
                subText.contains("服务通知") ||
                text.contains("微信支付") ||
                text.contains("支付凭证") ||
                text.contains("扣费凭证") ||
                textLines.any { it.contains("微信支付") || it.contains("支付凭证") || it.contains("扣费凭证") }
            if (!isSystemPaySender) return
        }

        val raw = buildString {
            append(title)
            if (text.isNotBlank()) append(" | ").append(text)
            if (textLines.isNotEmpty()) append(" | lines=").append(textLines.last())
            else if (subText.isNotBlank()) append(" | ").append(subText)
        }.trim()

        val parsed = BillTextParser.parseNotification(
            pkg = pkg,
            title = title,
            text = text,
            lines = textLines,
            subText = subText,
            ticker = ticker,
            prefs = prefs
        )
        if (parsed == null) {
            val hasMoneyHint = raw.contains("支付") || raw.contains("付款") || raw.contains("支出") ||
                raw.contains("扣费") || raw.contains("扣款") || raw.contains("扣除") ||
                raw.contains("代扣") || raw.contains("续费") || raw.contains("免密") ||
                raw.contains("转账") || raw.contains("消费") || raw.contains("¥") || raw.contains("￥")
            if (hasMoneyHint) {
                BillRepo.get(app).appendCaptureLog(
                    BillCaptureLogEntry(
                        System.currentTimeMillis(), "通知",
                        resolvedChannel,
                        raw.take(140), 0L, "", "已忽略（非支出/划转/规则未命中）"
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
            rawText = raw,
            sourceTag = parsed.sourceTag
        )
    }
}

/** 无障碍页面识别服务：严格隔离聊天页 + 尾沿防抖扫描，精准识别微信/支付宝「支付成功页」与「好友转账完成页」 */
class BillAccessibilityService : AccessibilityService() {

    private val cachedPrefs by lazy { BillPrefs(applicationContext) }
    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingScanRunnable: Runnable? = null
    private var currentPkg = ""
    private var currentActivityClass = ""
    private var lastDiagLogAt = 0L
    private var lastDispatchedAt = 0L
    private var lastA11yOcrAt = 0L

    private val standaloneAmountRegex = Regex("^[¥￥]?\\s*([0-9]{1,7}(?:,[0-9]{3})*(?:\\.[0-9]{1,2}))\\s*元?$")
    private val currencySymbolOnly = setOf("¥", "￥")
    private val plainNumberRegex = Regex("^([0-9]{1,7}(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)$")
    private val waitReceiverRegex = Regex("待(.{1,20}?)确认收款")
    private val transferToRegex = Regex("(?:转给|转账给)\\s*(.{1,20})")

    override fun onServiceConnected() {
        super.onServiceConnected()
        cachedPrefs.a11yEnabled = true
        BillOverlayBanner.attachAccessibilityService(this)
    }

    override fun onDestroy() {
        pendingScanRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingScanRunnable = null
        BillOverlayBanner.attachAccessibilityService(null)
        currentActivityClass = ""
        currentPkg = ""
        super.onDestroy()
    }

    private fun isChatOrNonPaymentScreen(pkg: String, cls: String): Boolean {
        if (cls.isEmpty()) return false
        if (pkg == BillTextParser.PKG_WECHAT) {
            return cls.contains("LauncherUI") ||
                cls.contains("ChattingUI") ||
                cls.contains("Conversation") ||
                cls.contains("SnsTimeLineUI") ||
                cls.contains("SnsComment") ||
                cls.contains("RemittanceDetailUI") ||
                (cls.contains("Chat") && !cls.contains("Remittance")) ||
                cls.contains("ContactInfoUI") ||
                cls.contains("FTSMainUI") ||
                cls.contains("BizTimeLineUI") ||
                cls.contains("FinderHomeUI") ||
                cls.contains("WebViewUI")
        }
        return false
    }

    private fun isKnownPaymentResultActivity(pkg: String, cls: String): Boolean {
        if (cls.isEmpty()) return false
        return if (pkg == BillTextParser.PKG_WECHAT) {
            cls.contains("Remittance") ||
                cls.contains("Wallet") ||
                cls.contains("UIPageFragmentActivity") ||
                cls.contains("Flutter") ||
                cls.contains("Pay") ||
                cls.contains("Kinda") ||
                cls.contains("kinda")
        } else {
            cls.contains("MspContainer") ||
                cls.contains("Transfer") ||
                cls.contains("Pay") ||
                cls.contains("Cashier") ||
                cls.contains("NebulaActivity")
        }
    }

    /** Android 11+ 微信自绘转账/支付页读不到文字节点时，直接在内存中做一次本地 OCR（绝不落盘、绝不碰聊天页） */
    private fun triggerInMemoryOcrAssist(app: Context, shortCls: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val now = System.currentTimeMillis()
        if (now - lastDispatchedAt < 8_000L || now - lastA11yOcrAt < 1_600L) return
        lastA11yOcrAt = now
        runCatching {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                AppExecutors.bg,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        val hwBuf = screenshot.hardwareBuffer
                        try {
                            val hwBmp = Bitmap.wrapHardwareBuffer(hwBuf, screenshot.colorSpace) ?: return
                            val softBmp = try {
                                hwBmp.copy(Bitmap.Config.ARGB_8888, false)
                            } finally {
                                hwBmp.recycle()
                            } ?: return
                            try {
                                val parsed = BillOcrEngine.recognizeBitmapForBillSync(softBmp) ?: return
                                lastDispatchedAt = System.currentTimeMillis()
                                BillCaptureDispatcher.dispatch(
                                    ctx = app,
                                    source = "无障碍OCR",
                                    channel = parsed.channel,
                                    amountCents = parsed.amountCents,
                                    merchant = parsed.merchant,
                                    rawText = "[$shortCls] ${parsed.rawSnippet}".take(120),
                                    sourceTag = parsed.sourceTag
                                )
                            } finally {
                                softBmp.recycle()
                            }
                        } catch (t: Throwable) {
                            AppLog.d(app, "bill_ocr", "无障碍内存OCR异常", t)
                        } finally {
                            runCatching { hwBuf.close() }
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        // 系统限频或安全窗（如输密码键盘）会返回失败，安全跳过即可
                    }
                }
            )
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg != BillTextParser.PKG_WECHAT && pkg != BillTextParser.PKG_ALIPAY) return

        // 记录窗口切换到微信/支付宝内部任意真实类（涵盖 Kinda/Flutter/Dialog/UI/Activity），避免类名停留在 LauncherUI 导致误屏蔽！
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val cls = event.className?.toString().orEmpty()
            if (cls.isNotEmpty() &&
                !cls.startsWith("android.widget.") &&
                !cls.startsWith("android.view.") &&
                !cls.startsWith("androidx.") &&
                (cls.startsWith("com.tencent.") || cls.startsWith("com.alipay.") || cls.startsWith("com.eg.android.") ||
                    cls.endsWith("UI") || cls.endsWith("Activity") || cls.endsWith("Dialog"))
            ) {
                currentActivityClass = cls
                currentPkg = pkg
            }
        }

        val app = applicationContext
        val prefs = cachedPrefs
        if (!prefs.autoCaptureEnabled || !prefs.a11yEnabled) return
        if (pkg == BillTextParser.PKG_WECHAT && !prefs.listenWechat) return
        if (pkg == BillTextParser.PKG_ALIPAY && !prefs.listenAlipay) return
        if (!Scheduler.isScreenOn(app)) return

        // 严格隐私保护：聊天页/主页/朋友圈/历史详情页直接取消待扫描任务并返回，绝不遍历节点、绝不读取聊天记录！
        if (isChatOrNonPaymentScreen(pkg, currentActivityClass)) {
            pendingScanRunnable?.let { mainHandler.removeCallbacks(it) }
            pendingScanRunnable = null
            return
        }

        // 刚捕获成功后的 6 秒冷却期内直接跳过
        if (System.currentTimeMillis() - lastDispatchedAt < 6_000L) return

        // 尾沿防抖（260ms）：确保页面加载动画完全结束后必扫最后稳定帧，既省电又不漏帧！
        pendingScanRunnable?.let { mainHandler.removeCallbacks(it) }
        val targetPkg = pkg
        val targetCls = currentActivityClass
        val r = Runnable {
            pendingScanRunnable = null
            performWindowScan(app, prefs, targetPkg, targetCls)
        }
        pendingScanRunnable = r
        mainHandler.postDelayed(r, 260L)
    }

    private fun performWindowScan(app: Context, prefs: BillPrefs, pkg: String, clsSnapshot: String) {
        if (!Scheduler.isScreenOn(app)) return
        if (isChatOrNonPaymentScreen(pkg, currentActivityClass)) return
        if (System.currentTimeMillis() - lastDispatchedAt < 6_000L) return

        val knownResultPage = isKnownPaymentResultActivity(pkg, clsSnapshot)
        val shortCls = clsSnapshot.substringAfterLast('.').ifEmpty { "PayPage" }

        val texts = ArrayList<String>(64)
        val activeRoot = rootInActiveWindow
        if (activeRoot != null) {
            try {
                if (activeRoot.packageName?.toString() == pkg) {
                    collectTexts(activeRoot, texts, 0)
                }
            } finally {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    @Suppress("DEPRECATION")
                    runCatching { activeRoot.recycle() }
                }
            }
        }
        // 兜底：若当前活动窗口节点过少（例如密码弹窗刚关闭瞬间焦点未切回），扫描同包名交互窗口
        if (texts.size < 3) {
            val winList = runCatching { windows }.getOrNull().orEmpty()
            for (win in winList) {
                val r = win.root ?: continue
                try {
                    if (r.packageName?.toString() == pkg) {
                        collectTexts(r, texts, 0)
                    }
                } finally {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                        @Suppress("DEPRECATION")
                        runCatching { r.recycle() }
                    }
                }
            }
        }

        // 关键修复：若微信自绘转账/支付页读出 0 个文字节点，不再提前 return，直接走内存级本地 OCR！
        if (texts.isEmpty()) {
            if (knownResultPage && prefs.a11yOcrAssist) {
                triggerInMemoryOcrAssist(app, shortCls)
            }
            return
        }

        // 合并相邻拆分的「￥」+「50.00」节点，提升微信转账大字金额命中率
        val mergedLines = ArrayList<String>(texts.size)
        var i = 0
        while (i < texts.size) {
            val cur = texts[i]
            if (cur in currencySymbolOnly && i + 1 < texts.size && plainNumberRegex.matches(texts[i + 1])) {
                mergedLines.add("¥${texts[i + 1]}")
                i += 2
            } else {
                mergedLines.add(cur)
                i += 1
            }
        }
        val joined = mergedLines.joinToString(" ")

        // 1. 严格排除「别人转给你 / 历史详情 / 收款 / 退款 / 输密码确认前」页
        val isIncomingOrHistory = mergedLines.any { line ->
            line.contains("待你确认收款") ||
                line.contains("请确认收款") ||
                line == "确认收款" ||
                line == "立即收钱" ||
                line.contains("已收钱") ||
                line.contains("已收款") ||
                line.contains("收款成功") ||
                line.contains("退款成功") ||
                line.contains("转入成功") ||
                line.contains("还款成功") ||
                line.contains("已退还") ||
                line.contains("提醒对方收款") ||
                line.contains("重发通知") ||
                line.contains("退还给对方") ||
                line.contains("请输入支付密码") ||
                line.contains("验证指纹") ||
                line == "立即支付" ||
                line == "确认支付"
        }
        if (isIncomingOrHistory) return

        // 2. 判定是「支付成功页」还是「好友转账结果页」
        val hasPaySuccess = mergedLines.any {
            it.contains("支付成功") || it.contains("付款成功") || it.contains("交易成功")
        }
        val hasTransferMarker = mergedLines.any { line ->
            line.contains("已转账") ||
                line.contains("转账成功") ||
                line.contains("待朋友确认收款") ||
                line.contains("待对方确认收款") ||
                line.contains("等待对方收款") ||
                line.contains("已存入对方零钱") ||
                (line.contains("待") && line.contains("确认收款") && !line.contains("待你")) ||
                line.contains("已转出")
        }
        val hasDoneBtn = mergedLines.any { it == "完成" || it == "返回商家" || it == "我知道了" }
        val hasOutgoingTransfer = hasTransferMarker && (knownResultPage || hasDoneBtn)
        if (!hasPaySuccess && !hasOutgoingTransfer) {
            if (knownResultPage && prefs.a11yOcrAssist && mergedLines.size < 16) {
                triggerInMemoryOcrAssist(app, shortCls)
            }
            return
        }

        // 3. 提取金额：合并后正则优先，其次兜底独立两位小数节点；若仍无金额则在已知结果页触发内存 OCR
        val cents = BillTextParser.extractAmountCents(joined)
            ?: mergedLines.firstNotNullOfOrNull { line ->
                val m = standaloneAmountRegex.matchEntire(line.trim()) ?: return@firstNotNullOfOrNull null
                BillMoney.parseToCents(m.groupValues[1])
            }

        val channel = if (pkg == BillTextParser.PKG_WECHAT) BillRecord.CHANNEL_WECHAT else BillRecord.CHANNEL_ALIPAY
        if (cents == null) {
            if (knownResultPage && prefs.a11yOcrAssist) {
                triggerInMemoryOcrAssist(app, shortCls)
            }
            val now = System.currentTimeMillis()
            if (now - lastDiagLogAt > 5_000L) {
                lastDiagLogAt = now
                BillRepo.get(app).appendCaptureLog(
                    BillCaptureLogEntry(
                        now, "无障碍", channel, "[$shortCls] ${joined.take(110)}",
                        0L, "", "命中支付/转账页但未提取到金额（已尝试内存OCR）"
                    )
                )
            }
            return
        }

        // 4. 提取商户名或转账对象
        val merchant = if (hasOutgoingTransfer) {
            val receiverFromWait = mergedLines.firstNotNullOfOrNull { line ->
                waitReceiverRegex.find(line)?.groupValues?.getOrNull(1)?.trim()
            }?.takeIf { it.isNotEmpty() && it != "朋友" && it != "对方" }
            val receiverFromTo = mergedLines.firstNotNullOfOrNull { line ->
                transferToRegex.find(line)?.groupValues?.getOrNull(1)?.trim()
            }
            val target = MerchantCleaner.clean(receiverFromWait ?: receiverFromTo)
            if (target.isNotEmpty()) "转账·$target"
            else if (channel == BillRecord.CHANNEL_WECHAT) "微信转账" else "支付宝转账"
        } else {
            val uiNoise = setOf(
                "微信", "支付宝", "微信支付", "付款方式", "支付方式", "支付详情",
                "订单信息", "商品", "交易单号", "全部", "查看账单", "收款方备注", "账单详情", "完成"
            )
            mergedLines.firstOrNull { line ->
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
        }

        lastDispatchedAt = System.currentTimeMillis()
        BillCaptureDispatcher.dispatch(
            ctx = app,
            source = "无障碍",
            channel = channel,
            amountCents = cents,
            merchant = merchant,
            rawText = "[$shortCls] ${mergedLines.take(6).joinToString(" ")}".take(120),
            sourceTag = if (hasOutgoingTransfer) "转账" else "支付成功"
        )
    }

    private fun collectTexts(node: AccessibilityNodeInfo?, out: MutableList<String>, depth: Int) {
        if (node == null || depth > 24 || out.size >= 90) return
        val txt = node.text?.toString()?.trim().orEmpty()
        if (txt.isNotEmpty()) out.add(txt)
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        if (desc.isNotEmpty() && desc != txt) out.add(desc)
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
        val pendingId: String,
        val channel: String,
        val amountCents: Long,
        val merchant: String,
        val timestamp: Long,
        val sourceTag: String,
        val isSim: Boolean
    )

    private companion object {
        private const val STABLE_VISIBLE_MS = 350L
        private const val EARLY_BURY_WINDOW_MS = 1_800L
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var seq = 0L
    private val payloadState = mutableStateOf<ConfirmPayload?>(null)
    private var resumedAt = 0L
    private var isResumedNow = false
    private var userClosed = false
    private var hasUserInteracted = false
    private var stableConfirmRunnable: Runnable? = null

    private fun parsePayload(src: Intent?): ConfirmPayload {
        seq += 1L
        return ConfirmPayload(
            requestId = seq,
            pendingId = src?.getStringExtra(BillCaptureDispatcher.EXTRA_PENDING_ID).orEmpty(),
            channel = src?.getStringExtra(BillCaptureDispatcher.EXTRA_CHANNEL) ?: BillRecord.CHANNEL_WECHAT,
            amountCents = src?.getLongExtra(BillCaptureDispatcher.EXTRA_AMOUNT_CENTS, 2850L) ?: 2850L,
            merchant = src?.getStringExtra(BillCaptureDispatcher.EXTRA_MERCHANT).orEmpty(),
            timestamp = src?.getLongExtra(BillCaptureDispatcher.EXTRA_TIMESTAMP, System.currentTimeMillis()) ?: System.currentTimeMillis(),
            sourceTag = src?.getStringExtra(BillCaptureDispatcher.EXTRA_SOURCE_TAG).orEmpty().ifBlank { "自动捕获" },
            isSim = src?.getBooleanExtra(BillCaptureDispatcher.EXTRA_IS_SIM, false) ?: false
        )
    }

    private fun cancelStableConfirm() {
        stableConfirmRunnable?.let { mainHandler.removeCallbacks(it) }
        stableConfirmRunnable = null
    }

    private fun scheduleStableConfirm(pendingId: String?) {
        cancelStableConfirm()
        if (pendingId.isNullOrEmpty()) return
        val r = Runnable {
            stableConfirmRunnable = null
            if (isResumedNow && !isFinishing && !isDestroyed && payloadState.value?.pendingId == pendingId) {
                BillCaptureDispatcher.markConfirmShown(pendingId)
            }
        }
        stableConfirmRunnable = r
        mainHandler.postDelayed(r, STABLE_VISIBLE_MS)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeHolder.load(applicationContext)
        userClosed = false
        hasUserInteracted = false
        payloadState.value = parsePayload(intent)

        setContent {
            BiZhiTheme(ThemeHolder.accentKey, ThemeHolder.appearance) {
                val p = payloadState.value
                if (p != null) {
                    key(p.requestId) {
                        BillQuickConfirmContent(
                            pendingId = p.pendingId,
                            channel = p.channel,
                            initialAmountCents = p.amountCents,
                            rawMerchant = p.merchant,
                            originalTimestamp = p.timestamp,
                            sourceTag = p.sourceTag,
                            isSim = p.isSim,
                            onDone = {
                                userClosed = true
                                cancelStableConfirm()
                                finishAndRemoveTask()
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        hasUserInteracted = true
    }

    override fun onResume() {
        super.onResume()
        isResumedNow = true
        resumedAt = SystemClock.elapsedRealtime()
        scheduleStableConfirm(payloadState.value?.pendingId)
    }

    override fun onPause() {
        isResumedNow = false
        cancelStableConfirm()
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        if (!userClosed && !isFinishing && !isChangingConfigurations) {
            val p = payloadState.value
            val visibleMs = SystemClock.elapsedRealtime() - resumedAt
            userClosed = true
            cancelStableConfirm()
            // 若用户尚未交互且弹出不足 1.8 秒即被退至后台（主扫时被微信支付成功页/商户小程序强行覆盖），立即触发自动重拉/悬浮条兜底
            if (p != null && !p.isSim && !hasUserInteracted && visibleMs < EARLY_BURY_WINDOW_MS && Scheduler.isScreenOn(applicationContext)) {
                BillCaptureDispatcher.onConfirmBuriedEarly(applicationContext, p.pendingId)
            }
            finishAndRemoveTask()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        ThemeHolder.load(applicationContext)
        userClosed = false
        hasUserInteracted = false
        val next = parsePayload(intent)
        payloadState.value = next
        resumedAt = SystemClock.elapsedRealtime()
        if (isResumedNow) {
            scheduleStableConfirm(next.pendingId)
        }
    }

    override fun onDestroy() {
        cancelStableConfirm()
        super.onDestroy()
    }
}

@Composable
private fun BillQuickConfirmContent(
    pendingId: String,
    channel: String,
    initialAmountCents: Long,
    rawMerchant: String,
    originalTimestamp: Long,
    sourceTag: String,
    isSim: Boolean,
    onDone: () -> Unit
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val repo = remember { BillRepo.get(ctx) }
    val prefs = remember { BillPrefs(ctx) }
    val scope = rememberCoroutineScope()
    val timeoutAction = remember { prefs.timeoutAction }

    fun saveForLaterAndClose(tag: String = "已暂存") {
        scope.launch {
            if (pendingId.isNotEmpty()) {
                withContext(Dispatchers.IO) { repo.updatePendingTag(pendingId, tag) }
            }
            onDone()
        }
    }

    BackHandler { saveForLaterAndClose("已暂存") }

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
                    timestamp = originalTimestamp,
                    saveCustomAsPreset = customMode && saveAsPreset && customCatInput.isNotBlank(),
                    rememberMerchant = rememberMerchant
                )
                if (pendingId.isNotEmpty()) {
                    repo.removePendingBill(pendingId)
                }
            }
            onDone()
        }
    }

    // 倒计时兜底（默认暂存至记账主界面，也可在设置里切换为按预选分类自动入账）
    LaunchedEffect(paused, totalSeconds) {
        if (paused || totalSeconds <= 0) return@LaunchedEffect
        while (remainSec > 0 && !paused && !submitted) {
            delay(1000L)
            if (!paused && !submitted) {
                remainSec -= 1
            }
        }
        if (remainSec <= 0 && !paused && !submitted) {
            if (timeoutAction == BillPrefs.TIMEOUT_AUTO_SAVE) {
                confirmAndSave()
            } else {
                submitted = true
                saveForLaterAndClose("超时暂存")
            }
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
                    val chBg = when (channel) {
                        BillRecord.CHANNEL_WECHAT -> Color(0xFFE6F9EE)
                        BillRecord.CHANNEL_ALIPAY -> Color(0xFFE8F2FF)
                        else -> Color(0xFFFFF1E6)
                    }
                    val chFg = when (channel) {
                        BillRecord.CHANNEL_WECHAT -> Color(0xFF07C160)
                        BillRecord.CHANNEL_ALIPAY -> Color(0xFF1677FF)
                        else -> Color(0xFFE07B24)
                    }
                    Surface(
                        color = chBg,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = "${BillMoney.channelLabel(channel)} · $sourceTag",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = chFg,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                        )
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = when {
                                isSim -> "模拟 · $selectedCat"
                                recalledCat != null -> "记忆：$recalledCat"
                                else -> "高频：$selectedCat"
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
                            paused -> "已暂停倒计时"
                            timeoutAction == BillPrefs.TIMEOUT_AUTO_SAVE -> "${remainSec}s 后自动记入"
                            else -> "${remainSec}s 后暂存主界面"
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

                // 底部按钮：彻底忽略 / 稍后记（暂存主界面） / 确认记账
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(
                        onClick = {
                            submitted = true
                            scope.launch {
                                if (pendingId.isNotEmpty()) {
                                    withContext(Dispatchers.IO) { repo.removePendingBill(pendingId) }
                                }
                                onDone()
                            }
                        }
                    ) {
                        Text("忽略", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            submitted = true
                            saveForLaterAndClose("已暂存")
                        },
                        modifier = Modifier.weight(0.42f)
                    ) {
                        Text("稍后记", maxLines = 1)
                    }
                    Button(
                        onClick = { confirmAndSave() },
                        enabled = !submitted && (!customMode || customCatInput.isNotBlank()),
                        modifier = Modifier.weight(0.58f)
                    ) {
                        Text(if (customMode) "使用并记账" else "确认记账", maxLines = 1)
                    }
                }
                Text(
                    text = "按返回键、点「稍后记」或倒计时结束，均会保留在记账主界面「待确认支出」",
                    fontSize = 10.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
