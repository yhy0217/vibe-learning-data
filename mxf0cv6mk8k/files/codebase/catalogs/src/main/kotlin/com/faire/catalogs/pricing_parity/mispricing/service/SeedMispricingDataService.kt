package com.faire.catalogs.pricing_parity.mispricing.service
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.queries.ProductUniverseProductOptionPriceQueries
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.settings.PricingResolutionSettings.PENDING_PRICE_LOOKBACK_DAYS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.proto.data.product.pricing.SeedMispricingDataResponse
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import kotlin.random.Random

@Singleton
@TagProductArea(ProductArea.PRICING_PARITY)
internal class SeedMispricingDataService @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val settings: Settings,
    private val productUniverseProductOptionPriceFactory: DbCatalogProductUniverseProductOptionPrice.Factory,
) {
    /**
     * Inserts up to [count] `product_universe_product_option_prices` rows for the
     * brand's **published** product options that have a non-deleted option price row in the brand's
     * shop currency with a retail price set.
     * Options without an active retail price in that currency are filtered out at the DB query layer so they are
     * never considered as seed candidates.
     *
     * Each row: `status = [status]` (defaults to PENDING), `is_egregious = true` for the first
     * [egregiousCount] created rows,
     * `ready_for_actions_at = [readyForActionsAt]` (defaults to now), `source = [source]` (defaults to
     * BRAND_WEBSITE), `source_url` derived from [source] (brand website, Amazon, or Shopify-style URLs),
     * `canonical_crawl_token = mispricing_seed_<epochMillis>` for this invocation, `ranking_score` uniform in `[0, 1)`,
     * `issue_type = [issueType]` (defaults to OVERPRICED), and `reference_msrp_minor` relative to that option's current
     * shop-currency retail minor amount: 50% for [ProductUniverseProductOptionPriceIssueType.OVERPRICED], 200% for
     * [ProductUniverseProductOptionPriceIssueType.UNDERPRICED]. The seeded issue currency matches the brand's
     * shop currency.
     *
     * `captured_at` split (after the requested count cap, stable option order):
     * - ~10% (rounded) of rows: exactly [MispricingSeedDistribution.EXPIRED_CAPTURE_DAYS_AGO] days before `now`.
     * - the rest: uniform random in the last [MispricingSeedDistribution.RECENT_CAPTURE_LOOKBACK_DAYS] days up to `now`.
     *
     * When [skipOptionsWithExistingIssues] is true, options that already have issue rows matching
     * [existingIssueStatusCriteria] within [PENDING_PRICE_LOOKBACK_DAYS] are excluded before the
     * count cap is applied. An empty [existingIssueStatusCriteria] matches rows of any status.
     *
     * Uses [BrandQueries.findByToken] so a missing brand surfaces as the standard not-found exception.
     */
    @Deprecated("Use SeedMsrpViolationsService through POST /api/catalogs/internal/seed-msrp-violations instead.")
    fun buildSeedPreview(
        brandToken: Token<BRAND>,
        status: ProductUniverseProductOptionPriceStatus = ProductUniverseProductOptionPriceStatus.PENDING,
        count: Int = MispricingSeedDistribution.MAX_OPTIONS,
        egregiousCount: Int = 0,
        readyForActionsAt: DateTime? = null,
        issueType: ProductUniverseProductOptionPriceIssueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
        skipOptionsWithExistingIssues: Boolean = true,
        existingIssueStatusCriteria: Set<ProductUniverseProductOptionPriceStatus> = setOf(),
        source: ProductUniverseProductOptionPriceSource = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
    ): SeedMispricingDataResponse {
        val now = clock.currentDateTime()
        val random = Random.Default
        val resolvedReadyForActionsAt = readyForActionsAt ?: now

        return transactor.callPrimary { session ->
            val shopCurrency = BrandQueries.findByToken(session, brandToken).shopCurrency

            val allOptionTokens = MispricingSeedOptionQueries.findSeedableOptionTokens(
                session = session,
                brandToken = brandToken,
                shopCurrency = shopCurrency,
                maxResults = null,
            )

            val seedCandidateOptionTokens = if (skipOptionsWithExistingIssues) {
                val capturedAtCutoff = now.minusDays(settings.get(PENDING_PRICE_LOOKBACK_DAYS).toInt())
                val optionTokensWithExistingIssues =
                    ProductUniverseProductOptionPriceQueries.findProductOptionTokensWithIssuesInLookback(
                        session = session,
                        brandToken = brandToken,
                        capturedAtCutoff = capturedAtCutoff,
                        statuses = existingIssueStatusCriteria,
                    )
                allOptionTokens.filter { it !in optionTokensWithExistingIssues }
            } else {
                allOptionTokens
            }

            val buckets = MispricingSeedDistribution.optionBucketsForSeed(
                allTokens = seedCandidateOptionTokens,
                count = count,
            )
            val canonicalCrawlToken = MispricingSeedDistribution.canonicalCrawlTokenForRun(now)

            var inserted = 0
            val productOptionTokenIds = mutableListOf<String>()

            for (optionToken in buckets.expiredCapturedAtTokens) {
                if (seedOneOption(
                        session = session,
                        brandToken = brandToken,
                        optionToken = optionToken,
                        shopCurrency = shopCurrency,
                        random = random,
                        canonicalCrawlToken = canonicalCrawlToken,
                        capturedAt = MispricingSeedDistribution.capturedAtForExpiredBucket(now),
                        status = status,
                        isEgregious = inserted < egregiousCount,
                        readyForActionsAt = resolvedReadyForActionsAt,
                        issueType = issueType,
                        source = source,
                        productOptionTokenIds = productOptionTokenIds,
                    )
                ) {
                    inserted++
                }
            }
            for (optionToken in buckets.recentCapturedAtTokens) {
                if (seedOneOption(
                        session = session,
                        brandToken = brandToken,
                        optionToken = optionToken,
                        shopCurrency = shopCurrency,
                        random = random,
                        canonicalCrawlToken = canonicalCrawlToken,
                        capturedAt = MispricingSeedDistribution.capturedAtForRecentBucket(now, random),
                        status = status,
                        isEgregious = inserted < egregiousCount,
                        readyForActionsAt = resolvedReadyForActionsAt,
                        issueType = issueType,
                        source = source,
                        productOptionTokenIds = productOptionTokenIds,
                    )
                ) {
                    inserted++
                }
            }

            SeedMispricingDataResponse(
                recordsCreated = inserted,
                productOptionTokens = productOptionTokenIds,
            )
        }
    }

    /**
     * @return true if a row was inserted for this option.
     */
    private fun seedOneOption(
        session: WriteSession,
        brandToken: Token<BRAND>,
        optionToken: Token<PRODUCT_OPTION>,
        shopCurrency: CurrencyUnit,
        random: Random,
        canonicalCrawlToken: String,
        capturedAt: DateTime,
        status: ProductUniverseProductOptionPriceStatus,
        isEgregious: Boolean,
        readyForActionsAt: DateTime,
        issueType: ProductUniverseProductOptionPriceIssueType,
        source: ProductUniverseProductOptionPriceSource,
        productOptionTokenIds: MutableList<String>,
    ): Boolean {
        val dbOption = ProductOptionQueries.findByToken(session, optionToken)
        val dbPrice = dbOption.prices.firstOrNull {
            it.retailPriceCents != null && it.currency == shopCurrency
        } ?: return false

        productOptionTokenIds.add(optionToken.id)

        insertSeedRow(
            session = session,
            productOptionToken = optionToken,
            productToken = dbOption.productToken,
            brandToken = brandToken,
            retailMinor = dbPrice.retailPriceCents!!,
            currencyCode = shopCurrency.code,
            capturedAt = capturedAt,
            random = random,
            canonicalCrawlToken = canonicalCrawlToken,
            status = status,
            isEgregious = isEgregious,
            readyForActionsAt = readyForActionsAt,
            issueType = issueType,
            source = source,
        )
        return true
    }

    private fun insertSeedRow(
        session: WriteSession,
        productOptionToken: Token<PRODUCT_OPTION>,
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        retailMinor: Long,
        currencyCode: String,
        capturedAt: DateTime,
        random: Random,
        canonicalCrawlToken: String,
        status: ProductUniverseProductOptionPriceStatus,
        isEgregious: Boolean,
        readyForActionsAt: DateTime,
        issueType: ProductUniverseProductOptionPriceIssueType,
        source: ProductUniverseProductOptionPriceSource,
    ) {
        val referenceMsrp = MispricingSeedDistribution.referenceMsrpFromRetail(
            retailMinor = retailMinor,
            currencyCode = currencyCode,
            issueType = issueType,
        )

        val capturedAtUtc = capturedAt.withZone(DateTimeZone.UTC)
        val rankingScore = random.nextDouble()
        val sourceUrl = MispricingSeedDistribution.sourceUrlForSeed(source, random)

        productUniverseProductOptionPriceFactory.create(
            session = session,
            productOptionToken = productOptionToken,
            productToken = productToken,
            brandToken = brandToken,
            referenceMsrp = referenceMsrp,
            source = source,
            issueType = issueType,
            pageOptionToken = null,
            canonicalCrawlToken = canonicalCrawlToken,
            capturedAt = capturedAtUtc,
            status = status,
            rankingScore = rankingScore,
            isEgregious = isEgregious,
            readyForActionsAt = readyForActionsAt.withZone(DateTimeZone.UTC),
            sourceUrl = sourceUrl,
        )
    }
}
