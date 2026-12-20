package com.example.engine

import android.graphics.Bitmap
import kotlin.math.roundToInt

/**
 * Local 64-bit Perceptual Hashing (dHash) for detecting exact and near-duplicate
 * images and memes strictly in memory without saving screenshots or media to disk.
 */
object PerceptualHasher {

    const val DEFAULT_NEAR_DUPLICATE_HAMMING_THRESHOLD = 10

    /**
     * Computes a 64-bit Difference Hash (dHash) from an Android Bitmap.
     * Uses a 9x8 grayscale downsample to compare adjacent horizontal luminance gradients.
     */
    fun computeDHash(bitmap: Bitmap): Long {
        val scaled = Bitmap.createScaledBitmap(bitmap, 9, 8, true)
        return try {
            val luma = IntArray(9 * 8)
            val pixels = IntArray(9 * 8)
            scaled.getPixels(pixels, 0, 9, 0, 0, 9, 8)
            for (i in pixels.indices) {
                val c = pixels[i]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                luma[i] = (0.299 * r + 0.587 * g + 0.114 * b).roundToInt()
            }
            computeDHashFromGrayscale9x8(luma)
        } finally {
            if (scaled !== bitmap && !scaled.isRecycled) {
                scaled.recycle()
            }
        }
    }

    /**
     * Pure-Kotlin 64-bit dHash over a 9x8 (72-element) grayscale luminance array.
     * Enables deterministic JVM unit testing without native image dependencies.
     */
    fun computeDHashFromGrayscale9x8(grayscale9x8: IntArray): Long {
        require(grayscale9x8.size == 72) { "Expected 9x8 = 72 luminance values" }
        var hash = 0L
        var bitIndex = 0
        for (y in 0 until 8) {
            val rowOffset = y * 9
            for (x in 0 until 8) {
                val left = grayscale9x8[rowOffset + x]
                val right = grayscale9x8[rowOffset + x + 1]
                if (left > right) {
                    hash = hash or (1L shl bitIndex)
                }
                bitIndex++
            }
        }
        return hash
    }

    /**
     * Computes Hamming distance (0..64) between two 64-bit perceptual hashes.
     */
    fun hammingDistance(hashA: Long, hashB: Long): Int {
        return java.lang.Long.bitCount(hashA xor hashB)
    }

    /**
     * Returns normalized visual similarity in [0f, 1f].
     */
    fun similarity(hashA: Long, hashB: Long): Float {
        val dist = hammingDistance(hashA, hashB)
        return (64 - dist) / 64f
    }

    /**
     * Checks whether two perceptual hashes represent duplicate or near-duplicate visuals.
     */
    fun isNearDuplicate(
        hashA: Long,
        hashB: Long,
        maxHammingDistance: Int = DEFAULT_NEAR_DUPLICATE_HAMMING_THRESHOLD
    ): Boolean {
        return hammingDistance(hashA, hashB) <= maxHammingDistance
    }
}
