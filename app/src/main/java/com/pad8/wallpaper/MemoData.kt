package com.pad8.wallpaper

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.UUID

/** 一条待办事项。priority: 0=无, 1=低, 2=中, 3=高；dueAt=0 表示未设提醒 */
data class TodoItem(
    val id: String,
    val title: String,
    val done: Boolean = false,
    val priority: Int = 0,
    val pinned: Boolean = false,
    val categoryId: String = "",
    val dueAt: Long = 0L,
    val createdAt: Long = System.currentTimeMillis(),
    val doneAt: Long = 0L
)

/** 一条备忘录（支持纯文字或图文混排，图片存私有目录 filesDir/memo_images；extraContent 为图片下方补充正文，如记账大类明细） */
data class MemoNote(
    val id: String,
    val title: String,
    val content: String,
    val extraContent: String = "",
    val pinned: Boolean = false,
    val categoryId: String = "",
    val images: List<String> = emptyList(),
    val updatedAt: Long = System.currentTimeMillis()
)

/** 用户自建的记事分类（待办与备忘录共用，默认为空） */
data class MemoCategory(
    val id: String,
    val name: String,
    val createdAt: Long = System.currentTimeMillis()
)

internal fun isMemoImageName(name: String): Boolean =
    name.isNotBlank() && '/' !in name && '\\' !in name && ':' !in name && '\u0000' !in name && !name.contains("..") && name != "."

/** 记事仓库：沿用 AtomicFile 原子写入，避免进程中途被杀写坏 JSON */
class MemoRepo private constructor(private val ctx: Context) {

    private val _revision = MutableStateFlow(0L)
    /** 每次待办/备忘/分类发生变更都会自增，供 App 界面与桌面小组件实时同步 */
    val revision: StateFlow<Long> = _revision

    private val todosFile get() = File(ctx.filesDir, "todos.json")
    private val memosFile get() = File(ctx.filesDir, "memos.json")
    private val catsFile get() = File(ctx.filesDir, "memo_categories.json")
    private val imgDir: File by lazy { File(ctx.filesDir, "memo_images").also { it.mkdirs() } }

    // 内存镜像缓存：冷启动从磁盘加载一次，之后读写都在锁内同步更新，免去反复解析 JSON 的 I/O 开销
    private var todosCache: List<TodoItem>? = null
    private var memosCache: List<MemoNote>? = null
    private var catsCache: List<MemoCategory>? = null

    @Synchronized
    internal fun invalidateLan() {
        todosCache = null
        memosCache = null
        catsCache = null
        _revision.value++
    }

    fun imageFile(fileName: String): File = File(imgDir, fileName)

    private fun hasImage(fileName: String): Boolean =
        isMemoImageName(fileName) && imageFile(fileName).let { it.isFile && it.length() > 0L }

    private val storage = CachedJsonFiles(ctx, "memo")

    // ---------- 待办 ----------

    /** 按规则排序：未完成在前（置顶 → 优先级高到低 → 最新创建），已完成自动沉底 */
    fun sortTodos(list: List<TodoItem>): List<TodoItem> =
        list.sortedWith(
            compareBy<TodoItem> { it.done }
                .thenByDescending { if (it.done) false else it.pinned }
                .thenByDescending { if (it.done) 0 else it.priority }
                .thenByDescending { if (it.done) it.doneAt else it.createdAt }
        )

