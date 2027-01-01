package dev.rootbox.app.features.apps

object AppParsers {

    private val CRITICAL_EXACT = setOf(
        "android",
        "com.android.systemui",
        "com.android.settings",
        "com.android.phone",
        "com.android.server.telecom",
        "com.android.providers.settings",
        "com.android.providers.telephony",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.android.shell",
        "com.android.inputmethod.latin",
        "com.android.networkstack",
        "com.google.android.networkstack",
        "com.android.bluetooth",
        "com.android.nfc",
        "com.android.keychain"
    )

    private val CAUTION_EXACT = setOf(
        "com.google.android.gms",
        "com.google.android.gsf",
        "com.android.vending",
        "com.google.android.webview",
        "com.android.webview",
        "com.android.providers.contacts",
        "com.android.providers.media",
        "com.android.providers.media.module",
        "com.android.providers.downloads",
        "com.android.providers.calendar",
        "com.android.documentsui",
        "com.google.android.documentsui",
        "com.android.externalstorage"
    )

    private val OPTIONAL_HINTS = listOf(
        "facebook", "instagram", "netflix", "tiktok", "booking", "bixby",
        "telemetry", "analytics", "feedback", "demo", "retailmode", "carrier",
        "bloat", "gameshub", "appcloud", "ironsource", "partner", "tips",
        "com.google.android.videos", "com.google.android.music", "com.google.android.apps.tachyon",
        "com.google.android.apps.magazines", "com.google.android.apps.podcasts",
        "com.microsoft.skydrive", "com.spotify.music"
    )

    fun parsePmListWithPaths(raw: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        raw.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (!trimmed.startsWith("package:")) return@forEach
            val body = trimmed.removePrefix("package:")
            val lastEq = body.lastIndexOf('=')
            if (lastEq > 0) {
                val apkPath = body.substring(0, lastEq).trim()
                val pkg = body.substring(lastEq + 1).trim()
                if (pkg.isNotEmpty()) map[pkg] = apkPath
            } else if (body.isNotBlank()) {
                map[body.trim()] = ""
            }
        }
        return map
    }

    fun parsePmListSimple(raw: String): Set<String> {
        return raw.lineSequence()
            .map { it.trim() }
            .filter { it.startsWith("package:") }
            .map { it.removePrefix("package:").trim() }
            .filter { it.isNotEmpty() }
            .toSet()
    }

    fun isSystemApkPath(apkPath: String): Boolean {
        if (apkPath.isBlank()) return false
        return apkPath.startsWith("/system/") ||
            apkPath.startsWith("/system_ext/") ||
            apkPath.startsWith("/product/") ||
            apkPath.startsWith("/vendor/") ||
            apkPath.startsWith("/odm/") ||
            apkPath.startsWith("/apex/")
    }

    fun classifyRisk(packageName: String, isSystem: Boolean): Pair<AppRiskLevel, String> {
        if (packageName in CRITICAL_EXACT || packageName.startsWith("com.android.providers.settings")) {
            return AppRiskLevel.CRITICAL to "Core OS component. Disabling can cause bootloops or broken UI."
        }
        if (packageName in CAUTION_EXACT || packageName.startsWith("com.android.ims")) {
            return AppRiskLevel.CAUTION to "Shared framework/Play Services dependency. Test carefully."
        }
        val lower = packageName.lowercase()
        if (OPTIONAL_HINTS.any { lower.contains(it) }) {
            return AppRiskLevel.SAFE_OPTIONAL to "Common optional, companion, or preloaded app."
        }
        return if (isSystem) {
            AppRiskLevel.STANDARD to "System app. Prefer Freeze before uninstall-for-user-0."
        } else {
            AppRiskLevel.SAFE_OPTIONAL to "User-installed app."
        }
    }

    fun fallbackLabel(packageName: String): String {
        val last = packageName.substringAfterLast('.')
        return last
            .replace('_', ' ')
            .replace('-', ' ')
            .split(' ')
            .filter { it.isNotBlank() }
            .joinToString(" ") { part -> part.replaceFirstChar { it.uppercaseChar() } }
            .ifBlank { packageName }
    }
}
