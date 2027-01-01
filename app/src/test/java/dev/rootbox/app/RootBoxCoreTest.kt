package dev.rootbox.app

import dev.rootbox.app.core.ModuleInstallBackend
import dev.rootbox.app.core.RootDetector
import dev.rootbox.app.core.RootManager
import dev.rootbox.app.core.RomFamily
import dev.rootbox.app.core.ShellEscape
import dev.rootbox.app.features.apps.AppParsers
import dev.rootbox.app.features.apps.AppRiskLevel
import dev.rootbox.app.features.customization.bootanim.BootAnimParseResult
import dev.rootbox.app.features.customization.bootanim.BootAnimMediaConverter
import dev.rootbox.app.features.customization.bootanim.BootAnimModuleManager
import dev.rootbox.app.features.customization.bootanim.BootAnimParser
import dev.rootbox.app.features.customization.bootanim.BootAnimSourceKind
import dev.rootbox.app.features.customization.bootanim.GifFrameDecoder
import dev.rootbox.app.features.customization.fonts.FontApplyConfig
import dev.rootbox.app.features.customization.fonts.FontFormat
import dev.rootbox.app.features.customization.fonts.FontMetadata
import dev.rootbox.app.features.customization.fonts.FontParseResult
import dev.rootbox.app.features.customization.fonts.FontParser
import dev.rootbox.app.features.customization.fonts.FontTargetPlanner
import dev.rootbox.app.features.customization.fonts.ImportedFont
import dev.rootbox.app.features.files.FileEntryType
import dev.rootbox.app.features.files.FileExplorerParsers
import dev.rootbox.app.features.files.FileSortMode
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
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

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
    fun rootDetectorClassifiesCustomAndStockRoms() {
        val graphene = RootDetector.classifyRom(
            RootDetector.RomProbeInput(
                manufacturer = "Google",
                model = "Pixel 9",
                displayId = "2026121500",
                incremental = "2026121500",
                hasGrapheneosMarker = true,
                hasHardenedMalloc = true
            )
        )
        assertEquals(RomFamily.GRAPHENEOS, graphene.family)
        assertEquals("GrapheneOS", graphene.name)
        assertEquals("2026121500", graphene.version)
        assertTrue(graphene.isHardenedMalloc)

        val grapheneHardened = RootDetector.classifyRom(
            RootDetector.RomProbeInput(
                manufacturer = "Google",
                model = "Pixel 8",
                incremental = "2026110200",
                hasHardenedMalloc = true
            )
        )
        assertEquals(RomFamily.GRAPHENEOS, grapheneHardened.family)

        val derp = RootDetector.classifyRom(
            RootDetector.RomProbeInput(props = mapOf("ro.derpfest.version" to "15-Community-202601"))
        )
        assertEquals(RomFamily.DERPFEST, derp.family)

        val cr = RootDetector.classifyRom(
            RootDetector.RomProbeInput(props = mapOf("ro.crdroid.display.version" to "11.2"))
        )
        assertEquals(RomFamily.CRDROID, cr.family)

        val evo = RootDetector.classifyRom(
            RootDetector.RomProbeInput(props = mapOf("ro.evolution.build.version" to "10.3"))
        )
        assertEquals(RomFamily.EVOLUTION_X, evo.family)

        val rr = RootDetector.classifyRom(
            RootDetector.RomProbeInput(props = mapOf("ro.rr.version" to "RR-Q-v8.7.3"))
        )
        assertEquals(RomFamily.RESURRECTION_REMIX, rr.family)

        val lineage = RootDetector.classifyRom(
            RootDetector.RomProbeInput(props = mapOf("ro.lineage.version" to "22.1-20260101-NIGHTLY"))
        )
        assertEquals(RomFamily.LINEAGEOS, lineage.family)

        val cm = RootDetector.classifyRom(
            RootDetector.RomProbeInput(props = mapOf("ro.cm.version" to "13.0-20161220-SNAPSHOT"))
        )
        assertEquals(RomFamily.CYANOGENMOD, cm.family)

        val oneUi = RootDetector.classifyRom(
            RootDetector.RomProbeInput(manufacturer = "samsung", props = mapOf("ro.build.version.oneui" to "70000"))
        )
        assertEquals(RomFamily.ONEUI, oneUi.family)
        assertFalse(oneUi.family.isCustom)

        val huawei = RootDetector.classifyRom(
            RootDetector.RomProbeInput(manufacturer = "HUAWEI", props = mapOf("ro.build.version.emui" to "EmotionUI_13.0.0"))
        )
        assertEquals(RomFamily.HUAWEI, huawei.family)
        assertFalse(huawei.family.isCustom)

        val meta = RootDetector.classifyRom(
            RootDetector.RomProbeInput(manufacturer = "Oculus", model = "Quest 3", props = mapOf("ro.vros.version" to "v74"))
        )
        assertEquals(RomFamily.META_HORIZON_OS, meta.family)
        assertEquals("Meta Horizon OS", meta.name)

        val aosp = RootDetector.classifyRom(
            RootDetector.RomProbeInput(flavor = "aosp_arm64-userdebug", buildTags = "test-keys", displayId = "AP4A.250105.002")
        )
        assertEquals(RomFamily.AOSP, aosp.family)
        assertEquals("AOSP", aosp.name)

        val pixel = RootDetector.classifyRom(
            RootDetector.RomProbeInput(manufacturer = "Google", model = "Pixel 9 Pro", displayId = "AP4A.250105.002")
        )
        assertEquals(RomFamily.STOCK_PIXEL, pixel.family)
        assertFalse(pixel.family.isCustom)

        val unknown = RootDetector.classifyRom(
            RootDetector.RomProbeInput(manufacturer = "Generic", model = "MysteryPhone", displayId = "BUILD_123")
        )
        assertEquals(RomFamily.UNKNOWN, unknown.family)
        assertEquals("Unknown", unknown.name)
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

        val filteredThermals = MonitorParsers.parseThermalZones(
            listOf(
                "battery_cycle|97",
                "usbc_therm_adc|96",
                "usbc-therm-adc|96",
                "usb_pwr_therm_adc2|95",
                "soc_therm_raw|94",
                "batt_temp_mv|93",
                "usb_therm_uv|92",
                "chg_therm_ma|91",
                "chg_therm_ua|90",
                "therm_ohm|89",
                "charge_counter|450",
                "bcl_voltage|41",
                "bcl_current|85",
                "bcl_vbat|42",
                "battery_capacity|64",
                "battery_soc|72",
                "BIG|58400",
                "MID|48200",
                "LITTLE|44100",
                "soc_therm|42000",
                "usb_pwr_therm|36500",
                "usb_pwr_therm2|35200",
                "battery|318",
                "skin-therm|34",
                "zero|0",
                "too_hot|150",
                "too_hot_milli|150000"
            ).joinToString("\n")
        )
        assertEquals(
            listOf("BIG", "MID", "LITTLE", "soc_therm", "usb_pwr_therm", "usb_pwr_therm2", "skin-therm", "battery"),
            filteredThermals.map { it.name }
        )
        assertEquals(58.4f, filteredThermals[0].tempCelsius, 0.1f)
        assertEquals(42.0f, filteredThermals[3].tempCelsius, 0.1f)
        assertEquals(36.5f, filteredThermals[4].tempCelsius, 0.1f)
        assertEquals(35.2f, filteredThermals[5].tempCelsius, 0.1f)
        assertEquals(34.0f, filteredThermals[6].tempCelsius, 0.1f)
        assertEquals(31.8f, filteredThermals[7].tempCelsius, 0.1f)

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
    fun thermalRotatorDeduplicatesAppendsBatteryAndSticksByName() {
        // Duplicate thermal zone names keep the hottest reading (case-insensitive)
        val deduped = MonitorParsers.parseThermalZones(
            listOf(
                "soc|45000",
                "SOC|61000",
                "BIG|55000",
                "usb_pwr_therm|36000"
            ).joinToString("\n")
        )
        assertEquals(listOf("SOC", "BIG", "usb_pwr_therm"), deduped.map { it.name })
        assertEquals(61.0f, deduped[0].tempCelsius, 0.1f)

        // Appends dumpsys battery reading only when no sysfs battery zone is present
        val withBattery = MonitorParsers.buildRotatableThermalZones(deduped, batteryTempCelsius = 31.5f)
        assertEquals(listOf("SOC", "BIG", "usb_pwr_therm", "battery"), withBattery.map { it.name })
        assertEquals(31.5f, withBattery.last().tempCelsius, 0.1f)

        val noDupBattery = MonitorParsers.buildRotatableThermalZones(
            deduped + dev.rootbox.app.features.monitor.ThermalZone("battery", 32.0f),
            batteryTempCelsius = 31.5f
        )
        assertEquals(4, noDupBattery.size)
        assertEquals(32.0f, noDupBattery.last().tempCelsius, 0.1f)

        // Sticky lookup by name, fallback to hottest (index 0) when missing/null
        assertEquals(0, MonitorParsers.resolveThermalZoneIndex(withBattery, null))
        assertEquals(2, MonitorParsers.resolveThermalZoneIndex(withBattery, "USB_PWR_THERM"))
        assertEquals(0, MonitorParsers.resolveThermalZoneIndex(withBattery, "removed_sensor"))
        assertEquals(-1, MonitorParsers.resolveThermalZoneIndex(emptyList(), "SOC"))

        // Wrap-around forward/backward stepping
        assertEquals("BIG", MonitorParsers.stepThermalZone(withBattery, "SOC", 1)?.name)
        assertEquals("battery", MonitorParsers.stepThermalZone(withBattery, "SOC", -1)?.name)
        assertEquals("SOC", MonitorParsers.stepThermalZone(withBattery, "battery", 1)?.name)
        assertNull(MonitorParsers.stepThermalZone(emptyList(), null, 1))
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

    @Test
    fun fileExplorerParsersHandleHiddenFilesSymlinksGuardsAndOctalModes() {
        val lsSample = """
            total 24
            drwxr-xr-x 2 root root 4096 2026-12-01 09:30:00.000000000 +0000 .hidden_dir
            -rw------- 1 root root 128 2026-12-01 09:31:00.000000000 +0000 .secret
            lrwxrwxrwx 1 root root 14 2026-12-01 09:32:00.000000000 +0000 bin -> /system/bin
            -rw-r--r-- 1 system system 2048 2026-12-01 09:33:00.000000000 +0000 build.prop
        """.trimIndent()

        val parsed = FileExplorerParsers.parseLsOutput("/system", lsSample)
        assertEquals(4, parsed.size)
        assertTrue(parsed.first { it.name == ".hidden_dir" }.isHidden)
        assertTrue(parsed.first { it.name == ".secret" }.isHidden)
        assertEquals("0600", parsed.first { it.name == ".secret" }.octalMode)
        val link = parsed.first { it.name == "bin" }
        assertEquals(FileEntryType.SYMLINK, link.type)
        assertEquals("/system/bin", link.symlinkTarget)
        val prop = parsed.first { it.name == "build.prop" }
        assertTrue(prop.isProbablyText)
        assertEquals("0644", prop.octalMode)

        val sorted = FileExplorerParsers.sortEntries(parsed, FileSortMode.NAME_ASC)
        assertEquals(".hidden_dir", sorted.first().name) // folders first

        assertEquals("/a/c", FileExplorerParsers.normalizePath("/a/b/../c/"))
        assertEquals("/system", FileExplorerParsers.parentPath("/system/build.prop"))
        assertTrue(FileExplorerParsers.isProtectedSystemPath("/"))
        assertTrue(FileExplorerParsers.isProtectedSystemPath("/data/adb/modules"))
        assertFalse(FileExplorerParsers.isProtectedSystemPath("/data/local/tmp/test.txt"))
        assertTrue(FileExplorerParsers.isVirtualReadOnlyPath("/proc/cpuinfo"))
        assertFalse(FileExplorerParsers.isValidEntryName("../bad"))
        assertTrue(FileExplorerParsers.isValidEntryName(".nomedia"))

        assertEquals("0755", FileExplorerParsers.symbolicModeToOctal("-rwxr-xr-x"))
        assertEquals("4755", FileExplorerParsers.symbolicModeToOctal("-rwsr-xr-x"))
        assertEquals("0644", FileExplorerParsers.permissionsToOctal(FileExplorerParsers.octalToPermissions("0644")))
        assertTrue(FileExplorerParsers.isValidChmodOctal("755"))
        assertFalse(FileExplorerParsers.isValidChmodOctal("999"))
        assertTrue(FileExplorerParsers.isValidChownSpec("0:0"))
        assertFalse(FileExplorerParsers.isValidChownSpec("root;id"))

        val crumbs = FileExplorerParsers.breadcrumbs("/data/adb/modules")
        assertEquals(4, crumbs.size)
        assertEquals("modules" to "/data/adb/modules", crumbs.last())
    }

    @Test
    fun fontParserAndPlannerValidateFontsAndClassifyOemTargets() {
        assertTrue(ShellEscape.isSafeFontFileName("Roboto-Regular.ttf"))
        assertFalse(ShellEscape.isSafeFontFileName("../evil.ttf"))

        // Reject invalid / webfont / TTC headers
        val tiny = ByteArray(16)
        assertTrue(FontParser.parseBytes(tiny) is FontParseResult.Invalid)

        val ttcf = ByteArray(200)
        ByteBuffer.wrap(ttcf).order(ByteOrder.BIG_ENDIAN).putInt(0, 0x74746366)
        assertTrue(FontParser.parseBytes(ttcf) is FontParseResult.Invalid)

        val woff2 = ByteArray(200)
        ByteBuffer.wrap(woff2).order(ByteOrder.BIG_ENDIAN).putInt(0, 0x774F4632)
        assertTrue(FontParser.parseBytes(woff2) is FontParseResult.Invalid)

        // Minimal valid SFNT structure
        val buf = ByteBuffer.allocate(256).order(ByteOrder.BIG_ENDIAN)
        buf.putInt(0, 0x00010000) // TTF 1.0
        buf.putShort(4, 3) // 3 tables: head, name, cmap
        val tags = listOf("head", "name", "cmap")
        var off = 64
        tags.forEachIndexed { idx, tag ->
            val rec = 12 + idx * 16
            tag.toByteArray(Charsets.US_ASCII).copyInto(buf.array(), rec)
            buf.putInt(rec + 8, off)
            buf.putInt(rec + 12, 32)
            off += 32
        }
        val validParsed = FontParser.parseBytes(buf.array(), "MyFont_Regular.ttf")
        assertTrue(validParsed is FontParseResult.Valid)
        assertEquals(FontFormat.TTF, (validParsed as FontParseResult.Valid).metadata.format)

        val targets = FontTargetPlanner.classifyDiscoveredFiles(
            systemFiles = listOf("Roboto-Regular.ttf", "Roboto-Bold.ttf", "NotoColorEmoji.ttf", "DroidSansMono.ttf"),
            productFiles = listOf("GoogleSans-Regular.ttf", "GoogleSans-Medium.ttf")
        )
        assertEquals("Google Sans (Pixel)", FontTargetPlanner.detectOemLabel(targets))
        assertFalse(targets.any { it.fileName.contains("Emoji") })

        val fakeFont = ImportedFont(
            id = "f1",
            fileName = "Demo.ttf",
            storedPath = "/tmp/demo.ttf",
            sha256 = "abc",
            metadata = FontMetadata(FontFormat.TTF, "Demo", "Regular", "Demo Regular", "Demo", "1.0", 400, false, false, 1024),
            importedAtMs = 1L
        )
        val plan = FontTargetPlanner.planReplacements(
            config = FontApplyConfig(quickMode = true, quickFontId = "f1", includeSystemUi = true, includeOemBrandFonts = true, includeMonospace = false),
            library = listOf(fakeFont),
            availableTargets = targets
        )
        assertEquals(4, plan.size) // 2 Roboto + 2 GoogleSans, excludes Mono & Emoji
    }

    @Test
    fun bootAnimParserValidatesDescTxtZipSlipAndStoredEntries() {
        assertTrue(BootAnimParser.isSafeZipEntryPath("part0/0001.png"))
        assertFalse(BootAnimParser.isSafeZipEntryPath("../escape.png"))
        assertFalse(BootAnimParser.isSafeZipEntryPath("/absolute/path.png"))

        val descOk = BootAnimParser.parseDescTxt("1080 2400 30\n#000000\np 1 0 part0\np 0 0 part1\n")
        assertTrue(descOk.isSuccess)
        val (dims, bg, parts) = descOk.getOrThrow()
        assertEquals(Triple(1080, 2400, 30), dims)
        assertEquals("#000000", bg)
        assertEquals(2, parts.size)

        assertTrue(BootAnimParser.parseDescTxt("1080 2400 999\np 1 0 part0\n").isFailure)
        assertTrue(BootAnimParser.parseDescTxt("1080 2400 30\np 1 0 ../evil\n").isFailure)

        // Build a valid STORED bootanimation.zip in temp dir
        val tmpZip = File.createTempFile("bootanim_test_", ".zip")
        try {
            val descBytes = "1080 2400 30\np 1 0 part0\n".toByteArray(Charsets.UTF_8)
            val frameBytes = ByteArray(160) { 0x42 }
            ZipOutputStream(FileOutputStream(tmpZip)).use { out ->
                out.setMethod(ZipOutputStream.STORED)
                listOf("desc.txt" to descBytes, "part0/0001.png" to frameBytes).forEach { (name, data) ->
                    val crc = CRC32().apply { update(data) }
                    out.putNextEntry(ZipEntry(name).apply {
                        method = ZipEntry.STORED
                        size = data.size.toLong()
                        compressedSize = data.size.toLong()
                        this.crc = crc.value
                    })
                    out.write(data)
                    out.closeEntry()
                }
            }
            val res = BootAnimParser.parseZip(tmpZip)
            assertTrue(res is BootAnimParseResult.Valid)
            val valid = res as BootAnimParseResult.Valid
            assertEquals(1080, valid.metadata.width)
            assertEquals(1, valid.metadata.totalFrames)
            assertTrue(valid.metadata.isStoredUncompressed)
            assertEquals("part0/0001.png", valid.previewEntryName)
        } finally {
            tmpZip.delete()
        }
    }

    @Test
    fun bootAnimMediaConverterDetectsFormatsAndComputesCanvas() {
        // Magic-byte detection overrides extension
        assertEquals(
            BootAnimSourceKind.GIF,
            BootAnimMediaConverter.detectSourceKind("anim.bin", null, "GIF89a\u0002\u0000\u0002\u0000".toByteArray(Charsets.ISO_8859_1))
        )
        assertEquals(
            BootAnimSourceKind.ZIP,
            BootAnimMediaConverter.detectSourceKind("anim.bin", null, byteArrayOf(0x50, 0x4B, 0x03, 0x04))
        )
        assertEquals(
            BootAnimSourceKind.VIDEO,
            BootAnimMediaConverter.detectSourceKind(
                "clip.bin",
                null,
                byteArrayOf(0x00, 0x00, 0x00, 0x18, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(), 'm'.code.toByte(), 'p'.code.toByte(), '4'.code.toByte(), '2'.code.toByte())
            )
        )
        assertEquals(
            BootAnimSourceKind.VIDEO,
            BootAnimMediaConverter.detectSourceKind("clip.bin", null, byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()))
        )
        // Extension fallbacks
        assertEquals(BootAnimSourceKind.GIF, BootAnimMediaConverter.detectSourceKind("cool.GIF"))
        assertEquals(BootAnimSourceKind.VIDEO, BootAnimMediaConverter.detectSourceKind("intro.mp4"))
        assertEquals(BootAnimSourceKind.VIDEO, BootAnimMediaConverter.detectSourceKind("intro.webm"))
        assertEquals(BootAnimSourceKind.UNSUPPORTED, BootAnimMediaConverter.detectSourceKind("notes.txt"))

        // Even canvas sizing and hard cap
        assertEquals(720 to 404, BootAnimMediaConverter.computeCanvasSize(1920, 1080, 720))
        assertEquals(1080 to 608, BootAnimMediaConverter.computeCanvasSize(3840, 2160, 0))
        assertEquals(480 to 480, BootAnimMediaConverter.computeCanvasSize(480, 480, 1080))

        // desc.txt & entry naming
        val descLoop = BootAnimMediaConverter.buildDescTxt(720, 1280, 24, loopForever = true)
        assertEquals("720 1280 24\np 0 0 part0 #000000\n", descLoop)
        val descOnce = BootAnimMediaConverter.buildDescTxt(720, 1280, 30, loopForever = false)
        assertEquals("720 1280 30\np 1 0 part0 #000000\n", descOnce)
        assertEquals("part0/0007.jpg", BootAnimMediaConverter.formatFrameEntryName(7, useJpeg = true))
        assertEquals("part0/0042.png", BootAnimMediaConverter.formatFrameEntryName(42, useJpeg = false))

        // Variable-delay timeline resampling (100ms, 300ms -> 400ms at 10fps = 4 frames: 0, 1, 1, 1)
        val timeline = BootAnimMediaConverter.buildUniformTimeline(listOf(100, 300), targetFps = 10, maxOutputFrames = 50)
        assertEquals(listOf(0, 1, 1, 1), timeline)
    }

    @Test
    fun bootAnimNormalizesDescTxtAndResolvesDarkModeTargets() {
        // CRLF + standalone #RRGGBB + missing trailing newline -> AOSP-compliant LF with inline color & trailing '\n'
        val normalized = BootAnimParser.normalizeDescTxt("1080 2400 30\r\n#112233\r\np 0 0 part0")
        assertEquals("1080 2400 30\np 0 0 part0 #112233\n", normalized)
        val parsedInline = BootAnimParser.parseDescTxt(normalized)
        assertTrue(parsedInline.isSuccess)
        assertEquals("#112233", parsedInline.getOrThrow().second)

        // Pixel / GrapheneOS with ro.boot.theme=1 overlays bootanimation-dark.zip AND bootanimation.zip
        val pixelTargets = BootAnimModuleManager.resolveTargetPaths(
            foundTargets = listOf("/product/media/bootanimation.zip", "/product/media/bootanimation-dark.zip"),
            bootTheme = "1",
            productBootAnimProp = ""
        )
        assertEquals(
            listOf("/product/media/bootanimation-dark.zip", "/product/media/bootanimation.zip"),
            pixelTargets
        )

        // Custom ro.product.bootanim.file is placed first and unsafe prop values are rejected
        val customPropTargets = BootAnimModuleManager.resolveTargetPaths(
            foundTargets = listOf("/product/media/bootanimation.zip"),
            bootTheme = "0",
            productBootAnimProp = "bootanimation-carrier.zip"
        )
        assertEquals("/product/media/bootanimation-carrier.zip", customPropTargets.first())
        assertTrue(customPropTargets.contains("/product/media/bootanimation-dark.zip"))
        assertTrue(customPropTargets.contains("/product/media/bootanimation.zip"))

        val unsafePropTargets = BootAnimModuleManager.resolveTargetPaths(
            foundTargets = listOf("/system/media/bootanimation.zip"),
            bootTheme = "0",
            productBootAnimProp = "../evil.zip"
        )
        assertEquals(listOf("/system/media/bootanimation.zip"), unsafePropTargets)
    }

    @Test
    fun bootAnimScriptsIncludeEarlyBindMountAndSafeRestartGuards() {
        val postFsData = BootAnimModuleManager.buildPostFsDataSh()
        assertTrue(postFsData.startsWith("#!/system/bin/sh\n"))
        assertTrue(postFsData.contains("mount -o bind"))
        assertTrue(postFsData.contains("readlink -f"))
        assertTrue(postFsData.contains("stat -L -c '%d:%i'"))
        assertTrue(postFsData.contains("sys.boot_completed"))
        assertTrue(postFsData.contains("service.bootanim.exit"))
        assertTrue(postFsData.contains("/dev/.rootbox_bootanim_restarted"))
        assertTrue(postFsData.contains("setprop ctl.restart bootanim"))
        assertTrue(!postFsData.contains("set -e"))
        assertTrue(!postFsData.contains("sleep "))

        val serviceSh = BootAnimModuleManager.buildServiceSh()
        assertTrue(serviceSh.startsWith("#!/system/bin/sh\n"))
        assertTrue(serviceSh.contains(".pending_reboot"))
        assertTrue(serviceSh.contains("sys.boot_completed"))
        assertTrue(serviceSh.contains("service.bootanim.exit"))
        assertTrue(serviceSh.contains("/dev/.rootbox_bootanim_restarted"))
        assertTrue(serviceSh.contains("setprop ctl.restart bootanim"))
        assertTrue(serviceSh.contains("logcat -d -s BootAnimation:*"))
        assertTrue(!serviceSh.contains("set -e"))
    }

    @Test
    fun gifFrameDecoderDecodesAnimatedLzwWithTransparency() {
        val gifBytes = buildSyntheticTwoFrameGif()
        assertTrue(GifFrameDecoder.isGifHeader(gifBytes))
        val hdr = GifFrameDecoder.inspectHeader(gifBytes)
        assertNotNull(hdr)
        assertEquals(2, hdr!!.width)
        assertEquals(2, hdr.height)
        assertEquals("GIF89a", hdr.version)

        val delays = mutableListOf<Int>()
        val snapshots = mutableListOf<IntArray>()
        val res = GifFrameDecoder.decodeFrames(gifBytes) { frame ->
            delays.add(frame.delayMs)
            snapshots.add(frame.argbPixels.copyOf())
            true
        }
        assertTrue(res.isSuccess)
        assertEquals(listOf(120, 200), delays)
        assertEquals(2, snapshots.size)

        val red = 0xFFFF0000.toInt()
        val green = 0xFF00FF00.toInt()
        val blue = 0xFF0000FF.toInt()
        // Frame 0: solid red
        assertEquals(listOf(red, red, red, red), snapshots[0].toList())
        // Frame 1: transparent index 0 preserves red, draws green at (1,0) and blue at (1,1)
        assertEquals(listOf(red, green, red, blue), snapshots[1].toList())
    }

    private fun buildSyntheticTwoFrameGif(): ByteArray {
        fun packLzwCodes(codes: List<Pair<Int, Int>>): ByteArray {
            val out = ByteArrayOutputStream()
            var acc = 0
            var bits = 0
            for ((code, width) in codes) {
                acc = acc or (code shl bits)
                bits += width
                while (bits >= 8) {
                    out.write(acc and 0xFF)
                    acc = acc shr 8
                    bits -= 8
                }
            }
            if (bits > 0) out.write(acc and 0xFF)
            return out.toByteArray()
        }

        val out = ByteArrayOutputStream()
        // Header
        out.write("GIF89a".toByteArray(Charsets.US_ASCII))
        // Logical Screen Descriptor: 2x2, GCT flag=1, color res=1, size=1 (4 colors)
        out.write(byteArrayOf(2, 0, 2, 0, 0x91.toByte(), 0, 0))
        // Global Color Table: 0=black, 1=red, 2=green, 3=blue
        out.write(
            byteArrayOf(
                0x00, 0x00, 0x00,
                0xFF.toByte(), 0x00, 0x00,
                0x00, 0xFF.toByte(), 0x00,
                0x00, 0x00, 0xFF.toByte()
            )
        )
        // Frame 0 GCE: disposal=1 (keep), no transparency, delay=12cs (120ms)
        out.write(byteArrayOf(0x21, 0xF9.toByte(), 4, 0x04, 12, 0, 0, 0))
        // Frame 0 Image Descriptor: 0,0, 2x2, no LCT
        out.write(byteArrayOf(0x2C, 0, 0, 0, 0, 2, 0, 2, 0, 0))
        // LZW min code size = 2; codes for [1, 1, 1, 1]:
        // clear(4)/3, 1/3, 1/3(avail=7), 1/3(avail=8 -> codeSize=4), 1/4, end(5)/4
        val lzw0 = packLzwCodes(listOf(4 to 3, 1 to 3, 1 to 3, 1 to 3, 1 to 4, 5 to 4))
        out.write(2)
        out.write(lzw0.size)
        out.write(lzw0)
        out.write(0)

        // Frame 1 GCE: disposal=0, transparency=1 (index 0), delay=20cs (200ms)
        out.write(byteArrayOf(0x21, 0xF9.toByte(), 4, 0x01, 20, 0, 0, 0))
        // Frame 1 Image Descriptor: 0,0, 2x2, no LCT
        out.write(byteArrayOf(0x2C, 0, 0, 0, 0, 2, 0, 2, 0, 0))
        // LZW min code size = 2; codes for [0, 2, 0, 3]:
        val lzw1 = packLzwCodes(listOf(4 to 3, 0 to 3, 2 to 3, 0 to 3, 3 to 4, 5 to 4))
        out.write(2)
        out.write(lzw1.size)
        out.write(lzw1)
        out.write(0)

        // Trailer
        out.write(0x3B)
        return out.toByteArray()
    }
}
