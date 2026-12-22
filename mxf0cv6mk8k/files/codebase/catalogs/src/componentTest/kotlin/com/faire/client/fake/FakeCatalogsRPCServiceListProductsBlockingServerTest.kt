package com.faire.client.fake

import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceListProductsBlockingServer
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductVariationMap
import com.faire.catalogs.proto.ListProductsRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class FakeCatalogsRPCServiceListProductsBlockingServerTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeCatalogsRPCServiceBlockingServerTestModule)
        }
    }

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var catalogsRPCServiceListProductsBlockingServer: FakeCatalogsRPCServiceListProductsBlockingServer

    @Test
    fun `requested tokens are returned exclusively`() {
        val brandToken: Token<BRAND> = Token.generate()

        // Create three products for the same brand.
        val product1 = serviceEventFixture.createProduct(brandToken = brandToken)
        val product2 = serviceEventFixture.createProduct(brandToken = brandToken)
        val product3 = serviceEventFixture.createProduct(brandToken = brandToken)

        // Each product requires a variation map so the fake can convert to Product proto.
        listOf(product1, product2, product3).forEach { productEvent ->
            serviceEventFixture.createProductVariationMap(
                productToken = productEvent.token,
                brandToken = brandToken,
            )
        }

        val requestedTokens = listOf(product1.token.id, product3.token.id)

        val response = catalogsRPCServiceListProductsBlockingServer.ListProducts(
            ListProductsRequest(
                brandToken = brandToken.id,
                productTokens = requestedTokens,
            ),
        )

        assertThat(response.products).hasSize(2)
        assertThat(response.products.map { it.token }).containsExactlyInAnyOrderElementsOf(requestedTokens)
    }

    @Test
    fun `all products are returned when no tokens provided`() {
        val brandToken: Token<BRAND> = Token.generate()

        // Create products.
        val products = listOf(
            serviceEventFixture.createProduct(brandToken = brandToken),
            serviceEventFixture.createProduct(brandToken = brandToken),
            serviceEventFixture.createProduct(brandToken = brandToken),
        )

        // Add minimal variation maps.
        for (productEvent in products) {
            serviceEventFixture.createProductVariationMap(productEvent.token, brandToken)
        }

        val response = catalogsRPCServiceListProductsBlockingServer.ListProducts(
            ListProductsRequest(brandToken = brandToken.id),
        )

        assertThat(response.products).hasSize(products.size)
        assertThat(response.products.map { it.token }).containsExactlyInAnyOrderElementsOf(products.map { it.token.id })
    }

    /**
     * Verifies that only products for the requested brand are returned. Requests for other brands return empty.
     */
    @Test
    fun `only products for requested brand are returned`() {
        val brand1: Token<BRAND> = Token.generate()
        val brand2: Token<BRAND> = Token.generate()

        val brand1Product = serviceEventFixture.createProduct(brandToken = brand1)
        serviceEventFixture.createProductVariationMap(brand1Product.token, brand1)

        val brand2Product = serviceEventFixture.createProduct(brandToken = brand2)
        serviceEventFixture.createProductVariationMap(brand2Product.token, brand2)

        val responseBrand1 = catalogsRPCServiceListProductsBlockingServer.ListProducts(
            ListProductsRequest(brandToken = brand1.id),
        )
        assertThat(responseBrand1.products).hasSize(1)
        assertThat(responseBrand1.products[0].token).isEqualTo(brand1Product.token.id)

        val mismatchResponse = catalogsRPCServiceListProductsBlockingServer.ListProducts(
            ListProductsRequest(
                brandToken = brand2.id,
                productTokens = listOf(brand1Product.token.id),
            ),
        )
        assertThat(mismatchResponse.products).isEmpty()
    }

    @Test
    fun `products without a variation map are excluded from the response`() {
        val brandToken: Token<BRAND> = Token.generate()

        val productWithMap = serviceEventFixture.createProduct(brandToken = brandToken)
        serviceEventFixture.createProduct(brandToken = brandToken)

        // Only create a variation map for one of the two products.
        serviceEventFixture.createProductVariationMap(productWithMap.token, brandToken)

        val response = catalogsRPCServiceListProductsBlockingServer.ListProducts(
            ListProductsRequest(brandToken = brandToken.id),
        )

        assertThat(response.products).hasSize(1)
        assertThat(response.products[0].token).isEqualTo(productWithMap.token.id)
    }
}
