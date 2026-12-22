package com.faire.fulfillment.jobs

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.proto.ListProductsRequest
import com.faire.catalogs.proto.ListProductsResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.settings.FulfillmentSetting.FULFILLMENT_ENQUEUE_PUSH_PRODUCTS_BATCH_SIZE
import com.faire.settings.Settings
import com.faire.shipping.fulfillment.jobs.FulfillmentCreateOrUpdateProductJob
import com.faire.shipping.fulfillment.jobs.FulfillmentResyncBrandProductsJob
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.proto.FulfillmentVendor
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentResyncBrandProductsJobHandlerTest {
    private val catalogsServiceClient = mockk<CatalogsServiceClient>()
    private val fulfillmentSyncSettingsService = mockk<FulfillmentSyncSettingsService>()
    private val jobPublisher = mockk<JobPublisher>(relaxed = true)
    private val settings = mockk<Settings>()

    private val brandToken = Token.generate<BRAND>()

    private val publishedProductJobs: MutableList<FulfillmentCreateOrUpdateProductJob> = mutableListOf()

    private lateinit var handler: FulfillmentResyncBrandProductsJobHandler

    @BeforeEach
    fun setup() {
        every { fulfillmentSyncSettingsService.isConfigEnabled(any(), any(), any()) } returns true
        every { settings.get(FULFILLMENT_ENQUEUE_PUSH_PRODUCTS_BATCH_SIZE) } returns 125

        every { jobPublisher.publishInBatch(any<List<FulfillmentCreateOrUpdateProductJob>>()) } answers {
            publishedProductJobs.addAll(firstArg<List<FulfillmentCreateOrUpdateProductJob>>())
        }

        handler = FulfillmentResyncBrandProductsJobHandler(
            catalogsServiceClient = catalogsServiceClient,
            fulfillmentSyncSettingsService = fulfillmentSyncSettingsService,
            jobPublisher = jobPublisher,
            settings = settings,
        )
    }

    @AfterEach
    fun tearDown() {
        publishedProductJobs.clear()
    }

    @Test
    fun `walks every page and enqueues an update job for every catalog product, filtering soft-deleted options`() {
        val activeOptionToken = Token.generate<PRODUCT_OPTION>()
        val deletedOptionToken = Token.generate<PRODUCT_OPTION>()
        val productPage1 = buildProduct(
            name = "Product page 1",
            options = listOf(
                buildOption(token = activeOptionToken, brandCode = "SKU-ACTIVE"),
                buildOption(
                    token = deletedOptionToken,
                    brandCode = "SKU-DELETED",
                    lifecycleState = Product.LifecycleState.SOFT_DELETED,
                ),
            ),
        )
        val productPage1Token = productPage1.token!!.toToken<PRODUCT>()
        val productPage2 = buildProduct(name = "Product page 2")
        val productPage2Token = productPage2.token!!.toToken<PRODUCT>()

        stubCatalogPages(
            listOf(productPage1) to "page-2",
            listOf(productPage2) to null,
        )

        val result = handler.handle(buildJob())

        assertThat(result.succeeded).isTrue()
        assertThat(publishedProductJobs).hasSize(2)
        assertThat(publishedProductJobs.map { it.productToken })
            .containsExactlyInAnyOrder(productPage1Token, productPage2Token)
        val page1Details = publishedProductJobs
            .single { it.productToken == productPage1Token }
            .productOptionDetails
        assertThat(page1Details.map { it.productOptionToken }).containsExactly(activeOptionToken)
        verify(exactly = 1) { jobPublisher.publishInBatch(any<List<FulfillmentCreateOrUpdateProductJob>>()) }
    }

    @Test
    fun `publishes nothing when the brand has no catalog products`() {
        stubCatalogPages(listOf<Product>() to null)

        handler.handle(buildJob())

        assertThat(publishedProductJobs).isEmpty()
        verify(exactly = 0) { jobPublisher.publishInBatch(any<List<FulfillmentCreateOrUpdateProductJob>>()) }
    }

    @Test
    fun `skips and does not call catalog when PRODUCT_SYNC is disabled`() {
        every { fulfillmentSyncSettingsService.isConfigEnabled(any(), any(), any()) } returns false

        val result = handler.handle(buildJob())

        with(result) {
            assertThat(succeeded).isTrue()
            assertThat(message).contains("PRODUCT_SYNC not enabled")
        }
        assertThat(publishedProductJobs).isEmpty()
        verify(exactly = 0) { catalogsServiceClient.listProducts(any()) }
    }

    private fun buildJob(
        vendor: FulfillmentVendor = FulfillmentVendor.SHIPBOB,
    ): FulfillmentResyncBrandProductsJob = FulfillmentResyncBrandProductsJob(
        brandToken = brandToken,
        fulfillmentVendor = vendor,
    )

    private fun buildProduct(
        name: String,
        options: List<ProductOption> = listOf(buildOption()),
    ): Product = Product(
        token = Token.generate<PRODUCT>().id,
        brandToken = brandToken.id,
        name = name,
        unitMultiplier = 1,
        options = options,
    )

    private fun buildOption(
        token: Token<PRODUCT_OPTION> = Token.generate(),
        brandCode: String? = "SKU-${token.id.takeLast(4)}",
        lifecycleState: Product.LifecycleState = Product.LifecycleState.PUBLISHED,
    ): ProductOption = ProductOption(
        token = token.id,
        name = "Option",
        brandCode = brandCode,
        lifecycleState = lifecycleState,
    )

    private fun stubCatalogPages(vararg pages: Pair<List<Product>, String?>) {
        val responses = pages.map { (products, cursor) ->
            ListProductsResponse(products = products, nextPageToken = cursor)
        }
        val iterator = responses.iterator()
        every { catalogsServiceClient.listProducts(any<ListProductsRequest>()) } answers {
            check(iterator.hasNext()) { "catalogsServiceClient.listProducts called more times than the stub supports" }
            iterator.next()
        }
    }
}
