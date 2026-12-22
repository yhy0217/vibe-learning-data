package com.faire.catalogs.products.actions.fulfillment

import com.faire.api.isBadRequest
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.CatalogsRPCServiceClientTestModule
import com.faire.catalogs.products.getProductOptionFulfillmentStrategies
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.GetProductOptionFulfillmentStrategiesRequest
import com.faire.catalogs.proto.UpdateProductOptionFulfillmentStrategiesRequest
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_API)
@MiskTest(startService = true)
internal class GetProductOptionFulfillmentStrategiesActionTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        CatalogsRPCServiceClientTestModule,
    )

    @Inject
    private lateinit var catalogsRPCServiceClient: CatalogsRPCServiceClient

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var brandUser: BrandUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: Product

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
        product = productBuilderProvider.get().build(brand)
    }

    @Test
    fun `returns empty list for empty request`() {
        assertThatThrownBy {
            brandUser.getProductOptionFulfillmentStrategies(
                GetProductOptionFulfillmentStrategiesRequest(productOptionTokens = listOf()),
            )
        }.isBadRequest()
    }

    @Test
    fun `returns fulfillment strategy from DB when record exists`() {
        val productOptionToken = product.options.first().token!!

        catalogsRPCServiceClient.updateProductOptionFulfillmentStrategies(
            productOptionToken,
            ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE,
        )

        val response = brandUser.getProductOptionFulfillmentStrategies(
            GetProductOptionFulfillmentStrategiesRequest(productOptionTokens = listOf(productOptionToken)),
        )

        assertThat(response.fulfillmentStrategies).hasSize(1)
        assertThat(response.fulfillmentStrategies.first().productOptionToken).isEqualTo(productOptionToken)
        assertThat(response.fulfillmentStrategies.first().fulfillmentStrategy).isEqualTo(ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE)
    }
}

private fun CatalogsRPCServiceClient.updateProductOptionFulfillmentStrategies(
    productOptionToken: String,
    strategy: ProductOptionFulfillmentStrategy,
) {
    UpdateProductOptionFulfillmentStrategies().executeBlocking(
        UpdateProductOptionFulfillmentStrategiesRequest(
            updates = listOf(
                UpdateProductOptionFulfillmentStrategiesRequest.ProductOptionFulfillmentStrategyUpdate(
                    productOptionToken = productOptionToken,
                    fulfillmentStrategy = strategy,
                ),
            ),
        ),
    )
}
