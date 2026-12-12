package com.pad8.wallpaper

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

/** 账本模型（单笔选多账本时，每个账本独立存一份账单副本，统计完全隔离） */
data class BillLedger(
    val id: String,
    val name: String,
    val createdAt: Long = System.currentTimeMillis()
)

/** 支付种类模型（设置里可自由增删改，按 useCount 自动频率排序） */
data class BillCategory(
    val id: String,
    val name: String,
    val colorHex: Int,
    val useCount: Int = 0,
    val isIncome: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

/** 单条账单明细：金额以「分（Long）」精确存储，杜绝浮点精度误差 */
data class BillRecord(
    val id: String,
    val ledgerId: String,
    val type: String = TYPE_EXPENSE, // "expense" | "income"
    val amountCents: Long,
    val categoryName: String,
    val remark: String = "",
    val merchant: String = "",
    val channel: String = CHANNEL_MANUAL, // "wechat" | "alipay" | "manual"
    val timestamp: Long = System.currentTimeMillis(),
    val autoBooked: Boolean = false,
    val paymentTime: Long? = null,
    val receiptKey: String = "",
    val merchantKey: String = ""
) {
    companion object {
        const val TYPE_EXPENSE = "expense"
        const val TYPE_INCOME = "income"
        const val CHANNEL_WECHAT = "wechat"
        const val CHANNEL_ALIPAY = "alipay"
        const val CHANNEL_BANK = "bank"
        const val CHANNEL_MANUAL = "manual"
    }
}

/** 捕获后暂存的待确认支出（浮窗未记/关闭/超时后保留在记账主界面，保留原始扣费时间） */
data class PendingBill(
    val id: String,
    val channel: String,
    val amountCents: Long,
    val merchant: String = "",
    val rawText: String = "",
    val timestamp: Long = System.currentTimeMillis(),
    val sourceTag: String = "自动捕获",
    val merchantKey: String = "",
    val paymentTime: Long? = null,
    val receiptKey: String = ""
)

internal enum class BillSaveResult { SAVED, ALREADY_RESOLVED, WRITE_FAILED }

/** 最近 30 条通知/无障碍/OCR 捕获诊断日志，方便在小米澎湃 OS 排查新文案 */
data class BillCaptureLogEntry(
    val timestamp: Long,
    val source: String,       // "通知" | "无障碍" | "模拟"
    val channel: String,      // "wechat" | "alipay"
    val rawText: String,
    val amountCents: Long,
    val merchant: String,
    val outcome: String
)

/** 金额格式化工具（分 -> ¥xx.xx） */
object BillMoney {
    fun format(cents: Long): String {
        val neg = cents < 0L
        val yuan = kotlin.math.abs(cents / 100L)
        val fen = kotlin.math.abs(cents % 100L)
        val body = if (yuan >= 1000L) {
            String.format(Locale.US, "%,d.%02d", yuan, fen)
        } else {
            String.format(Locale.US, "%d.%02d", yuan, fen)
        }
        return if (neg) "-¥$body" else "¥$body"
    }

    fun formatCompact(cents: Long): String {
        val yuan = kotlin.math.abs(cents / 100L)
        val fen = kotlin.math.abs(cents % 100L)
        val s = if (fen == 0L) {
            if (yuan >= 1000L) String.format(Locale.US, "%,d", yuan) else "$yuan"
        } else {
            if (yuan >= 1000L) String.format(Locale.US, "%,d.%02d", yuan, fen) else String.format(Locale.US, "%d.%02d", yuan, fen)
        }
        return if (cents < 0L) "-¥$s" else "¥$s"
    }

    private val maxYuan = java.math.BigDecimal("100000000")
    private val halfCent = java.math.BigDecimal("0.005")

    fun parseToCents(raw: String): Long? {
        val cleaned = raw.trim().replace(",", "").replace("¥", "").replace("￥", "")
        if (cleaned.isEmpty()) return null
        val yuan = cleaned.toBigDecimalOrNull() ?: return null
        if (yuan <= halfCent || yuan > maxYuan) return null
        return yuan.setScale(2, java.math.RoundingMode.HALF_EVEN).unscaledValue().toLong()
    }

    fun channelLabel(ch: String): String = when (ch) {
        BillRecord.CHANNEL_WECHAT -> "微信"
        BillRecord.CHANNEL_ALIPAY -> "支付宝"
        BillRecord.CHANNEL_BANK -> "银行/短信"
        else -> "手动"
    }
}

/** 商户名轻度清洗：去首尾空格、去掉括号内门店后缀（如「瑞幸咖啡(中关村店)」->「瑞幸咖啡」） */
object MerchantCleaner {
    private val trailingParens = Regex("\\s*[（(][^()（）]{1,24}[）)]\\s*$")
    private val multiSpace = Regex("\\s+")
    private val outerParensOnly = Regex("^[（(]\\s*([^()（）]{1,24})\\s*[）)]$")

    fun clean(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        var s = raw.trim()
        // 若整体仅被一对括号包裹（如 OCR 识别出的「（**蕾）」），剥去外层括号保留内部有效名
        outerParensOnly.matchEntire(s)?.groupValues?.getOrNull(1)?.let { inner ->
            s = inner.trim()
        }
        // 连续剥离末尾门店括号，避免双层括号残留
        repeat(2) {
            val next = s.replace(trailingParens, "").trim()
            if (next.isNotEmpty() && next.any { it.isLetterOrDigit() }) s = next
        }
        s = s.replace(multiSpace, " ").trim()
        // 过滤纯符号/星号噪声（如 OCR 误识出的「(**)」或「**」）
        if (!s.any { it.isLetterOrDigit() }) return ""
        return s.take(36)
    }
}

/** 按渠道记住最近处理的结果页，在看到新付款时才清除该渠道记录。 */
internal class BillResultGuard {
    private data class Receipt(val cents: Long, val detailKey: String)
    private val results = HashMap<String, Receipt>()

    @Synchronized
    fun remember(channel: String, cents: Long, detailKey: String) {
        results[channel] = Receipt(cents, detailKey)
    }

    @Synchronized
    fun matches(channel: String, cents: Long, detailKey: String): Boolean {
        val receipt = results[channel] ?: return false
        return receipt.cents == cents &&
            (receipt.detailKey.isEmpty() || detailKey.isEmpty() || receipt.detailKey == detailKey)
    }

    @Synchronized
    fun beginPayment(channel: String) {
        results.remove(channel)
    }
}

/** 短时间内合并同一笔的多来源捕获，详情指纹另外保留 12 小时。 */
object BillDeduplicator {
    private const val RECENT_WINDOW_MS = 5_000L
    private const val DETAIL_FINGERPRINT_WINDOW_MS = 12L * 60L * 60L * 1000L // 12 小时内同一笔转账时间指纹不重复触发
    private data class Entry(val channel: String, val amountCents: Long, val time: Long, var notificationId: String?, var detailKey: String)
    private val recent = ArrayDeque<Entry>()
    private val detailFingerprints = LinkedHashMap<String, Long>()

    private fun detailKind(key: String): String = when {
        key.startsWith("payment:") -> "payment"
        key.startsWith("red-packet:") -> "red-packet"
        else -> "transfer"
    }

    @Synchronized
    fun shouldAccept(
        channel: String,
        amountCents: Long,
        detailKey: String = "",
        notificationId: String? = null,
        now: Long = System.nanoTime() / 1_000_000L
    ): Boolean {
        while (recent.isNotEmpty() && now - recent.first().time > RECENT_WINDOW_MS) {
            recent.removeFirst()
        }
        if (detailKey.isNotEmpty()) {
            val it = detailFingerprints.entries.iterator()
            while (it.hasNext()) {
                if (now - it.next().value > DETAIL_FINGERPRINT_WINDOW_MS) it.remove()
            }
            val fpKey = "$channel|$amountCents|$detailKey"
            if (fpKey in detailFingerprints) return false
        }
        val duplicate = recent.lastOrNull { entry ->
            val compatibleChannel = entry.channel == channel ||
                entry.channel == BillRecord.CHANNEL_BANK || channel == BillRecord.CHANNEL_BANK
            val distinctNotices = entry.channel == channel && entry.notificationId != null &&
                notificationId != null && entry.notificationId != notificationId
            val distinctDetails = entry.channel == channel && entry.detailKey.isNotEmpty() && detailKey.isNotEmpty() &&
                detailKind(entry.detailKey) == detailKind(detailKey) && entry.detailKey != detailKey
            entry.amountCents == amountCents && compatibleChannel && !distinctNotices && !distinctDetails
        }
        if (duplicate != null) {
            if (duplicate.channel == channel) {
                if (duplicate.notificationId == null) duplicate.notificationId = notificationId
                if (duplicate.detailKey.isEmpty() && detailKey.isNotEmpty()) {
                    duplicate.detailKey = detailKey
                    detailFingerprints["$channel|$amountCents|$detailKey"] = now
                }
            }
            return false
        }
        recent.addLast(Entry(channel, amountCents, now, notificationId, detailKey))
        if (detailKey.isNotEmpty()) {
            detailFingerprints["$channel|$amountCents|$detailKey"] = now
        }
        return true
    }
}

/** 记账仓库：AtomicFile 原子写入 + 内存镜像缓存 + revision 响应式实时同步 */
class BillRepo private constructor(private val ctx: Context) {

    private val _revision = MutableStateFlow(0L)
    val revision: StateFlow<Long> = _revision

    private val ledgersFile get() = File(ctx.filesDir, "bill_ledgers.json")
    private val categoriesFile get() = File(ctx.filesDir, "bill_categories.json")
    private val recordsFile get() = File(ctx.filesDir, "bill_records.json")
    private val memoryFile get() = File(ctx.filesDir, "bill_merchant_memory.json")
    private val pendingFile get() = File(ctx.filesDir, "bill_pending.json")

    private var ledgersCache: List<BillLedger>? = null
    private var catsCache: List<BillCategory>? = null
    private var recordsCache: List<BillRecord>? = null
    private var confirmedPendingIds: Set<String> = emptySet()
    private var autoRules: List<BillAutoRule> = emptyList()
    private var memoryCache: Map<String, String>? = null
    private var pendingCache: List<PendingBill>? = null

    private val captureLogs = CopyOnWriteArrayList<BillCaptureLogEntry>()

    private val storage = CachedJsonFiles(ctx, "bill")

    // ---------- 诊断捕获日志（最近 30 条） ----------

    @Synchronized
    internal fun invalidateLan() {
        recordsCache = null
        ledgersCache = null
        catsCache = null
        memoryCache = null
        pendingCache = null
        confirmedPendingIds = emptySet()
        autoRules = emptyList()
        _revision.update { it + 1 }
    }

    fun appendCaptureLog(entry: BillCaptureLogEntry) {
        captureLogs.add(0, entry)
        while (captureLogs.size > 30) {
            runCatching { captureLogs.removeAt(captureLogs.size - 1) }
        }
        _revision.update { it + 1L }
    }

    fun getCaptureLogs(): List<BillCaptureLogEntry> = captureLogs.toList()

    fun clearCaptureLogs() {
        captureLogs.clear()
        _revision.update { it + 1L }
    }

    // ---------- 待确认支出暂存池（捕获即落盘，确认后消单） ----------

    @Synchronized
    fun loadPendingBills(): List<PendingBill> {
        val items = pendingCache ?: readPendingBillsLocked().also { pendingCache = it }
        if (items.isEmpty()) return items
        loadRecords()
        if (confirmedPendingIds.isEmpty()) return items
        return items.filterNot { it.id in confirmedPendingIds }
    }

    private fun readPendingBillsLocked(): List<PendingBill> {
        val text = storage.read(pendingFile) ?: return emptyList()
        return try {
            val arr = JSONArray(text)
            val out = ArrayList<PendingBill>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val amt = o.optLong("amountCents", 0L)
                if (amt > 0L) {
                    out.add(
                        PendingBill(
                            id = o.getString("id"),
                            channel = o.optString("channel", BillRecord.CHANNEL_WECHAT),
                            amountCents = amt,
                            merchant = o.optString("merchant", ""),
                            rawText = o.optString("rawText", ""),
                            timestamp = o.optLong("timestamp", System.currentTimeMillis()),
                            sourceTag = o.optString("sourceTag", "自动捕获"),
                            merchantKey = o.optString("merchantKey"),
                            paymentTime = o.optLong("paymentTime").takeIf { it > 0 },
                            receiptKey = o.optString("receiptKey")
                        )
                    )
                }
            }
            out.sortedByDescending { it.timestamp }
        } catch (t: Exception) {
            storage.invalid(pendingFile, t)
            emptyList()
        }
    }

    private fun savePendingLocked(items: List<PendingBill>): Boolean {
        val sorted = items.sortedByDescending { it.timestamp }.take(100)
        val arr = JSONArray()
        sorted.forEach { p ->
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("channel", p.channel)
                    .put("amountCents", p.amountCents)
                    .put("merchant", p.merchant)
                    .put("rawText", p.rawText)
                    .put("timestamp", p.timestamp)
                    .put("sourceTag", p.sourceTag)
                    .put("merchantKey", p.merchantKey)
                    .put("paymentTime", p.paymentTime)
                    .put("receiptKey", p.receiptKey)
            )
        }
        if (!storage.write(pendingFile, arr.toString())) return false
        pendingCache = sorted
        // 暂存文件已清除确认过的条目，下次改写流水时可以丢弃确认凭据。
        confirmedPendingIds = emptySet()
        _revision.update { it + 1L }
        return true
    }

    @Synchronized
    fun addPendingBill(
        channel: String,
        amountCents: Long,
        merchant: String,
        rawText: String,
        timestamp: Long = System.currentTimeMillis(),
        sourceTag: String = "自动捕获",
        receiptKey: String = "",
        allowMerchantRule: Boolean = true
    ): PendingBill {
        val cur = loadPendingBills()
        val item = PendingBill(
            id = "pb_" + UUID.randomUUID().toString().replace("-", "").take(12),
            channel = channel,
            amountCents = amountCents,
            merchant = MerchantCleaner.clean(merchant),
            rawText = rawText.take(160),
            timestamp = timestamp,
            sourceTag = sourceTag.ifBlank { "自动捕获" },
            merchantKey = if (allowMerchantRule) BillAutoPolicy.merchantFromReceipt(rawText, merchant, channel).orEmpty() else "",
            paymentTime = BillAutoPolicy.paymentTime(rawText),
            receiptKey = receiptKey
        )
        val next = listOf(item) + cur
        if (!savePendingLocked(next)) {
            // 暂存写盘失败时仍可在当前进程弹出确认，并尝试直接写入正式账单。
            pendingCache = next.take(100)
            _revision.update { it + 1L }
        }
        return item
    }

    @Synchronized
    internal fun captureUnrecordedPayment(
        channel: String,
        amountCents: Long,
        merchant: String,
        rawText: String,
        timestamp: Long,
        sourceTag: String,
        receiptKey: String,
        allowMerchantRule: Boolean
    ): PendingBill? {
        if (receiptKey.isNotEmpty() && (
                loadRecords().any { it.receiptKey == receiptKey } ||
                    loadPendingBills().any { it.receiptKey == receiptKey }
            )
        ) return null
        return addPendingBill(channel, amountCents, merchant, rawText, timestamp, sourceTag, receiptKey, allowMerchantRule)
    }

    @Synchronized
    fun updatePendingTag(id: String, newTag: String): Boolean {
        val cur = loadPendingBills()
        if (cur.none { it.id == id }) return true
        return savePendingLocked(cur.map { if (it.id == id) it.copy(sourceTag = newTag) else it })
    }

    @Synchronized
    fun isPendingStillOpen(id: String): Boolean {
        if (id.isEmpty()) return true
        return loadPendingBills().any { it.id == id }
    }

    @Synchronized
    fun removePendingBill(id: String): Boolean {
        if (id.isEmpty()) return true
        val cur = loadPendingBills()
        val next = cur.filterNot { it.id == id }
        if (next.size == cur.size) return true
        if (!savePendingLocked(next)) return false
        BillCaptureDispatcher.onPendingResolved(ctx, id)
        return true
    }

    @Synchronized
    fun clearPendingBills(): Boolean {
        if (loadPendingBills().isEmpty()) return true
        if (!savePendingLocked(emptyList())) return false
        BillCaptureDispatcher.onPendingResolved(ctx, null)
        return true
    }

    // ---------- 多账本 ----------

    @Synchronized
    fun loadLedgers(): List<BillLedger> {
        ledgersCache?.let { return it }
        val text = storage.read(ledgersFile)
        val loaded = if (text == null) {
            listOf(BillLedger(id = DEFAULT_LEDGER_ID, name = "日常账本", createdAt = System.currentTimeMillis()))
        } else {
            try {
                val arr = JSONArray(text)
                val out = ArrayList<BillLedger>(arr.length())
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    out.add(BillLedger(o.getString("id"), o.getString("name"), o.optLong("createdAt", 0L)))
                }
                if (out.isEmpty()) listOf(BillLedger(DEFAULT_LEDGER_ID, "日常账本")) else out
            } catch (t: Exception) {
                storage.invalid(ledgersFile, t)
                listOf(BillLedger(DEFAULT_LEDGER_ID, "日常账本"))
            }
        }
        ledgersCache = loaded
        if (text == null) saveLedgersLocked(loaded)
        return loaded
    }

    private fun saveLedgersLocked(list: List<BillLedger>): Boolean {
        val arr = JSONArray()
        list.forEach { l ->
            arr.put(JSONObject().put("id", l.id).put("name", l.name).put("createdAt", l.createdAt))
        }
        if (!storage.write(ledgersFile, arr.toString())) return false
        ledgersCache = list
        _revision.update { it + 1L }
        return true
    }

    @Synchronized
    fun createLedger(name: String): BillLedger? {
        val trimmed = name.trim().ifEmpty { "新账本" }
        val ledger = BillLedger(
            id = "lb_" + UUID.randomUUID().toString().replace("-", "").take(10),
            name = trimmed,
            createdAt = System.currentTimeMillis()
        )
        return if (saveLedgersLocked(loadLedgers() + ledger)) ledger else null
    }

    @Synchronized
    fun renameLedger(id: String, newName: String): Boolean {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return false
        val list = loadLedgers()
        if (list.none { it.id == id }) return false
        return saveLedgersLocked(list.map { if (it.id == id) it.copy(name = trimmed) else it })
    }

    /** 删除账本及其下账单副本（至少保留 1 个账本） */
    @Synchronized
    fun deleteLedger(id: String): Boolean {
        val list = loadLedgers()
        if (list.size <= 1) return false
        val next = list.filterNot { it.id == id }
        if (next.size == list.size) return false
        val recs = loadRecords()
        if (!storage.readable(recordsFile, ledgersFile)) return false
        val remain = recs.filterNot { it.ledgerId == id }
        val oldRules = autoRules
        val rules = oldRules.filterNot { it.ledgerId == id }
        val changed = remain.size != recs.size || rules.size != oldRules.size
        if (changed && !saveRecordsLocked(remain, rules = rules)) return false
        if (!saveLedgersLocked(next)) {
            if (changed) saveRecordsLocked(recs, rules = oldRules)
            return false
        }
        val prefs = BillPrefs(ctx)
        if (prefs.activeLedgerId == id) prefs.activeLedgerId = next.first().id
        if (prefs.defaultLedgerId == id) prefs.defaultLedgerId = next.first().id
        val cleanedSelected = prefs.lastSelectedLedgerIds.filter { it != id }.toSet()
        prefs.lastSelectedLedgerIds = cleanedSelected.ifEmpty { setOf(next.first().id) }
        return true
    }

    // ---------- 支付种类（设置可自由增删改 + 按频率排序） ----------

    @Synchronized
    fun loadCategories(): List<BillCategory> {
        catsCache?.let { return it }
        val text = storage.read(categoriesFile)
        val loaded = if (text == null) {
            defaultCategories()
        } else {
            try {
                val arr = JSONArray(text)
                val out = ArrayList<BillCategory>(arr.length())
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    out.add(
                        BillCategory(
                            id = o.getString("id"),
                            name = o.getString("name"),
                            colorHex = o.optInt("colorHex", COLOR_PALETTE[i % COLOR_PALETTE.size]),
                            useCount = o.optInt("useCount", 0),
                            isIncome = o.optBoolean("isIncome", false),
                            createdAt = o.optLong("createdAt", 0L)
                        )
                    )
                }
                out
            } catch (t: Exception) {
                storage.invalid(categoriesFile, t)
                defaultCategories()
            }
        }
        catsCache = loaded
        if (text == null) saveCategoriesLocked(loaded)
        return loaded
    }

    private fun saveCategoriesLocked(list: List<BillCategory>): Boolean {
        val arr = JSONArray()
        list.forEach { c ->
            arr.put(
                JSONObject()
                    .put("id", c.id)
                    .put("name", c.name)
                    .put("colorHex", c.colorHex)
                    .put("useCount", c.useCount)
                    .put("isIncome", c.isIncome)
                    .put("createdAt", c.createdAt)
            )
        }
        if (!storage.write(categoriesFile, arr.toString())) return false
        catsCache = list
        _revision.update { it + 1L }
        return true
    }

    /** 按设置决定是否根据使用频率自动降序排前 */
    @Synchronized
    fun sortedCategories(isIncome: Boolean, sortByFreq: Boolean): List<BillCategory> {
        val list = loadCategories().filter { it.isIncome == isIncome }
        return if (sortByFreq) {
            list.sortedWith(compareByDescending<BillCategory> { it.useCount }.thenBy { it.createdAt })
        } else {
            list.sortedBy { it.createdAt }
        }
    }

    @Synchronized
    fun addCategory(name: String, isIncome: Boolean = false, colorHex: Int? = null): BillCategory? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        val all = loadCategories()
        val existing = all.firstOrNull { it.name == trimmed && it.isIncome == isIncome }
        if (existing != null) return existing
        val pickColor = colorHex ?: COLOR_PALETTE[all.size % COLOR_PALETTE.size]
        val created = BillCategory(
            id = "cat_" + UUID.randomUUID().toString().replace("-", "").take(10),
            name = trimmed,
            colorHex = pickColor,
            useCount = 0,
            isIncome = isIncome,
            createdAt = System.currentTimeMillis()
        )
        return created.takeIf { saveCategoriesLocked(all + created) }
    }

    @Synchronized
    fun renameCategory(id: String, newName: String): Boolean {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return false
        val all = loadCategories()
        val old = all.firstOrNull { it.id == id } ?: return false
        if (old.name == trimmed) return true
        // 阻止同类型下重名导致统计卡片和快捷选中重复高亮
        if (all.any { it.id != id && it.isIncome == old.isIncome && it.name == trimmed }) return false
        val records = loadRecords()
        val memory = if (old.isIncome) emptyMap() else loadMerchantMemoryLocked()
        if (!storage.readable(categoriesFile, recordsFile) ||
            (!old.isIncome && !storage.readable(memoryFile))) return false
        val updateRecords = records.any {
            (it.type == BillRecord.TYPE_INCOME) == old.isIncome && it.categoryName == old.name
        }
        val updateMemory = old.name in memory.values
        // 分类表最后提交，途中失败时按相反顺序恢复已经落盘的数据。
        if (updateMemory && !saveMerchantMemoryLocked(memory.mapValues { (_, name) ->
                if (name == old.name) trimmed else name
            })) return false
        if (updateRecords && !saveRecordsLocked(records.map {
                if ((it.type == BillRecord.TYPE_INCOME) == old.isIncome && it.categoryName == old.name)
                    it.copy(categoryName = trimmed) else it
            })) {
            if (updateMemory) saveMerchantMemoryLocked(memory)
            return false
        }
        if (!saveCategoriesLocked(all.map { if (it.id == id) it.copy(name = trimmed) else it })) {
            if (updateRecords) saveRecordsLocked(records)
            if (updateMemory) saveMerchantMemoryLocked(memory)
            return false
        }
        return true
    }

    @Synchronized
    fun deleteCategory(id: String): Boolean {
        val all = loadCategories()
        val next = all.filterNot { it.id == id }
        if (next.size == all.size) return storage.readable(categoriesFile)
        val records = loadRecords()
        if (!storage.readable(recordsFile, categoriesFile)) return false
        val oldRules = autoRules
        val rules = oldRules.filterNot { it.categoryId == id }
        if (rules.size == oldRules.size) return saveCategoriesLocked(next)
        if (!saveRecordsLocked(records, rules = rules)) return false
        if (saveCategoriesLocked(next)) return true
        saveRecordsLocked(records, rules = oldRules)
        return false
    }

    @Synchronized
    fun colorForCategory(name: String): Int {
        loadCategories().firstOrNull { it.name == name }?.let { return it.colorHex }
        val idx = (name.hashCode() and 0x7FFFFFFF) % COLOR_PALETTE.size
        return COLOR_PALETTE[idx]
    }

    private fun incrementCategoryUseLocked(categoryName: String, isIncome: Boolean) {
        val all = loadCategories()
        val idx = all.indexOfFirst { it.name == categoryName && it.isIncome == isIncome }
        if (idx >= 0) {
            val updated = all.toMutableList()
            updated[idx] = updated[idx].copy(useCount = updated[idx].useCount + 1)
            saveCategoriesLocked(updated)
        }
    }

    // ---------- 商户分类记忆 ----------

    private fun loadMerchantMemoryLocked(): Map<String, String> {
        memoryCache?.let { return it }
        val map = LinkedHashMap<String, String>()
        val text = storage.read(memoryFile)
        if (text != null) {
            runCatching {
                val obj = JSONObject(text)
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = obj.optString(k, "")
                    if (k.isNotBlank() && v.isNotBlank()) map[k] = v
                }
            }.onFailure { storage.invalid(memoryFile, it) }
        }
        memoryCache = map
        return map
    }

    private fun saveMerchantMemoryLocked(map: Map<String, String>): Boolean {
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        if (!storage.write(memoryFile, obj.toString())) return false
        memoryCache = map
        return true
    }

    @Synchronized
    fun recallCategoryForMerchant(rawMerchant: String): String? {
        val key = MerchantCleaner.clean(rawMerchant)
        if (key.isEmpty()) return null
        val mem = loadMerchantMemoryLocked()
        mem[key]?.let { return it }
        // 模糊前缀回退匹配（至少 2 字且优先匹配最长关键字，避免单字误命中）
        if (key.length < 2) return null
        return mem.entries
            .filter { it.key.length >= 2 && (key.contains(it.key) || it.key.contains(key)) }
            .maxByOrNull { it.key.length }
            ?.value
    }

    @Synchronized
    fun rememberMerchant(rawMerchant: String, categoryName: String) {
        val key = MerchantCleaner.clean(rawMerchant)
        val cat = categoryName.trim()
        if (key.isEmpty() || cat.isEmpty()) return
        val mem = loadMerchantMemoryLocked()
        if (mem[key] != cat) {
            saveMerchantMemoryLocked(mem + (key to cat))
        }
    }

    // ---------- 账单记录（多账本各自独立存副本） ----------

    @Synchronized
    internal fun loadAutoRules(): List<BillAutoRule> {
        loadRecords()
        val ledgerIds = loadLedgers().map { it.id }.toSet()
        val categoryIds = loadCategories().filterNot { it.isIncome }.map { it.id }.toSet()
        return autoRules.filter { it.ledgerId in ledgerIds && it.categoryId in categoryIds }
    }

    @Synchronized
    internal fun removeAutoRule(rule: BillAutoRule): Boolean {
        val records = loadRecords()
        return rule !in autoRules || saveRecordsLocked(records, rules = autoRules - rule)
    }

    @Synchronized
    internal fun suggestCategory(bill: PendingBill, ledgerId: String): String? {
        val categories = loadCategories().filterNot { it.isIncome }
        val rule = autoCategoryFor(bill, ledgerId)
        if (rule != null) return rule.name
        val names = categories.map { it.name }.toSet()
        val history = loadRecords().filter { it.ledgerId == ledgerId }
        if (bill.merchantKey.isNotEmpty()) {
            history.firstOrNull {
                !it.autoBooked && it.type == BillRecord.TYPE_EXPENSE && it.channel == bill.channel &&
                    it.merchantKey == bill.merchantKey && it.categoryName in names
            }?.let { return it.categoryName }
        }
        recallCategoryForMerchant(bill.merchant)?.takeIf { it in names }?.let { return it }
        return BillAutoPolicy.suggestCategory(bill, history, names)
    }

    private fun autoCategoryFor(bill: PendingBill, ledgerId: String): BillCategory? {
        loadRecords()
        if (bill.merchantKey.isBlank()) return null
        val rule = autoRules.firstOrNull { it.matches(ledgerId, bill.channel, bill.merchantKey) } ?: return null
        return loadCategories().firstOrNull { it.id == rule.categoryId && !it.isIncome }
    }

    @Synchronized
    internal fun tryAutoBook(bill: PendingBill): Boolean {
        val prefs = BillPrefs(ctx)
        val ledgerId = prefs.defaultLedgerId
        if (!prefs.autoCaptureEnabled || !prefs.autoBookEnabled || bill.receiptKey.isBlank()) return false
        if (loadLedgers().none { it.id == ledgerId }) return false
        val category = autoCategoryFor(bill, ledgerId) ?: return false
        if (!storage.readable(recordsFile, ledgersFile, categoriesFile, pendingFile)) return false
        // 已有足够同商家消费记录时，金额明显异常的交易交给用户处理。
        val history = loadRecords().asSequence().filter {
            !it.autoBooked && it.ledgerId == ledgerId && it.channel == bill.channel &&
                it.type == BillRecord.TYPE_EXPENSE && it.categoryName == category.name &&
                it.merchantKey == bill.merchantKey && it.amountCents > 0
        }.take(20).map { it.amountCents }.toList()
        if (history.size >= 3 && (bill.amountCents < history.min() / 3.0 || bill.amountCents > history.max() * 2.0)) {
            return false
        }
        return addRecordsToLedgers(
            ledgerIds = listOf(ledgerId),
            type = BillRecord.TYPE_EXPENSE,
            amountCents = bill.amountCents,
            categoryName = category.name,
            remark = bill.merchant,
            merchant = bill.merchant,
            channel = bill.channel,
            timestamp = bill.paymentTime ?: bill.timestamp,
            rememberMerchant = false,
            pendingId = bill.id,
            autoBooked = true
        ) != BillSaveResult.WRITE_FAILED
    }

    private fun recordJson(record: BillRecord): JSONObject = JSONObject()
        .put("id", record.id)
        .put("ledgerId", record.ledgerId)
        .put("type", record.type)
        .put("amountCents", record.amountCents)
        .put("categoryName", record.categoryName)
        .put("remark", record.remark)
        .put("merchant", record.merchant)
        .put("channel", record.channel)
        .put("timestamp", record.timestamp)
        .put("autoBooked", record.autoBooked)
        .put("paymentTime", record.paymentTime)
        .put("receiptKey", record.receiptKey)
        .put("merchantKey", record.merchantKey)

    @Synchronized
    fun loadRecords(): List<BillRecord> {
        recordsCache?.let { return it }
        val text = storage.read(recordsFile) ?: return emptyList<BillRecord>().also { recordsCache = it }
        val loaded = try {
            val root = JSONTokener(text).nextValue()
            val arr = if (root is JSONObject) root.getJSONArray("records") else root as JSONArray
            val out = ArrayList<BillRecord>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(
                    BillRecord(
                        id = o.getString("id"),
                        ledgerId = o.optString("ledgerId", DEFAULT_LEDGER_ID),
                        type = o.optString("type", BillRecord.TYPE_EXPENSE),
                        amountCents = o.optLong("amountCents", 0L),
                        categoryName = o.optString("categoryName", "其他"),
                        remark = o.optString("remark", ""),
                        merchant = o.optString("merchant", ""),
                        channel = o.optString("channel", BillRecord.CHANNEL_MANUAL),
                        timestamp = o.optLong("timestamp", 0L),
                        autoBooked = o.optBoolean("autoBooked"),
                        paymentTime = o.optLong("paymentTime").takeIf { it > 0 },
                        receiptKey = o.optString("receiptKey"),
                        merchantKey = o.optString("merchantKey")
                    )
                )
            }
            if (root is JSONObject) {
                root.optJSONArray("autoRules")?.let { rules ->
                    autoRules = (0 until rules.length()).mapNotNull { index ->
                        val rule = rules.optJSONObject(index) ?: return@mapNotNull null
                        val ledger = rule.optString("ledgerId")
                        val channel = rule.optString("channel")
                        val merchant = BillAutoPolicy.merchantKey(rule.optString("merchant"), channel)
                        val category = rule.optString("categoryId")
                        if (ledger.isBlank() || merchant == null || category.isBlank()) null
                        else BillAutoRule(ledger, channel, merchant, category)
                    }
                }
                root.optJSONArray("confirmedPendingIds")?.let { ids ->
                    confirmedPendingIds = (0 until ids.length()).mapNotNull { index ->
                        ids.optString(index).takeIf { it.isNotBlank() }
                    }.toSet()
                }
            }
            out.sortedByDescending { it.timestamp }
        } catch (t: Exception) {
            storage.invalid(recordsFile, t)
            emptyList()
        }
        recordsCache = loaded
        return loaded
    }

    private fun saveRecordsLocked(
        items: List<BillRecord>,
        pendingIds: Set<String> = confirmedPendingIds,
        rules: List<BillAutoRule> = autoRules
    ): Boolean {
        val sorted = items.sortedByDescending { it.timestamp }
        val arr = JSONArray()
        sorted.forEach { arr.put(recordJson(it)) }
        val ruleArr = JSONArray()
        rules.forEach { rule ->
            ruleArr.put(JSONObject()
                .put("ledgerId", rule.ledgerId)
                .put("channel", rule.channel)
                .put("merchant", rule.merchant)
                .put("categoryId", rule.categoryId))
        }
        // 确认凭据和流水在同一次原子写入中提交，重启后也能识别已入账的暂存条目。
        val json = if (pendingIds.isEmpty() && rules.isEmpty()) arr.toString() else JSONObject()
            .put("records", arr)
            .put("confirmedPendingIds", JSONArray(pendingIds))
            .put("autoRules", ruleArr)
            .toString()
        if (!storage.write(recordsFile, json)) return false
        recordsCache = sorted
        confirmedPendingIds = pendingIds
        autoRules = rules
        _revision.update { it + 1L }
        return true
    }

    /**
     * 新增账单到选中的一个或多个账本（每个账本独立存一份副本）。
     * - saveCustomAsPreset=true 且分类不存在于预设库时，自动收录进设置种类库；
     * - rememberMerchant=true 且商户非空时，自动写入商户分类记忆；
     * - 仅对本次记账累加 1 次分类使用频率（不因勾选多账本而重复翻倍频率）。
     */
    @Synchronized
    internal fun addRecordsToLedgers(
        ledgerIds: Collection<String>,
        type: String,
        amountCents: Long,
        categoryName: String,
        remark: String,
        merchant: String,
        channel: String,
        timestamp: Long = System.currentTimeMillis(),
        saveCustomAsPreset: Boolean = false,
        rememberMerchant: Boolean = true,
        pendingId: String? = null,
        authorizeMerchant: Boolean = false,
        autoBooked: Boolean = false
    ): BillSaveResult {
        val pending = if (pendingId == null) emptyList() else loadPendingBills()
        val pendingPayment = pending.firstOrNull { it.id == pendingId }
        if (pendingId != null && pendingPayment == null) {
            if (!storage.readable(pendingFile)) return BillSaveResult.WRITE_FAILED
            return BillSaveResult.ALREADY_RESOLVED
        }
        val cleanCat = categoryName.trim().ifEmpty { if (type == BillRecord.TYPE_INCOME) "其他收入" else "其他" }
        val cleanRemark = remark.trim()
        val cleanMerchant = MerchantCleaner.clean(merchant)
        val validLedgers = loadLedgers().map { it.id }.toSet()
        if (!storage.readable(ledgersFile)) return BillSaveResult.WRITE_FAILED
        val targetLedgers = ledgerIds.filter { it in validLedgers }.distinct().ifEmpty { listOf(loadLedgers().first().id) }
        val isIncome = (type == BillRecord.TYPE_INCOME)

        val created = targetLedgers.map { lid ->
            BillRecord(
                id = "b_" + UUID.randomUUID().toString().replace("-", "").take(12),
                ledgerId = lid,
                type = type,
                amountCents = amountCents,
                categoryName = cleanCat,
                remark = cleanRemark,
                merchant = cleanMerchant,
                channel = channel,
                timestamp = timestamp,
                autoBooked = autoBooked,
                paymentTime = pendingPayment?.paymentTime,
                receiptKey = pendingPayment?.receiptKey.orEmpty(),
                merchantKey = pendingPayment?.takeIf { it.channel == channel }?.merchantKey.orEmpty()
            )
        }
        val all = loadRecords()
        val pendingIds = if (pendingId == null) confirmedPendingIds else confirmedPendingIds + pendingId
        var rules = autoRules
        if (authorizeMerchant && !autoBooked && !isIncome &&
            pendingPayment != null && pendingPayment.channel == channel && pendingPayment.merchantKey.isNotBlank() &&
            ledgerIds.size == 1 && ledgerIds.single() in validLedgers
        ) {
            val category = loadCategories().firstOrNull { it.name == cleanCat && !it.isIncome }
            if (category != null) {
                val rule = BillAutoRule(ledgerIds.single(), channel, pendingPayment.merchantKey, category.id)
                rules = rules.filterNot { it.matches(rule.ledgerId, rule.channel, rule.merchant) } + rule
            }
        }
        if (!saveRecordsLocked(all + created, pendingIds, rules)) return BillSaveResult.WRITE_FAILED
        if (pendingId != null) {
            savePendingLocked(pending.filterNot { it.id == pendingId })
            BillCaptureDispatcher.onPendingResolved(ctx, pendingId)
        }
        if (saveCustomAsPreset) addCategory(cleanCat, isIncome = isIncome)
        if (!autoBooked) incrementCategoryUseLocked(cleanCat, isIncome = isIncome)
        if (rememberMerchant && !isIncome && cleanMerchant.isNotEmpty()) {
            rememberMerchant(cleanMerchant, cleanCat)
        }
        return BillSaveResult.SAVED
    }

    @Synchronized
    internal fun updateRecord(
        updated: BillRecord,
        saveCustomAsPreset: Boolean = false,
        rememberMerchant: Boolean = true
    ): BillSaveResult {
        val cleanCat = updated.categoryName.trim().ifEmpty { "其他" }
        val cleanRemark = updated.remark.trim()
        val cleanMerchant = MerchantCleaner.clean(updated.merchant)
        val fixed = updated.copy(
            categoryName = cleanCat,
            remark = cleanRemark,
            merchant = cleanMerchant
        )
        val all = loadRecords()
        if (all.none { it.id == fixed.id }) return BillSaveResult.ALREADY_RESOLVED
        if (!saveRecordsLocked(all.map { if (it.id == fixed.id) fixed else it })) return BillSaveResult.WRITE_FAILED
        val isIncome = (fixed.type == BillRecord.TYPE_INCOME)
        if (saveCustomAsPreset) addCategory(cleanCat, isIncome = isIncome)
        if (rememberMerchant && !isIncome && cleanMerchant.isNotEmpty()) {
            rememberMerchant(cleanMerchant, cleanCat)
        }
        return BillSaveResult.SAVED
    }

    @Synchronized
    fun deleteRecord(id: String): Boolean {
        val all = loadRecords()
        val next = all.filterNot { it.id == id }
        return next.size == all.size || saveRecordsLocked(next)
    }

    /** 取某大类下历史最高频的 5 个非空细化备注（用于浮窗一键填一字不差的原文，精准聚合） */
    @Synchronized
    fun topRemarksForCategory(categoryName: String, limit: Int = 5): List<String> {
        val counts = LinkedHashMap<String, Int>()
        loadRecords().forEach { r ->
            if (r.categoryName == categoryName && r.remark.isNotBlank()) {
                val key = r.remark.trim()
                counts[key] = (counts[key] ?: 0) + 1
            }
        }
        return counts.entries
            .sortedByDescending { it.value }
            .take(limit)
            .map { it.key }
    }

    // ---------- JSON 备份导出与导入（手机 <-> 小米平板 8 离线同步 & 防丢账） ----------

    // 同步会单独读取原始 JSON，此处只检查可读性，避免再次构造整份导出文件。
    @Synchronized
    internal fun checkLanReadable() {
        loadLedgers()
        loadCategories()
        loadRecords()
        loadMerchantMemoryLocked()
        check(storage.readable(ledgersFile, categoriesFile, recordsFile, memoryFile)) { "记账数据读取失败" }
    }

    @Synchronized
    fun exportBackupJson(): String {
        val root = JSONObject()
        root.put("version", 1)
        root.put("exportedAt", System.currentTimeMillis())

        val lArr = JSONArray()
        loadLedgers().forEach { l ->
            lArr.put(JSONObject().put("id", l.id).put("name", l.name).put("createdAt", l.createdAt))
        }
        root.put("ledgers", lArr)

        val cArr = JSONArray()
        loadCategories().forEach { c ->
            cArr.put(
                JSONObject()
                    .put("id", c.id)
                    .put("name", c.name)
                    .put("colorHex", c.colorHex)
                    .put("useCount", c.useCount)
                    .put("isIncome", c.isIncome)
                    .put("createdAt", c.createdAt)
            )
        }
        root.put("categories", cArr)

        val rArr = JSONArray()
        loadRecords().forEach { rArr.put(recordJson(it)) }
        root.put("records", rArr)

        val mObj = JSONObject()
        loadMerchantMemoryLocked().forEach { (k, v) -> mObj.put(k, v) }
        root.put("merchantMemory", mObj)
        check(storage.readable(ledgersFile, categoriesFile, recordsFile, memoryFile)) { "记账数据读取失败" }
        return root.toString(2)
    }

    /** 合并导入 JSON 备份（按 ID 去重合并，不破坏现有未冲突数据） */
    @Synchronized
    fun importBackupJson(json: String): Pair<Boolean, String> {
        return try {
            val root = JSONObject(json)
            // 提交任何一部分前，先验证所有分区和必填字段，避免坏文件只导入前半部分。
            val arrayFields = listOf(
                "ledgers" to listOf("id", "name"),
                "categories" to listOf("name"),
                "records" to listOf("id")
            )
            if (arrayFields.none { root.has(it.first) } && !root.has("merchantMemory")) {
                return false to "备份中没有记账数据"
            }
            for ((field, keys) in arrayFields) {
                if (!root.has(field)) continue
                val rows = root.getJSONArray(field)
                for (i in 0 until rows.length()) {
                    val row = rows.getJSONObject(i)
                    if (keys.any { row.getString(it).isBlank() }) return false to "备份包含空白必填字段"
                }
            }
            if (root.has("merchantMemory")) root.getJSONObject("merchantMemory")
            loadLedgers()
            loadCategories()
            loadRecords()
            loadMerchantMemoryLocked()
            if (!storage.readable(ledgersFile, categoriesFile, recordsFile, memoryFile)) {
                return false to "本地记账数据读取失败，已停止导入"
            }
            var addedRecs = 0

            val lArr = root.optJSONArray("ledgers")
            if (lArr != null && lArr.length() > 0) {
                val cur = loadLedgers().associateBy { it.id }.toMutableMap()
                for (i in 0 until lArr.length()) {
                    val o = lArr.getJSONObject(i)
                    val id = o.getString("id")
                    if (id !in cur) {
                        cur[id] = BillLedger(id, o.getString("name"), o.optLong("createdAt", 0L))
                    }
                }
                if (!saveLedgersLocked(cur.values.toList())) return false to "账本导入失败，请重试"
            }

            val cArr = root.optJSONArray("categories")
            if (cArr != null && cArr.length() > 0) {
                val cur = loadCategories().toMutableList()
                val categoryIds = cur.mapTo(HashSet()) { it.id }
                val existingKey = cur.mapTo(HashSet()) { it.name to it.isIncome }
                for (i in 0 until cArr.length()) {
                    val o = cArr.getJSONObject(i)
                    val name = o.getString("name")
                    val isInc = o.optBoolean("isIncome", false)
                    val key = name to isInc
                    if (existingKey.add(key)) {
                        // 旧备份可能含有已改名分类的原 ID，同一 ID 不能同时指向两个分类。
                        val incomingId = o.optString("id")
                        val categoryId = if (incomingId.isNotBlank() && categoryIds.add(incomingId)) incomingId
                            else "cat_${UUID.randomUUID()}".also { categoryIds.add(it) }
                        cur.add(
                            BillCategory(
                                id = categoryId,
                                name = name,
                                colorHex = o.optInt("colorHex", COLOR_PALETTE[cur.size % COLOR_PALETTE.size]),
                                useCount = o.optInt("useCount", 0),
                                isIncome = isInc,
                                createdAt = o.optLong("createdAt", 0L)
                            )
                        )
                    }
                }
                if (!saveCategoriesLocked(cur)) return false to "分类导入失败，请重试"
            }

            val rArr = root.optJSONArray("records")
            if (rArr != null) {
                val cur = loadRecords().toMutableList()
                val existingIds = cur.map { it.id }.toHashSet()
                val validLedgerIds = loadLedgers().map { it.id }.toHashSet()
                val fallbackLedgerId = loadLedgers().firstOrNull()?.id ?: DEFAULT_LEDGER_ID
                for (i in 0 until rArr.length()) {
                    val o = rArr.getJSONObject(i)
                    val id = o.getString("id")
                    val amt = o.optLong("amountCents", 0L)
                    if (id !in existingIds && amt > 0L) {
                        val rawLid = o.optString("ledgerId", fallbackLedgerId)
                        val safeLid = if (rawLid in validLedgerIds) rawLid else fallbackLedgerId
                        cur.add(
                            BillRecord(
                                id = id,
                                ledgerId = safeLid,
                                type = o.optString("type", BillRecord.TYPE_EXPENSE),
                                amountCents = amt,
                                categoryName = o.optString("categoryName", "其他"),
                                remark = o.optString("remark", ""),
                                merchant = o.optString("merchant", ""),
                                channel = o.optString("channel", BillRecord.CHANNEL_MANUAL),
                                timestamp = o.optLong("timestamp", 0L),
                                autoBooked = o.optBoolean("autoBooked"),
                                paymentTime = o.optLong("paymentTime").takeIf { it > 0 },
                                receiptKey = o.optString("receiptKey"),
                                merchantKey = o.optString("merchantKey")
                            )
                        )
                        existingIds.add(id)
                        addedRecs++
                    }
                }
                if (!saveRecordsLocked(cur)) return false to "导入失败：账单写入失败，请重试"
            }

            val mObj = root.optJSONObject("merchantMemory")
            if (mObj != null) {
                val mem = loadMerchantMemoryLocked().toMutableMap()
                val keys = mObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = mObj.optString(k, "")
                    if (k.isNotBlank() && v.isNotBlank() && k !in mem) mem[k] = v
                }
                if (!saveMerchantMemoryLocked(mem)) return false to "商户记忆导入失败，请重试"
            }
            true to "导入成功：新增 $addedRecs 条账单记录"
        } catch (t: Throwable) {
            false to "导入失败：文件格式不正确"
        }
    }

    companion object {
        const val DEFAULT_LEDGER_ID = "default"

        val COLOR_PALETTE = intArrayOf(
            0xFF7C5CC9.toInt(), // 淡紫（餐饮）
            0xFFF09D38.toInt(), // 暖橙（饮品）
            0xFF3B9BE8.toInt(), // 晴蓝（交通）
            0xFFEC6B8B.toInt(), // 珊瑚粉（购物）
            0xFF2EB88A.toInt(), // 青绿（日用）
            0xFF9B6BE6.toInt(), // 紫罗兰（娱乐）
            0xFFE05252.toInt(), // 柔红（医疗）
            0xFF8C86A4.toInt(), // 雾灰紫（其他）
            0xFF4F8FF0.toInt(),
            0xFFD97706.toInt(),
            0xFF14B8A6.toInt(),
            0xFFE879F9.toInt()
        )

        private fun defaultCategories(): List<BillCategory> {
            val base = System.currentTimeMillis()
            val expenseNames = listOf("餐饮", "饮品", "交通", "购物", "日用", "娱乐", "医疗", "其他")
            val incomeNames = listOf("工资", "红包", "报销", "其他收入")
            val out = ArrayList<BillCategory>()
            expenseNames.forEachIndexed { idx, name ->
                out.add(
                    BillCategory(
                        id = "def_exp_$idx",
                        name = name,
                        colorHex = COLOR_PALETTE[idx % COLOR_PALETTE.size],
                        useCount = 0,
                        isIncome = false,
                        createdAt = base + idx
                    )
                )
            }
            incomeNames.forEachIndexed { idx, name ->
                out.add(
                    BillCategory(
                        id = "def_inc_$idx",
                        name = name,
                        colorHex = COLOR_PALETTE[(idx + 4) % COLOR_PALETTE.size],
                        useCount = 0,
                        isIncome = true,
                        createdAt = base + 100 + idx
                    )
                )
            }
            return out
        }

        @Volatile
        private var inst: BillRepo? = null

        fun get(ctx: Context): BillRepo = inst ?: synchronized(this) {
            inst ?: BillRepo(ctx.applicationContext).also { inst = it }
        }
    }
}

