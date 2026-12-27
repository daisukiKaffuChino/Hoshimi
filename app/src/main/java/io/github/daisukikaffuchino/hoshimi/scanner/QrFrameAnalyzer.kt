package io.github.daisukikaffuchino.hoshimi.scanner

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer

/**
 * Pure-Java ZXing frame decoder (zero native `.so`).
 * Decodes both Camera2 `YUV_420_888` luminance planes and gallery `ARGB_8888` pixel arrays.
 */
class QrFrameAnalyzer {

    private val reader = MultiFormatReader().apply {
        setHints(
            mapOf(
                DecodeHintType.POSSIBLE_FORMATS to listOf(
                    BarcodeFormat.QR_CODE,
                    BarcodeFormat.DATA_MATRIX,
                    BarcodeFormat.AZTEC,
                    BarcodeFormat.PDF_417,
                    BarcodeFormat.EAN_13,
                    BarcodeFormat.EAN_8,
                    BarcodeFormat.CODE_128,
                    BarcodeFormat.CODE_39,
                    BarcodeFormat.UPC_A
                ),
                DecodeHintType.CHARACTER_SET to "UTF-8",
                DecodeHintType.TRY_HARDER to true
            )
        )
    }

    fun decodeYPlane(
        yData: ByteArray,
        width: Int,
        height: Int,
        sensorOrientation: Int = 90
    ): String? {
        if (width <= 0 || height <= 0 || yData.size < width * height) return null

        // First attempt centered square crop in native sensor orientation (fast path for QR).
        val cropSize = (minOf(width, height) * 0.78f).toInt().coerceAtLeast(160).coerceAtMost(minOf(width, height))
        val left = (width - cropSize) / 2
        val top = (height - cropSize) / 2

        val direct = decodePlanarYuv(yData, width, height, left, top, cropSize, cropSize)
        if (direct != null) return direct

        // Fallback: rotate 90 deg for 1D barcodes when sensor is rotated.
        if (sensorOrientation == 90 || sensorOrientation == 270) {
            val rotated = rotateYPlane90Clockwise(yData, width, height)
            val rotW = height
            val rotH = width
            val rotLeft = (rotW - cropSize) / 2
            val rotTop = (rotH - cropSize) / 2
            return decodePlanarYuv(rotated, rotW, rotH, rotLeft, rotTop, cropSize, cropSize)
        }
        return null
    }

    fun decodeRgbPixels(pixels: IntArray, width: Int, height: Int): String? {
        if (width <= 0 || height <= 0 || pixels.size < width * height) return null
        val source = RGBLuminanceSource(width, height, pixels)
        return runCatching {
            val bitmap = BinaryBitmap(HybridBinarizer(source))
            reader.decodeWithState(bitmap).text
        }.getOrNull().also {
            reader.reset()
        }
    }

    private fun decodePlanarYuv(
        data: ByteArray,
        dataWidth: Int,
        dataHeight: Int,
        left: Int,
        top: Int,
        width: Int,
        height: Int
    ): String? {
        val source = PlanarYUVLuminanceSource(
            data,
            dataWidth,
            dataHeight,
            left,
            top,
            width,
            height,
            false
        )
        return runCatching {
            val bitmap = BinaryBitmap(HybridBinarizer(source))
            reader.decodeWithState(bitmap).text
        }.getOrNull().also {
            reader.reset()
        }
    }

    private fun rotateYPlane90Clockwise(src: ByteArray, width: Int, height: Int): ByteArray {
        val dst = ByteArray(width * height)
        for (y in 0 until height) {
            val srcRow = y * width
            val dstCol = height - 1 - y
            for (x in 0 until width) {
                dst[x * height + dstCol] = src[srcRow + x]
            }
        }
        return dst
    }
}
