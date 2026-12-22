package com.faire.catalogs.false_oos.service

import com.faire.catalogs.false_oos.persistence.entities.DbFalseOosProductOptionExclusion
import com.faire.catalogs.false_oos.persistence.queries.BrandProductOptionExclusionKey
import com.faire.catalogs.false_oos.persistence.queries.CatalogProductOosCandidateQueries
import com.faire.catalogs.false_oos.persistence.queries.FalseOosProductOptionExclusionQueries
import com.faire.catalogs.false_oos.service.FalseOosDetectionService.OosProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

/**
 * Production [FalseOosDetectionService.DataLoader] implementation.
 *
 * Per the false-OOS EDD (`brand-false-oos-nudge/edd.md` §"Detection Flow", §"Implementation"):
 *  1. Query `catalog_product_options` for the brand, filtered to options that are OOS on Faire
 *     (`OUT_OF_STOCK` brand availability + `SALES_PAUSED` + immediate-or-zero-preorder). Bounded
 *     at the DB by [CatalogProductOosCandidateQueries.OOS_CANDIDATE_FETCH_SAFETY_LIMIT].
 *  2. Drop prepack products. With prepack pack-size data not yet wired into [OosProduct.caseSize],
 *     including them would let Shopify quantities below the real pack size still surface as false
 *     OOS. The exclusion is conservative — based on the presence of a `product_prepack_settings`
 *     row — and can be removed once prepack pack-size is hydrated alongside the MOQ threshold below.
 *  3. Filter out options the brand has *actively* excluded — within the 30d / 90d resurfacing
 *     cadence, or past the 1-year permanent-suppression boundary. Expired cadence rows are
 *     allowed to resurface again, matching `FalseOosExclusionService`'s contract.
 *  4. Hydrate `last180DGmv` from `product_option_gmv` (default `0.0` for options the GMV-sync job
 *     has not materialised — only options with non-zero GMV are written there).
 *  5. Sort by `last180DGmv` desc. No functional cap is applied here; the DB safety bound at step 1
 *     (OOS_CANDIDATE_FETCH_SAFETY_LIMIT) is the only hard limit. The Catalog Connect path resolves
 *     in-stock state by Faire option token directly against the WebBridge ES index (see
 *     [FalseOosDetectionService]), and the Shopify path chunks its inventory RPC at 500 options per
 *     request, so a bounded-but-uncapped list scales linearly without breakage.
 *
 * The false-OOS list is bounded by the brand's OOS catalog (typically < 100 rows), so the extra
 * round trip for GMV is cheap and the result is cached in Redis anyway.
 *
 * `caseSize` is hydrated from the product's `minimumInStockLevel = max(unitMultiplier,
 * minOrderQuantity)` so the downstream `availableQuantity < caseSize` gate correctly treats
 * MOQ / unit-multiplier products as OOS unless the external inventory clears that threshold.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class RealFalseOosDetectionDataLoader @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
) : FalseOosDetectionService.DataLoader {

    override fun findOosProductsForBrand(brandToken: Token<BRAND>, excludeDormant: Boolean): List<OosProduct> {
        // Read from primary (not replica) so the exclusion lookup is read-after-write safe.
        // FalseOosExclusionService invalidates the detection result cache on every exclusion write,
        // but a near-immediate cache-miss read served from a lagging replica would otherwise
        // re-populate the cache with stale exclusion data for up to the cache TTL.
        return transactor.callPrimaryReadOnly { session ->
            val candidates = CatalogProductOosCandidateQueries.findOosCandidates(session, brandToken, excludeDormant)
            if (candidates.isEmpty()) return@callPrimaryReadOnly listOf()

            val prepackProductTokens = CatalogProductOosCandidateQueries.findProductTokensWithPrepacks(
                session = session,
                productTokens = candidates.mapToSet { it.productToken },
            )

            val now = clock.currentDateTime()
            val nonPrepackCandidates = candidates.filterNot { it.productToken in prepackProductTokens }
            if (nonPrepackCandidates.isEmpty()) return@callPrimaryReadOnly listOf()

            val activelyExcludedTokens = FalseOosProductOptionExclusionQueries.findByKeys(
                session = session,
                keys = nonPrepackCandidates.map {
                    BrandProductOptionExclusionKey(brandToken, it.productOptionToken)
                },
            )
                .filter { it.isActivelyExcludedAt(now) }
                .mapToSet { it.productOptionToken }

            val eligible = nonPrepackCandidates.filterNot { it.productOptionToken in activelyExcludedTokens }
            if (eligible.isEmpty()) return@callPrimaryReadOnly listOf()

            val eligibleTokens = eligible.map { it.productOptionToken }
            val gmvByOption = CatalogProductOosCandidateQueries.findLast180DGmvByOption(session, eligibleTokens)

            // No functional cap here — the DB safety bound at step 1 (OOS_CANDIDATE_FETCH_SAFETY_LIMIT)
            // is the only hard limit. The Catalog Connect path resolves in-stock by Faire option token
            // against the WebBridge ES index, and the Shopify path chunks its inventory RPC at 500
            // options per request, so a bounded-but-uncapped list scales linearly without breakage.
            eligible
                .sortedByDescending { gmvByOption[it.productOptionToken] ?: 0.0 }
                .map { candidate ->
                    OosProduct(
                        productToken = candidate.productToken,
                        productOptionToken = candidate.productOptionToken,
                        productName = candidate.productName,
                        productOptionName = candidate.productOptionName,
                        last180DGmv = gmvByOption[candidate.productOptionToken] ?: 0.0,
                        caseSize = candidate.minimumInStockLevel,
                    )
                }
        }
    }
}

/**
 * An exclusion row is *active* (and so the option is hidden from the banner) when it is either
 *  - within the current 30d/90d resurfacing cadence (`now < lastExcludedAt`), or
 *  - past the 1-year permanent-suppression boundary (`firstExcludedAt + 1y <= now`).
 *
 * Otherwise the cadence has elapsed and the option is allowed to resurface.
 */
private fun DbFalseOosProductOptionExclusion.isActivelyExcludedAt(now: DateTime): Boolean {
    val permanentlySuppressed = FalseOosPermanentSuppressionEvaluator.isPermanentlySuppressed(firstExcludedAt, now)
    val withinCadence = now.isBefore(lastExcludedAt)
    return permanentlySuppressed || withinCadence
}
