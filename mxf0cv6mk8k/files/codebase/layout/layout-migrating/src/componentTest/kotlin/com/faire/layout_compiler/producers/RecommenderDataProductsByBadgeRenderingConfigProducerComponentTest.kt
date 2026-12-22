package com.faire.layout_compiler.producers

import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ProductForEnrichment
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.LayoutElementRecommender
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithProductTiles
import com.faire.layout_compiler.WithTileRecoveryKeys
import com.faire.scope.LegacyRenderingConfig
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class RecommenderDataProductsByBadgeRenderingConfigProducerComponentTest {

    private val producer = RecommenderDataProductsByBadgeRenderingConfigProducer()

    @Test
    fun `returns empty map when there are no recommender data`() {
        val context = mockContext(LegacyRenderingConfig.DISCOVER)
        val result = producer.produce(
            context = context,
            adjustedRecommenderData = listOf(),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `returns empty map when there are no product tiles`() {
        val context = mockContext(LegacyRenderingConfig.DISCOVER)
        val recommenderData = listOf(
            SimpleRecommenderData(
                identifier = "id",
                onClickEventName = "event",
                recommenderClassName = "testClass",
            ),
        )

        val result = producer.produce(
            context = context,
            adjustedRecommenderData = recommenderData,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `groups product tokens by default badge request scope`() {
        val context = mockContext(LegacyRenderingConfig.DISCOVER)
        val recommenderData = listOf(
            FakeRecommenderDataWithProductTiles(
                recoveryKeys = listOf(
                    product("p_1"),
                    product("p_2"),
                ),
                recommenderClassName = null, // No recommender class, so no override
            ),
        )

        val result = producer.produce(
            context = context,
            adjustedRecommenderData = recommenderData,
        )

        assertThat(result).hasSize(1)
        assertThat(result[LegacyRenderingConfig.DISCOVER]).containsExactly(
            "p_1".toToken<PRODUCT>(),
            "p_2".toToken<PRODUCT>(),
        )
    }

    @Test
    fun `uses badge request scope override from recommender`() {
        val context = mockContext(
            defaultScope = LegacyRenderingConfig.DISCOVER,
            recommenderOverride = LegacyRenderingConfig.EVALUATE,
        )

        val recommenderData = listOf(
            FakeRecommenderDataWithProductTiles(
                recoveryKeys = listOf(
                    product("p_1"),
                    product("p_2"),
                ),
                recommenderClassName = "TestRecommender",
            ),
        )

        val result = producer.produce(
            context = context,
            adjustedRecommenderData = recommenderData,
        )

        assertThat(result).hasSize(1)
        assertThat(result[LegacyRenderingConfig.EVALUATE]).containsExactly(
            "p_1".toToken<PRODUCT>(),
            "p_2".toToken<PRODUCT>(),
        )
    }

    @Test
    fun `groups products from multiple recommender data by their respective scopes`() {
        val context = mockContext(
            defaultScope = LegacyRenderingConfig.DISCOVER,
            recommenderOverride = LegacyRenderingConfig.EVALUATE,
        )

        val recommenderData = listOf(
            FakeRecommenderDataWithProductTiles(
                recoveryKeys = listOf(product("p_1"), product("p_2")),
                recommenderClassName = "TestRecommender", // Has override
            ),
            FakeRecommenderDataWithProductTiles(
                recoveryKeys = listOf(product("p_3"), product("p_4")),
                recommenderClassName = null, // No override, uses default
            ),
        )

        val result = producer.produce(
            context = context,
            adjustedRecommenderData = recommenderData,
        )

        assertThat(result).hasSize(2)
        assertThat(result[LegacyRenderingConfig.EVALUATE]).containsExactly(
            "p_1".toToken<PRODUCT>(),
            "p_2".toToken<PRODUCT>(),
        )
        assertThat(result[LegacyRenderingConfig.DISCOVER]).containsExactly(
            "p_3".toToken<PRODUCT>(),
            "p_4".toToken<PRODUCT>(),
        )
    }

    @Test
    fun `handles mixed recommender data types correctly`() {
        val context = mockContext(LegacyRenderingConfig.DISCOVER)
        val recommenderData: List<RecommenderData> = listOf(
            FakeRecommenderDataWithProductTiles(
                recoveryKeys = listOf(product("p_1")),
                recommenderClassName = null,
            ),
            SimpleRecommenderData(
                identifier = "other",
                onClickEventName = "event",
                recommenderClassName = "OtherClass",
            ),
            FakeRecommenderDataWithProductTiles(
                recoveryKeys = listOf(product("p_2")),
                recommenderClassName = null,
            ),
        )

        val result = producer.produce(
            context = context,
            adjustedRecommenderData = recommenderData,
        )

        assertThat(result).hasSize(1)
        assertThat(result[LegacyRenderingConfig.DISCOVER]).containsExactly(
            "p_1".toToken<PRODUCT>(),
            "p_2".toToken<PRODUCT>(),
        )
    }

    @Test
    fun `aggregates tokens from same badge request scope`() {
        val context = mockContext(LegacyRenderingConfig.DISCOVER)
        val recommenderData = listOf(
            FakeRecommenderDataWithProductTiles(
                recoveryKeys = listOf(product("p_1")),
                recommenderClassName = null,
            ),
            FakeRecommenderDataWithProductTiles(
                recoveryKeys = listOf(product("p_2")),
                recommenderClassName = null,
            ),
            FakeRecommenderDataWithProductTiles(
                recoveryKeys = listOf(product("p_3")),
                recommenderClassName = null,
            ),
        )

        val result = producer.produce(
            context = context,
            adjustedRecommenderData = recommenderData,
        )

        assertThat(result).hasSize(1)
        assertThat(result[LegacyRenderingConfig.DISCOVER]).containsExactly(
            "p_1".toToken<PRODUCT>(),
            "p_2".toToken<PRODUCT>(),
            "p_3".toToken<PRODUCT>(),
        )
    }

    @Test
    fun `handles different badge request scope overrides`() {
        val context = mockContext(
            defaultScope = LegacyRenderingConfig.DISCOVER,
            customRecommenderScopes = mapOf(
                "EvaluateRecommender" to LegacyRenderingConfig.EVALUATE,
                "ShowroomRecommender" to LegacyRenderingConfig.DISCOVER_SHOWROOM_FOCUS,
                "NewArrivalsRecommender" to LegacyRenderingConfig.DISCOVER_NEW_ARRIVALS_FOCUS,
            ),
        )

        val recommenderData = listOf(
            FakeRecommenderDataWithProductTiles(
                recoveryKeys = listOf(product("p_evaluate")),
                recommenderClassName = "EvaluateRecommender",
            ),
            FakeRecommenderDataWithProductTiles(
                recoveryKeys = listOf(product("p_showroom")),
                recommenderClassName = "ShowroomRecommender",
            ),
            FakeRecommenderDataWithProductTiles(
                recoveryKeys = listOf(product("p_new")),
                recommenderClassName = "NewArrivalsRecommender",
            ),
            FakeRecommenderDataWithProductTiles(
                recoveryKeys = listOf(product("p_default")),
                recommenderClassName = null,
            ),
        )

        val result = producer.produce(
            context = context,
            adjustedRecommenderData = recommenderData,
        )

        assertThat(result).hasSize(4)
        assertThat(result[LegacyRenderingConfig.EVALUATE]).containsExactly("p_evaluate".toToken<PRODUCT>())
        assertThat(result[LegacyRenderingConfig.DISCOVER_SHOWROOM_FOCUS])
            .containsExactly("p_showroom".toToken<PRODUCT>())
        assertThat(result[LegacyRenderingConfig.DISCOVER_NEW_ARRIVALS_FOCUS])
            .containsExactly("p_new".toToken<PRODUCT>())
        assertThat(result[LegacyRenderingConfig.DISCOVER]).containsExactly("p_default".toToken<PRODUCT>())
    }

    @Test
    fun `handles empty recovery keys list`() {
        val context = mockContext(LegacyRenderingConfig.DISCOVER)
        val recommenderData = listOf(
            FakeRecommenderDataWithProductTiles(
                recoveryKeys = listOf(),
                recommenderClassName = null,
            ),
        )

        val result = producer.produce(
            context = context,
            adjustedRecommenderData = recommenderData,
        )

        assertThat(result).isEmpty()
    }

    // Helper functions

    private fun mockContext(
        defaultScope: LegacyRenderingConfig,
        recommenderOverride: LegacyRenderingConfig? = null,
    ): LayoutCompilerContext {
        val context = mockk<LayoutCompilerContext>()
        every { context.badgeRenderingConfig } returns defaultScope
        every { context.getEffectiveRecoveryKeys(any<WithTileRecoveryKeys<*>>()) } answers {
            firstArg<WithTileRecoveryKeys<*>>().recoveryKeys
        }

        if (recommenderOverride != null) {
            val recommender = mockk<LayoutElementRecommender>()
            every { recommender.badgeRenderingConfig(context) } returns recommenderOverride
            every { context.recommenderByClassName } returns mapOf("TestRecommender" to recommender)
        } else {
            every { context.recommenderByClassName } returns mapOf()
        }

        return context
    }

    private fun mockContext(
        defaultScope: LegacyRenderingConfig,
        customRecommenderScopes: Map<String, LegacyRenderingConfig>,
    ): LayoutCompilerContext {
        val context = mockk<LayoutCompilerContext>()
        every { context.badgeRenderingConfig } returns defaultScope
        every { context.getEffectiveRecoveryKeys(any<WithTileRecoveryKeys<*>>()) } answers {
            firstArg<WithTileRecoveryKeys<*>>().recoveryKeys
        }

        val recommenderMap: Map<String?, LayoutElementRecommender> = customRecommenderScopes.mapValues { (_, scope) ->
            val recommender = mockk<LayoutElementRecommender>()
            every { recommender.badgeRenderingConfig(context) } returns scope
            recommender
        }
        every { context.recommenderByClassName } returns recommenderMap

        return context
    }

    private fun product(token: String): ProductForEnrichment = ProductForEnrichment(token = token.toToken())

    private data class SimpleRecommenderData(
        override val identifier: String,
        override val onClickEventName: String?,
        override val recommenderClassName: String?,
        override val type: ComponentType? = ComponentType.LEAN_PRODUCT_WITH_BRAND_TILE_CAROUSEL,
    ) : RecommenderData

    private class FakeRecommenderDataWithProductTiles(
        override var recoveryKeys: List<ProductForEnrichment>,
        override val onClickEventName: String? = null,
        override val identifier: String = "fake_recommender",
        override val recommenderClassName: String?,
        override val type: ComponentType? = ComponentType.LEAN_PRODUCT_WITH_BRAND_TILE_CAROUSEL,
        override val showVerticalImagery: Boolean? = null,
    ) : RecommenderDataWithProductTiles
}
