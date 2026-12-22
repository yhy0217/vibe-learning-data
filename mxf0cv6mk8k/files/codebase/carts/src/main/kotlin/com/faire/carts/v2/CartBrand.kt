package com.faire.carts.v2

import com.faire.address.Country
import com.faire.address.Country.USA
import com.faire.address.LegacyStateOrProvince
import com.faire.brand.BrandMinimums
import com.faire.brand.promos.FaireFundedPromoService
import com.faire.brand.restrictions.BrandRestrictions.BrandRestrictionsBrand
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.enrichment.brands.EnrichmentBrand
import com.faire.orders.scheduled_orders.ScheduledOrdersBrand
import com.faire.promocodes.PromoCodeBrand
import com.faire.proto.data.Address
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandMinimumPreferences.PreorderMinimumGrouping
import com.faire.proto.data.FulfilledByFaireStatusType
import com.faire.proto.data.Image
import com.faire.proto.data.StateOrProvince
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.idv.BusinessIdentifier
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitsFetcherBrand
import com.faire.shipments.data.ShippingCostAddressData
import com.faire.taxes.BrandTaxInformation
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

internal data class CartBrand(
    val token: Token<BRAND>,
    val name: String,
    val isOnVacation: Boolean,
    val firstOrderMinimumAmountCents: Long?,
    val reorderMinimumAmountCents: Long?,
    val minimums: List<Brand.Minimum>,
    val defaultShippingCountry: Country?,
    val defaultShippingState: StateOrProvince?,
    val shipsFromAddress: ShippingCostAddressData?,
    val basedIn: Country?,
    // Refer to `DbBrand` to understand why `shipsFrom` and `inferredShipsFrom` are different
    val shipsFrom: Country?,
    val inferredShipsFrom: Country?,
    val basedInState: LegacyStateOrProvince?,
    val businessIdentifiers: List<BusinessIdentifier>,
    val leadTimeDays: Long?,
    val lowerBoundLeadTimeDays: Long?,
    val upperBoundLeadTimeDays: Long?,
    val profileImage: Image?,
    val vacationStartDate: DateTime?,
    val vacationEndDate: DateTime?,
    val allowsScheduledOrders: Boolean,
    val shopCurrency: CurrencyUnit,
    val forbidsSocialMediaOnlyRetailers: Boolean,
    val forbidsOnlineOnlyRetailers: Boolean,
    val forbidsBusinessUseBuyers: Boolean,
    val restrictedGeos: List<GeoConstraint>,
    val forbiddenStates: List<String>,
    val isCurrentlyTopShop: Boolean,
    val firstActiveAt: DateTime?,
    val numberOfStockists: Int?,
    val fulfilledByFaireStatus: FulfilledByFaireStatusType,
    val isActive: Boolean,
) {
    // Keep in sync with `RealTaxInformationGenerator#getBrandTaxInformation`
    fun toBrandTaxInformation(): BrandTaxInformation {
        val useDefaultShippingAddress = defaultShippingCountry != null
        val country = if (useDefaultShippingAddress) {
            defaultShippingCountry
        } else {
            shipsFrom ?: basedIn ?: USA
        }

        val stateOrProvince = if (useDefaultShippingAddress) {
            defaultShippingState?.let { LegacyStateOrProvince.from(it) }
        } else if (shipsFrom == basedIn || shipsFrom == null) {
            basedInState
        } else {
            null
        }

        return BrandTaxInformation(
            brandToken = token,
            basedInCountry = basedIn,
            taxIdentifiers = businessIdentifiers,
            taxableCountry = country,
            stateOrProvince = stateOrProvince,
            shipFromAddress = shipsFromAddress?.toAddress(),
        )
    }

    fun toBrandStatsBrand(preorderMinimumGrouping: PreorderMinimumGrouping): BrandStatsBrand {
        return BrandStatsBrand(
            name = name,
            isOnVacation = isOnVacation,
            token = token,
            firstOrderMinimumAmountCents = firstOrderMinimumAmountCents,
            reorderMinimumAmountCents = reorderMinimumAmountCents,
            minimums = minimums,
            preorderMinimumGrouping = preorderMinimumGrouping,
            shipsFrom = shipsFrom ?: inferredShipsFrom,
            upperBoundLeadTimeDays = upperBoundLeadTimeDays,
            leadTimeDays = leadTimeDays,
        )
    }

    fun toInsiderBenefitsFetcherBrand(): InsiderBenefitsFetcherBrand {
        return InsiderBenefitsFetcherBrand(
            token = token,
            shipsFromCountry = inferredShipsFrom,
            basedIn = basedIn,
        )
    }

    fun toBrandRestrictionsBrand(): BrandRestrictionsBrand {
        return BrandRestrictionsBrand(
            token = token,
            forbidsSocialMediaOnlyRetailers = forbidsSocialMediaOnlyRetailers,
            forbidsOnlineOnlyRetailers = forbidsOnlineOnlyRetailers,
            forbidsBusinessUseBuyers = forbidsBusinessUseBuyers,
            restrictedGeoConstraints = restrictedGeos,
            forbiddenStates = forbiddenStates,
            nonLocalizedName = name,
        )
    }

    fun toScheduledOrdersBrand(): ScheduledOrdersBrand {
        return ScheduledOrdersBrand(
            leadTimeDays = leadTimeDays,
            upperBoundLeadTimeDays = upperBoundLeadTimeDays,
            allowsScheduledOrders = allowsScheduledOrders,
        )
    }

    fun toEnrichmentBrand(): EnrichmentBrand {
        return EnrichmentBrand(
            token = token,
            firstOrderMinimumAmountCents = firstOrderMinimumAmountCents,
            reorderMinimumAmountCents = reorderMinimumAmountCents,
            minimums = minimums,
            shopCurrency = shopCurrency,
            name = name,
            shipsFromCountry = inferredShipsFrom,
            basedInCountry = basedIn,
            profileImage = profileImage,
            forbidsOnlineOnlyRetailers = forbidsOnlineOnlyRetailers,
            forbidsBusinessUseBuyers = forbidsBusinessUseBuyers,
            madeInCountry = null, // not used in carts
            activeProductsCount = null, // not used in carts
            squaredImage = null, // not used in carts
            fulfilledByFaireStatus = fulfilledByFaireStatus,
        )
    }

    fun toBrandMinimumsBrand(): BrandMinimums.BrandMinimumsBrand {
        return BrandMinimums.BrandMinimumsBrand(
            token = token,
            firstOrderMinimumAmountCents = firstOrderMinimumAmountCents,
            reorderMinimumAmountCents = reorderMinimumAmountCents,
            minimums = minimums,
            shopCurrency = shopCurrency,
        )
    }

    fun toFaireFundedPromoBrand(): FaireFundedPromoService.FaireFundedPromoBrand {
        return FaireFundedPromoService.FaireFundedPromoBrand(
            brandToken = token,
            firstActiveAt = firstActiveAt,
            numberOfStockists = numberOfStockists,
            shipsFromCountry = shipsFrom ?: inferredShipsFrom,
            basedIn = basedIn,
        )
    }

    fun toPromoCodeBrand(): PromoCodeBrand {
        return PromoCodeBrand(
            token = token,
            shipsFromCountry = inferredShipsFrom,
        )
    }

    fun toBrandProto(): Brand {
        return Brand(
            token = token.toString(),
            shipsFromCountry = inferredShipsFrom?.iso3166alpha3?.name,
            basedIn = basedIn?.iso3166alpha3?.name,
            shipsFrom = shipsFrom?.iso3166alpha3?.name,
            basedInState = basedInState?.name,
            businessIdentifiers = businessIdentifiers,
            defaultShippingAddress = defaultShippingCountry?.let { country ->
                Address(
                    country = country.iso3166alpha3.name,
                    state = defaultShippingState?.let { state -> LegacyStateOrProvince.from(state) }?.name,
                    stateOrProvince = defaultShippingState,
                )
            },
            shipsFromAddress = shipsFromAddress?.toAddress(),
        )
    }
}
