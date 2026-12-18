package com.fitfolio.feature.wardrobe.batch

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.fitfolio.core.database.repository.WardrobeRepository
import com.fitfolio.core.database.storage.StoragePaths
import com.fitfolio.core.database.util.Float16Codec
import com.fitfolio.core.ml.capture.CameraTempFileHelper
import com.fitfolio.core.ml.ingestion.GarmentIngestionProcessor
import com.fitfolio.core.model.ColorBucket
import com.fitfolio.core.model.CrossPhotoCluster
import com.fitfolio.core.model.Garment
import com.fitfolio.core.model.GarmentSlot
import com.fitfolio.core.model.NearDuplicateMatch
import com.fitfolio.core.ui.R as CoreUiR
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

/**
 * Sequential WorkManager worker for importing up to [MAX_BATCH_SIZE] gallery photos.
 *
 * Enforces the single-model-in-RAM invariant via [GarmentIngestionProcessor.processBatchAuto]
 * (`pipelineMutex`, `<= 1024 px` decode downscaling, deterministic `Bitmap.recycle()`),
 * automatically classifying single-garment vs. full-outfit photos, splitting outfits into
 * individual draft garments (`isDraft = true`), isolating per-URI failures, and reporting
 * live WorkManager progress.
 */
@HiltWorker
class BatchIngestionWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val ingestionProcessor: GarmentIngestionProcessor,
    private val wardrobeRepository: WardrobeRepository,
) : CoroutineWorker(appContext, workerParams) {

    @VisibleForTesting
    internal var clockMs: () -> Long = System::currentTimeMillis

    @VisibleForTesting
    internal var onProgressForTest: ((Data) -> Unit)? = null

    @VisibleForTesting
    internal var forceForegroundErrorForTest: Throwable? = null

    @VisibleForTesting
    internal var lastClustersForTest: List<CrossPhotoCluster> = emptyList()

    private data class OwnedCandidateRef(
        val garment: Garment,
        val normalizedVec: FloatArray,
    )

    private class MutableCluster(
        val clusterId: String,
        val representativeUri: Uri,
        val slot: GarmentSlot,
        val primaryColor: ColorBucket,
        val subCategory: String,
        val repVec: FloatArray,
        val matchedOwnedGarmentId: String?,
        val matchedOwnedCosine: Float?,
    ) {
        val memberUris: MutableList<Uri> = arrayListOf(representativeUri)
        private var simSum: Double = 1.0
        private var simCount: Int = 1

        fun addMember(uri: Uri, similarity: Float) {
            memberUris.add(uri)
            simSum += similarity.toDouble()
            simCount++
        }

        fun toCrossPhotoCluster(): CrossPhotoCluster = CrossPhotoCluster(
            clusterId = clusterId,
            representativeUri = representativeUri.toString(),
            memberUris = memberUris.map { it.toString() },
            inferredSlot = slot,
            primaryColor = primaryColor,
            subCategory = subCategory,
            averageCosineSimilarity = (simSum / simCount).toFloat().coerceIn(0f, 1f),
            matchedOwnedGarmentId = matchedOwnedGarmentId,
            matchedOwnedCosine = matchedOwnedCosine,
        )
    }

    override suspend fun getForegroundInfo(): ForegroundInfo =
        createForegroundInfo(completedCount = 0, totalCount = 0)

    override suspend fun doWork(): Result {
        val rawUris = inputData.getStringArray(KEY_SOURCE_URIS).orEmpty()
        val uris = rawUris
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .take(MAX_BATCH_SIZE)
            .map { Uri.parse(it) }
            .toList()

        if (uris.isEmpty()) {
            return Result.failure(errorData("No photos selected for batch import."))
        }

        lastClustersForTest = emptyList()
        val deduplicateClusters = inputData.getBoolean(KEY_DEDUPLICATE_CLUSTERS, false)
        val ownedRefs = if (deduplicateClusters) {
            loadOwnedCandidateRefs()
        } else {
            emptyList()
        }
        val activeClusters = ArrayList<MutableCluster>()
        val totalCount = uris.size
        val processedRef = AtomicInteger(0)
        var succeededCount = 0
        var deduplicatedCount = 0
        var failedCount = 0
        var splitPhotoCount = 0
        var foregroundPromoted = false

        foregroundPromoted = tryPromoteToForeground(completedCount = 0, totalCount = totalCount)
        emitProgress(
            buildProgressData(
                completedCount = 0,
                totalCount = totalCount,
                failedCount = 0,
                succeededCount = 0,
            ),
        )

        try {
            ingestionProcessor.processBatchAuto(uris) { processedIndex, _, sourceUri, outcome ->
                if (isStopped || !currentCoroutineContext().isActive) {
                    outcome.getOrNull()?.items?.let { createdItems ->
                        withContext(NonCancellable) {
                            for (created in createdItems) {
                                runCatching { ingestionProcessor.discardCutout(created.imageCutoutPath) }
                            }
                        }
                    }
                    throw CancellationException("Batch ingestion cancelled")
                }

                val autoOutcome = outcome.getOrNull()
                if (autoOutcome != null && autoOutcome.items.isNotEmpty()) {
                    val items = autoOutcome.items
                    if (autoOutcome.isOutfitSplit) {
                        splitPhotoCount++
                    }
                    var photoSucceededOrDeduped = false
                    for (itemIndex in items.indices) {
                        val ingestion = items[itemIndex]
                        if (isStopped || !currentCoroutineContext().isActive) {
                            withContext(NonCancellable) {
                                for (remIdx in itemIndex until items.size) {
                                    runCatching {
                                        ingestionProcessor.discardCutout(items[remIdx].imageCutoutPath)
                                    }
                                }
                            }
                            throw CancellationException("Batch ingestion cancelled")
                        }
                        try {
                            val candidateVec = if (deduplicateClusters) {
                                decodeNormalizedEmbedding(ingestion.embeddingFp16)
                            } else {
                                null
                            }
                            val matchedCluster = if (deduplicateClusters && candidateVec != null) {
                                findMatchingCluster(
                                    clusters = activeClusters,
                                    slot = ingestion.suggestedSlot,
                                    primaryColor = ingestion.primaryColor,
                                    candidateVec = candidateVec,
                                )
                            } else {
                                null
                            }

                            if (matchedCluster != null) {
                                val (cluster, cosine) = matchedCluster
                                cluster.addMember(sourceUri, cosine)
                                deduplicatedCount++
                                photoSucceededOrDeduped = true
                                withContext(NonCancellable) {
                                    runCatching { ingestionProcessor.discardCutout(ingestion.imageCutoutPath) }
                                }
                            } else {
                                val draftGarment = ingestion.toDraftGarment(
                                    isDraft = true,
                                    nowEpochMs = clockMs(),
                                )
                                wardrobeRepository.upsertGarment(
                                    garment = draftGarment,
                                    embeddingFp16 = ingestion.embeddingFp16,
                                )
                                succeededCount++
                                photoSucceededOrDeduped = true
                                if (deduplicateClusters && candidateVec != null) {
                                    val ownedTwin = findMatchingOwnedGarment(
                                        ownedRefs = ownedRefs,
                                        slot = ingestion.suggestedSlot,
                                        primaryColor = ingestion.primaryColor,
                                        candidateVec = candidateVec,
                                    )
                                    activeClusters.add(
                                        MutableCluster(
                                            clusterId = "cluster_${draftGarment.id}",
                                            representativeUri = sourceUri,
                                            slot = ingestion.suggestedSlot,
                                            primaryColor = ingestion.primaryColor,
                                            subCategory = ingestion.suggestedPreset.subCategory,
                                            repVec = candidateVec,
                                            matchedOwnedGarmentId = ownedTwin?.first,
                                            matchedOwnedCosine = ownedTwin?.second,
                                        ),
                                    )
                                }
                            }
                        } catch (ce: CancellationException) {
                            withContext(NonCancellable) {
                                for (remIdx in itemIndex until items.size) {
                                    runCatching {
                                        ingestionProcessor.discardCutout(items[remIdx].imageCutoutPath)
                                    }
                                }
                            }
                            throw ce
                        } catch (_: Throwable) {
                            withContext(NonCancellable) {
                                runCatching { ingestionProcessor.discardCutout(ingestion.imageCutoutPath) }
                            }
                        }
                    }
                    if (!photoSucceededOrDeduped) {
                        failedCount++
                    }
                } else {
                    failedCount++
                }

                processedRef.set(processedIndex)
                if (foregroundPromoted) {
                    tryUpdateNotification(completedCount = processedIndex, totalCount = totalCount)
                }

                emitProgress(
                    buildProgressData(
                        completedCount = processedIndex,
                        totalCount = totalCount,
                        failedCount = failedCount,
                        succeededCount = succeededCount,
                        clusterCount = activeClusters.size,
                        deduplicatedCount = deduplicatedCount,
                        splitPhotoCount = splitPhotoCount,
                    ),
                )

                if (isStopped || !currentCoroutineContext().isActive) {
                    throw CancellationException("Batch ingestion stopped")
                }
            }
        } catch (ce: CancellationException) {
            withContext(NonCancellable) {
                cleanupRemainingStagedUris(uris.drop(processedRef.get()))
            }
            throw ce
        } catch (_: Throwable) {
            withContext(NonCancellable) {
                cleanupRemainingStagedUris(uris.drop(processedRef.get()))
            }
            val finalCompleted = processedRef.get()
            return Result.failure(
                buildProgressData(
                    completedCount = finalCompleted,
                    totalCount = totalCount,
                    failedCount = (totalCount - succeededCount - deduplicatedCount).coerceAtLeast(failedCount),
                    succeededCount = succeededCount,
                    clusterCount = activeClusters.size,
                    deduplicatedCount = deduplicatedCount,
                    splitPhotoCount = splitPhotoCount,
                    errorMessage = "Batch import stopped unexpectedly.",
                ),
            )
        }

        val finalCompleted = processedRef.get()
        lastClustersForTest = activeClusters.map { it.toCrossPhotoCluster() }
        return if (succeededCount == 0) {
            Result.failure(
                buildProgressData(
                    completedCount = finalCompleted,
                    totalCount = totalCount,
                    failedCount = failedCount,
                    succeededCount = 0,
                    clusterCount = activeClusters.size,
                    deduplicatedCount = deduplicatedCount,
                    splitPhotoCount = splitPhotoCount,
                    errorMessage = "Could not isolate garments from any selected photos.",
                ),
            )
        } else {
            Result.success(
                buildProgressData(
                    completedCount = finalCompleted,
                    totalCount = totalCount,
                    failedCount = failedCount,
                    succeededCount = succeededCount,
                    clusterCount = activeClusters.size,
                    deduplicatedCount = deduplicatedCount,
                    splitPhotoCount = splitPhotoCount,
                ),
            )
        }
    }

    private suspend fun emitProgress(data: Data) {
        onProgressForTest?.invoke(data)
        setProgress(data)
    }

    private suspend fun tryPromoteToForeground(completedCount: Int, totalCount: Int): Boolean {
        return try {
            forceForegroundErrorForTest?.let { throw it }
            setForeground(createForegroundInfo(completedCount, totalCount))
            true
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            // Safe when ForegroundUpdater is absent in tests or Android 14+ restricts FGS start.
            false
        }
    }

    private fun tryUpdateNotification(completedCount: Int, totalCount: Int) {
        runCatching {
            val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            manager.notify(NOTIFICATION_ID, createNotification(completedCount, totalCount))
        }
    }

    private fun createForegroundInfo(completedCount: Int, totalCount: Int): ForegroundInfo {
        val notification = createNotification(completedCount, totalCount)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    @VisibleForTesting
    internal fun createNotification(completedCount: Int, totalCount: Int): Notification {
        ensureNotificationChannel()
        val safeTotal = totalCount.coerceAtLeast(0)
        val safeCompleted = completedCount.coerceIn(0, safeTotal)
        val contentText = if (safeTotal > 0) {
            "Processed $safeCompleted of $safeTotal garments"
        } else {
            "Preparing wardrobe batch import..."
        }
        return if (Build.VERSION.SDK_INT >= 36) {
            Api36ProgressNotificationHelper.build(
                context = applicationContext,
                channelId = NOTIFICATION_CHANNEL_ID,
                title = "Importing Wardrobe Photos",
                contentText = contentText,
                completedCount = safeCompleted,
                totalCount = safeTotal,
                smallIconRes = CoreUiR.drawable.ic_fitfolio_garment,
            )
        } else {
            NotificationCompat.Builder(applicationContext, NOTIFICATION_CHANNEL_ID)
                .setSmallIcon(CoreUiR.drawable.ic_fitfolio_garment)
                .setContentTitle("Importing Wardrobe Photos")
                .setContentText(contentText)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setProgress(safeTotal, safeCompleted, safeTotal <= 0)
                .build()
        }
    }

    @RequiresApi(36)
    private object Api36ProgressNotificationHelper {
        fun build(
            context: Context,
            channelId: String,
            title: String,
            contentText: String,
            completedCount: Int,
            totalCount: Int,
            smallIconRes: Int,
        ): Notification {
            val style = Notification.ProgressStyle().apply {
                setStyledByProgress(true)
                if (totalCount > 0) {
                    val percent = ((completedCount.toFloat() / totalCount.toFloat()) * 100f)
                        .toInt()
                        .coerceIn(0, 100)
                    setProgressSegments(listOf(Notification.ProgressStyle.Segment(100)))
                    setProgress(percent)
                } else {
                    setProgressIndeterminate(true)
                }
            }
            val builder = Notification.Builder(context, channelId)
                .setSmallIcon(smallIconRes)
                .setContentTitle(title)
                .setContentText(contentText)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setStyle(style)
            if (Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1) {
                Api361PromotedOngoingHelper.apply(builder)
            } else {
                builder.addExtras(
                    Bundle().apply {
                        putBoolean(EXTRA_REQUEST_PROMOTED_ONGOING, true)
                    },
                )
            }
            return builder.build()
        }
    }

    @RequiresApi(Build.VERSION_CODES_FULL.BAKLAVA_1)
    private object Api361PromotedOngoingHelper {
        fun apply(builder: Notification.Builder) {
            builder.setRequestPromotedOngoing(true)
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        if (manager.getNotificationChannel(NOTIFICATION_CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            NOTIFICATION_CHANNEL_ID,
            "Wardrobe Batch Import",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Shows progress while importing photos into Fitfolio drafts."
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun cleanupRemainingStagedUris(remaining: List<Uri>) {
        if (remaining.isEmpty()) return
        val helper = CameraTempFileHelper(StoragePaths.fromContext(applicationContext))
        for (uri in remaining) {
            runCatching { helper.deleteIfOwnedTempUri(applicationContext, uri) }
        }
    }

    private suspend fun loadOwnedCandidateRefs(): List<OwnedCandidateRef> {
        val garmentsById = runCatching {
            wardrobeRepository.getAllGarments(clockMs())
                .filterNot { it.isDraft }
                .associateBy { it.id }
        }.getOrDefault(emptyMap())
        if (garmentsById.isEmpty()) return emptyList()
        val embeddings = runCatching { wardrobeRepository.getAllEmbeddings() }.getOrDefault(emptyList())
        return embeddings.mapNotNull { emb ->
            val garment = garmentsById[emb.garmentId] ?: return@mapNotNull null
            val vec = decodeNormalizedEmbedding(emb.vectorFp16) ?: return@mapNotNull null
            OwnedCandidateRef(garment = garment, normalizedVec = vec)
        }
    }

    private fun decodeNormalizedEmbedding(fp16: ByteArray?): FloatArray? {
        if (fp16 == null || fp16.size != Float16Codec.EMBEDDING_BYTE_SIZE) return null
        val decoded = runCatching { Float16Codec.decodeEmbedding(fp16) }.getOrNull() ?: return null
        if (decoded.any { !it.isFinite() }) return null
        val normalized = Float16Codec.l2Normalize(decoded)
        return normalized.takeIf { it.any { v -> v != 0f } }
    }

    private fun findMatchingCluster(
        clusters: List<MutableCluster>,
        slot: GarmentSlot,
        primaryColor: ColorBucket,
        candidateVec: FloatArray,
    ): Pair<MutableCluster, Float>? {
        var bestCluster: MutableCluster? = null
        var bestSimilarity = NEAR_DUPLICATE_COSINE_THRESHOLD
        for (cluster in clusters) {
            if (cluster.slot != slot || cluster.primaryColor != primaryColor) continue
            val similarity = Float16Codec.cosineSimilarity(candidateVec, cluster.repVec)
            if (similarity > bestSimilarity) {
                bestSimilarity = similarity
                bestCluster = cluster
            }
        }
        return bestCluster?.let { it to bestSimilarity }
    }

    private fun findMatchingOwnedGarment(
        ownedRefs: List<OwnedCandidateRef>,
        slot: GarmentSlot,
        primaryColor: ColorBucket,
        candidateVec: FloatArray,
    ): Pair<String, Float>? {
        var bestId: String? = null
        var bestSimilarity = NEAR_DUPLICATE_COSINE_THRESHOLD
        for (ref in ownedRefs) {
            if (ref.garment.slot != slot || ref.garment.primaryColor != primaryColor) continue
            val similarity = Float16Codec.cosineSimilarity(candidateVec, ref.normalizedVec)
            if (similarity > bestSimilarity) {
                bestSimilarity = similarity
                bestId = ref.garment.id
            }
        }
        return bestId?.let { it to bestSimilarity }
    }

    private fun buildProgressData(
        completedCount: Int,
        totalCount: Int,
        failedCount: Int,
        succeededCount: Int,
        clusterCount: Int = 0,
        deduplicatedCount: Int = 0,
        splitPhotoCount: Int = 0,
        errorMessage: String? = null,
    ): Data = Data.Builder()
        .putInt(KEY_COMPLETED_COUNT, completedCount)
        .putInt(KEY_TOTAL_COUNT, totalCount)
        .putInt(KEY_FAILED_COUNT, failedCount)
        .putInt(KEY_SUCCEEDED_COUNT, succeededCount)
        .putInt(KEY_CLUSTER_COUNT, clusterCount)
        .putInt(KEY_DEDUPLICATED_COUNT, deduplicatedCount)
        .putInt(KEY_SPLIT_PHOTO_COUNT, splitPhotoCount)
        .apply {
            if (!errorMessage.isNullOrBlank()) {
                putString(KEY_ERROR_MESSAGE, errorMessage)
            }
        }
        .build()

    private fun errorData(message: String): Data =
        Data.Builder().putString(KEY_ERROR_MESSAGE, message).build()

    companion object {
        const val MAX_BATCH_SIZE = 30
        const val NEAR_DUPLICATE_COSINE_THRESHOLD = NearDuplicateMatch.DEFAULT_NEAR_DUPLICATE_THRESHOLD
        const val KEY_SOURCE_URIS = "source_uris"
        const val KEY_DEDUPLICATE_CLUSTERS = "deduplicate_clusters"
        const val KEY_COMPLETED_COUNT = "completed_count"
        const val KEY_TOTAL_COUNT = "total_count"
        const val KEY_FAILED_COUNT = "failed_count"
        const val KEY_SUCCEEDED_COUNT = "succeeded_count"
        const val KEY_CLUSTER_COUNT = "cluster_count"
        const val KEY_DEDUPLICATED_COUNT = "deduplicated_count"
        const val KEY_SPLIT_PHOTO_COUNT = "split_photo_count"
        const val KEY_ERROR_MESSAGE = "error_message"
        const val UNIQUE_WORK_NAME = "fitfolio_batch_garment_ingestion"
        const val WORK_TAG = "fitfolio_batch_ingestion"
        const val NOTIFICATION_CHANNEL_ID = "fitfolio_batch_ingestion"
        const val NOTIFICATION_ID = 4102
        private const val EXTRA_REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing"

        fun buildInputData(
            uris: List<Uri>,
            deduplicate: Boolean = false,
        ): Data = Data.Builder()
            .putStringArray(
                KEY_SOURCE_URIS,
                uris.take(MAX_BATCH_SIZE).map { it.toString() }.toTypedArray(),
            )
            .putBoolean(KEY_DEDUPLICATE_CLUSTERS, deduplicate)
            .build()
    }
}
