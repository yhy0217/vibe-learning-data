package com.faire.catalogs.pricing_parity.mispricing.service
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.proto.data.FaireMoney
import org.joda.time.DateTime
import kotlin.math.roundToInt
import kotlin.random.Random

private const val BRAND_WEBSITE_SOURCE_URL_PREFIX = "https://example.com/product/"
private const val AMAZON_SOURCE_URL_PREFIX = "https://www.amazon.com/dp/B0"
private const val SHOPIFY_SOURCE_URL_PREFIX = "https://example.myshopify.com/products/"
private const val AMAZON_ASIN_SUFFIX_LENGTH = 8
private const val AMAZON_ASIN_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"

/**
 * Selected tokens split by intended `captured_at` bucket for seed rows.
 */
internal data class MispricingSeedOptionBuckets(
    /**
     * Options whose seed row uses `captured_at` uniformly in the last
     * [MispricingSeedDistribution.RECENT_CAPTURE_LOOKBACK_DAYS] days (up to `now`).
     */
    val recentCapturedAtTokens: List<Token<PRODUCT_OPTION>>,
    /**
     * Options whose seed row uses `captured_at` exactly
     * [MispricingSeedDistribution.EXPIRED_CAPTURE_DAYS_AGO] days before `now`.
     */
    val expiredCapturedAtTokens: List<Token<PRODUCT_OPTION>>,
)

internal object MispricingSeedDistribution {
    const val MAX_OPTIONS = 120
    const val RECENT_CAPTURE_LOOKBACK_DAYS = 20
    const val EXPIRED_CAPTURE_DAYS_AGO = 40

    private const val SEED_CANONICAL_CRAWL_TOKEN_PREFIX = "mispricing_seed_"

    /**
     * Fraction of seeded options (after the 120 cap) assigned the "expired" `captured_at`
     * (exactly [EXPIRED_CAPTURE_DAYS_AGO] days ago).
     */
    private const val EXPIRED_CAPTURE_AT_FRACTION = 0.1

    /**
     * Divisor applied to retail minor units to produce `reference_msrp_minor` in
     * [ProductUniverseProductOptionPriceIssueType.OVERPRICED] mode (half of current retail).
     */
    private const val REFERENCE_MSRP_RETAIL_DIVISOR = 2L

    /**
     * Multiplier applied to retail minor units to produce `reference_msrp_minor` in
     * [ProductUniverseProductOptionPriceIssueType.UNDERPRICED] mode (double the current retail).
     */
    private const val REFERENCE_MSRP_RETAIL_MULTIPLIER = 2L

    fun canonicalCrawlTokenForRun(now: DateTime): String = "$SEED_CANONICAL_CRAWL_TOKEN_PREFIX${now.millis}"

    /**
     * Takes up to [count] published option tokens in order, then splits them into two buckets for seeding:
     * - [MispricingSeedOptionBuckets.expiredCapturedAtTokens]: ~10% (rounded) of the capped count, in stable prefix order.
     * - [MispricingSeedOptionBuckets.recentCapturedAtTokens]: the remainder.
     */
    fun optionBucketsForSeed(
        allTokens: List<Token<PRODUCT_OPTION>>,
        count: Int = MAX_OPTIONS,
    ): MispricingSeedOptionBuckets {
        val selected = allTokens.take(count)
        val expiredCount = expiredCapturedAtCount(selected.size)
        return MispricingSeedOptionBuckets(
            recentCapturedAtTokens = selected.drop(expiredCount),
            expiredCapturedAtTokens = selected.take(expiredCount),
        )
    }

    fun expiredCapturedAtCount(total: Int): Int {
        if (total == 0) return 0
        return (total * EXPIRED_CAPTURE_AT_FRACTION).roundToInt().coerceIn(0, total)
    }

    /**
     * `captured_at` for the "recent" mispricing seed bucket: a **uniform random** instant in the closed window
     * from `now -`[RECENT_CAPTURE_LOOKBACK_DAYS] through `now` (inclusive of endpoints in millisecond resolution).
     */
    fun capturedAtForRecentBucket(now: DateTime, random: Random): DateTime {
        val startOfWindow = now.minusDays(RECENT_CAPTURE_LOOKBACK_DAYS)
        val millisSpan = (now.millis - startOfWindow.millis).coerceAtLeast(1L)
        val offset = random.nextLong(millisSpan)
        return startOfWindow.plusMillis(offset.toInt())
    }

    /**
     * `captured_at` for the "expired" mispricing seed bucket: exactly [EXPIRED_CAPTURE_DAYS_AGO] calendar days
     * before `now`.
     */
    fun capturedAtForExpiredBucket(now: DateTime): DateTime = now.minusDays(EXPIRED_CAPTURE_DAYS_AGO)

    /**
     * `reference_msrp` for a seed row, relative to the option's current retail price:
     * - [ProductUniverseProductOptionPriceIssueType.OVERPRICED]: half of retail (reference below Faire price).
     * - [ProductUniverseProductOptionPriceIssueType.UNDERPRICED]: double retail (reference above Faire price).
     */
    fun referenceMsrpFromRetail(
        retailMinor: Long,
        currencyCode: String,
        issueType: ProductUniverseProductOptionPriceIssueType,
    ): FaireMoney {
        val amountCents = when (issueType) {
            ProductUniverseProductOptionPriceIssueType.OVERPRICED -> retailMinor / REFERENCE_MSRP_RETAIL_DIVISOR
            ProductUniverseProductOptionPriceIssueType.UNDERPRICED -> retailMinor * REFERENCE_MSRP_RETAIL_MULTIPLIER
        }
        return FaireMoney(
            amountCents = amountCents,
            currency = currencyCode,
        )
    }

    fun sourceUrlForSeed(
        source: ProductUniverseProductOptionPriceSource,
        random: Random,
    ): String = when (source) {
        ProductUniverseProductOptionPriceSource.BRAND_WEBSITE ->
            "$BRAND_WEBSITE_SOURCE_URL_PREFIX${random.nextInt(1, 10001)}"
        ProductUniverseProductOptionPriceSource.AMAZON ->
            AMAZON_SOURCE_URL_PREFIX + buildString {
                repeat(AMAZON_ASIN_SUFFIX_LENGTH) {
                    append(AMAZON_ASIN_ALPHABET[random.nextInt(AMAZON_ASIN_ALPHABET.length)])
                }
            }
        ProductUniverseProductOptionPriceSource.SHOPIFY_INTEGRATION ->
            "$SHOPIFY_SOURCE_URL_PREFIX${random.nextInt(1, 10001)}"
    }
}
