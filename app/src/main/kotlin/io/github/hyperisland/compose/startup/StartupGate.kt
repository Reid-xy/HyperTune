package io.github.hyperisland.compose.startup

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
import io.github.hyperisland.compose.component.AppActionButton
import io.github.hyperisland.compose.component.AppActionTextButton
import io.github.hyperisland.compose.page.HyperTuneIcon
import io.github.hyperisland.compose.page.InfoRow
import io.github.hyperisland.compose.page.PageCard
import io.github.hyperisland.compose.page.TunerPageBackground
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
    val managerIntent = remember(inspector) { inspector.rootManagerLaunchIntent() }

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
                update(SetupCheck.DEVICE, PresentationState.RUNNING, "正在读取设备身份")
                val device = inspector.inspectDevice()
                if (!device.supported) {
                    stop(
                        SetupCheck.DEVICE,
                        "此设备无法使用 HyperTune",
                        "检测到 ${device.manufacturer} / ${device.brand} / ${device.model}。" +
                            "本应用依赖小米或 Redmi 设备的杜比实现，已停止初始设置，不会修改系统。",
                    )
                    return@launch
                }
                update(SetupCheck.DEVICE, PresentationState.PASSED, "${device.marketName} · ${device.brand}")

                currentCheck = SetupCheck.CONFIG
                update(SetupCheck.CONFIG, PresentationState.RUNNING, DOLBY_CONFIG_PATH)
                val configProbe = inspector.inspectDolbyConfig()
                val snapshot = configProbe.snapshot
                if (configProbe.state != DolbyProbeState.OK || snapshot == null) {
                    val title = if (configProbe.state == DolbyProbeState.MISSING) {
                        "缺少必需的杜比配置"
                    } else {
                        "杜比配置不可用"
                    }
                    stop(SetupCheck.CONFIG, title, dolbyFailureMessage(configProbe))
                    return@launch
                }
                update(
                    SetupCheck.CONFIG,
                    PresentationState.PASSED,
                    "$DOLBY_CONFIG_PATH · ${formatBytes(snapshot.sizeBytes)}",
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

                currentCheck = SetupCheck.MANAGER
                update(SetupCheck.MANAGER, PresentationState.RUNNING, "正在识别管理器与版本")
                val (manager, mount) = inspector.inspectRootEnvironment()
                if (manager.manager == RootManager.UNKNOWN) {
                    stop(
                        SetupCheck.MANAGER,
                        "无法识别 Root 管理器",
                        "已经获得 Root，但无法安全确定挂载方式。请使用 Magisk、KernelSU / Next 或 APatch，" +
                            "并确认管理器安装完整后重新检查。",
                    )
                    return@launch
                }
                update(
                    SetupCheck.MANAGER,
                    PresentationState.PASSED,
                    managerDisplay(manager),
                )

                currentCheck = SetupCheck.MOUNT
                update(SetupCheck.MOUNT, PresentationState.RUNNING, "正在确认 systemless 挂载能力")
                when (mount.readiness) {
                    MountReadiness.READY -> update(
                        SetupCheck.MOUNT,
                        PresentationState.PASSED,
                        mountDisplay(mount),
                    )
                    MountReadiness.NEEDS_METAMODULE -> {
                        stop(
                            SetupCheck.MOUNT,
                            "缺少 Root 挂载元模块",
                            "当前 KernelSU / APatch 需要已启用的挂载元模块。请安装并启用 meta-overlayfs、" +
                                "Magic Mount 或兼容实现，重启后重新检查。现在不会创建模块或执行挂载。",
                        )
                        return@launch
                    }
                    else -> {
                        stop(
                            SetupCheck.MOUNT,
                            "挂载环境不完整",
                            "Root 已授权，但未确认可用的模块挂载目录或实现。请在 Root 管理器中修复模块功能后重试。",
                        )
                        return@launch
                    }
                }

                val result = SetupReport(device, snapshot, assessment, manager, mount)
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
                        onOpenManager = managerIntent?.let { intent ->
                            {
                                runCatching { context.startActivity(intent) }.onFailure {
                                    failure = SetupFailure(
                                        "无法打开 Root 管理器",
                                        "请手动打开 Root 管理器，检查 HyperTune 的授权与模块设置后重试。",
                                    )
                                }
                            }
                        },
                        onExit = onExit,
                    )
                    SetupScreen.SUCCESS -> report?.let { result ->
                        SuccessContent(
                            report = result,
                            onEnter = {
                                store.markCompleted(result)
                                onEntered()
                            },
                            onExit = onExit,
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
        Spacer(Modifier.height(10.dp))
        Text(
            text = "进入调音界面前，需要完成 Root、设备与杜比配置检查。",
            modifier = Modifier.widthIn(max = 420.dp),
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            textAlign = TextAlign.Center,
            lineHeight = 22.sp,
        )
        Spacer(Modifier.height(28.dp))
        PageCard {
            RequirementRow("Root 权限", "由用户明确授权；拒绝或超时都不会进入主界面")
            RequirementRow("设备与杜比配置", "非支持设备或缺少 dax-default.xml 时无法使用")
            RequirementRow("Root 挂载适配", "区分 Magisk、KernelSU / Next 与 APatch")
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = "本阶段只读取信息：不写入配置、不挂载分区、不重启设备。",
            modifier = Modifier.padding(horizontal = 8.dp),
            color = MiuixTheme.colorScheme.primary,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
    }
    PrimaryButton("开始初始设置", onStart, Modifier.fillMaxWidth())
    AppActionTextButton("退出应用", onExit, Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 8.dp))
}

