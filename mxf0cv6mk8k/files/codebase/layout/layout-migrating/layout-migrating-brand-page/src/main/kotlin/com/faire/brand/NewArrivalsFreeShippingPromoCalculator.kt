package com.faire.brand

import com.faire.address.Continent
import com.faire.address.Country
import com.faire.brand.NewArrivalsBrandFetcher.Companion.FD_INCENTIVE_REWARD_DURATION
import com.faire.brand.promos.FaireFundedPromo
import com.faire.brand.seams.BrandPageFaireFundedPromoDataLoader
import com.faire.brand.seams.BrandPageNewArrivalsFreeShippingBrandData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.time.Clock
import com.faire.localization.StringTranslator
import com.faire.proto.brand.onboarding.BrandFirstYearValueClassification
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireFundedPromo.PromoType.NEW_ARRIVALS_FREE_SHIPPING
import com.faire.proto.data.Retailer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

/**
 * Calculator for NEW_ARRIVALS_FREE_SHIPPING promo for BrandViewFetcher
 */
@Singleton
class NewArrivalsFreeShippingPromoCalculator @Inject internal constructor(
    private val clock: Clock,
    private val stringTranslator: StringTranslator,
    private val dataLoader: BrandPageFaireFundedPromoDataLoader,
) {
    fun maybeGetNewArrivalsFreeShippingPromo(
        brand: Brand,
        brandData: BrandPageNewArrivalsFreeShippingBrandData,
        retailer: Retailer,
        newArrivalBrandTokens: Set<Token<BRAND>>,
    ): FaireFundedPromo? {
        val brandToken = brand.token!!.toToken<BRAND>()

        val brandContinent = Continent.getContinentFromCountry(brandData.shipsFromCountry)
        val retailerContinent = retailer.country
            ?.let { Country.from(it) }
            ?.let { Continent.getContinentFromCountry(it) }

        if (brandContinent != retailerContinent) return null
        if (brandToken !in newArrivalBrandTokens) return null

        // note: free shipping can still happen with a null or expired featuredNewArrivalsStartAt for insider retailers
        // during exclusivity since that grants NEW_ARRIVALS_FREE_SHIPPING regardless of the featuredNewArrivalsStartAt
        val endDate = computeFreeShippingEndDateForFeaturedNewArrivalsWithFDAdoptionIncentive(brandToken, brandData)

        return FaireFundedPromo(
            promoType = NEW_ARRIVALS_FREE_SHIPPING,
            title = stringTranslator.get("brand_view.brand_promo.new_arrivals.title"),
            description = stringTranslator.get("brand_view.brand_promo.new_arrivals.description"),
            bannerMessage = stringTranslator.get(
                "brand_view.brand_promo.new_arrivals.banner_message",
                mapOf("brandName" to brand.name.orEmpty()),
            ),
            endDate = endDate?.millis,
        )
    }

    private fun computeFreeShippingEndDateForFeaturedNewArrivalsWithFDAdoptionIncentive(
        brandToken: Token<BRAND>,
        brandData: BrandPageNewArrivalsFreeShippingBrandData,
    ): DateTime? {
        // FD Adoption logic can grant a week in new arrivals even if the brand never featured in new arrivals prior
        // if the brand did feature in new arrivals, it will instead add a week to the run time
        val featuredAt = brandData.featuredNewArrivalsStartAt
        val incentiveAt = brandData.fdAdoptionIncentiveCompletedAt

        val fyvClassification = dataLoader.getBrandFirstYearValueClassification(brandToken)
            ?: BrandFirstYearValueClassification.BRAND_FIRST_YEAR_VALUE_CLASSIFICATION_UNKNOWN

        // Get FYV-specific duration (defaults to STANDARD/21 days if classification is null)
        val featuredDuration = NewArrivalsBrandFetcher.getFeaturedDuration(fyvClassification)

        val endDate = when {
            featuredAt != null && incentiveAt != null ->
                featuredAt.plus(featuredDuration).plus(FD_INCENTIVE_REWARD_DURATION)
            featuredAt != null && incentiveAt == null -> featuredAt.plus(featuredDuration)
            featuredAt == null && incentiveAt != null -> incentiveAt.plus(FD_INCENTIVE_REWARD_DURATION)
            else -> null
        }

        return endDate?.takeIf { it >= clock.currentDateTime() }
    }
}
