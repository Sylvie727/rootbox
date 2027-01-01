package dev.rootbox.app.features.files

import dev.rootbox.app.core.RootShell
import dev.rootbox.app.core.ShellEscape
import dev.rootbox.app.core.ShellResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class FileExplorerRepository {

    companion object {
        private const val MAX_ENTRIES = 800
        private const val MAX_TEXT_READ_BYTES = 512 * 1024
        private const val MAX_HASH_BYTES = 100L * 1024L * 1024L
    }

    suspend fun listDirectory(rawPath: String): FileDirectoryState = withContext(Dispatchers.IO) {
        val path = FileExplorerParsers.normalizePath(rawPath)
        val qPath = ShellEscape.quote(path)

        val script = """
            if [ ! -e $qPath ]; then
              echo "<<<ERR>>>Path does not exist."
              exit 2
            fi
            if [ ! -d $qPath ]; then
              echo "<<<ERR>>>Not a directory."
              exit 2
            fi
            _m_info=$(awk -v p=$qPath '
              {
                mp=${'$'}2; opts=${'$'}4;
                if (p==mp || (mp=="/" && substr(p,1,1)=="/") || index(p, mp"/")==1) {
                  if (length(mp) > bestlen) { bestlen=length(mp); bestmp=mp; bestopts=opts }
                }
              }
              END { print bestmp "|" bestopts }
            ' /proc/mounts 2>/dev/null || true)
            echo "<<<MOUNT>>>${'$'}_m_info"
            echo "<<<TOTAL>>>"
            (ls -1A $qPath 2>/dev/null || ls -1a $qPath 2>/dev/null) | wc -l
            echo "<<<LIST>>>"
            (ls -laA --full-time $qPath 2>/dev/null || ls -laA $qPath 2>/dev/null || ls -la $qPath 2>/dev/null) | head -n ${MAX_ENTRIES + 20}
        """.trimIndent()

        val res = RootShell.run(script, timeoutSeconds = 15)
        if (res.stdout.contains("<<<ERR>>>")) {
            val err = res.stdout.substringAfter("<<<ERR>>>").lineSequence().firstOrNull().orEmpty()
                .ifBlank { "Unable to open directory." }
            return@withContext FileDirectoryState(currentPath = path, errorMessage = err)
        }
        if (!res.isSuccess && res.stdout.isBlank()) {
            return@withContext FileDirectoryState(
                currentPath = path,
                errorMessage = res.stderr.ifBlank { "Permission denied or shell error (exit ${res.exitCode})." }
            )
        }

        val mountLine = res.stdout.substringAfter("<<<MOUNT>>>", "").lineSequence().firstOrNull().orEmpty()
        val mountPoint = mountLine.substringBefore('|', "")
        val mountOpts = mountLine.substringAfter('|', "").split(',')
        val isReadOnly = mountOpts.any { it == "ro" }

        val totalStr = res.stdout.substringAfter("<<<TOTAL>>>", "")
            .substringBefore("<<<LIST>>>")
            .trim()
        val listRaw = res.stdout.substringAfter("<<<LIST>>>", "")

        val entries = FileExplorerParsers.parseLsOutput(path, listRaw)
        val totalCount = totalStr.toIntOrNull() ?: entries.size
        val hiddenCount = entries.count { it.isHidden }

        FileDirectoryState(
            currentPath = path,
            entries = entries,
            totalRawCount = totalCount,
            hiddenCount = hiddenCount,
            isTruncated = totalCount > entries.size && entries.size >= MAX_ENTRIES,
            isMountReadOnly = isReadOnly,
            mountPoint = mountPoint
        )
    }

    suspend fun loadDetails(entry: RootFileEntry, computeSha256: Boolean = false): FileDetails =
        withContext(Dispatchers.IO) {
            val qPath = ShellEscape.quote(entry.fullPath)
            val hashCmd = if (computeSha256 && entry.type == FileEntryType.FILE) {
                "if [ \"${'$'}_sz\" -le $MAX_HASH_BYTES ] 2>/dev/null; then sha256sum $qPath 2>/dev/null | awk '{print ${'$'}1}'; else echo 'SKIP_LARGE'; fi"
            } else {
                "echo ''"
            }
            val script = """
                _sz=$(stat -c '%s' $qPath 2>/dev/null || echo '-1')
                echo "<<<STAT>>>"
                stat -c '%a|%u|%g|%s' $qPath 2>/dev/null || echo ''
                echo "<<<REAL>>>"
                readlink -f $qPath 2>/dev/null || echo ''
                echo "<<<SELINUX>>>"
                ls -Zd $qPath 2>/dev/null | awk '{print ${'$'}1}' || echo ''
                echo "<<<SHA>>>"
                $hashCmd
            """.trimIndent()
            val res = RootShell.run(script, timeoutSeconds = 20)
            val statLine = res.stdout.substringAfter("<<<STAT>>>", "").substringBefore("<<<REAL>>>").trim()
            val parts = statLine.split('|')
            val realPath = res.stdout.substringAfter("<<<REAL>>>", "").substringBefore("<<<SELINUX>>>").trim()
            val selinux = res.stdout.substringAfter("<<<SELINUX>>>", "").substringBefore("<<<SHA>>>").trim()
            val shaRaw = res.stdout.substringAfter("<<<SHA>>>", "").trim()

            FileDetails(
                entry = entry,
                realPath = realPath,
                octalMode = parts.getOrNull(0)?.takeIf { it.isNotBlank() }?.let(FileExplorerParsers::normalizeChmodOctal) ?: entry.octalMode,
                ownerNumeric = parts.getOrNull(1)?.takeIf { it.isNotBlank() } ?: entry.owner,
                groupNumeric = parts.getOrNull(2)?.takeIf { it.isNotBlank() } ?: entry.group,
                selinuxContext = if (selinux == "?" || selinux == "u:object_r:unlabeled:s0") selinux else selinux,
                sha256 = when {
                    !computeSha256 -> null
                    shaRaw == "SKIP_LARGE" -> "File exceeds 100 MB safety limit"
                    shaRaw.length == 64 -> shaRaw
                    else -> null
                },
                exactSizeBytes = parts.getOrNull(3)?.toLongOrNull() ?: entry.sizeBytes
            )
        }

    suspend fun readTextFile(entry: RootFileEntry): Result<TextFileBuffer> = withContext(Dispatchers.IO) {
        runCatching {
            val qPath = ShellEscape.quote(entry.fullPath)
            val sizeRes = RootShell.run("stat -c '%s|%a' $qPath 2>/dev/null || echo '-1|'", timeoutSeconds = 10)
            val parts = sizeRes.stdout.trim().split('|')
            val exactSize = parts.getOrNull(0)?.toLongOrNull() ?: entry.sizeBytes
            val mode = parts.getOrNull(1).orEmpty()
            val isVirtual = FileExplorerParsers.isVirtualReadOnlyPath(entry.fullPath)

            if (!isVirtual && exactSize > MAX_TEXT_READ_BYTES) {
                throw IllegalStateException("File is ${FileExplorerParsers.formatFileSize(exactSize)} (max 512 KB for inline editor). Export it instead.")
            }

            val contentRes = RootShell.run("head -c $MAX_TEXT_READ_BYTES $qPath", timeoutSeconds = 15)
            if (!contentRes.isSuccess) {
                throw IllegalStateException(contentRes.stderr.ifBlank { "Unable to read file." })
            }
            TextFileBuffer(
                path = entry.fullPath,
                name = entry.name,
                content = contentRes.stdout,
                isReadOnlyHint = isVirtual,
                originalModeOctal = mode
            )
        }
    }

    suspend fun writeTextFile(
        cacheDir: File,
        targetPath: String,
        content: String,
        preserveOctalMode: String = ""
    ): ShellResult = withContext(Dispatchers.IO) {
        val norm = FileExplorerParsers.normalizePath(targetPath)
        val stage = File(cacheDir, "edit_${UUID.randomUUID()}.tmp")
        try {
            stage.writeText(content, Charsets.UTF_8)
            val qSrc = ShellEscape.quote(stage.absolutePath)
            val qDst = ShellEscape.quote(norm)
            val qTmp = ShellEscape.quote("$norm.rb_tmp_${System.currentTimeMillis()}")
            val chmodCmd = if (FileExplorerParsers.isValidChmodOctal(preserveOctalMode)) {
                "chmod ${FileExplorerParsers.normalizeChmodOctal(preserveOctalMode)} $qDst"
            } else {
                ":"
            }
            val script = """
                if cat $qSrc > $qTmp 2>/dev/null; then
                  mv -f $qTmp $qDst && $chmodCmd && sync
                else
                  rm -f $qTmp
                  cat $qSrc > $qDst && $chmodCmd
                fi
            """.trimIndent()
            RootShell.run(script, timeoutSeconds = 15)
        } finally {
            stage.delete()
        }
    }

    suspend fun createDirectory(parentDir: String, name: String): ShellResult = withContext(Dispatchers.IO) {
        if (!FileExplorerParsers.isValidEntryName(name)) {
            return@withContext ShellResult(-1, "", "Invalid folder name.")
        }
        val target = FileExplorerParsers.joinPath(parentDir, name)
        RootShell.run("mkdir -p ${ShellEscape.quote(target)}", timeoutSeconds = 10)
    }

    suspend fun createFile(parentDir: String, name: String): ShellResult = withContext(Dispatchers.IO) {
        if (!FileExplorerParsers.isValidEntryName(name)) {
            return@withContext ShellResult(-1, "", "Invalid file name.")
        }
        val target = FileExplorerParsers.joinPath(parentDir, name)
        RootShell.run("touch ${ShellEscape.quote(target)}", timeoutSeconds = 10)
    }

    suspend fun rename(entryPath: String, newName: String): ShellResult = withContext(Dispatchers.IO) {
        val norm = FileExplorerParsers.normalizePath(entryPath)
        if (FileExplorerParsers.isProtectedSystemPath(norm)) {
            return@withContext ShellResult(-1, "", "Refusing to rename protected system directory $norm.")
        }
        if (!FileExplorerParsers.isValidEntryName(newName)) {
            return@withContext ShellResult(-1, "", "Invalid name.")
        }
        val dst = FileExplorerParsers.joinPath(FileExplorerParsers.parentPath(norm), newName)
        RootShell.run("mv -f ${ShellEscape.quote(norm)} ${ShellEscape.quote(dst)}", timeoutSeconds = 15)
    }

    suspend fun delete(entryPath: String): ShellResult = withContext(Dispatchers.IO) {
        val norm = FileExplorerParsers.normalizePath(entryPath)
        if (FileExplorerParsers.isProtectedSystemPath(norm)) {
            return@withContext ShellResult(-1, "", "Blocked: $norm is a protected system path.")
        }
        RootShell.run("rm -rf ${ShellEscape.quote(norm)} && sync", timeoutSeconds = 30)
    }

    suspend fun paste(clipboard: FileClipboard, destinationDir: String): ShellResult =
        withContext(Dispatchers.IO) {
            val src = FileExplorerParsers.normalizePath(clipboard.sourcePath)
            val dstDir = FileExplorerParsers.normalizePath(destinationDir)
            if (clipboard.mode == ClipboardMode.MOVE && FileExplorerParsers.isProtectedSystemPath(src)) {
                return@withContext ShellResult(-1, "", "Blocked: cannot move protected path $src.")
            }
            val dst = FileExplorerParsers.joinPath(dstDir, clipboard.sourceName)
            if (src == dst) {
                return@withContext ShellResult(-1, "", "Source and destination are identical.")
            }
            if (clipboard.isDirectory && dstDir.startsWith("$src/")) {
                return@withContext ShellResult(-1, "", "Cannot copy/move a folder into itself.")
            }
            val cmd = when (clipboard.mode) {
                ClipboardMode.COPY -> "cp -a ${ShellEscape.quote(src)} ${ShellEscape.quote(dst)} && sync"
                ClipboardMode.MOVE -> "mv -f ${ShellEscape.quote(src)} ${ShellEscape.quote(dst)} && sync"
            }
            RootShell.run(cmd, timeoutSeconds = 60)
        }

    suspend fun chmod(path: String, octal: String, recursive: Boolean): ShellResult =
        withContext(Dispatchers.IO) {
            val norm = FileExplorerParsers.normalizePath(path)
            if (!FileExplorerParsers.isValidChmodOctal(octal)) {
                return@withContext ShellResult(-1, "", "Invalid octal permissions (e.g. 0644, 0755).")
            }
            if (recursive && FileExplorerParsers.isProtectedSystemPath(norm)) {
                return@withContext ShellResult(-1, "", "Blocked: recursive chmod on $norm is unsafe.")
            }
            val flag = if (recursive) "-R " else ""
            RootShell.run("chmod $flag${FileExplorerParsers.normalizeChmodOctal(octal)} ${ShellEscape.quote(norm)}", timeoutSeconds = 20)
        }

    suspend fun chown(path: String, ownerGroup: String, recursive: Boolean): ShellResult =
        withContext(Dispatchers.IO) {
            val norm = FileExplorerParsers.normalizePath(path)
            if (!FileExplorerParsers.isValidChownSpec(ownerGroup)) {
                return@withContext ShellResult(-1, "", "Invalid owner:group format (e.g. 0:0 or system:system).")
            }
            if (recursive && FileExplorerParsers.isProtectedSystemPath(norm)) {
                return@withContext ShellResult(-1, "", "Blocked: recursive chown on $norm is unsafe.")
            }
            val flag = if (recursive) "-R " else ""
            RootShell.run("chown $flag${ShellEscape.quote(ownerGroup.trim())} ${ShellEscape.quote(norm)}", timeoutSeconds = 20)
        }

    suspend fun importLocalFile(stagedFile: File, destDir: String, fileName: String): ShellResult =
        withContext(Dispatchers.IO) {
            if (!FileExplorerParsers.isValidEntryName(fileName)) {
                return@withContext ShellResult(-1, "", "Invalid target filename.")
            }
            val dst = FileExplorerParsers.joinPath(destDir, fileName)
            RootShell.run("cp -f ${ShellEscape.quote(stagedFile.absolutePath)} ${ShellEscape.quote(dst)} && chmod 0644 ${ShellEscape.quote(dst)} && sync", timeoutSeconds = 45)
        }

    suspend fun copyToCacheForExport(sourcePath: String, cacheDir: File, fileName: String): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val safe = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "export.bin" }
                val outDir = File(cacheDir, "exports").apply { mkdirs() }
                val outFile = File(outDir, safe)
                val qSrc = ShellEscape.quote(FileExplorerParsers.normalizePath(sourcePath))
                val qDst = ShellEscape.quote(outFile.absolutePath)
                val res = RootShell.run("cp -f $qSrc $qDst && chmod 0644 $qDst", timeoutSeconds = 45)
                if (!res.isSuccess || !outFile.exists()) {
                    throw IllegalStateException(res.stderr.ifBlank { "Could not stage file for export." })
                }
                outFile
            }
        }

    suspend fun remountReadWrite(mountPoint: String, readWrite: Boolean): ShellResult =
        withContext(Dispatchers.IO) {
            val mp = FileExplorerParsers.normalizePath(mountPoint)
            val mode = if (readWrite) "rw" else "ro"
            RootShell.run("mount -o remount,$mode ${ShellEscape.quote(mp)}", timeoutSeconds = 10)
        }
}
