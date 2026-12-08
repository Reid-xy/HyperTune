package io.github.HyperTune.compose.page

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.HyperTune.compose.backend.LocalTunerSession
import io.github.HyperTune.compose.component.AppActionButton
import io.github.HyperTune.compose.component.AppActionTextButton
import io.github.HyperTune.compose.component.AppDialog
import io.github.HyperTune.compose.component.BarBackdropContent
import io.github.HyperTune.compose.component.BarBlurHost
import io.github.HyperTune.compose.component.GlassOptionPopup
import io.github.HyperTune.compose.component.LocalRootBottomBarPadding
import io.github.HyperTune.compose.component.PageTopAppBar
import io.github.HyperTune.compose.component.PageTopBarIconButton
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.glass.glassPopupAnchorValue
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Refresh
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

/** 页面底色：淡蓝紫渐变 + 三团柔光晕，和 HyperCeiler 那种云絮背景同一调性。 */
internal val TunerBackgroundBrush = Brush.verticalGradient(
    colors = listOf(Color(0xFFE9F1FF), Color(0xFFF2F3FF), Color(0xFFFDFDFF)),
)

/**
 * 整屏背景：底层竖向渐变，上面铺三团大半径径向柔光。
 *
 * 用径向渐变模拟模糊光斑（中心有色、边缘透明），避免额外离屏模糊开销。
 */
@Composable
internal fun TunerPageBackground(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                drawRect(TunerBackgroundBrush)
                val w = size.width
                val h = size.height
                // 左上淡蓝
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0x66BCD7FF), Color(0x00BCD7FF)),
                        center = Offset(w * 0.12f, h * 0.10f),
                        radius = w * 0.85f,
                    ),
                    radius = w * 0.85f,
                    center = Offset(w * 0.12f, h * 0.10f),
                )
                // 右上淡紫
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0x59C9C4FF), Color(0x00C9C4FF)),
                        center = Offset(w * 0.95f, h * 0.28f),
                        radius = w * 0.75f,
                    ),
                    radius = w * 0.75f,
                    center = Offset(w * 0.95f, h * 0.28f),
                )
                // 底部淡青
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0x40BFE3FF), Color(0x00BFE3FF)),
                        center = Offset(w * 0.35f, h * 0.98f),
                        radius = w * 0.9f,
                    ),
                    radius = w * 0.9f,
                    center = Offset(w * 0.35f, h * 0.98f),
                )
            },
    )
}

/**
 * 单页骨架：整屏渐变底 + 液态玻璃顶栏（顶栏浮在内容之上，可被内容滚过而采样模糊）。
 *
 * 顶栏位于 [BarBackdropContent] 之外，避免玻璃采样自身形成采样环；
 * 内容顶部留白取顶栏首次测量的高度并固定，避免大标题折叠时列表跟着抖动。
 */
@Composable
internal fun PageScaffold(
    title: String,
    largeTitle: String = title,
    bottomContent: @Composable () -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    val scrollBehavior = MiuixScrollBehavior()
    val density = LocalDensity.current
    val bottomBarPadding = LocalRootBottomBarPadding.current
    var topBarHeightPx by remember { mutableIntStateOf(0) }
    val contentTopPadding = with(density) { topBarHeightPx.toDp() }
    // 顶栏高度测出来之前先不画内容，避免首帧列表从顶栏下面闪一下。
    val contentReady = topBarHeightPx > 0

    BarBlurHost {
        Box(modifier = Modifier.fillMaxSize()) {
            BarBackdropContent(modifier = Modifier.fillMaxSize(), showWallpaper = false) {
                Box(modifier = Modifier.fillMaxSize()) {
                    TunerPageBackground()
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = if (contentReady) 1f else 0f }
                            .overScrollVertical()
                            .nestedScroll(scrollBehavior.nestedScrollConnection),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = contentTopPadding + 10.dp,
                            bottom = bottomBarPadding + 28.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        content = content,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { measured ->
                        // 首帧测量时 bottomContent（外放/耳机胶囊）尚未注入，高度偏小，
                        // 会把内容第一行（场景 chip）顶到胶囊下面只露半圆。取历史最大高度：
                        // 胶囊注入后自动修正到完整展开高度，折叠变矮时不回退，内容留白稳定。
                        if (measured.height > topBarHeightPx) topBarHeightPx = measured.height
                    },
            ) {
                PageTopAppBar(
                    title = title,
                    largeTitle = largeTitle,
                    scrollBehavior = scrollBehavior,
                    actions = { MenuAction() },
                    bottomContent = bottomContent,
                )
            }
        }
    }
}

/**
 * 全界面通用的菜单按钮：循环箭头图标，点击转一圈并展开玻璃浮层，
 * 浮层里是写入 / 重启 / 恢复原厂 / 删除，位置与逻辑同 HyperTune。
 */
private enum class PendingMenuAction { WRITE_REBOOT, RESTORE, DELETE_FIRST, DELETE_SECOND, TOGGLE_GLOBAL_DOLBY }
private data class MenuResult(val title: String, val message: String, val offerReboot: Boolean = false)

