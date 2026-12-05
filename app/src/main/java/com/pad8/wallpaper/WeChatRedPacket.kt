package com.pad8.wallpaper

import java.util.UUID

/** 微信红包支出只使用支付凭证或发送完成页。 */
internal object WeChatRedPacket {
    const val LABEL = "微信红包"
    private const val SEND_BUTTON = "塞钱进红包"

    private val systemSenders = setOf("微信支付", "微信支付凭证", "服务通知")
    private val sentMarkers = listOf(
        "红包发送成功", "红包已发送", "已发送红包", "成功发送红包", "红包发放成功", "红包发出成功", "已发出红包",
        "发红包成功", "红包支付成功", "发送红包成功", "红包支出", "红包已发出", "红包已成功发送"
    )
    private val paidMarkers = listOf("支付成功", "付款成功", "交易成功", "已支付", "已付款", "已扣款")
    private val sentStatuses = setOf("发送成功", "发放成功", "已发送")
    private val rejectedMarkers = listOf(
        "收到红包", "收到微信红包", "收到一个红包", "红包收入", "领取成功", "已领取红包", "红包已领完", "红包已被领完",
        "红包退款", "红包退回", "已退款", "退款成功", "退款金额", "退款通知", "退款处理中", "已退回", "退回金额", "已退还", "已过期",
        "支付失败", "付款失败", "发送失败", "发送红包失败", "发红包失败", "红包发送失败", "发送中", "红包待发送",
        "等待发送", "尚未发送", "未发出红包", "未成功发送红包", "未支付", "待支付", "待付款", "未付款",
        "支付已取消", "已取消", "取消付款",
        "请输入支付密码", "塞钱进红包", "正在支付", "付款中", "立即支付", "确认支付"
    )
    private val historyHeadings = setOf("红包详情", "红包记录", "我发出的红包", "发出的红包", "收到的红包")
    private val sendFailures = listOf("已取消", "取消支付", "取消付款", "支付失败", "付款失败", "发送失败", "发红包失败", "余额不足", "支付超时")
    private val hanWhitespace = Regex("(?<=[\\u3400-\\u9fff])\\s+(?=[\\u3400-\\u9fff])")
    private val decimal = "[0-9]{1,6}(?:,[0-9]{3})*\\.[0-9]{2}"
    private val positiveAmount = Regex("\\+\\s*[¥￥]?\\s*\\d")
    private val total = Regex("(?:红包总金额|红包总额|总金额|总额|合计)[：:\\s]*[-−]?\\s*[¥￥]?\\s*($decimal)(?![0-9.])")
    private val labelled = Regex("(?:实际支付金额|实付金额|支付金额|付款金额|扣款金额|支出金额|红包金额|(?<!单个)(?<!每个)金额|实际支付|实付)[：:\\s]*[-−]?\\s*[¥￥]?\\s*($decimal)(?![0-9.])")
    private val currency = Regex("[¥￥]\\s*($decimal)(?![0-9.])|(?<![0-9.,])($decimal)\\s*元")
    private val standalone = Regex("^[-−]?\\s*[¥￥]?\\s*($decimal)\\s*元?$")
    private val signedDebit = Regex("(?:变动金额|变更金额)[：:\\s]*[-−]\\s*[¥￥]?\\s*($decimal)(?![0-9.])")
    private val historyDebit = Regex("^[-−]\\s*[¥￥]?\\s*$decimal\\s*元?$")
    private val receiptAmountLabel = Regex("(?:实际支付金额|实付金额|支付金额|付款金额|扣款金额|支出金额|实际支付|实付)[：:\\s]*[-−]?\\s*[¥￥]?\\s*$decimal(?![0-9.])")

    fun isSendActivity(className: String): Boolean {
        val name = className.substringAfterLast('.')
        return name.startsWith("LuckyMoney") &&
            (name.endsWith("PrepareUI") || name.endsWith("SendUI") || name.endsWith("SendResultUI"))
    }

    fun parseNotification(title: String, body: String, subText: String): Long? {
        val sender = title.substringBefore('：').substringBefore(':').trim()
        if (sender !in systemSenders && subText.trim() !in systemSenders) return null
        val text = "$title $body".trim().replace(hanWhitespace, "")
        if (!text.contains("红包") || isRejected(text)) return null
        if (body.lineSequence().none { it.trim() == "发出红包" } && sentMarkers.none(text::contains) && paidMarkers.none(text::contains) &&
            !text.contains("支付凭证") && !text.contains("付款凭证") && !receiptAmountLabel.containsMatchIn(text) &&
            !signedDebit.containsMatchIn(text)
        ) return null
        return extractAmount(text, body.lines())
    }

    fun parseCompletedScreen(lines: List<String>, senderActivity: Boolean = false, allowPaidHistory: Boolean = false): Long? {
        val text = lines.joinToString(" ").replace(hanWhitespace, "")
        if (isRejected(text)) return null
        if (lines.any { it in historyHeadings || it == "账单详情" }) {
            val outgoing = lines.any { historyDebit.matches(it.trim()) } || signedDebit.containsMatchIn(text) ||
                text.contains("发出红包") || text.contains("红包支出")
            if (!allowPaidHistory || !text.contains(LABEL) || !outgoing || paidMarkers.none(text::contains)) return null
            return extractAmount(text, lines)
        }
        val hasSentMarker = sentMarkers.any(text::contains) || (senderActivity && lines.any { it in sentStatuses })
        val hasRedPacketContext = senderActivity || lines.any { it == LABEL || it.startsWith("交易类型：$LABEL") }
        val hasPaidInSender = hasRedPacketContext && paidMarkers.any(text::contains)
        if (!hasSentMarker && !hasPaidInSender) return null
        return extractAmount(text, lines)
    }

