package dev.rootbox.app.features.customization.bootanim

import java.nio.ByteBuffer
import java.nio.ByteOrder

data class GifHeaderInfo(
    val width: Int,
    val height: Int,
    val version: String
)

data class DecodedGifFrame(
    val index: Int,
    val width: Int,
    val height: Int,
    val argbPixels: IntArray,
    val delayMs: Int
)

/**
 * Pure Kotlin/JVM GIF87a/89a decoder with LZW decompression, local/global color tables,
 * transparency, interlacing, and disposal methods 0-3. Zero external or Android dependencies.
 */
object GifFrameDecoder {
    const val MAX_GIF_BYTES = 50L * 1024L * 1024L
    const val MAX_DIMENSION = 4096
    const val MAX_PIXELS = 16_000_000L
    private const val MAX_LZW_STACK = 4096
    private const val DEFAULT_DELAY_MS = 100
    private const val MIN_DELAY_MS = 20

    fun isGifHeader(bytes: ByteArray): Boolean {
        if (bytes.size < 6) return false
        return bytes[0] == 'G'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == '8'.code.toByte() &&
            (bytes[4] == '7'.code.toByte() || bytes[4] == '9'.code.toByte()) &&
            bytes[5] == 'a'.code.toByte()
    }

    fun inspectHeader(bytes: ByteArray): GifHeaderInfo? {
        if (bytes.size < 13 || !isGifHeader(bytes)) return null
        val version = String(bytes, 0, 6, Charsets.US_ASCII)
        val width = u16(bytes, 6)
        val height = u16(bytes, 8)
        if (width <= 0 || height <= 0 || width > MAX_DIMENSION || height > MAX_DIMENSION) return null
        return GifHeaderInfo(width = width, height = height, version = version)
    }

