package dev.rootbox.app.features.customization.bootanim

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.media.MediaMetadataRetriever
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class BootAnimSourceKind(val badgeLabel: String) {
    ZIP("ZIP"),
    GIF("GIF"),
    VIDEO("MP4"),
    UNSUPPORTED("Unsupported")
}

data class BootAnimConvertOptions(
    val maxDimension: Int = 720, // 0 = source (capped at 1080)
    val targetFps: Int = 0, // 0 = auto (GIF) / 24 (video)
    val cropToFill: Boolean = false,
    val loopForever: Boolean = true,
    val useJpegFrames: Boolean = false,
    val maxDurationSec: Int = 8,
    val jpegQuality: Int = 88,
    val backgroundColor: Int = Color.BLACK
)

data class MediaProbeInfo(
    val kind: BootAnimSourceKind,
    val width: Int = 0,
    val height: Int = 0,
    val durationMs: Long = 0L,
    val fileSizeBytes: Long = 0L
)

object BootAnimMediaConverter {
    const val MAX_VIDEO_BYTES = 100L * 1024L * 1024L
    const val MAX_GIF_FRAMES = 180
    const val MAX_VIDEO_FRAMES = 240
    private const val HARD_MAX_SIDE = 1080

    fun detectSourceKind(
        fileName: String,
        mimeType: String? = null,
        headerBytes: ByteArray = ByteArray(0)
    ): BootAnimSourceKind {
        if (GifFrameDecoder.isGifHeader(headerBytes)) return BootAnimSourceKind.GIF
        if (headerBytes.size >= 4 &&
            headerBytes[0] == 0x50.toByte() &&
            headerBytes[1] == 0x4B.toByte() &&
            (headerBytes[2] == 0x03.toByte() || headerBytes[2] == 0x05.toByte() || headerBytes[2] == 0x07.toByte())
        ) {
            return BootAnimSourceKind.ZIP
        }
        if (headerBytes.size >= 12 &&
            headerBytes[4] == 'f'.code.toByte() &&
            headerBytes[5] == 't'.code.toByte() &&
            headerBytes[6] == 'y'.code.toByte() &&
            headerBytes[7] == 'p'.code.toByte()
        ) {
            return BootAnimSourceKind.VIDEO
        }
        if (headerBytes.size >= 4 &&
            headerBytes[0] == 0x1A.toByte() &&
            headerBytes[1] == 0x45.toByte() &&
            headerBytes[2] == 0xDF.toByte() &&
            headerBytes[3] == 0xA3.toByte()
        ) {
            return BootAnimSourceKind.VIDEO
        }

        val mime = mimeType?.lowercase().orEmpty()
        if (mime == "image/gif") return BootAnimSourceKind.GIF
        if (mime == "application/zip" || mime == "application/x-zip-compressed") return BootAnimSourceKind.ZIP
        if (mime.startsWith("video/")) return BootAnimSourceKind.VIDEO

        return when (fileName.substringAfterLast('.', "").lowercase()) {
            "zip" -> BootAnimSourceKind.ZIP
            "gif" -> BootAnimSourceKind.GIF
            "mp4", "m4v", "mov", "webm", "mkv" -> BootAnimSourceKind.VIDEO
            else -> BootAnimSourceKind.UNSUPPORTED
        }
    }

    fun defaultOptionsFor(kind: BootAnimSourceKind): BootAnimConvertOptions = when (kind) {
        BootAnimSourceKind.GIF -> BootAnimConvertOptions(
            maxDimension = 1080,
            targetFps = 0, // Auto-match GIF timing
            cropToFill = false,
            loopForever = true,
            useJpegFrames = false, // Crisp PNG for GIF graphics
            maxDurationSec = 10
        )
        BootAnimSourceKind.VIDEO -> BootAnimConvertOptions(
            maxDimension = 720,
            targetFps = 24,
            cropToFill = false,
            loopForever = true,
            useJpegFrames = true, // Compact, fast JPG for video frames
            maxDurationSec = 8
        )
        else -> BootAnimConvertOptions()
    }

    fun computeCanvasSize(srcWidth: Int, srcHeight: Int, maxSideSetting: Int): Pair<Int, Int> {
        val cap = if (maxSideSetting <= 0) HARD_MAX_SIDE else min(maxSideSetting, HARD_MAX_SIDE)
        val safeW = srcWidth.coerceAtLeast(64)
        val safeH = srcHeight.coerceAtLeast(64)
        val longest = max(safeW, safeH)
        val scale = if (longest > cap) cap.toFloat() / longest.toFloat() else 1f
        val outW = ((safeW * scale).roundToInt() and 1.inv()).coerceIn(64, HARD_MAX_SIDE)
        val outH = ((safeH * scale).roundToInt() and 1.inv()).coerceIn(64, HARD_MAX_SIDE)
        return outW to outH
    }