    fun isSendForm(lines: List<String>): Boolean = lines.any {
        it.contains(SEND_BUTTON) || it == "请输入金额" || it == "发红包" && lines.any { line ->
            line.contains("单个金额") || line.contains("红包个数")
        }
    }

    fun isSendClick(labels: List<String>): Boolean = labels.any { it.trim() == SEND_BUTTON }

    fun draftAmount(lines: List<String>): Long? {
        val actionIndex = lines.indexOfFirst { it.trim() == SEND_BUTTON }
        if (actionIndex < 0) return null
        val form = lines.take(actionIndex)
        total.find(form.joinToString(" "))?.let { return BillMoney.parseToCents(it.groupValues[1]) }
        // 按钮前的独立两位小数是红包合计，避免群红包把单个金额当成总额。
        val precedingLabel = form.getOrNull(form.lastIndex - 1).orEmpty().trim().trimEnd('：', ':')
        if (precedingLabel == "单个金额" || precedingLabel == "每个金额") return null
        return form.lastOrNull()?.let { standalone.matchEntire(it.trim()) }
            ?.groupValues?.get(1)?.let(BillMoney::parseToCents)
    }

    fun hasFailure(lines: List<String>): Boolean = lines.any { line -> sendFailures.any(line::contains) }

    fun isAuthorizationScreen(lines: List<String>): Boolean = lines.any { line ->
        line.contains("请输入支付密码") || line.contains("请验证指纹") || line.contains("请验证面容")
    }

    /** 只有进行中的发送会话才使用无金额的成功信号。 */
    fun hasCompletion(lines: List<String>, allowPaymentStatus: Boolean): Boolean {
        val text = lines.joinToString(" ").replace(hanWhitespace, "")
        if (isRejected(text) || lines.any { it in historyHeadings }) return false
        return lines.any { raw ->
            val normalized = raw.trim().trimEnd('！', '!', '。').replace(hanWhitespace, "")
            val status = normalized.removePrefix("当前状态：").removePrefix("支付状态：").removePrefix("当前状态:")
                .removePrefix("支付状态:").let { if (it.startsWith("微信红包")) it.removePrefix("微信") else it }
            (status in sentMarkers && status != "红包支出") || (allowPaymentStatus && (status in paidMarkers || status in sentStatuses))
        }
    }

    private fun isRejected(text: String): Boolean =
        positiveAmount.containsMatchIn(text) || rejectedMarkers.any(text::contains)

    private fun extractAmount(text: String, lines: List<String>): Long? {
        val candidates = sequenceOf(total.find(text), labelled.find(text), signedDebit.find(text), currency.find(text)) +
            lines.asSequence().map { standalone.matchEntire(it.trim()) }
        return candidates.filterNotNull().firstNotNullOfOrNull { amount ->
            val value = amount.groupValues.drop(1).firstOrNull { it.isNotEmpty() }.orEmpty()
            BillMoney.parseToCents(value)
        }
    }
}

/** 只在内存中关联发红包表单、付款动作和成功信号，金额草稿本身不会记账。 */
internal class RedPacketSendSession {
    private data class Draft(val windowId: Int, val cents: Long, val observedAt: Long)
    data class Attempt(val id: String, val cents: Long, val startedAt: Long)

    private var draft: Draft? = null
    private var active: Attempt? = null
    private var deadline = 0L
    private var leftForm = false

    @Synchronized
    fun observeForm(windowId: Int, cents: Long?, now: Long) {
        if (current(now) != null && leftForm) clear()
        draft = cents?.let { Draft(windowId, it, now) }
    }

    @Synchronized
    fun start(windowId: Int, currentCents: Long?, now: Long): Boolean {
        val cents = currentCents ?: draft?.takeIf { it.windowId == windowId && now - it.observedAt in 0L..3_000L }?.cents
        if (cents == null) {
            clear()
            return false
        }
        arm(cents, now)
        return true
    }

    @Synchronized
    fun observeAuthorization(now: Long) {
        if (current(now) == null) {
            val recent = draft?.takeIf { now - it.observedAt in 0L..2_500L } ?: return
            arm(recent.cents, now)
        }
        leftForm = true
    }

    @Synchronized
    fun leavePayment(now: Long) {
        draft = null
        if (current(now) != null) deadline = minOf(deadline, now + 2_000L)
    }

    @Synchronized
    fun current(now: Long): Attempt? {
        if (active != null && now > deadline) clear()
        return active
    }

    @Synchronized
    fun sawAuthorization(now: Long): Boolean = current(now) != null && leftForm

    @Synchronized
    fun takeCompleted(attemptId: String, displayedCents: Long?, now: Long): Attempt? {
        val attempt = current(now)?.takeIf { it.id == attemptId } ?: return null
        clear()
        return attempt.takeIf { displayedCents == null || displayedCents == it.cents }
    }

    @Synchronized
    fun clear() {
        draft = null
        active = null
        leftForm = false
    }

    private fun arm(cents: Long, now: Long) {
        draft = null
        active = Attempt(UUID.randomUUID().toString(), cents, now)
        deadline = now + 45_000L
        leftForm = false
    }
}
