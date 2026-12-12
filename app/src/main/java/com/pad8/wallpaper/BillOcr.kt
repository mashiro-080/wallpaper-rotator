package com.pad8.wallpaper

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import java.util.concurrent.TimeUnit

/**
 * 纯本地离线中文 OCR 账单识图引擎（Google ML Kit Bundled Chinese）：
 * - 100% 端侧离线运行，不联网、不上传任何截图；
 * - 专为微信好友转账、微信/支付宝付款成功页、免密自动扣费与账单详情截图优化；
 * - 严格过滤收款/退款/普通聊天与非支付截图，杜绝误识别。
 */
object BillOcrEngine {

    data class OcrBillResult(
        val channel: String,
        val amountCents: Long,
        val merchant: String,
        val sourceTag: String,
        val rawSnippet: String,
        val detailKey: String = ""
    )

    private val recognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }

    /** 后台预热 ML Kit 离线中文模型，消除首次转账识图时 600~1200ms 冷启动延迟 */
    fun warmUpAsync() {
        AppExecutors.bg.execute {
            runCatching { recognizer }
        }
    }

    /** 将高分辨率全屏位图等比缩至 maxDim（960px）再送入 OCR，像素量直降 6~9 倍、识图提速 3 倍且大字精准度不降 */
    fun recognizeBitmapFastSync(bmp: Bitmap, maxDim: Int = 960): String? {
        val w = bmp.width
        val h = bmp.height
        val maxSide = maxOf(w, h)
        if (maxSide <= maxDim || w <= 0 || h <= 0) {
            return recognizeBitmapSync(bmp)
        }
        val scale = maxDim.toFloat() / maxSide.toFloat()
        val dstW = (w * scale).toInt().coerceAtLeast(1)
        val dstH = (h * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(bmp, dstW, dstH, true)
        return try {
            recognizeBitmapSync(scaled)
        } finally {
            if (scaled !== bmp) scaled.recycle()
        }
    }

    // 精准排除「别人转给你并由你收款 / 退款 / 提现 / 理财转入」；注意保留「<对方昵称>已收款」（己方发出转账后对方已收款页）
    private val incomingOrNonExpense = listOf(
        "待你确认收款", "待你收款", "请确认收款", "立即收钱", "已收钱", "你已收款",
        "已存入零钱", "已存入你的零钱", "查看零钱", "收款成功", "收到转账", "向你转账",
        "退款成功", "已全额退款", "转入成功", "转入零钱", "转入余额", "提现成功", "充值成功",
        "余额宝转入", "零钱通转入", "信用卡还款成功", "已退还", "退还给对方"
    )

    private val prePaymentInputMarkers = listOf(
        "请输入支付密码", "验证指纹", "指纹支付", "面容支付", "添加转账说明",
        "付款给个人", "付款给", "添加备注", "推荐使用微信支付", "拍摄照片", "拍攝照片", "所有图片",
        "按住说话", "按住 说话", "通讯录", "发消息", "扫一扫", "取消支付", "支付已取消", "已取消", "放弃支付",
        "确认支付", "立即支付", "立即转账", "确认转账", "正在支付", "付款中", "支付中", "转账中"
    )

    private val unpaidStatusMarkers = listOf(
        "待支付", "待付款", "等待支付", "等待付款", "等待买家付款", "未支付", "未付款", "未扣费", "未扣款",
        "去支付", "去付款", "付款失败", "支付失败", "交易失败", "扣费失败", "扣款失败", "交易关闭", "订单已关闭",
        "已取消", "取消支付", "支付超时", "付款超时", "支付未完成", "付款未完成", "请输入支付密码", "塞钱进红包",
        "正在支付", "付款中", "支付中", "转账中", "交易处理中", "待扣款", "待扣费", "扣款失败",
        "交易取消", "待付尾款", "尚未支付", "未完成支付", "支付已取消", "扣费中", "扣款中"
    )

    // 实时无障碍 OCR 专用：仅匹配「第一次刚付完款的即时结果页」关键词（绝不包含历史/详情页才有的提醒收款/已收款词）
    private val liveCompletedResultMarkers = listOf(
        "支付成功", "付款成功", "交易成功", "支付完成", "付款完成", "交易完成", "已支付", "已付款",
        "扣费成功", "扣款成功", "已扣费", "已扣款", "已转账", "转账成功",
        "待朋友确认收款", "待对方确认收款", "等待对方收款", "待朋友收款", "待对方收款", "等待朋友收款",
        "已存入对方零钱", "已转出"
    )

    // 历史/详情页强特征：实时无障碍自动识别遇到这些词直接跳过（避免点开已完成转账误弹）；主动截图/选图时照常支持
    private val liveHistoryDetailMarkers = listOf(
        "转账时间", "收款时间", "账单详情", "提醒对方收款", "重发通知", "已收款"
    )

    private val positiveAmountRegex = Regex("\\+\\s*[¥￥]?\\s*[0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?")
    private val negativeAmountRegex = Regex("(?<![0-9.:/-])[-−]\\s*[¥￥Y*×羊]?\\s*([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)(?![0-9.:/-])")
    // 兼容 ML Kit 中文 OCR 将微信粗体「¥」误识为 * / × / 羊 / Y / V（如「*0.01」）
    private val currencyAmountRegex = Regex("(?:[¥￥*×羊§£$]|(?<![A-Za-z])[YV])\\s*([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)")
    // 实时自动 OCR 严格两位小数正则：微信/支付宝所有真实支付与转账金额均必带 .XX，彻底杜绝把 7781 / 2026 / 键盘数字误认成大金额！
    private val strictNegativeDecimalRegex = Regex("(?<![0-9.:/-])[-−]\\s*[¥￥Y*×羊]?\\s*([0-9]{1,6}(?:,[0-9]{3})*\\.[0-9]{2})(?![0-9.:/-])")
    private val strictCurrencyDecimalRegex = Regex("(?:[¥￥*×羊§£$]|(?<![A-Za-z])[YV])\\s*([0-9]{1,6}(?:,[0-9]{3})*\\.[0-9]{2})(?![0-9])")
    private val labelAmountRegex = Regex("(?:金额|实付|支付金额|扣费金额|转账金额|合计|总计|付款)[：:\\s]*[¥￥Y*×羊]?\\s*([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)")
    private val strictLabelDecimalRegex = Regex("(?:金额|实付|支付金额|扣费金额|转账金额|合计|总计|付款)[：:\\s]*[¥￥Y*×羊]?\\s*([0-9]{1,6}(?:,[0-9]{3})*\\.[0-9]{2})(?![0-9])")
    private val standaloneDecimalRegex = Regex("^[-¥￥Y*×羊\\s]*([0-9]{1,6}(?:,[0-9]{3})*\\.[0-9]{2})\\s*元?$")
    private val inlineDecimalAmountRegex = Regex("(?<![0-9.:\\-])([0-9]{1,6}(?:,[0-9]{3})*\\.[0-9]{2})(?![0-9.:\\-])")

    private val waitReceiverRegex = Regex("待([^\\s，,。]{1,20}?)(?:确认)?收款")
    private val recipientAcceptedRegex = Regex("([^\\s，,。]{1,20}?)已收款")
    private val transferTimeRegex = Regex("转账时间[：:\\s]*([0-9]{4}[年\\-/][0-9]{1,2}[月\\-/][0-9]{1,2}日?\\s*[0-9]{1,2}:[0-9]{2}(?::[0-9]{2})?)")
    private val transactionNumberRegex = Regex("(?:微信支付单号|支付宝交易号|支付单号|交易单号|交易流水号|交易号)[：:\\s]*([0-9]{12,64})(?![0-9])")
    private val transferToRegex = Regex("(?:转给|转账给|收款方|收款人|商户全称|商户名称|商品|扣费项目)[：:\\s]+([^\\n，,。]{1,28})")

    /** 判断 OCR 结果是否仅包含系统状态栏文字（典型 FLAG_SECURE 支付密码窗黑屏特征：仅有 9:02 / 5G / 电量，无业务中文） */
    fun isSecureBlackScreenOcr(rawText: String?): Boolean {
        if (rawText.isNullOrBlank()) return true
        val stripped = rawText.replace(Regex("\\s+"), "")
        if (stripped.isEmpty()) return true
        val noCarrier = stripped
            .replace("中国移动", "")
            .replace("中国联通", "")
            .replace("中国电信", "")
            .replace("中国广电", "")
        val hasCjk = noCarrier.any { ch -> ch in '\u4E00'..'\u9FFF' }
        return !hasCjk && noCarrier.length <= 36
    }

    /** 判断文本是否处于尚未付款完成的「输入金额/输密码/转圈/选图」阶段 */
    fun isPrePaymentInputText(rawText: String): Boolean {
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val flat = lines.joinToString(" ")
        if (hasUnpaidStatus(flat)) return true
        val hasResult = liveCompletedResultMarkers.any(flat::contains) ||
            (!flat.contains("待你") && waitReceiverRegex.containsMatchIn(flat)) ||
            (flat.contains("转账时间") && recipientAcceptedRegex.containsMatchIn(flat))
        if (hasResult) return false
        if (prePaymentInputMarkers.any { flat.contains(it) }) return true
        // 未付款扫码/转账输入页特征：有独立「付款」「转账」按钮或「金额/金額/全额」标签，但无「完成」按钮
        val hasPayActionBtn = lines.any { it == "付款" || it == "转账" } ||
            Regex("(?:^|\\s)(?:付款|转账)(?:\\s|$)").containsMatchIn(flat)
        val hasDoneBtn = lines.any { it == "完成" || it == "返回商家" }
        if (hasPayActionBtn && !hasDoneBtn) return true
        return (flat.contains("转账金额") || flat.contains("付款金额")) && !flat.contains("已转账") && !flat.contains("收款")
    }

    internal fun hasUnpaidStatus(text: String): Boolean = unpaidStatusMarkers.any(text::contains)

    internal fun resultDetailKey(text: String): String =
        transactionNumberRegex.find(text)?.groupValues?.get(1)?.let { "payment:$it" }
            ?: transferTimeRegex.find(text)?.groupValues?.get(1)?.replace(Regex("\\s+"), "").orEmpty()

    fun recognizeBitmapSync(bmp: Bitmap): String? {
        return try {
            val image = InputImage.fromBitmap(bmp, 0)
            val result = Tasks.await(recognizer.process(image), 8L, TimeUnit.SECONDS)
            result?.text?.trim()?.takeIf { it.isNotEmpty() }
        } catch (t: Throwable) {
            null
        }
    }

    fun recognizeUriSync(ctx: Context, uri: Uri): OcrBillResult? {
        val bmp = decodeScaledBitmap(ctx, uri, 1200) ?: return null
        return try {
            val text = recognizeBitmapSync(bmp) ?: return null
            parseOcrText(text)
        } finally {
            bmp.recycle()
        }
    }

    /** 供截屏监听器使用：区分「图片尚未落盘/解码失败(decoded=false)」与「解码成功但非账单(decoded=true, result=null)」 */
    fun recognizeUriWithStatusSync(ctx: Context, uri: Uri): Pair<Boolean, OcrBillResult?> {
        val bmp = decodeScaledBitmap(ctx, uri, 1200) ?: return false to null
        return try {
            val text = recognizeBitmapSync(bmp) ?: return true to null
            true to parseOcrText(text)
        } finally {
            bmp.recycle()
        }
    }

    /**
     * 将 OCR 识别出的整页多行文本解析为结构化支出（严格校验支付上下文与排除收款/退款）。
     * @param strictLiveMode true 用于无障碍自动内存识图：必须命中明确「已完成/待接收/极简完成页」强特征，绝不因裸「微信支付」或未付款输入页误触发！
     */
    fun parseOcrText(
        rawText: String,
        strictLiveMode: Boolean = false,
        redPacketSenderActivity: Boolean = false
    ): OcrBillResult? {
        val lines = PaymentReceipts.lines(rawText)
        if (lines.isEmpty()) return null
        val flat = lines.joinToString(" ")
        if (hasUnpaidStatus(flat) || PaymentReceipts.invalidExpense(flat)) return null
        if (!strictLiveMode) {
            if (PaymentReceipts.unsuitableScreenshot(lines)) return null
            if (PaymentReceipts.bankDetail(lines)) return PaymentReceipts.bank(lines)
            if (lines.any { it == "收入" || it == "收款" || it == "收款详情" || it == "收款凭证" } ||
                positiveAmountRegex.containsMatchIn(flat) && !negativeAmountRegex.containsMatchIn(flat)) return null
            if ("订单详情" in lines) return PaymentReceipts.paidOrder(lines)
        }

        // 实时识别跳过历史转账详情，主动识图仍允许读取。
        if (strictLiveMode && (PaymentReceipts.liveHistory(lines) || liveHistoryDetailMarkers.any(flat::contains))) return null

        val mentionsWeChatRedPacket = flat.contains("红包") && !flat.contains("支付宝") &&
            !flat.contains("红包抵扣") && !flat.contains("红包优惠")
        if (redPacketSenderActivity || mentionsWeChatRedPacket) {
            if (prePaymentInputMarkers.any(flat::contains)) return null
            val cents = WeChatRedPacket.parseCompletedScreen(
                lines, senderActivity = redPacketSenderActivity, allowPaidHistory = !strictLiveMode
            ) ?: return null
            return OcrBillResult(
                channel = BillRecord.CHANNEL_WECHAT,
                amountCents = cents,
                merchant = WeChatRedPacket.LABEL,
                sourceTag = WeChatRedPacket.LABEL,
                rawSnippet = WeChatRedPacket.LABEL,
                detailKey = resultDetailKey(flat)
            )
        }

        val completed = PaymentReceipts.completed(lines)
        val booked = !strictLiveMode && PaymentReceipts.bookedWallet(lines, flat)
        if (!completed && !booked && isPrePaymentInputText(rawText)) return null

        val hasWaitPayee = !flat.contains("待你") && waitReceiverRegex.containsMatchIn(flat)
        val acceptedMatch = if (strictLiveMode) null else recipientAcceptedRegex.find(flat)
        val hasRecipientAccepted = acceptedMatch != null &&
            !acceptedMatch.groupValues[1].endsWith("你") &&
            !acceptedMatch.groupValues[1].endsWith("我") &&
            !flat.contains("已存入零钱") &&
            !flat.contains("已存入你的零钱") &&
            !flat.contains("向你转账")
        val hasDoneButton = lines.any { it == "完成" || it == "返回商家" } ||
            Regex("(?:^|\\s)完成(?:\\s|$)").containsMatchIn(flat)
        val isMinimalCompletePage = strictLiveMode && hasDoneButton && lines.size <= 12 &&
            (strictCurrencyDecimalRegex.containsMatchIn(flat) || strictNegativeDecimalRegex.containsMatchIn(flat))
        val hasLiveCompletedMarker = hasWaitPayee || isMinimalCompletePage || completed || booked ||
            (if (strictLiveMode) PaymentReceipts.liveCompleted(lines) || liveCompletedResultMarkers.any(flat::contains)
             else lines.any { it in liveCompletedResultMarkers })
        val hasPayContext = if (strictLiveMode) {
            hasLiveCompletedMarker
        } else {
            hasLiveCompletedMarker || (hasRecipientAccepted && flat.contains("转账时间"))
        }
        if (!hasPayContext) return null

        // 2. 严格排除收款/退款/提现/别人转给你
        if (incomingOrNonExpense.any { flat.contains(it) }) return null
        // 单独出现「已收款」且无对方前缀和转账时间特征时，视为收款页忽略
        if (flat.contains("已收款") && !hasRecipientAccepted && !flat.contains("转账时间")) return null
        // 如果页面同时不含负号支出且出现明显「+¥xx」收款金额，视为收入忽略
        if (positiveAmountRegex.containsMatchIn(flat) && !negativeAmountRegex.containsMatchIn(flat) &&
            (flat.contains("收入") || flat.contains("收款") || flat.contains("退款"))
        ) {
            return null
        }

        // 3. 识别渠道
        val channel = when {
            flat.contains("支付宝") || flat.contains("花呗") || flat.contains("蚂蚁") -> BillRecord.CHANNEL_ALIPAY
            flat.contains("微信") || flat.contains("零钱") || flat.contains("确认收款") ||
                hasWaitPayee || hasRecipientAccepted || isMinimalCompletePage || flat.contains("微信支付") -> BillRecord.CHANNEL_WECHAT
            flat.contains("云闪付") || flat.contains("银行") || flat.contains("银联") -> BillRecord.CHANNEL_BANK
            else -> BillRecord.CHANNEL_WECHAT
        }

        // 截图必须有已付款凭据，不能在实付金额冲突时回退到商品价或余额。
        val cents = when {
            completed -> PaymentReceipts.paidAmount(lines, live = strictLiveMode)
            booked -> PaymentReceipts.walletAmount(lines)
            strictLiveMode && PaymentReceipts.liveCompleted(lines) -> PaymentReceipts.liveAmount(lines)
            else -> extractBestAmountCents(lines, flat, strictDecimalOnly = strictLiveMode)
        } ?: return null

        // 5. 判定交易类型标签
        val isTransfer = flat.contains("已转账") || flat.contains("转账成功") ||
            hasWaitPayee || hasRecipientAccepted ||
            flat.contains("提醒对方收款") || flat.contains("重发通知") ||
            flat.contains("1天内朋友未确认") || flat.contains("24小时内朋友未确认") ||
            flat.contains("将退还给你") || flat.contains("转账时间") ||
            flat.contains("已存入对方零钱") || flat.contains("微信转账") || flat.contains("转账给") ||
            flat.contains("已转出")
        val isAutoDebit = flat.contains("自动扣费") || flat.contains("自动续费") ||
            flat.contains("免密") || flat.contains("扣费凭证") || flat.contains("代扣")
        val sourceTag = when {
            isTransfer -> "识图·转账"
            isAutoDebit -> "识图·自动扣费"
            isMinimalCompletePage -> "识图·付款"
            else -> "识图·账单"
        }

        // 6. 提取转账对象或商户名 + 转账时间指纹（用于详情页防重）
        val merchant = extractMerchantFromOcr(lines, flat, channel, isTransfer, acceptedMatch?.groupValues?.getOrNull(1))
        val detailKey = resultDetailKey(flat)
        return OcrBillResult(
            channel = channel,
            amountCents = cents,
            merchant = merchant,
            sourceTag = sourceTag,
            rawSnippet = flat.take(120),
            detailKey = detailKey
        )
    }

    private fun extractBestAmountCents(lines: List<String>, flat: String, strictDecimalOnly: Boolean = false): Long? {
        // 合并相邻拆分的「￥ / * / -」「50.00」行
        val merged = ArrayList<String>(lines.size)
        var i = 0
        while (i < lines.size) {
            val cur = lines[i]
            if ((cur == "¥" || cur == "￥" || cur == "*" || cur == "×" || cur == "Y" || cur == "-¥" || cur == "-￥" || cur == "-") && i + 1 < lines.size) {
                merged.add(cur + lines[i + 1])
                i += 2
            } else {
                merged.add(cur)
                i += 1
            }
        }
        val mergedFlat = merged.joinToString(" ")

        val negRe = if (strictDecimalOnly) strictNegativeDecimalRegex else negativeAmountRegex
        val curRe = if (strictDecimalOnly) strictCurrencyDecimalRegex else currencyAmountRegex
        val lblRe = if (strictDecimalOnly) strictLabelDecimalRegex else labelAmountRegex

        // 1) 带负号金额（账单详情页最典型，如 -25.00 / -¥25.00）
        negRe.find(mergedFlat)?.groupValues?.getOrNull(1)?.let { raw ->
            BillMoney.parseToCents(raw)?.let { return it }
        }
        // 2) 带货币符号或 OCR 近似符号金额（如 ￥50.00 / ¥19.90 / *0.01）
        for (line in merged) {
            curRe.find(line)?.groupValues?.getOrNull(1)?.let { raw ->
                BillMoney.parseToCents(raw)?.let { return it }
            }
        }
        // 3) 金额标签后数值
        lblRe.find(mergedFlat)?.groupValues?.getOrNull(1)?.let { raw ->
            BillMoney.parseToCents(raw)?.let { return it }
        }
        // 4) 独立两位小数行（跳过时间、日期、超长单号）
        for (line in merged) {
            val m = standaloneDecimalRegex.matchEntire(line) ?: continue
            BillMoney.parseToCents(m.groupValues[1])?.let { return it }
        }
        // 5) 行内独立两位小数兜底（针对「待●确认收款 *0.01 完成」被 OCR 拼成同一行的场景；严格带 .XX 绝不误抓整数）
        inlineDecimalAmountRegex.find(mergedFlat)?.groupValues?.getOrNull(1)?.let { raw ->
            BillMoney.parseToCents(raw)?.let { return it }
        }
        return if (!strictDecimalOnly) BillTextParser.extractAmountCents(mergedFlat) else null
    }

    private fun extractMerchantFromOcr(
        lines: List<String>,
        flat: String,
        channel: String,
        isTransfer: Boolean,
        acceptedPrefix: String? = null
    ): String {
        if (isTransfer) {
            val waitName = waitReceiverRegex.find(flat)?.groupValues?.getOrNull(1)?.trim()
                ?.takeIf { it.isNotEmpty() && it != "朋友" && it != "对方" && !it.contains("你") }
            if (waitName != null) {
                val cleaned = MerchantCleaner.clean(waitName)
                if (cleaned.isNotEmpty()) return "转账·$cleaned"
            }

            val accName = acceptedPrefix?.trim()
                ?.takeIf { it.isNotEmpty() && it != "朋友" && it != "对方" && !it.contains("你") && !it.contains("我") }
            if (accName != null) {
                val cleaned = MerchantCleaner.clean(accName)
                if (cleaned.isNotEmpty()) return "转账·$cleaned"
            }

            val toName = transferToRegex.find(flat)?.groupValues?.getOrNull(1)?.trim()
                ?.takeIf { it.isNotEmpty() && !it.contains("微信支付") && !it.contains("零钱") }
            if (toName != null) {
                val cleaned = MerchantCleaner.clean(toName)
                if (cleaned.isNotEmpty()) return "转账·$cleaned"
            }

            return if (channel == BillRecord.CHANNEL_ALIPAY) "支付宝转账" else "微信转账"
        }

        // 优先标签提取（商户全称 / 收款方 / 扣费项目 / 商品）
        transferToRegex.find(flat)?.groupValues?.getOrNull(1)?.let { raw ->
            val cleaned = MerchantCleaner.clean(raw)
            if (cleaned.isNotEmpty() && !cleaned.contains("微信支付") && !cleaned.contains("支付宝")) {
                return cleaned
            }
        }

        // 其次从短行中挑选最像商户名/收款对象的行（过滤状态栏 5G/5GA/运营商 与页面按钮）
        val noise = setOf(
            "支付成功", "付款成功", "交易成功", "账单详情", "微信支付", "支付宝", "完成",
            "付款方式", "支付方式", "当前状态", "支付时间", "交易单号", "商户单号",
            "全部", "零钱", "银行卡", "服务通知", "扣费凭证", "电子回单",
            "提醒对方收款", "重发通知", "转账时间", "收款时间",
            "5G", "5GA", "4G", "HD", "VoLTE", "中国移动", "中国联通", "中国电信", "中国广电"
        )
        val cand = lines.firstOrNull { line ->
            line.length in 2..24 &&
                line !in noise &&
                !line.contains("支付成功") &&
                !line.contains("付款成功") &&
                !line.contains("交易成功") &&
                !line.contains("确认收款") &&
                !line.contains("已收款") &&
                !line.contains("零钱") &&
                !line.contains("银行") &&
                !line.contains("优惠") &&
                !line.contains("单号") &&
                !line.contains("时间") &&
                !line.contains("状态") &&
                !line.contains("¥") &&
                !line.contains("￥") &&
                !line.contains("100。") &&
                !line.contains("截长屏") &&
                !line.contains("小爱识屏") &&
                !line.contains("转发截图") &&
                !line.matches(Regex("^[0-9A-Za-z.%:/\\-\\s]{1,10}$")) &&
                line.any { it.isLetterOrDigit() }
        }
        return MerchantCleaner.clean(cand)
    }

    private fun decodeScaledBitmap(ctx: Context, uri: Uri, maxDim: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxDim) sample *= 2
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        } catch (t: Throwable) {
            null
        }
    }
}

