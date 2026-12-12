package com.pad8.wallpaper

import java.text.Normalizer

/** 只从回执的结构化字段取金额，避免误取商品价、卡号和余额。 */
internal object PaymentReceipts {
    private val internalSpaces = Regex("""(?<=[\u3400-\u9fff])\s+(?=[\u3400-\u9fff])""")
    private const val RESULT = "(?:(?:当前|支付|交易|订单|扣款)状态[: ]*)?(?:(?:支付宝|微信|免密|自动|先用后付|先享后付|先乘后付)[:, ]*)*(?:(?:支付|付款|交易|扣款|扣费|代扣)(?:已)?(?:成功|完成)|已(?:成功|完成)?(?:自动|免密)?(?:付款|支付|扣款|扣费|代扣))"
    private val paidStatus = Regex(RESULT)
    private val successWithPrice = Regex("""($RESULT)\s*[: ]?\s*([¥￥]\s*[\d.,]+\s*元?|[\d.,]+\s*元)""")
    private val deferred = Regex("先(?:用|享|乘|买|玩|看|试)后付|先用再付|确认收货后付款|延后付款")
    private val settled = Regex("""(?:扣款|扣费|代扣)(?:已)?(?:成功|完成)|已(?:成功|完成)?(?:自动|免密)?(?:扣[款费除]|代扣)|已(?:从|通过|使用)[^，,。\n]{1,24}扣[款费除]|扣[款费]凭证|已结清|(?:扣款|扣费)时间[: ]*20[0-9]{2}""")
    private val pending = Regex("""(?:待|未|正在|预计|即将|等待|稍后|尚未|将于|到期后|确认收货后|收货后|免密授权后)[^，,。;\n]{0,16}(?:扣款|扣费|代扣|自动付款|自动支付)|(?:扣款|扣费|代扣)(?:中|失败|未成功|已撤销)|待结算|尚未付款|无需付款|无需支付|未实际扣款|暂未扣款|尚未扣款|暂未付款|扣款未完成|扣款未成功|待确认收货后|暂不付款|暂不支付|0元下单|支付未成功|免密支付开通成功|签约成功""")
    private fun deferredUnsettled(text: String): Boolean = pending.containsMatchIn(text) ||
        (deferred.containsMatchIn(text) && !settled.containsMatchIn(text))

    private val notReceipt = Regex("""支付成功后|付款成功后|交易成功后|扣款成功后|待您支付|待你支付|等待您付款|请尽快付款|待确认付款|应付未付|尚未扣除|支付已关闭|待自动支付|未完成付款|未完成扣款|待付金额|预扣款|收银台待支付|下单后付款|货到付款|付款码即将|收款码收款""")
    private val incoming = Regex("""收款成功|收款到账|收款金额|收款通知|已到账|已入账收入|收入|收款入账|到账金额|向你转账|向您转账|向你付款|向您付款|已退款|退款成功|退款中|已全额退款|已撤销|原路退回|交易撤销|预授权|冻结金额|部分支付|部分付款""")
    fun invalidExpense(text: String) = deferredUnsettled(text) || incoming.containsMatchIn(text) || notReceipt.containsMatchIn(text)

