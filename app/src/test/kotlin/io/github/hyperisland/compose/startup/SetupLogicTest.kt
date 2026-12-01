package io.github.hyperisland.compose.startup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceCompatibilityTest {
    @Test
    fun acceptsXiaomiRedmiAndPocoIdentities() {
        assertTrue(DeviceCompatibility.isSupported("Xiaomi", "Xiaomi"))
        assertTrue(DeviceCompatibility.isSupported("Xiaomi", "Redmi"))
        assertTrue(DeviceCompatibility.isSupported("Xiaomi", "POCO"))
        assertTrue(DeviceCompatibility.isSupported(null, " redmi "))
    }

    @Test
    fun rejectsOtherOrEmptyIdentities() {
        assertFalse(DeviceCompatibility.isSupported("Google", "Pixel"))
        assertFalse(DeviceCompatibility.isSupported(null, "", "unknown"))
    }
}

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
            "STATE=OK\nMTIME=1700000000\nSIZE=4096\nSHA256=$digest\n",
        )
        assertEquals(DolbyProbeState.OK, result.state)
        assertEquals(1_700_000_000L, result.snapshot?.modifiedEpochSeconds)
        assertEquals(4_096L, result.snapshot?.sizeBytes)
        assertEquals(digest, result.snapshot?.sha256)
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
