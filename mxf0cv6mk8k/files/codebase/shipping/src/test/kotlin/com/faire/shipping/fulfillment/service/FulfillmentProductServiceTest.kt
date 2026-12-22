package com.faire.shipping.fulfillment.service

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.proto.ListProductsRequest
import com.faire.catalogs.proto.ListProductsResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.KReadOnlySessionCall
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.products.fulfillment.FulfillmentPreferences
import com.faire.proto.products.fulfillment.GetProductFulfillmentPreferencesRequest
import com.faire.proto.products.fulfillment.GetProductFulfillmentPreferencesResponse
import com.faire.shipping.fulfillment.jobs.ProductDetails
import com.faire.shipping.fulfillment.jobs.ProductOptionDetails
import com.faire.shipping.fulfillment.jobs.ProductOptionFulfillmentPreferences
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentProductVendorMatchesQueries
import com.faire.shipping.proto.FulfillmentVendor
import io.mockk.Called
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkObject
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentProductServiceTest {
    private val transactor = mockk<Transactor>()
    private val fulfillmentVendorClient = mockk<FulfillmentVendorClient>(relaxed = true)
    private val fulfillmentProductVendorMatchWriter = mockk<FulfillmentProductVendorMatchWriter>(relaxed = true)
    private val catalogsServiceClient = mockk<CatalogsServiceClient>()
    private val clock = mockk<Clock>(relaxed = true)

    private val service = FulfillmentProductService(
        transactor = transactor,
        fulfillmentVendorClient = fulfillmentVendorClient,
        fulfillmentProductVendorMatchWriter = fulfillmentProductVendorMatchWriter,
        catalogsServiceClient = catalogsServiceClient,
        clock = clock,
    )

    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()
    private val optionA = Token.generate<PRODUCT_OPTION>()
    private val optionB = Token.generate<PRODUCT_OPTION>()
    private val optionC = Token.generate<PRODUCT_OPTION>()
    private val foreignOption = Token.generate<PRODUCT_OPTION>()

    @BeforeEach
    fun setUp() {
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
        // Default: vendor product already exists, so handleProductUpdates takes the update path.
        mockkObject(FulfillmentProductVendorMatchesQueries)
        every { FulfillmentProductVendorMatchesQueries.existsByProductToken(any(), any()) } returns true
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(FulfillmentProductVendorMatchesQueries)
    }

    @Test
    fun `populated productDetails and productOptionDetails are forwarded as-is and no catalogs call is made`() {
        val request = slot<FulfillmentUpdateProductRequest>()
        every { fulfillmentVendorClient.updateVendorProduct(brandToken, capture(request), any()) } returns mockk()

        service.handleProductUpdates(
            brandToken = brandToken,
            productToken = productToken,
            productDetails = buildProductDetails(),
            productOptionDetails = listOf(buildOptionDetails(optionA), buildOptionDetails(optionB)),
            fulfillmentPreferences = listOf(
                ProductOptionFulfillmentPreferences(productOptionToken = optionA, fulfillmentBarcodes = listOf("BARCODE-A")),
                ProductOptionFulfillmentPreferences(productOptionToken = optionB, fulfillmentBarcodes = listOf("BARCODE-B")),
            ),
        )

        verify { catalogsServiceClient wasNot Called }
        assertThat(request.captured.options.map { it.productOptionToken })
            .containsExactlyInAnyOrder(optionA, optionB)
    }

    @Test
    fun `null productDetails fetches the product from catalogs and uses its details`() {
        every { catalogsServiceClient.listProducts(any<ListProductsRequest>()) } returns ListProductsResponse(
            products = listOf(buildCatalogProduct(name = "Catalog Product", activeOptions = listOf(optionA))),
        )
        val request = slot<FulfillmentUpdateProductRequest>()
        every { fulfillmentVendorClient.updateVendorProduct(brandToken, capture(request), any()) } returns mockk()

        service.handleProductUpdates(
            brandToken = brandToken,
            productToken = productToken,
            productDetails = null,
            productOptionDetails = listOf(buildOptionDetails(optionA)),
            fulfillmentPreferences = listOf(),
        )

        // Caller-supplied options win; product-level data comes from the fetched product.
        assertThat(request.captured.name).isEqualTo("Catalog Product")
        assertThat(request.captured.options.map { it.productOptionToken }).containsExactly(optionA)
    }

    @Test
    fun `empty productOptionDetails fetches the product and uses its active options to avoid sending an empty variants list`() {
        every { catalogsServiceClient.listProducts(any<ListProductsRequest>()) } returns ListProductsResponse(
            products = listOf(buildCatalogProduct(activeOptions = listOf(optionA, optionB))),
        )
        val request = slot<FulfillmentUpdateProductRequest>()
        every { fulfillmentVendorClient.updateVendorProduct(brandToken, capture(request), any()) } returns mockk()

        service.handleProductUpdates(
            brandToken = brandToken,
            productToken = productToken,
            productDetails = buildProductDetails(),
            productOptionDetails = listOf(),
            fulfillmentPreferences = listOf(),
        )

        assertThat(request.captured.options.map { it.productOptionToken })
            .containsExactlyInAnyOrder(optionA, optionB)
    }

    @Test
    fun `empty productOptionDetails skips soft-deleted options when filling from catalogs`() {
        every { catalogsServiceClient.listProducts(any<ListProductsRequest>()) } returns ListProductsResponse(
            products = listOf(
                buildCatalogProduct(
                    activeOptions = listOf(optionA),
                    softDeletedOptions = listOf(optionB),
                ),
            ),
        )
        val request = slot<FulfillmentUpdateProductRequest>()
        every { fulfillmentVendorClient.updateVendorProduct(brandToken, capture(request), any()) } returns mockk()

        service.handleProductUpdates(
            brandToken = brandToken,
            productToken = productToken,
            productDetails = buildProductDetails(),
            productOptionDetails = listOf(),
            fulfillmentPreferences = listOf(),
        )

        assertThat(request.captured.options.map { it.productOptionToken }).containsExactly(optionA)
    }

    @Test
    fun `vendor product does not exist yet so handler creates instead of updates`() {
        every { FulfillmentProductVendorMatchesQueries.existsByProductToken(any(), any()) } returns false
        val request = slot<FulfillmentCreateProductRequest>()
        every { fulfillmentVendorClient.createVendorProduct(brandToken, capture(request), any()) } returns mockk()

        service.handleProductUpdates(
            brandToken = brandToken,
            productToken = productToken,
            productDetails = buildProductDetails(),
            productOptionDetails = listOf(buildOptionDetails(optionA)),
            fulfillmentPreferences = listOf(),
        )

        assertThat(request.captured.options.map { it.productOptionToken }).containsExactly(optionA)
    }

    @Test
    fun `null productDetails with no matching catalog product short-circuits without calling the vendor client`() {
        every { catalogsServiceClient.listProducts(any<ListProductsRequest>()) } returns ListProductsResponse(products = listOf())

        service.handleProductUpdates(
            brandToken = brandToken,
            productToken = productToken,
            productDetails = null,
            productOptionDetails = listOf(buildOptionDetails(optionA)),
            fulfillmentPreferences = listOf(),
        )

        verify(exactly = 0) { fulfillmentVendorClient.updateVendorProduct(any(), any(), any()) }
        verify(exactly = 0) { fulfillmentVendorClient.createVendorProduct(any(), any(), any()) }
    }

    @Test
    fun `populated preferences are used as-is and do not trigger a preferences RPC`() {
        val request = slot<FulfillmentUpdateProductRequest>()
        every { fulfillmentVendorClient.updateVendorProduct(brandToken, capture(request), any()) } returns mockk()

        service.handleProductUpdates(
            brandToken = brandToken,
            productToken = productToken,
            productDetails = buildProductDetails(),
            productOptionDetails = listOf(buildOptionDetails(optionA)),
            fulfillmentPreferences = listOf(
                ProductOptionFulfillmentPreferences(productOptionToken = optionA, fulfillmentBarcodes = listOf("BARCODE-A")),
            ),
        )

        verify(exactly = 0) { catalogsServiceClient.getProductOptionFulfillmentPreferences(any()) }
        assertThat(request.captured.options.single().fulfillmentBarcodes).containsExactly("BARCODE-A")
    }

    @Test
    fun `empty preferences fetch preferences from catalogs and joins barcodes by option`() {
        every {
            catalogsServiceClient.getProductOptionFulfillmentPreferences(any())
        } returns GetProductFulfillmentPreferencesResponse(
            fulfillmentPreferencesByOptionToken = mapOf(
                optionA.id to FulfillmentPreferences(
                    productOptionToken = optionA.id,
                    fulfillmentBarcodes = listOf("BARCODE-A"),
                ),
            ),
        )
        val request = slot<FulfillmentUpdateProductRequest>()
        every { fulfillmentVendorClient.updateVendorProduct(brandToken, capture(request), any()) } returns mockk()

        service.handleProductUpdates(
            brandToken = brandToken,
            productToken = productToken,
            productDetails = buildProductDetails(),
            productOptionDetails = listOf(buildOptionDetails(optionA)),
            fulfillmentPreferences = listOf(),
        )

        assertThat(request.captured.options.single().fulfillmentBarcodes).containsExactly("BARCODE-A")
    }

    @Test
    fun `populated preferences forward every fulfillment barcode in the list`() {
        val request = slot<FulfillmentUpdateProductRequest>()
        every { fulfillmentVendorClient.updateVendorProduct(brandToken, capture(request), any()) } returns mockk()

        service.handleProductUpdates(
            brandToken = brandToken,
            productToken = productToken,
            productDetails = buildProductDetails(),
            productOptionDetails = listOf(buildOptionDetails(optionA)),
            fulfillmentPreferences = listOf(
                ProductOptionFulfillmentPreferences(
                    productOptionToken = optionA,
                    fulfillmentBarcodes = listOf("BARCODE-A1", "BARCODE-A2"),
                ),
            ),
        )

        assertThat(request.captured.options.single().fulfillmentBarcodes)
            .containsExactly("BARCODE-A1", "BARCODE-A2")
    }

    @Test
    fun `fetched preferences forward every fulfillment barcode in the list`() {
        every {
            catalogsServiceClient.getProductOptionFulfillmentPreferences(any())
        } returns GetProductFulfillmentPreferencesResponse(
            fulfillmentPreferencesByOptionToken = mapOf(
                optionA.id to FulfillmentPreferences(
                    productOptionToken = optionA.id,
                    fulfillmentBarcodes = listOf("BARCODE-A1", "BARCODE-A2"),
                ),
            ),
        )
        val request = slot<FulfillmentUpdateProductRequest>()
        every { fulfillmentVendorClient.updateVendorProduct(brandToken, capture(request), any()) } returns mockk()

        service.handleProductUpdates(
            brandToken = brandToken,
            productToken = productToken,
            productDetails = buildProductDetails(),
            productOptionDetails = listOf(buildOptionDetails(optionA)),
            fulfillmentPreferences = listOf(),
        )

        assertThat(request.captured.options.single().fulfillmentBarcodes)
            .containsExactly("BARCODE-A1", "BARCODE-A2")
    }

    @Test
    fun `caller-supplied options without matching preferences trigger an RPC for just the missing tokens`() {
        // Caller knows about optionA and optionB but only has a preference for optionA, so the
        // handler fetches preferences for optionB only.
        val captured = slot<GetProductFulfillmentPreferencesRequest>()
        every {
            catalogsServiceClient.getProductOptionFulfillmentPreferences(capture(captured))
        } returns GetProductFulfillmentPreferencesResponse(
            fulfillmentPreferencesByOptionToken = mapOf(
                optionB.id to FulfillmentPreferences(
                    productOptionToken = optionB.id,
                    fulfillmentBarcodes = listOf("BARCODE-B"),
                ),
            ),
        )
        val request = slot<FulfillmentUpdateProductRequest>()
        every { fulfillmentVendorClient.updateVendorProduct(brandToken, capture(request), any()) } returns mockk()

        service.handleProductUpdates(
            brandToken = brandToken,
            productToken = productToken,
            productDetails = buildProductDetails(),
            productOptionDetails = listOf(buildOptionDetails(optionA), buildOptionDetails(optionB)),
            fulfillmentPreferences = listOf(
                ProductOptionFulfillmentPreferences(productOptionToken = optionA, fulfillmentBarcodes = listOf("BARCODE-A")),
            ),
        )

        // Only the missing token is in the RPC payload.
        assertThat(captured.captured.productOptionTokens).containsExactly(optionB.id)
        // Both supplied and fetched barcodes flow through.
        val byToken = request.captured.options.associate { it.productOptionToken to it.fulfillmentBarcodes }
        assertThat(byToken).containsEntry(optionA, listOf("BARCODE-A"))
        assertThat(byToken).containsEntry(optionB, listOf("BARCODE-B"))
    }

    @Test
    fun `caller-supplied preferences for an option not in productOptionDetails fetch the product to fill in catalog data`() {
        // Caller has option details for optionA only and a preference for optionB only. The
        // handler unions the two and fetches the product to fill in optionB's catalog fields,
        // and fetches preferences for optionA. Because the RPC returns no barcode for optionA, it
        // is filtered out — only options with barcodes sync.
        every { catalogsServiceClient.listProducts(any<ListProductsRequest>()) } returns ListProductsResponse(
            products = listOf(buildCatalogProduct(activeOptions = listOf(optionA, optionB))),
        )
        every {
            catalogsServiceClient.getProductOptionFulfillmentPreferences(any())
        } returns GetProductFulfillmentPreferencesResponse(fulfillmentPreferencesByOptionToken = mapOf())
        val request = slot<FulfillmentUpdateProductRequest>()
        every { fulfillmentVendorClient.updateVendorProduct(brandToken, capture(request), any()) } returns mockk()

        service.handleProductUpdates(
            brandToken = brandToken,
            productToken = productToken,
            productDetails = buildProductDetails(),
            productOptionDetails = listOf(buildOptionDetails(optionA)),
            fulfillmentPreferences = listOf(
                ProductOptionFulfillmentPreferences(productOptionToken = optionB, fulfillmentBarcodes = listOf("BARCODE-B")),
            ),
        )

        // optionA has no barcode (RPC returned empty) so it is filtered out; only optionB syncs.
        assertThat(request.captured.options.map { it.productOptionToken }).containsExactly(optionB)
        assertThat(request.captured.options.single().fulfillmentBarcodes).containsExactly("BARCODE-B")
    }

    @Test
    fun `prefs-only call site fetches the product to fill in catalog fields and combines it with the supplied barcodes`() {
        // Mirrors ProductOptionFulfillmentPreferencesEventConsumer: empty productOptionDetails,
        // populated fulfillmentPreferences, no productDetails. The handler fetches the product,
        // narrows to the options that have preferences, and uses the supplied barcodes.
        every { catalogsServiceClient.listProducts(any<ListProductsRequest>()) } returns ListProductsResponse(
            products = listOf(buildCatalogProduct(activeOptions = listOf(optionA, optionB))),
        )
        val request = slot<FulfillmentUpdateProductRequest>()
        every { fulfillmentVendorClient.updateVendorProduct(brandToken, capture(request), any()) } returns mockk()

        service.handleProductUpdates(
            brandToken = brandToken,
            productToken = productToken,
            productDetails = null,
            productOptionDetails = listOf(),
            fulfillmentPreferences = listOf(
                ProductOptionFulfillmentPreferences(productOptionToken = optionA, fulfillmentBarcodes = listOf("BARCODE-A")),
            ),
        )

        // Only optionA was referenced by preferences, so only optionA gets pushed.
        verify(exactly = 0) { catalogsServiceClient.getProductOptionFulfillmentPreferences(any()) }
        with(request.captured.options.single()) {
            assertThat(productOptionToken).isEqualTo(optionA)
            assertThat(fulfillmentBarcodes).containsExactly("BARCODE-A")
        }
    }

    @Test
    fun `empty inputs still fetch barcodes for the product's active options so existing ShipBob barcodes are not wiped`() {
        // Regression for the ProductEvent flow: when both productOptionDetails and
        // fulfillmentPreferences are empty, resolvedOptionDetails falls back to the fetched
        // product's active options. The handler must also fetch barcodes for those options;
        // computing the missing set off `requiredOptionTokens` (which is empty here) would
        // skip the RPC and emit no fulfillment barcodes for every variant, wiping the
        // barcodes ShipBob already has on file.
        every { catalogsServiceClient.listProducts(any<ListProductsRequest>()) } returns ListProductsResponse(
            products = listOf(buildCatalogProduct(activeOptions = listOf(optionA, optionB))),
        )
        val capturedPrefsRequest = slot<GetProductFulfillmentPreferencesRequest>()
        every {
            catalogsServiceClient.getProductOptionFulfillmentPreferences(capture(capturedPrefsRequest))
        } returns GetProductFulfillmentPreferencesResponse(
            fulfillmentPreferencesByOptionToken = mapOf(
                optionA.id to FulfillmentPreferences(
                    productOptionToken = optionA.id,
                    fulfillmentBarcodes = listOf("BARCODE-A"),
                ),
                optionB.id to FulfillmentPreferences(
                    productOptionToken = optionB.id,
                    fulfillmentBarcodes = listOf("BARCODE-B"),
                ),
            ),
        )
        val request = slot<FulfillmentUpdateProductRequest>()
        every { fulfillmentVendorClient.updateVendorProduct(brandToken, capture(request), any()) } returns mockk()

        service.handleProductUpdates(
            brandToken = brandToken,
            productToken = productToken,
            productDetails = null,
            productOptionDetails = listOf(),
            fulfillmentPreferences = listOf(),
        )

        // The RPC was issued for every active option from the fetched product...
        assertThat(capturedPrefsRequest.captured.productOptionTokens)
            .containsExactlyInAnyOrder(optionA.id, optionB.id)
        // ...and the fetched barcodes were carried into the vendor payload.
        val byToken = request.captured.options.associate { it.productOptionToken to it.fulfillmentBarcodes }
        assertThat(byToken).containsEntry(optionA, listOf("BARCODE-A"))
        assertThat(byToken).containsEntry(optionB, listOf("BARCODE-B"))
    }

    @Test
    fun `no barcoded options skips the vendor call entirely`() {
        every {
            catalogsServiceClient.getProductOptionFulfillmentPreferences(any())
        } returns GetProductFulfillmentPreferencesResponse(fulfillmentPreferencesByOptionToken = mapOf())

        service.handleProductUpdates(
            brandToken = brandToken,
            productToken = productToken,
            productDetails = buildProductDetails(),
            productOptionDetails = listOf(buildOptionDetails(optionA), buildOptionDetails(optionB)),
            fulfillmentPreferences = listOf(),
        )

        verify(exactly = 0) { fulfillmentVendorClient.updateVendorProduct(any(), any(), any()) }
        verify(exactly = 0) { fulfillmentVendorClient.createVendorProduct(any(), any(), any()) }
    }

    @Test
    fun `recovery saves FVMs only for variants matching current Faire product`() {
        val savedResponse = slot<FulfillmentProductResponse>()
        stubCreateProductAlreadyExists()
        every {
            fulfillmentVendorClient.searchVendorProducts(any(), any())
        } returns buildSearchResponse(
            buildFulfillmentProductResponse(options = listOf(optionA, optionB, foreignOption)),
        )
        every {
            fulfillmentProductVendorMatchWriter.saveProductVendorMatches(productToken, capture(savedResponse), FulfillmentVendor.SHIPBOB)
        } returns Unit

        val response = service.createVendorProduct(
            brandToken = brandToken,
            product = buildCreateProductRequest(options = listOf(optionA, optionB)),
        )

        assertThat(savedResponse.captured.options.map { it.productOptionToken }).containsExactly(optionA, optionB)
        assertThat(response.options.map { it.productOptionToken }).containsExactly(optionA, optionB)
    }

    @Test
    fun `recovery throws when ShipBob product has zero matching variants`() {
        stubCreateProductAlreadyExists()
        every {
            fulfillmentVendorClient.searchVendorProducts(any(), any())
        } returns buildSearchResponse(
            buildFulfillmentProductResponse(options = listOf(foreignOption)),
        )

        assertThatThrownBy {
            service.createVendorProduct(
                brandToken = brandToken,
                product = buildCreateProductRequest(options = listOf(optionA)),
            )
        }.isInstanceOf(FulfillmentVendorClientException.ProductAlreadyExists::class.java)
        verify(exactly = 0) { fulfillmentProductVendorMatchWriter.saveProductVendorMatches(any(), any(), any()) }
    }

    @Test
    fun `recovery saves partial FVMs when ShipBob product is missing some current Faire product variants`() {
        val savedResponse = slot<FulfillmentProductResponse>()
        stubCreateProductAlreadyExists()
        every {
            fulfillmentVendorClient.searchVendorProducts(any(), any())
        } returns buildSearchResponse(
            buildFulfillmentProductResponse(options = listOf(optionA, optionB)),
        )
        every {
            fulfillmentProductVendorMatchWriter.saveProductVendorMatches(productToken, capture(savedResponse), FulfillmentVendor.SHIPBOB)
        } returns Unit

        val response = service.createVendorProduct(
            brandToken = brandToken,
            product = buildCreateProductRequest(options = listOf(optionA, optionB, optionC)),
        )

        assertThat(savedResponse.captured.options.map { it.productOptionToken }).containsExactly(optionA, optionB)
        assertThat(response.options.map { it.productOptionToken }).containsExactly(optionA, optionB)
    }

    @Test
    fun `recovery throws when ProductAlreadyExists has no SKU`() {
        every {
            fulfillmentVendorClient.createVendorProduct(any(), any(), any())
        } throws FulfillmentVendorClientException.ProductAlreadyExists(existingSkus = listOf())

        assertThatThrownBy {
            service.createVendorProduct(
                brandToken = brandToken,
                product = buildCreateProductRequest(options = listOf(optionA)),
            )
        }.isInstanceOf(FulfillmentVendorClientException.ProductAlreadyExists::class.java)
        verify(exactly = 0) { fulfillmentVendorClient.searchVendorProducts(any(), any()) }
        verify(exactly = 0) { fulfillmentProductVendorMatchWriter.saveProductVendorMatches(any(), any(), any()) }
    }

    private fun buildProductDetails(): ProductDetails = ProductDetails(
        token = productToken,
        name = "Test Product",
        description = null,
        unitMultiplier = 1,
        madeInCountry = null,
    )

    private fun buildOptionDetails(token: Token<PRODUCT_OPTION>): ProductOptionDetails = ProductOptionDetails(
        productOptionToken = token,
        optionName = "Option ${token.id.takeLast(4)}",
        hasTesters = false,
        brandCode = "SKU-${token.id.takeLast(4)}",
        gtin = null,
        tariffCode = null,
    )

    private fun buildCatalogProduct(
        name: String = "Catalog Product",
        activeOptions: List<Token<PRODUCT_OPTION>>,
        softDeletedOptions: List<Token<PRODUCT_OPTION>> = listOf(),
    ): Product = Product(
        token = productToken.id,
        name = name,
        brandToken = brandToken.id,
        unitMultiplier = 1L,
        options = (
            activeOptions.map { it to Product.LifecycleState.PUBLISHED } +
                softDeletedOptions.map { it to Product.LifecycleState.SOFT_DELETED }
            ).map { (token, state) ->
            ProductOption(
                token = token.id,
                name = "Option ${token.id.takeLast(4)}",
                productToken = productToken.id,
                lifecycleState = state,
                state = Product.State.FOR_SALE,
                brandCode = "SKU-${token.id.takeLast(4)}",
            )
        },
    )

    private fun stubCreateProductAlreadyExists() {
        every {
            fulfillmentVendorClient.createVendorProduct(any(), any(), any())
        } throws FulfillmentVendorClientException.ProductAlreadyExists(existingSkus = listOf("existing-sku"))
    }

    private fun buildCreateProductRequest(options: List<Token<PRODUCT_OPTION>>): FulfillmentCreateProductRequest {
        return FulfillmentCreateProductRequest(
            productToken = productToken,
            name = "Test Product",
            description = null,
            unitMultiplier = 1,
            madeInCountry = null,
            options = options.map { token ->
                FulfillmentCreateProductOption(
                    productOptionToken = token,
                    name = "Option ${token.id.takeLast(4)}",
                    hasTesters = false,
                    sku = token.id,
                    gtin = null,
                    tariffCode = null,
                    wholesalePriceCents = null,
                )
            },
        )
    }

    private fun buildSearchResponse(
        vararg products: FulfillmentProductResponse,
    ): FulfillmentSearchProductsResponse {
        return FulfillmentSearchProductsResponse(
            products = products.toList(),
            cursor = null,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
        )
    }

    private fun buildFulfillmentProductResponse(
        vendorId: String = "vendor-1",
        options: List<Token<PRODUCT_OPTION>>,
    ): FulfillmentProductResponse {
        val now = DateTime(0)
        return FulfillmentProductResponse(
            vendorId = vendorId,
            name = "Vendor Product",
            options = options.mapIndexed { index, token ->
                FulfillmentProductOptionResponse(
                    id = index.toLong(),
                    name = "Option ${token.id.takeLast(4)}",
                    productOptionToken = token,
                    vendorInventoryId = "inventory-$index",
                    vendorOnHandQuantity = null,
                    gtin = null,
                    sku = token.id,
                    createdAt = now,
                    updatedAt = now,
                )
            },
            createdAt = now,
            updatedAt = now,
        )
    }
}
