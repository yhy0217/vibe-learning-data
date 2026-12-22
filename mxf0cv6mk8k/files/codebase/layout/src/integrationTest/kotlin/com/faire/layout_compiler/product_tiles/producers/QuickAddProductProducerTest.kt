package com.faire.layout_compiler.product_tiles.producers

import com.faire.catalogs.products.ProductVariationMapEvent
import com.faire.catalogs.products.createProductVariationMap
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.ProductVariationType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class QuickAddProductProducerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var quickAddProductProducer: LayoutQuickAddProductProducer

    @Inject
    private lateinit var enhancedProductsProducer: LayoutEnhancedProductsProducer

    @Inject
    private lateinit var layoutPrepackDataProducer: LayoutPrepackDataProducer

    @Inject
    private lateinit var layoutQuickAddOptionAvailableInventoryProducer: LayoutQuickAddOptionAvailableInventoryProducer

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setUp() {
        brandToken = testSetupHelper.createBrand(initialProductCount = 0).token
    }

    @Test
    fun `LayoutProduct gets converted to QuickAddProduct correctly`() {
        val product = testSetupHelper.createProductForBrand(
            brandToken,
            hasActiveCustomizations = false,
            minOrderQuantity = 12L,
            unitMultiplier = 6L,
            perStyleMinOrderQuantity = 10L,
            createProductOption = false,
            taxonomyType = "Candle",
        )
        val option = testSetupHelper.createProductOption(product.token, brandToken = product.brandToken)
        testSetupHelper.setProductOptionAvailableQuantity(option, InventoryQuantity.Quantity(34))
        val layoutProduct = testSetupHelper.getLayoutProduct(product)

        val quickAddProduct = quickAddProductProducer.produces(
            products = listOf(layoutProduct),
            productOptionsAvailableInventory = getAvailableInventory(layoutProduct),
        )
        with(quickAddProduct.single()) {
            assertThat(productToken).isEqualTo(product.token)
            assertThat(state).isEqualTo(product.state)
            assertThat(lifecycleState).isEqualTo(product.lifecycleState)
            assertThat(unitMultiplier).isEqualTo(6)
            assertThat(minOrderQuantity).isEqualTo(12)
            assertThat(perStyleMinOrderQuantity).isEqualTo(10L)
            assertThat(allowSalesWhenOutOfStock).isFalse()
            assertThat(hasActiveCustomizations).isFalse()
            assertThat(hasPrepacksAvailable).isFalse()
            assertThat(optionCount).isEqualTo(1)
            assertThat(onlyProductOptionToken).isEqualTo(option.token.id)
            assertThat(onlyProductOptionAvailableUnits).isEqualTo(34)
            assertThat(onlyProductOptionUnitMultiplier).isEqualTo(6)
        }
    }

    @Test
    fun `product with multiple options`() {
        val product = testSetupHelper.createProductForBrand(
            brandToken,
            createProductOption = false,
            minOrderQuantity = 12L,
            unitMultiplier = 6L,
            perStyleMinOrderQuantity = 10L,
        )
        testSetupHelper.createProductOption(product.token, brandToken = product.brandToken)
        testSetupHelper.createProductOption(product.token, brandToken = product.brandToken)
        val layoutProduct = testSetupHelper.getLayoutProduct(product)

        val quickAddProduct = quickAddProductProducer.produces(
            products = listOf(layoutProduct),
            productOptionsAvailableInventory = getAvailableInventory(layoutProduct),
        )
        with(quickAddProduct.single()) {
            assertThat(optionCount).isEqualTo(2)
            assertThat(onlyProductOptionToken).isNull()
            assertThat(onlyProductOptionAvailableUnits).isNull()
            assertThat(onlyProductOptionUnitMultiplier).isNull()
        }
    }

    @Test
    fun `product with single prepack`() {
        val prepackProduct = testSetupHelper.createProductForBrand(
            brandToken,
            createProductOption = false,
            minOrderQuantity = 1,
            unitMultiplier = 1,
            perStyleMinOrderQuantity = 2,
        )
        serviceEventFixture.createProductVariationMap(
            productToken = prepackProduct.token,
            brandToken = brandToken,
            ProductVariationMapEvent.Entry(
                name = "size",
                type = ProductVariationType.SIZE,
                values = listOf(
                    ProductVariationMapEvent.Value(
                        value = "S",
                        orderIndex = 0,
                        images = listOf(),
                    ),
                    ProductVariationMapEvent.Value(
                        value = "M",
                        orderIndex = 1,
                        images = listOf(),
                    ),
                ),
            ),
        )
        val prepack = testSetupHelper.createPrepack(prepackProduct.token, brandToken, listOf(1, 2, 1))
        val layoutProduct = testSetupHelper.getLayoutProduct(prepackProduct)
        val prePackData = layoutPrepackDataProducer.produce(setOf(prepackProduct.token))

        val enhancedProductsProducts = enhancedProductsProducer.produce(
            initialProducts = listOf(layoutProduct),
            productsAlreadyEnhanced = false,
            prePackData = prePackData,
            productOptionsAvailableInventory = getAvailableInventory(layoutProduct),
        )
        val quickAddProduct = quickAddProductProducer.produces(
            products = enhancedProductsProducts,
            productOptionsAvailableInventory = getAvailableInventory(layoutProduct),
        )
        with(quickAddProduct.single()) {
            assertThat(onlyProductOptionToken).isEqualTo(prepack.token.id)
            assertThat(minOrderQuantity).isEqualTo(1)
            assertThat(onlyProductOptionUnitMultiplier).isEqualTo(1)
            assertThat(onlyProductOptionAvailableUnits).isNull()
            assertThat(onlyProductOptionItemsPerPrepack).isEqualTo(4)
        }
    }

    private fun getAvailableInventory(
        product: LayoutProduct,
    ): Map<Token<TokenType.PRODUCT_OPTION>, ProductOptionAvailableInventoryFetcher.InventoryInformation> {
        return layoutQuickAddOptionAvailableInventoryProducer.produces(
            products = listOf(product),
        )
    }
}
