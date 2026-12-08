package io.github.HyperTune.compose.backend

import android.content.Context
import io.github.HyperTune.BuildConfig
import io.github.HyperTune.compose.startup.DOLBY_CONFIG_PATH
import io.github.HyperTune.compose.startup.RootShell
import io.github.HyperTune.compose.startup.SetupStore
import io.github.HyperTune.compose.startup.ShellResult
import io.github.HyperTune.compose.startup.ShellRunner
import java.io.File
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
     * 用户清除应用数据不会丢失原厂备份与工作配置，避免清数据后模块仍挂载却无备份可用。
     * 该目录平时只有 Root 可访问，因此所有读写/存在判断/删除都经 shell 脚本完成，
     * 应用进程内不再持有指向该目录的 java.io.File。
     */
    private val backupDir = "/data/local/HyperTune"

    /** 目录内全部杜比配置；旧安装仅记录单路径时回退为单元素列表。 */
    private val configFiles: List<String>
        get() = store.dolbyConfigFiles().ifEmpty { listOf(configPath) }

    /** 旧安装兜底：只记录过单一路径时用它作为唯一的配置。 */
    private val configPath: String
        get() = store.dolbyConfigPath() ?: DOLBY_CONFIG_PATH

    /** 每套配置独立备份：original-<index>.xml / working-<index>.xml。 */
    private fun originalPath(index: Int) = "$backupDir/original-$index.xml"
    private fun workingPath(index: Int) = "$backupDir/working-$index.xml"

    /** 模块安装用的暂存文件仍在应用私有 cache（非备份，允许应用直接读写）。 */
    private val stagedProp = File(appContext.cacheDir, "hypertune-module.prop")
    private fun stagedXml(index: Int) = File(appContext.cacheDir, "hypertune-dax-$index.xml")

    suspend fun load(): LoadedTuning = withContext(Dispatchers.IO) {
        val files = configFiles
        // 先完成 Root 可用性、逐文件读取、SHA-256 指纹与能力扫描。
        // 后续既有解析/备份流程继续使用同一批读取内容，避免重复读取时配置发生竞态变化。
        val capabilityScan = capabilityRepository.scan(files)
        check(capabilityScan.snapshot.rootAvailable) { "Root 不可用，无法读取 Dolby 配置" }
        val rawXmls = files.map { path ->
            val xml = capabilityScan.xmlByPath[path] ?: error("无法读取 Dolby 配置: $path")
            TuningConfigurationMapper.read(xml)
            xml
        }
        val moduleInstalled = moduleInstalled()

        // 原厂备份只在首次使用（备份缺失）时建立一次；系统升级后绝不重新读取或覆盖，
        // 保证「设备出厂是什么 DAX，以后就一直是什么 DAX」。
        val anyOriginalMissing = files.indices.any { !fileExists(originalPath(it)) }
        val activeXmls = if (anyOriginalMissing) {
            check(!moduleInstalled) {
                "检测到 HyperTune 模块，但应用内没有原厂备份。为避免把已修改配置冒充原厂，" +
                    "请先在 Root 管理器中移除 hypertune 模块并重启，再重新打开应用。"
            }
            // 首次读取原厂配置：按规格强制改写 EQ 增益与 regulator 参数，再把结果存为原厂备份。
            // 改写只发生这一次；后续写入工作配置与恢复原厂都基于这份改后的备份。
            val overridden = rawXmls.map { xml -> DolbyXmlEngine.forceFirstReadOverrides(xml) }
            files.forEachIndexed { index, path ->
                rootWrite(originalPath(index), overridden[index])
                deleteFile(workingPath(index))
            }
            overridden
        } else {
            rawXmls
        }

        // 能力探测：对多套配置取并集，任一文件具备的调音项即可展示。
        val capabilities = files.indices.fold(DolbyCapabilities()) { acc, index ->
            acc.union(DolbyXmlEngine.capabilities(rootRead(originalPath(index))))
        }

        // 模块已安装且校验通过时，用应用内工作配置作为当前状态；否则用系统当前配置。
        val allWorking = moduleInstalled && files.indices.all {
            fileExists(workingPath(it)) && fileSize(workingPath(it)) > 0
        }
        if (!moduleInstalled) files.indices.forEach { deleteFile(workingPath(it)) }
        val sourceXmls = if (allWorking) {
            files.indices.map { rootRead(workingPath(it)) }
        } else {
            activeXmls
        }
        // 全部配置合并：同名场景去重，UI 只呈现一套「外放/耳机 × 场景」。
        val configuration = mergeConfigurations(sourceXmls.map { TuningConfigurationMapper.read(it) })
        LoadedTuning(
            configuration = configuration,
            originalBackupBytes = files.indices.sumOf { fileSize(originalPath(it)) },
            capabilities = capabilities,
            capabilitySnapshot = capabilityScan.snapshot,
            sourceDescription = if (allWorking) "HyperTune 工作配置（重启后生效）" else "当前杜比配置",
        )
    }

    /**
     * 仅从 HyperTune 自己保存的原厂备份回填能力，不读取当前系统配置。
     * 用于旧版 SQLite 元数据升级后补齐新增的精确能力位。
     */
    suspend fun refreshCapabilitiesFromOriginalBackup(): DolbyCapabilities? = withContext(Dispatchers.IO) {
        val files = configFiles
        if (files.isEmpty() || files.indices.any { !fileExists(originalPath(it)) }) return@withContext null
        files.indices.fold(DolbyCapabilities()) { acc, index ->
            acc.union(DolbyXmlEngine.capabilities(rootRead(originalPath(index))))
        }
    }

    /** Rebuild the exact per-parameter snapshot from HyperTune's immutable original backups. */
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

    suspend fun write(configuration: TuningConfiguration): TuningConfiguration = withContext(Dispatchers.IO) {
        ensureOriginalExists()
        val files = configFiles
        val verified = files.mapIndexed { index, path ->
            val original = rootRead(originalPath(index))
            val generated = DolbyXmlEngine.apply(original, configuration)
            // 写入前做完整回读，任何异常都只停留在应用进程内。
            val checked = TuningConfigurationMapper.read(generated)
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
            val original = rootRead(originalPath(index))
            val checked = TuningConfigurationMapper.read(original)
            installModule(original, path, index)
            saveWorkingAfterInstall(index, original)
            checked
        }
        mergeConfigurations(verified)
    }

    /** 基于设备原厂 XML 生成当前调音快照，预设保存的是完整原始 XML，不做 JSON 重建。 */
    suspend fun createPresetXml(configuration: TuningConfiguration): String = withContext(Dispatchers.IO) {
        ensureOriginalExists()
        check(configFiles.isNotEmpty()) { "没有检测到可用的杜比配置文件" }
        DolbyXmlEngine.apply(rootRead(originalPath(0)), configuration)
    }

    /** 将完整预设 XML 安装到设置阶段识别出的主配置路径，不覆盖其它独立配置文件。 */
    suspend fun applyPresetXml(xml: String): TuningConfiguration = withContext(Dispatchers.IO) {
        ensureOriginalExists()
        val files = configFiles
        check(files.isNotEmpty()) { "没有检测到可用的杜比配置文件" }
        require(xml.toByteArray(Charsets.UTF_8).size in 1..MAX_XML_BYTES) { "预设 XML 大小无效" }
        val checked = TuningConfigurationMapper.read(xml)
        // 预设是单个 dax-default.xml，只替换设置阶段识别出的主配置，不覆盖其它独立配置文件。
        installModule(xml, files.first(), 0)
        saveWorkingAfterInstall(0, xml)
        checked
    }

    suspend fun originalBackupSize(): Long = withContext(Dispatchers.IO) {
        configFiles.indices.sumOf { index -> if (fileExists(originalPath(index))) fileSize(originalPath(index)) else 0L }
    }

    suspend fun reboot() = withContext(Dispatchers.IO) {
        val result = shell.run("sync; /system/bin/reboot", 8_000L)
        // 某些设备在 reboot 后来不及正常关闭 su 管道；超时不等于命令未发出。
        if (!result.isSuccess && !result.timedOut) throw failure("重启命令失败", result)
    }

    /**
     * 彻底删除：只移除 HyperTune 自己创建的模块目录与备份，绝不触碰其他模块。
     * 删除本身不再强制重启；是否立即重启由 UI 层在删除成功后询问用户决定。
     */
    suspend fun uninstallEverything() = withContext(Dispatchers.IO) {
        val command = DolbyShellCommands.uninstallEverything(backupDir)
        val result = shell.run(command, 15_000L)
        // 此处不能把超时当成成功：必须避免在卸载结果未知时显示"删除完成"。
        if (!result.isSuccess) throw failure("彻底删除未完成", result)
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
        // IEQ 预设定义按 ID 合并；保留每个预设的完整频段数据与 XML 实际频段数量。
        val mergedIeqPresets = configs.flatMap { it.ieqPresets }.distinctBy { it.id }
        val mergedGeqPresets = configs.flatMap { it.geqPresets }.distinctBy { it.id }
        return TuningConfiguration(
            profiles = mergedProfiles,
            speakerTuning = base.speakerTuning,
            headphoneTuning = base.headphoneTuning,
            speakerUnified = base.speakerUnified,
            headphoneUnified = base.headphoneUnified,
            ieqPresets = mergedIeqPresets,
            ieqNumericIds = base.ieqNumericIds,
            geqPresets = mergedGeqPresets,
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
            rootWrite(workingPath(index), xml)
        } catch (error: Exception) {
            // 模块此时已实际更新，旧工作文件不能再冒充本次已安装配置。
            deleteFile(workingPath(index))
            val staleRemoved = !fileExists(workingPath(index))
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

    // ---- /data/local/HyperTune 存储层：全部经 Root shell ----

    /** 读取受保护路径下的文本内容（带 4 MiB 上限与空文件校验）。 */
    private fun rootRead(path: String): String {
        val result = shell.run(DolbyShellCommands.readBounded(path), READ_TIMEOUT_MILLIS)
        if (!result.isSuccess) throw failure("无法读取 $path", result)
        require(result.stdout.isNotEmpty()) { "$path 是空文件" }
        require(result.stdout.toByteArray(Charsets.UTF_8).size <= MAX_XML_BYTES) { "$path 超过 4 MiB" }
        return result.stdout
    }

    /**
     * 原子写入受保护路径：应用先把内容写到私有 cache，再由 Root 脚本 mkdir + cp + mv 落盘，
     * 写入前后逐字节校验，避免半截文件被当成备份。
     */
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

    private fun moduleInstalled(): Boolean {
        val result = shell.run(DolbyShellCommands.moduleInstalled(), READ_TIMEOUT_MILLIS)
        return result.isSuccess
    }

    private fun ensureOriginalExists() {
        val files = configFiles
        check(files.isNotEmpty()) { "尚未建立原厂备份。请先重新读取当前杜比配置。" }
        check(files.indices.all { index ->
            fileExists(originalPath(index)) && fileSize(originalPath(index)) > 0
        }) { "尚未建立原厂备份。请先重新读取当前杜比配置。" }
        // 原厂备份按设备出厂状态保存一次，不再校验系统构建指纹：
        // 系统 OTA 升级后仍使用这份最初的备份，绝不把升级后的配置当成新原厂。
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

    /** 受保护备份目录：文件存在且非空时退出 0。 */
    fun fileExists(path: String): String = """
        [ -s ${quote(path)} ]
    """.trimIndent()

    /** 受保护备份目录：输出字节数（不存在时为 0）。 */
    fun fileSize(path: String): String = """
        SIZE=${'$'}(stat -c %s ${quote(path)} 2>/dev/null)
        case "${'$'}SIZE" in ''|*[!0-9]*) echo 0 ;; *) echo "${'$'}SIZE" ;; esac
    """.trimIndent()

    /** 删除单个受保护文件（不追问、不影响其它文件）。 */
    fun deleteFile(path: String): String = """
        rm -f ${quote(path)}
    """.trimIndent()

    /** 从应用私有 cache 原子写入受保护目录，先建目录、再 cp、mv、校验。 */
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

    /**
     * 彻底删除：移除模块目录、备份目录与暂存文件；不再强制重启。
     * 是否立即重启由 UI 在删除成功后询问用户决定。
     */
    fun uninstallEverything(backupDir: String): String {
        val backup = quote(backupDir)
        return """
            rm -rf /data/adb/modules/hypertune /data/adb/modules_update/hypertune /data/adb/metamodule/mnt/hypertune || exit 40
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
