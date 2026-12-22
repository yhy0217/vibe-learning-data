package com.faire.catalogs.pricing_parity.msrp_review
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewAudit
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItem
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemProductOption
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewAuditQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewAuditQueries.BrandAuditTokenAndState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemProductOptionQueries
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemProductOptionQueries.ReviewItemProductOptionWithProductUniversePrice
import com.faire.catalogs.persistence.pricing_parity.msrp_review.queries.MsrpReviewItemQueries
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSellerRelationship
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.pricing_parity.mispricing.service.ProductOptionRetailPriceFetcher
import com.faire.catalogs.pricing_parity.msrp_review.service.MsrpReviewCandidatePrice
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.mapToSet
import com.faire.core.cache.WireAdapter
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.proto.data.FaireMoney
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewItem
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewItemProductOption
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

/** Shared builders and mockk stubs for MSRP-review tests under `com.faire.catalogs.pricing`. */
internal object MsrpReviewTestFixtures {
    const val USD: String = "USD"
    val MSRP_TEN: FaireMoney = FaireMoney(amountCents = 1_000L, currency = USD)
    val MSRP_TWELVE: FaireMoney = FaireMoney(amountCents = 1_200L, currency = USD)
    val FAIRE_PRICE: FaireMoney = FaireMoney(amountCents = 800L, currency = USD)

    /** Builds an `MsrpReviewCandidatePrice` with a freshly generated price token. */
    fun buildMsrpReviewCandidatePrice(
        brand: Token<BRAND>,
        product: Token<PRODUCT>,
        option: Token<PRODUCT_OPTION>,
        referenceMsrp: FaireMoney = MSRP_TEN,
        capturedAt: DateTime = DateTime(0L),
    ): MsrpReviewCandidatePrice = MsrpReviewCandidatePrice(
        priceToken = Token.generate(),
        productOptionToken = option,
        productToken = product,
        brandToken = brand,
        referenceMsrp = referenceMsrp,
        capturedAt = capturedAt,
    )

    /**
     * Builds a `ReviewItemProductOptionWithProductUniversePrice` row of the shape returned by
     * the assigner's persistence lookups, mirroring a join between a review-item product option
     * and its underlying product-universe price.
     */
    fun buildReviewItemProductOptionWithProductUniversePrice(
        brand: Token<BRAND>,
        audit: Token<MSRP_REVIEW_AUDIT>,
        review: Token<MSRP_REVIEW_ITEM>,
        option: Token<PRODUCT_OPTION>,
        product: Token<PRODUCT>,
        referenceMsrp: FaireMoney,
    ): ReviewItemProductOptionWithProductUniversePrice = ReviewItemProductOptionWithProductUniversePrice(
        brandToken = brand,
        auditToken = audit,
        reviewItemToken = review,
        productOptionToken = option,
        productToken = product,
        referenceMsrpMinor = referenceMsrp.amountCents!!,
        referenceMsrpCurrency = CurrencyUnit.of(referenceMsrp.currency!!),
    )

    /**
     * Stubs the active-audit lookup so the given brand has exactly one active audit with the
     * given token and state. Requires `mockkObject(MsrpReviewAuditQueries)` to be in effect.
     */
    fun stubBrandHasSingleActiveAudit(
        session: ReadSession,
        brand: Token<BRAND>,
        audit: Token<MSRP_REVIEW_AUDIT>,
        state: MsrpReviewAuditState,
    ) {
        every {
            MsrpReviewAuditQueries.findAuditTokensByBrandsAndStates(
                session = session,
                brandTokens = setOf(brand),
                states = MsrpReviewAuditState.ACTIVE_STATES,
            )
        } returns mapOf(brand to listOf(BrandAuditTokenAndState(brand, audit, state)))
    }

    /**
     * Stubs the active-audit lookup so the given brand has no active audits. Requires
     * `mockkObject(MsrpReviewAuditQueries)` to be in effect.
     */
    fun stubBrandHasNoActiveAudit(
        session: ReadSession,
        brand: Token<BRAND>,
    ) {
        every {
            MsrpReviewAuditQueries.findAuditTokensByBrandsAndStates(
                session = session,
                brandTokens = setOf(brand),
                states = MsrpReviewAuditState.ACTIVE_STATES,
            )
        } returns mapOf()
    }

