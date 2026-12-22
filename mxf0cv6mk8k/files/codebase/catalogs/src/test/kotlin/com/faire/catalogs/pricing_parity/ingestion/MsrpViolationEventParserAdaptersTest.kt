package com.faire.catalogs.pricing_parity.ingestion

import com.amazonaws.services.dynamodbv2.model.AttributeValue
import com.amazonaws.services.dynamodbv2.model.StreamRecord
import com.faire.api.isInstanceOf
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
import com.faire.catalogs.pricing_parity.mispricing.service.MsrpMispricingIssue
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.vendor.amazon.dynamodb.DynamoDBChangeEvent.EventName
import com.google.gson.Gson
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource

private const val TEST_BRAND_TOKEN = "b_test1"
private const val TEST_PRODUCT_OPTION_TOKEN = "po_test1"
private const val TEST_PRODUCT_TOKEN = "p_test1"
private const val TEST_CURRENCY = "USD"
private const val TEST_PAGE_OPTION_TOKEN = "pg_pageopt"
private const val TEST_CANONICAL_CRAWL_TOKEN = "cc_crawltok"
private const val TEST_EXTERNAL_URL = "https://example.com/product"
private const val TEST_EXTERNAL_OPTION_NAME = "12 oz - Speckled Stoneware"

private val REQUIRED_FIELDS: Map<String, Any> = mapOf(
    BRAND_TOKEN to TEST_BRAND_TOKEN,
    PRODUCT_OPTION_TOKEN to TEST_PRODUCT_OPTION_TOKEN,
    PRODUCT_TOKEN to TEST_PRODUCT_TOKEN,
    REFERENCE_MSRP_MINOR to 1000,
    CURRENCY to TEST_CURRENCY,
    CAPTURED_AT to "2024-05-29T16:26:40.000Z",
    STATUS to "PENDING",
    RANKING_SCORE to 42,
)

private val BASE_FIELDS: Map<String, Any> = REQUIRED_FIELDS + (CANONICAL_CRAWL_TOKEN to TEST_CANONICAL_CRAWL_TOKEN)

