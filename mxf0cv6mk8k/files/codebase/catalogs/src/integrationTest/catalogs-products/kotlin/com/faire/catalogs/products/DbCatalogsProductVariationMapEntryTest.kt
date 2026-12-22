package com.faire.catalogs.products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntry
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.getByToken
import com.faire.persistence.load
import com.faire.product.EntryName
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationType
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class DbCatalogsProductVariationMapEntryTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    private lateinit var product: Product

    @BeforeEach
    fun setUp() {
        val brand = brandBuilderProvider.get().build()
        product = productBuilderProvider.get()
            .addProductOption(listOf(ProductVariation("Color", "Red", ProductVariationType.COLOR)), "Red")
            .build(brand)
    }

    @Test
    fun `when a product variation map entry's name is empty, it is loaded from db with an UNKNOWN name`() {
        val variationMapEntryId = updateVariationMapEntryNameToEmptyString()

        transactor.callPrimaryReadOnly { session ->
            assertThat(session.load(variationMapEntryId).name).isEqualTo(EntryName("UNKNOWN"))
        }
    }

    private fun updateVariationMapEntryNameToEmptyString(): Id<DbCatalogProductVariationMapEntry> {
        return transactor.callPrimary { session ->
            val dbProduct = session.getByToken<DbCatalogProduct, _>(product.token!!.toToken())!!
            val variationMapEntry = dbProduct.variationMap.entries.single()

            session.doWork { conn ->
                conn.prepareStatement("UPDATE product_variation_map_entries SET name = '  ' WHERE id = ?")
                    .use { statement ->
                        statement.setLong(1, variationMapEntry.id.longValue())
                        statement.executeUpdate()
                    }
            }

            variationMapEntry.id
        }
    }
}
