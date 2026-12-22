package com.faire.client.fake

import com.faire.api.isIllegalArgumentException
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceInternalGetProductsForBrandBlockingServer
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductVariationMap
import com.faire.catalogs.proto.InternalGetProductsForBrandRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.proto.data.Product.LifecycleState
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class FakeCatalogsRPCServiceInternalGetProductsForBrandBlockingServerTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeCatalogsRPCServiceBlockingServerTestModule)
        }
    }

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var catalogsRPCServiceInternalGetProductsForBrandBlockingServer:
        FakeCatalogsRPCServiceInternalGetProductsForBrandBlockingServer

    @Test
    fun `brand token is required`() {
        val productToken: Token<PRODUCT> = Token.generate()
        assertThatThrownBy {
            catalogsRPCServiceInternalGetProductsForBrandBlockingServer.InternalGetProductsForBrand(
                InternalGetProductsForBrandRequest(
                    productTokens = listOf(productToken.id),
                ),
            )
        }.isIllegalArgumentException("brandToken is required")
    }

    @Test
    fun `fetches all products for a brand when no product tokens are passed`() {
        val brandToken: Token<BRAND> = Token.generate()
        val productToken1: Token<PRODUCT> = Token.generate()
        val productToken2: Token<PRODUCT> = Token.generate()

        for (productToken in listOf(productToken1, productToken2)) {
            serviceEventFixture.createProduct(brandToken = brandToken, productToken = productToken)
            serviceEventFixture.createProductVariationMap(productToken = productToken, brandToken = brandToken)
        }

        val response = catalogsRPCServiceInternalGetProductsForBrandBlockingServer.InternalGetProductsForBrand(
            InternalGetProductsForBrandRequest(
                brandToken = brandToken.id,
            ),
        )

        assertThat(response.products.map { it.token }).containsExactlyInAnyOrder(
            productToken1.id,
            productToken2.id,
        )
    }

    @Test
    fun `fetches all products for a brand when limit not set`() {
        val brandToken: Token<BRAND> = Token.generate()
        val productToken1: Token<PRODUCT> = Token.generate()
        val productToken2: Token<PRODUCT> = Token.generate()
        val productToken3: Token<PRODUCT> = Token.generate()

        val productTokens = listOf(productToken1, productToken2, productToken3)

        for (productToken in productTokens) {
            serviceEventFixture.createProduct(brandToken = brandToken, productToken = productToken)
            serviceEventFixture.createProductVariationMap(productToken = productToken, brandToken = brandToken)
        }

        val response = catalogsRPCServiceInternalGetProductsForBrandBlockingServer.InternalGetProductsForBrand(
            InternalGetProductsForBrandRequest(
                brandToken = brandToken.id,
                productTokens = listOf(productToken1.id, productToken2.id, productToken3.id),
            ),
        )

        assertThat(response.products.map { it.token }).containsExactlyInAnyOrder(
            productToken1.id,
            productToken2.id,
            productToken3.id,
        )
    }

    @Test
    fun `fetches limited number of products for a brand when limit is set`() {
        val brandToken: Token<BRAND> = Token.generate()
        val productToken1: Token<PRODUCT> = Token.generate()
        val productToken2: Token<PRODUCT> = Token.generate()
        val productToken3: Token<PRODUCT> = Token.generate()

        val productTokens = listOf(productToken1, productToken2, productToken3)

        for (productToken in productTokens) {
            serviceEventFixture.createProduct(brandToken = brandToken, productToken = productToken)
            serviceEventFixture.createProductVariationMap(productToken = productToken, brandToken = brandToken)
        }

        val response = catalogsRPCServiceInternalGetProductsForBrandBlockingServer.InternalGetProductsForBrand(
            InternalGetProductsForBrandRequest(
                brandToken = brandToken.id,
                productTokens = listOf(productToken1.id, productToken2.id, productToken3.id),
                limit = 2,
            ),
        )

        assertThat(response.products.map { it.token }).hasSize(2)
        assertThat(response.products.map { it.token }).allSatisfy { token ->
            productTokens.map { it.id }.contains(token)
        }
    }

    @Test
    fun `excludes soft-deleted products by default`() {
        val brandToken: Token<BRAND> = Token.generate()
        val activeProductToken: Token<PRODUCT> = Token.generate()
        val deletedProductToken: Token<PRODUCT> = Token.generate()

        serviceEventFixture.createProduct(
            brandToken = brandToken,
            productToken = activeProductToken,
            lifecycleState = LifecycleState.PUBLISHED,
        )
        serviceEventFixture.createProductVariationMap(productToken = activeProductToken, brandToken = brandToken)

        serviceEventFixture.createProduct(
            brandToken = brandToken,
            productToken = deletedProductToken,
            lifecycleState = LifecycleState.SOFT_DELETED,
        )
        serviceEventFixture.createProductVariationMap(productToken = deletedProductToken, brandToken = brandToken)

        val response = catalogsRPCServiceInternalGetProductsForBrandBlockingServer.InternalGetProductsForBrand(
            InternalGetProductsForBrandRequest(brandToken = brandToken.id),
        )

        assertThat(response.products.map { it.token }).containsExactly(activeProductToken.id)
    }

    @Test
    fun `includes soft-deleted products when includeDeleted is true`() {
        val brandToken: Token<BRAND> = Token.generate()
        val activeProductToken: Token<PRODUCT> = Token.generate()
        val deletedProductToken: Token<PRODUCT> = Token.generate()

        serviceEventFixture.createProduct(
            brandToken = brandToken,
            productToken = activeProductToken,
            lifecycleState = LifecycleState.PUBLISHED,
        )
        serviceEventFixture.createProductVariationMap(productToken = activeProductToken, brandToken = brandToken)

        serviceEventFixture.createProduct(
            brandToken = brandToken,
            productToken = deletedProductToken,
            lifecycleState = LifecycleState.SOFT_DELETED,
        )
        serviceEventFixture.createProductVariationMap(productToken = deletedProductToken, brandToken = brandToken)

        val response = catalogsRPCServiceInternalGetProductsForBrandBlockingServer.InternalGetProductsForBrand(
            InternalGetProductsForBrandRequest(brandToken = brandToken.id, includeDeleted = true),
        )

        assertThat(response.products.map { it.token }).containsExactlyInAnyOrder(
            activeProductToken.id,
            deletedProductToken.id,
        )
    }
}
