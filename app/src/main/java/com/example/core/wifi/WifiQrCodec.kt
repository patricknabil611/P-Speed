package com.example.core.wifi

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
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
import java.io.File
import java.io.FileOutputStream

enum class WifiSecurityType(val storageKey: String, val qrToken: String) {
    WPA("WPA", "WPA"),
    WPA3("WPA3", "SAE"),
    WEP("WEP", "WEP"),
    OPEN("OPEN", "nopass");

    companion object {
        fun fromKey(key: String): WifiSecurityType = when (key.trim().uppercase()) {
            "WPA", "WPA2", "WPA/WPA2" -> WPA
            "WPA3", "SAE" -> WPA3
            "WEP" -> WEP
            "OPEN", "NOPASS", "NONE", "" -> OPEN
            else -> WPA
        }
    }
}

data class WifiQrCredentials(
    val ssid: String,
    val password: String,
    val security: WifiSecurityType,
    val isHidden: Boolean = false
)

object WifiQrCodec {

    fun escapeWifiField(raw: String): String {
        val sb = StringBuilder(raw.length + 8)
        for (ch in raw) {
            when (ch) {
                '\\', ';', ',', ':', '"' -> {
                    sb.append('\\')
                    sb.append(ch)
                }
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun encodePayload(creds: WifiQrCredentials): String {
        val ssidEsc = escapeWifiField(creds.ssid)
        val typeToken = creds.security.qrToken
        val hiddenPart = if (creds.isHidden) "H:true;" else ""
        return if (creds.security == WifiSecurityType.OPEN) {
            "WIFI:T:$typeToken;S:$ssidEsc;${hiddenPart};"
        } else {
            val passEsc = escapeWifiField(creds.password)
            "WIFI:T:$typeToken;S:$ssidEsc;P:$passEsc;${hiddenPart};"
        }
    }

    fun parsePayload(raw: String): WifiQrCredentials? {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("WIFI:", ignoreCase = true)) return null
        val body = trimmed.substring(5)

        val fields = mutableMapOf<String, String>()
        var idx = 0
        while (idx < body.length) {
            // Skip stray semicolons
            while (idx < body.length && body[idx] == ';') idx++
            if (idx >= body.length) break

            val colonIdx = body.indexOf(':', startIndex = idx)
            if (colonIdx == -1) break
            val key = body.substring(idx, colonIdx).uppercase()
            idx = colonIdx + 1

            val valueBuilder = StringBuilder()
            while (idx < body.length) {
                val c = body[idx]
                if (c == '\\' && idx + 1 < body.length) {
                    valueBuilder.append(body[idx + 1])
                    idx += 2
                } else if (c == ';') {
                    idx++
                    break
                } else {
                    valueBuilder.append(c)
                    idx++
                }
            }
            fields[key] = valueBuilder.toString()
        }

        val ssid = fields["S"].orEmpty()
        if (ssid.isBlank()) return null

        val rawType = fields["T"].orEmpty()
        val password = fields["P"].orEmpty()
        val security = if (rawType.isBlank() && password.isBlank()) {
            WifiSecurityType.OPEN
        } else {
            WifiSecurityType.fromKey(rawType)
        }
        val hidden = fields["H"]?.equals("true", ignoreCase = true) == true

        return WifiQrCredentials(
            ssid = ssid,
            password = if (security == WifiSecurityType.OPEN) "" else password,
            security = security,
            isHidden = hidden
        )
    }

    fun generateQrBitmap(payload: String, sizePx: Int = 720): Bitmap {
        val hints = mapOf(
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.MARGIN to 2
        )
        val matrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
        val width = matrix.width
        val height = matrix.height
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            val offset = y * width
            for (x in 0 until width) {
                pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
            }
        }
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, width, 0, 0, width, height)
        }
    }

    private fun createQrReader(): MultiFormatReader = MultiFormatReader().apply {
        setHints(
            mapOf(
                DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                DecodeHintType.TRY_HARDER to true,
                DecodeHintType.CHARACTER_SET to "UTF-8"
            )
        )
    }

    fun decodeQrFromYuv(
        yuvData: ByteArray,
        width: Int,
        height: Int
    ): String? {
        return try {
            val source = PlanarYUVLuminanceSource(
                yuvData,
                width,
                height,
                0,
                0,
                width,
                height,
                false
            )
            val binaryBitmap = BinaryBitmap(HybridBinarizer(source))
            createQrReader().decodeWithState(binaryBitmap).text
        } catch (_: Exception) {
            null
        }
    }

    fun decodeQrFromUri(context: Context, uri: Uri): String? {
        return try {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, boundsOpts)
            }
            var sampleSize = 1
            val maxDim = maxOf(boundsOpts.outWidth, boundsOpts.outHeight)
            while (maxDim / sampleSize > 1600) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bitmap = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            } ?: return null

            try {
                decodeQrFromBitmap(bitmap)
            } finally {
                bitmap.recycle()
            }
        } catch (_: Exception) {
            null
        }
    }

    fun decodeQrFromBitmap(bitmap: Bitmap): String? {
        return try {
            val width = bitmap.width
            val height = bitmap.height
            val pixels = IntArray(width * height)
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
            val source = RGBLuminanceSource(width, height, pixels)
            val binaryBitmap = BinaryBitmap(HybridBinarizer(source))
            createQrReader().decodeWithState(binaryBitmap).text
        } catch (_: Exception) {
            null
        }
    }

    fun shareQrBitmap(context: Context, bitmap: Bitmap, ssid: String, chooserTitle: String) {
        runCatching {
            val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val safeName = ssid.replace(Regex("[^A-Za-z0-9_-]"), "_").take(24).ifBlank { "wifi" }
            val file = File(exportDir, "pspeed_qr_${safeName}_${System.currentTimeMillis()}.png")
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Wi-Fi QR — $ssid")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, chooserTitle).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }
    }
}
