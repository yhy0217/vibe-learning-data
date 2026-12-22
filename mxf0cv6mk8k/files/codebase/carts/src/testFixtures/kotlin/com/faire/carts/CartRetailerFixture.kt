package com.faire.carts

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.localization.LocaleKey
import com.faire.proto.data.RetailerOrderMinimumOverride
import com.faire.proto.data.StateOrProvince
import com.faire.proto.idv.BusinessIdentifier
import com.faire.retailers.insider.LeanMembership
import com.faire.shipments.data.ShippingCostAddressData
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime

internal object CartRetailerFixture {
    fun create(
        token: Token<RETAILER> = "r_ab12cd34".toToken(),
        name: String = "Test Retailer",
        createdAt: DateTime = 1234567890L.toDateTime(),
        country: Country = Country.USA,
        stateOrProvince: LegacyStateOrProvince? = LegacyStateOrProvince.CA,
        shippingCountry: Country? = Country.USA,
        ownerUserToken: Token<USER>? = "u_ef56gh78".toToken(),
        shippingStateOrProvince: StateOrProvince? = null,
        addressCountry: Country? = null,
        addressStateOrProvince: StateOrProvince? = null,
        currencyUnit: CurrencyUnit = CurrencyUnit.USD,
        firstOrderAt: Long? = 1234567890L,
        lastOrderAt: Long? = 1234567900L,
        firstOrderFreeShippingEnabled: Boolean = false,
        employeeGrantedFreeShippingEndAt: DateTime? = null,
        bestLocation: ShippingCostAddressData? = null,
        taxIdentifiers: List<BusinessIdentifier> = listOf(),
        insiderExperimentState: String? = null,
        insiderMemberships: List<LeanMembership> = listOf(),
        orderMinimumOverrides: List<RetailerOrderMinimumOverride> = listOf(),
        onlineOnly: Boolean = false,
        socialSeller: Boolean = false,
        isReseller: Boolean? = null,
        cartToken: Token<CART>? = "c_ij90kl12".toToken(),
        defaultShippingAddressToken: Token<ADDRESS>? = "a_mn34op56".toToken(),
        identityConfirmed: Boolean? = true,
        emailAddress: String? = "test@example.com",
        localeKey: LocaleKey? = LocaleKey.ENGLISH,
    ): CartRetailer {
        return CartRetailer(
            token = token,
            name = name,
            createdAt = createdAt,
            country = country,
            stateOrProvince = stateOrProvince,
            shippingCountry = shippingCountry,
            ownerUserToken = ownerUserToken,
            shippingStateOrProvince = shippingStateOrProvince,
            addressCountry = addressCountry,
            addressStateOrProvince = addressStateOrProvince,
            currencyUnit = currencyUnit,
            firstOrderAt = firstOrderAt,
            lastOrderAt = lastOrderAt,
            firstOrderFreeShippingEnabled = firstOrderFreeShippingEnabled,
            employeeGrantedFreeShippingEndAt = employeeGrantedFreeShippingEndAt,
            bestLocation = bestLocation,
            taxIdentifiers = taxIdentifiers,
            insiderExperimentState = insiderExperimentState,
            insiderMemberships = insiderMemberships,
            orderMinimumOverrides = orderMinimumOverrides,
            onlineOnly = onlineOnly,
            socialSeller = socialSeller,
            isReseller = isReseller,
            cartToken = cartToken,
            defaultShippingAddressToken = defaultShippingAddressToken,
            identityConfirmed = identityConfirmed,
            emailAddress = emailAddress,
            localeKey = localeKey,
        )
    }
}
