package com.faire.layout.category_page.grid

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.SearchBrandsCatNavRequest
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class CatNavBrandGridLayoutCompiler @Inject constructor(
    settings: Settings,
    impressionPathResolver: CategoryPageGridImpressionPathResolver,
) : CategoryPageGridLayoutCompiler<SearchBrandsCatNavRequest>(
    settings = settings,
    impressionPathResolver = impressionPathResolver,
    recommenderSource = CatNavBrandGridRecommenderSource,
    isBrandGrid = true,
    requestClass = SearchBrandsCatNavRequest::class,
    navigationPath = { request -> request.navigationPathIdentifier },
)
