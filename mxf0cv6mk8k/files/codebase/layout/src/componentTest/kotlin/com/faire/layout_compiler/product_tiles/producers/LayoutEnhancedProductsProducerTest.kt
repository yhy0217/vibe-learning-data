package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.PREPACK
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.time.Clock
import com.faire.layout.LayoutComponentTestModule
import com.faire.prepack.PrePackUtils
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher.InventoryInformation
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.LayoutProductOption
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3.USA
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class LayoutEnhancedProductsProducerTest {
    @MiskTestModule
    val module = object : KAbstractModule() {
        override fun configure() {
            install(
                LayoutComponentTestModule(
                    installSettingsModules = true,
                    installFakeMoneyChanger = true,
                    installFakeUserSessionLocationProvider = true,
                ),
            )
        }
    }

    @Inject
    lateinit var enhancedProductsProducer: LayoutEnhancedProductsProducer

    @Inject
    lateinit var clock: Clock

    @Test
    fun `prepack product is enhanced with fake options and generate quickAdd correctly`() {
        val productToken = "p_1".toToken<TokenType.PRODUCT>()
        val brandToken = "b_1".toToken<TokenType.BRAND>()
        val productOptionToken1 = "o_1".toToken<TokenType.PRODUCT_OPTION>()
        val productOptionToken2 = "o_2".toToken<TokenType.PRODUCT_OPTION>()

        val layoutProduct = createLayoutProduct(productToken, brandToken, listOf(productOptionToken1, productOptionToken2))
        val availableInventory = mapOf(
            productOptionToken1 to InventoryInformation(InventoryQuantity.Quantity(10), clock.currentDateTime()),
            productOptionToken2 to InventoryInformation(InventoryQuantity.Quantity(15), clock.currentDateTime()),
        )
        val collectionToken = "pc_1".toToken<TokenType.PREPACK>()
        val prePackData = createPrePackDataFromProductOptions(collectionToken, layoutProduct)

        val enhancedProduct = enhancedProductsProducer.produce(
            initialProducts = listOf(layoutProduct),
            productsAlreadyEnhanced = false,
            prePackData = prePackData,
            productOptionsAvailableInventory = availableInventory,
        ).single()

        with(enhancedProduct) {
            assertThat(token).isEqualTo(productToken.id)
            assertThat(hasPrePacksAvailable).isTrue()
            // Uses fake prepack option
            assertThat(options.single().token).isEqualTo(collectionToken.id)
        }
    }

    @Test
    fun `prepack options has ordered images`() {
        val productToken = "p_1".toToken<TokenType.PRODUCT>()
        val brandToken = "b_1".toToken<TokenType.BRAND>()
        val productOptionToken1 = "o_1".toToken<TokenType.PRODUCT_OPTION>()
        val productOptionToken2 = "o_2".toToken<TokenType.PRODUCT_OPTION>()

        val layoutProduct = createLayoutProduct(
            productToken = productToken,
            brandToken = brandToken,
            productOptionTokens = listOf(productOptionToken1, productOptionToken2),
            productOptionImages = mapOf(
                productOptionToken1 to listOf(
                    Image(token = "i_1", type = Image.Type.PRODUCT, url = "i_1"),
                ),
                productOptionToken2 to listOf(
                    Image(token = "i_2", type = Image.Type.PRODUCT, url = "i_2"),
                    Image(token = "i_3", type = Image.Type.HERO, url = "i_3"),
                ),
            ),
        )
        val availableInventory = mapOf(
            productOptionToken1 to InventoryInformation(InventoryQuantity.Quantity(10), clock.currentDateTime()),
            productOptionToken2 to InventoryInformation(InventoryQuantity.Quantity(15), clock.currentDateTime()),
        )
        val collectionToken = "pc_1".toToken<PREPACK>()
        val prePackData = createPrePackDataFromProductOptions(collectionToken, layoutProduct)

        val enhancedProduct = enhancedProductsProducer.produce(
            initialProducts = listOf(layoutProduct),
            productsAlreadyEnhanced = false,
            prePackData = prePackData,
            productOptionsAvailableInventory = availableInventory,
        ).single()

        with(enhancedProduct) {
            assertThat(token).isEqualTo(productToken.id)
            assertThat(hasPrePacksAvailable).isTrue()
            // Uses fake prepack option
            assertThat(options.single().token).isEqualTo(collectionToken.id)
            assertThat(options.single().images).hasSize(2)
            // Option images preserve their type, so HERO (i_3) sorts before PRODUCT (i_1)
            assertThat(options.single().images[0].token).isEqualTo("i_3")
            assertThat(options.single().images[1].token).isEqualTo("i_1")
        }
    }

    @Test
    fun `options that are not replicated are skipped in PrepackUtils`() {
        val productToken = "p_1".toToken<TokenType.PRODUCT>()
        val brandToken = "b_1".toToken<TokenType.BRAND>()
        val productOptionToken1 = "o_1".toToken<TokenType.PRODUCT_OPTION>()
        val productOptionToken2 = "o_2".toToken<TokenType.PRODUCT_OPTION>()

        val layoutProduct = createLayoutProduct(
            productToken = productToken,
            brandToken = brandToken,
            productOptionTokens = listOf(productOptionToken1, productOptionToken2),
        )
        val availableInventory = mapOf(
            productOptionToken1 to InventoryInformation(InventoryQuantity.Quantity(10), clock.currentDateTime()),
            productOptionToken2 to InventoryInformation(InventoryQuantity.Quantity(15), clock.currentDateTime()),
        )
        val collectionToken = "pc_1".toToken<PREPACK>()
        val prePackData = createPrePackDataFromProductOptions(collectionToken, layoutProduct)
        val layoutProductWithNotReplicatedOption = layoutProduct.copy(options = layoutProduct.options.dropLast(1))

        val enhancedProducts = enhancedProductsProducer.produce(
            initialProducts = listOf(layoutProductWithNotReplicatedOption),
            productsAlreadyEnhanced = false,
            prePackData = prePackData,
            productOptionsAvailableInventory = availableInventory,
        )

        assertThat(enhancedProducts).isEmpty()

        assertThat(
            TestWarningAppender.takeLastMessagesContaining("Could not find option on product for prepack to get size and quantity"),
        ).isNotNull()
    }

    @Test
    fun `enhancement will not fail if prepack product is not replicated yet`() {
        val productToken1 = "p_1".toToken<TokenType.PRODUCT>()
        val productToken2 = "p_2".toToken<TokenType.PRODUCT>()
        val brandToken = "b_1".toToken<TokenType.BRAND>()
        val productOptionToken1 = "o_1".toToken<TokenType.PRODUCT_OPTION>()
        val productOptionToken2 = "o_2".toToken<TokenType.PRODUCT_OPTION>()
        val productOptionToken3 = "o_3".toToken<TokenType.PRODUCT_OPTION>()
        val productOptionToken4 = "o_4".toToken<TokenType.PRODUCT_OPTION>()

        val layoutProduct1 = createLayoutProduct(
            productToken = productToken1,
            brandToken = brandToken,
            productOptionTokens = listOf(productOptionToken1, productOptionToken2),
        )
        val layoutProduct2 = createLayoutProduct(
            productToken = productToken2,
            brandToken = brandToken,
            productOptionTokens = listOf(productOptionToken3, productOptionToken4),
        )
        val availableInventory = mapOf(
            productOptionToken1 to InventoryInformation(InventoryQuantity.Quantity(10), clock.currentDateTime()),
            productOptionToken2 to InventoryInformation(InventoryQuantity.Quantity(10), clock.currentDateTime()),
            productOptionToken3 to InventoryInformation(InventoryQuantity.Quantity(10), clock.currentDateTime()),
            productOptionToken4 to InventoryInformation(InventoryQuantity.Quantity(10), clock.currentDateTime()),
        )
        val collectionToken1 = "pc_1".toToken<PREPACK>()
        val collectionToken2 = "pc_2".toToken<PREPACK>()
        val prePackData1 = createPrePackDataFromProductOptions(collectionToken1, layoutProduct1)
        val prePackData2 = createPrePackDataFromProductOptions(collectionToken2, layoutProduct2)
        // assuming layoutProduct2 is not replicated yet
        val replicatedProducts = listOf(layoutProduct1)

        val enhancedProducts = enhancedProductsProducer.produce(
            initialProducts = replicatedProducts,
            productsAlreadyEnhanced = false,
            prePackData = prePackData1 + prePackData2,
            productOptionsAvailableInventory = availableInventory,
        )

        assertThat(enhancedProducts).hasSize(1)
        assertThat(enhancedProducts.single().token).isEqualTo(productToken1.id)
        assertThat(enhancedProducts.single().hasPrePacksAvailable).isTrue()
    }

    private fun createLayoutProduct(
        productToken: Token<TokenType.PRODUCT>,
        brandToken: Token<TokenType.BRAND>,
        productOptionTokens: List<Token<TokenType.PRODUCT_OPTION>>,
        productOptionImages: Map<Token<TokenType.PRODUCT_OPTION>, List<Image>> = mapOf(),
    ): LayoutProduct {
        return LayoutProduct(
            token = productToken.id,
            brandToken = brandToken.id,
            options = productOptionTokens.map { optionToken ->
                LayoutProductOption(
                    token = optionToken.id,
                    productToken = productToken.id,
                    soldInPrePacks = true,
                    prices = listOf(
                        ProductOption.Price(
                            geoConstraint = GeoConstraint(country = USA),
                            wholesalePrice = moneyOf(10_00L, USD.code),
                            retailPrice = moneyOf(19_99L, USD.code),
                        ),
                    ),
                    images = productOptionImages[optionToken] ?: listOf(),
                )
            },
            variationMap = ProductVariationMap(
                entries = listOf(
                    ProductVariationMap.Entry(
                        name = "size",
                        values = listOf("small", "medium"),
                    ),
                ),
            ),
        )
    }

    private fun createPrePackDataFromProductOptions(
        collectionToken: Token<PREPACK>,
        layoutProduct: LayoutProduct,
    ): List<PrePackUtils.DataLoader.PrepackData> {
        return layoutProduct.options.map { option ->
            PrePackUtils.DataLoader.PrepackData(
                collectionToken = collectionToken,
                collectionState = ProductCollection.State.PUBLISHED,
                collectionCreatedAt = clock.currentDateTime(),
                collectionUpdatedAt = clock.currentDateTime(),
                collectionTranslatedName = "fr-name",
                collectionUntranslatedName = "a name",
                collectionDescription = "some description",
                itemProductOptionToken = option.token!!.toToken(),
                itemProductToken = option.productToken!!.toToken(),
                itemQuantity = 1,
            )
        }
    }
}
