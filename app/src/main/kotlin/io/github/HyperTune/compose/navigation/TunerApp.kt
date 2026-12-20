package io.github.HyperTune.compose.navigation

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.HyperTune.compose.backend.LocalTunerSession
import io.github.HyperTune.compose.backend.PresetManagerSheet
import io.github.HyperTune.compose.backend.TunerSession
import io.github.HyperTune.compose.component.BarBackdropContent
import io.github.HyperTune.compose.component.BarBlurHost
import io.github.HyperTune.compose.component.LAYER_EXIT_DURATION
import io.github.HyperTune.compose.component.LiquidGlassNavigationBar
import io.github.HyperTune.compose.component.LocalRootBottomBarPadding
import io.github.HyperTune.compose.component.PredictiveNavigationBackHandler
import io.github.HyperTune.compose.component.PredictiveNavigationBackdrop
import io.github.HyperTune.compose.component.PredictiveNavigationLayer
import io.github.HyperTune.compose.component.barBackdrop
import io.github.HyperTune.compose.component.predictiveNavigationBackground
import io.github.HyperTune.compose.component.rememberPredictiveNavigationLayerState
import io.github.HyperTune.compose.component.requiresBackdropCapture
import io.github.HyperTune.compose.page.AboutPage
import io.github.HyperTune.compose.page.LocalOpenPresets
import io.github.HyperTune.compose.page.AdvancedPage
import io.github.HyperTune.compose.page.MbdrcDetailPage
import io.github.HyperTune.compose.page.BassDetailPage
import io.github.HyperTune.compose.page.BassEnhancerDetailPage
import io.github.HyperTune.compose.page.VirtualBassDetailPage
import io.github.HyperTune.compose.page.VirtualBassMixDetailPage
import io.github.HyperTune.compose.page.EqPage
import io.github.HyperTune.compose.page.SpeakerCorrectionPage
import io.github.HyperTune.compose.page.EqState
import io.github.HyperTune.compose.page.ProfileDetailPage
import io.github.HyperTune.compose.page.RegulatorChild
import io.github.HyperTune.compose.page.RegulatorChildDetailPage
import io.github.HyperTune.compose.page.RegulatorDetailPage
import io.github.HyperTune.compose.page.VirtualizerDetailPage
import io.github.HyperTune.compose.page.TunerPage
import io.github.HyperTune.compose.page.TunerState
import io.github.HyperTune.compose.startup.SetupStore
import io.github.HyperTune.compose.theme.LocalNavigationBarGlassSettings
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.NavigationItem
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Info
import top.yukonga.miuix.kmp.icon.extended.Layers
import top.yukonga.miuix.kmp.icon.extended.Music
import top.yukonga.miuix.kmp.icon.extended.Tune
import kotlin.math.abs

/**
 * 详情页目标，按三级导航层级分类（与 HyperIsland AppShell 的 detail / nested / extension 三层对应）：
 * - 一级 detail（从主 pager 打开）：Profile / Regulator / Bass / Mbdrc
 * - 二级 nested（从一级页打开）：RegulatorChildPage / BassEnhancer / VirtualBass
 * - 三级 extension（从二级页打开）：VirtualBassMix
 */
private sealed interface DetailTarget {
    // 一级 detail
    data class Profile(val index: Int) : DetailTarget
    data object Regulator : DetailTarget
    data object Bass : DetailTarget
    data object Mbdrc : DetailTarget
    data object Virtualizer : DetailTarget
    data object SpeakerCorrection : DetailTarget
    // 二级 nested
    data class RegulatorChildPage(val child: RegulatorChild) : DetailTarget
    data object BassEnhancer : DetailTarget
    data object VirtualBass : DetailTarget
    // 三级 extension
    data object VirtualBassMix : DetailTarget
}