/**
 * 截屏自动识图监听器：
 * 监听 MediaStore 图片新增事件（零轮询、待机 0 耗电），在限定时间范围内查找新截图，
 * 本地离线 OCR 识别为支出/转账后自动落盘至「待确认支出」并触发浮窗确认。
 */
object BillScreenshotObserver {

    private val registrationLock = Any()
    private const val RECENT_SCREENSHOT_SECONDS = 18
    private const val MAX_SCREENSHOTS_PER_SCAN = 4
    private const val MAX_PROCESSED_IDS = 64
    private val processedIds = LinkedHashSet<Long>()
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var observer: ContentObserver? = null

    val mediaReadPermission: String
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

    fun hasMediaReadPermission(ctx: Context): Boolean =
        ctx.checkSelfPermission(mediaReadPermission) == PackageManager.PERMISSION_GRANTED

    fun syncRegistration(ctx: Context): Boolean = synchronized(registrationLock) {
        val app = ctx.applicationContext
        val prefs = BillPrefs(app)
        if (!prefs.autoScreenshotEnabled || !hasMediaReadPermission(app)) {
            observer?.let { current ->
                observer = null
                runCatching { app.contentResolver.unregisterContentObserver(current) }
                    .onFailure { AppLog.d(app, "bill_ocr", "解除截屏监听失败", it) }
            }
            return@synchronized false
        }
        if (observer != null) return@synchronized true

        val obs = object : ContentObserver(mainHandler) {
            private val scan = Runnable {
                AppExecutors.bg.execute { checkRecentScreenshots(app, this, retryAttempt = 0) }
            }

            override fun onChange(selfChange: Boolean, uri: Uri?) {
                super.onChange(selfChange, uri)
                if (observer !== this || !prefs.autoScreenshotEnabled) return
                mainHandler.removeCallbacks(scan)
                mainHandler.postDelayed(scan, 380L)
            }
        }
        runCatching {
            app.contentResolver.registerContentObserver(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                true,
                obs
            )
            observer = obs
            true
        }.getOrElse {
            AppLog.d(app, "bill_ocr", "注册截屏监听失败", it)
            false
        }
    }