@Composable
private fun RequirementRow(title: String, summary: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 13.dp)) {
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(4.dp))
        Text(
            summary,
            fontSize = 13.sp,
            lineHeight = 19.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

@Composable
private fun ColumnScope.ChecksContent(
    checking: Boolean,
    failure: SetupFailure?,
    presentations: Map<SetupCheck, CheckPresentation>,
    onStart: () -> Unit,
    onOpenManager: (() -> Unit)?,
    onExit: () -> Unit,
) {
    Text(
        text = failure?.title ?: if (checking) "正在检查运行环境" else "确认 Root 并检查环境",
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp),
        fontSize = 28.sp,
        lineHeight = 34.sp,
        fontWeight = FontWeight.Bold,
    )
    Text(
        text = if (checking) "检查会按顺序进行，请留意 Root 管理器弹窗。" else "所有必需项通过后才会开放调音界面",
        modifier = Modifier.fillMaxWidth().padding(bottom = 18.dp),
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        lineHeight = 20.sp,
    )
    LazyColumn(
        modifier = Modifier.weight(1f).fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(SetupCheck.entries, key = { it.name }) { check ->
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
        if (failure != null && onOpenManager != null) {
            AppActionTextButton("打开 Root 管理器", onOpenManager, Modifier.fillMaxWidth().padding(top = 4.dp))
        }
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
private fun ColumnScope.SuccessContent(report: SetupReport, onEnter: () -> Unit, onExit: () -> Unit) {
    Column(
        modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(34.dp))
        Icon(
            MiuixIcons.Ok,
            contentDescription = null,
            tint = MiuixTheme.colorScheme.primary,
            modifier = Modifier.size(76.dp),
        )
        Spacer(Modifier.height(20.dp))
        Text("环境检查通过", fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
            "已确认后续写入配置所需的设备与挂载适配信息。",
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        PageCard {
            InfoRow(value = report.device.marketName, label = "设备")
            InfoRow(value = managerDisplay(report.manager), label = "Root 管理器")
            InfoRow(value = mountDisplay(report.mount), label = "挂载适配")
            InfoRow(value = MODULE_CONFIG_PATH, label = "后续模块目标")
            InfoRow(
                value = configChangeMessage(report.change.kind, report.config),
                label = "配置基线",
            )
        }
        Spacer(Modifier.height(14.dp))
        Icon(
            MiuixIcons.Lock,
            contentDescription = null,
            tint = MiuixTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "目前仍未写入配置或执行挂载。每次冷启动都会复查；Root 被撤销或文件被删除时会重新停在这里。",
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            fontSize = 12.sp,
            lineHeight = 19.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
    }
    PrimaryButton("进入 HyperTune", onEnter, Modifier.fillMaxWidth())
    AppActionTextButton("暂不进入并退出", onExit, Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 8.dp))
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

private fun managerDisplay(manager: RootManagerProbe): String = buildString {
    append(manager.manager.displayName)
    manager.version?.let { append(" · ").append(it) }
}

private fun mountDisplay(mount: MountProbe): String = buildString {
    append(mount.strategy?.displayName ?: "未确认")
    mount.metaModuleId?.let { append(" · ").append(it) }
}

private fun dolbyFailureMessage(probe: DolbyConfigProbe): String = when (probe.state) {
    DolbyProbeState.MISSING -> "未找到 $DOLBY_CONFIG_PATH。请确认设备原生支持杜比全景声，且当前 ROM 没有删除、" +
        "移动或改名该文件。HyperTune 不会用其他机型的文件冒充原厂配置。"
    DolbyProbeState.NOT_FILE -> "$DOLBY_CONFIG_PATH 存在，但不是普通文件，因此无法安全读取。"
    DolbyProbeState.UNREADABLE -> "$DOLBY_CONFIG_PATH 存在，但 Root 仍无法读取。请检查 SELinux 与文件权限。"
    DolbyProbeState.EMPTY -> "$DOLBY_CONFIG_PATH 是空文件，无法用于调音。请先从与当前系统完全匹配的原厂包恢复。"
    DolbyProbeState.STAT_ERROR -> "文件存在，但无法取得有效的大小或修改时间。请检查 ROM 与 Root 环境后重试。"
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
