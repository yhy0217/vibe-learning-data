package com.faire.shipments

import com.faire.carts.persistence.AddressQueries
import com.faire.carts.persistence.DbBrandOrderTable
import com.faire.carts.persistence.DbRetailer
import com.faire.carts.persistence.UserQueries
import com.faire.carts.proto.AddressCacheable
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.BrandOrder.State
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class CartsShippingAddressResolver @Inject constructor(
    private val wireAdapter: WireAdapter,
) {
    fun resolveAddress(session: ReadSession, dbRetailer: DbRetailer): AddressCacheable {
        val defaultAddress = findRetailerDefaultShippingAddress(session, dbRetailer)
        if (defaultAddress != null) {
            return defaultAddress
        }
        val address = getRetailerAddress(session, dbRetailer)
        if (address != null) {
            return address
        }
        val lastUsedAddress = getLastUsedShippingAddress(session, dbRetailer)
        if (lastUsedAddress != null) {
            return lastUsedAddress
        }
        return AddressCacheable(country = dbRetailer.country.iso3166alpha3.name)
    }

    private fun findRetailerDefaultShippingAddress(session: ReadSession, dbRetailer: DbRetailer): AddressCacheable? {
        if (dbRetailer.ownerUserToken == null) return null

        val dbUser = UserQueries.findByToken(session, dbRetailer.ownerUserToken!!)
        return dbUser.defaultShippingAddressToken?.let { addressToken ->
            val dbAddress = AddressQueries.findByToken(session, addressToken)
            if (!dbAddress.active) return@let null
            wireAdapter.toWire(dbAddress)
        }
    }

    private fun getRetailerAddress(session: ReadSession, dbRetailer: DbRetailer): AddressCacheable? {
        return dbRetailer.addressToken?.let { addressToken ->
            val dbAddress = AddressQueries.findByToken(session, addressToken)
            if (!dbAddress.active) return@let null
            wireAdapter.toWire(dbAddress)
        }
    }

    private fun getLastUsedShippingAddress(session: ReadSession, dbRetailer: DbRetailer): AddressCacheable? {
        val lastUsedAddressToken = session.createYawnCriteria(DbBrandOrderTable) { brandOrder ->
            addEq(brandOrder.cid.retailerToken, dbRetailer.token)
            addNotEq(brandOrder.state, State.CANCELED)
        }.maxBy { createdAt }?.shippingAddressToken

        return lastUsedAddressToken?.let { addressToken ->
            val dbAddress = AddressQueries.findByToken(session, addressToken)
            if (!dbAddress.active) return@let null
            wireAdapter.toWire(dbAddress)
        }
    }
}
