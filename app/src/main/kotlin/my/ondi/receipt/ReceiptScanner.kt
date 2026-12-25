package my.ondi.receipt

import android.graphics.Bitmap
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import my.ondi.domain.receipt.OcrLine
import my.ondi.domain.receipt.ParsedReceipt
import my.ondi.domain.receipt.ReceiptReader
import my.ondi.domain.receipt.ReceiptTextParser

/**
 * Photo in, structured receipt out. To add a cloud or vision-model parser later, implement this and
 * change the one binding below; the review screen doesn't care where the result came from.
 */
interface ReceiptScanner {
    suspend fun scan(photo: Bitmap): ParsedReceipt
}

/**
 * Reads the photo with ML Kit, the quick one. When the items don't add up to the printed total, [SecondReader] tries too.
 * Both models are in the APK, so this works offline from the first launch.
 */
@Singleton
class OfflineReceiptScanner @Inject constructor(private val parser: ReceiptTextParser, private val second: SecondReader) : ReceiptScanner {
    override suspend fun scan(photo: Bitmap): ParsedReceipt = withContext(Dispatchers.Default) {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val text = recognizer.process(InputImage.fromBitmap(photo, 0)).await()
            // Text stays in memory and is dropped once parsed. Do not log it.
            val lines = text.textBlocks.flatMap { it.lines }.mapNotNull { l ->
                l.boundingBox?.let { b ->
                    OcrLine(l.text, b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), l.angle)
                }
            }
            ReceiptReader(parser).read(lines) { second.read(photo) }
        } finally {
            recognizer.close()
        }
    }

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
        addOnSuccessListener { cont.resume(it) }
        addOnFailureListener { cont.resumeWithException(it) }
    }
}

@Module
@InstallIn(SingletonComponent::class)
interface ReceiptScannerModule {
    @Binds fun scanner(impl: OfflineReceiptScanner): ReceiptScanner
}
