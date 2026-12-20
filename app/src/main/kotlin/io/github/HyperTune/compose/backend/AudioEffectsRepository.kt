package io.github.HyperTune.compose.backend

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import io.github.HyperTune.compose.startup.RootShell
import io.github.HyperTune.compose.startup.ShellResult
import io.github.HyperTune.compose.startup.ShellRunner

internal data class AudioEffectsLoad(
    val state: AudioEffectsState,
    val path: String?,
)

/** locate() 的探测结果：state=OK 时 path 非空；否则 path 为空、state 说明原因。 */
private data class AudioEffectsProbe(val state: String, val path: String?)

/** 负责 audio_effects.xml 的探测、原厂备份、overlay 生成与 bind 挂载。 */
internal class AudioEffectsRepository(
    context: Context,
    private val shell: ShellRunner = RootShell,
) {
    private val appContext = context.applicationContext
    private val directory = File(appContext.filesDir, "audio_effects")
    private val originalFile = File(directory, "original-audio_effects.xml")
    private val workingFile = File(directory, "working-audio_effects.xml")

    /** bind 挂载源：与 dax 共用 app 私有挂载目录，文件名不同。 */
    private val mountSourceDir = File(appContext.dataDir, "Dolby_mount_directory")
    private val mountSourceFile = File(mountSourceDir, "audio_effects.xml")

    suspend fun load(): AudioEffectsLoad = withContext(Dispatchers.IO) {
        val probe = locate()
        when {
            probe.state == "UNSUPPORTED_CONF" -> {
                return@withContext AudioEffectsLoad(
                    AudioEffectsState(
                        supported = false,
                        dapEffectName = null,
                        globalEnabled = false,
                        unsupportedReason = "此设备使用旧版 audio_effects.conf（非 XML），暂不支持全局杜比",
                    ),
                    null,
                )
            }
            probe.path == null -> {
                return@withContext AudioEffectsLoad(
                    AudioEffectsState(
                        supported = false,
                        dapEffectName = null,
                        globalEnabled = false,
                        unsupportedReason = "未找到含 DAP effect 的 audio_effects 配置",
                    ),
                    null,
                )
            }
        }
        val path = probe.path
        val active = rootRead(path)
        if (!originalFile.isFile) {
            atomicWrite(originalFile, active)
        }
        val source = if (workingFile.isFile && workingFile.length() > 0) {
            workingFile.readText(Charsets.UTF_8)
        } else {
            active
        }
        AudioEffectsLoad(AudioEffectsXmlEngine.read(source), path)
    }

    /** 写入开关状态：生成 XML、写入挂载源并 bind；重启杜比由会话层统一执行。 */
    suspend fun write(path: String, enabled: Boolean): AudioEffectsState = withContext(Dispatchers.IO) {
        if (!originalFile.isFile) error("尚未备份原厂 audio_effects.xml，请重新打开应用")
        val original = originalFile.readText(Charsets.UTF_8)
        val generated = AudioEffectsXmlEngine.apply(original, enabled)
        // 写入前完整回读校验，异常只停留在应用进程内。
        val verified = AudioEffectsXmlEngine.read(generated)
        require(verified.supported) { "生成的配置未找到 DAP effect" }
        if (enabled) require(verified.globalEnabled) { "生成的配置未挂载到输出流" }

        atomicWrite(mountSourceFile, generated)
        val result = shell.run(
            DolbyShellCommands.mountFile(mountSourceFile.absolutePath, path),
            MOUNT_TIMEOUT_MILLIS,
        )
        if (!result.isSuccess) throw failure("挂载全局杜比配置失败", result)
        atomicWrite(workingFile, generated)
        verified
    }

    private suspend fun locate(): AudioEffectsProbe = withContext(Dispatchers.IO) {
        val result = shell.run(DolbyShellCommands.locateAudioEffects(), READ_TIMEOUT_MILLIS)
        if (!result.isSuccess) return@withContext AudioEffectsProbe("COMMAND_ERROR", null)
        val lines = result.stdout.lineSequence().toList()
        val state = lines.firstOrNull { it.startsWith("STATE=") }
            ?.removePrefix("STATE=")?.trim().orEmpty()
        val path = lines.firstOrNull { it.startsWith("PATH=") }
            ?.removePrefix("PATH=")?.trim()?.takeIf(String::isNotBlank)
        AudioEffectsProbe(state, path)
    }

    private fun rootRead(path: String): String {
        val result = shell.run(DolbyShellCommands.readBounded(path), READ_TIMEOUT_MILLIS)
        if (!result.isSuccess) throw failure("无法读取 $path", result)
        require(result.stdout.isNotEmpty()) { "$path 是空文件" }
        return result.stdout
    }

    private fun atomicWrite(target: File, text: String) {
        val parent = target.parentFile ?: error("备份路径无效")
        if (!parent.isDirectory && !parent.mkdirs()) error("无法创建备份目录")
        val temporary = File(parent, "${target.name}.tmp")
        try {
            FileOutputStream(temporary).use { stream ->
                stream.write(text.toByteArray(Charsets.UTF_8))
                stream.fd.sync()
            }
            Files.move(
                temporary.toPath(), target.toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (error: IOException) {
            temporary.delete()
            throw IOException("无法原子保存 ${target.name}", error)
        }
    }

    private fun failure(prefix: String, result: ShellResult): Exception {
        val detail = (result.stderr + "\n" + result.stdout).trim().takeLast(1600)
        return IllegalStateException(buildString {
            append(prefix)
            if (result.launchFailed) append("：无法启动 su")
            if (result.timedOut) append("：命令超时")
            if (!result.timedOut && !result.launchFailed) append("（退出码 ${result.exitCode}）")
            if (detail.isNotEmpty()) append("\n").append(detail)
        })
    }

    private companion object {
        const val READ_TIMEOUT_MILLIS = 15_000L
        const val MOUNT_TIMEOUT_MILLIS = 30_000L
    }
}