    /**
     * Stubs both review-option lookups (the per-review representative-token query and the
     * option-keyed full-row query) to behave as if [rows] are the only review options on
     * [audit] for [products]. The representative-token query returns one option per review
     * (`MIN(productOptionToken)`); the full-row query returns the subset of [rows] whose
     * option tokens were actually requested. Requires
     * `mockkObject(MsrpReviewItemProductOptionQueries)` to be in effect.
     */
    fun stubReviewOptionsForActiveAudit(
        session: ReadSession,
        audit: Token<MSRP_REVIEW_AUDIT>,
        products: Set<Token<PRODUCT>>,
        rows: List<ReviewItemProductOptionWithProductUniversePrice>,
    ) {
        val representatives = rows
            .groupBy { it.reviewItemToken }
            .values
            .mapToSet { reviewRows -> reviewRows.minBy { it.productOptionToken }.productOptionToken }
        every {
            MsrpReviewItemProductOptionQueries.findRepresentativeOptionTokensPerProductReviewItem(
                session = session,
                auditTokens = setOf(audit),
                productTokens = products,
            )
        } returns representatives
        every {
            MsrpReviewItemProductOptionQueries.findWithProductUniversePriceByAuditsAndOptionTokens(
                session = session,
                auditTokens = setOf(audit),
                productOptionTokens = any(),
            )
        } answers {
            val requestedOptions = arg<Set<Token<PRODUCT_OPTION>>>(2)
            rows.filter { it.productOptionToken in requestedOptions }
        }
    }

    /**
     * Stubs both review-option lookups to return empty when no reviewable audit exists for the
     * candidate's brand (the assigner filters non-reviewable audits out, so the lookups are
     * issued with an empty audit-token set). Requires
     * `mockkObject(MsrpReviewItemProductOptionQueries)` to be in effect.
     */
    fun stubNoReviewOptionsWhenNoReviewableAudit(
        session: ReadSession,
        products: Set<Token<PRODUCT>>,
    ) {
        every {
            MsrpReviewItemProductOptionQueries.findRepresentativeOptionTokensPerProductReviewItem(
                session = session,
                auditTokens = setOf(),
                productTokens = products,
            )
        } returns setOf()
        every {
            MsrpReviewItemProductOptionQueries.findWithProductUniversePriceByAuditsAndOptionTokens(
                session = session,
                auditTokens = setOf(),
                productOptionTokens = any(),
            )
        } returns listOf()
    }

    /**
     * Stubs [retailPriceFetcher] so that requesting Faire retail prices for [options] returns
     * [prices].
     */
    fun stubFaireRetailPricesForOptions(
        retailPriceFetcher: ProductOptionRetailPriceFetcher,
        session: ReadSession,
        options: Set<Token<PRODUCT_OPTION>>,
        prices: Map<Token<PRODUCT_OPTION>, FaireMoney>,
    ) {
        every {
            retailPriceFetcher.findRetailPricesInBrandShopCurrencyByOptionTokens(
                session = session,
                productOptionTokens = options,
            )
        } returns prices
    }

    /**
     * Builds a mocked review item with a generated token and wires it through [wireAdapter].
     *
     * [writeSession] is a no-op here; it's present to satisfy the
     * `MustHaveTypedSessionWithDbEntity` detekt rule for helpers that return a DbEntity.
     */
    fun buildDbReviewItem(
        writeSession: WriteSession,
        wireAdapter: WireAdapter,
        auditToken: Token<MSRP_REVIEW_AUDIT>,
        dbAudit: DbMsrpReviewAudit,
    ): DbMsrpReviewItem {
        writeSession.hashCode()
        val itemToken = Token.generate<MSRP_REVIEW_ITEM>()
        val dbItem = mockk<DbMsrpReviewItem> {
            every { token } returns itemToken
            every { this@mockk.auditToken } returns auditToken
            every { audit } returns dbAudit
            every { initialReviewerToken } returns null
            every { qaReviewerToken } returns null
        }
        every { wireAdapter.toWire(dbItem) } returns MsrpReviewItem(token = itemToken.id)
        return dbItem
    }

