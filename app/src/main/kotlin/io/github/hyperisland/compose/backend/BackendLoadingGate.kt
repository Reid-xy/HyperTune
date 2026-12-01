package io.github.hyperisland.compose.backend

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.hyperisland.compose.component.AppActionButton
import io.github.hyperisland.compose.component.AppActionTextButton
import io.github.hyperisland.compose.page.HyperTuneIcon
import io.github.hyperisland.compose.page.PageCard
import io.github.hyperisland.compose.page.TunerPageBackground
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun BackendLoadingGate(session: TunerSession, onExit: () -> Unit) {
    val scope = rememberCoroutineScope()
    Box(modifier = Modifier.fillMaxSize()) {
        TunerPageBackground()
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .widthIn(max = 480.dp)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            HyperTuneIcon(Modifier.size(82.dp))
            Spacer(Modifier.height(22.dp))
            Text("读取杜比配置", fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))
            val error = session.initializationError
            if (error == null) {
                CircularProgressIndicator(size = 30.dp)
                Spacer(Modifier.height(16.dp))
                Text(
                    "正在建立原厂备份并加载外放、耳机参数，不会直接修改 /vendor。",
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    textAlign = TextAlign.Center,
                    lineHeight = 20.sp,
                )
            } else {
                PageCard {
                    Text(
                        text = error,
                        modifier = Modifier.padding(18.dp),
                        color = MiuixTheme.colorScheme.error,
                        lineHeight = 21.sp,
                    )
                }
                Spacer(Modifier.height(16.dp))
                AppActionButton(
                    onClick = { scope.launch { session.initialize() } },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !session.initializing,
                    colors = ButtonDefaults.buttonColorsPrimary(),
                ) { Text("重新读取") }
                AppActionTextButton(
                    text = "退出应用",
                    onClick = onExit,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                )
            }
        }
    }
}
