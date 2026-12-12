package com.pad8.wallpaper

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.IOException

internal fun writeAtomicJson(file: File, text: String) {
    val atomicFile = AtomicFile(file)
    val output = atomicFile.startWrite()
    try {
        output.write(text.toByteArray(Charsets.UTF_8))
        output.fd.sync()
        atomicFile.finishWrite(output)
    } catch (failure: Throwable) {
        runCatching { atomicFile.failWrite(output) }
        throw failure
    }
    if (!file.isFile || File(file.path + ".new").exists() || File(file.path + ".bak").exists()) {
        throw IOException("Atomic write did not finish for ${file.name}")
    }
}

/** 由仓库锁保护。读取失败时界面仍能打开，但本次进程不能把兜底数据写回原文件。 */
internal class CachedJsonFiles(private val ctx: Context, private val tag: String) {
    private val unreadable = mutableSetOf<File>()

    fun readable(vararg files: File) = files.none { it in unreadable }

    fun read(file: File): String? = try {
        if (!file.exists() && !File(file.path + ".bak").exists()) null
        else String(AtomicFile(file).readFully(), Charsets.UTF_8)
    } catch (e: Exception) {
        unreadable.add(file)
        AppLog.d(ctx, tag, "读取 ${file.name} 失败，已暂停覆盖", e)
        null
    }

    fun invalid(file: File, failure: Throwable) {
        unreadable.add(file)
        AppLog.d(ctx, tag, "解析 ${file.name} 失败，已暂停覆盖", failure)
        runCatching {
            if (file.isFile && file.length() > 0L) {
                val backup = File(file.parentFile, "${file.nameWithoutExtension}.corrupt.${file.lastModified()}.json")
                if (!backup.exists()) file.copyTo(backup)
            }
        }.onFailure { AppLog.d(ctx, tag, "备份 ${file.name} 失败", it) }
    }

    fun write(file: File, text: String): Boolean {
        if (file in unreadable) return false
        return try {
            writeAtomicJson(file, text)
            true
        } catch (e: Exception) {
            AppLog.d(ctx, tag, "写入 ${file.name} 失败", e)
            false
        }
    }
}
