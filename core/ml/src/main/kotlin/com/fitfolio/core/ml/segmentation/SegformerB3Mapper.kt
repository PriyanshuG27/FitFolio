package com.fitfolio.core.ml.segmentation

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * Projects `sayeed99/segformer-b3-fashion` (`47` Fashionpedia labels `[1, 47, 128, 128]`)
 * into FitFolio's `18`-class ATR logit canvas so [SegformerPostProcessor]'s JBU upsampling,
 * 8-connected island coherence, belt bridging, and single-garment face stripping work uniformly.
 *
 * Sub-part labels (`28=hood`, `29=collar`, `30=lapel`, `31=epaulette`, `32=sleeve`, `33=pocket`,
 * `34=neckline`, `35..46=trim/closures`) are attributed via a 5x5 neighborhood check to either
 * `LABEL_DRESS` or `LABEL_UPPER_CLOTHES` so dresses with long sleeves stay whole.
 */
internal object SegformerB3Mapper {
    const val B3_NUM_LABELS = 47

    fun isB3OutputLength(length: Int): Boolean {
        val spatial = SegformerPostProcessor.LOGIT_SIZE * SegformerPostProcessor.LOGIT_SIZE
        return length == B3_NUM_LABELS * spatial
    }

    fun project47LogitsToCanonical18(logits47: FloatArray): FloatArray {
        val spatial = SegformerPostProcessor.LOGIT_SIZE * SegformerPostProcessor.LOGIT_SIZE
        require(logits47.size >= B3_NUM_LABELS * spatial) {
            "Expected ${B3_NUM_LABELS * spatial} SegFormer-B3 logits, got ${logits47.size}"
        }

        // Convert raw B3 logits per pixel to normalized softmax probabilities.
        val probs47 = FloatArray(B3_NUM_LABELS * spatial)
        val upperDirect = FloatArray(spatial)
        val dressDirect = FloatArray(spatial)

        for (pos in 0 until spatial) {
            var maxLogit = logits47[pos]
            for (c in 1 until B3_NUM_LABELS) {
                val v = logits47[c * spatial + pos]
                if (v > maxLogit) maxLogit = v
            }
            var sumExp = 0f
            for (c in 0 until B3_NUM_LABELS) {
                val e = exp((logits47[c * spatial + pos] - maxLogit).coerceIn(-30f, 0f))
                probs47[c * spatial + pos] = e
                sumExp += e
            }
            val inv = if (sumExp > 1e-6f) 1f / sumExp else 1f
            for (c in 0 until B3_NUM_LABELS) {
                probs47[c * spatial + pos] *= inv
            }

            // Garment cores: shirts/tops/sweaters/layers vs dresses/jumpsuits
            upperDirect[pos] =
                probs47[1 * spatial + pos] +
                    probs47[2 * spatial + pos] +
                    probs47[3 * spatial + pos] +
                    probs47[4 * spatial + pos] +
                    probs47[5 * spatial + pos] +
                    probs47[6 * spatial + pos] +
                    probs47[10 * spatial + pos] +
                    probs47[13 * spatial + pos]
            dressDirect[pos] =
                probs47[11 * spatial + pos] +
                    probs47[12 * spatial + pos]
        }

        val probs18 = FloatArray(SegformerPostProcessor.NUM_LABELS * spatial)
        val side = SegformerPostProcessor.LOGIT_SIZE

        for (y in 0 until side) {
            for (x in 0 until side) {
                val pos = y * side + x

                var detailProb = 0f
                for (c in 28 until B3_NUM_LABELS) {
                    detailProb += probs47[c * spatial + pos]
                }

                // Route sleeves/collars/trims to DRESS when local context is predominantly dress/jumpsuit.
                var attachToDress = false
                if (detailProb > 0.05f) {
                    var localDress = 0f
                    var localUpper = 0f
                    for (ny in max(0, y - 2)..min(side - 1, y + 2)) {
                        val row = ny * side
                        for (nx in max(0, x - 2)..min(side - 1, x + 2)) {
                            val idx = row + nx
                            localDress += dressDirect[idx]
                            localUpper += upperDirect[idx]
                        }
                    }
                    attachToDress = localDress > localUpper * 1.15f && localDress > 0.25f
                }

                // Background + non-core Fashionpedia classes
                probs18[0 * spatial + pos] = probs47[0 * spatial + pos]
                probs18[SegformerPostProcessor.LABEL_HAT * spatial + pos] =
                    probs47[15 * spatial + pos] + probs47[16 * spatial + pos]
                probs18[SegformerPostProcessor.LABEL_SUNGLASSES * spatial + pos] =
                    probs47[14 * spatial + pos]

                val upperTotal = upperDirect[pos] + if (attachToDress) 0f else detailProb
                val dressTotal = dressDirect[pos] + if (attachToDress) detailProb else 0f

                probs18[SegformerPostProcessor.LABEL_UPPER_CLOTHES * spatial + pos] = upperTotal
                probs18[SegformerPostProcessor.LABEL_SKIRT * spatial + pos] =
                    probs47[8 * spatial + pos] + probs47[9 * spatial + pos]
                probs18[SegformerPostProcessor.LABEL_PANTS * spatial + pos] =
                    probs47[7 * spatial + pos]
                probs18[SegformerPostProcessor.LABEL_DRESS * spatial + pos] = dressTotal
                probs18[SegformerPostProcessor.LABEL_BELT * spatial + pos] =
                    probs47[20 * spatial + pos]
                probs18[SegformerPostProcessor.LABEL_LEFT_SHOE * spatial + pos] =
                    probs47[24 * spatial + pos]

                // Strip bags, scarves/ties, gloves, watches, socks, leg warmers, tights, umbrella
                probs18[SegformerPostProcessor.LABEL_BAG * spatial + pos] =
                    probs47[17 * spatial + pos] +
                        probs47[18 * spatial + pos] +
                        probs47[19 * spatial + pos] +
                        probs47[21 * spatial + pos] +
                        probs47[22 * spatial + pos] +
                        probs47[23 * spatial + pos] +
                        probs47[25 * spatial + pos] +
                        probs47[26 * spatial + pos] +
                        probs47[27 * spatial + pos]
            }
        }

        // Convert merged probabilities back to well-scaled log-probabilities for SegformerPostProcessor.
        val outLogits18 = FloatArray(SegformerPostProcessor.NUM_LABELS * spatial)
        for (i in outLogits18.indices) {
            outLogits18[i] = ln(max(probs18[i], 1e-6f))
        }
        return outLogits18
    }
}
