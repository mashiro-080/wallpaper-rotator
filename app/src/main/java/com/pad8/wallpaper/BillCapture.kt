package com.pad8.wallpaper

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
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
import android.widget.Toast
import java.lang.ref.WeakReference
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
import java.text.Normalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 微信 / 支付宝 / 可选短信与银行卡支出文案解析器（全面支持免密/自动扣费/折叠通知） */
object BillTextParser {

    const val PKG_TAOBAO = "com.taobao.taobao"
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

    private val weChatPaymentSender = Regex(
        "^\\s*(?:[\\[【]\\d+条[\\]】]\\s*)?(?:微信支付(?:分|通知|凭证)?|服务通知|支付凭证|扣[款费]凭证)\\s*(?:[：:｜|·]|$)"
    )
    private val automaticDebitHint = Regex(
        "免密|自动(?:扣[款费]|续费|支付|付款)|代扣|先(?:用|享|乘)后付|" +
            "已(?:成功)?扣[款费除]|扣[款费除](?:凭证|通知|提醒|成功|完成|失败|金额)|续费(?:成功|完成)"
    )
    private const val DEBIT_ACTION = "(?:扣款|扣费|扣除|代扣|续费|支付|付款|交易)"
    private val completedDebit = Regex(
        "$DEBIT_ACTION(?:已)?(?:成功|完成)|(?:已(?:经)?(?:成功)?|成功)\\s*(?:自动|免密)?$DEBIT_ACTION|" +
            "已(?:从|通过|使用|为你)[^,。;\\n]{0,24}$DEBIT_ACTION"
    )
    private val debitReceipt = Regex("(?:^|[\n:|·])\\s*(?:扣[款费]|代扣)凭证(?=[:,\\s]|$)")
    private val debitNotice = Regex("(?:^|[\n:|·])\\s*扣[款费]通知(?=[:,\\s]|$)")
    private val discountRedPacket = Regex("红包(?:抵扣|优惠|券)|(?:优惠|抵扣)红包")
    private val nonDebitNotice = Regex(
        "退款(?:成功|通知|到账|金额)|已退款|已退[回还]|退款中|到账通知|已到账|收到(?:转账|付款)|" +
            "收款成功|收款金额|收款通知|入账金额|入账通知|(?:充值|提现)成功|(?:花呗|信用卡)还款|" +
            "$DEBIT_ACTION(?:未成功|失败|异常|中|已取消|已撤销)|(?:未成功|未|待|正在|立即|确认|请)$DEBIT_ACTION|" +
            "已(?:取消|撤销)|验证码|预授权|预扣|(?:即将|将于|预计|计划|到期后|次日|确认收货后)[^。;\\n]{0,30}$DEBIT_ACTION|" +
            "(?:签约|开通|授权|解约|关闭|解除|取消)(?:免密|自动扣[款费]|自动续费)|" +
            "(?:免密|自动扣[款费]|自动续费)[^。;\\n]{0,12}(?:签约|解约|授权|开通|关闭)(?:成功|完成|通知|提醒)|" +
            "(?:签约|解约|免密开通|授权|解授权)(?:成功|完成|通知|提醒)"
    )
    private const val NOTIFICATION_MONEY = "([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)(?![0-9.]|,[0-9])"
    private const val DEBIT_VALUE = "[-−]?[ \\t]*(?:[¥￥]|人民币|CNY)?[ \\t]*[-−]?[ \\t]*$NOTIFICATION_MONEY"
    private const val LABEL_DEBIT_VALUE = "\\s*[:=为]?\\s*$DEBIT_VALUE"
    private val automaticDebitTag = Regex("自动(?:扣[款费]|续费)|代扣|扣[款费]凭证")
    private val debitAmountLabels = listOf(
        Regex("(?:实际(?:扣[款费]|支付|付款)(?:金额)?|实(?:扣|付)(?:金额)?)$LABEL_DEBIT_VALUE"),
        Regex("(?:扣[款费]|代扣|扣除|续费)金额$LABEL_DEBIT_VALUE"),
        Regex("(?:本次金额|(?:支付|付款|交易|消费|支出)金额)$LABEL_DEBIT_VALUE"),
        Regex("(?:${completedDebit.pattern})[ \\t]*[:=为]?[ \\t]*$DEBIT_VALUE")
    )
    private val debitCurrency = Regex("[¥￥]\\s*[-−]?\\s*$NOTIFICATION_MONEY|(?<![+0-9.])$NOTIFICATION_MONEY\\s*元")
    private const val FUTURE_AMOUNT = "(?:下次|下一次|下期|预计|预估)"
    private val futureDebitLabel = Regex("$FUTURE_AMOUNT[^0-9,。;\n¥￥]{0,8}$")
    private val otherAmountLabel = Regex("(?:余额(?!宝)|结额|限额|额度|优惠|减免|立减|原价|应付|待支付|$FUTURE_AMOUNT)[^0-9,。;¥￥]{0,12}$")

    private val amountPatterns = listOf(
        Regex("[¥￥]\\s*([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)"),
        Regex("(?:扣费金额|消费金额|交易金额|支出金额|实付金额|付款金额|转账金额|扣费|扣除|代扣|续费|实付|支出|已支付|支付|付款|消费|扣款|已转账|转账|转出|转给|金额|人民币|RMB)[：:为]?\\s*([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)\\s*元?"),
        Regex("([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)\\s*元")
    )

    private val merchantPatterns = listOf(
        Regex("(?:扣[费款](?:项目|服务|商品)|服务名称|商品名称|商户名称|商户|收款方|收款人|商家)[：:]\\s*([^，,。\\n]{1,30})"),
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
        prefs: BillPrefs? = null,
        expandedTitle: String = "",
        expandedText: String = ""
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

        val headings = listOf(title, expandedTitle).filter(String::isNotBlank).distinct().joinToString("\n")
        // InboxStyle 的各行属于不同消息，逐条判断，不能拿其他消息的金额补齐。
        for (line in lines.asReversed()) {
            parseSingleText(channel, headings, line, subText, includeSubText = false)?.let { return it }
        }
        // BigTextStyle 的折叠、展开正文和副文本描述的是同一条通知。
        val body = listOf(expandedText, text).filter(String::isNotBlank).distinct().joinToString("\n")
        return parseSingleText(channel, headings, body, subText, ticker = ticker)
    }

    internal fun isWeChatPaymentNotification(title: String, body: String, subText: String): Boolean =
        title.lineSequence().any(weChatPaymentSender::containsMatchIn) ||
            subText.lineSequence().any(weChatPaymentSender::containsMatchIn) ||
            body.lineSequence().any(weChatPaymentSender::containsMatchIn)

    private fun parseSingleText(
        channel: String,
        title: String,
        body: String,
        subText: String,
        includeSubText: Boolean = true,
        ticker: String = ""
    ): ParsedExpense? {
        val combined = "$title $body".trim()

        if (channel == BillRecord.CHANNEL_WECHAT) {
            if (!isWeChatPaymentNotification(title, "$body\n$ticker", subText)) return null
            if (discountRedPacket.replace(combined, "").contains("红包")) {
                val cents = title.lineSequence().firstNotNullOfOrNull { WeChatRedPacket.parseNotification(it, body, subText) }
                    ?: WeChatRedPacket.parseNotification("", body, subText)
                    ?: return null
                return ParsedExpense(channel, cents, WeChatRedPacket.LABEL, WeChatRedPacket.LABEL)
            }
        }

        val fullBody = if (includeSubText && subText.isNotBlank()) "$body\n$subText" else body
        if (channel != BillRecord.CHANNEL_BANK) {
            val debitBody = if (ticker.isNotBlank() && ticker != body) "$fullBody\n$ticker" else fullBody
            val debitText = if (includeSubText) "$title\n$debitBody" else debitBody
            val normalized = Normalizer.normalize(debitText, Normalizer.Form.NFKC)
            if (automaticDebitHint.containsMatchIn(normalized)) {
                return parseAutomaticDebit(channel, title, debitBody, normalized)
            }
            if (channel == BillRecord.CHANNEL_ALIPAY && completedDebit.containsMatchIn(normalized) &&
                (normalized.contains("收款方") || normalized.contains("收款商户") || normalized.contains("淘宝"))) {
                return parseAutomaticDebit(channel, title, debitBody, normalized)?.copy(sourceTag = "支付捕获")
            }
        }

        parseRegularExpense(channel, title, body, combined)?.let { return it }
        if (fullBody != body) parseRegularExpense(channel, title, fullBody, "$title $fullBody")?.let { return it }
        return ticker.takeIf(String::isNotBlank)?.let { parseSingleText(channel, title, it, subText) }
    }

