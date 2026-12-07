package app.milaffat.fs

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File

/** Liten "fingeravtryck"-hash av en bild (dHash 8×8), så att liknande bilder kan hittas. */
object ImageHash {
    fun dHash(f: File): Long? = runCatching {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        if (o.outWidth <= 0 || o.outHeight <= 0) return null
        var sample = 1
        while (o.outWidth / (sample * 2) >= 64 && o.outHeight / (sample * 2) >= 64) sample *= 2
        val bmp = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val small = Bitmap.createScaledBitmap(bmp, 9, 8, true)
        if (small !== bmp) bmp.recycle()
        var h = 0L
        var bit = 0
        for (y in 0 until 8) {
            for (x in 0 until 8) {
                if (gray(small.getPixel(x, y)) > gray(small.getPixel(x + 1, y))) h = h or (1L shl bit)
                bit++
            }
        }
        small.recycle()
        h
    }.getOrNull()

    private fun gray(c: Int) = ((c shr 16 and 0xFF) * 299 + (c shr 8 and 0xFF) * 587 + (c and 0xFF) * 114) / 1000
}
