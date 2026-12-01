package io.github.hyperisland

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.hyperisland.compose.component.AppModalHost
import io.github.hyperisland.compose.navigation.TunerApp
import io.github.hyperisland.compose.startup.SetupInspector
import io.github.hyperisland.compose.startup.SetupStore
import io.github.hyperisland.compose.startup.StartupGate
import io.github.hyperisland.compose.theme.DeepSeekTunerTheme

/** 高级调音软件：仅首次打开时做环境检查，之后直接进入三页调音主层。 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
        )
        setContent {
            val store = remember { SetupStore(applicationContext) }
            val inspector = remember(store) { SetupInspector(this@MainActivity, store) }
            // 只在首次（尚未完成设置）时进入环境检查；之后每次打开直接进入主界面，不重复检查。
            var environmentReady by remember { mutableStateOf(store.isSetupComplete) }
            BackHandler(enabled = !environmentReady) { finishAffinity() }
            DeepSeekTunerTheme {
                AppModalHost {
                    if (environmentReady) {
                        TunerApp(store = store, onExit = ::finishAffinity)
                    } else {
                        StartupGate(
                            reviewMode = false,
                            store = store,
                            inspector = inspector,
                            onEntered = { environmentReady = true },
                            onExit = ::finishAffinity,
                        )
                    }
                }
            }
        }
    }
}
