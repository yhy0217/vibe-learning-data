package com.faire.layout.category_page.grid

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.server_driven_ui_page_composers.BrandCatNavImpressionPathBuilder
import com.faire.search.ProductCatNavApiInteractionRecorder
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class CategoryPageGridImpressionPathResolver @Inject constructor(
    private val productCatNavApiInteractionRecorder: ProductCatNavApiInteractionRecorder,
) {
    fun resolve(categoryPathIdentifier: String, isBrandBased: Boolean): String {
        return if (isBrandBased) {
            BrandCatNavImpressionPathBuilder.build(categoryPathIdentifier)
        } else {
            productCatNavApiInteractionRecorder.toEventPathForCatNav(categoryPathIdentifier)
        }
    }
}
