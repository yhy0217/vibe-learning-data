package com.faire.catalogs.category.task

import com.faire.brand.BrandsBatchJobProcessor.BrandTokenFetcher
import com.faire.brand.BrandsBatchJobProcessor.Companion.FetchBrandsMode
import com.faire.catalogs.category.jobs.UpdateBrandCategoriesJob
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTimeConstants
import org.joda.time.DateTimeZone

private const val INACTIVE_BRANDS_DAY_OF_WEEK = DateTimeConstants.SUNDAY

/**
 * Enqueues [UpdateBrandCategoriesJob] for every active brand, and on Sundays (UTC) for all brands, so the links of
 * inactive brands get deleted too.
 */
@Singleton
@TagProductArea(ProductArea.NAVIGATION_INFRASTRUCTURE)
internal class UpdateBrandCategoriesJobsTask @Inject constructor(
    private val jobPublisher: JobPublisher,
    private val transactor: Transactor,
    private val brandTokenFetcher: BrandTokenFetcher,
    private val clock: Clock,
) : Task {
    override fun doWork() {
        val fetchBrandsMode = if (isInactiveBrandsDay()) FetchBrandsMode.ALL else FetchBrandsMode.CURRENTLY_ACTIVE
        val batchSize = ProductQueries.maxNumbersOfTokensPerQuery()
        var previousBrandToken: Token<BRAND>? = null
        do {
            val brandTokens = transactor.callReplicaReadOnly { session ->
                brandTokenFetcher.findNextTokensByPreviousToken(session, previousBrandToken, fetchBrandsMode, batchSize)
            }
            jobPublisher.publishInBatch(brandTokens.map { UpdateBrandCategoriesJob(it) })
            previousBrandToken = brandTokens.lastOrNull()
        } while (brandTokens.size == batchSize)
    }

    private fun isInactiveBrandsDay(): Boolean {
        return clock.currentDateTime().withZone(DateTimeZone.UTC).dayOfWeek == INACTIVE_BRANDS_DAY_OF_WEEK
    }
}