    private val ignoredPrice = Regex("余额|折扣|抵扣|优惠|原价|商品金额|额度|立减|减免|预估|积分|应付金额")
    private val ocrCurrency = Regex("""^[*×羊YV](?=\s*\d{1,6}\.\d{2}元?$)""")
    private val inlineMoney = Regex("""[¥￥]\s*\d{1,6}(?:,\d{3})*\.\d{2}(?!\d)""")
    private val walletContext = Regex("^(?:支付方式|付款方式|商户全称|收款方|交易单号|支付时间|付款时间|扣款时间|扣费时间|完成$|返回商家$)")
    private val paidTime = Regex("""(?:支付时间|付款时间|扣款时间|扣费时间)[: ]*\d{4}[-年/.]\d{1,2}[-月/.]\d{1,2}""")
    private val amount = Regex("""(?:人民币|CNY|RMB)?\s*([+−-]?)\s*[¥￥]?\s*([+−-]?)\s*(\d{1,8}(?:,\d{3})*(?:\.\d{1,2})?)\s*(?:元)?""")
    val checkoutClick = Regex("""(?:提交订单|确认付款|确认支付|立即付款|立即支付|去支付|支付宝支付|用支付宝付款)(?:\s*[¥￥]\s*[\d.,]+)?""")
    private val bankTitle = setOf("交易详情", "交易明细详情", "交易明细", "流水详情", "收支详情", "明细详情", "账单详情", "支付详情", "账户明细", "动账详情")
    private val bankFields = listOf("交易卡号", "卡号", "付款账号", "付款账户", "对方账户", "付款卡号", "银行卡号", "交易账号", "交易账户", "本方账号", "本方账户", "交易后余额", "账户余额", "交易渠道", "交易网点", "记账日期", "对方户名", "对方账号", "交易流水号")
    private val bookedTime = Regex("""(?:交易时间|交易日期|记账日期|记账时间|入账时间|入账日期|支付时间)[: ]*\d{4}[-年/.]\d{1,2}[-月/.]\d{1,2}""")
    private val spending = Regex("""(?:收支类型|收支方向|交易类型|交易摘要|交易说明|摘要|业务类型|交易名称)[: ]*(?:支出|消费|快捷支付|转出|转账支出|网上支付|代扣|扣款|银联消费)""")
    private val notDebit = listOf("退款", "冲正", "已撤销", "撤销成功", "预授权", "处理中", "冻结", "贷方发生额", "未入账", "待入账", "收入", "转入", "失败", "验证码")
    private val shopping = listOf("商品详情", "商品规格", "商品价格", "商品参数", "购买数量", "立即下单购买", "选择款式", "商品推荐", "商品列表", "找相似", "商品选项", "立即抢购", "券后到手", "已拼", "去购买", "加入购物袋", "券后价", "加入购物车", "立即购买", "领券购买", "领券下单", "商品评价", "选择规格",
        "立即下单", "到手价", "预估价", "商品售价", "领券后", "已售", "月销", "购物车",
        "提交订单", "确认订单", "确认付款", "确认支付", "立即付款", "立即支付", "去结算", "去下单",
        "付款倒计时", "支付倒计时", "支付定金", "优惠后预计", "交易列表", "全部订单")
    private val sms = Regex("""(?:【[^】]{1,20}银行】|回复.{0,8}退订|短信验证码|短信通知|信息详情|发送短信|尊敬的客户|您尾号|您的尾号|您于.{0,28}消费|^955[0-9]{2}$)""")
    private val actualLabels = listOf("实际支付金额", "实际支付", "实际扣款金额", "实际扣费金额", "实际扣款", "实际扣费", "实扣金额", "实扣", "实际付款金额", "实际付款", "实付款金额", "实付款", "实付金额", "实付")
    private val paidLabels = listOf("支付金额", "付款金额", "扣款金额", "扣费金额", "代扣金额")
    private val bankAmounts = listOf("支出金额", "交易金额", "消费金额", "扣款金额", "转出金额") + actualLabels + paidLabels
    private val bankMerchants = listOf("商户名称", "交易商户", "对方户名", "对方名称", "交易对方", "收款方名称")

    fun lines(raw: String): List<String> = Normalizer.normalize(raw, Normalizer.Form.NFKC)
        .lineSequence().map { it.trim().replace(internalSpaces, "") }
        .filter(String::isNotEmpty).flatMap { line ->
            val match = successWithPrice.matchEntire(line)
            if (match == null) sequenceOf(line) else sequenceOf(match.groupValues[1], match.groupValues[2])
        }.toList().let { parts ->
            // OCR 常将货币符号、负号和金额拆成两行。
            buildList<String> {
                for (part in parts) {
                    val prev = lastOrNull()
                    if (prev in listOf("¥", "-", "−", "-¥") && amount.matches(part)) {
                        removeAt(lastIndex)
                        add("$prev$part")
                    } else add(part)
                }
            }
        }

    fun unsuitableScreenshot(lines: List<String>): Boolean =
        lines.any { line -> line == "短信" || line == "短信息" || shopping.any(line::contains) || sms.containsMatchIn(line) }

    fun completed(lines: List<String>): Boolean = lines.any { paidStatus.matches(it) }

    private val liveStatus = Regex("""(?:支付|付款|交易|扣款|扣费|代扣)(?:已)?(?:成功|完成)|已(?:完成|成功)?(?:自动|免密)?(?:支付|付款|扣款|扣费|代扣)""")
    fun liveCompleted(lines: List<String>) = lines.any(liveStatus::containsMatchIn)

