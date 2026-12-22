package com.faire.catalogs.inventory.products

import com.faire.catalogs.inventory.service.CatalogsProductOptionAvailableInventoryFetcherDataLoader
import com.faire.catalogs.inventory.service.InventoryServiceRouter
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.redis.FakeRedisClient
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.products.inventory.InventoryQuantity.Untracked
import com.faire.products.inventory.OptionInventoryKey
import com.faire.products.inventory.ProductOptionAvailableInventoryFetcher
import com.faire.products.inventory.augmentProductOptionsWithAvailableUnits
import com.faire.products.inventory.inventoryKey
import com.faire.products.inventory.mapToInventoryKeys
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.test.asserts.containsExactly
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.INVENTORY)
internal class RealProductOptionAvailableInventoryFetcherTest {
    @MiskTestModule
    private val module = OptionInventoryComponentTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var inventoryServiceRouter: InventoryServiceRouter

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var fetcher: ProductOptionAvailableInventoryFetcher

    @Inject
    private lateinit var dataLoader: CatalogsProductOptionAvailableInventoryFetcherDataLoader

    @Inject
    private lateinit var redisClient: FakeRedisClient

    private lateinit var brandToken: Token<BRAND>
    private lateinit var product: Product
    private lateinit var availableOption: ProductOption
    private lateinit var unavailableOption: ProductOption
    private lateinit var oversoldOption: ProductOption

    @BeforeEach
    fun setUp() {
        val brand = brandBuilderProvider.get().build()
        brandToken = brand.token

        product = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(1L)
            .addProductOptions(
                ProductOption(variations = listOf(ProductVariation("availability", "available"))),
                ProductOption(variations = listOf(ProductVariation("availability", "unavailable"))),
                ProductOption(variations = listOf(ProductVariation("availability", "oversold"))),
            )
            .build(brand)

        availableOption = product.options[0]
        unavailableOption = product.options[1]
        oversoldOption = product.options[2]

        seedOnHandUnits(product, availableOption, Quantity(10L))
        seedOnHandUnits(product, unavailableOption, Untracked)
        seedOnHandUnits(product, oversoldOption, Quantity(-10L))
    }

    @Test
    fun `getAvailableUnits reads from ProductOption availableUnits`() {
        redisClient.reset()
        val keys = product.options.asInventoryKeys()

        assertThat(fetcher.getAvailableUnits(keys)).containsExactly(
            availableOption.inventoryKey to Quantity(10L),
            unavailableOption.inventoryKey to Untracked,
            oversoldOption.inventoryKey to Quantity(-10L),
        )
        assertThat(redisClient.mGetCount.get()).isEqualTo(1)
        assertThat(redisClient.successfulGetsCount.get()).isEqualTo(0)

        // second query should have identical results, but should have hit redis instead.
        assertThat(fetcher.getAvailableUnits(keys)).containsExactly(
            availableOption.inventoryKey to Quantity(10L),
            unavailableOption.inventoryKey to Untracked,
            oversoldOption.inventoryKey to Quantity(-10L),
        )
        assertThat(redisClient.mGetCount.get()).isEqualTo(2)
        assertThat(redisClient.successfulGetsCount.get()).isEqualTo(3)
    }

    @Test
    fun `getAvailableUnitsForProducts reads from ProductOption availableUnits regardless of chunk size`() {
        val productToken = product.token!!.toToken<PRODUCT>()

        dataLoader.productOptionsChunkSize = 1
        assertThat(fetcher.getAvailableUnitsForProducts(setOf(productToken))).containsExactly(
            availableOption.inventoryKey to Quantity(10L),
            unavailableOption.inventoryKey to Untracked,
            oversoldOption.inventoryKey to Quantity(-10L),
        )

        dataLoader.productOptionsChunkSize = product.options.size * 2
        assertThat(fetcher.getAvailableUnitsForProducts(setOf(productToken))).containsExactly(
            availableOption.inventoryKey to Quantity(10L),
            unavailableOption.inventoryKey to Untracked,
            oversoldOption.inventoryKey to Quantity(-10L),
        )
    }

    @Test
    fun `augmentProductOptionsWithAvailableUnits populates availableUnits from persisted inventory`() {
        val secondBrand = brandBuilderProvider.get().build()
        val secondProduct = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(1L)
            .build(secondBrand)
        val secondOption = secondProduct.options.first()
        seedOnHandUnits(secondProduct, secondOption, Quantity(5L))

        val strippedProduct = productWithOptions(
            product,
            availableOption.token to null,
            unavailableOption.token to null,
            oversoldOption.token to null,
        )
        val strippedSecondProduct = productWithOptions(secondProduct, secondOption.token to null)

        val augmented = fetcher.augmentProductOptionsWithAvailableUnits(setOf(strippedProduct, strippedSecondProduct))

        assertThat(availableUnitsByOptionToken(augmented, product.token)).isEqualTo(
            mapOf(
                availableOption.token to 10L,
                unavailableOption.token to null,
                oversoldOption.token to -10L,
            ),
        )
        assertThat(availableUnitsByOptionToken(augmented, secondProduct.token)).isEqualTo(
            mapOf(secondOption.token to 5L),
        )
    }

    @Test
    fun `augmentProductOptionsWithAvailableUnits leaves draft options with unresolved tokens unchanged`() {
        val strippedProduct = productWithOptions(product, availableOption.token to null)
        val draftOption = ProductOption(token = null, productToken = null, availableUnits = 7L)
        val draftProduct = Product(token = null, brandToken = brandToken.id, options = listOf(draftOption))

        val augmented = fetcher.augmentProductOptionsWithAvailableUnits(setOf(strippedProduct, draftProduct))

        assertThat(availableUnitsByOptionToken(augmented, product.token)).isEqualTo(
            mapOf(availableOption.token to 10L),
        )
        assertThat(augmented.single { it.token == null }.options.single().availableUnits).isEqualTo(7L)
    }

    private fun seedOnHandUnits(
        product: Product,
        option: ProductOption,
        quantity: InventoryQuantity,
    ) {
        transactor.callPrimary { session ->
            inventoryServiceRouter.resetOnHandUnits(
                session = session,
                changeSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE,
                productToken = product.token!!.toToken(),
                quantitiesByProductOptionToken = mapOf(option.token!!.toToken<PRODUCT_OPTION>() to quantity),
            )
        }
    }

    private fun productWithOptions(
        sourceProduct: Product,
        vararg options: Pair<String?, Long?>,
    ): Product {
        return Product(
            token = sourceProduct.token,
            brandToken = sourceProduct.brandToken,
            options = options.map { (optionToken, availableUnits) ->
                ProductOption(
                    token = optionToken,
                    productToken = sourceProduct.token,
                    availableUnits = availableUnits,
                )
            },
        )
    }

    private fun availableUnitsByOptionToken(products: List<Product>, productToken: String?): Map<String?, Long?> {
        return products.single { it.token == productToken }.options.associate { it.token to it.availableUnits }
    }
}

private fun Iterable<ProductOption>.asInventoryKeys(): Set<OptionInventoryKey> {
    return mapToInventoryKeys(
        productTokenSelector = { productToken },
        optionTokenSelector = { token },
    )
}
