package com.pad8.wallpaper

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.*
import java.net.*
import java.security.*
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import javax.net.ssl.*

private const val PORT = 38769
private const val KEY = "violet-lan-v1"
private fun InetAddress.localV4() = this is Inet4Address && isSiteLocalAddress
private fun lanInterfaces() = NetworkInterface.getNetworkInterfaces().toList()
    .filter { it.isUp && !it.isLoopback && !it.isPointToPoint }
    .flatMap { it.interfaceAddresses }.filter { it.address.localV4() }

internal fun lanAddresses() = lanInterfaces().mapNotNull { it.address.hostAddress }.distinct()

// 设备私钥不导出。握手仅证明持有密钥，首次配对仍须两端人工核对证书组合指纹。
private fun lanTls(pin: String): SSLContext {
    val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    if (!ks.containsAlias(KEY)) {
        val keys = KeyPairGenerator.getInstance("EC","AndroidKeyStore")
        keys.initialize(KeyGenParameterSpec.Builder(KEY,KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_NONE,KeyProperties.DIGEST_SHA256,KeyProperties.DIGEST_SHA384,KeyProperties.DIGEST_SHA512)
            .build())
        keys.generateKeyPair()
    }
    val local = ks.getCertificate(KEY) as X509Certificate
    val key = ks.getKey(KEY,null) as PrivateKey
    val manager = object : X509ExtendedKeyManager() {
        override fun getPrivateKey(alias: String?) = key
        override fun getCertificateChain(alias: String?) = arrayOf(local)
        override fun getClientAliases(t: String?, i: Array<out Principal>?) = arrayOf(KEY)
        override fun getServerAliases(t: String?, i: Array<out Principal>?) = arrayOf(KEY)
        override fun chooseServerAlias(t: String?, i: Array<out Principal>?, s: Socket?) = KEY.takeIf { t == "EC" }
        override fun chooseClientAlias(t: Array<out String>?, i: Array<out Principal>?, s: Socket?) = KEY
        override fun chooseEngineServerAlias(t: String?, i: Array<out Principal>?, e: SSLEngine?) = chooseServerAlias(t,i,null)
        override fun chooseEngineClientAlias(t: Array<out String>?, i: Array<out Principal>?, e: SSLEngine?) = KEY
    }
    val trust = object : X509TrustManager {
        override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
        override fun checkClientTrusted(chain: Array<X509Certificate>, auth: String) = verifyPeer(chain)
        override fun checkServerTrusted(chain: Array<X509Certificate>, auth: String) = verifyPeer(chain)
        private fun verifyPeer(chain: Array<X509Certificate>) {
            val cert = chain.single()
            cert.verify(cert.publicKey)
            if (cert.publicKey == local.publicKey || (pin.isNotEmpty() && pin != cert.fingerprint()))
                throw java.security.cert.CertificateException("设备身份不匹配")
        }
    }
    return SSLContext.getInstance("TLS").apply { init(arrayOf(manager),arrayOf(trust),SecureRandom()) }
}
private fun java.security.cert.Certificate.fingerprint() =
    android.util.Base64.encodeToString(publicKey.encoded,android.util.Base64.NO_WRAP).digest()

internal class LanLink : Closeable {
    @Volatile private var closed = false
    @Volatile private var server: ServerSocket? = null
    @Volatile private var tcp: Socket? = null
    @Volatile private var udp: DatagramSocket? = null
    override fun close() {
        closed = true
        runCatching { udp?.close() }
        runCatching { server?.close() }
        runCatching { tcp?.close() }
    }

    private fun discover(): InetAddress {
        DatagramSocket().use { socket ->
            udp = socket
            socket.broadcast = true
            socket.soTimeout = 1100
            val addresses = lanInterfaces().mapNotNull { it.broadcast }.distinct() + InetAddress.getByName("255.255.255.255")
            val bytes = KEY.toByteArray()
            repeat(4) {
                check(!closed)
                addresses.forEach { runCatching { socket.send(DatagramPacket(bytes,bytes.size,it,PORT)) } }
                val response = DatagramPacket(ByteArray(64),64)
                try {
                    socket.receive(response)
                    if (response.address.localV4() && String(response.data,0,response.length) == "$KEY-ok") return response.address
                } catch (_: SocketTimeoutException) { }
            }
        }
        error("未发现设备，请在另一端点等待连接，或输入对方显示的局域网地址")
    }

