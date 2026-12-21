package com.zhouyp.justdid.data.migration

import com.google.gson.JsonObject
import com.zhouyp.justdid.data.remote.isDesktopConnectionFailure
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.Proxy
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.time.Instant
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink

data class RawMigrationManifest(val bytes: ByteArray, val sha256: String)

data class MigrationRemoteError(val code: String, val message: String, val retryable: Boolean)

class MigrationHttpException(
    val statusCode: Int,
    val error: MigrationRemoteError,
    val missingParts: List<Int> = emptyList(),
) : IOException(error.message)

internal class MigrationNetworkException(message: String) : IOException(message)

data class MigrationReceiptCounts(
    val existing: Long,
    val added: Long,
    val total: Long,
    val affectedDays: Int? = null,
    val overlappingBatches: Int? = null,
)

data class MigrationReceipt(
    val importId: String,
    val exportId: String,
    val manifestHash: String,
    val completedAt: String,
    val state: String,
    val counts: MigrationReceiptCounts? = null,
    val partCount: Int? = null,
)

data class MigrationRemoteStatus(
    val importId: String,
    val exportId: String?,
    val manifestHash: String?,
    val state: String,
    val partCount: Int,
    val verifiedPartCount: Int,
    val missingParts: List<Int>,
    val receipt: MigrationReceipt? = null,
    val error: MigrationRemoteError? = null,
)

private const val MAX_PART = 8L * 1024 * 1024
private const val MAX_PART_COUNT = 256
private const val MAX_JSON = 128 * 1024
private val JSON = "application/json".toMediaType()
private val OCTET = "application/octet-stream".toMediaType()
private val states = setOf(
    "WAIT_MANIFEST", "RECEIVING", "VERIFYING", "PREVIEW_READY",
    "COMMITTING", "COMPLETED", "FAILED", "CANCELLED",
)
private val safeErrorCode = Regex("[A-Z0-9_]{1,64}")

/** Connection credentials, certificate and pool are confined to a single scanned task. */
class MigrationApi(private val pairing: MigrationPairing) : AutoCloseable {
    private val closed = AtomicBoolean(false)
    private val trust = MigrationLeafTrust(pairing.tlsFingerprintSha256)
    private val tls = SSLContext.getInstance("TLS").apply {
        init(null, arrayOf<TrustManager>(trust), null)
    }
    private val client = OkHttpClient.Builder()
        .sslSocketFactory(tls.socketFactory, trust)
        .hostnameVerifier { host, session ->
            if (host != pairing.baseUrl.host || session.peerPort != pairing.baseUrl.port) {
                false
            } else {
                try {
                    val leaf = session.peerCertificates.firstOrNull() as? X509Certificate
                    leaf != null && trust.matches(leaf)
                } catch (_: SSLPeerUnverifiedException) {
                    false
                }
            }
        }
        .protocols(listOf(Protocol.HTTP_1_1))
        .proxy(Proxy.NO_PROXY)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .callTimeout(125, TimeUnit.SECONDS)
        .build()

    suspend fun getManifest(): RawMigrationManifest = execute(
        request(MigrationRole.EXPORT, "GET", "exports", "manifest"), 200,
    ) { response ->
        val sha = oneHeader(response, "X-Manifest-Sha256")
        protocol(migrationIsHash(sha))
        val bytes = readBounded(response, MAX_JSON)
        protocol(MessageDigest.isEqual(sha.hexBytes(), MessageDigest.getInstance("SHA-256").digest(bytes)))
        RawMigrationManifest(bytes, sha)
    }

    /** The stream and its response belong to this call; consume it entirely in [receive]. */
    suspend fun <T> downloadPart(
        index: Int,
        expectedBytes: Long,
        expectedSha256: String,
        receive: (InputStream) -> T,
    ): T {
        requirePart(index, expectedBytes, expectedSha256)
        return execute(request(MigrationRole.EXPORT, "GET", "exports", "parts", index.toString()), 200) {
            protocol(oneHeader(it, "Content-Length") == expectedBytes.toString())
            protocol(oneHeader(it, "X-Part-Sha256") == expectedSha256)
            val body = it.body ?: throw IOException("分卷响应为空")
            protocol(body.contentLength() == expectedBytes && body.contentType() == OCTET)
            body.byteStream().use(receive)
        }
    }

