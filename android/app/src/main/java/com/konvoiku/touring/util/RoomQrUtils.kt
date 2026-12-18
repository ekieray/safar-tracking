package com.konvoiku.touring.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import androidx.core.content.FileProvider
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale

data class ParsedRoomQrPayload(
    val roomId: String,
    val roomPassword: String
)

object RoomQrUtils {

    private val qrReaderHints: Map<DecodeHintType, Any> = mapOf(
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.TRY_HARDER to true
    )

    fun extractRoomIdFromText(rawInput: String): String {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return ""
        Regex("[?&]room=([A-Za-z0-9_-]{4,32})", RegexOption.IGNORE_CASE)
            .find(trimmed)
            ?.groupValues
            ?.getOrNull(1)
            ?.let { return it.uppercase(Locale.ROOT) }
        Regex("/join/([A-Za-z0-9_-]{4,32})", RegexOption.IGNORE_CASE)
            .find(trimmed)
            ?.groupValues
            ?.getOrNull(1)
            ?.let { return it.uppercase(Locale.ROOT) }
        val candidate = trimmed.substringAfterLast("/", missingDelimiterValue = trimmed)
            .substringBefore("?")
            .substringBefore("#")
            .trim()
            .uppercase(Locale.ROOT)
        return if (Regex("^[A-Z0-9_-]{4,32}$").matches(candidate)) candidate else ""
    }

    private fun encodeUrlComponent(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    fun buildRoomQrPayload(
        roomId: String,
        webBaseUrl: String?,
        roomPassword: String?,
        includePassword: Boolean
    ): String {
        val cleanId = extractRoomIdFromText(roomId).ifEmpty { roomId.trim().uppercase(Locale.ROOT) }
        if (cleanId.isEmpty()) return ""

        val base = webBaseUrl?.trim()?.trimEnd('/').takeIf { !it.isNullOrEmpty() }
        val urlWithoutPwd = if (base != null) {
            "$base/?room=${encodeUrlComponent(cleanId)}"
        } else {
            "https://safartracking.id/join/${encodeUrlComponent(cleanId)}"
        }

        val cleanPwd = if (includePassword) roomPassword.orEmpty().trim().take(32) else ""
        if (cleanPwd.isEmpty()) return urlWithoutPwd

        val sep = if (urlWithoutPwd.contains('?')) "&" else "?"
        return "$urlWithoutPwd${sep}pwd=${encodeUrlComponent(cleanPwd)}"
    }

    fun parseRoomQrInput(rawInput: String): ParsedRoomQrPayload {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) return ParsedRoomQrPayload("", "")

        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            runCatching {
                val obj = JSONObject(trimmed)
                val rawCode = listOf("roomId", "room", "code")
                    .firstNotNullOfOrNull { key -> obj.optString(key).takeIf { it.isNotBlank() } }
                    .orEmpty()
                val rawPwd = listOf("pwd", "password", "roomPassword")
                    .firstNotNullOfOrNull { key -> obj.optString(key).takeIf { it.isNotBlank() } }
                    .orEmpty()
                    .trim()
                    .take(32)
                val id = extractRoomIdFromText(rawCode)
                if (id.isNotEmpty()) {
                    return ParsedRoomQrPayload(id, rawPwd)
                }
            }
        }

        val pwdMatch = Regex("[?&](?:pwd|password)=([^&#\\s]+)", RegexOption.IGNORE_CASE)
            .find(trimmed)
            ?.groupValues
            ?.getOrNull(1)
            .orEmpty()
        val roomPassword = if (pwdMatch.isNotEmpty()) {
            runCatching { URLDecoder.decode(pwdMatch, "UTF-8") }
                .getOrDefault(pwdMatch)
                .trim()
                .take(32)
        } else {
            ""
        }

