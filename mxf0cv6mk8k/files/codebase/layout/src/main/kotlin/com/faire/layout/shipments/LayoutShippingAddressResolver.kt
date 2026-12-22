package com.faire.layout.shipments

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.cache.ActionScopedCacheProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.proto.data.Retailer
import com.faire.shipments.ShippingAddressResolver
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.ConcurrentHashMap

/**
 * Layout implementation of [ShippingAddressResolver], mirroring the monolith's `BackendShippingAddressResolver`
 * over Layout's replicated views. See [LayoutShipToAddressResolver] for the fallback chain and its known gap.
 */
@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class LayoutShippingAddressResolver @Inject constructor(
    private val transactor: Transactor,
    actionScopedCacheProvider: ActionScopedCacheProvider,
) : ShippingAddressResolver {
    private val defaultAddresses = actionScopedCacheProvider
        .getCache<Unit, ConcurrentHashMap<Token<RETAILER>, Lazy<Address?>>>("layout-default-shipping-addresses")

    fun <T> withMemoizedDefaultAddresses(block: () -> T): T {
        if (defaultAddresses.get(Unit).value != null) return block()

        defaultAddresses.set(Unit, ConcurrentHashMap())
        try {
            return block()
        } finally {
            defaultAddresses.delete(Unit)
        }
    }

    override fun resolveAddress(retailer: Retailer): Address {
        val countryOnly = Address(country = retailer.country)
        val retailerToken = retailer.token?.toToken<RETAILER>() ?: return countryOnly
        val memo = defaultAddresses.get(Unit).value
        val address = if (memo == null) {
            readDefaultAddress(retailerToken)
        } else {
            memo.computeIfAbsent(retailerToken) { lazy { readDefaultAddress(it) } }.value
        }
        return address ?: countryOnly
    }

    override fun getLastUsedShippingAddress(retailer: Retailer): Address? {
        val retailerToken = retailer.token?.toToken<RETAILER>() ?: return null
        return transactor.callReplicaReadOnly { session ->
            LayoutShipToAddressResolver.lastNonCanceledOrderShippingAddress(session, retailerToken)
                ?.takeIf { it.active }
                ?.toAddressProto()
        }
    }

    private fun readDefaultAddress(retailerToken: Token<RETAILER>): Address? {
        return transactor.callReplicaReadOnly { session ->
            LayoutShipToAddressResolver.getDefaultShipToAddress(session, retailerToken)?.toAddressProto()
        }
    }
}
