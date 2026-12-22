package com.faire.carts.emulator

import com.faire.address.Country
import com.faire.address.LatLong
import com.faire.address.LegacyStateOrProvince
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.event.SingleEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Address
import com.faire.proto.data.Membership
import com.faire.retailers.RetailerEvent
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.retailers.insider.LeanMembership
import com.faire.retailers.insider.getLatestMembership
import com.faire.retailers.insider.hasFreeShippingOnEverything
import com.faire.shipments.data.ShippingCostAddressData
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@TagProductArea(ProductArea.CART)
@Singleton
internal class InMemoryCartRetailerDb @Inject constructor() : SingleEventConsumer<RetailerEvent> {

    private val retailerEvents: MutableMap<Token<RETAILER>, RetailerEvent> = mutableMapOf()

    override fun consume(event: RetailerEvent) {
        retailerEvents[event.token] = event
    }

    fun loadCartRetailer(retailerToken: Token<RETAILER>): InMemoryCartRetailer {
        val event = retailerEvents.getValue(retailerToken)
        return InMemoryCartRetailer(
            token = event.token,
            country = event.country,
            shippingCountry = event.shippingCountry,
            currencyUnit = CurrencyUnit.of(event.currency),
            insiderExperimentState = getInsiderExperimentState(event),
            bestLocation = event.bestLocation?.toShippingCostAddress(),
            ownerUserToken = event.ownerTokens.singleOrNull(),
            insiderMemberships = listOfNotNull(event.latestMembership) // We only need the latest in the emulator
                .filter { it.type == Membership.Type.SELECT }
                .map { membership ->
                    LeanMembership(
                        token = membership.token!!.toToken(),
                        state = membership.state!!,
                        active = membership.active!!,
                        type = membership.type!!,
                        membershipVersion = membership.membershipVersion,
                        currentPeriodStartAt = membership.currentPeriodStartAt!!,
                        currentPeriodEndAt = membership.currentPeriodEndAt!!,
                        createdAt = membership.createdAt!!,
                        membershipBenefit = membership.membershipBenefit,
                    )
                },
        )
    }

    fun getState(): MutableMap<Token<RETAILER>, RetailerEvent> = retailerEvents

    fun setState(events: Map<Token<RETAILER>, RetailerEvent>) {
        retailerEvents.clear()
        retailerEvents.putAll(events)
    }
}

private fun getInsiderExperimentState(event: RetailerEvent): String? {
    return event.bestLocation?.stateOrProvince?.let { LegacyStateOrProvince.from(it)?.name }
        ?: event.insiderExperimentState?.name
}

private fun Address.toShippingCostAddress(): ShippingCostAddressData {
    return ShippingCostAddressData(
        token = this.token?.toToken(),
        country = Country.from(this.country),
        state = this.stateOrProvince,
        city = this.city,
        postalCode = this.postalCode,
        latLong = if (this.latitude != null && this.longitude != null) {
            LatLong(this.latitude, this.longitude)
        } else {
            null
        },
        uspsType = this.uspsType,
    )
}

internal data class InMemoryCartRetailer(
    val token: Token<RETAILER>,
    val country: Country,
    val shippingCountry: Country?,
    val bestLocation: ShippingCostAddressData?,
    val ownerUserToken: Token<USER>?,
    val currencyUnit: CurrencyUnit?,
    val insiderMemberships: List<LeanMembership>,
    val insiderExperimentState: String?,
) {
    fun toInsiderFreeShippingCheckerRetailer(): CoreInsiderBenefitService.InsiderBenefitServiceRetailer {
        val latestMembership = insiderMemberships.getLatestMembership()
        return CoreInsiderBenefitService.InsiderBenefitServiceRetailer(
            token = token,
            stateForInsider = bestLocation?.state?.let { LegacyStateOrProvince.from(it) }?.name ?: insiderExperimentState,
            latestMembershipState = latestMembership?.state,
            latestMembershipVersion = latestMembership?.membershipVersion,
            latestMembershipFreeShippingAll = latestMembership?.hasFreeShippingOnEverything() == true,
            country = country.iso3166alpha3.name,
            shippingCountry = shippingCountry?.name,
        )
    }
}
