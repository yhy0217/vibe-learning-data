package com.faire.catalogs.product_option_3d_models.jobs.handlers

import com.faire.catalogs.product_option_3d_models.jobs.GenerateProductOption3dModelJob
import com.faire.catalogs.product_option_3d_models.jobs.handlers.ProductOption3dModelGenerationTimeout.POLL_INTERVAL
import com.faire.catalogs.product_option_3d_models.persistence.entities.ProductOption3dModelState
import com.faire.catalogs.product_option_3d_models.persistence.queries.ProductOption3dModelQueries
import com.faire.catalogs.product_option_3d_models.service.ProductOption3dGlbCdnStore
import com.faire.catalogs.product_option_3d_models.service.ProductOption3dGlbUploadValidator
import com.faire.catalogs.product_option_3d_models.service.TripoMultiviewClient
import com.faire.catalogs.product_option_3d_models.service.TripoTaskResult
import com.faire.catalogs.products.settings.Product3dModelsSettings.MAX_PRODUCT_3D_MODEL_GLB_BYTES
import com.faire.catalogs.products.settings.Product3dModelsSettings.PRODUCT_OPTION_3D_MODEL_GENERATION_TIMEOUT_MS
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION_3D_MODEL
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCT_PAGE)

@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class GenerateProductOption3dModelJobHandler @Inject internal constructor(
    private val transactor: Transactor,
    private val tripoMultiviewClient: TripoMultiviewClient,
    private val cdnStore: ProductOption3dGlbCdnStore,
    private val clock: Clock,
    private val settings: Settings,
) : JobHandler<GenerateProductOption3dModelJob> {
    override fun handle(job: GenerateProductOption3dModelJob): JobRun {
        if (
            ProductOption3dModelGenerationTimeout.isTimedOut(
                startedAtMillis = job.startedAtMillis,
                nowMillis = clock.currentTimeMillis(),
                timeoutMillis = generationTimeoutMillis(),
            )
        ) {
            markError(job.modelToken)
            return JobRun.done()
        }

        val taskResult = try {
            tripoMultiviewClient.getTask(job.tripoTaskId)
        } catch (throwable: Exception) {
            return retryOrFail(job, throwable)
        }

        return when (taskResult) {
            TripoTaskResult.InProgress -> JobRun.tryLater(
                message = "Tripo task still running",
                duration = POLL_INTERVAL,
            )
            is TripoTaskResult.Failed -> {
                logger.warn(
                    "Tripo 3D generation failed",
                    CustomLogDetails.metadata(
                        "productOption3dModelToken" to job.modelToken,
                        "reason" to taskResult.message,
                    ),
                )
                markError(job.modelToken)
                JobRun.done()
            }
            is TripoTaskResult.Success -> publishGlb(job, taskResult.modelUrl)
        }
    }

    override fun onDeadLettered(
        job: GenerateProductOption3dModelJob,
        jobRun: JobRun,
        defaultMetricTags: JobHandler.DeadLetterMetricTags,
    ): JobHandler.DeadLetterMetricTags {
        markError(job.modelToken)
        return defaultMetricTags
    }

    private fun publishGlb(job: GenerateProductOption3dModelJob, modelUrl: String): JobRun {
        val maxGlbBytes = settings.get(MAX_PRODUCT_3D_MODEL_GLB_BYTES)
        val glbBytes = try {
            tripoMultiviewClient.downloadGlb(modelUrl, maxGlbBytes)
        } catch (throwable: Exception) {
            return retryOrFail(job, throwable)
        }

        if (glbBytes.size > maxGlbBytes || !ProductOption3dGlbUploadValidator.looksLikeGlb(glbBytes)) {
            logger.warn(
                "Tripo returned an invalid GLB",
                CustomLogDetails.metadata("productOption3dModelToken" to job.modelToken),
            )
            markError(job.modelToken)
            return JobRun.done()
        }

        val storedGlb = cdnStore.put(job.modelToken, glbBytes)
        val published = transactor.callPrimary { session ->
            val dbProductOption3dModel = ProductOption3dModelQueries.findByTokenOrNullForUpdate(
                session,
                job.modelToken,
            )
            if (dbProductOption3dModel == null ||
                dbProductOption3dModel.isDeleted ||
                dbProductOption3dModel.state != ProductOption3dModelState.GENERATING
            ) {
                false
            } else {
                dbProductOption3dModel.markPublished(
                    session = session,
                    glbS3Key = storedGlb.s3Key,
                    glbCdnUrl = storedGlb.cdnUrl,
                )
                true
            }
        }
        if (!published) {
            cdnStore.delete(storedGlb.s3Key)
        }
        return JobRun.done()
    }

    private fun retryOrFail(job: GenerateProductOption3dModelJob, throwable: Throwable): JobRun {
        if (
            ProductOption3dModelGenerationTimeout.isTimedOut(
                startedAtMillis = job.startedAtMillis,
                nowMillis = clock.currentTimeMillis(),
                timeoutMillis = generationTimeoutMillis(),
            )
        ) {
            logger.error(
                throwable,
                "Tripo 3D generation timed out",
                CustomLogDetails.metadata("productOption3dModelToken" to job.modelToken),
            )
            markError(job.modelToken)
            return JobRun.done()
        }
        return JobRun.tryLater(
            message = throwable.message,
            cause = throwable,
            duration = POLL_INTERVAL,
        )
    }

    private fun generationTimeoutMillis(): Long = settings.get(PRODUCT_OPTION_3D_MODEL_GENERATION_TIMEOUT_MS)

    private fun markError(modelToken: Token<PRODUCT_OPTION_3D_MODEL>) {
        transactor.callPrimary { session ->
            val dbProductOption3dModel = ProductOption3dModelQueries.findByTokenOrNullForUpdate(session, modelToken)
                ?: return@callPrimary
            if (dbProductOption3dModel.isDeleted ||
                dbProductOption3dModel.state != ProductOption3dModelState.GENERATING
            ) {
                return@callPrimary
            }
            dbProductOption3dModel.markError(session)
        }
    }
}
