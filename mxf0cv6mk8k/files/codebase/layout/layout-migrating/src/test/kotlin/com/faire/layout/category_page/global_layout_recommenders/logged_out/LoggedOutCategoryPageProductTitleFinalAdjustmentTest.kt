package com.faire.layout.category_page.global_layout_recommenders.logged_out

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.logged_out.category_page.LoggedOutCategoryPageAiContentCache
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.LayoutElementRecommenderData
import com.faire.layout_compiler.LayoutElementRecommenderDataInterface
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderSeed
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.proto.data.LayoutElement
import io.mockk.mockk
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class LoggedOutCategoryPageProductTitleFinalAdjustmentTest {
    private val recommender = LoggedOutCategoryPageProductTitle(
        loggedOutCategoryBannerHelper = mockk(relaxed = true),
        stringTranslator = mockk<StringTranslator>(relaxed = true),
        loggedOutCategoryPageAiContentCache = mockk<LoggedOutCategoryPageAiContentCache>(relaxed = true),
        localeKeyProvider = mockk<ActionScoped<LocaleKey>>(relaxed = true),
    )

    private val context = mockk<LayoutCompilerContext>(relaxed = true)

    @Test
    fun `returns null when last BELOW_BREADCRUMB sibling is SIMPLE_TEXT_BANNER`() {
        assertThat(
            finalAdjustment(
                siblingData(
                    type = ComponentType.SIMPLE_TEXT_BANNER,
                    placement = LayoutElement.Placement.BELOW_BREADCRUMB,
                ),
            ),
        ).isNull()
    }

    @Test
    fun `returns ownData when last BELOW_BREADCRUMB sibling is not SIMPLE_TEXT_BANNER`() {
        val hero = productTitleData()
        assertThat(
            recommender.finalAdjustment(
                context = context,
                ownData = hero,
                allRecommenderData = listOf(
                    hero,
                    siblingData(
                        type = ComponentType.SMALL_CATEGORY_TILE,
                        placement = LayoutElement.Placement.BELOW_BREADCRUMB,
                    ),
                ),
            ),
        ).isSameAs(hero)
    }

    @Test
    fun `returns ownData when sibling has no placement`() {
        assertThat(
            finalAdjustment(
                siblingData(
                    type = ComponentType.PRODUCT_TILE_CAROUSEL,
                    placement = null,
                ),
            ),
        ).isNotNull()
    }

    private fun finalAdjustment(sibling: RecommenderData): LayoutElementRecommenderDataInterface? {
        val hero = productTitleData()
        return recommender.finalAdjustment(
            context = context,
            ownData = hero,
            allRecommenderData = listOf(hero, sibling),
        )
    }

    private fun productTitleData(): LayoutElementRecommenderDataInterface = LayoutElementRecommenderData(
        layoutElement = LayoutElement(
            type = LayoutElement.Type.SIMPLE_TEXT_BANNER,
            placement = LayoutElement.Placement.BELOW_BREADCRUMB,
        ),
        layoutElementIdentifier = null,
        layoutElementRecommenderClassName = "LoggedOutCategoryPageProductTitle",
    )

    private fun siblingData(
        type: ComponentType,
        placement: LayoutElement.Placement?,
    ): RecommenderData = RecommenderSeed(
        recommenderClassName = "TestSibling",
        type = type,
        placement = placement,
    )
}
