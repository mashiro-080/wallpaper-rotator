package com.pad8.wallpaper

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * 备忘录一键导出高清长图（1080px 宽，自适应内容总高度，存入系统相册 Pictures/VioletToolbox）：
 * 完整呈现：标题 + 时间/分类/字数 + 上方正文 + 全部环形图与附图 + 下方大类明细 + 柔和品牌脚注。
 */
object MemoLongImageExporter {

    private val fileTimeFmt = ThreadLocal.withInitial { SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US) }

    fun exportToGallery(
        ctx: Context,
        note: MemoNote,
        repo: MemoRepo,
        categoryName: String?,
        timeLabel: String,
        bgArgb: Int,
        cardArgb: Int,
        borderArgb: Int,
        titleArgb: Int,
        bodyArgb: Int,
        subArgb: Int,
        primaryArgb: Int,
        chipBgArgb: Int
    ): Pair<Boolean, String> {
        val bmp = try {
            renderLongBitmap(
                note = note,
                repo = repo,
                categoryName = categoryName,
                timeLabel = timeLabel,
                bgArgb = bgArgb,
                cardArgb = cardArgb,
                borderArgb = borderArgb,
                titleArgb = titleArgb,
                bodyArgb = bodyArgb,
                subArgb = subArgb,
                primaryArgb = primaryArgb,
                chipBgArgb = chipBgArgb
            )
        } catch (t: Throwable) {
            AppLog.d(ctx, "memo_export", "渲染备忘录长图失败", t)
            return false to "渲染长图失败：${t.message ?: "内存不足"}"
        }

        return try {
            val fileName = "VT_Memo_${fileTimeFmt.get()?.format(Date()).orEmpty()}.png"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/VioletToolbox")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = ctx.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return false to "无法写入系统相册"
                try {
                    val out = resolver.openOutputStream(uri)
                        ?: throw IllegalStateException("打开相册输出流失败")
                    out.use {
                        if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, it)) {
                            throw IllegalStateException("PNG 编码写入失败")
                        }
                    }
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    if (resolver.update(uri, values, null, null) == 0) throw IOException("相册未发布长图")
                } catch (t: Throwable) {
                    // 清理残留的 IS_PENDING=1 空条目，避免系统相册出现 0 字节幽灵占位图
                    runCatching { resolver.delete(uri, null, null) }
                    throw t
                }
                true to "高清长图已保存到相册（Pictures/VioletToolbox）"
            } else {
                val pictures = ctx.getExternalFilesDir(Environment.DIRECTORY_PICTURES)
                    ?: throw IOException("图片目录不可用")
                val dir = File(pictures, "VioletToolbox").apply { mkdirs() }
                val outFile = File.createTempFile(fileName.removeSuffix(".png") + "_", ".png", dir)
                try {
                    outFile.outputStream().use {
                        if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, it)) throw IOException("PNG 编码写入失败")
                    }
                } catch (t: Throwable) {
                    outFile.delete()
                    throw t
                }
                true to "高清长图已保存到 ${outFile.name}"
            }
        } catch (t: Throwable) {
            AppLog.d(ctx, "memo_export", "保存长图到相册失败", t)
            false to "保存失败：${t.message ?: t.javaClass.simpleName}"
        } finally {
            bmp.recycle()
        }
    }

    private fun buildLayout(text: String, paint: TextPaint, width: Int, lineMult: Float = 1.42f): StaticLayout {
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, width.coerceAtLeast(100))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(0f, lineMult)
            .setIncludePad(false)
            .build()
    }

    private fun renderLongBitmap(
        note: MemoNote,
        repo: MemoRepo,
        categoryName: String?,
        timeLabel: String,
        bgArgb: Int,
        cardArgb: Int,
        borderArgb: Int,
        titleArgb: Int,
        bodyArgb: Int,
        subArgb: Int,
        primaryArgb: Int,
        chipBgArgb: Int
    ): Bitmap {
        val w = 1080
        val outerPad = 42
        val cardPad = 48
        val contentW = w - outerPad * 2 - cardPad * 2

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = titleArgb
            textSize = 46f
            isFakeBoldText = true
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = bodyArgb
            textSize = 31f
        }
        val extraPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = bodyArgb
            textSize = 29f
        }
        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = subArgb
            textSize = 24f
        }
        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryArgb
            textSize = 23f
            isFakeBoldText = true
        }

        val displayTitle = note.title.ifBlank { "未命名备忘录" }
        val titleLayout = buildLayout(displayTitle, titlePaint, contentW, 1.25f)
        val contentLayout = if (note.content.isNotBlank()) buildLayout(note.content, bodyPaint, contentW, 1.46f) else null
        val extraLayout = if (note.extraContent.isNotBlank()) buildLayout(note.extraContent, extraPaint, contentW, 1.44f) else null

        // 加载所有附图并按内容区宽度等比计算目标高度（最多 8 张防超大内存）
        val loadedImgs = ArrayList<Pair<Bitmap, Int>>()
        note.images.take(8).forEach { fn ->
            val f = repo.imageFile(fn)
            if (f.exists()) {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(f.path, bounds)
                if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                    var sample = 1
                    while (bounds.outWidth / (sample * 2) >= contentW) sample *= 2
                    val bmp = BitmapFactory.decodeFile(
                        f.path,
                        BitmapFactory.Options().apply { inSampleSize = sample }
                    )
                    if (bmp != null) {
                        val drawH = (contentW.toFloat() * bmp.height.toFloat() / bmp.width.toFloat())
                            .toInt()
                            .coerceIn(140, 1400)
                        loadedImgs.add(bmp to drawH)
                    }
                }
            }
        }

        try {
            // 精确计算整张长图总高度
            var innerH = 26 // 顶部强调条下方留白
            innerH += titleLayout.height + 24
            innerH += 44 // 时间/分类副行
            innerH += 26 // 分隔线留白
            if (contentLayout != null) innerH += contentLayout.height + 32
            if (loadedImgs.isNotEmpty()) {
                loadedImgs.forEach { (_, ih) -> innerH += ih + 24 }
                innerH += 8
            }
            if (extraLayout != null) innerH += extraLayout.height + 30
            innerH += 64 // 底部脚注

            val totalH = (outerPad * 2 + cardPad * 2 + innerH).coerceIn(640, 14_000)
            val out = Bitmap.createBitmap(w, totalH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawColor(bgArgb)

            // 主卡片底色与柔和描边
            val cardRect = RectF(
                outerPad.toFloat(),
                outerPad.toFloat(),
                (w - outerPad).toFloat(),
                (totalH - outerPad).toFloat()
            )
            val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cardArgb }
            canvas.drawRoundRect(cardRect, 36f, 36f, cardPaint)
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = borderArgb
                style = Paint.Style.STROKE
                strokeWidth = 2.5f
            }
            canvas.drawRoundRect(cardRect, 36f, 36f, borderPaint)

            // 顶部细淡紫装饰条
            val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = primaryArgb }
            canvas.drawRoundRect(
                RectF((outerPad + cardPad).toFloat(), (outerPad + 24).toFloat(), (outerPad + cardPad + 72).toFloat(), (outerPad + 32).toFloat()),
                4f, 4f, barPaint
            )

            val leftX = (outerPad + cardPad).toFloat()
            var y = (outerPad + cardPad + 16).toFloat()

            // 标题
            canvas.save()
            canvas.translate(leftX, y)
            titleLayout.draw(canvas)
            canvas.restore()
            y += titleLayout.height + 22f

            // 时间 + 字数 + 分类胶囊
            val charCnt = note.content.count { !it.isWhitespace() } + note.extraContent.count { !it.isWhitespace() }
            val metaStr = "$timeLabel  ·  ${charCnt}字"
            canvas.drawText(metaStr, leftX, y + 24f, metaPaint)
            if (!categoryName.isNullOrBlank()) {
                val mw = metaPaint.measureText(metaStr)
                val cx = leftX + mw + 18f
                val cw = badgePaint.measureText(categoryName) + 28f
                val chipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = chipBgArgb }
                canvas.drawRoundRect(RectF(cx, y - 2f, cx + cw, y + 34f), 18f, 18f, chipPaint)
                canvas.drawText(categoryName, cx + 14f, y + 24f, badgePaint)
            }
            y += 50f

            // 分隔细线
            val divPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = borderArgb; strokeWidth = 2f }
            canvas.drawLine(leftX, y, (w - outerPad - cardPad).toFloat(), y, divPaint)
            y += 28f

            // 上方正文
            if (contentLayout != null) {
                canvas.save()
                canvas.translate(leftX, y)
                contentLayout.draw(canvas)
                canvas.restore()
                y += contentLayout.height + 32f
            }

            // 附图（环形图/照片圆角清晰铺满宽度）
            if (loadedImgs.isNotEmpty()) {
                val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                loadedImgs.forEach { (bmp, ih) ->
                    val dst = RectF(leftX, y, leftX + contentW, y + ih)
                    val clip = Path().apply { addRoundRect(dst, 22f, 22f, Path.Direction.CW) }
                    canvas.save()
                    canvas.clipPath(clip)
                    canvas.drawBitmap(bmp, null, dst, imgPaint)
                    canvas.restore()
                    y += ih + 24f
                }
                y += 8f
            }

            // 下方明细正文
            if (extraLayout != null) {
                canvas.save()
                canvas.translate(leftX, y)
                extraLayout.draw(canvas)
                canvas.restore()
                y += extraLayout.height + 28f
            }

            // 底部品牌脚注
            val footY = (totalH - outerPad - 28).toFloat()
            canvas.drawLine(leftX, footY - 34f, (w - outerPad - cardPad).toFloat(), footY - 34f, divPaint)
            canvas.drawText("Violet Toolbox · 本地备忘录长图", leftX, footY, metaPaint)

            return out
        } finally {
            loadedImgs.forEach { (b, _) -> runCatching { b.recycle() } }
        }
    }
}

