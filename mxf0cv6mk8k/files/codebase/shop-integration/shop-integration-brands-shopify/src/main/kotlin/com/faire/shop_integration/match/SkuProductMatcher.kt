@file:Suppress("MustHaveTypedSessionWithDbEntity")

package com.faire.shop_integration.match

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.load
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.proto.data.Product
import com.faire.shop_integration.faire.brand.FaireBrandProductOptionQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import datadog.trace.api.Trace
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val EXCLUDED_LIFECYCLE_STATES = setOf(
    Product.LifecycleState.DRAFT,
    Product.LifecycleState.SOFT_DELETED,
)

/**
 * Computes which Faire brand product options correspond to which POS product options for a
 * given brand link, by intersecting their merchant-supplied SKUs.
 *
 * # What this is
 *
 * Faire integrates with brands' POS systems (Shopify Sales Channel) so the same
 * variant of a brand's product has parallel records on both sides: a Faire product option on
 * Faire's catalog and a POS product option on the brand's POS. Downstream sync flows —
 * inventory pushes, price syncs, content propagation, order conversion — need a stable
 * identity correspondence between the two so they can keep them aligned. SKU is the only
 * identifier the brand controls on both sides, so it is used as the join key.
 *
 * This class is the read-side of that pairing. Given a brand link, [findAllMatchedSkus]
 * returns the set of `(sku, faireOption, posOption)` tuples that should currently be
 * matched. The caller (`BrandProductOptionMatcher.replaceAllFaireBrandOptionMatches`) decides
 * what to write — create new match rows, transition existing UNMATCHED rows to MATCHED,
 * leave existing matches alone, etc.
 *
 * # Conservative SKU semantics
 *
 * A SKU is matched only when it appears exactly once on each side. If a brand has two Faire
 * options with SKU `"ABC"`, or two POS options with `"ABC"`, then `"ABC"` is excluded from
 * the result on both sides — the merchant's catalog is ambiguous, and silently picking one
 * would route the wrong product. Null and empty SKUs are skipped for the same reason.
 *
 * Lifecycle filtering: options or products in `DRAFT` or `SOFT_DELETED` state are excluded.
 * Those represent items the brand has not published or has retired; matching on them would
 * link an active POS variant to an inactive Faire record.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_LINKING)
internal class SkuProductMatcher @Inject internal constructor() {

    /**
     * Returns every distinct SKU touched by a batch of Faire-option changes.
     *
     * Both old and new SKU values are included because either bucket's uniqueness count may
     * have flipped: the option leaving an SKU bucket can make that bucket newly unique, and
     * the option arriving at a different SKU bucket can make that one newly duplicated. To
     * keep matches consistent we re-evaluate every SKU the change touched, in either
     * direction.
     */
    fun collectImpactedSkus(
        createdOptionSkus: Collection<String>,
        deletedOptionSkus: Collection<String>,
        updatedOptionSkusBefore: Collection<String>,
        updatedOptionSkusAfter: Collection<String>,
    ): Set<String> {
        val set = mutableSetOf<String>()
        set.addAll(createdOptionSkus)
        set.addAll(deletedOptionSkus)
        set.addAll(updatedOptionSkusBefore)
        set.addAll(updatedOptionSkusAfter)
        return set
    }

    /**
     * There's no way to tell if a product had a sku removed or the product with that sku was deleted
     * unless we track changes to those fields.
     *
     * Since that is a lot of state to track, we will simply recompute the matches every time, and
     * then apply the delta.
     *
     * Fetches the eligible Faire and POS options (excluding draft/soft-deleted products and
     * options, deleted POS options, and anything outside [skusToMatch] when provided) and hands
     * them to [SkuMatchResolver] to compute the actual pairing.
     *
     * @param brandLinkId - the brand link to match skus for
     * @param skusToMatch - if non-empty will only run matching for these skus
     *
     * @return a List of matched pairs, all the skus must be unique
     *
     */
    @Trace
    fun findAllMatchedSkus(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        skusToMatch: Set<String> = setOf(),
    ): List<MatchedPair> {
        return session.runSlowQuery {
            val dbBrandLink = session.load(brandLinkId)

            require(dbBrandLink.pos_link.posSource == SHOPIFY_SALES_CHANNEL_BRAND) {
                "SkuProductMatcher should only be called for brand integrations, not ${dbBrandLink.pos_link.posSource}"
            }

            if (!dbBrandLink.automaticProductMatching) return@runSlowQuery listOf()

            val posProductOptions = PosProductOptionQueries.findForSkuMatching(
                session = session,
                posLinkId = dbBrandLink.pos_link.id,
                skusToInclude = skusToMatch,
            )

            val faireProductOptions = FaireBrandProductOptionQueries.findForSkuMatching(
                session = session,
                brandToken = dbBrandLink.faire_brand.token,
                excludeOptionLifecycleStates = EXCLUDED_LIFECYCLE_STATES,
                excludeProductLifecycleStates = EXCLUDED_LIFECYCLE_STATES,
                skusToInclude = skusToMatch,
            )

            return@runSlowQuery SkuMatchResolver.resolve(posProductOptions, faireProductOptions)
        }
    }
}

/**
 * One row of [SkuProductMatcher.findAllMatchedSkus] output: a single Faire product option
 * paired with a single POS product option that share an unambiguous SKU.
 *
 * Invariants held by the producer:
 *   - [sku] is non-null, non-empty, and (within a single result list) appears at most once.
 *   - [faireOptionToken] refers to a non-DRAFT, non-SOFT_DELETED Faire option.
 *   - [posOptionId] refers to a non-deleted POS option on the same brand link's POS link.
 */
internal data class MatchedPair(
    val sku: String,
    val faireOptionToken: Token<PRODUCT_OPTION>,
    val posOptionId: Id<DbPosProductOption>,
)
