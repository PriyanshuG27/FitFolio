package com.fitfolio.core.scoring

import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.OutfitCandidate

/**
 * Greedy MMR feed diversity reranker matching `phase0_smoke_test/scorer.py`
 * (`select_diverse_top_k`) 1:1 while avoiding list-removal shifts and string hashing in the inner loop.
 */
object DiversityReranker {
    private val COLOR_COUNT = ColorBucket.entries.size

    fun selectDiverseTopK(
        ranked: List<OutfitCandidate>,
        topK: Int = 15,
        topRepeatPenalty: Double = 4.5,
        pairRepeatPenalty: Double = 3.0,
    ): List<OutfitCandidate> {
        if (topK <= 0 || ranked.isEmpty()) return emptyList()
        val n = ranked.size
        val targetCount = minOf(topK, n)
        if (n == 1) return listOf(ranked[0])

        // Map top IDs to dense integer indices once so inner MMR iterations are allocation-free.
        val topIdMap = HashMap<String, Int>(minOf(n, 64) * 2)
        val topDenseIds = IntArray(n)
        val pairColorKeys = IntArray(n)
        var distinctTops = 0

        for (i in 0 until n) {
            val outfit = ranked[i]
            val anchorGarment = outfit.onePiece ?: outfit.top ?: outfit.footwear
            val topId = anchorGarment.id
            val existingDense = topIdMap[topId]
            val dense = if (existingDense != null) {
                existingDense
            } else {
                val assigned = distinctTops++
                topIdMap[topId] = assigned
                assigned
            }
            topDenseIds[i] = dense
            val secondaryGarment = outfit.bottom ?: outfit.footwear
            pairColorKeys[i] = anchorGarment.primaryColor.ordinal * COLOR_COUNT +
                secondaryGarment.primaryColor.ordinal
        }

        val used = BooleanArray(n)
        val topCounts = IntArray(distinctTops)
        val pairCounts = IntArray(COLOR_COUNT * COLOR_COUNT)
        val selected = ArrayList<OutfitCandidate>(targetCount)

        while (selected.size < targetCount) {
            var bestIdx = -1
            var bestEff = Double.NEGATIVE_INFINITY

            for (i in 0 until n) {
                if (used[i]) continue
                val outfit = ranked[i]
                val tDense = topDenseIds[i]
                val pKey = pairColorKeys[i]
                val eff = outfit.score -
                    topRepeatPenalty * topCounts[tDense] -
                    pairRepeatPenalty * pairCounts[pKey]
                if (eff > bestEff) {
                    bestEff = eff
                    bestIdx = i
                }
            }

            if (bestIdx < 0) break
            used[bestIdx] = true
            selected.add(ranked[bestIdx])
            topCounts[topDenseIds[bestIdx]]++
            pairCounts[pairColorKeys[bestIdx]]++
        }

        return selected
    }
}
