package com.therafsh.dboard.engine

import android.content.Context
import java.io.BufferedInputStream
import java.io.DataInputStream
import kotlin.math.exp

/**
 * Which word follows which one or two words (Persian). Built from subtitle text by tools/lexicon/build_fa.py and read from
 * assets/ngrams_fa.bin; word ids are the line numbers of words_fa.txt, id [start] stands for "a sentence begins here".
 * For every context only its most likely followers are kept, as ln-count in eighths (q = 1 + 8 ln count).
 */
class Ngram private constructor(
    /** number of words; the sentence start has this id */
    val start: Int,
    private val biRow: IntArray,
    private val biTotal: IntArray,
    private val biFrom: IntArray,
    private val biWord: ShortArray,
    private val biQ: ByteArray,
    private val triKey: IntArray,
    private val triTotal: IntArray,
    private val triFrom: IntArray,
    private val triWord: ShortArray,
    private val triQ: ByteArray,
) {
    /** What is known about the words that follow a context: a view on the tables, the word ids sorted. */
    class Followers(
        private val words: ShortArray,
        private val qs: ByteArray,
        private val from: Int,
        private val to: Int,
        val total: Int,
    ) {
        val size get() = to - from
        fun idAt(i: Int) = words[from + i].toInt() and 0xFFFF
        fun probAt(i: Int) = EXP[qs[from + i].toInt() and 0xFF] / total

        /** the probability of [id] after the context, 0 when it is not among the kept followers */
        fun probOf(id: Int): Float {
            var lo = from
            var hi = to - 1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                val w = words[mid].toInt() and 0xFFFF
                if (w < id) lo = mid + 1 else if (w > id) hi = mid - 1 else return EXP[qs[mid].toInt() and 0xFF] / total
            }
            return 0f
        }
    }

    fun bigram(a: Int): Followers? {
        if (a < 0 || a >= biRow.size) return null
        val row = biRow[a]
        if (row < 0) return null
        return Followers(biWord, biQ, biFrom[row], biFrom[row + 1], biTotal[row])
    }

    fun trigram(a: Int, b: Int): Followers? {
        if (a < 0 || b < 0 || a > start || b > start) return null
        val row = java.util.Arrays.binarySearch(triKey, a * 65536 + b)
        if (row < 0) return null
        return Followers(triWord, triQ, triFrom[row], triFrom[row + 1], triTotal[row])
    }

    companion object {
        /** the count a quantised follower stands for: q = 1 + 8 ln count */
        private val EXP = FloatArray(256) { exp((it - 1) / 8.0).toFloat() }

        fun load(context: Context, name: String, words: Int): Ngram? {
            return try {
                DataInputStream(BufferedInputStream(context.assets.open(name), 1 shl 16)).use { d ->
                    val magic = ByteArray(4)
                    d.readFully(magic)
                    if (String(magic) != "NG01") return null
                    val v = d.readInt()
                    if (v != words) return null          // built for another word list
                    val nBi = d.readInt()
                    val nTri = d.readInt()
                    val biRow = IntArray(v + 1) { -1 }
                    val biTotal = IntArray(nBi)
                    val biFrom = IntArray(nBi + 1)
                    val biWord = ArrayList<Short>(140_000)
                    val biQ = ArrayList<Byte>(140_000)
                    for (r in 0 until nBi) {
                        val a = d.readUnsignedShort()
                        biRow[a] = r
                        biTotal[r] = d.readInt()
                        val k = d.readUnsignedByte()
                        biFrom[r] = biWord.size
                        for (i in 0 until k) { biWord += d.readShort(); biQ += d.readByte() }
                    }
                    biFrom[nBi] = biWord.size
                    val triKey = IntArray(nTri)
                    val triTotal = IntArray(nTri)
                    val triFrom = IntArray(nTri + 1)
                    val triWord = ArrayList<Short>(300_000)
                    val triQ = ArrayList<Byte>(300_000)
                    for (r in 0 until nTri) {
                        val a = d.readUnsignedShort()
                        val b = d.readUnsignedShort()
                        triKey[r] = a * 65536 + b
                        triTotal[r] = d.readInt()
                        val k = d.readUnsignedByte()
                        triFrom[r] = triWord.size
                        for (i in 0 until k) { triWord += d.readShort(); triQ += d.readByte() }
                    }
                    triFrom[nTri] = triWord.size
                    Ngram(v, biRow, biTotal, biFrom, biWord.toShortArray(), biQ.toByteArray(), triKey, triTotal, triFrom, triWord.toShortArray(), triQ.toByteArray())
                }
            } catch (e: Exception) {
                android.util.Log.w("dboard", "no n-gram table $name", e)
                null
            }
        }
    }
}
