package io.github.HyperTune.compose.startup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.HyperTune.compose.component.AppActionButton
import io.github.HyperTune.compose.component.AppActionTextButton
import io.github.HyperTune.compose.page.HyperTuneIcon
import io.github.HyperTune.compose.page.InfoRow
import io.github.HyperTune.compose.page.PageCard
import io.github.HyperTune.compose.page.TunerPageBackground
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Close
import top.yukonga.miuix.kmp.icon.extended.Info
import top.yukonga.miuix.kmp.icon.extended.Lock
import top.yukonga.miuix.kmp.icon.extended.Ok
import top.yukonga.miuix.kmp.theme.MiuixTheme

private enum class SetupScreen { WELCOME, CHECKS, SUCCESS }
private enum class PresentationState { WAITING, RUNNING, PASSED, WARNING, FAILED }

private data class CheckPresentation(
    val state: PresentationState = PresentationState.WAITING,
    val detail: String,
)

private data class SetupFailure(
    val title: String,
    val message: String,
)

@Composable
internal fun StartupGate(
    reviewMode: Boolean,
    store: SetupStore,
    inspector: SetupInspector,
    onEntered: () -> Unit,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var screen by remember { mutableStateOf(if (reviewMode) SetupScreen.CHECKS else SetupScreen.WELCOME) }
    var checking by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<SetupFailure?>(null) }
    var report by remember { mutableStateOf<SetupReport?>(null) }
    var currentCheck by remember { mutableStateOf(SetupCheck.ROOT) }
    var presentations by remember {
        mutableStateOf(initialPresentations())
    }

    fun update(check: SetupCheck, state: PresentationState, detail: String) {
        presentations = presentations + (check to CheckPresentation(state, detail))
    }

    fun stop(check: SetupCheck, title: String, message: String) {
        update(check, PresentationState.FAILED, message)
        failure = SetupFailure(title, message)
    }

    fun startChecks() {
        if (checking) return
        screen = SetupScreen.CHECKS
        checking = true
        failure = null
        report = null
        presentations = initialPresentations()
        scope.launch {
            try {
                currentCheck = SetupCheck.ROOT
                update(SetupCheck.ROOT, PresentationState.RUNNING, "正在请求 Root；请在管理器中选择“允许”")
                val root = inspector.checkRoot()
                if (!root.granted) {
                    stop(SetupCheck.ROOT, "需要 Root 授权", root.detail)
                    return@launch
                }
                update(SetupCheck.ROOT, PresentationState.PASSED, root.detail)

                currentCheck = SetupCheck.DEVICE
                update(SetupCheck.DEVICE, PresentationState.RUNNING, "正在扫描杜比全景声配置")
                val device = inspector.inspectDevice()
                val configProbe = inspector.inspectDolbyConfig()
                val snapshot = configProbe.snapshot
                if (configProbe.state != DolbyProbeState.OK || snapshot == null) {
                    stop(
                        SetupCheck.DEVICE,
                        "此设备无法使用 HyperTune",
                        "未检测到杜比全景声配置。HyperTune 仅适用于内置杜比全景声的安卓设备。",
                    )
                    return@launch
                }
                update(SetupCheck.DEVICE, PresentationState.PASSED, "${device.marketName} · ${device.brand}")

                currentCheck = SetupCheck.CONFIG
                val configPath = configProbe.path ?: DOLBY_CONFIG_PATH
                val configFiles = configProbe.configFiles.ifEmpty { listOf(configPath) }
                update(SetupCheck.CONFIG, PresentationState.RUNNING, configPath)
                update(
                    SetupCheck.CONFIG,
                    PresentationState.PASSED,
                    if (configFiles.size > 1) {
                        "发现 ${configFiles.size} 套配置 · ${formatBytes(snapshot.sizeBytes)}"
                    } else {
                        "$configPath · ${formatBytes(snapshot.sizeBytes)}"
                    },
                )

                currentCheck = SetupCheck.TIMESTAMP
                update(SetupCheck.TIMESTAMP, PresentationState.RUNNING, "正在比对修改时间、大小与内容摘要")
                val assessment = inspector.assessConfig(device, snapshot)
                val changeDetail = configChangeMessage(assessment.kind, snapshot)
                update(
                    SetupCheck.TIMESTAMP,
                    if (assessment.kind == ConfigChangeKind.UNCHANGED) {
                        PresentationState.PASSED
                    } else {
                        PresentationState.WARNING
                    },
                    changeDetail,
                )

                val result = SetupReport(device, snapshot, assessment, configPath, configFiles)
                report = result
                if (reviewMode) {
                    store.markCompleted(result)
                    onEntered()
                } else {
                    screen = SetupScreen.SUCCESS
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                val message = "检查发生异常：${error.message ?: error.javaClass.simpleName}。未写入任何系统文件，请重试。"
                stop(currentCheck, "检查未完成", message)
            } finally {
                checking = false
            }
        }
    }

    LaunchedEffect(Unit) {
        if (reviewMode) startChecks()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        TunerPageBackground()
        Scaffold(containerColor = Color.Transparent) { scaffoldPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(bottom = scaffoldPadding.calculateBottomPadding())
                    .padding(horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                SetupHeader(reviewMode = reviewMode)
                when (screen) {
                    SetupScreen.WELCOME -> WelcomeContent(
                        onStart = { screen = SetupScreen.CHECKS },
                        onExit = onExit,
                    )
                    SetupScreen.CHECKS -> ChecksContent(
                        checking = checking,
                        failure = failure,
                        presentations = presentations,
                        onStart = ::startChecks,
                        onExit = onExit,
                    )
                    SetupScreen.SUCCESS -> report?.let { result ->
                        HyperCeilerWelcome(
                            onNext = {
                                store.markCompleted(result)
                                onEntered()
                            },
                        )
                    }
                }
            }
        }
    }
}