    /**
     * Streams decoded frames sequentially onto a reusable ARGB canvas.
     * Note: [DecodedGifFrame.argbPixels] is reused on the next callback invocation;
     * callers must consume or copy pixels inside [onFrame].
     */
    fun decodeFrames(
        data: ByteArray,
        maxFrames: Int = 600,
        onFrame: (DecodedGifFrame) -> Boolean
    ): Result<GifHeaderInfo> = runCatching {
        if (data.size.toLong() > MAX_GIF_BYTES) {
            throw IllegalArgumentException("GIF exceeds the 50 MB safety limit.")
        }
        val header = inspectHeader(data)
            ?: throw IllegalArgumentException("File is not a valid GIF87a/89a image.")
        val canvasW = header.width
        val canvasH = header.height
        val totalPixelsLong = canvasW.toLong() * canvasH.toLong()
        if (totalPixelsLong <= 0L || totalPixelsLong > MAX_PIXELS) {
            throw IllegalArgumentException("GIF resolution ${canvasW}x${canvasH} exceeds safe memory limits.")
        }
        val totalPixels = totalPixelsLong.toInt()

        var pos = 10
        val lsdPacked = data[pos++].toInt() and 0xFF
        val hasGct = (lsdPacked and 0x80) != 0
        val gctSize = if (hasGct) 1 shl ((lsdPacked and 0x07) + 1) else 0
        pos += 2 // background color index, pixel aspect ratio

        val globalColorTable: IntArray? = if (hasGct) {
            val table = readColorTable(data, pos, gctSize)
            pos += gctSize * 3
            table
        } else {
            null
        }

        val canvas = IntArray(totalPixels) // ARGB, initialized to transparent (0)
        var prevSnapshot: IntArray? = null

        var gceDisposal = 0
        var gceTransparentFlag = false
        var gceTransparentIndex = 0
        var gceDelayMs = DEFAULT_DELAY_MS

        var frameIndex = 0
        var lastDisposal = 0
        var lastLeft = 0
        var lastTop = 0
        var lastW = 0
        var lastH = 0

        val lzwPrefix = IntArray(MAX_LZW_STACK)
        val lzwSuffix = ByteArray(MAX_LZW_STACK)
        val lzwPixelStack = ByteArray(MAX_LZW_STACK + 1)

        loop@ while (pos < data.size && frameIndex < maxFrames) {
            when (val blockId = data[pos++].toInt() and 0xFF) {
                0x3B -> break@loop // GIF Trailer
                0x21 -> { // Extension block
                    if (pos >= data.size) break@loop
                    val label = data[pos++].toInt() and 0xFF
                    if (label == 0xF9 && pos < data.size) {
                        val blockSize = data[pos++].toInt() and 0xFF
                        if (blockSize >= 4 && pos + blockSize <= data.size) {
                            val packed = data[pos].toInt() and 0xFF
                            gceDisposal = (packed shr 2) and 0x07
                            gceTransparentFlag = (packed and 0x01) != 0
                            val delayCs = u16(data, pos + 1)
                            gceDelayMs = if (delayCs < 2) DEFAULT_DELAY_MS else (delayCs * 10).coerceAtLeast(MIN_DELAY_MS)
                            gceTransparentIndex = data[pos + 3].toInt() and 0xFF
                        }
                        pos += blockSize
                        pos = skipSubBlocks(data, pos)
                    } else {
                        pos = skipSubBlocks(data, pos)
                    }
                }
                0x2C -> { // Image Descriptor
                    if (pos + 9 > data.size) break@loop
                    val left = u16(data, pos)
                    val top = u16(data, pos + 2)
                    val fw = u16(data, pos + 4)
                    val fh = u16(data, pos + 6)
                    val imgPacked = data[pos + 8].toInt() and 0xFF
                    pos += 9

                    val hasLct = (imgPacked and 0x80) != 0
                    val interlaced = (imgPacked and 0x40) != 0
                    val lctSize = if (hasLct) 1 shl ((imgPacked and 0x07) + 1) else 0

                    val activeTable = if (hasLct) {
                        val table = readColorTable(data, pos, lctSize)
                        pos += lctSize * 3
                        table
                    } else {
                        globalColorTable
                    }

                    if (pos >= data.size) break@loop
                    val minCodeSize = data[pos++].toInt() and 0xFF
                    val subBlockResult = readSubBlocks(data, pos)
                    val lzwBytes = subBlockResult.first
                    pos = subBlockResult.second

                    // Apply previous frame disposal before drawing current frame
                    when (lastDisposal) {
                        2 -> clearRect(canvas, canvasW, canvasH, lastLeft, lastTop, lastW, lastH)
                        3 -> {
                            val snap = prevSnapshot
                            if (snap != null) {
                                System.arraycopy(snap, 0, canvas, 0, totalPixels)
                            }
                        }
                    }

                    if (gceDisposal == 3) {
                        if (prevSnapshot == null) prevSnapshot = IntArray(totalPixels)
                        System.arraycopy(canvas, 0, prevSnapshot, 0, totalPixels)
                    }

                    if (activeTable != null && fw > 0 && fh > 0) {
                        val pixelCountLong = fw.toLong() * fh.toLong()
                        if (pixelCountLong <= MAX_PIXELS) {
                            val indices = decodeLzw(
                                lzwBytes = lzwBytes,
                                pixelCount = pixelCountLong.toInt(),
                                minCodeSize = minCodeSize,
                                prefix = lzwPrefix,
                                suffix = lzwSuffix,
                                pixelStack = lzwPixelStack
                            )
                            compositeFrame(
                                canvas = canvas,
                                canvasW = canvasW,
                                canvasH = canvasH,
                                left = left,
                                top = top,
                                fw = fw,
                                fh = fh,
                                indices = indices,
                                colorTable = activeTable,
                                interlaced = interlaced,
                                hasTransparency = gceTransparentFlag,
                                transparentIndex = gceTransparentIndex
                            )
                        }
                    }

                    val delayMs = gceDelayMs
                    val keepGoing = onFrame(
                        DecodedGifFrame(
                            index = frameIndex,
                            width = canvasW,
                            height = canvasH,
                            argbPixels = canvas,
                            delayMs = delayMs
                        )
                    )
                    frameIndex++

                    lastDisposal = gceDisposal
                    lastLeft = left
                    lastTop = top
                    lastW = fw
                    lastH = fh

                    // Reset GCE for next frame per GIF89a spec
                    gceDisposal = 0
                    gceTransparentFlag = false
                    gceTransparentIndex = 0
                    gceDelayMs = DEFAULT_DELAY_MS

                    if (!keepGoing) break@loop
                }
                else -> {
                    // Tolerate trailing/pad bytes before trailer
                    if (blockId == 0x00) continue
                    break@loop
                }
            }
        }

        if (frameIndex == 0) {
            throw IllegalArgumentException("GIF contains no decodable image frames.")
        }
        header
    }

