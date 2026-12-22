package com.faire.catalogs.product_listing_quality

import com.faire.proto.product_listing_quality.ListingQualityRecommendationReviewResolution
import com.faire.proto.product_listing_quality.ListingQualityRecommendationReviewResolution.BAD
import com.faire.proto.product_listing_quality.ListingQualityRecommendationReviewResolution.BPO_RESOLUTION_CORRECT
import com.faire.proto.product_listing_quality.ListingQualityRecommendationReviewResolution.DELETED
import com.faire.proto.product_listing_quality.ListingQualityRecommendationReviewResolution.EDITED
import com.faire.proto.product_listing_quality.ListingQualityRecommendationReviewResolution.FALSE_POSITIVE
import com.faire.proto.product_listing_quality.ListingQualityRecommendationReviewResolution.GOOD
import com.faire.proto.product_listing_quality.ListingQualityRecommendationReviewResolution.LISTING_QUALITY_RECOMMENDATION_REVIEW_RESOLUTION_UNKNOWN
import com.faire.proto.product_listing_quality.ListingQualityRecommendationReviewResolution.PREVIOUS_RESOLUTION_CORRECT
import com.faire.proto.product_listing_quality.ListingQualityRecommendationReviewResolution.QA_RESOLUTION_CORRECT

/**
 * result of a product listing quality recommendation review
 */
enum class ProductListingQualityRecommendationReviewResolution {
    GOOD,
    EDITED,
    BAD,
    BPO_RESOLUTION_CORRECT,
    QA_RESOLUTION_CORRECT,
    FALSE_POSITIVE,
    DELETED,
}

fun ProductListingQualityRecommendationReviewResolution.toProtoEnum(): ListingQualityRecommendationReviewResolution {
    return when (this) {
        ProductListingQualityRecommendationReviewResolution.GOOD -> GOOD
        ProductListingQualityRecommendationReviewResolution.EDITED -> EDITED
        ProductListingQualityRecommendationReviewResolution.BAD -> BAD
        ProductListingQualityRecommendationReviewResolution.BPO_RESOLUTION_CORRECT -> BPO_RESOLUTION_CORRECT
        ProductListingQualityRecommendationReviewResolution.QA_RESOLUTION_CORRECT -> QA_RESOLUTION_CORRECT
        ProductListingQualityRecommendationReviewResolution.FALSE_POSITIVE -> FALSE_POSITIVE
        ProductListingQualityRecommendationReviewResolution.DELETED -> DELETED
    }
}

fun ListingQualityRecommendationReviewResolution.toInternalResolution():
    ProductListingQualityRecommendationReviewResolution {
    return when (this) {
        GOOD -> ProductListingQualityRecommendationReviewResolution.GOOD
        EDITED -> ProductListingQualityRecommendationReviewResolution.EDITED
        BAD -> ProductListingQualityRecommendationReviewResolution.BAD
        BPO_RESOLUTION_CORRECT -> ProductListingQualityRecommendationReviewResolution.BPO_RESOLUTION_CORRECT
        QA_RESOLUTION_CORRECT -> ProductListingQualityRecommendationReviewResolution.QA_RESOLUTION_CORRECT
        FALSE_POSITIVE -> ProductListingQualityRecommendationReviewResolution.FALSE_POSITIVE
        DELETED -> ProductListingQualityRecommendationReviewResolution.DELETED
        LISTING_QUALITY_RECOMMENDATION_REVIEW_RESOLUTION_UNKNOWN,
        PREVIOUS_RESOLUTION_CORRECT,
        -> throw IllegalArgumentException("Unknown ListingQualityRecommendationReviewResolution: $this")
    }
}
