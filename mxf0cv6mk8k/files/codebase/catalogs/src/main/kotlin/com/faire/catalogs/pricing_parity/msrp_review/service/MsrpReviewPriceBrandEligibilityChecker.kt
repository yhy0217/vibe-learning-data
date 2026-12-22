package com.faire.catalogs.pricing_parity.msrp_review.service
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewAuditQueries
import com.faire.catalogs.settings.MsrpReviewSettings.MSRP_POST_AUDIT_COOLOFF_DAYS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.product.pricing.CorePricingResolutionSettings.BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Partitions a tick's candidate prices by whether their brand is currently eligible for MSRP
 * review enqueue. A brand is ineligible when it is either:
 *
 *  - not enrolled in MSRP egregious pricing enforcement
 *    ([BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525] is disabled), checked first via batch settings
 *    read;
 *  - downranked: the brands service reports an in-effect `SEARCH_DOWNRANK` penalty, checked in
 *    batches through [MsrpReviewDownrankedBrandFetcher]. The fetch throws when the brands service
 *    can't be reached, so the tick retries rather than queuing a brand it couldn't check; or
 *  - inside the post-audit cool-off window and has no in-flight MSRP audit: `now` is before its
 *    latest `READY_FOR_BRAND` audit's `readyForBrandAt` plus [MSRP_POST_AUDIT_COOLOFF_DAYS].
 *    Brands that currently have an active MSRP audit are never placed in cool-off — their prices
 *    flow to the assigner to attach to that audit.
 *
 * Brands in an open WSP cycle are no longer filtered here: issue creation itself is gated by
 * [com.faire.catalogs.pricing_parity.mispricing.TemporaryCoolDownChecker], so those prices never
 * reach this tick.
 *
 * The cool-off lookup runs on a replica.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewPriceBrandEligibilityChecker @Inject internal constructor(
    private val transactor: Transactor,
    private val settings: Settings,
    private val clock: Clock,
    private val msrpReviewDownrankedBrandFetcher: MsrpReviewDownrankedBrandFetcher,
) {
    fun partitionPricesByBrandEligibility(
        candidatePrices: List<MsrpReviewCandidatePrice>,
    ): MsrpReviewBrandEligibilityResult {
        if (candidatePrices.isEmpty()) return MsrpReviewBrandEligibilityResult.EMPTY
        val brandTokens = candidatePrices.mapToSet { it.brandToken }

        val notInEnforcementBrands = findBrandsNotInMsrpEnforcement(brandTokens)
        val downrankedBrands = findDownrankedBrands(brandTokens - notInEnforcementBrands)
        val coolOffBrands = findBrandsInPostAuditCoolOff(brandTokens - notInEnforcementBrands - downrankedBrands)

        val eligiblePrices = mutableListOf<MsrpReviewCandidatePrice>()
        val notInMsrpEnforcementPriceTokens = mutableSetOf<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>()
        val downrankedPriceTokens = mutableSetOf<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>()
        val coolOffPriceTokens = mutableSetOf<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>()
        for (price in candidatePrices) {
            when (price.brandToken) {
                in notInEnforcementBrands -> notInMsrpEnforcementPriceTokens += price.priceToken
                in downrankedBrands -> downrankedPriceTokens += price.priceToken
                in coolOffBrands -> coolOffPriceTokens += price.priceToken
                else -> eligiblePrices += price
            }
        }
        return MsrpReviewBrandEligibilityResult(
            eligiblePrices = eligiblePrices,
            notInMsrpEnforcementPriceTokens = notInMsrpEnforcementPriceTokens,
            downrankedPriceTokens = downrankedPriceTokens,
            coolOffPriceTokens = coolOffPriceTokens,
        )
    }

    private fun findDownrankedBrands(brandTokens: Set<Token<BRAND>>): Set<Token<BRAND>> {
        if (brandTokens.isEmpty()) return setOf()
        return msrpReviewDownrankedBrandFetcher.findDownrankedBrands(brandTokens)
    }

    private fun findBrandsNotInMsrpEnforcement(
        brandTokens: Set<Token<BRAND>>,
    ): Set<Token<BRAND>> {
        val enforcementEnabledByBrand = settings.batchRead(brandTokens, BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525)
        return brandTokens.filterTo(mutableSetOf()) { enforcementEnabledByBrand[it] != true }
    }

    private fun findBrandsInPostAuditCoolOff(
        brandTokens: Set<Token<BRAND>>,
    ): Set<Token<BRAND>> {
        if (brandTokens.isEmpty()) return setOf()
        val cooloffDays = settings.get(MSRP_POST_AUDIT_COOLOFF_DAYS)
        val (readyForBrandAtByBrand, brandsWithActiveAudit) = transactor.callReplicaReadOnly { session ->
            val readyForBrandAtByBrand =
                MsrpReviewAuditQueries.findReadyForBrandAtByBrands(session = session, brandTokens = brandTokens)
            val brandsWithActiveAudit =
                MsrpReviewAuditQueries.findBrandTokensByStates(session, brandTokens, MsrpReviewAuditState.ACTIVE_STATES)
            readyForBrandAtByBrand to brandsWithActiveAudit
        }
        val now = clock.currentDateTime()
        return readyForBrandAtByBrand
            .filterKeys { it !in brandsWithActiveAudit }
            .filterValues { now.isBefore(it.plusDays(cooloffDays)) }
            .keys
    }
}

/**
 * Partition of one tick's candidate prices: [eligiblePrices] proceed to assignment, while
 * [notInMsrpEnforcementPriceTokens], [downrankedPriceTokens] and [coolOffPriceTokens] are
 * invalidated with their respective `reviewStatus` reasons by the caller.
 */
internal data class MsrpReviewBrandEligibilityResult(
    val eligiblePrices: List<MsrpReviewCandidatePrice>,
    val notInMsrpEnforcementPriceTokens: Set<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>,
    val downrankedPriceTokens: Set<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>,
    val coolOffPriceTokens: Set<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>>,
) {
    companion object {
        val EMPTY = MsrpReviewBrandEligibilityResult(
            eligiblePrices = listOf(),
            notInMsrpEnforcementPriceTokens = setOf(),
            downrankedPriceTokens = setOf(),
            coolOffPriceTokens = setOf(),
        )
    }
}
