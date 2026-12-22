package com.faire.layout_compiler

import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ProductForEnrichment
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.RpcProduct
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class LayoutElementRecommenderDataTest {

    @Test
    fun `toLayoutElementRecommenderData reuses rpcProducts with productCandidateIds when present`() {
        val rpcProducts = listOf(
            RpcProduct(token = "p_product1", productCandidateId = "candidate_p_product1"),
            RpcProduct(token = "p_product2", productCandidateId = "candidate_p_product2"),
        )

        val recommenderData = LayoutElement(
            type = LayoutElement.Type.PRODUCT_TILE_GRID,
            tokens = rpcProducts.map { it.token!! },
            rpcProducts = rpcProducts,
        ).toLayoutElementRecommenderData()

        val productTileData = recommenderData as LayoutElementRecommenderDataWithProductTiles
        assertThat(productTileData.recoveryKeys).containsExactlyElementsOf(rpcProducts.map { ProductForEnrichment.fromProto(it) })
    }

    @Test
    fun `toLayoutElementRecommenderData rebuilds token-only products without productCandidateIds`() {
        val recommenderData = LayoutElement(
            type = LayoutElement.Type.PRODUCT_TILE_GRID,
            tokens = listOf("p_product1", "p_product2"),
        ).toLayoutElementRecommenderData()

        val productTileData = recommenderData as LayoutElementRecommenderDataWithProductTiles
        assertThat(productTileData.recoveryKeys).containsExactly(
            ProductForEnrichment(token = "p_product1".toToken()),
            ProductForEnrichment(token = "p_product2".toToken()),
        )
    }
}
