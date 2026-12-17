package com.tailcat.vpn.core.qr

import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.NotFoundException
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.multi.qrcode.QRCodeMultiReader

/** Decodes one credential in memory; never includes decoded data in an error. */
object QrCodeDecoder {
    fun decode(pixels: IntArray, width: Int, height: Int): String {
        require(width > 0 && height > 0 && width.toLong() * height == pixels.size.toLong()) {
            "二维码图片尺寸无效"
        }
        val source = RGBLuminanceSource(width, height, pixels)
        val hints = mapOf(DecodeHintType.TRY_HARDER to true)
        val reader = QRCodeMultiReader()
        val results = try {
            reader.decodeMultiple(BinaryBitmap(HybridBinarizer(source)), hints)
        } catch (_: NotFoundException) {
            try {
                reader.decodeMultiple(BinaryBitmap(HybridBinarizer(source.invert())), hints)
            } catch (_: NotFoundException) {
                throw IllegalArgumentException("图片中未找到二维码。")
            }
        }
        require(results.size == 1) { "图片必须且只能包含一个二维码。" }
        return results.single().text
    }
}
