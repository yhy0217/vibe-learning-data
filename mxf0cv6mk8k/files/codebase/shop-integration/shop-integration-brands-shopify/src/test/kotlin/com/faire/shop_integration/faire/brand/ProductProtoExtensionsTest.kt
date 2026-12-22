package com.faire.shop_integration.faire.brand

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.shop_integration.ModuleReorg
import com.faire.shop_integration.ModuleReorgTarget
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_POS_INTEGRATIONS)
@ModuleReorg(ModuleReorgTarget.SHOP_INTEGRATION_SHOPIFY_COMMON)
internal class ProductProtoExtensionsTest {
    @Test
    fun `toInternalProduct converts basic product fields`() {
        val product = Product(
            token = "p_12345",
            createdAt = 1000L,
            updatedAt = 2000L,
            idempotenceToken = "idempotence_123",
            name = "Test Product",
            description = "Test Description",
            lifecycleState = Product.LifecycleState.PUBLISHED,
            variationMap = ProductVariationMap(
                listOf(
                    ProductVariationMap.Entry(
                        name = "Color",
                        values = listOf("Red", "Blue"),
                    ),
                ),
            ),
            images = listOf(
                Image(token = "img_1", url = "https://example.com/image1.jpg"),
                Image(token = "img_2", url = "https://example.com/image2.jpg"),
            ),
            unitMultiplier = 6,
            options = listOf(),
        )

        val internalProduct = product.toInternalProduct()

        assertThat(internalProduct.token).isEqualTo("p_12345")
        assertThat(internalProduct.createdAt).isEqualTo(1000L)
        assertThat(internalProduct.updatedAt).isEqualTo(2000L)
        assertThat(internalProduct.idempotenceToken).isEqualTo("idempotence_123")
        assertThat(internalProduct.name).isEqualTo("Test Product")
        assertThat(internalProduct.description).isEqualTo("Test Description")
        assertThat(internalProduct.lifecycleState).isEqualTo(Product.LifecycleState.PUBLISHED)
        assertThat(internalProduct.variationMap?.entries).hasSize(1)
        assertThat(internalProduct.variationMap?.entries?.get(0)?.name).isEqualTo("Color")
        assertThat(internalProduct.variationMap?.entries?.get(0)?.values).containsExactly("Red", "Blue")
        assertThat(internalProduct.images).hasSize(2)
        assertThat(internalProduct.images[0].token).isEqualTo("img_1")
        assertThat(internalProduct.images[1].token).isEqualTo("img_2")
        assertThat(internalProduct.unitMultiplier).isEqualTo(6)
        assertThat(internalProduct.options).isEmpty()
    }

    @Test
    fun `toInternalProduct converts product options`() {
        val product = Product(
            token = "p_12345",
            options = listOf(
                ProductOption(
                    token = "po_1",
                    createdAt = 3000L,
                    updatedAt = 4000L,
                    idempotenceToken = "option_idempotence_1",
                    name = "Small / Red",
                    brandCode = "SKU-001",
                    lifecycleState = Product.LifecycleState.PUBLISHED,
                    variations = listOf(
                        ProductVariation(name = "Size", value_ = "Small"),
                        ProductVariation(name = "Color", value_ = "Red"),
                    ),
                    images = listOf(
                        Image(token = "opt_img_1", url = "https://example.com/option1.jpg"),
                    ),
                    prices = listOf(
                        ProductOption.Price(
                            wholesalePrice = FaireMoney(amountCents = 1500, currency = "USD"),
                            retailPrice = FaireMoney(amountCents = 3000, currency = "USD"),
                        ),
                    ),
                    tariffCode = "1234567890",
                ),
            ),
        )

        val internalProduct = product.toInternalProduct()

        assertThat(internalProduct.options).hasSize(1)

        val internalOption = internalProduct.options[0]
        assertThat(internalOption.token).isEqualTo("po_1")
        assertThat(internalOption.createdAt).isEqualTo(3000L)
        assertThat(internalOption.updatedAt).isEqualTo(4000L)
        assertThat(internalOption.productToken).isEqualTo("p_12345")
        assertThat(internalOption.idempotenceToken).isEqualTo("option_idempotence_1")
        assertThat(internalOption.name).isEqualTo("Small / Red")
        assertThat(internalOption.sku).isEqualTo("SKU-001")
        assertThat(internalOption.lifecycleState).isEqualTo(Product.LifecycleState.PUBLISHED)

        // Verify variations
        assertThat(internalOption.variations).hasSize(2)
        assertThat(internalOption.variations[0].name).isEqualTo("Size")
        assertThat(internalOption.variations[0].value_).isEqualTo("Small")
        assertThat(internalOption.variations[1].name).isEqualTo("Color")
        assertThat(internalOption.variations[1].value_).isEqualTo("Red")

        // Verify images
        assertThat(internalOption.images).hasSize(1)
        assertThat(internalOption.images[0].token).isEqualTo("opt_img_1")

        // Verify prices
        assertThat(internalOption.prices).hasSize(1)
        assertThat(internalOption.prices[0].wholesalePrice?.amountCents).isEqualTo(1500)
        assertThat(internalOption.prices[0].wholesalePrice?.currency).isEqualTo("USD")
        assertThat(internalOption.prices[0].retailPrice?.amountCents).isEqualTo(3000)
        assertThat(internalOption.prices[0].retailPrice?.currency).isEqualTo("USD")

        // Verify other fields
        assertThat(internalOption.tariffCode).isEqualTo("1234567890")
    }

