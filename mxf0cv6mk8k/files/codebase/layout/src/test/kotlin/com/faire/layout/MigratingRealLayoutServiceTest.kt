package com.faire.layout

import com.faire.api.ApiException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.category_page.CategoryPageLayoutGenerator
import com.faire.layout.retailer_homepage.HomepageLayoutGenerator
import com.faire.proto.data.LayoutElement
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class MigratingRealLayoutServiceTest {
    private val homepageLayoutGenerator = mockk<HomepageLayoutGenerator>()
    private val categoryPageLayoutGenerator = mockk<CategoryPageLayoutGenerator>()
    private val service = MigratingRealLayoutService(
        categoryPageLayoutGenerator = categoryPageLayoutGenerator,
        homepageLayoutGenerator = homepageLayoutGenerator,
    )

    @Test
    fun `generatePageLayout routes markets homepage to homepageLayoutGenerator`() {
        every {
            homepageLayoutGenerator.generateLayoutElements(
                identifier = "re_test",
                recommenderClassesToRefresh = setOf("MarketHeroBannerHomepageRecommender"),
                isAsyncGeneration = true,
                displayPage = LayoutElement.DisplayPage.FAIRE_MARKET_HOMEPAGE_V2,
            )
        } returns Unit

        service.generatePageLayout(
            displayPage = LayoutElement.DisplayPage.FAIRE_MARKET_HOMEPAGE_V2,
            identifier = "re_test",
            recommenderClassesToRefresh = setOf("MarketHeroBannerHomepageRecommender"),
        )
    }

    @Test
    fun `generatePageLayout routes category page to categoryPageLayoutGenerator`() {
        every {
            categoryPageLayoutGenerator.generateLayoutElements(
                identifier = "re_test",
                recommenderClassesToRefresh = setOf("CategoryPageVisualNavigationRecommender"),
                isAsyncGeneration = true,
            )
        } returns Unit

        service.generatePageLayout(
            displayPage = LayoutElement.DisplayPage.CATEGORY_PAGE,
            identifier = "re_test",
            recommenderClassesToRefresh = setOf("CategoryPageVisualNavigationRecommender"),
        )
    }

    @Test
    fun `generatePageLayout rejects unsupported pages`() {
        assertThatThrownBy {
            service.generatePageLayout(
                displayPage = LayoutElement.DisplayPage.PRODUCT_PAGE,
                identifier = "re_test",
                recommenderClassesToRefresh = null,
            )
        }
            .isInstanceOf(ApiException::class.java)
            .hasMessageContaining("Unknown display page")
    }
}