    private fun scheduleFlushRetry(app: Context, source: ContentObserver, retryAttempt: Int) {
        if (retryAttempt >= 4) return
        mainHandler.postDelayed({
            AppExecutors.bg.execute { checkRecentScreenshots(app, source, retryAttempt + 1) }
        }, 450L)
    }

    @Synchronized
    private fun checkRecentScreenshots(app: Context, source: ContentObserver, retryAttempt: Int) {
        val prefs = BillPrefs(app)
        fun active() = observer === source && prefs.autoScreenshotEnabled && hasMediaReadPermission(app)
        if (!active()) return
        val idColumn = MediaStore.Images.Media._ID
        val nameColumn = MediaStore.Images.Media.DISPLAY_NAME
        val dateColumn = MediaStore.Images.Media.DATE_ADDED
        val pendingColumn = MediaStore.Images.Media.IS_PENDING
        val pathColumn = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) MediaStore.Images.Media.RELATIVE_PATH
            else {
                @Suppress("DEPRECATION")
                MediaStore.Images.Media.DATA
            }
        val projection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            arrayOf(idColumn, nameColumn, dateColumn, pathColumn, pendingColumn)
        else arrayOf(idColumn, nameColumn, dateColumn, pathColumn)
        val now = System.currentTimeMillis() / 1000L
        val candidates = runCatching {
            app.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                "$dateColumn >= ? AND $dateColumn <= ?",
                arrayOf((now - RECENT_SCREENSHOT_SECONDS).toString(), now.toString()),
                "$dateColumn DESC, $idColumn DESC"
            )?.use { cursor ->
                val idIndex = cursor.getColumnIndexOrThrow(idColumn)
                val nameIndex = cursor.getColumnIndexOrThrow(nameColumn)
                val pathIndex = cursor.getColumnIndexOrThrow(pathColumn)
                val pendingIndex = cursor.getColumnIndex(pendingColumn)
                buildList {
                    while (size < MAX_SCREENSHOTS_PER_SCAN && cursor.moveToNext()) {
                        val id = cursor.getLong(idIndex)
                        if (id in processedIds) continue
                        val path = cursor.getString(pathIndex).orEmpty()
                        val name = cursor.getString(nameIndex).orEmpty()
                        if (isScreenshotMedia(path, name)) {
                            add(Screenshot(id, pendingIndex >= 0 && cursor.getInt(pendingIndex) != 0))
                        }
                    }
                }
            }.orEmpty()
        }.getOrElse {
            AppLog.d(app, "bill_ocr", "查询近期截屏失败", it)
            return
        }

        var retry = false
        for ((id, pending) in candidates.asReversed()) {
            if (!active()) return
            if (pending) {
                retry = true
                continue
            }
            val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
            val (decoded, parsed) = BillOcrEngine.recognizeUriWithStatusSync(app, uri)
            if (!decoded) {
                retry = true
                continue
            }
            if (!active()) return
            processedIds.add(id)
            if (processedIds.size > MAX_PROCESSED_IDS) processedIds.remove(processedIds.first())
            if (parsed == null) continue

            BillCaptureDispatcher.dispatch(
                ctx = app,
                source = "截屏OCR",
                channel = parsed.channel,
                amountCents = parsed.amountCents,
                merchant = parsed.merchant,
                rawText = parsed.rawSnippet,
                sourceTag = parsed.sourceTag,
                detailKey = parsed.detailKey
            )
        }
        if (retry) scheduleFlushRetry(app, source, retryAttempt)
    }

    private data class Screenshot(val id: Long, val pending: Boolean)
}

internal fun isScreenshotMedia(path: String, name: String): Boolean {
    val location = path.lowercase()
    val filename = name.lowercase()
    return listOf("screenshot", "screen_shot", "截屏", "截图").any { it in location || it in filename }
}
