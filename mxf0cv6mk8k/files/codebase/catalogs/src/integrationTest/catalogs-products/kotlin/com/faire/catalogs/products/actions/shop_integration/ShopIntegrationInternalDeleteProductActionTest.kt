package com.faire.catalogs.products.actions.shop_integration

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.CatalogsRPCServiceClientTestModule
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.proto.data.Product
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationType
import com.faire.retailers.internal_service.CreateInternalProduct
import com.faire.retailers.internal_service.CreateInternalProductOption
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.scenario.TestScenarioRunner
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_OTHER)
@MiskTest(startService = true)
internal class ShopIntegrationInternalDeleteProductActionTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        CatalogsRPCServiceClientTestModule,
    )

    @Inject
    private lateinit var catalogsRPCServiceClient: CatalogsRPCServiceClient

    @Inject
    private lateinit var testScenarioFactory: ShopIntegrationInternalApiTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)

        brandToken = testScenario.brand.token
    }

    @Test
    fun `delete a product`() {
        val prices = constructSingleInternalPrice(
            wholesalePriceCents = 10L,
            retailPriceCents = 20L,
            currency = "USD",
        )

        val optionToCreate = CreateInternalProductOption(
            idempotenceToken = "option_idempotence_token",
            variations = listOf(InternalProductOption.Variation("color", "green")),
            imageTokens = listOf(),
            sku = "o1",
            lifecycleState = Product.LifecycleState.PUBLISHED,
            prices = prices,
        )

        val productToCreate = CreateInternalProduct(
            idempotenceToken = "product_idempotence_token",
            name = "product_name",
            imageTokens = listOf(),
            lifecycleState = Product.LifecycleState.DRAFT,
            variationMap = ProductVariationMap(
                listOf(
                    ProductVariationMap.Entry(
                        "color",
                        listOf("green"),
                        ProductVariationType.COLOR,
                    ),
                ),
            ),
            options = listOf(optionToCreate),
            description = "....",
        )

        val createdProduct = catalogsRPCServiceClient.internalCreateProduct(brandToken, productToCreate)

        catalogsRPCServiceClient.internalDeleteProduct(createdProduct.token!!.toToken())

        val products = catalogsRPCServiceClient.internalGetProductsForBrand(brandToken, limit = 100).products
        assertThat(products).isEmpty()

        // Check idempotence, doesn't throw!
        catalogsRPCServiceClient.internalDeleteProduct(createdProduct.token!!.toToken())
    }

    private fun constructSingleInternalPrice(
        wholesalePriceCents: Long,
        retailPriceCents: Long,
        currency: String,
    ): List<InternalProductOption.Price> {
        return listOf(
            InternalProductOption.Price(
                wholesalePrice = moneyOf(wholesalePriceCents, currencyCode = currency),
                retailPrice = moneyOf(retailPriceCents, currencyCode = currency),
            ),
        )
    }
}
