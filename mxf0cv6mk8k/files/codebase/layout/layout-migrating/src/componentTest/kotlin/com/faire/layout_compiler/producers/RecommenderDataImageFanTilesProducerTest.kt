package com.faire.layout_compiler.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout_compiler.ComponentRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithImageFanTiles
import com.faire.layout_compiler.layout_enrichment.ImageFanTileLayoutElementDataPopulator
import com.faire.proto.data.LayoutElementImageFanTile
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class RecommenderDataImageFanTilesProducerTest {

    private val imageFanTileLayoutElementDataPopulator: ImageFanTileLayoutElementDataPopulator = mockk()
    private val context = UnimplementedLayoutCompilerContext()

    private val producer = RecommenderDataImageFanTilesProducer(
        imageFanTileLayoutElementDataPopulator = imageFanTileLayoutElementDataPopulator,
    )

    @Test
    fun `produces empty map for non-image fan tile recommenders`() {
        val nonImageFanTileRecommender = object : RecommenderData {
            override val identifier: String = "non_image_fan_recommender"
            override val recommenderClassName: String = "NonImageFanClass"
            override val onClickEventName: String? = null
            override val type: ComponentType = ComponentType.BUTTON
        }

        val result = producer.produces(
            adjustedRecommenderData = listOf(nonImageFanTileRecommender),
            context = context,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `produces empty map when recommender should not populate tiles`() {
        val recommenderData = TestRecommenderDataWithImageFanTiles(
            recoveryKeys = listOf("key1", "key2"),
        )

        // Mock recommender that returns populateTokenBasedLayoutData = false
        val mockRecommender = mockk<ComponentRecommender<*, *>> {
            every { populateTokenBasedLayoutData() } returns false
        }

        val context = mockk<LayoutCompilerContext> {
            every { recommenderByClassName } returns mapOf("TestImageFanRecommender" to mockRecommender)
        }

        val result = producer.produces(
            adjustedRecommenderData = listOf(recommenderData),
            context = context,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `produces empty map when recommender has no recovery keys`() {
        val recommenderData = TestRecommenderDataWithImageFanTiles(
            recoveryKeys = listOf(), // No recovery keys
        )

        val result = producer.produces(
            adjustedRecommenderData = listOf(recommenderData),
            context = context,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `produces image fan tiles for valid recommender data`() {
        val recoveryKey1 = "image_fan_key_1"
        val recoveryKey2 = "image_fan_key_2"
        val recoveryKeys = listOf(recoveryKey1, recoveryKey2)

        val recommenderData = TestRecommenderDataWithImageFanTiles(
            identifier = "test_image_fan_carousel",
            recommenderClassName = "TestImageFanRecommender",
            recoveryKeys = recoveryKeys,
            categoryPageIdentifier = "test_category",
        )

        val mockImageFanTile1 = mockk<LayoutElementImageFanTile>()
        val mockImageFanTile2 = mockk<LayoutElementImageFanTile>()

        val expectedTileMap = mapOf(
            recoveryKey1 to mockImageFanTile1,
            recoveryKey2 to mockImageFanTile2,
        )

        every {
            imageFanTileLayoutElementDataPopulator.toLayoutElementImageFanTileMap(context, recommenderData)
        } returns expectedTileMap

        val result = producer.produces(
            adjustedRecommenderData = listOf(recommenderData),
            context = context,
        )

        assertThat(result).hasSize(2)
        assertThat(result).containsKeys(recoveryKey1, recoveryKey2)
        assertThat(result[recoveryKey1]).isEqualTo(mockImageFanTile1)
        assertThat(result[recoveryKey2]).isEqualTo(mockImageFanTile2)
    }

    @Test
    fun `produces image fan tiles for multiple recommenders and merges results`() {
        val recoveryKeys1 = listOf("key1", "key2")
        val recoveryKeys2 = listOf("key3", "key4")

        val recommenderData1 = TestRecommenderDataWithImageFanTiles(
            identifier = "test_image_fan_1",
            recommenderClassName = "TestImageFanRecommender",
            recoveryKeys = recoveryKeys1,
        )

        val recommenderData2 = TestRecommenderDataWithImageFanTiles(
            identifier = "test_image_fan_2",
            recommenderClassName = "TestImageFanRecommender",
            recoveryKeys = recoveryKeys2,
        )

        val mockTile1 = mockk<LayoutElementImageFanTile>()
        val mockTile2 = mockk<LayoutElementImageFanTile>()
        val mockTile3 = mockk<LayoutElementImageFanTile>()
        val mockTile4 = mockk<LayoutElementImageFanTile>()

        every {
            imageFanTileLayoutElementDataPopulator.toLayoutElementImageFanTileMap(context, recommenderData1)
        } returns mapOf("key1" to mockTile1, "key2" to mockTile2)

        every {
            imageFanTileLayoutElementDataPopulator.toLayoutElementImageFanTileMap(context, recommenderData2)
        } returns mapOf("key3" to mockTile3, "key4" to mockTile4)

        val result = producer.produces(
            adjustedRecommenderData = listOf(recommenderData1, recommenderData2),
            context = context,
        )

        assertThat(result).hasSize(4)
        assertThat(result).containsKeys("key1", "key2", "key3", "key4")
    }

    private data class TestRecommenderDataWithImageFanTiles(
        override var recoveryKeys: List<String>,
        override val identifier: String = "test_image_fan_recommender",
        override val recommenderClassName: String? = "TestImageFanRecommender",
        override val onClickEventName: String? = null,
        override val type: ComponentType? = ComponentType.BUTTON,
        override val categoryPageIdentifier: String? = null,
    ) : RecommenderDataWithImageFanTiles
}
