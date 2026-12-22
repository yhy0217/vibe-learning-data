package com.faire.shop_integration.backfill

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.env.Env.Companion.STAGING2
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.DbFaireBrandProduct
import com.faire.shop_integration.faire.brand.FaireBrandProductQueries
import com.faire.shop_integration.faire.brand.catalog.PriceConversionSetting
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch
import com.faire.shop_integration.faire.brand.sync.price.FaireBrandPricePusherJob
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val CSV_FILE_NAME = "faire_brand_push_product_prices.csv"
private const val CSV_HEADER =
    "product_token,use_default_margin,wholesale_percent_to_preserve,retail_percent_to_preserve"
private const val DB_RETAIL_PRICE_PERCENTAGE = 100L
private const val DB_WHOLESALE_PRICE_PERCENTAGE = 40L
private const val CSV_RETAIL_PRICE_PERCENTAGE = 100L
private const val CSV_WHOLESALE_PRICE_PERCENTAGE = 55L
private val CSV_PRICE_CONVERSION_SETTING = PriceConversionSetting(
    retailPricePercentage = CSV_RETAIL_PRICE_PERCENTAGE,
    wholesalePricePercentage = CSV_WHOLESALE_PRICE_PERCENTAGE,
)

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRICE_SYNC)
internal class FaireBrandPushProductPricesS3BackfillTest {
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
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Test
    fun `use_default_margin true publishes job with null margin`() {
        val product = createMatchedShopifyProduct()
        prepareJobAssertions()

        runBackfill(buildCsv("${product.productToken.id},true"))

        assertPublishedJob(
            product = product,
            expectedPreserveMarginOnFaire = false,
            expectedMargin = null,
        )
    }

    @Test
    fun `use_default_margin true with custom CSV margins skips row`() {
        val product = createMatchedShopifyProduct()
        prepareJobAssertions()

        runBackfill(
            buildCsv(
                "${product.productToken.id},true,$CSV_WHOLESALE_PRICE_PERCENTAGE,$CSV_RETAIL_PRICE_PERCENTAGE",
            ),
        )

        assertThat(jobPublisher.takePublishedJobs<FaireBrandPricePusherJob>()).isEmpty()
    }

    @Test
    fun `use_default_margin false preserves current margin`() {
        val product = createMatchedShopifyProduct()
        prepareJobAssertions()

        runBackfill(buildCsv("${product.productToken.id},false"))

        assertPublishedJob(
            product = product,
            expectedPreserveMarginOnFaire = true,
            expectedMargin = null,
        )
    }

    @Test
    fun `use_default_margin false with blank custom margins publishes job with null margin`() {
        val product = createMatchedShopifyProduct()
        prepareJobAssertions()

        runBackfill(buildCsv("${product.productToken.id},false,,"))

        assertPublishedJob(
            product = product,
            expectedPreserveMarginOnFaire = true,
            expectedMargin = null,
        )
    }

    @Test
    fun `use_default_margin false with CSV custom margins publishes those percentages`() {
        val product = createMatchedShopifyProduct()
        prepareJobAssertions()

        runBackfill(
            buildCsv(
                "${product.productToken.id},false,$CSV_WHOLESALE_PRICE_PERCENTAGE,$CSV_RETAIL_PRICE_PERCENTAGE",
            ),
        )

        assertPublishedJob(
            product = product,
            expectedPreserveMarginOnFaire = true,
            expectedMargin = CSV_PRICE_CONVERSION_SETTING,
        )
    }

    @Test
    fun `header row alone publishes nothing`() {
        prepareJobAssertions()

        runBackfill(CSV_HEADER)

        assertThat(jobPublisher.takePublishedJobs<FaireBrandPricePusherJob>()).isEmpty()
    }

    @Test
    fun `dry run publishes nothing`() {
        val product = createMatchedShopifyProduct()
        prepareJobAssertions()

        runBackfill(buildCsv("${product.productToken.id},false"), dryRun = true)

        assertThat(jobPublisher.takePublishedJobs<FaireBrandPricePusherJob>()).isEmpty()
    }