/** 单根玻璃采样链；HorizontalPager 的连续进度同时驱动页面视差和底栏液态指示器。 */
@Composable
internal fun TunerApp(
    store: SetupStore,
    onExit: () -> Unit,
    onSessionReady: (TunerSession) -> Unit = {},
) {
    val context = LocalContext.current
    val tunerState = remember { TunerState() }
    val eqState = remember { EqState() }
    val session = remember(store, tunerState) {
        TunerSession(context, store, tunerState)
    }
    DisposableEffect(session) {
        onSessionReady(session)
        onDispose { }
    }
    var showPresetManager by remember { mutableStateOf(false) }

    // ===== 三级导航目标（HyperIsland 三级架构）=====
    var detailTarget by remember { mutableStateOf<DetailTarget?>(null) }
    var nestedTarget by remember { mutableStateOf<DetailTarget?>(null) }
    var extensionTarget by remember { mutableStateOf<DetailTarget?>(null) }
    // 退出动画期间保持最后一个路由，避免 visible 变 false 时内容瞬间消失（HyperIsland renderedXxx）。
    var renderedDetailTarget by remember { mutableStateOf<DetailTarget?>(null) }
    var renderedNestedTarget by remember { mutableStateOf<DetailTarget?>(null) }
    var renderedExtensionTarget by remember { mutableStateOf<DetailTarget?>(null) }

    val detailVisible = detailTarget != null
    val nestedVisible = nestedTarget != null
    val extensionVisible = extensionTarget != null

    // 打开：进入某一级时清空更深的层级。
    fun openDetail(target: DetailTarget) {
        nestedTarget = null
        extensionTarget = null
        renderedDetailTarget = target
        detailTarget = target
    }
    fun openNested(target: DetailTarget) {
        extensionTarget = null
        renderedNestedTarget = target
        nestedTarget = target
    }
    fun openExtension(target: DetailTarget) {
        renderedExtensionTarget = target
        extensionTarget = target
    }
    // 关闭：只关本级（逐级回退）；关闭一级时复位编辑目标。
    fun closeExtension() { extensionTarget = null }
    fun closeNested() {
        nestedTarget = null
        extensionTarget = null
    }
    fun closeDetail() {
        detailTarget = null
        nestedTarget = null
        extensionTarget = null
        tunerState.closeDetail()
    }

    // 三级独立预测返回导航层（HyperIsland AppShell）。声明在 LaunchedEffect 之前供渲染保持使用。
    val detailNavigationState = rememberPredictiveNavigationLayerState()
    val nestedNavigationState = rememberPredictiveNavigationLayerState()
    val extensionNavigationState = rememberPredictiveNavigationLayerState()

    // 渲染保持：layer 完全退出组合后才清掉渲染目标。
    LaunchedEffect(detailVisible, detailNavigationState.isLayerComposed) {
        if (!detailVisible && !detailNavigationState.isLayerComposed) renderedDetailTarget = null
    }
    LaunchedEffect(nestedVisible, nestedNavigationState.isLayerComposed) {
        if (!nestedVisible && !nestedNavigationState.isLayerComposed) renderedNestedTarget = null
    }
    LaunchedEffect(extensionVisible, extensionNavigationState.isLayerComposed) {
        if (!extensionVisible && !extensionNavigationState.isLayerComposed) renderedExtensionTarget = null
    }

    // 后台初始化会话；主页不再被冷启动加载页阻塞。
    LaunchedEffect(session) { session.initialize() }
    val items = remember {
        listOf(
            NavigationItem(icon = MiuixIcons.Music, label = "均衡器"),
            NavigationItem(icon = MiuixIcons.Tune, label = "音效"),
            NavigationItem(icon = MiuixIcons.Layers, label = "高级"),
            NavigationItem(icon = MiuixIcons.Info, label = "关于"),
        )
    }
    val pagerState = rememberPagerState(pageCount = { items.size })
    val animationScope = rememberCoroutineScope()
    val pageProgress by remember(pagerState) {
        derivedStateOf {
            (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                .coerceIn(0f, (items.size - 1).toFloat())
        }
    }
    val pagerSpring = spring<Float>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow,
    )
    val glass = LocalNavigationBarGlassSettings.current
    val navigationBarInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomBarSpace = 88.dp + navigationBarInset

    // 位移百分比沿用 HyperIsland 默认值（50）；本项目不涉及该项设置，故用默认值。
    val predictiveBackMaxTranslation = 50L
    val rootNavigationState = detailNavigationState

    // 底栏下移（HyperIsland AppShell 设计）：进详情页时底栏平移自身高度并淡出，
    // 返回手势激活时提前恢复。progress 0=显示、1=完全移出。
    val bottomBarHidden = detailVisible
    val bottomBarProgress = remember { Animatable(0f) }
    var bottomBarComposed by remember { mutableStateOf(true) }
    LaunchedEffect(bottomBarHidden, rootNavigationState.isBackActive) {
        if (rootNavigationState.isBackActive) {
            bottomBarComposed = true
        } else {
            if (!bottomBarHidden) bottomBarComposed = true
            bottomBarProgress.animateTo(
                if (bottomBarHidden) 1f else 0f,
                tween(
                    if (bottomBarHidden) BOTTOM_BAR_ENTER_DURATION else LAYER_EXIT_DURATION,
                    easing = FastOutSlowInEasing,
                ),
            )
            if (bottomBarHidden) bottomBarComposed = false
        }
    }

    // 物理返回键：三级各自独立、逐级互斥，只有最内层响应，返回只回退一层。
    PredictiveNavigationBackHandler(
        visible = detailVisible,
        enabled = detailVisible && !nestedVisible,
        state = detailNavigationState,
        maxTranslationPercent = predictiveBackMaxTranslation,
        onDismiss = { closeDetail() },
        additionalCommitAnimation = { duration, easing ->
            bottomBarProgress.animateTo(0f, tween(duration, easing = easing))
        },
    )
    PredictiveNavigationBackHandler(
        visible = nestedVisible,
        enabled = nestedVisible && !extensionVisible,
        state = nestedNavigationState,
        maxTranslationPercent = predictiveBackMaxTranslation,
        onDismiss = { closeNested() },
    )
    PredictiveNavigationBackHandler(
        visible = extensionVisible,
        enabled = extensionVisible,
        state = extensionNavigationState,
        maxTranslationPercent = predictiveBackMaxTranslation,
        onDismiss = { closeExtension() },
    )

    CompositionLocalProvider(
        LocalTunerSession provides session,
        LocalOpenPresets provides { showPresetManager = true },
    ) {
        BarBlurHost(
            captureForEffects = true,
            captureForGlass = false,
        ) {
        Box(modifier = Modifier.fillMaxSize()) {
            BarBackdropContent(
                modifier = Modifier.fillMaxSize(),
                showWallpaper = false,
                shareWallpaperWithChildPages = true,
            ) {
                // 主页背景随详情页返回手势做视差回退（HyperIsland predictiveNavigationBackground）。
                Box(modifier = Modifier.fillMaxSize().predictiveNavigationBackground(rootNavigationState)) {
                CompositionLocalProvider(LocalRootBottomBarPadding provides bottomBarSpace) {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxSize(),
                        // 移除左右滑动切页，仅通过底栏 tab 点击切换
                        userScrollEnabled = false,
                        flingBehavior = PagerDefaults.flingBehavior(
                            state = pagerState,
                            snapAnimationSpec = pagerSpring,
                        ),
                    ) { page ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    val offset = (
                                        pagerState.currentPage - page + pagerState.currentPageOffsetFraction
                                        ).coerceIn(-1f, 1f)
                                    val distance = abs(offset)
                                    translationX = -size.width * offset * 0.035f
                                    alpha = 1f - distance * 0.08f
                                    scaleX = 1f - distance * 0.025f
                                    scaleY = 1f - distance * 0.025f
                                },
                        ) {
                            when (page) {
                                0 -> EqPage(state = eqState, tunerState = tunerState)
                                1 -> TunerPage(
                                    state = tunerState,
                                    onOpenProfile = { openDetail(DetailTarget.Profile(it)) },
                                )
                                2 -> AdvancedPage(
                                    state = tunerState,
                                    onOpenRegulator = { openDetail(DetailTarget.Regulator) },
                                    onOpenBass = { openDetail(DetailTarget.Bass) },
                                    onOpenMbdrc = { openDetail(DetailTarget.Mbdrc) },
                                    onOpenVirtualizer = { openDetail(DetailTarget.Virtualizer) },
                                    onOpenSpeakerCorrection = { openDetail(DetailTarget.SpeakerCorrection) },
                                )
                                3 -> AboutPage()
                            }
                        }
                    }
                }
                }
            }

            // ===== 分层导航渲染 =====
            // 每一级页面都放在父级 PredictiveNavigationLayer 的 overlayContent 中：
            // overlay 位于父级 AnimatedVisibility/graphicsLayer 之外，因此父级的
            // predictive-back 缩放和裁剪不会传递到更深层页面。各层仍保留自己的
            // BarBlurHost，以便下一级背景效果采样当前页面，而不是采样自身。
            PredictiveNavigationBackdrop(
                state = detailNavigationState,
                modifier = Modifier.fillMaxSize(),
            )
            BarBlurHost(
                captureForEffects = nestedNavigationState.requiresBackdropCapture(nestedVisible),
                preserveWallpaperAtEdges = true,
            ) {
                PredictiveNavigationLayer(
                    visible = detailVisible,
                    state = detailNavigationState,
                    backgroundState = nestedNavigationState,
                    maxTranslationPercent = predictiveBackMaxTranslation,
                    overlayContent = {
                        // ===== 二级 nested 层：位于 Detail 的 graphicsLayer 之外 =====
                        PredictiveNavigationBackdrop(
                            state = nestedNavigationState,
                            modifier = Modifier.fillMaxSize(),
                        )
                        BarBlurHost(
                            captureForEffects = extensionNavigationState.requiresBackdropCapture(extensionVisible),
                            preserveWallpaperAtEdges = true,
                        ) {
                            PredictiveNavigationLayer(
                                visible = nestedVisible,
                                state = nestedNavigationState,
                                backgroundState = extensionNavigationState,
                                maxTranslationPercent = predictiveBackMaxTranslation,
                                overlayContent = {
                                    // ===== 三级 extension 层：位于 Nested 的 graphicsLayer 之外 =====
                                    PredictiveNavigationBackdrop(
                                        state = extensionNavigationState,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    PredictiveNavigationLayer(
                                        visible = extensionVisible,
                                        state = extensionNavigationState,
                                        maxTranslationPercent = predictiveBackMaxTranslation,
                                    ) {
                                        when (renderedExtensionTarget) {
                                            DetailTarget.VirtualBassMix -> VirtualBassMixDetailPage(
                                                state = tunerState,
                                                onBack = { closeExtension() },
                                            )
                                            else -> Unit
                                        }
                                    }
                                },
                            ) {
                                // 只捕获二级页面本身；三级页面不进入此捕获内容。
                                BarBackdropContent(
                                    modifier = Modifier.fillMaxSize(),
                                    showWallpaper = false,
                                ) {
                                    when (val target = renderedNestedTarget) {
                                        is DetailTarget.RegulatorChildPage -> RegulatorChildDetailPage(
                                            child = target.child,
                                            state = tunerState,
                                            onBack = { closeNested() },
                                        )
                                        DetailTarget.BassEnhancer -> BassEnhancerDetailPage(
                                            state = tunerState,
                                            onBack = { closeNested() },
                                        )
                                        DetailTarget.VirtualBass -> VirtualBassDetailPage(
                                            state = tunerState,
                                            onBack = { closeNested() },
                                            onOpenMix = { openExtension(DetailTarget.VirtualBassMix) },
                                        )
                                        else -> Unit
                                    }
                                }
                            }
                        }
                    },
                ) {
                    // 一级详情页面独立捕获。预测返回遮罩在捕获层外，避免 textureBlur
                    // 对包含自身的 LayerBackdrop 重复采样。
                    BarBackdropContent(
                        modifier = Modifier.fillMaxSize(),
                        showWallpaper = false,
                    ) {
                        when (val target = renderedDetailTarget) {
                            is DetailTarget.Profile -> ProfileDetailPage(
                                state = tunerState,
                                profileIndex = target.index,
                                onBack = { closeDetail() },
                            )
                            DetailTarget.Regulator -> RegulatorDetailPage(
                                state = tunerState,
                                onBack = { closeDetail() },
                                onOpenChild = { openNested(DetailTarget.RegulatorChildPage(it)) },
                            )
                            DetailTarget.Bass -> BassDetailPage(
                                state = tunerState,
                                onBack = { closeDetail() },
                                onOpenEnhancer = { openNested(DetailTarget.BassEnhancer) },
                                onOpenVirtualBass = { openNested(DetailTarget.VirtualBass) },
                            )
                            DetailTarget.Mbdrc -> MbdrcDetailPage(
                                state = tunerState,
                                onBack = { closeDetail() },
                            )
                            DetailTarget.Virtualizer -> VirtualizerDetailPage(
                                state = tunerState,
                                onBack = { closeDetail() },
                            )
                            DetailTarget.SpeakerCorrection -> SpeakerCorrectionPage(
                                state = tunerState,
                                onBack = { closeDetail() },
                            )
                            else -> Unit
                        }
                    }
                }
            }

            // 底栏进详情页时下移 + 淡出（HyperIsland 设计），返回手势激活时提前恢复。
            if (bottomBarComposed) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .graphicsLayer {
                            translationY = size.height * bottomBarProgress.value
                            alpha = 1f - bottomBarProgress.value
                        },
                ) {
                    LiquidGlassNavigationBar(
                        selectedIndex = pagerState.currentPage,
                        pageProgress = pageProgress,
                        onTabSelected = { index ->
                            animationScope.launch {
                                pagerState.animateScrollToPage(
                                    page = index,
                                    animationSpec = pagerSpring,
                                )
                            }
                        },
                        items = items,
                        backdrop = barBackdrop(),
                        blurRadius = glass.blurRadiusDp,
                        tintStrength = glass.tintStrength,
                        enabled = !detailVisible,
                    )
                }
            }

        }
        }
        if (showPresetManager) {
            PresetManagerSheet(session = session, onDismiss = { showPresetManager = false })
        }
    }
}

private const val BOTTOM_BAR_ENTER_DURATION = 300
