package com.pad8.wallpaper

import java.text.Normalizer

/** 只从回执的结构化字段取金额，避免误取商品价、卡号和余额。 */
internal object PaymentReceipts {
    private val internalSpaces = Regex("""(?<=[\u3400-\u9fff])\s+(?=[\u3400-\u9fff])""")
    private val paidStatus = Regex("""(?:(?:当前|支付|交易|订单)状态[: ]*)?(?:支付宝)?(?:支付成功|付款成功|支付完成|付款完成|已付款|已支付|交易成功|交易完成)""")
    private val successWithPrice = Regex("""^((?:支付宝)?(?:支付成功|付款成功|支付完成|付款完成|已支付|已付款))\s*[: ]?\s*([¥￥]\s*[\d.,]+\s*元?)$""")
    private val paidTime = Regex("""(?:支付时间|付款时间)[: ]*\d{4}[-年/.]\d{1,2}[-月/.]\d{1,2}""")
    private val amount = Regex("""(?:人民币|CNY|RMB)?\s*([+−-]?)\s*[¥￥]?\s*([+−-]?)\s*(\d{1,8}(?:,\d{3})*(?:\.\d{1,2})?)\s*(?:元)?""")
    val checkoutClick = Regex("""(?:提交订单|确认付款|确认支付|立即付款|立即支付|去支付|支付宝支付|用支付宝付款)(?:\s*[¥￥]\s*[\d.,]+)?""")
    private val bankTitle = setOf("交易详情", "交易明细详情", "交易明细", "流水详情", "收支详情", "明细详情", "账单详情", "支付详情", "账户明细", "动账详情")
    private val bankFields = listOf("交易卡号", "卡号", "付款账号", "付款账户", "对方账户", "付款卡号", "银行卡号", "交易账号", "交易账户", "本方账号", "本方账户", "交易后余额", "账户余额", "交易渠道", "交易网点", "记账日期", "对方户名", "对方账号", "交易流水号")
    private val bookedTime = Regex("""(?:交易时间|交易日期|记账日期|记账时间|入账时间|入账日期|支付时间)[: ]*\d{4}[-年/.]\d{1,2}[-月/.]\d{1,2}""")
    private val spending = Regex("""(?:收支类型|收支方向|交易类型|交易摘要|交易说明|摘要|业务类型|交易名称)[: ]*(?:支出|消费|快捷支付|转出|转账支出|网上支付|代扣|扣款|银联消费)""")
    private val notDebit = listOf("退款", "冲正", "已撤销", "撤销成功", "预授权", "处理中", "冻结", "贷方发生额", "未入账", "待入账", "收入", "转入", "失败", "验证码")
    private val shopping = listOf("商品详情", "商品价格", "券后价", "加入购物车", "立即购买", "领券购买", "领券下单", "商品评价", "选择规格")
    private val sms = Regex("""(?:【[^】]{1,20}银行】|回复.{0,8}退订|短信验证码|短信通知|信息详情|发送短信|尊敬的客户|您尾号|您的尾号|您于.{0,28}消费|^955[0-9]{2}$)""")
    private val actualLabels = listOf("实际付款金额", "实际付款", "实付款金额", "实付款", "实付金额", "实际支付金额", "实付", "支付金额", "付款金额")
    private val bankAmounts = listOf("支出金额", "交易金额", "消费金额", "扣款金额", "转出金额") + actualLabels
    private val bankMerchants = listOf("商户名称", "交易商户", "对方户名", "对方名称", "交易对方", "收款方名称")

    fun lines(raw: String): List<String> = Normalizer.normalize(raw, Normalizer.Form.NFKC)
        .lineSequence().map { it.trim().replace(internalSpaces, "") }
        .filter(String::isNotEmpty).flatMap { line ->
            val match = successWithPrice.matchEntire(line)
            if (match == null) sequenceOf(line) else sequenceOf(match.groupValues[1], match.groupValues[2])
        }.toList()

    fun unsuitableScreenshot(lines: List<String>): Boolean =
        lines.any { line -> line == "短信" || line == "短信息" || shopping.any(line::contains) || sms.containsMatchIn(line) }

    fun completed(lines: List<String>): Boolean = lines.any { paidStatus.matches(it) }

    fun bankDetail(lines: List<String>): Boolean =
        lines.any(bankTitle::contains) && lines.any { line ->
            bankFields.any(line::startsWith) || line.endsWith("银行") || line == "借记卡"
        }

    private fun fieldValues(lines: List<String>, labels: List<String>): List<String> =
        lines.mapIndexedNotNull { i, line ->
            val label = labels.firstOrNull(line::startsWith) ?: return@mapIndexedNotNull null
            val tail = line.removePrefix(label).removePrefix("(元)").removePrefix("(人民币)").trimStart { it.isWhitespace() || it == ':' }
            tail.ifEmpty { lines.getOrNull(i + 1).orEmpty() }
        }

    private fun debit(raw: String, requireMinus: Boolean = false): Long? {
        val match = amount.matchEntire(raw) ?: return null
        val signs = match.groupValues[1] + match.groupValues[2]
        if ('+' in signs || signs.length > 1 || (requireMinus && signs.isEmpty())) return null
        return BillMoney.parseToCents(match.groupValues[3])
    }

