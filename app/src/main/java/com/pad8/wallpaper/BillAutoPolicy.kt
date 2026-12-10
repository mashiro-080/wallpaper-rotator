package com.pad8.wallpaper

import java.security.MessageDigest
import java.text.Normalizer
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

internal data class BillAutoRule(
    val ledgerId: String,
    val channel: String,
    val merchant: String,
    val categoryId: String
) {
    fun matches(ledgerId: String, channel: String, merchant: String): Boolean =
        this.ledgerId == ledgerId && this.channel == channel && this.merchant == merchant
}

internal object BillAutoPolicy {
    private val genericMerchant = Regex(
        "(?:微信|支付宝|淘宝|天猫|财付通|银行卡|银联|云闪付|小米钱包|支付宝中国|" +
            "支付宝网络技术有限公司|财付通支付科技有限公司|服务通知|账单|自动扣款|扣款|付款|支付|" +
            "交易|消费|转账|红包|未知|商户|商家|收款方|收款|商品|订单|人民币|借记卡|信用卡|对方|金额|成功)" +
            "(?:支付|付款|收款|转账|红包|扣款|商户|商家|平台|服务通知|通知|提醒|助手|凭证|交易|消费|成功|" +
            "详情|名称|全称|金额|币种|信息|自动扣款)*"
    )
    private val paid = Regex(
        "微信支付凭证|付款凭证|扣费凭证|支付成功|付款成功|付款完成|支付完成|扣款成功|扣费成功|代扣成功|交易成功|消费成功|" +
            "交易完成|扣款完成|已扣款|已扣费|已支付|已付款|已成功扣款|已成功扣费|已从.{0,20}扣款"
    )
    private val unsuitable = Regex("退款|已撤销|撤销交易|预授权|部分支付|部分付款|待扣款|扣款中|转账|转出|转给|红包")
    private val merchantLabel = Regex(
        "(?:收款商户|商户全称|商户名称|收款方|商家名称|商户)(?:\\s*[:：]\\s*|[ \\t]+|[ \\t]*\\r?\\n[ \\t]*)" +
            "([^\\n|｜;；，,。]{2,80}?)(?=\\s+(?:(?:付款|支付|扣款|交易|消费)(?:时间|金额)|收款方|金额|时间)\\s*[:：]|[\\n|｜;；，,。]|$)"
    )
    private val labelledAmount = Regex(
        "(?:实付金额|实际支付|实付|支付金额|付款金额|扣款金额|扣费金额|消费金额|支出金额)\\s*[:：]?\\s*" +
            "[¥￥]?\\s*(\\d[\\d,]*\\.\\d{2})(?![\\d.])"
    )
    private val currencyAmount = Regex("[¥￥]\\s*(\\d[\\d,]*\\.\\d{2})(?![\\d.])")
    private val time = Regex(
        "(?:交易|付款|扣款|支付|消费)时间\\s*[:：]?\\s*(20\\d{2})[-./年]\\s*(\\d{1,2})[-./月]\\s*" +
            "(\\d{1,2})日?\\s+(\\d{1,2})[:：](\\d{2})(?:[:：](\\d{2}))?"
    )
    private val channels = setOf(BillRecord.CHANNEL_WECHAT, BillRecord.CHANNEL_ALIPAY, BillRecord.CHANNEL_BANK)
    private val automaticSources = setOf("通知", "无障碍", "无障碍OCR")
    private val whitespace = Regex("\\s+")

    fun merchantKey(raw: String, channel: String): String? {
        if (channel !in channels || raw.any { it in "*＊•●" } || raw.startsWith("转账")) return null
        // 保留门店后缀，避免两家同品牌店铺共享自动入账权限。
        val key = Normalizer.normalize(raw, Normalizer.Form.NFKC).trim()
            .replace(whitespace, " ").lowercase(Locale.ROOT)
        val condensed = key.filter(Char::isLetterOrDigit)
        return key.takeIf {
            it.length in 2..80 && condensed.count(Char::isLetter) >= 2 && !genericMerchant.matches(condensed)
        }
    }

    fun merchantFromReceipt(text: String, fallback: String, channel: String): String? {
        val labels = merchantLabel.findAll(text).map { merchantKey(it.groupValues[1], channel) }.toSet()
        return if (labels.isEmpty()) merchantKey(fallback, channel) else labels.singleOrNull()
    }

    fun paymentTime(text: String): Long? {
        val parts = time.find(text)?.groupValues ?: return null
        return runCatching {
            LocalDateTime.of(
                parts[1].toInt(), parts[2].toInt(), parts[3].toInt(),
                parts[4].toInt(), parts[5].toInt(), parts[6].toIntOrNull() ?: 0
            ).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }.getOrNull()
    }

    fun receiptKey(channel: String, detail: String, notificationId: String?): String {
        val identity = detail.takeIf { it.startsWith("payment:") }
            ?: notificationId?.takeIf(String::isNotBlank)?.let { "notification:$it" }
            ?: return ""
        return MessageDigest.getInstance("SHA-256").digest("$channel|$identity".toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    fun eligibleToAutoBook(source: String, raw: String, amountCents: Long, evidenceTime: Long?, now: Long): Boolean {
        if (evidenceTime == null || evidenceTime !in (now - 10 * 60_000)..(now + 60_000)) return false
        if (source !in automaticSources) return false
        if (!paid.containsMatchIn(raw) || unsuitable.containsMatchIn(raw) || BillOcrEngine.hasUnpaidStatus(raw)) return false
        val normalized = Normalizer.normalize(raw, Normalizer.Form.NFKC)
        val labelled = labelledAmount.findAll(normalized).map { BillMoney.parseToCents(it.groupValues[1]) }.toSet()
        val amounts = labelled.ifEmpty {
            currencyAmount.findAll(normalized).map { BillMoney.parseToCents(it.groupValues[1]) }.toSet()
        }
        return amountCents > 0 && amounts.size == 1 && amountCents in amounts
    }

    fun suggestCategory(bill: PendingBill, history: List<BillRecord>, validCategories: Set<String>): String? {
        val hour = bill.paymentTime?.let(::paymentHour)
        val votes = history.asSequence().filter {
            !it.autoBooked && it.type == BillRecord.TYPE_EXPENSE && it.categoryName in validCategories &&
                it.amountCents > 0 && bill.amountCents > 0
        }.take(200).mapNotNull { record ->
            val ratio = record.amountCents.toDouble() / bill.amountCents
            val similarAmount = ratio in 0.67..1.5
            val similarHour = hour != null && record.paymentTime?.let { paymentHour(it) / 3 == hour / 3 } == true
            val score = (if (similarAmount) 2 else 0) + (if (similarHour) 1 else 0)
            record.categoryName.takeIf { score > 0 }?.let { it to score }
        }.groupBy({ it.first }, { it.second })
            .mapValues { (_, scores) -> scores.sum() to scores.size }
            .entries.sortedByDescending { it.value.first }
        val best = votes.firstOrNull() ?: return null
        return best.key.takeIf { best.value.second >= 3 && best.value.first >= (votes.getOrNull(1)?.value?.first ?: 0) + 2 }
    }

    private fun paymentHour(epochMillis: Long): Int =
        java.time.Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).hour
}
