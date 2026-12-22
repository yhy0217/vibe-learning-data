package com.faire.brand.promos

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.protos.overridePromoDiscountAmountWithCurrency
import com.faire.layout.retailers.country
import com.faire.layout.retailers.currency
import com.faire.layout.retailers.hasActiveInsiderMembership
import com.faire.layout.retailers.lastOrderedAt
import com.faire.layout.retailers.retailerToken
import com.faire.orders.RetailerOrderedBrandsCache
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.layout.LayoutRetailer
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

@OpenForTesting
@Singleton
internal class LayoutBrandPromoCollectionFilter @Inject constructor(
    private val retailerOrderedBrandsCache: RetailerOrderedBrandsCache,
    private val layoutRetailerProvider: ActionScopedOptional<LayoutRetailer>,
    private val brandPromoCollectionFilter: BrandPromoCollectionFilter,
    private val dataLoader: BrandPromoCollectionFilteringService.DataLoader,
) {

    fun filterInSession(promoCollections: List<BrandPromoCollection>): List<BrandPromoCollection> {
        val retailer = layoutRetailerProvider.getIfInScope()
            ?.let { PromoRetailer.fromLayoutRetailer(it) }
            ?: return promoCollections
        return filter(retailer, promoCollections)
    }

    fun filter(
        retailer: PromoRetailer,
        promoCollections: Collection<BrandPromoCollection>,
    ): List<BrandPromoCollection> {
        val brandsWithUncanceledOrders = retailerOrderedBrandsCache.getBrandsOrderedByRetailer(
            retailerToken = retailer.retailerToken,
            lastOrderAt = retailer.lastOrderAt?.millis,
        )
        val eligibleTargetedCollectionTokens = dataLoader.getEligibleTargetedCollectionTokens(retailer.retailerToken)

        val eligiblePromoCollections = brandPromoCollectionFilter.filterEligibleBrandPromoCollectionsForRetailerCriteria(
            retailerToken = retailer.retailerToken,
            bestGeoConstraint = GeoConstraint(country = retailer.country.iso3166alpha3),
            brandsWithUncancelledOrders = brandsWithUncanceledOrders,
            promotionalEventFilterCriteria = PromotionalEventFilterCriteria(
                includeInsiderDayPromosIfApplicable = retailer.hasActiveMembership,
            ),
            promoCollections = promoCollections,
            filterIneligibleBrandPromosFromResult = true,
            eligibleTargetedCollectionTokens = eligibleTargetedCollectionTokens,
        ).values.flatten()

        val currency = retailer.currency
        return eligiblePromoCollections.map { it.overridePromoDiscountAmountWithCurrency(currency) }
    }

    data class PromoRetailer(
        val retailerToken: Token<RETAILER>,
        val country: Country,
        val lastOrderAt: DateTime?,
        val hasActiveMembership: Boolean,
        val currency: CurrencyUnit,
    ) {
        companion object
    }
}

internal fun LayoutBrandPromoCollectionFilter.PromoRetailer.Companion.fromLayoutRetailer(
    retailer: LayoutRetailer,
): LayoutBrandPromoCollectionFilter.PromoRetailer {
    return LayoutBrandPromoCollectionFilter.PromoRetailer(
        retailerToken = retailer.retailerToken()!!,
        country = retailer.country()!!,
        lastOrderAt = retailer.lastOrderedAt(),
        hasActiveMembership = retailer.hasActiveInsiderMembership(),
        currency = retailer.currency()!!,
    )
}
