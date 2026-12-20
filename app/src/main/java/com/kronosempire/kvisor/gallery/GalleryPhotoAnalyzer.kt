package com.kronosempire.kvisor.gallery

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

data class PhotoAnalysisResult(
    val duplicateGroups: List<Set<String>>,
    val similarGroups: List<Set<String>>
)

/**
 * On-demand local photo analysis. Exact duplicates use SHA-256; visually
 * similar images use a 64-bit difference hash over a small decoded preview.
 */
object GalleryPhotoAnalyzer {
    private data class Fingerprint(
        val uri: String,
        val sha256: String,
        val hash: Long,
        val width: Int,
        val height: Int
    )

    suspend fun analyze(
        context: Context,
        uris: List<Uri>,
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): PhotoAnalysisResult {
        val resolver = context.applicationContext.contentResolver
        val fingerprints = mutableListOf<Fingerprint>()
        val digestGroups = linkedMapOf<String, MutableSet<String>>()

        uris.forEachIndexed { index, uri ->
            currentCoroutineContext().ensureActive()
            runCatching {
                val digest = resolver.openInputStream(uri)?.use { input ->
                    val md = MessageDigest.getInstance("SHA-256")
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        md.update(buffer, 0, count)
                    }
                    md.digest().joinToString("") { "%02x".format(it) }
                } ?: return@runCatching

                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching

                val sample = calculateSampleSize(bounds.outWidth, bounds.outHeight)
                val options = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
                val bitmap = resolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, options)
                } ?: return@runCatching
                val hash = bitmap.useDifferenceHash()
                fingerprints += Fingerprint(uri.toString(), digest, hash, bounds.outWidth, bounds.outHeight)
                digestGroups.getOrPut(digest) { linkedSetOf() }.add(uri.toString())
            }
            onProgress(index + 1, uris.size)
        }

        val duplicates = digestGroups.values.filter { it.size > 1 }
        val candidates = fingerprints.filter { photo ->
            digestGroups[photo.sha256]?.size == 1
        }
        val parent = IntArray(candidates.size) { it }
        fun root(value: Int): Int {
            var current = value
            while (parent[current] != current) {
                parent[current] = parent[parent[current]]
                current = parent[current]
            }
            return current
        }
        fun union(a: Int, b: Int) {
            val ra = root(a)
            val rb = root(b)
            if (ra != rb) parent[rb] = ra
        }

        // Eight 8-bit bands keep candidate comparisons bounded in normal libraries.
        // With a Hamming threshold of six, at least two bands must remain identical.
        val buckets = HashMap<Long, MutableList<Int>>()
        val checkedPairs = HashSet<Long>()
        for (i in candidates.indices) {
            currentCoroutineContext().ensureActive()
            val first = candidates[i]
            val possibleMatches = HashSet<Int>()
            for (band in 0 until 8) {
                val value = (first.hash ushr (band * 8) and 0xffL)
                val key = (band.toLong() shl 8) or value
                buckets[key]?.let(possibleMatches::addAll)
            }
            for (j in possibleMatches) {
                currentCoroutineContext().ensureActive()
                val pairKey = (min(i, j).toLong() shl 32) or max(i, j).toLong()
                if (!checkedPairs.add(pairKey)) continue
                val second = candidates[j]
                if (similarDimensions(first, second) &&
                    java.lang.Long.bitCount(first.hash xor second.hash) <= 6
                ) {
                    union(i, j)
                }
            }
            for (band in 0 until 8) {
                val value = (first.hash ushr (band * 8) and 0xffL)
                val key = (band.toLong() shl 8) or value
                buckets.getOrPut(key) { mutableListOf() }.add(i)
            }
        }
        val similar = candidates.indices.groupBy(::root).values
            .filter { it.size > 1 }
            .map { group -> group.map { candidates[it].uri }.toSet() }

        return PhotoAnalysisResult(duplicates, similar)
    }

    private fun calculateSampleSize(width: Int, height: Int): Int {
        var sample = 1
        while (max(width / sample, height / sample) > 1024) sample *= 2
        return sample
    }

    private fun similarDimensions(a: Fingerprint, b: Fingerprint): Boolean {
        val ratioA = a.width.toDouble() / a.height
        val ratioB = b.width.toDouble() / b.height
        if (abs(ratioA - ratioB) > 0.035) return false
        val smallerArea = min(a.width.toLong() * a.height, b.width.toLong() * b.height)
        val largerArea = max(a.width.toLong() * a.height, b.width.toLong() * b.height)
        return smallerArea.toDouble() / largerArea.toDouble() >= 0.45
    }

    private fun Bitmap.useDifferenceHash(): Long {
        val scaled = Bitmap.createScaledBitmap(this, 9, 8, true)
        val pixels = IntArray(72)
        scaled.getPixels(pixels, 0, 9, 0, 0, 9, 8)
        if (scaled !== this) scaled.recycle()
        recycle()
        var result = 0L
        var bit = 0
        for (y in 0 until 8) {
            for (x in 0 until 8) {
                val left = pixels[y * 9 + x]
                val right = pixels[y * 9 + x + 1]
                val leftGray = ((left shr 16 and 0xff) * 299 + (left shr 8 and 0xff) * 587 + (left and 0xff) * 114) / 1000
                val rightGray = ((right shr 16 and 0xff) * 299 + (right shr 8 and 0xff) * 587 + (right and 0xff) * 114) / 1000
                if (leftGray > rightGray) result = result or (1L shl bit)
                bit++
            }
        }
        return result
    }
}
