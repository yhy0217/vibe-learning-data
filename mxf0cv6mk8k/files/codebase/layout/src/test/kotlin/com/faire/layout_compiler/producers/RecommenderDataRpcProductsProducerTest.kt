package com.faire.layout_compiler.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout_compiler.LayoutElementRecommenderData
import com.faire.layout_compiler.LayoutElementRecommenderDataWithProductTiles
import com.faire.layout_compiler.RecommenderData
import com.faire.proto.data.LayoutElement
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import com.faire.proto.data.RpcProduct as RpcProductProto

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class RecommenderDataRpcProductsProducerTest {

    private val producer = RecommenderDataRpcProductsProducer()
    private val context = UnimplementedLayoutCompilerContext()

    @Test
    fun `returns empty list when no recommender data with rpc products`() {
        val recommenderData = listOf<RecommenderData>(
            LayoutElementRecommenderData(
                layoutElement = LayoutElement(type = LayoutElement.Type.SMALL_MAKER_TILE_CAROUSEL),
                layoutElementIdentifier = "test_identifier",
                layoutElementRecommenderClassName = "test_class_name",
            ),
        )

        val result = producer.produces(recommenderData, context)

        assertThat(result).isEmpty()
    }

    @Test
    fun `extracts and converts rpc products from recommender data`() {
        val rpcProductProto1 = RpcProductProto(
            token = "p_product1",
            productCandidateId = "impression_1",
            isPromoted = true,
        )
        val rpcProductProto2 = RpcProductProto(
            token = "p_product2",
            productCandidateId = "impression_2",
            isPromoted = false,
        )

        val recommenderData = listOf<RecommenderData>(
            LayoutElementRecommenderDataWithProductTiles(
                layoutElement = LayoutElement(
                    type = LayoutElement.Type.PRODUCT_TILE_CAROUSEL,
                    rpcProducts = listOf(
                        rpcProductProto1,
                        rpcProductProto2,
                    ),
                ),
                layoutElementIdentifier = "test_identifier",
                layoutElementRecommenderClassName = "test_class_name",
            ),
        )

        val result = producer.produces(recommenderData, context)

        assertThat(result).hasSize(2)
        assertThat(result[0].token.toString()).isEqualTo("p_product1")
        assertThat(result[0].impressionId).isEqualTo("impression_1")
        assertThat(result[0].isPromoted).isTrue()
        assertThat(result[1].token.toString()).isEqualTo("p_product2")
        assertThat(result[1].impressionId).isEqualTo("impression_2")
        assertThat(result[1].isPromoted).isFalse()
    }

    @Test
    fun `flattens rpc products from multiple recommender data entries`() {
        val rpcProductProto1 = RpcProductProto(
            token = "p_product1",
            productCandidateId = "impression_1",
        )
        val rpcProductProto2 = RpcProductProto(
            token = "p_product2",
            productCandidateId = "impression_2",
        )
        val rpcProductProto3 = RpcProductProto(
            token = "p_product3",
            productCandidateId = "impression_3",
        )

        val recommenderData = listOf<RecommenderData>(
            LayoutElementRecommenderDataWithProductTiles(
                layoutElement = LayoutElement(
                    type = LayoutElement.Type.PRODUCT_TILE_CAROUSEL,
                    rpcProducts = listOf(rpcProductProto1),
                ),
                layoutElementIdentifier = "identifier_1",
                layoutElementRecommenderClassName = "class_name_1",
            ),
            LayoutElementRecommenderData(
                layoutElement = LayoutElement(type = LayoutElement.Type.SMALL_MAKER_TILE_CAROUSEL),
                layoutElementIdentifier = "identifier_2",
                layoutElementRecommenderClassName = "class_name_2",
            ),
            LayoutElementRecommenderDataWithProductTiles(
                layoutElement = LayoutElement(
                    type = LayoutElement.Type.PRODUCT_TILE_GRID,
                    rpcProducts = listOf(
                        rpcProductProto2,
                        rpcProductProto3,
                    ),
                ),
                layoutElementIdentifier = "identifier_3",
                layoutElementRecommenderClassName = "class_name_3",
            ),
        )

        val result = producer.produces(recommenderData, context)

        assertThat(result).hasSize(3)
        assertThat(result.map { it.token.toString() }).containsExactly(
            "p_product1",
            "p_product2",
            "p_product3",
        )
    }
}