    @Test
    fun `invalid product token is skipped`() {
        prepareJobAssertions()

        runBackfill(buildCsv("not-a-product-token,true"))

        assertThat(jobPublisher.takePublishedJobs<FaireBrandPricePusherJob>()).isEmpty()
    }

    @Test
    fun `product token with no matched Shopify sales channel option is skipped`() {
        val productToken = Token.generate<PRODUCT>()
        prepareJobAssertions()

        runBackfill(buildCsv("${productToken.id},true"))

        assertThat(jobPublisher.takePublishedJobs<FaireBrandPricePusherJob>()).isEmpty()
    }

    @Test
    fun `product with multiple matched options publishes one job with all option match ids`() {
        val product = createMatchedShopifyProduct(numberOfOptionPairs = 2)
        prepareJobAssertions()

        runBackfill(buildCsv("${product.productToken.id},true"))

        assertThat(product.optionMatchIds).hasSize(2)
        assertPublishedJob(
            product = product,
            expectedPreserveMarginOnFaire = false,
            expectedMargin = null,
        )
    }

    @Test
    fun `soft-deleted Faire product with a stale MATCHED row is skipped`() {
        val product = createMatchedShopifyProduct()
        markFaireProductSoftDeletedWithoutTouchingMatch(product.productToken)
        assertMatchesStillMatched(product.optionMatchIds)
        prepareJobAssertions()

        runBackfill(buildCsv("${product.productToken.id},true"))

        assertThat(jobPublisher.takePublishedJobs<FaireBrandPricePusherJob>()).isEmpty()
    }

    @Test
    fun `soft-deleted Faire option is omitted from a product that still has a live matched option`() {
        val product = createMatchedShopifyProduct(numberOfOptionPairs = 2)
        val deletedOptionMatchId = product.optionMatchIds.first()
        val liveOptionMatchIds = product.optionMatchIds - deletedOptionMatchId
        markFaireProductOptionSoftDeletedWithoutTouchingMatch(deletedOptionMatchId)
        assertMatchesStillMatched(product.optionMatchIds)
        prepareJobAssertions()

        runBackfill(buildCsv("${product.productToken.id},true"))

        with(jobPublisher.takePublishedJobs<FaireBrandPricePusherJob>().single()) {
            assertThat(identifierToken).isEqualTo(product.brandLinkToken)
            assertThat(faireProductId).isEqualTo(product.faireProductId)
            assertThat(optionMatchIds).containsExactlyInAnyOrderElementsOf(liveOptionMatchIds)
            assertThat(preserveMarginOnFaire).isFalse()
            assertThat(marginToPreserveOnFaire).isNull()
            assertThat(pushPricesOnlyIfPriceSyncIsOn).isTrue()
        }
    }

    @Test
    fun `multiple rows each publish`() {
        val product1 = createMatchedShopifyProduct()
        val product2 = createMatchedShopifyProduct()
        prepareJobAssertions()

        runBackfill(
            buildCsv(
                "${product1.productToken.id},true",
                "${product2.productToken.id},false",
            ),
        )

        val jobs = jobPublisher.takePublishedJobs<FaireBrandPricePusherJob>()
        assertThat(jobs).hasSize(2)

        val jobsByFaireProductId = jobs.associateBy { it.faireProductId }
        with(jobsByFaireProductId.getValue(product1.faireProductId)) {
            assertThat(identifierToken).isEqualTo(product1.brandLinkToken)
            assertThat(optionMatchIds).containsExactlyInAnyOrderElementsOf(product1.optionMatchIds)
            assertThat(preserveMarginOnFaire).isFalse()
            assertThat(marginToPreserveOnFaire).isNull()
            assertThat(pushPricesOnlyIfPriceSyncIsOn).isTrue()
        }
        with(jobsByFaireProductId.getValue(product2.faireProductId)) {
            assertThat(identifierToken).isEqualTo(product2.brandLinkToken)
            assertThat(optionMatchIds).containsExactlyInAnyOrderElementsOf(product2.optionMatchIds)
            assertThat(preserveMarginOnFaire).isTrue()
            assertThat(marginToPreserveOnFaire).isNull()
            assertThat(pushPricesOnlyIfPriceSyncIsOn).isTrue()
        }
    }

