package io.github.hyperisland.compose.backend

import android.content.Context
import android.os.Build
import io.github.hyperisland.BuildConfig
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
    val capabilities: DolbyCapabilities,
)

internal class DolbyRepository(
    context: Context,
    private val store: SetupStore,
    private val shell: ShellRunner = RootShell,
) {
    private val appContext = context.applicationContext
    private val directory = File(appContext.filesDir, "dolby")
    private val originalMetadataFile = File(directory, "original-backup.properties")
    private val stagedProp = File(appContext.cacheDir, "hypertune-module.prop")

    /** 目录内全部杜比配置；旧安装仅记录单路径时回退为单元素列表。 */
    private val configFiles: List<String>
        get() = store.dolbyConfigFiles().ifEmpty { listOf(configPath) }

    /** 旧安装兜底：只记录过单一路径时用它作为唯一的配置。 */
    private val configPath: String
        get() = store.dolbyConfigPath() ?: DOLBY_CONFIG_PATH

    /** 每套配置独立备份：original-<index>.xml / working-<index>.xml。 */
    private fun originalFile(index: Int) = File(directory, "original-$index.xml")
    private fun workingFile(index: Int) = File(directory, "working-$index.xml")
    private fun stagedXml(index: Int) = File(appContext.cacheDir, "hypertune-dax-$index.xml")

    suspend fun load(): LoadedTuning = withContext(Dispatchers.IO) {
        val files = configFiles
        // 读取并校验全部配置，任何一套损坏都只停留在应用进程内。
        val activeXmls = files.map { path -> rootRead(path).also { DolbyXmlEngine.read(it) } }
        val moduleInstalled = moduleInstalled()
        var backupRefreshed = false

        val anyOriginalMissing = files.indices.any { !originalFile(it).isFile }
        if (anyOriginalMissing) {
            check(!moduleInstalled) {
                "检测到 HyperTune 模块，但应用内没有原厂备份。为避免把已修改配置冒充原厂，" +
                    "请先在 Root 管理器中移除 hypertune 模块并重启，再重新打开应用。"
            }
            files.forEachIndexed { index, path -> atomicWrite(originalFile(index), rootRead(path)) }
            writeOriginalMetadata()
        } else if (readOriginalFingerprint() != Build.FINGERPRINT) {
            // 系统构建变化后，旧机型的原厂备份可能不再适用。模块仍挂载时绝不能把当前 XML 当作新原厂。
            check(!moduleInstalled) {
                "检测到系统构建已更新，而 HyperTune 模块仍在使用旧系统的原厂备份。" +
                    "请先在 Root 管理器中移除 hypertune 模块并重启；应用会从未挂载的新系统配置重新备份。"
            }
            files.forEachIndexed { index, path -> atomicWrite(originalFile(index), rootRead(path)) }
            writeOriginalMetadata()
            files.indices.forEach { if (workingFile(it).exists()) workingFile(it).delete() }
            backupRefreshed = true
        }

        // 能力探测：对多套配置取并集，任一文件具备的调音项即可展示。
        val capabilities = files.indices.fold(DolbyCapabilities()) { acc, index ->
            acc.union(DolbyXmlEngine.capabilities(originalFile(index).readTextLimited()))
        }

        // 模块已安装且校验通过时，用应用内工作配置作为当前状态；否则用系统当前配置。
        val allWorking = moduleInstalled && files.indices.all {
            workingFile(it).isFile && workingFile(it).length() > 0
        }
        if (!moduleInstalled) files.indices.forEach { if (workingFile(it).exists()) workingFile(it).delete() }
        val sourceXmls = if (allWorking) {
            files.indices.map { workingFile(it).readTextLimited() }
        } else {
            activeXmls
        }
        // 全部配置合并：同名场景去重，UI 只呈现一套「外放/耳机 × 场景」。
        val configuration = mergeConfigurations(sourceXmls.map { DolbyXmlEngine.read(it) })
        LoadedTuning(
            configuration = configuration,
            originalBackupBytes = files.indices.sumOf { originalFile(it).length() },
            capabilities = capabilities,
            sourceDescription = when {
                backupRefreshed -> "已随系统更新重新备份原厂配置"
                allWorking -> "HyperTune 工作配置（重启后生效）"
                else -> "当前杜比配置"
            },
        )
    }

    suspend fun write(configuration: TuningConfiguration): TuningConfiguration = withContext(Dispatchers.IO) {
        ensureOriginalExists()
        val files = configFiles
        val verified = files.mapIndexed { index, path ->
            val original = originalFile(index).readTextLimited()
            val generated = DolbyXmlEngine.apply(original, configuration)
            // 写入前做完整回读，任何异常都只停留在应用进程内。
            val checked = DolbyXmlEngine.read(generated)
            installModule(generated, path, index)
            saveWorkingAfterInstall(index, generated)
            checked
        }
        mergeConfigurations(verified)
    }

    suspend fun restoreOriginal(): TuningConfiguration = withContext(Dispatchers.IO) {
        ensureOriginalExists()
        val files = configFiles
        val verified = files.mapIndexed { index, path ->
            val original = originalFile(index).readTextLimited()
            val checked = DolbyXmlEngine.read(original)
            installModule(original, path, index)
            saveWorkingAfterInstall(index, original)
            checked
        }
        mergeConfigurations(verified)
    }

    suspend fun export(configuration: TuningConfiguration, includeDevice: Boolean): String =
        withContext(Dispatchers.IO) {
            val metadata = if (includeDevice) {
                ensureOriginalExists()
                DolbyXmlEngine.metadata(
                    xml = originalFile(0).readTextLimited(),
                    model = Build.MODEL,
                    fingerprint = Build.FINGERPRINT,
                )
            } else {
                null
            }
            TuningConfigJson.export(configuration, metadata)
        }

    suspend fun originalBackupSize(): Long = withContext(Dispatchers.IO) {
        configFiles.indices.sumOf { index -> if (originalFile(index).isFile) originalFile(index).length() else 0L }
    }

    suspend fun reboot() = withContext(Dispatchers.IO) {
        val result = shell.run("sync; /system/bin/reboot", 8_000L)
        // 某些设备在 reboot 后来不及正常关闭 su 管道；超时不等于命令未发出。
        if (!result.isSuccess && !result.timedOut) throw failure("重启命令失败", result)
    }

    suspend fun uninstallEverything() = withContext(Dispatchers.IO) {
        // 仅删除 HyperTune 自己创建的模块目录，绝不触碰其他模块。
        val command = DolbyShellCommands.uninstallEverything()
        val result = shell.run(command, 15_000L)
        // 此处不能把超时当成成功：必须避免在卸载结果未知时显示“删除完成”。
        if (!result.isSuccess) throw failure("彻底删除未完成；设备未由本命令重启", result)
    }

    /**
     * 把多套配置合并成一套供 UI 展示：同名场景去重（如两个文件都有「耳机-音乐」则合并为一个），
     * tuning 参数取首套（各文件本质相同）。写回时按 name 精确匹配，逐文件应用同一份调音。
     */
    private fun mergeConfigurations(configs: List<TuningConfiguration>): TuningConfiguration {
        require(configs.isNotEmpty()) { "没有可读取的杜比配置" }
        val mergedProfiles = mutableListOf<ProfileConfiguration>()
        val seenNames = mutableSetOf<String>()
        configs.forEach { config ->
            config.profiles.forEach { profile ->
                val key = profile.name.ifBlank { profile.id }
                if (seenNames.add(key)) mergedProfiles += profile
            }
        }
        val base = configs.first()
        return TuningConfiguration(
            profiles = mergedProfiles,
            speakerTuning = base.speakerTuning,
            headphoneTuning = base.headphoneTuning,
            speakerUnified = base.speakerUnified,
            headphoneUnified = base.headphoneUnified,
        )
    }

    /** 把真实配置路径映射为模块内相对路径（模块 system/ 目录镜像系统分区）。 */
    private fun moduleRelativePath(absolute: String): String {
        val relative = when {
            absolute.startsWith("/system/") -> absolute.removePrefix("/system/")
            absolute.startsWith("/vendor/") -> "vendor/" + absolute.removePrefix("/vendor/")
            else -> absolute.trimStart('/')
        }
        return "system/$relative"
    }

    private fun installModule(xml: String, configPath: String, index: Int) {
        // 直接把 XML 暂存到应用私有目录，再由 Root 脚本复制到模块挂载点；
        // module.prop 一并生成，使该目录成为 Magisk / KernelSU / APatch 通用模块。
        // 多套配置逐个写入同一模块目录：installModule 不删除模块内其它文件，天然共存。
        stagedXml(index).writeText(xml, Charsets.UTF_8)
        val properties = buildString {
            appendLine("id=hypertune")
            appendLine("name=HyperTune Dolby Configuration")
            appendLine("version=${BuildConfig.VERSION_NAME.filter { it != '\n' && it != '\r' }}")
            appendLine("versionCode=${BuildConfig.VERSION_CODE}")
            appendLine("author=清高的泡泡")
            appendLine("description=HyperTune managed Dolby config; reboot to apply")
        }
        stagedProp.writeText(properties, Charsets.UTF_8)
        val command = DolbyShellCommands.installModule(
            sourcePath = stagedXml(index).absolutePath,
            propPath = stagedProp.absolutePath,
            targetRelative = moduleRelativePath(configPath),
        )
        val result = shell.run(command, INSTALL_TIMEOUT_MILLIS)
        if (!result.isSuccess) throw failure("创建 HyperTune 模块失败", result)
    }

    private fun saveWorkingAfterInstall(index: Int, xml: String) {
        try {
            atomicWrite(workingFile(index), xml)
        } catch (error: Exception) {
            // 模块此时已实际更新，旧工作文件不能再冒充本次已安装配置。
            val staleRemoved = !workingFile(index).exists() || workingFile(index).delete()
            val recovery = if (staleRemoved) {
                "旧工作配置已清除；请重新打开应用读取当前配置，或先重启使新模块生效。"
            } else {
                "旧工作配置未能清除；请先在 Root 管理器移除 hypertune 模块并重启，再清除应用数据重新备份。"
            }
            throw IllegalStateException(
                "模块已安装且校验通过，但应用内工作配置保存失败。$recovery\n原因：${error.message ?: error}",
                error,
            )
        }
    }

    private fun rootRead(path: String): String {
        val result = shell.run(DolbyShellCommands.readBounded(path), READ_TIMEOUT_MILLIS)
        if (!result.isSuccess) throw failure("无法读取 $path", result)
        require(result.stdout.isNotEmpty()) { "$path 是空文件" }
        require(result.stdout.toByteArray(Charsets.UTF_8).size <= MAX_XML_BYTES) { "$path 超过 4 MiB" }
        return result.stdout
    }

    private fun moduleInstalled(): Boolean {
        val result = shell.run(DolbyShellCommands.moduleInstalled(), READ_TIMEOUT_MILLIS)
        return result.isSuccess
    }

    private fun ensureOriginalExists() {
        val files = configFiles
        check(files.isNotEmpty()) { "尚未建立原厂备份。请先重新读取当前杜比配置。" }
        check(files.indices.all { index -> originalFile(index).isFile && originalFile(index).length() > 0 }) {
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

    fun moduleInstalled(): String = """
        for BASE in /data/adb/modules_update/hypertune /data/adb/modules/hypertune; do
          [ -d "${'$'}BASE" ] || continue
          [ ! -f "${'$'}BASE/disable" ] || continue
          [ ! -f "${'$'}BASE/remove" ] || continue
          exit 0
        done
        exit 1
    """.trimIndent()

    fun installModule(sourcePath: String, propPath: String, targetRelative: String): String {
        val source = quote(sourcePath)
        val prop = quote(propPath)
        val target = quote("/data/adb/modules/hypertune/$targetRelative")
        // 标准模块目录结构由 Root 管理器在开机时自动挂载；这里只负责把文件放好。
        // 目标路径跟随真实配置文件（不同机型可能是 dax-default / spatializer / moto_* 等）。
        return """
            MODULE=/data/adb/modules/hypertune
            TARGET=$target
            TARGET_DIR=${'$'}{TARGET%/*}
            mkdir -p "${'$'}TARGET_DIR" || exit 20
            cp $source "${'$'}TARGET" || exit 21
            cp $prop "${'$'}MODULE/module.prop" || exit 22
            chmod 0644 "${'$'}TARGET" "${'$'}MODULE/module.prop" || exit 23
            chown 0:0 "${'$'}TARGET" "${'$'}MODULE/module.prop" 2>/dev/null
            rm -f "${'$'}MODULE/disable" "${'$'}MODULE/remove" "${'$'}MODULE/skip_mount"
            # 逐字节校验：安装结果必须与本次生成内容一致。
            cmp "${'$'}TARGET" $source >/dev/null 2>&1 || exit 22
            sync
        """.trimIndent()
    }

    /** 探测设备上含 DAP 声明的 audio_effects 配置真实路径（跨品牌：vendor/odm/product/system + xml/conf）。 */
    fun locateAudioEffects(): String = """
        FOUND=
        # 只接受 XML 格式；audio_effects.conf（大括号语法）本引擎不支持，
        # 检测到它时必须显式报 UNSUPPORTED_CONF，绝不交给 XML 解析器硬读（否则整份配置损坏）。
        CONF=
        for F in /vendor/etc/audio_effects.xml /odm/etc/audio_effects.xml /product/etc/audio_effects.xml \
                 /system/etc/audio_effects.xml; do
          [ -f "${'$'}F" ] || continue
          [ -r "${'$'}F" ] || continue
          if grep -Eqi '9d4921da-8225-4f29-aefa-39537a04bcaa|libswdap|"dap"' "${'$'}F"; then
            FOUND="${'$'}F"
            break
          fi
        done
        if [ -z "${'$'}FOUND" ]; then
          # 没找到 XML，再看看是不是旧版 conf 格式，给出明确提示
          for C in /vendor/etc/audio_effects.conf /system/etc/audio_effects.conf /odm/etc/audio_effects.conf; do
            [ -f "${'$'}C" ] || continue
            if grep -Eqi '9d4921da-8225-4f29-aefa-39537a04bcaa|libswdap|dap' "${'$'}C"; then
              CONF="${'$'}C"
              break
            fi
          done
          if [ -n "${'$'}CONF" ]; then
            printf 'STATE=UNSUPPORTED_CONF\nPATH=%s\n' "${'$'}CONF"
          else
            echo STATE=MISSING
          fi
          exit 0
        fi
        SIZE=${'$'}(stat -c %s "${'$'}FOUND" 2>/dev/null)
        case "${'$'}SIZE" in ''|*[!0-9]*) echo STATE=STAT_ERROR; exit 0 ;; esac
        [ "${'$'}SIZE" -gt 0 ] || { echo STATE=EMPTY; exit 0; }
        [ "${'$'}SIZE" -le 4194304 ] || { echo STATE=TOO_LARGE; exit 0; }
        SHA256=${'$'}(sha256sum "${'$'}FOUND" 2>/dev/null)
        SHA256=${'$'}{SHA256%% *}
        printf 'STATE=OK\nPATH=%s\nSIZE=%s\nSHA256=%s\n' "${'$'}FOUND" "${'$'}SIZE" "${'$'}SHA256"
    """.trimIndent()

    fun uninstallEverything(): String = """
        rm -rf /data/adb/modules/hypertune /data/adb/modules_update/hypertune /data/adb/metamodule/mnt/hypertune || exit 40
        rm -f /data/local/tmp/hypertune-module.zip /data/local/tmp/hypertune-dax-default.xml || exit 41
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

    private fun quote(value: String): String = "'" + value.replace("'", "'\"'\"'") + "'"
}
