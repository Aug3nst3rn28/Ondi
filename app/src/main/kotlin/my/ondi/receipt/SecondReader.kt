package my.ondi.receipt

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import dagger.hilt.android.qualifiers.ApplicationContext
import java.nio.FloatBuffer
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import my.ondi.domain.receipt.Model
import my.ondi.domain.receipt.OcrLine
import my.ondi.domain.receipt.Pixels
import my.ondi.domain.receipt.Tensor
import my.ondi.domain.receipt.TextReader

/**
 * PaddleOCR, for receipts the first reader got wrong. Slower but more careful. Its models are in assets/receipt and are loaded only
 * for as long as they are needed. The library must stay a version that can't go online: see libs.versions.toml.
 */
@Singleton
class SecondReader @Inject constructor(@param:ApplicationContext private val context: Context) {
    /** Null when this phone can't manage it, for example without enough free memory. The first reading is used then. */
    suspend fun read(photo: Bitmap): List<OcrLine>? {
        val job = currentCoroutineContext()
        return try {
            val env = OrtEnvironment.getEnvironment()
            load(env, "find.onnx").use { finder ->
                load(env, "read.onnx").use { reader ->
                    val argb = IntArray(photo.width * photo.height)
                    photo.getPixels(argb, 0, photo.width, 0, 0, photo.width, photo.height)
                    TextReader(model(env, finder), model(env, reader), asset("characters.txt").decodeToString().split("\n"))
                        .read(Pixels(photo.width, photo.height, argb)) { job.ensureActive() }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: LinkageError) {
            null
        }
    }

    private fun asset(name: String): ByteArray = context.assets.open("receipt/$name").use { it.readBytes() }

    private fun load(env: OrtEnvironment, name: String): OrtSession = OrtSession.SessionOptions().use { options ->
        options.setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(1, 4))
        env.createSession(asset(name), options)
    }

    private fun model(env: OrtEnvironment, session: OrtSession) = Model { input ->
        OnnxTensor.createTensor(env, FloatBuffer.wrap(input.data), input.shape.map { it.toLong() }.toLongArray()).use { x ->
            session.run(mapOf(session.inputNames.first() to x)).use { out ->
                val y = out[0] as OnnxTensor
                val numbers = y.floatBuffer
                Tensor(FloatArray(numbers.remaining()).also { numbers.get(it) }, *y.info.shape.map { it.toInt() }.toIntArray())
            }
        }
    }
}
