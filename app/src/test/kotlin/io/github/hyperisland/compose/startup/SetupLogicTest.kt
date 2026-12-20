package io.github.HyperTune.compose.startup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DolbyChangeDetectorTest {
    private val hashA = "a".repeat(64)
    private val hashB = "b".repeat(64)
    private val snapshot = DolbyConfigSnapshot(1_000L, 2_048L, hashA)

    @Test
    fun firstRunCreatesBaselineWithoutClaimingFactoryState() {
        val result = DolbyChangeDetector.assess(null, snapshot, "build-a", 500L)
        assertEquals(ConfigChangeKind.BASELINE_CREATED, result.kind)
        assertEquals(snapshot.modifiedEpochSeconds, result.baselineToSave?.modifiedEpochSeconds)
        assertEquals("build-a", result.baselineToSave?.buildFingerprint)
    }

    @Test
    fun firstRunFlagsTimestampLaterThanBuildAsPossibleModification() {
        val laterSnapshot = snapshot.copy(modifiedEpochSeconds = 200_000L)
        val result = DolbyChangeDetector.assess(null, laterSnapshot, "build-a", 100L)
        assertEquals(ConfigChangeKind.BASELINE_CREATED_AFTER_BUILD, result.kind)
        assertEquals(laterSnapshot.sha256, result.baselineToSave?.sha256)
    }

    @Test
    fun unchangedSnapshotKeepsOriginalBaseline() {
        val result = DolbyChangeDetector.assess(baseline(), snapshot, "build-a", null)
        assertEquals(ConfigChangeKind.UNCHANGED, result.kind)
        assertNull(result.baselineToSave)
    }

    @Test
    fun contentChangeIsDetectedEvenWhenTimestampAndSizeAreReused() {
        val changed = snapshot.copy(sha256 = hashB)
        val result = DolbyChangeDetector.assess(baseline(), changed, "build-a", null)
        assertEquals(ConfigChangeKind.CONTENT_CHANGED, result.kind)
        assertNull(result.baselineToSave)
    }

    @Test
    fun timestampOnlyChangeDoesNotReplaceBaseline() {
        val changed = snapshot.copy(modifiedEpochSeconds = 2_000L)
        val result = DolbyChangeDetector.assess(baseline(), changed, "build-a", null)
        assertEquals(ConfigChangeKind.TIMESTAMP_CHANGED, result.kind)
        assertNull(result.baselineToSave)
    }

    @Test
    fun metadataChangeWithoutHashesIsNotCalledUnchanged() {
        val changed = snapshot.copy(modifiedEpochSeconds = 2_000L, sha256 = null)
        val result = DolbyChangeDetector.assess(baseline().copy(sha256 = null), changed, "build-a", null)
        assertEquals(ConfigChangeKind.CHANGED_WITHOUT_HASH, result.kind)
    }

    @Test
    fun systemUpdateCreatesFreshBaseline() {
        val changed = snapshot.copy(modifiedEpochSeconds = 2_000L, sha256 = hashB)
        val result = DolbyChangeDetector.assess(baseline(), changed, "build-b", null)
        assertEquals(ConfigChangeKind.SYSTEM_UPDATED, result.kind)
        assertEquals("build-b", result.baselineToSave?.buildFingerprint)
        assertEquals(hashB, result.baselineToSave?.sha256)
    }

    private fun baseline() = DolbyBaseline.from(snapshot, "build-a")
}

class RootProbeParserTest {
    @Test
    fun parsesDolbyMetadataAndDigest() {
        val digest = "a".repeat(64)
        val result = RootProbeParser.parseDolby(
            "STATE=OK\nPATH=/vendor/etc/dolby/dax-default-spatializer.xml\n" +
                "MTIME=1700000000\nSIZE=4096\nSHA256=$digest\n",
        )
        assertEquals(DolbyProbeState.OK, result.state)
        assertEquals(1_700_000_000L, result.snapshot?.modifiedEpochSeconds)
        assertEquals(4_096L, result.snapshot?.sizeBytes)
        assertEquals(digest, result.snapshot?.sha256)
        assertEquals("/vendor/etc/dolby/dax-default-spatializer.xml", result.path)
    }