    fun buildDescTxt(
        width: Int,
        height: Int,
        fps: Int,
        loopForever: Boolean,
        bgHex: String = "#000000"
    ): String {
        val repeat = if (loopForever) 0 else 1
        val safeFps = fps.coerceIn(1, 60)
        val cleanHex = if (bgHex.startsWith("#")) bgHex else "#$bgHex"
        return "$width $height $safeFps\np $repeat 0 part0 $cleanHex\n"
    }

    fun formatFrameEntryName(index: Int, useJpeg: Boolean): String {
        val ext = if (useJpeg) "jpg" else "png"
        return String.format(Locale.US, "part0/%04d.%s", index, ext)
    }

    /**
     * Computes which GIF frame index should be shown at each uniform output tick so
     * variable-delay GIFs keep accurate real-world timing.
     */
    fun buildUniformTimeline(frameDelaysMs: List<Int>, targetFps: Int, maxOutputFrames: Int): List<Int> {
        if (frameDelaysMs.isEmpty()) return emptyList()
        val safeFps = targetFps.coerceIn(5, 30)
        val stepMs = 1000f / safeFps.toFloat()
        val totalMs = frameDelaysMs.sumOf { it.coerceAtLeast(20).toLong() }.toFloat()
        val outCount = (totalMs / stepMs).roundToInt().coerceIn(1, maxOutputFrames)

        val result = ArrayList<Int>(outCount)
        var accMs = 0f
        var frameIdx = 0
        var frameEndMs = frameDelaysMs[0].coerceAtLeast(20).toFloat()

        for (i in 0 until outCount) {
            val sampleTime = (i * stepMs).coerceAtMost(totalMs - 0.5f)
            while (sampleTime >= frameEndMs && frameIdx < frameDelaysMs.lastIndex) {
                accMs = frameEndMs
                frameIdx++
                frameEndMs = accMs + frameDelaysMs[frameIdx].coerceAtLeast(20).toFloat()
            }
            result.add(frameIdx)
        }
        return result
    }