@Composable
internal fun MenuAction() {
    val session = LocalTunerSession.current ?: return
    val scope = rememberCoroutineScope()
    val expanded = remember { mutableStateOf(false) }
    var bounds by remember { mutableStateOf(Rect.Zero) }
    val anchor = rememberGlassPopupAnchor()
    val rotation = remember { Animatable(0f) }
    var pending by remember { mutableStateOf<PendingMenuAction?>(null) }
    var busyLabel by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<MenuResult?>(null) }

    fun runAction(label: String, action: suspend () -> MenuResult) {
        if (busyLabel != null) return
        pending = null
        scope.launch {
            busyLabel = label
            result = try {
                action()
            } catch (error: Exception) {
                MenuResult("操作失败", error.message ?: error.javaClass.simpleName)
            } finally {
                busyLabel = null
            }
        }
    }

    Box(
        modifier = Modifier
            .onGloballyPositioned { bounds = it.boundsInWindow() }
            .glassPopupAnchorValue(anchor),
    ) {
        PageTopBarIconButton(
            onClick = {
                if (busyLabel != null) return@PageTopBarIconButton
                expanded.value = true
                scope.launch {
                    rotation.snapTo(0f)
                    rotation.animateTo(360f, animationSpec = tween(620, easing = FastOutSlowInEasing))
                }
            },
        ) {
            Icon(
                imageVector = MiuixIcons.Refresh,
                contentDescription = "菜单",
                modifier = Modifier.graphicsLayer { rotationZ = rotation.value },
            )
        }
    }

    GlassOptionPopup(expanded = expanded, anchorBounds = bounds, anchor = anchor) {
        GlassPopupItem(text = "写入配置", selected = false, onClick = {
            expanded.value = false
            runAction("正在写入") {
                session.write()
                MenuResult(
                    "写入成功",
                    "",
                    offerReboot = true,
                )
            }
        })
        GlassPopupItem(text = "写入并重启", selected = false, onClick = {
            expanded.value = false
            pending = PendingMenuAction.WRITE_REBOOT
        })
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    expanded.value = false
                    if (!session.globalDolbySupported) {
                        result = MenuResult(
                            "暂不支持全局杜比",
                            session.globalDolbyUnsupportedReason
                                ?: "未检测到杜比配置",
                        )
                    } else {
                        pending = PendingMenuAction.TOGGLE_GLOBAL_DOLBY
                    }
                }
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("全局杜比", modifier = Modifier.weight(1f))
            Text(
                text = if (session.globalDolbyEnabled) "已开启" else "未开启",
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                fontSize = 12.sp,
            )
        }
        GlassPopupItem(text = "恢复原厂", selected = false, onClick = {
            expanded.value = false
            pending = PendingMenuAction.RESTORE
        })
        GlassPopupItem(text = "卸载 HyperTune", selected = false, onClick = {
            expanded.value = false
            pending = PendingMenuAction.DELETE_FIRST
        })
    }

    AppDialog(
        show = pending != null,
        title = when (pending) {
            PendingMenuAction.WRITE_REBOOT -> "确认是否写入并重启"
            PendingMenuAction.RESTORE -> "确认是否恢复原厂"
            PendingMenuAction.DELETE_FIRST -> "确认是否卸载"
            PendingMenuAction.DELETE_SECOND -> "二次确认"
            PendingMenuAction.TOGGLE_GLOBAL_DOLBY ->
                if (session.globalDolbyEnabled) "确认是否关闭全局杜比" else "确认是否开启全局杜比"
            null -> ""
        },
        onDismissRequest = { if (busyLabel == null) pending = null },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            val body = when (pending) {
                PendingMenuAction.WRITE_REBOOT -> ""
                PendingMenuAction.RESTORE -> ""
                PendingMenuAction.DELETE_FIRST -> ""
                PendingMenuAction.DELETE_SECOND -> "是否卸载"
                PendingMenuAction.TOGGLE_GLOBAL_DOLBY -> ""
                null -> ""
            }
            if (body.isNotEmpty()) {
                Text(
                    text = body,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AppActionTextButton(
                    text = "取消",
                    onClick = { pending = null },
                    modifier = Modifier.weight(1f),
                )
                AppActionButton(
                    onClick = {
                        when (pending) {
                            PendingMenuAction.WRITE_REBOOT -> runAction("正在写入") {
                                session.write(rebootAfter = true)
                                MenuResult("正在重启", "")
                            }
                            PendingMenuAction.RESTORE -> runAction("正在恢复") {
                                session.restoreOriginal()
                                MenuResult(
                                    "恢复成功",
                                    "",
                                    offerReboot = true,
                                )
                            }
                            PendingMenuAction.DELETE_FIRST -> pending = PendingMenuAction.DELETE_SECOND
                            PendingMenuAction.DELETE_SECOND -> runAction("正在卸载") {
                                session.uninstallEverything()
                                MenuResult(
                                    "卸载成功",
                                    "",
                                    offerReboot = true,
                                )
                            }
                            PendingMenuAction.TOGGLE_GLOBAL_DOLBY -> runAction(if (session.globalDolbyEnabled) "正在关闭全局杜比" else "正在开启全局杜比") {
                                val turningOn = !session.globalDolbyEnabled
                                session.setGlobalDolby(turningOn)
                                MenuResult(
                                    if (turningOn) "开启成功" else "关闭成功",
                                    "重启后生效",
                                    offerReboot = true,
                                )
                            }
                            null -> Unit
                        }
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) { Text(if (pending == PendingMenuAction.DELETE_SECOND) "确认卸载" else "确认") }
            }
        }
    }

    AppDialog(show = busyLabel != null, title = busyLabel.orEmpty()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            CircularProgressIndicator(size = 24.dp)
        }
    }

    AppDialog(
        show = result != null,
        title = result?.title.orEmpty(),
        onDismissRequest = { result = null },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            result?.message?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
            if (result?.offerReboot == true) {
                AppActionTextButton(
                    text = "立即重启",
                    onClick = {
                        result = null
                        runAction("正在重启设备") {
                            session.reboot()
                            MenuResult("正在重启", "")
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            AppActionTextButton("关闭", { result = null }, Modifier.fillMaxWidth())
        }
    }
}
