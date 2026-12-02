package io.github.hyperisland.compose.startup

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.hyperisland.compose.backend.DolbyRepository
import java.util.concurrent.Executors

/**
 * 开机后台静默重挂：把应用私有目录里保存的调音配置重新 bind mount 到系统路径。
 *
 * - 不显示任何界面、不发通知、不给用户任何提示。
 * - 依赖用户为 HyperTune 授予的「自启动」权限；未授予时系统不会广播，静默跳过。
 * - 依赖已持久化的 Root 授权；未授权时命令失败，静默忽略，不影响系统。
 * - 仅当应用已完成初始设置且存在工作配置时才尝试。
 */
internal class BootRemountReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != "android.intent.action.LOCKED_BOOT_COMPLETED"
        ) {
            return
        }
        val app = context.applicationContext
        val store = SetupStore(app)
        if (!store.isSetupComplete) return
        val pending = goAsync()
        executor.execute {
            try {
                DolbyRepository(app, store).remountOnBoot()
            } catch (_: Exception) {
                // 后台静默：任何失败都不提示、不崩溃，等用户打开应用时再按需重挂。
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        val executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "hypertune-boot-remount").apply { isDaemon = true }
        }
    }
}
