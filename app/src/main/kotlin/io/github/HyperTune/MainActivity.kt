package io.github.HyperTune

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
import io.github.HyperTune.compose.backend.TunerSession
import io.github.HyperTune.compose.component.AppModalHost
import io.github.HyperTune.compose.navigation.TunerApp
import io.github.HyperTune.compose.startup.SetupInspector
import io.github.HyperTune.compose.startup.SetupStore
import io.github.HyperTune.compose.startup.StartupGate
import io.github.HyperTune.compose.theme.DeepSeekTunerTheme

/** 高级调音软件：仅首次打开时做环境检查，之后直接进入三页调音主层。 */
class MainActivity : ComponentActivity() {
    /** 主会话引用：退出/切后台时同步落盘 UI 草稿，避免改动未持久化就丢失。 */
    private var tunerSession: TunerSession? = null

    override fun onStop() {
        tunerSession?.flushNow()
        super.onStop()
    }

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
                        TunerApp(
                            store = store,
                            onExit = ::finishAffinity,
                            onSessionReady = { tunerSession = it },
                        )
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
