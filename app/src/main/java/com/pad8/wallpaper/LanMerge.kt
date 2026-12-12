package com.pad8.wallpaper

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

internal typealias Records = Map<String, String>
internal typealias Versions = Map<String, Stamp>
internal fun JSONObject.fields() = keys().asSequence().toList()
internal fun JSONArray.objects() = List(length()) { getJSONObject(it) }
private const val HEX = "0123456789abcdef"
private val sha256 = ThreadLocal.withInitial { MessageDigest.getInstance("SHA-256") }
private fun ByteArray.hex() = buildString(size * 2) {
    for (byte in this@hex) {
        val n = byte.toInt() and 255
        append(HEX[n ushr 4])
        append(HEX[n and 15])
    }
}
internal fun String.digest() = sha256.get()!!.digest(toByteArray()).hex()
internal fun File.digest(): String {
    val md = MessageDigest.getInstance("SHA-256")
    inputStream().buffered().use { input ->
        val buf = ByteArray(65536)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            md.update(buf, 0, n)
        }
    }
    return md.digest().hex()
}

internal data class Stamp(val hash: String, val vector: Map<String, Long>) {
    fun covers(other: Stamp) = other.vector.all { (k, v) -> (vector[k] ?: 0) >= v }
    fun join(other: Stamp) = copy(vector = (vector.keys + other.vector.keys).associateWith {
        maxOf(vector[it] ?: 0, other.vector[it] ?: 0)
    })
    fun edited(owner: String, digest: String) = Stamp(digest,
        vector + (owner to Math.addExact(vector[owner] ?: 0L, 1L)))
}

internal fun Versions.encodeIndex() = JSONObject().also { out ->
    forEach { (key, stamp) -> out.put(key, JSONArray().put(stamp.hash).put(JSONObject(stamp.vector))) }
}.toString()

internal fun decodeIndex(text: String): Versions {
    val obj = JSONObject(text)
    val digestPattern = Regex("[a-f0-9]{64}")
    return obj.fields().associateWith { key ->
        val item = obj.getJSONArray(key)
        val hash = item.getString(0)
        val clock = item.getJSONObject(1)
        require(hash.isEmpty() || hash.matches(digestPattern))
        require(clock.length() in 1..64)
        Stamp(hash, clock.fields().associateWith { clock.getLong(it).also { n -> require(n > 0) } })
    }
}

// 每次握手前持久化本机的独立分量。空摘要是删除标记，空白新设备没有删除权。
internal fun scanChanges(old: Versions, data: Records, owner: String): Versions =
    (data.keys + old.keys).associateWith { key ->
        val hash = data[key]?.digest().orEmpty()
        val prev = old[key] ?: Stamp("", emptyMap())
        if (prev.hash == hash) prev else prev.edited(owner, hash)
    }

internal data class LanPlan(val index: Versions, val conflicts: Set<String>) {
    fun changes(from: Versions) = index.keys.filter { index.getValue(it).hash != from[it]?.hash.orEmpty() }
    fun counts(from: Versions): String {
        val keys = changes(from)
        val added = keys.count { from[it]?.hash.isNullOrEmpty() }
        val removed = keys.count { index.getValue(it).hash.isEmpty() }
        return "新增 $added  ·  修改 ${keys.size - added - removed}  ·  删除 $removed"
    }
}

// 左侧固定为发起端。并发分支必须明确选择，不能用设备时间猜测先后。
internal fun mergeIndex(left: Versions, right: Versions, choices: Map<String, Boolean> = emptyMap()): LanPlan {
    val conflicts = linkedSetOf<String>()
    val index = (left.keys + right.keys).sorted().associateWith { key ->
        val a = left[key]
        val b = right[key]
        when {
            a == null -> requireNotNull(b)
            b == null -> a
            a.hash == b.hash -> a.join(b)
            a.covers(b) && !b.covers(a) -> a
            b.covers(a) && !a.covers(b) -> b
            else -> {
                if (key !in choices) conflicts.add(key)
                val chosen = if (choices[key] != false) a else b
                chosen.join(if (chosen === a) b else a)
            }
        }
    }
    return LanPlan(index, conflicts)
}

internal fun applyRows(original: Records, changed: Map<String, String?>): Records =
    original.toMutableMap().apply { changed.forEach { (k,v) -> if (v == null) remove(k) else put(k,v) } }

internal fun describeRow(key: String, value: String?): String {
    if (value == null) return "已删除"
    val o = JSONObject(value)
    return when (key.substringBefore(':')) {
        "bill" -> "${o.optString("categoryName")}  ${o.optLong("amountCents") / 100.0} 元  ${o.optString("merchant")} ${o.optString("remark")}"
        "check" -> "已勾选"
        "memo" -> o.optString("title") + "\n" + o.optString("content")
        "todo" -> (if (o.optBoolean("done")) "已完成 " else "待办 ") + o.optString("title")
        "event" -> "${java.time.LocalDate.ofEpochDay(o.getLong("date"))}  ${o.optString("title")}"
        else -> o.optString("name", value)
    }.take(500)
}
