package com.faire.catalogs.pricing_parity.msrp_review.service
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItem
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewQaHoldReason
import com.faire.catalogs.pricing_parity.mispricing.service.ProductOptionRetailPriceFetcher
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewItemBulkUpdater.clearQaHoldReason
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewItemBulkUpdater.markItemsAsQaHoldRequired
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRICING_PARITY)

/**
 * Applies [MsrpReviewQaHoldResolver]'s per-item decision across a batch of just-submitted initial
 * review items and writes the result. Scoped to Amazon-sourced items only, using the caller's
 * already-built [MsrpReviewItemAmazonSourceResolver.AmazonSourceContext].
 *
 * Fetches the Faire retail price once for every Amazon-sourced option in the submit: a submit is
 * always single-brand ([MsrpReviewSubmissionValidator.validateInitialReviewItemsAreSubmittable]
 * requires every item to share one audit, and an audit has one brand), so a per-brand lookup
 * failure can only ever affect the whole batch, never just some of its items.
 *
 * Wired into [MsrpInitialReviewService.submitInitialReviewOfItems] only — QA submit is clear-only,
 * and the ops-edit path is not wired to this router.
 */
@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpReviewQaHoldRouter @Inject internal constructor(
    private val resolver: MsrpReviewQaHoldResolver,
    private val retailPriceFetcher: ProductOptionRetailPriceFetcher,
) {
    fun routeSubmittedItems(
        session: WriteSession,
        dbReviewItems: Collection<DbMsrpReviewItem>,
        amazonSourceContext: Lazy<MsrpReviewItemAmazonSourceResolver.AmazonSourceContext>,
    ) {
        val context = amazonSourceContext.value
        val amazonSourcedTokens = context.amazonSourcedItemTokens()
        if (amazonSourcedTokens.isEmpty()) return

        val amazonSourcedOptionTokens = dbReviewItems
            .filter { it.token in amazonSourcedTokens }
            .flatMap { context.optionsByItemToken[it.token].orEmpty() }
            .mapToSet { it.productOptionToken }
        val retailPriceLookup = fetchRetailPriceLookup(session, amazonSourcedOptionTokens)

        val toHold = mutableListOf<Token<MSRP_REVIEW_ITEM>>()
        val toClear = mutableListOf<Token<MSRP_REVIEW_ITEM>>()
        for (dbItem in dbReviewItems) {
            if (dbItem.token !in amazonSourcedTokens) continue

            val optionPricings = context.optionsByItemToken[dbItem.token].orEmpty().map { option ->
                MsrpReviewQaHoldResolver.OptionPricing(
                    productOptionToken = option.productOptionToken,
                    referenceMsrp = context.priceByToken[option.productUniversePriceToken]?.referenceMsrp,
                )
            }
            val decision = resolver.resolve(
                item = dbItem.toReviewedItem(),
                isAmazonSourced = true,
                options = optionPricings,
                retailPriceLookup = retailPriceLookup,
            )
            when (decision) {
                MsrpReviewQaHoldResolver.Decision.Hold -> toHold += dbItem.token
                MsrpReviewQaHoldResolver.Decision.Clear -> toClear += dbItem.token
                MsrpReviewQaHoldResolver.Decision.NoChange -> {}
            }
        }

        if (toHold.isNotEmpty()) {
            markItemsAsQaHoldRequired(session, toHold, MsrpReviewQaHoldReason.BRAND_MATCH_NOT_CONFIRMED)
        }
        if (toClear.isNotEmpty()) {
            clearQaHoldReason(session, toClear)
        }
    }

    private fun fetchRetailPriceLookup(
        session: WriteSession,
        optionTokens: Set<Token<PRODUCT_OPTION>>,
    ): MsrpReviewQaHoldResolver.RetailPriceLookup = try {
        MsrpReviewQaHoldResolver.RetailPriceLookup.Available(
            retailPriceFetcher.findRetailPricesInBrandShopCurrencyByOptionTokens(
                session = session,
                productOptionTokens = optionTokens,
            ),
        )
    } catch (e: RuntimeException) {
        logger.warn(
            e,
            "msrp_review_qa_hold_retail_price_lookup_failed",
            mapOf("optionCount" to optionTokens.size),
        )
        MsrpReviewQaHoldResolver.RetailPriceLookup.Unavailable
    }

    private fun DbMsrpReviewItem.toReviewedItem(): MsrpReviewQaHoldResolver.ReviewedItem =
        MsrpReviewQaHoldResolver.ReviewedItem(
            token = token,
            isEscalated = isCurrentlyEscalated(),
            brandMatchConfirmed = brandMatchConfirmed,
            brandMatchReason = brandMatchReason,
            noMatchReason = noMatchReason,
            noPriceReason = noPriceReason,
            observedPrice = observedPrice(),
            observedCaseSize = observedCaseSize,
            initialReviewBypassStatus = initialReviewBypassStatus,
        )
}