        return ParsedRoomQrPayload(
            roomId = extractRoomIdFromText(trimmed),
            roomPassword = roomPassword
        )
    }

    fun generateQrBitmap(content: String, sizePx: Int = 560): Bitmap? {
        if (content.isBlank() || sizePx <= 0) return null
        return runCatching {
            val hints = mapOf(
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                EncodeHintType.MARGIN to 2
            )
            val bitMatrix = QRCodeWriter().encode(
                content,
                BarcodeFormat.QR_CODE,
                sizePx,
                sizePx,
                hints
            )
            val w = bitMatrix.width
            val h = bitMatrix.height
            val pixels = IntArray(w * h)
            val darkColor = Color.parseColor("#064E3B")
            for (y in 0 until h) {
                val offset = y * w
                for (x in 0 until w) {
                    pixels[offset + x] = if (bitMatrix[x, y]) darkColor else Color.WHITE
                }
            }
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
                setPixels(pixels, 0, w, 0, 0, w, h)
            }
        }.getOrNull()
    }

    fun decodeQrBitmap(bitmap: Bitmap): String? {
        val scaled = if (maxOf(bitmap.width, bitmap.height) > 1280) {
            val scale = 1280f / maxOf(bitmap.width, bitmap.height).toFloat()
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else {
            bitmap
        }

        val w = scaled.width
        val h = scaled.height
        val pixels = IntArray(w * h)
        scaled.getPixels(pixels, 0, w, 0, 0, w, h)

        val source = RGBLuminanceSource(w, h, pixels)
        val reader = MultiFormatReader().apply { setHints(qrReaderHints) }
        val normalResult = runCatching {
            reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text
        }.getOrNull()
        if (!normalResult.isNullOrBlank()) return normalResult

        val invertedResult = runCatching {
            reader.decodeWithState(BinaryBitmap(HybridBinarizer(source.invert()))).text
        }.getOrNull()
        return invertedResult?.takeIf { it.isNotBlank() }
    }

    fun decodeQrYuvPlane(
        yBytes: ByteArray,
        width: Int,
        height: Int,
        rowStride: Int = width
    ): String? {
        val effectiveStride = rowStride.coerceAtLeast(width)
        val requiredSize = effectiveStride * (height - 1).coerceAtLeast(0) + width
        if (width <= 0 || height <= 0 || yBytes.size < requiredSize) return null
        val source = PlanarYUVLuminanceSource(
            yBytes,
            effectiveStride,
            height,
            0,
            0,
            width,
            height,
            false
        )
        val reader = MultiFormatReader().apply { setHints(qrReaderHints) }
        return runCatching {
            reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text
        }.getOrNull()
    }

    fun createBrandedQrShareUri(
        context: Context,
        roomId: String,
        roomTitle: String,
        qrPayload: String
    ): Uri? {
        val qrBitmap = generateQrBitmap(qrPayload, 560) ?: return null
        val outBitmap = Bitmap.createBitmap(640, 760, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(outBitmap)
        canvas.drawColor(Color.WHITE)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4f
            color = Color.parseColor("#D8E6DD")
        }
        canvas.drawRoundRect(RectF(16f, 16f, 624f, 744f), 28f, 28f, borderPaint)

        val kickerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#047857")
            textSize = 22f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("SAFAR TRACKING · QR GABUNG ROOM", 320f, 64f, kickerPaint)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0B1F16")
            textSize = 26f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val clippedTitle = if (roomTitle.length > 34) {
            "${roomTitle.take(31)}..."
        } else {
            roomTitle.ifBlank { "Rombongan Umroh" }
        }
        canvas.drawText(clippedTitle, 320f, 102f, titlePaint)

        canvas.drawBitmap(qrBitmap, 40f, 124f, null)

        val codePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#064E3B")
            textSize = 32f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(roomId, 320f, 718f, codePaint)

        val dir = File(context.cacheDir, "shared_cards").apply { mkdirs() }
        val file = File(dir, "Safar-QR-$roomId.png")
        FileOutputStream(file).use { out ->
            outBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
    }
}
