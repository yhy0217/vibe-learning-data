package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.service.ProductManager
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.fieldmask.FieldMaskBuilder
import com.faire.core.protos.toBrandProductOptionUpdate
import com.faire.core.protos.toBrandProductUpdate
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.addOrUpdatePrice
import com.faire.product.buildUsaPrice
import com.faire.product.getOption
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.ProductVariationType
import com.faire.proto.product.BrandProductUpdate
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class ProductVariationMapValueAdditionTest {
    @MiskTestModule
    private val module = ProductManagerTestModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var productManager: ProductManager

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
    }

    @Test
    fun `adding variation values keeps the existing entry, its values and their translations`() {
        val product = productWithLetterOptions("A", "B")
        val before = persistedLetterEntry(product.token!!)

        val updatedProduct = productManager.updateProduct(productUpdateAddingLetter(product, letter = "C"))

        val after = persistedLetterEntry(product.token!!)
        assertThat(after.entryId).isEqualTo(before.entryId)
        assertThat(after.values.getValue("A")).isEqualTo(before.values.getValue("A"))
        assertThat(after.values.getValue("B")).isEqualTo(before.values.getValue("B"))
        assertThat(after.values.getValue("C").localizedDataIds).isNotEmpty()
        assertThat(updatedProduct.variationMap!!.entries.single().values).containsExactly("A", "B", "C")
    }

    @Test
    fun `a variation value added between existing values takes its position in the entry`() {
        val product = productWithLetterOptions("A", "C")
        val before = persistedLetterEntry(product.token!!)

        val updatedProduct = productManager.updateProduct(productUpdateAddingLetter(product, letter = "B"))

        val after = persistedLetterEntry(product.token!!)
        assertThat(after.entryId).isEqualTo(before.entryId)
        assertThat(after.values.getValue("A").id).isEqualTo(before.values.getValue("A").id)
        assertThat(after.values.getValue("C").id).isEqualTo(before.values.getValue("C").id)
        assertThat(after.values.mapValues { it.value.orderIndex }).containsExactlyInAnyOrderEntriesOf(
            mapOf("A" to 0, "B" to 1, "C" to 2),
        )
        assertThat(updatedProduct.variationMap!!.entries.single().values).containsExactly("A", "B", "C")
        assertThat(updatedProduct.getOption("B").variations.single().value_).isEqualTo("B")
    }

    @Test
    fun `adding a variation value while changing the entry type recreates the entry`() {
        val product = productWithLetterOptions("A", "B")
        val before = persistedLetterEntry(product.token!!)
        val colorLetterMap = LETTER_VARIATION_MAP.copy(
            entries = LETTER_VARIATION_MAP.entries.map { it.copy(type = ProductVariationType.COLOR) },
        )

        val updatedProduct = productManager.updateProduct(
            productUpdateAddingLetter(product, letter = "C").copy(variationMap = colorLetterMap),
        )

        val after = persistedLetterEntry(product.token!!)
        assertThat(after.entryId).isNotEqualTo(before.entryId)
        assertThat(after.values.getValue("A").id).isNotEqualTo(before.values.getValue("A").id)
        assertThat(updatedProduct.variationMap!!.entries.single().type).isEqualTo(ProductVariationType.COLOR)
        assertThat(updatedProduct.variationMap!!.entries.single().values).containsExactly("A", "B", "C")
    }

    private fun productWithLetterOptions(vararg letters: String): Product {
        return productBuilderProvider.get()
            .addProductOptions(*letters.map { letterOption(it) }.toTypedArray())
            .build(brand)
    }

    private fun letterOption(letter: String): ProductOption {
        return ProductOption(variations = listOf(ProductVariation("letter", letter)))
            .addOrUpdatePrice(buildUsaPrice(wholesalePriceMinor = 50_00L, retailPriceMinor = 100_00L))
    }

    private fun productUpdateAddingLetter(product: Product, letter: String): BrandProductUpdate {
        return product.toBrandProductUpdate().copy(
            options = listOf(
                letterOption(letter).toBrandProductOptionUpdate().copy(idempotenceToken = NEW_OPTION_IDEMPOTENCE_TOKEN),
            ),
            variationMap = LETTER_VARIATION_MAP,
            updateMask = FieldMaskBuilder<BrandProductUpdate>()
                .add(BrandProductUpdate::options)
                .add(BrandProductUpdate::variationMap)
                .build(),
        )
    }

    private fun persistedLetterEntry(productToken: String): PersistedVariationMapEntry {
        return transactor.callPrimaryReadOnly { session ->
            val dbEntry = ProductQueries.findByToken(session, productToken.toToken()).variationMap.entries.single()
            PersistedVariationMapEntry(
                entryId = dbEntry.id.id,
                values = dbEntry.valueEntries.associate { dbValue ->
                    dbValue.value to PersistedVariationMapEntryValue(
                        id = dbValue.id.id,
                        orderIndex = dbValue.orderIndex,
                        localizedDataIds = dbValue.localizedData.map { it.id.id },
                    )
                },
            )
        }
    }
}

private data class PersistedVariationMapEntry(
    val entryId: Long,
    val values: Map<String, PersistedVariationMapEntryValue>,
)

private data class PersistedVariationMapEntryValue(
    val id: Long,
    val orderIndex: Int,
    val localizedDataIds: List<Long>,
)

private const val NEW_OPTION_IDEMPOTENCE_TOKEN = "new-option-idempotence-token"
private val LETTER_VARIATION_MAP = ProductVariationMap(
    entries = listOf(
        ProductVariationMap.Entry(
            name = "letter",
            entryValues = listOf("A", "B", "C").map { ProductVariationMap.Entry.Value(value_ = it) },
        ),
    ),
)