    private fun readColorTable(data: ByteArray, offset: Int, count: Int): IntArray {
        val table = IntArray(count)
        var p = offset
        for (i in 0 until count) {
            if (p + 2 >= data.size) break
            val r = data[p].toInt() and 0xFF
            val g = data[p + 1].toInt() and 0xFF
            val b = data[p + 2].toInt() and 0xFF
            p += 3
            table[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        return table
    }

    private fun skipSubBlocks(data: ByteArray, start: Int): Int {
        var pos = start
        while (pos < data.size) {
            val size = data[pos++].toInt() and 0xFF
            if (size == 0) break
            pos = (pos + size).coerceAtMost(data.size)
        }
        return pos
    }

    private fun readSubBlocks(data: ByteArray, start: Int): Pair<ByteArray, Int> {
        var pos = start
        // Two-pass size calculation avoids repeated ByteArrayOutputStream resizes
        var totalLen = 0
        var scan = start
        while (scan < data.size) {
            val size = data[scan++].toInt() and 0xFF
            if (size == 0) break
            val take = size.coerceAtMost(data.size - scan)
            totalLen += take
            scan += take
        }
        val out = ByteArray(totalLen)
        var dst = 0
        while (pos < data.size) {
            val size = data[pos++].toInt() and 0xFF
            if (size == 0) break
            val take = size.coerceAtMost(data.size - pos)
            System.arraycopy(data, pos, out, dst, take)
            pos += take
            dst += take
        }
        return out to pos
    }

    private fun decodeLzw(
        lzwBytes: ByteArray,
        pixelCount: Int,
        minCodeSize: Int,
        prefix: IntArray,
        suffix: ByteArray,
        pixelStack: ByteArray
    ): ByteArray {
        val pixels = ByteArray(pixelCount)
        if (minCodeSize !in 1..8 || lzwBytes.isEmpty()) return pixels

        val clearCode = 1 shl minCodeSize
        val endCode = clearCode + 1
        var available = clearCode + 2
        var oldCode = -1
        var codeSize = minCodeSize + 1
        var codeMask = (1 shl codeSize) - 1

        for (code in 0 until clearCode) {
            prefix[code] = 0
            suffix[code] = code.toByte()
        }

        var datum = 0
        var bits = 0
        var byteIdx = 0
        var first = 0
        var top = 0
        var pi = 0

        while (pi < pixelCount) {
            while (top == 0) {
                while (bits < codeSize) {
                    if (byteIdx >= lzwBytes.size) return pixels
                    datum = datum or ((lzwBytes[byteIdx++].toInt() and 0xFF) shl bits)
                    bits += 8
                }
                var code = datum and codeMask
                datum = datum shr codeSize
                bits -= codeSize

                if (code == endCode) return pixels
                if (code == clearCode) {
                    codeSize = minCodeSize + 1
                    codeMask = (1 shl codeSize) - 1
                    available = clearCode + 2
                    oldCode = -1
                    continue
                }
                if (oldCode == -1) {
                    if (code >= clearCode) return pixels
                    pixelStack[top++] = suffix[code]
                    oldCode = code
                    first = code
                    break
                }
                val inCode = code
                if (code >= available) {
                    if (code > available) return pixels
                    pixelStack[top++] = first.toByte()
                    code = oldCode
                }
                while (code >= clearCode && top < pixelStack.size) {
                    pixelStack[top++] = suffix[code]
                    code = prefix[code]
                }
                if (code < 0 || code >= clearCode) return pixels
                first = suffix[code].toInt() and 0xFF
                if (top < pixelStack.size) {
                    pixelStack[top++] = first.toByte()
                }
                if (available < MAX_LZW_STACK) {
                    prefix[available] = oldCode
                    suffix[available] = first.toByte()
                    available++
                    if ((available and codeMask) == 0 && available < MAX_LZW_STACK) {
                        codeSize++
                        codeMask = (1 shl codeSize) - 1
                    }
                }
                oldCode = inCode
            }
            top--
            pixels[pi++] = pixelStack[top]
        }
        return pixels
    }

    private fun clearRect(
        canvas: IntArray,
        canvasW: Int,
        canvasH: Int,
        left: Int,
        top: Int,
        fw: Int,
        fh: Int
    ) {
        val x0 = left.coerceIn(0, canvasW)
        val y0 = top.coerceIn(0, canvasH)
        val x1 = (left + fw).coerceIn(0, canvasW)
        val y1 = (top + fh).coerceIn(0, canvasH)
        for (y in y0 until y1) {
            val row = y * canvasW
            for (x in x0 until x1) {
                canvas[row + x] = 0
            }
        }
    }

    private fun compositeFrame(
        canvas: IntArray,
        canvasW: Int,
        canvasH: Int,
        left: Int,
        top: Int,
        fw: Int,
        fh: Int,
        indices: ByteArray,
        colorTable: IntArray,
        interlaced: Boolean,
        hasTransparency: Boolean,
        transparentIndex: Int
    ) {
        var pass = 1
        var inc = 8
        var iline = 0
        for (srcY in 0 until fh) {
            val line = if (interlaced) {
                if (iline >= fh) {
                    pass++
                    when (pass) {
                        2 -> { iline = 4; inc = 8 }
                        3 -> { iline = 2; inc = 4 }
                        4 -> { iline = 1; inc = 2 }
                        else -> break
                    }
                }
                val current = iline
                iline += inc
                current
            } else {
                srcY
            }
            val dstY = top + line
            if (dstY !in 0 until canvasH) continue
            val dstRow = dstY * canvasW
            val srcRow = srcY * fw
            for (srcX in 0 until fw) {
                val dstX = left + srcX
                if (dstX !in 0 until canvasW) continue
                val idx = indices[srcRow + srcX].toInt() and 0xFF
                if (hasTransparency && idx == transparentIndex) continue
                if (idx < colorTable.size) {
                    canvas[dstRow + dstX] = colorTable[idx]
                }
            }
        }
    }

    private fun u16(bytes: ByteArray, offset: Int): Int {
        return ByteBuffer.wrap(bytes, offset, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xFFFF
    }
}
