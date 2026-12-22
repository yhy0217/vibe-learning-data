package com.faire.shop_integration.faire.brand

import com.faire.catalogs.products.deleteProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.retailers.internal_service.InternalOrderItem
import com.faire.shop_integration.faire.brand.catalog.sync.RemoveFaireSalesChannelForShopifyProductChunkJob
import com.faire.shop_integration.faire.brand.product_match.PushFaireBrandInventoryForPosOptionsJob
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandFulfillmentPusherJob
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandFulfillmentPusherJobHandler
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandOrderCancellerJob
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandOrderCancellerJobHandler
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandOrderMatchChangedEventJob
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandOrderPullerJob
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandOrderPullerJobHandler
import com.faire.shop_integration.faire.brand.sync.brandorder.PullSingleFaireBrandOrderJob
import com.faire.shop_integration.faire.brand.sync.brandorder.PullSingleFaireBrandOrderJobHandler
import com.faire.shop_integration.faire.brand.sync.brandorder.ResyncFaireBrandInventoryOnOrderCancellationJob
import com.faire.shop_integration.faire.brand.sync.brandorder.ResyncFaireBrandInventoryOnOrderCancellationJobHandler
import com.faire.shop_integration.faire.brand.sync.inventory.FaireBrandInventoryPusherJob
import com.faire.shop_integration.faire.brand.sync.inventory.FaireBrandInventoryPusherJobHandler
import com.faire.shop_integration.faire.brand.sync.product.FaireBrandProductDeletedJobHandler
import com.faire.shop_integration.faire.brand.sync.product.FaireBrandProductPullerJob
import com.faire.shop_integration.faire.brand.sync.product.FaireBrandProductPullerJobHandler
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.DecoyBrandLinkSeeder
import com.faire.test.shop_integration.DecoyBrandLinkSeeder.Companion.SECOND_TEST_SHOP_ID
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakePublicationsGraphQLClient
import com.faire.test.shop_integration.clients.shopify.ShopifyMerchantDataStores
import com.faire.test.shop_integration.clients.shopify.entities.Publication
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Injector
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private const val SECOND_STORE_ORDERED_PRODUCT_ID = 900L
private const val SECOND_STORE_ORDERED_PRODUCT_SKU = "second-store-ordered-sku"
private const val SECOND_STORE_DELETED_PRODUCT_ID = 901L
private const val SECOND_STORE_DELETED_PRODUCT_SKU = "second-store-deleted-sku"
private const val FAIRE_SALES_CHANNEL_PUBLICATION_ID = 123456789101L
private const val FAIRE_SALES_CHANNEL_PUBLICATION_HANDLE = "faire-wholesale"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_INTEGRATIONS)
internal class BrandKeyedJobsAfterUnlinkBaselineTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var injector: Injector

    @Inject
    private lateinit var decoyBrandLinkSeeder: DecoyBrandLinkSeeder

    @Inject
    private lateinit var brandLinkScoping: BrandLinkScoping

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var publicationsGraphQLClient: FakePublicationsGraphQLClient

    @Inject
    private lateinit var shopifyMerchantDataStores: ShopifyMerchantDataStores

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandToken: Token<BRAND>
    private lateinit var firstPosLinkToken: Token<RETAILER_POS_LINK>
    private lateinit var faireOptionToken: Token<PRODUCT_OPTION>
    private lateinit var deletedFaireProductToken: Token<PRODUCT>
    private lateinit var deletedFaireOptionToken: Token<PRODUCT_OPTION>
    private lateinit var brandOrder: InternalBrandOrder

    @BeforeEach
    fun setUp() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .completeIntegrationOnboarding()
            .buildBrandTester()
        brandToken = brandsPosTester.brandToken
        firstPosLinkToken = brandsPosTester.posLinkToken!!
        brandsPosTester.togglePushOrderSetting(true)
        brandsPosTester.toggleInventorySyncSetting(true)

        val faireProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 2,
            numberOfOptionPairsPerProduct = 1,
        ).faireProducts
        val faireProduct = faireProducts.first()
        val deletedFaireProduct = faireProducts.last()
        deletedFaireProductToken = deletedFaireProduct.token!!.toToken()
        deletedFaireOptionToken = deletedFaireProduct.options.single().token!!.toToken()
        faireOptionToken = faireProduct.options.single().token!!.toToken()
        brandOrder = brandFaireInternalClient.createOrderWithDefaults(
            InternalBrandOrder(
                brandToken = brandToken.id,
                items = listOf(
                    InternalOrderItem(
                        productToken = faireProduct.token!!,
                        productOptionToken = faireProduct.options.single().token!!,
                    ),
                ),
            ),
        )

        jobPublisher.runJobs(shouldRunJobs = false)
        jobPublisher.clearJobs<PushFaireBrandInventoryForPosOptionsJob>()
        jobPublisher.clearJobs<FaireBrandOrderMatchChangedEventJob>()
    }

    @Test
    fun `jobs queued for an unlinked link run under the brand's other linked link`() {
        val secondPosLinkToken = decoyBrandLinkSeeder.seedActiveLink(
            brandToken = brandToken,
            shopifyStoreId = SECOND_TEST_SHOP_ID,
            updatedAt = clock.currentDateTime().plusHours(1),
        )
        decoyBrandLinkSeeder.moveToLinked(secondPosLinkToken)
        decoyBrandLinkSeeder.completeOnboardingAndReleaseProductStatusSync(secondPosLinkToken)
        decoyBrandLinkSeeder.enableOrderAndInventorySync(secondPosLinkToken)
        decoyBrandLinkSeeder.seedMatchedPosProduct(
            posLinkToken = secondPosLinkToken,
            faireProductOptionToken = faireOptionToken,
            externalProductId = SECOND_STORE_ORDERED_PRODUCT_ID,
            sku = SECOND_STORE_ORDERED_PRODUCT_SKU,
        )
        decoyBrandLinkSeeder.seedMatchedPosProduct(
            posLinkToken = secondPosLinkToken,
            faireProductOptionToken = deletedFaireOptionToken,
            externalProductId = SECOND_STORE_DELETED_PRODUCT_ID,
            sku = SECOND_STORE_DELETED_PRODUCT_SKU,
        )
        shopifyMerchantDataStores.initializeMerchantDataStore(SECOND_TEST_SHOP_ID)
        publicationsGraphQLClient.updateListOfPublicationsForMerchant(
            merchantId = SECOND_TEST_SHOP_ID,
            publications = listOf(
                Publication(id = FAIRE_SALES_CHANNEL_PUBLICATION_ID, appHandle = FAIRE_SALES_CHANNEL_PUBLICATION_HANDLE),
            ),
        )
        decoyBrandLinkSeeder.moveToUnlinked(firstPosLinkToken)
        replicateProductDeletion(deletedFaireProductToken)
        val secondBrandLinkToken = decoyBrandLinkSeeder.brandLinkToken(secondPosLinkToken)

        assertThat(scopedBrandLinkToken()).isEqualTo(secondBrandLinkToken)
        assertThat(runAllJobs()).isEqualTo(
            mapOf(
                "PullSingleFaireBrandOrderJob" to "DONE",
                "ResyncFaireBrandInventoryOnOrderCancellationJob" to "DONE",
                "ValidateShopifyProductsForBrandJob" to "DONE",
                "FaireBrandProductDeletedJob" to "DONE",
                "FaireBrandProductPullerJob" to "DONE",
                "FaireBrandInventoryPusherJob" to "DONE",
                "FaireBrandOrderCancellerJob" to "SKIPPED",
                "FaireBrandFulfillmentPusherJob" to "DONE",
                "FaireBrandOrderPullerJob" to "DONE",
            ),
        )
        with(jobPublisher.takePublishedJobs<RemoveFaireSalesChannelForShopifyProductChunkJob>().single()) {
            assertThat(posLinkToken).isEqualTo(secondPosLinkToken)
            assertThat(posProductExternalIds).containsExactly(SECOND_STORE_DELETED_PRODUCT_ID.toString())
        }
        assertThat(jobPublisher.takePublishedJobs<PushFaireBrandInventoryForPosOptionsJob>())
            .extracting<Token<RETAILER_POS_BRAND_LINK>> { it.identifierToken }
            .containsOnly(secondBrandLinkToken)
        assertThat(jobPublisher.takePublishedJobs<FaireBrandOrderMatchChangedEventJob>())
            .isNotEmpty()
            .extracting<Token<RETAILER_POS_BRAND_LINK>> { it.identifierToken }
            .containsOnly(secondBrandLinkToken)
    }

    @Test
    fun `jobs queued for an unlinked link are skipped when the brand has no other link`() {
        decoyBrandLinkSeeder.moveToUnlinked(firstPosLinkToken)

        assertThat(runAllJobs()).isEqualTo(
            mapOf(
                "PullSingleFaireBrandOrderJob" to "SKIPPED",
                "ResyncFaireBrandInventoryOnOrderCancellationJob" to "SKIPPED",
                "ValidateShopifyProductsForBrandJob" to "SKIPPED",
                "FaireBrandProductDeletedJob" to "SKIPPED",
                "FaireBrandProductPullerJob" to "SKIPPED",
                "FaireBrandInventoryPusherJob" to "SKIPPED",
                "FaireBrandOrderCancellerJob" to "SKIPPED",
                "FaireBrandFulfillmentPusherJob" to "SKIPPED",
                "FaireBrandOrderPullerJob" to "SKIPPED",
            ),
        )
        assertThat(jobPublisher.takePublishedJobs<RemoveFaireSalesChannelForShopifyProductChunkJob>()).isEmpty()
        assertThat(jobPublisher.takePublishedJobs<PushFaireBrandInventoryForPosOptionsJob>()).isEmpty()
        assertThat(jobPublisher.takePublishedJobs<FaireBrandOrderMatchChangedEventJob>()).isEmpty()
    }

    private fun replicateProductDeletion(productToken: Token<PRODUCT>) {
        serviceEventFixture.deleteProduct(brandToken = brandToken, productToken = productToken)
        clock.advance(30, TimeUnit.SECONDS)
        brandsPosTester.runFaireBrandPullTasks()
        jobPublisher.clearJobs<PushFaireBrandInventoryForPosOptionsJob>()
        jobPublisher.clearJobs<FaireBrandOrderMatchChangedEventJob>()
    }

    private fun scopedBrandLinkToken(): Token<RETAILER_POS_BRAND_LINK> {
        return brandLinkScoping.inFaireBrandScope(brandToken, useReplica = true) {
            brandLinkScoping.brandLinkToken
        }
    }

    private fun runAllJobs(): Map<String, String> {
        val brandOrderToken = brandOrder.token!!.toToken<BRAND_ORDER>()
        return mapOf(
            "PullSingleFaireBrandOrderJob" to run(
                PullSingleFaireBrandOrderJobHandler::class.java,
                PullSingleFaireBrandOrderJob(brandToken, brandOrderToken, splitBrandOrderToken = null),
            ),
            "ResyncFaireBrandInventoryOnOrderCancellationJob" to run(
                ResyncFaireBrandInventoryOnOrderCancellationJobHandler::class.java,
                ResyncFaireBrandInventoryOnOrderCancellationJob(
                    identifierToken = brandToken,
                    brandOrderToken = brandOrderToken,
                    faireProductOptionTokens = listOf(faireOptionToken),
                ),
            ),
            "ValidateShopifyProductsForBrandJob" to run(
                ValidateShopifyProductsForBrandJobHandler::class.java,
                ValidateShopifyProductsForBrandJob(brandToken),
            ),
            "FaireBrandProductDeletedJob" to run(
                FaireBrandProductDeletedJobHandler::class.java,
                FaireBrandProductDeletedJobHandler.Job(brandToken, deletedFaireProductToken),
            ),
            "FaireBrandProductPullerJob" to run(
                FaireBrandProductPullerJobHandler::class.java,
                FaireBrandProductPullerJob(brandToken),
            ),
            "FaireBrandInventoryPusherJob" to run(
                FaireBrandInventoryPusherJobHandler::class.java,
                FaireBrandInventoryPusherJob(brandToken),
            ),
            "FaireBrandOrderCancellerJob" to run(
                FaireBrandOrderCancellerJobHandler::class.java,
                FaireBrandOrderCancellerJob(brandToken),
            ),
            "FaireBrandFulfillmentPusherJob" to run(
                FaireBrandFulfillmentPusherJobHandler::class.java,
                FaireBrandFulfillmentPusherJob(brandToken),
            ),
            "FaireBrandOrderPullerJob" to run(
                FaireBrandOrderPullerJobHandler::class.java,
                FaireBrandOrderPullerJob(brandToken),
            ),
        )
    }

    private fun <J : MqJob> run(handlerClass: Class<out JobHandler<J>>, job: J): String {
        return try {
            val jobRun: JobRun = injector.getInstance(handlerClass).handle(job)
            "${jobRun.state}"
        } catch (e: Exception) {
            "threw ${e.javaClass.simpleName}: ${e.message}"
        }
    }
}
