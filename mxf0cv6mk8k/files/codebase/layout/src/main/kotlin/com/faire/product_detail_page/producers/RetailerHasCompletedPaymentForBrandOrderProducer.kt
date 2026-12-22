package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.time.Clock
import com.faire.layout.persistence.PaymentQueries
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.producers.qualifiers.RetailerHasCompletedPaymentForBrandOrder
import com.faire.product_detail_page.producers.qualifiers.SkipExclusivityComputation
import com.faire.settings.ExclusivitySetting.NEW_RETAILER_EXCLUSIVITY_ELIGIBILITY_REQUIREMENTS_250306
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val DAYS_AGO_TO_CHECK_PAYMENTS = 180

/**
 * Produces whether the retailer has completed a payment against a brand order in the last 180 days.
 *
 * Mirrors `RealExclusivityAccessService.retailerHasCompletedPaymentForBrandOrderInPeriod` in
 * `backend-exclusivity-program`, which is unreachable from Layout. The two short-circuits return opposite
 * booleans: skipping the computation or having no retailer token means "not eligible" (`false`), while the
 * settings gate being off means "treat as eligible" (`true`). The settings read is global, not retailer-scoped,
 * matching the monolith's `settings.get(SETTING)` rather than `settings.get(retailerToken, SETTING)`.
 */
@Singleton
internal class RetailerHasCompletedPaymentForBrandOrderProducer @Inject constructor(
    private val transactor: Transactor,
    private val settings: Settings,
    private val clock: Clock,
) : Producer {
    @Produces
    @RetailerHasCompletedPaymentForBrandOrder
    fun produces(
        retailerToken: Token<RETAILER>?,
        @SkipExclusivityComputation shouldSkipExclusivityComputation: Boolean,
    ): Boolean {
        if (shouldSkipExclusivityComputation || retailerToken == null) return false
        if (!settings.get(NEW_RETAILER_EXCLUSIVITY_ELIGIBILITY_REQUIREMENTS_250306)) return true

        return transactor.callReplicaReadOnly { session ->
            PaymentQueries.retailerHasCompletedPaymentForBrandOrderInPeriod(
                session = session,
                retailerToken = retailerToken,
                startDate = clock.currentDateTime().minusDays(DAYS_AGO_TO_CHECK_PAYMENTS),
            )
        }
    }
}