    suspend fun acknowledgeExport(manifestHash: String) {
        execute(request(MigrationRole.EXPORT, "POST", "exports", "receipt", body = hashBody(manifestHash)), 200) {
            parse(it) { obj ->
                require(migrationUuid(obj.migrationString("exportId")) == pairing.taskId)
                require(obj.migrationString("manifestHash") == manifestHash)
                require(obj.migrationString("state") == "EXPORT_DELIVERED")
                Instant.parse(obj.migrationString("receivedAt"))
            }
        }
    }

    suspend fun putManifest(raw: ByteArray, manifestHash: String): MigrationRemoteStatus {
        require(raw.isNotEmpty() && raw.size <= MAX_JSON && migrationIsHash(manifestHash))
        protocol(MessageDigest.isEqual(manifestHash.hexBytes(), MessageDigest.getInstance("SHA-256").digest(raw)))
        return execute(request(
            MigrationRole.IMPORT, "PUT", "imports", "manifest", body = raw.toRequestBody(JSON),
            hashHeader = "X-Manifest-Sha256" to manifestHash,
        ), 200, 201, receiver = ::parseStatus)
    }

    suspend fun status(): MigrationRemoteStatus {
        require(pairing.role == MigrationRole.IMPORT || pairing.role == MigrationRole.RECEIPT)
        return execute(request(pairing.role, "GET", "imports", "status"), 200, receiver = ::parseStatus)
    }

    suspend fun putPart(index: Int, file: File, bytes: Long, sha256: String) {
        requirePart(index, bytes, sha256)
        protocol(file.isFile && file.length() == bytes)
        val partBody = object : RequestBody() {
            override fun contentType() = OCTET
            override fun contentLength() = bytes
            override fun isOneShot() = true
            override fun writeTo(sink: BufferedSink) {
                val buffer = ByteArray(64 * 1024)
                file.inputStream().use { input ->
                    var remaining = bytes
                    while (remaining > 0L) {
                        val n = input.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
                        if (n <= 0) throw IOException("本地分卷长度不符")
                        sink.write(buffer, 0, n)
                        remaining -= n
                    }
                    if (input.read() != -1) throw IOException("本地分卷长度不符")
                }
            }
        }
        execute(request(
            MigrationRole.IMPORT, "PUT", "imports", "parts", index.toString(), body = partBody,
            hashHeader = "X-Part-Sha256" to sha256,
        ), 200, 201) {
            parse(it) { obj ->
                require(obj.migrationInteger("index") == index)
                require(obj.migrationInteger("bytes").toLong() == bytes)
                require(obj.migrationString("state") == "VERIFIED")
            }
        }
    }

