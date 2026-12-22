package com.faire.layout

import com.faire.api.ApiException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.category_page.CategoryPageLayoutGenerator
import com.faire.layout.retailer_homepage.HomepageLayoutGenerator
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.DisplayPage.CATEGORY_PAGE
import com.faire.proto.data.LayoutElement.DisplayPage.FAIRE_MARKET_HOMEPAGE_V2
import com.faire.proto.data.LayoutElement.DisplayPage.HOMEPAGE
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
class MigratingRealLayoutService @Inject internal constructor(
    private val categoryPageLayoutGenerator: CategoryPageLayoutGenerator,
    private val homepageLayoutGenerator: HomepageLayoutGenerator,
) : LayoutService {
    override fun generatePageLayout(
        displayPage: LayoutElement.DisplayPage,
        identifier: String,
        recommenderClassesToRefresh: Set<String>?,
    ) {
        if (displayPage == CATEGORY_PAGE) {
            categoryPageLayoutGenerator.generateLayoutElements(
                identifier = identifier,
                recommenderClassesToRefresh = recommenderClassesToRefresh,
            )
            return
        }
        if (displayPage == HOMEPAGE || displayPage == FAIRE_MARKET_HOMEPAGE_V2) {
            homepageLayoutGenerator.generateLayoutElements(
                identifier = identifier,
                recommenderClassesToRefresh = recommenderClassesToRefresh,
                displayPage = displayPage,
            )
            return
        }
        throw ApiException.badRequest("Unknown display page ${displayPage.name}")
    }
}
