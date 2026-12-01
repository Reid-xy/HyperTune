package io.github.hyperisland.compose.navigation

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.hyperisland.compose.backend.BackupRestoreSheet
import io.github.hyperisland.compose.backend.BackendLoadingGate
import io.github.hyperisland.compose.backend.LocalTunerSession
import io.github.hyperisland.compose.backend.TunerSession
import io.github.hyperisland.compose.component.BarBackdropContent
import io.github.hyperisland.compose.component.BarBlurHost
import io.github.hyperisland.compose.component.LiquidGlassNavigationBar
import io.github.hyperisland.compose.component.LocalRootBottomBarPadding
import io.github.hyperisland.compose.component.barBackdrop
import io.github.hyperisland.compose.page.AboutPage
import io.github.hyperisland.compose.page.EqPage
import io.github.hyperisland.compose.page.EqState
import io.github.hyperisland.compose.page.TunerPage
import io.github.hyperisland.compose.page.TunerState
import io.github.hyperisland.compose.startup.SetupStore
import io.github.hyperisland.compose.theme.LocalNavigationBarGlassSettings
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.NavigationItem
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Info
import top.yukonga.miuix.kmp.icon.extended.Music
import top.yukonga.miuix.kmp.icon.extended.Tune
import kotlin.math.abs

/** 单根玻璃采样链；HorizontalPager 的连续进度同时驱动页面视差和底栏液态指示器。 */
@Composable
internal fun TunerApp(store: SetupStore, onExit: () -> Unit) {
    val context = LocalContext.current
    val tunerState = remember { TunerState() }
    val eqState = remember { EqState() }
    val session = remember(store, tunerState, eqState) {
        TunerSession(context, store, tunerState, eqState)
    }
    var showBackupRestore by remember { mutableStateOf(false) }
    LaunchedEffect(session) { session.initialize() }
    if (!session.initialized) {
        BackendLoadingGate(session = session, onExit = onExit)
        return
    }
    val items = remember {
        listOf(
            NavigationItem(icon = MiuixIcons.Music, label = "均衡器"),
            NavigationItem(icon = MiuixIcons.Tune, label = "音效"),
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

    CompositionLocalProvider(LocalTunerSession provides session) {
        BarBlurHost(captureForEffects = true, captureForGlass = false) {
        Box(modifier = Modifier.fillMaxSize()) {
            BarBackdropContent(
                modifier = Modifier.fillMaxSize(),
                shareWallpaperWithChildPages = true,
            ) {
                CompositionLocalProvider(LocalRootBottomBarPadding provides bottomBarSpace) {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxSize(),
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
                                0 -> EqPage(state = eqState)
                                1 -> TunerPage(state = tunerState)
                                2 -> AboutPage(onOpenBackupRestore = { showBackupRestore = true })
                            }
                        }
                    }
                }
            }
            Box(modifier = Modifier.align(Alignment.BottomCenter)) {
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
                    enabled = true,
                )
            }
        }
        }
        if (showBackupRestore) {
            BackupRestoreSheet(
                session = session,
                onDismiss = { showBackupRestore = false },
            )
        }
    }
}