    @Test
    fun `toInternalProduct handles multiple product options`() {
        val product = Product(
            token = "p_12345",
            options = listOf(
                ProductOption(
                    token = "po_1",
                    name = "Small / Red",
                    variations = listOf(
                        ProductVariation(name = "Size", value_ = "Small"),
                        ProductVariation(name = "Color", value_ = "Red"),
                    ),
                ),
                ProductOption(
                    token = "po_2",
                    name = "Large / Blue",
                    variations = listOf(
                        ProductVariation(name = "Size", value_ = "Large"),
                        ProductVariation(name = "Color", value_ = "Blue"),
                    ),
                ),
            ),
        )

        val internalProduct = product.toInternalProduct()

        assertThat(internalProduct.options).hasSize(2)
        assertThat(internalProduct.options.map { it.token }).containsExactly("po_1", "po_2")
        assertThat(internalProduct.options.map { it.name }).containsExactly("Small / Red", "Large / Blue")
        assertThat(internalProduct.options.map { it.productToken }).containsOnly("p_12345")
    }

    @Test
    fun `toInternalProduct handles options with multiple prices`() {
        val product = Product(
            token = "p_12345",
            options = listOf(
                ProductOption(
                    token = "po_1",
                    prices = listOf(
                        ProductOption.Price(
                            wholesalePrice = FaireMoney(amountCents = 1000, currency = "USD"),
                            retailPrice = FaireMoney(amountCents = 2000, currency = "USD"),
                        ),
                        ProductOption.Price(
                            wholesalePrice = FaireMoney(amountCents = 1200, currency = "EUR"),
                            retailPrice = FaireMoney(amountCents = 2400, currency = "EUR"),
                        ),
                    ),
                ),
            ),
        )

        val internalProduct = product.toInternalProduct()

        val internalOption = internalProduct.options[0]
        assertThat(internalOption.prices).hasSize(2)

        assertThat(internalOption.prices[0].wholesalePrice?.amountCents).isEqualTo(1000)
        assertThat(internalOption.prices[0].wholesalePrice?.currency).isEqualTo("USD")
        assertThat(internalOption.prices[0].retailPrice?.amountCents).isEqualTo(2000)
        assertThat(internalOption.prices[0].retailPrice?.currency).isEqualTo("USD")

        assertThat(internalOption.prices[1].wholesalePrice?.amountCents).isEqualTo(1200)
        assertThat(internalOption.prices[1].wholesalePrice?.currency).isEqualTo("EUR")
        assertThat(internalOption.prices[1].retailPrice?.amountCents).isEqualTo(2400)
        assertThat(internalOption.prices[1].retailPrice?.currency).isEqualTo("EUR")
    }

    @Test
    fun `toInternalProduct handles prices with only wholesale price`() {
        val product = Product(
            token = "p_12345",
            options = listOf(
                ProductOption(
                    token = "po_1",
                    prices = listOf(
                        ProductOption.Price(
                            wholesalePrice = FaireMoney(amountCents = 1500, currency = "USD"),
                            retailPrice = null,
                        ),
                    ),
                ),
            ),
        )

        val internalProduct = product.toInternalProduct()

        val internalOption = internalProduct.options[0]
        assertThat(internalOption.prices).hasSize(1)
        assertThat(internalOption.prices[0].wholesalePrice?.amountCents).isEqualTo(1500)
        assertThat(internalOption.prices[0].retailPrice).isNull()
    }

    @Test
    fun `toInternalProduct handles prices with only retail price`() {
        val product = Product(
            token = "p_12345",
            options = listOf(
                ProductOption(
                    token = "po_1",
                    prices = listOf(
                        ProductOption.Price(
                            wholesalePrice = null,
                            retailPrice = FaireMoney(amountCents = 3000, currency = "USD"),
                        ),
                    ),
                ),
            ),
        )

        val internalProduct = product.toInternalProduct()

        val internalOption = internalProduct.options[0]
        assertThat(internalOption.prices).hasSize(1)
        assertThat(internalOption.prices[0].wholesalePrice).isNull()
        assertThat(internalOption.prices[0].retailPrice?.amountCents).isEqualTo(3000)
    }

    @Test
    fun `toInternalProduct handles empty collections`() {
        val product = Product(
            token = "p_12345",
            variationMap = null,
            images = listOf(),
            options = listOf(
                ProductOption(
                    token = "po_1",
                    variations = listOf(),
                    images = listOf(),
                    prices = listOf(),
                ),
            ),
        )

        val internalProduct = product.toInternalProduct()

        assertThat(internalProduct.variationMap).isNull()
        assertThat(internalProduct.images).isEmpty()

        val internalOption = internalProduct.options[0]
        assertThat(internalOption.variations).isEmpty()
        assertThat(internalOption.images).isEmpty()
        assertThat(internalOption.prices).isEmpty()
    }

    @Test
    fun `toInternalProduct converts option preorder fields`() {
        val product = Product(
            token = "p_12345",
            options = listOf(
                ProductOption(
                    token = "po_1",
                    orderabilityType = ProductOption.OrderabilityType.PREORDER,
                    expectedShipDate = 5000L,
                    expectedShipWindowDays = 14L,
                    stopSellingAt = 4000L,
                ),
            ),
        )

        with(product.toInternalProduct().options.single()) {
            assertThat(orderabilityType).isEqualTo(ProductOption.OrderabilityType.PREORDER)
            assertThat(expectedShipDate).isEqualTo(5000L)
            assertThat(expectedShipWindowDays).isEqualTo(14L)
            assertThat(stopSellingAt).isEqualTo(4000L)
        }
    }
}
