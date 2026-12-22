package com.faire.catalogs.pricing_parity.enforcement.service
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason.DETECTED_PRICE_IS_PROMOTIONAL
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason.DETECTED_PRICE_IS_WHOLESALE
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason.DETECTED_WEBSITE_PRICES_NOT_ACCURATE
import com.faire.catalogs.persistence.pricing_parity.feedback.entities.CatalogMispricingResolutionReason.PRODUCTS_DONT_MATCH_WEBSITE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

/** Derives whether an accepted appeal was flagged by mistake from feedback reasons. */
@TagProductArea(ProductArea.PRICING_PARITY)
internal object MsrpAppealAcceptedMistakeResolver {

    private val mistakeReasons = setOf(
        DETECTED_WEBSITE_PRICES_NOT_ACCURATE,
        DETECTED_PRICE_IS_WHOLESALE,
        DETECTED_PRICE_IS_PROMOTIONAL,
        PRODUCTS_DONT_MATCH_WEBSITE,
    )

    fun wasFlaggedByMistake(reasons: List<CatalogMispricingResolutionReason>?): Boolean {
        return reasons?.any { it in mistakeReasons } == true
    }
}
