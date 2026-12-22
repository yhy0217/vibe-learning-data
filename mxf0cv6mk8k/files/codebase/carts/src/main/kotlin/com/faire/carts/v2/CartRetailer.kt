package com.faire.carts.v2

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.brand.BrandMinimums
import com.faire.brand.promos.BrandPromoCollectionFilteringServiceRetailer
import com.faire.brand.promos.BrandPromoDescriptions.BrandPromoDescriptionsRetailer
import com.faire.brand.promos.FaireFundedPromoService
import com.faire.brand.restrictions.BrandRestrictions.BrandRestrictionsRetailer
import com.faire.carts.validators.RetailerForValidation
import com.faire.common.DateTimes
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.toDateTime
import com.faire.core.email.FaireEmployeeEmailAddresses
import com.faire.core.session.UserSessionCurrencyProvider.RetailerSessionInfo
import com.faire.localization.LocaleKey
import com.faire.product_restrictions.ProductGeoRestrictionRules.ProductRestrictionsRetailer
import com.faire.promocodes.PromoCodeRetailer
import com.faire.proto.data.Membership.Type.SELECT
import com.faire.proto.data.RetailerOrderMinimumOverride
import com.faire.proto.data.StateOrProvince
import com.faire.proto.idv.BusinessIdentifier
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitServiceRetailer
import com.faire.retailers.insider.LeanMembership
import com.faire.retailers.insider.getLatestMembership
import com.faire.retailers.insider.hasFreeShippingOnEverything
import com.faire.shipments.data.ShippingCostAddressData
import com.faire.taxes.RetailerTaxInformation
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

