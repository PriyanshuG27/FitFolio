package com.fitfolio.core.ml.segmentation

import com.fitfolio.core.ml.color.CielabColorExtractor
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * Projects `sayeed99/segformer-b3-fashion` (`47` Fashionpedia labels `[1, 47, 128, 128]`)
 * into either FitFolio's `18`-class ATR logit canvas ([project47LogitsToCanonical18]) or
 * a `19`-class layer-separated canvas ([project47LogitsToCanonical19WithLayer]) where outer
 * layers (`cardigan`, `jacket`, `vest`, `coat`, `cape`, plus open-overshirt `shirt` panels
 * flanking an inner tee) stay distinct from underlying tops while keeping sleeves, hoods,
 * collars, and lapels attached to the full garment.
 */
internal object SegformerB3Mapper {
    const val B3_NUM_LABELS = 47

    fun isB3OutputLength(length: Int): Boolean {
        val spatial = SegformerPostProcessor.LOGIT_SIZE * SegformerPostProcessor.LOGIT_SIZE
        return length == B3_NUM_LABELS * spatial
    }

    fun project47LogitsToCanonical18(logits47: FloatArray): FloatArray =
        project47LogitsInternal(logits47, separateLayer = false, guideRgb128 = null)

    fun project47LogitsToCanonical19WithLayer(
        logits47: FloatArray,
        guideRgb128: IntArray? = null,
    ): FloatArray =
        project47LogitsInternal(logits47, separateLayer = true, guideRgb128 = guideRgb128)

