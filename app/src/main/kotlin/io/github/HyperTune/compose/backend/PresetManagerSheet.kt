package io.github.HyperTune.compose.backend

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.HyperTune.compose.component.AppActionButton
import io.github.HyperTune.compose.component.AppActionTextButton
import io.github.HyperTune.compose.component.AppBottomSheet
import io.github.HyperTune.compose.component.AppCard
import io.github.HyperTune.compose.component.AppDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun PresetManagerSheet(session: TunerSession, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember(context) { PresetStore(context) }
    var presets by remember { mutableStateOf<List<StoredPreset>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var showCreate by remember { mutableStateOf(false) }
    var showAddChoices by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<StoredPreset?>(null) }
    var showDeleteConfirm by remember { mutableStateOf<StoredPreset?>(null) }
    var showApplyConfirm by remember { mutableStateOf<StoredPreset?>(null) }

    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var author by remember { mutableStateOf("") }
    var devices by remember { mutableStateOf("") }
    var pendingExport by remember { mutableStateOf<ByteArray?>(null) }

    fun refresh() { presets = runCatching { store.initialize() }.getOrElse { message = it.message; emptyList() } }
    LaunchedEffect(Unit) { refresh() }

    val exportDocument = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val bytes = pendingExport
        pendingExport = null
        if (uri == null || bytes == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) }
                        ?: error("无法打开导出位置")
                }
            }
            busy = false
            message = result.fold({ "预设导出成功" }, { "导出失败：${it.message}" })
        }
    }

    val importDocument = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            val result = runCatching {
                val bytes = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        val output = java.io.ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        var total = 0
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            require(total <= 8 * 1024 * 1024) { "预设包超过 8 MiB" }
                            output.write(buffer, 0, count)
                        }
                        output.toByteArray()
                    } ?: error("无法读取所选文件")
                }
                withContext(Dispatchers.IO) { store.import(bytes) }
            }
            busy = false
            message = result.fold({ "导入成功：${it.metadata.name}" }, { "导入失败：${it.message}" })
            refresh()
        }
    }

    AppBottomSheet(
        show = true,
        title = "预设",
        endAction = {
            Text(
                text = "+",
                fontSize = 28.sp,
                color = MiuixTheme.colorScheme.primary,
                modifier = Modifier.clickable(enabled = !busy) { showAddChoices = true }.padding(horizontal = 14.dp),
            )
        },
        onDismissRequest = { if (!busy) onDismiss() },
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 18.dp)) {
            if (message != null) {
                Text(message.orEmpty(), color = MiuixTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp))
            }
            if (presets.isEmpty()) {
                Text("暂无预设", modifier = Modifier.padding(20.dp), color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    item {
                        Text("内置预设", modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp), color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 13.sp)
                    }
                    items(presets.filter { it.metadata.builtin }, key = { it.metadata.id }) { preset ->
                        PresetRow(
                            preset,
                            onClick = { showApplyConfirm = preset },
                            onExport = {
                                scope.launch {
                                    busy = true
                                    val result = runCatching { withContext(Dispatchers.IO) { store.export(preset) } }
                                    busy = false
                                    result.onSuccess {
                                        pendingExport = it
                                        exportDocument.launch("HyperTune-${preset.metadata.name.replace("/", "_").replace("\\", "_")}.zip")
                                    }.onFailure { message = "导出失败：${it.message}" }
                                }
                            },
                            onDelete = null,
                        )
                    }
                    item {
                        Text("我的预设", modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 13.sp)
                    }
                    items(presets.filterNot { it.metadata.builtin }, key = { it.metadata.id }) { preset ->
                        PresetRow(
                            preset,
                            onClick = { showApplyConfirm = preset },
                            onExport = {
                                scope.launch {
                                    busy = true
                                    val result = runCatching { withContext(Dispatchers.IO) { store.export(preset) } }
                                    busy = false
                                    result.onSuccess {
                                        pendingExport = it
                                        exportDocument.launch("HyperTune-${preset.metadata.name.replace("/", "_").replace("\\", "_")}.zip")
                                    }.onFailure { message = "导出失败：${it.message}" }
                                }
                            },
                            onDelete = { showDeleteConfirm = preset },
                        )
                    }
                }
            }
            if (busy) Text("正在处理…", modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }

    AppDialog(show = showAddChoices, title = "添加预设", onDismissRequest = { showAddChoices = false }) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            AppActionButton(onClick = {
                showAddChoices = false
                name = ""; description = ""; author = ""; devices = ""
                showCreate = true
            }, modifier = Modifier.fillMaxWidth()) { Text("新建配置") }
            AppActionTextButton(text = "导入配置", onClick = {
                showAddChoices = false
                importDocument.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
            }, modifier = Modifier.fillMaxWidth())
        }
    }

    AppDialog(show = showCreate, title = "新建配置", onDismissRequest = { showCreate = false }) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PresetInput("名称", name) { name = it }
            PresetInput("内容", description) { description = it }
            PresetInput("作者", author) { author = it }
            PresetInput("支持设备（多个设备用逗号分隔）", devices) { devices = it }
            Text("将保存当前页面中的调音状态，并生成独立的原始 XML 预设。", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AppActionTextButton("取消", onClick = { showCreate = false }, modifier = Modifier.weight(1f))
                AppActionButton(onClick = {
                    if (busy) return@AppActionButton
                    scope.launch {
                        busy = true
                        val result = runCatching {
                            val xml = session.createPresetXml()
                            withContext(Dispatchers.IO) { store.save(name, description, author, devices, xml) }
                        }
                        busy = false
                        result.onSuccess {
                            showCreate = false
                            message = "预设已保存"
                            refresh()
                        }.onFailure { message = "创建失败：${it.message}" }
                    }
                }, modifier = Modifier.weight(1f)) { Text("保存") }
            }
        }
    }

    AppDialog(show = showApplyConfirm != null, title = "应用预设", onDismissRequest = { showApplyConfirm = null }) {
        val preset = showApplyConfirm
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(preset?.metadata?.name.orEmpty(), fontSize = 17.sp)
            Text("${preset?.metadata?.description.orEmpty()}\n作者：${preset?.metadata?.author.orEmpty()}\n支持设备：${preset?.metadata?.supportedDevices?.joinToString("、").orEmpty()}", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 13.sp)
            Text("当前设备：${android.os.Build.MODEL}。请先确认它属于上方支持设备范围。应用后会替换主 DAX XML，重启后生效。", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AppActionTextButton("取消", onClick = { showApplyConfirm = null }, modifier = Modifier.weight(1f))
                AppActionButton(onClick = {
                    val target = preset ?: return@AppActionButton
                    showApplyConfirm = null
                    scope.launch {
                        busy = true
                        val result = runCatching {
                            val xml = withContext(Dispatchers.IO) { target.xmlFile.readText(Charsets.UTF_8) }
                            session.applyPresetXml(xml)
                        }
                        busy = false
                        message = result.fold({ "预设已应用，重启后生效" }, { "应用失败：${it.message}" })
                    }
                }, modifier = Modifier.weight(1f)) { Text("应用") }
            }
        }
    }

    AppDialog(show = showDeleteConfirm != null, title = "删除预设", onDismissRequest = { showDeleteConfirm = null }) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("确定删除“${showDeleteConfirm?.metadata?.name.orEmpty()}”吗？")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AppActionTextButton("取消", onClick = { showDeleteConfirm = null }, modifier = Modifier.weight(1f))
                AppActionButton(onClick = {
                    val target = showDeleteConfirm ?: return@AppActionButton
                    showDeleteConfirm = null
                    runCatching { store.delete(target) }.onSuccess { message = "已删除"; refresh() }.onFailure { message = "删除失败：${it.message}" }
                }, modifier = Modifier.weight(1f)) { Text("删除") }
            }
        }
    }
}

