package com.faire.client.fake

import com.faire.api.isBadRequest
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceInternalGetPotentiallyDeletedProductOptionBlockingServer
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.proto.InternalGetPotentiallyDeletedProductOptionRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.proto.data.Product
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class FakeCatalogsRPCServiceInternalGetPotentiallyDeletedProductOptionBlockingServerTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeCatalogsRPCServiceBlockingServerTestModule)
        }
    }

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var catalogsRPCServiceInternalGetPotentiallyDeletedProductOptionBlockingServer:
        FakeCatalogsRPCServiceInternalGetPotentiallyDeletedProductOptionBlockingServer

    @Test
    fun `brand token and product option token are required`() {
        val brandToken: Token<BRAND> = Token.generate()
        val productOptionToken: Token<PRODUCT_OPTION> = Token.generate()

        // Missing brand token
        assertThatThrownBy {
            catalogsRPCServiceInternalGetPotentiallyDeletedProductOptionBlockingServer
                .InternalGetPotentiallyDeletedProductOption(
                    InternalGetPotentiallyDeletedProductOptionRequest(
                        productOptionToken = productOptionToken.id,
                    ),
                )
        }.isBadRequest()

        // Missing product option token
        assertThatThrownBy {
            catalogsRPCServiceInternalGetPotentiallyDeletedProductOptionBlockingServer
                .InternalGetPotentiallyDeletedProductOption(
                    InternalGetPotentiallyDeletedProductOptionRequest(
                        brandToken = brandToken.id,
                    ),
                )
        }.isBadRequest()
    }

    @Test
    fun `returns product option when it exists and is not deleted`() {
        val brandToken: Token<BRAND> = Token.generate()
        val productToken: Token<PRODUCT> = Token.generate()
        val productOptionToken: Token<PRODUCT_OPTION> = Token.generate()

        // Create a product first
        serviceEventFixture.createProduct(brandToken = brandToken, productToken = productToken)

        // Create a non-deleted product option
        val productOption = serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productToken,
            optionToken = productOptionToken,
            lifecycleState = Product.LifecycleState.PUBLISHED,
        )

        val response = catalogsRPCServiceInternalGetPotentiallyDeletedProductOptionBlockingServer
            .InternalGetPotentiallyDeletedProductOption(
                InternalGetPotentiallyDeletedProductOptionRequest(
                    brandToken = brandToken.id,
                    productToken = productToken.id,
                    productOptionToken = productOptionToken.id,
                ),
            )

        assertThat(response.productOption).isNotNull()
        assertThat(response.productOption!!.token).isEqualTo(productOption.token.id)
        assertThat(response.productOption!!.lifecycleState).isEqualTo(Product.LifecycleState.PUBLISHED)
    }

    @Test
    fun `returns product option when it exists and is deleted`() {
        val brandToken: Token<BRAND> = Token.generate()
        val productToken: Token<PRODUCT> = Token.generate()
        val productOptionToken: Token<PRODUCT_OPTION> = Token.generate()

        // Create a product first
        serviceEventFixture.createProduct(brandToken = brandToken, productToken = productToken)

        // Create a deleted product option
        val productOption = serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productToken,
            optionToken = productOptionToken,
            lifecycleState = Product.LifecycleState.SOFT_DELETED,
        )

        val response = catalogsRPCServiceInternalGetPotentiallyDeletedProductOptionBlockingServer
            .InternalGetPotentiallyDeletedProductOption(
                InternalGetPotentiallyDeletedProductOptionRequest(
                    brandToken = brandToken.id,
                    productToken = productToken.id,
                    productOptionToken = productOptionToken.id,
                ),
            )

        assertThat(response.productOption).isNotNull()
        assertThat(response.productOption!!.token).isEqualTo(productOption.token.id)
        assertThat(response.productOption!!.lifecycleState).isEqualTo(Product.LifecycleState.SOFT_DELETED)
    }

    @Test
    fun `returns empty response when product option does not exist`() {
        val brandToken: Token<BRAND> = Token.generate()
        val productToken: Token<PRODUCT> = Token.generate()
        val nonExistentProductOptionToken: Token<PRODUCT_OPTION> = Token.generate()

        val response = catalogsRPCServiceInternalGetPotentiallyDeletedProductOptionBlockingServer
            .InternalGetPotentiallyDeletedProductOption(
                InternalGetPotentiallyDeletedProductOptionRequest(
                    brandToken = brandToken.id,
                    productToken = productToken.id,
                    productOptionToken = nonExistentProductOptionToken.id,
                ),
            )

        assertThat(response.productOption).isNull()
    }
}
