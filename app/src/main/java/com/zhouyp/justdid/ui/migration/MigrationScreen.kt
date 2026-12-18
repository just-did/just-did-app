package com.zhouyp.justdid.ui.migration

import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.zhouyp.justdid.data.migration.MigrationRepository
import com.zhouyp.justdid.data.migration.MigrationRole
import com.zhouyp.justdid.ui.qrcode.CustomScannerActivity
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private data class ScanTarget(val role: MigrationRole, val exportId: String? = null)

@Composable
fun MigrationScreen(onBack: () -> Unit, viewModel: MigrationViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsState()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val activity = LocalContext.current as? Activity
    // Persist only scanner intent across rotation, never the scanned QR or token.
    var pendingRole by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingExportId by rememberSaveable { mutableStateOf<String?>(null) }
    val target = pendingRole?.let { ScanTarget(MigrationRole.valueOf(it), pendingExportId) }
    var confirmDelete by remember { mutableStateOf<MigrationRepository.PackageEntry?>(null) }

    val scanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        val pending = target
        pendingRole = null
        pendingExportId = null
        val contents = result.contents
        if (pending != null && !contents.isNullOrBlank()) {
            viewModel.handleScan(contents, pending.role, pending.exportId)
        }
    }

    fun scan(role: MigrationRole, exportId: String? = null) {
        pendingRole = role.name
        pendingExportId = exportId
        val prompt = when (role) {
            MigrationRole.EXPORT -> "扫描旧电脑的导出迁移码"
            MigrationRole.IMPORT -> "扫描新电脑的接收迁移码"
            MigrationRole.RECEIPT -> "扫描新电脑的完成回执码"
        }
        scanner.launch(ScanOptions().apply {
            setCaptureActivity(CustomScannerActivity::class.java)
            setDesiredBarcodeFormats(ScanOptions.QR_CODE)
            setPrompt(prompt)
            setBeepEnabled(false)
            setOrientationLocked(true)
        })
    }

    DisposableEffect(lifecycle, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                viewModel.pause()
                viewModel.dismissNewTarget()
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            viewModel.pause()
            viewModel.dismissNewTarget()
        }
    }

    DisposableEffect(activity, state.canPause) {
        val window = activity?.window
        val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        val added = state.canPause && window != null && window.attributes.flags and flag == 0
        if (added) window?.addFlags(flag)
        onDispose { if (added) window?.clearFlags(flag) }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack) { Text("返回") }
                Text("数据迁移", style = MaterialTheme.typography.titleLarge)
            }
            Text("旧电脑 → 本手机 → 新电脑", style = MaterialTheme.typography.titleMedium)
            Text("手机只中转数据包，不影响手机里的日记。合并在新电脑上确认。")
        }
        item {
            Button(
                onClick = { scan(MigrationRole.EXPORT) },
                enabled = !state.working && target == null,
                modifier = Modifier.fillMaxWidth()
            ) { Text("收取 / 继续收取旧电脑的迁移包") }
        }
        if (state.working || state.notice != null) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (state.working) {
                            val progress = state.progress
                            Text(progress?.message ?: "正在处理")
                            if (progress != null && progress.totalBytes > 0L) {
                                LinearProgressIndicator(
                                    progress = { (progress.completedBytes.toDouble() / progress.totalBytes).toFloat().coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text("已校验或交付分卷：${progress.completedParts} / ${progress.totalParts}")
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                            if (state.canPause) TextButton(onClick = viewModel::pause) { Text("暂停") }
                        } else {
                            state.notice?.let {
                                Text(it, color = if (state.error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }
            }
        }
        item {
            HorizontalDivider()
            Text("本机中转包", style = MaterialTheme.typography.titleMedium)
            if (state.packages.isEmpty() && !state.working) {
                Text("暂无迁移包。先在旧电脑发起导出，再扫码收取。")
            }
        }
        items(state.packages, key = { it.manifest.exportId }) { entry ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(formatSnapshot(entry.manifest.snapshotAt), style = MaterialTheme.typography.titleMedium)
                    val size = String.format(Locale.getDefault(), "%.1f", entry.manifest.archiveBytes / 1048576.0)
                    Text("$size MiB · ${entry.manifest.parts.size} 卷")
                    Text(when {
                        !entry.ready -> "未收齐，请重扫旧电脑继续"
                        entry.exportAcknowledged -> "迁移包已校验，旧电脑已确认"
                        else -> "迁移包已校验，旧电脑回执待确认"
                    })
                    entry.attempt?.second?.let { phase -> Text(describePhase(phase)) }
                    if (entry.ready) {
                        OutlinedButton(
                            onClick = { scan(MigrationRole.IMPORT, entry.manifest.exportId) },
                            enabled = !state.working && target == null,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("扫描新电脑接收码") }
                        OutlinedButton(
                            onClick = { scan(MigrationRole.RECEIPT, entry.manifest.exportId) },
                            enabled = !state.working && target == null,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("扫描新电脑完成回执码") }
                    }
                    TextButton(
                        onClick = { confirmDelete = entry },
                        enabled = !state.working && target == null
                    ) { Text("删除手机中转包") }
                }
            }
        }
    }

    if (state.confirmingNewTarget) {
        AlertDialog(
            onDismissRequest = viewModel::dismissNewTarget,
            title = { Text("这不是上次的接收任务") },
            text = { Text("是否将这份包发送到新任务？之前电脑上的接收任务不会取消。重新导出的完整包也不是增量包。") },
            confirmButton = { TextButton(onClick = viewModel::confirmNewTarget) { Text("继续发送") } },
            dismissButton = { TextButton(onClick = viewModel::dismissNewTarget) { Text("取消") } }
        )
    }

    confirmDelete?.let { entry ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("删除手机中转包？") },
            text = { Text(
                if (entry.attempt?.second == "COMPLETED") "只删除这份手机中转包，不修改手机日记和两台电脑。"
                else "还没收到新电脑的完成回执。删除后不能用这份包续传，也不会取消电脑上的任务。"
            ) },
            confirmButton = { TextButton(onClick = {
                confirmDelete = null
                viewModel.delete(entry.manifest)
            }) { Text("删除") } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("保留") } }
        )
    }
}

private fun formatSnapshot(value: String): String = runCatching {
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
        .withZone(ZoneId.systemDefault())
        .format(Instant.parse(value))
}.getOrDefault(value)

private fun describePhase(phase: String): String = when (phase) {
    "COMPLETED" -> "新电脑已完成，回执已保存"
    "RECEIVING" -> "新电脑接收中，可扫码补传"
    "VERIFYING" -> "已发送，新电脑正在校验"
    "PREVIEW_READY" -> "等待在新电脑确认合并"
    "COMMITTING" -> "等待新电脑启用与回执"
    "FAILED" -> "新电脑未完成，请在电脑端查看"
    "CANCELLED" -> "新电脑已取消接收"
    else -> "等待新电脑处理"
}
