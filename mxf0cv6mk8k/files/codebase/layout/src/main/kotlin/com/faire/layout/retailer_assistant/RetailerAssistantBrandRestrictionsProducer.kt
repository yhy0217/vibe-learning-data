package com.faire.layout.retailer_assistant

import com.faire.brand.restrictions.BrandRestrictionRules
import com.faire.brand.restrictions.BrandRestrictions.BrandRestrictionsBrand
import com.faire.brand.restrictions.BrandRestrictions.BrandRestrictionsRetailer
import com.faire.brand.restrictions.toRetailerRestrictionOrNull
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.layout.restrictions.fromLayoutBrand
import com.faire.layout.restrictions.fromRetailer
import com.faire.layout.retailer_assistant.RetailerAssistantActiveBrandsProducer.ActiveBrands
import com.faire.layout.retailers.country
import com.faire.layout.retailers.retailerToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.RetailerRestriction
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.layout.LayoutRetailer
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

/**
 * Evaluates non-dismissible brand-level restrictions (`REGION_BANNED` including `FaireEmployeeBrand`
 * for non-employee retailers, `ONLINE_ONLY_RETAILERS_BANNED`, `SOCIAL_SELLER_RETAILERS_BANNED`, and
 * `BUSINESS_USE_BUYERS_BANNED`) across active brands.
 *
 * Returns `null` when the retailer or its country cannot be resolved so downstream producers fail
 * closed and hide all brands and products rather than skipping restriction checks. When resolved,
 * returns an entry for every evaluated active brand; only an empty list clears a brand for Classes
 * 1 and 2, while any non-empty list or missing entry belongs to Class 3 (Invisible).
 */
@Singleton
internal class RetailerAssistantBrandRestrictionsProducer @Inject constructor(
    private val brandRestrictionRules: BrandRestrictionRules,
) : Producer {
    @Produces
    fun produces(
        layoutRetailer: LayoutRetailer?,
        @ActiveBrands activeBrandsByToken: Map<Token<BRAND>, LayoutBrand>,
    ): Map<Token<BRAND>, List<RetailerRestriction>>? {
        if (layoutRetailer?.retailerToken() == null || layoutRetailer.country() == null) {
            return null
        }
        if (activeBrandsByToken.isEmpty()) {
            return mapOf()
        }

        val brandRestrictionsRetailer = BrandRestrictionsRetailer.fromRetailer(layoutRetailer)
        val brandsByToken = activeBrandsByToken.mapValues { (_, brand) ->
            BrandRestrictionsBrand.fromLayoutBrand(brand)
        }
        return brandRestrictionRules.getRetailerRestrictionsWithRetailerAndBrands(
            brandRestrictionsRetailer = brandRestrictionsRetailer,
            brandsByToken = brandsByToken,
            assignRetailerExperiment = false,
        ).mapValues { (_, brandRestrictions) ->
            brandRestrictions.mapNotNull { it.toRetailerRestrictionOrNull() }
        }
    }

    @Qualifier
    @Retention(AnnotationRetention.RUNTIME)
    @Target(AnnotationTarget.VALUE_PARAMETER)
    annotation class BrandRetailerRestrictions
}
