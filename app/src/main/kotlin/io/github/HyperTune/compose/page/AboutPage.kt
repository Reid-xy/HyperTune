package io.github.HyperTune.compose.page

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.HyperTune.BuildConfig
import io.github.HyperTune.R
import io.github.HyperTune.compose.backend.AppUpdateChecker
import io.github.HyperTune.compose.backend.UpdateCheckResult
import io.github.HyperTune.compose.component.AppActionTextButton
import io.github.HyperTune.compose.component.AppCard
import io.github.HyperTune.compose.component.AppDialog
import io.github.HyperTune.compose.component.BarBackdropContent
import io.github.HyperTune.compose.component.BarBlurHost
import io.github.HyperTune.compose.component.LocalRootBottomBarPadding
import io.github.HyperTune.compose.component.PageTopAppBar
import io.github.HyperTune.compose.component.SectionTitle
import io.github.HyperTune.compose.component.SettingsAction
import io.github.HyperTune.compose.component.SettingsActionWithArrow
import io.github.HyperTune.compose.component.WallpaperCardHost
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.basic.ArrowRight
import top.yukonga.miuix.kmp.icon.extended.Backup
import top.yukonga.miuix.kmp.icon.extended.Community
import top.yukonga.miuix.kmp.icon.extended.Link
import top.yukonga.miuix.kmp.icon.extended.Update
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/** 最后一页：版式与动效移植自 HyperTune AboutPage（全屏 Hero + 渐隐动画背景 + 分组卡片）。 */
@Composable
internal fun AboutPage(onOpenBackupRestore: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var checkingUpdate by remember { mutableStateOf(false) }
    var updateResult by remember { mutableStateOf<UpdateCheckResult?>(null) }
    var showNoChannel by remember { mutableStateOf(false) }
    val status by produceState(initialValue = DeviceStatus(), context) {
        value = loadDeviceStatus(context)
    }
    val listState = rememberLazyListState()
    // 顶栏体系：与其他页同款液态玻璃顶栏 + 滚动折叠；标题显示项目名。
    val scrollBehavior = MiuixScrollBehavior()
    var topBarHeightPx by remember { mutableIntStateOf(0) }
    val screenHeight = LocalConfiguration.current.screenHeightDp.dp
    val density = LocalDensity.current
    val heroHeight = screenHeight * HERO_HEIGHT_FRACTION
    val heroHeightPx = with(density) { heroHeight.toPx() }
    val backgroundFadeDistance = with(density) { 389.dp.toPx() }
    val logoFadeStart = heroHeightPx * 0.25f
    val logoFadeDistance = heroHeightPx * 0.35f
    val scrollOffset by remember(listState, heroHeightPx) {
        derivedStateOf {
            if (listState.firstVisibleItemIndex > 0) {
                heroHeightPx
            } else {
                listState.firstVisibleItemScrollOffset.toFloat()
            }
        }
    }
    val reachedListEnd by remember(listState) {
        derivedStateOf {
            !listState.canScrollForward &&
                (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)
        }
    }
    val backgroundAlpha = if (reachedListEnd) {
        0f
    } else {
        1f - (scrollOffset / backgroundFadeDistance).coerceIn(0f, 1f)
    }
    val logoProgress = if (reachedListEnd) {
        1f
    } else {
        ((scrollOffset - logoFadeStart) / logoFadeDistance).coerceIn(0f, 1f)
    }
    val logoAlpha = 1f - logoProgress
    val logoScale = 1f - logoProgress * 0.1f
    val animationTime = rememberAboutAnimationTime(true)
    val gradientColors = animatedGradientColors(animationTime)

    BarBlurHost {
        Box(modifier = Modifier.fillMaxSize()) {
            BarBackdropContent(modifier = Modifier.fillMaxSize(), showWallpaper = false) {
                WallpaperCardHost(modifier = Modifier.fillMaxSize()) {
                    AnimatedAboutBackground(
                        animationTime = animationTime,
                        colors = gradientColors,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(heroHeight + 180.dp)
                            .alpha(backgroundAlpha)
                            .graphicsLayer {
                                compositingStrategy = CompositingStrategy.Offscreen
                                translationY = -listState.firstVisibleItemScrollOffset * 0.12f
                            },
                    )
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .overScrollVertical()
                            .nestedScroll(scrollBehavior.nestedScrollConnection),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            top = 0.dp,
                            end = 16.dp,
                            bottom = 28.dp + LocalRootBottomBarPadding.current,
                        ),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                item {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Spacer(Modifier.height(heroHeight + 16.dp))
                        // 开发者放第一（用户指定顺序）
                        SectionTitle("开发者")
                        DeveloperCard()
                    }
                }
                item {
                    // 设备信息放第二（主页移除后移到此处，版式同 HyperCeiler）
                    AppCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 4.dp),
                        ) {
                            Text(
                                text = status.model,
                                fontSize = 26.sp,
                                lineHeight = 32.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                        }
                        InfoRow(value = status.model, label = "设备型号")
                        InfoRow(value = status.androidVersion, label = "Android 版本")
                        InfoRow(value = status.osVersion, label = "OS 版本")
                        Spacer(Modifier.height(10.dp))
                    }
                }
                item {
                    SectionTitle("讨论")
                    AppCard(modifier = Modifier.fillMaxWidth()) {
                        SettingsAction(
                            title = "Telegram",
                            icon = MiuixIcons.Community,
                            summary = "HyperTune",
                            endIcon = MiuixIcons.Link,
                            endIconSize = 26.dp,
                        ) {
                            showNoChannel = true
                        }
                    }
                }
                item {
                    SectionTitle("模块")
                    AppCard(modifier = Modifier.fillMaxWidth()) {
                        SettingsActionWithArrow(
                            title = "备份与恢复",
                            icon = MiuixIcons.Backup,
                            onClick = onOpenBackupRestore,
                        )
                        SettingsActionWithArrow(
                            title = "检查更新",
                            icon = MiuixIcons.Update,
                            enabled = !checkingUpdate,
                            onClick = {
                                if (checkingUpdate) return@SettingsActionWithArrow
                                scope.launch {
                                    checkingUpdate = true
                                    updateResult = null
                                    updateResult = try {
                                        AppUpdateChecker.check(BuildConfig.VERSION_NAME)
                                    } catch (error: Exception) {
                                        UpdateCheckResult(
                                            "检查更新失败：${error.message ?: error.javaClass.simpleName}\n请检查网络后重试；这不是“已是最新”的提示。",
                                        )
                                    } finally {
                                        checkingUpdate = false
                                    }
                                }
                            },
                        )
                    }
                }
                item {
                    SectionTitle("项目")
                    AppCard(modifier = Modifier.fillMaxWidth()) {
                        SettingsAction(
                            title = "GitHub",
                            summary = "Reid-xy/HyperTune",
                            endIcon = MiuixIcons.Link,
                            endIconSize = 26.dp,
                        ) {
                            context.openUrl(GITHUB_URL)
                        }
                        SettingsAction(
                            title = "用户协议",
                            endIcon = MiuixIcons.Link,
                            endIconSize = 26.dp,
                        ) {
                            context.openUrl(USER_AGREEMENT_URL)
                        }
                        SettingsAction(
                            title = "隐私政策",
                            endIcon = MiuixIcons.Link,
                            endIconSize = 26.dp,
                        ) {
                            context.openUrl(PRIVACY_URL)
                        }
                    }
                }
            }
                    AboutHero(
                        logoAlpha = logoAlpha,
                        logoScale = logoScale,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .height(heroHeight)
                            .padding(horizontal = 16.dp),
                    )
                }
            }
            // 顶栏位于 BarBackdropContent 之外，避免液态玻璃采样自身形成采样环。
            // 与其他两页同款：项目名 + 滚动折叠 + 模糊背景 + 全局菜单按钮。
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { measured ->
                        if (topBarHeightPx == 0) topBarHeightPx = measured.height
                    },
            ) {
                PageTopAppBar(
                    title = "HyperTune",
                    largeTitle = "HyperTune",
                    scrollBehavior = scrollBehavior,
                    actions = { MenuAction() },
                )
            }
        }
    }

    AppDialog(show = checkingUpdate, title = "检查更新") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            CircularProgressIndicator(size = 24.dp)
            Text("正在检查更新")
        }
    }
    AppDialog(
        show = updateResult != null,
        title = "检查更新",
        onDismissRequest = { updateResult = null },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(
                text = updateResult?.message.orEmpty(),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            updateResult?.releaseUrl?.let { url ->
                AppActionTextButton(
                    text = "查看更新",
                    onClick = { context.openUrl(url) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            AppActionTextButton(
                text = "关闭",
                onClick = { updateResult = null },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    AppDialog(
        show = showNoChannel,
        title = "讨论",
        onDismissRequest = { showNoChannel = false },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(
                text = "HyperTune暂未拥有官方频道",
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            AppActionTextButton(
                text = "关闭",
                onClick = { showNoChannel = false },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun AboutHero(
    logoAlpha: Float,
    logoScale: Float,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Column(
            modifier = Modifier.graphicsLayer {
                alpha = logoAlpha
                scaleX = logoScale
                scaleY = logoScale
            },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            HyperTuneIcon(
                modifier = Modifier
                    .size(88.dp)
                    .clip(RoundedCornerShape(24.dp)),
            )
            Spacer(Modifier.height(20.dp))
            Text(
                text = "HyperTune",
                fontSize = 30.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color(0xFF243B8F),
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = "${BuildConfig.VERSION_NAME}(${BuildConfig.VERSION_CODE})",
                fontSize = 15.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}

@Composable
private fun DeveloperCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    AppCard(
        modifier = modifier.fillMaxWidth(),
        onClick = { context.openDeveloper() },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                painter = painterResource(id = R.drawable.developer_avatar),
                contentDescription = "Reid-xy",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .border(2.dp, Color.White.copy(alpha = 0.68f), CircleShape),
            )
            Column(modifier = Modifier.padding(start = 14.dp)) {
                Text(
                    text = "Reid-xy",
                    fontSize = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                Text(
                    text = "GitHub",
                    modifier = Modifier.padding(top = 1.dp),
                    fontSize = 14.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            Spacer(Modifier.weight(1f))
            Icon(
                imageVector = MiuixIcons.Basic.ArrowRight,
                contentDescription = null,
                modifier = Modifier.size(width = 10.dp, height = 16.dp),
                tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
            )
        }
    }
}

@Composable
private fun AnimatedAboutBackground(
    animationTime: Float,
    colors: List<Color>,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        drawAboutGradientField(
            animationTime = animationTime,
            colors = colors,
            fieldSize = size,
            sampleOrigin = Offset.Zero,
        )
        drawRect(
            brush = Brush.verticalGradient(
                colorStops = arrayOf(
                    0f to Color.White,
                    0.68f to Color.White,
                    1f to Color.Transparent,
                ),
            ),
            blendMode = BlendMode.DstIn,
        )
    }
}

private fun DrawScope.drawAboutGradientField(
    animationTime: Float,
    colors: List<Color>,
    fieldSize: Size,
    sampleOrigin: Offset,
    blendMode: BlendMode = BlendMode.SrcOver,
) {
    val strengthenedColors = colors.map(::strengthenGradientColor)
    val radius = fieldSize.maxDimension * 0.62f
    val motionTime = animationTime * BACKGROUND_SPEED
    drawRect(
        brush = Brush.linearGradient(
            colors = strengthenedColors.map { it.copy(alpha = 0.58f) },
            start = Offset(-sampleOrigin.x, -sampleOrigin.y),
            end = Offset(
                fieldSize.width - sampleOrigin.x,
                fieldSize.height - sampleOrigin.y,
            ),
        ),
        blendMode = blendMode,
    )
    val centers = listOf(
        Offset(
            x = fieldSize.width * (0.18f + 0.10f * sin(motionTime)),
            y = fieldSize.height * (0.20f + 0.08f * cos(motionTime * 0.8f)),
        ),
        Offset(
            x = fieldSize.width * (0.82f + 0.10f * cos(motionTime * 0.9f)),
            y = fieldSize.height * (0.78f + 0.10f * sin(motionTime * 0.7f)),
        ),
        Offset(
            x = fieldSize.width * (0.22f + 0.12f * cos(motionTime * 0.65f)),
            y = fieldSize.height * (0.80f + 0.08f * sin(motionTime * 0.85f)),
        ),
        Offset(
            x = fieldSize.width * (0.80f + 0.12f * sin(motionTime * 0.72f)),
            y = fieldSize.height * (0.20f + 0.08f * cos(motionTime * 0.62f)),
        ),
    )
    centers.forEachIndexed { index, globalCenter ->
        val color = strengthenedColors[index]
        val localCenter = globalCenter - sampleOrigin
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(color.copy(alpha = 0.88f), color.copy(alpha = 0f)),
                center = localCenter,
                radius = radius,
            ),
            center = localCenter,
            radius = radius,
            blendMode = blendMode,
        )
    }
}

@Composable
private fun rememberAboutAnimationTime(running: Boolean): Float {
    var animationTime by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        var previousFrame = 0L
        while (true) {
            withFrameNanos { frameTime ->
                if (previousFrame != 0L) {
                    val deltaSeconds = (frameTime - previousFrame) / 1_000_000_000f
                    animationTime += deltaSeconds
                }
                previousFrame = frameTime
            }
        }
    }
    return animationTime
}

private fun strengthenGradientColor(color: Color): Color {
    val average = (color.red + color.green + color.blue) / 3f
    val saturation = 1.18f
    val brightnessOffset = 0.015f
    return Color(
        red = (average + (color.red - average) * saturation - brightnessOffset).coerceIn(0f, 1f),
        green = (average + (color.green - average) * saturation - brightnessOffset).coerceIn(0f, 1f),
        blue = (average + (color.blue - average) * saturation - brightnessOffset).coerceIn(0f, 1f),
        alpha = color.alpha,
    )
}

private fun animatedGradientColors(animationTime: Float): List<Color> {
    val segmentValue = animationTime / COLOR_INTERPOLATION_SECONDS
    val segment = floor(segmentValue).toInt() % 4
    val rawProgress = segmentValue - floor(segmentValue)
    val progress = rawProgress * rawProgress * (3f - 2f * rawProgress)
    val start = when (segment) {
        0 -> LightGradientPalettes[1]
        1 -> LightGradientPalettes[0]
        2 -> LightGradientPalettes[1]
        else -> LightGradientPalettes[2]
    }
    val end = when (segment) {
        0 -> LightGradientPalettes[0]
        1 -> LightGradientPalettes[1]
        2 -> LightGradientPalettes[2]
        else -> LightGradientPalettes[1]
    }
    return start.indices.map { index -> lerp(start[index], end[index], progress) }
}

private fun Context.openUrl(url: String) {
    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}

/** 装了 GitHub App 就用 App 直接进开发者主页，否则退回浏览器；全程不阻塞 UI。 */
private fun Context.openDeveloper() {
    val appIntent = runCatching {
        packageManager.getLaunchIntentForPackage(GITHUB_APP_PACKAGE)
    }.getOrNull()
    if (appIntent != null) {
        val deeplink = Intent(Intent.ACTION_VIEW, Uri.parse(DEVELOPER_GITHUB_URL)).apply {
            setPackage(GITHUB_APP_PACKAGE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { deeplink.resolveActivity(packageManager) != null }.getOrDefault(false)) {
            runCatching { startActivity(deeplink) }
            return
        }
        runCatching {
            appIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(appIntent)
        }
        return
    }
    openUrl(DEVELOPER_GITHUB_URL)
}

private const val GITHUB_URL = "https://github.com/Reid-xy/HyperTune"
private const val DEVELOPER_GITHUB_URL = "https://github.com/Reid-xy"
private const val GITHUB_APP_PACKAGE = "com.github.android"
private const val USER_AGREEMENT_URL = "https://github.com/Reid-xy/HyperTune/blob/main/USER_AGREEMENT.md"
private const val PRIVACY_URL = "https://github.com/Reid-xy/HyperTune/blob/main/PRIVACY.md"
private const val BACKGROUND_SPEED = 0.12f
private const val COLOR_INTERPOLATION_SECONDS = 12f
private const val HERO_HEIGHT_FRACTION = 0.60f

/** 蓝色系柔光色板（结构同 HyperTune，色相换为蓝白主题）。 */
private val LightGradientPalettes = listOf(
    listOf(Color(0.90f, 0.94f, 1f), Color(0.84f, 0.90f, 1f), Color(0.73f, 0.82f, 0.99f), Color(0.64f, 0.72f, 0.98f)),
    listOf(Color(0.58f, 0.74f, 1f), Color(0.88f, 0.93f, 1f), Color(0.74f, 0.82f, 1f), Color(0.78f, 0.86f, 0.99f)),
    listOf(Color(0.86f, 0.91f, 0.99f), Color(0.60f, 0.73f, 0.98f), Color(0.92f, 0.95f, 1f), Color(0.56f, 0.69f, 1f)),
)
