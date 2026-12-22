package com.faire.shop_integration.faire.brand.product_match

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Runs automatic SKU-based product matching for a single brand, sweeping all unmatched options on
 * the brand's active brand link in one pass via [BrandProductOptionMatcher.runAutomaticSkuMatcher]
 * (called with an empty `skusToMatch`, which the matcher interprets as "match every SKU on the
 * link").
 *
 * Receives [RunBrandProductMatchingJob]s emitted by [TriggerBrandProductMatchingJobHandler] after
 * debouncing. Skips (without retrying) when:
 *  - the brand has no active brand link, or
 *  - the active brand link has automatic product matching disabled.
 *
 * The handler intentionally swallows these cases as `JobRun.skip` rather than failing, because
 * trigger jobs are published unconditionally by the entity listener and the per-brand state can
 * change between trigger and run.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_LINKING)
internal class RunBrandProductMatchingJobHandler @Inject internal constructor(
    private val transactor: Transactor,
    private val brandProductOptionMatcher: BrandProductOptionMatcher,
) : JobHandler<RunBrandProductMatchingJob> {

    override fun handle(job: RunBrandProductMatchingJob): JobRun {
        return when (val result = validateShouldAttemptMatch(job.brandToken)) {
            is ValidationResult.Skip -> JobRun.skip(result.reason)
            is ValidationResult.ReadyToMatch -> {
                brandProductOptionMatcher.runAutomaticSkuMatcher(brandLinkId = result.brandLinkId)
                JobRun.done()
            }
        }
    }

    /**
     * Determines whether SKU matching should run for the given brand. Matching is attempted
     * ([ValidationResult.ReadyToMatch]) only when:
     *  - the brand has an active brand link with automatic product matching enabled.
     */
    private fun validateShouldAttemptMatch(brandToken: Token<BRAND>): ValidationResult {
        return transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken)
                ?: return@callPrimaryReadOnly ValidationResult.Skip(
                    "No active brand link found for brand $brandToken.",
                )

            if (!dbBrandLink.automaticProductMatching) {
                return@callPrimaryReadOnly ValidationResult.Skip(
                    "Automatic product matching is disabled for brand link ${dbBrandLink.id}.",
                )
            }

            ValidationResult.ReadyToMatch(dbBrandLink.id)
        }
    }

    private sealed interface ValidationResult {
        data class Skip(val reason: String) : ValidationResult
        data class ReadyToMatch(val brandLinkId: Id<DbBrandLink>) : ValidationResult
    }
}
