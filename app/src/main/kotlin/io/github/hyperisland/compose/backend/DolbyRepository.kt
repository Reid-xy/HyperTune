package io.github.hyperisland.compose.backend

import android.content.Context
import android.os.Build
import io.github.hyperisland.compose.startup.DOLBY_CONFIG_PATH
import io.github.hyperisland.compose.startup.RootShell
import io.github.hyperisland.compose.startup.SetupStore
import io.github.hyperisland.compose.startup.ShellResult
import io.github.hyperisland.compose.startup.ShellRunner
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.StringWriter
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class LoadedTuning(
    val configuration: TuningConfiguration,
    val originalBackupBytes: Long,
    val sourceDescription: String,
)

internal class DolbyRepository(
    context: Context,
    private val store: SetupStore,
    private val shell: ShellRunner = RootShell,
) {
    private val appContext = context.applicationContext
    private val directory = File(appContext.filesDir, "dolby")
    private val originalFile = File(directory, "original-dax-default.xml")
    private val originalMetadataFile = File(directory, "original-backup.properties")
    private val workingFile = File(directory, "working-dax-default.xml")

    /** 设置阶段发现的真实配置路径；旧安装未记录时回退到默认路径。 */
    private val configPath: String
        get() = store.dolbyConfigPath() ?: DOLBY_CONFIG_PATH

    suspend fun load(): LoadedTuning = withContext(Dispatchers.IO) {
        var mounted = isMounted()
        // 每次打开应用都在后台静默补挂：开机广播未生效或挂载被系统清除时自动恢复。
        // 全程无界面、无提示；失败不阻断读取，继续用当前系统配置。
        if (!mounted && workingFile.isFile && workingFile.length() > 0L &&
            !store.dolbyConfigPath().isNullOrBlank()
        ) {
            val result = shell.run(
                DolbyShellCommands.mountOverlay(workingFile.absolutePath, configPath),
                INSTALL_TIMEOUT_MILLIS,
            )
            mounted = result.isSuccess || isMounted()
        }
        // 挂载生效时，系统路径读到的就是我们的工作配置；原厂备份逻辑不能把它当成原厂。
        val activeXml = if (mounted && workingFile.isFile && workingFile.length() > 0) {
            workingFile.readTextLimited()
        } else {
            rootRead(configPath).also { DolbyXmlEngine.read(it) }
        }
        DolbyXmlEngine.read(activeXml)
        var backupRefreshed = false
        if (!originalFile.isFile) {
            check(!mounted) {
                "检测到 HyperTune 挂载仍生效，但应用内没有原厂备份。为避免把已修改配置冒充原厂，" +
                    "请先卸载挂载并重新打开应用。"
            }
            atomicWrite(originalFile, activeXml)
            writeOriginalMetadata()
        } else if (readOriginalFingerprint() != Build.FINGERPRINT) {
            // 系统构建变化后，旧机型的原厂备份可能不再适用。
            check(!mounted) {
                "检测到系统构建已更新，而 HyperTune 挂载仍在使用旧系统的原厂备份。" +
                    "请先卸载挂载，应用会从未挂载的新系统配置重新备份。"
            }
            atomicWrite(originalFile, activeXml)
            writeOriginalMetadata()
            if (workingFile.exists()) workingFile.delete()
            backupRefreshed = true
        }
        val original = originalFile.readTextLimited()
        DolbyXmlEngine.read(original)
        val useWorking = mounted && workingFile.isFile && workingFile.length() > 0
        if (!mounted && workingFile.exists()) workingFile.delete()
        val source = if (useWorking) workingFile.readTextLimited() else activeXml
        val configuration = DolbyXmlEngine.read(source)
        LoadedTuning(
            configuration = configuration,
            originalBackupBytes = originalFile.length(),
            sourceDescription = when {
                backupRefreshed -> "已随系统更新重新备份原厂配置"
                useWorking -> "HyperTune 工作配置（已挂载）"
                else -> "当前杜比配置"
            },
        )
    }

    suspend fun write(configuration: TuningConfiguration): TuningConfiguration = withContext(Dispatchers.IO) {
        ensureOriginalExists()
        val original = originalFile.readTextLimited()
        val generated = DolbyXmlEngine.apply(original, configuration)
        // 写入前做完整回读，任何异常都只停留在应用进程内。
        val verified = DolbyXmlEngine.read(generated)
        activateOverlay(generated)
        verified
    }

    suspend fun restoreOriginal(): TuningConfiguration = withContext(Dispatchers.IO) {
        ensureOriginalExists()
        val original = originalFile.readTextLimited()
        val configuration = DolbyXmlEngine.read(original)
        activateOverlay(original)
        configuration
    }

    suspend fun export(configuration: TuningConfiguration, includeDevice: Boolean): String =
        withContext(Dispatchers.IO) {
            val metadata = if (includeDevice) {
                ensureOriginalExists()
                DolbyXmlEngine.metadata(
                    xml = originalFile.readTextLimited(),
                    model = Build.MODEL,
                    fingerprint = Build.FINGERPRINT,
                )
            } else {
                null
            }
            TuningConfigJson.export(configuration, metadata)
        }

    suspend fun originalBackupSize(): Long = withContext(Dispatchers.IO) {
        if (originalFile.isFile) originalFile.length() else 0L
    }

    suspend fun reboot() = withContext(Dispatchers.IO) {
        val result = shell.run("sync; /system/bin/reboot", 8_000L)
        // 某些设备在 reboot 后来不及正常关闭 su 管道；超时不等于命令未发出。
        if (!result.isSuccess && !result.timedOut) throw failure("重启命令失败", result)
    }

    suspend fun uninstallEverything() = withContext(Dispatchers.IO) {
        val command = DolbyShellCommands.uninstallEverything(configPath)
        val result = shell.run(command, 15_000L)
        // 此处不能把超时当成成功：必须避免在卸载结果未知时显示“删除完成”。
        if (!result.isSuccess) throw failure("彻底删除未完成；设备未由本命令重启", result)
    }

    /**
     * 供开机接收器在后台线程直接调用：把已保存的工作配置重新挂载到系统路径。
     * 非 suspend，因为接收器已在自己的后台线程执行。
     */
    fun remountOnBoot() {
        val path = store.dolbyConfigPath() ?: return
        if (!workingFile.isFile || workingFile.length() == 0L) return
        val result = shell.run(
            DolbyShellCommands.mountOverlay(workingFile.absolutePath, path),
            INSTALL_TIMEOUT_MILLIS,
        )
        if (!result.isSuccess) throw failure("开机挂载失败", result)
    }

    /**
     * 自实现挂载：先把配置写入应用私有目录作为持久源，再 bind mount 到系统路径。
     * 不依赖任何 Root 管理器模块，立即生效，无需重启。
     */
    private fun activateOverlay(xml: String) {
        try {
            atomicWrite(workingFile, xml)
        } catch (error: Exception) {
            throw IllegalStateException("保存工作配置失败：${error.message ?: error}", error)
        }
        val command = DolbyShellCommands.mountOverlay(workingFile.absolutePath, configPath)
        val result = shell.run(command, INSTALL_TIMEOUT_MILLIS)
        if (!result.isSuccess) throw failure("挂载配置失败", result)
    }

    private fun rootRead(path: String): String {
        val result = shell.run(DolbyShellCommands.readBounded(path), READ_TIMEOUT_MILLIS)
        if (!result.isSuccess) throw failure("无法读取 $path", result)
        require(result.stdout.isNotEmpty()) { "$path 是空文件" }
        require(result.stdout.toByteArray(Charsets.UTF_8).size <= MAX_XML_BYTES) { "$path 超过 4 MiB" }
        return result.stdout
    }

    private fun isMounted(): Boolean {
        val result = shell.run(DolbyShellCommands.isMounted(configPath), READ_TIMEOUT_MILLIS)
        return result.isSuccess
    }

    private fun ensureOriginalExists() {
        check(originalFile.isFile && originalFile.length() > 0) {
            "尚未建立原厂备份。请先重新读取当前杜比配置。"
        }
        check(readOriginalFingerprint() == Build.FINGERPRINT) {
            "原厂备份属于其他系统构建。请重新打开应用完成备份一致性检查。"
        }
    }

    private fun readOriginalFingerprint(): String? {
        if (!originalMetadataFile.isFile) return null
        return runCatching {
            originalMetadataFile.inputStream().use { input ->
                Properties().apply { load(input) }.getProperty(KEY_BUILD_FINGERPRINT)
            }
        }.getOrNull()?.takeIf(String::isNotBlank)
    }

    private fun writeOriginalMetadata() {
        val writer = StringWriter()
        Properties().apply {
            setProperty(KEY_BUILD_FINGERPRINT, Build.FINGERPRINT.orEmpty())
        }.store(writer, "HyperTune original DAX backup")
        atomicWrite(originalMetadataFile, writer.toString())
    }

    private fun atomicWrite(target: File, text: String) {
        val parent = target.parentFile ?: error("备份路径无效")
        if (!parent.isDirectory && !parent.mkdirs()) error("无法创建应用私有备份目录")
        val temporary = File(parent, "${target.name}.tmp")
        try {
            FileOutputStream(temporary).use { stream ->
                stream.write(text.toByteArray(Charsets.UTF_8))
                stream.fd.sync()
            }
            // 同一应用私有文件系统内直接 rename 替换；旧备份不会在替换前被删除。
            Files.move(
                temporary.toPath(),
                target.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (error: IOException) {
            temporary.delete()
            throw IOException("无法原子保存 ${target.name}", error)
        }
    }

    private fun File.readTextLimited(): String {
        require(isFile && length() in 1..MAX_XML_BYTES.toLong()) { "${name} 缺失或大小异常" }
        return readText(Charsets.UTF_8)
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
        const val INSTALL_TIMEOUT_MILLIS = 120_000L
        const val KEY_BUILD_FINGERPRINT = "buildFingerprint"
    }
}

private const val MAX_XML_BYTES = 4 * 1024 * 1024

/** 所有 Root 写操作集中为可审查、可做 shell 语法检查的固定脚本。 */
internal object DolbyShellCommands {
    fun readBounded(path: String): String {
        val file = quote(path)
        return """
            SIZE=${'$'}(stat -c %s $file 2>/dev/null) || exit 30
            case "${'$'}SIZE" in ''|*[!0-9]*) echo 'Invalid DAX file size'; exit 31 ;; esac
            [ "${'$'}SIZE" -gt 0 ] || { echo 'DAX file is empty'; exit 32; }
            [ "${'$'}SIZE" -le $MAX_XML_BYTES ] || { echo 'DAX file exceeds 4 MiB'; exit 33; }
            # 即使文件在 stat 后被替换，也最多输出 4 MiB，不把无界内容读入应用内存。
            dd if=$file bs=4096 count=1024 2>/dev/null
        """.trimIndent()
    }

    /** 目标路径是否已被 bind mount（读取 /proc/mounts，不依赖任何 Root 管理器）。 */
    fun isMounted(targetPath: String): String {
        val target = quote(targetPath)
        return """
            grep -q " $target " /proc/mounts 2>/dev/null && exit 0
            exit 1
        """.trimIndent()
    }

    /**
     * 自实现挂载：把应用私有目录里的调音配置 bind mount 到系统配置路径。
     * - 不创建 Magisk / KernelSU / APatch 模块，不依赖元模块。
     * - 已挂载时先卸载再重挂，保证换配置立即生效。
     * - 逐字节校验挂载结果必须与源文件内容一致。
     * - 挂载立即生效，无需重启；重启后由 BOOT_COMPLETED 接收器重新执行本命令。
     */
    fun mountOverlay(sourcePath: String, targetPath: String): String {
        val source = quote(sourcePath)
        val target = quote(targetPath)
        return """
            SOURCE=$source
            TARGET=$target
            [ -f "${'$'}SOURCE" ] || { echo 'source missing'; exit 20; }
            [ -f "${'$'}TARGET" ] || [ -e "${'$'}TARGET" ] || { echo 'target missing'; exit 21; }
            # 若已挂载则先卸载，避免重复叠加
            if grep -q " ${'$'}TARGET " /proc/mounts 2>/dev/null; then
              umount "${'$'}TARGET" 2>/dev/null || { echo 'umount failed'; exit 22; }
            fi
            mount --bind "${'$'}SOURCE" "${'$'}TARGET" || { echo 'bind mount failed'; exit 23; }
            # 逐字节校验
            cmp "${'$'}TARGET" "${'$'}SOURCE" >/dev/null 2>&1 || { echo 'verify failed'; exit 24; }
            sync
        """.trimIndent()
    }

    /** 卸载挂载：保留应用与配置，仅解除 bind mount。 */
    fun unmount(targetPath: String): String {
        val target = quote(targetPath)
        return """
            TARGET=$target
            if grep -q " ${'$'}TARGET " /proc/mounts 2>/dev/null; then
              umount "${'$'}TARGET" 2>/dev/null || exit 30
            fi
            sync
        """.trimIndent()
    }

    fun uninstallEverything(targetPath: String): String {
        val target = quote(targetPath)
        return """
            TARGET=$target
            if grep -q " ${'$'}TARGET " /proc/mounts 2>/dev/null; then
              umount "${'$'}TARGET" 2>/dev/null
            fi
            # 清理可能存在的旧模块残留（历史版本）
            rm -rf /data/adb/modules/hypertune /data/adb/modules_update/hypertune /data/adb/metamodule/mnt/hypertune 2>/dev/null
            sync
            pm uninstall com.hypertune.app
            UNINSTALL_STATUS=${'$'}?
            if [ "${'$'}UNINSTALL_STATUS" -ne 0 ]; then
              echo 'pm uninstall failed; reboot cancelled'
              exit "${'$'}UNINSTALL_STATUS"
            fi
            if pm path com.hypertune.app >/dev/null 2>&1; then
              echo 'HyperTune package is still installed; reboot cancelled'
              exit 42
            fi
            sync
            /system/bin/reboot
        """.trimIndent()
    }

    private fun quote(value: String): String = "'" + value.replace("'", "'\"'\"'") + "'"
}
