package com.faire.catalogs.product_listing_quality.service.criteria_score

import com.faire.catalogs.product_listing_quality.service.criteria_config.ListingQualityCriteriaOp
import com.faire.catalogs.product_listing_quality.service.criteria_config.ListingQualityCriteriaType
import com.faire.catalogs.product_listing_quality.service.criteria_config.ListingQualityCriterion
import com.faire.catalogs.product_listing_quality.service.criteria_config.ProductCriteriaSnapshot
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.toToken

fun ListingQualityCriterion.isMet(snapshot: ProductCriteriaSnapshot): ListingQualityCriterionResult = when (type) {
    // TODO: (yian) Temporary solution for description content until we know specifically what content we want to check for.
    ListingQualityCriteriaType.DESCRIPTION_CONTENT -> ListingQualityCriterionResult(this, snapshot.descriptionPresent, null)
    ListingQualityCriteriaType.DESCRIPTION_LENGTH -> evalNumeric(snapshot.descriptionLength.toDouble())
    ListingQualityCriteriaType.DESCRIPTION_CASE_RATIO -> evalNumeric(snapshot.descriptionCaseRatio)
    ListingQualityCriteriaType.TITLE_LENGTH -> evalNumeric(snapshot.titleLength.toDouble())
    ListingQualityCriteriaType.TITLE_CASE_RATIO -> evalNumeric(snapshot.titleCaseRatio)
    ListingQualityCriteriaType.TOTAL_IMAGE_COUNT -> evalNumeric(snapshot.totalImageCount.toDouble())
    ListingQualityCriteriaType.PRODUCT_IMAGE_COUNT -> evalNumeric(snapshot.productImageCount.toDouble())
    ListingQualityCriteriaType.MINIMUM_IMAGE_RESOLUTION -> evalNumeric(snapshot.minImageResolution.toDouble())
    ListingQualityCriteriaType.MEDIAN_IMAGE_RESOLUTION -> evalNumeric(snapshot.medianImageResolution.toDouble())
    ListingQualityCriteriaType.HERO_IMAGE_RESOLUTION -> evalNumeric(snapshot.heroImageResolution.toDouble())
    ListingQualityCriteriaType.ATTRIBUTES_COUNT -> evalNumeric(snapshot.attributeCount.toDouble())
    ListingQualityCriteriaType.ATTRIBUTE_EXISTS -> evalAttributeExists(snapshot.attributeTokens)
}

private fun ListingQualityCriterion.evalNumeric(current: Double): ListingQualityCriterionResult {
    val isMet = when (op) {
        ListingQualityCriteriaOp.GREATER_OR_EQUAL -> current >= value
        ListingQualityCriteriaOp.LESS_OR_EQUAL -> current <= value
        ListingQualityCriteriaOp.EQUALS -> current == value
        ListingQualityCriteriaOp.BETWEEN -> TODO("yian: implement once we have a use case for it")
        ListingQualityCriteriaOp.EXISTS -> false
    }
    return ListingQualityCriterionResult(this, isMet, current)
}

private fun ListingQualityCriterion.evalAttributeExists(attributeTokens: List<Token<TAXONOMY_ATTRIBUTE>>): ListingQualityCriterionResult {
    val isMet = if (op == ListingQualityCriteriaOp.EXISTS) {
        attributeTokens.contains(attributeToken?.toToken())
    } else {
        false
    }
    return ListingQualityCriterionResult(this, isMet, null)
}

data class ListingQualityCriterionResult(
    val criterion: ListingQualityCriterion,
    val criterionMet: Boolean,
    // for Int/Double criteria types only, null for Boolean criteria (since criterionMet already captures result for Boolean criteria)
    val currentValue: Double?,
)
