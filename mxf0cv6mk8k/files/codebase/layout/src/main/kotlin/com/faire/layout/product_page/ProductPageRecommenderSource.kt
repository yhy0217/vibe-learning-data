package com.faire.layout.product_page

import com.faire.layout_compiler.page_template.RecommenderSource

internal class ProductPageRecommenderSource(pdpFeedAsGrid: Boolean) : RecommenderSource() {
    val sduiContinueYourBrandPageSearch = source {
        recommender<ProductPageContinueYourBrandPageSearchSduiProducerRecommender>()
    }

    val sduiMiniShop = source {
        recommender<BuyModePdpAssignmentProducerRecommender>()
        recommender<ProductPageMiniShopBrandHeaderRecommender>()
        recommender<ProductPageMiniShopBrandHeaderSduiProducerRecommender>()
        recommender<ProductPageMiniShopMoreFromBrandSduiProducerRecommender>()
        recommender<ProductPageMiniShopShopAllButtonProducerRecommender>()
        recommender<ProductPageMiniShopBrandBestsellersSduiProducerRecommender>()
        recommender<ProductPageMiniShopNewSinceLastOrderSduiProducerRecommender>()
        recommender<ProductPageMiniShopCollectionCarouselSduiProducerRecommender>()
        recommender<ProductPageFaireSourceMiniShopHeaderRecommender>()
        recommender<ProductPageFaireSourceMiniShopProductGridSduiProducerRecommender>()
    }

    val sduiProductAttributes = source {
        recommender<ProductPageAttributesSduiProducerRecommender>()
    }

    val sduiReviews = source {
        recommender<ProductPageReviewElementSduiProducerRecommender>()
    }

    val sduiStandaloneCompareFlare = source {
        recommender<ProductPageStandaloneCompareFlareSduiProducerRecommender>()
    }

    val sduiExplorePreorders = source {
        recommender<ProductPageAtsPreorderSduiProducerRecommender>()
        recommender<ProductPagePreorderGridSduiProducerRecommender>()
    }

    val explore = source {
        if (pdpFeedAsGrid) {
            recommender<ProductPageRecentlyViewedSduiProducerRecommender>()
            recommender<ProductPageSimilarProductsSduiProducerRecommender>()
        } else {
            recommender<ProductPageSimilarProductsSduiProducerRecommender>()
            recommender<ProductPageWomensApparelAttributesSduiProducerRecommender>()
            recommender<ProductPageRecentlyViewedSduiProducerRecommender>()
            recommender<ProductPageEcoFriendlySduiProducerRecommender>()
            recommender<ProductPageProductsYouMightKnowSduiProducerRecommender>()
            recommender<ProductPagePopularWithStoresLikeYoursSduiProducerRecommender>()
            recommender<LoggedOutProductPageRelatedProductsRecommender>()
            recommender<LoggedOutProductPageRelatedProductsSduiRecommender>()
        }
    }
}
