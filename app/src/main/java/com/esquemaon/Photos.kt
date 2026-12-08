package com.esquemaon

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.File

/** Foto tirada na hora pela câmera: vira um quadrado de 500 px (até 100 KB) e uma miniatura de 128 px (até 8 KB). Sem EXIF, sem local. */
object Photos {
    const val BIG = 500
    const val BIG_MAX = 100_000
    const val THUMB = 128
    const val THUMB_MAX = 8_000

    class Result(val big: ByteArray, val thumb: ByteArray)

    fun process(file: File): Result? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (bounds.outWidth / sample > BIG * 4 && bounds.outHeight / sample > BIG * 4) sample *= 2
        var bmp = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val rot = when (ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (rot != 0f) bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rot) }, true)
        val side = minOf(bmp.width, bmp.height)
        val sq = Bitmap.createBitmap(bmp, (bmp.width - side) / 2, (bmp.height - side) / 2, side, side)
        val big = squeeze(sq, BIG, BIG_MAX)
        val thumb = squeeze(sq, THUMB, THUMB_MAX)
        if (big == null || thumb == null) null else Result(big, thumb)
    } catch (_: Throwable) { null } finally { try { file.delete() } catch (_: Exception) { } }

    private fun squeeze(src: Bitmap, size: Int, max: Int): ByteArray? {
        var s = size
        while (s >= 64) {
            val b = Bitmap.createScaledBitmap(src, s, s, true)
            var q = 85
            while (q >= 25) {
                val o = ByteArrayOutputStream()
                b.compress(Bitmap.CompressFormat.JPEG, q, o)
                if (o.size() <= max) return o.toByteArray()
                q -= 10
            }
            s -= 24
        }
        return null
    }

    fun decode(b: ByteArray?): android.graphics.Bitmap? =
        if (b == null || b.isEmpty()) null else try { BitmapFactory.decodeByteArray(b, 0, b.size) } catch (_: Throwable) { null }
}
