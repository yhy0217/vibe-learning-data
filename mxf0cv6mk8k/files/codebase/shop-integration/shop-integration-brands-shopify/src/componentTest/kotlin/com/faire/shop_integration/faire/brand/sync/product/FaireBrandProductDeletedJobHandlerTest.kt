package com.faire.shop_integration.faire.brand.sync.product

import com.faire.catalogs.products.deleteProduct
import com.faire.catalogs.products.updateProduct
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.DRAFT
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.ALL_PRODUCTS
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.catalog.sync.RemoveFaireSalesChannelForShopifyProductChunkJob
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.PosTestDefaults
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakePublicationsGraphQLClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.entities.Publication
import com.faire.test.shop_integration.integration.ShopifyIntegrationTester
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Module
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private const val FAIRE_SALES_CHANNEL_PUBLICATION_HANDLE = "faire-wholesale"
private const val FAIRE_SALES_CHANNEL_PUBLICATION_ID = 123456789101L

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)
internal class FaireBrandProductDeletedJobHandlerTest {
    @MiskTestModule
    val module: Module = TestBrandsShopifyModule()

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifyIntegrationTester: ShopifyIntegrationTester

    @Inject
    private lateinit var publicationsGraphQLClient: FakePublicationsGraphQLClient

    @Inject
    private lateinit var handler: FaireBrandProductDeletedJobHandler

    private lateinit var brandPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        // With startService = false, Misk's service lifecycle never runs, so the schema must be migrated
        // explicitly before any query touches these tables.
        databaseResetter.resetDatabase()
        brandPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()

