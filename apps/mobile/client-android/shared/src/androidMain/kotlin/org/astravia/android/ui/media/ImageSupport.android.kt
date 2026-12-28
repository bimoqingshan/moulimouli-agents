package org.astravia.android.ui.media

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

private const val MAX_DECODE_EDGE_PX = 2048

actual fun imageBitmapFromBytes(bytes: ByteArray): ImageBitmap? {
    if (bytes.isEmpty()) return null
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val maxEdge = maxOf(bounds.outWidth, bounds.outHeight)
        var sampleSize = 1
        while (maxEdge / sampleSize > MAX_DECODE_EDGE_PX) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.asImageBitmap()
    } catch (_: Throwable) {
        null
    }
}
