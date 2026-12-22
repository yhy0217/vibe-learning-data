package com.faire.catalogs.product_listing_quality

import com.faire.proto.product_listing_quality.ProductListingQualityRecommendationContentReview.ListingQualityRecommendationReviewContentIssueType

/**
 * States representing the different phases of a product listing quality recommendation review
 */
enum class ProductListingQualityRecommendationReviewContentIssueType {
    TITLE_ONLY_SKU,
    DESCRIPTION_ONLY_SKU,
    DESCRIPTION_TOO_SHORT,
    TITLE_TOO_LONG,
    TITLE_TOO_SHORT,
    TITLE_CONTAINS_IRREGULAR_CHARACTERS,
    TITLE_CONTAINS_NUMERAL_WORDS,
    TITLE_CONTAINS_PROMOTIONAL_PHRASES,
    TITLE_CONTAINS_SUBJECTIVE_COMMENTS,
    TITLE_CONTAINS_SKU,
    DUPLICATED_TITLE,
    DUPLICATED_DESCRIPTION,
    TITLE_CONTAINS_STYLE_INDICATORS,
    TITLE_NOT_CONTAIN_TYPE,
}

fun ProductListingQualityRecommendationReviewContentIssueType.toProtoEnum():
    ListingQualityRecommendationReviewContentIssueType {
    return when (this) {
        ProductListingQualityRecommendationReviewContentIssueType.TITLE_ONLY_SKU,
        -> ListingQualityRecommendationReviewContentIssueType.TITLE_ONLY_SKU
        ProductListingQualityRecommendationReviewContentIssueType.DESCRIPTION_ONLY_SKU,
        -> ListingQualityRecommendationReviewContentIssueType.DESCRIPTION_ONLY_SKU
        ProductListingQualityRecommendationReviewContentIssueType.DESCRIPTION_TOO_SHORT,
        -> ListingQualityRecommendationReviewContentIssueType.DESCRIPTION_TOO_SHORT
        ProductListingQualityRecommendationReviewContentIssueType.TITLE_TOO_LONG,
        -> ListingQualityRecommendationReviewContentIssueType.TITLE_TOO_LONG
        ProductListingQualityRecommendationReviewContentIssueType.TITLE_TOO_SHORT,
        -> ListingQualityRecommendationReviewContentIssueType.TITLE_TOO_SHORT
        ProductListingQualityRecommendationReviewContentIssueType.TITLE_CONTAINS_IRREGULAR_CHARACTERS,
        -> ListingQualityRecommendationReviewContentIssueType.TITLE_CONTAINS_IRREGULAR_CHARACTERS
        ProductListingQualityRecommendationReviewContentIssueType.TITLE_CONTAINS_NUMERAL_WORDS,
        -> ListingQualityRecommendationReviewContentIssueType.TITLE_CONTAINS_NUMERAL_WORDS
        ProductListingQualityRecommendationReviewContentIssueType.TITLE_CONTAINS_PROMOTIONAL_PHRASES,
        -> ListingQualityRecommendationReviewContentIssueType.TITLE_CONTAINS_PROMOTIONAL_PHRASES
        ProductListingQualityRecommendationReviewContentIssueType.TITLE_CONTAINS_SUBJECTIVE_COMMENTS,
        -> ListingQualityRecommendationReviewContentIssueType.TITLE_CONTAINS_SUBJECTIVE_COMMENTS
        ProductListingQualityRecommendationReviewContentIssueType.TITLE_CONTAINS_SKU,
        -> ListingQualityRecommendationReviewContentIssueType.TITLE_CONTAINS_SKU
        ProductListingQualityRecommendationReviewContentIssueType.DUPLICATED_TITLE,
        -> ListingQualityRecommendationReviewContentIssueType.DUPLICATED_TITLE
        ProductListingQualityRecommendationReviewContentIssueType.DUPLICATED_DESCRIPTION,
        -> ListingQualityRecommendationReviewContentIssueType.DUPLICATED_DESCRIPTION
        ProductListingQualityRecommendationReviewContentIssueType.TITLE_CONTAINS_STYLE_INDICATORS,
        -> ListingQualityRecommendationReviewContentIssueType.TITLE_CONTAINS_STYLE_INDICATORS
        ProductListingQualityRecommendationReviewContentIssueType.TITLE_NOT_CONTAIN_TYPE,
        -> ListingQualityRecommendationReviewContentIssueType.TITLE_NOT_CONTAIN_TYPE
    }
}

