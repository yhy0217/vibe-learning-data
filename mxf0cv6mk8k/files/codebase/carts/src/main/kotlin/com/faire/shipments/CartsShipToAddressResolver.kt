package com.faire.shipments

import com.faire.carts.persistence.AddressQueries
import com.faire.carts.persistence.DbAddress
import com.faire.carts.persistence.DbBrandOrderTable
import com.faire.carts.persistence.DbRetailerStore
import com.faire.carts.persistence.RetailerQueries
import com.faire.carts.persistence.RetailerStoreDefaultsQueries
import com.faire.carts.persistence.RetailerStoreQueries
import com.faire.carts.persistence.UserQueries
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Address
import com.faire.proto.data.BrandOrder.State
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Carts-local mirror of the monolith's `RealShipToAddressResolver.getDefaultShipToAddress` precedence
 * chain (store default -> last order -> storefront -> owner default), built in-process against
 * carts' own replicated data so [com.faire.carts.loaders.CartsFreeShippingServiceDataLoader] can match
 * the monolith's ship-to address without an RPC.
 */
@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class CartsShipToAddressResolver @Inject constructor() {
    fun getDefaultShipToAddress(session: ReadSession, retailerToken: Token<RETAILER>): Address? {
        val defaultStore = RetailerStoreQueries.findDefaultStoreForRetailer(session, retailerToken)

        return getStoreDefaultShippingAddress(session, defaultStore)
            ?: getLastOrderShippingAddress(session, retailerToken)
            ?: getStorefrontAddress(session, defaultStore)
            ?: getOwnerDefaultShippingAddress(session, retailerToken)
    }

    private fun getStoreDefaultShippingAddress(session: ReadSession, defaultStore: DbRetailerStore?): Address? {
        val addressToken = defaultStore
            ?.let { RetailerStoreDefaultsQueries.findByRetailerStoreToken(session, it.token) }
            ?.defaultShippingAddressToken
            ?: return null
        return AddressQueries.findByTokenOrNull(session, addressToken)?.toShipToAddress()
    }

    private fun getLastOrderShippingAddress(session: ReadSession, retailerToken: Token<RETAILER>): Address? {
        // carts' brand_orders has no monotonic surrogate id to break createdAt ties with (unlike the
        // monolith's maxBy({ createdAt }, { id })); order token is a stable, deterministic substitute.
        val addressToken = session.createYawnCriteria(DbBrandOrderTable) { brandOrder ->
            addEq(brandOrder.cid.retailerToken, retailerToken)
            addNotEq(brandOrder.state, State.CANCELED)
            addIsNotNull(brandOrder.shippingAddressToken)
        }.maxBy({ createdAt }, { cid.token })?.shippingAddressToken ?: return null
        return AddressQueries.findByTokenOrNull(session, addressToken)?.toShipToAddress()
    }

    private fun getStorefrontAddress(session: ReadSession, defaultStore: DbRetailerStore?): Address? {
        val addressToken = defaultStore?.storefrontAddressToken ?: return null
        return AddressQueries.findByTokenOrNull(session, addressToken)?.toShipToAddress()
    }

    private fun getOwnerDefaultShippingAddress(session: ReadSession, retailerToken: Token<RETAILER>): Address? {
        val ownerUserToken = RetailerQueries.findByTokenOrNull(session, retailerToken)?.ownerUserToken ?: return null
        val addressToken = UserQueries.findByTokenOrNull(session, ownerUserToken)?.defaultShippingAddressToken
            ?: return null
        return AddressQueries.findByTokenOrNull(session, addressToken)?.toShipToAddress()
    }

    private fun DbAddress.toShipToAddress(): Address {
        return Address(country = country.iso3166alpha3.name, stateOrProvince = stateOrProvince)
    }
}
