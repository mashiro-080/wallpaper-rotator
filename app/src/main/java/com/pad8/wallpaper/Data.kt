package com.pad8.wallpaper

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** 一张壁纸：只记录文件名，真实文件放在私有目录里，避免相册原图被移动/删除后失效。groupId 为空表示未分组。 */
data class WallpaperItem(
    val id: String,
    val fileName: String,
    val addedAt: Long,
    val groupId: String = ""
)

/** 用户自建的壁纸分组 */
data class WallpaperGroup(
    val id: String,
    val name: String,
    val createdAt: Long
)

/** 壁纸库：图片副本放 filesDir/wallpapers，索引 wallpapers.json，分组 groups.json */
class WallpaperRepo private constructor(private val ctx: Context) {

    private val dir: File by lazy { File(ctx.filesDir, "wallpapers").also { it.mkdirs() } }

    private val indexFile: File
        get() = File(ctx.filesDir, "wallpapers.json")

    private val groupsFile: File
        get() = File(ctx.filesDir, "groups.json")

    fun fileOf(item: WallpaperItem): File = File(dir, item.fileName)

    /** 读 JSON：AtomicFile 会在上次写入中断时自动用备份恢复 */
    private fun readJson(f: File): String? {
        val af = AtomicFile(f)
        return if (!f.exists() && !File(f.path + ".bak").exists()) null
        else String(af.readFully(), Charsets.UTF_8)
    }

    /** 写 JSON：先写备份再替换，进程中途被杀也不会把索引写成半截（半截 JSON 会让整个库「消失」） */
    private fun writeJson(f: File, text: String): Boolean = try {
        writeAtomicJson(f, text)
        true
    } catch (t: Throwable) {
        AppLog.d(ctx, "repo", "写入 ${f.name} 失败", t)
        false
    }

    // ---------- 壁纸 ----------

    @Synchronized
    fun load(): List<WallpaperItem> = readItems().orEmpty()

