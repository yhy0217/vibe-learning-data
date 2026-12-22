package com.faire.catalogs.product_listing_quality.service.criteria_score

import com.faire.proto.data.ProductListingQualityIssueType
import com.faire.proto.product_listing_quality.ListingCriteria
import com.faire.proto.product_listing_quality.ListingCriteria.ListingCriteriaMessage
import com.faire.proto.product_listing_quality.ListingCriteria.ProductField.DESCRIPTION

internal class CriteriaScoreCalculator {
    companion object {
        fun criteriaForStubbing(description: String?): List<ListingCriteria> =
            criteriaForStubbing(description != null && description.length >= 300)

        fun criteriaForStubbing(hasGoodDescription: Boolean): List<ListingCriteria> {
            return listOf(
                ListingCriteria(
                    productField = DESCRIPTION,
                    issueType = ProductListingQualityIssueType.SHORT_DESCRIPTION,
                    message = ListingCriteriaMessage(
                        title = "Short description",
                        body = "Description should be at least 300 characters long.",
                        cta = "Please add relevant details to your description.",
                    ),
                    criteriaMet = hasGoodDescription,
                ),
            )
        }
    }
}