/** 记账设置项（自动捕获开关、频率排序、倒计时、固定默认账本复位开关等） */
class BillPrefs(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("bizhi_billing_prefs", Context.MODE_PRIVATE)

    var autoCaptureEnabled: Boolean
        get() = sp.getBoolean("autoCaptureEnabled", true)
        set(v) { sp.edit().putBoolean("autoCaptureEnabled", v).apply() }

    var autoBookEnabled: Boolean
        get() = sp.getBoolean("autoBookEnabled", false)
        set(v) { sp.edit().putBoolean("autoBookEnabled", v).apply() }

    /** 无障碍精准识别开关（微信/支付宝好友转账必开；用户开启系统无障碍服务后默认生效） */
    var a11yEnabled: Boolean
        get() = sp.getBoolean("a11yEnabled", true)
        set(v) { sp.edit().putBoolean("a11yEnabled", v).apply() }

    /** 按历史使用频率自动给支付种类排序 */
    var sortByFrequency: Boolean
        get() = sp.getBoolean("sortByFrequency", true)
        set(v) { sp.edit().putBoolean("sortByFrequency", v).apply() }

    /** 自填新种类时默认是否勾选「存为常用预览种类」 */
    var defaultSaveCustomPreset: Boolean
        get() = sp.getBoolean("defaultSaveCustomPreset", true)
        set(v) { sp.edit().putBoolean("defaultSaveCustomPreset", v).apply() }

    /** 悬浮确认窗暂存倒计时（0 为关闭，默认 8 秒） */
    var autoConfirmSeconds: Int
        get() = sp.getInt("autoConfirmSeconds", 8).coerceIn(0, 30)
        set(v) { sp.edit().putInt("autoConfirmSeconds", v.coerceIn(0, 30)).apply() }

    /** 统计栏是否显示「总收入 / 结余」（可选） */
    var showIncomeInStats: Boolean
        get() = sp.getBoolean("showIncomeInStats", true)
        set(v) { sp.edit().putBoolean("showIncomeInStats", v).apply() }

    /** 当前记账页选中的账本 ID */
    var activeLedgerId: String
        get() = sp.getString("activeLedgerId", BillRepo.DEFAULT_LEDGER_ID) ?: BillRepo.DEFAULT_LEDGER_ID
        set(v) { sp.edit().putString("activeLedgerId", v).apply() }

    /** 固定默认账本 ID（弹窗默认勾选此账本） */
    var defaultLedgerId: String
        get() = sp.getString("defaultLedgerId", BillRepo.DEFAULT_LEDGER_ID) ?: BillRepo.DEFAULT_LEDGER_ID
        set(v) { sp.edit().putString("defaultLedgerId", v).apply() }

    /** 每次付款弹窗自动复位为仅勾选「固定默认账本」（可开关；关闭则沿用上次勾选的账本组合） */
    var resetLedgerAfterConfirm: Boolean
        get() = sp.getBoolean("resetLedgerAfterConfirm", true)
        set(v) { sp.edit().putBoolean("resetLedgerAfterConfirm", v).apply() }

    var lastSelectedLedgerIds: Set<String>
        get() = sp.getStringSet("lastSelectedLedgerIds", setOf(defaultLedgerId)) ?: setOf(defaultLedgerId)
        set(v) { sp.edit().putStringSet("lastSelectedLedgerIds", v.toSet()).apply() }

    /** 监听微信通知（含微信支付/服务通知/免密扣费），默认开启 */
    var listenWechat: Boolean
        get() = sp.getBoolean("listenWechat", true)
        set(v) { sp.edit().putBoolean("listenWechat", v).apply() }

    /** 监听支付宝通知（含自动扣款/花呗/免密支付），默认开启 */
    var listenAlipay: Boolean
        get() = sp.getBoolean("listenAlipay", true)
        set(v) { sp.edit().putBoolean("listenAlipay", v).apply() }

    /** 可选监听：短信 / 银行卡 / 云闪付 / 小米钱包自动扣款通知，默认关闭 */
    var listenBankSms: Boolean
        get() = sp.getBoolean("listenBankSms", false)
        set(v) { sp.edit().putBoolean("listenBankSms", v).apply() }

    /** 澎湃 OS 后台拦截大抽屉时，0.65 秒内弹出系统级悬浮提示条兜底（默认开启） */
    var overlayBannerFallback: Boolean
        get() = sp.getBoolean("overlayBannerFallback", true)
        set(v) { sp.edit().putBoolean("overlayBannerFallback", v).apply() }

    /** 截屏自动本地 OCR 识图记账（微信/支付宝转账页一截屏即自动识别并暂存/弹浮窗，默认开启） */
    var screenshotOcrEnabled: Boolean
        get() = sp.getBoolean("screenshotOcrEnabled", true)
        set(v) { sp.edit().putBoolean("screenshotOcrEnabled", v).apply() }

    val autoScreenshotEnabled: Boolean get() = autoCaptureEnabled && screenshotOcrEnabled

    fun allowsAccessibilityCapture(pkg: String): Boolean =
        autoCaptureEnabled && a11yEnabled && when (pkg) {
            BillTextParser.PKG_WECHAT -> listenWechat
            BillTextParser.PKG_ALIPAY, BillTextParser.PKG_TAOBAO -> listenAlipay
            else -> false
        }

    /** Android 11+ 无障碍遇到微信自绘转账页读不到文字时，自动内存级本地 OCR 补全（不保存图片、不碰聊天页） */
    var a11yOcrAssist: Boolean
        get() = sp.getBoolean("a11yOcrAssist", true)
        set(v) { sp.edit().putBoolean("a11yOcrAssist", v).apply() }

}
