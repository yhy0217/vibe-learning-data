package com.faire.carts.producers

import com.faire.address.abbreviation
import com.faire.carts.v2.CartRetailer
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Address
import com.faire.proto.data.Membership
import com.faire.proto.data.Retailer
import com.faire.retailers.insider.getLatestMembership
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RetailerProducer @Inject constructor() : Producer {
    @Produces
    fun produce(cartRetailer: CartRetailer): Retailer {
        return cartRetailer.toRetailerProto()
    }
}

private fun CartRetailer.toRetailerProto(): Retailer {
    val latestMembership = insiderMemberships.getLatestMembership()
    return Retailer(
        token = token.toString(),
        country = country.iso3166alpha3.name,
        currency = currencyUnit?.code,
        createdAt = createdAt.millis,
        lastOrderAt = lastOrderAt,
        firstOrderAt = firstOrderAt,
        firstOrderFreeShippingEnabled = firstOrderFreeShippingEnabled,
        employeeGrantedFreeShippingEndAt = employeeGrantedFreeShippingEndAt?.millis,
        ownerUserToken = ownerUserToken?.toString(),
        insiderExperimentState = insiderExperimentState,
        defaultShippingAddress = shippingCountry?.let { country ->
            Address(
                active = true,
                country = country.iso3166alpha3.name,
                state = shippingStateOrProvince?.abbreviation,
                stateOrProvince = shippingStateOrProvince,
            )
        },
        address = addressCountry?.let { country ->
            Address(
                active = true,
                country = country.iso3166alpha3.name,
                state = addressStateOrProvince?.abbreviation,
                stateOrProvince = addressStateOrProvince,
            )
        },
        memberships = if (latestMembership != null) {
            listOf(
                Membership(
                    type = latestMembership.type,
                    active = latestMembership.active,
                    membershipVersion = latestMembership.membershipVersion,
                    state = latestMembership.state,
                    membershipBenefit = latestMembership.membershipBenefit,
                ),
            )
        } else {
            listOf()
        },
    )
}
