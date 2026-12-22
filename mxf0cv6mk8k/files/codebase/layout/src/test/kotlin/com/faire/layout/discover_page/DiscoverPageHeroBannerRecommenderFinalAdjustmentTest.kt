package com.faire.layout.discover_page

import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.OnClickEventNames
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.LayoutElementRecommenderData
import com.faire.layout_compiler.LayoutElementRecommenderDataInterface
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderSeed
import com.faire.proto.data.LayoutElement
import com.faire.settings.Settings
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEO)
internal class DiscoverPageHeroBannerRecommenderFinalAdjustmentTest {
    private val recommender = DiscoverPageHeroBannerRecommender(
        heroPolicy = DiscoverPageHeroPolicy(FakeEnv(), mockk<Settings>(relaxed = true)),
        discoverPageHeroImageResolver = mockk<DiscoverPageHeroImageResolver>(relaxed = true),
    )

    private val context = mockk<LayoutCompilerContext>(relaxed = true)

    @Test
    fun `returns null when a non-whitelisted product tile grid is present`() {
        assertThat(finalAdjustment(gridData())).isNull()
    }

    @Test
    fun `returns ownData when only the whitelisted top-reviewed-brand carousel is present`() {
        val hero = heroData()
        assertThat(
            recommender.finalAdjustment(
                context = context,
                ownData = hero,
                allRecommenderData = listOf(hero, gridData(OnClickEventNames.DISCOVER_PAGE_TOP_REVIEWED_BRAND_CAROUSEL)),
            ),
        ).isSameAs(hero)
    }

    @Test
    fun `returns ownData when no product tile grid is present`() {
        assertThat(finalAdjustment(siblingData(type = ComponentType.PRODUCT_TILE_CAROUSEL))).isNotNull()
    }

    private fun finalAdjustment(sibling: RecommenderData): LayoutElementRecommenderDataInterface? {
        val hero = heroData()
        return recommender.finalAdjustment(
            context = context,
            ownData = hero,
            allRecommenderData = listOf(hero, sibling),
        )
    }

    private fun heroData(): LayoutElementRecommenderDataInterface = LayoutElementRecommenderData(
        layoutElement = LayoutElement(type = LayoutElement.Type.MARKETING_BANNER),
        layoutElementIdentifier = null,
        layoutElementRecommenderClassName = null,
    )

    private fun gridData(
        onClickEventName: String = OnClickEventNames.DISCOVER_PAGE_BRAND_CAROUSEL,
    ): RecommenderData = siblingData(
        type = ComponentType.PRODUCT_TILE_GRID,
        onClickEventName = onClickEventName,
    )

    private fun siblingData(
        type: ComponentType,
        onClickEventName: String? = null,
    ): RecommenderData = RecommenderSeed(
        recommenderClassName = "TestSibling",
        type = type,
        onClickEventName = onClickEventName,
    )
}