        publicationsGraphQLClient.updateListOfPublicationsForMerchant(
            merchantId = PosTestDefaults.MERCHANT_ID,
            publications = listOf(
                Publication(id = 1, appHandle = "online_store"),
                Publication(id = 2, appHandle = "pos"),
                Publication(id = FAIRE_SALES_CHANNEL_PUBLICATION_ID, appHandle = FAIRE_SALES_CHANNEL_PUBLICATION_HANDLE),
            ),
        )
    }

    @Test
    fun `skips when no pos product match is found`() {
        val faireProduct = productBuilderProvider.get()
            .setName("another product name")
            .build(brandPosTester.brandToken)
        brandPosTester.runFaireBrandPullTasks()

        val jobRun = handler.handle(buildJob(faireProduct.token!!.toToken()))

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("Product match not found")
    }

    @Test
    fun `publishes a removal job once the matched pos product has no other active Faire products`() {
        val shopifyProduct = TestShopifyProducts.buildValidShopifyProduct(productId = 1)
        shopifyClient.addProduct(shopifyProduct)
        shopifyIntegrationTester.runPullTasks()

        val productToken = importSingleFaireProduct()
        replicateProductDeletion(productToken)

        val jobRun = handler.handle(buildJob(productToken))

        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        val publishedJobs = jobPublisher.publishedJobs<RemoveFaireSalesChannelForShopifyProductChunkJob>()
        assertThat(publishedJobs).hasSize(1)
        with(publishedJobs.single()) {
            assertThat(posLinkToken).isEqualTo(brandPosTester.posLinkToken)
            assertThat(posProductExternalIds).containsExactly("1")
        }
    }

    @Test
    fun `skips when access is denied for the Faire Sales Channel publication lookup`() {
        val shopifyProduct = TestShopifyProducts.buildValidShopifyProduct(productId = 1)
        shopifyClient.addProduct(shopifyProduct)
        shopifyIntegrationTester.runPullTasks()

        val productToken = importSingleFaireProduct()
        replicateProductDeletion(productToken)
        publicationsGraphQLClient.accessDeniedGetPublications = true

        val jobRun = handler.handle(buildJob(productToken))

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).contains("Access denied for getting Faire Sales Channel publication")
        assertThat(jobPublisher.publishedJobs<RemoveFaireSalesChannelForShopifyProductChunkJob>()).isEmpty()
    }

    @Test
    fun `skips when the Faire Sales Channel publication is not found`() {
        val shopifyProduct = TestShopifyProducts.buildValidShopifyProduct(productId = 1)
        shopifyClient.addProduct(shopifyProduct)
        shopifyIntegrationTester.runPullTasks()

        val productToken = importSingleFaireProduct()
        replicateProductDeletion(productToken)
        publicationsGraphQLClient.throwNotFoundOnGetPublications = true

        val jobRun = handler.handle(buildJob(productToken))

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).contains("Faire Sales Channel publication not found")
        assertThat(jobPublisher.publishedJobs<RemoveFaireSalesChannelForShopifyProductChunkJob>()).isEmpty()
    }

    @Test
    fun `skips when the pos product is still matched to other Faire products`() {
        val shopifyProduct = TestShopifyProducts.buildValidShopifyProduct(productId = 1)
        shopifyClient.addProduct(shopifyProduct)
        shopifyIntegrationTester.runPullTasks()

        val productToken1 = importSingleFaireProduct()

        val faireProduct2 = productBuilderProvider.get().setName("Test Product").build(brandPosTester.brandToken)
        brandPosTester.runFaireBrandPullTasks()

        brandPosTester.matchSingle(
            productOptionToken = faireProduct2.options.single().token!!.toToken(),
            externalOptionId = shopifyProduct.variants.first().id.toString(),

            allowCrossProductMatch = true,
        )

        replicateProductDeletion(productToken1)

        val jobRun = handler.handle(buildJob(productToken1))

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).contains("still matched to other Faire products")
        assertThat(jobPublisher.publishedJobs<RemoveFaireSalesChannelForShopifyProductChunkJob>()).isEmpty()
    }

    @Test
    fun `publishes a removal job for each product once all matched Faire products are deleted`() {
        val shopifyProduct = TestShopifyProducts.buildValidShopifyProduct(productId = 1)
        shopifyClient.addProduct(shopifyProduct)
        shopifyIntegrationTester.runPullTasks()

        val productToken1 = importSingleFaireProduct()

        val faireProduct2 = productBuilderProvider.get().setName("Test Product").build(brandPosTester.brandToken)
        brandPosTester.runFaireBrandPullTasks()

        brandPosTester.matchSingle(
            productOptionToken = faireProduct2.options.single().token!!.toToken(),
            externalOptionId = shopifyProduct.variants.first().id.toString(),

            allowCrossProductMatch = true,
        )

        val productToken2 = faireProduct2.token!!.toToken<PRODUCT>()
        replicateProductDeletion(productToken1, productToken2)

        val firstJobRun = handler.handle(buildJob(productToken1))
        val secondJobRun = handler.handle(buildJob(productToken2))

        assertThat(firstJobRun.state).isEqualTo(RunState.DONE)
        assertThat(secondJobRun.state).isEqualTo(RunState.DONE)

        // Each of the two deletions independently finds no other matched Faire product left and publishes its own
        // removal job; the handler does not dedupe the resulting (idempotent) removal jobs.
        val publishedJobs = jobPublisher.publishedJobs<RemoveFaireSalesChannelForShopifyProductChunkJob>()
        assertThat(publishedJobs).hasSize(2)
        assertThat(publishedJobs).allSatisfy { assertThat(it.posLinkToken).isEqualTo(brandPosTester.posLinkToken) }
    }

    @Test
    fun `retries later when option deletions have not been replicated yet`() {
        val shopifyProduct = TestShopifyProducts.buildValidShopifyProduct(productId = 1)
        shopifyClient.addProduct(shopifyProduct)
        shopifyIntegrationTester.runPullTasks()

        val productToken = importSingleFaireProduct()
        // Soft-delete the product only, mirroring production event ordering where the product-deletion event (and
        // the job it triggers) can arrive before the corresponding option-deletion events have been replicated.
        serviceEventFixture.updateProduct(productToken) { event -> event.copy(lifecycleState = SOFT_DELETED) }

        val jobRun = handler.handle(buildJob(productToken))

        assertThat(jobRun.state).isEqualTo(RunState.NOT_READY)
        assertThat(jobRun.message).contains("option deletions haven't been replicated yet")
        assertThat(jobRun.minRetryDelaySeconds).isEqualTo(TimeUnit.MINUTES.toSeconds(10).toInt())
        assertThat(jobPublisher.publishedJobs<RemoveFaireSalesChannelForShopifyProductChunkJob>()).isEmpty()
    }

    private fun importSingleFaireProduct(): Token<PRODUCT> {
        val brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
            productSelectionType = ALL_PRODUCTS,
            productCreationLifecycleState = DRAFT,
        )
        brandPosTester.createBrandCatalogImport(brandCatalogImport)

        val faireProduct = brandFaireInternalClient.getAllProducts(
            requestedBrandToken = brandPosTester.brandToken.id,
        ).single()
        return faireProduct.token!!.toToken()
    }

    private fun buildJob(productToken: Token<PRODUCT>): FaireBrandProductDeletedJobHandler.Job {
        return FaireBrandProductDeletedJobHandler.Job(
            identifierToken = brandPosTester.brandToken,
            productToken = productToken,
        )
    }

    /**
     * Soft-deletes the given Faire products and replicates the resulting option-match changes, mirroring production
     * event ordering where option deletions may arrive after the product deletion.
     */
    private fun replicateProductDeletion(vararg productTokens: Token<PRODUCT>) {
        for (productToken in productTokens) {
            serviceEventFixture.deleteProduct(brandToken = brandPosTester.brandToken, productToken = productToken)
        }
        clock.advance(30, TimeUnit.SECONDS)
        brandPosTester.runFaireBrandPullTasks()
    }
}
