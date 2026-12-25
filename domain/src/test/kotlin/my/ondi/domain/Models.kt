package my.ondi.domain

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.awt.image.BufferedImage
import java.io.File
import java.nio.FloatBuffer
import my.ondi.domain.receipt.Model
import my.ondi.domain.receipt.Pixels
import my.ondi.domain.receipt.Tensor
import my.ondi.domain.receipt.TextReader

/** The app's own models, run on this computer. */
object Models {
    private val env = OrtEnvironment.getEnvironment()

    fun textReader(threads: Int = 4): TextReader {
        fun load(name: String) = model(env.createSession(asset(name).path, OrtSession.SessionOptions().apply { setIntraOpNumThreads(threads) }))
        return TextReader(load("find.onnx"), load("read.onnx"), asset("characters.txt").readText().split("\n"))
    }

    private fun asset(name: String) = listOf("../app", "app").map { File(it, "src/main/assets/receipt/$name") }.first { it.exists() }

    private fun model(session: OrtSession) = Model { input ->
        OnnxTensor.createTensor(env, FloatBuffer.wrap(input.data), input.shape.map { it.toLong() }.toLongArray()).use { x ->
            session.run(mapOf(session.inputNames.first() to x)).use { out ->
                val y = out[0] as OnnxTensor
                Tensor(FloatArray(y.floatBuffer.remaining()).also { y.floatBuffer.get(it) }, *y.info.shape.map { it.toInt() }.toIntArray())
            }
        }
    }

    fun pixels(image: BufferedImage) = Pixels(image.width, image.height, image.getRGB(0, 0, image.width, image.height, null, 0, image.width))
}
