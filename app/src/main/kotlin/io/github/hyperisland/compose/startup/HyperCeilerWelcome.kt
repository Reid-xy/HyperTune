package io.github.hyperisland.compose.startup

import android.content.Context
import android.graphics.Color
import android.view.View
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.hyperisland.R
import io.github.hyperisland.provision.renderengine.GlowController
import io.github.hyperisland.provision.renderengine.RenderViewLayout
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.basic.ArrowRight
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * HyperCeiler 初始设置第一屏的原样移植：
 * - 光晕渲染引擎（GlowController / GlowPainter / RenderViewLayout）与 glow.glsl 原样搬自
 *   HyperCeiler library/provision/renderengine，仅改包名与日志依赖。
 * - 布局结构与 provision_startup_layout.xml 一致：全屏光晕背景 + 居中 logo + 文字 logo +
 *   底部圆形「下一步」按钮。
 * - 仅把图标换成 HyperTune 的图标、名字换成 HyperTune，其他设计不动。
 */
@Composable
internal fun HyperCeilerWelcome(onNext: () -> Unit) {
    val context = LocalContext.current
    Box(modifier = Modifier.fillMaxSize()) {
        // 光晕背景：原样承载 HyperCeiler 的 RenderViewLayout（scale 0.2，黑色底）
        GlowBackdrop(context = context)

        // 前景布局：与 HyperCeiler provision_startup_layout 比例一致（30 / 40 / 20）
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(30f))
            // logo：HyperCeiler 原为 90dp 图标，这里换成 HyperTune 图标
            Image(
                painter = painterResource(id = R.drawable.ic_app_icon),
                contentDescription = null,
                modifier = Modifier.size(90.dp),
                contentScale = ContentScale.Fit,
            )
            Column(
                modifier = Modifier.weight(40f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // 文字 logo：HyperCeiler 用 vector，这里换成文字 HyperTune
                Spacer(Modifier.height(20.dp))
                Text(
                    text = "HyperTune",
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.weight(1f))
                // 圆形下一步按钮：HyperCeiler 原为 provision_next 白色实心圆 + 箭头，70dp
                Box(
                    modifier = Modifier
                        .size(70.dp)
                        .clip(CircleShape)
                        .background(MiuixTheme.colorScheme.primary)
                        .clickable(onClick = onNext),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = MiuixIcons.Basic.ArrowRight,
                        contentDescription = "下一步",
                        modifier = Modifier.size(24.dp),
                        tint = MiuixTheme.colorScheme.onPrimary,
                    )
                }
                Spacer(Modifier.height(16.dp))
            }
            Spacer(Modifier.weight(20f))
        }
    }
}

@Composable
private fun GlowBackdrop(context: Context) {
    val holder = remember { GlowHolder(context) }
    DisposableEffect(Unit) {
        onDispose { holder.stop() }
    }
    AndroidView(
        factory = { holder.view },
        modifier = Modifier.fillMaxSize(),
    )
}

private class GlowHolder(context: Context) {
    // 原版：mRenderViewLayout.attachView(mGlowEffectView, 0.2f, -16777216 /* 黑 */)
    val view: RenderViewLayout = RenderViewLayout(context).apply {
        attachView(View(context), 0.2f, Color.parseColor("#FF000000"))
    }
    private val controller = GlowController(view)

    init {
        view.post { controller.start(true) }
    }

    fun stop() = controller.stop()
}
