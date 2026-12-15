package com.aasif.offlinesemdocsearch.data.local

import androidx.room.TypeConverter
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Room [TypeConverter] for storing dense [FloatArray] embeddings as compact little-endian [ByteArray]s.
 */
class EmbeddingConverters {

    @TypeConverter
    fun fromFloatArray(values: FloatArray?): ByteArray? {
        if (values == null) return null
        val buffer = ByteBuffer.allocate(values.size * Float.SIZE_BYTES)
            .order(ByteOrder.LITTLE_ENDIAN)
        for (value in values) {
            buffer.putFloat(value)
        }
        return buffer.array()
    }

    @TypeConverter
    fun toFloatArray(bytes: ByteArray?): FloatArray? {
        if (bytes == null) return null
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val count = bytes.size / Float.SIZE_BYTES
        val result = FloatArray(count)
        for (i in 0 until count) {
            result[i] = buffer.getFloat()
        }
        return result
    }
}
