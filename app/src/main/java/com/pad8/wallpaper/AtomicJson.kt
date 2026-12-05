package com.pad8.wallpaper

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
