package com.faire.layout_compiler.producers

import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.FastlyImageUtil
import com.faire.layout.ProductForEnrichment
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.layout_compiler.WithTileRecoveryKeys
import com.faire.layout_compiler.product_tiles.producers.VisibleLeanProductTiles
import com.faire.proto.data.Image
import com.faire.proto.data.LeanProductTile
import com.faire.scope.LegacyRenderingConfig
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class RecommenderDataLeanProductTilesProducerTest {
    private val producer = RecommenderDataLeanProductTilesProducer()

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
            visibleLeanProductTiles = VisibleLeanProductTiles(mapOf()),
            context = mockk(relaxed = true) {
                every { getEffectiveRecoveryKeys(any<WithTileRecoveryKeys<*>>()) } answers {
                    firstArg<WithTileRecoveryKeys<*>>().recoveryKeys
                }
            },
        )

        assertThat(result).containsOnlyKeys(nonProductTileRecommender)
        assertThat(result[nonProductTileRecommender]).isEmpty()
    }

    @Test
    fun `produces lean product tiles for product tile recommenders`() {
        val productToken = "p_test_product"
        val impressionId = "impression_123"

        val product = ProductForEnrichment(token = productToken.toToken(), impressionId = impressionId)

        val productTileRecommender = TestRecommenderDataWithProductTiles(
            recoveryKeys = listOf(product),
        )

        val leanProduct = LeanProductTile.LeanProduct(
            token = productToken,
            impressionId = "original_impression",
        )

        val leanProductTile = LeanProductTile(
            product = leanProduct,
            badgeList = null,
            settingsToAssignOnView = listOf(),
        )

        val result = producer.produce(
            adjustedRecommenderData = listOf(productTileRecommender),
            visibleLeanProductTiles = VisibleLeanProductTiles(
                mapOf(LegacyRenderingConfig.DISCOVER to listOf(leanProductTile)),
            ),
            context = layoutCompilerContext(),
        )

        assertThat(result).containsOnlyKeys(productTileRecommender)
        assertThat(result[productTileRecommender]).hasSize(1)
        assertThat(result[productTileRecommender]).containsKey(impressionId)
        val producedTile = result.getValue(productTileRecommender).getValue(impressionId)
        assertThat(producedTile.product!!.impressionId).isEqualTo(impressionId)
    }

    @Test
    fun `bestImage optimizedUrl is set to 3x4 when showVerticalImagery is true`() {
        val productToken = "p_test_product"
        val impressionId = "impression_123"
        val imageUrl = "https://cdn.faire.com/products/images/i_test"

        val product = ProductForEnrichment(token = productToken.toToken(), impressionId = impressionId)

        val productTileRecommender = TestRecommenderDataWithProductTiles(
            recoveryKeys = listOf(product),
            showVerticalImagery = true,
        )

        val leanProduct = LeanProductTile.LeanProduct(
            token = productToken,
            impressionId = "original_impression",
        )

        val leanProductTile = LeanProductTile(
            product = leanProduct,
            badgeList = null,
            settingsToAssignOnView = listOf(),
            bestImage = Image(url = imageUrl),
        )

        val result = producer.produce(
            adjustedRecommenderData = listOf(productTileRecommender),
            visibleLeanProductTiles = VisibleLeanProductTiles(
                mapOf(LegacyRenderingConfig.DISCOVER to listOf(leanProductTile)),
            ),
            context = layoutCompilerContext(),
        )

        val producedTile = result.getValue(productTileRecommender).getValue(impressionId)
        assertThat(producedTile.imageOrientation).isEqualTo(LeanProductTile.ImageOrientation.PORTRAIT)
        assertThat(producedTile.bestImage?.url).isEqualTo(imageUrl)
        assertThat(producedTile.bestImage?.optimizedUrl).isNotNull()
    }

    @Test
    fun `portrait PDP carousel tiles keep FOCUS precrop on bestImage optimizedUrl`() {
        val productToken = "p_test_product"
        val impressionId = "impression_123"
        val imageUrl = "https://cdn.faire.com/products/images/i_test"
        val xpFastly1x1Tag =
            "xp_fastly_1x1:{\"preCrop\":\"776,776,x0,y0,safe\",\"canvas\":\"100.0p,100.0p\",\"bgColor\":\"FFFFFF\",\"modelVersion\":\"FOCUS_V3_1_APPAREL\"}"
        val xpFastly3x4Tag =
            "xp_fastly_3x4:{\"preCrop\":\"776,1036,x0,y0,safe\",\"canvas\":\"100.0p,100.0p\",\"bgColor\":\"FFFFFF\",\"modelVersion\":\"FOCUS_V3_1_APPAREL\"}"
        val tagSet = setOf(xpFastly1x1Tag, xpFastly3x4Tag)
        val focus1x1Url = FastlyImageUtil.buildOptimizeUrl1x1Xp(imageUrl, tagSet)

        val productTileRecommender = TestRecommenderDataWithProductTiles(
            recoveryKeys = listOf(ProductForEnrichment(token = productToken.toToken(), impressionId = impressionId)),
            showVerticalImagery = true,
        )

        val result = producer.produce(
            adjustedRecommenderData = listOf(productTileRecommender),
            visibleLeanProductTiles = VisibleLeanProductTiles(
                mapOf(
                    LegacyRenderingConfig.DISCOVER to listOf(
                        LeanProductTile(
                            product = LeanProductTile.LeanProduct(
                                token = productToken,
                                impressionId = "original_impression",
                            ),
                            badgeList = null,
                            settingsToAssignOnView = listOf(),
                            bestImage = Image(
                                url = imageUrl,
                                tags = tagSet.toList(),
                                optimizedUrl = focus1x1Url,
                            ),
                        ),
                    ),
                ),
            ),
            context = layoutCompilerContext(),
        )

        val producedTile = result.getValue(productTileRecommender).getValue(impressionId)
        assertThat(producedTile.imageOrientation).isEqualTo(LeanProductTile.ImageOrientation.PORTRAIT)
        with(producedTile.bestImage!!) {
            assertThat(url).isEqualTo(imageUrl)
            assertThat(optimizedUrl).isEqualTo(FastlyImageUtil.buildOptimizeUrl3x4Xp(imageUrl, tagSet))
            assertThat(optimizedUrl).contains("precrop=776,1036,x0,y0,safe")
            assertThat(optimizedUrl).contains("dpr=1")
            assertThat(optimizedUrl).isNotEqualTo(FastlyImageUtil.buildOptimizeUrl3x4(imageUrl, tagSet))
        }
    }

    @Test
    fun `square PDP carousel tiles keep FOCUS 1x1 precrop on bestImage optimizedUrl`() {
        val productToken = "p_test_product"
        val impressionId = "impression_123"
        val imageUrl = "https://cdn.faire.com/products/images/i_test"
        val xpFastly1x1Tag =
            "xp_fastly_1x1:{\"preCrop\":\"776,776,x0,y0,safe\",\"canvas\":\"100.0p,100.0p\",\"bgColor\":\"FFFFFF\",\"modelVersion\":\"FOCUS_V3_1_APPAREL\"}"
        val tagSet = setOf(xpFastly1x1Tag)
        val focus1x1Url = FastlyImageUtil.buildOptimizeUrl1x1Xp(imageUrl, tagSet)

        val productTileRecommender = TestRecommenderDataWithProductTiles(
            recoveryKeys = listOf(ProductForEnrichment(token = productToken.toToken(), impressionId = impressionId)),
        )

        val result = producer.produce(
            adjustedRecommenderData = listOf(productTileRecommender),
            visibleLeanProductTiles = VisibleLeanProductTiles(
                mapOf(
                    LegacyRenderingConfig.DISCOVER to listOf(
                        LeanProductTile(
                            product = LeanProductTile.LeanProduct(
                                token = productToken,
                                impressionId = "original_impression",
                            ),
                            badgeList = null,
                            settingsToAssignOnView = listOf(),
                            bestImage = Image(
                                url = imageUrl,
                                tags = tagSet.toList(),
                                optimizedUrl = focus1x1Url,
                            ),
                        ),
                    ),
                ),
            ),
            context = layoutCompilerContext(),
        )

        val producedTile = result.getValue(productTileRecommender).getValue(impressionId)
        assertThat(producedTile.imageOrientation).isNull()
        assertThat(producedTile.bestImage?.optimizedUrl).isEqualTo(focus1x1Url)
        assertThat(producedTile.bestImage?.optimizedUrl).contains("precrop=776,776,x0,y0,safe")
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
