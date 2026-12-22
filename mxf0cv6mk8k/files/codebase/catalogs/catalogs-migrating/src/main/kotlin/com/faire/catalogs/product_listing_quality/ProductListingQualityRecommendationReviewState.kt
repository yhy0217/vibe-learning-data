package com.faire.catalogs.product_listing_quality

import com.faire.proto.product_listing_quality.ListingQualityRecommendationReviewState

/**
 * States representing the different phases of a product listing quality recommendation review
 */
enum class ProductListingQualityRecommendationReviewState {
    REVIEW,
    QA,
    COMPLETE,
    OPS,
}

fun ProductListingQualityRecommendationReviewState.toProtoEnum(): ListingQualityRecommendationReviewState {
    return when (this) {
        ProductListingQualityRecommendationReviewState.REVIEW -> ListingQualityRecommendationReviewState.REVIEW
        ProductListingQualityRecommendationReviewState.QA -> ListingQualityRecommendationReviewState.QA
        ProductListingQualityRecommendationReviewState.COMPLETE -> ListingQualityRecommendationReviewState.COMPLETE
        ProductListingQualityRecommendationReviewState.OPS -> ListingQualityRecommendationReviewState.OPS
    }
}
