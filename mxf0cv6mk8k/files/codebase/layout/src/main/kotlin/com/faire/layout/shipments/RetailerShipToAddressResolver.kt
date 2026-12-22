package com.faire.layout.shipments

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.layout.persistence.DbAddress
import com.faire.persistence.Transactor
import com.faire.shipments.data.ShippingCostAddressData
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Resolves the retailer's ship-to address through [RetailerShipToAddressPrecedence], reading both
 * the user active address and the retailer default chain from Layout's replicated tables.
 */
@Singleton
internal class RetailerShipToAddressResolver @Inject constructor(
    private val transactor: Transactor,
) : RetailerShipToAddressPrecedence() {
    override fun getUserActiveAddress(userToken: Token<USER>): ShippingCostAddressData? {
        return transactor.callReplicaReadOnly { session ->
            LayoutShipToAddressResolver.getUserActiveAddress(session, userToken)?.toShippingCostAddressData()
        }
    }

    override fun getDefaultShipToAddress(retailerToken: Token<RETAILER>): ShippingCostAddressData? {
        return transactor.callReplicaReadOnly { session ->
            LayoutShipToAddressResolver.getDefaultShipToAddress(session, retailerToken)?.toShippingCostAddressData()
        }
    }

    private fun DbAddress.toShippingCostAddressData(): ShippingCostAddressData {
        return ShippingCostAddressData.fromAddress(toAddressProto())
    }
}
