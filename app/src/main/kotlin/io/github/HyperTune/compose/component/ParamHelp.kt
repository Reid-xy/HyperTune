package io.github.HyperTune.compose.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 参数说明：标题后跟一个"圆圈里问号"的小图标，点击弹出说明。
 * 说明文案只讲三件事：功能是干什么的、数值调大有什么效果、数值调小有什么效果，
 * 不给出任何"推荐值/标准值"（用户明确要求文档不可作为调参值参考）。
 */
internal data class ParamHelpInfo(
    val purpose: String,
    val higher: String,
    val lower: String,
)

/** 圆圈问号图标，纯 Canvas 绘制圆圈 + 居中问号字符，不依赖任何图标资源。 */
@Composable
private fun QuestionMarkBadge(tint: androidx.compose.ui.graphics.Color) {
    androidx.compose.foundation.layout.Box(
        modifier = Modifier.size(18.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(18.dp)) {
            val strokeWidth = 1.6.dp.toPx()
            val radius = (size.minDimension - strokeWidth) / 2f
            val center = Offset(size.width / 2f, size.height / 2f)
            drawCircle(color = tint, radius = radius, center = center, style = Stroke(width = strokeWidth))
        }
        Text(
            text = "?",
            color = tint,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * 帮助问号入口。放在参数行的 endActions 里（数值左侧）。
 * 点击后弹框说明用途与数值大/小的效果。
 */
@Composable
internal fun ParamHelpButton(info: ParamHelpInfo) {
    var showHelp by remember { mutableStateOf(false) }
    val tint = MiuixTheme.colorScheme.onSurfaceVariantActions

    IconButton(
        onClick = { showHelp = true },
        modifier = Modifier.size(24.dp),
    ) {
        QuestionMarkBadge(tint)
    }

    AppDialog(
        show = showHelp,
        title = "参数说明",
        onDismissRequest = { showHelp = false },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            HelpLine("功能用途", info.purpose)
            HelpLine("数值调大", info.higher)
            HelpLine("数值调小", info.lower)
        }
    }
}

@Composable
private fun HelpLine(label: String, text: String) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            fontSize = MiuixTheme.textStyles.body2.fontSize,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = text,
            color = MiuixTheme.colorScheme.onSurface,
            fontSize = MiuixTheme.textStyles.body2.fontSize,
        )
    }
}

/** 音效页所有参数的说明文案，集中管理，避免散落。 */
internal object ParamHelps {
    val REVERB_SUPPRESSION = ParamHelpInfo(
        purpose = "抑制音乐厅、房间混响带来的拖尾与浑浊感，让声音更干净、定位更清晰。",
        higher = "混响抑制更强，尾音更短、人声与乐器更干脆。",
        lower = "抑制更弱，保留更多空间残响与包围感。",
    )
    val REVERB_AMOUNT = ParamHelpInfo(
        purpose = "控制混响抑制的处理力度。",
        higher = "抑制力度更大，拖尾消除更明显。",
        lower = "力度更轻，声音更自然宽松。",
    )
    val VOLUME_LEVELER = ParamHelpInfo(
        purpose = "自动平衡不同歌曲、片段之间的响度差异，避免忽大忽小。",
        higher = "均衡力度更大，各段响度更一致。",
        lower = "力度更小，保留原曲的动态起伏。",
    )
    val LEVELER_AMOUNT = ParamHelpInfo(
        purpose = "控制音量均衡器的处理强度。",
        higher = "压缩响度差异更激进。",
        lower = "处理更温和，动态保留更多。",
    )
    val LEVELER_IN = ParamHelpInfo(
        purpose = "音量均衡器的输入目标电平，决定进入处理前参考的响度基准。",
        higher = "提高输入目标，弱信号被抬得更多。",
        lower = "降低输入目标，整体更保守。",
    )
    val LEVELER_OUT = ParamHelpInfo(
        purpose = "音量均衡器的输出目标电平，决定处理后统一的响度。",
        higher = "输出更响亮。",
        lower = "输出更轻柔。",
    )
    val HEADPHONE_VIRTUALIZER = ParamHelpInfo(
        purpose = "让双耳扬声器模拟耳机般的声场，扩大听感空间。",
        higher = "虚拟声场更开阔、更接近耳机听感。",
        lower = "虚拟效果更弱，接近原始外放。",
    )
    val SOURCE_DISTANCE = ParamHelpInfo(
        purpose = "设定虚拟声源的远近，影响声场深度与空间感。",
        higher = "声源更远，声场更开阔、包围感更强。",
        lower = "声源更近，声音更贴耳、更集中。",
    )
    val LR_ANGLE = ParamHelpInfo(
        purpose = "调节左右声道的展开角度，改变声像宽度。",
        higher = "声场更宽，左右分离更明显。",
        lower = "声场更窄，声音更靠中间。",
    )
    val HEADPHONE_REVERB = ParamHelpInfo(
        purpose = "为耳机虚拟声场补充混响，营造空间与距离感。",
        higher = "空间残响更多、更开阔。",
        lower = "残响更少、声音更干。",
    )
    val HEADTRACKING = ParamHelpInfo(
        purpose = "让声场随设备朝向变化，转动设备时声像保持相对固定。",
        higher = "开启后声场随头部/设备方向联动。",
        lower = "关闭后声场固定在设备上。",
    )
    val SPEAKER_VIRTUALIZER = ParamHelpInfo(
        purpose = "通过 HRTF 算法让扬声器产生虚拟环绕声，营造更宽的声场。",
        higher = "虚拟环绕更强，包围感更明显。",
        lower = "效果更弱，接近原始立体声。",
    )
    val START_BAND = ParamHelpInfo(
        purpose = "选择虚拟器开始作用的起始频段。",
        higher = "从更高的频率开始处理。",
        lower = "从更低的频率开始处理。",
    )
    val START_BIN = ParamHelpInfo(
        purpose = "选择虚拟器开始作用的起始 Bin（频段索引对应的频率）。",
        higher = "从更高的频段开始处理。",
        lower = "从更低的频段开始处理。",
    )
    val SPEAKER_ANGLE = ParamHelpInfo(
        purpose = "扬声器虚拟器的基础角度，决定虚拟声像的基础展开方向。",
        higher = "基础展开角度更大。",
        lower = "基础展开角度更小。",
    )
    val REAR_HEIGHT_ANGLE = ParamHelpInfo(
        purpose = "后置上方声像的高度角度，控制虚拟上方声源的位置。",
        higher = "上方声像更高、更明显。",
        lower = "上方声像更低、更内收。",
    )
    val REAR_SURROUND_ANGLE = ParamHelpInfo(
        purpose = "后置环绕声像的角度，控制后方声源的位置。",
        higher = "后方声像更靠后、包围感更强。",
        lower = "后方声像更靠前、更收敛。",
    )
}