fun ListingQualityRecommendationReviewContentIssueType.toInternal():
    ProductListingQualityRecommendationReviewContentIssueType {
    return when (this) {
        ListingQualityRecommendationReviewContentIssueType.TITLE_ONLY_SKU,
        -> ProductListingQualityRecommendationReviewContentIssueType.TITLE_ONLY_SKU
        ListingQualityRecommendationReviewContentIssueType.DESCRIPTION_ONLY_SKU,
        -> ProductListingQualityRecommendationReviewContentIssueType.DESCRIPTION_ONLY_SKU
        ListingQualityRecommendationReviewContentIssueType.DESCRIPTION_TOO_SHORT,
        -> ProductListingQualityRecommendationReviewContentIssueType.DESCRIPTION_TOO_SHORT
        ListingQualityRecommendationReviewContentIssueType.TITLE_TOO_LONG,
        -> ProductListingQualityRecommendationReviewContentIssueType.TITLE_TOO_LONG
        ListingQualityRecommendationReviewContentIssueType.TITLE_TOO_SHORT,
        -> ProductListingQualityRecommendationReviewContentIssueType.TITLE_TOO_SHORT
        ListingQualityRecommendationReviewContentIssueType.TITLE_CONTAINS_IRREGULAR_CHARACTERS,
        -> ProductListingQualityRecommendationReviewContentIssueType.TITLE_CONTAINS_IRREGULAR_CHARACTERS
        ListingQualityRecommendationReviewContentIssueType.TITLE_CONTAINS_NUMERAL_WORDS,
        -> ProductListingQualityRecommendationReviewContentIssueType.TITLE_CONTAINS_NUMERAL_WORDS
        ListingQualityRecommendationReviewContentIssueType.TITLE_CONTAINS_PROMOTIONAL_PHRASES,
        -> ProductListingQualityRecommendationReviewContentIssueType.TITLE_CONTAINS_PROMOTIONAL_PHRASES
        ListingQualityRecommendationReviewContentIssueType.TITLE_CONTAINS_SUBJECTIVE_COMMENTS,
        -> ProductListingQualityRecommendationReviewContentIssueType.TITLE_CONTAINS_SUBJECTIVE_COMMENTS
        ListingQualityRecommendationReviewContentIssueType.TITLE_CONTAINS_SKU,
        -> ProductListingQualityRecommendationReviewContentIssueType.TITLE_CONTAINS_SKU
        ListingQualityRecommendationReviewContentIssueType.DUPLICATED_TITLE,
        -> ProductListingQualityRecommendationReviewContentIssueType.DUPLICATED_TITLE
        ListingQualityRecommendationReviewContentIssueType.DUPLICATED_DESCRIPTION,
        -> ProductListingQualityRecommendationReviewContentIssueType.DUPLICATED_DESCRIPTION
        ListingQualityRecommendationReviewContentIssueType.TITLE_CONTAINS_STYLE_INDICATORS,
        -> ProductListingQualityRecommendationReviewContentIssueType.TITLE_CONTAINS_STYLE_INDICATORS
        ListingQualityRecommendationReviewContentIssueType.TITLE_NOT_CONTAIN_TYPE,
        -> ProductListingQualityRecommendationReviewContentIssueType.TITLE_NOT_CONTAIN_TYPE
        ListingQualityRecommendationReviewContentIssueType
            .LISTING_QUALITY_RECOMMENDATION_REVIEW_CONTENT_ISSUE_TYPE_UNKNOWN,
        -> throw IllegalArgumentException("Unknown ListingQualityRecommendationReviewContentIssueType")
    }
}
