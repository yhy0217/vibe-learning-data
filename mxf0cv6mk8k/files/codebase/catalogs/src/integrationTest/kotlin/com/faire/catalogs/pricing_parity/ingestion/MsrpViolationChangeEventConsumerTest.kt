package com.faire.catalogs.pricing_parity.ingestion

import com.amazonaws.services.dynamodbv2.model.AttributeValue
import com.amazonaws.services.dynamodbv2.model.StreamRecord
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.price_violation.entities.DbCatalogPricingViolationAudit
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPriceTable
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.ingestion.events.MsrpViolationChangeEventConsumer
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationDynamoDBChangeEvent
import com.faire.catalogs.pricing_parity.ingestion.service.MsrpViolationEventParser
import com.faire.catalogs.settings.MsrpViolationIngestionSettings.MSRP_VIOLATION_BRAND_BATCH_MODE
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ReplicatedEntityWriteEnforcer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.products.PricingViolationAuditEvent
import com.faire.proto.data.FaireMoney
import com.faire.proto.pricing_parity.PricingReviewState
import com.faire.proto.pricing_parity.VerificationType
import com.faire.proto.pricing_parity.msrp_violation_ingestion.MsrpViolationBrandBatchMode
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import com.faire.vendor.amazon.dynamodb.DynamoDBChangeEvent.EventName
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

