package com.faire.shop_integration.faire.brand.sync.price

import com.faire.catalogs.products.deleteProduct
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting
import com.faire.shop_integration.BrandMatchRequest
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsRequest
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.FaireBrandProductQueries
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatchTable
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.callPrimaryReadOnlyWithoutIndexChecking
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.TestShopifyProductFactory
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Module
import com.google.inject.Provider
import com.google.inject.Provides
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRICE_SYNC)
internal class FaireBrandPushAllPricesJobHandlerTest {
    @MiskTestModule
    val module: Module = Modules.override(
        TestBrandsShopifyModule(),
    ).with(
        object : KAbstractModule() {
            @Provides
            @Singleton
            @Named("faireProductPushAllPricesBatchSize")
            fun faireProductPushAllPricesBatchSize(): Int = 2
        },
    )

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var faireBrandPushAllPricesJobHandler: FaireBrandPushAllPricesJobHandler

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandLinkId: Id<DbBrandLink>

    @BeforeEach
    fun setup() {
        shopifyClient.addLocation("location 1")
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandLinkId = brandsPosTester.getBrandLinkId()
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                brandsPosTester.getBrandSettings().copy(pushPrices = true),
            ),
        )

        // TODO(FD-234190): remove this once we can always run SKU matching before auto product creation
        // disable auto product creation because some tests on this class rely on the automatic SKU matching feature to
        // match products and options, however the automatic product creation also runs and creates new products before
        // they are matched which interferes with the tests.
        settingsMutator.writeSingleValue(
            ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )
    }

    @Test
    fun `job only runs when push prices setting is on`() {
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                brandsPosTester.getBrandSettings().copy(pushPrices = false),
            ),
        )

        val faireBrandPricePusherJob = FaireBrandPushAllPricesJob(brandsPosTester.brandLinkToken!!)
        assertThat(faireBrandPushAllPricesJobHandler.handle(faireBrandPricePusherJob).state).isEqualTo(RunState.ABORTED)

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                brandsPosTester.getBrandSettings().copy(pushPrices = true),
            ),
        )

        assertThat(faireBrandPushAllPricesJobHandler.handle(faireBrandPricePusherJob).state).isEqualTo(RunState.DONE)
    }

    @Test
    fun `job publishes push price jobs for all matches by product`() {
        // create 2 products with option matches
        // create some products with no matches
        val matchedTestProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 2,
            numberOfOptionPairsPerProduct = 1,
        ).faireProducts.take(2)
        brandShopifyIntegrationTestHelper.seedUnmatchedFaireProduct(brandToken = brandsPosTester.brandToken, numberOfOptions = 2)

        // clear any previous jobs
        jobPublisher.takePublishedJobs<FaireBrandPricePusherJob>()

        val faireBrandPricePusherJob = FaireBrandPushAllPricesJob(brandsPosTester.brandLinkToken!!)
        faireBrandPushAllPricesJobHandler.handle(faireBrandPricePusherJob)

        val optionMatchIdSets = transactor.callPrimaryReadOnly { session ->
            val tokens = matchedTestProducts.map { it.token!!.toToken<PRODUCT>() }
            val dbProducts = FaireBrandProductQueries.findByTokens(session, tokens)
            dbProducts.map { product ->
                BrandProductOptionMatchQueries.findMatchedByFaireOptionTokens(
                    session = session,
                    brandLinkId = brandLinkId,
                    faireOptionTokens = product.options.map { it.token },
                ).mapToSet { it.id }
            }
        }

        assertThat(optionMatchIdSets).hasSize(2)

        val jobs = jobPublisher.takePublishedJobs<FaireBrandPricePusherJob>()
        assertThat(jobs.map { it.optionMatchIds }).containsExactlyInAnyOrderElementsOf(optionMatchIdSets)
    }

    @Test
    fun `job only publishes push price jobs for matches in state MATCHED`() {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 3,
            numberOfOptionPairsPerProduct = 1,
        )

        val faireProductToDelete = testProducts.faireProducts[0]

        serviceEventFixture.deleteProduct(
            brandToken = brandsPosTester.brandToken,
            productToken = faireProductToDelete.token!!.toToken(),
        )
        clock.advance(1, TimeUnit.DAYS)
        brandsPosTester.runFaireBrandPullTasks()

        assertThat(getSingleDbBrandProductOptionMatchIdByMatchStatus(MatchStatus.DELETED_FROM_FAIRE)).isNotNull()

        val faireProductToIgnore = testProducts.faireProducts[1]
        brandsPosTester.matchSingle(
            productOptionToken = faireProductToIgnore.options.single().token!!.toToken(),
            externalOptionId = null,
            matchStatus = BrandMatchRequest.BrandMatch.ManualMatchStatus.IGNORED,
        )

        assertThat(getSingleDbBrandProductOptionMatchIdByMatchStatus(MatchStatus.IGNORED)).isNotNull()

        val faireBrandPricePusherJob = FaireBrandPushAllPricesJob(brandsPosTester.brandLinkToken!!)
        faireBrandPushAllPricesJobHandler.handle(faireBrandPricePusherJob)

        val matchedOptionMatchId = getSingleDbBrandProductOptionMatchIdByMatchStatus(MatchStatus.MATCHED)

        // clear any previous jobs
        jobPublisher.takePublishedJobs<FaireBrandPricePusherJob>()

        jobPublisher.publish(FaireBrandPushAllPricesJob(brandsPosTester.brandLinkToken!!))
        val jobs = jobPublisher.takePublishedJobs<FaireBrandPricePusherJob>()
        assertThat(jobs.map { it.optionMatchIds }.flatten()).containsExactly(matchedOptionMatchId)
    }

    @Test
    fun `job runs when repushAllPrices is true regardless of whether price sync setting is on`() {
        jobPublisher.clearJobs<FaireBrandPushAllPricesJob>()

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(pushPrices = false),
                repushAllPrices = false,
            ),
        )

        assertThat(jobPublisher.publishedJobsCount<FaireBrandPushAllPricesJob>()).isEqualTo(0)

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(pushPrices = true),
                repushAllPrices = false,
            ),
        )

        assertThat(jobPublisher.publishedJobsCount<FaireBrandPushAllPricesJob>()).isEqualTo(0)

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(pushPrices = false),
                repushAllPrices = true,
            ),
        )

        assertThat(jobPublisher.publishedJobsCount<FaireBrandPushAllPricesJob>()).isEqualTo(1)

        // reset the job count
        jobPublisher.clearJobs<FaireBrandPushAllPricesJob>()

        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                settings = brandsPosTester.getBrandSettings().copy(pushPrices = true),
                repushAllPrices = true,
            ),
        )

        assertThat(jobPublisher.publishedJobsCount<FaireBrandPushAllPricesJob>()).isEqualTo(1)
    }

    @Test
    fun `pagination orders by product id and includes all products with multiple option matches`() {
        val numProducts = 5

        // Create 5 Shopify products
        val shopifyProducts = (1..numProducts).map { index ->
            shopifyClient.addProduct(
                TestShopifyProductFactory.buildShopifyProduct(
                    productIndex = index,
                    numberOfVariants = 1,
                ),
            )
        }
        brandsPosTester.runShopifyProductPullTasks()

        // Create 5 Faire products
        val faireProducts = (1..numProducts).map {
            brandShopifyIntegrationTestHelper.seedUnmatchedFaireProduct(brandToken = brandsPosTester.brandToken, numberOfOptions = 1)
        }
        brandsPosTester.runFaireBrandPullTasks()

        // Match them in reverse order to ensure match IDs are out of order relative to product IDs
        transactor.callPrimary { session ->
            val matches = session.createYawnCriteria(DbBrandProductOptionMatchTable).list()
            for (match in matches) {
                session.delete(match)
            }
        }
        for (i in 0..(numProducts - 1)) {
            val faireProduct = faireProducts[numProducts - 1 - i]
            val shopifyProduct = shopifyProducts[i]
            brandsPosTester.matchSingle(
                productOptionToken = faireProduct.options.single().token!!.toToken(),
                externalOptionId = shopifyProduct.variants.single().id.toString(),
                matchStatus = BrandMatchRequest.BrandMatch.ManualMatchStatus.MATCHED,
            )
        }

        jobPublisher.clearJobs<FaireBrandPricePusherJob>()

        val faireBrandPricePusherJob = FaireBrandPushAllPricesJob(brandsPosTester.brandLinkToken!!)
        faireBrandPushAllPricesJobHandler.handle(faireBrandPricePusherJob)

        val optionMatchIdSets = transactor.callPrimaryReadOnly { session ->
            val tokens = faireProducts.map { it.token!!.toToken<PRODUCT>() }
            val dbProducts = FaireBrandProductQueries.findByTokens(session, tokens)
            dbProducts.map { product ->
                BrandProductOptionMatchQueries.findMatchedByFaireOptionTokens(
                    session = session,
                    brandLinkId = brandLinkId,
                    faireOptionTokens = product.options.map { it.token },
                ).mapToSet { it.id }
            }
        }

        assertThat(optionMatchIdSets).hasSize(numProducts)

        // All 5 products should have price push jobs published
        val jobs = jobPublisher.takePublishedJobs<FaireBrandPricePusherJob>()
        assertThat(jobs).hasSize(numProducts)
        assertThat(jobs.map { it.optionMatchIds }).containsExactlyInAnyOrderElementsOf(optionMatchIdSets)
    }

    @Test
    fun `push all prices job includes all options when product has more options than batch size`() {
        // Batch size is 2, so create a product with 3 options to ensure pagination within a single product
        val numberOfOptions = 3

        // Create a Shopify product with 3 variants
        val shopifyProduct = shopifyClient.addProduct(
            TestShopifyProductFactory.buildShopifyProduct(
                productIndex = 1,
                numberOfVariants = numberOfOptions,
            ),
        )
        brandsPosTester.runShopifyProductPullTasks()

        // Create a Faire product with 3 options
        val faireProduct = brandShopifyIntegrationTestHelper.seedUnmatchedFaireProduct(brandToken = brandsPosTester.brandToken, numberOfOptions = numberOfOptions)
        brandsPosTester.runFaireBrandPullTasks()

        // Match all 3 options
        for (i in 0 until numberOfOptions) {
            brandsPosTester.matchSingle(
                productOptionToken = faireProduct.options[i].token!!.toToken(),
                externalOptionId = shopifyProduct.variants[i].id.toString(),
                matchStatus = BrandMatchRequest.BrandMatch.ManualMatchStatus.MATCHED,
            )
        }

        jobPublisher.clearJobs<FaireBrandPricePusherJob>()

        val faireBrandPushAllPricesJob = FaireBrandPushAllPricesJob(brandsPosTester.brandLinkToken!!)
        faireBrandPushAllPricesJobHandler.handle(faireBrandPushAllPricesJob)

        // Verify that all 3 option matches are included in the published job
        val expectedOptionMatchIds = transactor.callPrimaryReadOnly { session ->
            BrandProductOptionMatchQueries.findMatchedByFaireOptionTokens(
                session = session,
                brandLinkId = brandLinkId,
                faireOptionTokens = faireProduct.options.map { it.token!!.toToken() },
            ).mapToSet { it.id }
        }

        assertThat(expectedOptionMatchIds).hasSize(numberOfOptions)

        val jobs = jobPublisher.takePublishedJobs<FaireBrandPricePusherJob>()
        // Since the product has 3 options and they span multiple batches, they should be grouped together
        // into a single job for the product
        assertThat(jobs).hasSize(1)
        assertThat(jobs.single().optionMatchIds).containsExactlyInAnyOrderElementsOf(expectedOptionMatchIds)
    }

    private fun getSingleDbBrandProductOptionMatchIdByMatchStatus(matchStatus: MatchStatus): Id<DbBrandProductOptionMatch> {
        return transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            BrandProductOptionMatchQueries.findIdsByMatchStatus(
                session = session,
                brandLinkId = brandLinkId,
                matchStatus = matchStatus,
            ).single()
        }
    }
}