private fun initialPresentations(): Map<SetupCheck, CheckPresentation> = SetupCheck.entries.associateWith { check ->
    CheckPresentation(detail = check.waitingDetail)
}

@Composable
private fun SetupHeader(reviewMode: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (reviewMode) "HyperTune 环境复查" else "HyperTune 初始设置",
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.weight(1f))
    }
}

@Composable
private fun ColumnScope.WelcomeContent(onStart: () -> Unit, onExit: () -> Unit) {
    Column(
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(30.dp))
        HyperTuneIcon(Modifier.size(112.dp))
        Spacer(Modifier.height(24.dp))
        Text("欢迎使用 HyperTune", fontSize = 32.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(28.dp))
    }
    PrimaryButton("开始初始设置", onStart, Modifier.fillMaxWidth())
    AppActionTextButton("退出应用", onExit, Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 8.dp))
}

@Composable
private fun ColumnScope.ChecksContent(
    checking: Boolean,
    failure: SetupFailure?,
    presentations: Map<SetupCheck, CheckPresentation>,
    onStart: () -> Unit,
    onExit: () -> Unit,
) {
    Text(
        text = failure?.title ?: if (checking) "正在检测" else "检测设备兼容性",
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp),
        fontSize = 28.sp,
        lineHeight = 34.sp,
        fontWeight = FontWeight.Bold,
    )
    LazyColumn(
        modifier = Modifier.weight(1f).fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(SetupCheck.entries.filter { it.visible }, key = { it.name }) { check ->
            val presentation = presentations.getValue(check)
            SetupCheckCard(check, presentation)
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
    if (!checking) {
        PrimaryButton(
            text = if (failure == null) "授权 Root 并开始检查" else "重新检查",
            onClick = onStart,
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        )
    }
    AppActionTextButton(
        text = if (checking) "取消并退出" else "退出应用",
        onClick = onExit,
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp),
    )
}