    private fun prepareJobAssertions() {
        jobPublisher.runJobs(false)
        jobPublisher.clearAllJobs()
    }

    private fun markFaireProductSoftDeletedWithoutTouchingMatch(productToken: Token<PRODUCT>) {
        transactor.callPrimary { session ->
            val dbFaireProduct = FaireBrandProductQueries.findByToken(session, productToken)
            dbFaireProduct.lifecycle_state2 = SOFT_DELETED
            session.update(dbFaireProduct)
        }
    }

    private fun markFaireProductOptionSoftDeletedWithoutTouchingMatch(
        optionMatchId: Id<DbBrandProductOptionMatch>,
    ) {
        transactor.callPrimary { session ->
            val dbMatch = BrandProductOptionMatchQueries.findById(session, optionMatchId)
            val dbFaireProductOption = dbMatch.faire_product_option
            dbFaireProductOption.lifecycle_state2 = SOFT_DELETED
            session.update(dbFaireProductOption)
        }
    }

    private fun assertMatchesStillMatched(optionMatchIds: Set<Id<DbBrandProductOptionMatch>>) {
        transactor.callPrimaryReadOnly { session ->
            val dbMatches = BrandProductOptionMatchQueries.findByIds(session, optionMatchIds)
            assertThat(dbMatches).hasSize(optionMatchIds.size)
            assertThat(dbMatches.map { it.match_status }).containsOnly(MatchStatus.MATCHED)
        }
    }

    private fun createMatchedShopifyProduct(numberOfOptionPairs: Int = 1): ProductFixture {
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
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = numberOfOptionPairs,
        )
        val faireProduct = testProducts.faireProducts.single()
        val productToken = faireProduct.token!!.toToken<PRODUCT>()
        val productOptionTokens = faireProduct.options.map { it.token!!.toToken<PRODUCT_OPTION>() }
        return transactor.callPrimaryReadOnly { session ->
            val matches = BrandProductOptionMatchQueries.findMatchedByFaireOptionTokens(
                session,
                brandsPosTester.getBrandLinkId(),
                productOptionTokens,
            )
            ProductFixture(
                productToken = productToken,
                optionMatchIds = matches.mapToSet { it.id },
                faireProductId = matches.mapToSet { it.faire_product_option.productId }.single(),
                brandLinkToken = brandsPosTester.brandLinkToken!!,
            )
        }
    }

    private fun assertPublishedJob(
        product: ProductFixture,
        expectedPreserveMarginOnFaire: Boolean,
        expectedMargin: PriceConversionSetting?,
    ) {
        with(jobPublisher.takePublishedJobs<FaireBrandPricePusherJob>().single()) {
            assertThat(identifierToken).isEqualTo(product.brandLinkToken)
            assertThat(faireProductId).isEqualTo(product.faireProductId)
            assertThat(optionMatchIds).containsExactlyInAnyOrderElementsOf(product.optionMatchIds)
            assertThat(preserveMarginOnFaire).isEqualTo(expectedPreserveMarginOnFaire)
            assertThat(marginToPreserveOnFaire).isEqualTo(expectedMargin)
            assertThat(pushPricesOnlyIfPriceSyncIsOn).isTrue()
        }
    }

    private fun runBackfill(csv: String, dryRun: Boolean = false) {
        env.of(STAGING2) {
            uploadCsv(csv)
            backfila.runBackfill<FaireBrandPushProductPricesS3Backfill, FaireBrandPushProductPricesS3Backfill.Parameters>(
                params = FaireBrandPushProductPricesS3Backfill.Parameters(csvFileName = CSV_FILE_NAME),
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

    private data class ProductFixture(
        val productToken: Token<PRODUCT>,
        val optionMatchIds: Set<Id<DbBrandProductOptionMatch>>,
        val faireProductId: Id<DbFaireBrandProduct>,
        val brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
    )
}