internal data class CartRetailer(
    val token: Token<RETAILER>,
    val name: String? = null,
    val createdAt: DateTime,
    val country: Country,
    val stateOrProvince: LegacyStateOrProvince?,
    val shippingCountry: Country?,
    val ownerUserToken: Token<USER>?,
    val shippingStateOrProvince: StateOrProvince?,
    val addressCountry: Country?,
    val addressStateOrProvince: StateOrProvince?,
    val currencyUnit: CurrencyUnit?,
    val firstOrderAt: Long?,
    val lastOrderAt: Long?,
    val firstOrderFreeShippingEnabled: Boolean,
    val employeeGrantedFreeShippingEndAt: DateTime?,
    // Address data comes from AddressUtils#bestLocation, which prioritizes `address` over `defaultShippingAddress`
    val bestLocation: ShippingCostAddressData?,
    val taxIdentifiers: List<BusinessIdentifier>,
    val insiderExperimentState: String?,
    val insiderMemberships: List<LeanMembership>,
    // Needed by BrandMinimumsRetailer
    val orderMinimumOverrides: List<RetailerOrderMinimumOverride>,
    val onlineOnly: Boolean,
    val socialSeller: Boolean,
    val isReseller: Boolean?,
    val cartToken: Token<CART>?,
    val defaultShippingAddressToken: Token<ADDRESS>? = null,
    val identityConfirmed: Boolean? = null,
    val emailAddress: String? = null,
    val localeKey: LocaleKey? = null,
) {
    fun hasActiveInsiderMembership(): Boolean {
        return insiderMemberships.any { it.active && it.type == SELECT }
    }

    fun toInsiderFreeShippingCheckerRetailer(): InsiderBenefitServiceRetailer {
        val latestMembership = insiderMemberships.getLatestMembership()
        return InsiderBenefitServiceRetailer(
            token = token,
            // Insider expects LegacyStateOrProvince
            stateForInsider = bestLocation?.state?.let { LegacyStateOrProvince.from(it) }?.name ?: insiderExperimentState,
            latestMembershipState = latestMembership?.state,
            latestMembershipVersion = latestMembership?.membershipVersion,
            latestMembershipFreeShippingAll = latestMembership?.hasFreeShippingOnEverything() == true,
            country = country.iso3166alpha3.name,
            shippingCountry = shippingCountry?.name,
        )
    }

    fun toPromoCodeRetailer(): PromoCodeRetailer {
        val latestMembership = insiderMemberships.getLatestMembership()
        val stateForInsider = bestLocation?.state?.let { LegacyStateOrProvince.from(it) }?.name ?: insiderExperimentState

        return PromoCodeRetailer(
            token = token,
            createdAt = createdAt,
            country = this.country,
            currency = this.currencyUnit,
            defaultShippingCountry = this.shippingCountry,
            ownerUserToken = ownerUserToken,
            firstOrderAt = this.firstOrderAt?.toDateTime(),
            lastOrderAt = this.lastOrderAt?.toDateTime(),
            firstOrderFreeShippingEnabled = firstOrderFreeShippingEnabled,
            employeeGrantedFreeShippingEndAt = employeeGrantedFreeShippingEndAt,
            stateForInsider = stateForInsider,
            latestMembershipState = latestMembership?.state,
            latestMembershipVersion = latestMembership?.membershipVersion,
            latestMembershipFreeShippingAll = latestMembership?.hasFreeShippingOnEverything() == true,
        )
    }

    // Matches logic in `TaxInformationGenerator#getRetailerTaxInformation`
    fun toRetailerTaxInformation(): RetailerTaxInformation {
        val country = shippingCountry ?: addressCountry ?: country
        return RetailerTaxInformation(
            retailerToken = token,
            taxIdentifiers = taxIdentifiers,
            taxableCountry = country,
            stateOrProvince = (shippingStateOrProvince ?: addressStateOrProvince)?.let { LegacyStateOrProvince.from(it) },
        )
    }

    fun toRetailerSessionInfo(): RetailerSessionInfo {
        return RetailerSessionInfo(
            country = country,
            stateOrProvince = stateOrProvince,
            currencyUnit = currencyUnit,
        )
    }

    fun toBrandPromoDescriptionsRetailer(): BrandPromoDescriptionsRetailer {
        return BrandPromoDescriptionsRetailer(
            token = token,
            country = country,
            lastOrderAt = lastOrderAt,
        )
    }

    fun toBrandPromoCollectionFilteringServiceRetailer(): BrandPromoCollectionFilteringServiceRetailer {
        return BrandPromoCollectionFilteringServiceRetailer(
            token = token,
            country = country,
            currency = currencyUnit,
            isInsiderRetailer = hasActiveInsiderMembership(),
        )
    }

    fun toBrandRestrictionsRetailer(): BrandRestrictionsRetailer {
        return BrandRestrictionsRetailer(
            token = token,
            bestAddressState = stateOrProvince,
            bestAddressCountry = bestLocation?.country,
            country = country,
            onlineOnly = onlineOnly,
            socialSeller = socialSeller,
            isReseller = isReseller,
            lastOrderAt = lastOrderAt?.toDateTime(),
            isConfirmedFaireEmployeeRetailer = identityConfirmed == true && isFaireEmployeeRetailer(),
        )
    }

    fun isFaireEmployeeRetailer(): Boolean = FaireEmployeeEmailAddresses.isFaireEmployeeEmailAddress(emailAddress)

    fun toProductRestrictionsRetailer(): ProductRestrictionsRetailer {
        return ProductRestrictionsRetailer(
            token = token,
            bestAddressState = stateOrProvince,
            bestAddressCountry = bestLocation?.country,
            country = country,
            onlineOnly = onlineOnly,
            socialSeller = socialSeller,
            lastOrderAt = lastOrderAt?.toDateTime(),
        )
    }

    fun toRetailerForValidation(): RetailerForValidation {
        return RetailerForValidation(
            token = token,
            country = country,
            currency = currencyUnit!!,
            identityConfirmed = identityConfirmed!!,
            emailAddress = emailAddress,
            localeKey = localeKey,
        )
    }

    fun toBrandMinimumsRetailer(): BrandMinimums.BrandMinimumsRetailer {
        return BrandMinimums.BrandMinimumsRetailer(
            token = token,
            orderMinimumOverrides = orderMinimumOverrides,
            country = country,
            state = stateOrProvince,
            lastOrderAt = lastOrderAt,
            prioritizeReorderMin = false,
        )
    }

    fun toFaireFundedPromoRetailer(): FaireFundedPromoService.FaireFundedPromoRetailer {
        return FaireFundedPromoService.FaireFundedPromoRetailer(
            retailerToken = token,
            lastOrderAt = lastOrderAt?.let { DateTimes.fromMillis(it) },
            country = country,
            hasActiveMembership = this.hasActiveInsiderMembership(),
        )
    }
}