    suspend fun finish(manifestHash: String): MigrationRemoteStatus = execute(
        request(MigrationRole.IMPORT, "POST", "imports", "finish", body = hashBody(manifestHash)),
        200, 202, receiver = ::parseStatus,
    )

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            client.dispatcher.cancelAll()
            client.connectionPool.evictAll()
            client.dispatcher.executorService.shutdown()
        }
    }

    private fun request(
        role: MigrationRole,
        method: String,
        collection: String,
        vararg endpoint: String,
        body: RequestBody? = null,
        hashHeader: Pair<String, String>? = null,
    ): Request {
        require(pairing.role == role)
        val url = pairing.baseUrl.newBuilder()
            .addPathSegments("migration/v1")
            .addPathSegment(collection)
            .addPathSegment(pairing.taskId)
            .apply { endpoint.forEach { addPathSegment(it) } }
            .build()
        return Request.Builder().url(url)
            .header("Authorization", "Bearer " + pairing.token)
            .header("Connection", "close")
            .header("Accept-Encoding", "identity")
            .apply { if (hashHeader != null) header(hashHeader.first, hashHeader.second) }
            .method(method, body)
            .build()
    }

    private suspend fun <T> execute(
        request: Request,
        vararg accepted: Int,
        receiver: (Response) -> T,
    ): T = suspendCancellableCoroutine { continuation ->
        if (closed.get()) {
            continuation.resumeWithException(IOException("配对已关闭，请重新扫码"))
            return@suspendCancellableCoroutine
        }
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                // 只传递安全的提示分类，不把原始连接异常交给界面。
                if (continuation.isActive) continuation.resumeWithException(
                    if (e is javax.net.ssl.SSLException) javax.net.ssl.SSLException("电脑身份验证失败，请重新扫码")
                    else if (e.isDesktopConnectionFailure()) MigrationNetworkException("连接电脑失败，请检查网络后重试")
                    else IOException("连接电脑失败，请检查网络后重试"),
                )
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    val result = response.use {
                        if (!continuation.isActive) return
                        protocol(it.request.url == request.url && it.protocol == Protocol.HTTP_1_1)
                        protocol(it.header("Content-Encoding")?.equals("identity", ignoreCase = true) != false)
                        if (it.code !in accepted) throw parseError(it)
                        receiver(it)
                    }
                    if (continuation.isActive) continuation.resume(result)
                } catch (e: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }
            }
        })
    }

    private fun parseStatus(response: Response): MigrationRemoteStatus = parse(response) { obj ->
        val id = migrationUuid(obj.migrationString("importId"))
        val state = obj.migrationString("state")
        require(state in states)
        val export = obj.migrationOptionalString("exportId")?.let(::migrationUuid)
        val hash = obj.migrationOptionalString("manifestHash")
        require(hash == null || migrationIsHash(hash))
        require((export == null) == (hash == null))
        val partCount = obj.migrationInteger("partCount")
        val verified = obj.migrationInteger("verifiedPartCount")
        require(partCount in 0..MAX_PART_COUNT && verified in 0..partCount)
        val missing = parseMissing(obj, partCount)
        val receipt = obj.get("receipt")?.takeUnless { it.isJsonNull }?.asJsonObject?.let(::parseReceipt)
        if (state == "COMPLETED") {
            require(receipt != null && receipt.exportId == export && receipt.manifestHash == hash)
        }
        require(migrationImportStatusTaskMatches(pairing.taskId, pairing.role, id, state, receipt?.importId))
        val error = obj.get("error")?.takeUnless { it.isJsonNull }?.asJsonObject?.let(::remoteError)
        MigrationRemoteStatus(id, export, hash, state, partCount, verified, missing, receipt, error)
    }

    private fun parseReceipt(obj: JsonObject): MigrationReceipt {
        val completedAt = obj.migrationString("completedAt")
        Instant.parse(completedAt)
        val state = obj.migrationString("state")
        val hash = obj.migrationString("manifestHash")
        require(state == "COMPLETED" && migrationIsHash(hash))
        val counts = obj.get("counts")?.takeUnless { it.isJsonNull }?.asJsonObject?.let {
            MigrationReceiptCounts(
                it.migrationNonnegativeLong("existing"),
                it.migrationNonnegativeLong("added"),
                it.migrationNonnegativeLong("total"),
                if (it.has("affectedDays")) it.migrationInteger("affectedDays") else null,
                if (it.has("overlappingBatches")) it.migrationInteger("overlappingBatches") else null,
            )
        }
        val partCount = if (obj.has("partCount")) obj.migrationInteger("partCount").also {
            require(it in 1..MAX_PART_COUNT)
        } else null
        return MigrationReceipt(
            migrationUuid(obj.migrationString("importId")), migrationUuid(obj.migrationString("exportId")),
            hash, completedAt, state, counts, partCount,
        )
    }

    private fun parseError(response: Response): MigrationHttpException {
        try {
            return parse(response) { obj ->
                MigrationHttpException(response.code, remoteError(obj), parseMissing(obj, MAX_PART_COUNT))
            }
        } catch (_: IOException) {
            val code = when (response.code) {
                401 -> "PAIRING_EXPIRED"
                403 -> "ROLE_MISMATCH"
                507 -> "INSUFFICIENT_STORAGE"
                else -> "HTTP_" + response.code
            }
            return MigrationHttpException(response.code, MigrationRemoteError(
                code, errorMessage(code), response.code in setOf(500, 503, 507),
            ))
        }
    }

    private fun remoteError(obj: JsonObject): MigrationRemoteError {
        val code = obj.migrationString("code")
        require(safeErrorCode.matches(code))
        val retryable = obj.get("retryable")?.takeIf {
            it.isJsonPrimitive && it.asJsonPrimitive.isBoolean
        }?.asBoolean ?: false
        return MigrationRemoteError(code, errorMessage(code), retryable)
    }

    private fun parseMissing(obj: JsonObject, partCount: Int): List<Int> {
        val array = obj.getAsJsonArray("missingParts") ?: return emptyList()
        require(array.size() <= partCount)
        return array.map { value ->
            require(value.isJsonPrimitive && value.asJsonPrimitive.isNumber)
            val text = value.asString
            val index = text.toInt()
            require(text == index.toString() && index in 0 until partCount)
            index
        }.also { require(it.toSet().size == it.size) }
    }

    private fun <T> parse(response: Response, decode: (JsonObject) -> T): T {
        val bytes = readBounded(response, MAX_JSON)
        return try {
            val raw = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
            decode(migrationJson(raw))
        } catch (_: Exception) {
            throw IOException("电脑返回的迁移数据格式不兼容")
        }
    }

    private fun readBounded(response: Response, limit: Int): ByteArray {
        val body = response.body ?: throw IOException("电脑返回空响应")
        protocol(body.contentLength() <= limit)
        return body.byteStream().use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n == -1) break
                protocol(out.size() + n <= limit)
                out.write(buffer, 0, n)
            }
            out.toByteArray()
        }
    }

    private fun oneHeader(response: Response, name: String): String =
        response.headers.values(name).singleOrNull() ?: throw IOException("电脑返回的迁移响应头无效")

    private fun hashBody(hash: String): RequestBody {
        require(migrationIsHash(hash))
        return ("{\"manifestHash\":\"" + hash + "\"}").toRequestBody(JSON)
    }
}

