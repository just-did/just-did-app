package com.zhouyp.justdid.ui.migration

import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult

import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import com.zhouyp.justdid.ui.settings.ManagementHeader
import com.zhouyp.justdid.ui.settings.ManagementCard
import com.zhouyp.justdid.ui.settings.managementDividerColor
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.ui.text.font.FontWeight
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLifecycleOwner
import com.zhouyp.justdid.ui.theme.justDidTokens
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
    val activity = LocalActivity.current
    val locale = LocalConfiguration.current.locales[0] ?: Locale.ROOT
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

    val colors = MaterialTheme.colorScheme
    val canScan = !state.working && target == null
    val hasReadyPackage = state.packages.any { it.ready }

    Column(Modifier.fillMaxSize().background(colors.background).windowInsetsPadding(WindowInsets.safeDrawing)){
        ManagementHeader("数据迁移",onBack,Modifier.padding(horizontal=6.dp))
        LazyColumn(
            modifier=Modifier.weight(1f).fillMaxWidth(),
            contentPadding=PaddingValues(start=16.dp,end=16.dp,top=8.dp,bottom=24.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)
        ) {
        item {
            Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
                MigrationSequence()
                ManagementCard {
                    Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        Text("旧电脑 → 手机 → 新电脑", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text("手机只负责转交数据包，不会改动手机日记。合并前，可以在新电脑上先预览。", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        if (state.working || state.notice != null) {
            item {
                val isError = !state.working && state.error
                Surface(
                    color = if (isError) colors.errorContainer else colors.secondaryContainer,
                    contentColor = if (isError) colors.onErrorContainer else colors.onSecondaryContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (state.working) {
                            val progress = state.progress
                            Text(progress?.message ?: "正在处理", style = MaterialTheme.typography.titleSmall)
                            if (progress != null && progress.totalBytes > 0L) {
                                LinearProgressIndicator(
                                    progress = { (progress.completedBytes.toDouble() / progress.totalBytes).toFloat().coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text("已处理分卷：${progress.completedParts} / ${progress.totalParts}", style = MaterialTheme.typography.bodySmall)
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                            if (state.canPause) TextButton(onClick = viewModel::pause) { Text("暂停传输") }
                        } else {
                            state.notice?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                        }
                    }
                }
            }
        }
        item {
            ManagementCard {
                MigrationStep("1", "旧电脑导出",
                    "在旧电脑打开「导出迁移」，手机扫描导出码。中断后可再扫码继续。")
                Button(
                    onClick = { scan(MigrationRole.EXPORT) },
                    enabled = canScan,
                    modifier = Modifier.fillMaxWidth()
                ) { Text("扫描旧电脑导出码") }
            }
        }
        item {
            ManagementCard {
                MigrationStep("2", "新电脑接收",
                    "在下方选择已校验的包，扫描新电脑的接收码。发送后回到新电脑，预览并确认合并。")
                MigrationStep("3", "扫描完成回执",
                    "新电脑完成合并后会显示回执码。在下方找到同一包并扫码，才能确认迁移完成。")
                HorizontalDivider(color = colors.outlineVariant)
                Text("手机中的转运包", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (state.packages.isEmpty() && !state.working) {
                    Text("还没有转运包。先在旧电脑发起导出，再用上方按钮扫码。", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                } else if (!hasReadyPackage && !state.working) {
                    Text("当前没有可发送的包。回到第 1 步继续读取。", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
        }
        items(state.packages, key = { it.manifest.exportId }) { entry ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = colors.surface),
                border = BorderStroke(1.dp,managementDividerColor())
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(formatSnapshot(entry.manifest.snapshotAt), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    val size = String.format(locale, "%.1f", entry.manifest.archiveBytes / 1048576.0)
                    Text("$size MiB，共 ${entry.manifest.parts.size} 卷", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    Text(when {
                        !entry.ready -> "未读完，重新扫描旧电脑导出码继续读取"
                        entry.exportAcknowledged -> "完整性校验通过，旧电脑已确认"
                        else -> "完整性校验通过，旧电脑未确认收到回执"
                    }, style = MaterialTheme.typography.bodyMedium, color = when { !entry.ready -> justDidTokens().pendingForeground; entry.exportAcknowledged -> justDidTokens().successForeground; else -> justDidTokens().warningForeground })
                    entry.attempt?.second?.let { phase ->
                        Text(describePhase(phase), style = MaterialTheme.typography.bodySmall, color = colors.primary)
                    }
                    if (entry.ready) {
                        OutlinedButton(
                            onClick = { scan(MigrationRole.IMPORT, entry.manifest.exportId) },
                            enabled = canScan,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("第 2 步：扫描新电脑接收码") }
                        OutlinedButton(
                            onClick = { scan(MigrationRole.RECEIPT, entry.manifest.exportId) },
                            enabled = canScan,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("第 3 步：扫描完成回执码") }
                    }
                    TextButton(onClick = { confirmDelete = entry }, enabled = canScan) {
                        Text("删除手机转运包", color = if (canScan) colors.error else colors.onSurfaceVariant)
                    }
                }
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

/** A neutral real workflow sequence, not a fabricated progress status.
 * Multiple packages can be at different phases; actual package states remain below. */
@Composable
private fun MigrationSequence(){
    val colors=MaterialTheme.colorScheme
    val titles=listOf("旧电脑导出","新电脑接收","完成回执")
    Column(Modifier.fillMaxWidth().padding(vertical=6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            titles.forEachIndexed{i,_->
                Box(Modifier.weight(1f),contentAlignment=Alignment.Center){
                    Surface(Modifier.size(30.dp),shape=CircleShape,color=colors.surface,
                        border=BorderStroke(1.dp,colors.outlineVariant)){
                        Box(contentAlignment=Alignment.Center){Text((i+1).toString(),color=colors.primary,fontWeight=FontWeight.SemiBold)}
                    }
                }
                if(i<titles.lastIndex) Box(Modifier.weight(.45f).height(1.dp).background(colors.outlineVariant))
            }
        }
        Row(Modifier.fillMaxWidth()){
            titles.forEachIndexed{i,title->
                Text(title,Modifier.weight(1f),color=colors.onSurfaceVariant,style=MaterialTheme.typography.labelMedium,
                    textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                if(i<titles.lastIndex)Box(Modifier.weight(.45f))
            }
        }
    }
}

@Composable
private fun MigrationStep(number: String, title: String, description: String) {
    val colors = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        Surface(
            color = colors.primaryContainer,
            contentColor = colors.onPrimaryContainer,
            shape = CircleShape,
            modifier = Modifier.size(32.dp)
        ) {
            androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
                Text(number, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(description, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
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
