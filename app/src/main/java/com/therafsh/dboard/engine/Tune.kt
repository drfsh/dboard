package com.therafsh.dboard.engine

/**
 * The few numbers of the Persian engine that were tuned on the benchmark (tools/lexicon/bench). They are variables only so the
 * benchmark can sweep them (`--es tune "reach1=1.3,dm=0"`); the app never changes them.
 */
object Tune {
    /** a derived form wins over a correction unless the correction's evidence is this much higher */
    @JvmField var derivedMargin = 1.5f
    /** the weighted edit cost up to which a Persian word of up to seven letters is corrected on its own; longer words use [reach2] */
    @JvmField var reach1 = 1.3f
    @JvmField var reach2 = 2.05f

    // Persian edit costs (English keeps the measured ones): a slip to the key beside / above or below / diagonally across,
    // a letter that sounds alike, any other letter, a letter left out / typed twice, two letters swapped
    @JvmField var adjH = 0.6f
    @JvmField var adjV = 0.6f
    @JvmField var adjD = 0.75f
    @JvmField var homo = 1.2f
    @JvmField var far = 1.2f
    @JvmField var ins = 0.85f
    @JvmField var del = 1f
    @JvmField var swap = 0.6f
    /** the weights of the three-word and the two-word context against the word on its own (the rest), and the most a context may add (ln) */
    @JvmField var l3 = 0.5f
    @JvmField var l2 = 0.35f
    @JvmField var maxBoost = 8f
    /** a pair of words you typed before: what it adds at first, the most it adds (ln) */
    @JvmField var mine = 1.5f
    @JvmField var mineMax = 4f
    /** how much of the context's boost a spelling correction takes (completions take all of it) */
    @JvmField var cb = 0.4f
    /** 1: a Persian word that is not a word but begins a common one is still corrected on a space (its last letters were left out) */
    @JvmField var prefixOk = 0f
    /** a candidate's score: its frequency less [dw] per unit of edit cost, plus [fb] when it starts with the same letter */
    @JvmField var dw = 4f
    @JvmField var fb = 0.5f

    // Choosing between neighbouring letter keys (TouchModel), in key widths / row heights: how widely a finger scatters before
    // yours is known, the part around a key's middle that is always that key, how far off a key may still be chosen, how much
    // the likelihood of the letters counts, and by how much (ln) a neighbour has to win
    @JvmField var touchX = 0.24f
    @JvmField var touchY = 0.2f
    @JvmField var coreX = 0.25f
    @JvmField var coreY = 0.27f
    @JvmField var reachX = 0.8f
    @JvmField var reachY = 0.78f
    @JvmField var letters = 1f
    @JvmField var stay = 1f

    fun parse(spec: String) {
        for (kv in spec.split(',')) {
            val p = kv.split('=')
            val v = p.getOrNull(1)?.toFloatOrNull() ?: continue
            when (p[0]) {
                "dm" -> derivedMargin = v
                "reach1" -> reach1 = v
                "reach2" -> reach2 = v
                "adjH" -> adjH = v
                "adjV" -> adjV = v
                "adjD" -> adjD = v
                "homo" -> homo = v
                "far" -> far = v
                "ins" -> ins = v
                "del" -> del = v
                "swap" -> swap = v
                "cb" -> cb = v
                "prefixOk" -> prefixOk = v
                "l3" -> l3 = v
                "l2" -> l2 = v
                "maxBoost" -> maxBoost = v
                "dw" -> dw = v
                "fb" -> fb = v
                "touchX" -> touchX = v
                "touchY" -> touchY = v
                "coreX" -> coreX = v
                "coreY" -> coreY = v
                "reachX" -> reachX = v
                "reachY" -> reachY = v
                "letters" -> letters = v
                "stay" -> stay = v
            }
        }
    }
}