    private fun accept(): Socket {
        ServerSocket().use { listener ->
            server = listener
            listener.reuseAddress = true
            listener.bind(InetSocketAddress(PORT))
            listener.soTimeout = 120000
            val responder = runCatching { DatagramSocket(PORT) }.getOrNull()
            udp = responder
            if (responder != null) kotlin.concurrent.thread(isDaemon = true, name = "lan-discovery") {
                val response = "$KEY-ok".toByteArray()
                runCatching {
                    while (!responder.isClosed) {
                        val q = DatagramPacket(ByteArray(64),64)
                        responder.receive(q)
                        if (q.address.localV4() && String(q.data,0,q.length) == KEY)
                            responder.send(DatagramPacket(response,response.size,q.address,q.port))
                    }
                }
            }
            try {
                check(!closed)
                return listener.accept()
            } finally { responder?.close() }
        }
    }

    fun open(client: Boolean, address: String, pin: String): LanWire {
        val context = lanTls(pin)
        val raw = if (client) {
            val ip = if (address.isBlank()) discover() else {
                require(address.matches(Regex("[0-9]{1,3}([.][0-9]{1,3}){3}"))) { "请输入 IPv4 地址" }
                InetAddress.getByName(address)
            }
            require(ip.localV4()) { "仅允许局域网地址" }
            Socket().apply {
                tcp = this
                check(!closed)
                connect(InetSocketAddress(ip,PORT),8000)
            }
        } else accept()
        tcp = raw
        check(!closed && raw.inetAddress.localV4())
        raw.soTimeout = 15000
        val tls = context.socketFactory.createSocket(raw,raw.inetAddress.hostAddress,raw.port,true) as SSLSocket
        tls.useClientMode = client
        if (!client) tls.needClientAuth = true
        tls.enabledProtocols = arrayOf("TLSv1.2")
        tls.enabledCipherSuites = arrayOf("TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256")
        tls.startHandshake()
        tls.soTimeout = 300000
        val peer = tls.session.peerCertificates.first().fingerprint()
        val own = tls.session.localCertificates!!.first().fingerprint()
        check(pin.isEmpty() || peer == pin)
        val code = listOf(peer,own).sorted().joinToString("|").digest().take(12).uppercase().chunked(4).joinToString(" ")
        return LanWire(client,peer,code,tls.inputStream,tls.outputStream)
    }
}

internal class LanWire(val client: Boolean, val peer: String, val code: String, input: InputStream, output: OutputStream) {
    private val reader = DataInputStream(input.buffered())
    private val writer = DataOutputStream(output.buffered())
    fun send(s: String) {
        val bytes = s.toByteArray()
        check(bytes.size <= 16*1024*1024) { "单批数据超过 16 MB，请分批整理" }
        writer.writeInt(bytes.size)
        writer.write(bytes)
        writer.flush()
    }
    fun receive(): String {
        val n = reader.readInt()
        require(n in 0..16*1024*1024)
        return String(ByteArray(n).also { reader.readFully(it) },Charsets.UTF_8)
    }
    fun exchange(s: String): String {
        if (client) send(s)
        val answer = receive()
        if (!client) send(s)
        return answer
    }
    fun barrier(step: String) = check(exchange(step) == step) { "两端同步阶段不一致，请重试" }

    fun photos(request: Set<String>, available: Map<String,File>, stage: File) {
        val names = exchange(request.joinToString(",")).split(',').filter { it.isNotEmpty() }.toSet()
        fun transmit() {
            for (name in names) {
                val file = available.getValue(name)
                writer.writeLong(file.length())
                file.inputStream().use { it.copyTo(writer) }
            }
            writer.flush()
        }
        fun download() {
            val buf = ByteArray(65536)
            for (hash in request) {
                require(hash.matches(Regex("[0-9a-f]{64}")))
                var n = reader.readLong()
                check(n in 1..(stage.usableSpace - 4194304)) { "图片大小异常或存储空间不足" }
                val file = File(stage,hash)
                file.outputStream().use { out ->
                    while (n > 0) {
                        val size = minOf(n,buf.size.toLong()).toInt()
                        reader.readFully(buf,0,size)
                        out.write(buf,0,size)
                        n -= size
                    }
                    out.fd.sync()
                }
                check(file.digest() == hash) { "图片校验失败" }
            }
        }
        if (client) { transmit(); download() } else { download(); transmit() }
    }
}
