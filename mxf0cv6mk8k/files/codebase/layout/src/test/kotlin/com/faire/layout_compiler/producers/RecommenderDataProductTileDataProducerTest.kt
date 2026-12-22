package com.faire.layout_compiler.producers

import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.FastlyImageUtil
import com.faire.layout.ProductForEnrichment
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.layout_compiler.WithTileRecoveryKeys
import com.faire.layout_compiler.product_tiles.producers.VisibleProductTileData
import com.faire.proto.data.LeanProductTile
import com.faire.scope.LegacyRenderingConfig
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val PRODUCT_TOKEN = "p_test_product"
private const val IMAGE_URL = "https://cdn.faire.com/products/images/i_test"
private const val XP_FASTLY_1X1_TAG =
    "xp_fastly_1x1:{\"preCrop\":\"776,776,x0,y0,safe\",\"canvas\":\"100.0p,100.0p\",\"bgColor\":\"FFFFFF\",\"modelVersion\":\"FOCUS_V3_1_APPAREL\"}"
private const val XP_FASTLY_3X4_TAG =
    "xp_fastly_3x4:{\"preCrop\":\"776,1036,x0,y0,safe\",\"canvas\":\"100.0p,100.0p\",\"bgColor\":\"FFFFFF\",\"modelVersion\":\"FOCUS_V3_1_APPAREL\"}"

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class RecommenderDataProductTileDataProducerTest {
    private val producer = RecommenderDataProductTileDataProducer()

    @Test
    fun `produces empty map for non-product tile recommenders`() {
        val nonProductTileRecommender = object : RecommenderData {
            override val identifier: String = "non_product_recommender"
            override val recommenderClassName: String? = "NonProductClass"
            override val onClickEventName: String? = null
            override val type: ComponentType? = ComponentType.BUTTON
        }

        val result = producer.produce(
            adjustedRecommenderData = listOf(nonProductTileRecommender),
            visibleProductTileData = VisibleProductTileData(mapOf()),
            context = layoutCompilerContext(),
        )

        assertThat(result).containsOnlyKeys(nonProductTileRecommender)
        assertThat(result[nonProductTileRecommender]).isEmpty()
    }

    @Test
    fun `produces product tile data keyed by recommender impression id`() {
        val impressionId = "impression_123"
        val recommender = TestRecommenderDataWithProductTiles(
            recoveryKeys = listOf(product(PRODUCT_TOKEN, impressionId)),
        )

        val result = producer.produce(
            adjustedRecommenderData = listOf(recommender),
            visibleProductTileData = visibleTiles(productTile(PRODUCT_TOKEN, "original_impression")),
            context = layoutCompilerContext(),
        )

        assertThat(result).containsOnlyKeys(recommender)
        assertThat(result.getValue(recommender)).containsOnlyKeys(impressionId)
        assertThat(result.getValue(recommender).getValue(impressionId).product!!.impressionId)
            .isEqualTo(impressionId)
    }

    @Test
    fun `prefers tile matching the recommender impression id over tile matching the token`() {
        val impressionId = "impression_123"
        val recommender = TestRecommenderDataWithProductTiles(
            recoveryKeys = listOf(product(PRODUCT_TOKEN, impressionId)),
        )
        val matchingByImpression = productTile(PRODUCT_TOKEN, impressionId).copy(caseSizeText = "by impression")
        val matchingByToken = productTile(PRODUCT_TOKEN, "other_impression").copy(caseSizeText = "by token")

        val result = producer.produce(
            adjustedRecommenderData = listOf(recommender),
            visibleProductTileData = visibleTiles(matchingByToken, matchingByImpression),
            context = layoutCompilerContext(),
        )

        assertThat(result.getValue(recommender).getValue(impressionId).caseSizeText).isEqualTo("by impression")
    }

    @Test
    fun `skips recommender products without a matching tile or impression id`() {
        val recommender = TestRecommenderDataWithProductTiles(
            recoveryKeys = listOf(
                product("p_unknown", "impression_unknown"),
                product(PRODUCT_TOKEN, impressionId = null),
            ),
        )

        val result = producer.produce(
            adjustedRecommenderData = listOf(recommender),
            visibleProductTileData = visibleTiles(productTile(PRODUCT_TOKEN, "original_impression")),
            context = layoutCompilerContext(),
        )

        assertThat(result.getValue(recommender)).isEmpty()
    }

    @Test
    fun `propagates badge xp settings to the first tile that declares them`() {
        val recommender = TestRecommenderDataWithProductTiles(
            recoveryKeys = listOf(product("p_first", "impression_first"), product("p_second", "impression_second")),
        )
        val badgeList = ProductTileData.BadgeList(badgeXpSettings = listOf("SETTING_A"))

        val result = producer.produce(
            adjustedRecommenderData = listOf(recommender),
            visibleProductTileData = visibleTiles(
                productTile("p_first", "impression_first").copy(badgeList = badgeList),
                productTile("p_second", "impression_second").copy(badgeList = badgeList),
            ),
            context = layoutCompilerContext(),
        )

        val tiles = result.getValue(recommender)
        assertThat(tiles.getValue("impression_first").settingsToAssignOnView).containsExactly("SETTING_A")
        assertThat(tiles.getValue("impression_second").settingsToAssignOnView).isEmpty()
    }

    @Test
    fun `bestImage optimizedUrl is set to 3x4 when showVerticalImagery is true`() {
        val impressionId = "impression_123"
        val recommender = TestRecommenderDataWithProductTiles(
            recoveryKeys = listOf(product(PRODUCT_TOKEN, impressionId)),
            showVerticalImagery = true,
        )

        val result = producer.produce(
            adjustedRecommenderData = listOf(recommender),
            visibleProductTileData = visibleTiles(
                productTile(PRODUCT_TOKEN, "original_impression").copy(
                    bestImage = ProductTileData.Image(url = IMAGE_URL),
                ),
            ),
            context = layoutCompilerContext(),
        )

        val producedTile = result.getValue(recommender).getValue(impressionId)
        assertThat(producedTile.imageOrientation).isEqualTo(LeanProductTile.ImageOrientation.PORTRAIT)
        assertThat(producedTile.bestImage?.url).isEqualTo(IMAGE_URL)
        assertThat(producedTile.bestImage?.optimizedUrl).isNotNull()
    }

    @Test
    fun `portrait tiles keep FOCUS precrop on bestImage optimizedUrl`() {
        val impressionId = "impression_123"
        val tagSet = setOf(XP_FASTLY_1X1_TAG, XP_FASTLY_3X4_TAG)
        val recommender = TestRecommenderDataWithProductTiles(
            recoveryKeys = listOf(product(PRODUCT_TOKEN, impressionId)),
            showVerticalImagery = true,
        )

        val result = producer.produce(
            adjustedRecommenderData = listOf(recommender),
            visibleProductTileData = visibleTiles(
                productTile(PRODUCT_TOKEN, "original_impression").copy(
                    bestImage = ProductTileData.Image(
                        url = IMAGE_URL,
                        tags = tagSet.toList(),
                        optimizedUrl = FastlyImageUtil.buildOptimizeUrl1x1Xp(IMAGE_URL, tagSet),
                    ),
                ),
            ),
            context = layoutCompilerContext(),
        )

        val producedTile = result.getValue(recommender).getValue(impressionId)
        assertThat(producedTile.imageOrientation).isEqualTo(LeanProductTile.ImageOrientation.PORTRAIT)
        with(producedTile.bestImage!!) {
            assertThat(url).isEqualTo(IMAGE_URL)
            assertThat(optimizedUrl).isEqualTo(FastlyImageUtil.buildOptimizeUrl3x4Xp(IMAGE_URL, tagSet))
            assertThat(optimizedUrl).contains("precrop=776,1036,x0,y0,safe")
            assertThat(optimizedUrl).contains("dpr=1")
            assertThat(optimizedUrl).isNotEqualTo(FastlyImageUtil.buildOptimizeUrl3x4(IMAGE_URL, tagSet))
        }
    }

    @Test
    fun `square tiles keep FOCUS 1x1 precrop on bestImage optimizedUrl`() {
        val impressionId = "impression_123"
        val tagSet = setOf(XP_FASTLY_1X1_TAG)
        val focus1x1Url = FastlyImageUtil.buildOptimizeUrl1x1Xp(IMAGE_URL, tagSet)
        val recommender = TestRecommenderDataWithProductTiles(
            recoveryKeys = listOf(product(PRODUCT_TOKEN, impressionId)),
        )

        val result = producer.produce(
            adjustedRecommenderData = listOf(recommender),
            visibleProductTileData = visibleTiles(
                productTile(PRODUCT_TOKEN, "original_impression").copy(
                    bestImage = ProductTileData.Image(
                        url = IMAGE_URL,
                        tags = tagSet.toList(),
                        optimizedUrl = focus1x1Url,
                    ),
                ),
            ),
            context = layoutCompilerContext(),
        )

        val producedTile = result.getValue(recommender).getValue(impressionId)
        assertThat(producedTile.imageOrientation).isNull()
        assertThat(producedTile.bestImage?.optimizedUrl).isEqualTo(focus1x1Url)
        assertThat(producedTile.bestImage?.optimizedUrl).contains("precrop=776,776,x0,y0,safe")
    }

    private fun product(token: String, impressionId: String?): ProductForEnrichment {
        return ProductForEnrichment(token = token.toToken(), impressionId = impressionId)
    }

    private fun productTile(token: String, impressionId: String): ProductTileData {
        return ProductTileData(product = ProductTileData.Product(token = token, impressionId = impressionId))
    }

    private fun visibleTiles(vararg tiles: ProductTileData): VisibleProductTileData {
        return VisibleProductTileData(mapOf(LegacyRenderingConfig.DISCOVER to tiles.toList()))
    }

    private fun layoutCompilerContext(): LayoutCompilerContext {
        return mockk {
            every { badgeRenderingConfig } returns LegacyRenderingConfig.DISCOVER
            every { recommenderByClassName } returns mapOf()
            every { displayPage } returns mockk()
            every { getEffectiveRecoveryKeys(any<WithTileRecoveryKeys<*>>()) } answers {
                firstArg<WithTileRecoveryKeys<*>>().recoveryKeys
            }
        }
    }

    private data class TestRecommenderDataWithProductTiles(
        override var recoveryKeys: List<ProductForEnrichment>,
        override val identifier: String = "test_product_recommender",
        override val recommenderClassName: String? = "TestProductClass",
        override val onClickEventName: String? = null,
        override val type: ComponentType? = ComponentType.BUTTON,
        override val showVerticalImagery: Boolean? = null,
    ) : RecommenderDataWithProductTiles
}
