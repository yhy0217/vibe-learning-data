package com.faire.catalogs.products

import com.faire.api.isBadRequest
import com.faire.api.isServiceException
import com.faire.brands.BrandEvent
import com.faire.catalogs.products.service.ProductManager
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.protos.toBrandProductOptionUpdate
import com.faire.core.protos.toBrandProductUpdate
import com.faire.product.ProductBuilder
import com.faire.product.addOrUpdatePrice
import com.faire.product.buildUsaPrice
import com.faire.product.exceptions.ProductValidationException.Type.DUPLICATE_OPTIONS_FOR_A_VARIATION
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val COLOR = "Color"
private const val SIZE = "Size"
private const val NEW_SIZE = "One Size"
private const val EXISTING_OPTION_COUNT = 25
private const val NEW_OPTION_COUNT = 45
private const val MAX_NEW_OPTIONS_PER_REQUEST = 20
private const val WHOLESALE_PRICE_MINOR = 50_00L
private const val RETAIL_PRICE_MINOR = 100_00L

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class ProductManagerBatchedVariantImportSequenceTest {
    @MiskTestModule
    private val module = ProductManagerTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var productManager: ProductManager

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `adding an axis succeeds when existing options gain it before new options are created in batches`() {
        val product = productWithColorOptions(colors(0 until EXISTING_OPTION_COUNT))
        val allColors = colors(0 until EXISTING_OPTION_COUNT + NEW_OPTION_COUNT)
        val variationMap = variationMap(COLOR to allColors, SIZE to listOf(NEW_SIZE))

        productManager.updateProduct(
            productUpdate(
                product = product,
                variationMap = variationMap,
                options = product.options.map { option ->
                    variationsUpdate(option, listOf(variation(COLOR, option.colorValue()), variation(SIZE, NEW_SIZE)))
                },
            ),
        )
        val updatedProduct = createInBatches(
            product = product,
            variationMap = variationMap,
            newOptionVariations = colors(EXISTING_OPTION_COUNT until EXISTING_OPTION_COUNT + NEW_OPTION_COUNT).map { color ->
                listOf(variation(COLOR, color), variation(SIZE, NEW_SIZE))
            },
        )

        assertThat(updatedProduct.options).hasSize(EXISTING_OPTION_COUNT + NEW_OPTION_COUNT)
        assertThat(updatedProduct.options).allSatisfy { option ->
            assertThat(option.variations.map { it.name }).containsExactly(COLOR, SIZE)
        }
        assertThat(updatedProduct.variationMap!!.entries.map { it.name }).containsExactly(COLOR, SIZE)
    }

    @Test
    fun `creating new options before existing options gain a new axis is rejected`() {
        val product = productWithColorOptions(colors(0 until EXISTING_OPTION_COUNT))
        val allColors = colors(0 until EXISTING_OPTION_COUNT + NEW_OPTION_COUNT)

        assertThatThrownBy {
            productManager.updateProduct(
                productUpdate(
                    product = product,
                    variationMap = variationMap(COLOR to allColors, SIZE to listOf(NEW_SIZE)),
                    options = colors(EXISTING_OPTION_COUNT until EXISTING_OPTION_COUNT + MAX_NEW_OPTIONS_PER_REQUEST)
                        .map { color -> optionCreate(listOf(variation(COLOR, color), variation(SIZE, NEW_SIZE))) },
                ),
            )
        }
            .isBadRequest()
            .satisfies({ exception ->
                assertThat(exception.message).isIn(
                    product.options.map { it.colorValue().lowercase() }.map { color ->
                        """
                        ${product.token} has invalid variation structure for option [color:$color]!
                        It requires a variation for each of: [color, size]
                        """.trimIndent()
                    },
                )
            })
    }

    @Test
    fun `adding values succeeds when the first request carries only the variation map and later requests create options`() {
        val product = productWithColorOptions(colors(0 until EXISTING_OPTION_COUNT))
        val variationMap = variationMap(COLOR to colors(0 until EXISTING_OPTION_COUNT + NEW_OPTION_COUNT))

        productManager.updateProduct(productUpdate(product = product, variationMap = variationMap, options = listOf()))
        val updatedProduct = createInBatches(
            product = product,
            variationMap = variationMap,
            newOptionVariations = colors(EXISTING_OPTION_COUNT until EXISTING_OPTION_COUNT + NEW_OPTION_COUNT).map { color ->
                listOf(variation(COLOR, color))
            },
        )

        assertThat(updatedProduct.options).hasSize(EXISTING_OPTION_COUNT + NEW_OPTION_COUNT)
        assertThat(updatedProduct.variationMap!!.entries.single().values)
            .containsExactlyElementsOf(colors(0 until EXISTING_OPTION_COUNT + NEW_OPTION_COUNT))
    }

    @Test
    fun `renaming a value succeeds when the renamed option is updated before an option reusing the old value is created`() {
        val product = productWithColorOptions(listOf("Blue", "Red"))
        val blueOption = product.options.single { it.colorValue() == "Blue" }
        val variationMap = variationMap(COLOR to listOf("Navy", "Red", "Blue"))

        productManager.updateProduct(
            productUpdate(
                product = product,
                variationMap = variationMap,
                options = listOf(variationsUpdate(blueOption, listOf(variation(COLOR, "Navy")))),
            ),
        )
        val updatedProduct = createInBatches(
            product = product,
            variationMap = variationMap,
            newOptionVariations = listOf(listOf(variation(COLOR, "Blue"))),
        )

        assertThat(updatedProduct.options.map { it.colorValue() }).containsExactlyInAnyOrder("Navy", "Red", "Blue")
    }

    @Test
    fun `creating an option with a value an existing option still holds is rejected as a duplicate`() {
        val product = productWithColorOptions(listOf("Blue", "Red"))

        assertThatThrownBy {
            productManager.updateProduct(
                productUpdate(
                    product = product,
                    variationMap = variationMap(COLOR to listOf("Navy", "Red", "Blue")),
                    options = listOf(optionCreate(listOf(variation(COLOR, "Blue")))),
                ),
            )
        }.isServiceException(DUPLICATE_OPTIONS_FOR_A_VARIATION)
    }

    private fun createInBatches(
        product: Product,
        variationMap: ProductVariationMap,
        newOptionVariations: List<List<ProductVariation>>,
    ): Product {
        return newOptionVariations.chunked(MAX_NEW_OPTIONS_PER_REQUEST)
            .map { batch ->
                productManager.updateProduct(
                    productUpdate(product = product, variationMap = variationMap, options = batch.map { optionCreate(it) }),
                )
            }
            .last()
    }

    private fun productWithColorOptions(colors: List<String>): Product {
        return productBuilderProvider.get()
            .addProductOptions(*colors.map { colorOption(listOf(variation(COLOR, it))) }.toTypedArray())
            .build(brand)
    }

    private fun colorOption(variations: List<ProductVariation>): ProductOption {
        return ProductOption(variations = variations)
            .addOrUpdatePrice(buildUsaPrice(wholesalePriceMinor = WHOLESALE_PRICE_MINOR, retailPriceMinor = RETAIL_PRICE_MINOR))
    }

    private fun optionCreate(variations: List<ProductVariation>): BrandProductOptionUpdate {
        return colorOption(variations).toBrandProductOptionUpdate().copy(
            idempotenceToken = "variant_import_${variations.joinToString("_") { it.value_!! }}",
        )
    }

    private fun variationsUpdate(option: ProductOption, variations: List<ProductVariation>): BrandProductOptionUpdate {
        return BrandProductOptionUpdate(
            token = option.token,
            variations = variations,
            updateMask = FieldMaskBuilder<BrandProductOptionUpdate>()
                .add(BrandProductOptionUpdate::variations)
                .build(),
        )
    }

    private fun productUpdate(
        product: Product,
        variationMap: ProductVariationMap,
        options: List<BrandProductOptionUpdate>,
    ): BrandProductUpdate {
        return product.toBrandProductUpdate().copy(
            options = options,
            variationMap = variationMap,
            updateMask = FieldMaskBuilder<BrandProductUpdate>()
                .add(BrandProductUpdate::variationMap)
                .add(BrandProductUpdate::options)
                .build(),
        )
    }

    private fun variationMap(vararg entries: Pair<String, List<String>>): ProductVariationMap {
        return ProductVariationMap(
            entries = entries.map { (name, values) ->
                ProductVariationMap.Entry(
                    name = name,
                    entryValues = values.map { ProductVariationMap.Entry.Value(value_ = it) },
                )
            },
        )
    }

    private fun variation(name: String, value: String): ProductVariation = ProductVariation(name = name, value_ = value)

    private fun colors(indices: IntRange): List<String> = indices.map { "Color $it" }
}

private fun ProductOption.colorValue(): String = variations.single { it.name == COLOR }.value_!!
