package com.zhouyp.justdid.data.migration

import com.google.gson.Gson
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** Orchestrates only migration traffic and private relay data. */
@Singleton
class MigrationRepository @Inject constructor(private val store: MigrationStore) {
    private val transferMutex = Mutex()

    suspend fun <T> serialized(task: suspend () -> T): T = transferMutex.withLock { task() }

    data class PackageEntry(
        val manifest: MigrationManifest,
        val ready: Boolean,
        val exportAcknowledged: Boolean,
        val attempt: Pair<String, String>?
    )

    data class Progress(
        val message: String,
        val completedBytes: Long = 0,
        val totalBytes: Long = 0,
        val completedParts: Int = 0,
        val totalParts: Int = 0
    )

    data class Result(val message: String, val completed: Boolean = false)

    fun packages(): List<PackageEntry> = store.list().map { manifest ->
        PackageEntry(
            manifest,
            store.hasVerifiedArchive(manifest),
            store.hasExportReceipt(manifest),
            store.lastImportAttempt(manifest)
        )
    }.sortedByDescending { it.manifest.snapshotAt }

    fun delete(manifest: MigrationManifest) = store.delete(manifest)

    suspend fun receive(pairing: MigrationPairing, update: (Progress) -> Unit): Result {
        require(pairing.role == MigrationRole.EXPORT)
        val scope = currentCoroutineContext()
        MigrationApi(pairing).use { api ->
            update(Progress("正在读取旧电脑清单"))
            var retry = 0
            val transfer = run {
                while (true) {
                    try {
                        return@run api.getManifest()
                    } catch (error: MigrationHttpException) {
                        if (error.error.code != "EXPORT_NOT_READY" || retry >= 4) throw error
                        delay(750L * ++retry)
                    }
                }
                @Suppress("UNREACHABLE_CODE")
                error("unreachable")
            }
            val manifest = MigrationManifest.parse(transfer.bytes, transfer.sha256)
            checkProtocol(manifest.exportId == pairing.taskId)
            store.save(manifest)
            update(Progress("正在核对本机已保存分卷"))
            val done = store.verifiedParts(manifest) { scope.ensureActive() }
            val missing = manifest.parts.filterNot { it.index in done }
            val needed = missing.sumOf { it.bytes }
            if (missing.isNotEmpty() && store.availableBytes() < needed + (16L shl 20)) {
                throw MigrationFlowException("手机空间不足。请释放空间后重扫旧电脑，已校验分卷会保留。")
            }
            var completedBytes = manifest.archiveBytes - needed
            var completedParts = done.size
            for (part in missing) {
                scope.ensureActive()
                api.downloadPart(part.index, part.bytes, part.sha256) { input ->
                    store.writePart(manifest, part, input) { bytes ->
                        scope.ensureActive()
                        update(Progress("正在收取迁移包", completedBytes + bytes, manifest.archiveBytes, completedParts, manifest.parts.size))
                    }
                }
                completedBytes += part.bytes
                completedParts++
                update(Progress("分卷已保存", completedBytes, manifest.archiveBytes, completedParts, manifest.parts.size))
            }
            update(Progress("正在校验整包", completedBytes, manifest.archiveBytes, completedParts, manifest.parts.size))
            if (!store.verifyArchive(manifest) { scope.ensureActive() }) {
                throw MigrationFlowException("迁移包校验不通过。请重扫旧电脑；如果整包仍不匹配，请在旧电脑重新导出。")
            }
            if (!store.hasExportReceipt(manifest)) {
                update(Progress("迁移包已保存，正在确认旧电脑回执"))
                api.acknowledgeExport(manifest.hash)
                store.markExportReceipt(manifest)
            }
            return Result("迁移包已保存，旧电脑回执已确认。可以发送到新电脑。")
        }
    }

    suspend fun send(
        pairing: MigrationPairing,
        manifest: MigrationManifest,
        update: (Progress) -> Unit
    ): Result {
        require(pairing.role == MigrationRole.IMPORT)
        val scope = currentCoroutineContext()
        update(Progress("发送前正在校验本机迁移包"))
        if (!store.verifyArchive(manifest) { scope.ensureActive() }) {
            throw MigrationFlowException("本机迁移包不完整或校验失败。请重扫旧电脑补齐分卷。")
        }
        MigrationApi(pairing).use { api ->
            val taskId = pairing.taskId
            update(Progress("正在连接新电脑"))
            var status = api.putManifest(manifest.raw, manifest.hash)
            verifyStatus(status, manifest)
            // Persist only after the new desktop has accepted this package identity.
            store.saveImportAttempt(manifest, taskId, status.state)
            if (status.state == "RECEIVING") {
                var rounds = 0
                while (true) {
                    uploadMissing(api, status, manifest, update)
                    update(Progress("已传完，等待新电脑校验"))
                    try {
                        status = api.finish(manifest.hash)
                        break
                    } catch (e: MigrationHttpException) {
                        if (e.error.code != "MISSING_PARTS" || rounds++ >= 1) throw e
                        status = api.status()
                        verifyStatus(status, manifest)
                        if (status.state != "RECEIVING") break
                    }
                }
            }
            var pollDelay = 2_000L
            repeat(12) {
                verifyStatus(status, manifest)
                if (status.state != "VERIFYING") return recordResult(taskId, status, manifest)
                store.saveImportAttempt(manifest, taskId, status.state)
                update(Progress("新电脑正在校验和准备合并预览"))
                delay(pollDelay)
                pollDelay = (pollDelay + 1_000L).coerceAtMost(10_000L)
                status = api.status()
            }
            return recordResult(taskId, status, manifest)
        }
    }

