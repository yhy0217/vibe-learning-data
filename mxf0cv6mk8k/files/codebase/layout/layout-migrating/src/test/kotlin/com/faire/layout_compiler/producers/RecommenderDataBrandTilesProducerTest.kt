package com.faire.layout_compiler.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionsRecorder
import com.faire.layout.BrandForEnrichment
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithBrandTiles
import com.faire.layout_compiler.WithTileRecoveryKeys
import com.faire.proto.data.BrandTile
import com.faire.proto.data.Image
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicInteger

@TagProductArea(ProductArea.BRAND_TILE)
internal class RecommenderDataBrandTilesProducerTest {

    private val impressionsRecorder = mockk<ImpressionsRecorder>()
    private val context = mockk<LayoutCompilerContext>(relaxed = true)

    private val producer = RecommenderDataBrandTilesProducer(
        impressionsRecorder = impressionsRecorder,
    )

    init {
        every { context.getEffectiveRecoveryKeys(any<WithTileRecoveryKeys<*>>()) } answers {
            firstArg<WithTileRecoveryKeys<*>>().recoveryKeys
        }
        val counter = AtomicInteger(0)
        every { impressionsRecorder.generateImpressionId(forAdImpression = false) } answers {
            "impression_${counter.getAndIncrement()}"
        }
    }

    @Test
    fun `non-brand-tile recommender produces key with empty map`() {
        val recommenderData = SimpleRecommenderData(
            identifier = "non_brand",
            recommenderClassName = "TestRecommender",
            onClickEventName = null,
            type = null,
        )

        val result = producer.produce(
            adjustedRecommenderData = listOf(recommenderData),
            brandTiles = mapOf(),
            context = context,
        )

        assertThat(result).containsKey(recommenderData)
        assertThat(result[recommenderData]).isEmpty()
    }

    @Test
    fun `single recommender with one brand token produces tile with non-null impression ID`() {
        val brandToken = "b_brand1".toToken<BRAND>()
        val brandTile = BrandTile(token = brandToken.id)

        val recommenderData = TestRecommenderDataWithBrandTiles(
            identifier = "brand_carousel",
            recommenderClassName = "BrandCarouselRecommender",
            onClickEventName = null,
            type = null,
            recoveryKeys = listOf(BrandForEnrichment(token = brandToken)),
        )

        val result = producer.produce(
            adjustedRecommenderData = listOf(recommenderData),
            brandTiles = mapOf(brandToken to brandTile),
            context = context,
        )

        assertThat(result).containsKey(recommenderData)
        val subMap = result.getValue(recommenderData)
        assertThat(subMap).containsKey(brandToken)
        assertThat(subMap.getValue(brandToken).impressionId).isNotNull()
    }

    @Test
    fun `a brand that carries an impression id keeps it instead of a generated one`() {
        val brandToken = "b_search_brand".toToken<BRAND>()
        val recommenderData = TestRecommenderDataWithBrandTiles(
            identifier = "brand_grid",
            recommenderClassName = "BrandGridRecommender",
            onClickEventName = null,
            type = null,
            recoveryKeys = listOf(BrandForEnrichment(token = brandToken, impressionId = "search_impression")),
        )

        val result = producer.produce(
            adjustedRecommenderData = listOf(recommenderData),
            brandTiles = mapOf(brandToken to BrandTile(token = brandToken.id)),
            context = context,
        )

        assertThat(result.getValue(recommenderData).getValue(brandToken).impressionId).isEqualTo("search_impression")
    }

    @Test
    fun `two recommenders with same brand token get distinct impression IDs`() {
        val brandToken = "b_shared_brand".toToken<BRAND>()
        val brandTile = BrandTile(token = brandToken.id)

        val recommenderData1 = TestRecommenderDataWithBrandTiles(
            identifier = "carousel_1",
            recommenderClassName = "BrandCarouselRecommender1",
            onClickEventName = null,
            type = null,
            recoveryKeys = listOf(BrandForEnrichment(token = brandToken)),
        )
        val recommenderData2 = TestRecommenderDataWithBrandTiles(
            identifier = "carousel_2",
            recommenderClassName = "BrandCarouselRecommender2",
            onClickEventName = null,
            type = null,
            recoveryKeys = listOf(BrandForEnrichment(token = brandToken)),
        )

        val result = producer.produce(
            adjustedRecommenderData = listOf(recommenderData1, recommenderData2),
            brandTiles = mapOf(brandToken to brandTile),
            context = context,
        )

        val impressionId1 = result.getValue(recommenderData1).getValue(brandToken).impressionId
        val impressionId2 = result.getValue(recommenderData2).getValue(brandToken).impressionId
        assertThat(impressionId1).isNotNull()
        assertThat(impressionId2).isNotNull()
        assertThat(impressionId1).isNotEqualTo(impressionId2)
    }

    @Test
    fun `product images supplied by the recommender data are set on its brand tiles`() {
        val brandWithImages = "b_with_images".toToken<BRAND>()
        val brandWithoutImages = "b_without_images".toToken<BRAND>()
        val suppliedImage = Image(url = "https://example.com/supplied.jpg")
        val enrichedImage = Image(url = "https://example.com/enriched.jpg")

        val recommenderData = TestRecommenderDataWithBrandTiles(
            identifier = "brand_grid",
            recommenderClassName = "BrandGridRecommender",
            onClickEventName = null,
            type = null,
            recoveryKeys = listOf(BrandForEnrichment(token = brandWithImages), BrandForEnrichment(token = brandWithoutImages)),
            productImagesByBrandToken = mapOf(brandWithImages to listOf(suppliedImage)),
        )

        val result = producer.produce(
            adjustedRecommenderData = listOf(recommenderData),
            brandTiles = mapOf(
                brandWithImages to BrandTile(token = brandWithImages.id, productImages = listOf(enrichedImage)),
                brandWithoutImages to BrandTile(token = brandWithoutImages.id, productImages = listOf(enrichedImage)),
            ),
            context = context,
        )

        val tiles = result.getValue(recommenderData)
        assertThat(tiles.getValue(brandWithImages).productImages).containsExactly(suppliedImage)
        assertThat(tiles.getValue(brandWithoutImages).productImages).containsExactly(enrichedImage)
    }

    @Test
    fun `brand token in recovery keys but absent from brandTiles is skipped`() {
        val presentToken = "b_present".toToken<BRAND>()
        val absentToken = "b_absent".toToken<BRAND>()
        val brandTile = BrandTile(token = presentToken.id)

        val recommenderData = TestRecommenderDataWithBrandTiles(
            identifier = "carousel",
            recommenderClassName = "BrandCarouselRecommender",
            onClickEventName = null,
            type = null,
            recoveryKeys = listOf(BrandForEnrichment(token = absentToken)),
        )

        val result = producer.produce(
            adjustedRecommenderData = listOf(recommenderData),
            brandTiles = mapOf(presentToken to brandTile),
            context = context,
        )

        assertThat(result).containsKey(recommenderData)
        assertThat(result[recommenderData]).isEmpty()
    }
}

private data class TestRecommenderDataWithBrandTiles(
    override val identifier: String?,
    override val recommenderClassName: String?,
    override val onClickEventName: String?,
    override val type: ComponentType?,
    override val recoveryKeys: List<BrandForEnrichment>,
    override val productImagesByBrandToken: Map<Token<BRAND>, List<Image>> = mapOf(),
) : RecommenderDataWithBrandTiles

private data class SimpleRecommenderData(
    override val identifier: String?,
    override val recommenderClassName: String?,
    override val onClickEventName: String?,
    override val type: ComponentType?,
) : RecommenderData
