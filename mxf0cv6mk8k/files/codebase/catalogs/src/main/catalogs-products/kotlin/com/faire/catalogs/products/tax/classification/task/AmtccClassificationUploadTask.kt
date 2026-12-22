package com.faire.catalogs.products.tax.classification.task

import com.faire.catalogs.products.tax.classification.AmtccClassificationUploadJobHandler
import com.faire.catalogs.products.tax.classification.service.AmtccClassificationUploadJob
import com.faire.catalogs.products.tax.classification.service.AmtccProductOptionTokenFetcher
import com.faire.catalogs.settings.ProductTaxCodeSettings.AMTCC_TOKENS_PER_JOB
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.settings.Settings
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.TAXES)

/**
 * Scheduled task that discovers product option tokens needing AMTCC classification and enqueues
 * [AmtccClassificationUploadJob]s; upload and CSV generation run in [AmtccClassificationUploadJobHandler].
 */
@Singleton
@TagProductArea(ProductArea.TAXES)
internal class AmtccClassificationUploadTask @Inject constructor(
    private val tokenFetcher: AmtccProductOptionTokenFetcher,
    private val jobPublisher: JobPublisher,
    private val clock: Clock,
    private val settings: Settings,
) : Task {

    override fun doWork() {
        val productOptionTokens = tokenFetcher.fetchAllProductOptionTokens()
        if (productOptionTokens.isEmpty()) {
            logger.info("No product option tax classifications to upload")
            return
        }
        val tokensPerJob = settings.get(AMTCC_TOKENS_PER_JOB)
        val jobs = productOptionTokens.chunked(tokensPerJob).mapIndexed { index, tokens ->
            AmtccClassificationUploadJob(
                productOptionTokens = tokens,
                batchId = "batch-${clock.currentTimeMillis()}-$index",
            )
        }
        logger.info(
            "Publishing AMTCC classification upload jobs",
            mapOf(
                "totalTokens" to productOptionTokens.size,
                "jobCount" to jobs.size,
                "tokensPerJob" to tokensPerJob,
            ),
        )
        jobPublisher.publishInBatch(jobs)
    }
}
