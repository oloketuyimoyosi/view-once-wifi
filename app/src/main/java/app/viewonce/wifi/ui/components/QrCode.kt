package app.viewonce.wifi.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * Renders a QR code with ZXing directly onto a Canvas (crisp at any size, no bitmap scaling blur).
 * Always dark-on-white, even in dark mode, so every camera can read it.
 */
@Composable
fun QrCode(payload: String, size: Dp, modifier: Modifier = Modifier, foreground: Color, background: Color) {
    val matrix: BitMatrix = remember(payload) {
        val hints = mutableMapOf<EncodeHintType, Any>(
            EncodeHintType.MARGIN to 4, // the QR spec's 4-module quiet zone
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
        )
        // Only declare UTF-8 when needed: the hint adds an ECI marker that several Wi-Fi QR
        // scanners (Android Settings, MIUI) fail to parse. ASCII payloads stay plain.
        if (payload.any { it.code > 0x7E }) hints[EncodeHintType.CHARACTER_SET] = "UTF-8"
        QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, 0, 0, hints)
    }
    Canvas(modifier.size(size).semantics { contentDescription = "Wi-Fi QR code" }) {
        drawRect(background)
        val n = matrix.width
        val cell = this.size.width / n
        for (y in 0 until n) for (x in 0 until n) {
            if (matrix[x, y]) {
                drawRect(
                    foreground,
                    topLeft = Offset(x * cell, y * cell),
                    size = Size(cell + 0.6f, cell + 0.6f), // slight overlap avoids hairline gaps
                )
            }
        }
    }
}
