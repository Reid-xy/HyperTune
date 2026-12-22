package io.github.HyperTune.compose.backend

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * HyperTune 本地调音数据库。
 *
 * 设计目标：把用户调音数据从「单个 JSON 文件」升级为「真正的结构化表」——
 * 每个参数占一列，一丝不苟地落进设备本地 SQLite 文件（应用私有目录，不联网、不上传）。
 * 整份配置写入被包在一个数据库事务里：要么全部成功，要么全部回滚，绝不出现写一半的脏数据。
 *
 * 表结构：
 * - meta                 单行：schema 版本、统一开关、IEQ 数字 ID、原厂备份大小、设备能力（逐列布尔）
 * - profiles             场景列表：id/name/group/混响参数，按 position 保序
 * - endpoints            每个 profile 真实存在的 endpoint_type
 * - scene_params         场景级参数（每个 profile 的外放/耳机各一行 + 统一视图各一行），27 列
 * - tuning_params        tuning 级参数（外放/耳机各一行），27 列
 * - eq_bands             图形均衡器频段（外放/耳机各 10 行）
 * - ieq_presets / ieq_bands       IEQ 预设与频段
 * - geq_presets / geq_bands       GEQ 预设与频段
 * - band_attributes      频段的 XML 原始属性（半结构化 KV，按行存）
 */
