package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.layout.persistence.AddressQueries
import com.faire.layout.retailer_assistant.RetailerAssistantActiveBrandsProducer.ActiveBrands
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.layout.LayoutBrand
import com.faire.shipments.data.ShippingCostAddressData
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RetailerAssistantShipsFromAddressesProducer @Inject constructor(
    private val transactor: Transactor,
) : Producer {
    @Produces
    fun produces(
        @ActiveBrands activeBrandsByToken: Map<Token<BRAND>, LayoutBrand>,
    ): Map<Token<ADDRESS>, ShippingCostAddressData> {
        val addressTokens = activeBrandsByToken.values.mapNotNullToSet { it.shipsFromAddressToken?.toToken<ADDRESS>() }
        if (addressTokens.isEmpty()) {
            return mapOf()
        }
        return transactor.callReplicaReadOnly { session ->
            AddressQueries.findByTokens(session, addressTokens)
                .associate { it.token to ShippingCostAddressData.fromAddress(it.toAddressProto()) }
        }
    }
}