    private fun readItems(): List<WallpaperItem>? = try {
        val text = readJson(indexFile)
        if (text == null) emptyList() else {
            val arr = JSONArray(text)
            val out = ArrayList<WallpaperItem>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val item = WallpaperItem(
                    id = o.getString("id"),
                    fileName = o.getString("file"),
                    addedAt = o.optLong("addedAt"),
                    groupId = o.optString("group", "")
                )
                if (fileOf(item).exists()) out.add(item)
            }
            out
        }
    } catch (t: Throwable) {
        AppLog.d(ctx, "repo", "读取 ${indexFile.name} 失败", t)
        null
    }

    private fun save(items: List<WallpaperItem>): Boolean {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("file", item.fileName)
                    .put("addedAt", item.addedAt)
                    .put("group", item.groupId)
            )
        }
        return writeJson(indexFile, arr.toString())
    }

    /** 把相册选中的图片复制进私有目录，并归入指定分组（空字符串 = 未分组） */
    @Synchronized
    fun addFromUri(uri: Uri, groupId: String = ""): WallpaperItem? = importWallpapers(listOf(uri), groupId).firstOrNull()

    /** 批量导入：逐张复制，最后只写一次索引（原来每张都要读写一遍 JSON） */
    @Synchronized
    fun addFromUris(uris: List<Uri>, groupId: String = ""): Int = importWallpapers(uris, groupId).size

    private fun importWallpapers(uris: List<Uri>, groupId: String): List<WallpaperItem> {
        val existing = readItems() ?: return emptyList()
        val destinationGroup = groupId.takeIf { it.isNotEmpty() && readGroups()?.any { group -> group.id == it } == true }.orEmpty()
        val added = uris.mapNotNull { copyIn(it, destinationGroup) }
        if (added.isEmpty() || save(existing + added)) return added
        added.forEach { fileOf(it).delete() }
        return emptyList()
    }

    private fun copyIn(uri: Uri, groupId: String): WallpaperItem? {
        val id = UUID.randomUUID().toString().replace("-", "").take(12)
        val fileName = "$id.jpg"
        dir.mkdirs()
        val target = File(dir, fileName)
        return try {
            val input = ctx.contentResolver.openInputStream(uri) ?: return null
            input.use { src ->
                target.outputStream().use { dst -> src.copyTo(dst, 256 * 1024) }
            }
            if (target.length() <= 0L) {
                target.delete()
                return null
            }
            WallpaperItem(id, fileName, System.currentTimeMillis(), groupId)
        } catch (t: Throwable) {
            target.delete()
            null
        }
    }

    @Synchronized
    fun remove(item: WallpaperItem): Boolean {
        val existing = readItems() ?: return false
        val target = existing.firstOrNull { it.id == item.id } ?: return true
        val remaining = existing.filterNot { it.id == target.id }
        if (!save(remaining)) return false
        if (remaining.none { it.fileName == target.fileName }) fileOf(target).delete()
        return true
    }

    @Synchronized
    fun moveToGroup(itemId: String, groupId: String): Boolean {
        val existing = readItems() ?: return false
        val target = existing.firstOrNull { it.id == itemId } ?: return false
        if (target.groupId == groupId) return true
        if (groupId.isNotEmpty() && readGroups()?.any { it.id == groupId } != true) return false
        return save(existing.map { if (it.id == itemId) it.copy(groupId = groupId) else it })
    }

    // ---------- 分组 ----------

    @Synchronized
    fun loadGroups(): List<WallpaperGroup> = readGroups().orEmpty()

    private fun readGroups(): List<WallpaperGroup>? = try {
        val text = readJson(groupsFile)
        if (text == null) emptyList() else {
            val arr = JSONArray(text)
            val out = ArrayList<WallpaperGroup>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(
                    WallpaperGroup(
                        id = o.getString("id"),
                        name = o.getString("name"),
                        createdAt = o.optLong("createdAt")
                    )
                )
            }
            out
        }
    } catch (t: Throwable) {
        AppLog.d(ctx, "repo", "读取 ${groupsFile.name} 失败", t)
        null
    }

    private fun saveGroups(groups: List<WallpaperGroup>): Boolean {
        val arr = JSONArray()
        groups.forEach { g ->
            arr.put(JSONObject().put("id", g.id).put("name", g.name).put("createdAt", g.createdAt))
        }
        return writeJson(groupsFile, arr.toString())
    }

    @Synchronized
    fun createGroup(name: String): WallpaperGroup? {
        val groups = readGroups() ?: return null
        val g = WallpaperGroup(
            id = UUID.randomUUID().toString().replace("-", "").take(10),
            name = name.trim(),
            createdAt = System.currentTimeMillis()
        )
        return g.takeIf { saveGroups(groups + it) }
    }

    @Synchronized
    fun renameGroup(id: String, newName: String) {
        val groups = readGroups() ?: return
        saveGroups(groups.map { if (it.id == id) it.copy(name = newName.trim()) else it })
    }

    /** 删组不删图：组里的壁纸变成未分组；若轮播范围正好指向该组则自动复位为全部壁纸 */
    @Synchronized
    fun deleteGroup(id: String): Boolean {
        val groups = readGroups() ?: return false
        val items = readItems() ?: return false
        val ungrouped = items.map { if (it.groupId == id) it.copy(groupId = "") else it }
        if (ungrouped != items && !save(ungrouped)) return false
        if (groups.any { it.id == id } && !saveGroups(groups.filterNot { it.id == id })) {
            if (ungrouped != items) save(items)
            return false
        }
        val prefs = Prefs(ctx)
        prefs.clearGroupRandomRound(id)
        if (prefs.scopeGroupId == id) {
            prefs.scopeMode = "all"
            prefs.scopeGroupId = null
        }
        return true
    }

    companion object {
        @Volatile
        private var inst: WallpaperRepo? = null

        fun get(ctx: Context): WallpaperRepo = inst ?: synchronized(this) {
            inst ?: WallpaperRepo(ctx.applicationContext).also { inst = it }
        }
    }
}

/** 设置项：切换间隔、规则、锁屏开关、下次切换时间、轮播范围 */
class Prefs(ctx: Context) {

    private val sp = ctx.applicationContext.getSharedPreferences("bizhi_prefs", Context.MODE_PRIVATE)

    private fun randomRoundKey(groupId: String?) =
        if (groupId == null) "randomRound:all" else "randomRound:group:$groupId"

    internal fun randomRound(groupId: String?): Set<String> =
        sp.getStringSet(randomRoundKey(groupId), emptySet()).orEmpty()

    internal fun finishRandomPick(groupId: String?, attempted: Set<String>, appliedFile: String?) {
        val edit = sp.edit().putStringSet(randomRoundKey(groupId), attempted)
        if (appliedFile != null) edit.putString("current", appliedFile)
        edit.apply()
    }

    internal fun clearGroupRandomRound(groupId: String) {
        sp.edit().remove(randomRoundKey(groupId)).apply()
    }

    var mode: String
        get() = sp.getString("mode", "seq") ?: "seq"
        set(v) {
            sp.edit().putString("mode", v).apply()
        }

    /** 切换间隔，单位分钟。老版本存的是小时，这里做一次兼容读取。 */
    var intervalMinutes: Int
        get() = sp.getInt("minutes", sp.getInt("hours", 24) * 60)
        set(v) {
            sp.edit().putInt("minutes", v).apply()
        }

    /** 调度模式：interval = 按间隔轮换，daily = 每天固定时间 */
    var scheduleMode: String
        get() = sp.getString("scheduleMode", "interval") ?: "interval"
        set(v) {
            sp.edit().putString("scheduleMode", v).apply()
        }

    /** 每天固定时间，单位：从 0 点起的分钟数（420 = 07:00） */
    var dailyMinute: Int
        get() = sp.getInt("dailyMinute", 7 * 60)
        set(v) {
            sp.edit().putInt("dailyMinute", v).apply()
        }