    @Test
    fun rejectsMissingOrInvalidStatFields() {
        assertEquals(DolbyProbeState.MISSING, RootProbeParser.parseDolby("STATE=MISSING\n").state)
        assertEquals(
            DolbyProbeState.STAT_ERROR,
            RootProbeParser.parseDolby("STATE=OK\nMTIME=nope\nSIZE=4096\n").state,
        )
        assertEquals(
            DolbyProbeState.EMPTY,
            RootProbeParser.parseDolby("STATE=EMPTY\n").state,
        )
    }

    @Test
    fun selectsHighestBundleVersionWhenMultipleDaxDefault() {
        val digest = "c".repeat(64)
        // 三份 dax-default.xml：v2.2 / v4.1.0 / v2.7，应选 v4.1.0 那份。
        val result = RootProbeParser.parseDolby(
            "STATE=OK\nDOLBYDIR=/vendor/etc/dolby\nCOUNT=3\n" +
                "FILE1=/vendor/etc/dolby/dax-default.xml\nBUNDLE1=DAP MOBILE v2.2\n" +
                "MTIME1=100\nSIZE1=100\nSHA2561=$digest\n" +
                "FILE2=/odm/etc/dolby/dax-default.xml\nBUNDLE2=DAP MOBILE v4.1.0\n" +
                "MTIME2=200\nSIZE2=200\nSHA2562=$digest\n" +
                "FILE3=/system/etc/dolby/dax-default.xml\nBUNDLE3=DAPv2 2.7.x\n" +
                "MTIME3=300\nSIZE3=300\nSHA2563=$digest\n",
        )
        assertEquals(DolbyProbeState.OK, result.state)
        assertEquals("/odm/etc/dolby/dax-default.xml", result.path)
        assertEquals(listOf("/odm/etc/dolby/dax-default.xml"), result.configFiles)
        assertEquals(200L, result.snapshot?.sizeBytes)
        assertEquals(200L, result.snapshot?.modifiedEpochSeconds)
    }

    @Test
    fun comparesBundleVersionsNumerically() {
        assertTrue(RootProbeParser.compareBundleVersion("DAP MOBILE v4.1.0", "DAPv2 2.7.x") > 0)
        assertTrue(RootProbeParser.compareBundleVersion("DAPv2 2.7.x", "DAP MOBILE v2.2") > 0)
        assertTrue(RootProbeParser.compareBundleVersion("DAP MOBILE v2.2", "DAP MOBILE v1.9") > 0)
        assertTrue(RootProbeParser.compareBundleVersion("DAPv2 2.7.x", "DAPv2 2.7.1") < 0)
        assertEquals(0, RootProbeParser.compareBundleVersion("DAP MOBILE v2.2", "v2.2"))
    }

    @Test
    fun fallsBackToSinglePathWhenNoFileList() {
        val digest = "d".repeat(64)
        val result = RootProbeParser.parseDolby(
            "STATE=OK\nPATH=/vendor/etc/dolby/dax-default.xml\nMTIME=1\nSIZE=2\nSHA256=$digest\n",
        )
        assertEquals(DolbyProbeState.OK, result.state)
        assertEquals(listOf("/vendor/etc/dolby/dax-default.xml"), result.configFiles)
    }

    @Test
    fun parsesKernelSuNextAndActiveMetamodule() {
        val (manager, mount) = RootProbeParser.parseManager(
            "MANAGER=KERNEL_SU_NEXT\nVERSION=v1.0.5\nMOUNT=READY\n" +
                "META=/data/adb/modules/meta-overlayfs\n",
        )
        assertEquals(RootManager.KERNEL_SU_NEXT, manager.manager)
        assertEquals("v1.0.5", manager.version)
        assertEquals(MountReadiness.READY, mount.readiness)
        assertEquals(MountStrategy.KERNEL_SU_METAMODULE, mount.strategy)
        assertEquals("meta-overlayfs", mount.metaModuleId)
    }

    @Test
    fun keepsUnknownManagerAndMissingMountDistinct() {
        val (manager, mount) = RootProbeParser.parseManager(
            "MANAGER=UNKNOWN\nVERSION=\nMOUNT=UNKNOWN_MANAGER\nMETA=\n",
        )
        assertEquals(RootManager.UNKNOWN, manager.manager)
        assertNull(manager.version)
        assertEquals(MountReadiness.UNKNOWN_MANAGER, mount.readiness)
        assertNull(mount.strategy)
    }
}
