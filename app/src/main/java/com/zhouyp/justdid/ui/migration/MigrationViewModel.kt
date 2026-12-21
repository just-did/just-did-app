package com.zhouyp.justdid.ui.migration

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zhouyp.justdid.data.migration.MigrationFlowException
import com.zhouyp.justdid.data.migration.MigrationHttpException
import com.zhouyp.justdid.data.migration.MigrationManifest
import com.zhouyp.justdid.data.migration.MigrationNetworkException
import com.zhouyp.justdid.data.migration.MigrationPairing
import com.zhouyp.justdid.data.migration.MigrationRepository
import com.zhouyp.justdid.data.migration.MigrationRole
import com.zhouyp.justdid.data.remote.desktopConnectionFailureMessage
import com.zhouyp.justdid.data.remote.withDesktopSwitchAdapterHint
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import java.net.SocketTimeoutException
import javax.inject.Inject
import javax.net.ssl.SSLException

data class MigrationUiState(
    val packages: List<MigrationRepository.PackageEntry> = emptyList(),
    val working: Boolean = false,
    val canPause: Boolean = false,
    val progress: MigrationRepository.Progress? = null,
    val notice: String? = null,
    val error: Boolean = false,
    val confirmingNewTarget: Boolean = false
)

@HiltViewModel
class MigrationViewModel @Inject constructor(
    private val repository: MigrationRepository,
    @ApplicationContext private val context: Context
) : ViewModel() {
    private val mutableState = MutableStateFlow(MigrationUiState())
    val state = mutableState.asStateFlow()
    private var operation: Job? = null
    private var pendingTarget: Pair<MigrationPairing, MigrationManifest>? = null

    init {
        start(canPause = false) { null }
    }

    fun handleScan(code: String, role: MigrationRole, exportId: String?) {
        if (mutableState.value.working) return
        val pairing = try {
            MigrationPairing.parse(code, role)
        } catch (_: Exception) {
            mutableState.update { it.copy(notice = "二维码无效、已过期或用途不符。请从对应电脑重新扫码。", error = true) }
            return
        }
        val entry = mutableState.value.packages.firstOrNull { it.manifest.exportId == exportId }
        if (role != MigrationRole.EXPORT && entry == null) {
            mutableState.update { it.copy(notice = "请先选择手机上已收取的迁移包。", error = true) }
            return
        }
        when (role) {
            MigrationRole.EXPORT -> start { repository.receive(pairing, ::progress) }
            MigrationRole.RECEIPT -> start { repository.checkReceipt(pairing, checkNotNull(entry).manifest) }
            MigrationRole.IMPORT -> {
                val chosen = checkNotNull(entry)
                if (chosen.attempt != null && chosen.attempt.first != pairing.taskId) {
                    pendingTarget = pairing to chosen.manifest
                    mutableState.update { it.copy(confirmingNewTarget = true) }
                } else {
                    send(pairing, chosen.manifest)
                }
            }
        }
    }

    fun confirmNewTarget() {
        val target = pendingTarget
        dismissNewTarget()
        if (target != null) send(target.first, target.second)
    }

    fun dismissNewTarget() {
        pendingTarget = null
        mutableState.update { it.copy(confirmingNewTarget = false) }
    }

    fun pause() {
        if (mutableState.value.canPause) operation?.cancel()
    }

    fun delete(manifest: MigrationManifest) {
        start(canPause = false) {
            repository.delete(manifest)
            MigrationRepository.Result("已删除手机上的这份中转包。两台电脑和手机日记未改动。")
        }
    }

    private fun send(pairing: MigrationPairing, manifest: MigrationManifest) =
        start { repository.send(pairing, manifest, ::progress) }

    private fun progress(progress: MigrationRepository.Progress) {
        mutableState.update { it.copy(progress = progress) }
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private fun start(canPause: Boolean = true, block: suspend () -> MigrationRepository.Result?) {
        if (mutableState.value.working) return
        mutableState.update { it.copy(working = true, canPause = canPause, error = false, notice = null, progress = null) }
        operation = viewModelScope.launch(Dispatchers.IO, start = kotlinx.coroutines.CoroutineStart.ATOMIC) {
            try {
                val result = repository.serialized(block)
                mutableState.update { it.copy(notice = result?.message) }
            } catch (e: CancellationException) {
                mutableState.update { it.copy(notice = "已暂停。已校验分卷仍保留，重新扫码即可继续。") }
                throw e
            } catch (e: Exception) {
                mutableState.update { it.copy(notice = userMessage(e), error = true) }
            } finally {
                val fresh = runCatching { repository.packages() }.getOrNull()
                mutableState.update { it.copy(
                    packages = fresh ?: it.packages,
                    working = false,
                    canPause = false,
                    progress = null
                ) }
            }
        }
    }

    private fun userMessage(error: Exception): String = when (error) {
        is MigrationFlowException -> error.userMessage
        is MigrationHttpException -> when {
            error.statusCode == 401 -> "配对已过期或失效。请重扫对应电脑，已保存的分卷不会清空。"
            error.statusCode == 403 || error.statusCode == 404 -> "二维码的任务已关闭或用途不符。请在对应电脑重新打开迁移页面。"
            error.statusCode == 413 -> "迁移包超过电脑端支持的大小。请在电脑端查看。"
            error.statusCode == 507 -> "电脑可用空间不足，请释放空间后重扫码继续。"
            error.error.code == "MANIFEST_CONFLICT" -> "电脑已绑定另一份清单，或这个包的摘要不匹配。原包已保留。"
            error.error.code == "EXPORT_NOT_READY" -> "旧电脑还在准备迁移包，请准备完后再扫。"
            error.error.code == "PART_HASH_MISMATCH" -> "分卷校验失败。请重扫旧电脑补齐分卷。"
            else -> "电脑端暂时无法继续迁移（HTTP ${error.statusCode}）。请在电脑端查看状态，已保存的分卷会保留。"
        }
        is SSLException -> "无法验证电脑的连接身份。请确认在同一局域网并重新扫描电脑上的二维码。"
        is SocketTimeoutException -> context.withDesktopSwitchAdapterHint("连接超时。请检查手机和对应电脑能否互通；重扫后可继续。")
        is IOException -> if (error is MigrationNetworkException) {
            context.withDesktopSwitchAdapterHint("传输或保存中断。请检查网络和剩余空间，重扫后可继续。")
        } else context.desktopConnectionFailureMessage(error, "传输或保存中断。请检查网络和剩余空间，重扫后可继续。")
        else -> "未能读取迁移包。请确认扫码与包是否匹配，然后重试。"
    }
}
