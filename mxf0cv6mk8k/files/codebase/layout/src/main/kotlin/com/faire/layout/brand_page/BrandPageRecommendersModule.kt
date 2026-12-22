package com.faire.layout.brand_page

import com.faire.layout_compiler.LayoutRecommendersModule
import com.faire.proto.data.BrandPageLayoutRequest
import com.faire.proto.data.BrandPageLayoutRequest.CarouselsToReturn.BOTTOM_CAROUSELS
import com.faire.proto.data.BrandPageLayoutRequest.CarouselsToReturn.NOT_BOTTOM_CAROUSELS

/**
 * Module containing only the brand page recommender bindings.
 */
object BrandPageRecommendersModule : LayoutRecommendersModule() {
    override fun configure() {
        // BOTTOM_CAROUSELS + NOT_BOTTOM_CAROUSELS together cover every recommender across all 3
        // carouselsToReturn branches — no extra parameter needed on BrandPageRecommenderSource.
        bindRecommendersFromSource<BrandPageLayoutCompiler>(
            unionOf(
                BrandPageRecommenderSource(BrandPageLayoutRequest(carouselsToReturn = BOTTOM_CAROUSELS)),
                BrandPageRecommenderSource(BrandPageLayoutRequest(carouselsToReturn = NOT_BOTTOM_CAROUSELS)),
            ),
        )
        bindRecommendersFromSource<BrandPageFeedLayoutCompiler>(BrandPageFeedRecommenderSource)
    }
}
