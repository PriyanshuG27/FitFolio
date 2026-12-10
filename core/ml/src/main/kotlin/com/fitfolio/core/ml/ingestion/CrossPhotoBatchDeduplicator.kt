package com.fitfolio.core.ml.ingestion

import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.model.CareTagInfo
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.CrossPhotoCluster
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentEmbedding
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.NearDuplicateMatch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single garment sighting produced by batch photo/share-sheet ingestion before cross-photo clustering.
 */
data class BatchGarmentObservation(
    val sourceUri: String,
    val ingestion: IngestionResult,
    val careTagInfo: CareTagInfo? = null,
) {
    init {
        require(sourceUri.isNotBlank()) { "BatchGarmentObservation sourceUri must not be blank" }
    }
}

/**
 * Clusters repeated sightings of the same garment across multi-photo batch or share-sheet imports
 * using `Marqo-FashionSigLIP` cosine similarity (`> 0.85f` via [Float16Codec]) combined with
 * compatible [GarmentSlot] and [ColorBucket] invariants, and flags owned closet twins (`> 0.85f`).
 */
@Singleton
class CrossPhotoBatchDeduplicator @Inject constructor() {

    fun clusterObservations(
        observations: List<BatchGarmentObservation>,
        ownedGarments: List<Garment> = emptyList(),
        ownedEmbeddings: List<GarmentEmbedding> = emptyList(),
        similarityThreshold: Float = DEFAULT_COSINE_THRESHOLD,
    ): List<CrossPhotoCluster> = Companion.clusterObservations(
        observations = observations,
        ownedGarments = ownedGarments,
        ownedEmbeddings = ownedEmbeddings,
        similarityThreshold = similarityThreshold,
    )

    fun clusterIngestionResults(
        results: List<IngestionResult>,
        ownedGarments: List<Garment> = emptyList(),
        ownedEmbeddings: List<GarmentEmbedding> = emptyList(),
        similarityThreshold: Float = DEFAULT_COSINE_THRESHOLD,
    ): List<CrossPhotoCluster> = Companion.clusterIngestionResults(
        results = results,
        ownedGarments = ownedGarments,
        ownedEmbeddings = ownedEmbeddings,
        similarityThreshold = similarityThreshold,
    )

