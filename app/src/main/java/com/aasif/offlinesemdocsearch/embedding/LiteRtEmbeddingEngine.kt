package com.aasif.offlinesemdocsearch.embedding

import android.content.Context
import android.util.Log
import java.io.FileInputStream
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter

/**
 * On-device embedding engine powered by LiteRT (`com.google.ai.edge.litert:litert`).
 *
 * When a `.tflite` text-embedding model is placed in `app/src/main/assets/` (default:
 * [DEFAULT_MODEL_ASSET]), it memory-maps the model zero-copy and runs multi-threaded CPU
 * inference via LiteRT's [Interpreter]. If no model asset is bundled, it falls back
 * transparently to [FallbackSemanticEmbedder] so offline semantic search works out of the box.
 */
class LiteRtEmbeddingEngine(
    context: Context,
    private val modelAssetPath: String = DEFAULT_MODEL_ASSET,
    private val fallback: FallbackSemanticEmbedder = FallbackSemanticEmbedder()
) : EmbeddingEngine {

    private val appContext = context.applicationContext
    private val inferenceMutex = Mutex()
    private val interpreter: Interpreter?
    private val inputDataType: DataType?
    private val maxSequenceLength: Int

    override val dimension: Int
    override val isLiteRtModelLoaded: Boolean

    init {
        var loadedInterpreter: Interpreter? = null
        var loadedDim = fallback.dimension
        var detectedType: DataType? = null
        var detectedSeqLen = DEFAULT_SEQ_LEN

        try {
            val modelBuffer = loadMappedModel(appContext, modelAssetPath)
            if (modelBuffer != null) {
                val options = Interpreter.Options().apply {
                    numThreads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
                }
                val interp = Interpreter(modelBuffer, options)
                val inputTensor = interp.getInputTensor(0)
                val outputTensor = interp.getOutputTensor(0)
                val inputShape = inputTensor.shape()
                val outputShape = outputTensor.shape()

                detectedType = inputTensor.dataType()
                if (inputShape.size >= 2 && inputShape[1] > 0) {
                    detectedSeqLen = inputShape[1]
                }
                if (outputShape.isNotEmpty() && outputShape.last() > 0) {
                    loadedDim = outputShape.last()
                }
                loadedInterpreter = interp
            }
        } catch (t: Throwable) {
            Log.w(TAG, "LiteRT model '$modelAssetPath' unavailable; using fallback embedder.", t)
            loadedInterpreter?.close()
            loadedInterpreter = null
        }

        interpreter = loadedInterpreter
        inputDataType = detectedType
        maxSequenceLength = detectedSeqLen
        dimension = loadedDim
        isLiteRtModelLoaded = loadedInterpreter != null
    }

    override suspend fun embed(text: String): FloatArray {
        val interp = interpreter ?: return fallback.embed(text)
        return withContext(Dispatchers.Default) {
            inferenceMutex.withLock {
                runLiteRtInference(interp, text)
            }
        }
    }

    private fun runLiteRtInference(interp: Interpreter, text: String): FloatArray {
        val output = Array(1) { FloatArray(dimension) }
        when (inputDataType) {
            DataType.STRING -> {
                val input = arrayOf(text)
                interp.run(input, output)
            }
            DataType.INT32 -> {
                val tokenIds = tokenizeToFixedIds(text, maxSequenceLength)
                val input = Array(1) { tokenIds }
                interp.run(input, output)
            }
            else -> return fallback.embedSync(text)
        }
        return VectorMath.l2Normalize(output[0])
    }

    private fun tokenizeToFixedIds(text: String, seqLen: Int): IntArray {
        val ids = IntArray(seqLen)
        val tokens = text.lowercase(Locale.ROOT)
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
        val count = minOf(tokens.size, seqLen)
        for (i in 0 until count) {
            // Stable positive token ID hash in [1, 30000]
            ids[i] = ((tokens[i].hashCode() and 0x7FFFFFFF) % 30_000) + 1
        }
        return ids
    }

    override fun close() {
        interpreter?.close()
    }

    private fun loadMappedModel(context: Context, assetPath: String): MappedByteBuffer? {
        return try {
            context.assets.openFd(assetPath).use { afd ->
                FileInputStream(afd.fileDescriptor).use { fis ->
                    fis.channel.map(
                        FileChannel.MapMode.READ_ONLY,
                        afd.startOffset,
                        afd.declaredLength
                    )
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val TAG = "LiteRtEmbeddingEngine"
        const val DEFAULT_MODEL_ASSET = "embedding_model.tflite"
        private const val DEFAULT_SEQ_LEN = 128
    }
}
