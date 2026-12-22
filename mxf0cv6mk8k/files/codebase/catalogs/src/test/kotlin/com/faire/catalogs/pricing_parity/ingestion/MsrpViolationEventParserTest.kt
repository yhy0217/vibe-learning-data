package com.faire.catalogs.pricing_parity.ingestion

import com.amazonaws.services.dynamodbv2.model.AttributeValue
import com.amazonaws.services.dynamodbv2.model.StreamRecord
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSellerRelationship
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationDynamoDBChangeEvent
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationEventParser
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationEventParser.BRAND_TOKEN
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationEventParser.CANONICAL_CRAWL_TOKEN
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationEventParser.CAPTURED_AT
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationEventParser.CURRENCY
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationEventParser.EXTERNAL_OPTION_NAME
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationEventParser.EXTERNAL_OPTION_NAME_MAX_LENGTH
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationEventParser.EXTERNAL_URL
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationEventParser.IS_EGREGIOUS
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationEventParser.PAGE_OPTION_TOKEN
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationEventParser.PRODUCT_OPTION_TOKEN
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationEventParser.PRODUCT_TOKEN
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationEventParser.RANKING_SCORE
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationEventParser.REFERENCE_MSRP_MINOR
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationEventParser.SELLER_RELATIONSHIP
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationEventParser.SOURCE
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationEventParser.SOURCE_URL_MAX_LENGTH
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationEventParser.STATUS
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationEventParser.VIOLATION_TYPE
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationParseResult
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationSkipReason.BRAND_WEBSITE_MISSING_CANONICAL_CRAWL_TOKEN
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationSkipReason.MISSING_FIELD
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationSkipReason.MISSING_IMAGE
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationSkipReason.UNSUPPORTED_EVENT_NAME
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssue
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.amazon.dynamodb.DynamoDBChangeEvent.EventName
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpViolationEventParserTest {

    @Test
    fun `skips event with an unsupported event name`() {
        val result = MsrpViolationEventParser.parse(buildEvent(eventName = "REMOVE"))

        assertThat(result).isEqualTo(MsrpViolationParseResult.Skipped(UNSUPPORTED_EVENT_NAME))
    }

    @Test
    fun `skips event with no image`() {
        val event = MsrpViolationDynamoDBChangeEvent()
        event.eventName = EventName.INSERT.name
        event.dynamodb = StreamRecord()

        val result = MsrpViolationEventParser.parse(event)

        assertThat(result).isEqualTo(MsrpViolationParseResult.Skipped(MISSING_IMAGE))
    }

    @Test
    fun `skips event missing brand token`() {
        val result = MsrpViolationEventParser.parse(buildEvent(brandToken = null))

        assertThat(result).isEqualTo(MsrpViolationParseResult.Skipped(MISSING_FIELD, BRAND_TOKEN))
    }

    @Test
    fun `skips event missing product option token`() {
        val result = MsrpViolationEventParser.parse(buildEvent(productOptionToken = null))

        assertThat(result).isEqualTo(MsrpViolationParseResult.Skipped(MISSING_FIELD, PRODUCT_OPTION_TOKEN))
    }

    @Test
    fun `skips event missing product token`() {
        val result = MsrpViolationEventParser.parse(buildEvent(productToken = null))

        assertThat(result).isEqualTo(MsrpViolationParseResult.Skipped(MISSING_FIELD, PRODUCT_TOKEN))
    }

    @Test
    fun `skips event missing reference msrp minor`() {
        val result = MsrpViolationEventParser.parse(buildEvent(referenceMsrpMinor = null))

        assertThat(result).isEqualTo(MsrpViolationParseResult.Skipped(MISSING_FIELD, REFERENCE_MSRP_MINOR))
    }

    @Test
    fun `skips event missing currency`() {
        val result = MsrpViolationEventParser.parse(buildEvent(currency = null))

        assertThat(result).isEqualTo(MsrpViolationParseResult.Skipped(MISSING_FIELD, CURRENCY))
    }

    @Test
    fun `skips event missing captured_at`() {
        val result = MsrpViolationEventParser.parse(buildEvent(capturedAt = null))

        assertThat(result).isEqualTo(MsrpViolationParseResult.Skipped(MISSING_FIELD, CAPTURED_AT))
    }

    @Test
    fun `skips event missing status`() {
        val result = MsrpViolationEventParser.parse(buildEvent(statusRaw = null))

        assertThat(result).isEqualTo(MsrpViolationParseResult.Skipped(MISSING_FIELD, STATUS))
    }

    @Test
    fun `skips event missing ranking_score`() {
        val result = MsrpViolationEventParser.parse(buildEvent(rankingScore = null))

        assertThat(result).isEqualTo(MsrpViolationParseResult.Skipped(MISSING_FIELD, RANKING_SCORE))
    }

    @Test
    fun `skips BRAND_WEBSITE violation missing canonical crawl token`() {
        val event = buildEvent(canonicalCrawlToken = null, pageOptionToken = null)

        val result = MsrpViolationEventParser.parse(event)

        assertThat(result).isEqualTo(MsrpViolationParseResult.Skipped(BRAND_WEBSITE_MISSING_CANONICAL_CRAWL_TOKEN))
    }

    @Test
    fun `parses SHOPIFY_INTEGRATION violation missing canonical crawl token`() {
        val event = buildEvent(
            source = ProductUniverseProductOptionPriceSource.SHOPIFY_INTEGRATION,
            canonicalCrawlToken = null,
            pageOptionToken = null,
        )

        val result = MsrpViolationEventParser.parse(event)

        assertThat(result).isInstanceOf(MsrpViolationParseResult.Parsed::class.java)
        with((result as MsrpViolationParseResult.Parsed).violation) {
            assertThat(source).isEqualTo(ProductUniverseProductOptionPriceSource.SHOPIFY_INTEGRATION)
            assertThat(canonicalCrawlToken).isNull()
            assertThat(pageOptionToken).isNull()
        }
    }

    @Test
    fun `defaults source to BRAND_WEBSITE and issue type to OVERPRICED when absent`() {
        val result = MsrpViolationEventParser.parse(buildEvent(source = null, issueType = null))

        assertThat(result).isInstanceOf(MsrpViolationParseResult.Parsed::class.java)
        with((result as MsrpViolationParseResult.Parsed).violation) {
            assertThat(source).isEqualTo(ProductUniverseProductOptionPriceSource.BRAND_WEBSITE)
            assertThat(issueType).isEqualTo(ProductUniverseProductOptionPriceIssueType.OVERPRICED)
        }
    }

    @Test
    fun `parses explicit source and issue type from the event`() {
        val event = buildEvent(
            source = ProductUniverseProductOptionPriceSource.SHOPIFY_INTEGRATION,
            issueType = ProductUniverseProductOptionPriceIssueType.UNDERPRICED,
        )

        val result = MsrpViolationEventParser.parse(event)

        assertThat(result).isInstanceOf(MsrpViolationParseResult.Parsed::class.java)
        with((result as MsrpViolationParseResult.Parsed).violation) {
            assertThat(source).isEqualTo(ProductUniverseProductOptionPriceSource.SHOPIFY_INTEGRATION)
            assertThat(issueType).isEqualTo(ProductUniverseProductOptionPriceIssueType.UNDERPRICED)
        }
    }

    @Test
    fun `parses core fields into an MsrpViolation`() {
        val result = MsrpViolationEventParser.parse(buildEvent())

        assertThat(result).isInstanceOf(MsrpViolationParseResult.Parsed::class.java)
        with((result as MsrpViolationParseResult.Parsed).violation) {
            assertThat(brandToken).isEqualTo("b_test1".toToken<BRAND>())
            assertThat(productOptionToken).isEqualTo("po_test1".toToken<PRODUCT_OPTION>())
            assertThat(productToken).isEqualTo("p_test1".toToken<PRODUCT>())
            assertThat(referenceMsrpCents).isEqualTo(1000L)
            assertThat(currency).isEqualTo("USD")
            assertThat(pageOptionToken).isEqualTo("pg_pageopt")
            assertThat(canonicalCrawlToken).isEqualTo("cc_crawltok")
            assertThat(capturedAt).isEqualTo(DateTime(2024, 5, 29, 16, 26, 40, DateTimeZone.UTC))
            assertThat(status).isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
            assertThat(rankingScore).isEqualTo(42.0)
            assertThat(isEgregious).isNull()
            assertThat(sourceUrl).isNull()
            assertThat(sellerRelationship).isNull()
            assertThat(sourceProductOptionName).isNull()
        }
    }

    @Test
    fun `accepts both INSERT and MODIFY event names`() {
        assertThat(MsrpViolationEventParser.parse(buildEvent(eventName = EventName.INSERT.name)))
            .isInstanceOf(MsrpViolationParseResult.Parsed::class.java)
        assertThat(MsrpViolationEventParser.parse(buildEvent(eventName = EventName.MODIFY.name)))
            .isInstanceOf(MsrpViolationParseResult.Parsed::class.java)
    }

    @Test
    fun `parses is_egregious flag when present`() {
        assertThat(parsedViolation(buildEvent(isEgregious = true)).isEgregious).isTrue()
        assertThat(parsedViolation(buildEvent(isEgregious = false)).isEgregious).isFalse()
    }

    @Test
    fun `keeps sourceUrl within the max length`() {
        val url = "https://example.com/product"

        assertThat(parsedViolation(buildEvent(externalUrl = url)).sourceUrl).isEqualTo(url)
    }

    @Test
    fun `drops sourceUrl exceeding the max length`() {
        val overLongUrl = "a".repeat(SOURCE_URL_MAX_LENGTH + 1)

        assertThat(parsedViolation(buildEvent(externalUrl = overLongUrl)).sourceUrl).isNull()
    }

    @Test
    fun `parses seller_relationship when present`() {
        assertThat(parsedViolation(buildEvent(sellerRelationship = "BRAND_DIRECT")).sellerRelationship)
            .isEqualTo(ProductUniverseProductOptionPriceSellerRelationship.BRAND_DIRECT)
        assertThat(parsedViolation(buildEvent(sellerRelationship = "THIRD_PARTY_RESELLER")).sellerRelationship)
            .isEqualTo(ProductUniverseProductOptionPriceSellerRelationship.THIRD_PARTY_RESELLER)
        assertThat(parsedViolation(buildEvent(sellerRelationship = "UNCERTAIN")).sellerRelationship)
            .isEqualTo(ProductUniverseProductOptionPriceSellerRelationship.UNCERTAIN)
    }

    @Test
    fun `leaves sellerRelationship null when the attribute is absent`() {
        assertThat(parsedViolation(buildEvent()).sellerRelationship).isNull()
    }

    @Test
    fun `maps unrecognized seller_relationship to null without throwing`() {
        assertThat(parsedViolation(buildEvent(sellerRelationship = "SHOPIFY_INTEGRATION")).sellerRelationship)
            .isNull()
        assertThat(parsedViolation(buildEvent(sellerRelationship = "some_future_value")).sellerRelationship)
            .isNull()
    }

    @Test
    fun `keeps sourceProductOptionName within the max length`() {
        val name = "12 oz - Speckled Stoneware"

        assertThat(parsedViolation(buildEvent(externalOptionName = name)).sourceProductOptionName)
            .isEqualTo(name)
    }

    @Test
    fun `drops sourceProductOptionName exceeding the max length`() {
        val overLongName = "a".repeat(EXTERNAL_OPTION_NAME_MAX_LENGTH + 1)

        assertThat(parsedViolation(buildEvent(externalOptionName = overLongName)).sourceProductOptionName)
            .isNull()
    }

    @Test
    fun `maps status raw values to their status`() {
        assertThat(parsedViolation(buildEvent(statusRaw = "RESOLVED")).status)
            .isEqualTo(ProductUniverseProductOptionPriceStatus.RESOLVED)
        assertThat(parsedViolation(buildEvent(statusRaw = "REVIEW_REQUIRED")).status)
            .isEqualTo(ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED)
        assertThat(parsedViolation(buildEvent(statusRaw = "REJECTED")).status)
            .isEqualTo(ProductUniverseProductOptionPriceStatus.REJECTED)
        assertThat(parsedViolation(buildEvent(statusRaw = "APPEALED")).status)
            .isEqualTo(ProductUniverseProductOptionPriceStatus.APPEALED)
        assertThat(parsedViolation(buildEvent(statusRaw = "INVALID")).status)
            .isEqualTo(ProductUniverseProductOptionPriceStatus.INVALID)
        assertThat(parsedViolation(buildEvent(statusRaw = "some_unknown_value")).status)
            .isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
    }

    private fun parsedViolation(event: MsrpViolationDynamoDBChangeEvent): MsrpMispricingIssue {
        val result = MsrpViolationEventParser.parse(event)
        assertThat(result).isInstanceOf(MsrpViolationParseResult.Parsed::class.java)
        return (result as MsrpViolationParseResult.Parsed).violation
    }

    private fun buildEvent(
        eventName: String = EventName.INSERT.name,
        brandToken: String? = "b_test1",
        productOptionToken: String? = "po_test1",
        productToken: String? = "p_test1",
        referenceMsrpMinor: String? = "1000",
        currency: String? = "USD",
        capturedAt: String? = "2024-05-29T16:26:40.000Z",
        statusRaw: String? = "PENDING",
        rankingScore: String? = "42",
        pageOptionToken: String? = "pg_pageopt",
        canonicalCrawlToken: String? = "cc_crawltok",
        isEgregious: Boolean? = null,
        externalUrl: String? = null,
        sellerRelationship: String? = null,
        source: ProductUniverseProductOptionPriceSource? = null,
        issueType: ProductUniverseProductOptionPriceIssueType? = null,
        externalOptionName: String? = null,
    ): MsrpViolationDynamoDBChangeEvent {
        val newImage = mutableMapOf<String, AttributeValue>()
        if (brandToken != null) newImage[BRAND_TOKEN] = AttributeValue().withS(brandToken)
        if (productOptionToken != null) newImage[PRODUCT_OPTION_TOKEN] = AttributeValue().withS(productOptionToken)
        if (productToken != null) newImage[PRODUCT_TOKEN] = AttributeValue().withS(productToken)
        if (referenceMsrpMinor != null) newImage[REFERENCE_MSRP_MINOR] = AttributeValue().withN(referenceMsrpMinor)
        if (currency != null) newImage[CURRENCY] = AttributeValue().withS(currency)
        if (capturedAt != null) newImage[CAPTURED_AT] = AttributeValue().withS(capturedAt)
        if (statusRaw != null) newImage[STATUS] = AttributeValue().withS(statusRaw)
        if (rankingScore != null) newImage[RANKING_SCORE] = AttributeValue().withN(rankingScore)
        if (pageOptionToken != null) newImage[PAGE_OPTION_TOKEN] = AttributeValue().withS(pageOptionToken)
        if (canonicalCrawlToken != null) {
            newImage[CANONICAL_CRAWL_TOKEN] = AttributeValue().withS(canonicalCrawlToken)
        }
        if (isEgregious != null) newImage[IS_EGREGIOUS] = AttributeValue().withBOOL(isEgregious)
        if (externalUrl != null) newImage[EXTERNAL_URL] = AttributeValue().withS(externalUrl)
        if (sellerRelationship != null) newImage[SELLER_RELATIONSHIP] = AttributeValue().withS(sellerRelationship)
        if (source != null) newImage[SOURCE] = AttributeValue().withS(source.name)
        if (issueType != null) newImage[VIOLATION_TYPE] = AttributeValue().withS(issueType.name)
        if (externalOptionName != null) {
            newImage[EXTERNAL_OPTION_NAME] = AttributeValue().withS(externalOptionName)
        }

        val event = MsrpViolationDynamoDBChangeEvent()
        event.eventName = eventName
        event.dynamodb = StreamRecord()
        event.dynamodb.newImage = newImage
        return event
    }
}
