package com.faire.layout.brand_page

import com.faire.api.ApiException.Companion.badRequest
import com.faire.layout_compiler.page_template.RecommenderSource
import com.faire.proto.data.BrandPageLayoutRequest
import com.faire.proto.data.BrandPageLayoutRequest.CarouselsToReturn.ALL_CAROUSELS
import com.faire.proto.data.BrandPageLayoutRequest.CarouselsToReturn.BOTTOM_CAROUSELS
import com.faire.proto.data.BrandPageLayoutRequest.CarouselsToReturn.CAROUSELS_TO_RETURN_UNKNOWN
import com.faire.proto.data.BrandPageLayoutRequest.CarouselsToReturn.NOT_BOTTOM_CAROUSELS

internal class BrandPageRecommenderSource(request: BrandPageLayoutRequest?) : RecommenderSource() {
    private val allCarousels by lazy {
        source {
            recommender<BrandPageFaireSourceMiniShopHeaderSduiRecommender>()
            recommender<BrandPageFaireSourceMiniShopProductGridSduiRecommender>()
            recommender<BrandPageBuyFromSamplesSduiRecommender>()
            recommender<BrandPageBrandsYouMayLikeSduiRecommender>()
            recommender<BrandPageBrandsWithSimilarAttributesSduiRecommender>()
            recommender<BrandPagePosProductsYouMightKnowSduiRecommender>()
            recommender<BrandPageProductsYouMightKnowSduiRecommender>()
            recommender<BrandPagePopularWithStoresLikeYoursSduiRecommender>()
            recommender<BrandPageSimilarProductsFromOtherBrandsSduiRecommender>()
        }
    }

    private val bottomCarousels by lazy {
        source {
            recommender<BrandPageFaireSourceMiniShopHeaderSduiRecommender>()
            recommender<BrandPageFaireSourceMiniShopProductGridSduiRecommender>()
            recommender<BrandPageBrandsYouMayLikeSduiRecommender>()
            recommender<BrandPageBrandsWithSimilarAttributesSduiRecommender>()
            recommender<BrandPagePosProductsYouMightKnowSduiRecommender>()
            recommender<BrandPageProductsYouMightKnowSduiRecommender>()
            recommender<BrandPagePopularWithStoresLikeYoursSduiRecommender>()
            recommender<BrandPageSimilarProductsFromOtherBrandsSduiRecommender>()
        }
    }

    private val notBottomCarousels by lazy {
        source {
            recommender<BrandPageBuyFromSamplesSduiRecommender>()
        }
    }

    val all = when (request?.carouselsToReturn) {
        ALL_CAROUSELS -> allCarousels
        BOTTOM_CAROUSELS -> bottomCarousels
        NOT_BOTTOM_CAROUSELS -> notBottomCarousels
        CAROUSELS_TO_RETURN_UNKNOWN, null -> throw badRequest("Must specify carousels to return")
    }
}