    /**
     * Builds a mocked review-item product option with a generated option token and product-universe
     * price token, wired through [wireAdapter].
     *
     * [writeSession] is a no-op here; it's present to satisfy the
     * `MustHaveTypedSessionWithDbEntity` detekt rule for helpers that return a DbEntity.
     */
    fun buildDbReviewItemOption(
        writeSession: WriteSession,
        wireAdapter: WireAdapter,
        productToken: Token<PRODUCT>,
    ): DbMsrpReviewItemProductOption {
        writeSession.hashCode()
        val optionToken = Token.generate<PRODUCT_OPTION>()
        val priceToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>()
        val dbProductOption = mockk<DbCatalogProductOption> {
            every { this@mockk.productToken } returns productToken
        }
        val dbOption = mockk<DbMsrpReviewItemProductOption> {
            every { productOptionToken } returns optionToken
            every { productOption } returns dbProductOption
            every { productUniversePriceToken } returns priceToken
        }
        every { wireAdapter.toWire(dbOption) } returns MsrpReviewItemProductOption(
            productOptionToken = optionToken.id,
        )
        return dbOption
    }

    /**
     * Builds a mocked product-universe price row with the given token and capture source.
     *
     * [writeSession] is a no-op here; it's present to satisfy the
     * `MustHaveTypedSessionWithDbEntity` detekt rule for helpers that return a DbEntity.
     */
    fun buildProductUniversePriceMock(
        writeSession: WriteSession,
        token: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        source: ProductUniverseProductOptionPriceSource,
        sourceUrl: String? = null,
        sourceProductOptionName: String? = null,
        sellerRelationship: ProductUniverseProductOptionPriceSellerRelationship? = null,
    ): DbCatalogProductUniverseProductOptionPrice {
        writeSession.hashCode()
        return mockk {
            every { this@mockk.token } returns token
            every { this@mockk.source } returns source
            every { this@mockk.sourceUrl } returns sourceUrl
            every { this@mockk.sourceProductOptionName } returns sourceProductOptionName
            every { this@mockk.sellerRelationship } returns sellerRelationship
        }
    }

    /**
     * Stubs `ProductUniverseProductOptionPriceQueries.findByTokens` to return [prices].
     * Requires `mockkObject(ProductUniverseProductOptionPriceQueries)` to be in effect.
     */
    fun stubProductUniversePrices(
        session: ReadSession,
        vararg prices: DbCatalogProductUniverseProductOptionPrice,
    ) {
        every { ProductUniverseProductOptionPriceQueries.findByTokens(session, any()) } returns prices.toList()
    }

    fun withItemPriceSource(
        itemToken: Token<MSRP_REVIEW_ITEM>,
        vararg sources: ProductUniverseProductOptionPriceSource,
        block: () -> Unit,
    ) {
        mockkObject(MsrpReviewItemQueries, ProductUniverseProductOptionPriceQueries)
        try {
            val dbOptionsAndPrices = sources.map { source ->
                val priceToken = Token.generate<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>()
                val dbOption = mockk<DbMsrpReviewItemProductOption> {
                    every { productUniversePriceToken } returns priceToken
                }
                val dbPrice = mockk<DbCatalogProductUniverseProductOptionPrice> {
                    every { token } returns priceToken
                    every { this@mockk.source } returns source
                }
                dbOption to dbPrice
            }
            every { MsrpReviewItemQueries.fetchProductOptionsByTokens(any(), any()) } returns
                mapOf(itemToken to dbOptionsAndPrices.map { it.first })
            every { ProductUniverseProductOptionPriceQueries.findByTokens(any(), any()) } returns
                dbOptionsAndPrices.map { it.second }
            block()
        } finally {
            unmockkObject(MsrpReviewItemQueries, ProductUniverseProductOptionPriceQueries)
        }
    }
}