    @Synchronized
    fun loadTodos(): List<TodoItem> {
        todosCache?.let { return it }
        val text = storage.read(todosFile) ?: return emptyList<TodoItem>().also { todosCache = it }
        val loaded = try {
            val arr = JSONArray(text)
            val out = ArrayList<TodoItem>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(
                    TodoItem(
                        id = o.getString("id"),
                        title = o.optString("title", ""),
                        done = o.optBoolean("done", false),
                        priority = o.optInt("priority", 0).coerceIn(0, 3),
                        pinned = o.optBoolean("pinned", false),
                        categoryId = o.optString("categoryId", ""),
                        dueAt = o.optLong("dueAt", 0L),
                        createdAt = o.optLong("createdAt", 0L),
                        doneAt = o.optLong("doneAt", 0L)
                    )
                )
            }
            sortTodos(out)
        } catch (t: Exception) {
            storage.invalid(todosFile, t)
            emptyList()
        }
        todosCache = loaded
        return loaded
    }

    @Synchronized
    private fun saveTodos(items: List<TodoItem>): Boolean {
        val sorted = sortTodos(items)
        val arr = JSONArray()
        sorted.forEach { t ->
            arr.put(
                JSONObject()
                    .put("id", t.id)
                    .put("title", t.title)
                    .put("done", t.done)
                    .put("priority", t.priority)
                    .put("pinned", t.pinned)
                    .put("categoryId", t.categoryId)
                    .put("dueAt", t.dueAt)
                    .put("createdAt", t.createdAt)
                    .put("doneAt", t.doneAt)
            )
        }
        if (!storage.write(todosFile, arr.toString())) return false
        todosCache = sorted
        _revision.value += 1L
        CalendarWidgets.refreshSoon(ctx)
        return true
    }

    @Synchronized
    fun addTodo(
        title: String,
        priority: Int = 0,
        pinned: Boolean = false,
        categoryId: String = "",
        dueAt: Long = 0L
    ): TodoItem? {
        val item = TodoItem(
            id = UUID.randomUUID().toString().replace("-", "").take(12),
            title = title.trim(),
            done = false,
            priority = priority.coerceIn(0, 3),
            pinned = pinned,
            categoryId = categoryId,
            dueAt = dueAt,
            createdAt = System.currentTimeMillis(),
            doneAt = 0L
        )
        if (!saveTodos(loadTodos() + item)) return null
        if (item.dueAt > 0L) TodoReminder.schedule(ctx, item)
        return item
    }

    @Synchronized
    fun updateTodo(updated: TodoItem): Boolean {
        val all = loadTodos()
        val current = all.firstOrNull { it.id == updated.id } ?: return false
        // 编辑弹窗打开期间，桌面小组件仍可能修改勾选状态。
        val next = updated.copy(done = current.done, doneAt = current.doneAt)
        if (!saveTodos(all.map { if (it.id == next.id) next else it })) return false
        TodoReminder.schedule(ctx, next)
        return true
    }

    @Synchronized
    fun toggleTodo(id: String): TodoItem? {
        var result: TodoItem? = null
        val now = System.currentTimeMillis()
        val list = loadTodos().map { t ->
            if (t.id == id) {
                val nextDone = !t.done
                t.copy(done = nextDone, doneAt = if (nextDone) now else 0L).also { result = it }
            } else t
        }
        result?.let {
            if (!saveTodos(list)) return null
            TodoReminder.schedule(ctx, it)
        }
        return result
    }

    @Synchronized
    fun deleteTodo(id: String): Boolean {
        val all = loadTodos()
        val next = all.filterNot { it.id == id }
        if (next.size != all.size && !saveTodos(next)) return false
        TodoReminder.cancel(ctx, id)
        return true
    }

    @Synchronized
    fun clearCompletedTodos(): Int {
        val all = loadTodos()
        val removedItems = all.filter { it.done }
        val remain = all.filterNot { it.done }
        val removed = removedItems.size
        if (removed > 0) {
            if (!saveTodos(remain)) return 0
            removedItems.forEach { if (it.dueAt > 0L) TodoReminder.cancel(ctx, it.id) }
        }
        return removed
    }

    // ---------- 备忘录 ----------

    @Synchronized
    fun loadMemos(): List<MemoNote> {
        memosCache?.let { return it }
        val text = storage.read(memosFile) ?: return emptyList<MemoNote>().also { memosCache = it }
        val loaded = try {
            val arr = JSONArray(text)
            val out = ArrayList<MemoNote>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val imgsArr = o.optJSONArray("images")
                val imgs = ArrayList<String>()
                if (imgsArr != null) {
                    for (j in 0 until imgsArr.length()) {
                        val fn = imgsArr.optString(j)
                        if (hasImage(fn)) imgs.add(fn)
                    }
                }
                out.add(
                    MemoNote(
                        id = o.getString("id"),
                        title = o.optString("title", ""),
                        content = o.optString("content", ""),
                        extraContent = o.optString("extraContent", ""),
                        pinned = o.optBoolean("pinned", false),
                        categoryId = o.optString("categoryId", ""),
                        images = imgs,
                        updatedAt = o.optLong("updatedAt", 0L)
                    )
                )
            }
            out.sortedWith(compareByDescending<MemoNote> { it.pinned }.thenByDescending { it.updatedAt })
        } catch (t: Exception) {
            storage.invalid(memosFile, t)
            emptyList()
        }
        memosCache = loaded
        return loaded
    }

    @Synchronized
    private fun saveMemos(items: List<MemoNote>): Boolean {
        val sorted = items.sortedWith(compareByDescending<MemoNote> { it.pinned }.thenByDescending { it.updatedAt })
        val arr = JSONArray()
        sorted.forEach { m ->
            val imgsArr = JSONArray()
            m.images.forEach { imgsArr.put(it) }
            arr.put(
                JSONObject()
                    .put("id", m.id)
                    .put("title", m.title)
                    .put("content", m.content)
                    .put("extraContent", m.extraContent)
                    .put("pinned", m.pinned)
                    .put("categoryId", m.categoryId)
                    .put("images", imgsArr)
                    .put("updatedAt", m.updatedAt)
            )
        }
        if (!storage.write(memosFile, arr.toString())) return false
        memosCache = sorted
        _revision.value += 1L
        return true
    }

    @Synchronized
    fun upsertMemo(note: MemoNote): MemoNote? {
        val saved = note.copy(
            id = note.id.ifEmpty { UUID.randomUUID().toString().replace("-", "").take(12) },
            title = note.title.trim(),
            updatedAt = System.currentTimeMillis()
        )
        val all = loadMemos()
        val previous = all.firstOrNull { it.id == saved.id }
        val next = if (previous != null) all.map { if (it.id == saved.id) saved else it } else all + saved
        if (!saveMemos(next)) return null
        previous?.images?.filterNot { it in saved.images }?.forEach(::deleteImageFile)
        return saved
    }

    @Synchronized
    fun deleteMemo(id: String): Boolean {
        val all = loadMemos()
        val target = all.firstOrNull { it.id == id } ?: return true
        if (!saveMemos(all.filterNot { it.id == id })) return false
        target.images.forEach(::deleteImageFile)
        return true
    }

    @Synchronized
    fun importImage(uri: Uri): String? {
        val name = "m_" + UUID.randomUUID().toString().replace("-", "").take(12) + ".jpg"
        imgDir.mkdirs()
        val target = File(imgDir, name)
        return try {
            val input = ctx.contentResolver.openInputStream(uri) ?: return null
            input.use { src ->
                target.outputStream().use { dst -> src.copyTo(dst, 256 * 1024) }
            }
            if (target.length() <= 0L) {
                target.delete()
                null
            } else name
        } catch (t: Throwable) {
            target.delete()
            null
        }
    }

    @Synchronized
    fun deleteImageFile(fileName: String) {
        if (!isMemoImageName(fileName) || loadMemos().any { fileName in it.images } || !storage.readable(memosFile)) return
        runCatching { imageFile(fileName).delete() }
    }

    /** 将生成的统计环形图 Bitmap 保存为高清 PNG 附件 */
    @Synchronized
    fun saveChartPng(bmp: android.graphics.Bitmap): String? {
        val name = "bill_chart_" + UUID.randomUUID().toString().replace("-", "").take(12) + ".png"
        imgDir.mkdirs()
        val target = File(imgDir, name)
        return try {
            val encoded = target.outputStream().use { out ->
                bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
            }
            if (!encoded || target.length() <= 0L) {
                target.delete()
                null
            } else name
        } catch (t: Throwable) {
            target.delete()
            null
        }
    }

    @Synchronized
    internal fun backupSnapshot(): Triple<List<TodoItem>, List<MemoNote>, List<MemoCategory>> {
        val result = Triple(loadTodos(), loadMemos(), loadCategories())
        if (!storage.readable(todosFile, memosFile, catsFile)) throw IOException("记事数据读取失败，请检查运行日志")
        return result
    }

    @Synchronized
    internal fun mergeImportedBackup(
        incomingCats: List<MemoCategory>,
        incomingTodos: List<TodoItem>,
        incomingMemos: List<MemoNote>,
        stagedImages: Map<String, File>
    ): Triple<Int, Int, Int> {
        val (curTodos, curMemos, curCats) = backupSnapshot()
        val catIds = curCats.mapTo(HashSet()) { it.id }
        val addedCats = incomingCats.filter { it.id.isNotBlank() && catIds.add(it.id) }
        val todoIds = curTodos.mapTo(HashSet()) { it.id }
        val addedTodos = incomingTodos.filter { it.id.isNotBlank() && todoIds.add(it.id) }
        val memoIds = curMemos.mapTo(HashSet()) { it.id }
        val addedMemos = incomingMemos.filter { it.id.isNotBlank() && memoIds.add(it.id) }
        val notesById = incomingMemos.associateBy { it.id }
        val installed = ArrayList<String>()
        var catsSaved = false
        var todosSaved = false
        try {
            // 只有同一修订的备份可以补回已有备忘录缺失的附件。
            val missingById = curMemos.associate { local ->
                val original = notesById[local.id]?.takeIf { it.updatedAt == local.updatedAt }
                local.id to original?.images.orEmpty().filter { it in stagedImages && (it !in local.images || !hasImage(it)) }
            }
            val referenced = addedMemos.flatMapTo(LinkedHashSet()) { it.images }
            missingById.values.forEach { referenced.addAll(it) }
            referenced.filter(::isMemoImageName).forEach { name ->
                val staged = stagedImages[name] ?: return@forEach
                val target = imageFile(name)
                if (hasImage(name)) return@forEach
                Files.move(staged.toPath(), target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
                installed.add(name)
            }
            val repaired = curMemos.map { memo ->
                val missing = missingById[memo.id].orEmpty()
                val originalImages = notesById[memo.id]?.images.orEmpty()
                if (missing.isEmpty()) memo else memo.copy(images = (originalImages + memo.images).distinct().filter {
                    it in memo.images || it in missing && hasImage(it)
                })
            }
            val ready = addedMemos.map { memo ->
                memo.copy(images = memo.images.filter(::hasImage))
            }
            if (addedCats.isNotEmpty()) {
                if (!saveCategories(curCats + addedCats)) throw IOException("写入记事分类失败")
                catsSaved = true
            }
            if (addedTodos.isNotEmpty()) {
                if (!saveTodos(curTodos + addedTodos)) throw IOException("写入待办失败")
                todosSaved = true
            }
            if (ready.isNotEmpty() || repaired != curMemos) {
                if (!saveMemos(repaired + ready)) throw IOException("写入备忘录失败")
            } else if (installed.isNotEmpty()) {
                _revision.value += 1L
            }
        } catch (failure: Throwable) {
            if (todosSaved) saveTodos(curTodos)
            if (catsSaved) saveCategories(curCats)
            installed.forEach(::deleteImageFile)
            throw failure
        }
        addedTodos.forEach { if (!it.done && it.dueAt > 0L) TodoReminder.schedule(ctx, it) }
        return Triple(addedTodos.size, addedMemos.size, installed.size)
    }

    // ---------- 自定义分类 ----------

    @Synchronized
    fun loadCategories(): List<MemoCategory> {
        catsCache?.let { return it }
        val text = storage.read(catsFile) ?: return emptyList<MemoCategory>().also { catsCache = it }
        val loaded = try {
            val arr = JSONArray(text)
            val out = ArrayList<MemoCategory>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(
                    MemoCategory(
                        id = o.getString("id"),
                        name = o.getString("name"),
                        createdAt = o.optLong("createdAt", 0L)
                    )
                )
            }
            out
        } catch (t: Exception) {
            storage.invalid(catsFile, t)
            emptyList()
        }
        catsCache = loaded
        return loaded
    }

    @Synchronized
    private fun saveCategories(items: List<MemoCategory>): Boolean {
        val arr = JSONArray()
        items.forEach { c ->
            arr.put(JSONObject().put("id", c.id).put("name", c.name).put("createdAt", c.createdAt))
        }
        if (!storage.write(catsFile, arr.toString())) return false
        catsCache = items
        _revision.value += 1L
        return true
    }

    @Synchronized
    fun createCategory(name: String): MemoCategory? {
        if (name.isBlank()) return null
        val c = MemoCategory(
            id = UUID.randomUUID().toString().replace("-", "").take(10),
            name = name.trim(),
            createdAt = System.currentTimeMillis()
        )
        return c.takeIf { saveCategories(loadCategories() + c) }
    }

    /** 删分类不删内容：该分类下的待办和备忘自动变为未分类，同步复位小组件筛选防空列表 */
    @Synchronized
    fun deleteCategory(id: String): Boolean {
        if (id.isBlank()) return false
        val allTodos = loadTodos()
        val allMemos = loadMemos()
        val cats = loadCategories()
        if (!storage.readable(todosFile, memosFile, catsFile)) return false
        val nextCats = cats.filterNot { it.id == id }
        val changeTodos = allTodos.any { it.categoryId == id }
        val changeMemos = allMemos.any { it.categoryId == id }
        if (changeTodos && !saveTodos(allTodos.map { if (it.categoryId == id) it.copy(categoryId = "") else it })) return false
        if (changeMemos && !saveMemos(allMemos.map { if (it.categoryId == id) it.copy(categoryId = "") else it })) {
            if (changeTodos) saveTodos(allTodos)
            return false
        }
        if (nextCats.size != cats.size && !saveCategories(nextCats)) {
            if (changeMemos) saveMemos(allMemos)
            if (changeTodos) saveTodos(allTodos)
            return false
        }
        val prefs = TodoWidgetPrefs(ctx)
        if (prefs.categoryId == id) prefs.categoryId = ""
        return true
    }

    companion object {
        @Volatile
        private var inst: MemoRepo? = null

        fun get(ctx: Context): MemoRepo = inst ?: synchronized(this) {
            inst ?: MemoRepo(ctx.applicationContext).also { inst = it }
        }
    }
}

