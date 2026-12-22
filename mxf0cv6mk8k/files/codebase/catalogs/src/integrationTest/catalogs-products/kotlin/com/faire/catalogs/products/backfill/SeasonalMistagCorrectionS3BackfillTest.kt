package com.faire.catalogs.products.backfill

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.backfill.SeasonalMistagCorrectionRowsMetric.Labels
import com.faire.catalogs.products.backfill.SeasonalMistagCorrectionRowsMetric.Outcome
import com.faire.catalogs.products.service.ReturnabilityUpdater
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.env.Env
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.TestClock
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product.NonReturnableReason
import com.faire.proto.data.Product.NonReturnableReason.CBD
import com.faire.proto.data.Product.NonReturnableReason.HOLIDAY
import com.faire.proto.data.Product.NonReturnableReason.OVER_RETAIL_PRICE_LIMIT
import com.faire.settings.ProductSetting.MAX_RETURNABLE_PRODUCT_RETAIL_PRICE
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@MiskTest(startService = true)
@TagProductArea(ProductArea.RETURNS)
@ExtendWith(TestMetricsExtension::class)
internal class SeasonalMistagCorrectionS3BackfillTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var env: Env

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var returnabilityUpdater: ReturnabilityUpdater

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setUp() {
        clock.setNow(DateTime(2025, 12, 15, 11, 12, 13))
        brand = brandBuilderProvider.get().build()
        brandUserTesterFactory.signUp(brand)
    }

    @Test
    fun `ignores the seasonal reason on every listed eligible product`() {
        val first = createHolidayProduct()
        val second = createHolidayProduct()
        eventBus.clearAllEvents()
        uploadToS3(first.id, second.id)

        backfila.runBackfill<SeasonalMistagCorrectionS3Backfill>()

        listOf(first, second).forEach { assertReturnability(it, nonReturnableReason = null, ignoredReason = HOLIDAY) }
        assertThat(eventBus.listPublishedEvents<ProductEvent>().filter { it.token == first })
            .isNotEmpty()
            .allMatch { it.nonReturnableReason == null }
        assertOutcome(Outcome.APPLIED, count = 2)
    }

    @Test
    fun `applies a product listed twice in one batch once`() {
        val product = createHolidayProduct()
        uploadToS3(product.id, product.id)

        backfila.runBackfill<SeasonalMistagCorrectionS3Backfill>()

        assertReturnability(product, nonReturnableReason = null, ignoredReason = HOLIDAY)
        assertOutcome(Outcome.APPLIED, count = 1)
        assertOutcome(Outcome.ALREADY_OVERRIDDEN, count = 1)
    }

    @Test
    fun `skips products that are not eligible`() {
        val missing = "p_doesnotexist".toToken<PRODUCT>()
        val overridden = createHolidayProduct()
        returnabilityUpdater.updateNonReturnability(overridden, CBD)
        val notSeasonal = productBuilderProvider.get().setName("Coffee mug").build(brand).token!!.toToken<PRODUCT>()
        uploadToS3(missing.id, overridden.id, notSeasonal.id)

        backfila.runBackfill<SeasonalMistagCorrectionS3Backfill>()

        assertReturnability(overridden, nonReturnableReason = HOLIDAY, ignoredReason = CBD)
        assertReturnability(notSeasonal, nonReturnableReason = null, ignoredReason = null)
        assertOutcome(Outcome.MISSING, count = 1)
        assertOutcome(Outcome.ALREADY_OVERRIDDEN, count = 1)
        assertOutcome(Outcome.NO_LONGER_SEASONAL, count = 1)
    }

    @Test
    fun `skips the header and counts malformed rows, including rows from the old arm format`() {
        val product = createHolidayProduct()
        uploadToS3("not_a_token", "${product.id},TREATMENT", "${product.id}~signature,CONTROL", "${product.id},extra")

        backfila.runBackfill<SeasonalMistagCorrectionS3Backfill>()

        assertReturnability(product, nonReturnableReason = HOLIDAY, ignoredReason = null)
        assertOutcome(Outcome.INVALID, count = 4)
    }

    @Test
    fun `dry run counts outcomes without writing products`() {
        val product = createHolidayProduct()
        uploadToS3(product.id, "bad_row")

        backfila.runBackfill<SeasonalMistagCorrectionS3Backfill>(dryRun = true)

        assertReturnability(product, nonReturnableReason = HOLIDAY, ignoredReason = null)
        assertOutcome(Outcome.WOULD_APPLY, count = 1, dryRun = true)
        assertOutcome(Outcome.INVALID, count = 1, dryRun = true)
    }

    @Test
    fun `replaying preserves an intervening override`() {
        val product = createHolidayProduct()
        uploadToS3(product.id)
        backfila.runBackfill<SeasonalMistagCorrectionS3Backfill>()
        returnabilityUpdater.updateNonReturnability(product, CBD)

        backfila.runBackfill<SeasonalMistagCorrectionS3Backfill>()

        assertReturnability(product, nonReturnableReason = HOLIDAY, ignoredReason = CBD)
        assertOutcome(Outcome.APPLIED, count = 1)
        assertOutcome(Outcome.ALREADY_OVERRIDDEN, count = 1)
    }

    @Test
    fun `recomputes remaining final-sale reasons instead of clearing them`() {
        val product = createHolidayProduct()
        settingsMutator.writeSingleValue(MAX_RETURNABLE_PRODUCT_RETAIL_PRICE, moneyOf(1L, USD))
        uploadToS3(product.id)

        backfila.runBackfill<SeasonalMistagCorrectionS3Backfill>()

        assertReturnability(product, nonReturnableReason = OVER_RETAIL_PRICE_LIMIT, ignoredReason = HOLIDAY)
    }

    private fun createHolidayProduct(): Token<PRODUCT> {
        val token = productBuilderProvider.get().setName("Christmas Carol").build(brand).token!!.toToken<PRODUCT>()
        assertReturnability(token, nonReturnableReason = HOLIDAY, ignoredReason = null)
        return token
    }

    private fun assertReturnability(
        product: Token<PRODUCT>,
        nonReturnableReason: NonReturnableReason?,
        ignoredReason: NonReturnableReason?,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, product)
            assertThat(dbProduct.nonReturnableReason).isEqualTo(nonReturnableReason)
            assertThat(dbProduct.ignoredNonReturnableReason).isEqualTo(ignoredReason)
        }
    }

    private fun assertOutcome(outcome: Outcome, count: Int, dryRun: Boolean = false) {
        assertThatMetric(SeasonalMistagCorrectionRowsMetric)
            .withLabels(Labels.OUTCOME withValue outcome, Labels.DRY_RUN withValue dryRun)
            .hasCountOf(count)
    }

    private fun uploadToS3(vararg rows: String) {
        s3Client.put(
            bucketName = S3Buckets.getTempEngineeringBucket(env),
            fileName = SeasonalMistagCorrectionS3Backfill.FILE_NAME,
            content = (listOf("PRODUCT_TOKEN") + rows).joinToString("\n"),
        )
    }
}