internal class MigrationLeafTrust(fingerprint: String) : X509TrustManager {
    private val expected = fingerprint.hexBytes()

    override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) {
        val leaf = chain.firstOrNull() ?: throw CertificateException("缺少迁移证书")
        if (!matches(leaf)) throw CertificateException("迁移证书不匹配或已失效")
    }

    fun matches(leaf: X509Certificate): Boolean = try {
        leaf.checkValidity()
        MessageDigest.isEqual(expected, MessageDigest.getInstance("SHA-256").digest(leaf.encoded))
    } catch (_: CertificateException) {
        false
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) {
        throw CertificateException("迁移客户端不接受其他证书")
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}

private fun String.hexBytes(): ByteArray {
    require(migrationIsHash(this))
    return ByteArray(length / 2) { substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}

private fun requirePart(index: Int, bytes: Long, sha256: String) {
    require(index in 0 until MAX_PART_COUNT && bytes in 1..MAX_PART && migrationIsHash(sha256))
}

private fun protocol(condition: Boolean) {
    if (!condition) throw IOException("电脑返回的迁移数据不符合协议")
}

private fun JsonObject.migrationNonnegativeLong(key: String): Long {
    val item = requireNotNull(get(key))
    require(item.isJsonPrimitive && item.asJsonPrimitive.isNumber)
    val text = item.asString
    val value = text.toLong()
    require(value >= 0L && text == value.toString())
    return value
}

private fun errorMessage(code: String): String = when (code) {
    "PAIRING_EXPIRED" -> "配对已失效，请在电脑上重新扫码"
    "ROLE_MISMATCH" -> "二维码与当前任务不匹配"
    "TASK_NOT_FOUND" -> "电脑上的迁移任务已不存在"
    "PART_NOT_FOUND" -> "电脑上找不到这个分卷"
    "EXPORT_NOT_READY" -> "旧电脑还在准备迁移包"
    "MISSING_PARTS" -> "新电脑仍缺少部分分卷"
    "MANIFEST_CONFLICT" -> "新电脑已绑定其他迁移包或清单不一致"
    "PART_HASH_MISMATCH" -> "分卷校验失败，请检查后重试"
    "INSUFFICIENT_STORAGE" -> "电脑磁盘空间不足"
    "PACKAGE_TOO_LARGE" -> "迁移包超出体积限制"
    "TEMPORARILY_UNAVAILABLE" -> "电脑暂时无法处理，请稍后重试"
    else -> "电脑暂时无法完成迁移请求"
}

internal fun migrationImportStatusTaskMatches(
    expectedId: String,
    role: MigrationRole,
    actualId: String,
    state: String,
    receiptId: String?,
): Boolean = expectedId == actualId ||
    (role == MigrationRole.IMPORT && state == "COMPLETED" && actualId == receiptId)