    suspend fun checkReceipt(pairing: MigrationPairing, manifest: MigrationManifest): Result {
        require(pairing.role == MigrationRole.RECEIPT)
        MigrationApi(pairing).use { api ->
            return recordResult(pairing.taskId, api.status(), manifest)
        }
    }

    private suspend fun uploadMissing(
        api: MigrationApi,
        status: MigrationRemoteStatus,
        manifest: MigrationManifest,
        update: (Progress) -> Unit
    ) {
        val indices = status.missingParts
        checkProtocol(indices.distinct().size == indices.size && indices.all { it in manifest.parts.indices })
        val missing = indices.sorted().map { manifest.parts[it] }
        var completeBytes = manifest.archiveBytes - missing.sumOf { it.bytes }
        var completeParts = manifest.parts.size - missing.size
        update(Progress("正在发送到新电脑", completeBytes, manifest.archiveBytes, completeParts, manifest.parts.size))
        missing.forEach { part ->
            currentCoroutineContext().ensureActive()
            val file = store.openPart(manifest, part)
            api.putPart(part.index, file, part.bytes, part.sha256)
            completeBytes += part.bytes
            completeParts++
            update(Progress("正在发送到新电脑", completeBytes, manifest.archiveBytes, completeParts, manifest.parts.size))
        }
    }

    private fun recordResult(taskId: String, status: MigrationRemoteStatus, manifest: MigrationManifest): Result {
        verifyStatus(status, manifest)
        if (status.state == "COMPLETED") {
            val receipt = status.receipt ?: throw MigrationFlowException("新电脑没有返回有效完成回执。迁移包已保留。")
            checkProtocol(receipt.state == "COMPLETED" && receipt.exportId == manifest.exportId && receipt.manifestHash == manifest.hash)
            store.saveImportReceipt(manifest, taskId, Gson().toJson(receipt).toByteArray(Charsets.UTF_8))
            store.saveImportAttempt(manifest, taskId, "COMPLETED")
            return Result("迁移已完成。新电脑回执已保存，可以手动清理本机中转包。", true)
        }
        store.saveImportAttempt(manifest, taskId, status.state)
        return when (status.state) {
            "PREVIEW_READY" -> Result("已传到新电脑。请在新电脑查看预览，点「合并并启用」并重开应用，再扫回执码。")
            "COMMITTING" -> Result("新电脑正在启用数据。重开电脑端后，再扫完成回执码。")
            "VERIFYING" -> Result("分卷已发送，新电脑仍在校验。请在新电脑查看进度，确认并重开后再扫回执码。")
            "FAILED" -> throw MigrationFlowException("新电脑未能完成校验或合并。请到新电脑查看错误，手机上的迁移包已保留。")
            "CANCELLED" -> throw MigrationFlowException("新电脑已取消接收。可以保留迁移包，另开接收任务。")
            "RECEIVING" -> Result("新电脑仍在接收。请重扫接收码补传缺少的分卷。")
            else -> throw MigrationFlowException("新电脑尚未绑定这个迁移包。请扫描正确的接收码。")
        }
    }

    private fun verifyStatus(status: MigrationRemoteStatus, manifest: MigrationManifest) {
        checkProtocol(status.exportId == manifest.exportId && status.manifestHash == manifest.hash)
        // A completed receipt can refer to an earlier receiving task for this same package.
        if (status.state == "RECEIVING") {
            checkProtocol(status.partCount == manifest.parts.size &&
                status.verifiedPartCount + status.missingParts.size == status.partCount)
        }
    }

    private fun checkProtocol(condition: Boolean) {
        if (!condition) throw MigrationFlowException("电脑返回的任务、清单或分卷信息不匹配。请确认二维码，原有数据未改动。")
    }
}

class MigrationFlowException(val userMessage: String) : IOException(userMessage)
