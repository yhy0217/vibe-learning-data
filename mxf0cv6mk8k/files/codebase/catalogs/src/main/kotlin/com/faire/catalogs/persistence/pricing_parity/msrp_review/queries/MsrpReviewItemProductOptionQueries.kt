package com.faire.catalogs.persistence.pricing_parity.msrp_review.queries
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemProductOption
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemProductOptionTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.FaireMoney
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.project.YawnProjections
import org.joda.money.CurrencyUnit

@TagProductArea(ProductArea.PRICING_PARITY)
object MsrpReviewItemProductOptionQueries {
    /**
     * The single product option chosen to represent each review item's price grouping for the
     * given audits and products.
     *
     * Only one option per review is fetched on purpose: review items on an active audit group
     * options that share the same Faire-side retail price and reference MSRP, so any one option
     * carries the same price as the rest. Fetching all of them just to compute a single
     * grouping key per review wastes scan rows on options the assigner will never read. The
     * deterministic `MIN(productOptionToken)` pick keeps the same option chosen across runs.
     *
     * Returns an empty set without issuing SQL when [auditTokens] or [productTokens] is empty.
     */
    fun findRepresentativeOptionTokensPerProductReviewItem(
        session: ReadSession,
        auditTokens: Set<Token<MSRP_REVIEW_AUDIT>>,
        productTokens: Set<Token<PRODUCT>>,
    ): Set<Token<PRODUCT_OPTION>> {
        if (auditTokens.isEmpty() || productTokens.isEmpty()) return setOf()
        return session.createYawnProjectedCriteria(DbMsrpReviewItemProductOptionTable) { itemOptions ->
            val reviewItem = join(itemOptions.reviewItem)
            val price = join(itemOptions.productUniversePrice)
            addIn(reviewItem.auditToken, auditTokens)
            addIn(price.productToken, productTokens)
            project(
                MsrpReviewItemProductOptionQueries_RepresentativeOptionTokenProjection.create(
                    reviewItemToken = YawnProjections.groupBy(itemOptions.cid.reviewItemToken),
                    productToken = YawnProjections.groupBy(price.productToken),
                    productOptionToken = YawnProjections.min(itemOptions.cid.productOptionToken),
                ),
            )
        }.list().mapToSet { it.productOptionToken }
    }

    /**
     * Every [DbMsrpReviewItemProductOption] under any audit in [auditTokens] whose option is in
     * [productOptionTokens], projected with its owning brand and audit tokens, the parent
     * review item's token, and the product token / reference MSRP from the underlying
     * product-universe price. Empty input short-circuits to an empty list.
     */
    fun findWithProductUniversePriceByAuditsAndOptionTokens(
        session: ReadSession,
        auditTokens: Set<Token<MSRP_REVIEW_AUDIT>>,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): List<ReviewItemProductOptionWithProductUniversePrice> {
        if (auditTokens.isEmpty() || productOptionTokens.isEmpty()) return listOf()
        return session.createYawnProjectedCriteria(DbMsrpReviewItemProductOptionTable) { itemOptions ->
            val reviewItem = join(itemOptions.reviewItem)
            val audit = join(reviewItem.audit)
            val price = join(itemOptions.productUniversePrice)
            addIn(reviewItem.auditToken, auditTokens)
            addIn(itemOptions.cid.productOptionToken, productOptionTokens)
            project(
                MsrpReviewItemProductOptionQueries_ReviewItemProductOptionWithProductUniversePriceProjection.create(
                    brandToken = audit.brandToken,
                    auditToken = reviewItem.auditToken,
                    reviewItemToken = itemOptions.cid.reviewItemToken,
                    productOptionToken = itemOptions.cid.productOptionToken,
                    productToken = price.productToken,
                    referenceMsrpMinor = price.referenceMsrpMinor,
                    referenceMsrpCurrency = price.currency,
                ),
            )
        }.list()
    }

    /**
     * Every [DbMsrpReviewItemProductOption] whose composite key is in the cartesian product of
     * [reviewItemTokens] × [productOptionTokens]. Callers narrow further in memory via the
     * composite-key map. Empty input short-circuits to an empty list.
     */
    fun findByReviewItemsAndOptions(
        session: ReadSession,
        reviewItemTokens: Set<Token<MSRP_REVIEW_ITEM>>,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): List<DbMsrpReviewItemProductOption> {
        if (reviewItemTokens.isEmpty() || productOptionTokens.isEmpty()) return listOf()
        return session.createYawnCriteria(DbMsrpReviewItemProductOptionTable) { itemOptions ->
            addIn(itemOptions.cid.reviewItemToken, reviewItemTokens)
            addIn(itemOptions.cid.productOptionToken, productOptionTokens)
        }.list()
    }

    fun findByProductUniversePriceToken(
        session: ReadSession,
        productUniversePriceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
    ): DbMsrpReviewItemProductOption? {
        return session.createYawnCriteria(DbMsrpReviewItemProductOptionTable) { itemOptions ->
            addEq(itemOptions.productUniversePriceToken, productUniversePriceToken)
        }.uniqueResult()
    }

    fun findProductUniversePriceTokensByReviewItem(
        session: ReadSession,
        reviewItemToken: Token<MSRP_REVIEW_ITEM>,
    ): Set<Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>> {
        return session.createYawnProjectedCriteria(DbMsrpReviewItemProductOptionTable) { itemOptions ->
            addEq(itemOptions.cid.reviewItemToken, reviewItemToken)
            project(itemOptions.productUniversePriceToken)
        }.set()
    }

    @YawnProjection
    data class RepresentativeOptionToken(
        val reviewItemToken: Token<MSRP_REVIEW_ITEM>,
        val productToken: Token<PRODUCT>,
        val productOptionToken: Token<PRODUCT_OPTION>,
    )

    @YawnProjection
    data class ReviewItemProductOptionWithProductUniversePrice(
        val brandToken: Token<BRAND>,
        val auditToken: Token<MSRP_REVIEW_AUDIT>,
        val reviewItemToken: Token<MSRP_REVIEW_ITEM>,
        val productOptionToken: Token<PRODUCT_OPTION>,
        val productToken: Token<PRODUCT>,
        val referenceMsrpMinor: Long,
        val referenceMsrpCurrency: CurrencyUnit,
    ) {
        /**
         * Reconstructed [FaireMoney] from the projected scalar pair, mirroring
         * `DbCatalogProductUniverseProductOptionPrice.referenceMsrp`.
         */
        val referenceMsrp: FaireMoney
            get() = FaireMoney(amountCents = referenceMsrpMinor, currency = referenceMsrpCurrency.code)
    }
}
