package com.faire.catalogs.products.validation.task

import com.faire.catalogs.persistence.queries.ProductLeadTimeQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.invariant.Invariant
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCTS_API)

private const val MAX_SAMPLE_TOKENS = 25

/**
 * Recurring safety net that surfaces `product_lead_time` rows that violate invariants the write path is supposed to
 * uphold. catalogs is the source of truth for both `product_lead_time` and `product_customizations`, so these cases
 * "shouldn't happen", but a SQL-driven scan catches drift introduced by direct writes that bypass the write path:
 *
 *  1. rows whose product has no active `product_customizations` row (the write path enforces this in
 *     [com.faire.catalogs.products.validation.ProductLeadTimeValidator]); and
 *  2. rows whose `lower_bound_lead_time_days` exceeds `upper_bound_lead_time_days` (the source-of-truth table also
 *     enforces this via a CHECK constraint, so this is a defensive backstop).
 *
 * Each violation is reported as an [Invariant] violation, which logs an error (throttled per key) and increments the
 * `faire.invariant_violation` metric used for alerting.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
internal class ProductLeadTimeDriftValidationTask @Inject constructor(
    private val transactor: Transactor,
    invariantFactory: Invariant.Factory,
) : Task {
    private val invariant = invariantFactory.create(logger)

    override fun doWork() {
        val report = transactor.callReplicaReadOnly { session -> buildDriftReport(session) }

        if (report.withoutActiveCustomizationsCount > 0) {
            invariant.recordInvariantViolationWithKey(
                "product-lead-time-without-active-customizations",
                "Found ${report.withoutActiveCustomizationsCount} product_lead_time row(s) whose product has no " +
                    "active product_customizations row. Sample product tokens: " +
                    report.withoutActiveCustomizationsSample.toSampleString(),
            )
        }

        if (report.lowerBoundExceedingUpperBoundCount > 0) {
            invariant.recordInvariantViolationWithKey(
                "product-lead-time-lower-bound-exceeds-upper-bound",
                "Found ${report.lowerBoundExceedingUpperBoundCount} product_lead_time row(s) where " +
                    "lower_bound_lead_time_days > upper_bound_lead_time_days. Sample product tokens: " +
                    report.lowerBoundExceedingUpperBoundSample.toSampleString(),
            )
        }
    }

    private fun buildDriftReport(session: ReadSession): DriftReport {
        val withoutActiveCustomizationsCount = ProductLeadTimeQueries.countWithoutActiveCustomizations(session)
        val lowerBoundExceedingUpperBoundCount = ProductLeadTimeQueries.countWithLowerBoundExceedingUpperBound(session)
        return DriftReport(
            withoutActiveCustomizationsCount = withoutActiveCustomizationsCount,
            withoutActiveCustomizationsSample = if (withoutActiveCustomizationsCount > 0) {
                ProductLeadTimeQueries.findProductTokensWithoutActiveCustomizations(session, MAX_SAMPLE_TOKENS)
            } else {
                listOf()
            },
            lowerBoundExceedingUpperBoundCount = lowerBoundExceedingUpperBoundCount,
            lowerBoundExceedingUpperBoundSample = if (lowerBoundExceedingUpperBoundCount > 0) {
                ProductLeadTimeQueries.findProductTokensWithLowerBoundExceedingUpperBound(session, MAX_SAMPLE_TOKENS)
            } else {
                listOf()
            },
        )
    }

    private data class DriftReport(
        val withoutActiveCustomizationsCount: Long,
        val withoutActiveCustomizationsSample: List<Token<PRODUCT>>,
        val lowerBoundExceedingUpperBoundCount: Long,
        val lowerBoundExceedingUpperBoundSample: List<Token<PRODUCT>>,
    )
}

private fun List<Token<PRODUCT>>.toSampleString(): String = joinToString(separator = ", ") { it.id }
