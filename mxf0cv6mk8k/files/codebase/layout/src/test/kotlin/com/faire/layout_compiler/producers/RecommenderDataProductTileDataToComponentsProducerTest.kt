package com.faire.layout_compiler.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.product_tiles.ProductTileDataWithBrands
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.QuickAddProductTile
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class RecommenderDataProductTileDataToComponentsProducerTest {
    private val converter = mockk<RecommenderComponentsConverter>()
    private val producer = RecommenderDataProductTileDataToComponentsProducer(converter)

    @Test
    fun `builds a tile batch per recommender from product tile data and brands`() {
        val withTiles = recommenderData("with_tiles")
        val withoutTiles = recommenderData("without_tiles")
        val brand = LeanProductTile.Brand(token = "b_1", name = "Brand")
        val quickAddProductTile = QuickAddProductTile()
        val tile = ProductTileData(
            product = ProductTileData.Product(token = "p_1", brandToken = "b_1", impressionId = "impression_1"),
        )
        val expectedComponents = RecommenderComponents(
            orderedComponents = listOf(),
            componentsByRecommenderClass = mapOf(),
            productImpressionBadgesByImpressionId = mapOf(),
        )
        var capturedBatches: List<Pair<RecommenderData, TileBatch>> = listOf()
        every { converter.convert(any<LayoutCompilerContext>(), any()) } answers {
            capturedBatches = secondArg()
            expectedComponents
        }

        val result = producer.produces(
            context = mockk(),
            adjustedRecommenderData = listOf(withTiles, withoutTiles),
            productTileDataByImpressionIdByRecommenderData = mapOf(withTiles to mapOf("impression_1" to tile)),
            recommenderDataProductTileDataWithBrands = ProductTileDataWithBrands(
                products = mapOf(),
                brands = mapOf("b_1" to brand),
            ),
            recommenderDataQuickAddProductTilesByToken = mapOf("p_1" to quickAddProductTile),
            recommenderDataBrandTilesByRecommender = mapOf(),
            recommenderDataLayoutBrandsByToken = mapOf(),
            recommenderDataBrandReviewSummaries = mapOf(),
            recommenderDataFlashSaleTilesByToken = mapOf(),
            recommenderDataInsightTilesByToken = mapOf(),
            recommenderDataCategoryTilesMap = mapOf(),
            recommenderDataImageFanTilesMap = mapOf(),
        )

        assertThat(result).isSameAs(expectedComponents)
        assertThat(capturedBatches.map { (data, _) -> data }).containsExactly(withTiles, withoutTiles)
        val (_, withTilesBatch) = capturedBatches[0]
        val (_, withoutTilesBatch) = capturedBatches[1]
        assertThat(withTilesBatch.enrichedProductTilesByImpressionId).containsOnly(
            entry(
                "impression_1",
                EnrichedProductTile(productTile = tile, brand = brand, quickAddProductTile = quickAddProductTile),
            ),
        )
        assertThat(withoutTilesBatch.enrichedProductTilesByImpressionId).isEmpty()
    }

    private fun recommenderData(identifier: String): RecommenderData {
        return object : RecommenderData {
            override val identifier: String = identifier
            override val recommenderClassName: String? = "RecommenderClass_$identifier"
            override val onClickEventName: String? = null
            override val type: ComponentType? = ComponentType.BUTTON
        }
    }
}
