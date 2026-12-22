package com.faire.shop_integration.backfill

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.env.Env.Companion.STAGING2
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.jobqueue.TestJobPublisher
import com.faire.shop_integration.faire.brand.catalog.PriceConversionSetting
import com.faire.shop_integration.faire.brand.sync.price.FaireBrandPushAllPricesJob
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val CSV_FILE_NAME = "faire_brand_push_all_prices.csv"
private const val CSV_HEADER =
    "brand_token,use_default_margin,wholesale_percentage_to_preserve,retail_percentage_to_preserve"
private const val DB_RETAIL_PRICE_PERCENTAGE = 100L
private const val DB_WHOLESALE_PRICE_PERCENTAGE = 40L
private const val CSV_RETAIL_PRICE_PERCENTAGE = 100L
private const val CSV_WHOLESALE_PRICE_PERCENTAGE = 55L

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRICE_SYNC)
internal class FaireBrandPushAllPricesS3BackfillTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var env: FakeEnv

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Test
    fun `use_default_margin true publishes job with null margin`() {
        val brand = createLinkedShopifyBrandLinkWithCustomMargins()
        prepareJobAssertions()

        runBackfill(buildCsv("${brand.brandToken.id},true"))

        with(jobPublisher.takePublishedJobs<FaireBrandPushAllPricesJob>().single()) {
            assertThat(identifierToken).isEqualTo(brand.brandLinkToken)
            assertThat(pushPricesOnlyIfPriceSyncIsOn).isTrue()
            assertThat(marginToPreserveOnFaire).isNull()
        }
    }

    @Test
    fun `use_default_margin true with custom CSV margins skips row`() {
        val brand = createLinkedShopifyBrandLinkWithCustomMargins()
        prepareJobAssertions()

        runBackfill(
            buildCsv(
                "${brand.brandToken.id},true,$CSV_WHOLESALE_PRICE_PERCENTAGE,$CSV_RETAIL_PRICE_PERCENTAGE",
            ),
        )

        assertThat(jobPublisher.takePublishedJobs<FaireBrandPushAllPricesJob>()).isEmpty()
    }

    @Test
    fun `use_default_margin false publishes job with current price conversion setting`() {
        val brand = createLinkedShopifyBrandLinkWithCustomMargins()
        prepareJobAssertions()

        runBackfill(buildCsv("${brand.brandToken.id},false"))

        with(jobPublisher.takePublishedJobs<FaireBrandPushAllPricesJob>().single()) {
            assertThat(identifierToken).isEqualTo(brand.brandLinkToken)
            assertThat(pushPricesOnlyIfPriceSyncIsOn).isTrue()
            assertThat(marginToPreserveOnFaire).isEqualTo(
                PriceConversionSetting(
                    retailPricePercentage = DB_RETAIL_PRICE_PERCENTAGE,
                    wholesalePricePercentage = DB_WHOLESALE_PRICE_PERCENTAGE,
                ),
            )
        }
    }

    @Test
    fun `use_default_margin false with blank custom margins falls back to database setting`() {
        val brand = createLinkedShopifyBrandLinkWithCustomMargins()
        prepareJobAssertions()

        runBackfill(buildCsv("${brand.brandToken.id},false,,"))

        with(jobPublisher.takePublishedJobs<FaireBrandPushAllPricesJob>().single()) {
            assertThat(marginToPreserveOnFaire).isEqualTo(
                PriceConversionSetting(
                    retailPricePercentage = DB_RETAIL_PRICE_PERCENTAGE,
                    wholesalePricePercentage = DB_WHOLESALE_PRICE_PERCENTAGE,
                ),
            )
        }
    }

    @Test
    fun `use_default_margin false with CSV custom margins publishes those percentages`() {
        val brand = createLinkedShopifyBrandLinkWithCustomMargins()
        prepareJobAssertions()

        runBackfill(
            buildCsv(
                "${brand.brandToken.id},false,$CSV_WHOLESALE_PRICE_PERCENTAGE,$CSV_RETAIL_PRICE_PERCENTAGE",
            ),
        )

        with(jobPublisher.takePublishedJobs<FaireBrandPushAllPricesJob>().single()) {
            assertThat(identifierToken).isEqualTo(brand.brandLinkToken)
            assertThat(marginToPreserveOnFaire).isEqualTo(
                PriceConversionSetting(
                    retailPricePercentage = CSV_RETAIL_PRICE_PERCENTAGE,
                    wholesalePricePercentage = CSV_WHOLESALE_PRICE_PERCENTAGE,
                ),
            )
        }
    }

    @Test
    fun `header row alone publishes nothing`() {
        prepareJobAssertions()

        runBackfill(CSV_HEADER)

        assertThat(jobPublisher.takePublishedJobs<FaireBrandPushAllPricesJob>()).isEmpty()
    }

    @Test
    fun `dry run publishes nothing`() {
        val brand = createLinkedShopifyBrandLinkWithCustomMargins()
        prepareJobAssertions()

        runBackfill(buildCsv("${brand.brandToken.id},false"), dryRun = true)

        assertThat(jobPublisher.takePublishedJobs<FaireBrandPushAllPricesJob>()).isEmpty()
    }

    @Test
    fun `brand token with no active Shopify link is skipped`() {
        val brandToken = Token.generate<BRAND>()
        prepareJobAssertions()

        runBackfill(buildCsv("${brandToken.id},true"))

        assertThat(jobPublisher.takePublishedJobs<FaireBrandPushAllPricesJob>()).isEmpty()
    }

    @Test
    fun `multiple rows each publish`() {
        val brand1 = createLinkedShopifyBrandLinkWithCustomMargins()
        val brand2 = createLinkedShopifyBrandLinkWithCustomMargins()
        prepareJobAssertions()

        runBackfill(
            buildCsv(
                "${brand1.brandToken.id},true",
                "${brand2.brandToken.id},false",
            ),
        )

        val jobs = jobPublisher.takePublishedJobs<FaireBrandPushAllPricesJob>()
        assertThat(jobs).hasSize(2)

        val jobsByBrandLink = jobs.associateBy { it.identifierToken }
        with(jobsByBrandLink.getValue(brand1.brandLinkToken)) {
            assertThat(marginToPreserveOnFaire).isNull()
        }
        with(jobsByBrandLink.getValue(brand2.brandLinkToken)) {
            assertThat(marginToPreserveOnFaire).isEqualTo(
                PriceConversionSetting(
                    retailPricePercentage = DB_RETAIL_PRICE_PERCENTAGE,
                    wholesalePricePercentage = DB_WHOLESALE_PRICE_PERCENTAGE,
                ),
            )
        }
    }

    private fun prepareJobAssertions() {
        jobPublisher.runJobs(false)
        jobPublisher.clearAllJobs()
    }

    private fun createLinkedShopifyBrandLinkWithCustomMargins(): BrandLinkFixture {
        val brandToken = Token.generate<BRAND>()
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .brand(brandToken)
            .shopifyStoreId("shop-${brandToken.id}")
            .completeIntegrationOnboarding()
            .buildBrandTester()
        brandsPosTester.updatePriceConversionSettings(
            retailPriceConversionPercentage = DB_RETAIL_PRICE_PERCENTAGE,
            wholesalePriceConversionPercentage = DB_WHOLESALE_PRICE_PERCENTAGE,
        )
        return BrandLinkFixture(
            brandToken = brandToken,
            brandLinkToken = brandsPosTester.brandLinkToken!!,
        )
    }

    private fun runBackfill(csv: String, dryRun: Boolean = false) {
        env.of(STAGING2) {
            uploadCsv(csv)
            backfila.runBackfill<FaireBrandPushAllPricesS3Backfill, FaireBrandPushAllPricesS3Backfill.Parameters>(
                params = FaireBrandPushAllPricesS3Backfill.Parameters(csvFileName = CSV_FILE_NAME),
                dryRun = dryRun,
            )
        }
    }

    private fun uploadCsv(content: String) {
        s3Client.put(
            bucketName = S3Buckets.getTempEngineeringBucket(env),
            fileName = CSV_FILE_NAME,
            content = content,
        )
    }

    private fun buildCsv(vararg rows: String): String {
        return (listOf(CSV_HEADER) + rows).joinToString("\n")
    }

    private data class BrandLinkFixture(
        val brandToken: Token<BRAND>,
        val brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
    )
}
