package my.ondi.receipt

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Photos are opened for reading and then dropped. None is ever written to the phone's storage. */
object ReceiptPhoto {
    /** Long receipts need this much detail. Any more only makes reading slower, and recent phones take photos of up to 200 MP. */
    const val MAX_EDGE = 2600

    /** The photo right way up. Throws IOException when it can't be opened. */
    suspend fun open(context: Context, uri: Uri): Bitmap = withContext(Dispatchers.IO) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            val edge = maxOf(info.size.width, info.size.height)
            if (edge > MAX_EDGE) decoder.setTargetSize((info.size.width.toLong() * MAX_EDGE / edge).toInt().coerceAtLeast(1), (info.size.height.toLong() * MAX_EDGE / edge).toInt().coerceAtLeast(1))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE // the text reader needs to see the pixels
        }
    }
}