    private fun parseRegularExpense(channel: String, title: String, body: String, combined: String): ParsedExpense? {
        if (ignoreKeywords.any(combined::contains)) return null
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

    private fun parseAutomaticDebit(channel: String, title: String, body: String, text: String): ParsedExpense? {
        if (nonDebitNotice.containsMatchIn(text)) return null
        val completed = completedDebit.containsMatchIn(text)
        val receipt = debitReceipt.containsMatchIn(text)
        if (!completed && (text.contains("余额不足") || !receipt && !debitNotice.containsMatchIn(text))) return null

        // 优先取实际扣款字段，再用单一的带币种金额兜底，避免把余额、额度或原价记成支出。
        var labelled: Long? = null
        for (label in debitAmountLabels) {
            val amounts = label.findAll(text).filterNot { match ->
                val prefix = text.substring(maxOf(0, match.range.first - 16), match.range.first)
                futureDebitLabel.containsMatchIn(prefix)
            }.map { BillMoney.parseToCents(it.groupValues[1]) }.toSet()
            if (amounts.isNotEmpty()) {
                // 已有实付字段时，零元或相互矛盾的金额不能回退到订单原价。
                labelled = amounts.singleOrNull() ?: return null
                break
            }
        }
        val cents = labelled ?: debitCurrency.findAll(text).mapNotNull { match ->
            val prefix = text.substring(maxOf(0, match.range.first - 24), match.range.first)
            if (otherAmountLabel.containsMatchIn(prefix) || prefix.trimEnd().endsWith('+')) null
            else BillMoney.parseToCents(match.groupValues[1].ifEmpty { match.groupValues[2] })
        }.distinct().singleOrNull()?.takeIf { completed || receipt } ?: return null

        val sourceTag = if (text.contains("免密") && !automaticDebitTag.containsMatchIn(text)) "免密支付" else "自动扣费"
        return ParsedExpense(channel, cents, extractMerchant(title, body), sourceTag)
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
            !automaticDebitHint.containsMatchIn(cleanTitle) &&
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
    private var currentPendingId: String? = null
    private var autoHideRunnable: Runnable? = null
    private var a11yServiceRef: WeakReference<AccessibilityService>? = null

    fun attachAccessibilityService(service: AccessibilityService?) {
        a11yServiceRef = if (service != null) WeakReference(service) else null
    }

    fun getAccessibilityService(): AccessibilityService? = a11yServiceRef?.get()

    fun canShowOverlay(ctx: Context): Boolean =
        BillPermissionHelper.canDrawOverlays(ctx) || a11yServiceRef?.get() != null

    fun dismiss(pendingId: String?) {
        mainHandler.post {
            if (pendingId == null || pendingId == currentPendingId) dismissSync()
        }
    }

    fun show(ctx: Context, pending: PendingBill, confirmIntent: Intent) {
        val app = ctx.applicationContext
        val a11ySvc = a11yServiceRef?.get()
        val hasAppOverlay = BillPermissionHelper.canDrawOverlays(app)
        if (!hasAppOverlay && a11ySvc == null) return

        mainHandler.post {
            if (!BillRepo.get(app).isPendingStillOpen(pending.id)) return@post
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
                setOnClickListener { dismiss(pending.id) }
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
                    dismiss(pending.id)
                    BillCaptureDispatcher.launchConfirmFromBanner(app, confirmIntent)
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
            currentPendingId = pending.id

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
        currentPendingId = null
        if (v != null && wm != null) {
            runCatching { wm.removeViewImmediate(v) }
        }
    }
}

/** 捕获分发器：捕获瞬间先原子暂存，主线程错峰拉起模式 A 抽屉，支持防覆盖自动重拉 + 系统级悬浮条/通知兜底 */
object BillCaptureDispatcher {

    private const val CHANNEL_ID = "bizhi_bill_capture"
    private const val NOTIF_ID_BILL_CAPTURE = 41001
    private const val NOTIF_SETTLE_DELAY_MS = 180L
    private const val A11Y_SETTLE_DELAY_MS = 0L
    private const val OCR_SETTLE_DELAY_MS = 0L
    private const val FALLBACK_WATCHDOG_MS = 650L
    private const val BURY_RETRY_DELAY_MS = 220L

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
        var retryCount: Int = 0,
        var shown: Boolean = false
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeDispatch: ActiveDispatch? = null
    private var pendingLaunchRunnable: Runnable? = null
    private var pendingFallbackRunnable: Runnable? = null

    /** 待确认支出完成入账或删除后调用：自动撤销通知栏残留通知并收起悬浮条，杜绝再点旧通知重复记账 */
    fun onPendingResolved(ctx: Context, pendingId: String?) {
        val app = ctx.applicationContext
        mainHandler.post {
            if (pendingId == null || activeDispatch?.pending?.id == pendingId) {
                pendingLaunchRunnable?.let { mainHandler.removeCallbacks(it) }
                pendingLaunchRunnable = null
                pendingFallbackRunnable?.let { mainHandler.removeCallbacks(it) }
                pendingFallbackRunnable = null
                activeDispatch = null
            }
            BillOverlayBanner.dismiss(pendingId)
            runCatching {
                val manager = app.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return@runCatching
                val reminder = manager.activeNotifications.firstOrNull { it.id == NOTIF_ID_BILL_CAPTURE }
                if (pendingId == null || reminder?.notification?.extras?.getString(EXTRA_PENDING_ID) == pendingId) {
                    manager.cancel(NOTIF_ID_BILL_CAPTURE)
                }
            }
        }
    }

    /** 仅在确认卡片已稳定停留在前台（>=350ms）后调用，避免闪现 50ms 被支付结果页盖掉就误取消兜底 */
    fun markConfirmShown(pendingId: String?) {
        if (pendingId.isNullOrEmpty()) return
        mainHandler.post {
            val active = activeDispatch
            if (active?.pending?.id == pendingId) {
                active.shown = true
                pendingFallbackRunnable?.let { mainHandler.removeCallbacks(it) }
                pendingFallbackRunnable = null
            }
            BillOverlayBanner.dismiss(pendingId)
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
            // 若该笔待确认支出已被用户入账或删除，绝不重拉也不再弹兜底！
            if (!BillRepo.get(app).isPendingStillOpen(pendingId)) return@post

            pendingLaunchRunnable?.let { mainHandler.removeCallbacks(it) }
            pendingLaunchRunnable = null
            pendingFallbackRunnable?.let { mainHandler.removeCallbacks(it) }
            pendingFallbackRunnable = null

            val prefs = BillPrefs(app)
            if (active.retryCount < 1) {
                active.retryCount += 1
                active.shown = false
                BillRepo.get(app).appendCaptureLog(
                    BillCaptureLogEntry(
                        System.currentTimeMillis(),
                        active.source,
                        active.pending.channel,
                        active.rawText.take(120),
                        active.pending.amountCents,
                        active.pending.merchant,
                        "详细记账浮窗被支付结果页/小程序覆盖，0.22秒后自动重拉"
                    )
                )
                scheduleLaunchOnMain(app, active, prefs, BURY_RETRY_DELAY_MS, isRetry = true)
            } else {
                triggerOverlayAndNotificationFallback(
                    app = app,
                    active = active,
                    prefs = prefs,
                    logMsg = "详细记账浮窗二次拉起仍被拦截，已弹顶部悬浮条/通知并暂存主界面"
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
        forcePopup: Boolean = false,
        detailKey: String = "",
        notificationId: String? = null,
        notificationTime: Long? = null
    ) {
        val app = ctx.applicationContext
        val prefs = BillPrefs(app)
        if (!forcePopup && !prefs.autoCaptureEnabled) return
        val repo = BillRepo.get(app)
        if (!forcePopup && !BillDeduplicator.shouldAccept(channel, amountCents, detailKey, notificationId)) {
            repo.appendCaptureLog(
                BillCaptureLogEntry(
                    System.currentTimeMillis(), source, channel, rawText.take(120),
                    amountCents, merchant, "5秒内或同笔详情重复，已防重跳过"
                )
            )
            return
        }

        // 第 0 毫秒先写入「待确认支出」暂存池，确保任何拦截/关闭/超时都绝不丢账
        val now = System.currentTimeMillis()
        val receiptKey = if (forcePopup) "" else BillAutoPolicy.receiptKey(channel, detailKey, notificationId)
        val pending = repo.captureUnrecordedPayment(
            channel = channel,
            amountCents = amountCents,
            merchant = merchant,
            rawText = rawText,
            timestamp = now,
            sourceTag = sourceTag,
            receiptKey = receiptKey,
            allowMerchantRule = !forcePopup
        )

        // 跨渠道实时同步：无论由通知、无障碍还是截屏触发，立即通知无障碍服务锁定当前支付结果页，
        // 防止用户在确认抽屉里选分类超过 5 秒后退回微信「支付成功页」时被无障碍二次复扫再弹一次！
        if (!forcePopup) {
            BillAccessibilityService.notifyExternalPaymentCaptured(channel, amountCents, detailKey)
        }
        if (pending == null) return
        if (!forcePopup && prefs.autoBookEnabled && pending.receiptKey.isNotEmpty() &&
            BillAutoPolicy.eligibleToAutoBook(source, rawText, amountCents, pending.paymentTime ?: notificationTime, now) &&
            repo.tryAutoBook(pending)
        ) {
            repo.appendCaptureLog(BillCaptureLogEntry(now, source, channel, "", amountCents, merchant, "规则匹配，已自动记账"))
            return
        }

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
            if (!repo.isPendingStillOpen(pending.id)) return@post
            pendingLaunchRunnable?.let { mainHandler.removeCallbacks(it) }
            pendingLaunchRunnable = null
            pendingFallbackRunnable?.let { mainHandler.removeCallbacks(it) }
            pendingFallbackRunnable = null
            activeDispatch = active

            // 微信支付/转账页在澎湃 OS 下会令 Settings.canDrawOverlays() 短暂返回 false；
            // 始终优先通过在线的无障碍服务（具备 Android 官方后台拉起豁免）或应用上下文直接拉起「详细记账抽屉」，
            // 仅在 950ms 确实未站稳前台时才退化为顶部小悬浮条兜底！
            scheduleLaunchOnMain(app, active, prefs, delayMs, isRetry = false)
        }
    }

    fun launchConfirmFromBanner(ctx: Context, intent: Intent) {
        startConfirmActivityBestEffort(ctx.applicationContext, intent)
    }

    private fun startConfirmActivityBestEffort(app: Context, intent: Intent): Boolean {
        val a11ySvc = BillOverlayBanner.getAccessibilityService()
        if (a11ySvc != null) {
            val ok = runCatching {
                a11ySvc.startActivity(intent)
                true
            }.getOrElse { t ->
                AppLog.d(app, "bill", "通过无障碍上下文拉起详细记账抽屉异常，回退应用上下文", t)
                false
            }
            if (ok) return true
        }
        return runCatching {
            app.startActivity(intent)
            true
        }.getOrElse { t ->
            AppLog.d(app, "bill", "拉起详细记账抽屉异常", t)
            false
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
            if (!active.forcePopup && !BillRepo.get(app).isPendingStillOpen(active.pending.id)) return@Runnable

            val attempted = startConfirmActivityBestEffort(app, active.intent)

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
                            "已暂存并直拉详细记账抽屉（${active.pending.sourceTag}）"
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
                    logMsg = "详细记账抽屉拉起失败，已弹系统悬浮条/通知并暂存主界面"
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
            if (!active.forcePopup && !BillRepo.get(app).isPendingStillOpen(active.pending.id)) return@Runnable
            if (!active.shown) {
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
            // 复用单一通知槽位（41001），避免一笔或连续支付在通知栏堆叠多个旧弹窗导致误点重复记账
            val pi = PendingIntent.getActivity(
                ctx,
                NOTIF_ID_BILL_CAPTURE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(ctx, CHANNEL_ID)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(ctx)
            }
            val pendingCount = BillRepo.get(ctx.applicationContext).loadPendingBills().size
            val chLabel = BillMoney.channelLabel(pending.channel)
            val body = buildString {
                append("$chLabel${pending.sourceTag} ${BillMoney.format(pending.amountCents)}")
                if (pending.merchant.isNotBlank()) append(" · ${pending.merchant}")
                if (pendingCount > 1) append("（共${pendingCount}笔待确认）") else append("（已暂存，点击立即分类）")
            }
            val n = builder
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("记一笔 · 待确认支出")
                .setContentText(body)
                .setAutoCancel(true)
                .setOnlyAlertOnce(false)
                .setContentIntent(pi)
                .addExtras(Bundle().apply { putString(EXTRA_PENDING_ID, pending.id) })
                .build()
            nm.notify(NOTIF_ID_BILL_CAPTURE, n)
        } catch (t: Throwable) {
            AppLog.d(ctx, "bill", "发送降级通知失败", t)
        }
    }
}

/** 主力捕获服务：监听微信、支付宝与可选银行/短信支出通知（支持折叠消息逐行读取 + 掉线自愈重连） */
class BillNotificationListener : NotificationListenerService() {

    private val cachedPrefs by lazy { BillPrefs(applicationContext) }
    private val recentNotifFingerprints = LinkedHashMap<String, Long>()

    @Synchronized
    private fun isDuplicateNotification(notificationId: String, raw: String): Boolean {
        val now = SystemClock.elapsedRealtime()
        val it = recentNotifFingerprints.entries.iterator()
        while (it.hasNext()) {
            if (now - it.next().value > 120_000L) it.remove()
        }
        // 微信折叠通知（如 [4条]微信支付: 已支付¥0.01）在其他消息到来时会用原 when/原文重复重发，直接去重过滤
        val fingerprint = "$notificationId|$raw"
        if (fingerprint in recentNotifFingerprints) return true
        recentNotifFingerprints[fingerprint] = now
        return false
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        runCatching { BillScreenshotObserver.syncRegistration(applicationContext) }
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

        val notification = sbn.notification ?: return
        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val expandedTitle = extras.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString().orEmpty()
        val expandedText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty()
        val ticker = notification.tickerText?.toString().orEmpty()
        val textLines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.mapNotNull { it?.toString()?.trim()?.takeIf { s -> s.isNotEmpty() } }
            .orEmpty()

        val headings = "$title\n$expandedTitle"
        fun isPaymentText(body: String): Boolean = pkg != BillTextParser.PKG_WECHAT ||
            BillTextParser.isWeChatPaymentNotification(headings, body, subText)

        // 折叠通知可能混入聊天，只将付款行传入解析和诊断日志。
        val payLines = textLines.filter(::isPaymentText)
        val payText = isPaymentText("$expandedText\n$text")
        val payTicker = ticker.takeIf { it.isNotBlank() && isPaymentText(it) }.orEmpty()
        if (!payText && payLines.isEmpty() && payTicker.isEmpty()) return

        val raw = if (payText) {
            listOf(title, expandedTitle, expandedText, text, subText, payLines.lastOrNull().orEmpty(), payTicker)
                .filter(String::isNotBlank).distinct().joinToString(" | ")
        } else {
            payLines.lastOrNull() ?: payTicker
        }

        // 拦截微信折叠组刷新导致的旧通知重复投递，杜绝一笔消费连弹多个弹窗
        val notifWhen = notification.`when`.takeIf { it > 0L } ?: sbn.postTime
        val notificationId = "${sbn.key}|$notifWhen"
        if (isDuplicateNotification(notificationId, raw)) return

        val parsed = BillTextParser.parseNotification(
            pkg = pkg,
            title = title,
            text = text.takeIf { payText }.orEmpty(),
            lines = payLines,
            subText = subText,
            ticker = payTicker,
            prefs = prefs,
            expandedTitle = expandedTitle,
            expandedText = expandedText.takeIf { payText }.orEmpty()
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
            sourceTag = parsed.sourceTag,
            detailKey = BillOcrEngine.resultDetailKey(raw),
            notificationId = notificationId,
            notificationTime = notification.`when`.takeIf { it > 0L }
        )
    }
}

/** 无障碍页面识别服务：严格隔离聊天页 + 3 次有界重试扫描 + Android 11+ 自绘页内存级 OCR 补全与分步诊断 */
class BillAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var isServiceAlive: Boolean = false
            private set

        @Volatile
        var hasScreenshotCapability: Boolean = false
            private set

        @Volatile
        private var isConfirmSheetVisible: Boolean = false

        private val resultGuard = BillResultGuard()

        @Volatile
        private var liveInstanceRef: WeakReference<BillAccessibilityService>? = null

        // 3 次初始有界重试（120ms -> 1180ms -> 2260ms，首帧极速扫描且间隔 >1010ms 避开系统 1 秒截屏限频）
        private val RETRY_DELAYS_MS = longArrayOf(120L, 1180L, 2260L)
        // 检测到 FLAG_SECURE 密码黑屏窗后，每 1.02 秒守候，且窗口一变立即抢跑触发（最长 20 秒，退回聊天/切走/锁屏秒停）
        private const val SECURE_WATCH_INTERVAL_MS = 1_020L
        private const val SECURE_WATCH_MAX_TICKS = 20
        /** 捕获成功后暂停扫描并记住结果，前后台切换不会清除记录。 */
        fun notifyExternalPaymentCaptured(channel: String, amountCents: Long, detailKey: String) {
            val now = System.currentTimeMillis()
            resultGuard.remember(channel, amountCents, detailKey)
            liveInstanceRef?.get()?.onExternalPaymentCaptured(now, channel)
        }

        fun setConfirmSheetVisible(visible: Boolean) {
            isConfirmSheetVisible = visible
        }

        private fun isResultSuppressed(channel: String, amountCents: Long, detailKey: String): Boolean =
            resultGuard.matches(channel, amountCents, detailKey)

        /** 检查当前前台激活窗口是否仍为微信/支付宝（防止用户划回桌面时被 onConfirmBuriedEarly 误重拉） */
        fun isPaymentAppCurrentlyForeground(): Boolean {
            val svc = liveInstanceRef?.get() ?: return false
            val pkg = svc.activePackage()
            return pkg == BillTextParser.PKG_WECHAT || pkg == BillTextParser.PKG_ALIPAY ||
                (pkg == BillTextParser.PKG_TAOBAO && SystemClock.elapsedRealtime() < svc.taobaoForegroundUntil)
        }
    }

    private fun activePackage(): String? = runCatching {
        val root = rootInActiveWindow ?: return@runCatching null
        try {
            root.packageName?.toString()
        } finally {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                @Suppress("DEPRECATION")
                root.recycle()
            }
        }
    }.getOrNull()

    private val cachedPrefs by lazy { BillPrefs(applicationContext) }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val pendingScanRunnables = mutableListOf<Runnable>()
    private var secureWatchRunnable: Runnable? = null
    private var secureWatchTicks = 0
    private var secureWatchBlackFrames = 0
    private var secureWatchTargetPkg = ""
    private var secureWatchShortCls = ""
    private var currentRetryGen = 0L
    private val redPacketSession = RedPacketSendSession()
    private var taobaoCheckoutUntil = 0L
    private var taobaoForegroundUntil = 0L
    private var taobaoAlipay = false
    private var taobaoScan: Runnable? = null
    private var currentWindowId = -1
    @Volatile
    private var currentPkg = ""
    @Volatile
    private var currentActivityClass = ""
    private var lastDiagLogAt = 0L
    @Volatile
    private var lastOcrDiagAt = 0L
    @Volatile
    private var lastShotFailLogAt = 0L
    @Volatile
    private var lastDispatchedAt = 0L
    @Volatile
    private var lastA11yOcrAt = 0L

    private val standaloneAmountRegex = Regex("^[¥￥]?\\s*([0-9]{1,6}(?:,[0-9]{3})*\\.[0-9]{2})\\s*元?$")
    private val explicitCurrencyAmountRegex = Regex("[¥￥]\\s*([0-9]{1,6}(?:,[0-9]{3})*\\.[0-9]{2})(?![0-9])")
    private val currencySymbolOnly = setOf("¥", "￥")
    private val plainNumberRegex = Regex("^([0-9]{1,7}(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)$")
    // 兼容微信新旧版本：「待张三确认收款」、「待张三收款 / 待朋友收款」与「<对方昵称>已收款」
    private val waitReceiverRegex = Regex("待([^\\s，,。]{1,20}?)(?:确认)?收款")
    private val recipientAcceptedRegex = Regex("([^\\s，,。]{1,20}?)已收款")
    private val transferToRegex = Regex("(?:转给|转账给)\\s*(.{1,20})")

    override fun onServiceConnected() {
        super.onServiceConnected()
        liveInstanceRef = WeakReference(this)
        isServiceAlive = true
        hasScreenshotCapability = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            (serviceInfo?.capabilities?.and(AccessibilityServiceInfo.CAPABILITY_CAN_TAKE_SCREENSHOT) ?: 0) != 0
        } else {
            false
        }
        BillOverlayBanner.attachAccessibilityService(this)
        // 后台预热 ML Kit 中文 OCR 模型，避免首次微信转账冷启动卡顿
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && cachedPrefs.autoCaptureEnabled &&
            cachedPrefs.a11yEnabled && cachedPrefs.a11yOcrAssist
        ) BillOcrEngine.warmUpAsync()
    }

    override fun onDestroy() {
        taobaoScan?.let(mainHandler::removeCallbacks)
        cancelScheduledScans()
        stopSecurePayWatcher(logIfAllBlack = false)
        redPacketSession.clear()
        liveInstanceRef = null
        isServiceAlive = false
        hasScreenshotCapability = false
        BillOverlayBanner.attachAccessibilityService(null)
        currentActivityClass = ""
        currentPkg = ""
        super.onDestroy()
    }

    private fun onExternalPaymentCaptured(now: Long, channel: String) {
        lastDispatchedAt = now
        mainHandler.post {
            val elapsed = SystemClock.elapsedRealtime()
            if (channel == BillRecord.CHANNEL_ALIPAY && elapsed < taobaoCheckoutUntil) {
                taobaoForegroundUntil = elapsed + 5_000L
                taobaoCheckoutUntil = 0L
            }
            cancelScheduledScans()
            stopSecurePayWatcher(logIfAllBlack = false)
        }
    }

    private fun cancelScheduledScans() {
        for (r in pendingScanRunnables) {
            mainHandler.removeCallbacks(r)
        }
        pendingScanRunnables.clear()
    }

    private fun startSecurePayWatcherOnMain(app: Context, pkg: String, shortCls: String) {
        if (isChatOrNonPaymentScreen(currentPkg, currentActivityClass)) return
        if (isCaptureCoolingDown(pkg)) return
        if (secureWatchRunnable != null) {
            // 已在等待密码窗关闭，无需重置计数器，继续平滑监测
            secureWatchShortCls = shortCls
            return
        }
        secureWatchTicks = 0
        secureWatchBlackFrames = 1
        secureWatchTargetPkg = pkg
        secureWatchShortCls = shortCls
        scheduleNextSecureWatchTick(app)
    }

    private fun scheduleNextSecureWatchTick(app: Context) {
        secureWatchRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable {
            secureWatchRunnable = null
            runSecureWatchTick(app)
        }
        secureWatchRunnable = r
        mainHandler.postDelayed(r, SECURE_WATCH_INTERVAL_MS)
    }

    private fun stopSecurePayWatcher(logIfAllBlack: Boolean) {
        secureWatchRunnable?.let { mainHandler.removeCallbacks(it) }
        secureWatchRunnable = null
        val blackCount = secureWatchBlackFrames
        val cls = secureWatchShortCls
        val pkg = secureWatchTargetPkg
        secureWatchTicks = 0
        secureWatchBlackFrames = 0
        secureWatchTargetPkg = ""
        secureWatchShortCls = ""
        if (logIfAllBlack && blackCount >= 2 && System.currentTimeMillis() - lastDispatchedAt > 5_000L) {
            val now = System.currentTimeMillis()
            if (now - lastOcrDiagAt > 5_000L) {
                lastOcrDiagAt = now
                val ch = if (pkg == BillTextParser.PKG_WECHAT) BillRecord.CHANNEL_WECHAT else BillRecord.CHANNEL_ALIPAY
                BillRepo.get(applicationContext).appendCaptureLog(
                    BillCaptureLogEntry(
                        now,
                        "无障碍OCR",
                        ch,
                        "[$cls] 观察${blackCount}帧均为FLAG_SECURE黑屏",
                        0L,
                        "",
                        "支付/转账页全程防截屏保护，离开前未露出可识图画面"
                    )
                )
            }
        }
    }

    private fun runSecureWatchTick(app: Context) {
        val prefs = cachedPrefs
        val targetPkg = secureWatchTargetPkg
        if (targetPkg.isEmpty() || !prefs.allowsAccessibilityCapture(targetPkg) || !prefs.a11yOcrAssist) {
            stopSecurePayWatcher(logIfAllBlack = false)
            return
        }
        if (!Scheduler.isScreenOn(app) || isConfirmSheetVisible || isCaptureCoolingDown(targetPkg)) {
            stopSecurePayWatcher(logIfAllBlack = false)
            return
        }
        if (isChatOrNonPaymentScreen(currentPkg, currentActivityClass) ||
            (currentActivityClass.isNotEmpty() && !isKnownPaymentResultActivity(targetPkg, currentActivityClass))
        ) {
            stopSecurePayWatcher(logIfAllBlack = false)
            return
        }
        // 若用户按 Home 或切去了其他 App，立刻停止等待，绝不截其他应用的屏！
        if (activePackage() != targetPkg) {
            stopSecurePayWatcher(logIfAllBlack = false)
            return
        }

        secureWatchTicks += 1
        if (secureWatchTicks > SECURE_WATCH_MAX_TICKS) {
            stopSecurePayWatcher(logIfAllBlack = true)
            return
        }

        val cls = currentActivityClass.substringAfterLast('.').ifEmpty { secureWatchShortCls.ifEmpty { "PayPage" } }
        // 若取消支付后界面已退回聊天页/相册选图页/未付款输金额页（哪怕类名没刷新），先靠零开销节点树立刻识别并停掉守候！
        val redPacketPage = targetPkg == BillTextParser.PKG_WECHAT && WeChatRedPacket.isSendActivity(cls)
        val probeTexts = collectPackageTexts(targetPkg)
        if (probeTexts.isNotEmpty()) {
            val probeMerged = mergeCurrencyNodes(probeTexts)
            if (targetPkg == BillTextParser.PKG_WECHAT && observeRedPacketScreen(app, probeMerged, redPacketPage)) return
            observeNewPayment(targetPkg, probeMerged, redPacketPage)
            val hasRealResult = probeMerged.any { it.contains("支付成功") || it.contains("付款成功") || it.contains("交易成功") } ||
                hasTransferResultMarker(probeMerged)
            val returnedToNonResult = !hasRealResult && (
                probeMerged.any {
                    it.contains("按住 说话") || it.contains("按住说话") || it == "通讯录" || it == "发现" ||
                        it.contains("拍摄照片") || it.contains("所有图片") || it.contains("发消息")
                } || isPrePayInputLines(probeMerged) || (redPacketPage && WeChatRedPacket.isSendForm(probeMerged))
            )
            if (returnedToNonResult) {
                stopSecurePayWatcher(logIfAllBlack = false)
                return
            }
        }

        // 复用探针已采集的节点树直接做零开销匹配，避免同一帧二次遍历 IPC 节点树
        val redPacketInProgress = targetPkg == BillTextParser.PKG_WECHAT && redPacketSession.current(SystemClock.uptimeMillis()) != null
        val hitByNodes = !redPacketInProgress && tryScanNodesOnce(app, targetPkg, cls, probeTexts)
        if (hitByNodes) {
            stopSecurePayWatcher(logIfAllBlack = false)
            return
        }
        triggerInMemoryOcrAssist(app, cls, targetPkg, nodesCount = probeTexts.size, fromSecureWatcher = true)
        scheduleNextSecureWatchTick(app)
    }

    private fun isChatOrNonPaymentScreen(pkg: String, cls: String): Boolean {
        if (cls.isEmpty()) return false
        if (pkg == BillTextParser.PKG_WECHAT) {
            // 严格隔离聊天页/主页/朋友圈/通讯录/相册选图/扫一扫相机及所有历史详情页（RemittanceDetailUI/DetailUI），
            // 确保自动转账识别仅在第一次刚付完款的结果页触发；已完成/历史转账需主动截图才会识别
            return cls.contains("LauncherUI") ||
                cls.contains("ChattingUI") ||
                cls.contains("Conversation") ||
                cls.contains("SnsTimeLineUI") ||
                cls.contains("SnsComment") ||
                cls.contains("RemittanceDetailUI") ||
                cls.contains("DetailUI") ||
                (cls.contains("Chat") && !cls.contains("Remittance")) ||
                cls.contains("ContactInfoUI") ||
                cls.contains("SelectContact") ||
                cls.contains("FTSMainUI") ||
                cls.contains("BizTimeLineUI") ||
                cls.contains("FinderHomeUI") ||
                cls.contains("Gallery") ||
                cls.contains("Album") ||
                cls.contains("ImagePreview") ||
                cls.contains("ScanUI") ||
                cls.contains("CaptureUI") ||
                cls.contains("Camera") ||
                cls.contains("WebViewUI")
        }
        return false
    }

    private fun isKnownPaymentResultActivity(pkg: String, cls: String): Boolean {
        if (cls.isEmpty()) return false
        return if (pkg == BillTextParser.PKG_WECHAT) {
            WeChatRedPacket.isSendActivity(cls) ||
                cls.contains("Remittance") ||
                cls.contains("Wallet") ||
                cls.contains("UIPageFragmentActivity") ||
                cls.contains("Flutter") ||
                cls.contains("Pay") ||
                cls.contains("Kinda") ||
                cls.contains("kinda") ||
                cls.contains("OrderInfo") ||
                cls.contains("Transfer") ||
                cls.contains("Trans") ||
                cls.contains("Busi") ||
                cls.contains("Offline") ||
                cls.contains("F2F")
        } else {
            cls.contains("MspContainer") ||
                cls.contains("Transfer") ||
                cls.contains("Pay") ||
                cls.contains("Cashier") ||
                cls.contains("NebulaActivity")
        }
    }

    private fun isPaymentFlowActive(pkg: String, cls: String): Boolean {
        if (isChatOrNonPaymentScreen(pkg, cls)) return false
        // 仅允许已知的支付/转账结果容器触发实时内存 OCR，绝不对相册选图(GalleryEntryUI)或扫码输金额混淆页(k2/u3)误触发！
        return isKnownPaymentResultActivity(pkg, cls)
    }

    /** Android 11+ 微信自绘转账/支付页读不到文字节点时，直接在内存中做一次本地 OCR（绝不落盘、绝不碰聊天页） */
    private fun triggerInMemoryOcrAssist(
        app: Context,
        shortCls: String,
        expectedPkg: String,
        nodesCount: Int = -1,
        fromSecureWatcher: Boolean = false
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        fun canUseOcr() = cachedPrefs.a11yOcrAssist && canScanPaymentScreen(expectedPkg)
        if (!canUseOcr()) return
        val capturedClass = currentActivityClass
        val redAttempt = if (expectedPkg == BillTextParser.PKG_WECHAT) redPacketSession.current(SystemClock.uptimeMillis()) else null
        val now = System.currentTimeMillis()
        // Android 11+ 系统对 takeScreenshot 限频为 1000ms/次，贴合 1010ms 冷却兼顾极速与零拒拍
        if (isCaptureCoolingDown(expectedPkg) || now - lastA11yOcrAt < 1_010L) return
        lastA11yOcrAt = now
        val ch = if (expectedPkg == BillTextParser.PKG_WECHAT) BillRecord.CHANNEL_WECHAT else BillRecord.CHANNEL_ALIPAY
        runCatching {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                AppExecutors.bg,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        val hwBuf = screenshot.hardwareBuffer
                        try {
                            if (!canUseOcr() || currentActivityClass != capturedClass) return
                            if (isConfirmSheetVisible || isCaptureCoolingDown(expectedPkg)) return
                            hasScreenshotCapability = true
                            val hwBmp = Bitmap.wrapHardwareBuffer(hwBuf, screenshot.colorSpace) ?: return
                            val softBmp = try {
                                hwBmp.copy(Bitmap.Config.ARGB_8888, false)
                            } finally {
                                hwBmp.recycle()
                            } ?: return
                            try {
                                val ocrRaw = BillOcrEngine.recognizeBitmapFastSync(softBmp, maxDim = 960)
                                if (!canUseOcr() || currentActivityClass != capturedClass) return
                                if (expectedPkg == BillTextParser.PKG_WECHAT &&
                                    redPacketSession.current(SystemClock.uptimeMillis())?.id != redAttempt?.id
                                ) return

                                // 核心突破：若整页黑屏仅露出顶部状态栏时间（如 "9:02"），说明正处于微信 FLAG_SECURE 支付密码窗！
                                // 立即切入「等待密码窗退场」轻量守候模式（1.02s/次 + 窗口一变立即抢跑，最长20秒），待输完密码露出结果页瞬间捕获！
                                if (BillOcrEngine.isSecureBlackScreenOcr(ocrRaw)) {
                                    mainHandler.post {
                                        if (fromSecureWatcher && secureWatchRunnable != null) {
                                            secureWatchBlackFrames += 1
                                        } else {
                                            startSecurePayWatcherOnMain(app, expectedPkg, shortCls)
                                        }
                                    }
                                    return
                                }

                                val nonBlankOcr = ocrRaw.orEmpty()
                                if (redAttempt != null) {
                                    val lines = nonBlankOcr.lines().map(String::trim).filter(String::isNotEmpty)
                                    mainHandler.post {
                                        if (canUseOcr() && currentActivityClass == capturedClass &&
                                            redPacketSession.current(SystemClock.uptimeMillis())?.id == redAttempt.id
                                        ) {
                                            observeRedPacketScreen(app, lines, WeChatRedPacket.isSendActivity(shortCls), source = "无障碍OCR")
                                        }
                                    }
                                    return
                                }
                                val parsed = BillOcrEngine.parseOcrText(
                                    nonBlankOcr,
                                    strictLiveMode = true,
                                    redPacketSenderActivity = expectedPkg == BillTextParser.PKG_WECHAT &&
                                        WeChatRedPacket.isSendActivity(shortCls)
                                )
                                if (parsed == null) {
                                    mainHandler.post {
                                        if (fromSecureWatcher) secureWatchBlackFrames = 0
                                    }
                                    // 仅在支付/转账流程的非输入页输出节流诊断（带节点数），绝不记录聊天页
                                    val tNow = System.currentTimeMillis()
                                    if (!BillOcrEngine.isPrePaymentInputText(nonBlankOcr) && tNow - lastOcrDiagAt > 5_000L) {
                                        lastOcrDiagAt = tNow
                                        val nodeTag = if (nodesCount >= 0) "|nodes=$nodesCount" else ""
                                        BillRepo.get(app).appendCaptureLog(
                                            BillCaptureLogEntry(
                                                tNow,
                                                "无障碍OCR",
                                                ch,
                                                "[$shortCls$nodeTag] ${nonBlankOcr.replace('\n', ' ').take(100)}",
                                                0L,
                                                "",
                                                "内存OCR已识图但未命中支出/转账规则"
                                            )
                                        )
                                    }
                                    return
                                }
                                // 若同一张支付结果页刚刚已经弹出并处理过该金额（用户关掉抽屉回到结果页），绝不再二次弹窗！
                                if (isResultSuppressed(ch, parsed.amountCents, parsed.detailKey)) {
                                    mainHandler.post {
                                        cancelScheduledScans()
                                        stopSecurePayWatcher(logIfAllBlack = false)
                                    }
                                    return
                                }
                                lastDispatchedAt = System.currentTimeMillis()
                                mainHandler.post {
                                    cancelScheduledScans()
                                    stopSecurePayWatcher(logIfAllBlack = false)
                                }
                                BillCaptureDispatcher.dispatch(
                                    ctx = app,
                                    source = "无障碍OCR",
                                    channel = ch,
                                    amountCents = parsed.amountCents,
                                    merchant = parsed.merchant,
                                    rawText = "[$shortCls] ${parsed.rawSnippet}".take(120),
                                    sourceTag = parsed.sourceTag,
                                    detailKey = parsed.detailKey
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
                        val tNow = System.currentTimeMillis()
                        if (errorCode == ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS) {
                            hasScreenshotCapability = false
                            if (tNow - lastShotFailLogAt > 10_000L) {
                                lastShotFailLogAt = tNow
                                BillRepo.get(app).appendCaptureLog(
                                    BillCaptureLogEntry(
                                        tNow,
                                        "无障碍OCR",
                                        ch,
                                        "[$shortCls] takeScreenshot code=$errorCode",
                                        0L,
                                        "",
                                        "无障碍截屏能力未激活，请去系统无障碍关一次再重开"
                                    )
                                )
                            }
                        } else if (errorCode != ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT && tNow - lastShotFailLogAt > 10_000L) {
                            lastShotFailLogAt = tNow
                            AppLog.d(app, "bill_ocr", "无障碍内存OCR截屏跳过(code=$errorCode, cls=$shortCls)")
                        }
                    }
                }
            )
        }.onFailure { t ->
            AppLog.d(app, "bill_ocr", "调用 takeScreenshot 异常", t)
        }
    }

    private fun handleTaobaoPayment(event: AccessibilityEvent) {
        val pkg = BillTextParser.PKG_TAOBAO
        if (!cachedPrefs.allowsAccessibilityCapture(pkg)) {
            taobaoCheckoutUntil = 0L
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            val labels = event.text.map(CharSequence::toString) + event.contentDescription?.toString().orEmpty()
            val clickLabels = if (labels.any(String::isNotBlank)) labels else {
                val node = event.source ?: return
                try {
                    listOfNotNull(node.text?.toString(), node.contentDescription?.toString())
                } finally {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                        @Suppress("DEPRECATION")
                        node.recycle()
                    }
                }
            }
            val action = clickLabels.firstOrNull { PaymentReceipts.checkoutClick.matches(it.trim()) }
            if (action != null) {
                taobaoCheckoutUntil = now + 120_000L
                taobaoAlipay = action.contains("支付宝") || collectPackageTexts(pkg, event.windowId)
                    .any { it.trim() in setOf("付款方式：支付宝", "支付方式：支付宝", "支付宝（已选中）") }
                resultGuard.beginPayment(BillRecord.CHANNEL_ALIPAY)
            } else if (clickLabels.any { it == "取消支付" || it == "放弃付款" }) {
                taobaoCheckoutUntil = 0L
            }
            return
        }
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            event.eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) return
        // 淘宝内嵌的支付宝收银台可能没有可读的提交按钮。
        val cls = event.className?.toString().orEmpty()
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            (cls.contains("MspContainer") || cls.contains("Alipay") && cls.contains("Cashier"))) {
            taobaoCheckoutUntil = now + 120_000L
            taobaoAlipay = true
        }
        if (now >= taobaoCheckoutUntil || taobaoScan != null) return
        taobaoScan = Runnable {
            taobaoScan = null
            if (SystemClock.elapsedRealtime() >= taobaoCheckoutUntil || !cachedPrefs.allowsAccessibilityCapture(pkg)) return@Runnable
            val lines = collectPackageTexts(pkg)
            if (lines.isEmpty()) return@Runnable
            if (lines.any { it == "支付宝收银台" || it == "支付宝收款台" } &&
                lines.any { it == "确认付款" || it == "立即付款" }) taobaoAlipay = true
            val receipt = PaymentReceipts.taobao(PaymentReceipts.lines(lines.joinToString("\n")), taobaoAlipay) ?: return@Runnable
            taobaoCheckoutUntil = 0L
            taobaoForegroundUntil = SystemClock.elapsedRealtime() + 5_000L
            if (!isResultSuppressed(receipt.channel, receipt.amountCents, receipt.detailKey)) {
                BillCaptureDispatcher.dispatch(applicationContext, "无障碍", receipt.channel, receipt.amountCents,
                    receipt.merchant, receipt.rawSnippet, receipt.sourceTag, detailKey = receipt.detailKey)
            }
        }.also { mainHandler.postDelayed(it, 80L) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == BillTextParser.PKG_TAOBAO) {
            handleTaobaoPayment(event)
            return
        }
        if (pkg != BillTextParser.PKG_WECHAT && pkg != BillTextParser.PKG_ALIPAY) return
        if (pkg == BillTextParser.PKG_ALIPAY && SystemClock.elapsedRealtime() < taobaoCheckoutUntil &&
            isKnownPaymentResultActivity(pkg, event.className?.toString().orEmpty())) {
            taobaoAlipay = true
        }

        // 记录窗口切换到微信/支付宝内部任意真实页面（过滤纯布局容器与瞬时弹窗/浮层，避免覆盖 currentActivityClass 或误清防复弹锁）
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val cls = event.className?.toString().orEmpty()
            val isTransientOrContainer = cls.startsWith("android.widget.") ||
                cls.startsWith("android.view.") ||
                cls == "android.app.Dialog" ||
                cls == "android.app.AlertDialog" ||
                cls.startsWith("androidx.appcompat.app.AlertDialog") ||
                cls.startsWith("androidx.recyclerview.") ||
                cls.startsWith("androidx.viewpager.") ||
                cls.startsWith("androidx.constraintlayout.") ||
                cls.startsWith("androidx.core.") ||
                cls.contains(".dialog.") ||
                cls.endsWith("Dialog") ||
                cls.endsWith("PopupWindow")
            if (cls.isNotEmpty() && !isTransientOrContainer) {
                currentActivityClass = cls
                currentPkg = pkg
                currentWindowId = event.windowId
            }
        }

        val app = applicationContext
        val prefs = cachedPrefs
        if (!prefs.allowsAccessibilityCapture(pkg)) return
        if (!Scheduler.isScreenOn(app)) return

        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                if (pkg == BillTextParser.PKG_WECHAT) handleRedPacketClick(event)
                return
            }
            AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED -> {
                if (pkg == BillTextParser.PKG_WECHAT && event.className?.toString() == "android.widget.Toast" &&
                    event.parcelableData !is Notification
                ) {
                    handleRedPacketToast(app, event.text.map { it.toString() }, event.eventTime)
                }
                return
            }
        }

        // 聊天页、历史详情页及相册等停止扫描，切走页面时保留已处理的结果。
        if (isChatOrNonPaymentScreen(pkg, currentActivityClass)) {
            if (pkg == BillTextParser.PKG_WECHAT) redPacketSession.leavePayment(SystemClock.uptimeMillis())
            cancelScheduledScans()
            stopSecurePayWatcher(logIfAllBlack = false)
            return
        }
        if (currentActivityClass.isNotEmpty() && !isKnownPaymentResultActivity(pkg, currentActivityClass)) {
            stopSecurePayWatcher(logIfAllBlack = false)
        }

        if (pkg == BillTextParser.PKG_WECHAT && event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            redPacketSession.current(SystemClock.uptimeMillis()) != null && canScanPaymentScreen(pkg)
        ) {
            val lines = event.text.map { it.toString().trim() }
            if (WeChatRedPacket.hasCompletion(lines, allowPaymentStatus = true) &&
                observeRedPacketScreen(app, lines, WeChatRedPacket.isSendActivity(currentActivityClass))
            ) return
        }

        // 确认抽屉正在前台或刚捕获 5 秒冷却期内直接跳过
        if (isConfirmSheetVisible || isCaptureCoolingDown(pkg)) return

        // 若已在「等待密码窗退场」守候循环中：一旦窗口状态切换且距上次截屏已满 1 秒，立刻抢跑触发检测，不必傻等剩余定时！
        if (secureWatchRunnable != null) {
            val sinceLastShot = System.currentTimeMillis() - lastA11yOcrAt
            if (sinceLastShot >= 1_010L) {
                secureWatchRunnable?.let { mainHandler.removeCallbacks(it) }
                val immediateDelay = if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) 0L else 80L
                val r = Runnable {
                    secureWatchRunnable = null
                    runSecureWatchTick(app)
                }
                secureWatchRunnable = r
                if (immediateDelay == 0L) r.run() else mainHandler.postDelayed(r, immediateDelay)
            }
            return
        }

        // 尾沿防抖 + 3 次有界重试：先在 120ms 扫第一帧，若遇转圈/延迟渲染再自动补扫 1180ms / 2260ms，命中即停
        cancelScheduledScans()
        currentRetryGen += 1L
        val gen = currentRetryGen
        scheduleAttempt(app, prefs, pkg, currentActivityClass, attemptIdx = 0, gen = gen, delayMs = RETRY_DELAYS_MS[0])
    }

    private fun scheduleAttempt(
        app: Context,
        prefs: BillPrefs,
        pkg: String,
        clsSnapshot: String,
        attemptIdx: Int,
        gen: Long,
        delayMs: Long
    ) {
        lateinit var r: Runnable
        r = Runnable {
            pendingScanRunnables.remove(r)
            performWindowScan(app, prefs, pkg, clsSnapshot, attemptIdx, gen)
        }
        pendingScanRunnables.add(r)
        mainHandler.postDelayed(r, delayMs)
    }

    private fun canScanPaymentScreen(pkg: String): Boolean =
        cachedPrefs.allowsAccessibilityCapture(pkg) && currentPkg == pkg && isPaymentFlowActive(pkg, currentActivityClass) && activePackage() == pkg

    private fun isCaptureCoolingDown(pkg: String): Boolean =
        System.currentTimeMillis() - lastDispatchedAt < 5_000L &&
            !(pkg == BillTextParser.PKG_WECHAT && redPacketSession.current(SystemClock.uptimeMillis()) != null)

    private fun handleRedPacketClick(event: AccessibilityEvent) {
        if (currentPkg != BillTextParser.PKG_WECHAT) return
        val labels = event.text.map { it.toString() } + event.contentDescription?.toString().orEmpty()
        if (labels.any { it == "取消支付" || it == "取消付款" } &&
            isPaymentFlowActive(currentPkg, currentActivityClass)
        ) {
            redPacketSession.clear()
            return
        }
        if (!WeChatRedPacket.isSendActivity(currentActivityClass) || !WeChatRedPacket.isSendClick(labels)) return
        val lines = mergeCurrencyNodes(collectPackageTexts(BillTextParser.PKG_WECHAT, expectedWindowId = event.windowId))
        val amount = WeChatRedPacket.draftAmount(lines)
        if (redPacketSession.start(event.windowId, amount, event.eventTime.takeIf { it > 0L } ?: SystemClock.uptimeMillis())) {
            resultGuard.beginPayment(BillRecord.CHANNEL_WECHAT)
        }
    }

    private fun handleRedPacketToast(app: Context, lines: List<String>, eventTime: Long) {
        val now = SystemClock.uptimeMillis()
        val attempt = redPacketSession.current(now) ?: return
        if (eventTime > 0L && eventTime < attempt.startedAt) return
        if (WeChatRedPacket.hasFailure(lines)) {
            redPacketSession.clear()
            return
        }
        val paymentContext = canScanPaymentScreen(BillTextParser.PKG_WECHAT) ||
            (redPacketSession.sawAuthorization(now) && activePackage() == BillTextParser.PKG_WECHAT)
        if (WeChatRedPacket.hasCompletion(lines, allowPaymentStatus = paymentContext)) {
            finishRedPacket(app, attempt, lines, "无障碍")
        }
    }

    private fun observeRedPacketScreen(
        app: Context,
        lines: List<String>,
        senderScreen: Boolean,
        source: String = "无障碍"
    ): Boolean {
        val now = SystemClock.uptimeMillis()
        if (WeChatRedPacket.hasFailure(lines) && redPacketSession.current(now) != null) {
            redPacketSession.clear()
            stopSecurePayWatcher(logIfAllBlack = false)
            return true
        }
        if (WeChatRedPacket.isAuthorizationScreen(lines)) {
            redPacketSession.observeAuthorization(now)
        } else if (senderScreen && WeChatRedPacket.isSendForm(lines)) {
            redPacketSession.observeForm(currentWindowId, WeChatRedPacket.draftAmount(lines), now)
        }
        val attempt = redPacketSession.current(now) ?: return false
        if (!WeChatRedPacket.hasCompletion(lines, allowPaymentStatus = true) &&
            WeChatRedPacket.parseCompletedScreen(lines, senderActivity = true) == null
        ) return false
        finishRedPacket(app, attempt, lines, source)
        return true
    }

    private fun finishRedPacket(app: Context, attempt: RedPacketSendSession.Attempt, lines: List<String>, source: String) {
        val displayedAmount = WeChatRedPacket.parseCompletedScreen(lines, senderActivity = true)
        val completed = redPacketSession.takeCompleted(attempt.id, displayedAmount, SystemClock.uptimeMillis()) ?: return
        cancelScheduledScans()
        stopSecurePayWatcher(logIfAllBlack = false)
        val detail = BillOcrEngine.resultDetailKey(lines.joinToString(" ")).ifEmpty { "red-packet:${completed.id}" }
        BillCaptureDispatcher.dispatch(
            ctx = app,
            source = source,
            channel = BillRecord.CHANNEL_WECHAT,
            amountCents = completed.cents,
            merchant = WeChatRedPacket.LABEL,
            rawText = "微信红包已确认发送",
            sourceTag = WeChatRedPacket.LABEL,
            detailKey = detail
        )
    }

    private fun collectPackageTexts(pkg: String, expectedWindowId: Int? = null): ArrayList<String> {
        val texts = ArrayList<String>(64)
        val activeRoot = rootInActiveWindow
        if (activeRoot != null) {
            try {
                if (activeRoot.packageName?.toString() == pkg && (expectedWindowId == null || expectedWindowId == activeRoot.windowId)) {
                    collectTexts(activeRoot, texts, 0)
                }
            } finally {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    @Suppress("DEPRECATION")
                    runCatching { activeRoot.recycle() }
                }
            }
        }
        return texts
    }

    private fun observeNewPayment(pkg: String, lines: List<String>, redPacketPage: Boolean) {
        // 只有确认付款或填写红包的活动页能重置防重，返回桌面和聊天页均不会重置。
        val openingPayment = lines.any {
            it == "确认支付" || it == "立即支付" || it == "确认转账" || it == "立即转账" ||
                it.contains("请输入支付密码") || it == "正在支付"
        }
        if (!openingPayment && !(redPacketPage && WeChatRedPacket.isSendForm(lines))) return
        if (lines.any { it.contains("支付成功") || it.contains("付款成功") || it.contains("交易成功") } ||
            hasTransferResultMarker(lines)
        ) return
        val channel = if (pkg == BillTextParser.PKG_WECHAT) BillRecord.CHANNEL_WECHAT else BillRecord.CHANNEL_ALIPAY
        resultGuard.beginPayment(channel)
    }

    /** 供密码守候循环快速复用的一次性无障碍节点扫描：命中即分发并返回 true */
    private fun tryScanNodesOnce(
        app: Context,
        pkg: String,
        shortCls: String,
        preCollectedTexts: List<String>? = null
    ): Boolean {
        val redPacketPage = pkg == BillTextParser.PKG_WECHAT && WeChatRedPacket.isSendActivity(shortCls)
        val texts = preCollectedTexts ?: collectPackageTexts(pkg)
        if (texts.isEmpty()) return false
        val mergedLines = mergeCurrencyNodes(texts)
        if (redPacketPage) return dispatchRedPacketFromNodes(app, mergedLines)
        val joined = mergedLines.joinToString(" ")
        if (BillOcrEngine.hasUnpaidStatus(joined)) return false
        if (isIncomingOrHistoryLines(mergedLines)) return false
        val hasPaySuccess = mergedLines.any {
            it.contains("支付成功") || it.contains("付款成功") || it.contains("交易成功")
        }
        val hasTransferMarker = hasTransferResultMarker(mergedLines)
        val hasDoneBtn = mergedLines.any { it == "完成" || it == "返回商家" || it == "我知道了" }
        val isMinimalComplete = hasDoneBtn &&
            explicitCurrencyAmountRegex.containsMatchIn(joined) &&
            mergedLines.size <= 16 &&
            !isPrePayInputLines(mergedLines)
        if (!hasPaySuccess && !hasTransferMarker && !isMinimalComplete) return false

        val cents = explicitCurrencyAmountRegex.find(joined)?.groupValues?.getOrNull(1)?.let { BillMoney.parseToCents(it) }
            ?: mergedLines.firstNotNullOfOrNull { line ->
                val m = standaloneAmountRegex.matchEntire(line.trim()) ?: return@firstNotNullOfOrNull null
                BillMoney.parseToCents(m.groupValues[1])
            } ?: return false

        val channel = if (pkg == BillTextParser.PKG_WECHAT) BillRecord.CHANNEL_WECHAT else BillRecord.CHANNEL_ALIPAY
        val detailKey = BillOcrEngine.resultDetailKey(joined)
        if (isResultSuppressed(channel, cents, detailKey)) {
            cancelScheduledScans()
            return true
        }
        val isTransfer = hasTransferMarker || isMinimalComplete
        val merchant = extractMerchantFromNodes(mergedLines, joined, channel, isTransfer)
        lastDispatchedAt = System.currentTimeMillis()
        cancelScheduledScans()
        BillCaptureDispatcher.dispatch(
            ctx = app,
            source = "无障碍",
            channel = channel,
            amountCents = cents,
            merchant = merchant,
            rawText = mergedLines.joinToString("\n"),
            sourceTag = if (hasTransferMarker) "转账" else if (isMinimalComplete) "付款完成" else "支付成功",
            detailKey = detailKey
        )
        return true
    }

    private fun dispatchRedPacketFromNodes(app: Context, lines: List<String>): Boolean {
        val cents = WeChatRedPacket.parseCompletedScreen(lines, senderActivity = true) ?: return false
        val channel = BillRecord.CHANNEL_WECHAT
        val detailKey = BillOcrEngine.resultDetailKey(lines.joinToString(" "))
        if (!isResultSuppressed(channel, cents, detailKey)) {
            lastDispatchedAt = System.currentTimeMillis()
            BillCaptureDispatcher.dispatch(
                ctx = app,
                source = "无障碍",
                channel = channel,
                amountCents = cents,
                merchant = WeChatRedPacket.LABEL,
                rawText = WeChatRedPacket.LABEL,
                sourceTag = WeChatRedPacket.LABEL,
                detailKey = detailKey
            )
        }
        cancelScheduledScans()
        stopSecurePayWatcher(logIfAllBlack = false)
        return true
    }

    private fun mergeCurrencyNodes(texts: List<String>): ArrayList<String> {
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
        return mergedLines
    }

    private fun isPrePayInputLines(mergedLines: List<String>): Boolean =
        mergedLines.any { line ->
            line.contains("请输入支付密码") ||
                line.contains("验证指纹") ||
                line.contains("指纹支付") ||
                line.contains("面容支付") ||
                line.contains("添加转账说明") ||
                line.contains("付款给个人") ||
                line.contains("付款给") ||
                line.contains("添加备注") ||
                line.contains("拍摄照片") ||
                line.contains("所有图片") ||
                line.contains("正在支付") ||
                line.contains("付款中") ||
                line.contains("支付中") ||
                line.contains("转账中") ||
                line == "付款" ||
                line == "转账" ||
                line == "立即支付" ||
                line == "确认支付" ||
                line == "立即转账" ||
                line == "确认转账" ||
                line == "转账金额"
        }

    // 实时无障碍仅匹配「第一次刚付完款的即时结果页」，不再匹配历史详情页的「提醒对方收款 / <对方>已收款」
    private fun hasTransferResultMarker(mergedLines: List<String>): Boolean =
        mergedLines.any { line ->
            line.contains("已转账") ||
                line.contains("转账成功") ||
                line.contains("待朋友确认收款") ||
                line.contains("待对方确认收款") ||
                line.contains("等待对方收款") ||
                line.contains("待朋友收款") ||
                line.contains("待对方收款") ||
                line.contains("等待朋友收款") ||
                line.contains("已存入对方零钱") ||
                line.contains("已转出") ||
                (!line.contains("待你") && waitReceiverRegex.containsMatchIn(line))
        }

    // 实时无障碍严格排除「收款 / 退款 / 历史或已完成转账详情页（含转账时间/收款时间/账单详情/提醒对方收款/已收款）」
    private fun isIncomingOrHistoryLines(mergedLines: List<String>): Boolean =
        mergedLines.any { line ->
            line.contains("待你确认收款") ||
                line.contains("待你收款") ||
                line.contains("请确认收款") ||
                line == "确认收款" ||
                line == "立即收钱" ||
                line.contains("已收钱") ||
                line.contains("已收款") ||
                line.contains("已存入零钱") ||
                line.contains("已存入你的零钱") ||
                line.contains("查看零钱") ||
                line.contains("收款成功") ||
                line.contains("退款成功") ||
                line.contains("转入成功") ||
                line.contains("还款成功") ||
                line.contains("已退还") ||
                line.contains("退还给对方") ||
                line.contains("转账时间") ||
                line.contains("收款时间") ||
                line.contains("账单详情") ||
                line.contains("提醒对方收款") ||
                line.contains("重发通知")
        }

    private fun extractMerchantFromNodes(
        mergedLines: List<String>,
        joined: String,
        channel: String,
        hasOutgoingTransfer: Boolean
    ): String {
        if (hasOutgoingTransfer) {
            val receiverFromWait = mergedLines.firstNotNullOfOrNull { line ->
                waitReceiverRegex.find(line)?.groupValues?.getOrNull(1)?.trim()
            }?.takeIf { it.isNotEmpty() && it != "朋友" && it != "对方" && !it.contains("你") }
            val receiverFromAcc = recipientAcceptedRegex.find(joined)?.groupValues?.getOrNull(1)?.trim()
                ?.takeIf { it.isNotEmpty() && it != "朋友" && it != "对方" && !it.endsWith("你") && !it.endsWith("我") }
            val receiverFromTo = mergedLines.firstNotNullOfOrNull { line ->
                transferToRegex.find(line)?.groupValues?.getOrNull(1)?.trim()
            }
            val target = MerchantCleaner.clean(receiverFromWait ?: receiverFromAcc ?: receiverFromTo)
            if (target.isNotEmpty()) return "转账·$target"
        }
        val uiNoise = setOf(
            "微信", "支付宝", "微信支付", "付款方式", "支付方式", "支付详情",
            "订单信息", "商品", "交易单号", "全部", "查看账单", "收款方备注", "账单详情", "完成",
            "提醒对方收款", "重发通知", "转账时间", "收款时间"
        )
        val cand = mergedLines.firstOrNull { line ->
            line.length in 2..28 &&
                line !in uiNoise &&
                !line.contains("支付成功") &&
                !line.contains("付款成功") &&
                !line.contains("交易成功") &&
                !line.contains("付款方式") &&
                !line.contains("支付方式") &&
                !line.contains("确认收款") &&
                !line.contains("已收款") &&
                !line.contains("未确认") &&
                !line.contains("退还给你") &&
                !line.contains("完成") &&
                !line.contains("零钱") &&
                !line.contains("银行") &&
                !line.contains("优惠") &&
                !line.contains("时间") &&
                !line.contains("¥") &&
                !line.contains("￥") &&
                !line.all { ch -> ch.isDigit() || ch == '.' || ch == ':' || ch == '-' || ch == ' ' }
        }?.let { MerchantCleaner.clean(it) }.orEmpty()
        if (cand.isNotEmpty()) return if (hasOutgoingTransfer) "转账·$cand" else cand
        return if (hasOutgoingTransfer) {
            if (channel == BillRecord.CHANNEL_WECHAT) "微信转账" else "支付宝转账"
        } else ""
    }

    private fun performWindowScan(
        app: Context,
        prefs: BillPrefs,
        pkg: String,
        clsSnapshot: String,
        attemptIdx: Int,
        gen: Long
    ) {
        if (gen != currentRetryGen || !prefs.allowsAccessibilityCapture(pkg)) return
        if (!Scheduler.isScreenOn(app) || isConfirmSheetVisible) return
        if (isChatOrNonPaymentScreen(pkg, currentActivityClass)) {
            cancelScheduledScans()
            stopSecurePayWatcher(logIfAllBlack = false)
            return
        }
        val now = System.currentTimeMillis()
        if (isCaptureCoolingDown(pkg)) return

        val effectiveCls = currentActivityClass.ifEmpty { clsSnapshot }
        val inPaymentFlow = isPaymentFlowActive(pkg, effectiveCls)
        val shortCls = effectiveCls.substringAfterLast('.').ifEmpty { "PayPage" }
        val channel = if (pkg == BillTextParser.PKG_WECHAT) BillRecord.CHANNEL_WECHAT else BillRecord.CHANNEL_ALIPAY

        fun scheduleNextRetryIfNeeded() {
            if (secureWatchRunnable != null) return
            val nextIdx = attemptIdx + 1
            if (inPaymentFlow && nextIdx < RETRY_DELAYS_MS.size && gen == currentRetryGen) {
                val delta = (RETRY_DELAYS_MS[nextIdx] - RETRY_DELAYS_MS[attemptIdx]).coerceAtLeast(1_010L)
                scheduleAttempt(app, prefs, pkg, effectiveCls, nextIdx, gen, delta)
            }
        }

        val redPacketPage = pkg == BillTextParser.PKG_WECHAT && WeChatRedPacket.isSendActivity(effectiveCls)
        val texts = collectPackageTexts(pkg)
        val mergedLines = mergeCurrencyNodes(texts)
        val redPacketInProgress = pkg == BillTextParser.PKG_WECHAT && inPaymentFlow
        if (redPacketInProgress && observeRedPacketScreen(app, mergedLines, redPacketPage)) return
        if (inPaymentFlow) observeNewPayment(pkg, mergedLines, redPacketPage)
        val sessionActive = redPacketInProgress && redPacketSession.current(SystemClock.uptimeMillis()) != null
        if (redPacketPage || sessionActive) {
            if (!sessionActive && dispatchRedPacketFromNodes(app, mergedLines)) return
            if (prefs.a11yOcrAssist && !WeChatRedPacket.isSendForm(mergedLines)) {
                triggerInMemoryOcrAssist(app, shortCls, pkg, nodesCount = texts.size)
            }
            scheduleNextRetryIfNeeded()
            return
        }

        // 微信自绘转账/支付页读出 0 个文字节点时：直接走内存级本地 OCR + 有界重试（遇密码黑屏自动转守候模式）
        if (texts.isEmpty()) {
            if (inPaymentFlow && prefs.a11yOcrAssist) {
                triggerInMemoryOcrAssist(app, shortCls, pkg, nodesCount = 0)
            } else if (inPaymentFlow && attemptIdx == RETRY_DELAYS_MS.lastIndex && now - lastDiagLogAt > 8_000L) {
                lastDiagLogAt = now
                BillRepo.get(app).appendCaptureLog(
                    BillCaptureLogEntry(
                        now, "无障碍", channel, "[$shortCls] 无文字节点",
                        0L, "", "自绘支付/转账页无文字节点，请开启「无障碍内存OCR补全」"
                    )
                )
            }
            scheduleNextRetryIfNeeded()
            return
        }

        val joined = mergedLines.joinToString(" ")
        if (BillOcrEngine.hasUnpaidStatus(joined)) {
            scheduleNextRetryIfNeeded()
            return
        }

        // 1. 判定结果标记（涵盖支付成功页、转账待接收页、对方已收款页、以及极简「¥金额 + 完成」付款结果页）
        val hasPaySuccess = mergedLines.any {
            it.contains("支付成功") || it.contains("付款成功") || it.contains("交易成功")
        }
        val hasTransferMarker = hasTransferResultMarker(mergedLines)

        // 2. 排除「输密码 / 输入转账金额 / 正在支付转圈中」——跳过本次并继续等待结果页画完！
        val isPrePayOrSpinner = !hasPaySuccess && !hasTransferMarker && isPrePayInputLines(mergedLines)
        if (isPrePayOrSpinner) {
            scheduleNextRetryIfNeeded()
            return
        }

        // 3. 严格排除「别人转给你 / 收款 / 退款 / 已完成或历史转账详情页」（命中则停止重试）
        if (isIncomingOrHistoryLines(mergedLines)) return

        val hasDoneBtn = mergedLines.any { it == "完成" || it == "返回商家" || it == "我知道了" }
        val isMinimalComplete = hasDoneBtn &&
            explicitCurrencyAmountRegex.containsMatchIn(joined) &&
            inPaymentFlow &&
            mergedLines.size <= 16
        val hasOutgoingTransfer = (hasTransferMarker && (inPaymentFlow || hasDoneBtn)) || isMinimalComplete
        if (!hasPaySuccess && !hasOutgoingTransfer) {
            if (inPaymentFlow && prefs.a11yOcrAssist && mergedLines.size < 18) {
                triggerInMemoryOcrAssist(app, shortCls, pkg, nodesCount = mergedLines.size)
            }
            scheduleNextRetryIfNeeded()
            return
        }

        // 4. 提取金额：仅接受带两位小数(.XX)的明确金额，彻底杜绝把日期/单号/键盘整数误当成大额支出
        val cents = explicitCurrencyAmountRegex.find(joined)?.groupValues?.getOrNull(1)?.let { BillMoney.parseToCents(it) }
            ?: mergedLines.firstNotNullOfOrNull { line ->
                val m = standaloneAmountRegex.matchEntire(line.trim()) ?: return@firstNotNullOfOrNull null
                BillMoney.parseToCents(m.groupValues[1])
            }

        if (cents == null) {
            if (inPaymentFlow && prefs.a11yOcrAssist) {
                triggerInMemoryOcrAssist(app, shortCls, pkg, nodesCount = mergedLines.size)
            }
            if (attemptIdx == RETRY_DELAYS_MS.lastIndex && now - lastDiagLogAt > 5_000L) {
                lastDiagLogAt = now
                BillRepo.get(app).appendCaptureLog(
                    BillCaptureLogEntry(
                        now, "无障碍", channel, "[$shortCls] ${joined.take(110)}",
                        0L, "", "命中支付/转账页但未提取到金额（已尝试内存OCR）"
                    )
                )
            }
            scheduleNextRetryIfNeeded()
            return
        }

        // 5. 同结果页抑制检查：若刚处理过此笔金额且用户还未点「完成」离开结果页，绝不二次弹窗！
        val detailKey = BillOcrEngine.resultDetailKey(joined)
        if (isResultSuppressed(channel, cents, detailKey)) {
            cancelScheduledScans()
            stopSecurePayWatcher(logIfAllBlack = false)
            return
        }

        // 6. 提取商户名或转账对象 + 转账时间指纹
        val merchant = extractMerchantFromNodes(mergedLines, joined, channel, hasOutgoingTransfer)

        lastDispatchedAt = System.currentTimeMillis()
        cancelScheduledScans()
        stopSecurePayWatcher(logIfAllBlack = false)
        BillCaptureDispatcher.dispatch(
            ctx = app,
            source = "无障碍",
            channel = channel,
            amountCents = cents,
            merchant = merchant,
            rawText = mergedLines.joinToString("\n"),
            sourceTag = if (hasTransferMarker) "转账" else if (isMinimalComplete) "付款完成" else "支付成功",
            detailKey = detailKey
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
        // 去掉系统默认窗口缩放过渡动画，实现零延迟首帧直出
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
        ThemeHolder.load(applicationContext)
        userClosed = false
        hasUserInteracted = false
        val initial = parsePayload(intent)
        // 若该 pendingId 已被其他弹窗/通知完成入账，直接提示并退出，杜绝同一笔点击不同弹窗多次入账
        if (!initial.isSim && initial.pendingId.isNotEmpty() &&
            !BillRepo.get(applicationContext).isPendingStillOpen(initial.pendingId)
        ) {
            userClosed = true
            BillCaptureDispatcher.onPendingResolved(applicationContext, initial.pendingId)
            Toast.makeText(applicationContext, "该笔支出已完成入账，无需重复记录", Toast.LENGTH_SHORT).show()
            finishAndRemoveTask()
            return
        }
        payloadState.value = initial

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
                                BillAccessibilityService.setConfirmSheetVisible(false)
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
        BillAccessibilityService.setConfirmSheetVisible(true)
        resumedAt = SystemClock.elapsedRealtime()
        scheduleStableConfirm(payloadState.value?.pendingId)
    }

    override fun onPause() {
        isResumedNow = false
        cancelStableConfirm()
        BillAccessibilityService.setConfirmSheetVisible(false)
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        if (!userClosed && !isFinishing && !isChangingConfigurations) {
            val p = payloadState.value
            val visibleMs = SystemClock.elapsedRealtime() - resumedAt
            userClosed = true
            cancelStableConfirm()
            // 若用户尚未交互且弹出不足 1.8 秒即被退至后台，仅在前台仍为微信/支付宝（或未启无障碍）时判定为被支付结果页覆盖并自动重拉；
            // 若用户已主动划回桌面或切去其他 App，则绝不强行重弹！
            val buriedByPayApp = !BillAccessibilityService.isServiceAlive ||
                BillAccessibilityService.isPaymentAppCurrentlyForeground()
            if (p != null && !p.isSim && !hasUserInteracted && visibleMs < EARLY_BURY_WINDOW_MS &&
                buriedByPayApp && Scheduler.isScreenOn(applicationContext)
            ) {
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
        if (!next.isSim && next.pendingId.isNotEmpty() &&
            !BillRepo.get(applicationContext).isPendingStillOpen(next.pendingId)
        ) {
            userClosed = true
            BillCaptureDispatcher.onPendingResolved(applicationContext, next.pendingId)
            Toast.makeText(applicationContext, "该笔支出已完成入账，无需重复记录", Toast.LENGTH_SHORT).show()
            finishAndRemoveTask()
            return
        }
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

    val cleanedMerchant = remember(rawMerchant) { MerchantCleaner.clean(rawMerchant) }
    val ledgers = remember { repo.loadLedgers() }
    val allCats = remember { repo.sortedCategories(isIncome = false, sortByFreq = prefs.sortByFrequency) }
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
    val payment = remember(pendingId) { repo.loadPendingBills().firstOrNull { it.id == pendingId } }
    val suggestedCat = remember(payment, initialLedgerSet, allCats) {
        payment?.let { repo.suggestCategory(it, initialLedgerSet.first()) }
            ?: repo.recallCategoryForMerchant(cleanedMerchant)?.takeIf { cat -> allCats.any { it.name == cat } }
    }
    val initialSelectedCat = suggestedCat ?: allCats.firstOrNull()?.name ?: "餐饮"
    var amountText by remember {
        mutableStateOf(String.format(java.util.Locale.US, "%.2f", initialAmountCents / 100.0))
    }
    var selectedCat by remember { mutableStateOf(initialSelectedCat) }
    var remark by remember { mutableStateOf(cleanedMerchant) }
    var customMode by remember { mutableStateOf(false) }
    var customCatInput by remember { mutableStateOf("") }
    var saveAsPreset by remember { mutableStateOf(prefs.defaultSaveCustomPreset) }
    var rememberMerchant by remember { mutableStateOf(true) }
    var authorizeMerchant by remember(selectedLedgers, selectedCat, customMode) { mutableStateOf(false) }
    val canAuthorize = remember { prefs.autoBookEnabled } && !isSim &&
        payment?.merchantKey?.isNotBlank() == true && selectedLedgers.size == 1 && !customMode &&
        allCats.any { it.name == selectedCat }
    var showAllCats by remember { mutableStateOf(false) }

    val totalSeconds = remember { prefs.autoConfirmSeconds }
    var remainSec by remember { mutableStateOf(totalSeconds) }
    var paused by remember { mutableStateOf(totalSeconds <= 0) }
    var submitted by remember { mutableStateOf(false) }

    fun saveForLaterAndClose(tag: String) {
        if (submitted) return
        submitted = true
        paused = true
        scope.launch {
            val saved = pendingId.isEmpty() || withContext(Dispatchers.IO) { repo.updatePendingTag(pendingId, tag) }
            if (saved) {
                onDone()
            } else {
                submitted = false
                Toast.makeText(ctx, "暂存写入失败，请重试或直接确认记账", Toast.LENGTH_SHORT).show()
            }
        }
    }

    BackHandler { saveForLaterAndClose("已暂存") }

    val topRemarks = remember(selectedCat) {
        repo.topRemarksForCategory(selectedCat, limit = 5)
    }

    fun confirmAndSave() {
        if (submitted) return
        val cents = BillMoney.parseToCents(amountText) ?: run {
            paused = true
            Toast.makeText(ctx, "请输入有效金额后再确认", Toast.LENGTH_SHORT).show()
            return
        }
        val finalCat = if (customMode) {
            customCatInput.trim().ifEmpty { selectedCat }
        } else {
            selectedCat
        }
        val confirmedLedgers = selectedLedgers
        val confirmedRemark = remark.trim()
        val saveCategory = customMode && saveAsPreset && customCatInput.isNotBlank()
        val rememberCategory = rememberMerchant
        val saveRule = canAuthorize && authorizeMerchant
        submitted = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                val saveResult = repo.addRecordsToLedgers(
                    ledgerIds = confirmedLedgers,
                    type = BillRecord.TYPE_EXPENSE,
                    amountCents = cents,
                    categoryName = finalCat,
                    remark = confirmedRemark,
                    merchant = cleanedMerchant,
                    channel = channel,
                    timestamp = originalTimestamp,
                    saveCustomAsPreset = saveCategory,
                    rememberMerchant = rememberCategory,
                    pendingId = pendingId.takeIf { it.isNotEmpty() },
                    authorizeMerchant = saveRule
                )
                if (saveResult == BillSaveResult.SAVED && !prefs.resetLedgerAfterConfirm) {
                    prefs.lastSelectedLedgerIds = confirmedLedgers
                }
                saveResult
            }
            when (result) {
                BillSaveResult.WRITE_FAILED -> {
                    paused = true
                    submitted = false
                    Toast.makeText(ctx, "账单保存失败，请重试", Toast.LENGTH_SHORT).show()
                    return@launch
                }
                BillSaveResult.ALREADY_RESOLVED -> {
                    Toast.makeText(ctx, "该笔支出已处理，已自动防重", Toast.LENGTH_SHORT).show()
                }
                BillSaveResult.SAVED -> Unit
            }
            onDone()
        }
    }

    // 超时将付款留在待确认列表。
    LaunchedEffect(paused, totalSeconds) {
        if (paused || totalSeconds <= 0) return@LaunchedEffect
        while (remainSec > 0 && !paused && !submitted) {
            delay(1000L)
            if (!paused && !submitted) {
                remainSec -= 1
            }
        }
        if (remainSec <= 0 && !paused && !submitted) {
            saveForLaterAndClose("超时暂存")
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
                                suggestedCat != null -> "建议：$suggestedCat"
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

                if (canAuthorize) {
                    BillAutoRuleChoice(selectedCat, payment.merchantKey, authorizeMerchant) {
                        paused = true
                        authorizeMerchant = it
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
                        enabled = !submitted,
                        onClick = {
                            submitted = true
                            scope.launch {
                                val removed = withContext(Dispatchers.IO) { repo.removePendingBill(pendingId) }
                                if (removed) {
                                    onDone()
                                } else {
                                    paused = true
                                    submitted = false
                                    Toast.makeText(ctx, "待确认支出保存失败，请重试", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    ) {
                        Text("忽略", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                    }
                    OutlinedButton(
                        enabled = !submitted,
                        onClick = { saveForLaterAndClose("已暂存") },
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