    companion object {
        const val DEFAULT_COSINE_THRESHOLD: Float = NearDuplicateMatch.DEFAULT_NEAR_DUPLICATE_THRESHOLD

        private val LIGHTING_ADJACENT_COLOR_PAIRS: Set<Pair<ColorBucket, ColorBucket>> = setOf(
            ColorBucket.WHITE to ColorBucket.OFF_WHITE_CREAM,
            ColorBucket.OFF_WHITE_CREAM to ColorBucket.BEIGE_KHAKI,
            ColorBucket.BLACK to ColorBucket.CHARCOAL,
            ColorBucket.CHARCOAL to ColorBucket.NAVY,
            ColorBucket.CHARCOAL to ColorBucket.LIGHT_GRAY,
            ColorBucket.NAVY to ColorBucket.DARK_DENIM,
            ColorBucket.BEIGE_KHAKI to ColorBucket.BROWN_TAN,
            ColorBucket.OLIVE to ColorBucket.FOREST_GREEN,
        )

        private data class DecodedObservation(
            val index: Int,
            val obs: BatchGarmentObservation,
            val normalizedEmbedding: FloatArray?,
        )

        private class MutableCluster(first: DecodedObservation) {
            val members = ArrayList<DecodedObservation>(4).apply { add(first) }
        }

        private data class OwnedTarget(
            val garmentId: String,
            val slot: GarmentSlot?,
            val normalizedEmbedding: FloatArray,
        )

        fun clusterIngestionResults(
            results: List<IngestionResult>,
            ownedGarments: List<Garment> = emptyList(),
            ownedEmbeddings: List<GarmentEmbedding> = emptyList(),
            similarityThreshold: Float = DEFAULT_COSINE_THRESHOLD,
        ): List<CrossPhotoCluster> = clusterObservations(
            observations = results.map { res ->
                BatchGarmentObservation(
                    sourceUri = res.imageCutoutPath.ifBlank { res.garmentId },
                    ingestion = res,
                )
            },
            ownedGarments = ownedGarments,
            ownedEmbeddings = ownedEmbeddings,
            similarityThreshold = similarityThreshold,
        )

        fun clusterObservations(
            observations: List<BatchGarmentObservation>,
            ownedGarments: List<Garment> = emptyList(),
            ownedEmbeddings: List<GarmentEmbedding> = emptyList(),
            similarityThreshold: Float = DEFAULT_COSINE_THRESHOLD,
        ): List<CrossPhotoCluster> {
            require(similarityThreshold.isFinite() && similarityThreshold in -1f..1f) {
                "similarityThreshold must be finite and in [-1.0, 1.0], got $similarityThreshold"
            }
            if (observations.isEmpty()) return emptyList()

            val decoded = observations.mapIndexed { idx, obs ->
                DecodedObservation(
                    index = idx,
                    obs = obs,
                    normalizedEmbedding = decodeNormalized(obs.ingestion.embeddingFp16),
                )
            }

            val clusters = ArrayList<MutableCluster>(decoded.size)
            for (item in decoded) {
                var bestCluster: MutableCluster? = null
                var bestMeanSim = -1f

                if (item.normalizedEmbedding != null) {
                    for (cluster in clusters) {
                        val meanSim = evaluateClusterCompatibility(
                            candidate = item,
                            cluster = cluster,
                            threshold = similarityThreshold,
                        )
                        if (meanSim != null && meanSim > bestMeanSim) {
                            bestMeanSim = meanSim
                            bestCluster = cluster
                        }
                    }
                }

                if (bestCluster != null) {
                    bestCluster.members.add(item)
                } else {
                    clusters.add(MutableCluster(item))
                }
            }

            val ownedTargets = buildOwnedTargets(ownedGarments, ownedEmbeddings)
            return clusters.mapIndexed { idx, cluster ->
                buildCrossPhotoCluster(
                    clusterIndex = idx,
                    cluster = cluster,
                    ownedTargets = ownedTargets,
                    similarityThreshold = similarityThreshold,
                )
            }
        }

        private fun evaluateClusterCompatibility(
            candidate: DecodedObservation,
            cluster: MutableCluster,
            threshold: Float,
        ): Float? {
            val candidateVec = candidate.normalizedEmbedding ?: return null
            var simSum = 0.0
            var count = 0
            for (member in cluster.members) {
                val memberVec = member.normalizedEmbedding ?: return null
                if (!slotsCompatible(candidate.obs.ingestion.suggestedSlot, member.obs.ingestion.suggestedSlot)) {
                    return null
                }
                if (!colorsCompatible(
                        aPrimary = candidate.obs.ingestion.primaryColor,
                        aSecondary = candidate.obs.ingestion.secondaryColor,
                        bPrimary = member.obs.ingestion.primaryColor,
                        bSecondary = member.obs.ingestion.secondaryColor,
                    )
                ) {
                    return null
                }
                val sim = Float16Codec.cosineSimilarity(candidateVec, memberVec)
                if (sim <= threshold) {
                    return null
                }
                simSum += sim.toDouble()
                count++
            }
            return if (count > 0) (simSum / count.toDouble()).toFloat() else null
        }

        private fun buildCrossPhotoCluster(
            clusterIndex: Int,
            cluster: MutableCluster,
            ownedTargets: List<OwnedTarget>,
            similarityThreshold: Float,
        ): CrossPhotoCluster {
            val representative = cluster.members.maxWith(
                compareBy<DecodedObservation> { it.obs.ingestion.subcategoryConfidence }
                    .thenByDescending { -it.index },
            )
            val repIngestion = representative.obs.ingestion
            val memberUris = cluster.members.map { it.obs.sourceUri }.distinct()

            val avgCosine = computeAveragePairwiseSimilarity(cluster.members)
            val (matchedId, matchedSim) = findBestOwnedTwin(
                members = cluster.members,
                clusterSlot = repIngestion.suggestedSlot,
                ownedTargets = ownedTargets,
                similarityThreshold = similarityThreshold,
            )
            val careTag = representative.obs.careTagInfo
                ?: cluster.members.firstNotNullOfOrNull { it.obs.careTagInfo }

            return CrossPhotoCluster(
                clusterId = "cluster_${clusterIndex + 1}_${repIngestion.garmentId}",
                representativeUri = representative.obs.sourceUri,
                memberUris = memberUris,
                inferredSlot = repIngestion.suggestedSlot,
                primaryColor = repIngestion.primaryColor,
                subCategory = repIngestion.suggestedPreset.subCategory,
                averageCosineSimilarity = avgCosine,
                matchedOwnedGarmentId = matchedId,
                matchedOwnedCosine = matchedSim,
                careTagInfo = careTag,
            )
        }

        private fun computeAveragePairwiseSimilarity(members: List<DecodedObservation>): Float {
            if (members.size <= 1) return 1.0f
            var sum = 0.0
            var pairs = 0
            for (i in members.indices) {
                val vi = members[i].normalizedEmbedding ?: continue
                for (j in i + 1 until members.size) {
                    val vj = members[j].normalizedEmbedding ?: continue
                    sum += Float16Codec.cosineSimilarity(vi, vj).toDouble()
                    pairs++
                }
            }
            if (pairs == 0) return 1.0f
            return (sum / pairs.toDouble()).toFloat().coerceIn(-1f, 1f)
        }

        private fun findBestOwnedTwin(
            members: List<DecodedObservation>,
            clusterSlot: GarmentSlot,
            ownedTargets: List<OwnedTarget>,
            similarityThreshold: Float,
        ): Pair<String?, Float?> {
            if (ownedTargets.isEmpty()) return null to null
            var bestId: String? = null
            var bestSim = similarityThreshold
            for (member in members) {
                val memberVec = member.normalizedEmbedding ?: continue
                for (owned in ownedTargets) {
                    if (owned.slot != null && !slotsCompatible(clusterSlot, owned.slot)) continue
                    val sim = Float16Codec.cosineSimilarity(memberVec, owned.normalizedEmbedding)
                    if (sim > bestSim) {
                        bestSim = sim
                        bestId = owned.garmentId
                    }
                }
            }
            return if (bestId != null) {
                bestId to bestSim.coerceIn(-1f, 1f)
            } else {
                null to null
            }
        }

        private fun buildOwnedTargets(
            ownedGarments: List<Garment>,
            ownedEmbeddings: List<GarmentEmbedding>,
        ): List<OwnedTarget> {
            if (ownedEmbeddings.isEmpty()) return emptyList()
            val garmentsById = ownedGarments.associateBy { it.id }
            val hasGarmentCatalog = ownedGarments.isNotEmpty()
            val targets = ArrayList<OwnedTarget>(ownedEmbeddings.size)
            for (emb in ownedEmbeddings) {
                val garment = garmentsById[emb.garmentId]
                if (hasGarmentCatalog) {
                    if (garment == null || garment.isDraft) continue
                }
                val vec = decodeNormalized(emb.vectorFp16) ?: continue
                targets.add(
                    OwnedTarget(
                        garmentId = emb.garmentId,
                        slot = garment?.slot,
                        normalizedEmbedding = vec,
                    ),
                )
            }
            return targets
        }

        private fun decodeNormalized(fp16: ByteArray?): FloatArray? {
            if (fp16 == null || fp16.size != Float16Codec.EMBEDDING_BYTE_SIZE) return null
            val decoded = runCatching { Float16Codec.decodeEmbedding(fp16) }.getOrNull() ?: return null
            val normalized = runCatching { Float16Codec.l2Normalize(decoded) }.getOrNull() ?: return null
            var hasSignal = false
            for (v in normalized) {
                if (v != 0f) {
                    hasSignal = true
                    break
                }
            }
            return if (hasSignal) normalized else null
        }

        internal fun slotsCompatible(a: GarmentSlot, b: GarmentSlot): Boolean = a == b

        internal fun colorsCompatible(
            aPrimary: ColorBucket,
            aSecondary: ColorBucket?,
            bPrimary: ColorBucket,
            bSecondary: ColorBucket?,
        ): Boolean {
            if (aPrimary == bPrimary) return true
            if (aPrimary == bSecondary || bPrimary == aSecondary) return true
            if (aPrimary.isDenim && bPrimary.isDenim) return true
            return (aPrimary to bPrimary) in LIGHTING_ADJACENT_COLOR_PAIRS ||
                (bPrimary to aPrimary) in LIGHTING_ADJACENT_COLOR_PAIRS
        }
    }
}
