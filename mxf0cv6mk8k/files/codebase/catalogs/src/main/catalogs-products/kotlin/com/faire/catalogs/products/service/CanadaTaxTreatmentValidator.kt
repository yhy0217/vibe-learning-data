@file:TagProductArea(ProductArea.TAXES)

package com.faire.catalogs.products.service

import com.faire.api.ApiException.Companion.badRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.CanadaTaxTreatment
import com.faire.proto.data.SubNationalTaxOverride.OverrideType.EXEMPT

internal object CanadaTaxTreatmentValidator {
    private const val MAX_ECHOED_JURISDICTION_LENGTH = 8
    private val PROVINCES_WITH_PROVINCIAL_TAX = setOf("BC", "MB", "NB", "NL", "NS", "ON", "PE", "QC", "SK")

    fun validate(canada: CanadaTaxTreatment) {
        val subNationalOverrides = canada.subNationalOverrides
        if (canada.fullyReduced == null && subNationalOverrides == null) {
            throw badRequest("Canada tax treatment must set fullyReduced or subNationalOverrides")
        }
        if (subNationalOverrides == null) {
            return
        }
        if (subNationalOverrides.overrides.size > PROVINCES_WITH_PROVINCIAL_TAX.size) {
            throw badRequest(
                "Canada tax treatment can override at most ${PROVINCES_WITH_PROVINCIAL_TAX.size} jurisdictions",
            )
        }
        val invalidJurisdictions = subNationalOverrides.overrides.keys - PROVINCES_WITH_PROVINCIAL_TAX
        if (invalidJurisdictions.isNotEmpty()) {
            val echoedJurisdictions = invalidJurisdictions.map { it.take(MAX_ECHOED_JURISDICTION_LENGTH) }.sorted()
            throw badRequest("Invalid Canada tax treatment jurisdictions: $echoedJurisdictions")
        }
        val nonExemptJurisdictions = subNationalOverrides.overrides.filterValues { it.type != EXEMPT }.keys
        if (nonExemptJurisdictions.isNotEmpty()) {
            throw badRequest("Canada tax treatment overrides must be EXEMPT: ${nonExemptJurisdictions.sorted()}")
        }
    }
}
