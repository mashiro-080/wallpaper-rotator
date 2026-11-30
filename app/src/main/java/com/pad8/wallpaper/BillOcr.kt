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
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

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
        val rawSnippet: String
    )

    private val recognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }

    private val incomingOrNonExpense = listOf(
        "待你确认收款", "请确认收款", "立即收钱", "已收钱", "已收款",
        "收款成功", "收到转账", "向你转账", "退款成功", "已全额退款",
        "转入成功", "转入零钱", "转入余额", "提现成功", "充值成功",
        "余额宝转入", "零钱通转入", "信用卡还款成功", "已退还"
    )

    private val paymentContextMarkers = listOf(
        "支付成功", "付款成功", "交易成功", "已转账", "转账成功",
        "待朋友确认收款", "待对方确认收款", "确认收款", "已存入对方零钱",
        "自动扣费", "免密支付", "扣费成功", "扣费凭证", "支付凭证",
        "账单详情", "微信支付", "支付宝", "付款方式", "支付方式",
        "当前状态", "收款方", "商户全称", "交易单号", "实付", "扣款"
    )

    private val positiveAmountRegex = Regex("\\+\\s*[¥￥]?\\s*[0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?")
    private val negativeAmountRegex = Regex("-\\s*[¥￥Y]?\\s*([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)")
    private val currencyAmountRegex = Regex("(?:[¥￥]|(?<![A-Za-z])Y)\\s*([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)")
    private val labelAmountRegex = Regex("(?:金额|实付|支付金额|扣费金额|转账金额|合计|总计|付款)[：:\\s]*[¥￥Y]?\\s*([0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)")
    private val standaloneDecimalRegex = Regex("^[-¥￥Y\\s]*([0-9]{1,6}(?:,[0-9]{3})*\\.[0-9]{2})\\s*元?$")

    private val waitReceiverRegex = Regex("待([^\\s，,。]{1,20}?)确认收款")
    private val transferToRegex = Regex("(?:转给|转账给|收款方|收款人|商户全称|商户名称|商品|扣费项目)[：:\\s]+([^\\n，,。]{1,28})")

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
        val bmp = decodeScaledBitmap(ctx, uri, 1600) ?: return null
        return try {
            val text = recognizeBitmapSync(bmp) ?: return null
            parseOcrText(text)
        } finally {
            bmp.recycle()
        }
    }

    fun recognizeBitmapForBillSync(bmp: Bitmap): OcrBillResult? {
        val text = recognizeBitmapSync(bmp) ?: return null
        return parseOcrText(text)
    }

    /** 将 OCR 识别出的整页多行文本解析为结构化支出（严格校验支付上下文与排除收款/退款） */
    fun parseOcrText(rawText: String): OcrBillResult? {
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null
        val joined = lines.joinToString("\n")
        val flat = lines.joinToString(" ")

        // 1. 必须命中支付/转账/账单语义特征，过滤普通聊天、游戏、文章截图
        val hasPayContext = paymentContextMarkers.any { flat.contains(it) }
        if (!hasPayContext) return null

        // 2. 严格排除收款/退款/提现/别人转给你
        if (incomingOrNonExpense.any { flat.contains(it) }) return null
        // 如果页面同时不含负号支出且出现明显「+¥xx」收款金额，视为收入忽略
        if (positiveAmountRegex.containsMatchIn(flat) && !negativeAmountRegex.containsMatchIn(flat) &&
            (flat.contains("收入") || flat.contains("收款") || flat.contains("退款"))
        ) {
            return null
        }

        // 3. 识别渠道
        val channel = when {
            flat.contains("支付宝") || flat.contains("花呗") || flat.contains("蚂蚁") -> BillRecord.CHANNEL_ALIPAY
            flat.contains("微信") || flat.contains("零钱") || flat.contains("确认收款") || flat.contains("微信支付") -> BillRecord.CHANNEL_WECHAT
            flat.contains("云闪付") || flat.contains("银行") || flat.contains("银联") -> BillRecord.CHANNEL_BANK
            else -> BillRecord.CHANNEL_WECHAT
        }

        // 4. 提取核心支出金额（优先级：-¥xx > ¥xx > 金额标签 > 独立两位小数行）
        val cents = extractBestAmountCents(lines, flat) ?: return null

        // 5. 判定交易类型标签
        val isTransfer = flat.contains("已转账") || flat.contains("转账成功") ||
            (flat.contains("待") && flat.contains("确认收款") && !flat.contains("待你")) ||
            flat.contains("已存入对方零钱") || flat.contains("微信转账") || flat.contains("转账给") ||
            flat.contains("已转出")
        val isAutoDebit = flat.contains("自动扣费") || flat.contains("自动续费") ||
            flat.contains("免密") || flat.contains("扣费凭证") || flat.contains("代扣")
        val sourceTag = when {
            isTransfer -> "识图·转账"
            isAutoDebit -> "识图·自动扣费"
            else -> "识图·账单"
        }

        // 6. 提取转账对象或商户名
        val merchant = extractMerchantFromOcr(lines, flat, channel, isTransfer)
        return OcrBillResult(
            channel = channel,
            amountCents = cents,
            merchant = merchant,
            sourceTag = sourceTag,
            rawSnippet = flat.take(120)
        )
    }

    private fun extractBestAmountCents(lines: List<String>, flat: String): Long? {
        // 合并相邻拆分的「￥」「50.00」行
        val merged = ArrayList<String>(lines.size)
        var i = 0
        while (i < lines.size) {
            val cur = lines[i]
            if ((cur == "¥" || cur == "￥" || cur == "-¥" || cur == "-￥") && i + 1 < lines.size) {
                merged.add(cur + lines[i + 1])
                i += 2
            } else {
                merged.add(cur)
                i += 1
            }
        }
        val mergedFlat = merged.joinToString(" ")

        // 1) 带负号金额（账单详情页最典型，如 -25.00 / -¥25.00）
        negativeAmountRegex.find(mergedFlat)?.groupValues?.getOrNull(1)?.let { raw ->
            BillMoney.parseToCents(raw)?.let { return it }
        }
        // 2) 带货币符号金额（微信转账/支付成功页最典型，如 ￥50.00 / ¥19.90）
        for (line in merged) {
            currencyAmountRegex.find(line)?.groupValues?.getOrNull(1)?.let { raw ->
                BillMoney.parseToCents(raw)?.let { return it }
            }
        }
        // 3) 金额标签后数值
        labelAmountRegex.find(mergedFlat)?.groupValues?.getOrNull(1)?.let { raw ->
            BillMoney.parseToCents(raw)?.let { return it }
        }
        // 4) 独立两位小数行（跳过时间、日期、超长单号）
        for (line in merged) {
            val m = standaloneDecimalRegex.matchEntire(line) ?: continue
            BillMoney.parseToCents(m.groupValues[1])?.let { return it }
        }
        return BillTextParser.extractAmountCents(mergedFlat)
    }

    private fun extractMerchantFromOcr(
        lines: List<String>,
        flat: String,
        channel: String,
        isTransfer: Boolean
    ): String {
        if (isTransfer) {
            val waitName = waitReceiverRegex.find(flat)?.groupValues?.getOrNull(1)?.trim()
                ?.takeIf { it.isNotEmpty() && it != "朋友" && it != "对方" && !it.contains("你") }
            if (waitName != null) return "转账·${MerchantCleaner.clean(waitName)}"

            val toName = transferToRegex.find(flat)?.groupValues?.getOrNull(1)?.trim()
                ?.takeIf { it.isNotEmpty() && !it.contains("微信支付") && !it.contains("零钱") }
            if (toName != null) return "转账·${MerchantCleaner.clean(toName)}"

            return if (channel == BillRecord.CHANNEL_ALIPAY) "支付宝转账" else "微信转账"
        }

        // 优先标签提取（商户全称 / 收款方 / 扣费项目 / 商品）
        transferToRegex.find(flat)?.groupValues?.getOrNull(1)?.let { raw ->
            val cleaned = MerchantCleaner.clean(raw)
            if (cleaned.isNotEmpty() && !cleaned.contains("微信支付") && !cleaned.contains("支付宝")) {
                return cleaned
            }
        }

        // 其次从短行中挑选最像商户名的行
        val noise = setOf(
            "支付成功", "付款成功", "交易成功", "账单详情", "微信支付", "支付宝", "完成",
            "付款方式", "支付方式", "当前状态", "支付时间", "交易单号", "商户单号",
            "全部", "零钱", "银行卡", "服务通知", "扣费凭证", "电子回单"
        )
        val cand = lines.firstOrNull { line ->
            line.length in 2..24 &&
                line !in noise &&
                !line.contains("支付成功") &&
                !line.contains("付款成功") &&
                !line.contains("交易成功") &&
                !line.contains("确认收款") &&
                !line.contains("零钱") &&
                !line.contains("银行") &&
                !line.contains("优惠") &&
                !line.contains("单号") &&
                !line.contains("时间") &&
                !line.contains("状态") &&
                !line.contains("¥") &&
                !line.contains("￥") &&
                !line.all { ch -> ch.isDigit() || ch == '.' || ch == ':' || ch == '-' || ch == '/' || ch == ' ' }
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
 * 监听 MediaStore 图片新增事件（零轮询、待机 0 耗电），仅处理最近 15 秒内产生的 Screenshots 截图，
 * 本地离线 OCR 识别为支出/转账后自动落盘至「待确认支出」并触发浮窗确认。
 */
object BillScreenshotObserver {

    private val registered = AtomicBoolean(false)
    private val lastProcessedMediaId = AtomicLong(-1L)
    private val lastScanAt = AtomicLong(0L)
    private var observer: ContentObserver? = null

    fun hasMediaReadPermission(ctx: Context): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ctx.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED
    }

    fun ensureRegistered(ctx: Context) {
        val app = ctx.applicationContext
        if (!BillPrefs(app).screenshotOcrEnabled) return
        if (!hasMediaReadPermission(app)) return
        if (!registered.compareAndSet(false, true)) return

        val obs = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                super.onChange(selfChange, uri)
                if (!BillPrefs(app).autoCaptureEnabled || !BillPrefs(app).screenshotOcrEnabled) return
                val now = System.currentTimeMillis()
                // 截屏写入通常会连发 2~3 次 onChange，防抖 900ms 等待文件落盘完整
                if (now - lastScanAt.get() < 900L) return
                lastScanAt.set(now)
                Handler(Looper.getMainLooper()).postDelayed({
                    AppExecutors.bg.execute { checkLatestScreenshot(app) }
                }, 700L)
            }
        }
        runCatching {
            app.contentResolver.registerContentObserver(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                true,
                obs
            )
            observer = obs
        }.onFailure {
            registered.set(false)
        }
    }

    fun unregister(ctx: Context) {
        val obs = observer ?: return
        observer = null
        registered.set(false)
        runCatching { ctx.applicationContext.contentResolver.unregisterContentObserver(obs) }
    }

    private fun checkLatestScreenshot(app: Context) {
        if (!hasMediaReadPermission(app)) return
        val proj = mutableListOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.DATE_ADDED
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            proj.add(MediaStore.Images.Media.RELATIVE_PATH)
        } else {
            @Suppress("DEPRECATION")
            proj.add(MediaStore.Images.Media.DATA)
        }
        val sort = "${MediaStore.Images.Media.DATE_ADDED} DESC"
        val nowSec = System.currentTimeMillis() / 1000L

        runCatching {
            app.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                proj.toTypedArray(),
                null,
                null,
                sort
            )?.use { c ->
                if (!c.moveToFirst()) return
                val id = c.getLong(c.getColumnIndexOrThrow(MediaStore.Images.Media._ID))
                if (id == lastProcessedMediaId.get()) return
                val dateAdded = c.getLong(c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED))
                if (nowSec - dateAdded > 18L) return

                val name = c.getString(c.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)).orEmpty().lowercase()
                val pathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    MediaStore.Images.Media.RELATIVE_PATH
                } else {
                    @Suppress("DEPRECATION")
                    MediaStore.Images.Media.DATA
                }
                val path = c.getString(c.getColumnIndexOrThrow(pathCol)).orEmpty().lowercase()
                val isShot = path.contains("screenshot") || name.contains("screenshot") ||
                    path.contains("截屏") || name.contains("截屏") || name.contains("screen_shot")
                if (!isShot) return

                lastProcessedMediaId.set(id)
                val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                val parsed = BillOcrEngine.recognizeUriSync(app, uri) ?: return

                BillCaptureDispatcher.dispatch(
                    ctx = app,
                    source = "截屏OCR",
                    channel = parsed.channel,
                    amountCents = parsed.amountCents,
                    merchant = parsed.merchant,
                    rawText = parsed.rawSnippet,
                    sourceTag = parsed.sourceTag
                )
            }
        }
    }
}
