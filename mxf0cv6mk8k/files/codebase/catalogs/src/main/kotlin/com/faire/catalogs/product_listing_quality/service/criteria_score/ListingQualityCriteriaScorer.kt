package com.faire.catalogs.product_listing_quality.service.criteria_score

import com.faire.catalogs.product_listing_quality.service.criteria_config.ListingQualityCriteriaConfigAdapter
import com.faire.catalogs.product_listing_quality.service.criteria_config.ListingQualityCriteriaField
import com.faire.catalogs.product_listing_quality.service.criteria_config.ListingQualityCriteriaType
import com.faire.catalogs.product_listing_quality.service.criteria_config.ProductCriteriaSnapshot
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.proto.data.ProductListingQualityIssueType
import com.faire.proto.product_listing_quality.GetBrandListingQualityScoreResponse
import com.faire.proto.product_listing_quality.GetCriteriaForProductResponse
import com.faire.proto.product_listing_quality.ListingCriteria
import com.faire.proto.product_listing_quality.ProductCriteriaMetrics
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ListingQualityCriteriaScorer @Inject constructor(
    private val criteriaConfigAdapter: ListingQualityCriteriaConfigAdapter,
) {
    // For endpoint with product tokens
    fun score(
        productToken: Token<TokenType.PRODUCT>?,
        snapshot: ProductCriteriaSnapshot,
    ): GetCriteriaForProductResponse? {
        val taxonomyTypeToken = snapshot.taxonomyTypeToken ?: return null
        val taxonomyCriteria = criteriaConfigAdapter.getTaxonomy(taxonomyTypeToken)?.criteria ?: return null
        val criteriaResults = taxonomyCriteria.map { it.isMet(snapshot) }
        val met = criteriaResults.count { it.criterionMet }
        val total = criteriaResults.size
        val scoreBps = (met * 10_000L) / total

        val productCriteriaMetrics = ProductCriteriaMetrics(
            productToken = productToken?.toString(),
            scoreBps = scoreBps,
            criteria = taxonomyCriteria.zip(criteriaResults).map { (criterion, result) ->
                ListingCriteria(
                    productField = when (criterion.field) {
                        ListingQualityCriteriaField.IMAGE -> ListingCriteria.ProductField.IMAGE
                        ListingQualityCriteriaField.DESCRIPTION -> ListingCriteria.ProductField.DESCRIPTION
                        ListingQualityCriteriaField.TITLE -> ListingCriteria.ProductField.TITLE
                        ListingQualityCriteriaField.ATTRIBUTES -> ListingCriteria.ProductField.ATTRIBUTES
                    },
                    issueType = when (criterion.type) {
                        ListingQualityCriteriaType.DESCRIPTION_CONTENT -> ProductListingQualityIssueType.DESCRIPTION_CONTENT
                        ListingQualityCriteriaType.DESCRIPTION_LENGTH -> ProductListingQualityIssueType.DESCRIPTION_LENGTH
                        ListingQualityCriteriaType.DESCRIPTION_CASE_RATIO -> ProductListingQualityIssueType.DESCRIPTION_CASE_RATIO
                        ListingQualityCriteriaType.TOTAL_IMAGE_COUNT -> ProductListingQualityIssueType.TOTAL_IMAGE_COUNT
                        ListingQualityCriteriaType.PRODUCT_IMAGE_COUNT -> ProductListingQualityIssueType.PRODUCT_IMAGE_COUNT
                        ListingQualityCriteriaType.MINIMUM_IMAGE_RESOLUTION -> ProductListingQualityIssueType.MINIMUM_IMAGE_RESOLUTION
                        ListingQualityCriteriaType.MEDIAN_IMAGE_RESOLUTION -> ProductListingQualityIssueType.MEDIAN_IMAGE_RESOLUTION
                        ListingQualityCriteriaType.HERO_IMAGE_RESOLUTION -> ProductListingQualityIssueType.HERO_IMAGE_RESOLUTION
                        ListingQualityCriteriaType.TITLE_LENGTH -> ProductListingQualityIssueType.TITLE_LENGTH
                        ListingQualityCriteriaType.TITLE_CASE_RATIO -> ProductListingQualityIssueType.TITLE_CASE_RATIO
                        ListingQualityCriteriaType.ATTRIBUTES_COUNT -> ProductListingQualityIssueType.ATTRIBUTES_COUNT
                        ListingQualityCriteriaType.ATTRIBUTE_EXISTS -> ProductListingQualityIssueType.ATTRIBUTE_EXISTS
                    },
                    message = ListingCriteria.ListingCriteriaMessage(
                        title = criterion.message.title,
                        body = criterion.message.body,
                        cta = criterion.ctaLabel,
                    ),
                    criteriaMet = result.criterionMet,
                )
            },
        )

        return GetCriteriaForProductResponse(
            productCriteriaMetrics = productCriteriaMetrics,
        )
    }

    fun scoreBrand(snapshotsByProductToken: Map<Token<TokenType.PRODUCT>, ProductCriteriaSnapshot>): GetBrandListingQualityScoreResponse {
        val productResults = snapshotsByProductToken.mapNotNull { (productToken, snapshot) ->
            score(productToken, snapshot)
        }
        val totalProductCount = productResults.size
        val scores = productResults.map { it.productCriteriaMetrics?.scoreBps ?: 0 }
        val scoreBps = if (totalProductCount > 0) {
            scores.sum() / totalProductCount
        } else {
            0L
        }
        val improvableProductCount = scores.count { it < 10_000L }
        val worstProductToken = productResults.minByOrNull { result ->
            result.productCriteriaMetrics?.scoreBps ?: Long.MAX_VALUE
        }?.productCriteriaMetrics?.productToken

        return GetBrandListingQualityScoreResponse(
            scoreBps = scoreBps,
            improvableProductCount = improvableProductCount.toLong(),
            worstProductToken = worstProductToken,
        )
    }

    // For endpoint with product listing info currently being entered (so no product token here)
    fun scoreListingInfo(
        productToken: Token<TokenType.PRODUCT>?,
        snapshot: ProductCriteriaSnapshot,
    ): GetCriteriaForProductResponse? {
        return score(productToken, snapshot)
    }
}
