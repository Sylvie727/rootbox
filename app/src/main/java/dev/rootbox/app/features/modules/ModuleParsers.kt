package dev.rootbox.app.features.modules

object ModuleParsers {

    fun parseModuleProp(id: String, propText: String): Map<String, String> {
        val map = mutableMapOf("id" to id)
        propText.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) return@forEach
            val idx = trimmed.indexOf('=')
            if (idx <= 0) return@forEach
            val key = trimmed.substring(0, idx).trim()
            val value = trimmed.substring(idx + 1).trim()
            map[key] = value
        }
        return map
    }

    fun parseHostsEntries(raw: String, maxEntries: Int = 500): Triple<Int, Int, List<HostsEntry>> {
        if (raw.isEmpty()) return Triple(0, 0, emptyList())
        var totalLines = 0
        var blockedCount = 0
        val entries = mutableListOf<HostsEntry>()

        raw.trimEnd('\r', '\n').lineSequence().forEach { rawLine ->
            totalLines++
            val hashIdx = rawLine.indexOf('#')
            val comment = if (hashIdx >= 0) rawLine.substring(hashIdx + 1).trim() else ""
            val content = (if (hashIdx >= 0) rawLine.substring(0, hashIdx) else rawLine).trim()
            if (content.isEmpty()) return@forEach
            val parts = content.split(Regex("\\s+"))
            if (parts.size < 2) return@forEach
            val ip = parts[0]
            for (i in 1 until parts.size) {
                val host = parts[i].trim()
                if (host.isEmpty()) continue
                if (ip == "0.0.0.0" || ip == "127.0.0.1") {
                    if (host != "localhost" && host != "ip6-localhost") {
                        blockedCount++
                    }
                }
                if (entries.size < maxEntries) {
                    entries.add(HostsEntry(ip = ip, host = host, comment = comment))
                }
            }
        }
        return Triple(totalLines, blockedCount, entries)
    }

    fun removeHostsRule(raw: String, targetHost: String): String {
        val lowerTarget = targetHost.trim().lowercase()
        val kept = raw.lineSequence().filterNot { line ->
            val body = line.substringBefore('#').trim()
            if (body.isEmpty()) return@filterNot false
            val parts = body.split(Regex("\\s+"))
            parts.size == 2 && parts[1].lowercase() == lowerTarget
        }
        return kept.joinToString("\n").trimEnd() + "\n"
    }

    fun appendHostsRule(raw: String, ip: String, host: String): String {
        val cleaned = raw.trimEnd()
        val line = "$ip $host"
        return buildString {
            if (cleaned.isNotEmpty()) {
                append(cleaned)
                append("\n")
            }
            append(line)
            append("\n")
        }
    }
}
