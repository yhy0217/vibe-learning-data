package com.faire.client.fake

import com.faire.api.isBadRequest
import com.faire.catalogs.client.fake.FakeCatalogsRPCServiceInternalGetPrepacksBlockingServer
import com.faire.catalogs.prepack.ProductCollectionEvent.ItemForCatalogSync
import com.faire.catalogs.products.createPrepack
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.proto.GetPrepacksRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PREPACK_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.proto.data.ProductCollection
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class FakeCatalogsRPCServiceInternalGetPrepacksBlockingServerTest {

    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(FakeCatalogsRPCServiceBlockingServerTestModule)
        }
    }

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var catalogsRPCServiceInternalGetPrepacksBlockingServer:
        FakeCatalogsRPCServiceInternalGetPrepacksBlockingServer

    @Test
    fun `product and brand token are required`() {
        val brandToken: Token<BRAND> = Token.generate()
        val productToken: Token<PRODUCT> = Token.generate()

        // Missing product token
        assertThatThrownBy {
            catalogsRPCServiceInternalGetPrepacksBlockingServer.GetPrepacks(
                GetPrepacksRequest(brandToken = brandToken.id),
            )
        }.isBadRequest()

        // Missing brand token
        assertThatThrownBy {
            catalogsRPCServiceInternalGetPrepacksBlockingServer.GetPrepacks(
                GetPrepacksRequest(productToken = productToken.id),
            )
        }.isBadRequest()
    }

    @Test
    fun `get prepacks filters by brand`() {
        val brand1: Token<BRAND> = Token.generate()
        val brand2: Token<BRAND> = Token.generate()

        // Create products for each brand
        val product1 = serviceEventFixture.createProduct(brandToken = brand1)
        val product2 = serviceEventFixture.createProduct(brandToken = brand2)

        // Prepack for brand1 referencing product1
        serviceEventFixture.createPrepack(
            brandToken = brand1,
            state = ProductCollection.State.PUBLISHED,
            items = listOf(
                ItemForCatalogSync(
                    token = Token.generate<PREPACK_ITEM>(),
                    productToken = product1.token,
                    productOptionToken = Token.generate<PRODUCT_OPTION>(),
                    quantity = 1,
                    ordering = 1,
                ),
            ),
        )

        // Prepack for brand2 referencing product2
        serviceEventFixture.createPrepack(
            brandToken = brand2,
            state = ProductCollection.State.PUBLISHED,
            items = listOf(
                ItemForCatalogSync(
                    token = Token.generate<PREPACK_ITEM>(),
                    productToken = product2.token,
                    productOptionToken = Token.generate<PRODUCT_OPTION>(),
                    quantity = 1,
                    ordering = 1,
                ),
            ),
        )

        val response = catalogsRPCServiceInternalGetPrepacksBlockingServer.GetPrepacks(
            GetPrepacksRequest(
                brandToken = brand1.id,
                productToken = product1.token.id,
            ),
        )

        assertThat(response.prepacks).hasSize(1)
        assertThat(response.prepacks[0].brandToken).isEqualTo(brand1.id)
    }

    @Test
    fun `get prepacks skips deleted prepacks`() {
        val brandToken: Token<BRAND> = Token.generate()
        val product = serviceEventFixture.createProduct(brandToken = brandToken)

        // Non-deleted prepack
        val activePrepack = serviceEventFixture.createPrepack(
            brandToken = brandToken,
            state = ProductCollection.State.PUBLISHED,
            items = listOf(
                ItemForCatalogSync(
                    token = Token.generate<PREPACK_ITEM>(),
                    productToken = product.token,
                    productOptionToken = Token.generate<PRODUCT_OPTION>(),
                    quantity = 1,
                    ordering = 1,
                ),
            ),
        )

        // Deleted prepack
        serviceEventFixture.createPrepack(
            brandToken = brandToken,
            state = ProductCollection.State.DELETED,
            items = listOf(
                ItemForCatalogSync(
                    token = Token.generate<PREPACK_ITEM>(),
                    productToken = product.token,
                    productOptionToken = Token.generate<PRODUCT_OPTION>(),
                    quantity = 1,
                    ordering = 1,
                ),
            ),
        )

        val response = catalogsRPCServiceInternalGetPrepacksBlockingServer.GetPrepacks(
            GetPrepacksRequest(
                brandToken = brandToken.id,
                productToken = product.token.id,
            ),
        )

        assertThat(response.prepacks).hasSize(1)
        assertThat(response.prepacks[0].token).isEqualTo(activePrepack.token.id)
    }
}