@Composable
private fun SetupCheckCard(check: SetupCheck, presentation: CheckPresentation) {
    PageCard {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(check.title, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(4.dp))
                Text(
                    presentation.detail,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = if (presentation.state == PresentationState.FAILED) {
                        MiuixTheme.colorScheme.error
                    } else {
                        MiuixTheme.colorScheme.onSurfaceVariantSummary
                    },
                )
            }
            Spacer(Modifier.width(12.dp))
            when (presentation.state) {
                PresentationState.WAITING -> Text("—", color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                PresentationState.RUNNING -> CircularProgressIndicator(size = 22.dp)
                PresentationState.PASSED -> Icon(
                    MiuixIcons.Ok,
                    contentDescription = "通过",
                    tint = MiuixTheme.colorScheme.primary,
                    modifier = Modifier.size(23.dp),
                )
                PresentationState.WARNING -> Icon(
                    MiuixIcons.Info,
                    contentDescription = "提示",
                    tint = Color(0xFFB36A00),
                    modifier = Modifier.size(23.dp),
                )
                PresentationState.FAILED -> Icon(
                    MiuixIcons.Close,
                    contentDescription = "未通过",
                    tint = MiuixTheme.colorScheme.error,
                    modifier = Modifier.size(23.dp),
                )
            }
        }
    }
}


@Composable
private fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    AppActionButton(
        onClick = onClick,
        modifier = modifier,
        colors = ButtonDefaults.buttonColorsPrimary(),
    ) {
        Text(text)
    }
}

private fun dolbyFailureMessage(probe: DolbyConfigProbe): String = when (probe.state) {
    DolbyProbeState.MISSING -> "未在已知的杜比配置目录下检测到配置。" +
        "HyperTune 仅适用于内置杜比全景声的安卓设备，不会用其他机型的文件冒充原厂配置。"
    DolbyProbeState.NOT_FILE -> "杜比配置路径存在，但不是普通文件，因此无法安全读取。"
    DolbyProbeState.UNREADABLE -> "杜比配置存在，但 Root 仍无法读取。请检查 SELinux 与文件权限。"
    DolbyProbeState.EMPTY -> "杜比配置文件是空文件，无法用于调音。请先从与当前系统完全匹配的原厂包恢复。"
    DolbyProbeState.STAT_ERROR -> "配置文件存在，但无法取得有效的大小或修改时间。请检查 ROM 与 Root 环境后重试。"
    DolbyProbeState.COMMAND_ERROR -> probe.errorDetail ?: "读取文件时发生错误，请重试。"
    DolbyProbeState.OK -> "配置可用。"
}

private fun configChangeMessage(kind: ConfigChangeKind, snapshot: DolbyConfigSnapshot): String {
    val modified = formatTimestamp(snapshot.modifiedEpochSeconds)
    return when (kind) {
        ConfigChangeKind.BASELINE_CREATED ->
            "首次基线：$modified。只能检测此后的变化，不能据此证明此前未被修改。"
        ConfigChangeKind.BASELINE_CREATED_AFTER_BUILD ->
            "修改时间 $modified 晚于系统构建时间，可能曾被修改；已保存当前文件作为后续基线。"
        ConfigChangeKind.SYSTEM_UPDATED ->
            "系统构建已变化，已重新记录基线：$modified。旧基线不会用于判断本次 OTA 后的文件。"
        ConfigChangeKind.UNCHANGED -> "与已保存的基线一致 · $modified"
        ConfigChangeKind.CONTENT_CHANGED ->
            "文件内容摘要与首次基线不同，说明配置已被改动；允许继续，但不会把它标记为原厂。"
        ConfigChangeKind.TIMESTAMP_CHANGED ->
            "内容摘要与基线一致，但修改时间或大小记录发生变化。当前修改时间：$modified。"
        ConfigChangeKind.CHANGED_WITHOUT_HASH ->
            "修改时间或大小与基线不同，且缺少完整摘要对照；无法判断变化内容。"
    }
}

private fun formatTimestamp(epochSeconds: Long): String = runCatching {
    Instant.ofEpochSecond(epochSeconds)
        .atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.CHINA))
}.getOrDefault("$epochSeconds 秒")

private fun formatBytes(bytes: Long): String = if (bytes < 1024L) {
    "$bytes B"
} else {
    String.format(Locale.CHINA, "%.1f KiB", bytes / 1024f)
}