    private fun singleAmount(values: List<String>): Long? =
        values.map { debit(it) ?: return null }.distinct().singleOrNull()

    fun paidAmount(lines: List<String>): Long? {
        val labelled = fieldValues(lines, actualLabels)
        if (labelled.isNotEmpty()) return singleAmount(labelled)
        val status = lines.indexOfFirst(paidStatus::matches)
        val after = lines.getOrNull(status + 1)
        if (after != null && amount.matches(after)) return debit(after)
        // 历史账单也可能把已记账的负数放在状态栏上方。
        val signed = lines.filterIndexed { i, value ->
            debit(value, requireMinus = true) != null && lines.getOrNull(i - 1)?.let {
                listOf("余额", "折扣", "抵扣", "优惠", "原价", "商品金额").any(it::contains)
            } != true
        }
        return singleAmount(signed)
    }

    fun bank(lines: List<String>): BillOcrEngine.OcrBillResult? {
        val text = lines.joinToString(" ")
        if (!bankDetail(lines) || !bookedTime.containsMatchIn(text) || notDebit.any(text::contains) ||
            BillOcrEngine.hasUnpaidStatus(text) || unsuitableScreenshot(lines)) return null
        val values = fieldValues(lines, bankAmounts + "金额")
        val directionValue = lines.indexOf("支出").takeIf { it >= 0 }?.let { lines.getOrNull(it + 1) }
            ?.takeIf(amount::matches)
        val header = lines.indexOfFirst(bankTitle::contains)
        // 标题区常会先显示商户，再显示带负号的入账金额；遇到余额等字段时立即停止。
        val heading = lines.drop(header + 1).take(4).takeWhile { line ->
            (bankFields + bankAmounts).none(line::startsWith) && !line.contains("余额") && !line.contains("时间")
        }
        if (heading.any { amount.matches(it) && '+' in it }) return null
        val signed = heading.mapNotNull { debit(it, requireMinus = true) }.distinct()
        if (signed.size > 1) return null
        val cents = if (values.isEmpty() && directionValue == null) signed.singleOrNull()
            else singleAmount(values + listOfNotNull(directionValue))
        if (cents == null || signed.any { it != cents }) return null
        if (signed.isEmpty() && values.none { debit(it, requireMinus = true) != null } &&
            !spending.containsMatchIn(text) && lines.none { it == "支出" || it.startsWith("支出金额") }) return null
        val merchant = fieldValues(lines, bankMerchants).firstOrNull()?.takeUnless { it.count(Char::isDigit) >= 8 }
        return BillOcrEngine.OcrBillResult(BillRecord.CHANNEL_BANK, cents, merchant?.let(MerchantCleaner::clean).orEmpty(),
            "识图·银行支出", "银行卡支付详情", BillOcrEngine.resultDetailKey(text))
    }

    fun paidOrder(lines: List<String>): BillOcrEngine.OcrBillResult? {
        val text = lines.joinToString(" ")
        if (!lines.any { it == "待发货" || it == "待收货" || it == "已完成" || paidStatus.matches(it) } ||
            !paidTime.containsMatchIn(text) ||
            !text.contains("支付宝") || notDebit.any(text.replace("申请退款", "").replace("退款/售后", "")::contains)) return null
        val cents = singleAmount(fieldValues(lines, actualLabels)) ?: return null
        return BillOcrEngine.OcrBillResult(BillRecord.CHANNEL_ALIPAY, cents, "", "识图·已付订单", "已付订单详情",
            BillOcrEngine.resultDetailKey(text))
    }

    fun taobao(page: List<String>, alipayCheckout: Boolean): BillOcrEngine.OcrBillResult? {
        val lines = page.takeWhile { it != "猜你喜欢" && it != "为你推荐" }
        val text = lines.joinToString(" ")
        if (!completed(lines) || BillOcrEngine.hasUnpaidStatus(text) || unsuitableScreenshot(lines) ||
            lines.any { it == "历史订单" || it == "交易记录" || it == "订单详情" || it == "账单详情" } ||
            listOf("退款成功", "已退款", "微信支付", "货到付款").any(text::contains)) return null
        if (!alipayCheckout && !text.contains("支付宝")) return null
        val labelled = fieldValues(lines, actualLabels)
        val candidates = labelled.ifEmpty {
            // 极简回执只接受紧跟成功标题的带币种金额。
            lines.drop(lines.indexOfFirst(paidStatus::matches) + 1)
                .dropWhile { it == "支付宝" || it == "支付宝支付" }.firstOrNull()?.takeIf {
                it.startsWith("¥") || it.startsWith("￥")
            }?.let(::listOf).orEmpty()
        }
        val cents = singleAmount(candidates) ?: return null
        return BillOcrEngine.OcrBillResult(BillRecord.CHANNEL_ALIPAY, cents, "淘宝", "淘宝支付", "淘宝支付宝支付成功",
            BillOcrEngine.resultDetailKey(text))
    }
}
