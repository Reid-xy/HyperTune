package io.github.HyperTune.compose.page

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.HyperTune.compose.component.GlassOptionPopup
import io.github.HyperTune.compose.component.ParamHelpButton
import io.github.HyperTune.compose.component.ParamHelpInfo
import io.github.HyperTune.compose.component.SettingsItemMargin
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.glassPopupAnchorValue
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.basic.ArrowRight
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Compact value picker. Editing stays inside the anchored popup:
 * every value gets its own large, independent delete target. Long-press is not used.
 */
@Composable
internal fun DraggableChoiceRow(
    title: String,
    labels: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    onAdd: () -> Unit,
    onRemove: ((Int) -> Unit)?,
    help: ParamHelpInfo? = null,
) {
    val expanded = remember { mutableStateOf(false) }
    var bounds by remember { mutableStateOf(Rect.Zero) }
    val anchor = rememberGlassPopupAnchor()

    BasicComponent(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { bounds = it.boundsInWindow() },
        title = title,
        endActions = {
            Row(
                modifier = Modifier.glassPopupAnchorValue(anchor),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (help != null) ParamHelpButton(help)
                Text(
                    text = labels.getOrNull(selected) ?: if (labels.isEmpty()) "暂无数值" else selected.toString(),
                    fontSize = MiuixTheme.textStyles.body2.fontSize,
                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = MiuixIcons.Basic.ArrowRight,
                    contentDescription = null,
                    modifier = Modifier.size(width = 10.dp, height = 16.dp),
                    tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                )
            }
        },
        insideMargin = SettingsItemMargin,
        onClick = { expanded.value = true },
    )

    GlassOptionPopup(expanded, bounds, anchor) {
        ChoiceList(
            labels = labels,
            selected = selected,
            expanded = expanded,
            onSelect = onSelect,
            onAdd = onAdd,
            onRemove = onRemove,
        )
    }
}

@Composable
private fun ChoiceList(
    labels: List<String>,
    selected: Int,
    expanded: MutableState<Boolean>,
    onSelect: (Int) -> Unit,
    onAdd: () -> Unit,
    onRemove: ((Int) -> Unit)?,
) {
    var managing by remember { mutableStateOf(false) }
    val canManage = onRemove != null

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(spring(dampingRatio = 0.86f, stiffness = 520f)),
    ) {
        // The mode switch is in the popup header: discoverable, but still compact.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (managing) "管理数值" else "选择数值",
                color = MiuixTheme.colorScheme.onSurface,
                fontSize = MiuixTheme.textStyles.body2.fontSize,
            )
            Spacer(Modifier.weight(1f))
            if (canManage) {
                Text(
                    text = if (managing) "完成" else "管理",
                    color = MiuixTheme.colorScheme.primary,
                    fontSize = MiuixTheme.textStyles.body2.fontSize,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { managing = !managing }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                )
            }
        }

        // Keep adding in the same popup and in the same place in both modes.
        ChoicePopupRow(
            text = "添加数值",
            selected = false,
            onClick = {
                managing = false
                expanded.value = false
                onAdd()
            },
            showChevron = true,
        )

        if (labels.isEmpty()) {
            Text(
                text = "暂无数值，点击上方添加",
                color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                fontSize = MiuixTheme.textStyles.body2.fontSize,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            )
        } else {
            labels.forEachIndexed { index, label ->
                ChoicePopupRow(
                    text = label,
                    selected = !managing && index == selected,
                    onClick = {
                        if (!managing) {
                            expanded.value = false
                            onSelect(index)
                        }
                    },
                    showDelete = managing && canManage,
                    onDelete = if (canManage) {
                        {
                            // Keep the popup open: users can remove any number of values in any order.
                            onRemove?.invoke(index)
                        }
                    } else null,
                )
            }
        }

    }
}

@Composable
private fun ChoicePopupRow(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    showDelete: Boolean = false,
    onDelete: (() -> Unit)? = null,
    showChevron: Boolean = false,
) {
    BasicComponent(
        modifier = Modifier
            .fillMaxWidth()
            .height(ChoiceItemHeight),
        title = text,
        insideMargin = SettingsItemMargin,
        onClick = onClick,
        endActions = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (showDelete && onDelete != null) {
                    AnimatedVisibility(
                        visible = true,
                        enter = fadeIn(tween(150)) + scaleIn(spring(dampingRatio = 0.72f)),
                        exit = fadeOut(tween(100)) + scaleOut(tween(100)),
                    ) {
                        // 48dp hit target, but only a quiet typographic × is visible.
                        // This keeps the popup visually light while remaining easy to tap.
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(onClick = onDelete)
                                .semantics { contentDescription = "删除$text" },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "×",
                                fontSize = 23.sp,
                                color = MiuixTheme.colorScheme.error,
                            )
                        }
                    }
                } else if (selected) {
                    Text(
                        text = "✓",
                        color = MiuixTheme.colorScheme.primary,
                        fontSize = MiuixTheme.textStyles.body2.fontSize,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                } else if (showChevron) {
                    Icon(
                        imageVector = MiuixIcons.Basic.ArrowRight,
                        contentDescription = null,
                        modifier = Modifier
                            .size(width = 10.dp, height = 16.dp)
                            .padding(end = 2.dp),
                        tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                    )
                }
            }
        },
    )
}

private val ChoiceItemHeight = 52.dp
