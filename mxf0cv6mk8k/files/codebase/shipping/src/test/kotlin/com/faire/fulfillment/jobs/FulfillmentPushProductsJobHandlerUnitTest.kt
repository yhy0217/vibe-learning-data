package com.faire.fulfillment.jobs

import com.faire.address.Country
import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.proto.ListProductsRequest
import com.faire.catalogs.proto.ListProductsResponse
import com.faire.common.RealRandoms
import com.faire.common.TestRandoms
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.KReadOnlySessionCall
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.products.fulfillment.FulfillmentPreferences
import com.faire.proto.products.fulfillment.GetProductFulfillmentPreferencesRequest
import com.faire.proto.products.fulfillment.GetProductFulfillmentPreferencesResponse
import com.faire.resilience.Resilience
import com.faire.resilience.Retry
import com.faire.shipping.fulfillment.jobs.FulfillmentPushProductsJob
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentProductVendorMatchesQueries
import com.faire.shipping.fulfillment.service.FulfillmentCreateProductRequest
import com.faire.shipping.fulfillment.service.FulfillmentProductService
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.fulfillment.service.FulfillmentVendorClientException
import com.faire.shipping.fulfillment.service.RateLimitedRetryScheduler
import com.faire.shipping.proto.FulfillmentVendor
import io.github.resilience4j.retry.RetryConfig
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentPushProductsJobHandlerUnitTest {
    private val transactor = mockk<Transactor>()
    private val catalogsServiceClient = mockk<CatalogsServiceClient>()
    private val fulfillmentProductService = mockk<FulfillmentProductService>()
    private val fulfillmentSyncSettingsService = mockk<FulfillmentSyncSettingsService>()
    private val resilience = mockk<Resilience>()
    private val retry = mockk<Retry>()
    private val randoms = TestRandoms.create(RealRandoms())

    private lateinit var handler: FulfillmentPushProductsJobHandler

    private val job = FulfillmentPushProductsJob(
        brandToken = Token.generate(),
        fulfillmentVendor = FulfillmentVendor.SHIPBOB,
        catalogsListProductsPageSize = 50,
        catalogsListProductsPageToken = null,
    )

    @BeforeEach
    fun setup() {
        every { resilience.retry(any<RetryConfig>()) } returns retry
        every { retry.execute<Any>(any(), any()) } answers { secondArg<() -> Any>().invoke() }

        every { fulfillmentSyncSettingsService.isConfigEnabled(any(), any(), any()) } returns true
        every { fulfillmentProductService.resolveAuthorization(any()) } returns "Bearer test-token"
        every { catalogsServiceClient.getProductOptionFulfillmentPreferences(any()) } answers {
            val optionTokens = firstArg<GetProductFulfillmentPreferencesRequest>().productOptionTokens
            GetProductFulfillmentPreferencesResponse(
                fulfillmentPreferencesByOptionToken = optionTokens.associateWith { optionToken ->
                    FulfillmentPreferences(
                        productOptionToken = optionToken,
                        fulfillmentBarcodes = listOf("BARCODE-$optionToken"),
                    )
                },
            )
        }

        every { transactor.callReplicaReadOnly(any<KReadOnlySessionCall<Any>>()) } answers {
            val block = firstArg<KReadOnlySessionCall<Any>>()
            block.invoke(mockk(relaxed = true))
        }

        mockkObject(FulfillmentProductVendorMatchesQueries)
        every {
            FulfillmentProductVendorMatchesQueries.existsByProductTokens(any(), any(), any())
        } returns setOf()

        handler = FulfillmentPushProductsJobHandler(
            transactor = transactor,
            catalogsServiceClient = catalogsServiceClient,
            fulfillmentProductService = fulfillmentProductService,
            fulfillmentSyncSettingsService = fulfillmentSyncSettingsService,
            resilience = resilience,
            randoms = randoms,
        )
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(FulfillmentProductVendorMatchesQueries)
    }

    @Test
    fun `returns skip when PRODUCT_SYNC is disabled`() {
        every { fulfillmentSyncSettingsService.isConfigEnabled(any(), any(), any()) } returns false

        val result = handler.handle(job)

        with(result) {
            assertThat(succeeded).isTrue()
            assertThat(message).contains("PRODUCT_SYNC not enabled for brand")
        }
    }

    @Test
    fun `returns tryLater with jittered 2-5 minute delay on ShipBob rate limit`() {
        stubCatalogsReturnsOneProduct()
        every {
            fulfillmentProductService.createVendorProduct(any(), any(), any())
        } throws FulfillmentVendorClientException.RateLimited()

        val result = handler.handle(job)

        with(result) {
            assertThat(retry).isTrue()
            assertThat(minRetryDelaySeconds).isBetween(
                RateLimitedRetryScheduler.MIN_BACKOFF_SECONDS,
                RateLimitedRetryScheduler.MAX_BACKOFF_SECONDS,
            )
            assertThat(cause).isInstanceOf(FulfillmentVendorClientException.RateLimited::class.java)
        }
    }

    @Test
    fun `does not call the vendor for products already in the FVM table`() {
        val productToken = Token.generate<PRODUCT>()
        every { catalogsServiceClient.listProducts(any<ListProductsRequest>()) } returns ListProductsResponse(
            products = listOf(Product(token = productToken.id, name = "Already Saved", unitMultiplier = 1)),
            nextPageToken = null,
        )
        every {
            FulfillmentProductVendorMatchesQueries.existsByProductTokens(any(), any(), any())
        } returns setOf(productToken)

        val result = handler.handle(job)

        assertThat(result.succeeded).isTrue()
        verify(exactly = 0) { fulfillmentProductService.createVendorProduct(any(), any(), any()) }
    }

    @Test
    fun `filters out soft-deleted product options before calling the vendor`() {
        val activeOptionToken = Token.generate<PRODUCT_OPTION>()
        val deletedOptionToken = Token.generate<PRODUCT_OPTION>()
        every { catalogsServiceClient.listProducts(any<ListProductsRequest>()) } returns ListProductsResponse(
            products = listOf(
                Product(
                    token = Token.generate<PRODUCT>().id,
                    name = "Test Product",
                    unitMultiplier = 1,
                    options = listOf(
                        ProductOption(
                            token = activeOptionToken.id,
                            name = "Active",
                            lifecycleState = Product.LifecycleState.PUBLISHED,
                        ),
                        ProductOption(
                            token = deletedOptionToken.id,
                            name = "Deleted",
                            lifecycleState = Product.LifecycleState.SOFT_DELETED,
                        ),
                    ),
                ),
            ),
            nextPageToken = null,
        )
        every { fulfillmentProductService.createVendorProduct(any(), any(), any()) } returns mockk(relaxed = true)

        handler.handle(job)

        verify(exactly = 1) {
            fulfillmentProductService.createVendorProduct(
                brandToken = any(),
                product = match { request ->
                    request.options.size == 1 && request.options.single().productOptionToken == activeOptionToken
                },
                authorization = any(),
            )
        }
    }

    @Test
    fun `continues to next product when one product throws ProductAlreadyExists`() {
        val productToCreate = buildProduct(name = "Created")
        val productToSkip = buildProduct(name = "Skipped")
        val productAfterSkip = buildProduct(name = "After Skip")
        val pushedProductTokens = mutableListOf<Token<PRODUCT>>()
        every { catalogsServiceClient.listProducts(any<ListProductsRequest>()) } returns ListProductsResponse(
            products = listOf(productToCreate, productToSkip, productAfterSkip),
            nextPageToken = null,
        )
        every { fulfillmentProductService.createVendorProduct(any(), any(), any()) } answers {
            val request = secondArg<FulfillmentCreateProductRequest>()
            pushedProductTokens.add(request.productToken)
            if (request.productToken == productToSkip.token!!.toToken<PRODUCT>()) {
                throw FulfillmentVendorClientException.ProductAlreadyExists(existingSkus = listOf("existing-sku"))
            }
            mockk(relaxed = true)
        }

        val result = handler.handle(job)

        assertThat(result.succeeded).isTrue()
        assertThat(pushedProductTokens).containsExactly(
            productToCreate.token!!.toToken<PRODUCT>(),
            productToSkip.token!!.toToken<PRODUCT>(),
            productAfterSkip.token!!.toToken<PRODUCT>(),
        )
    }

    @Test
    fun `filters out options without barcodes and syncs the rest`() {
        val barcodedOption = Token.generate<PRODUCT_OPTION>()
        val unbarcodedOption = Token.generate<PRODUCT_OPTION>()
        every { catalogsServiceClient.listProducts(any<ListProductsRequest>()) } returns ListProductsResponse(
            products = listOf(
                Product(
                    token = Token.generate<PRODUCT>().id,
                    name = "Mixed Product",
                    unitMultiplier = 1,
                    options = listOf(
                        ProductOption(
                            token = barcodedOption.id,
                            name = "With Barcode",
                            lifecycleState = Product.LifecycleState.PUBLISHED,
                        ),
                        ProductOption(
                            token = unbarcodedOption.id,
                            name = "Without Barcode",
                            lifecycleState = Product.LifecycleState.PUBLISHED,
                        ),
                    ),
                ),
            ),
            nextPageToken = null,
        )
        every {
            catalogsServiceClient.getProductOptionFulfillmentPreferences(any())
        } returns GetProductFulfillmentPreferencesResponse(
            fulfillmentPreferencesByOptionToken = mapOf(
                barcodedOption.id to FulfillmentPreferences(
                    productOptionToken = barcodedOption.id,
                    fulfillmentBarcodes = listOf("BARCODE-1", "BARCODE-2"),
                ),
            ),
        )
        val createdRequests = mutableListOf<FulfillmentCreateProductRequest>()
        every { fulfillmentProductService.createVendorProduct(any(), any(), any()) } answers {
            createdRequests.add(secondArg())
            mockk(relaxed = true)
        }

        handler.handle(job)

        assertThat(createdRequests).hasSize(1)
        assertThat(createdRequests.single().options).hasSize(1)
        assertThat(createdRequests.single().options.single().productOptionToken).isEqualTo(barcodedOption)
        assertThat(createdRequests.single().options.single().fulfillmentBarcodes).containsExactly("BARCODE-1", "BARCODE-2")
    }

    @Test
    fun `blank barcode skips the option and the product when no options remain`() {
        val optionToken = Token.generate<PRODUCT_OPTION>()
        every { catalogsServiceClient.listProducts(any<ListProductsRequest>()) } returns ListProductsResponse(
            products = listOf(
                Product(
                    token = Token.generate<PRODUCT>().id,
                    name = "Blank Barcode Product",
                    unitMultiplier = 1,
                    options = listOf(
                        ProductOption(
                            token = optionToken.id,
                            name = "Option",
                            lifecycleState = Product.LifecycleState.PUBLISHED,
                        ),
                    ),
                ),
            ),
            nextPageToken = null,
        )
        every {
            catalogsServiceClient.getProductOptionFulfillmentPreferences(any())
        } returns GetProductFulfillmentPreferencesResponse(
            fulfillmentPreferencesByOptionToken = mapOf(
                optionToken.id to FulfillmentPreferences(productOptionToken = optionToken.id),
            ),
        )

        val result = handler.handle(job)

        assertThat(result.succeeded).isTrue()
        verify(exactly = 0) { fulfillmentProductService.createVendorProduct(any(), any(), any()) }
    }

    @Test
    fun `skips unbarcoded products but continues to sync remaining products`() {
        val barcodedOption = Token.generate<PRODUCT_OPTION>()
        val unbarcodedOption = Token.generate<PRODUCT_OPTION>()
        every { catalogsServiceClient.listProducts(any<ListProductsRequest>()) } returns ListProductsResponse(
            products = listOf(
                Product(
                    token = Token.generate<PRODUCT>().id,
                    name = "No Barcode Product",
                    unitMultiplier = 1,
                    options = listOf(
                        ProductOption(
                            token = unbarcodedOption.id,
                            name = "Unbarcoded",
                            lifecycleState = Product.LifecycleState.PUBLISHED,
                        ),
                    ),
                ),
                Product(
                    token = Token.generate<PRODUCT>().id,
                    name = "Has Barcode Product",
                    unitMultiplier = 1,
                    options = listOf(
                        ProductOption(
                            token = barcodedOption.id,
                            name = "Barcoded",
                            lifecycleState = Product.LifecycleState.PUBLISHED,
                        ),
                    ),
                ),
            ),
            nextPageToken = null,
        )
        every {
            catalogsServiceClient.getProductOptionFulfillmentPreferences(any())
        } returns GetProductFulfillmentPreferencesResponse(
            fulfillmentPreferencesByOptionToken = mapOf(
                barcodedOption.id to FulfillmentPreferences(
                    productOptionToken = barcodedOption.id,
                    fulfillmentBarcodes = listOf("BARCODE-123"),
                ),
            ),
        )
        val createdRequests = mutableListOf<FulfillmentCreateProductRequest>()
        every { fulfillmentProductService.createVendorProduct(any(), any(), any()) } answers {
            createdRequests.add(secondArg())
            mockk(relaxed = true)
        }

        val result = handler.handle(job)

        assertThat(result.succeeded).isTrue()
        assertThat(createdRequests).hasSize(1)
        assertThat(createdRequests.single().options).hasSize(1)
        assertThat(createdRequests.single().options.single().productOptionToken).isEqualTo(barcodedOption)
        assertThat(createdRequests.single().options.single().fulfillmentBarcodes).containsExactly("BARCODE-123")
    }

    @Test
    fun `includes made in country from catalog product in vendor create request`() {
        every { catalogsServiceClient.listProducts(any<ListProductsRequest>()) } returns ListProductsResponse(
            products = listOf(buildProduct(name = "Test Product").copy(madeInCountry = "USA")),
            nextPageToken = null,
        )
        val createdRequests = mutableListOf<FulfillmentCreateProductRequest>()
        every { fulfillmentProductService.createVendorProduct(any(), any(), any()) } answers {
            createdRequests.add(secondArg())
            mockk(relaxed = true)
        }

        handler.handle(job)

        assertThat(createdRequests.single().madeInCountry).isEqualTo(Country.USA)
    }

    @Test
    fun `propagates non ProductAlreadyExists exceptions to SQS retry path`() {
        stubCatalogsReturnsOneProduct()
        every {
            fulfillmentProductService.createVendorProduct(any(), any(), any())
        } throws RuntimeException("transient failure")

        assertThatThrownBy { handler.handle(job) }
            .isInstanceOf(RuntimeException::class.java)
            .hasMessage("transient failure")
    }

    @Test
    fun `resolves authorization once up front and threads it into the vendor create call`() {
        stubCatalogsReturnsOneProduct()
        every { fulfillmentProductService.createVendorProduct(any(), any(), any()) } returns mockk(relaxed = true)

        handler.handle(job)

        verify(exactly = 1) { fulfillmentProductService.resolveAuthorization(job.brandToken) }
        verify(exactly = 1) {
            fulfillmentProductService.createVendorProduct(
                brandToken = any(),
                product = any(),
                authorization = "Bearer test-token",
            )
        }
    }

    private fun stubCatalogsReturnsOneProduct() {
        every { catalogsServiceClient.listProducts(any<ListProductsRequest>()) } returns ListProductsResponse(
            products = listOf(buildProduct(name = "Test Product")),
            nextPageToken = null,
        )
    }

    private fun buildProduct(name: String): Product {
        return Product(
            token = Token.generate<PRODUCT>().id,
            name = name,
            unitMultiplier = 1,
            options = listOf(
                ProductOption(
                    token = Token.generate<PRODUCT_OPTION>().id,
                    name = "Default Option",
                    lifecycleState = Product.LifecycleState.PUBLISHED,
                ),
            ),
        )
    }
}
