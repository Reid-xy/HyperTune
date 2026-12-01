package io.github.hyperisland.compose.backend

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.hyperisland.compose.component.AppBottomSheet
import io.github.hyperisland.compose.component.PreferenceSwitch
import io.github.hyperisland.compose.component.SettingsActionWithArrow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun BackupRestoreSheet(session: TunerSession, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var includeDevice by remember { mutableStateOf(false) }
    var pendingExport by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    val createDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val content = pendingExport
        pendingExport = null
        if (uri == null || content == null) {
            busy = false
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "wt")?.use { stream ->
                        stream.write(content.toByteArray(Charsets.UTF_8))
                        stream.flush()
                    } ?: error("无法打开所选文件")
                }
            }
            busy = false
            message = result.fold({ "分享配置已导出" }, { "导出失败：${it.message ?: it}" })
        }
    }

    val openDocument = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) {
            busy = false
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val result = runCatching {
                val text = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        val bytes = stream.readNBytes(1024 * 1024 + 1)
                        require(bytes.size <= 1024 * 1024) { "分享配置超过 1 MiB" }
                        bytes.toString(Charsets.UTF_8)
                    } ?: error("无法打开所选文件")
                }
                session.import(text)
            }
            busy = false
            message = result.fold(
                { "已导入外放与耳机参数；请点击菜单“写入配置”，重启后生效。" },
                { "导入失败：${it.message ?: it}" },
            )
        }
    }

    AppBottomSheet(
        show = true,
        title = "备份与恢复",
        onDismissRequest = { if (!busy) onDismiss() },
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(bottom = 20.dp)) {
            Text(
                text = "原厂备份已保存",
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Spacer(Modifier.height(8.dp))
            PreferenceSwitch(
                title = "绑定设备与id",
                summary = "开启后配置仅限于该机型使用",
                icon = null,
                checked = includeDevice,
                onCheckedChange = { includeDevice = it },
            )
            SettingsActionWithArrow(
                title = "导出分享配置",
                enabled = !busy,
                onClick = {
                    if (busy) return@SettingsActionWithArrow
                    busy = true
                    message = null
                    scope.launch {
                        val result = runCatching { session.export(includeDevice) }
                        result.onSuccess {
                            pendingExport = it
                            createDocument.launch("HyperTune-调音配置.json")
                        }.onFailure {
                            busy = false
                            message = "导出失败：${it.message ?: it}"
                        }
                    }
                },
            )
            SettingsActionWithArrow(
                title = "导入分享配置",
                enabled = !busy,
                onClick = {
                    busy = true
                    message = null
                    openDocument.launch(arrayOf("application/json", "text/json", "text/plain"))
                },
            )
            if (busy) CircularProgressIndicator(
                size = 24.dp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
            message?.let {
                Text(
                    text = it,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    color = MiuixTheme.colorScheme.primary,
                )
            }
        }
    }
}
