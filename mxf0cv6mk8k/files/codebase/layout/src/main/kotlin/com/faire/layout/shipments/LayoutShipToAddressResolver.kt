package com.faire.layout.shipments

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_STORE
import com.faire.common.TokenType.USER
import com.faire.layout.persistence.DbAddress
import com.faire.layout.persistence.DbAddressTable
import com.faire.layout.persistence.DbBrandOrderTable
import com.faire.layout.persistence.DbRetailerStoreDefaultsTable
import com.faire.layout.persistence.DbRetailerStoreTable
import com.faire.layout.persistence.DbUserTable
import com.faire.layout.persistence.RetailerQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.BrandOrder.State

/**
 * Layout-side port of the monolith's `RealShipToAddressResolver.getDefaultShipToAddress`, reading Layout's
 * replicated views instead of the monolith's primary tables.
 *
 * The monolith resolves a retailer's ship-to address through four fallbacks, in order:
 *
 *  1. the default retailer store's `retailer_store_defaults.default_shipping_address`
 *  2. the most recent non-canceled brand order's shipping address
 *  3. the default retailer store's `storefront_address`
 *  4. the retailer owner's `users.default_shipping_address`
 *
 * All four are served from Layout's replicas. Each reads a nullable token, and null means both "unset" and "not
 * yet replicated", so a replica row missing its token falls through to the next fallback and resolves a different
 * address rather than erroring.
 *
 * The monolith applies no `active` filter on any of these four paths, so neither does this port.
 */
internal object LayoutShipToAddressResolver {
    fun getDefaultShipToAddress(session: ReadSession, retailerToken: Token<RETAILER>): DbAddress? {
        val addressToken = defaultShipToAddressToken(session, retailerToken) ?: return null
        return findAddress(session, addressToken)
    }

    fun getUserActiveAddress(session: ReadSession, userToken: Token<USER>): DbAddress? {
        val addressToken = session.createYawnProjectedCriteria(DbUserTable) { users ->
            addEq(users.token, userToken)
            project(users.defaultShippingAddressToken)
        }.uniqueResult() ?: return null
        return findAddress(session, addressToken)
    }

    fun lastNonCanceledOrderShippingAddress(session: ReadSession, retailerToken: Token<RETAILER>): DbAddress? {
        val addressToken = lastNonCanceledOrderShippingAddressToken(session, retailerToken) ?: return null
        return findAddress(session, addressToken)
    }

    /**
     * Returns the first token the chain produces without checking that the address row it points at has replicated
     * yet. Resolving a missing row to null is deliberate: continuing to a later fallback would silently return a
     * different address rather than none, which reads as a plausible wrong answer instead of a visible gap.
     */
    private fun defaultShipToAddressToken(session: ReadSession, retailerToken: Token<RETAILER>): Token<ADDRESS>? {
        val defaultStoreToken = defaultStoreToken(session, retailerToken)
        if (defaultStoreToken != null) {
            val storeDefaultAddressToken = storeDefaultShippingAddressToken(session, defaultStoreToken)
            if (storeDefaultAddressToken != null) return storeDefaultAddressToken
        }

        val lastOrderAddressToken = lastNonCanceledOrderShippingAddressToken(session, retailerToken)
        if (lastOrderAddressToken != null) return lastOrderAddressToken

        if (defaultStoreToken != null) {
            val storefrontAddressToken = storefrontAddressToken(session, defaultStoreToken)
            if (storefrontAddressToken != null) return storefrontAddressToken
        }

        return ownerDefaultShippingAddressToken(session, retailerToken)
    }

    private fun defaultStoreToken(session: ReadSession, retailerToken: Token<RETAILER>): Token<RETAILER_STORE>? {
        return session.createYawnProjectedCriteria(DbRetailerStoreTable) { stores ->
            addEq(stores.retailerToken, retailerToken)
            addEq(stores.default, true)
            addEq(stores.deleted, false)
            project(stores.token)
        }.uniqueResult()
    }

    private fun storeDefaultShippingAddressToken(
        session: ReadSession,
        retailerStoreToken: Token<RETAILER_STORE>,
    ): Token<ADDRESS>? {
        return session.createYawnProjectedCriteria(DbRetailerStoreDefaultsTable) { defaults ->
            addEq(defaults.retailerStoreToken, retailerStoreToken)
            project(defaults.defaultShippingAddressToken)
        }.uniqueResult()
    }

    private fun storefrontAddressToken(
        session: ReadSession,
        retailerStoreToken: Token<RETAILER_STORE>,
    ): Token<ADDRESS>? {
        return session.createYawnProjectedCriteria(DbRetailerStoreTable) { stores ->
            addEq(stores.token, retailerStoreToken)
            project(stores.storefrontAddressToken)
        }.uniqueResult()
    }

    /**
     * Ordered by token as a secondary key so the winner is stable when two orders share a `sourceCreatedAt`.
     * The monolith breaks that tie on `DbBrandOrder.id`, which Layout's replica does not carry (its `id` is
     * `@Transient`), so this cannot reproduce the monolith's choice exactly. It can at least be deterministic:
     * without a secondary key the database is free to return either row, which would make the retailer's
     * shipping zone — and the guaranteed-free-shipping threshold derived from it — flap between reads.
     */
    private fun lastNonCanceledOrderShippingAddressToken(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
    ): Token<ADDRESS>? {
        return session.createYawnCriteria(DbBrandOrderTable) { brandOrders ->
            addEq(brandOrders.retailerToken, retailerToken)
            addNotEq(brandOrders.state, State.CANCELED)
        }.maxBy({ sourceCreatedAt }, { token })?.shippingAddressToken
    }

    private fun ownerDefaultShippingAddressToken(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
    ): Token<ADDRESS>? {
        val ownerUserToken = RetailerQueries.getOwnerUserToken(session, retailerToken) ?: return null
        return session.createYawnProjectedCriteria(DbUserTable) { users ->
            addEq(users.token, ownerUserToken)
            project(users.defaultShippingAddressToken)
        }.uniqueResult()
    }

    private fun findAddress(session: ReadSession, addressToken: Token<ADDRESS>): DbAddress? {
        return session.createYawnCriteria(DbAddressTable) { addresses ->
            addEq(addresses.token, addressToken)
        }.uniqueResult()
    }
}
