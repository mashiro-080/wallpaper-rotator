package com.pad8.wallpaper

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

private val lanBusy = AtomicBoolean()

@Composable
internal fun LanSettings() {
    val ctx = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var history by remember { mutableStateOf(emptyList<LanHistory>()) }
    var paired by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var ip by remember { mutableStateOf("") }
    var manual by remember { mutableStateOf(false) }
    var question by remember { mutableStateOf<LanQuestion?>(null) }
    var link by remember { mutableStateOf<LanLink?>(null) }
    val answers = remember { ArrayBlockingQueue<Int>(1) }

    suspend fun reload() {
        val result = withContext(Dispatchers.IO) { LanStore(ctx).history() to lanPin(ctx).exists() }
        history = result.first
        paired = result.second
    }
    LaunchedEffect(Unit) { runCatching { reload() }.onFailure { message = "同步记录读取失败" } }
    fun stop() {
        answers.offer(-1)
        link?.close()
    }
    DisposableEffect(Unit) { onDispose { stop() } }

    fun launchTask(task: ((LanQuestion) -> Boolean) -> String) {
        if (!lanBusy.compareAndSet(false,true)) return
        answers.clear()
        busy = true
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                message = withContext(Dispatchers.IO) {
                    task { q ->
                        question = q
                        when (answers.poll(280,TimeUnit.SECONDS)) {
                            1 -> true
                            0 -> false
                            else -> error("操作取消或确认超时")
                        }
                    }
                }
            } catch (e: Exception) {
                message = when (e) {
                    is javax.net.ssl.SSLException -> "设备身份验证失败，请确认连接的是已配对设备"
                    is java.net.SocketTimeoutException -> "连接超时，请检查双方网络后重试"
                    is java.io.EOFException, is java.net.SocketException -> "连接已关闭。若在提交时中断，请再次同步核对"
                    is IllegalStateException, is IllegalArgumentException -> e.message ?: "操作未完成，请重试"
                    else -> "同步未完成，请检查连接、数据与存储空间"
                }
            } finally {
                question = null
                link?.close()
                link = null
                busy = false
                lanBusy.set(false)
                runCatching { reload() }
            }
        }
    }
    fun connect(client: Boolean) {
        val address = if (manual) ip.trim() else ""
        message = "准备连接…"
        launchTask { ask ->
            val channel = LanLink()
            link = channel
            channel.use {
                val ips = lanAddresses()
                check(ips.isNotEmpty()) { "请连接同一 Wi-Fi，或开启个人热点" }
                message = if (!client) "等待连接 · ${ips.joinToString(" / ")}\n请在另一台设备点搜索设备"
                    else if (address.isBlank()) "正在搜索局域网设备…" else "正在连接 $address…"
                val wire = channel.open(client,address,lanPin(ctx).readAtomic(""))
                LanSync(ctx,wire,{ message = it },ask).run()
            }
        }
    }
    SectionCard("局域网同步") {
        Text("两台设备连接同一 Wi-Fi，或平板连接手机热点。同步待办、图文备忘、日历和记账。",style=MaterialTheme.typography.bodySmall)
        Text(if (paired) "已配对 · 仅手动同步" else "首次连接需核对配对码",color=MaterialTheme.colorScheme.primary)
        if (message.isNotBlank()) Text(message,style=MaterialTheme.typography.bodyMedium)
        if (busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            if (link != null && question == null && !message.startsWith("正在提交"))
                TextButton(onClick={ stop() }) { Text("取消连接") }
        } else {
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick={ connect(false) },modifier=Modifier.weight(1f)) { Text("等待连接") }
                Button(onClick={ connect(true) },modifier=Modifier.weight(1f)) {
                    Text(if (manual) "连接同步" else "搜索设备")
                }
            }
            Row {
                TextButton(onClick={ manual = !manual }) { Text(if (manual) "改用自动搜索" else "手动输入地址") }
                if (paired) TextButton(onClick={
                    launchTask { ask ->
                        ask(LanQuestion("解除配对","保留数据和备份，下次连接重新核对配对码。","解除"))
                        check(lanPin(ctx).delete())
                        "已解除配对"
                    }
                }) { Text("解除配对") }
            }
            if (manual) OutlinedTextField(value=ip,onValueChange={ ip=it.take(15) },
                label={ Text("对方显示的 IPv4 地址") },singleLine=true,modifier=Modifier.fillMaxWidth(),
                keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Decimal))
            HorizontalDivider()
            Text("同步前备份 · ${history.size}/3 份 · %.2f / 100 MB".format((history.firstOrNull()?.bytes ?: 0)/1048576.0),
                style=MaterialTheme.typography.bodySmall)
            history.forEach {
                Text(DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(Date(it.time)) +
                    "  ·  ${it.count} 条变更",style=MaterialTheme.typography.bodySmall)
            }
            if (history.isNotEmpty()) Row {
                TextButton(onClick={
                    launchTask { ask ->
                        ask(LanQuestion("撤销最近一次同步","仅撤销本机最近接收的 ${history.first().count} 条变更。恢复后可再次同步到对方。","恢复"))
                        LanStore(ctx).undo()
                        "已恢复到上次同步前"
                    }
                }) { Text("恢复上一次") }
                TextButton(onClick={
                    launchTask { ask ->
                        ask(LanQuestion("清理同步备份","仅删除本机的同步恢复记录，不影响当前数据和手动导出的文件。","清理"))
                        LanStore(ctx).clearHistory()
                        "已清理同步备份"
                    }
                }) { Text("清理备份") }
            }
        }
    }
    question?.let { q ->
        fun respond(n: Int) { question = null; answers.offer(n) }
        AlertDialog(onDismissRequest={ respond(-1) },title={ Text(q.title) },
            text={ Text(q.message,Modifier.verticalScroll(rememberScrollState())) },
            confirmButton={ TextButton(onClick={ respond(1) }) { Text(q.yes) } },
            dismissButton={
                Row {
                    TextButton(onClick={ respond(-1) }) { Text("取消") }
                    q.other?.let { TextButton(onClick={ respond(0) }) { Text(it) } }
                }
            })
    }
}
