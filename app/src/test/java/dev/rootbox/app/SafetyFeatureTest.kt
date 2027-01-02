package dev.rootbox.app

import dev.rootbox.app.core.RootEnvironment
import dev.rootbox.app.core.RootManager
import dev.rootbox.app.core.RomFamily
import dev.rootbox.app.core.RomInfo
import dev.rootbox.app.features.safety.SafetyParsers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyFeatureTest {
    @Test
    fun magiskAuditListsOnlyGrantedPoliciesAndMapsUidToPackages() {
        val grants = SafetyParsers.parseMagiskGrants(
            policyOutput = """
                logging=1|notification=1|policy=2|uid=10123|until=0
                logging=1|notification=0|policy=1|uid=10124|until=0
            """.trimIndent(),
            packagesOutput = """
                package:com.example.allowed uid:10123
                package:com.example.denied uid:10124
            """.trimIndent()
        )
        assertEquals(1, grants.size)
        assertEquals("com.example.allowed", grants.single().packageName)
        assertEquals(10123, grants.single().uid)
        assertTrue(grants.single().loggingEnabled)
        assertTrue(grants.single().notificationEnabled)
    }

    @Test
    fun cleanupPreviewAcceptsOnlyKnownRootBoxStagingFiles() {
        val parsed = SafetyParsers.parseCleanupPreview(
            """
                ROOTBOX_FILE|/data/local/tmp/rootbox_mod_install.zip|2048
                ROOTBOX_FILE|/data/local/tmp/rootbox_hosts.new|32
                ROOTBOX_FILE|/data/local/tmp/other-app.zip|99
                ROOTBOX_FILE|/data/local/tmp/rootbox_hosts.new/../secrets|3
            """.trimIndent()
        )
        assertEquals(2, parsed.size)
        assertTrue(parsed.all { SafetyParsers.isSafeCleanupPath(it.path) })
        assertFalse(SafetyParsers.isSafeCleanupPath("/data/local/tmp/other-app.zip"))
    }

    @Test
    fun compatibilityBadgesReflectRomAndroidAndRootMethod() {
        val badges = SafetyParsers.compatibilityBadges(
            RootEnvironment(
                hasRoot = true,
                manager = RootManager.MAGISK,
                managerVersion = "31.1",
                androidVersion = "17",
                sdkInt = 37,
                deviceModel = "Pixel 7",
                cpuAbi = "arm64-v8a",
                rom = RomInfo(RomFamily.GRAPHENEOS, "GrapheneOS", "20270101", true)
            )
        )
        assertEquals(4, badges.size)
        assertTrue(badges.any { it.value.contains("GrapheneOS") && it.value.contains("hardened_malloc") })
        assertTrue(badges.any { it.value.contains("17") && it.value.contains("API 37") })
        assertTrue(badges.any { it.value == "Magisk" && it.detail.contains("31.1") })
        assertTrue(badges.any { it.value == "Pixel 7" })
    }

    @Test
    fun journalRestoreBuilderQuotesValuesAndRejectsInvalidKeys() {
        assertEquals(
            "settings put global 'sample_key' 'hello'\"'\"'world'",
            SafetyParsers.settingsRestoreCommand("global", "sample_key", "hello'world")
        )
        assertEquals("settings delete secure 'ui_night_mode'", SafetyParsers.settingsRestoreCommand("secure", "ui_night_mode", "null"))
        assertNull(SafetyParsers.settingsRestoreCommand("global", "bad;key", "1"))
        assertNull(SafetyParsers.settingsRestoreCommand("other", "good_key", "1"))
    }

    @Test
    fun riskyChangesGetThirtySecondRollbackAndSafeChangesDoNot() {
        assertEquals(75_000L, SafetyParsers.rollbackDeadline(45_000L, risky = true))
        assertEquals(0L, SafetyParsers.rollbackDeadline(45_000L, risky = false))
    }
}
