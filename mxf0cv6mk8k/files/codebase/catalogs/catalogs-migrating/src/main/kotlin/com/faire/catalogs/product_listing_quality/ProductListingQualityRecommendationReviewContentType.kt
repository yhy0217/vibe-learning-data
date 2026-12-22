package com.faire.catalogs.product_listing_quality

import com.faire.proto.product_listing_quality.ProductListingQualityRecommendationContentReview.ListingQualityRecommendationReviewContentType
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendationContentReview.ListingQualityRecommendationReviewContentType.DESCRIPTION
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendationContentReview.ListingQualityRecommendationReviewContentType.TITLE

/**
 * States representing the different phases of a product listing quality recommendation review
 */
enum class ProductListingQualityRecommendationReviewContentType {
    TITLE,
    DESCRIPTION,
}

fun ProductListingQualityRecommendationReviewContentType.toProtoEnum(): ListingQualityRecommendationReviewContentType {
    return when (this) {
        ProductListingQualityRecommendationReviewContentType.TITLE -> TITLE
        ProductListingQualityRecommendationReviewContentType.DESCRIPTION -> DESCRIPTION
    }
}