@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpViolationEventParserAdaptersTest {

    @ParameterizedTest
    @ValueSource(
        strings = [
            BRAND_TOKEN,
            PRODUCT_OPTION_TOKEN,
            PRODUCT_TOKEN,
            REFERENCE_MSRP_MINOR,
            CURRENCY,
            CAPTURED_AT,
            STATUS,
            RANKING_SCORE,
        ],
    )
    fun `skips a violation missing a required field`(field: String) {
        assertThat(parseThroughBothAdapters(BASE_FIELDS - field))
            .isEqualTo(MsrpViolationParseResult.Skipped(MISSING_FIELD, field))
    }

    @Test
    fun `parses every field into an MsrpMispricingIssue`() {
        val fields = BASE_FIELDS + mapOf(
            PAGE_OPTION_TOKEN to TEST_PAGE_OPTION_TOKEN,
            IS_EGREGIOUS to true,
            EXTERNAL_URL to TEST_EXTERNAL_URL,
            SELLER_RELATIONSHIP to "THIRD_PARTY_RESELLER",
            SOURCE to ProductUniverseProductOptionPriceSource.AMAZON.name,
            VIOLATION_TYPE to ProductUniverseProductOptionPriceIssueType.UNDERPRICED.name,
            EXTERNAL_OPTION_NAME to TEST_EXTERNAL_OPTION_NAME,
        )

        assertThat(parseThroughBothAdapters(fields)).isEqualTo(
            MsrpViolationParseResult.Parsed(
                MsrpMispricingIssue(
                    brandToken = TEST_BRAND_TOKEN.toToken<BRAND>(),
                    productOptionToken = TEST_PRODUCT_OPTION_TOKEN.toToken<PRODUCT_OPTION>(),
                    productToken = TEST_PRODUCT_TOKEN.toToken<PRODUCT>(),
                    referenceMsrpCents = 1000L,
                    currency = TEST_CURRENCY,
                    pageOptionToken = TEST_PAGE_OPTION_TOKEN,
                    canonicalCrawlToken = TEST_CANONICAL_CRAWL_TOKEN,
                    capturedAt = DateTime(2024, 5, 29, 16, 26, 40, DateTimeZone.UTC),
                    status = ProductUniverseProductOptionPriceStatus.PENDING,
                    rankingScore = 42.0,
                    isEgregious = true,
                    sourceUrl = TEST_EXTERNAL_URL,
                    sellerRelationship = ProductUniverseProductOptionPriceSellerRelationship.THIRD_PARTY_RESELLER,
                    source = ProductUniverseProductOptionPriceSource.AMAZON,
                    issueType = ProductUniverseProductOptionPriceIssueType.UNDERPRICED,
                    sourceProductOptionName = TEST_EXTERNAL_OPTION_NAME,
                ),
            ),
        )
    }

    @Test
    fun `keeps external_url at the max length`() {
        val url = "a".repeat(SOURCE_URL_MAX_LENGTH)

        assertThat(parsedThroughBothAdapters(BASE_FIELDS + (EXTERNAL_URL to url)).sourceUrl).isEqualTo(url)
    }

    @Test
    fun `drops external_url beyond the max length`() {
        val url = "a".repeat(SOURCE_URL_MAX_LENGTH + 1)

        assertThat(parsedThroughBothAdapters(BASE_FIELDS + (EXTERNAL_URL to url)).sourceUrl).isNull()
    }

    @Test
    fun `keeps external_option_name at the max length`() {
        val name = "a".repeat(EXTERNAL_OPTION_NAME_MAX_LENGTH)

        assertThat(parsedThroughBothAdapters(BASE_FIELDS + (EXTERNAL_OPTION_NAME to name)).sourceProductOptionName)
            .isEqualTo(name)
    }

    @Test
    fun `drops external_option_name beyond the max length`() {
        val name = "a".repeat(EXTERNAL_OPTION_NAME_MAX_LENGTH + 1)

        assertThat(parsedThroughBothAdapters(BASE_FIELDS + (EXTERNAL_OPTION_NAME to name)).sourceProductOptionName)
            .isNull()
    }

    @ParameterizedTest
    @CsvSource(
        "PENDING, PENDING",
        "RESOLVED, RESOLVED",
        "REVIEW_REQUIRED, REVIEW_REQUIRED",
        "REJECTED, REJECTED",
        "APPEALED, APPEALED",
        "INVALID, INVALID",
        "review_required, REVIEW_REQUIRED",
        "STALE, PENDING",
        "some_unknown_value, PENDING",
    )
    fun `maps status values`(raw: String, expected: ProductUniverseProductOptionPriceStatus) {
        assertThat(parsedThroughBothAdapters(BASE_FIELDS + (STATUS to raw)).status).isEqualTo(expected)
    }

    @ParameterizedTest
    @CsvSource(
        "BRAND_DIRECT, BRAND_DIRECT",
        "THIRD_PARTY_RESELLER, THIRD_PARTY_RESELLER",
        "UNCERTAIN, UNCERTAIN",
        "brand_direct, BRAND_DIRECT",
        "SHOPIFY_INTEGRATION, ",
        "some_future_value, ",
    )
    fun `maps seller_relationship values`(
        raw: String,
        expected: ProductUniverseProductOptionPriceSellerRelationship?,
    ) {
        assertThat(parsedThroughBothAdapters(BASE_FIELDS + (SELLER_RELATIONSHIP to raw)).sellerRelationship)
            .isEqualTo(expected)
    }

    @Test
    fun `defaults source to BRAND_WEBSITE and violation_type to OVERPRICED when absent`() {
        with(parsedThroughBothAdapters(BASE_FIELDS)) {
            assertThat(source).isEqualTo(ProductUniverseProductOptionPriceSource.BRAND_WEBSITE)
            assertThat(issueType).isEqualTo(ProductUniverseProductOptionPriceIssueType.OVERPRICED)
        }
    }

    @Test
    fun `uses explicit source and violation_type when present`() {
        val fields = BASE_FIELDS + mapOf(
            SOURCE to ProductUniverseProductOptionPriceSource.SHOPIFY_INTEGRATION.name,
            VIOLATION_TYPE to ProductUniverseProductOptionPriceIssueType.UNDERPRICED.name,
        )

        with(parsedThroughBothAdapters(fields)) {
            assertThat(source).isEqualTo(ProductUniverseProductOptionPriceSource.SHOPIFY_INTEGRATION)
            assertThat(issueType).isEqualTo(ProductUniverseProductOptionPriceIssueType.UNDERPRICED)
        }
    }

    @Test
    fun `skips a defaulted BRAND_WEBSITE violation missing the canonical crawl token`() {
        assertThat(parseThroughBothAdapters(REQUIRED_FIELDS))
            .isEqualTo(MsrpViolationParseResult.Skipped(BRAND_WEBSITE_MISSING_CANONICAL_CRAWL_TOKEN))
    }

    @Test
    fun `skips an explicit BRAND_WEBSITE violation missing the canonical crawl token`() {
        val fields = REQUIRED_FIELDS + (SOURCE to ProductUniverseProductOptionPriceSource.BRAND_WEBSITE.name)

        assertThat(parseThroughBothAdapters(fields))
            .isEqualTo(MsrpViolationParseResult.Skipped(BRAND_WEBSITE_MISSING_CANONICAL_CRAWL_TOKEN))
    }

    @ParameterizedTest
    @EnumSource(
        value = ProductUniverseProductOptionPriceSource::class,
        mode = EnumSource.Mode.EXCLUDE,
        names = ["BRAND_WEBSITE"],
    )
    fun `parses a non BRAND_WEBSITE violation missing the canonical crawl token`(
        source: ProductUniverseProductOptionPriceSource,
    ) {
        with(parsedThroughBothAdapters(REQUIRED_FIELDS + (SOURCE to source.name))) {
            assertThat(this.source).isEqualTo(source)
            assertThat(canonicalCrawlToken).isNull()
        }
    }

    @Test
    fun `ignores unknown JSON fields`() {
        val jsonLine = jsonLine(BASE_FIELDS + ("seller_relationship_confidence" to 0.87))

        assertThat(MsrpViolationEventParser.parse(jsonLine)).isEqualTo(parseThroughBothAdapters(BASE_FIELDS))
    }

    @Test
    fun `treats absent optional JSON fields as null`() {
        with(parsedViolation(MsrpViolationEventParser.parse(jsonLine(BASE_FIELDS)))) {
            assertThat(pageOptionToken).isNull()
            assertThat(isEgregious).isNull()
            assertThat(sourceUrl).isNull()
            assertThat(sellerRelationship).isNull()
            assertThat(sourceProductOptionName).isNull()
        }
    }

    @Test
    fun `treats explicit JSON nulls on optional fields as absent`() {
        val jsonLine = jsonLine(BASE_FIELDS).apply {
            listOf(PAGE_OPTION_TOKEN, IS_EGREGIOUS, EXTERNAL_URL, SELLER_RELATIONSHIP, SOURCE, VIOLATION_TYPE)
                .forEach { add(it, JsonNull.INSTANCE) }
        }

        assertThat(MsrpViolationEventParser.parse(jsonLine)).isEqualTo(parseThroughBothAdapters(BASE_FIELDS))
    }

    @Test
    fun `parses JSON numbers sent as strings like the DynamoDB N type`() {
        val jsonLine = jsonLine(BASE_FIELDS + mapOf(REFERENCE_MSRP_MINOR to "1000", RANKING_SCORE to "42"))

        assertThat(MsrpViolationEventParser.parse(jsonLine)).isEqualTo(parseThroughBothAdapters(BASE_FIELDS))
    }

    private fun parsedThroughBothAdapters(fields: Map<String, Any>): MsrpMispricingIssue =
        parsedViolation(parseThroughBothAdapters(fields))

    private fun parseThroughBothAdapters(fields: Map<String, Any>): MsrpViolationParseResult {
        val dynamoDbResult = MsrpViolationEventParser.parse(dynamoDbEvent(fields))
        val jsonResult = MsrpViolationEventParser.parse(jsonLine(fields))
        assertThat(jsonResult).isEqualTo(dynamoDbResult)
        return dynamoDbResult
    }

    private fun parsedViolation(result: MsrpViolationParseResult): MsrpMispricingIssue {
        assertThat(result).isInstanceOf<MsrpViolationParseResult.Parsed>()
        return (result as MsrpViolationParseResult.Parsed).violation
    }

    private fun dynamoDbEvent(fields: Map<String, Any>): MsrpViolationDynamoDBChangeEvent {
        val event = MsrpViolationDynamoDBChangeEvent()
        event.eventName = EventName.INSERT.name
        event.dynamodb = StreamRecord().withNewImage(fields.mapValues { (_, value) -> attributeValue(value) })
        return event
    }

    private fun attributeValue(value: Any): AttributeValue = when (value) {
        is String -> AttributeValue().withS(value)
        is Number -> AttributeValue().withN(value.toString())
        is Boolean -> AttributeValue().withBOOL(value)
        else -> error("Unsupported attribute value: $value")
    }

    private fun jsonLine(fields: Map<String, Any>): JsonObject =
        JsonParser.parseString(Gson().toJson(fields)).asJsonObject
}