    var lockEnabled: Boolean
        get() = sp.getBoolean("lock", true)
        set(v) {
            sp.edit().putBoolean("lock", v).apply()
        }

    /** 轮播范围：all = 全部壁纸，group = 指定分组 */
    var scopeMode: String
        get() = sp.getString("scopeMode", "all") ?: "all"
        set(v) {
            sp.edit().putString("scopeMode", v).apply()
        }

    /** scopeMode = group 时轮播使用的分组 id */
    var scopeGroupId: String?
        get() = sp.getString("scopeGroupId", null)
        set(v) {
            sp.edit().putString("scopeGroupId", v).apply()
        }

    var currentFile: String?
        get() = sp.getString("current", null)
        set(v) {
            sp.edit().putString("current", v).apply()
        }

    internal var sequentialUnreadableFile: String?
        get() = sp.getString("sequentialUnreadableFile", null)
        set(value) { sp.edit().putString("sequentialUnreadableFile", value).apply() }

    var nextAt: Long
        get() = sp.getLong("nextAt", 0L)
        set(v) {
            sp.edit().putLong("nextAt", v).apply()
        }

    var lastMessage: String?
        get() = sp.getString("msg", null)
        set(v) {
            sp.edit().putString("msg", v).apply()
        }

    /** 最近一次真正切换成功的时间 */
    var lastSwitchAt: Long
        get() = sp.getLong("lastSwitchAt", 0L)
        set(v) {
            sp.edit().putLong("lastSwitchAt", v).apply()
        }

    /** 最近一次切换是被谁触发的：闹钟 / 兜底 / 手动 / 补跑 */
    var lastSource: String?
        get() = sp.getString("lastSource", null)
        set(v) {
            sp.edit().putString("lastSource", v).apply()
        }

    /** 主题强调色 key（见 ACCENTS） */
    var themeAccent: String
        get() = sp.getString("accent", "violet") ?: "violet"
        set(v) {
            sp.edit().putString("accent", v).apply()
        }

    /** 外观：auto 跟随系统 / light 浅色 / dark 深色 */
    var themeAppearance: String
        get() = sp.getString("appearance", "auto") ?: "auto"
        set(v) {
            sp.edit().putString("appearance", v).apply()
        }

    /** 壁纸比例：auto 自动判断 / tablet 强制横图 / phone 强制竖图 */
    var aspectOverride: String
        get() = sp.getString("aspectOverride", "auto") ?: "auto"
        set(v) {
            sp.edit().putString("aspectOverride", v).apply()
        }

    /** 自动切换总开关：关掉后不再排闹钟，手动换壁纸仍然可用 */
    var autoSwitch: Boolean
        get() = sp.getBoolean("autoSwitch", true)
        set(v) {
            sp.edit().putBoolean("autoSwitch", v).apply()
        }

    /**
     * 只在屏幕熄灭时切换。
     * 默认关闭 = 到点直接换（可能看到系统重建壁纸层时的短暂黑屏）；
     * 打开后改成就等你锁屏再换。
     * 注意：键名用 v2，避免沿用旧版本存下的 true 导致升级后行为没变。
     */
    var onlyWhenScreenOff: Boolean
        get() = sp.getBoolean("onlyWhenScreenOff2", false)
        set(v) {
            sp.edit().putBoolean("onlyWhenScreenOff2", v).apply()
        }

    /**
     * 「跟随系统」模式下用的强调色。
     * 只有在跟随系统时手动选色才会更新它，切到浅色/深色不会覆盖，
     * 所以切回来能恢复到上次在这个模式下用的颜色。
     */
    var autoAccent: String
        get() = sp.getString("autoAccent", null)
            ?: sp.getString("lastAccent", null)
            ?: themeAccent
        set(v) {
            sp.edit().putString("autoAccent", v).apply()
        }

    /** 启动方式：hub=每次显示起始选择页 / last=记住上次停留模块 / fixed=固定直达指定模块 */
    var launchMode: String
        get() = sp.getString("launchMode", "hub") ?: "hub"
        set(v) {
            sp.edit().putString("launchMode", v).apply()
        }

    /** 启动方式为 fixed 时的目标模块（0=壁纸, 1=记事, 2=记账, 3=设置, 4=日历） */
    var launchFixedPage: Int
        get() = sp.getInt("launchFixedPage", 0).coerceIn(0, 4)
        set(v) {
            sp.edit().putInt("launchFixedPage", v.coerceIn(0, 4)).apply()
        }

    /** 最近一次停留的模块（供 launchMode=last 使用） */
    var lastVisitedPage: Int
        get() = sp.getInt("lastVisitedPage", 0).coerceIn(0, 4)
        set(v) {
            sp.edit().putInt("lastVisitedPage", v.coerceIn(0, 4)).apply()
        }
}
