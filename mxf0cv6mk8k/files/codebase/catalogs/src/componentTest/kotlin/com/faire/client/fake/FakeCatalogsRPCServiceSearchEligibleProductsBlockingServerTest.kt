package com.faire.client.fake

import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceSearchEligibleProductsBlockingServer
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.proto.InternalSearchEligibleProductsRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.product.buildEuropePrice
import com.faire.product.buildUsaPrice
import com.faire.proto.data.SearchEligibleProductsRequest.PreorderFilter
import com.faire.proto.data.ShipWindow
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class FakeCatalogsRPCServiceSearchEligibleProductsBlockingServerTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeCatalogsRPCServiceBlockingServerTestModule)
        }
    }

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var catalogsRPCServiceSearchEligibleProductsBlockingServer: FakeCatalogsRPCServiceSearchEligibleProductsBlockingServer

    @Test
    fun `returns all products for brand when no query provided`() {
        val brandToken: Token<BRAND> = Token.generate()

        // Create products for the brand.
        val product1 = serviceEventFixture.createProduct(brandToken = brandToken, name = "Product One")
        val product2 = serviceEventFixture.createProduct(brandToken = brandToken, name = "Product Two")

        // Add product options to each product
        serviceEventFixture.createProductOption(productToken = product1.token, brandToken = brandToken)
        serviceEventFixture.createProductOption(productToken = product2.token, brandToken = brandToken)

        val response = catalogsRPCServiceSearchEligibleProductsBlockingServer.SearchEligibleProducts(
            InternalSearchEligibleProductsRequest(
                brandToken = brandToken.id,
                pageNumber = 1L,
            ),
        )

        assertThat(response.products).hasSize(2)
        assertThat(response.products.map { it.productToken }).containsExactlyInAnyOrderElementsOf(
            listOf(product1.token.id, product2.token.id),
        )
        assertThat(response.totalCount).isEqualTo(2)
    }

    @Test
    fun `filters products by query matching product name`() {
        val brandToken: Token<BRAND> = Token.generate()

        // Create products with different names.
        val matchingProduct = serviceEventFixture.createProduct(brandToken = brandToken, name = "Special Widget")
        val nonMatchingProduct = serviceEventFixture.createProduct(brandToken = brandToken, name = "Regular Item")

        // Add product options
        serviceEventFixture.createProductOption(productToken = matchingProduct.token, brandToken = brandToken)
        serviceEventFixture.createProductOption(productToken = nonMatchingProduct.token, brandToken = brandToken)

        val response = catalogsRPCServiceSearchEligibleProductsBlockingServer.SearchEligibleProducts(
            InternalSearchEligibleProductsRequest(
                brandToken = brandToken.id,
                pageNumber = 1L,
                query = "widget",
            ),
        )

        assertThat(response.products.single().productToken).isEqualTo(matchingProduct.token.id)
        assertThat(response.products.single().productName).isEqualTo("Special Widget")
        assertThat(response.totalCount).isEqualTo(1)
    }

    @Test
    fun `returns empty result when no products match query`() {
        val brandToken: Token<BRAND> = Token.generate()

        val product = serviceEventFixture.createProduct(brandToken = brandToken, name = "Regular Product")
        serviceEventFixture.createProductOption(productToken = product.token, brandToken = brandToken)

        val response = catalogsRPCServiceSearchEligibleProductsBlockingServer.SearchEligibleProducts(
            InternalSearchEligibleProductsRequest(
                brandToken = brandToken.id,
                pageNumber = 1L,
                query = "nonexistent",
            ),
        )

        assertThat(response.products).isEmpty()
        assertThat(response.totalCount).isEqualTo(0)
    }

    @Test
    fun `only returns products for requested brand`() {
        val brand1: Token<BRAND> = Token.generate()
        val brand2: Token<BRAND> = Token.generate()

        val brand1Product = serviceEventFixture.createProduct(brandToken = brand1, name = "Brand 1 Product")
        val brand2Product = serviceEventFixture.createProduct(brandToken = brand2, name = "Brand 2 Product")

        serviceEventFixture.createProductOption(productToken = brand1Product.token, brandToken = brand1)
        serviceEventFixture.createProductOption(productToken = brand2Product.token, brandToken = brand2)

        val response = catalogsRPCServiceSearchEligibleProductsBlockingServer.SearchEligibleProducts(
            InternalSearchEligibleProductsRequest(
                brandToken = brand1.id,
                pageNumber = 1L,
            ),
        )

        assertThat(response.products.single().productToken).isEqualTo(brand1Product.token.id)
    }

    @Test
    fun `converts product and option events to product detail with prices`() {
        val brandToken: Token<BRAND> = Token.generate()

        val product = serviceEventFixture.createProduct(brandToken = brandToken, name = "Test Product")

        // Create two options with different price configurations
        val option1 = serviceEventFixture.createProductOption(
            productToken = product.token,
            brandToken = brandToken,
            name = "Small Option",
            prices = listOf(
                buildUsaPrice(wholesalePriceMinor = 10_00, retailPriceMinor = 20_00),
            ),
        )

        val option2 = serviceEventFixture.createProductOption(
            productToken = product.token,
            brandToken = brandToken,
            name = "Large Option",
            prices = listOf(
                buildUsaPrice(wholesalePriceMinor = 15_00, retailPriceMinor = 30_00),
                buildEuropePrice(wholesalePriceMinor = 12_00, retailPriceMinor = 24_00),
            ),
        )

        val response = catalogsRPCServiceSearchEligibleProductsBlockingServer.SearchEligibleProducts(
            InternalSearchEligibleProductsRequest(
                brandToken = brandToken.id,
                pageNumber = 1L,
            ),
        )

        val productDetail = response.products.single()

        // Validate product-level information
        assertThat(productDetail.productToken).isEqualTo(product.token.id)
        assertThat(productDetail.productName).isEqualTo("Test Product")

        // Validate option details
        assertThat(productDetail.optionDetails).hasSize(2)

        val optionTokens = productDetail.optionDetails.map { it.productOptionToken }
        assertThat(optionTokens).containsExactlyInAnyOrder(option1.token.id, option2.token.id)

        // Find and validate small option (USD only)
        val smallOptionDetail = productDetail.optionDetails.single { it.productOptionToken == option1.token.id }
        assertThat(smallOptionDetail.name).isEqualTo("Small Option")
        with(smallOptionDetail.prices.single()) {
            assertThat(wholesalePrice!!.amountCents).isEqualTo(10_00L)
            assertThat(retailPrice!!.amountCents).isEqualTo(20_00L)
            assertThat(geoConstraint!!.country!!.name).isEqualTo("USA")
        }

        // Find and validate large option (USD + EUR)
        val largeOptionDetail = productDetail.optionDetails.single { it.productOptionToken == option2.token.id }
        assertThat(largeOptionDetail.name).isEqualTo("Large Option")
        assertThat(largeOptionDetail.prices).hasSize(2)

        // Validate USD price
        val usdPrice = largeOptionDetail.prices.single { it.geoConstraint?.country?.name == "USA" }
        assertThat(usdPrice.wholesalePrice!!.amountCents).isEqualTo(15_00L)
        assertThat(usdPrice.retailPrice!!.amountCents).isEqualTo(30_00L)

        // Validate EUR price
        val eurPrice = largeOptionDetail.prices.single { it.geoConstraint?.country?.name != "USA" }
        assertThat(eurPrice.wholesalePrice!!.amountCents).isEqualTo(12_00L)
        assertThat(eurPrice.retailPrice!!.amountCents).isEqualTo(24_00L)
    }

    @Test
    fun `can override products to return using setProductsToReturn`() {
        val brandToken: Token<BRAND> = Token.generate()

        // Create products with different names.
        val matchingProduct = serviceEventFixture.createProduct(brandToken = brandToken, name = "Special Widget")
        val nonMatchingProduct = serviceEventFixture.createProduct(brandToken = brandToken, name = "Regular Item")

        // Add product options
        serviceEventFixture.createProductOption(productToken = matchingProduct.token, brandToken = brandToken)
        serviceEventFixture.createProductOption(productToken = nonMatchingProduct.token, brandToken = brandToken)

        // Override the response product tokens
        val customProductTokens = listOf(nonMatchingProduct.token)
        catalogsRPCServiceSearchEligibleProductsBlockingServer.setProductsToReturn(customProductTokens)

        val response = catalogsRPCServiceSearchEligibleProductsBlockingServer.SearchEligibleProducts(
            InternalSearchEligibleProductsRequest(
                brandToken = brandToken.id,
                pageNumber = 1L,
                query = "widget",
            ),
        )

        assertThat(response.products.single().productToken).isEqualTo(nonMatchingProduct.token.id)
        assertThat(response.totalCount).isEqualTo(1)
    }

    @Test
    fun `accept complicated queries when using setProductsToReturn`() {
        val brandToken: Token<BRAND> = Token.generate()

        // Create products with different names.
        val matchingProduct = serviceEventFixture.createProduct(brandToken = brandToken, name = "Special Widget")
        val nonMatchingProduct = serviceEventFixture.createProduct(brandToken = brandToken, name = "Regular Item")

        // Add product options
        serviceEventFixture.createProductOption(productToken = matchingProduct.token, brandToken = brandToken)
        serviceEventFixture.createProductOption(productToken = nonMatchingProduct.token, brandToken = brandToken)

        // Override the response product tokens
        val customProductTokens = listOf(nonMatchingProduct.token)
        catalogsRPCServiceSearchEligibleProductsBlockingServer.setProductsToReturn(customProductTokens)

        val response = catalogsRPCServiceSearchEligibleProductsBlockingServer.SearchEligibleProducts(
            InternalSearchEligibleProductsRequest(
                brandToken = brandToken.id,
                pageNumber = 2L,
                pageSize = 6L,
                query = "widget",
                prefixMatchSkuOnly = true,
                selectabilityFilter = InternalSearchEligibleProductsRequest.SelectabilityFilter(
                    preorderFilter = PreorderFilter.ONLY,
                    shippingWindow = ShipWindow(startDate = 123456789L, windowDays = 5L),
                    excludeNotForSaleProducts = true,
                ),
            ),
        )

        assertThat(response.products.single().productToken).isEqualTo(nonMatchingProduct.token.id)
        assertThat(response.totalCount).isEqualTo(1)
    }
}