/**
 * 记事数据独立 .zip 完整备份/导入（与记账 JSON 备份严格分离）：
 * 包含全部待办事项、备忘录正文与大类明细、记事分类以及全部附图/环形图 PNG。
 */
object MemoBackupManager {

    fun exportZip(ctx: Context, openTarget: () -> OutputStream?): Pair<Boolean, String> {
        return try {
            val repo = MemoRepo.get(ctx)
            val (todos, memos, cats) = repo.backupSnapshot()

            val root = JSONObject()
            root.put("version", 1)
            root.put("exportedAt", System.currentTimeMillis())

            val catArr = JSONArray()
            cats.forEach { c ->
                catArr.put(JSONObject().put("id", c.id).put("name", c.name).put("createdAt", c.createdAt))
            }
            root.put("categories", catArr)

            val todoArr = JSONArray()
            todos.forEach { t ->
                todoArr.put(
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
            root.put("todos", todoArr)

            val memoArr = JSONArray()
            val imgNames = LinkedHashSet<String>()
            memos.forEach { m ->
                val imgs = JSONArray()
                m.images.forEach { fn ->
                    imgs.put(fn)
                    imgNames.add(fn)
                }
                memoArr.put(
                    JSONObject()
                        .put("id", m.id)
                        .put("title", m.title)
                        .put("content", m.content)
                        .put("extraContent", m.extraContent)
                        .put("pinned", m.pinned)
                        .put("categoryId", m.categoryId)
                        .put("images", imgs)
                        .put("updatedAt", m.updatedAt)
                )
            }
            root.put("memos", memoArr)

            var packedImages = 0
            val outStream = openTarget() ?: return false to "无法打开导出目标文件"
            ZipOutputStream(outStream).use { zos ->
                zos.putNextEntry(ZipEntry("memo_backup.json"))
                zos.write(root.toString(2).toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                imgNames.forEach { fn ->
                    val f = repo.imageFile(fn)
                    if (f.isFile && f.length() > 0L) {
                        zos.putNextEntry(ZipEntry("images/${f.name}"))
                        f.inputStream().use { it.copyTo(zos) }
                        zos.closeEntry()
                        packedImages++
                    }
                }
            }
            val missing = imgNames.size - packedImages
            val warning = if (missing > 0) "（有 $missing 张附图缺失）" else ""
            true to "记事备份成功：${todos.size} 条待办、${memos.size} 条备忘、$packedImages 张附图$warning"
        } catch (t: Throwable) {
            AppLog.d(ctx, "memo_backup", "导出记事 ZIP 失败", t)
            false to "导出失败：${t.message ?: t.javaClass.simpleName}"
        }
    }

    fun importZip(ctx: Context, inStream: InputStream): Pair<Boolean, String> {
        var staging: File? = null
        return try {
            val repo = MemoRepo.get(ctx)
            val workDir = Files.createTempDirectory(ctx.cacheDir.toPath(), "memo-restore-").toFile()
            staging = workDir
            var jsonText: String? = null
            val stagedImages = LinkedHashMap<String, File>()

            ZipInputStream(inStream).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val name = entry.name
                    if (!entry.isDirectory && !name.contains("..")) {
                        when {
                            name == "memo_backup.json" -> {
                                if (jsonText != null) return false to "导入失败：备份包含重复的清单"
                                val buf = ByteArrayOutputStream()
                                zis.copyTo(buf)
                                jsonText = buf.toString("UTF-8")
                            }
                            name.startsWith("images/") -> {
                                val imageName = name.replace('\\', '/').substringAfterLast('/')
                                if (isMemoImageName(imageName) && imageName !in stagedImages) {
                                    val staged = File.createTempFile("image-", ".tmp", workDir)
                                    staged.outputStream().use { zis.copyTo(it) }
                                    if (staged.length() > 0L) stagedImages[imageName] = staged
                                }
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }

            val raw = jsonText ?: return false to "备份包中未找到 memo_backup.json"
            val root = JSONObject(raw)

            val sections = listOf("categories", "todos", "memos")
            if (sections.none { root.has(it) } || sections.any { root.has(it) && root.optJSONArray(it) == null }) {
                return false to "导入失败：记事备份清单格式不正确"
            }
            val incomingCats = ArrayList<MemoCategory>()
            val cArr = root.optJSONArray("categories")
            if (cArr != null) {
                for (i in 0 until cArr.length()) {
                    val o = cArr.getJSONObject(i)
                    val id = o.getString("id")
                    val name = o.optString("name", "").trim()
                    if (name.isNotEmpty()) {
                        incomingCats.add(MemoCategory(id, name, o.optLong("createdAt", System.currentTimeMillis())))
                    }
                }
            }

            val incomingTodos = ArrayList<TodoItem>()
            val tArr = root.optJSONArray("todos")
            if (tArr != null) {
                for (i in 0 until tArr.length()) {
                    val o = tArr.getJSONObject(i)
                    incomingTodos.add(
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
            }

            val incomingMemos = ArrayList<MemoNote>()
            val mArr = root.optJSONArray("memos")
            if (mArr != null) {
                for (i in 0 until mArr.length()) {
                    val o = mArr.getJSONObject(i)
                    val imgs = ArrayList<String>()
                    val iArr = o.optJSONArray("images")
                    if (iArr != null) {
                        for (j in 0 until iArr.length()) {
                            val fn = iArr.optString(j)
                            if (isMemoImageName(fn)) imgs.add(fn)
                        }
                    }
                    incomingMemos.add(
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
            }

            val (addedTodos, addedMemos, restoredImgs) = try {
                repo.mergeImportedBackup(incomingCats, incomingTodos, incomingMemos, stagedImages)
            } finally {
                TodoWidgetCore.scheduleFastRefresh(ctx)
            }
            true to "导入成功：新增 $addedTodos 条待办、$addedMemos 条备忘、$restoredImgs 张附图"
        } catch (e: IOException) {
            AppLog.d(ctx, "memo_backup", "读取或写入记事 ZIP 失败", e)
            false to "导入失败：读取或写入失败，请重试"
        } catch (t: Throwable) {
            AppLog.d(ctx, "memo_backup", "导入记事 ZIP 失败", t)
            false to "导入失败：备份文件格式不正确"
        } finally {
            staging?.deleteRecursively()
        }
    }
}
