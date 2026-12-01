package io.github.hyperisland.compose.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

/**
 * 蓝 + 白 主题外壳。
 *
 * 仅承载主题与 LiquidGlass 所需的 CompositionLocal，
 * 顶/底栏的玻璃材质参数保持 HyperIsland 原样（导航栏玻璃默认开启、界面玻璃默认值），
 * 不引入壁纸系统 —— 蓝白渐变作为页面内容绘制，由 BarBlurHost 捕获后供玻璃采样。
 */
@Composable
internal fun DeepSeekTunerTheme(content: @Composable () -> Unit) {
    val controller = ThemeController(
        colorSchemeMode = ColorSchemeMode.Light,
        keyColor = Color(0xFF1E88E5),
    )
    CompositionLocalProvider(
        LocalGlassEffectsEnabled provides true,
        LocalTopBarGlassEnabled provides true,
        LocalUiGlassSettings provides UiGlassSettings(),
        LocalNavigationBarGlassSettings provides UiGlassSettings(enabled = true),
        LocalCardGlassSettings provides UiGlassSettings(enabled = false),
        LocalAppWallpaper provides null,
    ) {
        MiuixTheme(controller = controller, content = content)
    }
}