    private fun project47LogitsInternal(
        logits47: FloatArray,
        separateLayer: Boolean,
        guideRgb128: IntArray?,
    ): FloatArray {
        val spatial = SegformerPostProcessor.LOGIT_SIZE * SegformerPostProcessor.LOGIT_SIZE
        require(logits47.size >= B3_NUM_LABELS * spatial) {
            "Expected ${B3_NUM_LABELS * spatial} SegFormer-B3 logits, got ${logits47.size}"
        }

        val probs47 = FloatArray(B3_NUM_LABELS * spatial)
        val topDirect = FloatArray(spatial)
        val layerDirect = FloatArray(spatial)
        val dressDirect = FloatArray(spatial)
        val bottomDirect = FloatArray(spatial)
        var strongLayerCoreCount = 0
        var strongInnerTeeCount = 0

        for (pos in 0 until spatial) {
            var maxLogit = logits47[pos]
            var argmaxClass = 0
            for (c in 1 until B3_NUM_LABELS) {
                val v = logits47[c * spatial + pos]
                if (v > maxLogit) {
                    maxLogit = v
                    argmaxClass = c
                }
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

            val topOnly = probs47[1 * spatial + pos] +
                probs47[2 * spatial + pos] +
                probs47[3 * spatial + pos]
            val layerOnly = probs47[4 * spatial + pos] +
                probs47[5 * spatial + pos] +
                probs47[6 * spatial + pos] +
                probs47[10 * spatial + pos] +
                probs47[13 * spatial + pos]
            if (separateLayer) {
                topDirect[pos] = topOnly
                layerDirect[pos] = layerOnly
                if (argmaxClass in intArrayOf(4, 5, 6, 10, 13)) strongLayerCoreCount++
                if (argmaxClass == 2 || argmaxClass == 3) strongInnerTeeCount++
            } else {
                topDirect[pos] = topOnly + layerOnly
            }
            dressDirect[pos] = probs47[11 * spatial + pos] + probs47[12 * spatial + pos]
            bottomDirect[pos] =
                probs47[7 * spatial + pos] +
                    probs47[8 * spatial + pos] +
                    probs47[9 * spatial + pos]
        }

        val side = SegformerPostProcessor.LOGIT_SIZE
        val splitOpenOvershirt = separateLayer &&
            strongLayerCoreCount >= 60 &&
            strongInnerTeeCount >= 60

        val guideLab128 = if (separateLayer && guideRgb128 != null && guideRgb128.size >= spatial) {
            Array(spatial) { pos ->
                val rgb = guideRgb128[pos]
                CielabColorExtractor.rgbToLab(
                    ((rgb ushr 16) and 0xFF).toDouble(),
                    ((rgb ushr 8) and 0xFF).toDouble(),
                    (rgb and 0xFF).toDouble(),
                )
            }
        } else {
            null
        }
        val pureLayerLab = if (guideLab128 != null) {
            estimateCoreMedianLab(layerDirect, guideLab128, minProb = 0.65f, minCount = 30)
        } else {
            null
        }
        val pureTopLab = if (guideLab128 != null) {
            estimateCoreMedianLab(topDirect, guideLab128, minProb = 0.60f, minCount = 15)
        } else {
            null
        }
        val distinctLayerTopColors = pureLayerLab != null &&
            pureTopLab != null &&
            pureLayerLab.squaredDistanceTo(pureTopLab) >= 225.0
        val strongDistinctColors = pureLayerLab != null &&
            pureTopLab != null &&
            pureLayerLab.squaredDistanceTo(pureTopLab) >= 324.0

        val layerBase = if (splitOpenOvershirt) FloatArray(spatial) else layerDirect
        val topBase = if (splitOpenOvershirt) FloatArray(spatial) else topDirect
        if (splitOpenOvershirt) {
            for (y in 0 until side) {
                val row = y * side
                for (x in 0 until side) {
                    val pos = row + x
                    var localLayer = 0f
                    var localTee = 0f
                    for (ny in max(0, y - 2)..min(side - 1, y + 2)) {
                        val nRow = ny * side
                        for (nx in max(0, x - 2)..min(side - 1, x + 2)) {
                            val idx = nRow + nx
                            localLayer += layerDirect[idx]
                            localTee += probs47[2 * spatial + idx] + probs47[3 * spatial + idx]
                        }
                    }
                    val shirtP = probs47[1 * spatial + pos]
                    val layerHintP = probs47[4 * spatial + pos] +
                        probs47[5 * spatial + pos] +
                        probs47[10 * spatial + pos]
                    // Open button-up overshirts frequently straddle B3's shirt(1) and jacket(5) classes
                    // on torso panels surrounding an inner t-shirt(2); attribute those panels to LAYER.
                    val routeShirtToLayer = localLayer >= localTee * 0.45f || layerHintP >= 0.08f
                    layerBase[pos] = layerDirect[pos] + if (routeShirtToLayer) shirtP else 0f
                    topBase[pos] = (probs47[2 * spatial + pos] + probs47[3 * spatial + pos]) +
                        if (routeShirtToLayer) 0f else shirtP
                }
            }
        }

        val outChannels = if (separateLayer) {
            SegformerPostProcessor.LAYER_NUM_LABELS
        } else {
            SegformerPostProcessor.NUM_LABELS
        }
        val probsOut = FloatArray(outChannels * spatial)
        val hasLayerCore = separateLayer && layerBase.count { it > 0.35f } >= 60

        for (y in 0 until side) {
            for (x in 0 until side) {
                val pos = y * side + x

                var structuralDetailProb = 0f
                var trimPocketProb = 0f
                if (separateLayer) {
                    // Exclude neckline(34) so inner chest cutout/neck jewelry never clings onto open outerwear.
                    for (c in 28..32) structuralDetailProb += probs47[c * spatial + pos]
                    trimPocketProb += probs47[33 * spatial + pos]
                    for (c in 35 until B3_NUM_LABELS) trimPocketProb += probs47[c * spatial + pos]
                } else {
                    for (c in 28 until B3_NUM_LABELS) structuralDetailProb += probs47[c * spatial + pos]
                }

                var localDress = 0f
                var localLayer = 0f
                var localTop = 0f
                var localBottom = 0f
                if (structuralDetailProb > 0.05f || trimPocketProb > 0.05f) {
                    for (ny in max(0, y - 2)..min(side - 1, y + 2)) {
                        val row = ny * side
                        for (nx in max(0, x - 2)..min(side - 1, x + 2)) {
                            val idx = row + nx
                            localDress += dressDirect[idx]
                            localTop += topBase[idx]
                            if (separateLayer) {
                                localLayer += layerBase[idx]
                                localBottom += bottomDirect[idx]
                            }
                        }
                    }
                }

                probsOut[0 * spatial + pos] = probs47[0 * spatial + pos]
                probsOut[SegformerPostProcessor.LABEL_HAT * spatial + pos] =
                    probs47[15 * spatial + pos] + probs47[16 * spatial + pos]
                probsOut[SegformerPostProcessor.LABEL_SUNGLASSES * spatial + pos] =
                    probs47[14 * spatial + pos]

                val attachStructToDress = localDress > (localLayer + localTop) * 1.15f && localDress > 0.25f
                var attachStructToLayer = separateLayer &&
                    !attachStructToDress &&
                    (localLayer > localTop * 0.55f || (hasLayerCore && localLayer >= 0.45f))
                if (distinctLayerTopColors && guideLab128 != null && !attachStructToDress) {
                    val pixLab = guideLab128[pos]
                    val dL = pixLab.squaredDistanceTo(pureLayerLab)
                    val dT = pixLab.squaredDistanceTo(pureTopLab)
                    if (dT * 2.25 < dL && dT <= 520.0 && dL >= 320.0) {
                        attachStructToLayer = false
                    } else if (dL * 2.25 < dT && dL <= 450.0 && dT >= 350.0 && localLayer >= 0.15f) {
                        attachStructToLayer = true
                    }
                }

                var topTotal = topBase[pos] +
                    if (!attachStructToDress && !attachStructToLayer) structuralDetailProb else 0f
                var layerTotal = if (separateLayer) {
                    layerBase[pos] + if (attachStructToLayer) structuralDetailProb else 0f
                } else {
                    0f
                }
                var dressTotal = dressDirect[pos] + if (attachStructToDress) structuralDetailProb else 0f
                var skirtExtra = 0f
                var pantsExtra = 0f

                if (separateLayer && trimPocketProb > 0f) {
                    val maxUpperOrDress = max(localLayer, max(localTop, localDress))
                    when {
                        localBottom > maxUpperOrDress * 1.05f && localBottom > 0.35f -> {
                            val skirtShare = probs47[8 * spatial + pos] + probs47[9 * spatial + pos]
                            val pantsShare = probs47[7 * spatial + pos]
                            if (skirtShare > pantsShare) skirtExtra = trimPocketProb else pantsExtra = trimPocketProb
                        }
                        localDress > (localLayer + localTop) * 1.15f && localDress > 0.25f ->
                            dressTotal += trimPocketProb
                        localLayer > localTop * 0.70f || (hasLayerCore && localLayer >= 0.65f) ->
                            layerTotal += trimPocketProb
                        else ->
                            topTotal += trimPocketProb
                    }
                }

                if (strongDistinctColors && guideLab128 != null && layerTotal > 0.05f) {
                    val pixLab = guideLab128[pos]
                    val dL = pixLab.squaredDistanceTo(pureLayerLab)
                    val dT = pixLab.squaredDistanceTo(pureTopLab)
                    // Re-attribute misplaced contrasting inner-top pixels (e.g. pink tee chest predicted
                    // as jacket, or gray hoodie crease clinging to green vest) back to TOP.
                    if (dT * 2.5 < dL && dT <= 484.0 && dL >= 400.0) {
                        topTotal += layerTotal
                        layerTotal = 0f
                    }
                }

                probsOut[SegformerPostProcessor.LABEL_UPPER_CLOTHES * spatial + pos] = topTotal
                probsOut[SegformerPostProcessor.LABEL_SKIRT * spatial + pos] =
                    probs47[8 * spatial + pos] + probs47[9 * spatial + pos] + skirtExtra
                probsOut[SegformerPostProcessor.LABEL_PANTS * spatial + pos] =
                    probs47[7 * spatial + pos] + pantsExtra
                probsOut[SegformerPostProcessor.LABEL_DRESS * spatial + pos] = dressTotal
                probsOut[SegformerPostProcessor.LABEL_BELT * spatial + pos] =
                    probs47[20 * spatial + pos]
                probsOut[SegformerPostProcessor.LABEL_LEFT_SHOE * spatial + pos] =
                    probs47[24 * spatial + pos]
                if (separateLayer) {
                    probsOut[SegformerPostProcessor.LABEL_LAYER * spatial + pos] = layerTotal
                }

                // Strip bags, scarves/ties, gloves, watches, socks, leg warmers, tights, umbrella
                probsOut[SegformerPostProcessor.LABEL_BAG * spatial + pos] =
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

        val outLogits = FloatArray(outChannels * spatial)
        for (i in outLogits.indices) {
            outLogits[i] = ln(max(probsOut[i], 1e-6f))
        }
        return outLogits
    }

    private fun estimateCoreMedianLab(
        probField: FloatArray,
        guideLab128: Array<CielabColorExtractor.LabColor>,
        minProb: Float,
        minCount: Int,
    ): CielabColorExtractor.LabColor? {
        val ls = ArrayList<Double>(256)
        val as_ = ArrayList<Double>(256)
        val bs = ArrayList<Double>(256)
        for (i in probField.indices) {
            if (probField[i] >= minProb) {
                val c = guideLab128[i]
                ls.add(c.l)
                as_.add(c.a)
                bs.add(c.b)
            }
        }
        if (ls.size < minCount) return null
        ls.sort()
        as_.sort()
        bs.sort()
        val mid = ls.size / 2
        return CielabColorExtractor.LabColor(ls[mid], as_[mid], bs[mid])
    }
}