@Composable
private fun PresetRow(
    preset: StoredPreset,
    onClick: () -> Unit,
    onExport: (() -> Unit)?,
    onDelete: (() -> Unit)?,
) {
    AppCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(preset.metadata.name, modifier = Modifier.weight(1f), fontSize = 16.sp, color = MiuixTheme.colorScheme.onSurface)
                if (preset.metadata.builtin) Text("内置", color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.sp)
            }
            Text(preset.metadata.description, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 12.sp, maxLines = 2)
            if (!preset.metadata.builtin) {
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp), modifier = Modifier.padding(top = 8.dp)) {
                    Text("导出", color = MiuixTheme.colorScheme.primary, fontSize = 13.sp, modifier = Modifier.clickable { onExport?.invoke() })
                    Text("删除", color = MiuixTheme.colorScheme.error, fontSize = 13.sp, modifier = Modifier.clickable { onDelete?.invoke() })
                }
            }
        }
    }
}

@Composable
private fun PresetInput(label: String, value: String, onValueChange: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(label, fontSize = 12.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 11.dp),
            textStyle = androidx.compose.ui.text.TextStyle(color = MiuixTheme.colorScheme.onSurface, fontSize = 14.sp),
            decorationBox = { inner ->
                androidx.compose.foundation.layout.Box {
                    if (value.isEmpty()) Text(label, color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontSize = 14.sp)
                    inner()
                }
            },
        )
    }
    Spacer(Modifier.height(2.dp))
}
