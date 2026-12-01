package io.github.hyperisland.compose.page

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import io.github.hyperisland.R

/** 应用内图标直接读取用户提供的位图，避免 adaptive-icon 解析问题。 */
@Composable
internal fun HyperTuneIcon(modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(id = R.drawable.ic_app_icon),
        contentDescription = null,
        modifier = modifier,
    )
}
