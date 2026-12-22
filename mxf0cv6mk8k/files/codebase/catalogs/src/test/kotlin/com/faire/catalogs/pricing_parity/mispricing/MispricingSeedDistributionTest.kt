package com.faire.catalogs.pricing_parity.mispricing
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.pricing_parity.mispricing.service.MispricingSeedDistribution
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test
import kotlin.random.Random

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MispricingSeedDistributionTest {

    @Test
    fun `expired captured_at bucket is ten percent rounded`() {
        assertThat(MispricingSeedDistribution.expiredCapturedAtCount(120)).isEqualTo(12)
        assertThat(MispricingSeedDistribution.expiredCapturedAtCount(5)).isEqualTo(1)
        assertThat(MispricingSeedDistribution.expiredCapturedAtCount(0)).isEqualTo(0)
    }

    @Test
    fun `expired bucket uses exactly forty days ago`() {
        val now = DateTime.parse("2026-04-17T12:00:00.000Z").withZoneRetainFields(DateTimeZone.UTC)
        val at = MispricingSeedDistribution.capturedAtForExpiredBucket(now)
        assertThat(at.withZone(DateTimeZone.UTC).withMillisOfSecond(0))
            .isEqualTo(now.minusDays(40).withMillisOfSecond(0))
    }

    @Test
    fun `recent bucket captured at is within last twenty days`() {
        val now = DateTime.parse("2026-04-17T12:00:00.000Z").withZoneRetainFields(DateTimeZone.UTC)
        val random = Random(42L)
        val at = MispricingSeedDistribution.capturedAtForRecentBucket(now, random)
        val windowStart = now.minusDays(MispricingSeedDistribution.RECENT_CAPTURE_LOOKBACK_DAYS)
        assertThat(at).isBetween(windowStart, now)
    }

    @Test
    fun `option buckets cap at 120 and split expired prefix`() {
        val tokens = List(200) { Token.generate<PRODUCT_OPTION>() }
        val buckets = MispricingSeedDistribution.optionBucketsForSeed(tokens)
        assertThat(buckets.expiredCapturedAtTokens).hasSize(12)
        assertThat(buckets.recentCapturedAtTokens).hasSize(108)
        assertThat(buckets.expiredCapturedAtTokens + buckets.recentCapturedAtTokens).isEqualTo(tokens.take(120))
    }

    @Test
    fun `overpriced reference msrp is half of retail minor`() {
        val msrp = MispricingSeedDistribution.referenceMsrpFromRetail(
            retailMinor = 100_00L,
            currencyCode = "USD",
            issueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
        )
        assertThat(msrp.amountCents).isEqualTo(50_00L)
        assertThat(msrp.currency).isEqualTo("USD")
    }

    @Test
    fun `underpriced reference msrp is double retail minor`() {
        val msrp = MispricingSeedDistribution.referenceMsrpFromRetail(
            retailMinor = 100_00L,
            currencyCode = "USD",
            issueType = ProductUniverseProductOptionPriceIssueType.UNDERPRICED,
        )
        assertThat(msrp.amountCents).isEqualTo(200_00L)
        assertThat(msrp.currency).isEqualTo("USD")
    }

    @Test
    fun `canonical crawl token embeds epoch millis from run time`() {
        val now = DateTime.parse("2026-04-17T12:00:00.000Z").withZoneRetainFields(DateTimeZone.UTC)
        assertThat(MispricingSeedDistribution.canonicalCrawlTokenForRun(now))
            .isEqualTo("mispricing_seed_${now.millis}")
    }
}
