package com.example.engine.market

import com.example.engine.l2Normalize
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Compact symmetric INT8 quantizer for 384-dimensional semantic embeddings stored in Room BLOBs.
 *
 * Format: [4-byte little-endian IEEE-754 float32 scale] + [N signed int8 components].
 * A 384-dim vector takes only 388 bytes (~85% smaller than text CSV / ~75% smaller than raw float32)
 * while preserving > 0.998 cosine similarity for historical re-classification and clustering.
 */
object EmbeddingQuantizer {

    private const val HEADER_BYTES = 4

    fun quantizeToInt8(vector: FloatArray): ByteArray {
        if (vector.isEmpty()) return ByteArray(0)
        var maxAbs = 0f
        for (v in vector) {
            val a = abs(v)
            if (a > maxAbs) maxAbs = a
        }
        val scale = if (maxAbs > 1e-8f) maxAbs / 127f else 1f
        val invScale = if (scale > 0f) 1f / scale else 0f

        val buffer = ByteBuffer.allocate(HEADER_BYTES + vector.size).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putFloat(scale)
        for (v in vector) {
            val q = (v * invScale).roundToInt().coerceIn(-127, 127)
            buffer.put(q.toByte())
        }
        return buffer.array()
    }

    fun dequantizeFromInt8(blob: ByteArray): FloatArray {
        if (blob.size <= HEADER_BYTES) return FloatArray(0)
        val buffer = ByteBuffer.wrap(blob).order(ByteOrder.LITTLE_ENDIAN)
        val scale = buffer.float
        val dim = blob.size - HEADER_BYTES
        val out = FloatArray(dim)
        for (i in 0 until dim) {
            out[i] = buffer.get().toInt() * scale
        }
        return l2Normalize(out)
    }

    fun isValidBlob(blob: ByteArray?): Boolean = blob != null && blob.size > HEADER_BYTES
}
