package io.github.HyperTune.compose.backend

import android.content.Context
import android.util.Xml
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.StringReader
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

internal data class PresetMetadata(
    val id: String,
    val name: String,
    val description: String,
    val author: String,
    val supportedDevices: List<String>,
    val builtin: Boolean,
)

internal data class StoredPreset(val metadata: PresetMetadata, val xmlFile: File)

/** User-space preset storage. Built-ins are copied from APK assets once and are never mutable. */
internal class PresetStore(context: Context) {
    private val appContext = context.applicationContext
    private val root = File(appContext.filesDir, "presets")
    private val builtinDir = File(root, "builtin")
    private val userDir = File(root, "user")

    fun initialize(): List<StoredPreset> {
        check(builtinDir.exists() || builtinDir.mkdirs()) { "无法创建内置预设目录" }
        check(userDir.exists() || userDir.mkdirs()) { "无法创建用户预设目录" }
        val builtins = listOf(
            "motorola-signature-27.xml" to "Motorola Signature 27",
            "redmi-k100-pro-max.xml" to "Redmi K100 Pro Max",
            "xiaomi-18-pro-max.xml" to "Xiaomi 18 Pro Max",
            "xiaomi-pad-7-ultra.xml" to "Xiaomi Pad 7 Ultra",
        )
        builtins.forEach { (fileName, _) ->
            val target = File(builtinDir, fileName)
            if (!target.isFile) {
                appContext.assets.open("presets/builtin/$fileName").use { input -> target.outputStream().use { output -> input.copyTo(output) } }
            }
        }
        return list()
    }

    fun list(): List<StoredPreset> {
        val builtins = builtinDir.listFiles()?.filter { it.isFile && it.extension.equals("xml", true) }
            .orEmpty().map { file ->
                val name = when (file.name) {
                    "motorola-signature-27.xml" -> "Motorola Signature 27"
                    "redmi-k100-pro-max.xml" -> "Redmi K100 Pro Max"
                    "xiaomi-18-pro-max.xml" -> "Xiaomi 18 Pro Max"
                    "xiaomi-pad-7-ultra.xml" -> "Xiaomi Pad 7 Ultra"
                    else -> file.nameWithoutExtension
                }
                StoredPreset(PresetMetadata("builtin:${file.name}", name, "设备原始杜比配置", "HyperTune", listOf(name), true), file)
            }
        val users = userDir.listFiles()?.filter { it.isDirectory }.orEmpty().mapNotNull { dir ->
            val manifest = File(dir, "manifest.json")
            val xml = File(dir, "dax-default.xml")
            if (!manifest.isFile || !xml.isFile) return@mapNotNull null
            runCatching { StoredPreset(parseManifest(manifest.readText()), xml) }.getOrNull()
        }
        return builtins + users.sortedBy { it.metadata.name.lowercase() }
    }

    fun save(name: String, description: String, author: String, devices: String, xml: String): StoredPreset {
        val metadata = PresetMetadata(
            id = UUID.randomUUID().toString(),
            name = name.trim(),
            description = description.trim(),
            author = author.trim(),
            supportedDevices = devices.split(',', '，', '\n').map(String::trim).filter(String::isNotBlank),
            builtin = false,
        )
        validateMetadata(metadata)
        validateXml(xml)
        val dir = File(userDir, metadata.id)
        check(dir.mkdirs()) { "无法创建预设目录" }
        try {
            File(dir, "manifest.json").writeText(toManifest(metadata).toString(2), Charsets.UTF_8)
            File(dir, "dax-default.xml").writeText(xml, Charsets.UTF_8)
        } catch (error: Exception) {
            dir.deleteRecursively()
            throw error
        }
        return StoredPreset(metadata, File(dir, "dax-default.xml"))
    }

    fun delete(preset: StoredPreset) {
        require(!preset.metadata.builtin) { "内置预设不能删除" }
        val parent = preset.xmlFile.parentFile ?: error("预设路径无效")
        require(parent.canonicalFile.parentFile == userDir.canonicalFile) { "预设路径不属于用户目录" }
        check(parent.deleteRecursively()) { "删除预设失败" }
    }

    fun export(preset: StoredPreset): ByteArray {
        val metadata = preset.metadata
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write(toManifest(metadata).toString(2).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("dax-default.xml"))
            preset.xmlFile.inputStream().use { it.copyTo(zip) }
            zip.closeEntry()
        }
        return bytes.toByteArray()
    }

    fun import(bytes: ByteArray): StoredPreset {
        require(bytes.size in 1..(MAX_PACKAGE_BYTES)) { "预设包大小无效" }
        var manifest: String? = null
        var xml: String? = null
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                require(!entry.isDirectory) { "预设包不能包含目录项" }
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val count = zip.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= MAX_XML_BYTES) { "预设文件过大" }
                    output.write(buffer, 0, count)
                }
                when (entry.name) {
                    "manifest.json" -> { require(manifest == null) { "预设包包含重复元数据" }; manifest = output.toString(Charsets.UTF_8.name()) }
                    "dax-default.xml" -> { require(xml == null) { "预设包包含重复 XML" }; xml = output.toString(Charsets.UTF_8.name()) }
                    else -> error("预设包包含不支持的文件：${entry.name}")
                }
                zip.closeEntry()
            }
        }
        val parsed = parseManifest(manifest ?: error("缺少 manifest.json"))
        val xmlText = xml ?: error("缺少 dax-default.xml")
        validateMetadata(parsed)
        validateXml(xmlText)
        return save(parsed.name, parsed.description, parsed.author, parsed.supportedDevices.joinToString(", "), xmlText)
    }

    private fun toManifest(metadata: PresetMetadata) = JSONObject().apply {
        put("name", metadata.name)
        put("description", metadata.description)
        put("author", metadata.author)
        put("supported_devices", JSONArray(metadata.supportedDevices))
        put("version", "1.0")
    }

    private fun parseManifest(text: String): PresetMetadata {
        val json = JSONObject(text)
        val devices = json.optJSONArray("supported_devices") ?: JSONArray()
        return PresetMetadata(
            id = UUID.randomUUID().toString(),
            name = json.optString("name"),
            description = json.optString("description"),
            author = json.optString("author"),
            supportedDevices = (0 until devices.length()).map { devices.optString(it) }.filter(String::isNotBlank),
            builtin = false,
        )
    }

    private fun validateMetadata(metadata: PresetMetadata) {
        require(metadata.name.isNotBlank()) { "请填写预设名称" }
        require(metadata.description.isNotBlank()) { "请填写内容说明" }
        require(metadata.author.isNotBlank()) { "请填写作者" }
        require(metadata.supportedDevices.isNotEmpty()) { "请填写支持设备" }
        require(metadata.name.length <= 80 && metadata.description.length <= 2000 && metadata.author.length <= 80) { "预设信息过长" }
    }

    private fun validateXml(xml: String) {
        require(xml.toByteArray(Charsets.UTF_8).size in 1..MAX_XML_BYTES) { "XML 文件大小无效" }
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(StringReader(xml))
        while (parser.next() != XmlPullParser.END_DOCUMENT) Unit
        require(xml.contains("dax", ignoreCase = true) || xml.contains("dolby", ignoreCase = true)) { "文件不是有效的 Dolby DAX 配置" }
    }

    private companion object {
        const val MAX_XML_BYTES = 4 * 1024 * 1024
        const val MAX_PACKAGE_BYTES = 8 * 1024 * 1024
    }
}