    fun probeMedia(file: File, kind: BootAnimSourceKind): MediaProbeInfo {
        return when (kind) {
            BootAnimSourceKind.GIF -> {
                val head = runCatching {
                    file.inputStream().use { ins ->
                        val b = ByteArray(16)
                        val n = ins.read(b)
                        if (n > 0) b.copyOf(n) else ByteArray(0)
                    }
                }.getOrDefault(ByteArray(0))
                val hdr = GifFrameDecoder.inspectHeader(head)
                MediaProbeInfo(
                    kind = kind,
                    width = hdr?.width ?: 0,
                    height = hdr?.height ?: 0,
                    durationMs = 0L,
                    fileSizeBytes = file.length()
                )
            }
            BootAnimSourceKind.VIDEO -> {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(file.absolutePath)
                    val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                    val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                    val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                    val dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                    val swapped = rot == 90 || rot == 270
                    MediaProbeInfo(
                        kind = kind,
                        width = if (swapped) h else w,
                        height = if (swapped) w else h,
                        durationMs = dur,
                        fileSizeBytes = file.length()
                    )
                } catch (_: Exception) {
                    MediaProbeInfo(kind = kind, fileSizeBytes = file.length())
                } finally {
                    runCatching { retriever.release() }
                }
            }
            else -> MediaProbeInfo(kind = kind, fileSizeBytes = file.length())
        }
    }

    fun convertGifToBootAnimZip(
        srcFile: File,
        outZipFile: File,
        options: BootAnimConvertOptions,
        onProgress: (current: Int, total: Int, label: String) -> Unit = { _, _, _ -> },
        isCancelled: () -> Boolean = { false }
    ): Result<Int> = runCatching {
        if (srcFile.length() > GifFrameDecoder.MAX_GIF_BYTES) {
            throw IllegalArgumentException("GIF exceeds the 50 MB safety limit.")
        }
        onProgress(0, 1, "Reading GIF…")
        val bytes = srcFile.readBytes()
        val header = GifFrameDecoder.inspectHeader(bytes)
            ?: throw IllegalArgumentException("Selected file is not a valid GIF87a/89a image.")

        val (canvasW, canvasH) = computeCanvasSize(header.width, header.height, options.maxDimension)

        // First pass: collect frame delays only (tiny memory) to pick ideal FPS and timeline
        val delays = mutableListOf<Int>()
        GifFrameDecoder.decodeFrames(bytes, maxFrames = 600) { frame ->
            if (isCancelled()) throw InterruptedException("Conversion cancelled.")
            delays.add(frame.delayMs)
            true
        }.getOrThrow()

        if (delays.isEmpty()) throw IllegalArgumentException("GIF contains no frames.")
        val avgDelayMs = delays.average().coerceAtLeast(33.3)
        val autoFps = (1000.0 / avgDelayMs).roundToInt().coerceIn(8, 30)
        val targetFps = if (options.targetFps > 0) options.targetFps.coerceIn(5, 30) else autoFps

        val timeline = buildUniformTimeline(delays, targetFps, MAX_GIF_FRAMES)

        // Map each source GIF frame index to the output tick indices that display it
        val ticksPerSrcFrame = HashMap<Int, MutableList<Int>>()
        timeline.forEachIndexed { tick, srcIdx ->
            ticksPerSrcFrame.getOrPut(srcIdx) { mutableListOf() }.add(tick)
        }

        val reuseCanvas = Bitmap.createBitmap(canvasW, canvasH, Bitmap.Config.ARGB_8888)
        val drawCanvas = Canvas(reuseCanvas)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        val srcBitmap = Bitmap.createBitmap(header.width, header.height, Bitmap.Config.ARGB_8888)
        val byteOut = ByteArrayOutputStream(64 * 1024)
        val format = if (options.useJpegFrames) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG
        val quality = if (options.useJpegFrames) options.jpegQuality.coerceIn(50, 95) else 100

        var written = 0
        try {
            ZipOutputStream(FileOutputStream(outZipFile).buffered(64 * 1024)).use { zip ->
                zip.setMethod(ZipOutputStream.STORED)
                val bgHex = String.format(Locale.US, "#%06X", options.backgroundColor and 0xFFFFFF)
                writeStoredEntry(zip, "desc.txt", buildDescTxt(canvasW, canvasH, targetFps, options.loopForever, bgHex).toByteArray(Charsets.UTF_8))

                // If timeline is strictly increasing/small, stream directly; otherwise encode unique frames
                val totalOut = timeline.size
                GifFrameDecoder.decodeFrames(bytes, maxFrames = 600) { frame ->
                    if (isCancelled()) throw InterruptedException("Conversion cancelled.")
                    val targetTicks = ticksPerSrcFrame[frame.index]
                    if (targetTicks.isNullOrEmpty()) return@decodeFrames true

                    srcBitmap.setPixels(frame.argbPixels, 0, frame.width, 0, 0, frame.width, frame.height)
                    renderFittedBitmap(
                        src = srcBitmap,
                        dstCanvas = drawCanvas,
                        dstW = canvasW,
                        dstH = canvasH,
                        cropToFill = options.cropToFill,
                        bgColor = options.backgroundColor,
                        paint = paint
                    )

                    byteOut.reset()
                    reuseCanvas.compress(format, quality, byteOut)
                    val encoded = byteOut.toByteArray()

                    for (tick in targetTicks) {
                        writeStoredEntry(zip, formatFrameEntryName(tick, options.useJpegFrames), encoded)
                        written++
                        if (written == 1 || written == totalOut || written % 4 == 0) {
                            onProgress(written, totalOut, "Encoding GIF frame $written/$totalOut…")
                        }
                    }
                    true
                }.getOrThrow()
            }
        } finally {
            srcBitmap.recycle()
            reuseCanvas.recycle()
        }

        if (written == 0) throw IllegalArgumentException("Failed to encode any GIF frames.")
        if (outZipFile.length() > BootAnimParser.MAX_ZIP_BYTES) {
            outZipFile.delete()
            throw IllegalArgumentException("Converted boot animation exceeded 100 MB. Try 720p, lower FPS, or JPG frames.")
        }
        written
    }

    fun convertVideoToBootAnimZip(
        srcFile: File,
        outZipFile: File,
        options: BootAnimConvertOptions,
        onProgress: (current: Int, total: Int, label: String) -> Unit = { _, _, _ -> },
        isCancelled: () -> Boolean = { false }
    ): Result<Int> = runCatching {
        if (srcFile.length() > MAX_VIDEO_BYTES) {
            throw IllegalArgumentException("Video exceeds the 100 MB safety limit.")
        }
        val retriever = MediaMetadataRetriever()
        var written = 0
        try {
            retriever.setDataSource(srcFile.absolutePath)
            val rawDurMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            if (rawDurMs <= 0L) {
                throw IllegalArgumentException("Could not read video duration.")
            }
            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val swapped = rot == 90 || rot == 270
            val srcW = if (swapped) rawH else rawW
            val srcH = if (swapped) rawW else rawH
            if (srcW <= 0 || srcH <= 0) {
                throw IllegalArgumentException("Could not read video dimensions.")
            }

            val fps = (if (options.targetFps > 0) options.targetFps else 24).coerceIn(8, 30)
            val maxDurMs = options.maxDurationSec.coerceIn(1, 15) * 1000L
            val effectiveDurMs = min(rawDurMs, maxDurMs)
            val totalFrames = ((effectiveDurMs / 1000.0) * fps).roundToInt().coerceIn(1, MAX_VIDEO_FRAMES)
            val frameIntervalUs = (effectiveDurMs * 1000L) / totalFrames.toLong()
            val (canvasW, canvasH) = computeCanvasSize(srcW, srcH, options.maxDimension)

            val reuseCanvas = Bitmap.createBitmap(canvasW, canvasH, Bitmap.Config.ARGB_8888)
            val drawCanvas = Canvas(reuseCanvas)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
            val byteOut = ByteArrayOutputStream(96 * 1024)
            val format = if (options.useJpegFrames) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG
            val quality = if (options.useJpegFrames) options.jpegQuality.coerceIn(50, 95) else 100

            try {
                ZipOutputStream(FileOutputStream(outZipFile).buffered(64 * 1024)).use { zip ->
                    zip.setMethod(ZipOutputStream.STORED)
                    val bgHex = String.format(Locale.US, "#%06X", options.backgroundColor and 0xFFFFFF)
                    writeStoredEntry(zip, "desc.txt", buildDescTxt(canvasW, canvasH, fps, options.loopForever, bgHex).toByteArray(Charsets.UTF_8))

                    for (i in 0 until totalFrames) {
                        if (isCancelled()) throw InterruptedException("Conversion cancelled.")
                        val timeUs = (i.toLong() * frameIntervalUs).coerceAtMost((rawDurMs * 1000L - 1000L).coerceAtLeast(0L))
                        val frame = extractVideoFrame(retriever, timeUs, canvasW, canvasH) ?: continue

                        try {
                            renderFittedBitmap(
                                src = frame,
                                dstCanvas = drawCanvas,
                                dstW = canvasW,
                                dstH = canvasH,
                                cropToFill = options.cropToFill,
                                bgColor = options.backgroundColor,
                                paint = paint
                            )
                        } finally {
                            frame.recycle()
                        }

                        byteOut.reset()
                        reuseCanvas.compress(format, quality, byteOut)
                        val encoded = byteOut.toByteArray()
                        writeStoredEntry(zip, formatFrameEntryName(written, options.useJpegFrames), encoded)
                        written++

                        if (written == 1 || written == totalFrames || written % 3 == 0) {
                            onProgress(written, totalFrames, "Encoding video frame $written/$totalFrames…")
                        }
                        if (outZipFile.length() > BootAnimParser.MAX_ZIP_BYTES) {
                            throw IllegalArgumentException("Converted boot animation exceeded 100 MB. Try 720p, lower FPS, or shorter duration.")
                        }
                    }
                }
            } finally {
                reuseCanvas.recycle()
            }
        } catch (e: Exception) {
            outZipFile.delete()
            throw e
        } finally {
            runCatching { retriever.release() }
        }

        if (written == 0) {
            outZipFile.delete()
            throw IllegalArgumentException("Could not decode any video frames from this file.")
        }
        written
    }

    private fun extractVideoFrame(
        retriever: MediaMetadataRetriever,
        timeUs: Long,
        targetW: Int,
        targetH: Int
    ): Bitmap? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST, targetW, targetH)
                ?: retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, targetW, targetH)
        } else {
            retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        }
    }

    private fun renderFittedBitmap(
        src: Bitmap,
        dstCanvas: Canvas,
        dstW: Int,
        dstH: Int,
        cropToFill: Boolean,
        bgColor: Int,
        paint: Paint
    ) {
        dstCanvas.drawColor(bgColor)
        val sw = src.width.toFloat().coerceAtLeast(1f)
        val sh = src.height.toFloat().coerceAtLeast(1f)
        val scale = if (cropToFill) {
            max(dstW / sw, dstH / sh)
        } else {
            min(dstW / sw, dstH / sh)
        }
        val drawW = (sw * scale).roundToInt()
        val drawH = (sh * scale).roundToInt()
        val left = (dstW - drawW) / 2
        val top = (dstH - drawH) / 2
        dstCanvas.drawBitmap(src, null, Rect(left, top, left + drawW, top + drawH), paint)
    }

    private fun writeStoredEntry(zip: ZipOutputStream, name: String, data: ByteArray) {
        val crc = CRC32().apply { update(data) }
        val entry = ZipEntry(name).apply {
            method = ZipEntry.STORED
            size = data.size.toLong()
            compressedSize = data.size.toLong()
            this.crc = crc.value
        }
        zip.putNextEntry(entry)
        zip.write(data)
        zip.closeEntry()
    }
}