internal class TunerDatabase(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DATABASE_NAME, null, DATABASE_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(CREATE_META)
        db.execSQL(CREATE_PROFILES)
        db.execSQL(CREATE_ENDPOINTS)
        db.execSQL(CREATE_SCENE_PARAMS)
        db.execSQL(CREATE_TUNING_PARAMS)
        db.execSQL(CREATE_EQ_BANDS)
        db.execSQL(CREATE_IEQ_PRESETS)
        db.execSQL(CREATE_IEQ_BANDS)
        db.execSQL(CREATE_GEQ_PRESETS)
        db.execSQL(CREATE_GEQ_BANDS)
        db.execSQL(CREATE_BAND_ATTRIBUTES)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // v1 → v2：新增调节器四开关列，用 ALTER TABLE 增量升级，保留用户已有参数。
        if (oldVersion < 2) {
            listOf(
                "regulator_enable", "regulator_speaker_dist", "regulator_sibilance", "regulator_aerophone",
            ).forEach { col ->
                db.execSQL("ALTER TABLE $TABLE_TUNING_PARAMS ADD COLUMN $col INTEGER NOT NULL DEFAULT 0")
            }
        }
        // v2 → v3：新增齿音抑制四声道六段量（逗号分隔字符串，与原厂 value 同格式）。
        if (oldVersion < 3) {
            SIBILANCE_DB_COLUMNS.forEach { col ->
                db.execSQL("ALTER TABLE $TABLE_TUNING_PARAMS ADD COLUMN $col TEXT NOT NULL DEFAULT ''")
            }
        }
        // v3 → v4：新增低音详情页所需字段，ALTER TABLE 增量加列，保留用户已有参数。
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE $TABLE_TUNING_PARAMS ADD COLUMN bass_extraction_enable INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE $TABLE_TUNING_PARAMS ADD COLUMN slope_gain REAL NOT NULL DEFAULT 0")
            BASS_ARRAY_DB_COLUMNS.forEach { col ->
                db.execSQL("ALTER TABLE $TABLE_TUNING_PARAMS ADD COLUMN $col TEXT NOT NULL DEFAULT ''")
            }
        }
        // v4 → v5：新增调节器详情页（音色保留/压力量/失真斜率/管乐器抑制量）与扬声器距离页字段。
        if (oldVersion < 5) {
            listOf(
                "reg_timbre_preservation", "reg_distortion_slope", "dyn_speaker_optimization_amount",
            ).forEach { col ->
                db.execSQL("ALTER TABLE $TABLE_TUNING_PARAMS ADD COLUMN $col REAL NOT NULL DEFAULT 0")
            }
            REG_ARRAY_DB_COLUMNS.forEach { col ->
                db.execSQL("ALTER TABLE $TABLE_TUNING_PARAMS ADD COLUMN $col TEXT NOT NULL DEFAULT ''")
            }
        }
        // v5 → v6：新增多频段动态范围控制（MBDrc）字段，ALTER TABLE 增量加列，保留用户已有参数。
        if (oldVersion < 6) {
            listOf("mbdrc_bass_enable", "mbdrc_mid_treble_enable").forEach { col ->
                db.execSQL("ALTER TABLE $TABLE_TUNING_PARAMS ADD COLUMN $col INTEGER NOT NULL DEFAULT 0")
            }
            MBDRC_ARRAY_DB_COLUMNS.forEach { col ->
                db.execSQL("ALTER TABLE $TABLE_TUNING_PARAMS ADD COLUMN $col TEXT NOT NULL DEFAULT ''")
            }
        }
        // v6 → v7：缓存 MBDRC 精确节点能力，启动时不必重新读取系统 XML。
        if (oldVersion < 7) {
            listOf(
                CAP_FULL_MBDRC_BAND_GROUP, CAP_BASS_MBDRC_ENABLE, CAP_BASS_MBDRC_TUNING,
                CAP_MID_TREBLE_MBDRC_ENABLE, CAP_MID_TREBLE_MBDRC_TUNING,
            ).forEach { col -> db.execSQL("ALTER TABLE $TABLE_META ADD COLUMN $col INTEGER NOT NULL DEFAULT 0") }
        }
        // v7 → v8：标记精确设备能力是否已从原厂备份回填。
        if (oldVersion < 8) {
            db.execSQL("ALTER TABLE $TABLE_META ADD COLUMN $COL_CAPABILITY_SCHEMA_VERSION INTEGER NOT NULL DEFAULT 0")
        }
        // v8 → v9：缓存调节器功能是否真实存在。
        if (oldVersion < 9) {
            db.execSQL("ALTER TABLE $TABLE_META ADD COLUMN $CAP_REGULATOR INTEGER NOT NULL DEFAULT 0")
        }
        // v9 → v10：持久化首次检测得到的逐参数能力快照，后续启动不重新扫描设备。
        if (oldVersion < 10) {
            db.execSQL("ALTER TABLE $TABLE_META ADD COLUMN $COL_CAPABILITY_SNAPSHOT TEXT NOT NULL DEFAULT ''")
        }
        // 未来更高版本的迁移在此继续按版本追加，避免直接丢弃用户数据。
    }

    // ---------------------------------------------------------------- 会话元数据

    /** 读取缓存的设备能力与备份大小；meta 行不存在返回 null。 */
    @Synchronized
    fun loadMeta(): TunerSessionMeta? {
        val db = readableDatabase
        val cursor = db.query(TABLE_META, arrayOf("id"), "id=1", null, null, null, null)
        val exists = cursor.use { it.moveToFirst() }
        if (!exists) return null
        val row = db.query(TABLE_META, META_ALL_COLUMNS, "id=1", null, null, null, null).use { c ->
            if (!c.moveToFirst()) return null
            c.toMetaRow()
        }
        return TunerSessionMeta(
            capabilities = DolbyCapabilities(
                ieq = row[CAP_IEQ] as Boolean,
                hearingProtection = row[CAP_HEARING_PROTECTION] as Boolean,
                bassEnhancer = row[CAP_BASS_ENHANCER] as Boolean,
                virtualBass = row[CAP_VIRTUAL_BASS] as Boolean,
                virtualBassSubgains = row[CAP_VIRTUAL_BASS_SUBGAINS] as Boolean,
                virtualBassHarmgains = row[CAP_VIRTUAL_BASS_HARMGAINS] as Boolean,
                virtualBassRolloff = row[CAP_VIRTUAL_BASS_ROLLOFF] as Boolean,
                virtualBassBlendLinear = row[CAP_VIRTUAL_BASS_BLEND_LINEAR] as Boolean,
                virtualBassMode = row[CAP_VIRTUAL_BASS_MODE] as Boolean,
                virtualizerAngles = row[CAP_VIRTUALIZER_ANGLES] as Boolean,
                surround = row[CAP_SURROUND] as Boolean,
                dialogue = row[CAP_DIALOGUE] as Boolean,
                volumeBoost = row[CAP_VOLUME_BOOST] as Boolean,
                eqBands = row[CAP_EQ_BANDS] as Boolean,
                reverbSuppression = row[CAP_REVERB_SUPPRESSION] as Boolean,
                volumeLeveler = row[CAP_VOLUME_LEVELER] as Boolean,
                headphoneVirtualizer = row[CAP_HEADPHONE_VIRTUALIZER] as Boolean,
                headtracking = row[CAP_HEADTRACKING] as Boolean,
                sourceDistance = row[CAP_SOURCE_DISTANCE] as Boolean,
                lrAngle = row[CAP_LR_ANGLE] as Boolean,
                headphoneReverbGain = row[CAP_HEADPHONE_REVERB_GAIN] as Boolean,
                virtualizerStartBand = row[CAP_VIRTUALIZER_START_BAND] as Boolean,
                virtualizerStartBin = row[CAP_VIRTUALIZER_START_BIN] as Boolean,
                speakerBaseAngle = row[CAP_SPEAKER_BASE_ANGLE] as Boolean,
                rearSpeakerAngles = row[CAP_REAR_SPEAKER_ANGLES] as Boolean,
                fullMbdrcBandGroup = row[CAP_FULL_MBDRC_BAND_GROUP] as Boolean,
                bassMbdrcEnable = row[CAP_BASS_MBDRC_ENABLE] as Boolean,
                bassMbdrcTuning = row[CAP_BASS_MBDRC_TUNING] as Boolean,
                midTrebleMbdrcEnable = row[CAP_MID_TREBLE_MBDRC_ENABLE] as Boolean,
                midTrebleMbdrcTuning = row[CAP_MID_TREBLE_MBDRC_TUNING] as Boolean,
                regulator = row[CAP_REGULATOR] as Boolean,
            ),
            originalBackupBytes = row[COL_ORIGINAL_BACKUP_BYTES] as Long,
            capabilitySchemaVersion = row[COL_CAPABILITY_SCHEMA_VERSION] as Int,
            capabilitySnapshot = CapabilitySnapshot.fromJson(
                runCatching { org.json.JSONObject(row[COL_CAPABILITY_SNAPSHOT] as String) }.getOrNull(),
            ),
        )
    }

    /** 首次读原厂配置成功后写入元数据：只更新能力列与备份大小，不碰调音参数。 */
    @Synchronized
    fun saveMeta(value: TunerSessionMeta) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.execSQL("INSERT OR IGNORE INTO $TABLE_META (id) VALUES (1)")
            val cv = ContentValues().apply {
                put(COL_ORIGINAL_BACKUP_BYTES, value.originalBackupBytes)
                put(COL_CAPABILITY_SCHEMA_VERSION, 2)
                put(COL_CAPABILITY_SNAPSHOT, value.capabilitySnapshot?.toJson()?.toString().orEmpty())
                putBool(CAP_IEQ, value.capabilities.ieq)
                putBool(CAP_HEARING_PROTECTION, value.capabilities.hearingProtection)
                putBool(CAP_BASS_ENHANCER, value.capabilities.bassEnhancer)
                putBool(CAP_VIRTUAL_BASS, value.capabilities.virtualBass)
                putBool(CAP_VIRTUAL_BASS_SUBGAINS, value.capabilities.virtualBassSubgains)
                putBool(CAP_VIRTUAL_BASS_HARMGAINS, value.capabilities.virtualBassHarmgains)
                putBool(CAP_VIRTUAL_BASS_ROLLOFF, value.capabilities.virtualBassRolloff)
                putBool(CAP_VIRTUAL_BASS_BLEND_LINEAR, value.capabilities.virtualBassBlendLinear)
                putBool(CAP_VIRTUAL_BASS_MODE, value.capabilities.virtualBassMode)
                putBool(CAP_VIRTUALIZER_ANGLES, value.capabilities.virtualizerAngles)
                putBool(CAP_SURROUND, value.capabilities.surround)
                putBool(CAP_DIALOGUE, value.capabilities.dialogue)
                putBool(CAP_VOLUME_BOOST, value.capabilities.volumeBoost)
                putBool(CAP_EQ_BANDS, value.capabilities.eqBands)
                putBool(CAP_REVERB_SUPPRESSION, value.capabilities.reverbSuppression)
                putBool(CAP_VOLUME_LEVELER, value.capabilities.volumeLeveler)
                putBool(CAP_HEADPHONE_VIRTUALIZER, value.capabilities.headphoneVirtualizer)
                putBool(CAP_HEADTRACKING, value.capabilities.headtracking)
                putBool(CAP_SOURCE_DISTANCE, value.capabilities.sourceDistance)
                putBool(CAP_LR_ANGLE, value.capabilities.lrAngle)
                putBool(CAP_HEADPHONE_REVERB_GAIN, value.capabilities.headphoneReverbGain)
                putBool(CAP_VIRTUALIZER_START_BAND, value.capabilities.virtualizerStartBand)
                putBool(CAP_VIRTUALIZER_START_BIN, value.capabilities.virtualizerStartBin)
                putBool(CAP_SPEAKER_BASE_ANGLE, value.capabilities.speakerBaseAngle)
                putBool(CAP_REAR_SPEAKER_ANGLES, value.capabilities.rearSpeakerAngles)
                putBool(CAP_FULL_MBDRC_BAND_GROUP, value.capabilities.fullMbdrcBandGroup)
                putBool(CAP_BASS_MBDRC_ENABLE, value.capabilities.bassMbdrcEnable)
                putBool(CAP_BASS_MBDRC_TUNING, value.capabilities.bassMbdrcTuning)
                putBool(CAP_MID_TREBLE_MBDRC_ENABLE, value.capabilities.midTrebleMbdrcEnable)
                putBool(CAP_MID_TREBLE_MBDRC_TUNING, value.capabilities.midTrebleMbdrcTuning)
                putBool(CAP_REGULATOR, value.capabilities.regulator)
            }
            db.update(TABLE_META, cv, "id=1", null)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    // ---------------------------------------------------------------- 配置读写

    /** 是否有已保存的调音配置（profiles 表非空）。 */
    @Synchronized
    fun hasConfiguration(): Boolean {
        val cursor = readableDatabase.query(
            TABLE_PROFILES, arrayOf("position"), null, null, null, null, null, "1",
        )
        return cursor.use { it.moveToFirst() }
    }

    /** 读取整份配置；库为空返回 null，交给上层走首次读原厂配置。 */
    @Synchronized
    fun loadConfiguration(): TuningConfiguration? {
        val db = readableDatabase
        if (!hasConfiguration()) return null

        val metaRow = db.query(TABLE_META, META_FLAGS_COLUMNS, "id=1", null, null, null, null).use { c ->
            if (c.moveToFirst()) {
                mapOf(
                    COL_SCHEMA_VERSION to c.integer(COL_SCHEMA_VERSION),
                    COL_SPEAKER_UNIFIED to c.bool(COL_SPEAKER_UNIFIED),
                    COL_HEADPHONE_UNIFIED to c.bool(COL_HEADPHONE_UNIFIED),
                    COL_IEQ_NUMERIC_IDS to c.bool(COL_IEQ_NUMERIC_IDS),
                )
            } else {
                mapOf(
                    COL_SCHEMA_VERSION to 1,
                    COL_SPEAKER_UNIFIED to false,
                    COL_HEADPHONE_UNIFIED to false,
                    COL_IEQ_NUMERIC_IDS to false,
                )
            }
        }

        val profiles = db.query(
            TABLE_PROFILES, PROFILE_COLUMNS, null, null, null, null, "position ASC",
        ).use { c ->
            val result = mutableListOf<ProfileConfiguration>()
            while (c.moveToNext()) {
                val pos = c.integer("position")
                val speaker = loadScene(db, SCOPE_PROFILE, pos, CHANNEL_SPEAKER) ?: SceneParameters()
                val headphone = loadScene(db, SCOPE_PROFILE, pos, CHANNEL_HEADPHONE) ?: SceneParameters()
                val endpoints = db.query(
                    TABLE_ENDPOINTS, arrayOf("endpoint_id"), "profile_position=?", arrayOf(pos.toString()),
                    null, null, "endpoint_position ASC",
                ).use { ec ->
                    val list = mutableListOf<String>()
                    while (ec.moveToNext()) list += ec.str("endpoint_id")
                    list.ifEmpty { listOf("speaker", "headphone") }
                }
                result += ProfileConfiguration(
                    id = c.str("id"),
                    name = c.str("name"),
                    group = c.str("grp"),
                    speaker = speaker,
                    headphone = headphone,
                    reverbSuppression = c.bool("reverb_suppression"),
                    reverbSuppressionAmount = c.dbl("reverb_suppression_amount"),
                    headphoneReverbGain = c.dbl("headphone_reverb_gain"),
                    endpoints = endpoints,
                )
            }
            result
        }

        val speakerTuning = loadTuning(db, CHANNEL_SPEAKER)
        val headphoneTuning = loadTuning(db, CHANNEL_HEADPHONE)
        val ieqPresets = loadPresets(db, TABLE_IEQ_PRESETS, TABLE_IEQ_BANDS, "ieq")
        val geqPresets = loadGeqPresets(db)

        return TuningConfiguration(
            profiles = profiles,
            speakerTuning = speakerTuning,
            headphoneTuning = headphoneTuning,
            speakerUnified = metaRow[COL_SPEAKER_UNIFIED] as Boolean,
            headphoneUnified = metaRow[COL_HEADPHONE_UNIFIED] as Boolean,
            ieqPresets = ieqPresets,
            ieqNumericIds = metaRow[COL_IEQ_NUMERIC_IDS] as Boolean,
            geqPresets = geqPresets,
            speakerUnifiedScene = loadScene(db, SCOPE_UNIFIED, POSITION_UNIFIED, CHANNEL_SPEAKER),
            headphoneUnifiedScene = loadScene(db, SCOPE_UNIFIED, POSITION_UNIFIED, CHANNEL_HEADPHONE),
        )
    }

    /**
     * 整份配置单事务写入：先清空所有数据表，再逐表插入，最后更新 meta 标志位。
     * 事务保证任何一步失败都会回滚，绝不会留下写一半的配置。
     */
    @Synchronized
    fun saveConfiguration(configuration: TuningConfiguration) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            DATA_TABLES.forEach { db.delete(it, null, null) }
            db.execSQL("INSERT OR IGNORE INTO $TABLE_META (id) VALUES (1)")

            configuration.profiles.forEachIndexed { pos, profile ->
                db.insert(TABLE_PROFILES, null, ContentValues().apply {
                    put("position", pos)
                    put("id", profile.id)
                    put("name", profile.name)
                    put("grp", profile.group)
                    putBool("reverb_suppression", profile.reverbSuppression)
                    put("reverb_suppression_amount", profile.reverbSuppressionAmount)
                    put("headphone_reverb_gain", profile.headphoneReverbGain)
                })
                profile.endpoints.forEachIndexed { ei, endpoint ->
                    db.insert(TABLE_ENDPOINTS, null, ContentValues().apply {
                        put("profile_position", pos)
                        put("endpoint_position", ei)
                        put("endpoint_id", endpoint)
                    })
                }
                writeScene(db, SCOPE_PROFILE, pos, CHANNEL_SPEAKER, profile.speaker)
                writeScene(db, SCOPE_PROFILE, pos, CHANNEL_HEADPHONE, profile.headphone)
            }

            configuration.speakerUnifiedScene?.let {
                writeScene(db, SCOPE_UNIFIED, POSITION_UNIFIED, CHANNEL_SPEAKER, it)
            }
            configuration.headphoneUnifiedScene?.let {
                writeScene(db, SCOPE_UNIFIED, POSITION_UNIFIED, CHANNEL_HEADPHONE, it)
            }

            writeTuning(db, CHANNEL_SPEAKER, configuration.speakerTuning)
            writeTuning(db, CHANNEL_HEADPHONE, configuration.headphoneTuning)

            configuration.ieqPresets.forEachIndexed { pi, preset ->
                db.insert(TABLE_IEQ_PRESETS, null, ContentValues().apply {
                    put("preset_position", pi)
                    put("preset_id", preset.id)
                    put("name", preset.name)
                })
                preset.bands.forEachIndexed { bi, band ->
                    db.insert(TABLE_IEQ_BANDS, null, ContentValues().apply {
                        put("preset_position", pi)
                        put("band_position", bi)
                        put("frequency", band.frequency)
                        put("target", band.target)
                    })
                    writeAttributes(db, "ieq", pi, bi, band.attributes)
                }
            }

            configuration.geqPresets.forEachIndexed { pi, preset ->
                db.insert(TABLE_GEQ_PRESETS, null, ContentValues().apply {
                    put("preset_position", pi)
                    put("preset_id", preset.id)
                    put("name", preset.name)
                })
                preset.bands.forEachIndexed { bi, band ->
                    db.insert(TABLE_GEQ_BANDS, null, ContentValues().apply {
                        put("preset_position", pi)
                        put("band_position", bi)
                        put("frequency", band.frequency)
                        put("gain", band.gain)
                    })
                    writeAttributes(db, "geq", pi, bi, band.attributes)
                }
            }

            db.update(TABLE_META, ContentValues().apply {
                put(COL_SCHEMA_VERSION, SCHEMA_VERSION)
                putBool(COL_SPEAKER_UNIFIED, configuration.speakerUnified)
                putBool(COL_HEADPHONE_UNIFIED, configuration.headphoneUnified)
                putBool(COL_IEQ_NUMERIC_IDS, configuration.ieqNumericIds)
            }, "id=1", null)

            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** 恢复原厂/导入覆盖时清空全部数据，使下次启动回到首次读取原厂配置路径。 */
    @Synchronized
    fun clearAll() {
        val db = writableDatabase
        db.beginTransaction()
        try {
            ALL_DATA_AND_META_TABLES.forEach { db.execSQL("DELETE FROM $it") }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    // ---------------------------------------------------------------- 场景 / tuning 读写

    private fun writeScene(db: SQLiteDatabase, scope: String, pos: Int, channel: String, s: SceneParameters) {
        db.insert(TABLE_SCENE_PARAMS, null, ContentValues().apply {
            put("scope", scope)
            put("profile_position", pos)
            put("channel", channel)
            putBool("ieq_enable", s.ieqEnable)
            put("ieq_amount", s.ieqAmount)
            put("ieq_preset", s.ieqPreset)
            putBool("dialogue_enhancement", s.dialogueEnhancement)
            put("vocal_enhancement", s.vocalEnhancement)
            put("dialogue_ducking", s.dialogueDucking)
            putBool("bass_enhancement", s.bassEnhancement)
            putBool("virtual_bass", s.virtualBass)
            putBool("surround_enhancement", s.surroundEnhancement)
            put("surround_strength", s.surroundStrength)
            putBool("virtual_surround", s.virtualSurround)
            put("max_loudness", s.maxLoudness)
            putBool("volume_leveler_enabled", s.volumeLevelerEnabled)
            put("volume_leveler_amount", s.volumeLevelerAmount)
            put("volume_leveler_in_target", s.volumeLevelerInTarget)
            put("volume_leveler_out_target", s.volumeLevelerOutTarget)
            putBool("hearing_protection_enable", s.hearingProtectionEnable)
            put("hearing_protection_rms_averaging", s.hearingProtectionRmsAveraging)
            put("hearing_protection_rms_attenuation", s.hearingProtectionRmsAttenuation)
            put("hearing_protection_attack", s.hearingProtectionAttack)
            put("hearing_protection_release", s.hearingProtectionRelease)
            putBool("headphone_virtualizer", s.headphoneVirtualizer)
            putBool("headtracking_enabled", s.headtrackingEnabled)
            put("source_distance", s.sourceDistance)
            put("lr_angle", s.lrAngle)
            put("virtualizer_start_band", s.virtualizerStartBand)
            put("virtualizer_start_bin", s.virtualizerStartBin)
        })
    }

    private fun loadScene(db: SQLiteDatabase, scope: String, pos: Int, channel: String): SceneParameters? =
        db.query(
            TABLE_SCENE_PARAMS, SCENE_COLUMNS,
            "scope=? AND profile_position=? AND channel=?",
            arrayOf(scope, pos.toString(), channel), null, null, null,
        ).use { c ->
            if (!c.moveToFirst()) return null
            SceneParameters(
                ieqEnable = c.bool("ieq_enable"),
                ieqAmount = c.dbl("ieq_amount"),
                ieqPreset = c.str("ieq_preset"),
                dialogueEnhancement = c.bool("dialogue_enhancement"),
                vocalEnhancement = c.dbl("vocal_enhancement"),
                dialogueDucking = c.dbl("dialogue_ducking"),
                bassEnhancement = c.bool("bass_enhancement"),
                virtualBass = c.bool("virtual_bass"),
                surroundEnhancement = c.bool("surround_enhancement"),
                surroundStrength = c.dbl("surround_strength"),
                virtualSurround = c.bool("virtual_surround"),
                maxLoudness = c.dbl("max_loudness"),
                volumeLevelerEnabled = c.bool("volume_leveler_enabled"),
                volumeLevelerAmount = c.dbl("volume_leveler_amount"),
                volumeLevelerInTarget = c.dbl("volume_leveler_in_target"),
                volumeLevelerOutTarget = c.dbl("volume_leveler_out_target"),
                hearingProtectionEnable = c.bool("hearing_protection_enable"),
                hearingProtectionRmsAveraging = c.dbl("hearing_protection_rms_averaging"),
                hearingProtectionRmsAttenuation = c.dbl("hearing_protection_rms_attenuation"),
                hearingProtectionAttack = c.dbl("hearing_protection_attack"),
                hearingProtectionRelease = c.dbl("hearing_protection_release"),
                headphoneVirtualizer = c.bool("headphone_virtualizer"),
                headtrackingEnabled = c.bool("headtracking_enabled"),
                sourceDistance = c.dbl("source_distance"),
                lrAngle = c.dbl("lr_angle"),
                virtualizerStartBand = c.dbl("virtualizer_start_band"),
                virtualizerStartBin = c.dbl("virtualizer_start_bin"),
            )
        }

    private fun writeTuning(db: SQLiteDatabase, channel: String, t: TuningParameters) {
        db.insert(TABLE_TUNING_PARAMS, null, ContentValues().apply {
            put("channel", channel)
            put("regulator_enable", if (t.regulator.regulatorEnable) 1 else 0)
            put("regulator_speaker_dist", if (t.regulator.speakerDistEnable) 1 else 0)
            put("regulator_sibilance", if (t.regulator.sibilanceSuppressEnable) 1 else 0)
            put("regulator_aerophone", if (t.regulator.aerophoneSuppressEnable) 1 else 0)
            val sib = t.regulator.sibilanceAmounts
            put(SIBILANCE_DB_COLUMNS[0], encodeSibilance(sib.left))
            put(SIBILANCE_DB_COLUMNS[1], encodeSibilance(sib.right))
            put(SIBILANCE_DB_COLUMNS[2], encodeSibilance(sib.leftSurround))
            put(SIBILANCE_DB_COLUMNS[3], encodeSibilance(sib.rightSurround))
            put("reg_timbre_preservation", t.regulator.timbrePreservation)
            put("reg_distortion_slope", t.regulator.distortionSlope)
            put("dyn_speaker_optimization_amount", t.dynamicSpeakerOptimizationAmount)
            put(REG_ARRAY_DB_COLUMNS[0], encodeArray(t.regulator.stressAmounts))
            put(REG_ARRAY_DB_COLUMNS[1], encodeArray(t.regulator.aerophoneAmounts))
            put(REG_ARRAY_DB_COLUMNS[2], encodeArray(t.speakerIntervals))
            put("mbdrc_bass_enable", if (t.bassMbdrcEnable) 1 else 0)
            put("mbdrc_mid_treble_enable", if (t.midTrebleMbdrcEnable) 1 else 0)
            put(MBDRC_ARRAY_DB_COLUMNS[0], encodeArray(t.fullMbdrcBandGroup))
            put(MBDRC_ARRAY_DB_COLUMNS[1], encodeArray(t.bassMbdrcTuning))
            put(MBDRC_ARRAY_DB_COLUMNS[2], encodeArray(t.midTrebleMbdrcTuning))
            put("bass_extraction_enable", if (t.bassExtractionEnable) 1 else 0)
            put("bass_boost", t.bassBoost)
            put("bass_width", t.bassWidth)
            put("bass_enhancer_cutoff", t.bassEnhancerCutoff)
            put("bass_extraction_cutoff", t.bassExtractionCutoff)
            put("virtual_bass_gain", t.virtualBassGain)
            put("slope_gain", t.slopeGain)
            put("harmonic2", t.harmonic2)
            put("harmonic3", t.harmonic3)
            put("harmonic4", t.harmonic4)
            // 旧四列用数组前几段回填，保持旧版本读取兼容（harmgains 原前四段 = base/2/3/4）。
            put("harmgain_base", t.harmgains.getOrNull(0) ?: 0.0)
            put("harmgain2", t.harmgains.getOrNull(1) ?: 0.0)
            put("harmgain3", t.harmgains.getOrNull(2) ?: 0.0)
            put("harmgain4", t.harmgains.getOrNull(3) ?: 0.0)
            put("rolloff_gain", t.rolloffGain)
            put("blend_linear_gain", t.blendLinearGain)
            put("mix_frequency_low", t.mixFrequencies.getOrNull(0) ?: 20.0)
            put("mix_frequency_high", t.mixFrequencies.getOrNull(1) ?: 680.0)
            put("source_band_low", t.sourceBandLow)
            put("source_band_high", t.sourceBandHigh)
            put("mix_band_low", t.mixBandLow)
            put("mix_band_high", t.mixBandHigh)
            put("virtual_bass_mode", t.virtualBassMode)
            put(BASS_ARRAY_DB_COLUMNS[0], encodeArray(t.harmgains))
            put(BASS_ARRAY_DB_COLUMNS[1], encodeArray(t.compressorTuning))
            put(BASS_ARRAY_DB_COLUMNS[2], encodeArray(t.hybgains))
            put(BASS_ARRAY_DB_COLUMNS[3], encodeArray(t.mixFrequencies))
            put(BASS_ARRAY_DB_COLUMNS[4], encodeArray(t.blendLinearSeparated))
            put("front_angle", t.frontAngle)
            put("height_angle", t.heightAngle)
            put("surround_angle", t.surroundAngle)
            put("speaker_base_angle", t.speakerBaseAngle)
            put("rear_height_angle", t.rearHeightAngle)
            put("rear_surround_angle", t.rearSurroundAngle)
        })
        t.eqBands.forEachIndexed { i, band ->
            db.insert(TABLE_EQ_BANDS, null, ContentValues().apply {
                put("channel", channel)
                put("band_position", i)
                put("frequency", band.frequency)
                put("gain_left", band.gainLeft)
                put("gain_right", band.gainRight)
            })
        }
    }

    private fun loadTuning(db: SQLiteDatabase, channel: String): TuningParameters {
        val eqBands = db.query(
            TABLE_EQ_BANDS, arrayOf("frequency", "gain_left", "gain_right"),
            "channel=?", arrayOf(channel), null, null, "band_position ASC",
        ).use { c ->
            val list = mutableListOf<EqBandConfiguration>()
            while (c.moveToNext()) {
                list += EqBandConfiguration(c.dbl("frequency"), c.dbl("gain_left"), c.dbl("gain_right"))
            }
            list
        }
        return db.query(
            TABLE_TUNING_PARAMS, TUNING_COLUMNS, "channel=?", arrayOf(channel), null, null, null,
        ).use { c ->
            if (!c.moveToFirst()) {
                TuningParameters(eqBands = eqBands.ifEmpty { defaultEqBands() })
            } else {
                TuningParameters(
                    regulator = RegulatorParameters(
                        regulatorEnable = c.integer("regulator_enable") != 0,
                        speakerDistEnable = c.integer("regulator_speaker_dist") != 0,
                        sibilanceSuppressEnable = c.integer("regulator_sibilance") != 0,
                        aerophoneSuppressEnable = c.integer("regulator_aerophone") != 0,
                        sibilanceAmounts = SibilanceAmounts(
                            left = decodeSibilance(c.str(SIBILANCE_DB_COLUMNS[0])),
                            right = decodeSibilance(c.str(SIBILANCE_DB_COLUMNS[1])),
                            leftSurround = decodeSibilance(c.str(SIBILANCE_DB_COLUMNS[2])),
                            rightSurround = decodeSibilance(c.str(SIBILANCE_DB_COLUMNS[3])),
                        ),
                        timbrePreservation = c.dbl("reg_timbre_preservation"),
                        distortionSlope = c.dbl("reg_distortion_slope"),
                        stressAmounts = decodeArray(c.str(REG_ARRAY_DB_COLUMNS[0])),
                        aerophoneAmounts = decodeArray(c.str(REG_ARRAY_DB_COLUMNS[1])),
                    ),
                    dynamicSpeakerOptimizationAmount = c.dbl("dyn_speaker_optimization_amount"),
                    speakerIntervals = decodeArray(c.str(REG_ARRAY_DB_COLUMNS[2])),
                    fullMbdrcBandGroup = decodeArray(c.str(MBDRC_ARRAY_DB_COLUMNS[0])),
                    bassMbdrcEnable = c.integer("mbdrc_bass_enable") != 0,
                    bassMbdrcTuning = decodeArray(c.str(MBDRC_ARRAY_DB_COLUMNS[1])),
                    midTrebleMbdrcEnable = c.integer("mbdrc_mid_treble_enable") != 0,
                    midTrebleMbdrcTuning = decodeArray(c.str(MBDRC_ARRAY_DB_COLUMNS[2])),
                    bassExtractionEnable = c.integer("bass_extraction_enable") != 0,
                    bassBoost = c.dbl("bass_boost"),
                    bassWidth = c.dbl("bass_width"),
                    bassEnhancerCutoff = c.dbl("bass_enhancer_cutoff"),
                    bassExtractionCutoff = c.dbl("bass_extraction_cutoff"),
                    virtualBassGain = c.dbl("virtual_bass_gain"),
                    slopeGain = c.dbl("slope_gain"),
                    harmonic2 = c.dbl("harmonic2"),
                    harmonic3 = c.dbl("harmonic3"),
                    harmonic4 = c.dbl("harmonic4"),
                    // 新数组列优先；为空时从旧列回填（升级自 v3 的旧数据）。
                    harmgains = c.str(BASS_ARRAY_DB_COLUMNS[0]).takeIf(String::isNotBlank)
                        ?.let(::decodeArray)
                        ?: listOf(c.dbl("harmgain_base"), c.dbl("harmgain2"), c.dbl("harmgain3"), c.dbl("harmgain4")),
                    compressorTuning = decodeArray(c.str(BASS_ARRAY_DB_COLUMNS[1])),
                    hybgains = decodeArray(c.str(BASS_ARRAY_DB_COLUMNS[2])),
                    mixFrequencies = c.str(BASS_ARRAY_DB_COLUMNS[3]).takeIf(String::isNotBlank)
                        ?.let(::decodeArray)
                        ?: listOf(c.dbl("mix_frequency_low"), c.dbl("mix_frequency_high")),
                    blendLinearSeparated = decodeArray(c.str(BASS_ARRAY_DB_COLUMNS[4])),
                    rolloffGain = c.dbl("rolloff_gain"),
                    blendLinearGain = c.dbl("blend_linear_gain"),
                    sourceBandLow = c.dbl("source_band_low"),
                    sourceBandHigh = c.dbl("source_band_high"),
                    mixBandLow = c.dbl("mix_band_low"),
                    mixBandHigh = c.dbl("mix_band_high"),
                    virtualBassMode = c.integer("virtual_bass_mode"),
                    frontAngle = c.dbl("front_angle"),
                    heightAngle = c.dbl("height_angle"),
                    surroundAngle = c.dbl("surround_angle"),
                    speakerBaseAngle = c.dbl("speaker_base_angle"),
                    rearHeightAngle = c.dbl("rear_height_angle"),
                    rearSurroundAngle = c.dbl("rear_surround_angle"),
                    eqBands = eqBands.ifEmpty { defaultEqBands() },
                )
            }
        }
    }

    // ---------------------------------------------------------------- IEQ / GEQ

    private fun loadPresets(
        db: SQLiteDatabase, presetTable: String, bandTable: String, owner: String,
    ): List<IeqPresetConfiguration> = db.query(
        presetTable, arrayOf("preset_position", "preset_id", "name"), null, null, null, null, "preset_position ASC",
    ).use { c ->
        val result = mutableListOf<IeqPresetConfiguration>()
        while (c.moveToNext()) {
            val pos = c.integer("preset_position")
            val bands = db.query(
                bandTable, arrayOf("band_position", "frequency", "target"),
                "preset_position=?", arrayOf(pos.toString()), null, null, "band_position ASC",
            ).use { bc ->
                val list = mutableListOf<IeqBandConfiguration>()
                while (bc.moveToNext()) {
                    list += IeqBandConfiguration(
                        frequency = bc.dbl("frequency"),
                        target = bc.dbl("target"),
                        attributes = loadAttributes(db, owner, pos, bc.integer("band_position")),
                    )
                }
                list
            }
            result += IeqPresetConfiguration(id = c.str("preset_id"), name = c.str("name"), bands = bands)
        }
        result
    }

    private fun loadGeqPresets(db: SQLiteDatabase): List<GraphicEqualizerPresetConfiguration> =
        db.query(
            TABLE_GEQ_PRESETS, arrayOf("preset_position", "preset_id", "name"),
            null, null, null, null, "preset_position ASC",
        ).use { c ->
            val result = mutableListOf<GraphicEqualizerPresetConfiguration>()
            while (c.moveToNext()) {
                val pos = c.integer("preset_position")
                val bands = db.query(
                    TABLE_GEQ_BANDS, arrayOf("band_position", "frequency", "gain"),
                    "preset_position=?", arrayOf(pos.toString()), null, null, "band_position ASC",
                ).use { bc ->
                    val list = mutableListOf<GraphicEqualizerBandConfiguration>()
                    while (bc.moveToNext()) {
                        list += GraphicEqualizerBandConfiguration(
                            frequency = bc.dbl("frequency"),
                            gain = bc.dbl("gain"),
                            attributes = loadAttributes(db, "geq", pos, bc.integer("band_position")),
                        )
                    }
                    list
                }
                result += GraphicEqualizerPresetConfiguration(
                    id = c.str("preset_id"), name = c.str("name"), bands = bands,
                )
            }
            result
        }

    private fun writeAttributes(
        db: SQLiteDatabase, owner: String, presetPos: Int, bandPos: Int, attrs: Map<String, String>,
    ) {
        attrs.forEach { (key, value) ->
            db.insert(TABLE_BAND_ATTRIBUTES, null, ContentValues().apply {
                put("owner", owner)
                put("preset_position", presetPos)
                put("band_position", bandPos)
                put("attr_key", key)
                put("attr_value", value)
            })
        }
    }

    private fun loadAttributes(db: SQLiteDatabase, owner: String, presetPos: Int, bandPos: Int): Map<String, String> =
        db.query(
            TABLE_BAND_ATTRIBUTES, arrayOf("attr_key", "attr_value"),
            "owner=? AND preset_position=? AND band_position=?",
            arrayOf(owner, presetPos.toString(), bandPos.toString()), null, null, null,
        ).use { c ->
            val map = mutableMapOf<String, String>()
            while (c.moveToNext()) map[c.str("attr_key")] = c.str("attr_value")
            map
        }

    // ---------------------------------------------------------------- 工具

    private fun ContentValues.putBool(key: String, value: Boolean) {
        put(key, if (value) 1 else 0)
    }

    private fun Cursor.bool(key: String): Boolean = getInt(getColumnIndexOrThrow(key)) != 0
    private fun Cursor.dbl(key: String): Double = getDouble(getColumnIndexOrThrow(key))
    private fun Cursor.integer(key: String): Int = getInt(getColumnIndexOrThrow(key))
    private fun Cursor.str(key: String): String = getString(getColumnIndexOrThrow(key)) ?: ""

    /** 齿音抑制一段量序列化：整数原样写，避免浮点尾数（与 XML 原厂 value 同格式）。 */
    private fun encodeSibilance(values: List<Double>): String =
        List(SIBILANCE_BAND_COUNT) { i ->
            val v = values.getOrNull(i) ?: 0.0
            if (v == v.toLong().toDouble()) v.toLong().toString() else v.toString()
        }.joinToString(",")

    /** 反序列化齿音抑制一段量；缺段补 0、非法值补 0，保证恒为 6 段。 */
    private fun decodeSibilance(raw: String): List<Double> {
        val parsed = raw.split(',').mapNotNull { it.trim().toDoubleOrNull() }
        return List(SIBILANCE_BAND_COUNT) { i ->
            parsed.getOrNull(i)?.takeIf(Double::isFinite) ?: 0.0
        }
    }

    /** 可变长数组序列化：整数原样写，与原厂 value 逗号格式一致。 */
    private fun encodeArray(values: List<Double>): String = values.joinToString(",") { v ->
        if (v == v.toLong().toDouble()) v.toLong().toString() else v.toString()
    }

    /** 可变长数组反序列化：段数完全由存储值决定，非法值补 0；空串返回空列表。 */
    private fun decodeArray(raw: String): List<Double> {
        if (raw.isBlank()) return emptyList()
        return raw.split(',').map { part ->
            part.trim().toDoubleOrNull()?.takeIf(Double::isFinite) ?: 0.0
        }
    }

    private fun Cursor.toMetaRow(): Map<String, Any> = buildMap {
        META_ALL_COLUMNS.forEach { col ->
            val idx = getColumnIndexOrThrow(col)
            put(col, when (col) {
                COL_ORIGINAL_BACKUP_BYTES -> getLong(idx)
                COL_SCHEMA_VERSION, COL_CAPABILITY_SCHEMA_VERSION -> getInt(idx)
                COL_CAPABILITY_SNAPSHOT -> getString(idx).orEmpty()
                else -> getInt(idx) != 0
            })
        }
    }

    companion object {
        private const val DATABASE_NAME = "hypertune_tuning.db"
        private const val DATABASE_VERSION = 10
        /** v6 新增 MBDrc 可变长数组列：全频段分组 / 低音调谐 / 中高频调谐。 */
        private val MBDRC_ARRAY_DB_COLUMNS = arrayOf(
            "mbdrc_full_band_group", "mbdrc_bass_tuning", "mbdrc_mid_treble_tuning",
        )
        /** v4 新增低音可变长数组列（逗号分隔串，与原厂 value 同格式）。 */
        private val BASS_ARRAY_DB_COLUMNS = arrayOf(
            "bass_harmgains", "bass_compressor_tuning", "bass_hybgains",
            "bass_mix_frequencies", "bass_blend_linear_separated",
        )
        /** v5 新增可变长声道数组列：压力量 / 管乐器抑制量 / 扬声器间隔。 */
        private val REG_ARRAY_DB_COLUMNS = arrayOf(
            "reg_stress_amounts", "reg_aerophone_amounts", "speaker_intervals",
        )
        /** 齿音抑制四声道六段量的数据库列名（顺序与 SIBILANCE_AMOUNT_TAGS 一致）。 */
        private val SIBILANCE_DB_COLUMNS = arrayOf(
            "sib_left", "sib_right", "sib_left_surround", "sib_right_surround",
        )
        private const val SCHEMA_VERSION = 1

        private const val TABLE_META = "meta"
        private const val TABLE_PROFILES = "profiles"
        private const val TABLE_ENDPOINTS = "endpoints"
        private const val TABLE_SCENE_PARAMS = "scene_params"
        private const val TABLE_TUNING_PARAMS = "tuning_params"
        private const val TABLE_EQ_BANDS = "eq_bands"
        private const val TABLE_IEQ_PRESETS = "ieq_presets"
        private const val TABLE_IEQ_BANDS = "ieq_bands"
        private const val TABLE_GEQ_PRESETS = "geq_presets"
        private const val TABLE_GEQ_BANDS = "geq_bands"
        private const val TABLE_BAND_ATTRIBUTES = "band_attributes"

        private const val SCOPE_PROFILE = "profile"
        private const val SCOPE_UNIFIED = "unified"
        private const val POSITION_UNIFIED = -1
        private const val CHANNEL_SPEAKER = "speaker"
        private const val CHANNEL_HEADPHONE = "headphone"

        private const val COL_SCHEMA_VERSION = "schema_version"
        private const val COL_SPEAKER_UNIFIED = "speaker_unified"
        private const val COL_HEADPHONE_UNIFIED = "headphone_unified"
        private const val COL_IEQ_NUMERIC_IDS = "ieq_numeric_ids"
        private const val COL_ORIGINAL_BACKUP_BYTES = "original_backup_bytes"
        private const val COL_CAPABILITY_SCHEMA_VERSION = "capability_schema_version"

        private const val CAP_IEQ = "cap_ieq"
        private const val CAP_HEARING_PROTECTION = "cap_hearing_protection"
        private const val CAP_BASS_ENHANCER = "cap_bass_enhancer"
        private const val CAP_VIRTUAL_BASS = "cap_virtual_bass"
        private const val CAP_VIRTUAL_BASS_SUBGAINS = "cap_virtual_bass_subgains"
        private const val CAP_VIRTUAL_BASS_HARMGAINS = "cap_virtual_bass_harmgains"
        private const val CAP_VIRTUAL_BASS_ROLLOFF = "cap_virtual_bass_rolloff"
        private const val CAP_VIRTUAL_BASS_BLEND_LINEAR = "cap_virtual_bass_blend_linear"
        private const val CAP_VIRTUAL_BASS_MODE = "cap_virtual_bass_mode"
        private const val CAP_VIRTUALIZER_ANGLES = "cap_virtualizer_angles"
        private const val CAP_SURROUND = "cap_surround"
        private const val CAP_DIALOGUE = "cap_dialogue"
        private const val CAP_VOLUME_BOOST = "cap_volume_boost"
        private const val CAP_EQ_BANDS = "cap_eq_bands"
        private const val CAP_REVERB_SUPPRESSION = "cap_reverb_suppression"
        private const val CAP_VOLUME_LEVELER = "cap_volume_leveler"
        private const val CAP_HEADPHONE_VIRTUALIZER = "cap_headphone_virtualizer"
        private const val CAP_HEADTRACKING = "cap_headtracking"
        private const val CAP_SOURCE_DISTANCE = "cap_source_distance"
        private const val CAP_LR_ANGLE = "cap_lr_angle"
        private const val CAP_HEADPHONE_REVERB_GAIN = "cap_headphone_reverb_gain"
        private const val CAP_VIRTUALIZER_START_BAND = "cap_virtualizer_start_band"
        private const val CAP_VIRTUALIZER_START_BIN = "cap_virtualizer_start_bin"
        private const val CAP_SPEAKER_BASE_ANGLE = "cap_speaker_base_angle"
        private const val CAP_REAR_SPEAKER_ANGLES = "cap_rear_speaker_angles"
        private const val CAP_FULL_MBDRC_BAND_GROUP = "cap_full_mbdrc_band_group"
        private const val CAP_BASS_MBDRC_ENABLE = "cap_bass_mbdrc_enable"
        private const val CAP_BASS_MBDRC_TUNING = "cap_bass_mbdrc_tuning"
        private const val CAP_MID_TREBLE_MBDRC_ENABLE = "cap_mid_treble_mbdrc_enable"
        private const val CAP_MID_TREBLE_MBDRC_TUNING = "cap_mid_treble_mbdrc_tuning"
        private const val CAP_REGULATOR = "cap_regulator"
        private const val COL_CAPABILITY_SNAPSHOT = "capability_snapshot"

        private val CAPABILITY_COLUMNS = listOf(
            CAP_IEQ, CAP_HEARING_PROTECTION, CAP_BASS_ENHANCER, CAP_VIRTUAL_BASS,
            CAP_VIRTUAL_BASS_SUBGAINS, CAP_VIRTUAL_BASS_HARMGAINS, CAP_VIRTUAL_BASS_ROLLOFF,
            CAP_VIRTUAL_BASS_BLEND_LINEAR, CAP_VIRTUAL_BASS_MODE, CAP_VIRTUALIZER_ANGLES,
            CAP_SURROUND, CAP_DIALOGUE, CAP_VOLUME_BOOST, CAP_EQ_BANDS, CAP_REVERB_SUPPRESSION,
            CAP_VOLUME_LEVELER, CAP_HEADPHONE_VIRTUALIZER, CAP_HEADTRACKING, CAP_SOURCE_DISTANCE,
            CAP_LR_ANGLE, CAP_HEADPHONE_REVERB_GAIN, CAP_VIRTUALIZER_START_BAND,
            CAP_VIRTUALIZER_START_BIN, CAP_SPEAKER_BASE_ANGLE, CAP_REAR_SPEAKER_ANGLES,
            CAP_FULL_MBDRC_BAND_GROUP, CAP_BASS_MBDRC_ENABLE, CAP_BASS_MBDRC_TUNING,
            CAP_MID_TREBLE_MBDRC_ENABLE, CAP_MID_TREBLE_MBDRC_TUNING, CAP_REGULATOR,
        )

        private val META_FLAGS_COLUMNS = arrayOf(
            COL_SCHEMA_VERSION, COL_SPEAKER_UNIFIED, COL_HEADPHONE_UNIFIED, COL_IEQ_NUMERIC_IDS,
        )
        private val META_ALL_COLUMNS = (listOf(
            COL_ORIGINAL_BACKUP_BYTES, COL_CAPABILITY_SCHEMA_VERSION, COL_CAPABILITY_SNAPSHOT, COL_SCHEMA_VERSION, COL_SPEAKER_UNIFIED,
            COL_HEADPHONE_UNIFIED, COL_IEQ_NUMERIC_IDS,
        ) + CAPABILITY_COLUMNS).toTypedArray()

        private val PROFILE_COLUMNS = arrayOf(
            "position", "id", "name", "grp", "reverb_suppression",
            "reverb_suppression_amount", "headphone_reverb_gain",
        )

        private val SCENE_COLUMNS = arrayOf(
            "ieq_enable", "ieq_amount", "ieq_preset", "dialogue_enhancement", "vocal_enhancement",
            "dialogue_ducking", "bass_enhancement", "virtual_bass", "surround_enhancement",
            "surround_strength", "virtual_surround", "max_loudness", "volume_leveler_enabled",
            "volume_leveler_amount", "volume_leveler_in_target", "volume_leveler_out_target",
            "hearing_protection_enable", "hearing_protection_rms_averaging",
            "hearing_protection_rms_attenuation", "hearing_protection_attack", "hearing_protection_release",
            "headphone_virtualizer", "headtracking_enabled", "source_distance", "lr_angle",
            "virtualizer_start_band", "virtualizer_start_bin",
        )

        private val TUNING_COLUMNS = arrayOf(
            "regulator_enable", "regulator_speaker_dist", "regulator_sibilance", "regulator_aerophone",
            *SIBILANCE_DB_COLUMNS,
            "reg_timbre_preservation", "reg_distortion_slope", "dyn_speaker_optimization_amount",
            *REG_ARRAY_DB_COLUMNS,
            "mbdrc_bass_enable", "mbdrc_mid_treble_enable", *MBDRC_ARRAY_DB_COLUMNS,
            "bass_extraction_enable", "bass_boost", "bass_width", "bass_enhancer_cutoff",
            "bass_extraction_cutoff", "virtual_bass_gain", "slope_gain",
            "harmonic2", "harmonic3", "harmonic4", "harmgain_base",
            "harmgain2", "harmgain3", "harmgain4", "rolloff_gain", "blend_linear_gain",
            "mix_frequency_low", "mix_frequency_high", "source_band_low", "source_band_high",
            "mix_band_low", "mix_band_high", "virtual_bass_mode", "front_angle", "height_angle",
            "surround_angle", "speaker_base_angle", "rear_height_angle", "rear_surround_angle",
            *BASS_ARRAY_DB_COLUMNS,
        )

        private val DATA_TABLES = listOf(
            TABLE_PROFILES, TABLE_ENDPOINTS, TABLE_SCENE_PARAMS, TABLE_TUNING_PARAMS,
            TABLE_EQ_BANDS, TABLE_IEQ_PRESETS, TABLE_IEQ_BANDS, TABLE_GEQ_PRESETS,
            TABLE_GEQ_BANDS, TABLE_BAND_ATTRIBUTES,
        )
        private val ALL_DATA_AND_META_TABLES = DATA_TABLES + TABLE_META

        private val CREATE_META = """
            CREATE TABLE $TABLE_META (
                id INTEGER PRIMARY KEY CHECK(id=1),
                $COL_SCHEMA_VERSION INTEGER NOT NULL DEFAULT 1,
                $COL_SPEAKER_UNIFIED INTEGER NOT NULL DEFAULT 0,
                $COL_HEADPHONE_UNIFIED INTEGER NOT NULL DEFAULT 0,
                $COL_IEQ_NUMERIC_IDS INTEGER NOT NULL DEFAULT 0,
                $COL_ORIGINAL_BACKUP_BYTES INTEGER NOT NULL DEFAULT 0,
                $COL_CAPABILITY_SCHEMA_VERSION INTEGER NOT NULL DEFAULT 1,
                $COL_CAPABILITY_SNAPSHOT TEXT NOT NULL DEFAULT '',
                ${CAPABILITY_COLUMNS.joinToString(",\n") { "$it INTEGER NOT NULL DEFAULT 0" }}
            )
        """.trimIndent()

        private val CREATE_PROFILES = """
            CREATE TABLE $TABLE_PROFILES (
                position INTEGER PRIMARY KEY,
                id TEXT NOT NULL,
                name TEXT NOT NULL,
                grp TEXT NOT NULL,
                reverb_suppression INTEGER NOT NULL,
                reverb_suppression_amount REAL NOT NULL,
                headphone_reverb_gain REAL NOT NULL
            )
        """.trimIndent()

        private val CREATE_ENDPOINTS = """
            CREATE TABLE $TABLE_ENDPOINTS (
                profile_position INTEGER NOT NULL,
                endpoint_position INTEGER NOT NULL,
                endpoint_id TEXT NOT NULL,
                PRIMARY KEY (profile_position, endpoint_position)
            )
        """.trimIndent()

        private val CREATE_SCENE_PARAMS = """
            CREATE TABLE $TABLE_SCENE_PARAMS (
                scope TEXT NOT NULL,
                profile_position INTEGER NOT NULL,
                channel TEXT NOT NULL,
                ieq_enable INTEGER NOT NULL, ieq_amount REAL NOT NULL, ieq_preset TEXT NOT NULL,
                dialogue_enhancement INTEGER NOT NULL, vocal_enhancement REAL NOT NULL,
                dialogue_ducking REAL NOT NULL, bass_enhancement INTEGER NOT NULL,
                virtual_bass INTEGER NOT NULL, surround_enhancement INTEGER NOT NULL,
                surround_strength REAL NOT NULL, virtual_surround INTEGER NOT NULL,
                max_loudness REAL NOT NULL, volume_leveler_enabled INTEGER NOT NULL,
                volume_leveler_amount REAL NOT NULL, volume_leveler_in_target REAL NOT NULL,
                volume_leveler_out_target REAL NOT NULL, hearing_protection_enable INTEGER NOT NULL,
                hearing_protection_rms_averaging REAL NOT NULL,
                hearing_protection_rms_attenuation REAL NOT NULL,
                hearing_protection_attack REAL NOT NULL, hearing_protection_release REAL NOT NULL,
                headphone_virtualizer INTEGER NOT NULL, headtracking_enabled INTEGER NOT NULL,
                source_distance REAL NOT NULL, lr_angle REAL NOT NULL,
                virtualizer_start_band REAL NOT NULL, virtualizer_start_bin REAL NOT NULL,
                PRIMARY KEY (scope, profile_position, channel)
            )
        """.trimIndent()

        private val CREATE_TUNING_PARAMS = """
            CREATE TABLE $TABLE_TUNING_PARAMS (
                channel TEXT PRIMARY KEY,
                regulator_enable INTEGER NOT NULL DEFAULT 0,
                regulator_speaker_dist INTEGER NOT NULL DEFAULT 0,
                regulator_sibilance INTEGER NOT NULL DEFAULT 0,
                regulator_aerophone INTEGER NOT NULL DEFAULT 0,
                sib_left TEXT NOT NULL DEFAULT '', sib_right TEXT NOT NULL DEFAULT '',
                sib_left_surround TEXT NOT NULL DEFAULT '', sib_right_surround TEXT NOT NULL DEFAULT '',
                reg_timbre_preservation REAL NOT NULL DEFAULT 0,
                reg_distortion_slope REAL NOT NULL DEFAULT 0,
                dyn_speaker_optimization_amount REAL NOT NULL DEFAULT 0,
                reg_stress_amounts TEXT NOT NULL DEFAULT '',
                reg_aerophone_amounts TEXT NOT NULL DEFAULT '',
                speaker_intervals TEXT NOT NULL DEFAULT '',
                mbdrc_bass_enable INTEGER NOT NULL DEFAULT 0,
                mbdrc_mid_treble_enable INTEGER NOT NULL DEFAULT 0,
                mbdrc_full_band_group TEXT NOT NULL DEFAULT '',
                mbdrc_bass_tuning TEXT NOT NULL DEFAULT '',
                mbdrc_mid_treble_tuning TEXT NOT NULL DEFAULT '',
                bass_extraction_enable INTEGER NOT NULL DEFAULT 0,
                bass_boost REAL NOT NULL, bass_width REAL NOT NULL,
                bass_enhancer_cutoff REAL NOT NULL, bass_extraction_cutoff REAL NOT NULL,
                virtual_bass_gain REAL NOT NULL, slope_gain REAL NOT NULL,
                harmonic2 REAL NOT NULL, harmonic3 REAL NOT NULL,
                harmonic4 REAL NOT NULL, harmgain_base REAL NOT NULL, harmgain2 REAL NOT NULL,
                harmgain3 REAL NOT NULL, harmgain4 REAL NOT NULL, rolloff_gain REAL NOT NULL,
                blend_linear_gain REAL NOT NULL, mix_frequency_low REAL NOT NULL,
                mix_frequency_high REAL NOT NULL, source_band_low REAL NOT NULL,
                source_band_high REAL NOT NULL, mix_band_low REAL NOT NULL, mix_band_high REAL NOT NULL,
                virtual_bass_mode INTEGER NOT NULL, front_angle REAL NOT NULL, height_angle REAL NOT NULL,
                surround_angle REAL NOT NULL, speaker_base_angle REAL NOT NULL,
                rear_height_angle REAL NOT NULL, rear_surround_angle REAL NOT NULL,
                bass_harmgains TEXT NOT NULL DEFAULT '', bass_compressor_tuning TEXT NOT NULL DEFAULT '',
                bass_hybgains TEXT NOT NULL DEFAULT '', bass_mix_frequencies TEXT NOT NULL DEFAULT '',
                bass_blend_linear_separated TEXT NOT NULL DEFAULT ''
            )
        """.trimIndent()

        private val CREATE_EQ_BANDS = """
            CREATE TABLE $TABLE_EQ_BANDS (
                channel TEXT NOT NULL, band_position INTEGER NOT NULL,
                frequency REAL NOT NULL, gain_left REAL NOT NULL, gain_right REAL NOT NULL,
                PRIMARY KEY (channel, band_position)
            )
        """.trimIndent()

        private val CREATE_IEQ_PRESETS = """
            CREATE TABLE $TABLE_IEQ_PRESETS (
                preset_position INTEGER PRIMARY KEY, preset_id TEXT NOT NULL, name TEXT NOT NULL
            )
        """.trimIndent()

        private val CREATE_IEQ_BANDS = """
            CREATE TABLE $TABLE_IEQ_BANDS (
                preset_position INTEGER NOT NULL, band_position INTEGER NOT NULL,
                frequency REAL NOT NULL, target REAL NOT NULL,
                PRIMARY KEY (preset_position, band_position)
            )
        """.trimIndent()

        private val CREATE_GEQ_PRESETS = """
            CREATE TABLE $TABLE_GEQ_PRESETS (
                preset_position INTEGER PRIMARY KEY, preset_id TEXT NOT NULL, name TEXT NOT NULL
            )
        """.trimIndent()

        private val CREATE_GEQ_BANDS = """
            CREATE TABLE $TABLE_GEQ_BANDS (
                preset_position INTEGER NOT NULL, band_position INTEGER NOT NULL,
                frequency REAL NOT NULL, gain REAL NOT NULL,
                PRIMARY KEY (preset_position, band_position)
            )
        """.trimIndent()

        private val CREATE_BAND_ATTRIBUTES = """
            CREATE TABLE $TABLE_BAND_ATTRIBUTES (
                owner TEXT NOT NULL, preset_position INTEGER NOT NULL, band_position INTEGER NOT NULL,
                attr_key TEXT NOT NULL, attr_value TEXT NOT NULL,
                PRIMARY KEY (owner, preset_position, band_position, attr_key)
            )
        """.trimIndent()
    }
}
