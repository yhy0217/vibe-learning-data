package com.faire.catalogs.bulk_products

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.bulk_products.bulk_add_products_match.service.BulkAddCollectionProductConverter
import com.faire.catalogs.persistence.entities.DbCatalogProduct.Companion.getProductsByTokens
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.Product.State.NOT_FOR_SALE
import com.faire.proto.data.ProductVariation
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CORE_COLLECTIONS)
internal class BulkAddCollectionProductConverterTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var wireCache: WireCache

    @Inject
    private lateinit var bulkAddCollectionProductConverter: BulkAddCollectionProductConverter

    @Test
    fun `counts only for-sale options and shows the SKU of a single for-sale option`() {
        val brand = brandBuilderProvider.get().build()
        val candle = productBuilderProvider.get()
            .addProductOption(listOf(ProductVariation("Size", "Small")), "LAV-S") {
                lifecycleState(PUBLISHED)
                state(FOR_SALE)
            }
            .addProductOption(listOf(ProductVariation("Size", "Medium")), "LAV-M") {
                lifecycleState(UNPUBLISHED)
                state(NOT_FOR_SALE)
            }
            .addProductOption(listOf(ProductVariation("Size", "Large")), "LAV-L") {
                lifecycleState(PUBLISHED)
                state(FOR_SALE)
            }
            .build(brand)
        val mug = productBuilderProvider.get()
            .addProductOption(listOf(ProductVariation("Color", "Blue")), "MUG-BLUE") {
                lifecycleState(UNPUBLISHED)
                state(NOT_FOR_SALE)
            }
            .addProductOption(listOf(ProductVariation("Color", "Red")), "MUG-RED") {
                lifecycleState(PUBLISHED)
                state(FOR_SALE)
            }
            .build(brand)
        val productTokens = listOf(candle.token!!.toToken<PRODUCT>(), mug.token!!.toToken<PRODUCT>())
        val products = wireCache.getProductsByTokens(productTokens)

        val collectionProducts = bulkAddCollectionProductConverter.convert(
            brandToken = brand.token,
            products = productTokens.map { products.getValue(it) },
        )

        assertThat(collectionProducts.map { Triple(it.productToken, it.numberOfOptions, it.brandCode) })
            .containsExactly(Triple(candle.token, 2L, null), Triple(mug.token, 1L, "MUG-RED"))
    }
}
