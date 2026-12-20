package io.github.HyperTune.compose.backend

import android.content.Context
import io.github.HyperTune.compose.startup.DOLBY_CONFIG_PATH
import io.github.HyperTune.compose.startup.RootShell
import io.github.HyperTune.compose.startup.SetupStore
import io.github.HyperTune.compose.startup.ShellResult
import io.github.HyperTune.compose.startup.ShellRunner
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class LoadedTuning(
    val configuration: TuningConfiguration,
    val originalBackupBytes: Long,
    val sourceDescription: String,
    val capabilities: DolbyCapabilities,
    val capabilitySnapshot: CapabilitySnapshot,
)

internal class DolbyRepository(
    context: Context,
    private val store: SetupStore,
    private val shell: ShellRunner = RootShell,
) {
    private val appContext = context.applicationContext
    private val capabilityRepository = CapabilityRepository(shell)

    /**
     * 备份统一存放在 /data/local/HyperTune（经 Root 读写）：
     * 用户清除应用数据不会丢失原厂备份，避免清数据后挂载仍生效却无备份可用。
     */
    private val backupDir = "/data/local/HyperTune"

    /**
     * bind 挂载源目录：应用私有 data 目录下的 Dolby_mount_directory。
     * 生成后的 XML 写到这里，再由 Root 脚本 mount --bind 到真实杜比配置路径。
     */
    private val mountSourceDir = File(appContext.dataDir, "Dolby_mount_directory")
    private val daxSourceFile = File(mountSourceDir, "dax-default.xml")

    /** 设置阶段识别出的真实杜比配置路径（当前机型只改 dax-default.xml 这一份）。 */
    private val configFiles: List<String>
        get() = store.dolbyConfigFiles().ifEmpty { listOf(configPath) }

    private val configPath: String
        get() = store.dolbyConfigPath() ?: DOLBY_CONFIG_PATH

    private fun originalPath(index: Int) = "$backupDir/original-$index.xml"
    private fun workingPath(index: Int) = "$backupDir/working-$index.xml"

    suspend fun load(): LoadedTuning = withContext(Dispatchers.IO) {
        val files = configFiles
        // 先完成 Root 可用性、逐文件读取、SHA-256 指纹与能力扫描。
        val capabilityScan = capabilityRepository.scan(files)
        check(capabilityScan.snapshot.rootAvailable) { "Root 不可用，无法读取 Dolby 配置" }
        val rawXmls = files.map { path ->
            val xml = capabilityScan.xmlByPath[path] ?: error("无法读取 Dolby 配置: $path")
            TuningConfigurationMapper.read(xml)
            xml
        }

        // 原厂备份只在首次使用（备份缺失）时建立一次；系统升级后绝不重新读取或覆盖。
        val anyOriginalMissing = files.indices.any { !fileExists(originalPath(it)) }
        val sourceXmls = if (anyOriginalMissing) {
            // 首次读取原厂配置：按规格强制改写 EQ 增益与 regulator 参数，再把结果存为原厂备份。
            val overridden = rawXmls.map { xml -> DolbyXmlEngine.forceFirstReadOverrides(xml) }
            files.forEachIndexed { index, _ ->
                rootWrite(originalPath(index), overridden[index])
                deleteFile(workingPath(index))
            }
            overridden
        } else {
            // 已建立备份：直接读系统当前配置。实时生效后该路径被 bind 挂载，
            // 读到的就是上一次生效的调音配置；重启后挂载失效则自然回退到原厂。
            rawXmls
        }

        // 能力探测：从 HyperTune 自己的原厂备份回填，不依赖当前系统配置。
        val capabilities = files.indices.fold(DolbyCapabilities()) { acc, index ->
            acc.union(DolbyXmlEngine.capabilities(rootRead(originalPath(index))))
        }

        val configuration = mergeConfigurations(sourceXmls.map { TuningConfigurationMapper.read(it) })
        LoadedTuning(
            configuration = configuration,
            originalBackupBytes = files.indices.sumOf { fileSize(originalPath(it)) },
            capabilities = capabilities,
            capabilitySnapshot = capabilityScan.snapshot,
            sourceDescription = "当前杜比配置",
        )
    }

    /** 仅从 HyperTune 自己保存的原厂备份回填能力，不读取当前系统配置。 */
    suspend fun refreshCapabilitiesFromOriginalBackup(): DolbyCapabilities? = withContext(Dispatchers.IO) {
        val files = configFiles
        if (files.isEmpty() || files.indices.any { !fileExists(originalPath(it)) }) return@withContext null
        files.indices.fold(DolbyCapabilities()) { acc, index ->
            acc.union(DolbyXmlEngine.capabilities(rootRead(originalPath(index))))
        }
    }

    suspend fun refreshCapabilitySnapshotFromOriginalBackup(): CapabilitySnapshot? = withContext(Dispatchers.IO) {
        val files = configFiles
        if (files.isEmpty() || files.indices.any { !fileExists(originalPath(it)) }) return@withContext null
        val inputs = files.mapIndexed { index, path ->
            val xml = rootRead(originalPath(index))
            CapabilityXmlInput(
                configId = "backup-$index",
                role = if ("preset" in path.lowercase()) ConfigFileRole.PRESET else ConfigFileRole.PROFILE,
                xml = xml,
                fingerprint = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(xml.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) },
            )
        }
        DolbyCapabilityDetector.detect(inputs, rootAvailable = true)
    }

    /** 生成调音后的 XML、写入挂载源目录并 bind 到真实路径；重启杜比由会话层统一执行。 */
    suspend fun write(configuration: TuningConfiguration): TuningConfiguration = withContext(Dispatchers.IO) {
        ensureOriginalExists()
        val path = configFiles.first()
        val original = rootRead(originalPath(0))
        val generated = DolbyXmlEngine.apply(original, configuration)
        val checked = TuningConfigurationMapper.read(generated)
        applyGenerated(path, generated)
        checked
    }

    /** 恢复原厂：把原厂 XML 写入挂载源目录并 bind。 */
    suspend fun restoreOriginal(): TuningConfiguration = withContext(Dispatchers.IO) {
        ensureOriginalExists()
        val path = configFiles.first()
        val original = rootRead(originalPath(0))
        val checked = TuningConfigurationMapper.read(original)
        applyGenerated(path, original)
        checked
    }

    /** 基于设备原厂 XML 生成当前调音快照，预设保存的是完整原始 XML，不做 JSON 重建。 */
    suspend fun createPresetXml(configuration: TuningConfiguration): String = withContext(Dispatchers.IO) {
        ensureOriginalExists()
        check(configFiles.isNotEmpty()) { "没有检测到可用的杜比配置文件" }
        DolbyXmlEngine.apply(rootRead(originalPath(0)), configuration)
    }

    /** 将完整预设 XML 写入挂载源目录并 bind 到主配置路径。 */
    suspend fun applyPresetXml(xml: String): TuningConfiguration = withContext(Dispatchers.IO) {
        ensureOriginalExists()
        val files = configFiles
        check(files.isNotEmpty()) { "没有检测到可用的杜比配置文件" }
        require(xml.toByteArray(Charsets.UTF_8).size in 1..MAX_XML_BYTES) { "预设 XML 大小无效" }
        val checked = TuningConfigurationMapper.read(xml)
        applyGenerated(files.first(), xml)
        checked
    }

    suspend fun originalBackupSize(): Long = withContext(Dispatchers.IO) {
        configFiles.indices.sumOf { index -> if (fileExists(originalPath(index))) fileSize(originalPath(index)) else 0L }
    }

    /**
     * 把生成的 XML 原子写入 app 私有挂载源目录，再 mount --bind 到真实配置路径，
     * 最后把工作配置落到受保护备份目录。重启杜比由会话层在所有写入完成后统一执行。
     */
    private fun applyGenerated(targetPath: String, xml: String) {
        atomicWritePrivate(daxSourceFile, xml)
        val result = shell.run(
            DolbyShellCommands.mountFile(daxSourceFile.absolutePath, targetPath),
            MOUNT_TIMEOUT_MILLIS,
        )
        if (!result.isSuccess) throw failure("挂载杜比配置失败", result)
        rootWrite(workingPath(0), xml)
    }

    /**
     * 彻底删除：umount 所有 bind 挂载、删除挂载源目录与备份目录，卸载应用。
     */
    suspend fun uninstallEverything(targets: List<String>) = withContext(Dispatchers.IO) {
        val command = DolbyShellCommands.uninstallEverything(
            backupDir = backupDir,
            mountDir = mountSourceDir.absolutePath,
            targets = targets,
        )
        val result = shell.run(command, 15_000L)
        if (!result.isSuccess) throw failure("彻底删除未完成", result)
    }

    /** 返回需要 umount 的真实目标路径（dax 配置 + audio_effects 由会话层追加）。 */
    fun dolbyTargetPaths(): List<String> = configFiles

    /**
     * 把多套配置合并成一套供 UI 展示：同名场景去重（如两个文件都有「耳机-音乐」则合并为一个）。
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
        val mergedIeqPresets = configs.flatMap { it.ieqPresets }.distinctBy { it.id }
        return TuningConfiguration(
            profiles = mergedProfiles,
            speakerTuning = base.speakerTuning,
            headphoneTuning = base.headphoneTuning,
            speakerUnified = base.speakerUnified,
            headphoneUnified = base.headphoneUnified,
            ieqPresets = mergedIeqPresets,
            ieqNumericIds = base.ieqNumericIds,
        )
    }

    // ---- 应用私有挂载源目录：应用可直接读写 ----

    private fun atomicWritePrivate(target: File, text: String) {
        require(text.toByteArray(Charsets.UTF_8).size <= MAX_XML_BYTES) { "挂载源内容超过 4 MiB" }
        if (!mountSourceDir.isDirectory && !mountSourceDir.mkdirs()) error("无法创建挂载源目录")
        val temporary = File(mountSourceDir, "${target.name}.tmp")
        try {
            FileOutputStream(temporary).use { stream ->
                stream.write(text.toByteArray(Charsets.UTF_8))
                stream.fd.sync()
            }
            Files.move(
                temporary.toPath(), target.toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (error: Exception) {
            temporary.delete()
            throw error
        }
    }

    // ---- /data/local/HyperTune 存储层：全部经 Root shell ----

    private fun rootRead(path: String): String {
        val result = shell.run(DolbyShellCommands.readBounded(path), READ_TIMEOUT_MILLIS)
        if (!result.isSuccess) throw failure("无法读取 $path", result)
        require(result.stdout.isNotEmpty()) { "$path 是空文件" }
        require(result.stdout.toByteArray(Charsets.UTF_8).size <= MAX_XML_BYTES) { "$path 超过 4 MiB" }
        return result.stdout
    }

    private fun rootWrite(path: String, text: String) {
        require(text.toByteArray(Charsets.UTF_8).size <= MAX_XML_BYTES) { "备份内容超过 4 MiB" }
        val staged = File(appContext.cacheDir, "hypertune-backup-staged.xml")
        staged.writeText(text, Charsets.UTF_8)
        val result = shell.run(
            DolbyShellCommands.writeProtectedFile(staged.absolutePath, path),
            INSTALL_TIMEOUT_MILLIS,
        )
        if (!result.isSuccess) throw failure("无法写入 $path", result)
    }

    private fun fileExists(path: String): Boolean =
        shell.run(DolbyShellCommands.fileExists(path), READ_TIMEOUT_MILLIS).isSuccess

    private fun fileSize(path: String): Long {
        val result = shell.run(DolbyShellCommands.fileSize(path), READ_TIMEOUT_MILLIS)
        return if (result.isSuccess) result.stdout.trim().toLongOrNull() ?: 0L else 0L
    }

    private fun deleteFile(path: String) {
        shell.run(DolbyShellCommands.deleteFile(path), READ_TIMEOUT_MILLIS)
    }

    private fun ensureOriginalExists() {
        val files = configFiles
        check(files.isNotEmpty()) { "尚未建立原厂备份。请先重新读取当前杜比配置。" }
        check(files.indices.all { index ->
            fileExists(originalPath(index)) && fileSize(originalPath(index)) > 0
        }) { "尚未建立原厂备份。请先重新读取当前杜比配置。" }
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
        const val MOUNT_TIMEOUT_MILLIS = 30_000L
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
            dd if=$file bs=4096 count=1024 2>/dev/null
        """.trimIndent()
    }

    fun fileExists(path: String): String = """
        [ -s ${quote(path)} ]
    """.trimIndent()

    fun fileSize(path: String): String = """
        SIZE=${'$'}(stat -c %s ${quote(path)} 2>/dev/null)
        case "${'$'}SIZE" in ''|*[!0-9]*) echo 0 ;; *) echo "${'$'}SIZE" ;; esac
    """.trimIndent()

    fun deleteFile(path: String): String = """
        rm -f ${quote(path)}
    """.trimIndent()

    fun writeProtectedFile(sourcePath: String, targetPath: String): String {
        val source = quote(sourcePath)
        val target = quote(targetPath)
        return """
            TARGET=$target
            DIR=${'$'}{TARGET%/*}
            mkdir -p "${'$'}DIR" || exit 50
            cp $source "${'$'}TARGET.tmp" || exit 51
            chmod 0600 "${'$'}TARGET.tmp" || exit 52
            mv -f "${'$'}TARGET.tmp" "${'$'}TARGET" || exit 53
            cmp "${'$'}TARGET" $source >/dev/null 2>&1 || exit 54
            sync
        """.trimIndent()
    }

    /** 把 app 私有挂载源文件 bind 到真实配置路径；先 umount 旧挂载避免叠加。 */
    fun mountFile(sourcePath: String, targetPath: String): String {
        val source = quote(sourcePath)
        val target = quote(targetPath)
        return """
            SRC=$source
            DST=$target
            umount "${'$'}DST" 2>/dev/null
            mkdir -p "${'$'}{DST%/*}" 2>/dev/null
            mount --bind "${'$'}SRC" "${'$'}DST" || exit 60
            cmp "${'$'}SRC" "${'$'}DST" >/dev/null 2>&1 || exit 61
            sync
        """.trimIndent()
    }

    /** 重启杜比：杀掉 vendor.dolby 进程与 audioserver，由系统自动拉起并重读配置。 */
    fun restartDolby(): String = """
        (ps -A 2>/dev/null || ps) | grep -i vendor.dolby | grep -v grep | awk '{print ${'$'}2}' | while read p; do kill -9 "${'$'}p" 2>/dev/null; done
        killall -9 audioserver 2>/dev/null
        true
    """.trimIndent()

    /** 探测设备上含 DAP 声明的 audio_effects 配置真实路径。 */
    fun locateAudioEffects(): String = """
        FOUND=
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

    /**
     * 彻底删除：umount 所有 bind 挂载、删除挂载源目录与备份目录，卸载应用。
     */
    fun uninstallEverything(backupDir: String, mountDir: String, targets: List<String>): String {
        val backup = quote(backupDir)
        val mount = quote(mountDir)
        val umounts = targets.joinToString("\n") { "umount ${quote(it)} 2>/dev/null" }
        return """
            $umounts
            rm -rf $mount || exit 40
            rm -rf $backup || exit 41
            rm -f /data/local/tmp/hypertune-module.zip /data/local/tmp/hypertune-dax-default.xml
            sync
            pm uninstall com.hypertune.app
            UNINSTALL_STATUS=${'$'}?
            if [ "${'$'}UNINSTALL_STATUS" -ne 0 ]; then
              echo 'pm uninstall failed'
              exit "${'$'}UNINSTALL_STATUS"
            fi
            if pm path com.hypertune.app >/dev/null 2>&1; then
              echo 'HyperTune package is still installed'
              exit 42
            fi
            sync
            echo UNINSTALL_DONE
        """.trimIndent()
    }

    private fun quote(value: String): String = "'" + value.replace("'", "'\"'\"'") + "'"
}
