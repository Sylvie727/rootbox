package dev.rootbox.app

import dev.rootbox.app.core.ModuleInstallBackend
import dev.rootbox.app.core.RootDetector
import dev.rootbox.app.core.RootManager
import dev.rootbox.app.core.ShellEscape
import dev.rootbox.app.features.apps.AppParsers
import dev.rootbox.app.features.apps.AppRiskLevel
import dev.rootbox.app.features.modules.ModuleParsers
import dev.rootbox.app.features.monitor.LogLevel
import dev.rootbox.app.features.monitor.LogSource
import dev.rootbox.app.features.monitor.MonitorParsers
import dev.rootbox.app.features.tweaks.DangerLevel
import dev.rootbox.app.features.tweaks.DangerSortOrder
import dev.rootbox.app.features.tweaks.HiddenSettingsCatalog
import dev.rootbox.app.features.tweaks.SettingsNamespace
import dev.rootbox.app.features.tweaks.UniversalTweaksParsers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RootBoxCoreTest {

    @Test
    fun shellEscapeQuotesSingleQuotesAndValidatesTokens() {
        assertEquals("'hello'\"'\"'world'", ShellEscape.quote("hello'world"))
        assertTrue(ShellEscape.isValidPackageName("com.example.app"))
        assertFalse(ShellEscape.isValidPackageName("bad pkg; rm -rf /"))
        assertTrue(ShellEscape.isValidModuleId("rootbox_hosts-1.0"))
        assertFalse(ShellEscape.isValidModuleId("../escape"))
        assertTrue(ShellEscape.isValidHostToken("ads.example.com"))
        assertFalse(ShellEscape.isValidHostToken("bad host;id"))
    }

    @Test
    fun rootDetectorClassifiesAllRootMethods() {
        val magisk = RootDetector.ProbeOutput(magiskVersion = "28.1:MAGISK", hasMagiskCli = true, hasModulesDir = true)
        assertEquals(RootManager.MAGISK, RootDetector.classifyManager(magisk).first)
        assertEquals(ModuleInstallBackend.MAGISK_CLI, RootDetector.chooseModuleBackend(magisk, RootManager.MAGISK))

        val ksu = RootDetector.ProbeOutput(ksudVersion = "ksud 1.0.2", hasKsudCli = true, hasModulesDir = true)
        assertEquals(RootManager.KERNELSU, RootDetector.classifyManager(ksu).first)
        assertEquals(ModuleInstallBackend.KSU_CLI, RootDetector.chooseModuleBackend(ksu, RootManager.KERNELSU))

        val ksuNext = RootDetector.ProbeOutput(ksudVersion = "ksud-next 1.0.6", hasKsudCli = true)
        assertEquals(RootManager.KERNELSU_NEXT, RootDetector.classifyManager(ksuNext).first)

        val sukisu = RootDetector.ProbeOutput(ksudVersion = "SukiSU 1.2.0", hasKsudCli = true)
        assertEquals(RootManager.SUKISU, RootDetector.classifyManager(sukisu).first)

        val apatch = RootDetector.ProbeOutput(apdVersion = "0.11.0", hasApdCli = true, hasModulesDir = true)
        assertEquals(RootManager.APATCH, RootDetector.classifyManager(apatch).first)
        assertEquals(ModuleInstallBackend.APATCH_CLI, RootDetector.chooseModuleBackend(apatch, RootManager.APATCH))

        val supersu = RootDetector.ProbeOutput(suVersion = "2.82:SUPERSU", hasSuperSuBinary = true)
        assertEquals(RootManager.SUPERSU, RootDetector.classifyManager(supersu).first)
        assertEquals(ModuleInstallBackend.NONE, RootDetector.chooseModuleBackend(supersu, RootManager.SUPERSU))

        val lineage = RootDetector.ProbeOutput(suVersion = "16 cm-su")
        assertEquals(RootManager.LINEAGE_SU, RootDetector.classifyManager(lineage).first)

        val generic = RootDetector.ProbeOutput()
        assertEquals(RootManager.GENERIC_SU, RootDetector.classifyManager(generic).first)
    }

    @Test
    fun rootDetectorParsesSectionsAndUptime() {
        val raw = """
            <<<A>>>
            hello
            <<<B>>>
            line1
            line2
        """.trimIndent()
        val parsed = RootDetector.parseKeyValueSections(raw)
        assertEquals("hello", parsed["A"])
        assertEquals("line1\nline2", parsed["B"])
        assertEquals("1d 2h 3m", RootDetector.formatUptime(86400 + 7200 + 180))
    }

    @Test
    fun monitorParsersComputeCpuMemoryThermalBatteryAndLogs() {
        val c1 = MonitorParsers.parseCpuStatLine("cpu  100 0 100 800 0 0 0 0")
        val c2 = MonitorParsers.parseCpuStatLine("cpu  150 0 150 900 0 0 0 0")
        assertNotNull(c1)
        assertNotNull(c2)
        assertEquals(50f, MonitorParsers.computeCpuPercent(c1, c2), 0.1f)

        val mem = MonitorParsers.parseMeminfo(
            "MemTotal:       8192000 kB\nMemAvailable:   4096000 kB\nSwapTotal:      2048000 kB\nSwapFree:       1024000 kB\nCached:         1024000 kB\n"
        )
        assertEquals(8000L, mem.ramTotalMb)
        assertEquals(4000L, mem.ramUsedMb)
        assertEquals(1000L, mem.swapUsedMb)

        val thermals = MonitorParsers.parseThermalZones("soc|45200\nbattery|321\nzero|0\n")
        assertEquals(2, thermals.size)
        assertEquals(45.2f, thermals[0].tempCelsius, 0.1f)
        assertEquals(32.1f, thermals[1].tempCelsius, 0.1f)

        val bat = MonitorParsers.parseBatteryDump("level: 78\ntemperature: 315\nstatus: 2\nhealth: 2\nvoltage: 4100\n")
        assertEquals(78, bat.levelPercent)
        assertEquals(31.5f, bat.tempCelsius, 0.1f)
        assertEquals("Charging", bat.status)

        val logs = MonitorParsers.parseLogLines(
            "01-01 10:00:00.123  123  456 E TestTag: Boom\n",
            LogSource.MAIN
        )
        assertEquals(1, logs.size)
        assertEquals(LogLevel.ERROR, logs[0].level)
        assertEquals("TestTag", logs[0].tag)
    }

    @Test
    fun appParsersClassifyRisksAndParsePmOutput() {
        val pm = AppParsers.parsePmListWithPaths(
            "package:/system/app/Settings/Settings.apk=com.android.settings\npackage:/data/app/demo.apk=com.example.demo\n"
        )
        assertEquals("/system/app/Settings/Settings.apk", pm["com.android.settings"])
        assertEquals(AppRiskLevel.CRITICAL, AppParsers.classifyRisk("com.android.settings", true).first)
        assertEquals(AppRiskLevel.CAUTION, AppParsers.classifyRisk("com.google.android.gms", true).first)
        assertEquals(AppRiskLevel.SAFE_OPTIONAL, AppParsers.classifyRisk("com.example.demo", false).first)
    }

    @Test
    fun moduleParsersHandlePropsAndHostsRules() {
        val props = ModuleParsers.parseModuleProp("demo", "name=Demo\nversion=v1.2\n# comment\nauthor=Sylvie727\n")
        assertEquals("Demo", props["name"])
        assertEquals("v1.2", props["version"])

        val rawHosts = "127.0.0.1 localhost\n0.0.0.0 ads.example.com\n"
        val (lines, blocked, _) = ModuleParsers.parseHostsEntries(rawHosts)
        assertEquals(2, lines)
        assertEquals(1, blocked)

        val appended = ModuleParsers.appendHostsRule(rawHosts, "0.0.0.0", "tracker.example.com")
        assertTrue(appended.contains("0.0.0.0 tracker.example.com"))

        val removed = ModuleParsers.removeHostsRule(appended, "ads.example.com")
        assertFalse(removed.contains("ads.example.com"))
        assertTrue(removed.contains("tracker.example.com"))
    }

    @Test
    fun tweaksAndHiddenCatalogSupportDangerSortingAndSpoofParsing() {
        val bat = UniversalTweaksParsers.parseBatterySpoofState(
            dumpsysOutput = "AC powered: true\nlevel: 42\ntemperature: 285\nstatus: 2\nupdates stopped: true\n",
            cmdBatteryHelp = "set level|temp|status; reset"
        )
        assertTrue(bat.supported)
        assertTrue(bat.isSpoofActive)
        assertEquals(42, bat.currentLevel)
        assertEquals(28.5f, bat.currentTempC, 0.1f)
        assertEquals("cmd battery", bat.preferredTool)

        val th = UniversalTweaksParsers.parseThermalSpoofState(
            helpOutput = "override-status STATUS\nreset\n",
            dumpsysThermal = "Thermal Status: 2\n"
        )
        assertTrue(th.supported)
        assertNull(th.overrideCode)

        val flags = HiddenSettingsCatalog.parseDeviceConfigList("activity_manager/max_cached_processes=32\nwindow_manager/foo=bar\n")
        assertEquals(2, flags.size)
        assertEquals("activity_manager", flags[0].namespace)

        val safeFirst = HiddenSettingsCatalog.sortSwitches(HiddenSettingsCatalog.SWITCHES, DangerSortOrder.SAFEST_FIRST, null)
        val dangerFirst = HiddenSettingsCatalog.sortSwitches(HiddenSettingsCatalog.SWITCHES, DangerSortOrder.DANGEROUS_FIRST, null)
        assertEquals(DangerLevel.SAFE, safeFirst.first().danger)
        assertEquals(DangerLevel.DANGER, dangerFirst.first().danger)

        val onlyDanger = HiddenSettingsCatalog.sortSwitches(HiddenSettingsCatalog.SWITCHES, DangerSortOrder.CATEGORY, DangerLevel.DANGER)
        assertTrue(onlyDanger.isNotEmpty() && onlyDanger.all { it.danger == DangerLevel.DANGER })

        val settings = UniversalTweaksParsers.parseSettingsList("font_scale=1.15\nshow_touches=1\n", SettingsNamespace.SYSTEM)
        assertEquals(2, settings.size)
        assertEquals(250, UniversalTweaksParsers.celsiusToTenths(25.0f))
    }
}
