package com.faire.catalogs.pricing_parity.msrp_review
import com.faire.address.Country
import com.faire.brands.BrandEvent
import com.faire.catalogs.persistence.pricing_parity.MsrpReviewAuditTestHelper
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItem
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemProductOption
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewBrandMatchReason
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewInitialReviewBypassStatus
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewNoMatchReason
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewNoPriceReason
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.toCurrencyUnit
import com.faire.common.toToken
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.product.ProductBuilder
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductOption
import com.faire.proto.geo.GeoConstraint
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

private const val NON_CONFORMING_RETAIL_PRICE_CENTS = 2_000L

/**
 * Seeds a [MsrpReviewAuditState.REVIEWS_COMPLETED] audit whose items carry the four writeback
 * verdict shapes, each linked to a backing `REVIEW_REQUIRED` product-universe price row.
 */
internal data class MsrpReviewCompletedReviewOutputTestScenario(
    val brand: BrandEvent,
    val completedReviewOutput: CompletedReviewOutput,
) : TestScenario {
    internal data class CompletedReviewOutput(
        val auditToken: Token<MSRP_REVIEW_AUDIT>,
        val matchPriceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        val differsPriceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        val amazonDiffersPriceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        val noMatchPriceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        val noPricePriceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        val nullCrawlDiffersPriceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        val driftPendingPriceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        val driftInvalidPriceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        val egregiousPriceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        val bypassAutoVerifiedPriceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        val bypassAutoRejectedPriceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        val brandMatchFalseMatchPriceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        val brandMatchFalseDiffersPriceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        val retailConformance: RetailConformanceOutput,
        val initialReviewCompletedAt: DateTime,
        val qaReviewCompletedAt: DateTime,
        val observedDiffersPrice: FaireMoney,
    )

    internal data class RetailConformanceOutput(
        val verifiedConformingPriceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        val verifiedNonConformingPriceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        val autoVerifiedConformingPriceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
    )

    companion object {
        val MATCH_REFERENCE_MSRP = FaireMoney(amountCents = 1_000L, currency = "USD")
        val DIFFERS_REFERENCE_MSRP = FaireMoney(amountCents = 1_000L, currency = "USD")
        val OBSERVED_DIFFERS_PRICE = FaireMoney(amountCents = 1_500L, currency = "USD")
        val DRIFT_OBSERVED_PRICE = FaireMoney(amountCents = 1_500L, currency = "USD")
        val DRIFT_PENDING_REFERENCE_MSRP = FaireMoney(amountCents = 1_500L, currency = "USD")
        val DRIFT_INVALID_REFERENCE_MSRP = FaireMoney(amountCents = 1_000L, currency = "USD")
        const val DIFFERS_CANONICAL_CRAWL_TOKEN = "crawl_differs"
        const val AMAZON_DIFFERS_CANONICAL_CRAWL_TOKEN = "crawl_amazon_differs"
        const val EGREGIOUS_CANONICAL_CRAWL_TOKEN = "crawl_egregious"
        const val BRAND_MATCH_FALSE_DIFFERS_CANONICAL_CRAWL_TOKEN = "crawl_brand_match_false_differs"
        const val PAGE_OPTION_TOKEN = "page-option-token"
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val brandBuilderProvider: Provider<BrandBuilder>,
        private val auditTestHelper: MsrpReviewAuditTestHelper,
        private val itemFactory: DbMsrpReviewItem.Factory,
        private val reviewItemProductOptionFactory: DbMsrpReviewItemProductOption.Factory,
        private val priceFactory: DbCatalogProductUniverseProductOptionPrice.Factory,
        private val productBuilderProvider: Provider<ProductBuilder>,
        private val transactor: Transactor,
        private val clock: TestClock,
    ) : TestScenarioFactory<MsrpReviewCompletedReviewOutputTestScenario>() {
        override fun create(): MsrpReviewCompletedReviewOutputTestScenario {
            val brand = brandBuilderProvider.get().build()
            return MsrpReviewCompletedReviewOutputTestScenario(
                brand = brand,
                completedReviewOutput = createCompletedReviewOutput(brand.token),
            )
        }

        private fun createCompletedReviewOutput(brandToken: Token<BRAND>): CompletedReviewOutput {
            val now = clock.currentDateTime()
            val auditToken = auditTestHelper.createAudit(
                brandToken = brandToken,
                state = MsrpReviewAuditState.REVIEWS_COMPLETED,
                reviewsCompletedAt = now.minusHours(3),
            )

            val overPricedRetailPrices = listOf(
                ProductOption.Price(
                    geoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
                    wholesalePrice = moneyOf(1_000L, CurrencyUnit.USD),
                    retailPrice = moneyOf(2_000L, CurrencyUnit.USD),
                ),
            )
            val egregiousRetailPrices = listOf(
                ProductOption.Price(
                    geoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
                    wholesalePrice = moneyOf(1_000L, CurrencyUnit.USD),
                    retailPrice = moneyOf(3_000L, CurrencyUnit.USD),
                ),
            )
            val differsOption = buildProductOptionWithReplicatedRetailPrices(brandToken, overPricedRetailPrices)
            val amazonDiffersOption = buildProductOptionWithReplicatedRetailPrices(brandToken, overPricedRetailPrices)
            val nullCrawlOption = buildProductOptionWithReplicatedRetailPrices(brandToken, overPricedRetailPrices)
            val egregiousOption = buildProductOptionWithReplicatedRetailPrices(brandToken, egregiousRetailPrices)
            val brandMatchFalseDiffersOption = buildProductOptionWithReplicatedRetailPrices(brandToken, overPricedRetailPrices)
            val matchOption = buildProductOptionWithReplicatedRetailPrices(brandToken, overPricedRetailPrices)
            val driftOptionA = buildProductOptionWithReplicatedRetailPrices(brandToken, overPricedRetailPrices)
            val bypassAutoVerifiedOption = buildProductOptionWithReplicatedRetailPrices(brandToken, overPricedRetailPrices)
            val brandMatchFalseMatchOption = buildProductOptionWithReplicatedRetailPrices(brandToken, overPricedRetailPrices)
            val initialReviewCompletedAt = now.minusHours(2)
            val qaReviewCompletedAt = now.minusHours(1)
            val reviewedAsMatch = reviewedAtObservedPrice(MATCH_REFERENCE_MSRP, initialReviewCompletedAt, qaReviewCompletedAt)
            val reviewedAsDiffers =
                reviewedAtObservedPrice(OBSERVED_DIFFERS_PRICE, initialReviewCompletedAt, qaReviewCompletedAt)
            val retailConformance =
                createRetailConformanceOutput(brandToken, auditToken, initialReviewCompletedAt, qaReviewCompletedAt)

            return transactor.callPrimary { session ->
                val productToken = Token.generate<PRODUCT>()
                val noMatchOption = Token.generate<PRODUCT_OPTION>()
                val noPriceOption = Token.generate<PRODUCT_OPTION>()
                val driftOptionB = Token.generate<PRODUCT_OPTION>()
                val bypassAutoRejectedOption = Token.generate<PRODUCT_OPTION>()

                val matchPrice = seedReviewRequiredPrice(
                    session = session,
                    brandToken = brandToken,
                    productToken = productToken,
                    productOptionToken = matchOption,
                    referenceMsrp = MATCH_REFERENCE_MSRP,
                    canonicalCrawlToken = "crawl_match",
                )
                val differsPrice = seedReviewRequiredPrice(
                    session = session,
                    brandToken = brandToken,
                    productToken = productToken,
                    productOptionToken = differsOption,
                    referenceMsrp = DIFFERS_REFERENCE_MSRP,
                    canonicalCrawlToken = DIFFERS_CANONICAL_CRAWL_TOKEN,
                )
                val amazonDiffersPrice = seedReviewRequiredPrice(
                    session = session,
                    brandToken = brandToken,
                    productToken = productToken,
                    productOptionToken = amazonDiffersOption,
                    referenceMsrp = DIFFERS_REFERENCE_MSRP,
                    canonicalCrawlToken = AMAZON_DIFFERS_CANONICAL_CRAWL_TOKEN,
                    source = ProductUniverseProductOptionPriceSource.AMAZON,
                )
                val noMatchPrice = seedReviewRequiredPrice(
                    session = session,
                    brandToken = brandToken,
                    productToken = productToken,
                    productOptionToken = noMatchOption,
                    referenceMsrp = MATCH_REFERENCE_MSRP,
                    canonicalCrawlToken = "crawl_no_match",
                )
                val noPricePrice = seedReviewRequiredPrice(
                    session = session,
                    brandToken = brandToken,
                    productToken = productToken,
                    productOptionToken = noPriceOption,
                    referenceMsrp = MATCH_REFERENCE_MSRP,
                    canonicalCrawlToken = "crawl_no_price",
                )
                val nullCrawlDiffersPrice = seedReviewRequiredPrice(
                    session = session,
                    brandToken = brandToken,
                    productToken = productToken,
                    productOptionToken = nullCrawlOption,
                    referenceMsrp = DIFFERS_REFERENCE_MSRP,
                    canonicalCrawlToken = null,
                )
                val driftPendingPrice = seedReviewRequiredPrice(
                    session = session,
                    brandToken = brandToken,
                    productToken = productToken,
                    productOptionToken = driftOptionA,
                    referenceMsrp = DRIFT_PENDING_REFERENCE_MSRP,
                    canonicalCrawlToken = "crawl_drift_pending",
                )
                val driftInvalidPrice = seedReviewRequiredPrice(
                    session = session,
                    brandToken = brandToken,
                    productToken = productToken,
                    productOptionToken = driftOptionB,
                    referenceMsrp = DRIFT_INVALID_REFERENCE_MSRP,
                    canonicalCrawlToken = "crawl_drift_invalid",
                )
                val bypassAutoVerifiedPrice = seedReviewRequiredPrice(
                    session = session,
                    brandToken = brandToken,
                    productToken = productToken,
                    productOptionToken = bypassAutoVerifiedOption,
                    referenceMsrp = MATCH_REFERENCE_MSRP,
                    canonicalCrawlToken = "crawl_bypass_auto_verified",
                )
                val bypassAutoRejectedPrice = seedReviewRequiredPrice(
                    session = session,
                    brandToken = brandToken,
                    productToken = productToken,
                    productOptionToken = bypassAutoRejectedOption,
                    referenceMsrp = MATCH_REFERENCE_MSRP,
                    canonicalCrawlToken = "crawl_bypass_auto_rejected",
                )
                val brandMatchFalseMatchPrice = seedReviewRequiredPrice(
                    session = session,
                    brandToken = brandToken,
                    productToken = productToken,
                    productOptionToken = brandMatchFalseMatchOption,
                    referenceMsrp = MATCH_REFERENCE_MSRP,
                    canonicalCrawlToken = "crawl_brand_match_false_match",
                )
                val brandMatchFalseDiffersPrice = seedReviewRequiredPrice(
                    session = session,
                    brandToken = brandToken,
                    productToken = productToken,
                    productOptionToken = brandMatchFalseDiffersOption,
                    referenceMsrp = DIFFERS_REFERENCE_MSRP,
                    canonicalCrawlToken = BRAND_MATCH_FALSE_DIFFERS_CANONICAL_CRAWL_TOKEN,
                )

                linkItemToPrice(
                    session = session,
                    auditToken = auditToken,
                    productOptionToken = matchOption,
                    priceToken = matchPrice.token,
                    configureItem = reviewedAsMatch,
                )
                linkItemToPrice(
                    session = session,
                    auditToken = auditToken,
                    productOptionToken = differsOption,
                    priceToken = differsPrice.token,
                    configureItem = reviewedAsDiffers,
                )
                linkItemToPrice(
                    session = session,
                    auditToken = auditToken,
                    productOptionToken = amazonDiffersOption,
                    priceToken = amazonDiffersPrice.token,
                    configureItem = reviewedAsDiffers,
                )
                linkItemToPrice(
                    session = session,
                    auditToken = auditToken,
                    productOptionToken = noMatchOption,
                    priceToken = noMatchPrice.token,
                    configureItem = {
                        this.initialReviewCompletedAt = initialReviewCompletedAt
                        this.qaReviewCompletedAt = qaReviewCompletedAt
                        noMatchReason = MsrpReviewNoMatchReason.SKU
                    },
                )
                linkItemToPrice(
                    session = session,
                    auditToken = auditToken,
                    productOptionToken = noPriceOption,
                    priceToken = noPricePrice.token,
                    configureItem = {
                        this.initialReviewCompletedAt = initialReviewCompletedAt
                        this.qaReviewCompletedAt = qaReviewCompletedAt
                        noPriceReason = MsrpReviewNoPriceReason.PRICE_MISSING_FROM_SOURCE
                    },
                )
                linkItemToPrice(
                    session = session,
                    auditToken = auditToken,
                    productOptionToken = nullCrawlOption,
                    priceToken = nullCrawlDiffersPrice.token,
                    configureItem = reviewedAsDiffers,
                )
                val driftItemToken = itemFactory.create(session, auditToken).apply {
                    this.initialReviewCompletedAt = initialReviewCompletedAt
                    this.qaReviewCompletedAt = qaReviewCompletedAt
                    observedPriceMinor = DRIFT_OBSERVED_PRICE.amountCents
                    observedPriceCurrency = DRIFT_OBSERVED_PRICE.currency!!.toCurrencyUnit()
                    observedCaseSize = 1L
                }.token
                reviewItemProductOptionFactory.create(
                    session = session,
                    reviewItemToken = driftItemToken,
                    productOptionToken = driftOptionA,
                    productUniversePriceToken = driftPendingPrice.token,
                )
                reviewItemProductOptionFactory.create(
                    session = session,
                    reviewItemToken = driftItemToken,
                    productOptionToken = driftOptionB,
                    productUniversePriceToken = driftInvalidPrice.token,
                )

                val egregiousUniversePrice = seedReviewRequiredPrice(
                    session = session,
                    brandToken = brandToken,
                    productToken = productToken,
                    productOptionToken = egregiousOption,
                    referenceMsrp = DIFFERS_REFERENCE_MSRP,
                    canonicalCrawlToken = EGREGIOUS_CANONICAL_CRAWL_TOKEN,
                )
                linkItemToPrice(
                    session = session,
                    auditToken = auditToken,
                    productOptionToken = egregiousOption,
                    priceToken = egregiousUniversePrice.token,
                    configureItem = reviewedAsDiffers,
                )
                linkItemToPrice(
                    session = session,
                    auditToken = auditToken,
                    productOptionToken = bypassAutoVerifiedOption,
                    priceToken = bypassAutoVerifiedPrice.token,
                    configureItem = {
                        initialReviewBypassStatus = MsrpReviewInitialReviewBypassStatus.AUTO_VERIFIED
                    },
                )
                linkItemToPrice(
                    session = session,
                    auditToken = auditToken,
                    productOptionToken = bypassAutoRejectedOption,
                    priceToken = bypassAutoRejectedPrice.token,
                    configureItem = {
                        initialReviewBypassStatus = MsrpReviewInitialReviewBypassStatus.AUTO_REJECTED
                    },
                )
                linkItemToPrice(
                    session = session,
                    auditToken = auditToken,
                    productOptionToken = brandMatchFalseMatchOption,
                    priceToken = brandMatchFalseMatchPrice.token,
                    configureItem = {
                        this.initialReviewCompletedAt = initialReviewCompletedAt
                        this.qaReviewCompletedAt = qaReviewCompletedAt
                        observedPriceMinor = MATCH_REFERENCE_MSRP.amountCents
                        observedPriceCurrency = MATCH_REFERENCE_MSRP.currency!!.toCurrencyUnit()
                        observedCaseSize = 1L
                        brandMatchConfirmed = false
                        brandMatchReason = MsrpReviewBrandMatchReason.BRAND_MATCH_REASON_THIRD_PARTY
                    },
                )
                linkItemToPrice(
                    session = session,
                    auditToken = auditToken,
                    productOptionToken = brandMatchFalseDiffersOption,
                    priceToken = brandMatchFalseDiffersPrice.token,
                    configureItem = {
                        this.initialReviewCompletedAt = initialReviewCompletedAt
                        this.qaReviewCompletedAt = qaReviewCompletedAt
                        observedPriceMinor = OBSERVED_DIFFERS_PRICE.amountCents
                        observedPriceCurrency = OBSERVED_DIFFERS_PRICE.currency!!.toCurrencyUnit()
                        observedCaseSize = 1L
                        brandMatchConfirmed = false
                        brandMatchReason = MsrpReviewBrandMatchReason.BRAND_MATCH_REASON_THIRD_PARTY
                    },
                )

                CompletedReviewOutput(
                    auditToken = auditToken,
                    matchPriceToken = matchPrice.token,
                    differsPriceToken = differsPrice.token,
                    amazonDiffersPriceToken = amazonDiffersPrice.token,
                    noMatchPriceToken = noMatchPrice.token,
                    noPricePriceToken = noPricePrice.token,
                    nullCrawlDiffersPriceToken = nullCrawlDiffersPrice.token,
                    driftPendingPriceToken = driftPendingPrice.token,
                    driftInvalidPriceToken = driftInvalidPrice.token,
                    egregiousPriceToken = egregiousUniversePrice.token,
                    bypassAutoVerifiedPriceToken = bypassAutoVerifiedPrice.token,
                    bypassAutoRejectedPriceToken = bypassAutoRejectedPrice.token,
                    brandMatchFalseMatchPriceToken = brandMatchFalseMatchPrice.token,
                    brandMatchFalseDiffersPriceToken = brandMatchFalseDiffersPrice.token,
                    retailConformance = retailConformance,
                    initialReviewCompletedAt = initialReviewCompletedAt,
                    qaReviewCompletedAt = qaReviewCompletedAt,
                    observedDiffersPrice = OBSERVED_DIFFERS_PRICE,
                )
            }
        }

        private fun createRetailConformanceOutput(
            brandToken: Token<BRAND>,
            auditToken: Token<MSRP_REVIEW_AUDIT>,
            initialReviewCompletedAt: DateTime,
            qaReviewCompletedAt: DateTime,
        ): RetailConformanceOutput {
            val conformingRetailPrices = usdRetailPrices(MATCH_REFERENCE_MSRP.amountCents!!)
            val nonConformingRetailPrices = usdRetailPrices(NON_CONFORMING_RETAIL_PRICE_CENTS)
            val verifiedConformingOption = buildProductOptionWithReplicatedRetailPrices(brandToken, conformingRetailPrices)
            val verifiedNonConformingOption = buildProductOptionWithReplicatedRetailPrices(brandToken, nonConformingRetailPrices)
            val autoVerifiedConformingOption = buildProductOptionWithReplicatedRetailPrices(brandToken, conformingRetailPrices)
            val verifiedAsMatch = reviewedAtObservedPrice(MATCH_REFERENCE_MSRP, initialReviewCompletedAt, qaReviewCompletedAt)

            return transactor.callPrimary { session ->
                RetailConformanceOutput(
                    verifiedConformingPriceToken = seedLinkedMatchReferencePrice(
                        session = session,
                        brandToken = brandToken,
                        auditToken = auditToken,
                        productOptionToken = verifiedConformingOption,
                        canonicalCrawlToken = "crawl_verified_conforming_retail",
                        configureItem = verifiedAsMatch,
                    ),
                    verifiedNonConformingPriceToken = seedLinkedMatchReferencePrice(
                        session = session,
                        brandToken = brandToken,
                        auditToken = auditToken,
                        productOptionToken = verifiedNonConformingOption,
                        canonicalCrawlToken = "crawl_verified_non_conforming_retail",
                        configureItem = verifiedAsMatch,
                    ),
                    autoVerifiedConformingPriceToken = seedLinkedMatchReferencePrice(
                        session = session,
                        brandToken = brandToken,
                        auditToken = auditToken,
                        productOptionToken = autoVerifiedConformingOption,
                        canonicalCrawlToken = "crawl_auto_verified_conforming_retail",
                        configureItem = {
                            initialReviewBypassStatus = MsrpReviewInitialReviewBypassStatus.AUTO_VERIFIED
                        },
                    ),
                )
            }
        }

        private fun seedLinkedMatchReferencePrice(
            session: WriteSession,
            brandToken: Token<BRAND>,
            auditToken: Token<MSRP_REVIEW_AUDIT>,
            productOptionToken: Token<PRODUCT_OPTION>,
            canonicalCrawlToken: String,
            configureItem: DbMsrpReviewItem.() -> Unit,
        ): Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE> {
            val priceToken = seedReviewRequiredPrice(
                session = session,
                brandToken = brandToken,
                productToken = Token.generate(),
                productOptionToken = productOptionToken,
                referenceMsrp = MATCH_REFERENCE_MSRP,
                canonicalCrawlToken = canonicalCrawlToken,
            ).token
            linkItemToPrice(
                session = session,
                auditToken = auditToken,
                productOptionToken = productOptionToken,
                priceToken = priceToken,
                configureItem = configureItem,
            )
            return priceToken
        }

        private fun reviewedAtObservedPrice(
            observedPrice: FaireMoney,
            initialReviewCompletedAt: DateTime,
            qaReviewCompletedAt: DateTime,
        ): DbMsrpReviewItem.() -> Unit = {
            this.initialReviewCompletedAt = initialReviewCompletedAt
            this.qaReviewCompletedAt = qaReviewCompletedAt
            observedPriceMinor = observedPrice.amountCents
            observedPriceCurrency = observedPrice.currency!!.toCurrencyUnit()
            observedCaseSize = 1L
        }

        private fun usdRetailPrices(retailPriceCents: Long): List<ProductOption.Price> = listOf(
            ProductOption.Price(
                geoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
                wholesalePrice = moneyOf(retailPriceCents / 2, CurrencyUnit.USD),
                retailPrice = moneyOf(retailPriceCents, CurrencyUnit.USD),
            ),
        )

        private fun buildProductOptionWithReplicatedRetailPrices(
            brandToken: Token<BRAND>,
            prices: List<ProductOption.Price>,
        ): Token<PRODUCT_OPTION> {
            val product = productBuilderProvider.get()
                .setPrices(prices)
                .build(brandToken)
            return product.options.single().token!!.toToken()
        }

        private fun seedReviewRequiredPrice(
            session: WriteSession,
            brandToken: Token<BRAND>,
            productToken: Token<PRODUCT>,
            productOptionToken: Token<PRODUCT_OPTION>,
            referenceMsrp: FaireMoney,
            canonicalCrawlToken: String?,
            source: ProductUniverseProductOptionPriceSource = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
        ): DbCatalogProductUniverseProductOptionPrice {
            return priceFactory.create(
                session = session,
                productOptionToken = productOptionToken,
                productToken = productToken,
                brandToken = brandToken,
                referenceMsrp = referenceMsrp,
                source = source,
                pageOptionToken = PAGE_OPTION_TOKEN,
                canonicalCrawlToken = canonicalCrawlToken,
                capturedAt = clock.currentDateTime().minusDays(1),
                status = ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED,
            )
        }

        private fun linkItemToPrice(
            session: WriteSession,
            auditToken: Token<MSRP_REVIEW_AUDIT>,
            productOptionToken: Token<PRODUCT_OPTION>,
            priceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
            configureItem: DbMsrpReviewItem.() -> Unit,
        ) {
            val reviewItemToken = itemFactory.create(session, auditToken).apply(configureItem).token
            reviewItemProductOptionFactory.create(
                session = session,
                reviewItemToken = reviewItemToken,
                productOptionToken = productOptionToken,
                productUniversePriceToken = priceToken,
            )
        }
    }
}
