package com.faire.catalogs.pricing_parity.issue_cycle.task

import com.faire.catalogs.persistence.pricing_parity.price_violation.queries.CatalogPricingViolationAuditQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.issue_cycle.jobs.RefreshBrandPricingIssueCycleJob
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

private const val UPDATED_LOOKBACK_HOURS = 25
private const val BRAND_PAGE_SIZE = 500

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class RefreshBrandPricingIssueCycleTask @Inject constructor(
    private val clock: Clock,
    private val jobPublisher: JobPublisher,
    private val transactor: Transactor,
) : Task {
    override fun doWork() {
        val updatedAtOnOrAfter = clock.currentDateTime().minusHours(UPDATED_LOOKBACK_HOURS)
        val jobs = transactor.callReplicaReadOnly { session ->
            val brandTokens = linkedSetOf<Token<BRAND>>()
            // MSRP issues
            brandTokens.addAll(
                ProductUniverseProductOptionPriceQueries.findBrandTokensUpdatedOnOrAfter(
                    session = session,
                    updatedAtOnOrAfter = updatedAtOnOrAfter,
                    pageSize = BRAND_PAGE_SIZE,
                ),
            )
            // WSP audits
            brandTokens.addAll(
                CatalogPricingViolationAuditQueries.findBrandTokensUpdatedOnOrAfter(
                    session = session,
                    updatedAtOnOrAfter = updatedAtOnOrAfter,
                    pageSize = BRAND_PAGE_SIZE,
                ),
            )
            brandTokens.map { brandToken ->
                RefreshBrandPricingIssueCycleJob(brandToken = brandToken)
            }
        }
        if (jobs.isNotEmpty()) {
            jobPublisher.publishInBatch(jobs)
        }
    }
}
