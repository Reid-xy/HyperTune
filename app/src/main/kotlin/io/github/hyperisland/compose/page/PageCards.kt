package io.github.hyperisland.compose.page

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.hyperisland.compose.component.AppCard
import io.github.hyperisland.compose.component.SettingsItemMargin
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.basic.ArrowRight
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 全应用统一的卡片外框：可选左上角小标题；四周均匀蓝色柔光 + 1dp 白到浅蓝渐变描边。
 */
@Composable
internal fun PageCard(
    label: String? = null,
    cornerRadius: Dp = 18.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(cornerRadius)
    Column(modifier = Modifier.fillMaxWidth()) {
        if (label != null) {
            Text(
                text = label,
                modifier = Modifier.padding(start = 18.dp, bottom = 8.dp),
                color = Color(0xFF8A8A8E),
                fontSize = 13.sp,
                lineHeight = 18.sp,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 1.dp)
                // 四周光晕：ambient 不按光源偏移，四边等量扩散。
                .shadow(
                    elevation = 18.dp,
                    shape = shape,
                    clip = false,
                    ambientColor = Color(0x333B71CA),
                    spotColor = Color(0x1F2F6BD8),
                )
                .shadow(
                    elevation = 6.dp,
                    shape = shape,
                    clip = false,
                    ambientColor = Color(0x2E3B71CA),
                    spotColor = Color.Transparent,
                ),
        ) {
            AppCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = cornerRadius,
                insideMargin = PaddingValues(0.dp),
                content = content,
            )
            // 边缘立体感：顶部近白、底部浅蓝的 1dp 渐变描边。
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .border(
                        width = 1.dp,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color(0xFFFFFFFF),
                                Color(0xFFF2F6FD),
                                Color(0xFFD3E2F7),
                            ),
                        ),
                        shape = shape,
                    ),
            )
        }
    }
}

/** 信息行：上方数值、下方浅灰标签，用于设备参数这类「只读」数据。 */
@Composable
internal fun InfoRow(
    value: String,
    label: String,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = value,
                fontSize = 17.sp,
                lineHeight = 22.sp,
                color = MiuixTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.size(height = 2.dp, width = 0.dp))
            Text(
                text = label,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = Color(0xFF8A8A8E),
            )
        }
        trailing?.invoke()
    }
}

/** 可点行：标题 + 可选摘要 + 可选右值 + 箭头，和 HyperCeiler 的列表项同一套结构。 */
@Composable
internal fun ActionRow(
    title: String,
    summary: String? = null,
    value: String? = null,
    onClick: () -> Unit,
) {
    BasicComponent(
        modifier = Modifier.fillMaxWidth(),
        title = title,
        summary = summary,
        endActions = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (value != null) {
                    Text(
                        text = value,
                        fontSize = MiuixTheme.textStyles.body2.fontSize,
                        color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Icon(
                    imageVector = MiuixIcons.Basic.ArrowRight,
                    contentDescription = null,
                    modifier = Modifier.size(width = 10.dp, height = 16.dp),
                    tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                )
            }
        },
        insideMargin = SettingsItemMargin,
        onClick = onClick,
    )
}

/** 纯展示行：没有点击、没有箭头，右值直接贴着右边。 */
@Composable
internal fun ValueRow(
    title: String,
    value: String,
    summary: String? = null,
) {
    BasicComponent(
        modifier = Modifier.fillMaxWidth(),
        title = title,
        summary = summary,
        endActions = {
            Text(
                text = value,
                fontSize = MiuixTheme.textStyles.body2.fontSize,
                color = MiuixTheme.colorScheme.onSurfaceVariantActions,
            )
        },
        insideMargin = SettingsItemMargin,
    )
}

/** 卡片内的细分隔线，用于一个卡片塞多行时区分条目。 */
@Composable
internal fun CardDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp)
            .height(0.6.dp)
            .background(Color(0x14000000)),
    )
}
