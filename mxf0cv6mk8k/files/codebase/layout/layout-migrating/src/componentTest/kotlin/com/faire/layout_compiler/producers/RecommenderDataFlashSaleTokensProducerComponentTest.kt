package com.faire.layout_compiler.producers

import com.faire.common.Token
import com.faire.common.TokenType.FLASH_SALE
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithFlashSaleTiles
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class RecommenderDataFlashSaleTokensProducerComponentTest {

    private val producer = RecommenderDataFlashSaleTokensProducer()
    private val context = UnimplementedLayoutCompilerContext()

    @Test
    fun `returns empty list when there are no flash sale tiles`() {
        val updatedRecommenderData: List<RecommenderData> = listOf(
            SimpleRecommenderData(
                identifier = "id",
                onClickEventName = "event",
                recommenderClassName = "testClass",
            ),
        )

        val result = producer.produces(
            updatedRecommenderData = updatedRecommenderData,
            context = context,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `extracts flash sale tokens from recommender data with flash sale tiles`() {
        val flashSaleToken1 = "fs_sale1".toToken<FLASH_SALE>()
        val flashSaleToken2 = "fs_sale2".toToken<FLASH_SALE>()

        val updatedRecommenderData: List<RecommenderData> = listOf(
            FakeRecommenderDataWithFlashSaleTiles(
                recoveryKeys = listOf(
                    flashSaleToken1,
                    flashSaleToken2,
                ),
            ),
        )

        val result = producer.produces(
            updatedRecommenderData = updatedRecommenderData,
            context = context,
        )

        assertThat(result).containsExactly(
            flashSaleToken1,
            flashSaleToken2,
        )
    }

    @Test
    fun `includes multiple flash sale tokens from multiple recommenders`() {
        val flashSaleToken1 = "fs_sale1".toToken<FLASH_SALE>()
        val flashSaleToken2 = "fs_sale2".toToken<FLASH_SALE>()
        val flashSaleToken3 = "fs_sale3".toToken<FLASH_SALE>()

        val rec1 = FakeRecommenderDataWithFlashSaleTiles(
            recoveryKeys = listOf(
                flashSaleToken1,
                flashSaleToken2,
            ),
        )
        val rec2 = FakeRecommenderDataWithFlashSaleTiles(
            recoveryKeys = listOf(
                flashSaleToken3,
            ),
        )

        val updatedRecommenderData: List<RecommenderData> = listOf(rec1, rec2)

        val result = producer.produces(
            updatedRecommenderData = updatedRecommenderData,
            context = context,
        )

        assertThat(result).containsExactly(
            flashSaleToken1,
            flashSaleToken2,
            flashSaleToken3,
        )
    }

    @Test
    fun `filters out non-flash-sale recommender data`() {
        val flashSaleToken = "fs_sale1".toToken<FLASH_SALE>()

        val flashSaleRec = FakeRecommenderDataWithFlashSaleTiles(
            recoveryKeys = listOf(flashSaleToken),
        )
        val otherRecommenderData = SimpleRecommenderData(
            identifier = "other_id",
            onClickEventName = "other_event",
            recommenderClassName = "otherClass",
        )

        val updatedRecommenderData: List<RecommenderData> = listOf(flashSaleRec, otherRecommenderData)

        val result = producer.produces(
            updatedRecommenderData = updatedRecommenderData,
            context = context,
        )

        assertThat(result).containsExactly(flashSaleToken)
    }

    private data class SimpleRecommenderData(
        override val identifier: String,
        override val onClickEventName: String?,
        override val recommenderClassName: String?,
        override val type: ComponentType? = ComponentType.SMALL_FLASH_SALE_CAROUSEL,
    ) : RecommenderData

    private class FakeRecommenderDataWithFlashSaleTiles(
        override var recoveryKeys: List<Token<FLASH_SALE>>,
        override val onClickEventName: String? = null,
        override val identifier: String = "fake_flash_sale_recommender",
        override val recommenderClassName: String = "FakeFlashSaleClass",
        override val type: ComponentType? = ComponentType.SMALL_FLASH_SALE_CAROUSEL,
    ) : RecommenderDataWithFlashSaleTiles
}
