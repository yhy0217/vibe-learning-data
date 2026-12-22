package com.faire.layout.product_page

import com.faire.layout.ProductForEnrichment
import io.mockk.every
import io.mockk.mockk

private const val CYS_RECOMMENDER = "cys"
private const val CYS_QUERY = "candles"
private const val GRID_RECOMMENDER = "grid"
private const val GRID_PLATFORM_ID = "web"

internal object MiniShopTestData {
    fun compilerWithoutMiniShop(): ProductPageLayoutCompiler = mockk(relaxed = true) {
        every { getPageTemplate(any()) } returns mockk {
            every { orderedRecommenderClassNames(any()) } returns listOf()
        }
    }

    fun cysData(products: List<ProductForEnrichment>): ProductPageContinueYourBrandPageSearchSduiData {
        return ProductPageContinueYourBrandPageSearchSduiData(
            recommenderClassName = CYS_RECOMMENDER,
            recoveryKeys = products,
            query = CYS_QUERY,
            filterKeys = listOf(),
        )
    }

    fun gridData(products: List<ProductForEnrichment>): ProductPageMiniShopMoreFromBrandSduiData {
        return ProductPageMiniShopMoreFromBrandSduiData(
            recommenderClassName = GRID_RECOMMENDER,
            recoveryKeys = products,
            platformId = GRID_PLATFORM_ID,
            showVerticalImagery = null,
        )
    }
}