private val WSP_AUDIT_AT = DateTime(2026, 9, 1, 0, 0, 0, DateTimeZone.UTC)

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class MsrpViolationChangeEventConsumerTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var consumer: MsrpViolationChangeEventConsumer

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var productUniverseProductOptionPriceFactory: DbCatalogProductUniverseProductOptionPrice.Factory

    @Inject
    private lateinit var replicatedEntityWriteEnforcer: ReplicatedEntityWriteEnforcer

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var brandWithProductFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var scenario: BrandWithProductTestScenario
    private lateinit var productOptionToken: Token<PRODUCT_OPTION>

    @BeforeEach
    fun setUp() {
        scenario = testScenarioRunner.setup(brandWithProductFactory)
        productOptionToken = scenario.product.options.single().token!!.toToken()
        setMode(MsrpViolationBrandBatchMode.MSRP_VIOLATION_BRAND_BATCH_MODE_OFF)
    }

    @Test
    fun `INSERT persists row with ranking_score and duplicate is ignored`() {
        // BrandWithProductTestScenario sets retail price to 2000 USD; the default reference
        // MSRP of 1000 USD is well outside the resolution tolerance (retail is 100% above
        // reference) so the consumer should still create a row.
        val event = msrpViolationInsertEvent(externalUrl = "https://example.com/product")

        consumer.consumeBatch(listOf(event))
        consumer.consumeBatch(listOf(event))

        transactor.callPrimaryReadOnly { session ->
            val rows = fetchRowsForOption(session, productOptionToken.id)
            assertThat(rows).hasSize(1)
            val dbProductUniverseProductOptionPrice = rows.single()
            with(dbProductUniverseProductOptionPrice) {
                assertThat(brandToken).isEqualTo(scenario.brandToken)
                assertThat(this.productOptionToken).isEqualTo(this@MsrpViolationChangeEventConsumerTest.productOptionToken)
                assertThat(this.productToken).isEqualTo(scenario.productToken)
                assertThat(referenceMsrp).isEqualTo(FaireMoney(amountCents = 1000L, currency = "USD"))
                assertThat(source).isEqualTo(ProductUniverseProductOptionPriceSource.BRAND_WEBSITE)
                assertThat(issueType).isEqualTo(ProductUniverseProductOptionPriceIssueType.OVERPRICED)
                assertThat(pageOptionToken).isEqualTo("pg_pageopt")
                assertThat(canonicalCrawlToken).isEqualTo("cc_crawltok")
                assertThat(capturedAt).isEqualTo(DateTime(2024, 5, 29, 16, 26, 40, DateTimeZone.UTC))
                assertThat(status).isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
                assertThat(rankingScore).isEqualTo(42.0)
                assertThat(isEgregious).isNull()
                assertThat(sourceUrl).isEqualTo("https://example.com/product")
            }
        }
    }

    @Test
    fun `INSERT persists is_egregious flag from the event when present`() {
        val event = msrpViolationInsertEvent(isEgregious = true)

        consumer.consumeBatch(listOf(event))

        transactor.callPrimaryReadOnly { session ->
            val dbProductUniverseProductOptionPrice = fetchRowsForOption(session, productOptionToken.id).single()
            assertThat(dbProductUniverseProductOptionPrice.isEgregious).isTrue()
        }
    }

    @Test
    fun `INSERT persists is_egregious flag as false when event sets it to false`() {
        val event = msrpViolationInsertEvent(isEgregious = false)

        consumer.consumeBatch(listOf(event))

        transactor.callPrimaryReadOnly { session ->
            val dbProductUniverseProductOptionPrice = fetchRowsForOption(session, productOptionToken.id).single()
            assertThat(dbProductUniverseProductOptionPrice.isEgregious).isFalse()
        }
    }

    @Test
    fun `INSERT persists source and issue type from the event when present`() {
        val event = msrpViolationInsertEvent(
            referenceMsrpMinor = "3000",
            source = ProductUniverseProductOptionPriceSource.SHOPIFY_INTEGRATION,
            issueType = ProductUniverseProductOptionPriceIssueType.UNDERPRICED,
        )

        consumer.consumeBatch(listOf(event))

        transactor.callPrimaryReadOnly { session ->
            with(fetchRowsForOption(session, productOptionToken.id).single()) {
                assertThat(source).isEqualTo(ProductUniverseProductOptionPriceSource.SHOPIFY_INTEGRATION)
                assertThat(issueType).isEqualTo(ProductUniverseProductOptionPriceIssueType.UNDERPRICED)
            }
        }
    }

    @ParameterizedTest
    @EnumSource(ProductUniverseProductOptionPriceSource::class)
    fun `ON skips every source`(source: ProductUniverseProductOptionPriceSource) {
        setMode(MsrpViolationBrandBatchMode.MSRP_VIOLATION_BRAND_BATCH_MODE_ON)

        consumer.consumeBatch(listOf(msrpViolationInsertEvent(source = source)))

        transactor.callPrimaryReadOnly { session ->
            assertThat(fetchRowsForOption(session, productOptionToken.id)).isEmpty()
        }
    }

    @ParameterizedTest
    @EnumSource(ProductUniverseProductOptionPriceIssueType::class)
    fun `ON skips SHOPIFY_INTEGRATION underpricing and overpricing`(
        issueType: ProductUniverseProductOptionPriceIssueType,
    ) {
        setMode(MsrpViolationBrandBatchMode.MSRP_VIOLATION_BRAND_BATCH_MODE_ON)

        consumer.consumeBatch(
            listOf(
                msrpViolationInsertEvent(
                    source = ProductUniverseProductOptionPriceSource.SHOPIFY_INTEGRATION,
                    issueType = issueType,
                ),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(fetchRowsForOption(session, productOptionToken.id)).isEmpty()
        }
    }

    @ParameterizedTest
    @EnumSource(
        value = MsrpViolationBrandBatchMode::class,
        names = [
            "MSRP_VIOLATION_BRAND_BATCH_MODE_UNKNOWN",
            "MSRP_VIOLATION_BRAND_BATCH_MODE_OFF",
            "MSRP_VIOLATION_BRAND_BATCH_MODE_SHADOW",
        ],
    )
    fun `SHADOW, OFF, and UNKNOWN create every source`(mode: MsrpViolationBrandBatchMode) {
        setMode(mode)

        val events = ProductUniverseProductOptionPriceSource.entries.mapIndexed { index, source ->
            msrpViolationInsertEvent(
                source = source,
                canonicalCrawlToken = "cc_crawltok_$index",
            )
        }
        consumer.consumeBatch(events)

        transactor.callPrimaryReadOnly { session ->
            assertThat(fetchRowsForOption(session, productOptionToken.id).map { it.source })
                .containsExactlyInAnyOrderElementsOf(ProductUniverseProductOptionPriceSource.entries)
        }
    }

    @Test
    fun `skips insert when matching product option and canonical crawl row already exists`() {
        val event = msrpViolationInsertEvent()

        transactor.callPrimary { session ->
            productUniverseProductOptionPriceFactory.create(
                session = session,
                productOptionToken = productOptionToken,
                productToken = scenario.productToken,
                brandToken = scenario.brandToken,
                referenceMsrp = FaireMoney(amountCents = 1111L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = "pre_existing_page",
                canonicalCrawlToken = "cc_crawltok",
                capturedAt = DateTime(2010, 1, 1, 0, 0, 0, DateTimeZone.UTC),
                status = ProductUniverseProductOptionPriceStatus.PENDING,
                rankingScore = 9.99,
            )
        }

        consumer.consumeBatch(listOf(event))

        transactor.callPrimaryReadOnly { session ->
            val rows = fetchRowsForOption(session, productOptionToken.id)
            assertThat(rows).hasSize(1)
            val dbProductUniverseProductOptionPrice = rows.single()
            with(dbProductUniverseProductOptionPrice) {
                assertThat(referenceMsrp).isEqualTo(FaireMoney(amountCents = 1111L, currency = "USD"))
                assertThat(pageOptionToken).isEqualTo("pre_existing_page")
                assertThat(rankingScore).isEqualTo(9.99)
            }
        }
    }

    @Test
    fun `MODIFY persists row when no matching row exists yet`() {
        val event = msrpViolationInsertEvent(eventName = EventName.MODIFY.name)

        consumer.consumeBatch(listOf(event))

        transactor.callPrimaryReadOnly { session ->
            val rows = fetchRowsForOption(session, productOptionToken.id)
            with(rows.single()) {
                assertThat(brandToken).isEqualTo(scenario.brandToken)
                assertThat(canonicalCrawlToken).isEqualTo("cc_crawltok")
                assertThat(referenceMsrp).isEqualTo(FaireMoney(amountCents = 1000L, currency = "USD"))
                assertThat(status).isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
                assertThat(rankingScore).isEqualTo(42.0)
            }
        }
    }

    @Test
    fun `MODIFY is a no-op when matching product option and canonical crawl row already exists`() {
        val event = msrpViolationInsertEvent(eventName = EventName.MODIFY.name)

        transactor.callPrimary { session ->
            productUniverseProductOptionPriceFactory.create(
                session = session,
                productOptionToken = productOptionToken,
                productToken = scenario.productToken,
                brandToken = scenario.brandToken,
                referenceMsrp = FaireMoney(amountCents = 1111L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = "pre_existing_page",
                canonicalCrawlToken = "cc_crawltok",
                capturedAt = DateTime(2010, 1, 1, 0, 0, 0, DateTimeZone.UTC),
                status = ProductUniverseProductOptionPriceStatus.PENDING,
                rankingScore = 9.99,
            )
        }

        consumer.consumeBatch(listOf(event))

        transactor.callPrimaryReadOnly { session ->
            val rows = fetchRowsForOption(session, productOptionToken.id)
            with(rows.single()) {
                assertThat(referenceMsrp).isEqualTo(FaireMoney(amountCents = 1111L, currency = "USD"))
                assertThat(pageOptionToken).isEqualTo("pre_existing_page")
                assertThat(rankingScore).isEqualTo(9.99)
            }
        }
    }

    @Test
    fun `no op when canonical crawl token is absent for BRAND_WEBSITE source`() {
        val event = msrpViolationInsertEvent(
            includeCanonicalCrawl = false,
        )

        consumer.consumeBatch(listOf(event))

        transactor.callPrimaryReadOnly { session ->
            assertThat(fetchRowsForOption(session, productOptionToken.id)).isEmpty()
        }
    }

    @Test
    fun `INSERT persists row when canonical crawl token is absent for SHOPIFY_INTEGRATION source`() {
        val event = msrpViolationInsertEvent(
            includeCanonicalCrawl = false,
            source = ProductUniverseProductOptionPriceSource.SHOPIFY_INTEGRATION,
        )

        consumer.consumeBatch(listOf(event))

        transactor.callPrimaryReadOnly { session ->
            val dbProductUniverseProductOptionPrice = fetchRowsForOption(session, productOptionToken.id).single()
            with(dbProductUniverseProductOptionPrice) {
                assertThat(source).isEqualTo(ProductUniverseProductOptionPriceSource.SHOPIFY_INTEGRATION)
                assertThat(pageOptionToken).isNull()
                assertThat(canonicalCrawlToken).isNull()
            }
        }
    }

    @Test
    fun `unique index on option and canonical allows multiple rows when canonical crawl token is null`() {
        val capturedAtFirst = DateTime(2011, 6, 1, 0, 0, 0, DateTimeZone.UTC)
        val capturedAtSecond = DateTime(2011, 6, 2, 0, 0, 0, DateTimeZone.UTC)

        transactor.callPrimary { session ->
            productUniverseProductOptionPriceFactory.create(
                session = session,
                productOptionToken = productOptionToken,
                productToken = scenario.productToken,
                brandToken = scenario.brandToken,
                referenceMsrp = FaireMoney(amountCents = 100L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = capturedAtFirst,
                status = ProductUniverseProductOptionPriceStatus.PENDING,
                rankingScore = 1.0,
            )
            productUniverseProductOptionPriceFactory.create(
                session = session,
                productOptionToken = productOptionToken,
                productToken = scenario.productToken,
                brandToken = scenario.brandToken,
                referenceMsrp = FaireMoney(amountCents = 200L, currency = "USD"),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = capturedAtSecond,
                status = ProductUniverseProductOptionPriceStatus.PENDING,
                rankingScore = 2.0,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val rows = fetchRowsForOption(session, productOptionToken.id)
            assertThat(rows).hasSize(2)
            assertThat(rows).allMatch { it.canonicalCrawlToken == null }
            assertThat(rows.map { it.referenceMsrp.amountCents }).containsExactlyInAnyOrder(100L, 200L)
        }
    }

    @Test
    fun `INSERT skips creation when status raw value is RESOLVED`() {
        val event = msrpViolationInsertEvent(statusRaw = "RESOLVED")

        consumer.consumeBatch(listOf(event))

        transactor.callPrimaryReadOnly { session ->
            assertThat(fetchRowsForOption(session, productOptionToken.id)).isEmpty()
        }
    }

    @Test
    fun `INSERT maps REVIEW_REQUIRED status raw value to REVIEW_REQUIRED status`() {
        val event = msrpViolationInsertEvent(statusRaw = "REVIEW_REQUIRED")

        consumer.consumeBatch(listOf(event))

        transactor.callPrimaryReadOnly { session ->
            val dbProductUniverseProductOptionPrice = fetchRowsForOption(session, productOptionToken.id).single()
            assertThat(dbProductUniverseProductOptionPrice.status)
                .isEqualTo(ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED)
        }
    }

    @Test
    fun `INSERT skips creation when retail price is already resolved against reference msrp`() {
        // BrandWithProductTestScenario sets retail price to 2000 USD. The event reference MSRP
        // of 2000 minor units in USD is an exact match, so the consumer should treat the issue
        // as already resolved.
        val event = msrpViolationInsertEvent(referenceMsrpMinor = "2000", currency = "USD")

        consumer.consumeBatch(listOf(event))

        transactor.callPrimaryReadOnly { session ->
            assertThat(fetchRowsForOption(session, productOptionToken.id)).isEmpty()
        }
    }

    @Test
    fun `INSERT proceeds when retail price is not resolved against reference msrp`() {
        // BrandWithProductTestScenario sets retail price to 2000 USD; reference MSRP of 1000
        // USD is well below the retail price (retail is 100% above reference, far outside the
        // resolution tolerance) so the consumer should still create a PENDING row.
        val event = msrpViolationInsertEvent(referenceMsrpMinor = "1000", currency = "USD")

        consumer.consumeBatch(listOf(event))

        transactor.callPrimaryReadOnly { session ->
            val dbProductUniverseProductOptionPrice = fetchRowsForOption(session, productOptionToken.id).single()
            with(dbProductUniverseProductOptionPrice) {
                assertThat(referenceMsrp).isEqualTo(FaireMoney(amountCents = 1000L, currency = "USD"))
                assertThat(status).isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
            }
        }
    }

    @Test
    fun `INSERT skips creation when the brand is in a WSP cool down`() {
        saveWholesalePriceAudit(reviewState = PricingReviewState.IN_INITIAL_REVIEW)

        consumer.consumeBatch(listOf(msrpViolationInsertEvent()))

        transactor.callPrimaryReadOnly { session ->
            assertThat(fetchRowsForOption(session, productOptionToken.id)).isEmpty()
        }
    }

    @Test
    fun `INSERT persists row when the brand's only WSP audit is silent`() {
        saveWholesalePriceAudit(reviewState = PricingReviewState.IN_INITIAL_REVIEW, isSilent = true)

        consumer.consumeBatch(listOf(msrpViolationInsertEvent()))

        transactor.callPrimaryReadOnly { session ->
            val dbProductUniverseProductOptionPrice = fetchRowsForOption(session, productOptionToken.id).single()
            assertThat(dbProductUniverseProductOptionPrice.status)
                .isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
        }
    }

    @Test
    fun `INSERT skips creation when product option has no current retail price for the event currency`() {
        // The product option only has a USD price; the event references EUR so the consumer
        // cannot verify the pricing issue and should skip row creation.
        val event = msrpViolationInsertEvent(referenceMsrpMinor = "2000", currency = "EUR")

        consumer.consumeBatch(listOf(event))

        transactor.callPrimaryReadOnly { session ->
            assertThat(fetchRowsForOption(session, productOptionToken.id)).isEmpty()
        }
    }

    @Test
    fun `INSERT stores sourceUrl as null when external_url exceeds the maximum allowed length`() {
        val overLongUrl = "a".repeat(MsrpViolationEventParser.SOURCE_URL_MAX_LENGTH + 1)
        val event = msrpViolationInsertEvent(externalUrl = overLongUrl)

        consumer.consumeBatch(listOf(event))

        transactor.callPrimaryReadOnly { session ->
            val dbProductUniverseProductOptionPrice = fetchRowsForOption(session, productOptionToken.id).single()
            assertThat(dbProductUniverseProductOptionPrice.sourceUrl).isNull()
        }
    }

    private fun fetchRowsForOption(
        session: ReadSession,
        productOptionToken: String,
    ): List<DbCatalogProductUniverseProductOptionPrice> {
        return session.createYawnCriteria(DbCatalogProductUniverseProductOptionPriceTable) { table ->
            addEq(table.productOptionToken, productOptionToken.toToken<PRODUCT_OPTION>())
        }.list()
    }

    private fun setMode(mode: MsrpViolationBrandBatchMode) {
        settingsMutator.writeSingleValue(MSRP_VIOLATION_BRAND_BATCH_MODE, mode)
    }

    private fun msrpViolationInsertEvent(
        referenceMsrpMinor: String = "1000",
        currency: String = "USD",
        statusRaw: String = "PENDING",
        includeCanonicalCrawl: Boolean = true,
        canonicalCrawlToken: String = "cc_crawltok",
        eventName: String = EventName.INSERT.name,
        isEgregious: Boolean? = null,
        externalUrl: String? = null,
        source: ProductUniverseProductOptionPriceSource? = null,
        issueType: ProductUniverseProductOptionPriceIssueType? = null,
    ): MsrpViolationDynamoDBChangeEvent {
        val newImage = mutableMapOf<String, AttributeValue>(
            MsrpViolationEventParser.BRAND_TOKEN to AttributeValue().withS(scenario.brandToken.id),
            MsrpViolationEventParser.PRODUCT_OPTION_TOKEN to AttributeValue().withS(productOptionToken.id),
            MsrpViolationEventParser.PRODUCT_TOKEN to AttributeValue().withS(scenario.productToken.id),
            MsrpViolationEventParser.CURRENCY to AttributeValue().withS(currency),
            MsrpViolationEventParser.CAPTURED_AT to AttributeValue().withS("2024-05-29T16:26:40.000Z"),
            MsrpViolationEventParser.STATUS to AttributeValue().withS(statusRaw),
            MsrpViolationEventParser.REFERENCE_MSRP_MINOR to AttributeValue().withN(referenceMsrpMinor),
        )
        if (includeCanonicalCrawl) {
            newImage[MsrpViolationEventParser.PAGE_OPTION_TOKEN] = AttributeValue().withS("pg_pageopt")
            newImage[MsrpViolationEventParser.CANONICAL_CRAWL_TOKEN] = AttributeValue().withS(canonicalCrawlToken)
            newImage[MsrpViolationEventParser.RANKING_SCORE] = AttributeValue().withN("42")
        } else {
            newImage[MsrpViolationEventParser.RANKING_SCORE] = AttributeValue().withN("5")
        }
        if (isEgregious != null) {
            newImage[MsrpViolationEventParser.IS_EGREGIOUS] = AttributeValue().withBOOL(isEgregious)
        }
        if (externalUrl != null) {
            newImage[MsrpViolationEventParser.EXTERNAL_URL] = AttributeValue().withS(externalUrl)
        }
        if (source != null) {
            newImage[MsrpViolationEventParser.SOURCE] = AttributeValue().withS(source.name)
        }
        if (issueType != null) {
            newImage[MsrpViolationEventParser.VIOLATION_TYPE] = AttributeValue().withS(issueType.name)
        }

        val event = MsrpViolationDynamoDBChangeEvent()
        event.eventName = eventName
        event.dynamodb = StreamRecord()
        event.dynamodb.newImage = newImage
        return event
    }

    private fun saveWholesalePriceAudit(reviewState: PricingReviewState, isSilent: Boolean = false) {
        val event = PricingViolationAuditEvent(
            token = Token.generate<PRICING_VIOLATION_AUDIT>(),
            version = 1L,
            brandToken = scenario.brandToken,
            documentToken = null,
            catalogVerificationCheckToken = null,
            deadlineAt = null,
            dsPartition = WSP_AUDIT_AT,
            impressionsRank = null,
            reviewState = reviewState,
            brandOutreachSentAt = null,
            comment = "",
            thirdPartySource = null,
            verificationType = VerificationType.DIRECT,
            hasEscalatedProducts = false,
            isPausedInReviewQueue = false,
            reviewSecondBatch = false,
            pricingVerifiedAt = null,
            numPricingReviewProductsIndicatingViolation = 1L,
            isSilent = isSilent,
            createdAt = WSP_AUDIT_AT,
            updatedAt = WSP_AUDIT_AT,
        )
        replicatedEntityWriteEnforcer.exceptionallyAllowReplicatedEntityWrites("MAR-470") {
            transactor.callPrimary { session ->
                val dbAudit = DbCatalogPricingViolationAudit()
                dbAudit.initialize(session, event)
                dbAudit.sync(event)
                session.save(dbAudit)
            }
        }
    }
}