    fun liveHistory(lines: List<String>) = lines.any {
        it == "订单详情" || it == "交易详情" || it == "历史订单" || it == "交易记录" || it == "账单详情"
    }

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

    private fun settlementFields(lines: List<String>) =
        fieldValues(lines, actualLabels).ifEmpty { fieldValues(lines, paidLabels) }

    private fun moneyLine(value: String) = amount.matches(value) &&
        (value.contains('¥') || value.endsWith("元") || value.contains('.') || value.startsWith("-"))

    fun bookedWallet(lines: List<String>, text: String): Boolean =
        lines.any { it == "账单详情" || it == "支付详情" || it == "交易详情" } &&
            paidTime.containsMatchIn(text) && lines.any { it.startsWith("支付方式") || it.startsWith("付款方式") } &&
            BillOcrEngine.resultDetailKey(text).startsWith("payment:") && notDebit.none(text::contains)

    private fun amountCandidates(lines: List<String>): List<String> =
        lines.filterIndexed { index, value ->
            moneyLine(value) && !ignoredPrice.containsMatchIn(lines.getOrNull(index - 1).orEmpty())
        }

    fun walletAmount(lines: List<String>): Long? {
        val signed = amountCandidates(lines).mapNotNull { debit(it, requireMinus = true) }.distinct().singleOrNull() ?: return null
        val fields = settlementFields(lines)
        return signed.takeIf { fields.isEmpty() || singleAmount(fields) == it }
    }

    fun paidAmount(lines: List<String>, live: Boolean = false): Long? {
        val labelled = settlementFields(lines)
        if (labelled.isNotEmpty()) return singleAmount(labelled)
        val status = lines.indexOfFirst(paidStatus::matches)
        if (status < 0) return null
        val values = if (live) lines.map { it.replace(ocrCurrency, "¥") } else lines
        val candidates = amountCandidates(values)
        val single = candidates.distinct().singleOrNull() ?: return null
        val signed = debit(single, requireMinus = true) != null
        val direct = values.getOrNull(status + 1) == single && (live || !lines[status].contains("交易"))
        if (!signed && !direct && lines.none(walletContext::containsMatchIn)) return null
        return debit(single)
    }

    fun liveAmount(nodes: List<String>): Long? {
        val normalized = lines(nodes.joinToString("\n"))
        if (completed(normalized)) return paidAmount(normalized, live = true)
        val labelled = settlementFields(normalized)
        if (labelled.isNotEmpty()) return singleAmount(labelled)
        val candidates = amountCandidates(normalized)
        if (candidates.isNotEmpty()) return singleAmount(candidates)
        // 部分无障碍节点将成功文案和金额合并，只在同一节点中取值。
        return singleAmount(normalized.filterNot(ignoredPrice::containsMatchIn)
            .filter { liveStatus.containsMatchIn(it) || it.contains("转账") || it.contains("待对方收款") }
            .flatMap { line -> inlineMoney.findAll(line).map { it.value } })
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
            (!text.contains("支付宝") && !text.contains("微信支付")) || invalidExpense(text) || notDebit.any(text.replace("申请退款", "").replace("退款/售后", "")::contains)) return null
        val cents = singleAmount(settlementFields(lines)) ?: return null
        val channel = if (text.contains("微信支付")) BillRecord.CHANNEL_WECHAT else BillRecord.CHANNEL_ALIPAY
        return BillOcrEngine.OcrBillResult(channel, cents, "", "识图·已付订单", "已付订单详情",
            BillOcrEngine.resultDetailKey(text))
    }

    fun taobao(page: List<String>, alipayCheckout: Boolean): BillOcrEngine.OcrBillResult? {
        val lines = page.takeWhile { it != "猜你喜欢" && it != "为你推荐" }
        val text = lines.joinToString(" ")
        if (!completed(lines) || invalidExpense(text) || BillOcrEngine.hasUnpaidStatus(text) || unsuitableScreenshot(lines) ||
            lines.any { it == "历史订单" || it == "交易记录" || it == "订单详情" || it == "账单详情" } ||
            listOf("退款成功", "已退款", "微信支付", "货到付款").any(text::contains)) return null
        if (!alipayCheckout && !text.contains("支付宝")) return null
        val labelled = settlementFields(lines)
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
