package com.faire.layout_compiler

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FLASH_SALE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER_BRAND_INSIGHT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ProductForEnrichment
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.proto.data.CategoryTile
import com.faire.proto.data.FlashSaleTile
import com.faire.proto.data.InsightTile
import com.faire.proto.data.LayoutElementImageFanTile
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class RecommenderDataWithProductTilesTest {
    private val context = UnimplementedLayoutCompilerContext()

    private val data = ProductTilesData(
        recoveryKeys = listOf(
            ProductForEnrichment(token = "p_one".toToken(), impressionId = "c1"),
            ProductForEnrichment(token = "p_two".toToken(), impressionId = "c2"),
        ),
    )

    @Test
    fun `effective products are the recovery keys`() {
        assertThat(data.effectiveProducts(context)).isEqualTo(data.recoveryKeys)
    }

    @Test
    fun `effective products follow the modified recovery keys`() {
        context.setModifiedRecoveryKeys(data, listOf(data.recoveryKeys[1]))

        assertThat(data.effectiveProducts(context).map { it.token.id }).containsExactly("p_two")
    }

    @Test
    fun `retain products keeps only the given tokens`() {
        data.retainProducts(context, setOf("p_two".toToken<PRODUCT>()))

        assertThat(data.effectiveProducts(context).map { it.token.id }).containsExactly("p_two")
    }

    @Test
    fun `recovered tiles follow product order and skip unrecovered products`() {
        val batch = FakeBatch(tilesByImpressionId = mapOf("c2" to tile("p_two"), "c1" to tile("p_one")))

        val tiles = data.recoverOrderedProductTiles(context, batch)

        assertThat(tiles.map { it.productTile.product?.token }).containsExactly("p_one", "p_two")
    }

    @Test
    fun `recovered tiles are empty when nothing is recoverable`() {
        val batch = FakeBatch(tilesByImpressionId = mapOf())

        assertThat(data.recoverOrderedProductTiles(context, batch)).isEmpty()
    }

    private fun tile(token: String): EnrichedProductTile = EnrichedProductTile(
        productTile = ProductTileData(product = ProductTileData.Product(token = token)),
        brand = null,
        quickAddProductTile = null,
    )

    private class FakeBatch(private val tilesByImpressionId: Map<String, EnrichedProductTile>) : BatchContext {
        override fun isEmpty(): Boolean = false

        override fun recoverProductTiles(products: List<ProductForEnrichment>): Map<ProductForEnrichment, EnrichedProductTile> =
            products.mapNotNull { product -> tilesByImpressionId[product.impressionId]?.let { product to it } }.toMap()

        override fun recoverBrandTiles(keys: List<Token<BRAND>>): Map<Token<BRAND>, EnrichedBrandTile> = mapOf()

        override fun recoverFlashSaleTiles(keys: List<Token<FLASH_SALE>>): Map<Token<FLASH_SALE>, FlashSaleTile> =
            mapOf()

        override fun recoverInsightTiles(
            keys: List<Token<RETAILER_BRAND_INSIGHT>>,
        ): Map<Token<RETAILER_BRAND_INSIGHT>, InsightTile> = mapOf()

        override fun recoverCategoryTiles(keys: List<String>): Map<String, CategoryTile> = mapOf()

        override fun recoverImageFanTiles(keys: List<String>): Map<String, LayoutElementImageFanTile> = mapOf()
    }

    private data class ProductTilesData(
        override val recoveryKeys: List<ProductForEnrichment>,
        override val recommenderClassName: String? = "ProductTiles",
    ) : RecommenderDataWithProductTiles {
        override val identifier: String? = null
        override val onClickEventName: String? = null
        override val type: ComponentType? = ComponentType.PRODUCT_TILE_CAROUSEL
        override val showVerticalImagery: Boolean? = null
    }
}