/** 桌面待办小组件外观与筛选设置 */
class TodoWidgetPrefs(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("bizhi_todo_widget", Context.MODE_PRIVATE)

    /** 背景样式：frosted=半透明磨砂 / wallpaper_blur=跟随当前壁纸虚化 / transparent=纯透明 */
    var bgMode: String
        get() = sp.getString("bgMode", "frosted") ?: "frosted"
        set(v) { sp.edit().putString("bgMode", v).apply() }

    /** 背景不透明度（0~85%） */
    var opacity: Int
        get() = sp.getInt("opacity", 42).coerceIn(0, 85)
        set(v) { sp.edit().putInt("opacity", v.coerceIn(0, 85)).apply() }

    internal val backgroundAlpha: Int get() = opacity * 255 / 100

    /** 文字颜色：light=白色字（适合深色/磨砂底）/ dark=深色字（适合浅色壁纸） */
    var textTheme: String
        get() = sp.getString("textTheme", "light") ?: "light"
        set(v) { sp.edit().putString("textTheme", v).apply() }

    /** 已完成项是否从桌面隐藏（false=沉底保留，true=桌面隐藏） */
    var hideCompleted: Boolean
        get() = sp.getBoolean("hideCompleted", false)
        set(v) { sp.edit().putBoolean("hideCompleted", v).apply() }

    /** 小组件筛选分类（空字符串=全部待办） */
    var categoryId: String
        get() = sp.getString("categoryId", "") ?: ""
        set(v) { sp.edit().putString("categoryId", v).apply() }

    /** 壁纸联动虚化对齐位置：水平 0~100%（左到右） */
    var blurPosX: Int
        get() = sp.getInt("blurPosX", 50).coerceIn(0, 100)
        set(v) { sp.edit().putInt("blurPosX", v.coerceIn(0, 100)).apply() }

    /** 壁纸联动虚化对齐位置：垂直 0~100%（上到下） */
    var blurPosY: Int
        get() = sp.getInt("blurPosY", 50).coerceIn(0, 100)
        set(v) { sp.edit().putInt("blurPosY", v.coerceIn(0, 100)).apply() }

    /** 自动记录单个小组件在屏幕上的归一化覆盖区域（0f..1f），格式 "l,t,r,b" */
    fun saveWidgetRect(id: Int, l: Float, t: Float, r: Float, b: Float) {
        sp.edit().putString("wrect_$id", "$l,$t,$r,$b").apply()
    }

    fun loadWidgetRect(id: Int): FloatArray? {
        val raw = sp.getString("wrect_$id", null) ?: return null
        val parts = raw.split(",")
        if (parts.size != 4) return null
        return runCatching { FloatArray(4) { parts[it].toFloat() } }.getOrNull()
    }

    fun removeWidgetRect(id: Int) {
        sp.edit().remove("wrect_$id").apply()
    }

    /** 手动调整位置滑块时清掉自动缓存，让滑块立刻生效 */
    fun clearAutoWidgetRects() {
        val edit = sp.edit()
        sp.all.keys.filter { it.startsWith("wrect_") }.forEach { edit.remove(it) }
        edit.apply()
    }
}
