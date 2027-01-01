package dev.rootbox.app.core

object ShellEscape {
    /** Safely quotes a value for POSIX sh using single quotes. */
    fun quote(value: String): String {
        return "'" + value.replace("'", "'\"'\"'") + "'"
    }

    /** Basic package name sanity check before passing to pm/am/cmd. */
    fun isValidPackageName(pkg: String): Boolean {
        if (pkg.isBlank() || pkg.length > 255) return false
        return PACKAGE_REGEX.matches(pkg)
    }

    /** Validates a module directory ID. */
    fun isValidModuleId(id: String): Boolean {
        if (id.isBlank() || id.length > 128) return false
        return MODULE_ID_REGEX.matches(id)
    }

    /** Validates a hostname or IP token for hosts file edits. */
    fun isValidHostToken(token: String): Boolean {
        if (token.isBlank() || token.length > 253) return false
        return HOST_TOKEN_REGEX.matches(token)
    }

    /** Validates a standalone font file name (no path separators or traversal). */
    fun isSafeFontFileName(name: String): Boolean {
        if (name.isBlank() || name.length > 160) return false
        if (name.contains('/') || name.contains('\\') || name.contains("..")) return false
        return FONT_FILE_REGEX.matches(name)
    }

    private val PACKAGE_REGEX = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")
    private val MODULE_ID_REGEX = Regex("^[A-Za-z0-9._-]+$")
    private val HOST_TOKEN_REGEX = Regex("^[A-Za-z0-9._:-]+$")
    private val FONT_FILE_REGEX = Regex("^[A-Za-z0-9._-]+\\.(ttf|otf|TTF|OTF)$")
}
