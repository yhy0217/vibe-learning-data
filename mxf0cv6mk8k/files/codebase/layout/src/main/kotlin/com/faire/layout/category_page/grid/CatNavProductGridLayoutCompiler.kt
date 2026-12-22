package com.faire.layout.category_page.grid

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductFirstCatNavRequest
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class CatNavProductGridLayoutCompiler @Inject constructor(
    settings: Settings,
    impressionPathResolver: CategoryPageGridImpressionPathResolver,
) : CategoryPageGridLayoutCompiler<ProductFirstCatNavRequest>(
    settings = settings,
    impressionPathResolver = impressionPathResolver,
    recommenderSource = CatNavProductGridRecommenderSource,
    isBrandGrid = false,
    requestClass = ProductFirstCatNavRequest::class,
    navigationPath = { request -> request.category },
)
