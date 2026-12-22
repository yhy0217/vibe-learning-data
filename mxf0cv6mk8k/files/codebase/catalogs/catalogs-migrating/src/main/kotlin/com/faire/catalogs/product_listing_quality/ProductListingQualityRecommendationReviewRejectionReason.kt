package com.faire.catalogs.product_listing_quality

import com.faire.proto.product_listing_quality.ListingQualityRecommendationReviewRejectionReason

/**
 * result of a product listing quality recommendation review
 */
enum class ProductListingQualityRecommendationReviewRejectionReason {
    PRODUCT_TYPE_INACCURACY,
    ATTRIBUTE_INACCURACY,
    NOT_ENOUGH_INFORMATION,
    INACCURATE_INFORMATION_ADDED,
    IMPORTANT_INFORMATION_REMOVED,
    TAXONOMY_INACCURACY,
    MISSED_ADDITION_ISSUES,
    DID_NOT_FIX_ISSUES,
    FORMATTING_ISSUES,
    GRAMMATICAL_ISSUES,
    FALSE_ADVERTISING,

    @Deprecated("No longer in use. Use OTHER instead.")
    QUOTATIONS,
    OTHER,
}

fun ProductListingQualityRecommendationReviewRejectionReason.toProtoEnum():
    ListingQualityRecommendationReviewRejectionReason {
    return when (this) {
        ProductListingQualityRecommendationReviewRejectionReason.PRODUCT_TYPE_INACCURACY,
        -> ListingQualityRecommendationReviewRejectionReason.PRODUCT_TYPE_INACCURACY
        ProductListingQualityRecommendationReviewRejectionReason.ATTRIBUTE_INACCURACY,
        -> ListingQualityRecommendationReviewRejectionReason.ATTRIBUTE_INACCURACY
        ProductListingQualityRecommendationReviewRejectionReason.NOT_ENOUGH_INFORMATION,
        -> ListingQualityRecommendationReviewRejectionReason.NOT_ENOUGH_INFORMATION
        ProductListingQualityRecommendationReviewRejectionReason.INACCURATE_INFORMATION_ADDED,
        -> ListingQualityRecommendationReviewRejectionReason.INACCURATE_INFORMATION_ADDED
        ProductListingQualityRecommendationReviewRejectionReason.IMPORTANT_INFORMATION_REMOVED,
        -> ListingQualityRecommendationReviewRejectionReason.IMPORTANT_INFORMATION_REMOVED
        ProductListingQualityRecommendationReviewRejectionReason.TAXONOMY_INACCURACY,
        -> ListingQualityRecommendationReviewRejectionReason.TAXONOMY_INACCURACY
        ProductListingQualityRecommendationReviewRejectionReason.MISSED_ADDITION_ISSUES,
        -> ListingQualityRecommendationReviewRejectionReason.MISSED_ADDITION_ISSUES
        ProductListingQualityRecommendationReviewRejectionReason.DID_NOT_FIX_ISSUES,
        -> ListingQualityRecommendationReviewRejectionReason.DID_NOT_FIX_ISSUES
        ProductListingQualityRecommendationReviewRejectionReason.FORMATTING_ISSUES,
        -> ListingQualityRecommendationReviewRejectionReason.FORMATTING_ISSUES
        ProductListingQualityRecommendationReviewRejectionReason.GRAMMATICAL_ISSUES,
        -> ListingQualityRecommendationReviewRejectionReason.GRAMMATICAL_ISSUES
        ProductListingQualityRecommendationReviewRejectionReason.FALSE_ADVERTISING,
        -> ListingQualityRecommendationReviewRejectionReason.FALSE_ADVERTISING
        ProductListingQualityRecommendationReviewRejectionReason.QUOTATIONS,
        -> ListingQualityRecommendationReviewRejectionReason.QUOTATIONS
        ProductListingQualityRecommendationReviewRejectionReason.OTHER,
        -> ListingQualityRecommendationReviewRejectionReason.OTHER
    }
}

fun ListingQualityRecommendationReviewRejectionReason.toInternalRejectionReason():
    ProductListingQualityRecommendationReviewRejectionReason {
    return when (this) {
        ListingQualityRecommendationReviewRejectionReason.PRODUCT_TYPE_INACCURACY,
        -> ProductListingQualityRecommendationReviewRejectionReason.PRODUCT_TYPE_INACCURACY
        ListingQualityRecommendationReviewRejectionReason.ATTRIBUTE_INACCURACY,
        -> ProductListingQualityRecommendationReviewRejectionReason.ATTRIBUTE_INACCURACY
        ListingQualityRecommendationReviewRejectionReason.NOT_ENOUGH_INFORMATION,
        -> ProductListingQualityRecommendationReviewRejectionReason.NOT_ENOUGH_INFORMATION
        ListingQualityRecommendationReviewRejectionReason.INACCURATE_INFORMATION_ADDED,
        -> ProductListingQualityRecommendationReviewRejectionReason.INACCURATE_INFORMATION_ADDED
        ListingQualityRecommendationReviewRejectionReason.IMPORTANT_INFORMATION_REMOVED,
        -> ProductListingQualityRecommendationReviewRejectionReason.IMPORTANT_INFORMATION_REMOVED
        ListingQualityRecommendationReviewRejectionReason.TAXONOMY_INACCURACY,
        -> ProductListingQualityRecommendationReviewRejectionReason.TAXONOMY_INACCURACY
        ListingQualityRecommendationReviewRejectionReason.MISSED_ADDITION_ISSUES,
        -> ProductListingQualityRecommendationReviewRejectionReason.MISSED_ADDITION_ISSUES
        ListingQualityRecommendationReviewRejectionReason.DID_NOT_FIX_ISSUES,
        -> ProductListingQualityRecommendationReviewRejectionReason.DID_NOT_FIX_ISSUES
        ListingQualityRecommendationReviewRejectionReason.FORMATTING_ISSUES,
        -> ProductListingQualityRecommendationReviewRejectionReason.FORMATTING_ISSUES
        ListingQualityRecommendationReviewRejectionReason.GRAMMATICAL_ISSUES,
        -> ProductListingQualityRecommendationReviewRejectionReason.GRAMMATICAL_ISSUES
        ListingQualityRecommendationReviewRejectionReason.FALSE_ADVERTISING,
        -> ProductListingQualityRecommendationReviewRejectionReason.FALSE_ADVERTISING
        ListingQualityRecommendationReviewRejectionReason.QUOTATIONS,
        -> ProductListingQualityRecommendationReviewRejectionReason.QUOTATIONS
        ListingQualityRecommendationReviewRejectionReason.OTHER,
        -> ProductListingQualityRecommendationReviewRejectionReason.OTHER
        ListingQualityRecommendationReviewRejectionReason
            .LISTING_QUALITY_RECOMMENDATION_REVIEW_REJECTION_REASON_UNKNOWN,
        -> throw IllegalArgumentException("Unknown ListingQualityRecommendationReviewRejectionReason: $this")
    }
}
